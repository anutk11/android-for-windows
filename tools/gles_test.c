/*
 * gles_test.c - Host unit tests for V2 Phase 7 src/gles_host.c:
 *   1. Strict lazy-load invariant (ANGLE never loaded before create_surface)
 *   2. Software GLES 2.0 backend: GLSL validation (positive & negative),
 *      attribute/uniform reflection, RGB triangle, textured quad, scissor,
 *      draw_elements, resource deletion, resize
 *   3. Full ANGLE EGL 1.5 + GLESv2 dispatch path: lazy activation, verbatim
 *      GLSL shader source/compile/link forwarding, draw forwarding, bottom-up
 *      GL_RGBA -> top-down ARGB_8888 vertical flip readback, pbuffer resize,
 *      clean destroy
 *   4. Negative fallback: eglInitialize failure & AFW_GLES_BACKEND=software
 */
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "../src/gles_host.h"

static int g_pass = 0, g_fail = 0;
static void check(const char *what, int ok) {
    if (ok) g_pass++;
    else { g_fail++; fprintf(stderr, "FAIL: %s\n", what); }
}

/* ---- Fake in-process ANGLE (EGL 1.5 + GLESv2) driver for deterministic CI testing ---- */
typedef struct {
    int egl_init_fail;
    int egl_init_calls;
    int egl_terminate_calls;
    int pbuffer_creates;
    int pbuffer_destroys;
    int ctx_creates;
    int ctx_destroys;
    int make_current_calls;
    int cur_w, cur_h;
    int shader_sources_seen;
    int compile_calls;
    int link_calls;
    int draw_arrays_calls;
    int draw_elements_calls;
    int read_pixels_calls;
    float last_u4[4];
    float last_mat4[16];
    char last_shader_src[256];
} fake_angle_state;

static fake_angle_state g_fa;
static int g_fake_dpy_tok = 1;
static int g_fake_cfg_tok = 2;
static int g_fake_ctx_tok = 3;
static int g_fake_surf_tok[32];

static void *AFW_GL_APIENTRY fa_eglGetDisplay(void *native_display) {
    (void)native_display;
    return &g_fake_dpy_tok;
}
static uint32_t AFW_GL_APIENTRY fa_eglInitialize(void *dpy, int32_t *maj, int32_t *min) {
    (void)dpy;
    g_fa.egl_init_calls++;
    if (g_fa.egl_init_fail) return 0;
    if (maj) *maj = 1;
    if (min) *min = 5;
    return 1;
}
static uint32_t AFW_GL_APIENTRY fa_eglBindAPI(uint32_t api) { (void)api; return 1; }
static uint32_t AFW_GL_APIENTRY fa_eglChooseConfig(void *dpy, const int32_t *attribs,
                                                   void **configs, int32_t config_size, int32_t *num_config) {
    (void)dpy; (void)attribs;
    if (configs && config_size >= 1) configs[0] = &g_fake_cfg_tok;
    if (num_config) *num_config = 1;
    return 1;
}
static void *AFW_GL_APIENTRY fa_eglCreatePbufferSurface(void *dpy, void *cfg, const int32_t *attribs) {
    int i;
    (void)dpy; (void)cfg;
    for (i = 0; attribs && attribs[i] != 0x3038; i += 2) {
        if (attribs[i] == 0x3057) g_fa.cur_w = attribs[i + 1];
        else if (attribs[i] == 0x3056) g_fa.cur_h = attribs[i + 1];
    }
    g_fa.pbuffer_creates++;
    return &g_fake_surf_tok[g_fa.pbuffer_creates & 31];
}
static void *AFW_GL_APIENTRY fa_eglCreateContext(void *dpy, void *cfg, void *share, const int32_t *attribs) {
    (void)dpy; (void)cfg; (void)share; (void)attribs;
    g_fa.ctx_creates++;
    return &g_fake_ctx_tok;
}
static uint32_t AFW_GL_APIENTRY fa_eglMakeCurrent(void *dpy, void *draw, void *read, void *ctx) {
    (void)dpy; (void)draw; (void)read; (void)ctx;
    g_fa.make_current_calls++;
    return 1;
}
static uint32_t AFW_GL_APIENTRY fa_eglDestroySurface(void *dpy, void *surf) {
    (void)dpy; (void)surf;
    g_fa.pbuffer_destroys++;
    return 1;
}
static uint32_t AFW_GL_APIENTRY fa_eglDestroyContext(void *dpy, void *ctx) {
    (void)dpy; (void)ctx;
    g_fa.ctx_destroys++;
    return 1;
}
static uint32_t AFW_GL_APIENTRY fa_eglTerminate(void *dpy) {
    (void)dpy;
    g_fa.egl_terminate_calls++;
    return 1;
}
static int32_t AFW_GL_APIENTRY fa_eglGetError(void) { return 0x3000; }

static void AFW_GL_APIENTRY fa_glViewport(int32_t x, int32_t y, int32_t w, int32_t h) {
    (void)x; (void)y; (void)w; (void)h;
}
static void AFW_GL_APIENTRY fa_glScissor(int32_t x, int32_t y, int32_t w, int32_t h) {
    (void)x; (void)y; (void)w; (void)h;
}
static void AFW_GL_APIENTRY fa_glClearColor(float r, float g, float b, float a) {
    (void)r; (void)g; (void)b; (void)a;
}
static void AFW_GL_APIENTRY fa_glClear(uint32_t mask) { (void)mask; }
static void AFW_GL_APIENTRY fa_glEnable(uint32_t cap) { (void)cap; }
static void AFW_GL_APIENTRY fa_glDisable(uint32_t cap) { (void)cap; }
static void AFW_GL_APIENTRY fa_glBlendFunc(uint32_t s, uint32_t d) { (void)s; (void)d; }
static uint32_t AFW_GL_APIENTRY fa_glCreateShader(uint32_t type) {
    return (type == AFW_GL_VERTEX_SHADER) ? 101u : 102u;
}
static void AFW_GL_APIENTRY fa_glShaderSource(uint32_t shader, int32_t count,
                                              const char *const *str, const int32_t *len) {
    (void)shader; (void)len;
    if (count > 0 && str && str[0]) {
        snprintf(g_fa.last_shader_src, sizeof g_fa.last_shader_src, "%s", str[0]);
        g_fa.shader_sources_seen++;
    }
}
static void AFW_GL_APIENTRY fa_glCompileShader(uint32_t shader) { (void)shader; g_fa.compile_calls++; }
static void AFW_GL_APIENTRY fa_glDeleteShader(uint32_t shader) { (void)shader; }
static void AFW_GL_APIENTRY fa_glGetShaderiv(uint32_t shader, uint32_t pname, int32_t *params) {
    (void)shader;
    if (params) *params = (pname == AFW_GL_COMPILE_STATUS) ? 1 : 0;
}
static void AFW_GL_APIENTRY fa_glGetShaderInfoLog(uint32_t shader, int32_t max_len, int32_t *len, char *log) {
    (void)shader;
    if (len) *len = 0;
    if (log && max_len > 0) log[0] = '\0';
}
static uint32_t AFW_GL_APIENTRY fa_glCreateProgram(void) { return 201u; }
static void AFW_GL_APIENTRY fa_glAttachShader(uint32_t prog, uint32_t shader) { (void)prog; (void)shader; }
static void AFW_GL_APIENTRY fa_glLinkProgram(uint32_t prog) { (void)prog; g_fa.link_calls++; }
static void AFW_GL_APIENTRY fa_glUseProgram(uint32_t prog) { (void)prog; }
static void AFW_GL_APIENTRY fa_glDeleteProgram(uint32_t prog) { (void)prog; }
static void AFW_GL_APIENTRY fa_glGetProgramiv(uint32_t prog, uint32_t pname, int32_t *params) {
    (void)prog;
    if (params) *params = (pname == AFW_GL_LINK_STATUS) ? 1 : 0;
}
static void AFW_GL_APIENTRY fa_glGetProgramInfoLog(uint32_t prog, int32_t max_len, int32_t *len, char *log) {
    (void)prog;
    if (len) *len = 0;
    if (log && max_len > 0) log[0] = '\0';
}
static int32_t AFW_GL_APIENTRY fa_glGetAttribLocation(uint32_t prog, const char *name) {
    (void)prog;
    return (name && strcmp(name, "aCustomPos") == 0) ? 7 : 0;
}
static int32_t AFW_GL_APIENTRY fa_glGetUniformLocation(uint32_t prog, const char *name) {
    (void)prog;
    return (name && strcmp(name, "uTint") == 0) ? 11 : 12;
}
static void AFW_GL_APIENTRY fa_glUniform1i(int32_t loc, int32_t v0) { (void)loc; (void)v0; }
static void AFW_GL_APIENTRY fa_glUniform1f(int32_t loc, float v0) { (void)loc; (void)v0; }
static void AFW_GL_APIENTRY fa_glUniform2f(int32_t loc, float v0, float v1) { (void)loc; (void)v0; (void)v1; }
static void AFW_GL_APIENTRY fa_glUniform3f(int32_t loc, float v0, float v1, float v2) {
    (void)loc; (void)v0; (void)v1; (void)v2;
}
static void AFW_GL_APIENTRY fa_glUniform4f(int32_t loc, float x, float y, float z, float w) {
    (void)loc;
    g_fa.last_u4[0] = x; g_fa.last_u4[1] = y; g_fa.last_u4[2] = z; g_fa.last_u4[3] = w;
}
static void AFW_GL_APIENTRY fa_glUniformMatrix4fv(int32_t loc, int32_t count, uint8_t tr, const float *m) {
    (void)loc; (void)count; (void)tr;
    if (m) memcpy(g_fa.last_mat4, m, 16 * sizeof(float));
}
static void AFW_GL_APIENTRY fa_glGenBuffers(int32_t n, uint32_t *b) { if (n > 0 && b) b[0] = 301u; }
static void AFW_GL_APIENTRY fa_glBindBuffer(uint32_t t, uint32_t b) { (void)t; (void)b; }
static void AFW_GL_APIENTRY fa_glBufferData(uint32_t t, ptrdiff_t s, const void *d, uint32_t u) {
    (void)t; (void)s; (void)d; (void)u;
}
static void AFW_GL_APIENTRY fa_glDeleteBuffers(int32_t n, const uint32_t *b) { (void)n; (void)b; }
static void AFW_GL_APIENTRY fa_glGenTextures(int32_t n, uint32_t *t) { if (n > 0 && t) t[0] = 401u; }
static void AFW_GL_APIENTRY fa_glActiveTexture(uint32_t u) { (void)u; }
static void AFW_GL_APIENTRY fa_glBindTexture(uint32_t t, uint32_t tex) { (void)t; (void)tex; }
static void AFW_GL_APIENTRY fa_glTexParameteri(uint32_t t, uint32_t p, int32_t v) { (void)t; (void)p; (void)v; }
static void AFW_GL_APIENTRY fa_glTexImage2D(uint32_t t, int32_t l, int32_t ifmt, int32_t w, int32_t h,
                                            int32_t b, uint32_t f, uint32_t ty, const void *p) {
    (void)t; (void)l; (void)ifmt; (void)w; (void)h; (void)b; (void)f; (void)ty; (void)p;
}
static void AFW_GL_APIENTRY fa_glDeleteTextures(int32_t n, const uint32_t *t) { (void)n; (void)t; }
static void AFW_GL_APIENTRY fa_glVertexAttribPointer(uint32_t i, int32_t s, uint32_t t, uint8_t norm,
                                                     int32_t st, const void *p) {
    (void)i; (void)s; (void)t; (void)norm; (void)st; (void)p;
}
static void AFW_GL_APIENTRY fa_glEnableVertexAttribArray(uint32_t i) { (void)i; }
static void AFW_GL_APIENTRY fa_glDisableVertexAttribArray(uint32_t i) { (void)i; }
static void AFW_GL_APIENTRY fa_glDrawArrays(uint32_t m, int32_t f, int32_t c) {
    (void)m; (void)f; (void)c;
    g_fa.draw_arrays_calls++;
}
static void AFW_GL_APIENTRY fa_glDrawElements(uint32_t m, int32_t c, uint32_t t, const void *idx) {
    (void)m; (void)c; (void)t; (void)idx;
    g_fa.draw_elements_calls++;
}
/* Writes deterministic bottom-up GL_RGBA pattern:
 * GL row y=0 (bottom) = RGBA(0x11, 0x22, 0x33, 0xFF)
 * GL row y=h-1 (top)  = RGBA(0xAA, 0xBB, 0xCC, 0xFF) */
static void AFW_GL_APIENTRY fa_glReadPixels(int32_t x, int32_t y, int32_t w, int32_t h,
                                            uint32_t fmt, uint32_t type, void *pixels) {
    uint8_t *p = (uint8_t *)pixels;
    int32_t r, c;
    (void)x; (void)y; (void)fmt; (void)type;
    g_fa.read_pixels_calls++;
    if (!p || w <= 0 || h <= 0) return;
    for (r = 0; r < h; r++) {
        uint8_t rv = (r == 0) ? 0x11u : (r == h - 1 ? 0xAAu : 0x55u);
        uint8_t gv = (r == 0) ? 0x22u : (r == h - 1 ? 0xBBu : 0x66u);
        uint8_t bv = (r == 0) ? 0x33u : (r == h - 1 ? 0xCCu : 0x77u);
        for (c = 0; c < w; c++) {
            size_t off = ((size_t)r * (size_t)w + (size_t)c) * 4u;
            p[off + 0] = rv;
            p[off + 1] = gv;
            p[off + 2] = bv;
            p[off + 3] = 0xFFu;
        }
    }
}
static void AFW_GL_APIENTRY fa_glFinish(void) {}
static uint32_t AFW_GL_APIENTRY fa_glGetError(void) { return 0; }
static const uint8_t *AFW_GL_APIENTRY fa_glGetString(uint32_t name) {
    if (name == AFW_GL_RENDERER) return (const uint8_t *)"ANGLE (Direct3D11 Mock)";
    return (const uint8_t *)"OpenGL ES 3.0 ANGLE";
}

static afw_angle_api make_fake_angle_api(void) {
    afw_angle_api a;
    memset(&a, 0, sizeof a);
    a.eglGetDisplay = fa_eglGetDisplay;
    a.eglInitialize = fa_eglInitialize;
    a.eglBindAPI = fa_eglBindAPI;
    a.eglChooseConfig = fa_eglChooseConfig;
    a.eglCreatePbufferSurface = fa_eglCreatePbufferSurface;
    a.eglCreateContext = fa_eglCreateContext;
    a.eglMakeCurrent = fa_eglMakeCurrent;
    a.eglDestroySurface = fa_eglDestroySurface;
    a.eglDestroyContext = fa_eglDestroyContext;
    a.eglTerminate = fa_eglTerminate;
    a.eglGetError = fa_eglGetError;
    a.glViewport = fa_glViewport;
    a.glScissor = fa_glScissor;
    a.glClearColor = fa_glClearColor;
    a.glClear = fa_glClear;
    a.glEnable = fa_glEnable;
    a.glDisable = fa_glDisable;
    a.glBlendFunc = fa_glBlendFunc;
    a.glCreateShader = fa_glCreateShader;
    a.glShaderSource = fa_glShaderSource;
    a.glCompileShader = fa_glCompileShader;
    a.glDeleteShader = fa_glDeleteShader;
    a.glGetShaderiv = fa_glGetShaderiv;
    a.glGetShaderInfoLog = fa_glGetShaderInfoLog;
    a.glCreateProgram = fa_glCreateProgram;
    a.glAttachShader = fa_glAttachShader;
    a.glLinkProgram = fa_glLinkProgram;
    a.glUseProgram = fa_glUseProgram;
    a.glDeleteProgram = fa_glDeleteProgram;
    a.glGetProgramiv = fa_glGetProgramiv;
    a.glGetProgramInfoLog = fa_glGetProgramInfoLog;
    a.glGetAttribLocation = fa_glGetAttribLocation;
    a.glGetUniformLocation = fa_glGetUniformLocation;
    a.glUniform1i = fa_glUniform1i;
    a.glUniform1f = fa_glUniform1f;
    a.glUniform2f = fa_glUniform2f;
    a.glUniform3f = fa_glUniform3f;
    a.glUniform4f = fa_glUniform4f;
    a.glUniformMatrix4fv = fa_glUniformMatrix4fv;
    a.glGenBuffers = fa_glGenBuffers;
    a.glBindBuffer = fa_glBindBuffer;
    a.glBufferData = fa_glBufferData;
    a.glDeleteBuffers = fa_glDeleteBuffers;
    a.glGenTextures = fa_glGenTextures;
    a.glActiveTexture = fa_glActiveTexture;
    a.glBindTexture = fa_glBindTexture;
    a.glTexParameteri = fa_glTexParameteri;
    a.glTexImage2D = fa_glTexImage2D;
    a.glDeleteTextures = fa_glDeleteTextures;
    a.glVertexAttribPointer = fa_glVertexAttribPointer;
    a.glEnableVertexAttribArray = fa_glEnableVertexAttribArray;
    a.glDisableVertexAttribArray = fa_glDisableVertexAttribArray;
    a.glDrawArrays = fa_glDrawArrays;
    a.glDrawElements = fa_glDrawElements;
    a.glReadPixels = fa_glReadPixels;
    a.glFinish = fa_glFinish;
    a.glGetError = fa_glGetError;
    a.glGetString = fa_glGetString;
    return a;
}

static void test_software_backend(void) {
    int32_t ctx;
    uint32_t fb[64 * 64];
    uint32_t vs, fs, prog, vbo, bad_vs, bad_prog;
    int32_t pos_loc, col_loc;
    char logbuf[128];
    const float verts[] = {
         0.0f,  0.8f, 0.0f,   1.0f, 0.0f, 0.0f, 1.0f,
        -0.8f, -0.8f, 0.0f,   0.0f, 1.0f, 0.0f, 1.0f,
         0.8f, -0.8f, 0.0f,   0.0f, 0.0f, 1.0f, 1.0f,
    };

    afw_gles_set_angle_override(NULL);
    afw_gles_set_backend_mode("software");

    ctx = afw_gles_create_surface(64, 64);
    check("software create_surface(64, 64) succeeds", ctx > 0);
    check("software backend active and ANGLE not loaded",
          strcmp(afw_gles_get_backend_name(), "software") == 0 && afw_gles_is_angle_loaded() == 0);

    afw_gles_viewport(0, 0, 64, 64);
    afw_gles_clear_color(0.1f, 0.2f, 0.3f, 1.0f);
    afw_gles_clear(AFW_GL_COLOR_BUFFER_BIT | AFW_GL_DEPTH_BUFFER_BIT);

    vs = afw_gles_create_shader(AFW_GL_VERTEX_SHADER);
    fs = afw_gles_create_shader(AFW_GL_FRAGMENT_SHADER);
    afw_gles_shader_source(vs, "attribute vec3 aPosition;\nattribute vec4 aColor;\nuniform mat4 uMvp;\nvoid main() { gl_Position = uMvp * vec4(aPosition, 1.0); }\n");
    afw_gles_shader_source(fs, "precision mediump float;\nuniform vec4 uColor;\nvoid main() { gl_FragColor = uColor; }\n");
    afw_gles_compile_shader(vs);
    afw_gles_compile_shader(fs);
    prog = afw_gles_create_program();
    check("valid GLSL shaders compile cleanly",
          vs > 0 && fs > 0 && prog > 0 &&
          afw_gles_get_shader_iv(vs, AFW_GL_COMPILE_STATUS) == 1 &&
          afw_gles_get_shader_iv(fs, AFW_GL_COMPILE_STATUS) == 1);
    afw_gles_attach_shader(prog, vs);
    afw_gles_attach_shader(prog, fs);
    afw_gles_link_program(prog);
    check("valid GLSL program links cleanly", afw_gles_get_program_iv(prog, AFW_GL_LINK_STATUS) == 1);
    afw_gles_use_program(prog);

    /* Negative GLSL validation test: unbalanced braces must fail compile & link */
    bad_vs = afw_gles_create_shader(AFW_GL_VERTEX_SHADER);
    afw_gles_shader_source(bad_vs, "void main() { gl_Position = vec4(0.0);");
    afw_gles_compile_shader(bad_vs);
    afw_gles_get_shader_info_log(bad_vs, logbuf, (int32_t)sizeof logbuf);
    bad_prog = afw_gles_create_program();
    afw_gles_attach_shader(bad_prog, bad_vs);
    afw_gles_link_program(bad_prog);
    check("broken GLSL shader fails compile with non-empty info log & fails program link",
          afw_gles_get_shader_iv(bad_vs, AFW_GL_COMPILE_STATUS) == 0 &&
          logbuf[0] != '\0' &&
          afw_gles_get_program_iv(bad_prog, AFW_GL_LINK_STATUS) == 0);
    afw_gles_delete_program(bad_prog);
    afw_gles_delete_shader(bad_vs);

    vbo = afw_gles_gen_buffer();
    check("VBO generated", vbo > 0);
    afw_gles_bind_buffer(AFW_GL_ARRAY_BUFFER, vbo);
    afw_gles_buffer_data(AFW_GL_ARRAY_BUFFER, (int32_t)sizeof(verts), verts);

    pos_loc = afw_gles_get_attrib_location(prog, "aPosition");
    col_loc = afw_gles_get_attrib_location(prog, "aColor");
    check("attrib & uniform locations resolved from GLSL decls",
          pos_loc == 0 && col_loc == 1 &&
          afw_gles_get_uniform_location(prog, "uMvp") == 1 &&
          afw_gles_get_uniform_location(prog, "uColor") == 0);

    afw_gles_enable_vertex_attrib((uint32_t)pos_loc);
    afw_gles_vertex_attrib_pointer((uint32_t)pos_loc, 3, AFW_GL_FLOAT, 7 * 4, (const void *)0);
    afw_gles_enable_vertex_attrib((uint32_t)col_loc);
    afw_gles_vertex_attrib_pointer((uint32_t)col_loc, 4, AFW_GL_FLOAT, 7 * 4, (const void *)(3 * 4));
    afw_gles_draw_arrays(AFW_GL_TRIANGLES, 0, 3);

    memset(fb, 0, sizeof fb);
    check("read_argb returns 4096 pixels", afw_gles_read_argb(ctx, fb, 64 * 64) == 64 * 64);

    {
        uint32_t corner = fb[0];
        uint32_t center = fb[32 * 64 + 32];
        int cr = (center >> 16) & 0xFF, cg = (center >> 8) & 0xFF, cb = center & 0xFF;
        check("corner pixel matches clear color", ((corner >> 16) & 0xFF) < 40 && (corner & 0xFF) > 60);
        check("center pixel shaded by RGB triangle", center != corner && cr > 40 && cg > 40 && cb > 40);
    }

    /* Textured quad test: 2x2 RGBA texture (left=red, right=blue) + indexed draw_elements */
    {
        uint32_t tex = afw_gles_gen_texture();
        static const uint8_t px2x2[16] = {
            255, 0, 0, 255,   0, 0, 255, 255,
            255, 0, 0, 255,   0, 0, 255, 255
        };
        static const float qpos[] = { -1,-1,0,  1,-1,0,  1,1,0,  -1,1,0 };
        static const float quv[]  = {  0, 0,    1, 0,    1,1,     0,1   };
        static const uint16_t idx[] = { 0, 1, 2, 0, 2, 3 };
        check("gen_texture returns non-zero id", tex > 0);
        afw_gles_bind_texture(AFW_GL_TEXTURE_2D, tex);
        afw_gles_tex_image_2d(AFW_GL_TEXTURE_2D, 2, 2, px2x2);
        afw_gles_bind_buffer(AFW_GL_ARRAY_BUFFER, 0);
        afw_gles_disable_vertex_attrib(1);
        afw_gles_uniform4f(0, 1.0f, 1.0f, 1.0f, 1.0f);
        afw_gles_vertex_attrib_pointer(0, 3, AFW_GL_FLOAT, 0, qpos);
        afw_gles_vertex_attrib_pointer(2, 2, AFW_GL_FLOAT, 0, quv);
        afw_gles_enable_vertex_attrib(0);
        afw_gles_enable_vertex_attrib(2);
        afw_gles_draw_elements(AFW_GL_TRIANGLES, 6, AFW_GL_UNSIGNED_SHORT, idx);
        afw_gles_read_argb(ctx, fb, 64 * 64);
        uint32_t left = fb[32 * 64 + 8];
        uint32_t right = fb[32 * 64 + 56];
        check("textured quad left pixel is red", ((left >> 16) & 0xFF) > 200 && (left & 0xFF) < 20);
        check("textured quad right pixel is blue", (right & 0xFF) > 200 && ((right >> 16) & 0xFF) < 20);
        afw_gles_delete_texture(tex);
    }

    afw_gles_delete_buffer(vbo);
    afw_gles_delete_program(prog);
    afw_gles_delete_shader(vs);
    afw_gles_delete_shader(fs);
    check("glGetError == 0", afw_gles_get_error() == 0);
    check("destroy_surface succeeds", afw_gles_destroy_surface(ctx) == 0);
}

static void test_angle_lazy_and_dispatch(void) {
    afw_angle_api api = make_fake_angle_api();
    uint32_t fb[32 * 16];
    float mat[16] = { 2,0,0,0, 0,3,0,0, 0,0,4,0, 0,0,0,1 };
    int32_t ctx;
    uint32_t vs, fs, prog;

    memset(&g_fa, 0, sizeof g_fa);
    afw_gles_set_backend_mode("auto");
    afw_gles_set_angle_override(&api);

    /* Strict lazy-load invariant: ANGLE MUST NOT be initialized before create_surface */
    check("ANGLE stays unloaded before first create_surface (strict lazy load)",
          afw_gles_is_angle_loaded() == 0 && g_fa.egl_init_calls == 0 &&
          strcmp(afw_gles_get_backend_name(), "none") == 0);

    ctx = afw_gles_create_surface(16, 8);
    check("ANGLE create_surface(16, 8) activates angle backend",
          ctx > 0 && afw_gles_is_angle_loaded() == 1 &&
          strcmp(afw_gles_get_backend_name(), "angle") == 0 &&
          g_fa.egl_init_calls == 1 && g_fa.pbuffer_creates == 1 &&
          g_fa.ctx_creates == 1 && g_fa.cur_w == 16 && g_fa.cur_h == 8);
    check("glGetString(GL_RENDERER) forwards to ANGLE",
          strstr(afw_gles_get_string(AFW_GL_RENDERER), "ANGLE") != NULL);

    /* Shader source, compile, link, locations, uniforms, draw calls forwarded verbatim */
    vs = afw_gles_create_shader(AFW_GL_VERTEX_SHADER);
    fs = afw_gles_create_shader(AFW_GL_FRAGMENT_SHADER);
    afw_gles_shader_source(vs, "attribute vec3 aCustomPos; void main() { gl_Position = vec4(aCustomPos, 1.0); }");
    afw_gles_shader_source(fs, "uniform vec4 uTint; void main() { gl_FragColor = uTint; }");
    afw_gles_compile_shader(vs);
    afw_gles_compile_shader(fs);
    prog = afw_gles_create_program();
    afw_gles_attach_shader(prog, vs);
    afw_gles_attach_shader(prog, fs);
    afw_gles_link_program(prog);
    afw_gles_use_program(prog);
    check("ANGLE receives verbatim GLSL source, compile, link, and custom locations",
          vs == 101u && fs == 102u && prog == 201u &&
          g_fa.shader_sources_seen == 2 && g_fa.compile_calls == 2 && g_fa.link_calls == 1 &&
          strstr(g_fa.last_shader_src, "uTint") != NULL &&
          afw_gles_get_attrib_location(prog, "aCustomPos") == 7 &&
          afw_gles_get_uniform_location(prog, "uTint") == 11);

    afw_gles_uniform4f(11, 0.25f, 0.5f, 0.75f, 1.0f);
    afw_gles_uniform_matrix4fv(12, 1, 0, mat);
    afw_gles_draw_arrays(AFW_GL_TRIANGLES, 0, 3);
    afw_gles_draw_elements(AFW_GL_TRIANGLES, 6, AFW_GL_UNSIGNED_SHORT, NULL);
    check("ANGLE receives uniform4f, matrix4fv, draw_arrays, and draw_elements",
          g_fa.last_u4[0] == 0.25f && g_fa.last_u4[2] == 0.75f &&
          g_fa.last_mat4[0] == 2.0f && g_fa.last_mat4[5] == 3.0f &&
          g_fa.draw_arrays_calls == 1 && g_fa.draw_elements_calls == 1);

    /* Readback must vertically flip bottom-left GL_RGBA -> top-down Android ARGB_8888 */
    memset(fb, 0, sizeof fb);
    check("ANGLE read_argb(16x8) returns 128 pixels with RGBA->ARGB + Y-flip",
          afw_gles_read_argb(ctx, fb, 128) == 128 &&
          g_fa.read_pixels_calls == 1 &&
          fb[0] == 0xFFAABBCCu &&            /* top Android row <- GL row h-1 */
          fb[7 * 16 + 0] == 0xFF112233u);    /* bottom Android row <- GL row 0 */

    /* Pbuffer resize must destroy old surface and allocate new 32x16 surface */
    check("ANGLE resize_surface(32, 16) recreates pbuffer and reads 512 flipped pixels",
          afw_gles_resize_surface(ctx, 32, 16) == 0 &&
          g_fa.pbuffer_creates == 2 && g_fa.pbuffer_destroys == 1 &&
          g_fa.cur_w == 32 && g_fa.cur_h == 16 &&
          afw_gles_read_argb(ctx, fb, 512) == 512 &&
          fb[0] == 0xFFAABBCCu && fb[15 * 32 + 31] == 0xFF112233u);

    check("ANGLE destroy_surface releases EGL surface & context",
          afw_gles_destroy_surface(ctx) == 0 &&
          g_fa.pbuffer_destroys == 2 && g_fa.ctx_destroys == 1);

    /* Negative test: failing eglInitialize falls back cleanly to software without crashing */
    memset(&g_fa, 0, sizeof g_fa);
    g_fa.egl_init_fail = 1;
    afw_gles_set_angle_override(&api);
    ctx = afw_gles_create_surface(16, 16);
    check("failing eglInitialize falls back cleanly to software backend",
          ctx > 0 && afw_gles_is_angle_loaded() == 0 &&
          strcmp(afw_gles_get_backend_name(), "software") == 0);
    afw_gles_clear_color(0.0f, 1.0f, 0.0f, 1.0f);
    afw_gles_clear(AFW_GL_COLOR_BUFFER_BIT);
    check("software fallback after ANGLE init failure renders valid green frame",
          afw_gles_read_argb(ctx, fb, 256) == 256 && fb[0] == 0xFF00FF00u);
    afw_gles_destroy_surface(ctx);

    /* Cleanup override & restore default auto mode */
    afw_gles_set_angle_override(NULL);
    afw_gles_set_backend_mode(NULL);
}

int main(void) {
    /* Strict lazy-load check at fresh process startup before ANY GLES call */
    check("process startup has ANGLE unloaded (lazy invariant)",
          afw_gles_is_angle_loaded() == 0 && strcmp(afw_gles_get_backend_name(), "none") == 0);

    test_software_backend();
    test_angle_lazy_and_dispatch();

    printf("gles_test: %d passed, %d failed\n", g_pass, g_fail);
    return g_fail ? 1 : 0;
}
