/*
 * gles_test.c - Host unit tests for src/gles_host.c (GLES 2.0 context, shaders,
 * VBO, MVP matrix, Gouraud-shaded triangle rasterization, depth test, readback).
 */
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "../src/gles_host.h"

static int g_pass = 0, g_fail = 0;
static void check(const char *what, int ok) {
    if (ok) g_pass++;
    else { g_fail++; fprintf(stderr, "FAIL: %s\n", what); }
}

int main(void) {
    int32_t ctx = afw_gles_create_surface(64, 64);
    uint32_t fb[64 * 64];
    uint32_t vs, fs, prog, vbo;
    int32_t pos_loc, col_loc;
    /* RGB shaded triangle covering center of 64x64 viewport */
    const float verts[] = {
         0.0f,  0.8f, 0.0f,   1.0f, 0.0f, 0.0f, 1.0f,
        -0.8f, -0.8f, 0.0f,   0.0f, 1.0f, 0.0f, 1.0f,
         0.8f, -0.8f, 0.0f,   0.0f, 0.0f, 1.0f, 1.0f,
    };

    check("create_surface(64, 64) succeeds", ctx > 0);
    afw_gles_viewport(0, 0, 64, 64);
    afw_gles_clear_color(0.1f, 0.2f, 0.3f, 1.0f);
    afw_gles_clear(AFW_GL_COLOR_BUFFER_BIT | AFW_GL_DEPTH_BUFFER_BIT);

    vs = afw_gles_create_shader(AFW_GL_VERTEX_SHADER);
    fs = afw_gles_create_shader(AFW_GL_FRAGMENT_SHADER);
    prog = afw_gles_create_program();
    check("shaders & program created", vs > 0 && fs > 0 && prog > 0);
    afw_gles_attach_shader(prog, vs);
    afw_gles_attach_shader(prog, fs);
    afw_gles_link_program(prog);
    afw_gles_use_program(prog);

    vbo = afw_gles_gen_buffer();
    check("VBO generated", vbo > 0);
    afw_gles_bind_buffer(AFW_GL_ARRAY_BUFFER, vbo);
    afw_gles_buffer_data(AFW_GL_ARRAY_BUFFER, (int32_t)sizeof(verts), verts);

    pos_loc = afw_gles_get_attrib_location(prog, "aPosition");
    col_loc = afw_gles_get_attrib_location(prog, "aColor");
    check("attrib locations resolved (pos=0, col=1)", pos_loc == 0 && col_loc == 1);

    afw_gles_enable_vertex_attrib((uint32_t)pos_loc);
    afw_gles_vertex_attrib_pointer((uint32_t)pos_loc, 3, AFW_GL_FLOAT, 7 * 4, (const void *)0);
    afw_gles_enable_vertex_attrib((uint32_t)col_loc);
    afw_gles_vertex_attrib_pointer((uint32_t)col_loc, 4, AFW_GL_FLOAT, 7 * 4, (const void *)(3 * 4));
    afw_gles_draw_arrays(AFW_GL_TRIANGLES, 0, 3);

    memset(fb, 0, sizeof fb);
    check("read_argb returns 4096 pixels", afw_gles_read_argb(ctx, fb, 64 * 64) == 64 * 64);

    /* Corner (0,0) must have clear color; center (32,32) must have Gouraud-shaded RGB */
    {
        uint32_t corner = fb[0];
        uint32_t center = fb[32 * 64 + 32];
        int cr = (center >> 16) & 0xFF, cg = (center >> 8) & 0xFF, cb = center & 0xFF;
        check("corner pixel matches clear color", ((corner >> 16) & 0xFF) < 40 && (corner & 0xFF) > 60);
        check("center pixel shaded by RGB triangle", center != corner && cr > 40 && cg > 40 && cb > 40);
    }
    check("glGetError == 0", afw_gles_get_error() == 0);
    check("destroy_surface succeeds", afw_gles_destroy_surface(ctx) == 0);

    printf("gles_test: %d passed, %d failed\n", g_pass, g_fail);
    return g_fail ? 1 : 0;
}
