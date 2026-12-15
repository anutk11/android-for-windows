/*
 * bionic_shim.c - First functions of "bionic-win".
 *
 * Each shim is marked SYSV: it receives arguments the Android (System V) way,
 * then calls the normal Windows C runtime.
 */
#include "bionic_shim.h"
#include "platform.h"
#include "tls_static.h"
#include "loader_api.h"
#include "callback_bridge.h"
#include "win_host.h"
#include "gles_host.h"
#include "arm64_emu.h"
#include "net.h"
#include "sqlite_host.h"
#include "gfx_backend.h"

#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

/* ------------------------------------------------------------------ */
/* libc: strings and memory                                            */
/* ------------------------------------------------------------------ */

static SYSV size_t s_strlen(const char *s) { return strlen(s); }
static SYSV int s_strcmp(const char *a, const char *b) { return strcmp(a, b); }
static SYSV int s_strncmp(const char *a, const char *b, size_t n) { return strncmp(a, b, n); }
static SYSV char *s_strcpy(char *d, const char *s) { return strcpy(d, s); }
static SYSV char *s_strncpy(char *d, const char *s, size_t n) { return strncpy(d, s, n); }
static SYSV char *s_strcat(char *d, const char *s) { return strcat(d, s); }
static SYSV char *s_strchr(const char *s, int c) { return strchr(s, c); }
static SYSV char *s_strrchr(const char *s, int c) { return strrchr(s, c); }
static SYSV char *s_strstr(const char *h, const char *n) { return strstr(h, n); }
static SYSV char *s_stpcpy(char *d, const char *s) {
    size_t n = strlen(s);
    memcpy(d, s, n + 1);
    return d + n;
}
static SYSV char *s_strdup(const char *s) {
    size_t n = strlen(s) + 1;
    char *p = (char *)malloc(n);
    if (p) memcpy(p, s, n);
    return p;
}

static SYSV void *s_memcpy(void *d, const void *s, size_t n) { return memcpy(d, s, n); }
static SYSV void *s_memmove(void *d, const void *s, size_t n) { return memmove(d, s, n); }
static SYSV void *s_memset(void *d, int c, size_t n) { return memset(d, c, n); }
static SYSV int s_memcmp(const void *a, const void *b, size_t n) { return memcmp(a, b, n); }
static SYSV void *s_memchr(const void *s, int c, size_t n) { return memchr(s, c, n); }

/* FORTIFY versions (bionic adds a buffer size argument) */
static SYSV size_t s_strlen_chk(const char *s, size_t sz) { (void)sz; return strlen(s); }
static SYSV char *s_strcpy_chk(char *d, const char *s, size_t sz) { (void)sz; return strcpy(d, s); }
static SYSV char *s_strcat_chk(char *d, const char *s, size_t sz) { (void)sz; return strcat(d, s); }
static SYSV void *s_memcpy_chk(void *d, const void *s, size_t n, size_t sz) { (void)sz; return memcpy(d, s, n); }
static SYSV void *s_memmove_chk(void *d, const void *s, size_t n, size_t sz) { (void)sz; return memmove(d, s, n); }
static SYSV void *s_memset_chk(void *d, int c, size_t n, size_t sz) { (void)sz; return memset(d, c, n); }

/* ------------------------------------------------------------------ */
/* libc: heap                                                          */
/* ------------------------------------------------------------------ */

static SYSV void *s_malloc(size_t n) { return malloc(n); }
static SYSV void *s_calloc(size_t a, size_t b) { return calloc(a, b); }
static SYSV void *s_realloc(void *p, size_t n) { return realloc(p, n); }
static SYSV void s_free(void *p) { free(p); }

/* ------------------------------------------------------------------ */
/* libc: output, errors, process                                       */
/* ------------------------------------------------------------------ */

static SYSV int s_puts(const char *s) {
    int r = puts(s);
    fflush(stdout);
    return r;
}
static SYSV int s_putchar(int c) { return putchar(c); }

static _Thread_local int t_errno;
static SYSV int *s_errno_location(void) { return &t_errno; }

static SYSV void s_abort(void) {
    fprintf(stderr, "[bionic-win] Android code called abort()\n");
    exit(134);
}
static SYSV void s_exit(int code) { exit(code); }

/* Stack protector. Android libs compiled with -fstack-protector read the
 * guard from TLS (fs:0x28), which does not exist on Windows - see README. */
static uintptr_t g_stack_chk_guard = 0x5afe5afe5afe5afeULL;
static SYSV void s_stack_chk_fail(void) {
    fprintf(stderr, "[bionic-win] stack corruption detected (__stack_chk_fail)\n");
    exit(134);
}

/* C++ runtime hooks that every NDK library references (crtbegin_so.o) */
typedef SYSV void (*atexit_fn)(void *);
static struct { atexit_fn fn; void *arg; } g_atexit[64];
static int g_atexit_count;

static SYSV int s_cxa_atexit(atexit_fn fn, void *arg, void *dso) {
    (void)dso;
    if (g_atexit_count >= 64) return -1;
    g_atexit[g_atexit_count].fn = fn;
    g_atexit[g_atexit_count].arg = arg;
    g_atexit_count++;
    return 0;
}
static SYSV void s_cxa_finalize(void *dso) { (void)dso; }

/* pthread_atfork, registered by crtbegin_so.o. Windows has no fork(), so
 * these handlers can never run. */
typedef SYSV void (*fork_fn)(void);
static SYSV int s_register_atfork(fork_fn prepare, fork_fn parent, fork_fn child, void *dso) {
    (void)prepare; (void)parent; (void)child; (void)dso;
    return 0;
}

void afw_shim_run_atexit(void) {
    while (g_atexit_count > 0) {
        g_atexit_count--;
        g_atexit[g_atexit_count].fn(g_atexit[g_atexit_count].arg);
    }
}

/* ------------------------------------------------------------------ */
/* liblog: Android logging -> console                                  */
/* ------------------------------------------------------------------ */

static SYSV int s_android_log_write(int prio, const char *tag, const char *text) {
    static const char levels[] = "??VDIWEF";
    char lv = (prio >= 0 && prio < 8) ? levels[prio] : '?';
    printf("[logcat %c/%s] %s\n", lv, tag ? tag : "", text ? text : "");
    fflush(stdout);
    return 1;
}

static SYSV int s_android_log_print(int prio, const char *tag, const char *fmt) {
    return s_android_log_write(prio, tag, fmt ? fmt : "");
}

static SYSV void s_android_log_assert(const char *cond, const char *tag, const char *fmt) {
    s_android_log_write(7, tag ? tag : "assert", fmt ? fmt : (cond ? cond : "assertion failed"));
    abort();
}

/* ------------------------------------------------------------------ */
/* Native NDK shims: libEGL.so, libGLESv2.so, libandroid.so           */
/* Backed by src/gles_host.c and src/win_host.c so native C/C++       */
/* Android engines (games, maps, PDF/media renderers) link cleanly.   */
/* ------------------------------------------------------------------ */

static int32_t g_ndk_egl_ctx = 0;

static SYSV void *s_eglGetDisplay(void *native_display) {
    (void)native_display;
    return (void *)(uintptr_t)1;
}
static SYSV int s_eglInitialize(void *dpy, int *major, int *minor) {
    (void)dpy;
    if (major) *major = 1;
    if (minor) *minor = 4;
    return 1;
}
static SYSV int s_eglTerminate(void *dpy) { (void)dpy; return 1; }
static SYSV int s_eglChooseConfig(void *dpy, const int *attribs, void **configs, int cfg_size, int *num_cfg) {
    (void)dpy; (void)attribs;
    if (configs && cfg_size <= 0) {
        if (num_cfg) *num_cfg = 0;
        return 1;
    }
    if (configs && cfg_size > 0) configs[0] = (void *)(uintptr_t)1;
    if (num_cfg) *num_cfg = 1;
    return 1;
}
static SYSV int s_eglGetConfigAttrib(void *dpy, void *cfg, int attr, int *val) {
    (void)dpy; (void)cfg; (void)attr;
    if (val) *val = 8;
    return 1;
}
static SYSV void *s_eglCreateContext(void *dpy, void *cfg, void *share, const int *attribs) {
    int32_t w = 420, h = 740;
    (void)dpy; (void)cfg; (void)share; (void)attribs;
    afw_host_get_size(&w, &h);
    if (g_ndk_egl_ctx <= 0) g_ndk_egl_ctx = afw_gles_create_surface(w > 0 ? w : 420, h > 0 ? h : 740);
    return g_ndk_egl_ctx > 0 ? (void *)(uintptr_t)g_ndk_egl_ctx : NULL;
}
static SYSV int s_eglDestroyContext(void *dpy, void *ctx) {
    (void)dpy;
    if (ctx && (int32_t)(uintptr_t)ctx == g_ndk_egl_ctx) {
        afw_gles_destroy_surface(g_ndk_egl_ctx);
        g_ndk_egl_ctx = 0;
    }
    return 1;
}
static SYSV void *s_eglCreateWindowSurface(void *dpy, void *cfg, void *win, const int *attribs) {
    int32_t w = 420, h = 740;
    (void)dpy; (void)cfg; (void)win; (void)attribs;
    afw_host_get_size(&w, &h);
    if (g_ndk_egl_ctx <= 0) g_ndk_egl_ctx = afw_gles_create_surface(w > 0 ? w : 420, h > 0 ? h : 740);
    return g_ndk_egl_ctx > 0 ? (void *)(uintptr_t)g_ndk_egl_ctx : NULL;
}
static SYSV void *s_eglCreatePbufferSurface(void *dpy, void *cfg, const int *attribs) {
    return s_eglCreateWindowSurface(dpy, cfg, NULL, attribs);
}
static SYSV int s_eglDestroySurface(void *dpy, void *surf) { (void)dpy; (void)surf; return 1; }
static SYSV int s_eglMakeCurrent(void *dpy, void *draw, void *read, void *ctx) {
    (void)dpy; (void)draw; (void)read;
    if (ctx) afw_gles_make_current((int32_t)(uintptr_t)ctx);
    return 1;
}
static SYSV int s_eglSwapBuffers(void *dpy, void *surf) {
    (void)dpy; (void)surf;
    return 1;
}
static SYSV int s_eglQuerySurface(void *dpy, void *surf, int attr, int *val) {
    int32_t w = 420, h = 740;
    (void)dpy; (void)surf;
    afw_host_get_size(&w, &h);
    if (val) *val = (attr == 0x3057 /* EGL_WIDTH */) ? w : h;
    return 1;
}
static SYSV const char *s_eglQueryString(void *dpy, int name) {
    (void)dpy;
    if (name == 0x3053) return "Android-for-Windows";
    if (name == 0x3054) return "1.4 AFW";
    return "";
}
static SYSV int s_eglGetError(void) { return 0x3000; /* EGL_SUCCESS */ }
static SYSV void *s_eglGetCurrentDisplay(void) { return (void *)(uintptr_t)1; }
static SYSV void *s_eglGetCurrentContext(void) { return (void *)(uintptr_t)(g_ndk_egl_ctx > 0 ? g_ndk_egl_ctx : 0); }
static SYSV void *s_eglGetCurrentSurface(int readdraw) { (void)readdraw; return s_eglGetCurrentContext(); }
static SYSV void *s_eglGetProcAddress(const char *procname) {
    if (!procname) return NULL;
    if (strncmp(procname, "gl", 2) != 0 && strncmp(procname, "egl", 3) != 0)
        return NULL;
    return afw_shim_lookup(procname);
}

static SYSV void s_glShaderSource(uint32_t shader, int count, const char *const *str, const int *len) {
    (void)len;
    if (count > 0 && str && str[0]) afw_gles_shader_source(shader, str[0]);
}
static SYSV void s_glGetShaderiv(uint32_t shader, uint32_t pname, int *params) {
    (void)shader;
    if (!params) return;
    switch (pname) {
    case 0x8B81: /* GL_COMPILE_STATUS */ *params = 1; break;
    default:     *params = 0; break;
    }
}
static SYSV void s_glGetProgramiv(uint32_t prog, uint32_t pname, int *params) {
    (void)prog;
    if (!params) return;
    switch (pname) {
    case 0x8B82: /* GL_LINK_STATUS */
    case 0x8B83: /* GL_VALIDATE_STATUS */ *params = 1; break;
    default:     *params = 0; break;
    }
}
static SYSV void s_glGetInfoLog(uint32_t obj, int maxLen, int *len, char *buf) {
    (void)obj;
    if (len) *len = 0;
    if (buf && maxLen > 0) buf[0] = '\0';
}
static SYSV void s_glUniformMatrix4fv(int32_t loc, int32_t count, uint8_t transpose, const float *m) {
    afw_gles_uniform_matrix4fv(loc, count, (int32_t)transpose, m);
}
static SYSV void s_glGenBuffers(int n, uint32_t *bufs) {
    int i;
    if (!bufs || n <= 0) return;
    for (i = 0; i < n; i++) bufs[i] = afw_gles_gen_buffer();
}
static SYSV void s_glGenTextures(int n, uint32_t *texs) {
    int i;
    if (!texs || n <= 0) return;
    for (i = 0; i < n; i++) texs[i] = afw_gles_gen_texture();
}
static SYSV void s_glBufferData(uint32_t target, ptrdiff_t size, const void *data, uint32_t usage) {
    (void)usage;
    if (size <= 0 || size > (64 * 1024 * 1024)) return;
    afw_gles_buffer_data(target, (int32_t)size, data);
}
static SYSV void s_glTexImage2D(uint32_t target, int level, int internalFmt, int w, int h,
                                int border, uint32_t fmt, uint32_t type, const void *pixels) {
    (void)internalFmt; (void)border;
    if (level != 0 || w <= 0 || h <= 0 || w > 4096 || h > 4096) return;
    if (!pixels) {
        afw_gles_tex_image_2d(target, w, h, NULL);
        return;
    }
    if (fmt == AFW_GL_RGBA && type == AFW_GL_UNSIGNED_BYTE) {
        afw_gles_tex_image_2d(target, w, h, (const uint8_t *)pixels);
        return;
    }
    /* Convert common non-RGBA8888 formats safely without over-reading pixels */
    if (type == AFW_GL_UNSIGNED_BYTE &&
        (fmt == 0x1907 /* GL_RGB */ || fmt == 0x1906 /* GL_ALPHA */ ||
         fmt == 0x1909 /* GL_LUMINANCE */ || fmt == 0x190A /* GL_LUMINANCE_ALPHA */)) {
        size_t npix = (size_t)w * (size_t)h;
        uint8_t *rgba = (uint8_t *)malloc(npix * 4u);
        const uint8_t *src = (const uint8_t *)pixels;
        size_t i;
        if (!rgba) return;
        for (i = 0; i < npix; i++) {
            if (fmt == 0x1907) {
                rgba[i * 4 + 0] = src[i * 3 + 0];
                rgba[i * 4 + 1] = src[i * 3 + 1];
                rgba[i * 4 + 2] = src[i * 3 + 2];
                rgba[i * 4 + 3] = 255;
            } else if (fmt == 0x1906) {
                rgba[i * 4 + 0] = 255; rgba[i * 4 + 1] = 255; rgba[i * 4 + 2] = 255;
                rgba[i * 4 + 3] = src[i];
            } else if (fmt == 0x1909) {
                rgba[i * 4 + 0] = src[i]; rgba[i * 4 + 1] = src[i]; rgba[i * 4 + 2] = src[i];
                rgba[i * 4 + 3] = 255;
            } else {
                rgba[i * 4 + 0] = src[i * 2 + 0]; rgba[i * 4 + 1] = src[i * 2 + 0];
                rgba[i * 4 + 2] = src[i * 2 + 0]; rgba[i * 4 + 3] = src[i * 2 + 1];
            }
        }
        afw_gles_tex_image_2d(target, w, h, rgba);
        free(rgba);
        return;
    }
    afw_gles_tex_image_2d(target, w, h, NULL);
}
static SYSV void s_glVertexAttribPointer(uint32_t idx, int size, uint32_t type,
                                         uint8_t norm, int stride, const void *ptr) {
    (void)norm;
    afw_gles_vertex_attrib_pointer(idx, size, type, stride, ptr);
}
static SYSV const uint8_t *s_glGetString(uint32_t name) {
    switch (name) {
    case 0x1F00: return (const uint8_t *)"Android-for-Windows";
    case 0x1F01: return (const uint8_t *)"AFW OpenGL ES 2.0 Renderer";
    case 0x1F02: return (const uint8_t *)"OpenGL ES 2.0 AFW";
    case 0x8B8C: return (const uint8_t *)"OpenGL ES GLSL ES 1.00";
    default:     return (const uint8_t *)"";
    }
}
static SYSV void s_glGetIntegerv(uint32_t pname, int *data) {
    int32_t w = 420, h = 740;
    if (!data) return;
    switch (pname) {
    case 0x0D33: *data = 4096; break; /* GL_MAX_TEXTURE_SIZE */
    case 0x8869: *data = 8; break;    /* GL_MAX_VERTEX_ATTRIBS (matches gles_host.c) */
    case 0x8872: *data = 8; break;    /* GL_MAX_TEXTURE_IMAGE_UNITS */
    case 0x0D3A: data[0] = 4096; data[1] = 4096; break; /* GL_MAX_VIEWPORT_DIMS */
    case 0x0BA2: /* GL_VIEWPORT */
        afw_host_get_size(&w, &h);
        data[0] = 0; data[1] = 0; data[2] = w; data[3] = h;
        break;
    default:     *data = 0; break;
    }
}
static SYSV void s_gl_noop_1(uint32_t a) { (void)a; }
static SYSV void s_gl_noop_2(uint32_t a, uint32_t b) { (void)a; (void)b; }
static SYSV void s_gl_noop_3(uint32_t a, uint32_t b, uint32_t c) { (void)a; (void)b; (void)c; }
static SYSV void s_gl_noop_4(int a, int b, int c, int d) { (void)a; (void)b; (void)c; (void)d; }
static SYSV void s_gl_noop_0(void) {}

/* Core libandroid.so shims */
static SYSV void *s_AConfiguration_new(void) { return calloc(1, 64); }
static SYSV void  s_AConfiguration_delete(void *cfg) { free(cfg); }
static SYSV int32_t s_AConfiguration_getDensity(void *cfg) { (void)cfg; return 160; }
static SYSV int32_t s_AConfiguration_getSdkVersion(void *cfg) { (void)cfg; return 34; }
static SYSV int32_t s_AConfiguration_getOrientation(void *cfg) { (void)cfg; return 1; }
static SYSV int32_t s_ANativeWindow_getWidth(void *win) {
    int32_t w = 420, h = 740; (void)win; afw_host_get_size(&w, &h); return w;
}
static SYSV int32_t s_ANativeWindow_getHeight(void *win) {
    int32_t w = 420, h = 740; (void)win; afw_host_get_size(&w, &h); return h;
}
static SYSV int32_t s_ANativeWindow_getFormat(void *win) { (void)win; return 1; /* RGBA_8888 */ }
static SYSV void    s_ANativeWindow_noop(void *win) { (void)win; }

/* ------------------------------------------------------------------ */
/* Symbol table                                                        */
/* ------------------------------------------------------------------ */

typedef struct { const char *name; void *addr; } shim_entry;

#define S(n, f) { n, (void *)(f) }

/* ---- libc_shared_globals (G1: the real libc.so's constructors) -------
 * The struct the Android linker shares with libc.so. Its layout is that of
 * ONE libc build (Build ID AFW_SHARED_GLOBALS_BUILD_ID; the loader refuses
 * any other), measured from that build's own code (tools/sg_uses.py) and
 * matched against the AOSP field order (docs/design/G1-LIBC-INIT.md). Every
 * field not set here is zero, as the linker's constexpr constructor leaves
 * it: an empty fd table, an unlocked abort-message mutex, no TLS modules. */
#define SG_SIZE              0x1000   /* last field measured: 0x680 */
#define SG_AUXV              0x418
/* StaticTlsLayout inside libc_shared_globals (pinned Build ID fa337969c798946280caa45e2d71a2e7):
 * Measured directly from libc.so + linker64 disassembly in bionic-probe:
 *   0x450 (+0x00): size_                  (__allocate_thread_mapping, __libc_get_static_tls_bounds, finish_layout)
 *   0x458 (+0x08): align_                 (linker64 StaticTlsLayout::reserve / finish_layout)
 *   0x460 (+0x10): overflowed_            (bool + 7B pad: linker64 0x146048/0x1460da; MUST be 0)
 *   0x468 (+0x18): offset_thread_pointer_ (linker64 0x97370, pthread_create, __libc_get_static_tls_bounds)
 *   0x470 (+0x20): offset_bionic_tls_     (linker64 0x1460ac, pthread_create)
 * Followed immediately by tls_modules.generation at 0x478 (measured: __libc_preinit_impl). */
#define SG_STL_SIZE                  0x450
#define SG_STL_ALIGN                 0x458
#define SG_STL_OVERFLOWED            0x460
#define SG_STL_OFFSET_THREAD_POINTER 0x468
#define SG_STL_OFFSET_BIONIC_TLS     0x470
#define SG_INIT_PROGNAME     0x630
#define SG_INIT_ENVIRON      0x638
#define AT_NULL_    0
#define AT_PAGESZ_  6
#define AT_UID_     11
#define AT_EUID_    12
#define AT_GID_     13
#define AT_EGID_    14
#define AT_HWCAP_   16
#define AT_SECURE_  23
#define AT_RANDOM_  25
#define AT_HWCAP2_  26

static uint64_t g_sg_mem[SG_SIZE / 8];
static uint64_t g_auxv[2 * 12];
static unsigned char g_at_random[16];
static char *g_environ[1];
static int g_sg_ready;

static void put_auxv(int *k, uint64_t type, uint64_t val) { g_auxv[(*k)++] = type; g_auxv[(*k)++] = val; }

void *afw_shared_globals(void) {
    unsigned char *sg = (unsigned char *)g_sg_mem;
    if (!g_sg_ready) {
        int k = 0;
        uint64_t p;
        if (afw_random_bytes(g_at_random, sizeof g_at_random) != 0) {
            fprintf(stderr, "[bionic-win] no random bytes for AT_RANDOM (the stack guard's seed)\n");
            exit(3);
        }
        put_auxv(&k, AT_PAGESZ_, 4096);
        put_auxv(&k, AT_UID_, 10000); put_auxv(&k, AT_EUID_, 10000);   /* an app's uid range */
        put_auxv(&k, AT_GID_, 10000); put_auxv(&k, AT_EGID_, 10000);
        put_auxv(&k, AT_HWCAP_, 0); put_auxv(&k, AT_HWCAP2_, 0);
        put_auxv(&k, AT_SECURE_, 0);
        put_auxv(&k, AT_RANDOM_, (uint64_t)(uintptr_t)g_at_random);
        put_auxv(&k, AT_NULL_, 0);
        p = (uint64_t)(uintptr_t)g_auxv;           memcpy(sg + SG_AUXV, &p, 8);
        p = (uint64_t)(uintptr_t)g_environ;        memcpy(sg + SG_INIT_ENVIRON, &p, 8);
        p = (uint64_t)(uintptr_t)"android-for-windows"; memcpy(sg + SG_INIT_PROGNAME, &p, 8);
        g_sg_ready = 1;
    }
    return sg;
}
static SYSV void *s_loader_shared_globals(void) { return afw_shared_globals(); }

const unsigned char *afw_shared_globals_random(void) {
    (void)afw_shared_globals();
    return g_at_random;
}

/* An executable's own auxv, environment and name (exec.c), as the linker
 * sets them for libc before entering a program. Non-NULL fields are updated;
 * envp and progname are set before libc.so constructors run so constructors
 * and main() observe the same environment, program name, and AT_RANDOM seed. */
void afw_shared_globals_set_process(const uint64_t *auxv, char **envp, const char *progname) {
    unsigned char *sg = (unsigned char *)afw_shared_globals();
    uint64_t p;
    if (auxv)     { p = (uint64_t)(uintptr_t)auxv;     memcpy(sg + SG_AUXV, &p, 8); }
    if (envp)     { p = (uint64_t)(uintptr_t)envp;     memcpy(sg + SG_INIT_ENVIRON, &p, 8); }
    if (progname) { p = (uint64_t)(uintptr_t)progname; memcpy(sg + SG_INIT_PROGNAME, &p, 8); }
}

void afw_shared_globals_set_static_tls(const afw_bionic_static_tls *stl) {
    unsigned char *sg;
    if (!stl) return;
    sg = (unsigned char *)afw_shared_globals();
    memcpy(sg + SG_STL_SIZE,                  &stl->size,                  8);
    memcpy(sg + SG_STL_ALIGN,                 &stl->align,                 8);
    memcpy(sg + SG_STL_OVERFLOWED,            &stl->overflowed,            8);
    memcpy(sg + SG_STL_OFFSET_THREAD_POINTER, &stl->offset_thread_pointer, 8);
    memcpy(sg + SG_STL_OFFSET_BIONIC_TLS,     &stl->offset_bionic_tls,     8);
}

const char *afw_shared_globals_abort_msg(void) {
    unsigned char *sg;
    uint64_t ptr = 0;
    if (!g_sg_ready) return NULL;
    sg = (unsigned char *)g_sg_mem;
    memcpy(&ptr, sg + 0x448, 8);
    if (!ptr) return NULL;
    /* struct abort_msg_t { size_t size; char msg[]; } */
    return (const char *)(uintptr_t)(ptr + 8);
}

static const shim_entry g_shims[] = {
    S("strlen", s_strlen), S("strcmp", s_strcmp), S("strncmp", s_strncmp),
    S("strcpy", s_strcpy), S("strncpy", s_strncpy), S("strcat", s_strcat),
    S("strchr", s_strchr), S("strrchr", s_strrchr), S("strstr", s_strstr),
    S("stpcpy", s_stpcpy), S("strdup", s_strdup),
    S("memcpy", s_memcpy), S("memmove", s_memmove), S("memset", s_memset),
    S("memcmp", s_memcmp), S("memchr", s_memchr),
    S("__strlen_chk", s_strlen_chk), S("__strcpy_chk", s_strcpy_chk),
    S("__strcat_chk", s_strcat_chk), S("__memcpy_chk", s_memcpy_chk),
    S("__memmove_chk", s_memmove_chk), S("__memset_chk", s_memset_chk),
    S("malloc", s_malloc), S("calloc", s_calloc), S("realloc", s_realloc),
    S("free", s_free),
    S("puts", s_puts), S("putchar", s_putchar),
    S("__errno", s_errno_location),
    S("abort", s_abort), S("exit", s_exit),
    S("__stack_chk_fail", s_stack_chk_fail),
    S("__stack_chk_guard", &g_stack_chk_guard),
    S("__cxa_atexit", s_cxa_atexit), S("__cxa_finalize", s_cxa_finalize),
    S("__register_atfork", s_register_atfork),
    S("__android_log_write", s_android_log_write),
    S("__android_log_print", s_android_log_print),
    S("__android_log_assert", s_android_log_assert),
    /* Native NDK libEGL.so / libGLESv2.so / libandroid.so shims */
    S("eglGetDisplay", s_eglGetDisplay),
    S("eglInitialize", s_eglInitialize),
    S("eglTerminate", s_eglTerminate),
    S("eglChooseConfig", s_eglChooseConfig),
    S("eglGetConfigAttrib", s_eglGetConfigAttrib),
    S("eglCreateContext", s_eglCreateContext),
    S("eglDestroyContext", s_eglDestroyContext),
    S("eglCreateWindowSurface", s_eglCreateWindowSurface),
    S("eglCreatePbufferSurface", s_eglCreatePbufferSurface),
    S("eglDestroySurface", s_eglDestroySurface),
    S("eglMakeCurrent", s_eglMakeCurrent),
    S("eglSwapBuffers", s_eglSwapBuffers),
    S("eglQuerySurface", s_eglQuerySurface),
    S("eglQueryString", s_eglQueryString),
    S("eglGetError", s_eglGetError),
    S("eglGetCurrentDisplay", s_eglGetCurrentDisplay),
    S("eglGetCurrentContext", s_eglGetCurrentContext),
    S("eglGetCurrentSurface", s_eglGetCurrentSurface),
    S("eglGetProcAddress", s_eglGetProcAddress),
    S("glViewport", afw_gles_viewport),
    S("glClearColor", afw_gles_clear_color),
    S("glClear", afw_gles_clear),
    S("glEnable", afw_gles_enable),
    S("glDisable", afw_gles_disable),
    S("glCreateShader", afw_gles_create_shader),
    S("glShaderSource", s_glShaderSource),
    S("glCompileShader", afw_gles_compile_shader),
    S("glGetShaderiv", s_glGetShaderiv),
    S("glGetShaderInfoLog", s_glGetInfoLog),
    S("glDeleteShader", s_gl_noop_1),
    S("glCreateProgram", afw_gles_create_program),
    S("glAttachShader", afw_gles_attach_shader),
    S("glLinkProgram", afw_gles_link_program),
    S("glGetProgramiv", s_glGetProgramiv),
    S("glGetProgramInfoLog", s_glGetInfoLog),
    S("glDeleteProgram", s_gl_noop_1),
    S("glUseProgram", afw_gles_use_program),
    S("glGetAttribLocation", afw_gles_get_attrib_location),
    S("glGetUniformLocation", afw_gles_get_uniform_location),
    S("glUniform4f", afw_gles_uniform4f),
    S("glUniformMatrix4fv", s_glUniformMatrix4fv),
    S("glGenBuffers", s_glGenBuffers),
    S("glDeleteBuffers", s_gl_noop_2),
    S("glBindBuffer", afw_gles_bind_buffer),
    S("glBufferData", s_glBufferData),
    S("glGenTextures", s_glGenTextures),
    S("glDeleteTextures", s_gl_noop_2),
    S("glBindTexture", afw_gles_bind_texture),
    S("glTexParameteri", s_gl_noop_3),
    S("glTexImage2D", s_glTexImage2D),
    S("glActiveTexture", s_gl_noop_1),
    S("glVertexAttribPointer", s_glVertexAttribPointer),
    S("glEnableVertexAttribArray", afw_gles_enable_vertex_attrib),
    S("glDisableVertexAttribArray", afw_gles_disable_vertex_attrib),
    S("glDrawArrays", afw_gles_draw_arrays),
    S("glDrawElements", afw_gles_draw_elements),
    S("glBlendFunc", s_gl_noop_2),
    S("glCullFace", s_gl_noop_1),
    S("glFrontFace", s_gl_noop_1),
    S("glScissor", s_gl_noop_4),
    S("glPixelStorei", s_gl_noop_2),
    S("glFinish", s_gl_noop_0),
    S("glFlush", s_gl_noop_0),
    S("glGetError", afw_gles_get_error),
    S("glGetString", s_glGetString),
    S("glGetIntegerv", s_glGetIntegerv),
    S("AConfiguration_new", s_AConfiguration_new),
    S("AConfiguration_delete", s_AConfiguration_delete),
    S("AConfiguration_getDensity", s_AConfiguration_getDensity),
    S("AConfiguration_getSdkVersion", s_AConfiguration_getSdkVersion),
    S("AConfiguration_getOrientation", s_AConfiguration_getOrientation),
    S("ANativeWindow_getWidth", s_ANativeWindow_getWidth),
    S("ANativeWindow_getHeight", s_ANativeWindow_getHeight),
    S("ANativeWindow_getFormat", s_ANativeWindow_getFormat),
    S("ANativeWindow_acquire", s_ANativeWindow_noop),
    S("ANativeWindow_release", s_ANativeWindow_noop),
    /* TEMPORARY for G1: ahead of libc's own, until bionic's DTV is built (G2) */
    S("__tls_get_addr", afw_tls_get_addr),
    S("__loader_shared_globals", s_loader_shared_globals),
    /* the linker's API, which libdl.so forwards to (loader_api.c) */
    S("__loader_dlopen", afw_l_dlopen),
    S("__loader_android_dlopen_ext", afw_l_android_dlopen_ext),
    S("__loader_dlsym", afw_l_dlsym),
    S("__loader_dlvsym", afw_l_dlvsym),
    S("__loader_dlerror", afw_l_dlerror),
    S("__loader_dlclose", afw_l_dlclose),
    S("__loader_dladdr", afw_l_dladdr),
    S("__loader_dl_iterate_phdr", afw_l_dl_iterate_phdr),
    S("__loader_add_thread_local_dtor", afw_l_add_thread_local_dtor),
    S("__loader_remove_thread_local_dtor", afw_l_remove_thread_local_dtor),
    S("__loader_android_get_LD_LIBRARY_PATH", afw_l_android_get_LD_LIBRARY_PATH),
    S("__loader_android_get_application_target_sdk_version", afw_l_android_get_application_target_sdk_version),
    S("__loader_android_set_application_target_sdk_version", afw_l_android_set_application_target_sdk_version),
    S("__loader_android_create_namespace", afw_l_android_create_namespace),
    S("__loader_android_get_exported_namespace", afw_l_android_get_exported_namespace),
    S("__loader_android_link_namespaces", afw_l_android_link_namespaces),
    S("__loader_android_link_namespaces_all_libs", afw_l_android_link_namespaces_all_libs),
    S("__loader_android_init_anonymous_namespace", afw_l_android_init_anonymous_namespace),
    S("__loader_android_update_LD_LIBRARY_PATH", afw_l_android_update_LD_LIBRARY_PATH),
    S("__loader_android_dlwarning", afw_l_android_dlwarning),
    S("__loader_android_handle_signal", afw_l_android_handle_signal),
    S("__loader_cfi_fail", afw_l_cfi_fail),
    /* Win32 GUI, framebuffer, input, and audio host bridge (Gates G4/G5) */
    S("__afw_host_window_create", afw_host_window_create),
    S("__afw_host_present", afw_host_present),
    S("__afw_host_poll_event", afw_host_poll_event),
    S("__afw_host_get_size", afw_host_get_size),
    S("__afw_host_audio_open", afw_host_audio_open),
    S("__afw_host_audio_write", afw_host_audio_write),
    S("__afw_host_audio_close", afw_host_audio_close),
    S("__afw_host_audio_rec_open", afw_host_audio_rec_open),
    S("__afw_host_audio_rec_read", afw_host_audio_rec_read),
    S("__afw_host_audio_rec_close", afw_host_audio_rec_close),
    S("__afw_host_sleep_ms", afw_host_sleep_ms),
    S("__afw_host_wait_ns", afw_os_wait_ns),
    S("__afw_host_wait_events", afw_host_wait_events),
    S("__afw_host_finish_screenshot", afw_host_finish_screenshot),
    S("__afw_host_wake_events", afw_os_ui_wake),
    S("__afw_host_process_cpu_ns", afw_os_process_cpu_ns),
    S("__afw_host_get_stats", afw_host_get_stats),
    S("__afw_host_get_metrics", afw_host_get_metrics),
    S("__afw_host_decode_image_alloc", afw_host_decode_image_alloc),
    S("__afw_host_media_decode_alloc", afw_host_media_decode_alloc),
    S("__afw_host_media_open", afw_host_media_open),
    S("__afw_host_media_read", afw_host_media_read),
    S("__afw_host_media_seek", afw_host_media_seek),
    S("__afw_host_media_close", afw_host_media_close),
    S("__afw_host_free_buf", afw_host_free_buf),
    S("__afw_host_draw_text_ttf", afw_host_draw_text_ttf),
    S("__afw_host_measure_text_ttf", afw_host_measure_text_ttf),
    S("__afw_host_get_user_dir", afw_host_get_user_dir),
    S("__afw_host_clipboard_set", afw_host_clipboard_set),
    S("__afw_host_clipboard_get", afw_host_clipboard_get),
    S("__afw_host_pick_file", afw_host_pick_file),
    S("__afw_host_get_location", afw_host_get_location),
    S("__afw_host_open_url", afw_host_open_url),
    S("__afw_host_verify_user", afw_host_verify_user),
    S("__afw_host_notify_show", afw_host_notify_show),
    S("__afw_host_notify_cancel", afw_host_notify_cancel),
    S("__afw_host_webview_create", afw_host_webview_create),
    S("__afw_host_webview_navigate", afw_host_webview_navigate),
    S("__afw_host_webview_load_html", afw_host_webview_load_html),
    S("__afw_host_webview_eval_js", afw_host_webview_eval_js),
    S("__afw_host_webview_poll_js", afw_host_webview_poll_js),
    S("__afw_host_webview_get_url", afw_host_webview_get_url),
    S("__afw_host_webview_get_user_data_dir", afw_host_webview_get_user_data_dir),
    S("__afw_host_webview_set_bounds", afw_host_webview_set_bounds),
    S("__afw_host_webview_go_back", afw_host_webview_go_back),
    S("__afw_host_webview_go_forward", afw_host_webview_go_forward),
    S("__afw_host_webview_reload", afw_host_webview_reload),
    S("__afw_host_webview_destroy", afw_host_webview_destroy),
    /* OpenGL ES 2.0 / EGL host renderer */
    S("__afw_gles_create_surface", afw_gles_create_surface),
    S("__afw_gles_resize_surface", afw_gles_resize_surface),
    S("__afw_gles_destroy_surface", afw_gles_destroy_surface),
    S("__afw_gles_make_current", afw_gles_make_current),
    S("__afw_gles_read_argb", afw_gles_read_argb),
    S("__afw_gles_viewport", afw_gles_viewport),
    S("__afw_gles_clear_color", afw_gles_clear_color),
    S("__afw_gles_clear", afw_gles_clear),
    S("__afw_gles_enable", afw_gles_enable),
    S("__afw_gles_disable", afw_gles_disable),
    S("__afw_gles_create_shader", afw_gles_create_shader),
    S("__afw_gles_shader_source", afw_gles_shader_source),
    S("__afw_gles_compile_shader", afw_gles_compile_shader),
    S("__afw_gles_create_program", afw_gles_create_program),
    S("__afw_gles_attach_shader", afw_gles_attach_shader),
    S("__afw_gles_link_program", afw_gles_link_program),
    S("__afw_gles_use_program", afw_gles_use_program),
    S("__afw_gles_get_attrib_location", afw_gles_get_attrib_location),
    S("__afw_gles_get_uniform_location", afw_gles_get_uniform_location),
    S("__afw_gles_uniform4f", afw_gles_uniform4f),
    S("__afw_gles_uniform_matrix4fv", afw_gles_uniform_matrix4fv),
    S("__afw_gles_gen_buffer", afw_gles_gen_buffer),
    S("__afw_gles_bind_buffer", afw_gles_bind_buffer),
    S("__afw_gles_buffer_data", afw_gles_buffer_data),
    S("__afw_gles_gen_texture", afw_gles_gen_texture),
    S("__afw_gles_bind_texture", afw_gles_bind_texture),
    S("__afw_gles_tex_image_2d", afw_gles_tex_image_2d),
    S("__afw_gles_vertex_attrib_pointer", afw_gles_vertex_attrib_pointer),
    S("__afw_gles_enable_vertex_attrib", afw_gles_enable_vertex_attrib),
    S("__afw_gles_disable_vertex_attrib", afw_gles_disable_vertex_attrib),
    S("__afw_gles_draw_arrays", afw_gles_draw_arrays),
    S("__afw_gles_draw_elements", afw_gles_draw_elements),
    S("__afw_gles_get_error", afw_gles_get_error),
    /* In-process ARM64 (arm64-v8a) ELF64 loader & CPU interpreter */
    S("__afw_arm64_load", afw_arm64_load),
    S("__afw_arm64_unload", afw_arm64_unload),
    S("__afw_arm64_sym", afw_arm64_sym),
    S("__afw_arm64_list_exports", afw_arm64_list_exports),
    S("__afw_arm64_exec", afw_arm64_exec),
    S("__afw_arm64_exec_raw", afw_arm64_exec_raw),
    S("__afw_arm64_pack_jni_args", afw_arm64_pack_jni_args),
    /* Host OS DNS resolution (Winsock2/POSIX getaddrinfo) */
    S("__afw_net_resolve_host", afw_net_resolve_host),
    /* Host real SQLite 3 engine (sqlite3.c / libsqlite3) */
    S("__afw_sqlite_open", afw_sqlite_open),
    S("__afw_sqlite_close", afw_sqlite_close),
    S("__afw_sqlite_exec", afw_sqlite_exec),
    S("__afw_sqlite_query", afw_sqlite_query),
    S("__afw_sqlite_errcode", afw_sqlite_errcode),
    S("__afw_sqlite_free", afw_sqlite_free),
    /* Modular 2D Graphics & Typography Backend (Direct2D/DirectWrite + C11 fallback) */
    S("__afw_gfx_init", afw_gfx_init),
    S("__afw_gfx_resize", afw_gfx_resize),
    S("__afw_gfx_get_backend_name", afw_gfx_get_backend_name),
    S("__afw_gfx_register_font", afw_gfx_register_font),
    S("__afw_gfx_upload_texture", afw_gfx_upload_texture),
    S("__afw_gfx_destroy_texture", afw_gfx_destroy_texture),
    S("__afw_gfx_measure_text", afw_gfx_measure_text),
    S("__afw_gfx_submit_frame", afw_gfx_submit_frame),
};
#undef S

int afw_shim_count(void) { return (int)(sizeof(g_shims) / sizeof(g_shims[0])); }

void *afw_shim_lookup(const char *name) {
    int i, n = afw_shim_count();
    if (!name) return NULL;
    if (strcmp(name, "__loader_afw_callback_bridge") == 0)
        return afw_callback_bridge_entry();
    for (i = 0; i < n; i++)
        if (strcmp(g_shims[i].name, name) == 0) return g_shims[i].addr;
    return NULL;
}

/* ------------------------------------------------------------------ */
/* Stubs for missing symbols                                           */
/* ------------------------------------------------------------------ */

static SYSV void missing_handler(const char *name) {
    fprintf(stderr,
            "\n[bionic-win] NOT IMPLEMENTED: Android code called '%s'.\n"
            "             Add it to src/bionic_shim.c and try again.\n", name);
    exit(3);
}

/*
 * Each stub is 22 bytes of x86_64 machine code:
 *     mov rdi, <pointer to name>      ; first argument (System V)
 *     mov rax, <missing_handler>
 *     jmp rax
 */
#define STUB_SIZE 22
#define STUB_AREA (64 * 1024)
static unsigned char *g_stub_area;
static size_t g_stub_used;

void *afw_shim_missing_stub(const char *name) {
    unsigned char *p;
    uint64_t name_ptr = (uint64_t)(uintptr_t)name;
    uint64_t handler = (uint64_t)(uintptr_t)missing_handler;

    if (!g_stub_area) {
        g_stub_area = (unsigned char *)afw_mem_alloc(STUB_AREA);
        if (!g_stub_area) return NULL;
        afw_mem_protect(g_stub_area, STUB_AREA,
                        AFW_PROT_R | AFW_PROT_W | AFW_PROT_X);
    }
    if (g_stub_used + STUB_SIZE > STUB_AREA) return NULL;

    p = g_stub_area + g_stub_used;
    p[0] = 0x48; p[1] = 0xBF; memcpy(p + 2, &name_ptr, 8);   /* mov rdi, imm64 */
    p[10] = 0x48; p[11] = 0xB8; memcpy(p + 12, &handler, 8); /* mov rax, imm64 */
    p[20] = 0xFF; p[21] = 0xE0;                              /* jmp rax */
    g_stub_used += STUB_SIZE;
    afw_flush_icache(p, STUB_SIZE);
    return p;
}
