/*
 * win_host.c - Native Win32 window, DIB framebuffer presenter, mouse/keyboard
 * input event queue, BMP screenshot writer, and WinMM waveOut audio bridge.
 *
 * Interactive mode: opens a real resizable Win32 HWND window, blits ARGB_8888
 * Android Canvas frames via StretchDIBits, forwards mouse -> touch and keyboard
 * events, and streams PCM audio to the Windows default audio device.
 *
 * Headless mode (--headless): runs without creating a desktop HWND or opening
 * hardware audio, supports scripted --inject-click=X,Y, --screenshot=FILE.bmp,
 * and --auto-exit=MS for deterministic automated CI verification.
 */
#include "win_host.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#if defined(_WIN32)
#ifndef _WIN32_WINNT
#define _WIN32_WINNT 0x0A00
#endif
#ifndef PSAPI_VERSION
#define PSAPI_VERSION 2
#endif
#ifndef COBJMACROS
#define COBJMACROS
#endif
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <psapi.h>
#include <commdlg.h>
#include <shellapi.h>
#include <mmsystem.h>
#include <objbase.h>
#include <wincodec.h>
#include <mfapi.h>
#include <mfidl.h>
#include <mfreadwrite.h>
#pragma comment(lib, "user32.lib")
#pragma comment(lib, "gdi32.lib")
#pragma comment(lib, "comdlg32.lib")
#pragma comment(lib, "shell32.lib")
#pragma comment(lib, "winmm.lib")
#pragma comment(lib, "ole32.lib")
#pragma comment(lib, "windowscodecs.lib")
#pragma comment(lib, "mfplat.lib")
#pragma comment(lib, "mfreadwrite.lib")
#pragma comment(lib, "mfuuid.lib")
#else
#include <pthread.h>
#include <sys/resource.h>
#include <time.h>
#include <unistd.h>
#endif

#define EV_QUEUE_CAP 256
#define MAX_INJECT_CLICKS 16

static int   g_headless = 0;
static int   g_cfg_w = 420;
static int   g_cfg_h = 760;
static char  g_screenshot_path[512];
static int g_screenshot_done = 0;
static int (*g_gpu_capture_cb)(uint32_t *, int32_t, int32_t) = NULL;
static char  g_app_guest_prefix[128];
static char  g_app_host_apk_dir[1024];
static char  g_app_host_data_dir[1024];
static int   g_inject_x[MAX_INJECT_CLICKS];
static int   g_inject_y[MAX_INJECT_CLICKS];
static int   g_inject_x2[MAX_INJECT_CLICKS];
static int   g_inject_y2[MAX_INJECT_CLICKS];
static int   g_inject_is_swipe[MAX_INJECT_CLICKS];
static int   g_ninject = 0;
static int   g_inject_idx = 0;
static int   g_inject_stage = 0; /* 0=idle, 1..N=down/moves, last=up */
static uint64_t g_inject_last_ms = 0;
static int   g_auto_exit_ms = 0;
static int   g_auto_exit_sent = 0;

static afw_host_event g_evq[EV_QUEUE_CAP];
static int   g_ev_head = 0, g_ev_tail = 0;

static uint32_t *g_fb = NULL;
static size_t g_fb_capacity = 0; /* pixels, independent of GPU geometry */
static int g_fb_valid = 0;
static uint64_t g_software_copies = 0;
uint64_t afw_host_software_copy_count(void) { return g_software_copies; }
static int32_t   g_fb_w = 0, g_fb_h = 0;
static int32_t   g_frames = 0;
static int64_t   g_audio_bytes = 0;
static uint64_t  g_proc_start_ms = 0;
static uint64_t  g_start_ms = 0;
static uint64_t  g_first_frame_ms = 0;

void afw_host_set_app_data_dir(const char *guest_prefix, const char *host_apk_dir,
                               const char *host_data_dir) {
    size_t n;
    g_app_guest_prefix[0] = '\0';
    g_app_host_apk_dir[0] = '\0';
    g_app_host_data_dir[0] = '\0';
    if (guest_prefix && guest_prefix[0]) {
        n = strlen(guest_prefix);
        while (n > 1 && guest_prefix[n - 1] == '/') n--;
        if (n >= sizeof g_app_guest_prefix) n = sizeof g_app_guest_prefix - 1;
        memcpy(g_app_guest_prefix, guest_prefix, n);
        g_app_guest_prefix[n] = '\0';
    }
    if (host_apk_dir && host_apk_dir[0]) {
        n = strlen(host_apk_dir);
        while (n > 1 && (host_apk_dir[n - 1] == '/' || host_apk_dir[n - 1] == '\\')) {
            if (n == 3 && host_apk_dir[1] == ':') break;
            n--;
        }
        if (n >= sizeof g_app_host_apk_dir) n = sizeof g_app_host_apk_dir - 1;
        memcpy(g_app_host_apk_dir, host_apk_dir, n);
        g_app_host_apk_dir[n] = '\0';
    }
    if (host_data_dir && host_data_dir[0]) {
        n = strlen(host_data_dir);
        while (n > 1 && (host_data_dir[n - 1] == '/' || host_data_dir[n - 1] == '\\')) {
            if (n == 3 && host_data_dir[1] == ':') break;
            n--;
        }
        if (n >= sizeof g_app_host_data_dir) n = sizeof g_app_host_data_dir - 1;
        memcpy(g_app_host_data_dir, host_data_dir, n);
        g_app_host_data_dir[n] = '\0';
    }
}

static int resolve_host_path_utf8(const char *path, char *out, size_t cap) {
    size_t plen;
    if (!path || !path[0] || !out || cap < 2) return 0;
    plen = strlen(g_app_guest_prefix);
    if (plen > 0 && g_app_host_apk_dir[0] &&
        strncmp(path, g_app_guest_prefix, plen) == 0 &&
        (path[plen] == '/' || path[plen] == '\0')) {
        int n = snprintf(out, cap, "%s%s", g_app_host_apk_dir, path + plen);
        return (n > 0 && (size_t)n < cap) ? 1 : 0;
    }
    if (strncmp(path, "/__afw_drv__/", 13) == 0 &&
        ((path[13] >= 'A' && path[13] <= 'Z') || (path[13] >= 'a' && path[13] <= 'z')) &&
        (path[14] == '/' || path[14] == '\0')) {
        int n = snprintf(out, cap, "%c:%s", path[13], path[14] ? path + 14 : "/");
        return (n > 0 && (size_t)n < cap) ? 1 : 0;
    }
    {
        size_t n = strlen(path);
        if (n >= cap) return 0;
        memcpy(out, path, n + 1);
        return 1;
    }
}

static uint64_t now_ms(void) {
#if defined(_WIN32)
    return (uint64_t)GetTickCount64();
#else
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000ULL + (uint64_t)(ts.tv_nsec / 1000000L);
#endif
}

static void ev_push(int32_t type, int32_t x, int32_t y, int32_t mods) {
    int next = (g_ev_tail + 1) % EV_QUEUE_CAP;
    if (next == g_ev_head) return;
    g_evq[g_ev_tail].type = type;
    g_evq[g_ev_tail].x    = x;
    g_evq[g_ev_tail].y    = y;
    g_evq[g_ev_tail].mods = mods;
    g_ev_tail = next;
}

static int ev_pop(afw_host_event *out) {
    if (g_ev_head == g_ev_tail) return 0;
    *out = g_evq[g_ev_head];
    g_ev_head = (g_ev_head + 1) % EV_QUEUE_CAP;
    return 1;
}

static int g_cfg_size_locked = 0;
void afw_host_set_headless(int on) { g_headless = on ? 1 : 0; }
void afw_host_set_size(int w, int h) {
    if (w >= 64 && w <= 4096) { g_cfg_w = w; g_cfg_size_locked = 1; }
    if (h >= 64 && h <= 4096) { g_cfg_h = h; g_cfg_size_locked = 1; }
}
void afw_host_set_screenshot(const char *bmp_path) {
    g_screenshot_done = 0;
    if (!bmp_path) { g_screenshot_path[0] = '\0'; return; }
    if (snprintf(g_screenshot_path, sizeof g_screenshot_path, "%s", bmp_path) >= (int)sizeof g_screenshot_path) {
        g_screenshot_path[0] = '\0';
        fprintf(stderr, "[afw] screenshot path too long\n");
    }
}
void afw_host_add_inject_click(int x, int y) {
    if (g_ninject < MAX_INJECT_CLICKS) {
        g_inject_x[g_ninject] = x;
        g_inject_y[g_ninject] = y;
        g_inject_x2[g_ninject] = x;
        g_inject_y2[g_ninject] = y;
        g_inject_is_swipe[g_ninject] = 0;
        g_ninject++;
    }
}
void afw_host_add_inject_swipe(int x1, int y1, int x2, int y2) {
    if (g_ninject < MAX_INJECT_CLICKS) {
        g_inject_x[g_ninject] = x1;
        g_inject_y[g_ninject] = y1;
        g_inject_x2[g_ninject] = x2;
        g_inject_y2[g_ninject] = y2;
        g_inject_is_swipe[g_ninject] = 1;
        g_ninject++;
    }
}
void afw_host_set_auto_exit_ms(int ms) {
    g_auto_exit_ms = ms > 0 ? ms : 0;
}
static void (*g_gpu_paint_cb)(void) = NULL;
void afw_host_mark_process_start(void) {
    g_proc_start_ms = now_ms();
}
int afw_host_is_headless(void) {
    return g_headless;
}
const char *afw_host_get_screenshot_path(void) {
    return g_screenshot_path;
}
void afw_host_set_gpu_paint_cb(void (*cb)(void)) {
    g_gpu_paint_cb = cb;
}

/* Write top-down 32-bit BGRA Windows BMP file (zero external dependencies). */
static int write_bmp(const char *path, const uint32_t *argb, int32_t w, int32_t h) {
    FILE *f;
    uint8_t hdr[54];
    uint32_t pixel_bytes, file_size;
    int32_t neg_h;
    if (!path || !path[0] || !argb || w <= 0 || h <= 0) return -1;
    if ((uint64_t)w * (uint64_t)h > 16777216ULL) return -1;
    pixel_bytes = (uint32_t)w * (uint32_t)h * 4u;
    file_size = 54u + pixel_bytes;
    neg_h = -h; /* top-down DIB */
    memset(hdr, 0, sizeof hdr);
    hdr[0] = 'B'; hdr[1] = 'M';
    memcpy(hdr + 2, &file_size, 4);
    hdr[10] = 54;
    hdr[14] = 40; /* BITMAPINFOHEADER */
    memcpy(hdr + 18, &w, 4);
    memcpy(hdr + 22, &neg_h, 4);
    hdr[26] = 1;  /* planes */
    hdr[28] = 32; /* bpp */
    memcpy(hdr + 34, &pixel_bytes, 4);
    f = fopen(path, "wb");
    if (!f) return -1;
    /* Android ARGB_8888 (0xAARRGGBB on little-endian) is literally BGRA in memory. */
    int ok = fwrite(hdr, 1, sizeof hdr, f) == sizeof hdr &&
             fwrite(argb, 4, (size_t)w * (size_t)h, f) == (size_t)w * (size_t)h;
    if (fclose(f) != 0) ok = 0;
    if (!ok) { (void)remove(path); return -1; }
    return 0;
}

void afw_host_set_gpu_capture_cb(int (*cb)(uint32_t *, int32_t, int32_t)) {
    g_gpu_capture_cb = cb;
}

SYSV int32_t afw_host_finish_screenshot(void) {
    uint32_t *copy;
    int rc;
    if (!g_screenshot_path[0] || g_screenshot_done) return 0;
    if (g_frames <= 0 || g_fb_w <= 0 || g_fb_h <= 0 ||
        (uint64_t)g_fb_w * (uint64_t)g_fb_h > 16777216ULL) return -1;
    if (g_fb_valid) {
        rc = write_bmp(g_screenshot_path, g_fb, g_fb_w, g_fb_h);
    } else {
        if (!g_gpu_capture_cb) return -1;
        copy = (uint32_t *)malloc((size_t)g_fb_w * (size_t)g_fb_h * sizeof *copy);
        if (!copy) return -1;
        rc = g_gpu_capture_cb(copy, g_fb_w, g_fb_h);
        if (rc == 0) rc = write_bmp(g_screenshot_path, copy, g_fb_w, g_fb_h);
        free(copy);
    }
    if (rc == 0) g_screenshot_done = 1;
    return rc;
}

#if defined(_WIN32)
static HWND g_hwnd = NULL;
static int  g_mouse_down = 0;

static int map_vk_to_android_key(WPARAM vk) {
    if (vk >= 'A' && vk <= 'Z') return 29 + (int)(vk - 'A');       /* KEYCODE_A = 29 */
    if (vk >= '0' && vk <= '9') return 7 + (int)(vk - '0');        /* KEYCODE_0 = 7 */
    if (vk >= VK_NUMPAD0 && vk <= VK_NUMPAD9) return 144 + (int)(vk - VK_NUMPAD0);
    if (vk >= VK_F1 && vk <= VK_F12) return 131 + (int)(vk - VK_F1); /* KEYCODE_F1 = 131 */
    switch (vk) {
    case VK_ESCAPE:     return 4;   /* KEYCODE_BACK */
    case VK_RETURN:     return 66;  /* KEYCODE_ENTER */
    case VK_BACK:       return 67;  /* KEYCODE_DEL */
    case VK_DELETE:     return 112; /* KEYCODE_FORWARD_DEL */
    case VK_TAB:        return 61;  /* KEYCODE_TAB */
    case VK_SPACE:      return 62;  /* KEYCODE_SPACE */
    case VK_UP:         return 19;  /* KEYCODE_DPAD_UP */
    case VK_DOWN:       return 20;  /* KEYCODE_DPAD_DOWN */
    case VK_LEFT:       return 21;  /* KEYCODE_DPAD_LEFT */
    case VK_RIGHT:      return 22;  /* KEYCODE_DPAD_RIGHT */
    case VK_HOME:       return 122; /* KEYCODE_MOVE_HOME */
    case VK_END:        return 123; /* KEYCODE_MOVE_END */
    case VK_PRIOR:      return 92;  /* KEYCODE_PAGE_UP */
    case VK_NEXT:       return 93;  /* KEYCODE_PAGE_DOWN */
    case VK_LSHIFT:     return 59;  /* KEYCODE_SHIFT_LEFT */
    case VK_RSHIFT:     return 60;  /* KEYCODE_SHIFT_RIGHT */
    case VK_SHIFT:      return 59;
    case VK_LCONTROL:   return 113; /* KEYCODE_CTRL_LEFT */
    case VK_RCONTROL:   return 114; /* KEYCODE_CTRL_RIGHT */
    case VK_CONTROL:    return 113;
    case VK_LMENU:      return 57;  /* KEYCODE_ALT_LEFT */
    case VK_RMENU:      return 58;  /* KEYCODE_ALT_RIGHT */
    case VK_MENU:       return 57;
    case VK_CAPITAL:    return 115; /* KEYCODE_CAPS_LOCK */
    case VK_VOLUME_UP:  return 24;  /* KEYCODE_VOLUME_UP */
    case VK_VOLUME_DOWN:return 25;  /* KEYCODE_VOLUME_DOWN */
    case VK_VOLUME_MUTE:return 164; /* KEYCODE_VOLUME_MUTE */
    case VK_MEDIA_PLAY_PAUSE: return 85;
    case VK_MEDIA_NEXT_TRACK: return 87;
    case VK_MEDIA_PREV_TRACK: return 88;
    case VK_OEM_MINUS:  return 69;  /* KEYCODE_MINUS */
    case VK_OEM_PLUS:   return 70;  /* KEYCODE_EQUALS */
    case VK_OEM_4:      return 71;  /* KEYCODE_LEFT_BRACKET */
    case VK_OEM_6:      return 72;  /* KEYCODE_RIGHT_BRACKET */
    case VK_OEM_5:      return 73;  /* KEYCODE_BACKSLASH */
    case VK_OEM_1:      return 74;  /* KEYCODE_SEMICOLON */
    case VK_OEM_7:      return 75;  /* KEYCODE_APOSTROPHE */
    case VK_OEM_COMMA:  return 55;  /* KEYCODE_COMMA */
    case VK_OEM_PERIOD: return 56;  /* KEYCODE_PERIOD */
    case VK_OEM_2:      return 76;  /* KEYCODE_SLASH */
    default:            return (int)vk;
    }
}

static int32_t current_key_mods(void) {
    int32_t m = 0;
    if (GetKeyState(VK_SHIFT) & 0x8000)   m |= 0x01; /* META_SHIFT_ON */
    if (GetKeyState(VK_MENU) & 0x8000)    m |= 0x02; /* META_ALT_ON */
    if (GetKeyState(VK_CONTROL) & 0x8000) m |= 0x1000; /* META_CTRL_ON */
    return m;
}

static void blit_to_hdc(HDC hdc, HWND hwnd) {
    RECT rc;
    BITMAPINFO bi;
    if (!g_fb_valid || !g_fb || g_fb_w <= 0 || g_fb_h <= 0) return;
    if (!GetClientRect(hwnd, &rc) || rc.right <= rc.left || rc.bottom <= rc.top) return;
    memset(&bi, 0, sizeof bi);
    bi.bmiHeader.biSize        = sizeof(BITMAPINFOHEADER);
    bi.bmiHeader.biWidth       = g_fb_w;
    bi.bmiHeader.biHeight      = -g_fb_h; /* top-down */
    bi.bmiHeader.biPlanes      = 1;
    bi.bmiHeader.biBitCount    = 32;
    bi.bmiHeader.biCompression = BI_RGB;
    SetStretchBltMode(hdc, (rc.right - rc.left == g_fb_w && rc.bottom - rc.top == g_fb_h)
                              ? COLORONCOLOR : HALFTONE);
    StretchDIBits(hdc, 0, 0, rc.right - rc.left, rc.bottom - rc.top,
                  0, 0, g_fb_w, g_fb_h, g_fb, &bi, DIB_RGB_COLORS, SRCCOPY);
}

static void client_to_fb(HWND hwnd, int *x, int *y) {
    RECT rc;
    if (!hwnd || !x || !y || g_fb_w <= 0 || g_fb_h <= 0) return;
    if (!GetClientRect(hwnd, &rc)) return;
    int cw = rc.right - rc.left;
    int ch = rc.bottom - rc.top;
    if (cw > 0 && ch > 0 && (cw != g_fb_w || ch != g_fb_h)) {
        *x = (*x * g_fb_w) / cw;
        *y = (*y * g_fb_h) / ch;
    }
}

static LRESULT CALLBACK afw_wndproc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
    switch (msg) {
    case WM_PAINT: {
        PAINTSTRUCT ps;
        HDC hdc = BeginPaint(hwnd, &ps);
        if (g_gpu_paint_cb) {
            g_gpu_paint_cb();
        } else {
            blit_to_hdc(hdc, hwnd);
        }
        EndPaint(hwnd, &ps);
        return 0;
    }
    case WM_ERASEBKGND:
        return 1;
#ifdef WM_POINTERDOWN
    case WM_POINTERDOWN: {
        if (IS_POINTER_PRIMARY_WPARAM(wp)) {
            POINT pt = { (int)(short)LOWORD(lp), (int)(short)HIWORD(lp) };
            ScreenToClient(hwnd, &pt);
            int fx = pt.x, fy = pt.y;
            client_to_fb(hwnd, &fx, &fy);
            ev_push(AFW_EV_TOUCH_DOWN, fx, fy, (int32_t)(LOWORD(wp)));
        }
        return 0;
    }
    case WM_POINTERUPDATE: {
        if (IS_POINTER_PRIMARY_WPARAM(wp) && IS_POINTER_INCONTACT_WPARAM(wp)) {
            POINT pt = { (int)(short)LOWORD(lp), (int)(short)HIWORD(lp) };
            ScreenToClient(hwnd, &pt);
            int fx = pt.x, fy = pt.y;
            client_to_fb(hwnd, &fx, &fy);
            ev_push(AFW_EV_TOUCH_MOVE, fx, fy, (int32_t)(LOWORD(wp)));
        }
        return 0;
    }
    case WM_POINTERUP: {
        if (IS_POINTER_PRIMARY_WPARAM(wp)) {
            POINT pt = { (int)(short)LOWORD(lp), (int)(short)HIWORD(lp) };
            ScreenToClient(hwnd, &pt);
            int fx = pt.x, fy = pt.y;
            client_to_fb(hwnd, &fx, &fy);
            ev_push(AFW_EV_TOUCH_UP, fx, fy, (int32_t)(LOWORD(wp)));
        }
        return 0;
    }
#ifdef WM_POINTERCAPTURECHANGED
    case WM_POINTERCAPTURECHANGED:
        g_mouse_down = 0;
        return 0;
#endif
#endif
    case WM_CAPTURECHANGED:
        g_mouse_down = 0;
        return 0;
    case WM_LBUTTONDOWN: {
        int x = (int)(short)LOWORD(lp);
        int y = (int)(short)HIWORD(lp);
        client_to_fb(hwnd, &x, &y);
        g_mouse_down = 1;
        SetCapture(hwnd);
        ev_push(AFW_EV_TOUCH_DOWN, x, y, 0);
        return 0;
    }
    case WM_MOUSEMOVE:
        if (g_mouse_down) {
            int x = (int)(short)LOWORD(lp);
            int y = (int)(short)HIWORD(lp);
            client_to_fb(hwnd, &x, &y);
            ev_push(AFW_EV_TOUCH_MOVE, x, y, 0);
        }
        return 0;
    case WM_LBUTTONUP:
        if (g_mouse_down) {
            int x = (int)(short)LOWORD(lp);
            int y = (int)(short)HIWORD(lp);
            client_to_fb(hwnd, &x, &y);
            g_mouse_down = 0;
            ReleaseCapture();
            ev_push(AFW_EV_TOUCH_UP, x, y, 0);
        }
        return 0;
    case WM_RBUTTONUP:
        /* Right-click maps conveniently to Android Back button on desktop */
        ev_push(AFW_EV_KEY_DOWN, 4, 0, 0);
        ev_push(AFW_EV_KEY_UP, 4, 0, 0);
        return 0;
    case WM_MOUSEWHEEL: {
        POINT pt = { (int)(short)LOWORD(lp), (int)(short)HIWORD(lp) };
        int delta = (int)(short)HIWORD(wp); /* +120 = up, -120 = down */
        int px = -(delta * 48) / 120;        /* positive dy scrolls down */
        ScreenToClient(hwnd, &pt);
        ev_push(AFW_EV_SCROLL, pt.x, pt.y, px);
        return 0;
    }
    case WM_KEYDOWN:
        ev_push(AFW_EV_KEY_DOWN, map_vk_to_android_key(wp), 0, current_key_mods());
        return 0;
    case WM_KEYUP:
        ev_push(AFW_EV_KEY_UP, map_vk_to_android_key(wp), 0, current_key_mods());
        return 0;
    case WM_SYSKEYDOWN:
        ev_push(AFW_EV_KEY_DOWN, map_vk_to_android_key(wp), 0, current_key_mods());
        return DefWindowProcW(hwnd, msg, wp, lp);
    case WM_SYSKEYUP:
        ev_push(AFW_EV_KEY_UP, map_vk_to_android_key(wp), 0, current_key_mods());
        return DefWindowProcW(hwnd, msg, wp, lp);
    case WM_CHAR:
        if (wp >= 32 && wp < 0x10000)
            ev_push(AFW_EV_CHAR, (int32_t)wp, 0, current_key_mods());
        return 0;
    case WM_SIZE: {
        int nw = (int)LOWORD(lp), nh = (int)HIWORD(lp);
        if (nw >= 64 && nh >= 64 && (nw != g_cfg_w || nh != g_cfg_h)) {
            g_cfg_w = nw; g_cfg_h = nh;
            ev_push(AFW_EV_RESIZE, nw, nh, 0);
        }
        return 0;
    }
    case WM_CLOSE:
    case WM_DESTROY:
        ev_push(AFW_EV_QUIT, 0, 0, 0);
        if (msg == WM_CLOSE) {
            DestroyWindow(hwnd);
            g_hwnd = NULL;
            return 0;
        }
        PostQuitMessage(0);
        return 0;
    default:
        return DefWindowProcW(hwnd, msg, wp, lp);
    }
}

static void pump_win32_messages(void) {
    MSG msg;
    if (g_headless || !g_hwnd) return;
    while (PeekMessageW(&msg, NULL, 0, 0, PM_REMOVE)) {
        if (msg.message == WM_QUIT) {
            ev_push(AFW_EV_QUIT, 0, 0, 0);
        } else {
            TranslateMessage(&msg);
            DispatchMessageW(&msg);
        }
    }
}

/* ---- WinMM waveOut ring-buffer audio ----------------------------------- */
#define AFW_AUDIO_BUFS 8
typedef struct {
    int       active;
    int       headless_sink;
    HWAVEOUT  hwo;
    WAVEHDR   hdr[AFW_AUDIO_BUFS];
    void     *buf[AFW_AUDIO_BUFS];
    int       cap[AFW_AUDIO_BUFS];
    int       next;
} afw_audio_stream;

static afw_audio_stream g_audio;
#else
static int g_audio_active = 0;
#endif

SYSV int32_t afw_host_window_create(const char *title, int32_t width, int32_t height) {
    if (!g_cfg_size_locked) {
        if (width >= 64 && width <= 4096) g_cfg_w = width;
        if (height >= 64 && height <= 4096) g_cfg_h = height;
    }
    g_start_ms = now_ms();
    g_first_frame_ms = 0;
    g_frames = 0;
    g_software_copies = 0;
    g_fb_valid = 0;
    g_auto_exit_sent = 0;
    g_inject_idx = 0;
    g_inject_stage = 0;
    g_inject_last_ms = 0;
#if defined(_WIN32)
    if (g_headless) return 0;
    {
        wchar_t wtitle[256];
        const char *t = (title && title[0]) ? title : "Android for Windows";
        int wn = MultiByteToWideChar(CP_UTF8, 0, t, -1, wtitle, 256);
        if (wn <= 0) wcscpy(wtitle, L"Android for Windows");
        if (!g_hwnd) {
            WNDCLASSW wc;
            RECT r = { 0, 0, g_cfg_w, g_cfg_h };
            DWORD style = WS_OVERLAPPEDWINDOW;
            memset(&wc, 0, sizeof wc);
            wc.style         = CS_HREDRAW | CS_VREDRAW;
            wc.lpfnWndProc   = afw_wndproc;
            wc.hInstance     = GetModuleHandleW(NULL);
            wc.hCursor       = LoadCursorW(NULL, MAKEINTRESOURCEW(32512)); /* IDC_ARROW */
            wc.lpszClassName = L"AfwAndroidWindowClassW";
            RegisterClassW(&wc);
            AdjustWindowRect(&r, style, FALSE);
            g_hwnd = CreateWindowExW(0, wc.lpszClassName, wtitle,
                                     style, CW_USEDEFAULT, CW_USEDEFAULT,
                                     r.right - r.left, r.bottom - r.top,
                                     NULL, NULL, wc.hInstance, NULL);
            if (!g_hwnd) return -1;
            ShowWindow(g_hwnd, SW_SHOW);
            UpdateWindow(g_hwnd);
            {
                RECT cr;
                if (GetClientRect(g_hwnd, &cr) && cr.right > 64 && cr.bottom > 64) {
                    g_cfg_w = cr.right - cr.left;
                    g_cfg_h = cr.bottom - cr.top;
                }
            }
        } else {
            SetWindowTextW(g_hwnd, wtitle);
        }
    }
#else
    (void)title;
#endif
    return 0;
}

SYSV int32_t afw_host_present(const uint32_t *argb_pixels, int32_t width, int32_t height) {
    size_t n;
    if (!argb_pixels || width <= 0 || height <= 0 || (uint64_t)width * (uint64_t)height > 16777216ULL)
        return -1;
    n = (size_t)width * (size_t)height;
    /* Dimensions may have been updated by a GPU present without allocating
     * software storage. Keep allocation capacity independent of geometry. */
    if (n > g_fb_capacity) {
        uint32_t *nb = (uint32_t *)realloc(g_fb, n * sizeof *g_fb);
        if (!nb) return -1;
        g_fb = nb;
        g_fb_capacity = n;
        g_fb_valid = 0;
    }
    if (!g_fb_valid || width != g_fb_w || height != g_fb_h ||
        memcmp(g_fb, argb_pixels, n * sizeof *g_fb) != 0) {
        memcpy(g_fb, argb_pixels, n * sizeof *g_fb);
        g_fb_w = width;
        g_fb_h = height;
        g_fb_valid = 1;
        if (g_software_copies != UINT64_MAX) g_software_copies++;
    }
    g_frames++;
    if (g_frames == 1 && g_first_frame_ms == 0)
        g_first_frame_ms = now_ms();
#if defined(_WIN32)
    if (!g_headless && g_hwnd) {
        HDC hdc = GetDC(g_hwnd);
        if (hdc) {
            blit_to_hdc(hdc, g_hwnd);
            ReleaseDC(g_hwnd, hdc);
        }
        pump_win32_messages();
    }
#endif
    return 0;
}

void *afw_host_get_hwnd(void) {
#if defined(_WIN32)
    return g_headless ? NULL : (void *)g_hwnd;
#else
    return NULL;
#endif
}

void afw_host_notify_gpu_frame(int32_t width, int32_t height, const uint32_t *optional_argb) {
    g_fb_valid = 0;
    if (width > 0 && height > 0) {
        g_fb_w = width;
        g_fb_h = height;
    }
    g_frames++;
    if (g_frames == 1 && g_first_frame_ms == 0)
        g_first_frame_ms = now_ms();
    (void)optional_argb; /* GPU pixels are requested only at final capture. */
#if defined(_WIN32)
    if (!g_headless && g_hwnd)
        pump_win32_messages();
#endif
}

SYSV int32_t afw_host_poll_event(afw_host_event *ev_out) {
    if (!ev_out) return 0;
#if defined(_WIN32)
    pump_win32_messages();
#endif
    /* Scripted input must not depend on continuous repainting. Start
     * after the first successful present; space gestures by 400ms
     * (roughly 25 frames at 60Hz) and swipe samples by 16ms. */
    {
        uint64_t now = now_ms();
        int ready = 0;
        if (g_inject_idx < g_ninject && g_frames > 0) {
            if (g_inject_stage > 0)
                ready = !g_inject_is_swipe[g_inject_idx] || now - g_inject_last_ms >= 16u;
            else
                ready = g_inject_idx == 0 || now - g_inject_last_ms >= 400u;
        }
        if (ready && g_ev_head == g_ev_tail) {
            g_inject_last_ms = now;
            int x1 = g_inject_x[g_inject_idx], y1 = g_inject_y[g_inject_idx];
            int x2 = g_inject_x2[g_inject_idx], y2 = g_inject_y2[g_inject_idx];
            if (!g_inject_is_swipe[g_inject_idx]) {
                if (g_inject_stage == 0) {
                    ev_push(AFW_EV_TOUCH_DOWN, x1, y1, 0);
                    g_inject_stage = 1;
                } else {
                    ev_push(AFW_EV_TOUCH_UP, x1, y1, 0);
                    g_inject_stage = 0;
                    g_inject_idx++;
                }
            } else {
                const int steps = 5;
                if (g_inject_stage == 0) {
                    ev_push(AFW_EV_TOUCH_DOWN, x1, y1, 0);
                    g_inject_stage = 1;
                } else if (g_inject_stage <= steps) {
                    int mx = x1 + ((x2 - x1) * g_inject_stage) / steps;
                    int my = y1 + ((y2 - y1) * g_inject_stage) / steps;
                    ev_push(AFW_EV_TOUCH_MOVE, mx, my, 0);
                    g_inject_stage++;
                } else {
                    ev_push(AFW_EV_TOUCH_UP, x2, y2, 0);
                    g_inject_stage = 0;
                    g_inject_idx++;
                }
            }
        }
    }
    /* Optional auto-exit timer for CI / automated tests (elapsed since first rendered frame) */
    if (g_auto_exit_ms > 0 && !g_auto_exit_sent && g_start_ms > 0 &&
        g_inject_idx >= g_ninject && g_frames > 0) {
        uint64_t base_ms = g_first_frame_ms ? g_first_frame_ms : g_start_ms;
        if ((now_ms() - base_ms) >= (uint64_t)g_auto_exit_ms) {
            ev_push(AFW_EV_QUIT, 0, 0, 0);
            g_auto_exit_sent = 1;
        }
    }
    if (ev_pop(ev_out)) return 1;
    memset(ev_out, 0, sizeof *ev_out);
    return 0;
}

/* Same deadlines as poll_event; never require a repaint to advance a fixture. */
SYSV int32_t afw_host_wait_events(int64_t timeout_ms) {
    int32_t timeout;
    int32_t window_messages = 0;
    uint64_t now, remaining, elapsed, interval;
    if (timeout_ms < -1) return -1;
    timeout = timeout_ms > INT32_MAX ? INT32_MAX : (int32_t)timeout_ms;
    if (g_ev_head != g_ev_tail) return 1;
    now = now_ms();
    if (g_frames > 0 && g_inject_idx < g_ninject) {
        if (g_inject_stage > 0)
            interval = g_inject_is_swipe[g_inject_idx] ? 16u : 0u;
        else
            interval = g_inject_idx == 0 ? 0u : 400u;
        elapsed = now - g_inject_last_ms;
        remaining = elapsed >= interval ? 0 : interval - elapsed;
        if (timeout < 0 || remaining < (uint64_t)timeout) timeout = (int32_t)remaining;
    } else if (g_frames > 0 && g_auto_exit_ms > 0 && !g_auto_exit_sent && g_start_ms > 0) {
        uint64_t base = g_first_frame_ms ? g_first_frame_ms : g_start_ms;
        elapsed = now - base;
        remaining = elapsed >= (uint64_t)g_auto_exit_ms ? 0 : (uint64_t)g_auto_exit_ms - elapsed;
        if (timeout < 0 || remaining < (uint64_t)timeout) timeout = (int32_t)remaining;
    }
#if defined(_WIN32)
    window_messages = !g_headless && g_hwnd != NULL;
#endif
    return afw_os_ui_wait(timeout, window_messages);
}

SYSV void afw_host_get_size(int32_t *width_out, int32_t *height_out) {
    if (width_out)  *width_out  = g_cfg_w;
    if (height_out) *height_out = g_cfg_h;
}

SYSV int32_t afw_host_audio_open(int32_t sample_rate, int32_t channels, int32_t bits) {
    if (sample_rate < 8000 || sample_rate > 192000) return -1;
    if (channels < 1 || channels > 2) return -1;
    if (bits != 8 && bits != 16) return -1;
#if defined(_WIN32)
    if (g_audio.active) (void)afw_host_audio_close(1);
    memset(&g_audio, 0, sizeof g_audio);
    if (g_headless) {
        g_audio.active = 1;
        g_audio.headless_sink = 1;
        return 1;
    }
    {
        WAVEFORMATEX wf;
        memset(&wf, 0, sizeof wf);
        wf.wFormatTag      = WAVE_FORMAT_PCM;
        wf.nChannels       = (WORD)channels;
        wf.nSamplesPerSec  = (DWORD)sample_rate;
        wf.wBitsPerSample  = (WORD)bits;
        wf.nBlockAlign     = (WORD)(channels * (bits / 8));
        wf.nAvgBytesPerSec = wf.nSamplesPerSec * wf.nBlockAlign;
        if (waveOutOpen(&g_audio.hwo, WAVE_MAPPER, &wf, 0, 0, CALLBACK_NULL) != MMSYSERR_NOERROR) {
            /* Graceful fallback if machine has no sound card (e.g. server/VM) */
            g_audio.active = 1;
            g_audio.headless_sink = 1;
            return 1;
        }
        g_audio.active = 1;
        g_audio.headless_sink = 0;
        return 1;
    }
#else
    g_audio_active = 1;
    return 1;
#endif
}

SYSV int32_t afw_host_audio_write(int32_t handle, const void *pcm, int32_t bytes) {
    if (handle != 1 || !pcm || bytes <= 0) return -1;
#if defined(_WIN32)
    if (!g_audio.active) return -1;
    g_audio_bytes += bytes;
    if (g_audio.headless_sink) return bytes;
    {
        int idx = g_audio.next;
        WAVEHDR *h = &g_audio.hdr[idx];
        int tries = 0;
        while ((h->dwFlags & WHDR_PREPARED) && !(h->dwFlags & WHDR_DONE) && tries < 200) {
            Sleep(5);
            tries++;
        }
        if (h->dwFlags & WHDR_PREPARED) {
            if (waveOutUnprepareHeader(g_audio.hwo, h, sizeof *h) != MMSYSERR_NOERROR)
                return -1;
        }
        if (g_audio.cap[idx] < bytes) {
            void *nb = realloc(g_audio.buf[idx], (size_t)bytes);
            if (!nb) return -1;
            g_audio.buf[idx] = nb;
            g_audio.cap[idx] = bytes;
        }
        memcpy(g_audio.buf[idx], pcm, (size_t)bytes);
        memset(h, 0, sizeof *h);
        h->lpData         = (LPSTR)g_audio.buf[idx];
        h->dwBufferLength = (DWORD)bytes;
        if (waveOutPrepareHeader(g_audio.hwo, h, sizeof *h) != MMSYSERR_NOERROR) return -1;
        if (waveOutWrite(g_audio.hwo, h, sizeof *h) != MMSYSERR_NOERROR) {
            waveOutUnprepareHeader(g_audio.hwo, h, sizeof *h);
            return -1;
        }
        g_audio.next = (idx + 1) % AFW_AUDIO_BUFS;
        return bytes;
    }
#else
    if (!g_audio_active) return -1;
    g_audio_bytes += bytes;
    return bytes;
#endif
}

SYSV int32_t afw_host_audio_close(int32_t handle) {
    if (handle != 1) return -1;
#if defined(_WIN32)
    if (!g_audio.active) return 0;
    if (!g_audio.headless_sink && g_audio.hwo) {
        int i;
        waveOutReset(g_audio.hwo);
        for (i = 0; i < AFW_AUDIO_BUFS; i++) {
            if (g_audio.hdr[i].dwFlags & WHDR_PREPARED)
                waveOutUnprepareHeader(g_audio.hwo, &g_audio.hdr[i], sizeof g_audio.hdr[i]);
            free(g_audio.buf[i]);
        }
        waveOutClose(g_audio.hwo);
    }
    memset(&g_audio, 0, sizeof g_audio);
    return 0;
#else
    g_audio_active = 0;
    return 0;
#endif
}

SYSV void afw_host_sleep_ms(int32_t ms) {
    if (ms <= 0) return;
#if defined(_WIN32)
    if (!g_headless && g_hwnd) {
        int rem = ms;
        while (rem > 0) {
            int step = rem > 8 ? 8 : rem;
            pump_win32_messages();
            Sleep((DWORD)step);
            rem -= step;
        }
        return;
    }
    Sleep((DWORD)ms);
#else
    usleep((useconds_t)ms * 1000u);
#endif
}

SYSV void afw_host_get_stats(int32_t *frames_out, int64_t *audio_bytes_out) {
    if (frames_out)      *frames_out      = g_frames;
    if (audio_bytes_out) *audio_bytes_out = g_audio_bytes;
}

SYSV int32_t afw_host_get_metrics(int64_t out6[6]) {
    uint64_t now, base_ms;
    if (!out6) return -1;
    now = now_ms();
    base_ms = g_proc_start_ms ? g_proc_start_ms : g_start_ms;
    out6[0] = (g_first_frame_ms >= base_ms && base_ms > 0) ? (int64_t)(g_first_frame_ms - base_ms) : 0;
    out6[1] = (g_first_frame_ms > 0 && now >= g_first_frame_ms) ? (int64_t)(now - g_first_frame_ms) : 0;
    out6[2] = (int64_t)g_frames;
    out6[3] = 0;
    out6[4] = 0;
    out6[5] = 0;
#if defined(_WIN32)
    {
        PROCESS_MEMORY_COUNTERS_EX pmc;
        memset(&pmc, 0, sizeof pmc);
        pmc.cb = sizeof pmc;
        if (GetProcessMemoryInfo(GetCurrentProcess(), (PROCESS_MEMORY_COUNTERS *)&pmc, sizeof pmc)) {
            out6[3] = (int64_t)(pmc.PeakWorkingSetSize / 1024u);
            out6[4] = (int64_t)(pmc.WorkingSetSize / 1024u);
            out6[5] = (int64_t)(pmc.PrivateUsage / 1024u);
        }
    }
#else
    {
        struct rusage ru;
        if (getrusage(RUSAGE_SELF, &ru) == 0) {
            out6[3] = (int64_t)ru.ru_maxrss; /* kilobytes on Linux */
            out6[4] = (int64_t)ru.ru_maxrss;
        }
        {
            FILE *f = fopen("/proc/self/statm", "r");
            if (f) {
                unsigned long sz = 0, res = 0;
                if (fscanf(f, "%lu %lu", &sz, &res) == 2 && res > 0) {
                    long ps = sysconf(_SC_PAGESIZE);
                    if (ps > 0) out6[4] = (int64_t)((res * (unsigned long)ps) / 1024ul);
                }
                fclose(f);
            }
        }
    }
#endif
    return 0;
}

SYSV void afw_host_free_buf(void *ptr) {
    free(ptr);
}

#if defined(_WIN32)
static void ensure_com_init(void) {
    /* Use STA so GetOpenFileNameW, ShellExecuteW, WIC, and MF all work on the UI thread. */
    HRESULT hr = CoInitializeEx(NULL, COINIT_APARTMENTTHREADED | COINIT_DISABLE_OLE1DDE);
    (void)hr; /* S_OK, S_FALSE, or RPC_E_CHANGED_MODE are all usable */
}

static int utf8_path_to_wide_win(const char *path, wchar_t *out, int cap) {
    char tmp[1024];
    int n, i;
    if (!path || !out || cap <= 0) return 0;
    if (!resolve_host_path_utf8(path, tmp, sizeof tmp)) return 0;
    n = MultiByteToWideChar(CP_UTF8, 0, tmp, -1, out, cap);
    if (n <= 0) return 0;
    for (i = 0; out[i]; i++) if (out[i] == L'/') out[i] = L'\\';
    return n;
}
#endif

SYSV uint32_t *afw_host_decode_image_alloc(const uint8_t *data, int32_t len,
                                           int32_t *out_w, int32_t *out_h) {
    if (out_w) *out_w = 0;
    if (out_h) *out_h = 0;
    if (!data || len <= 0) return NULL;
#if defined(_WIN32)
    ensure_com_init();
    {
        IWICImagingFactory *factory = NULL;
        IWICStream *stream = NULL;
        IWICBitmapDecoder *decoder = NULL;
        IWICBitmapFrameDecode *frame = NULL;
        IWICFormatConverter *conv = NULL;
        UINT w = 0, h = 0;
        uint32_t *pixels = NULL;
        HRESULT hr;

        hr = CoCreateInstance(&CLSID_WICImagingFactory, NULL, CLSCTX_INPROC_SERVER,
                              &IID_IWICImagingFactory, (void **)&factory);
        if (FAILED(hr) || !factory) goto wic_done;
        hr = IWICImagingFactory_CreateStream(factory, &stream);
        if (FAILED(hr) || !stream) goto wic_done;
        hr = IWICStream_InitializeFromMemory(stream, (BYTE *)(uintptr_t)data, (DWORD)len);
        if (FAILED(hr)) goto wic_done;
        hr = IWICImagingFactory_CreateDecoderFromStream(factory, (IStream *)stream, NULL,
                                                        WICDecodeMetadataCacheOnDemand, &decoder);
        if (FAILED(hr) || !decoder) goto wic_done;
        hr = IWICBitmapDecoder_GetFrame(decoder, 0, &frame);
        if (FAILED(hr) || !frame) goto wic_done;
        hr = IWICImagingFactory_CreateFormatConverter(factory, &conv);
        if (FAILED(hr) || !conv) goto wic_done;
        hr = IWICFormatConverter_Initialize(conv, (IWICBitmapSource *)frame,
                                            &GUID_WICPixelFormat32bppBGRA,
                                            WICBitmapDitherTypeNone, NULL, 0.0,
                                            WICBitmapPaletteTypeCustom);
        if (FAILED(hr)) goto wic_done;
        hr = IWICFormatConverter_GetSize(conv, &w, &h);
        if (FAILED(hr) || w == 0 || h == 0 || (uint64_t)w * (uint64_t)h > 16777216ULL)
            goto wic_done;
        pixels = (uint32_t *)malloc((size_t)w * (size_t)h * 4u);
        if (!pixels) goto wic_done;
        hr = IWICFormatConverter_CopyPixels(conv, NULL, w * 4u, w * h * 4u, (BYTE *)pixels);
        if (FAILED(hr)) {
            free(pixels);
            pixels = NULL;
        } else {
            if (out_w) *out_w = (int32_t)w;
            if (out_h) *out_h = (int32_t)h;
        }
    wic_done:
        if (conv)    IWICFormatConverter_Release(conv);
        if (frame)   IWICBitmapFrameDecode_Release(frame);
        if (decoder) IWICBitmapDecoder_Release(decoder);
        if (stream)  IWICStream_Release(stream);
        if (factory) IWICImagingFactory_Release(factory);
        return pixels;
    }
#else
    return NULL;
#endif
}

/* ---- V2 Phase 5: Streaming Media Foundation + WAV/RIFF Audio Decoder ---- */
#define AFW_MAX_MEDIA_STREAMS 16

typedef struct {
    int      active;
    int      kind; /* 0 = portable PCM WAV FILE*, 1 = Windows Media Foundation IMFSourceReader */
    int32_t  sample_rate;
    int32_t  channels;
    int32_t  bits_per_sample;
    int64_t  duration_ms;
    /* Portable WAV streaming state */
    FILE    *fp;
    uint64_t data_offset;
    uint64_t data_bytes;
    uint64_t pos_bytes;
    uint16_t raw_bits;
#if defined(_WIN32)
    /* Windows Media Foundation streaming state */
    IMFSourceReader *reader;
    int16_t *pending;
    size_t   pend_pos;
    size_t   pend_len;
    size_t   pend_cap;
    int      eof;
#endif
} AfwMediaStream;

static AfwMediaStream g_media_streams[AFW_MAX_MEDIA_STREAMS];
#if defined(_WIN32)
static SRWLOCK g_media_lock = SRWLOCK_INIT;
#define MEDIA_LOCK()   AcquireSRWLockExclusive(&g_media_lock)
#define MEDIA_UNLOCK() ReleaseSRWLockExclusive(&g_media_lock)
#else
static pthread_mutex_t g_media_lock = PTHREAD_MUTEX_INITIALIZER;
#define MEDIA_LOCK()   pthread_mutex_lock(&g_media_lock)
#define MEDIA_UNLOCK() pthread_mutex_unlock(&g_media_lock)
#endif

static uint16_t media_rd16(const uint8_t *p) {
    return (uint16_t)((uint32_t)p[0] | ((uint32_t)p[1] << 8));
}

static uint32_t media_rd32(const uint8_t *p) {
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) |
           ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}

static int media_fseek64(FILE *fp, uint64_t off) {
#if defined(_WIN32)
    return _fseeki64(fp, (__int64)off, SEEK_SET);
#else
    return fseeko(fp, (off_t)off, SEEK_SET);
#endif
}

static uint64_t media_ftell64(FILE *fp) {
#if defined(_WIN32)
    __int64 p = _ftelli64(fp);
    return p < 0 ? 0ULL : (uint64_t)p;
#else
    off_t p = ftello(fp);
    return p < 0 ? 0ULL : (uint64_t)p;
#endif
}

static int open_wav_stream(const char *host_path, AfwMediaStream *st) {
    FILE *fp = NULL;
    uint8_t hdr[12];
    int got_fmt = 0, got_data = 0;
    uint16_t fmt_tag = 0, ch = 0, bits = 0;
    uint32_t rate = 0;
    uint64_t data_off = 0, data_sz = 0, file_sz = 0;

    if (!host_path || !host_path[0]) return -1;
#if defined(_WIN32)
    {
        wchar_t wpath[1024];
        if (!utf8_path_to_wide_win(host_path, wpath, (int)(sizeof wpath / sizeof wpath[0])))
            return -1;
        fp = _wfopen(wpath, L"rb");
    }
#else
    fp = fopen(host_path, "rb");
#endif
    if (!fp) return -1;

    if (fseek(fp, 0, SEEK_END) == 0) {
        file_sz = media_ftell64(fp);
        fseek(fp, 0, SEEK_SET);
    }
    if (fread(hdr, 1, 12, fp) != 12 ||
        memcmp(hdr, "RIFF", 4) != 0 || memcmp(hdr + 8, "WAVE", 4) != 0) {
        fclose(fp);
        return -1;
    }

    for (;;) {
        uint8_t chdr[8];
        uint32_t csz;
        uint64_t chunk_data_off;
        if (fread(chdr, 1, 8, fp) != 8) break;
        csz = media_rd32(chdr + 4);
        chunk_data_off = media_ftell64(fp);
        if (memcmp(chdr, "fmt ", 4) == 0 && csz >= 16) {
            uint8_t fbuf[16];
            if (fread(fbuf, 1, 16, fp) != 16) break;
            fmt_tag = media_rd16(fbuf + 0);
            ch      = media_rd16(fbuf + 2);
            rate    = media_rd32(fbuf + 4);
            bits    = media_rd16(fbuf + 14);
            got_fmt = 1;
        } else if (memcmp(chdr, "data", 4) == 0) {
            data_off = chunk_data_off;
            data_sz  = csz;
            if (file_sz > data_off && data_sz > file_sz - data_off) {
                data_sz = file_sz - data_off;
            }
            got_data = 1;
            if (got_fmt) break;
        }
        {
            uint64_t next_off = chunk_data_off + (uint64_t)csz + ((uint64_t)csz & 1ULL);
            if (next_off <= chunk_data_off || (file_sz > 0 && next_off > file_sz)) break;
            if (media_fseek64(fp, next_off) != 0) break;
        }
    }

    if (!got_fmt || !got_data || fmt_tag != 1 || ch == 0 || ch > 8 ||
        rate < 4000 || rate > 384000 || (bits != 16 && bits != 8)) {
        fclose(fp);
        return -1;
    }
    if (media_fseek64(fp, data_off) != 0) {
        fclose(fp);
        return -1;
    }
    st->kind            = 0;
    st->fp              = fp;
    st->sample_rate     = (int32_t)rate;
    st->channels        = (int32_t)ch;
    st->bits_per_sample = 16;
    st->raw_bits        = bits;
    st->data_offset     = data_off;
    st->data_bytes      = data_sz;
    st->pos_bytes       = 0;
    {
        uint64_t bps = (uint64_t)rate * (uint64_t)ch * (uint64_t)(bits / 8u);
        st->duration_ms = bps > 0 ? (int64_t)((data_sz * 1000ULL) / bps) : 0;
    }
    return 0;
}

#if defined(_WIN32)
static int open_mf_stream(const char *path, AfwMediaStream *st) {
    static int mf_started = 0;
    wchar_t wpath[1024];
    IMFSourceReader *reader = NULL;
    IMFMediaType *req = NULL, *actual = NULL;
    UINT32 rate = 44100, ch = 2;
    int64_t duration_ms = 0;
    PROPVARIANT dur_var;
    HRESULT hr;

    ensure_com_init();
    if (!mf_started) {
        if (SUCCEEDED(MFStartup(MF_VERSION, MFSTARTUP_NOSOCKET)))
            mf_started = 1;
        else
            return -1;
    }
    if (!utf8_path_to_wide_win(path, wpath, (int)(sizeof wpath / sizeof wpath[0])))
        return -1;

    hr = MFCreateSourceReaderFromURL(wpath, NULL, &reader);
    if (FAILED(hr) || !reader) goto fail;
    hr = MFCreateMediaType(&req);
    if (FAILED(hr) || !req) goto fail;
    IMFMediaType_SetGUID(req, &MF_MT_MAJOR_TYPE, &MFMediaType_Audio);
    IMFMediaType_SetGUID(req, &MF_MT_SUBTYPE, &MFAudioFormat_PCM);
    IMFMediaType_SetUINT32(req, &MF_MT_AUDIO_BITS_PER_SAMPLE, 16);
    hr = IMFSourceReader_SetCurrentMediaType(reader, (DWORD)MF_SOURCE_READER_FIRST_AUDIO_STREAM, NULL, req);
    if (FAILED(hr)) goto fail;
    hr = IMFSourceReader_GetCurrentMediaType(reader, (DWORD)MF_SOURCE_READER_FIRST_AUDIO_STREAM, &actual);
    if (SUCCEEDED(hr) && actual) {
        (void)IMFMediaType_GetUINT32(actual, &MF_MT_AUDIO_SAMPLES_PER_SECOND, &rate);
        (void)IMFMediaType_GetUINT32(actual, &MF_MT_AUDIO_NUM_CHANNELS, &ch);
    }
    memset(&dur_var, 0, sizeof dur_var);
    if (SUCCEEDED(IMFSourceReader_GetPresentationAttribute(
            reader, (DWORD)MF_SOURCE_READER_MEDIASOURCE, &MF_PD_DURATION, &dur_var))) {
        if (dur_var.vt == VT_UI8) duration_ms = (int64_t)(dur_var.uhVal.QuadPart / 10000ULL);
        else if (dur_var.vt == VT_I8 && dur_var.hVal.QuadPart > 0)
            duration_ms = (int64_t)(dur_var.hVal.QuadPart / 10000LL);
        PropVariantClear(&dur_var);
    }
    if (actual) IMFMediaType_Release(actual);
    if (req)    IMFMediaType_Release(req);

    st->kind            = 1;
    st->reader          = reader;
    st->sample_rate     = (int32_t)(rate ? rate : 44100u);
    st->channels        = (int32_t)(ch ? ch : 2u);
    st->bits_per_sample = 16;
    st->duration_ms     = duration_ms;
    st->pending         = NULL;
    st->pend_pos        = 0;
    st->pend_len        = 0;
    st->pend_cap        = 0;
    st->eof             = 0;
    return 0;

fail:
    if (actual) IMFMediaType_Release(actual);
    if (req)    IMFMediaType_Release(req);
    if (reader) IMFSourceReader_Release(reader);
    return -1;
}
#endif

SYSV int32_t afw_host_media_open(const char *path, int32_t out_meta4[4]) {
    char resolved[1024];
    AfwMediaStream tmp;
    int slot = -1, i;

    if (out_meta4) {
        out_meta4[0] = 44100;
        out_meta4[1] = 2;
        out_meta4[2] = 0;
        out_meta4[3] = 16;
    }
    if (!path || !path[0]) return -1;
    if (!resolve_host_path_utf8(path, resolved, sizeof resolved)) return -1;
    memset(&tmp, 0, sizeof tmp);

#if defined(_WIN32)
    if (open_mf_stream(path, &tmp) != 0) {
        if (open_wav_stream(path, &tmp) != 0) return -1;
    }
#else
    if (open_wav_stream(resolved, &tmp) != 0) return -1;
#endif

    MEDIA_LOCK();
    for (i = 0; i < AFW_MAX_MEDIA_STREAMS; i++) {
        if (!g_media_streams[i].active) {
            slot = i;
            g_media_streams[i] = tmp;
            g_media_streams[i].active = 1;
            break;
        }
    }
    MEDIA_UNLOCK();

    if (slot < 0) {
        if (tmp.fp) fclose(tmp.fp);
#if defined(_WIN32)
        if (tmp.reader) IMFSourceReader_Release(tmp.reader);
        free(tmp.pending);
#endif
        return -1;
    }

    if (out_meta4) {
        out_meta4[0] = tmp.sample_rate;
        out_meta4[1] = tmp.channels;
        out_meta4[2] = (tmp.duration_ms > 0x7fffffffLL) ? 0x7fffffff : (int32_t)tmp.duration_ms;
        out_meta4[3] = tmp.bits_per_sample;
    }
    return slot + 1;
}

SYSV int32_t afw_host_media_read(int32_t handle, int16_t *pcm_out, int32_t max_samples) {
    AfwMediaStream *st;
    int32_t written = 0;
    if (handle < 1 || handle > AFW_MAX_MEDIA_STREAMS || !pcm_out || max_samples <= 0)
        return -1;

    MEDIA_LOCK();
    st = &g_media_streams[handle - 1];
    if (!st->active) {
        MEDIA_UNLOCK();
        return -1;
    }

    if (st->kind == 0) {
        /* Streaming WAV/RIFF read */
        uint64_t rem_bytes = (st->pos_bytes < st->data_bytes) ? (st->data_bytes - st->pos_bytes) : 0;
        if (rem_bytes > 0 && st->fp) {
            if (st->raw_bits == 16) {
                uint64_t want_bytes = (uint64_t)max_samples * 2ULL;
                size_t got, nsamples, k;
                uint8_t chunk[8192];
                if (want_bytes > rem_bytes) want_bytes = rem_bytes;
                while (written < max_samples && want_bytes >= 2) {
                    size_t to_read = (want_bytes > sizeof chunk) ? sizeof chunk : (size_t)want_bytes;
                    to_read &= ~(size_t)1u;
                    if (to_read == 0) break;
                    got = fread(chunk, 1, to_read, st->fp);
                    if (got < 2) break;
                    got &= ~(size_t)1u;
                    nsamples = got / 2u;
                    for (k = 0; k < nsamples; k++) {
                        pcm_out[written++] = (int16_t)media_rd16(chunk + k * 2u);
                    }
                    st->pos_bytes += got;
                    want_bytes -= got;
                }
            } else if (st->raw_bits == 8) {
                uint64_t want_bytes = (uint64_t)max_samples;
                uint8_t chunk[4096];
                size_t got, k;
                if (want_bytes > rem_bytes) want_bytes = rem_bytes;
                while (written < max_samples && want_bytes > 0) {
                    size_t to_read = (want_bytes > sizeof chunk) ? sizeof chunk : (size_t)want_bytes;
                    got = fread(chunk, 1, to_read, st->fp);
                    if (got == 0) break;
                    for (k = 0; k < got; k++) {
                        pcm_out[written++] = (int16_t)(((int)chunk[k] - 128) << 8);
                    }
                    st->pos_bytes += got;
                    want_bytes -= got;
                }
            }
        }
    }
#if defined(_WIN32)
    else if (st->kind == 1 && st->reader) {
        /* 1. Drain any buffered samples left over from the previous IMFSample */
        if (st->pend_pos < st->pend_len) {
            size_t avail = st->pend_len - st->pend_pos;
            size_t take = ((size_t)max_samples < avail) ? (size_t)max_samples : avail;
            memcpy(pcm_out, st->pending + st->pend_pos, take * sizeof(int16_t));
            st->pend_pos += take;
            written += (int32_t)take;
            if (st->pend_pos >= st->pend_len) {
                st->pend_pos = 0;
                st->pend_len = 0;
            }
        }
        /* 2. Pull incremental Media Foundation samples until pcm_out is filled or EOF */
        while (written < max_samples && !st->eof) {
            DWORD flags = 0;
            IMFSample *sample = NULL;
            IMFMediaBuffer *mb = NULL;
            BYTE *ptr = NULL;
            DWORD cur = 0;
            HRESULT hr = IMFSourceReader_ReadSample(
                st->reader, (DWORD)MF_SOURCE_READER_FIRST_AUDIO_STREAM,
                0, NULL, &flags, NULL, &sample);
            if (FAILED(hr) || (flags & MF_SOURCE_READERF_ENDOFSTREAM)) {
                if (sample) IMFSample_Release(sample);
                st->eof = 1;
                break;
            }
            if (!sample) continue;
            if (SUCCEEDED(IMFSample_ConvertToContiguousBuffer(sample, &mb)) && mb) {
                if (SUCCEEDED(IMFMediaBuffer_Lock(mb, &ptr, NULL, &cur)) && ptr && cur >= 2) {
                    size_t nsamp = (size_t)(cur / 2u);
                    size_t space = (size_t)(max_samples - written);
                    size_t direct = (nsamp < space) ? nsamp : space;
                    memcpy(pcm_out + written, ptr, direct * sizeof(int16_t));
                    written += (int32_t)direct;
                    if (nsamp > direct) {
                        size_t extra = nsamp - direct;
                        if (extra > st->pend_cap) {
                            int16_t *nb = (int16_t *)realloc(st->pending, extra * sizeof(int16_t));
                            if (nb) { st->pending = nb; st->pend_cap = extra; }
                        }
                        if (st->pending && extra <= st->pend_cap) {
                            memcpy(st->pending, ptr + direct * 2u, extra * sizeof(int16_t));
                            st->pend_pos = 0;
                            st->pend_len = extra;
                        }
                    }
                    IMFMediaBuffer_Unlock(mb);
                }
                IMFMediaBuffer_Release(mb);
            }
            IMFSample_Release(sample);
        }
    }
#endif

    MEDIA_UNLOCK();
    return written;
}

SYSV int32_t afw_host_media_seek(int32_t handle, int64_t pos_ms) {
    AfwMediaStream *st;
    int32_t rc = -1;
    if (handle < 1 || handle > AFW_MAX_MEDIA_STREAMS) return -1;
    if (pos_ms < 0) pos_ms = 0;

    MEDIA_LOCK();
    st = &g_media_streams[handle - 1];
    if (!st->active) {
        MEDIA_UNLOCK();
        return -1;
    }

    if (st->kind == 0 && st->fp) {
        uint64_t frame_bytes = (uint64_t)st->channels * (uint64_t)(st->raw_bits / 8u);
        uint64_t target_frame = ((uint64_t)pos_ms * (uint64_t)st->sample_rate) / 1000ULL;
        uint64_t target_bytes = target_frame * frame_bytes;
        if (target_bytes > st->data_bytes) {
            target_bytes = frame_bytes > 0 ? (st->data_bytes - (st->data_bytes % frame_bytes)) : st->data_bytes;
        }
        if (media_fseek64(st->fp, st->data_offset + target_bytes) == 0) {
            st->pos_bytes = target_bytes;
            rc = 0;
        }
    }
#if defined(_WIN32)
    else if (st->kind == 1 && st->reader) {
        static const GUID afw_guid_null = { 0, 0, 0, { 0, 0, 0, 0, 0, 0, 0, 0 } };
        PROPVARIANT pos_var;
        HRESULT hr;
        memset(&pos_var, 0, sizeof pos_var);
        pos_var.vt = VT_I8;
        pos_var.hVal.QuadPart = (LONGLONG)(pos_ms * 10000LL);
        hr = IMFSourceReader_SetCurrentPosition(st->reader, &afw_guid_null, &pos_var);
        if (SUCCEEDED(hr)) {
            st->pend_pos = 0;
            st->pend_len = 0;
            st->eof = 0;
            rc = 0;
        }
    }
#endif

    MEDIA_UNLOCK();
    return rc;
}

SYSV int32_t afw_host_media_close(int32_t handle) {
    AfwMediaStream *st;
    if (handle < 1 || handle > AFW_MAX_MEDIA_STREAMS) return -1;
    MEDIA_LOCK();
    st = &g_media_streams[handle - 1];
    if (!st->active) {
        MEDIA_UNLOCK();
        return 0;
    }
    if (st->fp) fclose(st->fp);
#if defined(_WIN32)
    if (st->reader) IMFSourceReader_Release(st->reader);
    free(st->pending);
#endif
    memset(st, 0, sizeof *st);
    MEDIA_UNLOCK();
    return 0;
}

SYSV int16_t *afw_host_media_decode_alloc(const char *path, int32_t *out_samples,
                                          int32_t *out_rate, int32_t *out_channels) {
    int32_t meta[4] = { 44100, 2, 0, 16 };
    int32_t h;
    int16_t *buf = NULL;
    size_t used = 0, cap = 0;
    const size_t legacy_max_samples = 32u * 1024u * 1024u; /* 64 MiB safety cap for legacy whole-file API; streaming uses media_open/read */

    if (out_samples)  *out_samples  = 0;
    if (out_rate)     *out_rate     = 44100;
    if (out_channels) *out_channels = 2;
    if (!path || !path[0]) return NULL;

    h = afw_host_media_open(path, meta);
    if (h <= 0) return NULL;

    for (;;) {
        int16_t chunk[8192];
        int32_t n = afw_host_media_read(h, chunk, 8192);
        if (n <= 0) break;
        if (used + (size_t)n > legacy_max_samples) {
            n = (int32_t)(legacy_max_samples - used);
        }
        if (n <= 0) break;
        if (used + (size_t)n > cap) {
            size_t ncap = cap ? cap * 2u : 32768u;
            while (ncap < used + (size_t)n) ncap *= 2u;
            {
                int16_t *nb = (int16_t *)realloc(buf, ncap * sizeof(int16_t));
                if (!nb) break;
                buf = nb;
                cap = ncap;
            }
        }
        memcpy(buf + used, chunk, (size_t)n * sizeof(int16_t));
        used += (size_t)n;
        if (used >= legacy_max_samples) break;
    }
    afw_host_media_close(h);

    if (!buf || used == 0) {
        free(buf);
        return NULL;
    }
    if (out_samples)  *out_samples  = (int32_t)used;
    if (out_rate)     *out_rate     = meta[0];
    if (out_channels) *out_channels = meta[1];
    return buf;
}

SYSV float afw_host_measure_text_ttf(const char *utf8_text, float px_size, int32_t bold) {
    if (!utf8_text || !utf8_text[0]) return 0.0f;
#if defined(_WIN32)
    {
        wchar_t wbuf[512];
        int wlen = MultiByteToWideChar(CP_UTF8, 0, utf8_text, -1, wbuf, 512);
        HDC hdc;
        HFONT font, oldf;
        SIZE sz = { 0, 0 };
        int h = (int)(px_size + 0.5f);
        if (wlen <= 1) return 0.0f;
        if (h < 8) h = 8;
        hdc = CreateCompatibleDC(NULL);
        if (!hdc) return -1.0f;
        font = CreateFontW(-h, 0, 0, 0, bold ? FW_BOLD : FW_NORMAL, FALSE, FALSE, FALSE,
                           DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS,
                           ANTIALIASED_QUALITY, DEFAULT_PITCH | FF_SWISS, L"Segoe UI");
        oldf = (HFONT)SelectObject(hdc, font);
        GetTextExtentPoint32W(hdc, wbuf, wlen - 1, &sz);
        SelectObject(hdc, oldf);
        DeleteObject(font);
        DeleteDC(hdc);
        return (float)sz.cx;
    }
#else
    (void)px_size; (void)bold;
    return -1.0f;
#endif
}

SYSV int32_t afw_host_draw_text_ttf(uint32_t *fb, int32_t fb_w, int32_t fb_h,
                                    const int32_t clip[4], const char *utf8_text,
                                    float x, float baseline_y, float px_size,
                                    uint32_t argb, int32_t bold) {
    if (!fb || !utf8_text || !utf8_text[0] || fb_w <= 0 || fb_h <= 0 ||
        (uint64_t)fb_w * (uint64_t)fb_h > 16777216ULL) return -1;
#if defined(_WIN32)
    {
        wchar_t wbuf[512];
        int wlen = MultiByteToWideChar(CP_UTF8, 0, utf8_text, -1, wbuf, 512);
        HDC hdc;
        HFONT font, oldf;
        TEXTMETRICW tm;
        SIZE sz = { 0, 0 };
        BITMAPINFO bmi;
        HBITMAP dib, oldb;
        uint32_t *bits = NULL;
        int tw, th, dst_x, dst_y, cl, ct, cr, cb, yy, xx;
        int h = (int)(px_size + 0.5f);
        uint32_t src_a = (argb >> 24) & 0xFFu;
        uint32_t src_r = (argb >> 16) & 0xFFu;
        uint32_t src_g = (argb >> 8)  & 0xFFu;
        uint32_t src_b = argb & 0xFFu;
        if (wlen <= 1 || src_a == 0) return 0;
        if (h < 8) h = 8;

        hdc = CreateCompatibleDC(NULL);
        if (!hdc) return -1;
        font = CreateFontW(-h, 0, 0, 0, bold ? FW_BOLD : FW_NORMAL, FALSE, FALSE, FALSE,
                           DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS,
                           ANTIALIASED_QUALITY, DEFAULT_PITCH | FF_SWISS, L"Segoe UI");
        oldf = (HFONT)SelectObject(hdc, font);
        GetTextMetricsW(hdc, &tm);
        GetTextExtentPoint32W(hdc, wbuf, wlen - 1, &sz);
        tw = sz.cx + 4;
        th = sz.cy + 4;
        if (tw <= 0 || th <= 0 || tw > 4096 || th > 512) {
            SelectObject(hdc, oldf); DeleteObject(font); DeleteDC(hdc);
            return -1;
        }

        memset(&bmi, 0, sizeof bmi);
        bmi.bmiHeader.biSize        = sizeof(BITMAPINFOHEADER);
        bmi.bmiHeader.biWidth       = tw;
        bmi.bmiHeader.biHeight      = -th;
        bmi.bmiHeader.biPlanes      = 1;
        bmi.bmiHeader.biBitCount    = 32;
        bmi.bmiHeader.biCompression = BI_RGB;
        dib = CreateDIBSection(hdc, &bmi, DIB_RGB_COLORS, (void **)&bits, NULL, 0);
        if (!dib || !bits) {
            SelectObject(hdc, oldf); DeleteObject(font); DeleteDC(hdc);
            return -1;
        }
        oldb = (HBITMAP)SelectObject(hdc, dib);
        memset(bits, 0, (size_t)tw * (size_t)th * 4u);
        SetBkMode(hdc, TRANSPARENT);
        SetTextColor(hdc, RGB(255, 255, 255));
        ExtTextOutW(hdc, 0, 0, 0, NULL, wbuf, (UINT)(wlen - 1), NULL);
        GdiFlush();

        dst_x = (int)(x + 0.5f);
        dst_y = (int)(baseline_y + 0.5f) - tm.tmAscent;
        cl = clip ? clip[0] : 0;
        ct = clip ? clip[1] : 0;
        cr = clip ? clip[2] : fb_w;
        cb = clip ? clip[3] : fb_h;
        if (cl < 0) cl = 0;
        if (ct < 0) ct = 0;
        if (cr > fb_w) cr = fb_w;
        if (cb > fb_h) cb = fb_h;

        for (yy = 0; yy < th; yy++) {
            int py = dst_y + yy;
            if (py < ct || py >= cb) continue;
            for (xx = 0; xx < tw; xx++) {
                int px = dst_x + xx;
                uint32_t cov;
                if (px < cl || px >= cr) continue;
                cov = (bits[yy * tw + xx] >> 8) & 0xFFu; /* green channel = white coverage */
                if (cov == 0) continue;
                {
                    uint32_t a = (cov * src_a) / 255u;
                    uint32_t ia = 255u - a;
                    uint32_t dst = fb[py * fb_w + px];
                    uint32_t r = (src_r * a + ((dst >> 16) & 0xFFu) * ia) / 255u;
                    uint32_t g = (src_g * a + ((dst >> 8)  & 0xFFu) * ia) / 255u;
                    uint32_t b = (src_b * a + (dst & 0xFFu) * ia) / 255u;
                    fb[py * fb_w + px] = 0xFF000000u | (r << 16) | (g << 8) | b;
                }
            }
        }
        SelectObject(hdc, oldb);
        SelectObject(hdc, oldf);
        DeleteObject(dib);
        DeleteObject(font);
        DeleteDC(hdc);
        return 0;
    }
#else
    (void)clip; (void)x; (void)baseline_y; (void)px_size; (void)argb; (void)bold;
    return -1;
#endif
}

SYSV int32_t afw_host_get_user_dir(const char *kind, char *buf, int32_t bufsz) {
    if (!buf || bufsz <= 1) return -1;
    buf[0] = '\0';
#if defined(_WIN32)
    {
        const char *home = getenv("USERPROFILE");
        int i;
        if (!home || !home[0]) return -1;
        if (kind && kind[0]) snprintf(buf, (size_t)bufsz, "%s/%s", home, kind);
        else snprintf(buf, (size_t)bufsz, "%s", home);
        for (i = 0; buf[i]; i++) if (buf[i] == '\\') buf[i] = '/';
        return (int32_t)strlen(buf);
    }
#else
    {
        const char *home = getenv("HOME");
        if (!home || !home[0]) return -1;
        if (kind && kind[0]) snprintf(buf, (size_t)bufsz, "%s/%s", home, kind);
        else snprintf(buf, (size_t)bufsz, "%s", home);
        return (int32_t)strlen(buf);
    }
#endif
}

static char g_clip_fallback[4096];

SYSV int32_t afw_host_clipboard_set(const char *utf8_text) {
    if (!utf8_text) return -1;
    snprintf(g_clip_fallback, sizeof g_clip_fallback, "%s", utf8_text);
#if defined(_WIN32)
    if (!g_headless && OpenClipboard(NULL)) {
        int wlen = MultiByteToWideChar(CP_UTF8, 0, utf8_text, -1, NULL, 0);
        if (wlen > 0) {
            HGLOBAL hmem = GlobalAlloc(GMEM_MOVEABLE, (size_t)wlen * sizeof(wchar_t));
            if (hmem) {
                wchar_t *dst = (wchar_t *)GlobalLock(hmem);
                if (dst) {
                    MultiByteToWideChar(CP_UTF8, 0, utf8_text, -1, dst, wlen);
                    GlobalUnlock(hmem);
                    EmptyClipboard();
                    if (!SetClipboardData(CF_UNICODETEXT, hmem)) GlobalFree(hmem);
                } else {
                    GlobalFree(hmem);
                }
            }
        }
        CloseClipboard();
    }
#endif
    return 0;
}

SYSV int32_t afw_host_clipboard_get(char *buf, int32_t bufsz) {
    if (!buf || bufsz <= 1) return -1;
    buf[0] = '\0';
#if defined(_WIN32)
    if (!g_headless && OpenClipboard(NULL)) {
        HANDLE h = GetClipboardData(CF_UNICODETEXT);
        if (h) {
            const wchar_t *ws = (const wchar_t *)GlobalLock(h);
            if (ws) {
                int n = WideCharToMultiByte(CP_UTF8, 0, ws, -1, buf, bufsz, NULL, NULL);
                GlobalUnlock(h);
                CloseClipboard();
                return n > 0 ? n - 1 : 0;
            }
        }
        CloseClipboard();
    }
#endif
    snprintf(buf, (size_t)bufsz, "%s", g_clip_fallback);
    return (int32_t)strlen(buf);
}

/* ---- WinMM waveIn Microphone Capture Bridge ---------------------------- */
#define AFW_REC_BUFS     4
#define AFW_REC_CHUNK    4096
#define AFW_REC_RING_CAP (65536)

#if defined(_WIN32)
typedef struct {
    volatile LONG    active;
    int              headless_sink;
    HWAVEIN          hwi;
    HANDLE           ev_data;
    HANDLE           ev_stop;
    HANDLE           worker;
    WAVEHDR          hdr[AFW_REC_BUFS];
    uint8_t          buf[AFW_REC_BUFS][AFW_REC_CHUNK];
    uint8_t          ring[AFW_REC_RING_CAP];
    int32_t          rhead;
    int32_t          rtail;
    int32_t          rcount;
} afw_rec_stream;

static afw_rec_stream   g_rec;
static INIT_ONCE        g_rec_cs_once = INIT_ONCE_STATIC_INIT;
static CRITICAL_SECTION g_rec_cs;

static BOOL CALLBACK afw_rec_cs_init_cb(PINIT_ONCE once, PVOID param, PVOID *ctx) {
    (void)once; (void)param; (void)ctx;
    InitializeCriticalSection(&g_rec_cs);
    return TRUE;
}

static void afw_rec_lock_init(void) {
    InitOnceExecuteOnce(&g_rec_cs_once, afw_rec_cs_init_cb, NULL, NULL);
}

static DWORD WINAPI afw_wavein_worker(LPVOID arg) {
    HANDLE waits[2];
    (void)arg;
    waits[0] = g_rec.ev_stop;
    waits[1] = g_rec.ev_data;
    while (InterlockedCompareExchange(&g_rec.active, 0, 0) != 0) {
        DWORD wr = WaitForMultipleObjects(2, waits, FALSE, 100);
        int i;
        if (wr == WAIT_OBJECT_0) break;
        if (wr != WAIT_OBJECT_0 + 1 && wr != WAIT_TIMEOUT) break;
        for (i = 0; i < AFW_REC_BUFS; i++) {
            WAVEHDR *wh = &g_rec.hdr[i];
            if (!(wh->dwFlags & WHDR_DONE)) continue;
            if (wh->dwBytesRecorded > 0 && wh->lpData) {
                uint32_t n = wh->dwBytesRecorded;
                const uint8_t *src = (const uint8_t *)wh->lpData;
                uint32_t j;
                if (n > AFW_REC_CHUNK) n = AFW_REC_CHUNK;
                EnterCriticalSection(&g_rec_cs);
                for (j = 0; j < n; j++) {
                    if (g_rec.rcount == AFW_REC_RING_CAP) {
                        g_rec.rhead = (g_rec.rhead + 1) % AFW_REC_RING_CAP;
                        g_rec.rcount--;
                    }
                    g_rec.ring[g_rec.rtail] = src[j];
                    g_rec.rtail = (g_rec.rtail + 1) % AFW_REC_RING_CAP;
                    g_rec.rcount++;
                }
                LeaveCriticalSection(&g_rec_cs);
            }
            if (InterlockedCompareExchange(&g_rec.active, 0, 0) != 0) {
                wh->dwBytesRecorded = 0;
                wh->dwFlags &= ~WHDR_DONE;
                if (waveInAddBuffer(g_rec.hwi, wh, sizeof(WAVEHDR)) != MMSYSERR_NOERROR)
                    break;
            }
        }
    }
    return 0;
}
#else
static int g_rec_active = 0;
#endif

SYSV int32_t afw_host_audio_rec_open(int32_t sample_rate, int32_t channels, int32_t bits) {
    if (sample_rate < 8000 || sample_rate > 96000) return -1;
    if (channels < 1 || channels > 2) return -1;
    if (bits != 8 && bits != 16) return -1;
#if defined(_WIN32)
    afw_rec_lock_init();
    if (InterlockedCompareExchange(&g_rec.active, 0, 0) != 0)
        afw_host_audio_rec_close(1);
    EnterCriticalSection(&g_rec_cs);
    memset(&g_rec, 0, sizeof g_rec);
    InterlockedExchange(&g_rec.active, 1);
    LeaveCriticalSection(&g_rec_cs);
    if (g_headless) {
        g_rec.headless_sink = 1;
        return 1;
    }
    {
        WAVEFORMATEX wf;
        MMRESULT mr;
        int i, prepared = 0;
        memset(&wf, 0, sizeof wf);
        wf.wFormatTag      = WAVE_FORMAT_PCM;
        wf.nChannels       = (WORD)channels;
        wf.nSamplesPerSec  = (DWORD)sample_rate;
        wf.wBitsPerSample  = (WORD)bits;
        wf.nBlockAlign     = (WORD)((channels * bits) / 8);
        wf.nAvgBytesPerSec = wf.nSamplesPerSec * wf.nBlockAlign;

        g_rec.ev_data = CreateEventW(NULL, FALSE, FALSE, NULL);
        g_rec.ev_stop = CreateEventW(NULL, TRUE, FALSE, NULL);
        if (!g_rec.ev_data || !g_rec.ev_stop) {
            if (g_rec.ev_data) { CloseHandle(g_rec.ev_data); g_rec.ev_data = NULL; }
            if (g_rec.ev_stop) { CloseHandle(g_rec.ev_stop); g_rec.ev_stop = NULL; }
            g_rec.headless_sink = 1;
            return 1;
        }
        mr = waveInOpen(&g_rec.hwi, WAVE_MAPPER, &wf,
                        (DWORD_PTR)g_rec.ev_data, 0, CALLBACK_EVENT);
        if (mr != MMSYSERR_NOERROR) {
            /* Graceful fallback to silence sink if PC has no microphone connected */
            CloseHandle(g_rec.ev_data); g_rec.ev_data = NULL;
            CloseHandle(g_rec.ev_stop); g_rec.ev_stop = NULL;
            g_rec.headless_sink = 1;
            return 1;
        }
        for (i = 0; i < AFW_REC_BUFS; i++) {
            memset(&g_rec.hdr[i], 0, sizeof(WAVEHDR));
            g_rec.hdr[i].lpData         = (LPSTR)g_rec.buf[i];
            g_rec.hdr[i].dwBufferLength = AFW_REC_CHUNK;
            if (waveInPrepareHeader(g_rec.hwi, &g_rec.hdr[i], sizeof(WAVEHDR)) != MMSYSERR_NOERROR)
                goto rec_fallback;
            prepared++;
            if (waveInAddBuffer(g_rec.hwi, &g_rec.hdr[i], sizeof(WAVEHDR)) != MMSYSERR_NOERROR)
                goto rec_fallback;
        }
        if (waveInStart(g_rec.hwi) != MMSYSERR_NOERROR)
            goto rec_fallback;
        g_rec.worker = CreateThread(NULL, 0, afw_wavein_worker, NULL, 0, NULL);
        if (!g_rec.worker)
            goto rec_fallback;
        return 1;

    rec_fallback:
        waveInReset(g_rec.hwi);
        for (i = 0; i < prepared; i++) {
            if (g_rec.hdr[i].dwFlags & WHDR_PREPARED)
                waveInUnprepareHeader(g_rec.hwi, &g_rec.hdr[i], sizeof(WAVEHDR));
        }
        waveInClose(g_rec.hwi);
        g_rec.hwi = NULL;
        CloseHandle(g_rec.ev_data); g_rec.ev_data = NULL;
        CloseHandle(g_rec.ev_stop); g_rec.ev_stop = NULL;
        g_rec.headless_sink = 1;
        return 1;
    }
#else
    g_rec_active = 1;
    return 1;
#endif
}

SYSV int32_t afw_host_audio_rec_read(int32_t handle, void *pcm_out, int32_t bytes) {
    if (handle != 1 || !pcm_out || bytes <= 0) return -1;
#if defined(_WIN32)
    afw_rec_lock_init();
    if (InterlockedCompareExchange(&g_rec.active, 0, 0) == 0) return -1;
    if (g_rec.headless_sink) {
        memset(pcm_out, 0, (size_t)bytes);
        return bytes;
    }
    {
        uint8_t *dst = (uint8_t *)pcm_out;
        int32_t got = 0;
        EnterCriticalSection(&g_rec_cs);
        while (got < bytes && g_rec.rcount > 0) {
            dst[got++] = g_rec.ring[g_rec.rhead];
            g_rec.rhead = (g_rec.rhead + 1) % AFW_REC_RING_CAP;
            g_rec.rcount--;
        }
        LeaveCriticalSection(&g_rec_cs);
        if (got < bytes) memset(dst + got, 0, (size_t)(bytes - got));
        return bytes;
    }
#else
    if (!g_rec_active) return -1;
    memset(pcm_out, 0, (size_t)bytes);
    return bytes;
#endif
}

SYSV int32_t afw_host_audio_rec_close(int32_t handle) {
    if (handle != 1) return -1;
#if defined(_WIN32)
    afw_rec_lock_init();
    if (InterlockedExchange(&g_rec.active, 0) == 0) return 0;
    if (g_rec.ev_stop) SetEvent(g_rec.ev_stop);
    if (!g_rec.headless_sink && g_rec.hwi) {
        int i;
        waveInStop(g_rec.hwi);
        waveInReset(g_rec.hwi);
        if (g_rec.worker) {
            WaitForSingleObject(g_rec.worker, INFINITE);
            CloseHandle(g_rec.worker);
            g_rec.worker = NULL;
        }
        for (i = 0; i < AFW_REC_BUFS; i++) {
            if (g_rec.hdr[i].dwFlags & WHDR_PREPARED)
                waveInUnprepareHeader(g_rec.hwi, &g_rec.hdr[i], sizeof(WAVEHDR));
        }
        waveInClose(g_rec.hwi);
        g_rec.hwi = NULL;
    } else if (g_rec.worker) {
        WaitForSingleObject(g_rec.worker, INFINITE);
        CloseHandle(g_rec.worker);
        g_rec.worker = NULL;
    }
    if (g_rec.ev_data) { CloseHandle(g_rec.ev_data); g_rec.ev_data = NULL; }
    if (g_rec.ev_stop) { CloseHandle(g_rec.ev_stop); g_rec.ev_stop = NULL; }
    return 0;
#else
    g_rec_active = 0;
    return 0;
#endif
}

/* ---- Native Win32 File Picker (ACTION_OPEN_DOCUMENT / ACTION_GET_CONTENT) ---- */
SYSV int32_t afw_host_pick_file(const char *mime_filter, char *out_path, int32_t out_cap) {
    if (!out_path || out_cap <= 1) return -1;
    out_path[0] = '\0';
#if defined(_WIN32)
    if (g_headless) return 0;
    ensure_com_init();
    {
        OPENFILENAMEW ofn;
        wchar_t wpath[1024];
        const wchar_t *flt = L"All Files (*.*)\0*.*\0";
        if (mime_filter) {
            if (strstr(mime_filter, "pdf"))
                flt = L"PDF Documents (*.pdf)\0*.pdf\0All Files (*.*)\0*.*\0";
            else if (strstr(mime_filter, "image"))
                flt = L"Images (*.png;*.jpg;*.jpeg;*.bmp;*.webp;*.gif;*.heic)\0*.png;*.jpg;*.jpeg;*.bmp;*.webp;*.gif;*.heic\0All Files (*.*)\0*.*\0";
            else if (strstr(mime_filter, "audio"))
                flt = L"Audio (*.mp3;*.wav;*.ogg;*.flac;*.m4a)\0*.mp3;*.wav;*.ogg;*.flac;*.m4a\0All Files (*.*)\0*.*\0";
            else if (strstr(mime_filter, "android.package"))
                flt = L"Android Packages (*.apk;*.apks;*.xapk)\0*.apk;*.apks;*.xapk\0All Files (*.*)\0*.*\0";
        }
        wpath[0] = L'\0';
        memset(&ofn, 0, sizeof ofn);
        ofn.lStructSize = sizeof(ofn);
        ofn.hwndOwner   = g_hwnd;
        ofn.lpstrFilter = flt;
        ofn.lpstrFile   = wpath;
        ofn.nMaxFile    = (DWORD)(sizeof(wpath) / sizeof(wpath[0]));
        ofn.Flags       = OFN_FILEMUSTEXIST | OFN_PATHMUSTEXIST | OFN_NOCHANGEDIR;
        if (!GetOpenFileNameW(&ofn)) return 0;
        {
            int n = WideCharToMultiByte(CP_UTF8, 0, wpath, -1, out_path, out_cap, NULL, NULL);
            int i;
            if (n <= 1) { out_path[0] = '\0'; return 0; }
            for (i = 0; out_path[i]; i++) if (out_path[i] == '\\') out_path[i] = '/';
            return n - 1;
        }
    }
#else
    (void)mime_filter;
    return 0;
#endif
}

/* ---- Location / GPS Provider (env AFW_GPS -> user gps.txt -> default fix) ---- */
static int parse_gps_line(const char *s, double out6[6]) {
    double lat = 0.0, lon = 0.0, alt = 15.0, bearing = 0.0, speed = 0.0;
    int got;
    if (!s || !s[0]) return 0;
    got = sscanf(s, "%lf,%lf,%lf,%lf,%lf", &lat, &lon, &alt, &bearing, &speed);
    if (got < 2) return 0;
    /* Inverted comparison rejects IEEE-754 NaN and out-of-range coordinates */
    if (!(lat >= -90.0 && lat <= 90.0 && lon >= -180.0 && lon <= 180.0)) return 0;
    if (!(alt >= -10000.0 && alt <= 100000.0)) alt = 15.0;
    if (!(bearing >= -360.0 && bearing <= 360.0)) bearing = 0.0;
    if (!(speed >= 0.0 && speed <= 10000.0)) speed = 0.0;
    out6[0] = lat;
    out6[1] = lon;
    out6[2] = 10.0; /* accuracy in meters */
    out6[3] = alt;
    out6[4] = bearing;
    out6[5] = speed;
    return 1;
}

SYSV int32_t afw_host_get_location(double out6[6]) {
    const char *env;
    if (!out6) return -1;
    /* Default WGS84 fix (Tel Aviv) if no override or file is configured */
    out6[0] = 32.0853;
    out6[1] = 34.7818;
    out6[2] = 10.0;
    out6[3] = 15.0;
    out6[4] = 0.0;
    out6[5] = 0.0;
    env = getenv("AFW_GPS");
    if (env && parse_gps_line(env, out6)) return 0;
#if defined(_WIN32)
    {
        const char *lad = getenv("LOCALAPPDATA");
        if (lad && lad[0]) {
            char path[512];
            FILE *f;
            snprintf(path, sizeof path, "%s\\AndroidForWindows\\gps.txt", lad);
            f = fopen(path, "r");
            if (f) {
                char line[128];
                if (fgets(line, sizeof line, f)) (void)parse_gps_line(line, out6);
                fclose(f);
            }
        }
    }
#endif
    return 0;
}

/* ---- External Browser Launcher (ACTION_VIEW http/https ONLY) ---- */
SYSV int32_t afw_host_open_url(const char *url) {
    size_t i, len, host_start, host_len = 0;
    if (!url) return -1;
    if (strncmp(url, "https://", 8) == 0) host_start = 8;
    else if (strncmp(url, "http://", 7) == 0) host_start = 7;
    else return -1;
    len = strlen(url);
    if (len < host_start + 3 || len > 2048) return -1;
    /* Restrict strictly to printable ASCII RFC 3986 URI chars (no shell/control/non-ASCII) */
    for (i = 0; i < len; i++) {
        unsigned char c = (unsigned char)url[i];
        if (c < 0x21 || c > 0x7E ||
            c == '"' || c == '\'' || c == '<' || c == '>' || c == '\\' ||
            c == '`' || c == '^' || c == '{' || c == '}' || c == '|')
            return -1;
    }
    /* Validate non-empty authority hostname (reject empty host like https://// or @ spoofing) */
    for (i = host_start; i < len && url[i] != '/' && url[i] != '?' && url[i] != '#'; i++) {
        unsigned char c = (unsigned char)url[i];
        if (c == '@') return -1;
        if (!((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') ||
              c == '.' || c == '-' || c == ':' || c == '[' || c == ']'))
            return -1;
        host_len++;
    }
    if (host_len == 0 || url[host_start] == '.' || url[host_start] == '-')
        return -1;
    if (g_headless) return 0;
#if defined(_WIN32)
    ensure_com_init();
    {
        wchar_t wurl[2084];
        int n = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, url, -1,
                                    wurl, (int)(sizeof wurl / sizeof wurl[0]));
        if (n <= 1) return -1;
        return ((INT_PTR)ShellExecuteW(NULL, L"open", wurl, NULL, NULL, SW_SHOWNORMAL) > 32) ? 0 : -1;
    }
#else
    return 0;
#endif
}

/* ---- Native User Verification Dialog (BiometricPrompt / Banking Consent) ---- */
SYSV int32_t afw_host_verify_user(const char *title, const char *subtitle) {
    const char *env = getenv("AFW_BIOMETRIC_ALLOW");
    if (env && strcmp(env, "1") == 0) return 1;
    if (g_headless) return 0;
#if defined(_WIN32)
    {
        wchar_t wtitle[256];
        wchar_t wbody[512];
        const char *t = (title && title[0]) ? title : "Confirm identity";
        const char *s = (subtitle && subtitle[0]) ? subtitle : "Allow this app to continue?";
        int nt = MultiByteToWideChar(CP_UTF8, 0, t, -1, wtitle, (int)(sizeof wtitle / sizeof wtitle[0]));
        int ns = MultiByteToWideChar(CP_UTF8, 0, s, -1, wbody, (int)(sizeof wbody / sizeof wbody[0]));
        if (nt <= 1) wcscpy(wtitle, L"Confirm identity");
        if (ns <= 1) wcscpy(wbody, L"Allow this app to continue?");
        return (MessageBoxW(g_hwnd, wbody, wtitle,
                            MB_OKCANCEL | MB_ICONQUESTION | MB_SETFOREGROUND) == IDOK) ? 1 : 0;
    }
#else
    (void)title;
    (void)subtitle;
    return 0;
#endif
}

/* ---- V2 Phase 5: Native Windows Notification Toast/Balloon Bridge ---- */
#define AFW_MAX_NOTIFS 64
static struct {
    int     used;
    int32_t id;
} g_notifs[AFW_MAX_NOTIFS];
#if defined(_WIN32)
static int g_tray_added = 0;
#endif

SYSV int32_t afw_host_notify_show(int32_t id, const char *title, const char *text) {
    int i, slot = -1;
    const char *t = (title && title[0]) ? title : "Android for Windows";
    const char *b = (text && text[0]) ? text : "";
    for (i = 0; i < AFW_MAX_NOTIFS; i++) {
        if (g_notifs[i].used && g_notifs[i].id == id) { slot = i; break; }
        if (!g_notifs[i].used && slot < 0) slot = i;
    }
    if (slot >= 0) {
        g_notifs[slot].used = 1;
        g_notifs[slot].id = id;
    }
    if (g_headless) return 0;
#if defined(_WIN32)
    if (g_hwnd) {
        NOTIFYICONDATAW nid;
        memset(&nid, 0, sizeof nid);
        nid.cbSize = sizeof nid;
        nid.hWnd = g_hwnd;
        nid.uID = 1u;
        nid.uFlags = NIF_ICON | NIF_TIP | NIF_INFO;
        nid.hIcon = LoadIconW(NULL, IDI_APPLICATION);
        nid.dwInfoFlags = NIIF_INFO;
        MultiByteToWideChar(CP_UTF8, 0, t, -1, nid.szInfoTitle,
                            (int)(sizeof nid.szInfoTitle / sizeof nid.szInfoTitle[0]));
        MultiByteToWideChar(CP_UTF8, 0, b[0] ? b : t, -1, nid.szInfo,
                            (int)(sizeof nid.szInfo / sizeof nid.szInfo[0]));
        MultiByteToWideChar(CP_UTF8, 0, t, -1, nid.szTip,
                            (int)(sizeof nid.szTip / sizeof nid.szTip[0]));
        nid.szInfoTitle[(sizeof nid.szInfoTitle / sizeof nid.szInfoTitle[0]) - 1] = L'\0';
        nid.szInfo[(sizeof nid.szInfo / sizeof nid.szInfo[0]) - 1] = L'\0';
        nid.szTip[(sizeof nid.szTip / sizeof nid.szTip[0]) - 1] = L'\0';
        if (!g_tray_added) {
            if (Shell_NotifyIconW(NIM_ADD, &nid)) g_tray_added = 1;
        } else {
            Shell_NotifyIconW(NIM_MODIFY, &nid);
        }
    }
#else
    (void)t; (void)b;
#endif
    return 0;
}

SYSV int32_t afw_host_notify_cancel(int32_t id) {
    int i, any_left = 0;
    for (i = 0; i < AFW_MAX_NOTIFS; i++) {
        if (g_notifs[i].used && (id < 0 || g_notifs[i].id == id)) {
            g_notifs[i].used = 0;
        }
        if (g_notifs[i].used) any_left = 1;
    }
#if defined(_WIN32)
    if (!any_left && g_tray_added && g_hwnd) {
        NOTIFYICONDATAW nid;
        memset(&nid, 0, sizeof nid);
        nid.cbSize = sizeof nid;
        nid.hWnd = g_hwnd;
        nid.uID = 1u;
        Shell_NotifyIconW(NIM_DELETE, &nid);
        g_tray_added = 0;
    }
#else
    (void)any_left;
#endif
    return 0;
}

/* ---- V2 Phase 5: Multi-Instance Microsoft Edge WebView2 Chromium Bridge ---- */
#define AFW_MAX_WEBVIEWS   16
#define AFW_MAX_JS_RESULTS 64

static int webview_url_allowed(const char *url) {
    if (!url || !url[0]) return 0;
    if (strncmp(url, "https://", 8) == 0) return 1;
    if (strncmp(url, "http://", 7) == 0) return 1;
    if (strcmp(url, "about:blank") == 0) return 1;
    if (strncmp(url, "data:text/html", 14) == 0) return 1;
    return 0;
}

typedef struct {
    int32_t id;
    int     state; /* 0=unused, 1=pending, 2=ready */
    char   *json;
} AfwWv2JsResult;

static AfwWv2JsResult g_wv2_js[AFW_MAX_JS_RESULTS];
static int32_t g_wv2_next_eval_id = 1;

#if defined(_WIN32)
static SRWLOCK g_wv2_js_lock = SRWLOCK_INIT;
#define WV2_JS_LOCK()   AcquireSRWLockExclusive(&g_wv2_js_lock)
#define WV2_JS_UNLOCK() ReleaseSRWLockExclusive(&g_wv2_js_lock)
#else
static pthread_mutex_t g_wv2_js_lock = PTHREAD_MUTEX_INITIALIZER;
#define WV2_JS_LOCK()   pthread_mutex_lock(&g_wv2_js_lock)
#define WV2_JS_UNLOCK() pthread_mutex_unlock(&g_wv2_js_lock)
#endif

static int32_t wv2_js_alloc_slot(void) {
    int i, slot = -1;
    int32_t id;
    WV2_JS_LOCK();
    id = g_wv2_next_eval_id++;
    if (g_wv2_next_eval_id <= 0) g_wv2_next_eval_id = 1;
    for (i = 0; i < AFW_MAX_JS_RESULTS; i++) {
        if (g_wv2_js[i].state == 0) { slot = i; break; }
    }
    if (slot < 0) {
        /* Evict oldest completed slot first, else slot 0 */
        slot = 0;
        for (i = 0; i < AFW_MAX_JS_RESULTS; i++) {
            if (g_wv2_js[i].state == 2) { slot = i; break; }
        }
        free(g_wv2_js[slot].json);
        g_wv2_js[slot].json = NULL;
    }
    g_wv2_js[slot].id = id;
    g_wv2_js[slot].state = 1;
    g_wv2_js[slot].json = NULL;
    WV2_JS_UNLOCK();
    return id;
}

static void wv2_js_complete_slot(int32_t eval_id, const char *json_utf8) {
    int i;
    char *copy = NULL;
    const char *src = json_utf8 ? json_utf8 : "null";
    size_t len = strlen(src);
    copy = (char *)malloc(len + 1u);
    if (copy) memcpy(copy, src, len + 1u);
    WV2_JS_LOCK();
    for (i = 0; i < AFW_MAX_JS_RESULTS; i++) {
        if (g_wv2_js[i].state == 1 && g_wv2_js[i].id == eval_id) {
            free(g_wv2_js[i].json);
            g_wv2_js[i].json = copy;
            g_wv2_js[i].state = 2;
            copy = NULL;
            break;
        }
    }
    WV2_JS_UNLOCK();
    free(copy);
}

SYSV int32_t afw_host_webview_get_user_data_dir(char *out_buf, int32_t out_cap) {
    int n;
    if (!out_buf || out_cap <= 1) return -1;
    out_buf[0] = '\0';
    if (!g_app_host_data_dir[0]) return 0;
#if defined(_WIN32)
    n = snprintf(out_buf, (size_t)out_cap, "%s\\webview2", g_app_host_data_dir);
#else
    n = snprintf(out_buf, (size_t)out_cap, "%s/webview2", g_app_host_data_dir);
#endif
    if (n <= 0 || n >= out_cap) { out_buf[0] = '\0'; return -1; }
    return n;
}

SYSV int32_t afw_host_webview_poll_js(int32_t eval_id, char *out_buf, int32_t out_cap) {
    int i;
    int32_t rc = -1;
    if (eval_id <= 0 || !out_buf || out_cap <= 1) return -1;
    out_buf[0] = '\0';
    WV2_JS_LOCK();
    for (i = 0; i < AFW_MAX_JS_RESULTS; i++) {
        if (g_wv2_js[i].state != 0 && g_wv2_js[i].id == eval_id) {
            if (g_wv2_js[i].state == 1) {
                rc = 0; /* still pending */
            } else {
                const char *src = g_wv2_js[i].json ? g_wv2_js[i].json : "null";
                size_t len = strlen(src);
                if (len >= (size_t)out_cap) len = (size_t)out_cap - 1u;
                memcpy(out_buf, src, len);
                out_buf[len] = '\0';
                free(g_wv2_js[i].json);
                g_wv2_js[i].json = NULL;
                g_wv2_js[i].state = 0;
                g_wv2_js[i].id = 0;
                rc = 1; /* ready */
            }
            break;
        }
    }
    WV2_JS_UNLOCK();
    return rc;
}

#if defined(_WIN32)
typedef struct AfwWv2Env AfwWv2Env;
typedef struct AfwWv2Ctrl AfwWv2Ctrl;
typedef struct AfwWv2View AfwWv2View;
typedef struct AfwWv2EnvCb AfwWv2EnvCb;
typedef struct AfwWv2CtrlCb AfwWv2CtrlCb;
typedef struct AfwWv2JsCb AfwWv2JsCb;

typedef struct {
    HRESULT (STDMETHODCALLTYPE *QueryInterface)(AfwWv2EnvCb *, REFIID, void **);
    ULONG   (STDMETHODCALLTYPE *AddRef)(AfwWv2EnvCb *);
    ULONG   (STDMETHODCALLTYPE *Release)(AfwWv2EnvCb *);
    HRESULT (STDMETHODCALLTYPE *Invoke)(AfwWv2EnvCb *, HRESULT, AfwWv2Env *);
} AfwWv2EnvCbVtbl;

typedef struct {
    HRESULT (STDMETHODCALLTYPE *QueryInterface)(AfwWv2CtrlCb *, REFIID, void **);
    ULONG   (STDMETHODCALLTYPE *AddRef)(AfwWv2CtrlCb *);
    ULONG   (STDMETHODCALLTYPE *Release)(AfwWv2CtrlCb *);
    HRESULT (STDMETHODCALLTYPE *Invoke)(AfwWv2CtrlCb *, HRESULT, AfwWv2Ctrl *);
} AfwWv2CtrlCbVtbl;

typedef struct {
    HRESULT (STDMETHODCALLTYPE *QueryInterface)(AfwWv2JsCb *, REFIID, void **);
    ULONG   (STDMETHODCALLTYPE *AddRef)(AfwWv2JsCb *);
    ULONG   (STDMETHODCALLTYPE *Release)(AfwWv2JsCb *);
    HRESULT (STDMETHODCALLTYPE *Invoke)(AfwWv2JsCb *, HRESULT, LPCWSTR);
} AfwWv2JsCbVtbl;

typedef struct {
    HRESULT (STDMETHODCALLTYPE *QueryInterface)(AfwWv2Env *, REFIID, void **);
    ULONG   (STDMETHODCALLTYPE *AddRef)(AfwWv2Env *);
    ULONG   (STDMETHODCALLTYPE *Release)(AfwWv2Env *);
    HRESULT (STDMETHODCALLTYPE *CreateCoreWebView2Controller)(AfwWv2Env *, HWND, AfwWv2CtrlCb *);
} AfwWv2EnvVtbl;
struct AfwWv2Env { const AfwWv2EnvVtbl *lpVtbl; };

typedef struct {
    HRESULT (STDMETHODCALLTYPE *QueryInterface)(AfwWv2Ctrl *, REFIID, void **);
    ULONG   (STDMETHODCALLTYPE *AddRef)(AfwWv2Ctrl *);
    ULONG   (STDMETHODCALLTYPE *Release)(AfwWv2Ctrl *);
    HRESULT (STDMETHODCALLTYPE *get_IsVisible)(AfwWv2Ctrl *, BOOL *);
    HRESULT (STDMETHODCALLTYPE *put_IsVisible)(AfwWv2Ctrl *, BOOL);
    HRESULT (STDMETHODCALLTYPE *get_Bounds)(AfwWv2Ctrl *, RECT *);
    HRESULT (STDMETHODCALLTYPE *put_Bounds)(AfwWv2Ctrl *, RECT);
    void *pad[17]; /* slots 7..23 */
    HRESULT (STDMETHODCALLTYPE *Close)(AfwWv2Ctrl *);
    HRESULT (STDMETHODCALLTYPE *get_CoreWebView2)(AfwWv2Ctrl *, AfwWv2View **);
} AfwWv2CtrlVtbl;
struct AfwWv2Ctrl { const AfwWv2CtrlVtbl *lpVtbl; };

typedef struct {
    HRESULT (STDMETHODCALLTYPE *QueryInterface)(AfwWv2View *, REFIID, void **);
    ULONG   (STDMETHODCALLTYPE *AddRef)(AfwWv2View *);
    ULONG   (STDMETHODCALLTYPE *Release)(AfwWv2View *);
    void *pad_settings; /* slot 3: get_Settings */
    HRESULT (STDMETHODCALLTYPE *get_Source)(AfwWv2View *, LPWSTR *); /* slot 4 */
    HRESULT (STDMETHODCALLTYPE *Navigate)(AfwWv2View *, LPCWSTR);    /* slot 5 */
    HRESULT (STDMETHODCALLTYPE *NavigateToString)(AfwWv2View *, LPCWSTR); /* slot 6 */
    void *pad1[22]; /* slots 7..28 */
    HRESULT (STDMETHODCALLTYPE *ExecuteScript)(AfwWv2View *, LPCWSTR, AfwWv2JsCb *); /* slot 29 */
    void *pad2[1]; /* slot 30 */
    HRESULT (STDMETHODCALLTYPE *Reload)(AfwWv2View *); /* slot 31 */
    void *pad3[8]; /* slots 32..39 */
    HRESULT (STDMETHODCALLTYPE *GoBack)(AfwWv2View *); /* slot 40 */
    HRESULT (STDMETHODCALLTYPE *GoForward)(AfwWv2View *); /* slot 41 */
} AfwWv2ViewVtbl;
struct AfwWv2View { const AfwWv2ViewVtbl *lpVtbl; };

struct AfwWv2EnvCb  { const AfwWv2EnvCbVtbl  *lpVtbl; LONG ref; };
struct AfwWv2CtrlCb { const AfwWv2CtrlCbVtbl *lpVtbl; LONG ref; int slot_idx; uint32_t gen; };
struct AfwWv2JsCb   { const AfwWv2JsCbVtbl   *lpVtbl; LONG ref; int32_t eval_id; };

typedef HRESULT (STDAPICALLTYPE *PFN_CreateCoreWebView2EnvironmentWithOptions)(
    LPCWSTR browserExecutableFolder, LPCWSTR userDataFolder,
    void *environmentOptions, AfwWv2EnvCb *handler);

static HMODULE g_wv2_mod = NULL;
static PFN_CreateCoreWebView2EnvironmentWithOptions g_wv2_create_env = NULL;
static int g_wv2_probed = 0;
static AfwWv2Env *g_wv2_env = NULL;
static int g_wv2_env_creating = 0;

typedef struct {
    int         active;
    int         ctrl_requested;
    uint32_t    gen;
    AfwWv2Ctrl *ctrl;
    AfwWv2View *view;
    RECT        bounds;
    int         visible;
    wchar_t    *pending_url;
    wchar_t    *pending_html;
    wchar_t    *pending_js;
    int32_t     pending_js_id;
    char        last_url[2048];
} AfwWv2Slot;

static AfwWv2Slot g_wv2_slots[AFW_MAX_WEBVIEWS];

static wchar_t *wv2_utf8_to_wide(const char *utf8) {
    int n;
    wchar_t *w;
    if (!utf8) return NULL;
    n = MultiByteToWideChar(CP_UTF8, 0, utf8, -1, NULL, 0);
    if (n <= 0) return NULL;
    w = (wchar_t *)malloc((size_t)n * sizeof(wchar_t));
    if (!w) return NULL;
    if (MultiByteToWideChar(CP_UTF8, 0, utf8, -1, w, n) <= 0) {
        free(w);
        return NULL;
    }
    return w;
}

static char *wv2_wide_to_utf8(LPCWSTR w) {
    int n;
    char *u;
    if (!w) return NULL;
    n = WideCharToMultiByte(CP_UTF8, 0, w, -1, NULL, 0, NULL, NULL);
    if (n <= 0) return NULL;
    u = (char *)malloc((size_t)n);
    if (!u) return NULL;
    if (WideCharToMultiByte(CP_UTF8, 0, w, -1, u, n, NULL, NULL) <= 0) {
        free(u);
        return NULL;
    }
    return u;
}

static const GUID AFW_IID_IUnknown =
    { 0x00000000, 0x0000, 0x0000, { 0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46 } };
static const GUID AFW_IID_Wv2EnvCb =
    { 0x4e8a3389, 0xc9d8, 0x4bd2, { 0xb6, 0xb5, 0x12, 0x4f, 0xee, 0x6c, 0xc1, 0x4d } };
static const GUID AFW_IID_Wv2CtrlCb =
    { 0x6c4819f3, 0xc9b7, 0x4260, { 0x81, 0x27, 0xc9, 0xf5, 0xbd, 0xe7, 0xf6, 0x8c } };
/* IID_ICoreWebView2ExecuteScriptCompletedHandler = {49511172-CC67-4BCA-9923-137112F4C4CC} */
static const GUID AFW_IID_Wv2JsCb =
    { 0x49511172, 0xcc67, 0x4bca, { 0x99, 0x23, 0x13, 0x71, 0x12, 0xf4, 0xc4, 0xcc } };

static HRESULT STDMETHODCALLTYPE wv2_js_cb_qi(AfwWv2JsCb *self, REFIID riid, void **ppv) {
    if (!ppv) return E_POINTER;
    if (riid && (memcmp(riid, &AFW_IID_IUnknown, sizeof(GUID)) == 0 ||
                 memcmp(riid, &AFW_IID_Wv2JsCb, sizeof(GUID)) == 0)) {
        *ppv = self;
        InterlockedIncrement(&self->ref);
        return S_OK;
    }
    *ppv = NULL;
    return E_NOINTERFACE;
}
static ULONG STDMETHODCALLTYPE wv2_js_cb_addref(AfwWv2JsCb *self) {
    return (ULONG)InterlockedIncrement(&self->ref);
}
static ULONG STDMETHODCALLTYPE wv2_js_cb_release(AfwWv2JsCb *self) {
    ULONG r = (ULONG)InterlockedDecrement(&self->ref);
    if (r == 0) free(self);
    return r;
}
static HRESULT STDMETHODCALLTYPE wv2_js_cb_invoke(AfwWv2JsCb *self, HRESULT hr, LPCWSTR result_json) {
    if (SUCCEEDED(hr) && result_json) {
        char *u = wv2_wide_to_utf8(result_json);
        wv2_js_complete_slot(self->eval_id, u ? u : "null");
        free(u);
    } else {
        wv2_js_complete_slot(self->eval_id, "null");
    }
    return S_OK;
}
static const AfwWv2JsCbVtbl g_wv2_js_cb_vtbl = {
    wv2_js_cb_qi, wv2_js_cb_addref, wv2_js_cb_release, wv2_js_cb_invoke
};

static void wv2_dispatch_js_on_view(AfwWv2View *view, LPCWSTR wscript, int32_t eval_id) {
    AfwWv2JsCb *cb = (AfwWv2JsCb *)calloc(1, sizeof *cb);
    if (!cb) {
        wv2_js_complete_slot(eval_id, "null");
        return;
    }
    cb->lpVtbl = &g_wv2_js_cb_vtbl;
    cb->ref = 1;
    cb->eval_id = eval_id;
    if (FAILED(view->lpVtbl->ExecuteScript(view, wscript, cb))) {
        wv2_js_complete_slot(eval_id, "null");
    }
    cb->lpVtbl->Release(cb);
}

static HRESULT STDMETHODCALLTYPE wv2_ctrl_cb_qi(AfwWv2CtrlCb *self, REFIID riid, void **ppv) {
    if (!ppv) return E_POINTER;
    if (riid && (memcmp(riid, &AFW_IID_IUnknown, sizeof(GUID)) == 0 ||
                 memcmp(riid, &AFW_IID_Wv2CtrlCb, sizeof(GUID)) == 0)) {
        *ppv = self;
        InterlockedIncrement(&self->ref);
        return S_OK;
    }
    *ppv = NULL;
    return E_NOINTERFACE;
}
static ULONG STDMETHODCALLTYPE wv2_ctrl_cb_addref(AfwWv2CtrlCb *self) {
    return (ULONG)InterlockedIncrement(&self->ref);
}
static ULONG STDMETHODCALLTYPE wv2_ctrl_cb_release(AfwWv2CtrlCb *self) {
    ULONG r = (ULONG)InterlockedDecrement(&self->ref);
    if (r == 0) free(self);
    return r;
}
static HRESULT STDMETHODCALLTYPE wv2_ctrl_cb_invoke(AfwWv2CtrlCb *self, HRESULT hr, AfwWv2Ctrl *ctrl) {
    AfwWv2Slot *s;
    if (self->slot_idx < 0 || self->slot_idx >= AFW_MAX_WEBVIEWS) {
        if (ctrl) ctrl->lpVtbl->Close(ctrl);
        return S_OK;
    }
    s = &g_wv2_slots[self->slot_idx];
    if (FAILED(hr) || !ctrl || !s->active || self->gen != s->gen) {
        if (ctrl && (!s->active || self->gen != s->gen)) {
            ctrl->lpVtbl->Close(ctrl);
        }
        return S_OK;
    }
    ctrl->lpVtbl->AddRef(ctrl);
    s->ctrl = ctrl;
    if (SUCCEEDED(ctrl->lpVtbl->get_CoreWebView2(ctrl, &s->view)) && s->view) {
        ctrl->lpVtbl->put_Bounds(ctrl, s->bounds);
        ctrl->lpVtbl->put_IsVisible(ctrl, s->visible ? TRUE : FALSE);
        if (s->pending_url) {
            s->view->lpVtbl->Navigate(s->view, s->pending_url);
            free(s->pending_url);
            s->pending_url = NULL;
        } else if (s->pending_html) {
            s->view->lpVtbl->NavigateToString(s->view, s->pending_html);
            free(s->pending_html);
            s->pending_html = NULL;
        }
        if (s->pending_js) {
            wv2_dispatch_js_on_view(s->view, s->pending_js, s->pending_js_id);
            free(s->pending_js);
            s->pending_js = NULL;
            s->pending_js_id = 0;
        }
    }
    return S_OK;
}
static const AfwWv2CtrlCbVtbl g_wv2_ctrl_cb_vtbl = {
    wv2_ctrl_cb_qi, wv2_ctrl_cb_addref, wv2_ctrl_cb_release, wv2_ctrl_cb_invoke
};

static void wv2_request_controller_for_slot(int idx) {
    AfwWv2Slot *s;
    AfwWv2CtrlCb *cb;
    if (!g_wv2_env || !g_hwnd || idx < 0 || idx >= AFW_MAX_WEBVIEWS) return;
    s = &g_wv2_slots[idx];
    if (!s->active || s->ctrl_requested) return;
    cb = (AfwWv2CtrlCb *)calloc(1, sizeof *cb);
    if (!cb) return;
    cb->lpVtbl = &g_wv2_ctrl_cb_vtbl;
    cb->ref = 1;
    cb->slot_idx = idx;
    cb->gen = s->gen;
    s->ctrl_requested = 1;
    g_wv2_env->lpVtbl->CreateCoreWebView2Controller(g_wv2_env, g_hwnd, cb);
    cb->lpVtbl->Release(cb);
}

static HRESULT STDMETHODCALLTYPE wv2_env_cb_qi(AfwWv2EnvCb *self, REFIID riid, void **ppv) {
    if (!ppv) return E_POINTER;
    if (riid && (memcmp(riid, &AFW_IID_IUnknown, sizeof(GUID)) == 0 ||
                 memcmp(riid, &AFW_IID_Wv2EnvCb, sizeof(GUID)) == 0)) {
        *ppv = self;
        InterlockedIncrement(&self->ref);
        return S_OK;
    }
    *ppv = NULL;
    return E_NOINTERFACE;
}
static ULONG STDMETHODCALLTYPE wv2_env_cb_addref(AfwWv2EnvCb *self) {
    return (ULONG)InterlockedIncrement(&self->ref);
}
static ULONG STDMETHODCALLTYPE wv2_env_cb_release(AfwWv2EnvCb *self) {
    ULONG r = (ULONG)InterlockedDecrement(&self->ref);
    if (r == 0) free(self);
    return r;
}
static HRESULT STDMETHODCALLTYPE wv2_env_cb_invoke(AfwWv2EnvCb *self, HRESULT hr, AfwWv2Env *env) {
    int i;
    (void)self;
    g_wv2_env_creating = 0;
    if (FAILED(hr) || !env || !g_hwnd) return S_OK;
    if (!g_wv2_env) {
        env->lpVtbl->AddRef(env);
        g_wv2_env = env;
    }
    for (i = 0; i < AFW_MAX_WEBVIEWS; i++) {
        if (g_wv2_slots[i].active && !g_wv2_slots[i].ctrl_requested) {
            wv2_request_controller_for_slot(i);
        }
    }
    return S_OK;
}
static const AfwWv2EnvCbVtbl g_wv2_env_cb_vtbl = {
    wv2_env_cb_qi, wv2_env_cb_addref, wv2_env_cb_release, wv2_env_cb_invoke
};

static int ensure_webview2_loader(void) {
    if (g_wv2_probed) return g_wv2_create_env != NULL;
    g_wv2_probed = 1;
    g_wv2_mod = LoadLibraryW(L"WebView2Loader.dll");
    if (g_wv2_mod) {
        g_wv2_create_env = (PFN_CreateCoreWebView2EnvironmentWithOptions)
            GetProcAddress(g_wv2_mod, "CreateCoreWebView2EnvironmentWithOptions");
    }
    return g_wv2_create_env != NULL;
}

static AfwWv2Slot *wv2_get_slot(int32_t handle) {
    if (handle < 1 || handle > AFW_MAX_WEBVIEWS) return NULL;
    return g_wv2_slots[handle - 1].active ? &g_wv2_slots[handle - 1] : NULL;
}
#endif

SYSV int32_t afw_host_webview_create(int32_t x, int32_t y, int32_t w, int32_t h) {
    if (g_headless) return 0;
#if defined(_WIN32)
    if (!g_hwnd || !ensure_webview2_loader()) return 0;
    ensure_com_init();
    {
        int i, idx = -1;
        AfwWv2Slot *s;
        uint32_t next_gen;
        for (i = 0; i < AFW_MAX_WEBVIEWS; i++) {
            if (!g_wv2_slots[i].active) { idx = i; break; }
        }
        if (idx < 0) return 0;
        s = &g_wv2_slots[idx];
        next_gen = s->gen + 1u;
        memset(s, 0, sizeof *s);
        s->gen = next_gen;
        s->active = 1;
        s->visible = 1;
        s->bounds.left = x;
        s->bounds.top = y;
        s->bounds.right = x + (w > 0 ? w : 420);
        s->bounds.bottom = y + (h > 0 ? h : 740);

        if (g_wv2_env) {
            wv2_request_controller_for_slot(idx);
        } else if (!g_wv2_env_creating) {
            AfwWv2EnvCb *cb = (AfwWv2EnvCb *)calloc(1, sizeof *cb);
            char udir[1024];
            wchar_t *wudir = NULL;
            HRESULT hr;
            if (!cb) { s->active = 0; return 0; }
            cb->lpVtbl = &g_wv2_env_cb_vtbl;
            cb->ref = 1;
            if (afw_host_webview_get_user_data_dir(udir, (int32_t)sizeof udir) > 0) {
                wudir = wv2_utf8_to_wide(udir);
            }
            g_wv2_env_creating = 1;
            hr = g_wv2_create_env(NULL, wudir, NULL, cb);
            free(wudir);
            cb->lpVtbl->Release(cb);
            if (FAILED(hr)) {
                g_wv2_env_creating = 0;
                s->active = 0;
                return 0;
            }
        }
        return idx + 1;
    }
#else
    (void)x; (void)y; (void)w; (void)h;
    return 0;
#endif
}

SYSV int32_t afw_host_webview_navigate(int32_t handle, const char *url) {
    if (handle < 1 || handle > AFW_MAX_WEBVIEWS || !webview_url_allowed(url)) return -1;
#if defined(_WIN32)
    {
        AfwWv2Slot *s = wv2_get_slot(handle);
        wchar_t *wurl;
        if (!s) return -1;
        snprintf(s->last_url, sizeof s->last_url, "%s", url);
        wurl = wv2_utf8_to_wide(url);
        if (!wurl) return -1;
        if (s->view) {
            s->view->lpVtbl->Navigate(s->view, wurl);
            free(wurl);
        } else {
            free(s->pending_html);
            s->pending_html = NULL;
            free(s->pending_url);
            s->pending_url = wurl;
        }
        return 0;
    }
#else
    return -1;
#endif
}

SYSV int32_t afw_host_webview_load_html(int32_t handle, const char *html) {
    if (handle < 1 || handle > AFW_MAX_WEBVIEWS || !html) return -1;
#if defined(_WIN32)
    {
        AfwWv2Slot *s = wv2_get_slot(handle);
        wchar_t *whtml;
        if (!s) return -1;
        whtml = wv2_utf8_to_wide(html);
        if (!whtml) return -1;
        if (s->view) {
            s->view->lpVtbl->NavigateToString(s->view, whtml);
            free(whtml);
        } else {
            free(s->pending_url);
            s->pending_url = NULL;
            free(s->pending_html);
            s->pending_html = whtml;
        }
        return 0;
    }
#else
    return -1;
#endif
}

SYSV int32_t afw_host_webview_eval_js(int32_t handle, const char *script) {
    if (handle < 1 || handle > AFW_MAX_WEBVIEWS || !script) return -1;
#if defined(_WIN32)
    {
        AfwWv2Slot *s = wv2_get_slot(handle);
        wchar_t *ws;
        int32_t eval_id;
        if (!s) return -1;
        ws = wv2_utf8_to_wide(script);
        if (!ws) return -1;
        eval_id = wv2_js_alloc_slot();
        if (s->view) {
            wv2_dispatch_js_on_view(s->view, ws, eval_id);
            free(ws);
        } else {
            if (s->pending_js) {
                wv2_js_complete_slot(s->pending_js_id, "null");
                free(s->pending_js);
            }
            s->pending_js = ws;
            s->pending_js_id = eval_id;
        }
        return eval_id;
    }
#else
    (void)wv2_js_alloc_slot;
    (void)wv2_js_complete_slot;
    return -1;
#endif
}

SYSV int32_t afw_host_webview_get_url(int32_t handle, char *out_buf, int32_t out_cap) {
    if (handle < 1 || handle > AFW_MAX_WEBVIEWS || !out_buf || out_cap <= 1) return -1;
    out_buf[0] = '\0';
#if defined(_WIN32)
    {
        AfwWv2Slot *s = wv2_get_slot(handle);
        LPWSTR wsrc = NULL;
        if (!s) return -1;
        if (s->view && SUCCEEDED(s->view->lpVtbl->get_Source(s->view, &wsrc)) && wsrc) {
            char *u = wv2_wide_to_utf8(wsrc);
            CoTaskMemFree(wsrc);
            if (u) {
                int n = snprintf(out_buf, (size_t)out_cap, "%s", u);
                snprintf(s->last_url, sizeof s->last_url, "%s", u);
                free(u);
                return (n > 0 && n < out_cap) ? n : 0;
            }
        }
        if (s->last_url[0]) {
            int n = snprintf(out_buf, (size_t)out_cap, "%s", s->last_url);
            return (n > 0 && n < out_cap) ? n : 0;
        }
        return 0;
    }
#else
    return -1;
#endif
}

SYSV int32_t afw_host_webview_set_bounds(int32_t handle, int32_t x, int32_t y,
                                         int32_t w, int32_t h, int32_t visible) {
    if (handle < 1 || handle > AFW_MAX_WEBVIEWS) return -1;
#if defined(_WIN32)
    {
        AfwWv2Slot *s = wv2_get_slot(handle);
        if (!s) return -1;
        s->bounds.left = x;
        s->bounds.top = y;
        s->bounds.right = x + (w > 0 ? w : 1);
        s->bounds.bottom = y + (h > 0 ? h : 1);
        s->visible = visible ? 1 : 0;
        if (s->ctrl) {
            s->ctrl->lpVtbl->put_Bounds(s->ctrl, s->bounds);
            s->ctrl->lpVtbl->put_IsVisible(s->ctrl, s->visible ? TRUE : FALSE);
        }
        return 0;
    }
#else
    (void)x; (void)y; (void)w; (void)h; (void)visible;
    return -1;
#endif
}

SYSV int32_t afw_host_webview_go_back(int32_t handle) {
    if (handle < 1 || handle > AFW_MAX_WEBVIEWS) return -1;
#if defined(_WIN32)
    {
        AfwWv2Slot *s = wv2_get_slot(handle);
        if (!s || !s->view) return -1;
        return SUCCEEDED(s->view->lpVtbl->GoBack(s->view)) ? 0 : -1;
    }
#else
    return -1;
#endif
}

SYSV int32_t afw_host_webview_go_forward(int32_t handle) {
    if (handle < 1 || handle > AFW_MAX_WEBVIEWS) return -1;
#if defined(_WIN32)
    {
        AfwWv2Slot *s = wv2_get_slot(handle);
        if (!s || !s->view) return -1;
        return SUCCEEDED(s->view->lpVtbl->GoForward(s->view)) ? 0 : -1;
    }
#else
    return -1;
#endif
}

SYSV int32_t afw_host_webview_reload(int32_t handle) {
    if (handle < 1 || handle > AFW_MAX_WEBVIEWS) return -1;
#if defined(_WIN32)
    {
        AfwWv2Slot *s = wv2_get_slot(handle);
        if (!s || !s->view) return -1;
        return SUCCEEDED(s->view->lpVtbl->Reload(s->view)) ? 0 : -1;
    }
#else
    return -1;
#endif
}

SYSV int32_t afw_host_webview_destroy(int32_t handle) {
    if (handle < 1 || handle > AFW_MAX_WEBVIEWS) return -1;
#if defined(_WIN32)
    {
        AfwWv2Slot *s = &g_wv2_slots[handle - 1];
        if (!s->active) return 0;
        s->active = 0;
        s->ctrl_requested = 0;
        free(s->pending_url);
        free(s->pending_html);
        if (s->pending_js) {
            wv2_js_complete_slot(s->pending_js_id, "null");
            free(s->pending_js);
        }
        s->pending_url = NULL;
        s->pending_html = NULL;
        s->pending_js = NULL;
        s->pending_js_id = 0;
        s->last_url[0] = '\0';
        if (s->view) { s->view->lpVtbl->Release(s->view); s->view = NULL; }
        if (s->ctrl) {
            s->ctrl->lpVtbl->Close(s->ctrl);
            s->ctrl->lpVtbl->Release(s->ctrl);
            s->ctrl = NULL;
        }
        return 0;
    }
#else
    return 0;
#endif
}
