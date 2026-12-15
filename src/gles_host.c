/*
 * gles_host.c - V2 Phase 7 OpenGL ES 2.0 / 3.0 & EGL host renderer.
 *
 * Implements:
 *   1. Strictly lazy-loaded ANGLE backend (libEGL + libGLESv2 via dynamic
 *      loading ONLY on first afw_gles_create_surface(), zero link-time
 *      dependency, zero startup cost for non-GLES apps). Routes real GLSL
 *      shaders, programs, VBOs, textures, uniforms, and draw calls to ANGLE
 *      (Direct3D11 / Vulkan) and converts bottom-up GL_RGBA readback to
 *      top-down ARGB_8888 for Android GLSurfaceView.
 *   2. Deterministic software GLES 2.0 fallback when ANGLE DLLs/SOs are
 *      unavailable or AFW_GLES_BACKEND=software is selected, including real
 *      shader source storage, GLSL syntax validation, compile/link status &
 *      info logs, attribute/uniform reflection, MVP transform, depth test,
 *      alpha blend, and textured triangle rasterization.
 */
#if !defined(_WIN32) && !defined(_GNU_SOURCE)
#define _GNU_SOURCE
#endif

#include "gles_host.h"

#include <ctype.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#else
#include <dlfcn.h>
#endif

/* EGL constants (Khronos EGL 1.5 ABI) */
#define AFW_EGL_DEFAULT_DISPLAY        ((void *)0)
#define AFW_EGL_NO_DISPLAY             ((void *)0)
#define AFW_EGL_NO_CONTEXT             ((void *)0)
#define AFW_EGL_NO_SURFACE             ((void *)0)
#define AFW_EGL_NONE                   0x3038
#define AFW_EGL_ALPHA_SIZE             0x3021
#define AFW_EGL_BLUE_SIZE              0x3022
#define AFW_EGL_GREEN_SIZE             0x3023
#define AFW_EGL_RED_SIZE               0x3024
#define AFW_EGL_DEPTH_SIZE             0x3025
#define AFW_EGL_SURFACE_TYPE           0x3033
#define AFW_EGL_PBUFFER_BIT            0x0001
#define AFW_EGL_RENDERABLE_TYPE        0x3040
#define AFW_EGL_OPENGL_ES2_BIT         0x0004
#define AFW_EGL_HEIGHT                 0x3056
#define AFW_EGL_WIDTH                  0x3057
#define AFW_EGL_CONTEXT_CLIENT_VERSION 0x3098
#define AFW_EGL_OPENGL_ES_API          0x30A0

#define MAX_GLES_CTX       16
#define MAX_GLES_SHADERS   64
#define MAX_GLES_PROGS     32
#define MAX_GLES_BUFS      128
#define MAX_GLES_TEXS      64
#define MAX_ATTRIBS        8
#define MAX_SW_NAME_LEN    64
#define MAX_SW_DECLS       16
#define MAX_INFO_LOG_LEN   256
#define MAX_SHADER_SRC_LEN (256 * 1024)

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
    int      used;
    uint32_t type;
    char    *source;
    int      compiled;
    char     info_log[MAX_INFO_LOG_LEN];
} gles_shader;

typedef struct {
    char name[MAX_SW_NAME_LEN];
    int  slot;
} gles_sym;

typedef struct {
    int      used;
    uint32_t vs_id;
    uint32_t fs_id;
    int      linked;
    char     info_log[MAX_INFO_LOG_LEN];
    float    color[4];
    int      has_color;
    float    mvp[16];
    int      has_mvp;
    int      pos_loc;
    int      col_loc;
    int      tex_loc;
    gles_sym attribs[MAX_SW_DECLS];
    int      num_attribs;
    gles_sym uniforms[MAX_SW_DECLS];
    int      num_uniforms;
} gles_prog;

typedef struct {
    int       used;
    int       use_angle;
    int32_t   w, h;

    /* ANGLE / EGL state (used when use_angle == 1) */
    void     *egl_surface;
    void     *egl_context;
    uint8_t  *rgba_scratch;
    size_t    rgba_scratch_cap;

    /* Software fallback state (used when use_angle == 0) */
    uint32_t *color_buf; /* ARGB_8888 top-down */
    float    *depth_buf;
    int32_t   vp_x, vp_y, vp_w, vp_h;
    int       scissor_enabled;
    int32_t   sc_x, sc_y, sc_w, sc_h;
    float     clear_r, clear_g, clear_b, clear_a;
    int       depth_test;
    int       blend;
    uint32_t  cur_prog;
    uint32_t  bound_vbo;
    uint32_t  bound_ibo;
    uint32_t  bound_tex;
    gles_attrib attribs[MAX_ATTRIBS];
    gles_shader shaders[MAX_GLES_SHADERS];
    gles_prog   progs[MAX_GLES_PROGS];
    gles_buf    bufs[MAX_GLES_BUFS];
    gles_tex    texs[MAX_GLES_TEXS];
    uint32_t    last_err;
} gles_ctx;

/* ---- Global lazy-loaded ANGLE driver state ---- */
typedef struct {
    int            probed;
    int            available;
    int            from_override;
    afw_angle_api  api;
    void          *egl_display;
    void          *egl_config;
#if defined(_WIN32)
    HMODULE        mod_egl;
    HMODULE        mod_gles;
#else
    void          *mod_egl;
    void          *mod_gles;
#endif
} angle_state;

static angle_state g_angle;
static int         g_override_set = 0;
static afw_angle_api g_override_api;
static char        g_mode_override[32];
static char        g_active_backend[16] = "none";

static gles_ctx g_ctxs[MAX_GLES_CTX];
static int32_t  g_cur_ctx = 0;

static gles_ctx *cur_ctx(void) {
    if (g_cur_ctx <= 0 || g_cur_ctx > MAX_GLES_CTX) return NULL;
    gles_ctx *c = &g_ctxs[g_cur_ctx - 1];
    return c->used ? c : NULL;
}

static int want_software_only(void) {
    const char *m = g_mode_override[0] ? g_mode_override : getenv("AFW_GLES_BACKEND");
    if (!m || !m[0]) return 0;
    return strcmp(m, "software") == 0 || strcmp(m, "sw") == 0;
}

/* ---- Dynamic library symbol helpers (zero link-time dependency) ---- */
static int load_sym_ptr(void *lib, const char *name, void *dst_fn_ptr) {
    void *sym = NULL;
#if defined(_WIN32)
    FARPROC fp = GetProcAddress((HMODULE)lib, name);
    memcpy(&sym, &fp, sizeof sym);
#else
    sym = dlsym(lib, name);
#endif
    if (!sym) return 0;
    memcpy(dst_fn_ptr, &sym, sizeof sym);
    return 1;
}

#if defined(_WIN32)
static HMODULE try_load_win_dll(const char *dll_name) {
    char path[1024];
    const char *angle_dir = getenv("AFW_ANGLE_DIR");
    HMODULE h = NULL;
    if (angle_dir && angle_dir[0]) {
        int n = snprintf(path, sizeof path, "%s\\%s", angle_dir, dll_name);
        if (n > 0 && (size_t)n < sizeof path) {
            h = LoadLibraryA(path);
            if (h) return h;
        }
    }
    {
        char exe[1024];
        DWORD len = GetModuleFileNameA(NULL, exe, (DWORD)(sizeof exe - 1));
        if (len > 0 && len < sizeof exe - 1) {
            char *slash = strrchr(exe, '\\');
            if (slash) {
                *slash = '\0';
                int n = snprintf(path, sizeof path, "%s\\angle\\%s", exe, dll_name);
                if (n > 0 && (size_t)n < sizeof path) {
                    h = LoadLibraryA(path);
                    if (h) return h;
                }
                n = snprintf(path, sizeof path, "%s\\%s", exe, dll_name);
                if (n > 0 && (size_t)n < sizeof path) {
                    h = LoadLibraryA(path);
                    if (h) return h;
                }
            }
        }
    }
    return LoadLibraryA(dll_name);
}
#else
static void *try_load_posix_so(const char *so_name, const char *fallback_name) {
    char path[1024];
    const char *angle_dir = getenv("AFW_ANGLE_DIR");
    void *h = NULL;
    if (angle_dir && angle_dir[0]) {
        int n = snprintf(path, sizeof path, "%s/%s", angle_dir, so_name);
        if (n > 0 && (size_t)n < sizeof path) {
            h = dlopen(path, RTLD_NOW | RTLD_LOCAL);
            if (h) return h;
        }
    }
    h = dlopen(so_name, RTLD_NOW | RTLD_LOCAL);
    if (!h && fallback_name) h = dlopen(fallback_name, RTLD_NOW | RTLD_LOCAL);
    return h;
}
#endif

static void angle_unload_libs(void) {
    if (g_angle.egl_display && g_angle.api.eglTerminate) {
        g_angle.api.eglTerminate(g_angle.egl_display);
    }
    g_angle.egl_display = NULL;
    g_angle.egl_config = NULL;
#if defined(_WIN32)
    if (g_angle.mod_gles) { FreeLibrary(g_angle.mod_gles); g_angle.mod_gles = NULL; }
    if (g_angle.mod_egl)  { FreeLibrary(g_angle.mod_egl);  g_angle.mod_egl  = NULL; }
#else
    if (g_angle.mod_gles) { dlclose(g_angle.mod_gles); g_angle.mod_gles = NULL; }
    if (g_angle.mod_egl)  { dlclose(g_angle.mod_egl);  g_angle.mod_egl  = NULL; }
#endif
    memset(&g_angle.api, 0, sizeof g_angle.api);
    g_angle.available = 0;
    g_angle.from_override = 0;
}

static int angle_init_display(void) {
    static const int32_t cfg_attribs[] = {
        AFW_EGL_SURFACE_TYPE,    AFW_EGL_PBUFFER_BIT,
        AFW_EGL_RENDERABLE_TYPE, AFW_EGL_OPENGL_ES2_BIT,
        AFW_EGL_RED_SIZE,        8,
        AFW_EGL_GREEN_SIZE,      8,
        AFW_EGL_BLUE_SIZE,       8,
        AFW_EGL_ALPHA_SIZE,      8,
        AFW_EGL_DEPTH_SIZE,      24,
        AFW_EGL_NONE
    };
    int32_t maj = 0, min = 0, ncfg = 0;
    void *dpy;
    void *cfg = NULL;

    if (!g_angle.api.eglGetDisplay || !g_angle.api.eglInitialize ||
        !g_angle.api.eglChooseConfig || !g_angle.api.eglCreatePbufferSurface ||
        !g_angle.api.eglCreateContext || !g_angle.api.eglMakeCurrent ||
        !g_angle.api.eglDestroySurface || !g_angle.api.eglDestroyContext ||
        !g_angle.api.glViewport || !g_angle.api.glClearColor ||
        !g_angle.api.glClear || !g_angle.api.glReadPixels) {
        return 0;
    }

    dpy = g_angle.api.eglGetDisplay(AFW_EGL_DEFAULT_DISPLAY);
    if (!dpy) return 0;
    if (!g_angle.api.eglInitialize(dpy, &maj, &min)) return 0;
    if (g_angle.api.eglBindAPI) {
        (void)g_angle.api.eglBindAPI(AFW_EGL_OPENGL_ES_API);
    }
    if (!g_angle.api.eglChooseConfig(dpy, cfg_attribs, &cfg, 1, &ncfg) || ncfg < 1 || !cfg) {
        if (g_angle.api.eglTerminate) g_angle.api.eglTerminate(dpy);
        return 0;
    }
    g_angle.egl_display = dpy;
    g_angle.egl_config = cfg;
    return 1;
}

/*
 * Strictly lazy ANGLE probe: called ONLY from afw_gles_create_surface().
 * Never called at process startup or during 2D UI rendering.
 */
static int angle_lazy_ensure(void) {
    if (want_software_only()) {
        return 0;
    }
    if (g_angle.probed) {
        return g_angle.available;
    }
    g_angle.probed = 1;

    if (g_override_set) {
        g_angle.api = g_override_api;
        g_angle.from_override = 1;
        if (angle_init_display()) {
            g_angle.available = 1;
            return 1;
        }
        memset(&g_angle.api, 0, sizeof g_angle.api);
        g_angle.from_override = 0;
        g_angle.available = 0;
        return 0;
    }

#if defined(_WIN32)
    g_angle.mod_egl = try_load_win_dll("libEGL.dll");
    if (!g_angle.mod_egl) return 0;
    g_angle.mod_gles = try_load_win_dll("libGLESv2.dll");
    if (!g_angle.mod_gles) { angle_unload_libs(); return 0; }
#else
    /* On Linux only attempt ANGLE/EGL when explicitly requested via AFW_ANGLE_DIR or AFW_GLES_BACKEND=angle
     * so headless Linux CI doesn't depend on system Mesa drivers. */
    {
        const char *m = g_mode_override[0] ? g_mode_override : getenv("AFW_GLES_BACKEND");
        const char *dir = getenv("AFW_ANGLE_DIR");
        if ((!m || strcmp(m, "angle") != 0) && (!dir || !dir[0])) {
            return 0;
        }
    }
    g_angle.mod_egl = try_load_posix_so("libEGL.so.1", "libEGL.so");
    if (!g_angle.mod_egl) return 0;
    g_angle.mod_gles = try_load_posix_so("libGLESv2.so.2", "libGLESv2.so");
    if (!g_angle.mod_gles) { angle_unload_libs(); return 0; }
#endif

    {
        void *le = (void *)g_angle.mod_egl;
        void *lg = (void *)g_angle.mod_gles;
        int ok = 1;
        ok &= load_sym_ptr(le, "eglGetDisplay",           &g_angle.api.eglGetDisplay);
        ok &= load_sym_ptr(le, "eglInitialize",           &g_angle.api.eglInitialize);
        (void)load_sym_ptr(le, "eglBindAPI",              &g_angle.api.eglBindAPI);
        ok &= load_sym_ptr(le, "eglChooseConfig",         &g_angle.api.eglChooseConfig);
        ok &= load_sym_ptr(le, "eglCreatePbufferSurface", &g_angle.api.eglCreatePbufferSurface);
        ok &= load_sym_ptr(le, "eglCreateContext",        &g_angle.api.eglCreateContext);
        ok &= load_sym_ptr(le, "eglMakeCurrent",          &g_angle.api.eglMakeCurrent);
        ok &= load_sym_ptr(le, "eglDestroySurface",       &g_angle.api.eglDestroySurface);
        ok &= load_sym_ptr(le, "eglDestroyContext",       &g_angle.api.eglDestroyContext);
        (void)load_sym_ptr(le, "eglTerminate",            &g_angle.api.eglTerminate);
        (void)load_sym_ptr(le, "eglGetError",             &g_angle.api.eglGetError);

        ok &= load_sym_ptr(lg, "glViewport",                &g_angle.api.glViewport);
        (void)load_sym_ptr(lg, "glScissor",                 &g_angle.api.glScissor);
        ok &= load_sym_ptr(lg, "glClearColor",              &g_angle.api.glClearColor);
        ok &= load_sym_ptr(lg, "glClear",                   &g_angle.api.glClear);
        ok &= load_sym_ptr(lg, "glEnable",                  &g_angle.api.glEnable);
        ok &= load_sym_ptr(lg, "glDisable",                 &g_angle.api.glDisable);
        (void)load_sym_ptr(lg, "glBlendFunc",               &g_angle.api.glBlendFunc);
        ok &= load_sym_ptr(lg, "glCreateShader",            &g_angle.api.glCreateShader);
        ok &= load_sym_ptr(lg, "glShaderSource",            &g_angle.api.glShaderSource);
        ok &= load_sym_ptr(lg, "glCompileShader",           &g_angle.api.glCompileShader);
        (void)load_sym_ptr(lg, "glDeleteShader",            &g_angle.api.glDeleteShader);
        (void)load_sym_ptr(lg, "glGetShaderiv",             &g_angle.api.glGetShaderiv);
        (void)load_sym_ptr(lg, "glGetShaderInfoLog",        &g_angle.api.glGetShaderInfoLog);
        ok &= load_sym_ptr(lg, "glCreateProgram",           &g_angle.api.glCreateProgram);
        ok &= load_sym_ptr(lg, "glAttachShader",            &g_angle.api.glAttachShader);
        ok &= load_sym_ptr(lg, "glLinkProgram",             &g_angle.api.glLinkProgram);
        ok &= load_sym_ptr(lg, "glUseProgram",              &g_angle.api.glUseProgram);
        (void)load_sym_ptr(lg, "glDeleteProgram",           &g_angle.api.glDeleteProgram);
        (void)load_sym_ptr(lg, "glGetProgramiv",            &g_angle.api.glGetProgramiv);
        (void)load_sym_ptr(lg, "glGetProgramInfoLog",       &g_angle.api.glGetProgramInfoLog);
        ok &= load_sym_ptr(lg, "glGetAttribLocation",       &g_angle.api.glGetAttribLocation);
        ok &= load_sym_ptr(lg, "glGetUniformLocation",      &g_angle.api.glGetUniformLocation);
        (void)load_sym_ptr(lg, "glUniform1i",               &g_angle.api.glUniform1i);
        (void)load_sym_ptr(lg, "glUniform1f",               &g_angle.api.glUniform1f);
        (void)load_sym_ptr(lg, "glUniform2f",               &g_angle.api.glUniform2f);
        (void)load_sym_ptr(lg, "glUniform3f",               &g_angle.api.glUniform3f);
        ok &= load_sym_ptr(lg, "glUniform4f",               &g_angle.api.glUniform4f);
        ok &= load_sym_ptr(lg, "glUniformMatrix4fv",        &g_angle.api.glUniformMatrix4fv);
        ok &= load_sym_ptr(lg, "glGenBuffers",              &g_angle.api.glGenBuffers);
        ok &= load_sym_ptr(lg, "glBindBuffer",              &g_angle.api.glBindBuffer);
        ok &= load_sym_ptr(lg, "glBufferData",              &g_angle.api.glBufferData);
        (void)load_sym_ptr(lg, "glDeleteBuffers",           &g_angle.api.glDeleteBuffers);
        ok &= load_sym_ptr(lg, "glGenTextures",             &g_angle.api.glGenTextures);
        (void)load_sym_ptr(lg, "glActiveTexture",           &g_angle.api.glActiveTexture);
        ok &= load_sym_ptr(lg, "glBindTexture",             &g_angle.api.glBindTexture);
        (void)load_sym_ptr(lg, "glTexParameteri",           &g_angle.api.glTexParameteri);
        ok &= load_sym_ptr(lg, "glTexImage2D",              &g_angle.api.glTexImage2D);
        (void)load_sym_ptr(lg, "glDeleteTextures",          &g_angle.api.glDeleteTextures);
        ok &= load_sym_ptr(lg, "glVertexAttribPointer",     &g_angle.api.glVertexAttribPointer);
        ok &= load_sym_ptr(lg, "glEnableVertexAttribArray", &g_angle.api.glEnableVertexAttribArray);
        ok &= load_sym_ptr(lg, "glDisableVertexAttribArray",&g_angle.api.glDisableVertexAttribArray);
        ok &= load_sym_ptr(lg, "glDrawArrays",              &g_angle.api.glDrawArrays);
        ok &= load_sym_ptr(lg, "glDrawElements",            &g_angle.api.glDrawElements);
        ok &= load_sym_ptr(lg, "glReadPixels",              &g_angle.api.glReadPixels);
        (void)load_sym_ptr(lg, "glFinish",                  &g_angle.api.glFinish);
        ok &= load_sym_ptr(lg, "glGetError",                &g_angle.api.glGetError);
        (void)load_sym_ptr(lg, "glGetString",               &g_angle.api.glGetString);

        if (!ok || !angle_init_display()) {
            angle_unload_libs();
            return 0;
        }
    }
    g_angle.available = 1;
    return 1;
}

/* ---- Host test / config hooks ---- */
void afw_gles_set_angle_override(const afw_angle_api *override_api) {
    afw_gles_reset_backend_for_test();
    if (override_api) {
        g_override_api = *override_api;
        g_override_set = 1;
    } else {
        memset(&g_override_api, 0, sizeof g_override_api);
        g_override_set = 0;
    }
}

void afw_gles_set_backend_mode(const char *mode) {
    if (!mode || !mode[0]) {
        g_mode_override[0] = '\0';
    } else {
        snprintf(g_mode_override, sizeof g_mode_override, "%s", mode);
    }
}

void afw_gles_reset_backend_for_test(void) {
    int i;
    for (i = 0; i < MAX_GLES_CTX; i++) {
        if (g_ctxs[i].used) {
            afw_gles_destroy_surface(i + 1);
        }
    }
    angle_unload_libs();
    g_angle.probed = 0;
    g_cur_ctx = 0;
    snprintf(g_active_backend, sizeof g_active_backend, "%s", "none");
}

SYSV const char *afw_gles_get_backend_name(void) {
    return g_active_backend;
}

SYSV int32_t afw_gles_is_angle_loaded(void) {
    return g_angle.available ? 1 : 0;
}

SYSV const char *afw_gles_get_string(uint32_t name) {
    gles_ctx *c = cur_ctx();
    if (c && c->use_angle && g_angle.api.glGetString) {
        const uint8_t *s = g_angle.api.glGetString(name);
        if (s) return (const char *)s;
    }
    switch (name) {
        case AFW_GL_VENDOR:     return "Android for Windows";
        case AFW_GL_RENDERER:   return (c && c->use_angle) ? "ANGLE (OpenGL ES 2.0/3.0)" : "AFW Software GLES 2.0";
        case AFW_GL_VERSION:    return "OpenGL ES 2.0 AFW";
        case AFW_GL_EXTENSIONS: return "GL_OES_depth24 GL_OES_rgb8_rgba8 GL_OES_texture_npot";
        default:                return "";
    }
}

/* ---- Math & color helpers ---- */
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

/* ---- Software GLSL parser & validator ---- */
static int sw_validate_glsl(const char *src, char *log_out, size_t log_cap) {
    int depth = 0;
    const char *p;
    int has_main = 0;
    if (!src || !src[0]) {
        snprintf(log_out, log_cap, "ERROR: empty shader source");
        return 0;
    }
    for (p = src; *p; p++) {
        if (*p == '{') depth++;
        else if (*p == '}') {
            depth--;
            if (depth < 0) {
                snprintf(log_out, log_cap, "ERROR: unmatched '}' in GLSL source");
                return 0;
            }
        }
    }
    if (depth != 0) {
        snprintf(log_out, log_cap, "ERROR: unclosed '{' in GLSL source");
        return 0;
    }
    if (strstr(src, "main") != NULL && strchr(src, '{') != NULL) {
        has_main = 1;
    }
    if (!has_main) {
        snprintf(log_out, log_cap, "ERROR: missing main() entry point in GLSL source");
        return 0;
    }
    log_out[0] = '\0';
    return 1;
}

static int sw_classify_attrib_slot(const char *name, const char *type_tok, int fallback_idx) {
    if (strstr(name, "Col") || strstr(name, "col") || strstr(name, "Clr")) return 1;
    if (strstr(name, "Tex") || strstr(name, "tex") || strstr(name, "UV") || strstr(name, "uv") ||
        (type_tok && strcmp(type_tok, "vec2") == 0 && !strstr(name, "Pos") && !strstr(name, "pos"))) {
        return 2;
    }
    if (strstr(name, "Pos") || strstr(name, "pos") || strstr(name, "Vert") || strstr(name, "vert")) return 0;
    return fallback_idx < MAX_ATTRIBS ? fallback_idx : 0;
}

static int sw_classify_uniform_slot(const char *name, const char *type_tok) {
    if ((type_tok && strcmp(type_tok, "mat4") == 0) ||
        strstr(name, "Mat") || strstr(name, "mat") || strstr(name, "MVP") || strstr(name, "mvp")) {
        return 1;
    }
    if ((type_tok && strcmp(type_tok, "sampler2D") == 0) ||
        strstr(name, "Tex") || strstr(name, "tex") || strstr(name, "Sampler")) {
        return 2;
    }
    return 0;
}

static void sw_parse_decls(gles_prog *pr, const char *src) {
    const char *p = src;
    if (!src) return;
    while (*p) {
        while (*p && isspace((unsigned char)*p)) p++;
        if (p[0] == '/' && p[1] == '/') {
            while (*p && *p != '\n') p++;
            continue;
        }
        int is_attr = 0, is_unif = 0;
        if (strncmp(p, "attribute", 9) == 0 && isspace((unsigned char)p[9])) {
            is_attr = 1; p += 9;
        } else if (strncmp(p, "in", 2) == 0 && isspace((unsigned char)p[2])) {
            is_attr = 1; p += 2;
        } else if (strncmp(p, "uniform", 7) == 0 && isspace((unsigned char)p[7])) {
            is_unif = 1; p += 7;
        }
        if (is_attr || is_unif) {
            char tok1[MAX_SW_NAME_LEN] = {0};
            char tok2[MAX_SW_NAME_LEN] = {0};
            char tok3[MAX_SW_NAME_LEN] = {0};
            int k = 0;
            while (*p && isspace((unsigned char)*p)) p++;
            while (*p && (isalnum((unsigned char)*p) || *p == '_') && k < MAX_SW_NAME_LEN - 1) tok1[k++] = *p++;
            tok1[k] = '\0';
            /* Skip optional precision qualifier (lowp/mediump/highp) */
            if (strcmp(tok1, "lowp") == 0 || strcmp(tok1, "mediump") == 0 || strcmp(tok1, "highp") == 0) {
                k = 0;
                while (*p && isspace((unsigned char)*p)) p++;
                while (*p && (isalnum((unsigned char)*p) || *p == '_') && k < MAX_SW_NAME_LEN - 1) tok1[k++] = *p++;
                tok1[k] = '\0';
            }
            k = 0;
            while (*p && isspace((unsigned char)*p)) p++;
            while (*p && (isalnum((unsigned char)*p) || *p == '_') && k < MAX_SW_NAME_LEN - 1) tok2[k++] = *p++;
            tok2[k] = '\0';
            (void)tok3;
            if (tok1[0] && tok2[0]) {
                if (is_attr && pr->num_attribs < MAX_SW_DECLS) {
                    int dup = 0;
                    for (int i = 0; i < pr->num_attribs; i++) {
                        if (strcmp(pr->attribs[i].name, tok2) == 0) { dup = 1; break; }
                    }
                    if (!dup) {
                        snprintf(pr->attribs[pr->num_attribs].name, MAX_SW_NAME_LEN, "%s", tok2);
                        pr->attribs[pr->num_attribs].slot = sw_classify_attrib_slot(tok2, tok1, pr->num_attribs);
                        pr->num_attribs++;
                    }
                } else if (is_unif && pr->num_uniforms < MAX_SW_DECLS) {
                    int dup = 0;
                    for (int i = 0; i < pr->num_uniforms; i++) {
                        if (strcmp(pr->uniforms[i].name, tok2) == 0) { dup = 1; break; }
                    }
                    if (!dup) {
                        snprintf(pr->uniforms[pr->num_uniforms].name, MAX_SW_NAME_LEN, "%s", tok2);
                        pr->uniforms[pr->num_uniforms].slot = sw_classify_uniform_slot(tok2, tok1);
                        pr->num_uniforms++;
                    }
                }
            }
        }
        while (*p && *p != '\n' && *p != ';') p++;
        if (*p) p++;
    }
}

/* ---- Surface / Context lifecycle ---- */
static int angle_create_ctx_surface(gles_ctx *c, int32_t width, int32_t height) {
    int32_t pb_attribs[5];
    static const int32_t ctx_attribs[] = { AFW_EGL_CONTEXT_CLIENT_VERSION, 2, AFW_EGL_NONE };
    void *surf, *ctx;
    size_t scratch_sz = (size_t)width * (size_t)height * 4u;
    uint8_t *scratch;

    pb_attribs[0] = AFW_EGL_WIDTH;  pb_attribs[1] = width;
    pb_attribs[2] = AFW_EGL_HEIGHT; pb_attribs[3] = height;
    pb_attribs[4] = AFW_EGL_NONE;

    surf = g_angle.api.eglCreatePbufferSurface(g_angle.egl_display, g_angle.egl_config, pb_attribs);
    if (!surf) return 0;
    ctx = g_angle.api.eglCreateContext(g_angle.egl_display, g_angle.egl_config, AFW_EGL_NO_CONTEXT, ctx_attribs);
    if (!ctx) {
        g_angle.api.eglDestroySurface(g_angle.egl_display, surf);
        return 0;
    }
    if (!g_angle.api.eglMakeCurrent(g_angle.egl_display, surf, surf, ctx)) {
        g_angle.api.eglDestroyContext(g_angle.egl_display, ctx);
        g_angle.api.eglDestroySurface(g_angle.egl_display, surf);
        return 0;
    }
    scratch = (uint8_t *)malloc(scratch_sz);
    if (!scratch) {
        g_angle.api.eglMakeCurrent(g_angle.egl_display, AFW_EGL_NO_SURFACE, AFW_EGL_NO_SURFACE, AFW_EGL_NO_CONTEXT);
        g_angle.api.eglDestroyContext(g_angle.egl_display, ctx);
        g_angle.api.eglDestroySurface(g_angle.egl_display, surf);
        return 0;
    }
    c->use_angle = 1;
    c->egl_surface = surf;
    c->egl_context = ctx;
    c->rgba_scratch = scratch;
    c->rgba_scratch_cap = scratch_sz;
    c->w = width;
    c->h = height;
    g_angle.api.glViewport(0, 0, width, height);
    return 1;
}

SYSV int32_t afw_gles_create_surface(int32_t width, int32_t height) {
    int i;
    if (width < 1 || height < 1 || (uint64_t)width * (uint64_t)height > 16777216ULL)
        return -1;
    for (i = 0; i < MAX_GLES_CTX; i++) {
        if (!g_ctxs[i].used) {
            gles_ctx *c = &g_ctxs[i];
            memset(c, 0, sizeof *c);

            /* Phase 7: lazy-load ANGLE on first GLES surface creation */
            if (angle_lazy_ensure() && angle_create_ctx_surface(c, width, height)) {
                c->used = 1;
                g_cur_ctx = i + 1;
                snprintf(g_active_backend, sizeof g_active_backend, "%s", "angle");
                return i + 1;
            }

            /* Deterministic software GLES 2.0 fallback */
            {
                size_t n = (size_t)width * (size_t)height;
                c->color_buf = (uint32_t *)calloc(n, sizeof(uint32_t));
                c->depth_buf = (float *)malloc(n * sizeof(float));
                if (!c->color_buf || !c->depth_buf) {
                    free(c->color_buf); free(c->depth_buf);
                    memset(c, 0, sizeof *c);
                    return -1;
                }
                for (size_t k = 0; k < n; k++) c->depth_buf[k] = 1.0f;
                c->used = 1;
                c->use_angle = 0;
                c->w = width; c->h = height;
                c->vp_w = width; c->vp_h = height;
                c->sc_w = width; c->sc_h = height;
                c->clear_a = 1.0f;
                g_cur_ctx = i + 1;
                snprintf(g_active_backend, sizeof g_active_backend, "%s", "software");
                return i + 1;
            }
        }
    }
    return -1;
}

SYSV int32_t afw_gles_resize_surface(int32_t ctx, int32_t width, int32_t height) {
    gles_ctx *c;
    if (ctx <= 0 || ctx > MAX_GLES_CTX || !g_ctxs[ctx - 1].used) return -1;
    if (width < 1 || height < 1 || (uint64_t)width * (uint64_t)height > 16777216ULL) return -1;
    c = &g_ctxs[ctx - 1];
    if (c->w == width && c->h == height) return 0;

    if (c->use_angle) {
        int32_t pb_attribs[5];
        void *new_surf;
        size_t need = (size_t)width * (size_t)height * 4u;
        pb_attribs[0] = AFW_EGL_WIDTH;  pb_attribs[1] = width;
        pb_attribs[2] = AFW_EGL_HEIGHT; pb_attribs[3] = height;
        pb_attribs[4] = AFW_EGL_NONE;
        new_surf = g_angle.api.eglCreatePbufferSurface(g_angle.egl_display, g_angle.egl_config, pb_attribs);
        if (!new_surf) return -1;
        if (need > c->rgba_scratch_cap) {
            uint8_t *ns = (uint8_t *)realloc(c->rgba_scratch, need);
            if (!ns) {
                g_angle.api.eglDestroySurface(g_angle.egl_display, new_surf);
                return -1;
            }
            c->rgba_scratch = ns;
            c->rgba_scratch_cap = need;
        }
        if (g_cur_ctx == ctx) {
            if (!g_angle.api.eglMakeCurrent(g_angle.egl_display, new_surf, new_surf, c->egl_context)) {
                g_angle.api.eglDestroySurface(g_angle.egl_display, new_surf);
                return -1;
            }
            g_angle.api.glViewport(0, 0, width, height);
        }
        g_angle.api.eglDestroySurface(g_angle.egl_display, c->egl_surface);
        c->egl_surface = new_surf;
        c->w = width;
        c->h = height;
        return 0;
    }

    {
        size_t n = (size_t)width * (size_t)height;
        uint32_t *nc = (uint32_t *)calloc(n, sizeof(uint32_t));
        float *nd = (float *)malloc(n * sizeof(float));
        if (!nc || !nd) { free(nc); free(nd); return -1; }
        for (size_t k = 0; k < n; k++) nd[k] = 1.0f;
        free(c->color_buf); free(c->depth_buf);
        c->color_buf = nc; c->depth_buf = nd;
        c->w = width; c->h = height;
        c->vp_x = 0; c->vp_y = 0; c->vp_w = width; c->vp_h = height;
        c->sc_x = 0; c->sc_y = 0; c->sc_w = width; c->sc_h = height;
        return 0;
    }
}

SYSV int32_t afw_gles_destroy_surface(int32_t ctx) {
    gles_ctx *c;
    int i;
    if (ctx <= 0 || ctx > MAX_GLES_CTX || !g_ctxs[ctx - 1].used) return -1;
    c = &g_ctxs[ctx - 1];
    if (c->use_angle) {
        if (g_cur_ctx == ctx && g_angle.api.eglMakeCurrent) {
            g_angle.api.eglMakeCurrent(g_angle.egl_display, AFW_EGL_NO_SURFACE, AFW_EGL_NO_SURFACE, AFW_EGL_NO_CONTEXT);
        }
        if (c->egl_context && g_angle.api.eglDestroyContext) {
            g_angle.api.eglDestroyContext(g_angle.egl_display, c->egl_context);
        }
        if (c->egl_surface && g_angle.api.eglDestroySurface) {
            g_angle.api.eglDestroySurface(g_angle.egl_display, c->egl_surface);
        }
        free(c->rgba_scratch);
    } else {
        free(c->color_buf);
        free(c->depth_buf);
        for (i = 0; i < MAX_GLES_SHADERS; i++) free(c->shaders[i].source);
        for (i = 0; i < MAX_GLES_BUFS; i++) free(c->bufs[i].data);
        for (i = 0; i < MAX_GLES_TEXS; i++) free(c->texs[i].rgba);
    }
    memset(c, 0, sizeof *c);
    if (g_cur_ctx == ctx) g_cur_ctx = 0;
    return 0;
}

SYSV int32_t afw_gles_make_current(int32_t ctx) {
    if (ctx == 0) {
        gles_ctx *prev = cur_ctx();
        if (prev && prev->use_angle && g_angle.api.eglMakeCurrent) {
            g_angle.api.eglMakeCurrent(g_angle.egl_display, AFW_EGL_NO_SURFACE, AFW_EGL_NO_SURFACE, AFW_EGL_NO_CONTEXT);
        }
        g_cur_ctx = 0;
        return 0;
    }
    if (ctx <= 0 || ctx > MAX_GLES_CTX || !g_ctxs[ctx - 1].used) return -1;
    {
        gles_ctx *c = &g_ctxs[ctx - 1];
        if (c->use_angle) {
            if (!g_angle.api.eglMakeCurrent(g_angle.egl_display, c->egl_surface, c->egl_surface, c->egl_context)) {
                return -1;
            }
        }
        g_cur_ctx = ctx;
        return 0;
    }
}

SYSV int32_t afw_gles_read_argb(int32_t ctx, uint32_t *argb_out, int32_t max_pixels) {
    gles_ctx *c;
    int32_t total, n;
    if (ctx <= 0 || ctx > MAX_GLES_CTX || !g_ctxs[ctx - 1].used || !argb_out || max_pixels <= 0) return -1;
    c = &g_ctxs[ctx - 1];
    total = c->w * c->h;
    n = total < max_pixels ? total : max_pixels;

    if (c->use_angle) {
        int32_t y, x;
        if (!c->rgba_scratch) return -1;
        if (g_cur_ctx != ctx) {
            if (!g_angle.api.eglMakeCurrent(g_angle.egl_display, c->egl_surface, c->egl_surface, c->egl_context)) {
                return -1;
            }
            g_cur_ctx = ctx;
        }
        if (g_angle.api.glFinish) g_angle.api.glFinish();
        g_angle.api.glReadPixels(0, 0, c->w, c->h, AFW_GL_RGBA, AFW_GL_UNSIGNED_BYTE, c->rgba_scratch);
        /* OpenGL origin is bottom-left (RGBA); Android Canvas is top-down (ARGB_8888). */
        for (y = 0; y < c->h; y++) {
            int32_t src_y = c->h - 1 - y;
            const uint8_t *src_row = c->rgba_scratch + ((size_t)src_y * (size_t)c->w) * 4u;
            int32_t dst_row_off = y * c->w;
            if (dst_row_off >= n) break;
            for (x = 0; x < c->w && dst_row_off + x < n; x++) {
                uint32_t r = src_row[x * 4 + 0];
                uint32_t g = src_row[x * 4 + 1];
                uint32_t b = src_row[x * 4 + 2];
                uint32_t a = src_row[x * 4 + 3];
                argb_out[dst_row_off + x] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }
        return n;
    }

    memcpy(argb_out, c->color_buf, (size_t)n * 4u);
    return n;
}

/* ---- GLES 2.0 state & shader/program/buffer/texture calls ---- */
SYSV void afw_gles_viewport(int32_t x, int32_t y, int32_t w, int32_t h) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle) { g_angle.api.glViewport(x, y, w, h); return; }
    c->vp_x = x; c->vp_y = y;
    c->vp_w = w > 0 ? w : 1;
    c->vp_h = h > 0 ? h : 1;
}

SYSV void afw_gles_scissor(int32_t x, int32_t y, int32_t w, int32_t h) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle) {
        if (g_angle.api.glScissor) g_angle.api.glScissor(x, y, w, h);
        return;
    }
    c->sc_x = x; c->sc_y = y;
    c->sc_w = w > 0 ? w : 0;
    c->sc_h = h > 0 ? h : 0;
}

SYSV void afw_gles_clear_color(float r, float g, float b, float a) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle) { g_angle.api.glClearColor(r, g, b, a); return; }
    c->clear_r = r; c->clear_g = g; c->clear_b = b; c->clear_a = a;
}

SYSV void afw_gles_clear(uint32_t mask) {
    gles_ctx *c = cur_ctx();
    size_t n, i;
    if (!c) return;
    if (c->use_angle) { g_angle.api.glClear(mask); return; }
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
    if (c->use_angle) { g_angle.api.glEnable(cap); return; }
    if (cap == AFW_GL_DEPTH_TEST) c->depth_test = 1;
    else if (cap == AFW_GL_BLEND) c->blend = 1;
    else if (cap == AFW_GL_SCISSOR_TEST) c->scissor_enabled = 1;
}

SYSV void afw_gles_disable(uint32_t cap) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle) { g_angle.api.glDisable(cap); return; }
    if (cap == AFW_GL_DEPTH_TEST) c->depth_test = 0;
    else if (cap == AFW_GL_BLEND) c->blend = 0;
    else if (cap == AFW_GL_SCISSOR_TEST) c->scissor_enabled = 0;
}

SYSV void afw_gles_blend_func(uint32_t sfactor, uint32_t dfactor) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle && g_angle.api.glBlendFunc) {
        g_angle.api.glBlendFunc(sfactor, dfactor);
    }
}

SYSV uint32_t afw_gles_create_shader(uint32_t type) {
    gles_ctx *c = cur_ctx();
    int i;
    if (!c) return 0;
    if (c->use_angle) return g_angle.api.glCreateShader(type);
    if (type != AFW_GL_VERTEX_SHADER && type != AFW_GL_FRAGMENT_SHADER) {
        c->last_err = AFW_GL_INVALID_ENUM;
        return 0;
    }
    for (i = 0; i < MAX_GLES_SHADERS; i++) {
        if (!c->shaders[i].used) {
            memset(&c->shaders[i], 0, sizeof c->shaders[i]);
            c->shaders[i].used = 1;
            c->shaders[i].type = type;
            return (uint32_t)(i + 1);
        }
    }
    return 0;
}

SYSV void afw_gles_shader_source(uint32_t shader, const char *src) {
    gles_ctx *c = cur_ctx();
    size_t len;
    char *copy;
    if (!c || !src) return;
    if (c->use_angle) {
        const char *arr[1] = { src };
        g_angle.api.glShaderSource(shader, 1, arr, NULL);
        return;
    }
    if (shader == 0 || shader > MAX_GLES_SHADERS || !c->shaders[shader - 1].used) {
        c->last_err = AFW_GL_INVALID_VALUE;
        return;
    }
    len = strlen(src);
    if (len > MAX_SHADER_SRC_LEN) len = MAX_SHADER_SRC_LEN;
    copy = (char *)malloc(len + 1);
    if (!copy) return;
    memcpy(copy, src, len);
    copy[len] = '\0';
    free(c->shaders[shader - 1].source);
    c->shaders[shader - 1].source = copy;
}

SYSV void afw_gles_compile_shader(uint32_t shader) {
    gles_ctx *c = cur_ctx();
    gles_shader *sh;
    if (!c) return;
    if (c->use_angle) { g_angle.api.glCompileShader(shader); return; }
    if (shader == 0 || shader > MAX_GLES_SHADERS || !c->shaders[shader - 1].used) {
        c->last_err = AFW_GL_INVALID_VALUE;
        return;
    }
    sh = &c->shaders[shader - 1];
    sh->compiled = sw_validate_glsl(sh->source, sh->info_log, sizeof sh->info_log);
}

SYSV void afw_gles_delete_shader(uint32_t shader) {
    gles_ctx *c = cur_ctx();
    if (!c || shader == 0) return;
    if (c->use_angle) {
        if (g_angle.api.glDeleteShader) g_angle.api.glDeleteShader(shader);
        return;
    }
    if (shader <= MAX_GLES_SHADERS && c->shaders[shader - 1].used) {
        free(c->shaders[shader - 1].source);
        memset(&c->shaders[shader - 1], 0, sizeof c->shaders[shader - 1]);
    }
}

SYSV int32_t afw_gles_get_shader_iv(uint32_t shader, uint32_t pname) {
    gles_ctx *c = cur_ctx();
    if (!c || shader == 0) return 0;
    if (c->use_angle) {
        int32_t val = 0;
        if (g_angle.api.glGetShaderiv) g_angle.api.glGetShaderiv(shader, pname, &val);
        return val;
    }
    if (shader > MAX_GLES_SHADERS || !c->shaders[shader - 1].used) {
        c->last_err = AFW_GL_INVALID_VALUE;
        return 0;
    }
    if (pname == AFW_GL_COMPILE_STATUS) return c->shaders[shader - 1].compiled;
    if (pname == AFW_GL_INFO_LOG_LENGTH) return (int32_t)strlen(c->shaders[shader - 1].info_log) + 1;
    return 0;
}

SYSV int32_t afw_gles_get_shader_info_log(uint32_t shader, char *buf, int32_t buf_len) {
    gles_ctx *c = cur_ctx();
    if (!c || !buf || buf_len <= 0) return 0;
    buf[0] = '\0';
    if (c->use_angle) {
        int32_t out_len = 0;
        if (g_angle.api.glGetShaderInfoLog) {
            g_angle.api.glGetShaderInfoLog(shader, buf_len, &out_len, buf);
        }
        return out_len;
    }
    if (shader == 0 || shader > MAX_GLES_SHADERS || !c->shaders[shader - 1].used) return 0;
    return snprintf(buf, (size_t)buf_len, "%s", c->shaders[shader - 1].info_log);
}

SYSV uint32_t afw_gles_create_program(void) {
    gles_ctx *c = cur_ctx();
    int i;
    if (!c) return 0;
    if (c->use_angle) return g_angle.api.glCreateProgram();
    for (i = 0; i < MAX_GLES_PROGS; i++) {
        if (!c->progs[i].used) {
            gles_prog *p = &c->progs[i];
            memset(p, 0, sizeof *p);
            p->used = 1;
            p->color[0] = p->color[1] = p->color[2] = p->color[3] = 1.0f;
            mat4_identity(p->mvp);
            p->pos_loc = 0;
            p->col_loc = 1;
            p->tex_loc = 2;
            return (uint32_t)(i + 1);
        }
    }
    return 0;
}

SYSV void afw_gles_attach_shader(uint32_t prog, uint32_t shader) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle) { g_angle.api.glAttachShader(prog, shader); return; }
    if (prog == 0 || prog > MAX_GLES_PROGS || !c->progs[prog - 1].used) return;
    if (shader == 0 || shader > MAX_GLES_SHADERS || !c->shaders[shader - 1].used) return;
    if (c->shaders[shader - 1].type == AFW_GL_VERTEX_SHADER) {
        c->progs[prog - 1].vs_id = shader;
    } else if (c->shaders[shader - 1].type == AFW_GL_FRAGMENT_SHADER) {
        c->progs[prog - 1].fs_id = shader;
    }
}

SYSV void afw_gles_link_program(uint32_t prog) {
    gles_ctx *c = cur_ctx();
    gles_prog *p;
    if (!c) return;
    if (c->use_angle) { g_angle.api.glLinkProgram(prog); return; }
    if (prog == 0 || prog > MAX_GLES_PROGS || !c->progs[prog - 1].used) return;
    p = &c->progs[prog - 1];
    p->num_attribs = 0;
    p->num_uniforms = 0;
    p->info_log[0] = '\0';

    /* If shaders had explicit source attached, require them to have compiled cleanly. */
    if (p->vs_id > 0 && p->vs_id <= MAX_GLES_SHADERS && c->shaders[p->vs_id - 1].used) {
        gles_shader *vs = &c->shaders[p->vs_id - 1];
        if (vs->source && !vs->compiled) {
            p->linked = 0;
            snprintf(p->info_log, sizeof p->info_log, "LINK ERROR: vertex shader failed to compile");
            return;
        }
        sw_parse_decls(p, vs->source);
    }
    if (p->fs_id > 0 && p->fs_id <= MAX_GLES_SHADERS && c->shaders[p->fs_id - 1].used) {
        gles_shader *fs = &c->shaders[p->fs_id - 1];
        if (fs->source && !fs->compiled) {
            p->linked = 0;
            snprintf(p->info_log, sizeof p->info_log, "LINK ERROR: fragment shader failed to compile");
            return;
        }
        sw_parse_decls(p, fs->source);
    }
    p->linked = 1;
}

SYSV void afw_gles_use_program(uint32_t prog) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle) { g_angle.api.glUseProgram(prog); return; }
    c->cur_prog = prog;
}

SYSV void afw_gles_delete_program(uint32_t prog) {
    gles_ctx *c = cur_ctx();
    if (!c || prog == 0) return;
    if (c->use_angle) {
        if (g_angle.api.glDeleteProgram) g_angle.api.glDeleteProgram(prog);
        return;
    }
    if (prog <= MAX_GLES_PROGS && c->progs[prog - 1].used) {
        memset(&c->progs[prog - 1], 0, sizeof c->progs[prog - 1]);
        if (c->cur_prog == prog) c->cur_prog = 0;
    }
}

SYSV int32_t afw_gles_get_program_iv(uint32_t prog, uint32_t pname) {
    gles_ctx *c = cur_ctx();
    if (!c || prog == 0) return 0;
    if (c->use_angle) {
        int32_t val = 0;
        if (g_angle.api.glGetProgramiv) g_angle.api.glGetProgramiv(prog, pname, &val);
        return val;
    }
    if (prog > MAX_GLES_PROGS || !c->progs[prog - 1].used) {
        c->last_err = AFW_GL_INVALID_VALUE;
        return 0;
    }
    if (pname == AFW_GL_LINK_STATUS) return c->progs[prog - 1].linked;
    if (pname == AFW_GL_INFO_LOG_LENGTH) return (int32_t)strlen(c->progs[prog - 1].info_log) + 1;
    return 0;
}

SYSV int32_t afw_gles_get_program_info_log(uint32_t prog, char *buf, int32_t buf_len) {
    gles_ctx *c = cur_ctx();
    if (!c || !buf || buf_len <= 0) return 0;
    buf[0] = '\0';
    if (c->use_angle) {
        int32_t out_len = 0;
        if (g_angle.api.glGetProgramInfoLog) {
            g_angle.api.glGetProgramInfoLog(prog, buf_len, &out_len, buf);
        }
        return out_len;
    }
    if (prog == 0 || prog > MAX_GLES_PROGS || !c->progs[prog - 1].used) return 0;
    return snprintf(buf, (size_t)buf_len, "%s", c->progs[prog - 1].info_log);
}

SYSV int32_t afw_gles_get_attrib_location(uint32_t prog, const char *name) {
    gles_ctx *c = cur_ctx();
    if (!name) return -1;
    if (c && c->use_angle) return g_angle.api.glGetAttribLocation(prog, name);
    if (c && prog > 0 && prog <= MAX_GLES_PROGS && c->progs[prog - 1].used) {
        const gles_prog *p = &c->progs[prog - 1];
        for (int i = 0; i < p->num_attribs; i++) {
            if (strcmp(p->attribs[i].name, name) == 0) return p->attribs[i].slot;
        }
    }
    if (strstr(name, "Col") || strstr(name, "col")) return 1;
    if (strstr(name, "Tex") || strstr(name, "tex") || strstr(name, "UV")) return 2;
    return 0; /* default position attribute */
}

SYSV int32_t afw_gles_get_uniform_location(uint32_t prog, const char *name) {
    gles_ctx *c = cur_ctx();
    if (!name) return -1;
    if (c && c->use_angle) return g_angle.api.glGetUniformLocation(prog, name);
    if (c && prog > 0 && prog <= MAX_GLES_PROGS && c->progs[prog - 1].used) {
        const gles_prog *p = &c->progs[prog - 1];
        for (int i = 0; i < p->num_uniforms; i++) {
            if (strcmp(p->uniforms[i].name, name) == 0) return p->uniforms[i].slot;
        }
    }
    if (strstr(name, "Mat") || strstr(name, "mat") || strstr(name, "MVP") || strstr(name, "mvp")) return 1;
    if (strstr(name, "Tex") || strstr(name, "tex") || strstr(name, "Sampler")) return 2;
    return 0; /* default color uniform */
}

SYSV void afw_gles_uniform1i(int32_t loc, int32_t v0) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle && g_angle.api.glUniform1i) g_angle.api.glUniform1i(loc, v0);
}

SYSV void afw_gles_uniform1f(int32_t loc, float v0) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle && g_angle.api.glUniform1f) g_angle.api.glUniform1f(loc, v0);
}

SYSV void afw_gles_uniform2f(int32_t loc, float v0, float v1) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle && g_angle.api.glUniform2f) g_angle.api.glUniform2f(loc, v0, v1);
}

SYSV void afw_gles_uniform3f(int32_t loc, float v0, float v1, float v2) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle && g_angle.api.glUniform3f) {
        g_angle.api.glUniform3f(loc, v0, v1, v2);
        return;
    }
    if (c->cur_prog > 0 && c->cur_prog <= MAX_GLES_PROGS && loc == 0) {
        gles_prog *p = &c->progs[c->cur_prog - 1];
        p->color[0] = v0; p->color[1] = v1; p->color[2] = v2; p->color[3] = 1.0f;
        p->has_color = 1;
    }
}

SYSV void afw_gles_uniform4f(int32_t loc, float x, float y, float z, float w) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle) { g_angle.api.glUniform4f(loc, x, y, z, w); return; }
    if (c->cur_prog == 0 || c->cur_prog > MAX_GLES_PROGS) return;
    if (loc == 0) {
        gles_prog *p = &c->progs[c->cur_prog - 1];
        p->color[0] = x; p->color[1] = y; p->color[2] = z; p->color[3] = w;
        p->has_color = 1;
    }
}

SYSV void afw_gles_uniform_matrix4fv(int32_t loc, int32_t count, int32_t transpose, const float *m) {
    gles_ctx *c = cur_ctx();
    if (!c || !m) return;
    if (c->use_angle) {
        g_angle.api.glUniformMatrix4fv(loc, count, (uint8_t)(transpose ? 1 : 0), m);
        return;
    }
    (void)count;
    if (c->cur_prog == 0 || c->cur_prog > MAX_GLES_PROGS) return;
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
    if (c->use_angle) {
        uint32_t id = 0;
        g_angle.api.glGenBuffers(1, &id);
        return id;
    }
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
    if (c->use_angle) { g_angle.api.glBindBuffer(target, buf); return; }
    if (target == AFW_GL_ARRAY_BUFFER) c->bound_vbo = buf;
    else if (target == AFW_GL_ELEMENT_ARRAY_BUFFER) c->bound_ibo = buf;
}

SYSV void afw_gles_buffer_data(uint32_t target, int32_t size, const void *data) {
    gles_ctx *c = cur_ctx();
    uint32_t id;
    gles_buf *b;
    if (!c || size <= 0) return;
    if (c->use_angle) {
        g_angle.api.glBufferData(target, (ptrdiff_t)size, data, AFW_GL_STATIC_DRAW);
        return;
    }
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

SYSV void afw_gles_delete_buffer(uint32_t buf) {
    gles_ctx *c = cur_ctx();
    if (!c || buf == 0) return;
    if (c->use_angle) {
        if (g_angle.api.glDeleteBuffers) g_angle.api.glDeleteBuffers(1, &buf);
        return;
    }
    if (buf <= MAX_GLES_BUFS && c->bufs[buf - 1].used) {
        free(c->bufs[buf - 1].data);
        memset(&c->bufs[buf - 1], 0, sizeof c->bufs[buf - 1]);
        if (c->bound_vbo == buf) c->bound_vbo = 0;
        if (c->bound_ibo == buf) c->bound_ibo = 0;
    }
}

SYSV void afw_gles_vertex_attrib_pointer(uint32_t idx, int32_t size, uint32_t type,
                                         int32_t stride, const void *ptr) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle) {
        g_angle.api.glVertexAttribPointer(idx, size, type, 0, stride, ptr);
        return;
    }
    if (idx >= MAX_ATTRIBS) return;
    c->attribs[idx].size = size;
    c->attribs[idx].type = type;
    c->attribs[idx].stride = stride;
    c->attribs[idx].vbo = c->bound_vbo;
    c->attribs[idx].ptr = ptr;
}

SYSV void afw_gles_enable_vertex_attrib(uint32_t idx) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle) { g_angle.api.glEnableVertexAttribArray(idx); return; }
    if (idx < MAX_ATTRIBS) c->attribs[idx].enabled = 1;
}

SYSV void afw_gles_disable_vertex_attrib(uint32_t idx) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle) { g_angle.api.glDisableVertexAttribArray(idx); return; }
    if (idx < MAX_ATTRIBS) c->attribs[idx].enabled = 0;
}

SYSV uint32_t afw_gles_gen_texture(void) {
    gles_ctx *c = cur_ctx();
    int i;
    if (!c) return 0;
    if (c->use_angle) {
        uint32_t id = 0;
        g_angle.api.glGenTextures(1, &id);
        return id;
    }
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

SYSV void afw_gles_active_texture(uint32_t unit) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle && g_angle.api.glActiveTexture) {
        g_angle.api.glActiveTexture(unit);
    }
}

SYSV void afw_gles_bind_texture(uint32_t target, uint32_t tex) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle) { g_angle.api.glBindTexture(target, tex); return; }
    if (target != AFW_GL_TEXTURE_2D) return;
    c->bound_tex = tex;
}

SYSV void afw_gles_tex_parameteri(uint32_t target, uint32_t pname, int32_t param) {
    gles_ctx *c = cur_ctx();
    if (!c) return;
    if (c->use_angle && g_angle.api.glTexParameteri) {
        g_angle.api.glTexParameteri(target, pname, param);
    }
}

SYSV void afw_gles_tex_image_2d(uint32_t target, int32_t width, int32_t height, const uint8_t *rgba) {
    gles_ctx *c = cur_ctx();
    gles_tex *t;
    size_t sz;
    uint8_t *nb;
    if (!c) return;
    if (c->use_angle) {
        g_angle.api.glTexImage2D(target, 0, AFW_GL_RGBA, width, height, 0,
                                 AFW_GL_RGBA, AFW_GL_UNSIGNED_BYTE, rgba);
        return;
    }
    if (target != AFW_GL_TEXTURE_2D) return;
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

SYSV void afw_gles_delete_texture(uint32_t tex) {
    gles_ctx *c = cur_ctx();
    if (!c || tex == 0) return;
    if (c->use_angle) {
        if (g_angle.api.glDeleteTextures) g_angle.api.glDeleteTextures(1, &tex);
        return;
    }
    if (tex <= MAX_GLES_TEXS && c->texs[tex - 1].used) {
        free(c->texs[tex - 1].rgba);
        memset(&c->texs[tex - 1], 0, sizeof c->texs[tex - 1]);
        if (c->bound_tex == tex) c->bound_tex = 0;
    }
}

/* ---- Software rasterizer ---- */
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

    if (c->scissor_enabled) {
        int sx0 = c->sc_x;
        int sy0 = c->h - (c->sc_y + c->sc_h);
        int sx1 = c->sc_x + c->sc_w;
        int sy1 = c->h - c->sc_y;
        if (x0 < sx0) x0 = sx0;
        if (y0 < sy0) y0 = sy0;
        if (x1 > sx1) x1 = sx1;
        if (y1 > sy1) y1 = sy1;
    }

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
    if (c->use_angle) { g_angle.api.glDrawArrays(mode, first, count); return; }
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
    if (c->use_angle) { g_angle.api.glDrawElements(mode, count, type, indices); return; }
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
    if (c->use_angle) return g_angle.api.glGetError();
    {
        uint32_t e = c->last_err;
        c->last_err = 0;
        return e;
    }
}
