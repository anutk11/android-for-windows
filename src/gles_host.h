/*
 * gles_host.h - OpenGL ES 2.0 / EGL host renderer for Android-for-Windows.
 *
 * Provides a self-contained GLES 2.0 pipeline (surfaces, contexts, shaders,
 * programs, VBOs, uniforms, MVP matrix transform, barycentric triangle
 * rasterization with depth buffer & alpha blending, and ARGB_8888 readback)
 * exposed to both Java (android.opengl.GLES20 / GLSurfaceView) and native
 * Android C/C++ code (libEGL.so / libGLESv2.so shims).
 */
#ifndef AFW_GLES_HOST_H
#define AFW_GLES_HOST_H

#include <stdint.h>
#include "platform.h"

/* Core GLES 2.0 constants */
#define AFW_GL_DEPTH_BUFFER_BIT   0x00000100
#define AFW_GL_COLOR_BUFFER_BIT   0x00004000
#define AFW_GL_POINTS             0x0000
#define AFW_GL_LINES              0x0001
#define AFW_GL_TRIANGLES          0x0004
#define AFW_GL_TRIANGLE_STRIP     0x0005
#define AFW_GL_TRIANGLE_FAN       0x0006
#define AFW_GL_DEPTH_TEST         0x0B71
#define AFW_GL_BLEND              0x0BE2
#define AFW_GL_FLOAT              0x1406
#define AFW_GL_UNSIGNED_BYTE      0x1401
#define AFW_GL_UNSIGNED_SHORT     0x1403
#define AFW_GL_RGBA               0x1908
#define AFW_GL_TEXTURE_2D         0x0DE1
#define AFW_GL_ARRAY_BUFFER       0x8892
#define AFW_GL_ELEMENT_ARRAY_BUFFER 0x8893
#define AFW_GL_FRAGMENT_SHADER    0x8B30
#define AFW_GL_VERTEX_SHADER      0x8B31

/* Context / surface lifecycle */
SYSV int32_t afw_gles_create_surface(int32_t width, int32_t height);
SYSV int32_t afw_gles_resize_surface(int32_t ctx, int32_t width, int32_t height);
SYSV int32_t afw_gles_destroy_surface(int32_t ctx);
SYSV int32_t afw_gles_make_current(int32_t ctx);
SYSV int32_t afw_gles_read_argb(int32_t ctx, uint32_t *argb_out, int32_t max_pixels);

/* GLES 2.0 state & draw calls */
SYSV void     afw_gles_viewport(int32_t x, int32_t y, int32_t w, int32_t h);
SYSV void     afw_gles_clear_color(float r, float g, float b, float a);
SYSV void     afw_gles_clear(uint32_t mask);
SYSV void     afw_gles_enable(uint32_t cap);
SYSV void     afw_gles_disable(uint32_t cap);
SYSV uint32_t afw_gles_create_shader(uint32_t type);
SYSV void     afw_gles_shader_source(uint32_t shader, const char *src);
SYSV void     afw_gles_compile_shader(uint32_t shader);
SYSV uint32_t afw_gles_create_program(void);
SYSV void     afw_gles_attach_shader(uint32_t prog, uint32_t shader);
SYSV void     afw_gles_link_program(uint32_t prog);
SYSV void     afw_gles_use_program(uint32_t prog);
SYSV int32_t  afw_gles_get_attrib_location(uint32_t prog, const char *name);
SYSV int32_t  afw_gles_get_uniform_location(uint32_t prog, const char *name);
SYSV void     afw_gles_uniform4f(int32_t loc, float x, float y, float z, float w);
SYSV void     afw_gles_uniform_matrix4fv(int32_t loc, int32_t count, int32_t transpose, const float *m);
SYSV uint32_t afw_gles_gen_buffer(void);
SYSV void     afw_gles_bind_buffer(uint32_t target, uint32_t buf);
SYSV void     afw_gles_buffer_data(uint32_t target, int32_t size, const void *data);
SYSV uint32_t afw_gles_gen_texture(void);
SYSV void     afw_gles_bind_texture(uint32_t target, uint32_t tex);
SYSV void     afw_gles_tex_image_2d(uint32_t target, int32_t width, int32_t height, const uint8_t *rgba);
SYSV void     afw_gles_vertex_attrib_pointer(uint32_t idx, int32_t size, uint32_t type,
                                             int32_t stride, const void *ptr);
SYSV void     afw_gles_enable_vertex_attrib(uint32_t idx);
SYSV void     afw_gles_disable_vertex_attrib(uint32_t idx);
SYSV void     afw_gles_draw_arrays(uint32_t mode, int32_t first, int32_t count);
SYSV void     afw_gles_draw_elements(uint32_t mode, int32_t count, uint32_t type, const void *indices);
SYSV uint32_t afw_gles_get_error(void);

#endif
