/*
 * gfx_backend.c - Modular 2D Graphics Backend Dispatcher & DisplayList Validator.
 *
 * Pure C11 (Rule 8). Selects Direct2D+DirectWrite on Windows by default ("auto" or "d2d")
 * and falls back cleanly to the C11 software backend ("software") on Linux, when
 * --gfx=software is requested, or if D2D initialization fails.
 *
 * Every DisplayList is validated strictly against array lengths and opcode limits
 * before reaching any backend implementation.
 */
#include "gfx_backend.h"
#include "win_host.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

typedef struct {
    char    *alias;
    uint8_t *bytes;
    int32_t  len;
} pending_font_t;

#define MAX_PENDING_FONTS 64

static const afw_gfx_backend_t *g_backend = NULL;
static int  g_mode = 0; /* 0 = auto, 1 = d2d, 2 = software */
static char g_font_dir[1024];
static pending_font_t g_pending_fonts[MAX_PENDING_FONTS];
static int  g_npending_fonts = 0;
static int  g_initialized = 0;

void afw_gfx_set_mode(const char *mode) {
    if (!mode || !mode[0] || strcmp(mode, "auto") == 0) {
        g_mode = 0;
    } else if (strcmp(mode, "d2d") == 0 || strcmp(mode, "direct2d") == 0 || strcmp(mode, "gpu") == 0) {
        g_mode = 1;
    } else if (strcmp(mode, "software") == 0 || strcmp(mode, "sw") == 0 || strcmp(mode, "cpu") == 0) {
        g_mode = 2;
    }
}

void afw_gfx_set_font_dir(const char *dir_utf8) {
    if (!dir_utf8) {
        g_font_dir[0] = '\0';
        return;
    }
    snprintf(g_font_dir, sizeof g_font_dir, "%s", dir_utf8);
    if (g_initialized && g_backend && g_backend->set_font_dir) {
        g_backend->set_font_dir(g_font_dir);
    }
}

const char *afw_gfx_active_name(void) {
    return (g_initialized && g_backend && g_backend->name) ? g_backend->name : "software";
}

int afw_gfx_is_gpu_active(void) {
    return g_initialized && g_backend && g_backend->name && strcmp(g_backend->name, "d2d") == 0;
}

void afw_gfx_on_paint(void) {
    if (g_initialized && g_backend && g_backend->on_paint) {
        g_backend->on_paint();
    }
}

static void free_pending_fonts(void) {
    int i;
    for (i = 0; i < g_npending_fonts; i++) {
        free(g_pending_fonts[i].alias);
        free(g_pending_fonts[i].bytes);
        g_pending_fonts[i].alias = NULL;
        g_pending_fonts[i].bytes = NULL;
        g_pending_fonts[i].len = 0;
    }
    g_npending_fonts = 0;
}

void afw_gfx_shutdown(void) {
    afw_host_set_gpu_capture_cb(NULL);
    afw_host_set_gpu_paint_cb(NULL);
    if (g_initialized && g_backend && g_backend->shutdown) {
        g_backend->shutdown();
    }
    g_backend = NULL;
    g_initialized = 0;
    free_pending_fonts();
}

int afw_gfx_validate_dl(const int32_t *ops, int32_t nops,
                        const float *floats, int32_t nfloats,
                        int32_t nstrings) {
    int32_t oi = 0, fi = 0;
    if (nops < 0 || nfloats < 0 || nstrings < 0) return -1;
    if (nops > 0 && !ops) return -1;
    if (nfloats > 0 && !floats) return -1;

    while (oi < nops) {
        int32_t op = ops[oi++];
        switch (op) {
        case AFW_OP_CLEAR:
            if (oi + 1 > nops) return -1;
            oi += 1;
            break;
        case AFW_OP_SAVE:
        case AFW_OP_RESTORE:
            break;
        case AFW_OP_SAVE_LAYER:
            if (oi + 1 > nops || fi + 4 > nfloats) return -1;
            oi += 1;
            fi += 4;
            break;
        case AFW_OP_SET_MATRIX:
            if (fi + 6 > nfloats) return -1;
            fi += 6;
            break;
        case AFW_OP_CLIP_RECT:
            if (fi + 4 > nfloats) return -1;
            fi += 4;
            break;
        case AFW_OP_DRAW_RECT:
        case AFW_OP_DRAW_OVAL:
            if (oi + 2 > nops || fi + 5 > nfloats) return -1;
            oi += 2;
            fi += 5;
            break;
        case AFW_OP_DRAW_RRECT:
            if (oi + 2 > nops || fi + 7 > nfloats) return -1;
            oi += 2;
            fi += 7;
            break;
        case AFW_OP_DRAW_LINE:
            if (oi + 1 > nops || fi + 5 > nfloats) return -1;
            oi += 1;
            fi += 5;
            break;
        case AFW_OP_DRAW_PATH: {
            int32_t ncmds, k;
            if (oi + 4 > nops || fi + 1 > nfloats) return -1;
            ncmds = ops[oi + 3];
            oi += 4;
            fi += 1; /* strokeW */
            if (ncmds < 0 || ncmds > AFW_GFX_MAX_PATH_CMDS) return -1;
            if (oi + ncmds > nops) return -1;
            for (k = 0; k < ncmds; k++) {
                int32_t v = ops[oi++];
                if (v == AFW_PATH_MOVE || v == AFW_PATH_LINE) {
                    if (fi + 2 > nfloats) return -1;
                    fi += 2;
                } else if (v != AFW_PATH_CLOSE) {
                    return -1;
                }
            }
            break;
        }
        case AFW_OP_CLIP_PATH: {
            int32_t ncmds, k;
            if (oi + 2 > nops) return -1;
            ncmds = ops[oi + 1];
            oi += 2;
            if (ncmds < 0 || ncmds > AFW_GFX_MAX_PATH_CMDS) return -1;
            if (oi + ncmds > nops) return -1;
            for (k = 0; k < ncmds; k++) {
                int32_t v = ops[oi++];
                if (v == AFW_PATH_MOVE || v == AFW_PATH_LINE) {
                    if (fi + 2 > nfloats) return -1;
                    fi += 2;
                } else if (v != AFW_PATH_CLOSE) {
                    return -1;
                }
            }
            break;
        }
        case AFW_OP_DRAW_GRADIENT_RRECT: {
            int32_t gtype, nstops;
            if (oi + 2 > nops) return -1;
            gtype = ops[oi];
            nstops = ops[oi + 1];
            oi += 2;
            if ((gtype != AFW_GRAD_LINEAR && gtype != AFW_GRAD_RADIAL) ||
                nstops < 2 || nstops > AFW_GFX_MAX_GRAD_STOPS) return -1;
            if (oi + nstops > nops || fi + 10 + nstops > nfloats) return -1;
            oi += nstops;
            fi += 10 + nstops;
            break;
        }
        case AFW_OP_DRAW_BITMAP:
            if (oi + 2 > nops || fi + 8 > nfloats) return -1;
            oi += 2;
            fi += 8;
            break;
        case AFW_OP_DRAW_TEXT: {
            int32_t tidx, fidx;
            if (oi + 5 > nops || fi + 3 > nfloats) return -1;
            tidx = ops[oi];
            fidx = ops[oi + 1];
            oi += 5;
            fi += 3;
            if (tidx < 0 || tidx >= nstrings) return -1;
            if (fidx < -1 || fidx >= nstrings) return -1;
            break;
        }
        default:
            return -1;
        }
    }
    return 0;
}

static void flush_pending_fonts_to_backend(void) {
    int i;
    if (!g_backend) return;
    if (g_font_dir[0] && g_backend->set_font_dir) {
        g_backend->set_font_dir(g_font_dir);
    }
    if (g_backend->register_font) {
        for (i = 0; i < g_npending_fonts; i++) {
            g_backend->register_font(g_pending_fonts[i].alias,
                                     g_pending_fonts[i].bytes,
                                     g_pending_fonts[i].len);
        }
    }
    free_pending_fonts();
}

SYSV int32_t afw_gfx_init(int32_t width, int32_t height) {
    void *hwnd = afw_host_get_hwnd();
    int headless = afw_host_is_headless();
    if (width <= 0 || height <= 0 || width > 4096 || height > 4096) return -1;

    if (g_initialized) {
        if (g_backend && g_backend->resize) g_backend->resize(width, height);
        return afw_gfx_is_gpu_active() ? 1 : 0;
    }

#if defined(_WIN32)
    if (g_mode != 2) {
        const afw_gfx_backend_t *d2d = afw_gfx_d2d_backend();
        if (d2d && d2d->init && d2d->init(width, height, hwnd, headless) == 0) {
            g_backend = d2d;
            g_initialized = 1;
            flush_pending_fonts_to_backend();
            afw_host_set_gpu_paint_cb(afw_gfx_on_paint);
            afw_host_set_gpu_capture_cb(afw_gfx_read_pixels);
            return 1;
        }
        fprintf(stderr, "[afw] Direct2D init failed; falling back to software renderer\n");
    }
#endif

    {
        const afw_gfx_backend_t *sw = afw_gfx_sw_backend();
        if (!sw || !sw->init || sw->init(width, height, hwnd, headless) != 0) {
            return -1;
        }
        g_backend = sw;
        g_initialized = 1;
        flush_pending_fonts_to_backend();
        afw_host_set_gpu_paint_cb(NULL);
        afw_host_set_gpu_capture_cb(NULL);
        return 0;
    }
}

SYSV int32_t afw_gfx_resize(int32_t width, int32_t height) {
    if (width <= 0 || height <= 0 || width > 4096 || height > 4096) return -1;
    if (!g_initialized || !g_backend) return -1;
    return g_backend->resize ? g_backend->resize(width, height) : 0;
}

SYSV int32_t afw_gfx_get_backend_name(char *buf, int32_t bufsz) {
    const char *n = afw_gfx_active_name();
    size_t len;
    if (!buf || bufsz <= 0) return -1;
    len = strlen(n);
    if ((int32_t)len >= bufsz) len = (size_t)(bufsz - 1);
    memcpy(buf, n, len);
    buf[len] = '\0';
    return (int32_t)len;
}

SYSV int32_t afw_gfx_register_font(const char *alias_utf8, const uint8_t *ttf_bytes, int32_t len) {
    if (!alias_utf8 || !alias_utf8[0] || !ttf_bytes || len < 12 || len > 32 * 1024 * 1024)
        return -1;
    if (g_initialized && g_backend && g_backend->register_font) {
        return g_backend->register_font(alias_utf8, ttf_bytes, len);
    }
    if (g_npending_fonts >= MAX_PENDING_FONTS) return -1;
    {
        size_t alen = strlen(alias_utf8);
        char *acopy = (char *)malloc(alen + 1);
        uint8_t *bcopy = (uint8_t *)malloc((size_t)len);
        if (!acopy || !bcopy) {
            free(acopy);
            free(bcopy);
            return -1;
        }
        memcpy(acopy, alias_utf8, alen + 1);
        memcpy(bcopy, ttf_bytes, (size_t)len);
        g_pending_fonts[g_npending_fonts].alias = acopy;
        g_pending_fonts[g_npending_fonts].bytes = bcopy;
        g_pending_fonts[g_npending_fonts].len = len;
        g_npending_fonts++;
    }
    return 0;
}

SYSV int32_t afw_gfx_upload_texture(int32_t tex_id, int32_t generation, int32_t w, int32_t h,
                                    const uint32_t *argb_pixels) {
    if (tex_id <= 0 || w <= 0 || h <= 0 || w > 4096 || h > 4096 || !argb_pixels) return -1;
    if (!g_initialized || !g_backend || !g_backend->upload_texture) return -1;
    return g_backend->upload_texture(tex_id, generation, w, h, argb_pixels);
}

SYSV void afw_gfx_destroy_texture(int32_t tex_id) {
    if (tex_id <= 0 || !g_initialized || !g_backend || !g_backend->destroy_texture) return;
    g_backend->destroy_texture(tex_id);
}

SYSV float afw_gfx_measure_text(const char *utf8, const char *family_utf8, float px_size,
                                int32_t weight, int32_t italic, float out_metrics4[4]) {
    if (!utf8 || !utf8[0] || px_size <= 0.0f) return 0.0f;
    if (!g_initialized || !g_backend || !g_backend->measure_text) return -1.0f;
    return g_backend->measure_text(utf8, family_utf8, px_size, weight, italic, out_metrics4);
}

SYSV int32_t afw_gfx_submit_frame(const int32_t *ops, int32_t nops,
                                  const float *floats, int32_t nfloats,
                                  const char *const *strings, int32_t nstrings,
                                  int32_t width, int32_t height) {
    if (width <= 0 || height <= 0 || width > 4096 || height > 4096) return -1;
    if (!g_initialized || !g_backend || !g_backend->submit_frame) return -1;
    if (afw_gfx_validate_dl(ops, nops, floats, nfloats, nstrings) != 0) return -1;
    return g_backend->submit_frame(ops, nops, floats, nfloats, strings, nstrings, width, height);
}

int afw_gfx_read_pixels(uint32_t *out_argb, int32_t width, int32_t height) {
    if (!out_argb || width <= 0 || height <= 0) return -1;
    if (!g_initialized || !g_backend || !g_backend->read_pixels) return -1;
    return g_backend->read_pixels(out_argb, width, height);
}
