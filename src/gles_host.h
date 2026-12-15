/*
 * gles_host.h - OpenGL ES 2.0 / 3.0 & EGL host renderer for Android-for-Windows.
 *
 * V2 Phase 7 modular architecture:
 *   1. Lazy-loaded ANGLE backend (libEGL.dll + libGLESv2.dll on Windows;
 *      libEGL.so + libGLESv2.so on Linux) loaded ONLY on first
 *      afw_gles_create_surface() call — zero startup RAM/DLL cost for 2D apps.
 *      Provides real GPU GLSL shader compilation, linking, and D3D11/Vulkan
 *      execution when ANGLE is present.
 *   2. Deterministic software GLES 2.0 fallback with GLSL validation, shader/
 *      program status & info logs, VBO/IBO, MVP transform, depth buffer, alpha
 *      blending, and textured triangle rasterization when ANGLE is absent or
 *      AFW_GLES_BACKEND=software is requested.
 */
#ifndef AFW_GLES_HOST_H
#define AFW_GLES_HOST_H

#include <stddef.h>
#include <stdint.h>
#include "platform.h"

#if defined(_WIN32)
#define AFW_GL_APIENTRY __stdcall
#else
#define AFW_GL_APIENTRY
#endif

/* Core GLES 2.0 constants */
#define AFW_GL_NO_ERROR             0x0000
#define AFW_GL_INVALID_ENUM         0x0500
#define AFW_GL_INVALID_VALUE        0x0501
#define AFW_GL_INVALID_OPERATION    0x0502
#define AFW_GL_DEPTH_BUFFER_BIT     0x00000100
#define AFW_GL_COLOR_BUFFER_BIT     0x00004000
#define AFW_GL_POINTS               0x0000
#define AFW_GL_LINES                0x0001
#define AFW_GL_TRIANGLES            0x0004
#define AFW_GL_TRIANGLE_STRIP       0x0005
#define AFW_GL_TRIANGLE_FAN         0x0006
#define AFW_GL_SRC_ALPHA            0x0302
#define AFW_GL_ONE_MINUS_SRC_ALPHA  0x0303
#define AFW_GL_CULL_FACE            0x0B44
#define AFW_GL_DEPTH_TEST           0x0B71
#define AFW_GL_BLEND                0x0BE2
#define AFW_GL_SCISSOR_TEST         0x0C11
#define AFW_GL_FLOAT                0x1406
#define AFW_GL_UNSIGNED_BYTE        0x1401
#define AFW_GL_UNSIGNED_SHORT       0x1403
#define AFW_GL_RGBA                 0x1908
#define AFW_GL_TEXTURE_2D           0x0DE1
#define AFW_GL_TEXTURE0             0x84C0
#define AFW_GL_ARRAY_BUFFER         0x8892
#define AFW_GL_ELEMENT_ARRAY_BUFFER 0x8893
#define AFW_GL_STATIC_DRAW          0x88E4
#define AFW_GL_FRAGMENT_SHADER      0x8B30
#define AFW_GL_VERTEX_SHADER        0x8B31
#define AFW_GL_COMPILE_STATUS       0x8B81
#define AFW_GL_LINK_STATUS          0x8B82
#define AFW_GL_INFO_LOG_LENGTH      0x8B84
#define AFW_GL_VENDOR               0x1F00
#define AFW_GL_RENDERER             0x1F01
#define AFW_GL_VERSION              0x1F02
#define AFW_GL_EXTENSIONS           0x1F03

/* Context / surface lifecycle */
SYSV int32_t afw_gles_create_surface(int32_t width, int32_t height);
SYSV int32_t afw_gles_resize_surface(int32_t ctx, int32_t width, int32_t height);
SYSV int32_t afw_gles_destroy_surface(int32_t ctx);
SYSV int32_t afw_gles_make_current(int32_t ctx);
SYSV int32_t afw_gles_read_argb(int32_t ctx, uint32_t *argb_out, int32_t max_pixels);

/* Backend introspection (Phase 7) */
SYSV const char *afw_gles_get_backend_name(void);
SYSV int32_t     afw_gles_is_angle_loaded(void);
SYSV const char *afw_gles_get_string(uint32_t name);

/* GLES 2.0 state & draw calls */
SYSV void     afw_gles_viewport(int32_t x, int32_t y, int32_t w, int32_t h);
SYSV void     afw_gles_scissor(int32_t x, int32_t y, int32_t w, int32_t h);
SYSV void     afw_gles_clear_color(float r, float g, float b, float a);
SYSV void     afw_gles_clear(uint32_t mask);
SYSV void     afw_gles_enable(uint32_t cap);
SYSV void     afw_gles_disable(uint32_t cap);
SYSV void     afw_gles_blend_func(uint32_t sfactor, uint32_t dfactor);
SYSV uint32_t afw_gles_create_shader(uint32_t type);
SYSV void     afw_gles_shader_source(uint32_t shader, const char *src);
SYSV void     afw_gles_compile_shader(uint32_t shader);
SYSV void     afw_gles_delete_shader(uint32_t shader);
SYSV int32_t  afw_gles_get_shader_iv(uint32_t shader, uint32_t pname);
SYSV int32_t  afw_gles_get_shader_info_log(uint32_t shader, char *buf, int32_t buf_len);
SYSV uint32_t afw_gles_create_program(void);
SYSV void     afw_gles_attach_shader(uint32_t prog, uint32_t shader);
SYSV void     afw_gles_link_program(uint32_t prog);
SYSV void     afw_gles_use_program(uint32_t prog);
SYSV void     afw_gles_delete_program(uint32_t prog);
SYSV int32_t  afw_gles_get_program_iv(uint32_t prog, uint32_t pname);
SYSV int32_t  afw_gles_get_program_info_log(uint32_t prog, char *buf, int32_t buf_len);
SYSV int32_t  afw_gles_get_attrib_location(uint32_t prog, const char *name);
SYSV int32_t  afw_gles_get_uniform_location(uint32_t prog, const char *name);
SYSV void     afw_gles_uniform1i(int32_t loc, int32_t v0);
SYSV void     afw_gles_uniform1f(int32_t loc, float v0);
SYSV void     afw_gles_uniform2f(int32_t loc, float v0, float v1);
SYSV void     afw_gles_uniform3f(int32_t loc, float v0, float v1, float v2);
SYSV void     afw_gles_uniform4f(int32_t loc, float x, float y, float z, float w);
SYSV void     afw_gles_uniform_matrix4fv(int32_t loc, int32_t count, int32_t transpose, const float *m);
SYSV uint32_t afw_gles_gen_buffer(void);
SYSV void     afw_gles_bind_buffer(uint32_t target, uint32_t buf);
SYSV void     afw_gles_buffer_data(uint32_t target, int32_t size, const void *data);
SYSV void     afw_gles_delete_buffer(uint32_t buf);
SYSV uint32_t afw_gles_gen_texture(void);
SYSV void     afw_gles_active_texture(uint32_t unit);
SYSV void     afw_gles_bind_texture(uint32_t target, uint32_t tex);
SYSV void     afw_gles_tex_parameteri(uint32_t target, uint32_t pname, int32_t param);
SYSV void     afw_gles_tex_image_2d(uint32_t target, int32_t width, int32_t height, const uint8_t *rgba);
SYSV void     afw_gles_delete_texture(uint32_t tex);
SYSV void     afw_gles_vertex_attrib_pointer(uint32_t idx, int32_t size, uint32_t type,
                                             int32_t stride, const void *ptr);
SYSV void     afw_gles_enable_vertex_attrib(uint32_t idx);
SYSV void     afw_gles_disable_vertex_attrib(uint32_t idx);
SYSV void     afw_gles_draw_arrays(uint32_t mode, int32_t first, int32_t count);
SYSV void     afw_gles_draw_elements(uint32_t mode, int32_t count, uint32_t type, const void *indices);
SYSV uint32_t afw_gles_get_error(void);

/*
 * Dynamic EGL 1.5 + GLESv2 dispatch table for lazy-loaded ANGLE (and host unit testing
 * of the full ANGLE dispatch path without shipping binary DLLs in git — Rule 5).
 */
typedef struct afw_angle_api {
    /* EGL 1.4 / 1.5 */
    void *   (AFW_GL_APIENTRY *eglGetDisplay)(void *native_display);
    uint32_t (AFW_GL_APIENTRY *eglInitialize)(void *dpy, int32_t *major, int32_t *minor);
    uint32_t (AFW_GL_APIENTRY *eglBindAPI)(uint32_t api);
    uint32_t (AFW_GL_APIENTRY *eglChooseConfig)(void *dpy, const int32_t *attribs,
                                                void **configs, int32_t config_size, int32_t *num_config);
    void *   (AFW_GL_APIENTRY *eglCreatePbufferSurface)(void *dpy, void *config, const int32_t *attribs);
    void *   (AFW_GL_APIENTRY *eglCreateContext)(void *dpy, void *config, void *share_ctx, const int32_t *attribs);
    uint32_t (AFW_GL_APIENTRY *eglMakeCurrent)(void *dpy, void *draw, void *read, void *ctx);
    uint32_t (AFW_GL_APIENTRY *eglDestroySurface)(void *dpy, void *surf);
    uint32_t (AFW_GL_APIENTRY *eglDestroyContext)(void *dpy, void *ctx);
    uint32_t (AFW_GL_APIENTRY *eglTerminate)(void *dpy);
    int32_t  (AFW_GL_APIENTRY *eglGetError)(void);

    /* GLESv2 */
    void     (AFW_GL_APIENTRY *glViewport)(int32_t x, int32_t y, int32_t w, int32_t h);
    void     (AFW_GL_APIENTRY *glScissor)(int32_t x, int32_t y, int32_t w, int32_t h);
    void     (AFW_GL_APIENTRY *glClearColor)(float r, float g, float b, float a);
    void     (AFW_GL_APIENTRY *glClear)(uint32_t mask);
    void     (AFW_GL_APIENTRY *glEnable)(uint32_t cap);
    void     (AFW_GL_APIENTRY *glDisable)(uint32_t cap);
    void     (AFW_GL_APIENTRY *glBlendFunc)(uint32_t sfactor, uint32_t dfactor);
    uint32_t (AFW_GL_APIENTRY *glCreateShader)(uint32_t type);
    void     (AFW_GL_APIENTRY *glShaderSource)(uint32_t shader, int32_t count,
                                               const char *const *str, const int32_t *length);
    void     (AFW_GL_APIENTRY *glCompileShader)(uint32_t shader);
    void     (AFW_GL_APIENTRY *glDeleteShader)(uint32_t shader);
    void     (AFW_GL_APIENTRY *glGetShaderiv)(uint32_t shader, uint32_t pname, int32_t *params);
    void     (AFW_GL_APIENTRY *glGetShaderInfoLog)(uint32_t shader, int32_t max_len,
                                                   int32_t *length, char *info_log);
    uint32_t (AFW_GL_APIENTRY *glCreateProgram)(void);
    void     (AFW_GL_APIENTRY *glAttachShader)(uint32_t prog, uint32_t shader);
    void     (AFW_GL_APIENTRY *glLinkProgram)(uint32_t prog);
    void     (AFW_GL_APIENTRY *glUseProgram)(uint32_t prog);
    void     (AFW_GL_APIENTRY *glDeleteProgram)(uint32_t prog);
    void     (AFW_GL_APIENTRY *glGetProgramiv)(uint32_t prog, uint32_t pname, int32_t *params);
    void     (AFW_GL_APIENTRY *glGetProgramInfoLog)(uint32_t prog, int32_t max_len,
                                                    int32_t *length, char *info_log);
    int32_t  (AFW_GL_APIENTRY *glGetAttribLocation)(uint32_t prog, const char *name);
    int32_t  (AFW_GL_APIENTRY *glGetUniformLocation)(uint32_t prog, const char *name);
    void     (AFW_GL_APIENTRY *glUniform1i)(int32_t loc, int32_t v0);
    void     (AFW_GL_APIENTRY *glUniform1f)(int32_t loc, float v0);
    void     (AFW_GL_APIENTRY *glUniform2f)(int32_t loc, float v0, float v1);
    void     (AFW_GL_APIENTRY *glUniform3f)(int32_t loc, float v0, float v1, float v2);
    void     (AFW_GL_APIENTRY *glUniform4f)(int32_t loc, float x, float y, float z, float w);
    void     (AFW_GL_APIENTRY *glUniformMatrix4fv)(int32_t loc, int32_t count,
                                                   uint8_t transpose, const float *m);
    void     (AFW_GL_APIENTRY *glGenBuffers)(int32_t n, uint32_t *buffers);
    void     (AFW_GL_APIENTRY *glBindBuffer)(uint32_t target, uint32_t buf);
    void     (AFW_GL_APIENTRY *glBufferData)(uint32_t target, ptrdiff_t size,
                                             const void *data, uint32_t usage);
    void     (AFW_GL_APIENTRY *glDeleteBuffers)(int32_t n, const uint32_t *buffers);
    void     (AFW_GL_APIENTRY *glGenTextures)(int32_t n, uint32_t *textures);
    void     (AFW_GL_APIENTRY *glActiveTexture)(uint32_t unit);
    void     (AFW_GL_APIENTRY *glBindTexture)(uint32_t target, uint32_t tex);
    void     (AFW_GL_APIENTRY *glTexParameteri)(uint32_t target, uint32_t pname, int32_t param);
    void     (AFW_GL_APIENTRY *glTexImage2D)(uint32_t target, int32_t level, int32_t internal_fmt,
                                             int32_t w, int32_t h, int32_t border,
                                             uint32_t fmt, uint32_t type, const void *pixels);
    void     (AFW_GL_APIENTRY *glDeleteTextures)(int32_t n, const uint32_t *textures);
    void     (AFW_GL_APIENTRY *glVertexAttribPointer)(uint32_t idx, int32_t size, uint32_t type,
                                                      uint8_t normalized, int32_t stride, const void *ptr);
    void     (AFW_GL_APIENTRY *glEnableVertexAttribArray)(uint32_t idx);
    void     (AFW_GL_APIENTRY *glDisableVertexAttribArray)(uint32_t idx);
    void     (AFW_GL_APIENTRY *glDrawArrays)(uint32_t mode, int32_t first, int32_t count);
    void     (AFW_GL_APIENTRY *glDrawElements)(uint32_t mode, int32_t count, uint32_t type, const void *indices);
    void     (AFW_GL_APIENTRY *glReadPixels)(int32_t x, int32_t y, int32_t w, int32_t h,
                                             uint32_t fmt, uint32_t type, void *pixels);
    void     (AFW_GL_APIENTRY *glFinish)(void);
    uint32_t (AFW_GL_APIENTRY *glGetError)(void);
    const uint8_t *(AFW_GL_APIENTRY *glGetString)(uint32_t name);
} afw_angle_api;

/* Host-side test / configuration hooks (non-SYSV, host tests only) */
void afw_gles_set_angle_override(const afw_angle_api *override_api);
void afw_gles_set_backend_mode(const char *mode); /* "auto", "angle", "software", or NULL */
void afw_gles_reset_backend_for_test(void);

#endif
