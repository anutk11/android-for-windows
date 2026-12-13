/*
 * win_host.h - Native Windows GUI window, DIB framebuffer, input events,
 * BMP screenshot export, and WinMM (waveOut) PCM audio bridge for Android
 * apps running on real Android 14 libart.so (Gates G4/G5).
 *
 * All Win32 calls live inside src/win_host.c (Rule 8).
 */
#ifndef AFW_WIN_HOST_H
#define AFW_WIN_HOST_H

#include <stdint.h>
#include "platform.h"

#ifdef __cplusplus
extern "C" {
#endif

#define AFW_EV_NONE       0
#define AFW_EV_TOUCH_DOWN 1
#define AFW_EV_TOUCH_MOVE 2
#define AFW_EV_TOUCH_UP   3
#define AFW_EV_KEY_DOWN   4
#define AFW_EV_KEY_UP     5
#define AFW_EV_CHAR       6
#define AFW_EV_RESIZE     7
#define AFW_EV_QUIT       8
#define AFW_EV_SCROLL     9

typedef struct {
    int32_t type;
    int32_t x;
    int32_t y;
    int32_t mods;
} afw_host_event;

/* Host-side CLI configuration (called from main.c before executing launcher). */
void afw_host_set_headless(int on);
void afw_host_set_size(int width, int height);
void afw_host_set_screenshot(const char *bmp_path);
void afw_host_add_inject_click(int x, int y);
void afw_host_add_inject_swipe(int x1, int y1, int x2, int y2);
void afw_host_set_auto_exit_ms(int ms);
void afw_host_mark_process_start(void);

/* Decoupled accessors used by modular graphics backends (src/gfx_backend.c, src/gfx_d2d.cpp). */
void       *afw_host_get_hwnd(void);
int         afw_host_is_headless(void);
const char *afw_host_get_screenshot_path(void);
void        afw_host_set_gpu_paint_cb(void (*cb)(void));
void        afw_host_notify_gpu_frame(int32_t width, int32_t height, const uint32_t *optional_argb);
/* Host-only diagnostic: successful software framebuffer copies since window creation. */
uint64_t    afw_host_software_copy_count(void);

/* SYSV-ABI host bridge functions exposed to Android native code via bionic_shim.c. */
SYSV int32_t afw_host_window_create(const char *title, int32_t width, int32_t height);
SYSV int32_t afw_host_present(const uint32_t *argb_pixels, int32_t width, int32_t height);
SYSV int32_t afw_host_poll_event(afw_host_event *ev_out);
/* Wait for OS/input/Java work or the earliest synthetic input/exit deadline. */
SYSV int32_t afw_host_wait_events(int64_t timeout_ms);
SYSV void    afw_host_get_size(int32_t *width_out, int32_t *height_out);
SYSV int32_t afw_host_audio_open(int32_t sample_rate, int32_t channels, int32_t bits);
SYSV int32_t afw_host_audio_write(int32_t handle, const void *pcm, int32_t bytes);
SYSV int32_t afw_host_audio_close(int32_t handle);
SYSV int32_t afw_host_audio_rec_open(int32_t sample_rate, int32_t channels, int32_t bits);
SYSV int32_t afw_host_audio_rec_read(int32_t handle, void *pcm_out, int32_t bytes);
SYSV int32_t afw_host_audio_rec_close(int32_t handle);
SYSV void    afw_host_sleep_ms(int32_t ms);
SYSV void    afw_host_get_stats(int32_t *frames_out, int64_t *audio_bytes_out);
/* out6: [0]=startup_ms, [1]=elapsed_ms, [2]=frames, [3]=peak_rss_kb, [4]=cur_rss_kb, [5]=private_kb */
SYSV int32_t afw_host_get_metrics(int64_t out6[6]);

/* Pillars 2 & 3: Windows Imaging Component (PNG/JPEG/GIF/WebP), Media Foundation
 * (MP3/AAC/FLAC/OGG/WAV/MP4), Win32 TrueType Unicode/Hebrew text, user folders,
 * native Win32 File Picker (GetOpenFileNameW), and Location/GPS provider. */
SYSV uint32_t *afw_host_decode_image_alloc(const uint8_t *data, int32_t len,
                                           int32_t *out_w, int32_t *out_h);
SYSV int16_t  *afw_host_media_decode_alloc(const char *path, int32_t *out_samples,
                                           int32_t *out_rate, int32_t *out_channels);
SYSV void      afw_host_free_buf(void *ptr);
SYSV int32_t   afw_host_draw_text_ttf(uint32_t *fb, int32_t fb_w, int32_t fb_h,
                                      const int32_t clip[4], const char *utf8_text,
                                      float x, float baseline_y, float px_size,
                                      uint32_t argb, int32_t bold);
SYSV float     afw_host_measure_text_ttf(const char *utf8_text, float px_size, int32_t bold);
SYSV int32_t   afw_host_get_user_dir(const char *kind, char *buf, int32_t bufsz);
SYSV int32_t   afw_host_clipboard_set(const char *utf8_text);
SYSV int32_t   afw_host_clipboard_get(char *buf, int32_t bufsz);
SYSV int32_t   afw_host_pick_file(const char *mime_filter, char *out_path, int32_t out_cap);
SYSV int32_t   afw_host_get_location(double out6[6]);
SYSV int32_t   afw_host_open_url(const char *url);
SYSV int32_t   afw_host_verify_user(const char *title, const char *subtitle);

/* Track 2: Microsoft Edge WebView2 native Chromium bridge on Windows (falls back
 * cleanly to pure-Java WebView when headless or WebView2Loader.dll is absent). */
SYSV int32_t   afw_host_webview_create(int32_t x, int32_t y, int32_t w, int32_t h);
SYSV int32_t   afw_host_webview_navigate(int32_t handle, const char *url);
SYSV int32_t   afw_host_webview_load_html(int32_t handle, const char *html);
SYSV int32_t   afw_host_webview_eval_js(int32_t handle, const char *script);
SYSV int32_t   afw_host_webview_set_bounds(int32_t handle, int32_t x, int32_t y,
                                           int32_t w, int32_t h, int32_t visible);
SYSV int32_t   afw_host_webview_go_back(int32_t handle);
SYSV int32_t   afw_host_webview_go_forward(int32_t handle);
SYSV int32_t   afw_host_webview_reload(int32_t handle);
SYSV int32_t   afw_host_webview_destroy(int32_t handle);

#ifdef __cplusplus
}
#endif

#endif
