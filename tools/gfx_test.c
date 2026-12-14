/*
 * gfx_test.c - Unit & differential tests for the V2 Phase 4 modular graphics backend
 * (src/gfx_backend.c, src/gfx_sw.c, and src/gfx_d2d.cpp on Windows).
 *
 * Runs identically under Linux ASan+UBSan (software backend) and Windows (both
 * Direct2D+DirectWrite primary GPU backend and C11 software fallback backend).
 */
#include "../src/gfx_backend.h"
#include "../src/win_host.h"

#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static int g_pass = 0, g_fail = 0;

static void check(const char *msg, int ok) {
    printf("  [%s] %s\n", ok ? " OK " : "FAIL", msg);
    if (ok) g_pass++;
    else    g_fail++;
}

static inline int px_r(uint32_t c) { return (int)((c >> 16) & 0xFFu); }
static inline int px_g(uint32_t c) { return (int)((c >>  8) & 0xFFu); }
static inline int px_b(uint32_t c) { return (int)((c      ) & 0xFFu); }

static void test_validator(void) {
    printf("1. DisplayList validator negative & positive checks\n");
    {
        int32_t bad_trunc[] = { AFW_OP_CLEAR };
        check("truncated CLEAR rejected", afw_gfx_validate_dl(bad_trunc, 1, NULL, 0, 0) != 0);
    }
    {
        int32_t bad_op[] = { 999 };
        check("unknown opcode rejected", afw_gfx_validate_dl(bad_op, 1, NULL, 0, 0) != 0);
    }
    {
        int32_t bad_rect[] = { AFW_OP_DRAW_RECT, (int32_t)0xFFFF0000u, AFW_STYLE_FILL };
        float flt[3] = { 0, 0, 10 }; /* needs 5 floats */
        check("truncated DRAW_RECT floats rejected", afw_gfx_validate_dl(bad_rect, 3, flt, 3, 0) != 0);
    }
    {
        int32_t bad_text[] = { AFW_OP_DRAW_TEXT, 2, -1, (int32_t)0xFFFFFFFFu, 400, 0 };
        float flt[3] = { 10, 20, 14 };
        check("out-of-range DRAW_TEXT string index rejected", afw_gfx_validate_dl(bad_text, 6, flt, 3, 1) != 0);
    }
    {
        int32_t bad_grad[] = { AFW_OP_DRAW_GRADIENT_RRECT, AFW_GRAD_LINEAR, 1, (int32_t)0xFFFF0000u };
        float flt[11] = {0};
        check("gradient with <2 stops rejected", afw_gfx_validate_dl(bad_grad, 4, flt, 11, 0) != 0);
    }
    {
        int32_t bad_path[] = { AFW_OP_DRAW_PATH, (int32_t)0xFFFFFFFFu, AFW_STYLE_FILL, AFW_FILL_WINDING, 1, 77 };
        float flt[1] = { 1.0f };
        check("invalid path verb rejected", afw_gfx_validate_dl(bad_path, 6, flt, 1, 0) != 0);
    }
    {
        int32_t ok_ops[] = { AFW_OP_CLEAR, (int32_t)0xFF102030u };
        check("valid CLEAR accepted", afw_gfx_validate_dl(ok_ops, 2, NULL, 0, 0) == 0);
    }
}

static void run_backend_suite(const char *mode, const char *expect_name, int is_d2d) {
    const int32_t W = 220, H = 140;
    uint32_t *px = (uint32_t *)calloc((size_t)W * (size_t)H, sizeof(uint32_t));
    char bname[64];
    int32_t init_rc;

    printf("2. Backend suite (%s)\n", mode);
    afw_host_set_headless(1);
    afw_gfx_set_mode(mode);
    init_rc = afw_gfx_init(W, H);
    check("afw_gfx_init succeeds", init_rc >= 0 && (is_d2d ? (init_rc == 1) : (init_rc == 0)));
    afw_gfx_get_backend_name(bname, (int32_t)sizeof bname);
    check("backend name matches expected", strcmp(bname, expect_name) == 0);

    /* Upload texture id=7 gen=1 (4x4 green) */
    {
        uint32_t green16[16];
        int i;
        for (i = 0; i < 16; i++) green16[i] = 0xFF00E040u;
        check("upload_texture gen=1 succeeds", afw_gfx_upload_texture(7, 1, 4, 4, green16) == 0);
    }

    /* Build a comprehensive DisplayList exercising clear, rect, matrix rotation,
     * clipRect, linear gradient, even-odd donut path, texture blit, saveLayer alpha,
     * and Latin + Hebrew text. */
    {
        int32_t ops[256];
        float   flt[256];
        const char *strs[3] = { "Hello", "\xD7\xA9\xD7\x9C\xD7\x95\xD7\x9D", "sans-serif" };
        int32_t oi = 0, fi = 0;

        /* 1. Clear to dark blue-gray #102030 */
        ops[oi++] = AFW_OP_CLEAR; ops[oi++] = (int32_t)0xFF102030u;

        /* 2. Solid red rect (10,10)-(40,30) */
        ops[oi++] = AFW_OP_DRAW_RECT; ops[oi++] = (int32_t)0xFFFF0000u; ops[oi++] = AFW_STYLE_FILL;
        flt[fi++] = 10; flt[fi++] = 10; flt[fi++] = 40; flt[fi++] = 30; flt[fi++] = 1;

        /* 3. 90-degree clockwise rotation around (60,10): rect (0,0)-(20,10) -> lands at x=[50,60], y=[10,30] */
        ops[oi++] = AFW_OP_SAVE;
        ops[oi++] = AFW_OP_SET_MATRIX;
        /* Android rotate(90): m00=0, m01=-1, m02=60, m10=1, m11=0, m12=10 */
        flt[fi++] = 0.0f; flt[fi++] = -1.0f; flt[fi++] = 60.0f;
        flt[fi++] = 1.0f; flt[fi++] =  0.0f; flt[fi++] = 10.0f;
        ops[oi++] = AFW_OP_DRAW_RECT; ops[oi++] = (int32_t)0xFF0000FFu; ops[oi++] = AFW_STYLE_FILL;
        flt[fi++] = 0; flt[fi++] = 0; flt[fi++] = 20; flt[fi++] = 10; flt[fi++] = 1;
        ops[oi++] = AFW_OP_RESTORE;

        /* 4. Clip rect (70,10)-(85,30) with wider yellow rect (70,10)-(105,30) */
        ops[oi++] = AFW_OP_SAVE;
        ops[oi++] = AFW_OP_CLIP_RECT;
        flt[fi++] = 70; flt[fi++] = 10; flt[fi++] = 85; flt[fi++] = 30;
        ops[oi++] = AFW_OP_DRAW_RECT; ops[oi++] = (int32_t)0xFFFFFF00u; ops[oi++] = AFW_STYLE_FILL;
        flt[fi++] = 70; flt[fi++] = 10; flt[fi++] = 105; flt[fi++] = 30; flt[fi++] = 1;
        ops[oi++] = AFW_OP_RESTORE;

        /* 5. Linear gradient red -> blue across (110,10)-(210,30) */
        ops[oi++] = AFW_OP_DRAW_GRADIENT_RRECT;
        ops[oi++] = AFW_GRAD_LINEAR;
        ops[oi++] = 2;
        ops[oi++] = (int32_t)0xFFFF0000u;
        ops[oi++] = (int32_t)0xFF0000FFu;
        flt[fi++] = 110; flt[fi++] = 10; flt[fi++] = 210; flt[fi++] = 30; /* bounds */
        flt[fi++] = 0;   flt[fi++] = 0;  /* rx, ry */
        flt[fi++] = 110; flt[fi++] = 20; flt[fi++] = 210; flt[fi++] = 20; /* start -> end */
        flt[fi++] = 0.0f; flt[fi++] = 1.0f; /* stop positions */

        /* 6. EVEN_ODD hollow square donut: outer (10,45)-(50,85), inner hole (20,55)-(40,75) */
        ops[oi++] = AFW_OP_DRAW_PATH;
        ops[oi++] = (int32_t)0xFF00FFFFu;
        ops[oi++] = AFW_STYLE_FILL;
        ops[oi++] = AFW_FILL_EVEN_ODD;
        ops[oi++] = 10; /* 5 cmds outer + 5 cmds inner */
        ops[oi++] = AFW_PATH_MOVE; ops[oi++] = AFW_PATH_LINE; ops[oi++] = AFW_PATH_LINE; ops[oi++] = AFW_PATH_LINE; ops[oi++] = AFW_PATH_CLOSE;
        ops[oi++] = AFW_PATH_MOVE; ops[oi++] = AFW_PATH_LINE; ops[oi++] = AFW_PATH_LINE; ops[oi++] = AFW_PATH_LINE; ops[oi++] = AFW_PATH_CLOSE;
        flt[fi++] = 1.0f; /* strokeW */
        flt[fi++] = 10; flt[fi++] = 45; flt[fi++] = 50; flt[fi++] = 45; flt[fi++] = 50; flt[fi++] = 85; flt[fi++] = 10; flt[fi++] = 85;
        flt[fi++] = 20; flt[fi++] = 55; flt[fi++] = 40; flt[fi++] = 55; flt[fi++] = 40; flt[fi++] = 75; flt[fi++] = 20; flt[fi++] = 75;

        /* 7. Texture blit at (60,45)-(90,75) */
        ops[oi++] = AFW_OP_DRAW_BITMAP; ops[oi++] = 7; ops[oi++] = 255;
        flt[fi++] = 0; flt[fi++] = 0; flt[fi++] = 4; flt[fi++] = 4;
        flt[fi++] = 60; flt[fi++] = 45; flt[fi++] = 90; flt[fi++] = 75;

        /* 8. SaveLayer 50% alpha with white rect at (100,45)-(140,85) */
        ops[oi++] = AFW_OP_SAVE_LAYER; ops[oi++] = 128;
        flt[fi++] = 100; flt[fi++] = 45; flt[fi++] = 140; flt[fi++] = 85;
        ops[oi++] = AFW_OP_DRAW_RECT; ops[oi++] = (int32_t)0xFFFFFFFFu; ops[oi++] = AFW_STYLE_FILL;
        flt[fi++] = 100; flt[fi++] = 45; flt[fi++] = 140; flt[fi++] = 85; flt[fi++] = 1;
        ops[oi++] = AFW_OP_RESTORE;

        /* 9. Text (Latin + Hebrew) at y=118 */
        ops[oi++] = AFW_OP_DRAW_TEXT; ops[oi++] = 0; ops[oi++] = 2; ops[oi++] = (int32_t)0xFFFFFFFFu; ops[oi++] = 700; ops[oi++] = 0;
        flt[fi++] = 12; flt[fi++] = 118; flt[fi++] = 22;
        ops[oi++] = AFW_OP_DRAW_TEXT; ops[oi++] = 1; ops[oi++] = 2; ops[oi++] = (int32_t)0xFFFFFFFFu; ops[oi++] = 400; ops[oi++] = 0;
        flt[fi++] = 110; flt[fi++] = 118; flt[fi++] = 22;

        check("submit_frame succeeds", afw_gfx_submit_frame(ops, oi, flt, fi, strs, 3, W, H) == 0);
        check("read_pixels succeeds", afw_gfx_read_pixels(px, W, H) == 0);

        /* Verify rendered pixels */
        {
            uint32_t bg = px[2 * W + 2];
            uint32_t red = px[20 * W + 25];
            uint32_t rot = px[20 * W + 55];
            uint32_t rot_out = px[15 * W + 65];
            uint32_t clip_in = px[20 * W + 75];
            uint32_t clip_out = px[20 * W + 95];
            uint32_t g_left = px[20 * W + 115];
            uint32_t g_mid  = px[20 * W + 160];
            uint32_t g_right = px[20 * W + 205];
            uint32_t donut_ring = px[50 * W + 30];
            uint32_t donut_hole = px[65 * W + 30];
            uint32_t tex_px = px[60 * W + 75];
            uint32_t layer_px = px[65 * W + 120];

            check("clear color matches #102030",
                  abs(px_r(bg) - 0x10) <= 2 && abs(px_g(bg) - 0x20) <= 2 && abs(px_b(bg) - 0x30) <= 2);
            check("solid red rect filled accurately",
                  px_r(red) > 240 && px_g(red) < 15 && px_b(red) < 15);
            check("90-deg rotated blue rect lands at exact transposed coordinates",
                  px_b(rot) > 240 && px_r(rot) < 15 && px_b(rot_out) < 80);
            check("clipRect preserves inside and rejects outside",
                  px_r(clip_in) > 240 && px_g(clip_in) > 240 && px_r(clip_out) < 40);
            check("linear gradient interpolates smoothly red -> purple -> blue",
                  px_r(g_left) > 200 && px_b(g_left) < 60 &&
                  px_r(g_mid) > 80 && px_b(g_mid) > 80 &&
                  px_b(g_right) > 200 && px_r(g_right) < 60);
            check("EVEN_ODD path fills ring and leaves center hole intact",
                  px_g(donut_ring) > 230 && px_b(donut_ring) > 230 &&
                  abs(px_r(donut_hole) - 0x10) <= 3 && abs(px_g(donut_hole) - 0x20) <= 3);
            check("uploaded bitmap texture blits green",
                  px_g(tex_px) > 200 && px_r(tex_px) < 20);
            check("saveLayer 50% alpha blends white over dark bg to mid-gray",
                  px_r(layer_px) > 100 && px_r(layer_px) < 180 &&
                  px_g(layer_px) > 100 && px_g(layer_px) < 190);
        }

        if (is_d2d) {
            /* Verify DirectWrite rendered actual bright Latin & Hebrew text pixels */
            int latin_lit = 0, hebrew_lit = 0, x, y;
            for (y = 95; y < 126; y++) {
                for (x = 10; x < 95; x++) {
                    if (px_r(px[y * W + x]) > 120) latin_lit++;
                }
                for (x = 105; x < 210; x++) {
                    if (px_r(px[y * W + x]) > 120) hebrew_lit++;
                }
            }
            check("DirectWrite rendered Latin text pixels", latin_lit >= 15);
            check("DirectWrite rendered Hebrew RTL text pixels", hebrew_lit >= 15);
        }
    }

    /* Text measurement & metrics + custom in-memory font registration */
    {
        float m4[4] = {0, 0, 0, 0};
        float wl = afw_gfx_measure_text("Hello World", "sans-serif", 20.0f, 400, 0, m4);
        float wh = afw_gfx_measure_text("\xD7\xA9\xD7\x9C\xD7\x95\xD7\x9D", "sans-serif", 20.0f, 700, 0, NULL);
        check("measure_text Latin positive width & valid ascent/descent metrics",
              wl > 30.0f && m4[1] < -5.0f && m4[2] > 1.0f);
        check("measure_text Hebrew positive width", wh > 10.0f);

        /* Garbage font bytes must be rejected cleanly without crashing */
        {
            const uint8_t junk[32] = "not-a-valid-truetype-font-blob!";
            check("register_font rejects invalid magic bytes cleanly",
                  is_d2d ? (afw_gfx_register_font("assets/fonts/bad.ttf", junk, (int32_t)sizeof(junk)) < 0)
                         : (afw_gfx_register_font("assets/fonts/bad.ttf", junk, (int32_t)sizeof(junk)) == 0));
        }
#if defined(_WIN32)
        if (is_d2d) {
            /* Load a real system TTF into memory to exercise IDWriteInMemoryFontFileLoader end-to-end */
            FILE *fp = fopen("C:\\Windows\\Fonts\\consola.ttf", "rb");
            if (!fp) fp = fopen("C:\\Windows\\Fonts\\arial.ttf", "rb");
            if (fp) {
                fseek(fp, 0, SEEK_END);
                long fsz = ftell(fp);
                fseek(fp, 0, SEEK_SET);
                if (fsz > 64 && fsz < 16 * 1024 * 1024) {
                    uint8_t *fbuf = (uint8_t *)malloc((size_t)fsz);
                    if (fbuf && fread(fbuf, 1, (size_t)fsz, fp) == (size_t)fsz) {
                        check("d2d register_font loads real TTF bytes into DirectWrite",
                              afw_gfx_register_font("assets/fonts/afw_custom_test.ttf", fbuf, (int32_t)fsz) == 0);
                        float wc = afw_gfx_measure_text("CustomFont123", "afw_custom_test", 18.0f, 400, 0, NULL);
                        check("measure_text succeeds with registered custom font stem alias", wc > 20.0f);
                    }
                    free(fbuf);
                }
                fclose(fp);
            }
        }
#endif
    }

    /* Texture generation update (gen=2 magenta) + resize */
    {
        uint32_t mag16[16];
        int i;
        int32_t ops[8];
        float flt[8];
        for (i = 0; i < 16; i++) mag16[i] = 0xFFFF00FFu;
        check("upload_texture gen=2 updates texture", afw_gfx_upload_texture(7, 2, 4, 4, mag16) == 0);
        check("resize 220x140 -> 100x80 succeeds", afw_gfx_resize(100, 80) == 0);
        ops[0] = AFW_OP_CLEAR; ops[1] = (int32_t)0xFF000000u;
        ops[2] = AFW_OP_DRAW_BITMAP; ops[3] = 7; ops[4] = 255;
        flt[0] = 0; flt[1] = 0; flt[2] = 4; flt[3] = 4;
        flt[4] = 10; flt[5] = 10; flt[6] = 50; flt[7] = 50;
        check("submit_frame after resize succeeds", afw_gfx_submit_frame(ops, 5, flt, 8, NULL, 0, 100, 80) == 0);
        check("read_pixels after resize shows updated gen=2 magenta texture",
              afw_gfx_read_pixels(px, 100, 80) == 0 &&
              px_r(px[30 * 100 + 30]) > 240 && px_b(px[30 * 100 + 30]) > 240 && px_g(px[30 * 100 + 30]) < 15);
    }

    /* End-to-end final screenshot on both actual graphics backends. */
    {
        const char *shot = "afw_gfx_final_test.bmp";
        int32_t clear[] = { AFW_OP_CLEAR, (int32_t)0xff123456u };
        FILE *f;
        uint32_t pixel = 0;
        remove(shot);
        afw_host_set_screenshot(shot);
        check("A4 backend first frame succeeds", afw_gfx_submit_frame(clear, 2, NULL, 0, NULL, 0, 100, 80) == 0);
        f = fopen(shot, "rb");
        check("A4 backend has no per-frame BMP", f == NULL);
        if (f) fclose(f);
        clear[1] = (int32_t)0xffabcdefu;
        check("A4 backend final frame succeeds", afw_gfx_submit_frame(clear, 2, NULL, 0, NULL, 0, 100, 80) == 0);
        check("A4 backend final screenshot succeeds", afw_host_finish_screenshot() == 0);
        f = fopen(shot, "rb");
        check("A4 backend BMP contains final frame", f && fseek(f, 54, SEEK_SET) == 0 &&
              fread(&pixel, sizeof pixel, 1, f) == 1 &&
              (pixel & 0x00ffffffu) == 0x00abcdefu);
        if (f) fclose(f);
        remove(shot);
        check("A4 backend request consumed", afw_host_finish_screenshot() == 0);
        f = fopen(shot, "rb");
        check("A4 backend does not rewrite consumed request", f == NULL);
        if (f) fclose(f);
        afw_host_set_screenshot(NULL);
        remove(shot);
    }

    afw_gfx_destroy_texture(7);
    afw_gfx_shutdown();
    free(px);
}

int main(void) {
    setvbuf(stdout, NULL, _IONBF, 0);
    printf("=== gfx_test: V2 Phase 4 modular graphics backend ===\n");
    test_validator();
    run_backend_suite("software", "software", 0);
#if defined(_WIN32)
    run_backend_suite("d2d", "d2d", 1);
#endif
    printf("\ngfx_test: %d passed, %d failed\n", g_pass, g_fail);
    return g_fail ? 1 : 0;
}
