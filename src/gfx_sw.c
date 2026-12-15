/*
 * gfx_sw.c - Portable C11 Software DisplayList Rasterizer Backend (V2 Phase 4).
 *
 * Implements afw_gfx_backend_t in pure C11 without any OS/GPU dependencies.
 * Runs identically under Linux ASan+UBSan and Windows (--gfx=software or fallback).
 */
#include "gfx_backend.h"
#include "win_host.h"

#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define SW_MAX_STACK 128
#define SW_MAX_TEX   256

typedef struct {
    float m00, m01, m02;
    float m10, m11, m12;
    int32_t cl, ct, cr, cb;
    int32_t layer_alpha;
} sw_state_t;

typedef struct {
    int32_t   id;
    int32_t   gen;
    int32_t   w, h;
    uint32_t *pixels;
} sw_tex_t;

static uint32_t *g_fb = NULL;
static int32_t   g_w = 0, g_h = 0;
static sw_tex_t  g_tex[SW_MAX_TEX];
static int       g_ntex = 0;

static inline uint32_t blend_argb(uint32_t dst, uint32_t src) {
    uint32_t sa = (src >> 24) & 0xFFu;
    if (sa == 0) return dst;
    if (sa == 255) return src;
    uint32_t inv = 255u - sa;
    uint32_t dr = (dst >> 16) & 0xFFu, dg = (dst >> 8) & 0xFFu, db = dst & 0xFFu, da = (dst >> 24) & 0xFFu;
    uint32_t sr = (src >> 16) & 0xFFu, sg = (src >> 8) & 0xFFu, sb = src & 0xFFu;
    uint32_t oa = sa + ((da * inv + 127u) / 255u);
    uint32_t or_ = (sr * sa + dr * inv + 127u) / 255u;
    uint32_t og = (sg * sa + dg * inv + 127u) / 255u;
    uint32_t ob = (sb * sa + db * inv + 127u) / 255u;
    return (oa << 24) | (or_ << 16) | (og << 8) | ob;
}

static inline uint32_t mod_alpha(uint32_t argb, int32_t a_scale) {
    if (a_scale >= 255) return argb;
    if (a_scale <= 0) return 0;
    uint32_t a = (((argb >> 24) & 0xFFu) * (uint32_t)a_scale + 127u) / 255u;
    return (a << 24) | (argb & 0x00FFFFFFu);
}

static inline float map_x(const sw_state_t *s, float x, float y) {
    return s->m00 * x + s->m01 * y + s->m02;
}

static inline float map_y(const sw_state_t *s, float x, float y) {
    return s->m10 * x + s->m11 * y + s->m12;
}

static inline void plot_px(const sw_state_t *s, int32_t x, int32_t y, uint32_t argb) {
    if (x < s->cl || x >= s->cr || y < s->ct || y >= s->cb) return;
    if (x < 0 || x >= g_w || y < 0 || y >= g_h) return;
    g_fb[(size_t)y * (size_t)g_w + (size_t)x] = blend_argb(g_fb[(size_t)y * (size_t)g_w + (size_t)x], argb);
}

static uint32_t lerp_color(uint32_t c0, uint32_t c1, float t) {
    if (t <= 0.0f) return c0;
    if (t >= 1.0f) return c1;
    uint32_t a0 = (c0 >> 24) & 0xFFu, r0 = (c0 >> 16) & 0xFFu, g0 = (c0 >> 8) & 0xFFu, b0 = c0 & 0xFFu;
    uint32_t a1 = (c1 >> 24) & 0xFFu, r1 = (c1 >> 16) & 0xFFu, g1 = (c1 >> 8) & 0xFFu, b1 = c1 & 0xFFu;
    uint32_t a = (uint32_t)(a0 + (float)((int)a1 - (int)a0) * t + 0.5f);
    uint32_t r = (uint32_t)(r0 + (float)((int)r1 - (int)r0) * t + 0.5f);
    uint32_t g = (uint32_t)(g0 + (float)((int)g1 - (int)g0) * t + 0.5f);
    uint32_t b = (uint32_t)(b0 + (float)((int)b1 - (int)b0) * t + 0.5f);
    return (a << 24) | (r << 16) | (g << 8) | b;
}

static uint32_t sample_stops(const int32_t *colors, const float *pos, int32_t nstops, float t) {
    int32_t i;
    if (t <= pos[0]) return (uint32_t)colors[0];
    if (t >= pos[nstops - 1]) return (uint32_t)colors[nstops - 1];
    for (i = 0; i < nstops - 1; i++) {
        if (t <= pos[i + 1]) {
            float span = pos[i + 1] - pos[i];
            float f = (span > 1e-6f) ? (t - pos[i]) / span : 0.0f;
            return lerp_color((uint32_t)colors[i], (uint32_t)colors[i + 1], f);
        }
    }
    return (uint32_t)colors[nstops - 1];
}

static void sw_draw_line_px(const sw_state_t *s, float x0, float y0, float x1, float y1,
                            float stroke_w, uint32_t argb) {
    float sx = map_x(s, x0, y0), sy = map_y(s, x0, y0);
    float ex = map_x(s, x1, y1), ey = map_y(s, x1, y1);
    float dx = ex - sx, dy = ey - sy;
    float dist = sqrtf(dx * dx + dy * dy);
    int32_t steps = (int32_t)ceilf(dist);
    int32_t sw = (int32_t)(stroke_w + 0.5f);
    int32_t half, i, ox, oy;
    if (steps < 1) steps = 1;
    if (steps > (g_w + g_h) * 4) steps = (g_w + g_h) * 4;
    if (sw < 1) sw = 1;
    if (sw > 64) sw = 64;
    half = sw / 2;
    for (i = 0; i <= steps; i++) {
        float t = (float)i / (float)steps;
        int32_t px = (int32_t)floorf(sx + dx * t + 0.5f);
        int32_t py = (int32_t)floorf(sy + dy * t + 0.5f);
        if (sw == 1) {
            plot_px(s, px, py, argb);
        } else {
            for (oy = -half; oy <= half; oy++)
                for (ox = -half; ox <= half; ox++)
                    plot_px(s, px + ox, py + oy, argb);
        }
    }
}

static void sw_fill_edges(const sw_state_t *s,
                          const float *ex0, const float *ey0,
                          const float *ex1, const float *ey1,
                          int32_t nedges, int32_t fill_mode, uint32_t argb) {
    float min_y = 1e30f, max_y = -1e30f;
    int32_t i, y, y0, y1;
    float *xs;
    int32_t *dirs;
    if (nedges < 2 || ((argb >> 24) & 0xFFu) == 0) return;
    for (i = 0; i < nedges; i++) {
        if (ey0[i] < min_y) min_y = ey0[i];
        if (ey1[i] < min_y) min_y = ey1[i];
        if (ey0[i] > max_y) max_y = ey0[i];
        if (ey1[i] > max_y) max_y = ey1[i];
    }
    y0 = (int32_t)floorf(min_y);
    y1 = (int32_t)ceilf(max_y);
    if (y0 < s->ct) y0 = s->ct;
    if (y1 > s->cb) y1 = s->cb;
    if (y0 < 0) y0 = 0;
    if (y1 > g_h) y1 = g_h;
    if (y0 >= y1) return;

    xs = (float *)malloc((size_t)nedges * sizeof(float));
    dirs = (int32_t *)malloc((size_t)nedges * sizeof(int32_t));
    if (!xs || !dirs) { free(xs); free(dirs); return; }

    for (y = y0; y < y1; y++) {
        float fy = (float)y + 0.5f;
        int32_t nx = 0, k;
        for (i = 0; i < nedges; i++) {
            float ay = ey0[i], by = ey1[i];
            if ((ay <= fy && by > fy) || (by <= fy && ay > fy)) {
                xs[nx] = ex0[i] + (fy - ay) * (ex1[i] - ex0[i]) / (by - ay);
                dirs[nx] = (by > ay) ? 1 : -1;
                nx++;
            }
        }
        if (nx < 2) continue;
        for (k = 1; k < nx; k++) {
            float vx = xs[k];
            int32_t vd = dirs[k];
            int32_t j = k - 1;
            while (j >= 0 && xs[j] > vx) {
                xs[j + 1] = xs[j];
                dirs[j + 1] = dirs[j];
                j--;
            }
            xs[j + 1] = vx;
            dirs[j + 1] = vd;
        }
        if (fill_mode == AFW_FILL_EVEN_ODD) {
            for (k = 0; k + 1 < nx; k += 2) {
                int32_t x0 = (int32_t)ceilf(xs[k] - 0.5f);
                int32_t x1 = (int32_t)floorf(xs[k + 1] + 0.5f);
                int32_t x;
                if (x0 < s->cl) x0 = s->cl;
                if (x1 > s->cr) x1 = s->cr;
                for (x = x0; x < x1; x++) plot_px(s, x, y, argb);
            }
        } else {
            int32_t winding = 0;
            for (k = 0; k + 1 < nx; k++) {
                int32_t x0, x1, x;
                winding += dirs[k];
                if (winding == 0) continue;
                x0 = (int32_t)ceilf(xs[k] - 0.5f);
                x1 = (int32_t)floorf(xs[k + 1] + 0.5f);
                if (x0 < s->cl) x0 = s->cl;
                if (x1 > s->cr) x1 = s->cr;
                for (x = x0; x < x1; x++) plot_px(s, x, y, argb);
            }
        }
    }
    free(xs);
    free(dirs);
}

static sw_tex_t *find_tex(int32_t id) {
    int i;
    for (i = 0; i < g_ntex; i++) {
        if (g_tex[i].id == id) return &g_tex[i];
    }
    return NULL;
}

static int sw_init(int32_t width, int32_t height, void *native_hwnd, int headless) {
    (void)native_hwnd;
    (void)headless;
    g_fb = (uint32_t *)calloc((size_t)width * (size_t)height, sizeof(uint32_t));
    if (!g_fb) return -1;
    g_w = width;
    g_h = height;
    return 0;
}

static int sw_resize(int32_t width, int32_t height) {
    uint32_t *nb;
    if (width == g_w && height == g_h && g_fb) return 0;
    nb = (uint32_t *)calloc((size_t)width * (size_t)height, sizeof(uint32_t));
    if (!nb) return -1;
    free(g_fb);
    g_fb = nb;
    g_w = width;
    g_h = height;
    return 0;
}

static void sw_shutdown(void) {
    int i;
    free(g_fb);
    g_fb = NULL;
    g_w = g_h = 0;
    for (i = 0; i < g_ntex; i++) {
        free(g_tex[i].pixels);
        g_tex[i].pixels = NULL;
    }
    g_ntex = 0;
}

static int sw_set_font_dir(const char *dir_utf8) {
    (void)dir_utf8;
    return 0;
}

static int sw_register_font(const char *alias_utf8, const uint8_t *ttf_bytes, int32_t len) {
    (void)alias_utf8;
    (void)ttf_bytes;
    (void)len;
    return 0;
}

static int sw_upload_texture(int32_t tex_id, int32_t generation, int32_t w, int32_t h,
                             const uint32_t *argb_pixels) {
    sw_tex_t *t = find_tex(tex_id);
    size_t n = (size_t)w * (size_t)h;
    if (t && t->gen == generation && t->w == w && t->h == h) return 0;
    if (!t) {
        if (g_ntex < SW_MAX_TEX) {
            t = &g_tex[g_ntex++];
            memset(t, 0, sizeof *t);
        } else {
            /* Evict slot 0 */
            free(g_tex[0].pixels);
            memmove(&g_tex[0], &g_tex[1], (SW_MAX_TEX - 1) * sizeof(sw_tex_t));
            t = &g_tex[SW_MAX_TEX - 1];
            memset(t, 0, sizeof *t);
        }
    }
    free(t->pixels);
    t->pixels = (uint32_t *)malloc(n * sizeof(uint32_t));
    if (!t->pixels) { t->id = 0; return -1; }
    memcpy(t->pixels, argb_pixels, n * sizeof(uint32_t));
    t->id = tex_id;
    t->gen = generation;
    t->w = w;
    t->h = h;
    return 0;
}

static void sw_destroy_texture(int32_t tex_id) {
    int i;
    for (i = 0; i < g_ntex; i++) {
        if (g_tex[i].id == tex_id) {
            free(g_tex[i].pixels);
            memmove(&g_tex[i], &g_tex[i + 1], (size_t)(g_ntex - i - 1) * sizeof(sw_tex_t));
            g_ntex--;
            return;
        }
    }
}

static float sw_measure_text(const char *utf8, const char *family_utf8, float px_size,
                             int32_t weight, int32_t italic, float out_metrics4[4]) {
    float w;
    (void)family_utf8;
    (void)italic;
    if (out_metrics4) {
        out_metrics4[0] = -px_size * 1.0f;
        out_metrics4[1] = -px_size * 0.85f;
        out_metrics4[2] =  px_size * 0.20f;
        out_metrics4[3] =  px_size * 0.25f;
    }
    w = afw_host_measure_text_ttf(utf8, px_size, weight >= 600 ? 1 : 0);
    if (w >= 0.0f) return w;
    /* Portable fallback approximation (matches AfwFont 0.56 * px_size per UTF-8 codepoint) */
    {
        const unsigned char *p = (const unsigned char *)utf8;
        int count = 0;
        while (*p) {
            if ((*p & 0xC0u) != 0x80u) count++;
            p++;
        }
        return (float)count * px_size * 0.56f;
    }
}

static int sw_submit_frame(const int32_t *ops, int32_t nops,
                           const float *floats, int32_t nfloats,
                           const char *const *strings, int32_t nstrings,
                           int32_t width, int32_t height) {
    sw_state_t stack[SW_MAX_STACK];
    int sp = 0;
    int32_t oi = 0, fi = 0;
    (void)nfloats;
    (void)nstrings;

    if (width != g_w || height != g_h || !g_fb) {
        if (sw_resize(width, height) != 0) return -1;
    }

    stack[0].m00 = 1.0f; stack[0].m01 = 0.0f; stack[0].m02 = 0.0f;
    stack[0].m10 = 0.0f; stack[0].m11 = 1.0f; stack[0].m12 = 0.0f;
    stack[0].cl = 0; stack[0].ct = 0; stack[0].cr = g_w; stack[0].cb = g_h;
    stack[0].layer_alpha = 255;

    while (oi < nops) {
        sw_state_t *s = &stack[sp];
        int32_t op = ops[oi++];
        switch (op) {
        case AFW_OP_CLEAR: {
            uint32_t col = (uint32_t)ops[oi++];
            size_t total = (size_t)g_w * (size_t)g_h, k;
            for (k = 0; k < total; k++) g_fb[k] = col;
            break;
        }
        case AFW_OP_SAVE:
            if (sp + 1 < SW_MAX_STACK) {
                stack[sp + 1] = stack[sp];
                sp++;
            }
            break;
        case AFW_OP_SAVE_LAYER: {
            int32_t alpha = ops[oi++];
            float l = floats[fi++], t = floats[fi++], r = floats[fi++], b = floats[fi++];
            if (sp + 1 < SW_MAX_STACK) {
                stack[sp + 1] = stack[sp];
                sp++;
                s = &stack[sp];
                if (alpha < 0) alpha = 0;
                if (alpha > 255) alpha = 255;
                s->layer_alpha = (s->layer_alpha * alpha + 127) / 255;
                if (r > l && b > t) {
                    int32_t il = (int32_t)floorf(map_x(s, l, t));
                    int32_t it = (int32_t)floorf(map_y(s, l, t));
                    int32_t ir = (int32_t)ceilf(map_x(s, r, b));
                    int32_t ib = (int32_t)ceilf(map_y(s, r, b));
                    if (il > s->cl) s->cl = il;
                    if (it > s->ct) s->ct = it;
                    if (ir < s->cr) s->cr = ir;
                    if (ib < s->cb) s->cb = ib;
                }
            }
            break;
        }
        case AFW_OP_RESTORE:
            if (sp > 0) sp--;
            break;
        case AFW_OP_SET_MATRIX:
            s->m00 = floats[fi++]; s->m01 = floats[fi++]; s->m02 = floats[fi++];
            s->m10 = floats[fi++]; s->m11 = floats[fi++]; s->m12 = floats[fi++];
            break;
        case AFW_OP_CLIP_RECT: {
            float l = floats[fi++], t = floats[fi++], r = floats[fi++], b = floats[fi++];
            float x0 = map_x(s, l, t), y0 = map_y(s, l, t);
            float x1 = map_x(s, r, t), y1 = map_y(s, r, t);
            float x2 = map_x(s, r, b), y2 = map_y(s, r, b);
            float x3 = map_x(s, l, b), y3 = map_y(s, l, b);
            float minx = fminf(fminf(x0, x1), fminf(x2, x3));
            float maxx = fmaxf(fmaxf(x0, x1), fmaxf(x2, x3));
            float miny = fminf(fminf(y0, y1), fminf(y2, y3));
            float maxy = fmaxf(fmaxf(y0, y1), fmaxf(y2, y3));
            int32_t il = (int32_t)floorf(minx), it = (int32_t)floorf(miny);
            int32_t ir = (int32_t)ceilf(maxx),  ib = (int32_t)ceilf(maxy);
            if (il > s->cl) s->cl = il;
            if (it > s->ct) s->ct = it;
            if (ir < s->cr) s->cr = ir;
            if (ib < s->cb) s->cb = ib;
            break;
        }
        case AFW_OP_CLIP_PATH: {
            int32_t fill_mode = ops[oi++];
            int32_t ncmds = ops[oi++], k;
            float minx = 1e30f, miny = 1e30f, maxx = -1e30f, maxy = -1e30f;
            int has_pt = 0;
            (void)fill_mode;
            for (k = 0; k < ncmds; k++) {
                int32_t v = ops[oi++];
                if (v == AFW_PATH_MOVE || v == AFW_PATH_LINE) {
                    float px = floats[fi++], py = floats[fi++];
                    float mx = map_x(s, px, py), my = map_y(s, px, py);
                    if (mx < minx) minx = mx;
                    if (mx > maxx) maxx = mx;
                    if (my < miny) miny = my;
                    if (my > maxy) maxy = my;
                    has_pt = 1;
                }
            }
            if (has_pt) {
                int32_t il = (int32_t)floorf(minx), it = (int32_t)floorf(miny);
                int32_t ir = (int32_t)ceilf(maxx),  ib = (int32_t)ceilf(maxy);
                if (il > s->cl) s->cl = il;
                if (it > s->ct) s->ct = it;
                if (ir < s->cr) s->cr = ir;
                if (ib < s->cb) s->cb = ib;
            }
            break;
        }
        case AFW_OP_DRAW_RECT: {
            uint32_t col = mod_alpha((uint32_t)ops[oi++], s->layer_alpha);
            int32_t style = ops[oi++];
            float l = floats[fi++], t = floats[fi++], r = floats[fi++], b = floats[fi++];
            float sw = floats[fi++];
            if (style != AFW_STYLE_STROKE) {
                float ex0[4] = { map_x(s, l, t), map_x(s, r, t), map_x(s, r, b), map_x(s, l, b) };
                float ey0[4] = { map_y(s, l, t), map_y(s, r, t), map_y(s, r, b), map_y(s, l, b) };
                float ex1[4] = { ex0[1], ex0[2], ex0[3], ex0[0] };
                float ey1[4] = { ey0[1], ey0[2], ey0[3], ey0[0] };
                sw_fill_edges(s, ex0, ey0, ex1, ey1, 4, AFW_FILL_WINDING, col);
            }
            if (style == AFW_STYLE_STROKE || style == AFW_STYLE_FILL_AND_STROKE) {
                sw_draw_line_px(s, l, t, r, t, sw, col);
                sw_draw_line_px(s, r, t, r, b, sw, col);
                sw_draw_line_px(s, r, b, l, b, sw, col);
                sw_draw_line_px(s, l, b, l, t, sw, col);
            }
            break;
        }
        case AFW_OP_DRAW_RRECT: {
            uint32_t col = mod_alpha((uint32_t)ops[oi++], s->layer_alpha);
            int32_t style = ops[oi++];
            float l = floats[fi++], t = floats[fi++], r = floats[fi++], b = floats[fi++];
            float rx = floats[fi++], ry = floats[fi++], sw = floats[fi++];
            int32_t x0 = (int32_t)floorf(map_x(s, l, t) + 0.5f);
            int32_t y0 = (int32_t)floorf(map_y(s, l, t) + 0.5f);
            int32_t x1 = (int32_t)floorf(map_x(s, r, b) + 0.5f);
            int32_t y1 = (int32_t)floorf(map_y(s, r, b) + 0.5f);
            float rad = fminf(fminf(rx, ry), fminf((r - l) * 0.5f, (b - t) * 0.5f));
            int32_t ir = (int32_t)(rad + 0.5f);
            int32_t isw = (int32_t)(sw + 0.5f);
            int32_t x, y;
            if (x0 > x1) { int32_t tmp = x0; x0 = x1; x1 = tmp; }
            if (y0 > y1) { int32_t tmp = y0; y0 = y1; y1 = tmp; }
            if (ir < 0) ir = 0;
            if (isw < 1) isw = 1;
            {
                int32_t cx0 = x0 < s->cl ? s->cl : x0;
                int32_t cy0 = y0 < s->ct ? s->ct : y0;
                int32_t cx1 = x1 > s->cr ? s->cr : x1;
                int32_t cy1 = y1 > s->cb ? s->cb : y1;
                int32_t r2 = ir * ir;
                int32_t in_r = ir > isw ? (ir - isw) : 0;
                int32_t in_r2 = in_r * in_r;
                for (y = cy0; y < cy1; y++) {
                    int32_t dy = 0;
                    if (y < y0 + ir) dy = (y0 + ir) - y;
                    else if (y >= y1 - ir) dy = y - (y1 - ir - 1);
                    for (x = cx0; x < cx1; x++) {
                        int32_t dx = 0;
                        if (x < x0 + ir) dx = (x0 + ir) - x;
                        else if (x >= x1 - ir) dx = x - (x1 - ir - 1);
                        if (dx > 0 && dy > 0) {
                            int32_t d2 = dx * dx + dy * dy;
                            if (d2 > r2) continue;
                            if (style == AFW_STYLE_STROKE && d2 < in_r2) continue;
                        } else if (style == AFW_STYLE_STROKE) {
                            if (x >= x0 + isw && x < x1 - isw && y >= y0 + isw && y < y1 - isw) continue;
                        }
                        plot_px(s, x, y, col);
                    }
                }
            }
            break;
        }
        case AFW_OP_DRAW_OVAL: {
            uint32_t col = mod_alpha((uint32_t)ops[oi++], s->layer_alpha);
            int32_t style = ops[oi++];
            float l = floats[fi++], t = floats[fi++], r = floats[fi++], b = floats[fi++];
            float sw = floats[fi++];
            float cx = (l + r) * 0.5f, cy = (t + b) * 0.5f;
            float rx = fabsf(r - l) * 0.5f, ry = fabsf(b - t) * 0.5f;
            float ex0[32], ey0[32], ex1[32], ey1[32];
            int k;
            for (k = 0; k < 32; k++) {
                float a0 = (float)(2.0 * 3.14159265358979323846 * k / 32.0);
                float a1 = (float)(2.0 * 3.14159265358979323846 * ((k + 1) % 32) / 32.0);
                float px0 = cx + cosf(a0) * rx, py0 = cy + sinf(a0) * ry;
                float px1 = cx + cosf(a1) * rx, py1 = cy + sinf(a1) * ry;
                ex0[k] = map_x(s, px0, py0); ey0[k] = map_y(s, px0, py0);
                ex1[k] = map_x(s, px1, py1); ey1[k] = map_y(s, px1, py1);
                if (style == AFW_STYLE_STROKE || style == AFW_STYLE_FILL_AND_STROKE) {
                    sw_draw_line_px(s, px0, py0, px1, py1, sw, col);
                }
            }
            if (style != AFW_STYLE_STROKE) {
                sw_fill_edges(s, ex0, ey0, ex1, ey1, 32, AFW_FILL_WINDING, col);
            }
            break;
        }
        case AFW_OP_DRAW_LINE: {
            uint32_t col = mod_alpha((uint32_t)ops[oi++], s->layer_alpha);
            float x0 = floats[fi++], y0 = floats[fi++], x1 = floats[fi++], y1 = floats[fi++];
            float sw = floats[fi++];
            sw_draw_line_px(s, x0, y0, x1, y1, sw, col);
            break;
        }
        case AFW_OP_DRAW_PATH: {
            uint32_t col = mod_alpha((uint32_t)ops[oi++], s->layer_alpha);
            int32_t style = ops[oi++];
            int32_t fill_mode = ops[oi++];
            int32_t ncmds = ops[oi++];
            float sw = floats[fi++];
            int32_t cap = ncmds + 4, ne = 0, k;
            float *ex0 = NULL, *ey0 = NULL, *ex1 = NULL, *ey1 = NULL;
            float cx = 0.0f, cy = 0.0f, sx = 0.0f, sy = 0.0f;
            int has = 0;
            if (style != AFW_STYLE_STROKE && ncmds > 0) {
                ex0 = (float *)malloc((size_t)cap * sizeof(float));
                ey0 = (float *)malloc((size_t)cap * sizeof(float));
                ex1 = (float *)malloc((size_t)cap * sizeof(float));
                ey1 = (float *)malloc((size_t)cap * sizeof(float));
            }
            for (k = 0; k < ncmds; k++) {
                int32_t v = ops[oi++];
                if (v == AFW_PATH_MOVE) {
                    if (has && ex0 && (cx != sx || cy != sy) && ne < cap) {
                        ex0[ne] = map_x(s, cx, cy); ey0[ne] = map_y(s, cx, cy);
                        ex1[ne] = map_x(s, sx, sy); ey1[ne] = map_y(s, sx, sy);
                        ne++;
                    }
                    cx = sx = floats[fi++];
                    cy = sy = floats[fi++];
                    has = 1;
                } else if (v == AFW_PATH_LINE) {
                    float nx = floats[fi++], ny = floats[fi++];
                    if (has) {
                        if (ex0 && (cx != nx || cy != ny) && ne < cap) {
                            ex0[ne] = map_x(s, cx, cy); ey0[ne] = map_y(s, cx, cy);
                            ex1[ne] = map_x(s, nx, ny); ey1[ne] = map_y(s, nx, ny);
                            ne++;
                        }
                        if (style == AFW_STYLE_STROKE || style == AFW_STYLE_FILL_AND_STROKE) {
                            sw_draw_line_px(s, cx, cy, nx, ny, sw, col);
                        }
                    }
                    cx = nx; cy = ny;
                } else if (v == AFW_PATH_CLOSE) {
                    if (has) {
                        if (ex0 && (cx != sx || cy != sy) && ne < cap) {
                            ex0[ne] = map_x(s, cx, cy); ey0[ne] = map_y(s, cx, cy);
                            ex1[ne] = map_x(s, sx, sy); ey1[ne] = map_y(s, sx, sy);
                            ne++;
                        }
                        if (style == AFW_STYLE_STROKE || style == AFW_STYLE_FILL_AND_STROKE) {
                            sw_draw_line_px(s, cx, cy, sx, sy, sw, col);
                        }
                        cx = sx; cy = sy;
                    }
                }
            }
            if (has && ex0 && (cx != sx || cy != sy) && ne < cap) {
                ex0[ne] = map_x(s, cx, cy); ey0[ne] = map_y(s, cx, cy);
                ex1[ne] = map_x(s, sx, sy); ey1[ne] = map_y(s, sx, sy);
                ne++;
            }
            if (ex0 && ey0 && ex1 && ey1 && ne >= 2) {
                sw_fill_edges(s, ex0, ey0, ex1, ey1, ne, fill_mode, col);
            }
            free(ex0); free(ey0); free(ex1); free(ey1);
            break;
        }
        case AFW_OP_DRAW_GRADIENT_RRECT: {
            int32_t gtype = ops[oi++];
            int32_t nstops = ops[oi++];
            const int32_t *scols = &ops[oi];
            float l = floats[fi++], t = floats[fi++], r = floats[fi++], b = floats[fi++];
            float rx = floats[fi++], ry = floats[fi++];
            float gx0 = floats[fi++], gy0 = floats[fi++], gx1 = floats[fi++], gy1 = floats[fi++];
            const float *spos = &floats[fi];
            int32_t x0, y0, x1, y1, cx0, cy0, cx1, cy1, x, y;
            int is_oval = (rx < 0.0f);
            float rad = is_oval ? 0.0f : fminf(fminf(rx, ry), fminf((r - l) * 0.5f, (b - t) * 0.5f));
            int32_t ir = (int32_t)(rad + 0.5f);
            oi += nstops;
            fi += nstops;
            x0 = (int32_t)floorf(map_x(s, l, t) + 0.5f);
            y0 = (int32_t)floorf(map_y(s, l, t) + 0.5f);
            x1 = (int32_t)floorf(map_x(s, r, b) + 0.5f);
            y1 = (int32_t)floorf(map_y(s, r, b) + 0.5f);
            cx0 = x0 < s->cl ? s->cl : x0;
            cy0 = y0 < s->ct ? s->ct : y0;
            cx1 = x1 > s->cr ? s->cr : x1;
            cy1 = y1 > s->cb ? s->cb : y1;
            {
                float sgx0 = map_x(s, gx0, gy0), sgy0 = map_y(s, gx0, gy0);
                float sgx1 = map_x(s, gx1, gy1), sgy1 = map_y(s, gx1, gy1);
                float dgx = sgx1 - sgx0, dgy = sgy1 - sgy0;
                float len2 = dgx * dgx + dgy * dgy;
                float ocx = (float)(x0 + x1) * 0.5f, ocy = (float)(y0 + y1) * 0.5f;
                float orx = fmaxf(0.5f, (float)(x1 - x0) * 0.5f);
                float ory = fmaxf(0.5f, (float)(y1 - y0) * 0.5f);
                for (y = cy0; y < cy1; y++) {
                    for (x = cx0; x < cx1; x++) {
                        float gt = 0.0f;
                        uint32_t col;
                        if (is_oval) {
                            float nx = ((float)x + 0.5f - ocx) / orx;
                            float ny = ((float)y + 0.5f - ocy) / ory;
                            if (nx * nx + ny * ny > 1.0f) continue;
                        } else if (ir > 0) {
                            int32_t dx = 0, dy = 0;
                            if (x < x0 + ir) dx = (x0 + ir) - x;
                            else if (x >= x1 - ir) dx = x - (x1 - ir - 1);
                            if (y < y0 + ir) dy = (y0 + ir) - y;
                            else if (y >= y1 - ir) dy = y - (y1 - ir - 1);
                            if (dx > 0 && dy > 0 && dx * dx + dy * dy > ir * ir) continue;
                        }
                        if (gtype == AFW_GRAD_RADIAL) {
                            float rx_rad = fmaxf(1.0f, gx1);
                            float ry_rad = fmaxf(1.0f, gy1);
                            float dx = ((float)x + 0.5f - sgx0) / rx_rad;
                            float dy = ((float)y + 0.5f - sgy0) / ry_rad;
                            gt = sqrtf(dx * dx + dy * dy);
                        } else {
                            gt = (len2 > 1e-6f) ? (((float)x + 0.5f - sgx0) * dgx + ((float)y + 0.5f - sgy0) * dgy) / len2 : 0.0f;
                        }
                        col = mod_alpha(sample_stops(scols, spos, nstops, gt), s->layer_alpha);
                        plot_px(s, x, y, col);
                    }
                }
            }
            break;
        }
        case AFW_OP_DRAW_BITMAP: {
            int32_t tex_id = ops[oi++];
            int32_t alpha = (ops[oi++] * s->layer_alpha + 127) / 255;
            float sl = floats[fi++], st = floats[fi++], sr = floats[fi++], sb = floats[fi++];
            float dl = floats[fi++], dt = floats[fi++], dr = floats[fi++], db = floats[fi++];
            sw_tex_t *tex = find_tex(tex_id);
            if (tex && tex->pixels && alpha > 0 && dr > dl && db > dt && sr > sl && sb > st) {
                int32_t dx0 = (int32_t)floorf(map_x(s, dl, dt) + 0.5f);
                int32_t dy0 = (int32_t)floorf(map_y(s, dl, dt) + 0.5f);
                int32_t dx1 = (int32_t)floorf(map_x(s, dr, db) + 0.5f);
                int32_t dy1 = (int32_t)floorf(map_y(s, dr, db) + 0.5f);
                int32_t dw = dx1 - dx0, dh = dy1 - dy0;
                if (dw > 0 && dh > 0) {
                    int32_t x, y;
                    int32_t y0 = dy0 < s->ct ? s->ct : dy0;
                    int32_t y1 = dy1 > s->cb ? s->cb : dy1;
                    int32_t x0 = dx0 < s->cl ? s->cl : dx0;
                    int32_t x1 = dx1 > s->cr ? s->cr : dx1;
                    for (y = y0; y < y1; y++) {
                        int32_t sy = (int32_t)(st + ((float)(y - dy0) * (sb - st)) / (float)dh);
                        if (sy < 0 || sy >= tex->h) continue;
                        for (x = x0; x < x1; x++) {
                            int32_t sx = (int32_t)(sl + ((float)(x - dx0) * (sr - sl)) / (float)dw);
                            if (sx < 0 || sx >= tex->w) continue;
                            plot_px(s, x, y, mod_alpha(tex->pixels[(size_t)sy * (size_t)tex->w + (size_t)sx], alpha));
                        }
                    }
                }
            }
            break;
        }
        case AFW_OP_DRAW_TEXT: {
            int32_t tidx = ops[oi++];
            int32_t fidx = ops[oi++];
            uint32_t col = mod_alpha((uint32_t)ops[oi++], s->layer_alpha);
            int32_t weight = ops[oi++];
            int32_t flags = ops[oi++];
            float x = floats[fi++], base_y = floats[fi++], px_size = floats[fi++];
            const char *txt = (strings && tidx >= 0) ? strings[tidx] : NULL;
            const char *fam = (strings && fidx >= 0) ? strings[fidx] : NULL;
            if (txt && txt[0]) {
                float dx = map_x(s, x, base_y);
                float dy = map_y(s, x, base_y);
                int32_t align = flags & AFW_TEXT_ALIGN_MASK;
                int32_t clip4[4] = { s->cl, s->ct, s->cr, s->cb };
                if (align == AFW_TEXT_ALIGN_CENTER) {
                    dx -= sw_measure_text(txt, fam, px_size, weight, (flags & AFW_TEXT_ITALIC) != 0, NULL) * 0.5f;
                } else if (align == AFW_TEXT_ALIGN_RIGHT) {
                    dx -= sw_measure_text(txt, fam, px_size, weight, (flags & AFW_TEXT_ITALIC) != 0, NULL);
                }
                (void)afw_host_draw_text_ttf(g_fb, g_w, g_h, clip4, txt, dx, dy, px_size, col, weight >= 600 ? 1 : 0);
            }
            break;
        }
        default:
            return -1;
        }
    }

    afw_host_present(g_fb, g_w, g_h);
    return 0;
}

static int sw_read_pixels(uint32_t *out_argb, int32_t width, int32_t height) {
    if (!g_fb || !out_argb || width != g_w || height != g_h) return -1;
    memcpy(out_argb, g_fb, (size_t)width * (size_t)height * sizeof(uint32_t));
    return 0;
}

static void sw_on_paint(void) {}

static const afw_gfx_backend_t g_sw_backend = {
    "software",
    sw_init,
    sw_resize,
    sw_shutdown,
    sw_set_font_dir,
    sw_register_font,
    sw_upload_texture,
    sw_destroy_texture,
    sw_measure_text,
    sw_submit_frame,
    sw_read_pixels,
    sw_on_paint
};

const afw_gfx_backend_t *afw_gfx_sw_backend(void) {
    return &g_sw_backend;
}
