/*
 * gfx_backend.h - Modular 2D Graphics & Typography Backend Interface (V2 Phase 4).
 *
 * Isolates all GPU/OS rendering behind a clean vtable (afw_gfx_backend_t):
 *   - Primary Windows backend: Direct2D 1 + DirectWrite 3 (src/gfx_d2d.cpp)
 *     - Interactive mode: GPU ID2D1HwndRenderTarget directly to HWND (zero CPU readback).
 *     - Headless CI mode: IWICBitmap + ID2D1RenderTarget (identical D2D/DWrite pipeline).
 *     - Fonts: Android 14 art/fonts/ TTFs + APK custom in-memory TTF/OTF + Windows fallback.
 *   - Portable fallback backend: C11 software DisplayList rasterizer (src/gfx_sw.c)
 *     - Used on Linux ASan+UBSan, --gfx=software, or if D2D is unavailable.
 *
 * All DisplayList buffers are strictly bounds-checked before dispatch to any backend.
 */
#ifndef AFW_GFX_BACKEND_H
#define AFW_GFX_BACKEND_H

#include <stdint.h>
#include "platform.h"

#ifdef __cplusplus
extern "C" {
#endif

/* DisplayList opcodes */
#define AFW_OP_CLEAR               1  /* ops:+1 [argb], floats:+0 */
#define AFW_OP_SAVE                2  /* ops:+0, floats:+0 */
#define AFW_OP_SAVE_LAYER          3  /* ops:+1 [alpha], floats:+4 [l,t,r,b] */
#define AFW_OP_RESTORE             4  /* ops:+0, floats:+0 */
#define AFW_OP_SET_MATRIX          5  /* ops:+0, floats:+6 [m00,m01,m02,m10,m11,m12] */
#define AFW_OP_CLIP_RECT           6  /* ops:+0, floats:+4 [l,t,r,b] */
#define AFW_OP_DRAW_RECT           7  /* ops:+2 [argb,style], floats:+5 [l,t,r,b,strokeW] */
#define AFW_OP_DRAW_RRECT          8  /* ops:+2 [argb,style], floats:+7 [l,t,r,b,rx,ry,strokeW] */
#define AFW_OP_DRAW_OVAL           9  /* ops:+2 [argb,style], floats:+5 [l,t,r,b,strokeW] */
#define AFW_OP_DRAW_LINE          10  /* ops:+1 [argb], floats:+5 [x0,y0,x1,y1,strokeW] */
#define AFW_OP_DRAW_PATH          11  /* ops:+4+ncmds [argb,style,fillMode,ncmds, verbs...], floats:+1+2*pts [strokeW, xy...] */
#define AFW_OP_DRAW_GRADIENT_RRECT 12 /* ops:+2+nStops [gradType,nStops, colors...], floats:+10+nStops [l,t,r,b,rx,ry,x0,y0,x1,y1, pos...] */
#define AFW_OP_DRAW_BITMAP        13  /* ops:+2 [texId,alpha], floats:+8 [sl,st,sr,sb,dl,dt,dr,db] */
#define AFW_OP_DRAW_TEXT          14  /* ops:+5 [textIdx,familyIdx,argb,weight,flags], floats:+3 [x,baselineY,pxSize] */
#define AFW_OP_CLIP_PATH          15  /* ops:+2+ncmds [fillMode,ncmds, verbs...], floats:+2*pts [xy...] */

/* Paint style values */
#define AFW_STYLE_FILL            0
#define AFW_STYLE_STROKE          1
#define AFW_STYLE_FILL_AND_STROKE 2

/* Path verbs */
#define AFW_PATH_MOVE             0
#define AFW_PATH_LINE             1
#define AFW_PATH_CLOSE            2

/* Path fill rules */
#define AFW_FILL_WINDING          0
#define AFW_FILL_EVEN_ODD         1

/* Gradient types */
#define AFW_GRAD_LINEAR           0
#define AFW_GRAD_RADIAL           1

/* Text flags bitfield */
#define AFW_TEXT_ITALIC           (1 << 0)
#define AFW_TEXT_ALIGN_MASK       (3 << 1)
#define AFW_TEXT_ALIGN_LEFT       (0 << 1)
#define AFW_TEXT_ALIGN_CENTER     (1 << 1)
#define AFW_TEXT_ALIGN_RIGHT      (2 << 1)
#define AFW_TEXT_UNDERLINE        (1 << 3)
#define AFW_TEXT_STRIKETHRU       (1 << 4)

#define AFW_GFX_MAX_GRAD_STOPS    16
#define AFW_GFX_MAX_PATH_CMDS     65536
#define AFW_GFX_MAX_TEXT_LEN      65536

typedef struct afw_gfx_backend {
    const char *name;
    int   (*init)(int32_t width, int32_t height, void *native_hwnd, int headless);
    int   (*resize)(int32_t width, int32_t height);
    void  (*shutdown)(void);
    int   (*set_font_dir)(const char *dir_utf8);
    int   (*register_font)(const char *alias_utf8, const uint8_t *ttf_bytes, int32_t len);
    int   (*upload_texture)(int32_t tex_id, int32_t generation, int32_t w, int32_t h,
                            const uint32_t *argb_pixels);
    void  (*destroy_texture)(int32_t tex_id);
    float (*measure_text)(const char *utf8, const char *family_utf8, float px_size,
                          int32_t weight, int32_t italic, float out_metrics4[4]);
    int   (*submit_frame)(const int32_t *ops, int32_t nops,
                          const float *floats, int32_t nfloats,
                          const char *const *strings, int32_t nstrings,
                          int32_t width, int32_t height);
    int   (*read_pixels)(uint32_t *out_argb, int32_t width, int32_t height);
    void  (*on_paint)(void);
} afw_gfx_backend_t;

/* Built-in backend descriptors */
const afw_gfx_backend_t *afw_gfx_sw_backend(void);
#if defined(_WIN32)
const afw_gfx_backend_t *afw_gfx_d2d_backend(void);
#endif

/* Host-side configuration & lifecycle (called from main.c / win_host.c / tests) */
void afw_gfx_set_mode(const char *mode); /* "auto", "d2d", "software" */
void afw_gfx_set_font_dir(const char *dir_utf8);
const char *afw_gfx_active_name(void);
int  afw_gfx_is_gpu_active(void);
void afw_gfx_on_paint(void);
void afw_gfx_shutdown(void);
int  afw_gfx_read_pixels(uint32_t *out_argb, int32_t width, int32_t height);

/* Pure validation helper (callable standalone in unit tests) */
int  afw_gfx_validate_dl(const int32_t *ops, int32_t nops,
                         const float *floats, int32_t nfloats,
                         int32_t nstrings);

/* SYSV-ABI host bridge functions exposed to Android native code via bionic_shim.c */
SYSV int32_t afw_gfx_init(int32_t width, int32_t height);
SYSV int32_t afw_gfx_resize(int32_t width, int32_t height);
SYSV int32_t afw_gfx_get_backend_name(char *buf, int32_t bufsz);
SYSV int32_t afw_gfx_register_font(const char *alias_utf8, const uint8_t *ttf_bytes, int32_t len);
SYSV int32_t afw_gfx_upload_texture(int32_t tex_id, int32_t generation, int32_t w, int32_t h,
                                    const uint32_t *argb_pixels);
SYSV void    afw_gfx_destroy_texture(int32_t tex_id);
SYSV float   afw_gfx_measure_text(const char *utf8, const char *family_utf8, float px_size,
                                  int32_t weight, int32_t italic, float out_metrics4[4]);
SYSV int32_t afw_gfx_submit_frame(const int32_t *ops, int32_t nops,
                                  const float *floats, int32_t nfloats,
                                  const char *const *strings, int32_t nstrings,
                                  int32_t width, int32_t height);

#ifdef __cplusplus
}
#endif

#endif /* AFW_GFX_BACKEND_H */
