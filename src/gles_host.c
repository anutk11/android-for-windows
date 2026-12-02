/*
 * gles_host.c - Self-contained OpenGL ES 2.0 pipeline & software rasterizer
 * producing ARGB_8888 frames for Android GLSurfaceView & native GLESv2 code.
 */
#include "gles_host.h"

#include <math.h>
#include <stdlib.h>
#include <string.h>

#define MAX_GLES_CTX     16
#define MAX_GLES_SHADERS 64
#define MAX_GLES_PROGS   32
#define MAX_GLES_BUFS    128
#define MAX_GLES_TEXS    64
#define MAX_ATTRIBS      8

typedef struct {
    int   used;
    int   size;
    void *data;
} gles_buf;

typedef struct {
    int      used;
    int32_t  w, h;
    uint8_t *rgba;
} gles_tex;

typedef struct {
    int      enabled;
    int      size;
    uint32_t type;
    int      stride;
    uint32_t vbo;
    const void *ptr;
} gles_attrib;

typedef struct {
    int   used;
    float color[4];
    int   has_color;
    float mvp[16];
    int   has_mvp;
    int   pos_loc;
    int   col_loc;
} gles_prog;

typedef struct {
    int       used;
    int32_t   w, h;
    uint32_t *color_buf; /* ARGB_8888 top-down */
    float    *depth_buf;
    int32_t   vp_x, vp_y, vp_w, vp_h;
    float     clear_r, clear_g, clear_b, clear_a;
    int       depth_test;
    int       blend;
    uint32_t  cur_prog;
    uint32_t  bound_vbo;
    uint32_t  bound_ibo;
    uint32_t  bound_tex;
    gles_attrib attribs[MAX_ATTRIBS];
    gles_prog   progs[MAX_GLES_PROGS];
    gles_buf    bufs[MAX_GLES_BUFS];
    gles_tex    texs[MAX_GLES_TEXS];
    int         next_shader;
    uint32_t    last_err;
} gles_ctx;

static gles_ctx g_ctxs[MAX_GLES_CTX];
static int32_t  g_cur_ctx = 0;

static gles_ctx *cur_ctx(void) {
    if (g_cur_ctx <= 0 || g_cur_ctx > MAX_GLES_CTX) return NULL;
    gles_ctx *c = &g_ctxs[g_cur_ctx - 1];
    return c->used ? c : NULL;
}

static void mat4_identity(float m[16]) {
    memset(m, 0, 16 * sizeof(float));
    m[0] = m[5] = m[10] = m[15] = 1.0f;
}

static uint8_t clamp_u8(float v) {
    if (v <= 0.0f) return 0;
    if (v >= 1.0f) return 255;
    return (uint8_t)(v * 255.0f + 0.5f);
}

static uint32_t rgba_to_argb(float r, float g, float b, float a) {
    return ((uint32_t)clamp_u8(a) << 24) |
           ((uint32_t)clamp_u8(r) << 16) |
           ((uint32_t)clamp_u8(g) << 8)  |
           (uint32_t)clamp_u8(b);
}

static uint32_t blend_argb(uint32_t dst, uint32_t src) {
    uint32_t sa = (src >> 24) & 0xFFu;
    if (sa == 255u) return src;
    if (sa == 0u) return dst;
    uint32_t ia = 255u - sa;
    uint32_t r = (((src >> 16) & 0xFFu) * sa + ((dst >> 16) & 0xFFu) * ia) / 255u;
    uint32_t g = (((src >> 8)  & 0xFFu) * sa + ((dst >> 8)  & 0xFFu) * ia) / 255u;
    uint32_t b = ((src & 0xFFu) * sa + (dst & 0xFFu) * ia) / 255u;
    return 0xFF000000u | (r << 16) | (g << 8) | b;
}

SYSV int32_t afw_gles_create_surface(int32_t width, int32_t height) {
    int i;
    if (width < 1 || height < 1 || (uint64_t)width * (uint64_t)height > 16777216ULL)
        return -1;
    for (i = 0; i < MAX_GLES_CTX; i++) {
        if (!g_ctxs[i].used) {
            gles_ctx *c = &g_ctxs[i];
            size_t n = (size_t)width * (size_t)height;
            memset(c, 0, sizeof *c);
            c->color_buf = (uint32_t *)calloc(n, sizeof(uint32_t));
            c->depth_buf = (float *)malloc(n * sizeof(float));
            if (!c->color_buf || !c->depth_buf) {
                free(c->color_buf); free(c->depth_buf);
                memset(c, 0, sizeof *c);
                return -1;
            }
            for (size_t k = 0; k < n; k++) c->depth_buf[k] = 1.0f;
            c->used = 1;
            c->w = width; c->h = height;
            c->vp_w = width; c->vp_h = height;
            c->clear_a = 1.0f;
            c->next_shader = 1;
            g_cur_ctx = i + 1;
            return i + 1;
        }
    }
    return -1;
}

SYSV int32_t afw_gles_resize_surface(int32_t ctx, int32_t width, int32_t height) {
    gles_ctx *c;
    size_t n;
    uint32_t *nc;
    float *nd;
    if (ctx <= 0 || ctx > MAX_GLES_CTX || !g_ctxs[ctx - 1].used) return -1;
    if (width < 1 || height < 1 || (uint64_t)width * (uint64_t)height > 16777216ULL) return -1;
    c = &g_ctxs[ctx - 1];
    if (c->w == width && c->h == height) return 0;
    n = (size_t)width * (size_t)height;
    nc = (uint32_t *)calloc(n, sizeof(uint32_t));
    nd = (float *)malloc(n * sizeof(float));
    if (!nc || !nd) { free(nc); free(nd); return -1; }
    for (size_t k = 0; k < n; k++) nd[k] = 1.0f;
    free(c->color_buf); free(c->depth_buf);
    c->color_buf = nc; c->depth_buf = nd;
    c->w = width; c->h = height;
    c->vp_x = 0; c->vp_y = 0; c->vp_w = width; c->vp_h = height;
    return 0;
}

SYSV int32_t afw_gles_destroy_surface(int32_t ctx) {
    gles_ctx *c;
    int i;
    if (ctx <= 0 || ctx > MAX_GLES_CTX || !g_ctxs[ctx - 1].used) return -1;
    c = &g_ctxs[ctx - 1];
    free(c->color_buf);
    free(c->depth_buf);
    for (i = 0; i < MAX_GLES_BUFS; i++) free(c->bufs[i].data);
    for (i = 0; i < MAX_GLES_TEXS; i++) free(c->texs[i].rgba);
    memset(c, 0, sizeof *c);
    if (g_cur_ctx == ctx) g_cur_ctx = 0;
    return 0;
}

SYSV int32_t afw_gles_make_current(int32_t ctx) {
    if (ctx == 0) { g_cur_ctx = 0; return 0; }
    if (ctx <= 0 || ctx > MAX_GLES_CTX || !g_ctxs[ctx - 1].used) return -1;
    g_cur_ctx = ctx;
    return 0;
}

SYSV int32_t afw_gles_read_argb(int32_t ctx, uint32_t *argb_out, int32_t max_pixels) {
    gles_ctx *c;
    int32_t n;
    if (ctx <= 0 || ctx > MAX_GLES_CTX || !g_ctxs[ctx - 1].used || !argb_out) return -1;
    c = &g_ctxs[ctx - 1];
    n = c->w * c->h;
    if (n > max_pixels) n = max_pixels;
    memcpy(argb_out, c->color_buf, (size_t)n * 4u);
    return n;
}

SYSV void afw_gles_viewport(int32_t x, int32_t y, int32_t w, int32_t h) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    c->vp_x = x; c->vp_y = y;
    c->vp_w = w > 0 ? w : 1;
    c->vp_h = h > 0 ? h : 1;
}

SYSV void afw_gles_clear_color(float r, float g, float b, float a) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    c->clear_r = r; c->clear_g = g; c->clear_b = b; c->clear_a = a;
}

SYSV void afw_gles_clear(uint32_t mask) {
    gles_ctx *c = cur_ctx();
    size_t n, i;
    if (!c) return;
    n = (size_t)c->w * (size_t)c->h;
    if (mask & AFW_GL_COLOR_BUFFER_BIT) {
        uint32_t col = rgba_to_argb(c->clear_r, c->clear_g, c->clear_b, c->clear_a);
        for (i = 0; i < n; i++) c->color_buf[i] = col;
    }
    if (mask & AFW_GL_DEPTH_BUFFER_BIT) {
        for (i = 0; i < n; i++) c->depth_buf[i] = 1.0f;
    }
}

SYSV void afw_gles_enable(uint32_t cap) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (cap == AFW_GL_DEPTH_TEST) c->depth_test = 1;
    else if (cap == AFW_GL_BLEND) c->blend = 1;
}

SYSV void afw_gles_disable(uint32_t cap) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (cap == AFW_GL_DEPTH_TEST) c->depth_test = 0;
    else if (cap == AFW_GL_BLEND) c->blend = 0;
}

SYSV uint32_t afw_gles_create_shader(uint32_t type) {
    gles_ctx *c = cur_ctx();
    (void)type;
    if (!c) return 0;
    return (uint32_t)(c->next_shader++);
}

SYSV void afw_gles_shader_source(uint32_t shader, const char *src) { (void)shader; (void)src; }
SYSV void afw_gles_compile_shader(uint32_t shader) { (void)shader; }

SYSV uint32_t afw_gles_create_program(void) {
    gles_ctx *c = cur_ctx();
    int i;
    if (!c) return 0;
    for (i = 0; i < MAX_GLES_PROGS; i++) {
        if (!c->progs[i].used) {
            gles_prog *p = &c->progs[i];
            memset(p, 0, sizeof *p);
            p->used = 1;
            p->color[0] = p->color[1] = p->color[2] = p->color[3] = 1.0f;
            mat4_identity(p->mvp);
            p->pos_loc = 0;
            p->col_loc = 1;
            return (uint32_t)(i + 1);
        }
    }
    return 0;
}

SYSV void afw_gles_attach_shader(uint32_t prog, uint32_t shader) { (void)prog; (void)shader; }
SYSV void afw_gles_link_program(uint32_t prog) { (void)prog; }

SYSV void afw_gles_use_program(uint32_t prog) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    c->cur_prog = prog;
}

SYSV int32_t afw_gles_get_attrib_location(uint32_t prog, const char *name) {
    (void)prog;
    if (!name) return -1;
    if (strstr(name, "Col") || strstr(name, "col")) return 1;
    if (strstr(name, "Tex") || strstr(name, "tex") || strstr(name, "UV")) return 2;
    return 0; /* default position attribute */
}

SYSV int32_t afw_gles_get_uniform_location(uint32_t prog, const char *name) {
    (void)prog;
    if (!name) return -1;
    if (strstr(name, "Mat") || strstr(name, "mat") || strstr(name, "MVP") || strstr(name, "mvp")) return 1;
    return 0; /* default color uniform */
}

SYSV void afw_gles_uniform4f(int32_t loc, float x, float y, float z, float w) {
    gles_ctx *c = cur_ctx();
    if (!c || c->cur_prog == 0 || c->cur_prog > MAX_GLES_PROGS) return;
    if (loc == 0) {
        gles_prog *p = &c->progs[c->cur_prog - 1];
        p->color[0] = x; p->color[1] = y; p->color[2] = z; p->color[3] = w;
        p->has_color = 1;
    }
}

SYSV void afw_gles_uniform_matrix4fv(int32_t loc, int32_t count, int32_t transpose, const float *m) {
    gles_ctx *c = cur_ctx();
    (void)count;
    if (!c || !m || c->cur_prog == 0 || c->cur_prog > MAX_GLES_PROGS) return;
    if (loc == 1) {
        gles_prog *p = &c->progs[c->cur_prog - 1];
        if (!transpose) {
            memcpy(p->mvp, m, 16 * sizeof(float));
        } else {
            for (int r = 0; r < 4; r++)
                for (int col = 0; col < 4; col++)
                    p->mvp[col * 4 + r] = m[r * 4 + col];
        }
        p->has_mvp = 1;
    }
}

SYSV uint32_t afw_gles_gen_buffer(void) {
    gles_ctx *c = cur_ctx();
    int i;
    if (!c) return 0;
    for (i = 0; i < MAX_GLES_BUFS; i++) {
        if (!c->bufs[i].used) {
            c->bufs[i].used = 1;
            c->bufs[i].size = 0;
            c->bufs[i].data = NULL;
            return (uint32_t)(i + 1);
        }
    }
    return 0;
}

SYSV void afw_gles_bind_buffer(uint32_t target, uint32_t buf) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (target == AFW_GL_ARRAY_BUFFER) c->bound_vbo = buf;
    else if (target == AFW_GL_ELEMENT_ARRAY_BUFFER) c->bound_ibo = buf;
}

SYSV void afw_gles_buffer_data(uint32_t target, int32_t size, const void *data) {
    gles_ctx *c = cur_ctx();
    uint32_t id;
    gles_buf *b;
    if (!c || size <= 0) return;
    id = (target == AFW_GL_ELEMENT_ARRAY_BUFFER) ? c->bound_ibo : c->bound_vbo;
    if (id == 0 || id > MAX_GLES_BUFS || !c->bufs[id - 1].used) return;
    b = &c->bufs[id - 1];
    void *nb = realloc(b->data, (size_t)size);
    if (!nb) return;
    b->data = nb;
    b->size = size;
    if (data) memcpy(b->data, data, (size_t)size);
    else memset(b->data, 0, (size_t)size);
}

SYSV void afw_gles_vertex_attrib_pointer(uint32_t idx, int32_t size, uint32_t type,
                                         int32_t stride, const void *ptr) {
    gles_ctx *c = cur_ctx();
    if (!c || idx >= MAX_ATTRIBS) return;
    c->attribs[idx].size = size;
    c->attribs[idx].type = type;
    c->attribs[idx].stride = stride;
    c->attribs[idx].vbo = c->bound_vbo;
    c->attribs[idx].ptr = ptr;
}

SYSV void afw_gles_enable_vertex_attrib(uint32_t idx) {
    gles_ctx *c = cur_ctx();
    if (c && idx < MAX_ATTRIBS) c->attribs[idx].enabled = 1;
}

SYSV void afw_gles_disable_vertex_attrib(uint32_t idx) {
    gles_ctx *c = cur_ctx();
    if (c && idx < MAX_ATTRIBS) c->attribs[idx].enabled = 0;
}

SYSV uint32_t afw_gles_gen_texture(void) {
    gles_ctx *c = cur_ctx();
    int i;
    if (!c) return 0;
    for (i = 0; i < MAX_GLES_TEXS; i++) {
        if (!c->texs[i].used) {
            c->texs[i].used = 1;
            c->texs[i].w = 0;
            c->texs[i].h = 0;
            c->texs[i].rgba = NULL;
            return (uint32_t)(i + 1);
        }
    }
    return 0;
}

SYSV void afw_gles_bind_texture(uint32_t target, uint32_t tex) {
    gles_ctx *c = cur_ctx();
    if (!c || target != AFW_GL_TEXTURE_2D) return;
    c->bound_tex = tex;
}

SYSV void afw_gles_tex_image_2d(uint32_t target, int32_t width, int32_t height, const uint8_t *rgba) {
    gles_ctx *c = cur_ctx();
    gles_tex *t;
    size_t sz;
    uint8_t *nb;
    if (!c || target != AFW_GL_TEXTURE_2D) return;
    if (width <= 0 || height <= 0 || width > 4096 || height > 4096) return;
    if (c->bound_tex == 0 || c->bound_tex > MAX_GLES_TEXS || !c->texs[c->bound_tex - 1].used) return;
    t = &c->texs[c->bound_tex - 1];
    sz = (size_t)width * (size_t)height * 4u;
    nb = (uint8_t *)malloc(sz);
    if (!nb) return;
    if (rgba) memcpy(nb, rgba, sz);
    else memset(nb, 0xFF, sz);
    free(t->rgba);
    t->rgba = nb;
    t->w = width;
    t->h = height;
}

typedef struct {
    float sx, sy, sz;
    float r, g, b, a;
    float u, v;
    int   has_uv;
} vtx_out;

static int fetch_attrib_vec4(const gles_ctx *c, int attr_idx, int vert_idx, float out[4]) {
    const gles_attrib *a = &c->attribs[attr_idx];
    const uint8_t *base = NULL;
    int stride, ncomp, off = 0, avail = 0x7fffffff;
    if (!a->enabled || a->size < 1 || a->size > 4) return 0;
    ncomp = a->size;
    stride = a->stride > 0 ? a->stride : (ncomp * 4);
    if (a->vbo > 0 && a->vbo <= MAX_GLES_BUFS && c->bufs[a->vbo - 1].used && c->bufs[a->vbo - 1].data) {
        base = (const uint8_t *)c->bufs[a->vbo - 1].data;
        off = (int)(uintptr_t)a->ptr;
        avail = c->bufs[a->vbo - 1].size;
    } else if (a->ptr) {
        base = (const uint8_t *)a->ptr;
    } else {
        return 0;
    }
    int pos = off + vert_idx * stride;
    if (pos < 0 || pos + ncomp * 4 > avail) return 0;
    out[0] = 0.0f; out[1] = 0.0f; out[2] = 0.0f; out[3] = 1.0f;
    memcpy(out, base + pos, (size_t)ncomp * 4u);
    return 1;
}

static vtx_out shade_vertex(const gles_ctx *c, int vidx) {
    vtx_out v;
    float p[4] = { 0, 0, 0, 1 };
    float t[4];
    float col[4] = { 1, 1, 1, 1 };
    float uv[4] = { 0, 0, 0, 0 };
    const gles_prog *pr = (c->cur_prog > 0 && c->cur_prog <= MAX_GLES_PROGS && c->progs[c->cur_prog - 1].used)
                          ? &c->progs[c->cur_prog - 1] : NULL;
    (void)fetch_attrib_vec4(c, 0, vidx, p);
    if (pr && pr->has_mvp) {
        const float *m = pr->mvp;
        t[0] = m[0]*p[0] + m[4]*p[1] + m[8]*p[2]  + m[12]*p[3];
        t[1] = m[1]*p[0] + m[5]*p[1] + m[9]*p[2]  + m[13]*p[3];
        t[2] = m[2]*p[0] + m[6]*p[1] + m[10]*p[2] + m[14]*p[3];
        t[3] = m[3]*p[0] + m[7]*p[1] + m[11]*p[2] + m[15]*p[3];
    } else {
        memcpy(t, p, sizeof t);
    }
    float invw = (fabsf(t[3]) > 1e-6f) ? (1.0f / t[3]) : 1.0f;
    float nx = t[0] * invw, ny = t[1] * invw, nz = t[2] * invw;
    /* NDC [-1..1] -> top-down framebuffer pixels */
    v.sx = c->vp_x + (nx * 0.5f + 0.5f) * c->vp_w;
    v.sy = (float)c->h - (c->vp_y + (ny * 0.5f + 0.5f) * c->vp_h);
    v.sz = nz * 0.5f + 0.5f;

    if (fetch_attrib_vec4(c, 1, vidx, col)) {
        v.r = col[0]; v.g = col[1]; v.b = col[2]; v.a = col[3];
    } else if (pr && pr->has_color) {
        v.r = pr->color[0]; v.g = pr->color[1]; v.b = pr->color[2]; v.a = pr->color[3];
    } else {
        v.r = 1.0f; v.g = 1.0f; v.b = 1.0f; v.a = 1.0f;
    }
    v.has_uv = fetch_attrib_vec4(c, 2, vidx, uv);
    v.u = uv[0];
    v.v = uv[1];
    return v;
}

static float edge_fn(float ax, float ay, float bx, float by, float px, float py) {
    return (px - ax) * (by - ay) - (py - ay) * (bx - ax);
}

static void raster_tri(gles_ctx *c, vtx_out v0, vtx_out v1, vtx_out v2) {
    float area = edge_fn(v0.sx, v0.sy, v1.sx, v1.sy, v2.sx, v2.sy);
    if (fabsf(area) < 1e-4f) return;
    if (area < 0.0f) { vtx_out tmp = v1; v1 = v2; v2 = tmp; area = -area; }
    float inv_area = 1.0f / area;

    const gles_tex *tex = NULL;
    if (v0.has_uv && c->bound_tex > 0 && c->bound_tex <= MAX_GLES_TEXS &&
        c->texs[c->bound_tex - 1].used && c->texs[c->bound_tex - 1].rgba &&
        c->texs[c->bound_tex - 1].w > 0 && c->texs[c->bound_tex - 1].h > 0) {
        tex = &c->texs[c->bound_tex - 1];
    }

    int x0 = (int)floorf(fminf(v0.sx, fminf(v1.sx, v2.sx)));
    int y0 = (int)floorf(fminf(v0.sy, fminf(v1.sy, v2.sy)));
    int x1 = (int)ceilf(fmaxf(v0.sx, fmaxf(v1.sx, v2.sx)));
    int y1 = (int)ceilf(fmaxf(v0.sy, fmaxf(v1.sy, v2.sy)));
    if (x0 < 0) x0 = 0;
    if (y0 < 0) y0 = 0;
    if (x1 > c->w) x1 = c->w;
    if (y1 > c->h) y1 = c->h;

    for (int y = y0; y < y1; y++) {
        float py = (float)y + 0.5f;
        int row = y * c->w;
        for (int x = x0; x < x1; x++) {
            float px = (float)x + 0.5f;
            float w0 = edge_fn(v1.sx, v1.sy, v2.sx, v2.sy, px, py);
            float w1 = edge_fn(v2.sx, v2.sy, v0.sx, v0.sy, px, py);
            float w2 = edge_fn(v0.sx, v0.sy, v1.sx, v1.sy, px, py);
            if (w0 < 0.0f || w1 < 0.0f || w2 < 0.0f) continue;
            w0 *= inv_area; w1 *= inv_area; w2 *= inv_area;
            float z = w0 * v0.sz + w1 * v1.sz + w2 * v2.sz;
            if (c->depth_test) {
                if (z >= c->depth_buf[row + x]) continue;
                c->depth_buf[row + x] = z;
            }
            float cr = w0 * v0.r + w1 * v1.r + w2 * v2.r;
            float cg = w0 * v0.g + w1 * v1.g + w2 * v2.g;
            float cb = w0 * v0.b + w1 * v1.b + w2 * v2.b;
            float ca = w0 * v0.a + w1 * v1.a + w2 * v2.a;
            if (tex) {
                float fu = w0 * v0.u + w1 * v1.u + w2 * v2.u;
                float fv = w0 * v0.v + w1 * v1.v + w2 * v2.v;
                if (fu < 0.0f) fu = 0.0f; else if (fu > 1.0f) fu = 1.0f;
                if (fv < 0.0f) fv = 0.0f; else if (fv > 1.0f) fv = 1.0f;
                int tx = (int)(fu * (float)(tex->w - 1) + 0.5f);
                int ty = (int)(fv * (float)(tex->h - 1) + 0.5f);
                const uint8_t *tp = tex->rgba + ((size_t)ty * (size_t)tex->w + (size_t)tx) * 4u;
                cr *= (float)tp[0] * (1.0f / 255.0f);
                cg *= (float)tp[1] * (1.0f / 255.0f);
                cb *= (float)tp[2] * (1.0f / 255.0f);
                ca *= (float)tp[3] * (1.0f / 255.0f);
            }
            uint32_t col = rgba_to_argb(cr, cg, cb, ca);
            c->color_buf[row + x] = c->blend ? blend_argb(c->color_buf[row + x], col) : col;
        }
    }
}

SYSV void afw_gles_draw_arrays(uint32_t mode, int32_t first, int32_t count) {
    gles_ctx *c = cur_ctx();
    if (!c || count <= 0 || first < 0) return;
    if (mode == AFW_GL_TRIANGLES) {
        for (int32_t i = 0; i + 2 < count; i += 3) {
            raster_tri(c, shade_vertex(c, first + i),
                          shade_vertex(c, first + i + 1),
                          shade_vertex(c, first + i + 2));
        }
    } else if (mode == AFW_GL_TRIANGLE_STRIP) {
        for (int32_t i = 0; i + 2 < count; i++) {
            raster_tri(c, shade_vertex(c, first + i),
                          shade_vertex(c, first + i + 1),
                          shade_vertex(c, first + i + 2));
        }
    } else if (mode == AFW_GL_TRIANGLE_FAN) {
        vtx_out v0 = shade_vertex(c, first);
        for (int32_t i = 1; i + 1 < count; i++) {
            raster_tri(c, v0, shade_vertex(c, first + i), shade_vertex(c, first + i + 1));
        }
    }
}

SYSV void afw_gles_draw_elements(uint32_t mode, int32_t count, uint32_t type, const void *indices) {
    gles_ctx *c = cur_ctx();
    const uint8_t *base = NULL;
    int off = 0, avail = 0x7fffffff;
    int esz = (type == AFW_GL_UNSIGNED_SHORT) ? 2 : 1;
    if (!c || count <= 0) return;
    if (c->bound_ibo > 0 && c->bound_ibo <= MAX_GLES_BUFS && c->bufs[c->bound_ibo - 1].data) {
        base = (const uint8_t *)c->bufs[c->bound_ibo - 1].data;
        off = (int)(uintptr_t)indices;
        avail = c->bufs[c->bound_ibo - 1].size;
    } else if (indices) {
        base = (const uint8_t *)indices;
    } else {
        return;
    }
    if (off < 0) return;
    if (mode == AFW_GL_TRIANGLES) {
        for (int32_t i = 0; i + 2 < count; i += 3) {
            int i0, i1, i2;
            int need = off + (i + 3) * esz;
            if (need < 0 || need > avail) break;
            if (type == AFW_GL_UNSIGNED_SHORT) {
                uint16_t s0, s1, s2;
                memcpy(&s0, base + off + (i + 0) * 2, 2);
                memcpy(&s1, base + off + (i + 1) * 2, 2);
                memcpy(&s2, base + off + (i + 2) * 2, 2);
                i0 = s0; i1 = s1; i2 = s2;
            } else {
                i0 = base[off + i + 0];
                i1 = base[off + i + 1];
                i2 = base[off + i + 2];
            }
            raster_tri(c, shade_vertex(c, i0), shade_vertex(c, i1), shade_vertex(c, i2));
        }
    }
}

SYSV uint32_t afw_gles_get_error(void) {
    gles_ctx *c = cur_ctx();
    if (!c) return 0;
    uint32_t e = c->last_err;
    c->last_err = 0;
    return e;
}
