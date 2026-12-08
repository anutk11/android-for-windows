/*
 * gfx_d2d.cpp - Windows Primary GPU Backend: Direct2D 1 + DirectWrite 3 + WIC (V2 Phase 4).
 *
 * - Interactive mode (!headless && hwnd): renders directly via GPU ID2D1HwndRenderTarget
 *   to the Win32 HWND with ZERO GPU->Java pixel readback.
 * - Headless mode (headless || !hwnd): renders via IWICBitmap + CreateWicBitmapRenderTarget
 *   using the exact same Direct2D + DirectWrite pipeline, exporting --screenshot= BMP cleanly.
 * - Typography: loads original Android 14 fonts (art/fonts/ TTFs) and APK custom TTF/OTF fonts
 *   via IDWriteFactory5 (IDWriteFontSetBuilder1 + IDWriteInMemoryFontFileLoader), with Windows
 *   system fonts appended AFTER Android/APK fonts for seamless emoji/CJK fallback.
 * - Zero MSVC STL header dependency (pure Win32/COM + C runtime) so clang-cl compiles cleanly
 *   across all Visual Studio / Windows SDK versions with /EHs-c- /GR-.
 * - Dynamically loads d2d1.dll and dwrite.dll so stripped Windows systems fall back gracefully.
 *
 * All Direct2D/DirectWrite/WIC Win32 calls are isolated inside this single file (Rule 8).
 */
#include "gfx_backend.h"
#include "win_host.h"

#if defined(_WIN32)

#ifndef _WIN32_WINNT
#define _WIN32_WINNT 0x0A00
#endif
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX

#include <windows.h>
#include <objbase.h>
#include <wincodec.h>
#include <d2d1.h>
#include <dwrite.h>
#include <dwrite_3.h>

#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

namespace {

typedef HRESULT (WINAPI *PFN_D2D1CreateFactory)(
    D2D1_FACTORY_TYPE factoryType,
    REFIID riid,
    CONST D2D1_FACTORY_OPTIONS *pFactoryOptions,
    void **ppIFactory);

typedef HRESULT (WINAPI *PFN_DWriteCreateFactory)(
    DWRITE_FACTORY_TYPE factoryType,
    REFIID iid,
    IUnknown **factory);

template <typename T>
static inline void safe_release(T *&p) {
    if (p) {
        p->Release();
        p = nullptr;
    }
}

/* ---- Thread-safety lock (protects background measureText/recycle vs UI submit_frame/WM_PAINT) ---- */
static INIT_ONCE g_cs_once = INIT_ONCE_STATIC_INIT;
static CRITICAL_SECTION g_cs;

static BOOL CALLBACK init_cs_cb(PINIT_ONCE, PVOID, PVOID *) {
    InitializeCriticalSection(&g_cs);
    return TRUE;
}

static inline void lock_gfx() {
    InitOnceExecuteOnce(&g_cs_once, init_cs_cb, nullptr, nullptr);
    EnterCriticalSection(&g_cs);
}

static inline void unlock_gfx() {
    LeaveCriticalSection(&g_cs);
}

/* ---- Zero-STL UTF-8 -> UTF-16 stack/heap helper ---- */
struct WideBuf {
    wchar_t stack[512];
    wchar_t *ptr;
    size_t len;

    WideBuf() : ptr(stack), len(0) { stack[0] = L'\0'; }
    ~WideBuf() {
        if (ptr && ptr != stack) free(ptr);
    }
    bool assign_utf8(const char *s) {
        if (ptr && ptr != stack) {
            free(ptr);
            ptr = stack;
        }
        len = 0;
        stack[0] = L'\0';
        if (!s || !s[0]) return false;
        int need = MultiByteToWideChar(CP_UTF8, 0, s, -1, nullptr, 0);
        if (need <= 1) return false;
        if ((size_t)need <= sizeof(stack) / sizeof(stack[0])) {
            ptr = stack;
        } else {
            ptr = (wchar_t *)malloc((size_t)need * sizeof(wchar_t));
            if (!ptr) {
                ptr = stack;
                return false;
            }
        }
        int wrote = MultiByteToWideChar(CP_UTF8, 0, s, -1, ptr, need);
        if (wrote <= 1) {
            if (ptr != stack) { free(ptr); ptr = stack; }
            stack[0] = L'\0';
            len = 0;
            return false;
        }
        len = (size_t)(wrote - 1);
        return true;
    }
};

static void to_lower_ascii_buf(const char *s, char *out, size_t cap) {
    if (!out || cap == 0) return;
    size_t i = 0;
    if (s) {
        while (s[i] && i + 1 < cap) {
            char c = s[i];
            if (c >= 'A' && c <= 'Z') c = (char)(c - 'A' + 'a');
            out[i++] = c;
        }
    }
    out[i] = '\0';
}

static void copy_wstr(wchar_t *dst, size_t cap, const wchar_t *src) {
    if (!dst || cap == 0) return;
    size_t i = 0;
    if (src) {
        while (src[i] && i + 1 < cap) {
            dst[i] = src[i];
            i++;
        }
    }
    dst[i] = L'\0';
}

static wchar_t *dup_wstr(const wchar_t *src) {
    if (!src) return nullptr;
    size_t n = wcslen(src);
    wchar_t *p = (wchar_t *)malloc((n + 1) * sizeof(wchar_t));
    if (p) memcpy(p, src, (n + 1) * sizeof(wchar_t));
    return p;
}

static char *dup_cstr(const char *src) {
    if (!src) src = "";
    size_t n = strlen(src);
    char *p = (char *)malloc(n + 1);
    if (p) memcpy(p, src, n + 1);
    return p;
}

static const char *find_basename(const char *path) {
    const char *last = path;
    if (!path) return "";
    for (const char *p = path; *p; p++) {
        if (*p == '/' || *p == '\\') last = p + 1;
    }
    return last;
}

static inline D2D1_COLOR_F argb_to_d2d(uint32_t argb) {
    return D2D1::ColorF(
        ((argb >> 16) & 0xFFu) / 255.0f,
        ((argb >>  8) & 0xFFu) / 255.0f,
        ((argb      ) & 0xFFu) / 255.0f,
        ((argb >> 24) & 0xFFu) / 255.0f);
}

static inline uint32_t premul_argb(uint32_t p) {
    uint32_t a = (p >> 24) & 0xFFu;
    if (a == 255u) return p;
    if (a == 0u) return 0u;
    uint32_t r = (((p >> 16) & 0xFFu) * a + 127u) / 255u;
    uint32_t g = (((p >>  8) & 0xFFu) * a + 127u) / 255u;
    uint32_t b = (((p      ) & 0xFFu) * a + 127u) / 255u;
    return (a << 24) | (r << 16) | (g << 8) | b;
}

/* ---- Module & Factory state ---- */
static HMODULE g_d2d_dll = nullptr;
static HMODULE g_dw_dll  = nullptr;
static ID2D1Factory *g_d2d_factory = nullptr;
static IWICImagingFactory *g_wic_factory = nullptr;
static IDWriteFactory *g_dw_factory = nullptr;
static IDWriteFactory5 *g_dw_factory5 = nullptr;
static IDWriteInMemoryFontFileLoader *g_mem_loader = nullptr;
static bool g_mem_loader_registered = false;

/* ---- Render target & device-dependent resources ---- */
static HWND g_hwnd = nullptr;
static int  g_headless = 0;
static int32_t g_w = 0, g_h = 0;
static ID2D1HwndRenderTarget *g_hwnd_rt = nullptr;
static IWICBitmap *g_wic_bmp = nullptr;
static ID2D1RenderTarget *g_rt = nullptr;
static ID2D1SolidColorBrush *g_brush = nullptr;
static const size_t MAX_LAYERS = 64;
static ID2D1Layer *g_layer_pool[MAX_LAYERS] = {};
static size_t g_layer_count = 0;

/* ---- Texture cache (keyed by Android Bitmap mId + mGeneration) ---- */
static const size_t MAX_TEXTURES = 256;
struct TexEntry {
    int used;
    int32_t id;
    int32_t gen;
    int32_t w;
    int32_t h;
    uint64_t last_use;
    uint32_t *premul;
    ID2D1Bitmap *d2d_bmp;
};
static TexEntry g_textures[MAX_TEXTURES] = {};
static uint64_t g_tex_tick = 0;

/* ---- Font collection (Android 14 disk fonts + APK in-memory fonts + Windows fallback) ---- */
struct MemFontNode {
    char alias_lower[256];
    char base_lower[256];
    char stem_lower[256];
    wchar_t family[128];
    uint8_t *bytes;
    uint32_t len;
    IDWriteFontFile *font_file;
    MemFontNode *next;
};

static wchar_t **g_disk_fonts = nullptr;
static size_t g_disk_font_count = 0;
static size_t g_disk_font_cap = 0;
static MemFontNode *g_mem_fonts_head = nullptr;
static IDWriteFontCollection1 *g_font_collection = nullptr;
static bool g_fonts_dirty = true;
static bool g_has_roboto = false;
static bool g_has_roboto_condensed = false;
static bool g_has_noto_serif = false;
static bool g_has_droid_mono = false;

/* ---- TextFormat LRU cache ---- */
static const size_t MAX_FMT_CACHE = 64;
struct TextFmtEntry {
    int used;
    wchar_t family[128];
    int32_t weight;
    int32_t italic;
    int32_t size10;
    IDWriteTextFormat *fmt;
    uint64_t tick;
};
static TextFmtEntry g_fmt_cache[MAX_FMT_CACHE] = {};
static uint64_t g_fmt_tick = 0;

/* ---- Cached last frame DisplayList for WM_PAINT repaint ---- */
static int32_t *g_last_ops = nullptr;
static int32_t  g_last_nops = 0;
static float   *g_last_floats = nullptr;
static int32_t  g_last_nfloats = 0;
static char   **g_last_strings = nullptr;
static int32_t  g_last_nstrings = 0;
static int32_t  g_last_w = 0, g_last_h = 0;

static void clear_last_frame() {
    free(g_last_ops);
    g_last_ops = nullptr;
    g_last_nops = 0;
    free(g_last_floats);
    g_last_floats = nullptr;
    g_last_nfloats = 0;
    if (g_last_strings) {
        for (int32_t i = 0; i < g_last_nstrings; i++) free(g_last_strings[i]);
        free(g_last_strings);
        g_last_strings = nullptr;
    }
    g_last_nstrings = 0;
    g_last_w = 0;
    g_last_h = 0;
}

static void clear_fmt_cache() {
    for (size_t i = 0; i < MAX_FMT_CACHE; i++) {
        if (g_fmt_cache[i].used) {
            safe_release(g_fmt_cache[i].fmt);
            g_fmt_cache[i].used = 0;
        }
    }
}

static void clear_disk_fonts() {
    if (g_disk_fonts) {
        for (size_t i = 0; i < g_disk_font_count; i++) free(g_disk_fonts[i]);
        free(g_disk_fonts);
        g_disk_fonts = nullptr;
    }
    g_disk_font_count = 0;
    g_disk_font_cap = 0;
}

static void push_disk_font(const wchar_t *full_path) {
    if (!full_path || !full_path[0]) return;
    if (g_disk_font_count >= g_disk_font_cap) {
        size_t ncap = g_disk_font_cap ? g_disk_font_cap * 2 : 32;
        wchar_t **nb = (wchar_t **)realloc(g_disk_fonts, ncap * sizeof(wchar_t *));
        if (!nb) return;
        g_disk_fonts = nb;
        g_disk_font_cap = ncap;
    }
    wchar_t *copy = dup_wstr(full_path);
    if (copy) g_disk_fonts[g_disk_font_count++] = copy;
}

static void release_device_resources() {
    safe_release(g_brush);
    for (size_t i = 0; i < g_layer_count; i++) {
        safe_release(g_layer_pool[i]);
    }
    g_layer_count = 0;
    for (size_t i = 0; i < MAX_TEXTURES; i++) {
        if (g_textures[i].used) safe_release(g_textures[i].d2d_bmp);
    }
    if (g_hwnd_rt) {
        g_hwnd_rt->Release();
        g_hwnd_rt = nullptr;
        g_rt = nullptr;
    } else {
        safe_release(g_rt);
    }
    safe_release(g_wic_bmp);
}

static bool ensure_render_target(int32_t w, int32_t h) {
    if (w <= 0 || h <= 0) return false;
    if (g_rt && g_w == w && g_h == h) return true;

    if (g_hwnd_rt && !g_headless && g_hwnd) {
        D2D1_SIZE_U sz = D2D1::SizeU((UINT32)w, (UINT32)h);
        if (SUCCEEDED(g_hwnd_rt->Resize(sz))) {
            g_w = w;
            g_h = h;
            return true;
        }
    }

    release_device_resources();

    if (!g_headless && g_hwnd) {
        D2D1_RENDER_TARGET_PROPERTIES rt_props = D2D1::RenderTargetProperties(
            D2D1_RENDER_TARGET_TYPE_DEFAULT,
            D2D1::PixelFormat(DXGI_FORMAT_B8G8R8A8_UNORM, D2D1_ALPHA_MODE_IGNORE),
            96.0f, 96.0f);
        D2D1_HWND_RENDER_TARGET_PROPERTIES hwnd_props = D2D1::HwndRenderTargetProperties(
            g_hwnd, D2D1::SizeU((UINT32)w, (UINT32)h), D2D1_PRESENT_OPTIONS_NONE);
        HRESULT hr = g_d2d_factory->CreateHwndRenderTarget(rt_props, hwnd_props, &g_hwnd_rt);
        if (FAILED(hr) || !g_hwnd_rt) return false;
        g_rt = g_hwnd_rt;
    } else {
        if (!g_wic_factory) return false;
        HRESULT hr = g_wic_factory->CreateBitmap(
            (UINT)w, (UINT)h, GUID_WICPixelFormat32bppPBGRA, WICBitmapCacheOnLoad, &g_wic_bmp);
        if (FAILED(hr) || !g_wic_bmp) return false;
        D2D1_RENDER_TARGET_PROPERTIES rt_props = D2D1::RenderTargetProperties(
            D2D1_RENDER_TARGET_TYPE_DEFAULT,
            D2D1::PixelFormat(DXGI_FORMAT_B8G8R8A8_UNORM, D2D1_ALPHA_MODE_PREMULTIPLIED),
            96.0f, 96.0f);
        hr = g_d2d_factory->CreateWicBitmapRenderTarget(g_wic_bmp, rt_props, &g_rt);
        if (FAILED(hr) || !g_rt) {
            safe_release(g_wic_bmp);
            return false;
        }
    }

    g_rt->SetTextAntialiasMode(D2D1_TEXT_ANTIALIAS_MODE_GRAYSCALE);
    g_rt->SetAntialiasMode(D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
    if (FAILED(g_rt->CreateSolidColorBrush(D2D1::ColorF(D2D1::ColorF::White), &g_brush))) {
        release_device_resources();
        return false;
    }
    g_w = w;
    g_h = h;
    return true;
}

static bool font_collection_has_family(IDWriteFontCollection *col, const wchar_t *name) {
    if (!col || !name || !name[0]) return false;
    UINT32 idx = 0;
    BOOL exists = FALSE;
    return SUCCEEDED(col->FindFamilyName(name, &idx, &exists)) && exists;
}

static void extract_family_name_from_file(IDWriteFontFile *ff, wchar_t *out, size_t cap) {
    if (!out || cap == 0) return;
    out[0] = L'\0';
    if (!g_dw_factory5 || !ff) return;
    IDWriteFontSetBuilder1 *b = nullptr;
    if (FAILED(g_dw_factory5->CreateFontSetBuilder(&b)) || !b) return;
    if (SUCCEEDED(b->AddFontFile(ff))) {
        IDWriteFontSet *fs = nullptr;
        if (SUCCEEDED(b->CreateFontSet(&fs)) && fs) {
            if (fs->GetFontCount() > 0) {
                IDWriteFontCollection1 *col = nullptr;
                if (SUCCEEDED(g_dw_factory5->CreateFontCollectionFromFontSet(fs, &col)) && col) {
                    if (col->GetFontFamilyCount() > 0) {
                        IDWriteFontFamily *fam = nullptr;
                        if (SUCCEEDED(col->GetFontFamily(0, &fam)) && fam) {
                            IDWriteLocalizedStrings *strs = nullptr;
                            if (SUCCEEDED(fam->GetFamilyNames(&strs)) && strs && strs->GetCount() > 0) {
                                UINT32 idx = 0;
                                BOOL found = FALSE;
                                if (FAILED(strs->FindLocaleName(L"en-us", &idx, &found)) || !found) idx = 0;
                                UINT32 len = 0;
                                if (SUCCEEDED(strs->GetStringLength(idx, &len)) && len > 0 && len + 1 < cap) {
                                    if (FAILED(strs->GetString(idx, out, (UINT32)cap))) out[0] = L'\0';
                                }
                            }
                            safe_release(strs);
                            fam->Release();
                        }
                    }
                    col->Release();
                }
            }
            safe_release(fs);
        }
    }
    safe_release(b);
}

static void rebuild_font_collection_if_dirty() {
    if (!g_fonts_dirty) return;
    g_fonts_dirty = false;
    clear_fmt_cache();
    safe_release(g_font_collection);
    g_has_roboto = false;
    g_has_roboto_condensed = false;
    g_has_noto_serif = false;
    g_has_droid_mono = false;

    if (!g_dw_factory5) return;

    IDWriteFontSetBuilder1 *builder = nullptr;
    if (FAILED(g_dw_factory5->CreateFontSetBuilder(&builder)) || !builder) return;

    /* 1. APK custom in-memory fonts (highest priority) */
    for (MemFontNode *mf = g_mem_fonts_head; mf; mf = mf->next) {
        if (mf->font_file) builder->AddFontFile(mf->font_file);
    }

    /* 2. Extracted Android 14 system fonts (art/fonts/ TTF and OTF files) */
    for (size_t i = 0; i < g_disk_font_count; i++) {
        IDWriteFontFile *ff = nullptr;
        if (SUCCEEDED(g_dw_factory->CreateFontFileReference(g_disk_fonts[i], nullptr, &ff)) && ff) {
            builder->AddFontFile(ff);
            ff->Release();
        }
    }

    /* 3. Windows system fonts appended AFTER Android/APK fonts for emoji & CJK fallback */
    IDWriteFontSet *sys_set = nullptr;
    if (SUCCEEDED(g_dw_factory5->GetSystemFontSet(&sys_set)) && sys_set) {
        builder->AddFontSet(sys_set);
        sys_set->Release();
    }

    IDWriteFontSet *combined = nullptr;
    if (SUCCEEDED(builder->CreateFontSet(&combined)) && combined) {
        g_dw_factory5->CreateFontCollectionFromFontSet(combined, &g_font_collection);
        combined->Release();
    }
    builder->Release();

    if (g_font_collection) {
        g_has_roboto = font_collection_has_family(g_font_collection, L"Roboto");
        g_has_roboto_condensed = font_collection_has_family(g_font_collection, L"Roboto Condensed");
        g_has_noto_serif = font_collection_has_family(g_font_collection, L"Noto Serif");
        g_has_droid_mono = font_collection_has_family(g_font_collection, L"Droid Sans Mono");
        static bool s_logged_fonts = false;
        if (!s_logged_fonts && g_disk_font_count > 0) {
            size_t apk_cnt = 0;
            for (MemFontNode *mf = g_mem_fonts_head; mf; mf = mf->next) apk_cnt++;
            fprintf(stdout, "[afw] DirectWrite fonts: disk=%zu apk=%zu roboto=%d noto_serif=%d droid_mono=%d\n",
                    g_disk_font_count, apk_cnt, g_has_roboto ? 1 : 0,
                    g_has_noto_serif ? 1 : 0, g_has_droid_mono ? 1 : 0);
            s_logged_fonts = true;
        }
    }
}

static void resolve_family_name(const char *family_utf8, int32_t *weight_io,
                                wchar_t *out, size_t cap) {
    rebuild_font_collection_if_dirty();
    char fl[256];
    to_lower_ascii_buf(family_utf8, fl, sizeof(fl));

    if (fl[0]) {
        const char *base = find_basename(fl);
        for (MemFontNode *mf = g_mem_fonts_head; mf; mf = mf->next) {
            if (!mf->family[0]) continue;
            if (strcmp(mf->alias_lower, fl) == 0 ||
                (base[0] && (strcmp(mf->base_lower, base) == 0 || strcmp(mf->stem_lower, base) == 0)) ||
                (mf->stem_lower[0] && strcmp(mf->stem_lower, fl) == 0)) {
                copy_wstr(out, cap, mf->family);
                return;
            }
        }
    }

    if (!fl[0] || strcmp(fl, "sans-serif") == 0 || strcmp(fl, "roboto") == 0 ||
        strcmp(fl, "sans-serif-thin") == 0 || strcmp(fl, "sans-serif-light") == 0 ||
        strcmp(fl, "sans-serif-medium") == 0 || strcmp(fl, "sans-serif-black") == 0) {
        if (weight_io && *weight_io == 400) {
            if (strcmp(fl, "sans-serif-thin") == 0) *weight_io = 100;
            else if (strcmp(fl, "sans-serif-light") == 0) *weight_io = 300;
            else if (strcmp(fl, "sans-serif-medium") == 0) *weight_io = 500;
            else if (strcmp(fl, "sans-serif-black") == 0) *weight_io = 900;
        }
        copy_wstr(out, cap, g_has_roboto ? L"Roboto" : L"Segoe UI");
        return;
    }
    if (strncmp(fl, "sans-serif-condensed", 20) == 0) {
        copy_wstr(out, cap, g_has_roboto_condensed ? L"Roboto Condensed" : (g_has_roboto ? L"Roboto" : L"Segoe UI"));
        return;
    }
    if (strcmp(fl, "serif") == 0 || strcmp(fl, "noto-serif") == 0) {
        copy_wstr(out, cap, g_has_noto_serif ? L"Noto Serif" : L"Georgia");
        return;
    }
    if (strcmp(fl, "monospace") == 0 || strcmp(fl, "droid-sans-mono") == 0) {
        copy_wstr(out, cap, g_has_droid_mono ? L"Droid Sans Mono" : L"Consolas");
        return;
    }

    WideBuf wb;
    if (wb.assign_utf8(family_utf8) && g_font_collection &&
        font_collection_has_family(g_font_collection, wb.ptr)) {
        copy_wstr(out, cap, wb.ptr);
        return;
    }
    copy_wstr(out, cap, g_has_roboto ? L"Roboto" : L"Segoe UI");
}

static IDWriteTextFormat *get_text_format(const char *family_utf8, float px_size,
                                          int32_t weight, int32_t italic) {
    if (!g_dw_factory) return nullptr;
    if (px_size < 1.0f) px_size = 1.0f;
    if (weight < 100) weight = 100;
    if (weight > 950) weight = 950;
    int32_t w_adj = weight;
    wchar_t fam[128];
    resolve_family_name(family_utf8, &w_adj, fam, sizeof(fam) / sizeof(fam[0]));
    int32_t size10 = (int32_t)(px_size * 10.0f + 0.5f);
    int32_t it_flag = italic ? 1 : 0;

    int free_idx = -1;
    int victim_idx = 0;
    uint64_t oldest_tick = UINT64_MAX;
    for (size_t i = 0; i < MAX_FMT_CACHE; i++) {
        TextFmtEntry &e = g_fmt_cache[i];
        if (!e.used) {
            if (free_idx < 0) free_idx = (int)i;
            continue;
        }
        if (e.weight == w_adj && e.italic == it_flag && e.size10 == size10 &&
            wcscmp(e.family, fam) == 0 && e.fmt) {
            e.tick = ++g_fmt_tick;
            return e.fmt;
        }
        if (e.tick < oldest_tick) {
            oldest_tick = e.tick;
            victim_idx = (int)i;
        }
    }

    IDWriteTextFormat *fmt = nullptr;
    HRESULT hr = g_dw_factory->CreateTextFormat(
        fam,
        g_font_collection,
        (DWRITE_FONT_WEIGHT)w_adj,
        it_flag ? DWRITE_FONT_STYLE_ITALIC : DWRITE_FONT_STYLE_NORMAL,
        DWRITE_FONT_STRETCH_NORMAL,
        px_size,
        L"en-us",
        &fmt);
    if (FAILED(hr) || !fmt) {
        hr = g_dw_factory->CreateTextFormat(
            L"Segoe UI", nullptr,
            (DWRITE_FONT_WEIGHT)w_adj,
            it_flag ? DWRITE_FONT_STYLE_ITALIC : DWRITE_FONT_STYLE_NORMAL,
            DWRITE_FONT_STRETCH_NORMAL,
            px_size,
            L"en-us",
            &fmt);
        if (FAILED(hr) || !fmt) return nullptr;
    }
    fmt->SetWordWrapping(DWRITE_WORD_WRAPPING_NO_WRAP);

    int slot = (free_idx >= 0) ? free_idx : victim_idx;
    if (g_fmt_cache[slot].used) safe_release(g_fmt_cache[slot].fmt);
    g_fmt_cache[slot].used = 1;
    copy_wstr(g_fmt_cache[slot].family, sizeof(g_fmt_cache[slot].family) / sizeof(wchar_t), fam);
    g_fmt_cache[slot].weight = w_adj;
    g_fmt_cache[slot].italic = it_flag;
    g_fmt_cache[slot].size10 = size10;
    g_fmt_cache[slot].fmt = fmt;
    g_fmt_cache[slot].tick = ++g_fmt_tick;
    return fmt;
}

static TexEntry *find_texture_slot(int32_t tex_id) {
    for (size_t i = 0; i < MAX_TEXTURES; i++) {
        if (g_textures[i].used && g_textures[i].id == tex_id) return &g_textures[i];
    }
    return nullptr;
}

static ID2D1Bitmap *get_or_create_d2d_bitmap(int32_t tex_id) {
    TexEntry *e = find_texture_slot(tex_id);
    if (!e) return nullptr;
    e->last_use = ++g_tex_tick;
    if (e->d2d_bmp) return e->d2d_bmp;
    if (!g_rt || !e->premul || e->w <= 0 || e->h <= 0) return nullptr;
    D2D1_BITMAP_PROPERTIES props = D2D1::BitmapProperties(
        D2D1::PixelFormat(DXGI_FORMAT_B8G8R8A8_UNORM, D2D1_ALPHA_MODE_PREMULTIPLIED),
        96.0f, 96.0f);
    if (FAILED(g_rt->CreateBitmap(D2D1::SizeU((UINT32)e->w, (UINT32)e->h),
                                  e->premul, (UINT32)(e->w * 4), props, &e->d2d_bmp))) {
        e->d2d_bmp = nullptr;
    }
    return e->d2d_bmp;
}

static ID2D1PathGeometry *build_path_geometry(const int32_t *verbs, int32_t ncmds,
                                              const float *pts, int32_t fill_mode,
                                              int32_t *pts_consumed_out) {
    if (!g_d2d_factory) return nullptr;
    ID2D1PathGeometry *geom = nullptr;
    if (FAILED(g_d2d_factory->CreatePathGeometry(&geom)) || !geom) return nullptr;
    ID2D1GeometrySink *sink = nullptr;
    if (FAILED(geom->Open(&sink)) || !sink) {
        geom->Release();
        return nullptr;
    }
    sink->SetFillMode(fill_mode == AFW_FILL_EVEN_ODD
                      ? D2D1_FILL_MODE_ALTERNATE
                      : D2D1_FILL_MODE_WINDING);
    bool fig_open = false;
    int32_t pi = 0;
    for (int32_t k = 0; k < ncmds; k++) {
        int32_t v = verbs[k];
        if (v == AFW_PATH_MOVE) {
            if (fig_open) {
                sink->EndFigure(D2D1_FIGURE_END_OPEN);
                fig_open = false;
            }
            float x = pts[pi++], y = pts[pi++];
            sink->BeginFigure(D2D1::Point2F(x, y), D2D1_FIGURE_BEGIN_FILLED);
            fig_open = true;
        } else if (v == AFW_PATH_LINE) {
            float x = pts[pi++], y = pts[pi++];
            if (!fig_open) {
                sink->BeginFigure(D2D1::Point2F(x, y), D2D1_FIGURE_BEGIN_FILLED);
                fig_open = true;
            } else {
                sink->AddLine(D2D1::Point2F(x, y));
            }
        } else if (v == AFW_PATH_CLOSE) {
            if (fig_open) {
                sink->EndFigure(D2D1_FIGURE_END_CLOSED);
                fig_open = false;
            }
        }
    }
    if (fig_open) {
        sink->EndFigure(D2D1_FIGURE_END_OPEN);
    }
    sink->Close();
    sink->Release();
    if (pts_consumed_out) *pts_consumed_out = pi;
    return geom;
}

static ID2D1Layer *acquire_layer(size_t depth) {
    if (!g_rt || depth >= MAX_LAYERS) return nullptr;
    while (g_layer_count <= depth) {
        ID2D1Layer *l = nullptr;
        if (FAILED(g_rt->CreateLayer(nullptr, &l)) || !l) return nullptr;
        g_layer_pool[g_layer_count++] = l;
    }
    return g_layer_pool[depth];
}

/* Executes DisplayList under g_cs. If out_shot_pixels != nullptr and screenshot is requested in WIC mode,
 * copies tightly packed ARGB pixels for caller to pass to afw_host_notify_gpu_frame after unlocking. */
static int execute_display_list_locked(const int32_t *ops, int32_t nops,
                                       const float *floats, int32_t nfloats,
                                       const char *const *strings, int32_t nstrings,
                                       int32_t width, int32_t height,
                                       bool want_shot,
                                       uint32_t **out_shot_pixels) {
    (void)nfloats;
    (void)nstrings;
    if (out_shot_pixels) *out_shot_pixels = nullptr;
    if (!ensure_render_target(width, height)) return -1;

    enum UndoKind { UNDO_CLIP_RECT = 1, UNDO_LAYER = 2 };
    struct SaveFrame {
        D2D1_MATRIX_3X2_F matrix;
        size_t undo_mark;
    };

    SaveFrame save_stack[128];
    size_t save_sp = 0;
    uint8_t undo_stack[256];
    size_t undo_sp = 0;
    size_t active_layers = 0;

    D2D1_MATRIX_3X2_F cur_mat = D2D1::Matrix3x2F::Identity();
    g_rt->BeginDraw();
    g_rt->SetTransform(cur_mat);

    int32_t oi = 0, fi = 0;
    while (oi < nops) {
        int32_t op = ops[oi++];
        switch (op) {
        case AFW_OP_CLEAR: {
            uint32_t col = (uint32_t)ops[oi++];
            g_rt->Clear(argb_to_d2d(col));
            break;
        }
        case AFW_OP_SAVE: {
            if (save_sp < 128) {
                save_stack[save_sp].matrix = cur_mat;
                save_stack[save_sp].undo_mark = undo_sp;
                save_sp++;
            }
            break;
        }
        case AFW_OP_SAVE_LAYER: {
            int32_t alpha = ops[oi++];
            float l = floats[fi++], t = floats[fi++], r = floats[fi++], b = floats[fi++];
            if (save_sp < 128) {
                save_stack[save_sp].matrix = cur_mat;
                save_stack[save_sp].undo_mark = undo_sp;
                save_sp++;
                ID2D1Layer *layer = acquire_layer(active_layers);
                if (layer && undo_sp < 256) {
                    D2D1_RECT_F bounds = (r > l && b > t)
                        ? D2D1::RectF(l, t, r, b)
                        : D2D1::InfiniteRect();
                    float opf = (alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha)) / 255.0f;
                    g_rt->PushLayer(
                        D2D1::LayerParameters(bounds, nullptr, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE,
                                              D2D1::IdentityMatrix(), opf, nullptr, D2D1_LAYER_OPTIONS_NONE),
                        layer);
                    undo_stack[undo_sp++] = (uint8_t)UNDO_LAYER;
                    active_layers++;
                }
            }
            break;
        }
        case AFW_OP_RESTORE: {
            if (save_sp > 0) {
                SaveFrame sf = save_stack[--save_sp];
                while (undo_sp > sf.undo_mark) {
                    uint8_t uk = undo_stack[--undo_sp];
                    if (uk == UNDO_CLIP_RECT) {
                        g_rt->PopAxisAlignedClip();
                    } else if (uk == UNDO_LAYER) {
                        g_rt->PopLayer();
                        if (active_layers > 0) active_layers--;
                    }
                }
                cur_mat = sf.matrix;
                g_rt->SetTransform(cur_mat);
            }
            break;
        }
        case AFW_OP_SET_MATRIX: {
            float m00 = floats[fi++], m01 = floats[fi++], m02 = floats[fi++];
            float m10 = floats[fi++], m11 = floats[fi++], m12 = floats[fi++];
            cur_mat._11 = m00; cur_mat._12 = m10;
            cur_mat._21 = m01; cur_mat._22 = m11;
            cur_mat._31 = m02; cur_mat._32 = m12;
            g_rt->SetTransform(cur_mat);
            break;
        }
        case AFW_OP_CLIP_RECT: {
            float l = floats[fi++], t = floats[fi++], r = floats[fi++], b = floats[fi++];
            if (undo_sp < 256) {
                g_rt->PushAxisAlignedClip(D2D1::RectF(l, t, r, b), D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
                undo_stack[undo_sp++] = (uint8_t)UNDO_CLIP_RECT;
            }
            break;
        }
        case AFW_OP_CLIP_PATH: {
            int32_t fill_mode = ops[oi++];
            int32_t ncmds = ops[oi++];
            int32_t consumed = 0;
            ID2D1PathGeometry *geom = build_path_geometry(&ops[oi], ncmds, &floats[fi], fill_mode, &consumed);
            oi += ncmds;
            fi += consumed;
            if (geom) {
                ID2D1Layer *layer = acquire_layer(active_layers);
                if (layer && undo_sp < 256) {
                    g_rt->PushLayer(
                        D2D1::LayerParameters(D2D1::InfiniteRect(), geom, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE,
                                              D2D1::IdentityMatrix(), 1.0f, nullptr, D2D1_LAYER_OPTIONS_NONE),
                        layer);
                    undo_stack[undo_sp++] = (uint8_t)UNDO_LAYER;
                    active_layers++;
                }
                geom->Release();
            }
            break;
        }
        case AFW_OP_DRAW_RECT: {
            uint32_t col = (uint32_t)ops[oi++];
            int32_t style = ops[oi++];
            float l = floats[fi++], t = floats[fi++], r = floats[fi++], b = floats[fi++], sw = floats[fi++];
            if (((col >> 24) & 0xFFu) != 0) {
                D2D1_RECT_F rc = D2D1::RectF(l, t, r, b);
                g_brush->SetColor(argb_to_d2d(col));
                if (style != AFW_STYLE_STROKE) g_rt->FillRectangle(rc, g_brush);
                if (style == AFW_STYLE_STROKE || style == AFW_STYLE_FILL_AND_STROKE)
                    g_rt->DrawRectangle(rc, g_brush, sw > 0.0f ? sw : 1.0f);
            }
            break;
        }
        case AFW_OP_DRAW_RRECT: {
            uint32_t col = (uint32_t)ops[oi++];
            int32_t style = ops[oi++];
            float l = floats[fi++], t = floats[fi++], r = floats[fi++], b = floats[fi++];
            float rx = floats[fi++], ry = floats[fi++], sw = floats[fi++];
            if (((col >> 24) & 0xFFu) != 0) {
                D2D1_ROUNDED_RECT rr = D2D1::RoundedRect(D2D1::RectF(l, t, r, b), rx, ry);
                g_brush->SetColor(argb_to_d2d(col));
                if (style != AFW_STYLE_STROKE) g_rt->FillRoundedRectangle(rr, g_brush);
                if (style == AFW_STYLE_STROKE || style == AFW_STYLE_FILL_AND_STROKE)
                    g_rt->DrawRoundedRectangle(rr, g_brush, sw > 0.0f ? sw : 1.0f);
            }
            break;
        }
        case AFW_OP_DRAW_OVAL: {
            uint32_t col = (uint32_t)ops[oi++];
            int32_t style = ops[oi++];
            float l = floats[fi++], t = floats[fi++], r = floats[fi++], b = floats[fi++], sw = floats[fi++];
            if (((col >> 24) & 0xFFu) != 0) {
                D2D1_ELLIPSE el = D2D1::Ellipse(
                    D2D1::Point2F((l + r) * 0.5f, (t + b) * 0.5f),
                    fabsf(r - l) * 0.5f,
                    fabsf(b - t) * 0.5f);
                g_brush->SetColor(argb_to_d2d(col));
                if (style != AFW_STYLE_STROKE) g_rt->FillEllipse(el, g_brush);
                if (style == AFW_STYLE_STROKE || style == AFW_STYLE_FILL_AND_STROKE)
                    g_rt->DrawEllipse(el, g_brush, sw > 0.0f ? sw : 1.0f);
            }
            break;
        }
        case AFW_OP_DRAW_LINE: {
            uint32_t col = (uint32_t)ops[oi++];
            float x0 = floats[fi++], y0 = floats[fi++], x1 = floats[fi++], y1 = floats[fi++], sw = floats[fi++];
            if (((col >> 24) & 0xFFu) != 0) {
                g_brush->SetColor(argb_to_d2d(col));
                g_rt->DrawLine(D2D1::Point2F(x0, y0), D2D1::Point2F(x1, y1), g_brush, sw > 0.0f ? sw : 1.0f);
            }
            break;
        }
        case AFW_OP_DRAW_PATH: {
            uint32_t col = (uint32_t)ops[oi++];
            int32_t style = ops[oi++];
            int32_t fill_mode = ops[oi++];
            int32_t ncmds = ops[oi++];
            float sw = floats[fi++];
            int32_t consumed = 0;
            ID2D1PathGeometry *geom = build_path_geometry(&ops[oi], ncmds, &floats[fi], fill_mode, &consumed);
            oi += ncmds;
            fi += consumed;
            if (geom) {
                if (((col >> 24) & 0xFFu) != 0) {
                    g_brush->SetColor(argb_to_d2d(col));
                    if (style != AFW_STYLE_STROKE) g_rt->FillGeometry(geom, g_brush);
                    if (style == AFW_STYLE_STROKE || style == AFW_STYLE_FILL_AND_STROKE)
                        g_rt->DrawGeometry(geom, g_brush, sw > 0.0f ? sw : 1.0f);
                }
                geom->Release();
            }
            break;
        }
        case AFW_OP_DRAW_GRADIENT_RRECT: {
            int32_t gtype = ops[oi++];
            int32_t nstops = ops[oi++];
            const int32_t *scols = &ops[oi];
            float l = floats[fi++], t = floats[fi++], r = floats[fi++], b = floats[fi++];
            float rx = floats[fi++], ry = floats[fi++];
            float gx0 = floats[fi++], gy0 = floats[fi++], gx1 = floats[fi++], gy1 = floats[fi++];
            const float *spos = &floats[fi];
            oi += nstops;
            fi += nstops;

            D2D1_GRADIENT_STOP stops[AFW_GFX_MAX_GRAD_STOPS];
            for (int32_t k = 0; k < nstops; k++) {
                stops[k].position = spos[k];
                stops[k].color = argb_to_d2d((uint32_t)scols[k]);
            }
            ID2D1GradientStopCollection *stop_col = nullptr;
            if (SUCCEEDED(g_rt->CreateGradientStopCollection(
                    stops, (UINT32)nstops, D2D1_GAMMA_2_2, D2D1_EXTEND_MODE_CLAMP, &stop_col)) && stop_col) {
                ID2D1Brush *gbrush = nullptr;
                if (gtype == AFW_GRAD_RADIAL) {
                    ID2D1RadialGradientBrush *rb = nullptr;
                    D2D1_RADIAL_GRADIENT_BRUSH_PROPERTIES rp = D2D1::RadialGradientBrushProperties(
                        D2D1::Point2F(gx0, gy0), D2D1::Point2F(0.0f, 0.0f), gx1, gy1);
                    if (SUCCEEDED(g_rt->CreateRadialGradientBrush(&rp, nullptr, stop_col, &rb))) gbrush = rb;
                } else {
                    ID2D1LinearGradientBrush *lb = nullptr;
                    D2D1_LINEAR_GRADIENT_BRUSH_PROPERTIES lp = D2D1::LinearGradientBrushProperties(
                        D2D1::Point2F(gx0, gy0), D2D1::Point2F(gx1, gy1));
                    if (SUCCEEDED(g_rt->CreateLinearGradientBrush(&lp, nullptr, stop_col, &lb))) gbrush = lb;
                }
                if (gbrush) {
                    if (rx < 0.0f) {
                        D2D1_ELLIPSE el = D2D1::Ellipse(
                            D2D1::Point2F((l + r) * 0.5f, (t + b) * 0.5f),
                            fabsf(r - l) * 0.5f, fabsf(b - t) * 0.5f);
                        g_rt->FillEllipse(el, gbrush);
                    } else if (rx > 0.0f || ry > 0.0f) {
                        g_rt->FillRoundedRectangle(D2D1::RoundedRect(D2D1::RectF(l, t, r, b), rx, ry), gbrush);
                    } else {
                        g_rt->FillRectangle(D2D1::RectF(l, t, r, b), gbrush);
                    }
                    gbrush->Release();
                }
                stop_col->Release();
            }
            break;
        }
        case AFW_OP_DRAW_BITMAP: {
            int32_t tex_id = ops[oi++];
            int32_t alpha = ops[oi++];
            float sl = floats[fi++], st = floats[fi++], sr = floats[fi++], sb = floats[fi++];
            float dl = floats[fi++], dt = floats[fi++], dr = floats[fi++], db = floats[fi++];
            ID2D1Bitmap *bmp = get_or_create_d2d_bitmap(tex_id);
            if (bmp && alpha > 0 && dr > dl && db > dt && sr > sl && sb > st) {
                float opf = (alpha >= 255) ? 1.0f : (alpha / 255.0f);
                D2D1_RECT_F src_rc = D2D1::RectF(sl, st, sr, sb);
                D2D1_RECT_F dst_rc = D2D1::RectF(dl, dt, dr, db);
                g_rt->DrawBitmap(bmp, &dst_rc, opf, D2D1_BITMAP_INTERPOLATION_MODE_LINEAR, &src_rc);
            }
            break;
        }
        case AFW_OP_DRAW_TEXT: {
            int32_t tidx = ops[oi++];
            int32_t fidx = ops[oi++];
            uint32_t col = (uint32_t)ops[oi++];
            int32_t weight = ops[oi++];
            int32_t flags = ops[oi++];
            float x = floats[fi++], base_y = floats[fi++], px_size = floats[fi++];
            const char *txt = (strings && tidx >= 0) ? strings[tidx] : nullptr;
            const char *fam = (strings && fidx >= 0) ? strings[fidx] : nullptr;
            if (txt && txt[0] && ((col >> 24) & 0xFFu) != 0 && g_dw_factory) {
                WideBuf wtxt;
                IDWriteTextFormat *fmt = get_text_format(fam, px_size, weight, (flags & AFW_TEXT_ITALIC) != 0);
                if (wtxt.assign_utf8(txt) && fmt) {
                    IDWriteTextLayout *layout = nullptr;
                    if (SUCCEEDED(g_dw_factory->CreateTextLayout(
                            wtxt.ptr, (UINT32)wtxt.len, fmt, 100000.0f, 100000.0f, &layout)) && layout) {
                        if (flags & AFW_TEXT_UNDERLINE) {
                            DWRITE_TEXT_RANGE tr = { 0, (UINT32)wtxt.len };
                            layout->SetUnderline(TRUE, tr);
                        }
                        if (flags & AFW_TEXT_STRIKETHRU) {
                            DWRITE_TEXT_RANGE tr = { 0, (UINT32)wtxt.len };
                            layout->SetStrikethrough(TRUE, tr);
                        }
                        DWRITE_TEXT_METRICS tm;
                        memset(&tm, 0, sizeof(tm));
                        DWRITE_LINE_METRICS lm;
                        memset(&lm, 0, sizeof(lm));
                        UINT32 actual_lines = 0;
                        float draw_x = x;
                        float draw_y = base_y - px_size * 0.85f;
                        if (SUCCEEDED(layout->GetMetrics(&tm))) {
                            int32_t align = flags & AFW_TEXT_ALIGN_MASK;
                            if (align == AFW_TEXT_ALIGN_CENTER) {
                                draw_x -= tm.widthIncludingTrailingWhitespace * 0.5f;
                            } else if (align == AFW_TEXT_ALIGN_RIGHT) {
                                draw_x -= tm.widthIncludingTrailingWhitespace;
                            }
                        }
                        if (SUCCEEDED(layout->GetLineMetrics(&lm, 1, &actual_lines)) && actual_lines >= 1) {
                            draw_y = base_y - lm.baseline;
                        }
                        g_brush->SetColor(argb_to_d2d(col));
                        g_rt->DrawTextLayout(D2D1::Point2F(draw_x, draw_y), layout, g_brush,
                                             D2D1_DRAW_TEXT_OPTIONS_ENABLE_COLOR_FONT);
                        layout->Release();
                    }
                }
            }
            break;
        }
        default:
            break;
        }
    }

    /* Unwind any unbalanced clips/layers gracefully before EndDraw */
    while (undo_sp > 0) {
        uint8_t uk = undo_stack[--undo_sp];
        if (uk == UNDO_CLIP_RECT) g_rt->PopAxisAlignedClip();
        else if (uk == UNDO_LAYER) g_rt->PopLayer();
    }

    HRESULT hr = g_rt->EndDraw();
    if (hr == D2DERR_RECREATE_TARGET) {
        release_device_resources();
        return 0;
    }
    if (FAILED(hr)) return -1;

    if (want_shot && out_shot_pixels && g_wic_bmp && g_w > 0 && g_h > 0) {
        WICRect rect = { 0, 0, g_w, g_h };
        IWICBitmapLock *lock = nullptr;
        if (SUCCEEDED(g_wic_bmp->Lock(&rect, WICBitmapLockRead, &lock)) && lock) {
            UINT cb_buf = 0, stride = 0;
            BYTE *ptr = nullptr;
            if (SUCCEEDED(lock->GetStride(&stride)) &&
                SUCCEEDED(lock->GetDataPointer(&cb_buf, &ptr)) && ptr) {
                uint32_t *copy = (uint32_t *)malloc((size_t)g_w * (size_t)g_h * sizeof(uint32_t));
                if (copy) {
                    for (int32_t y = 0; y < g_h; y++) {
                        memcpy(copy + (size_t)y * (size_t)g_w, ptr + (size_t)y * stride, (size_t)g_w * 4);
                    }
                    *out_shot_pixels = copy;
                }
            }
            lock->Release();
        }
    }
    return 0;
}

/* ---- Backend vtable methods ---- */

static int d2d_init(int32_t width, int32_t height, void *native_hwnd, int headless) {
    lock_gfx();
    HRESULT co_hr = CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    (void)co_hr;

    if (!g_d2d_dll) g_d2d_dll = LoadLibraryW(L"d2d1.dll");
    if (!g_dw_dll)  g_dw_dll  = LoadLibraryW(L"dwrite.dll");
    if (!g_d2d_dll || !g_dw_dll) { unlock_gfx(); return -1; }

    PFN_D2D1CreateFactory pD2D = reinterpret_cast<PFN_D2D1CreateFactory>(
        GetProcAddress(g_d2d_dll, "D2D1CreateFactory"));
    PFN_DWriteCreateFactory pDW = reinterpret_cast<PFN_DWriteCreateFactory>(
        GetProcAddress(g_dw_dll, "DWriteCreateFactory"));
    if (!pD2D || !pDW) { unlock_gfx(); return -1; }

    if (!g_d2d_factory) {
        if (FAILED(pD2D(D2D1_FACTORY_TYPE_MULTI_THREADED, __uuidof(ID2D1Factory),
                        nullptr, reinterpret_cast<void **>(&g_d2d_factory))) || !g_d2d_factory) {
            unlock_gfx();
            return -1;
        }
    }
    if (!g_wic_factory) {
        CoCreateInstance(CLSID_WICImagingFactory, nullptr, CLSCTX_INPROC_SERVER,
                         __uuidof(IWICImagingFactory), reinterpret_cast<void **>(&g_wic_factory));
    }
    if (!g_dw_factory) {
        IUnknown *unk = nullptr;
        if (SUCCEEDED(pDW(DWRITE_FACTORY_TYPE_SHARED, __uuidof(IDWriteFactory5), &unk)) && unk) {
            g_dw_factory5 = static_cast<IDWriteFactory5 *>(unk);
            g_dw_factory = g_dw_factory5;
            if (SUCCEEDED(g_dw_factory5->CreateInMemoryFontFileLoader(&g_mem_loader)) && g_mem_loader) {
                if (SUCCEEDED(g_dw_factory->RegisterFontFileLoader(g_mem_loader))) {
                    g_mem_loader_registered = true;
                }
            }
        } else if (SUCCEEDED(pDW(DWRITE_FACTORY_TYPE_SHARED, __uuidof(IDWriteFactory), &unk)) && unk) {
            g_dw_factory = static_cast<IDWriteFactory *>(unk);
        } else {
            unlock_gfx();
            return -1;
        }
    }

    g_hwnd = reinterpret_cast<HWND>(native_hwnd);
    g_headless = headless ? 1 : 0;
    g_fonts_dirty = true;

    bool ok = ensure_render_target(width, height);
    unlock_gfx();
    return ok ? 0 : -1;
}

static int d2d_resize(int32_t width, int32_t height) {
    lock_gfx();
    bool ok = ensure_render_target(width, height);
    unlock_gfx();
    return ok ? 0 : -1;
}

static void d2d_shutdown() {
    lock_gfx();
    clear_fmt_cache();
    release_device_resources();
    for (size_t i = 0; i < MAX_TEXTURES; i++) {
        if (g_textures[i].used) {
            safe_release(g_textures[i].d2d_bmp);
            free(g_textures[i].premul);
            g_textures[i].premul = nullptr;
            g_textures[i].used = 0;
        }
    }
    safe_release(g_font_collection);
    while (g_mem_fonts_head) {
        MemFontNode *n = g_mem_fonts_head;
        g_mem_fonts_head = n->next;
        safe_release(n->font_file);
        free(n->bytes);
        free(n);
    }
    clear_disk_fonts();
    clear_last_frame();
    if (g_mem_loader_registered && g_dw_factory && g_mem_loader) {
        g_dw_factory->UnregisterFontFileLoader(g_mem_loader);
        g_mem_loader_registered = false;
    }
    safe_release(g_mem_loader);
    if (g_dw_factory5) {
        g_dw_factory5->Release();
        g_dw_factory5 = nullptr;
        g_dw_factory = nullptr;
    } else {
        safe_release(g_dw_factory);
    }
    safe_release(g_wic_factory);
    safe_release(g_d2d_factory);
    g_hwnd = nullptr;
    g_w = g_h = 0;
    unlock_gfx();
}

static int d2d_set_font_dir(const char *dir_utf8) {
    lock_gfx();
    clear_disk_fonts();
    if (!dir_utf8 || !dir_utf8[0]) {
        g_fonts_dirty = true;
        unlock_gfx();
        return 0;
    }
    WideBuf wdir;
    if (!wdir.assign_utf8(dir_utf8)) {
        g_fonts_dirty = true;
        unlock_gfx();
        return 0;
    }
    for (size_t i = 0; i < wdir.len; i++) {
        if (wdir.ptr[i] == L'/') wdir.ptr[i] = L'\\';
    }
    wchar_t abs_dir[1024];
    DWORD abs_len = GetFullPathNameW(wdir.ptr, (DWORD)(sizeof(abs_dir) / sizeof(abs_dir[0])), abs_dir, nullptr);
    const wchar_t *base_ptr = (abs_len > 0 && abs_len < 1020) ? abs_dir : wdir.ptr;
    size_t base_len = (abs_len > 0 && abs_len < 1020) ? (size_t)abs_len : wdir.len;
    while (base_len > 0 && (base_ptr[base_len - 1] == L'\\' || base_ptr[base_len - 1] == L'/')) {
        base_len--;
    }
    size_t pat_cap = base_len + 4;
    wchar_t *pat = (wchar_t *)malloc(pat_cap * sizeof(wchar_t));
    if (pat) {
        memcpy(pat, base_ptr, base_len * sizeof(wchar_t));
        pat[base_len] = L'\\';
        pat[base_len + 1] = L'*';
        pat[base_len + 2] = L'\0';
        WIN32_FIND_DATAW fd;
        memset(&fd, 0, sizeof(fd));
        HANDLE h = FindFirstFileW(pat, &fd);
        if (h != INVALID_HANDLE_VALUE) {
            do {
                if (fd.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) continue;
                size_t nlen = wcslen(fd.cFileName);
                if (nlen >= 4) {
                    const wchar_t *e = fd.cFileName + (nlen - 4);
                    wchar_t ext[5];
                    for (int k = 0; k < 4; k++) {
                        wchar_t ch = e[k];
                        if (ch >= L'A' && ch <= L'Z') ch = (wchar_t)(ch - L'A' + L'a');
                        ext[k] = ch;
                    }
                    ext[4] = L'\0';
                    if (wcscmp(ext, L".ttf") == 0 || wcscmp(ext, L".otf") == 0) {
                        size_t flen = base_len + 1 + nlen + 1;
                        wchar_t *full = (wchar_t *)malloc(flen * sizeof(wchar_t));
                        if (full) {
                            memcpy(full, base_ptr, base_len * sizeof(wchar_t));
                            full[base_len] = L'\\';
                            memcpy(full + base_len + 1, fd.cFileName, (nlen + 1) * sizeof(wchar_t));
                            push_disk_font(full);
                            free(full);
                        }
                    }
                }
            } while (FindNextFileW(h, &fd));
            FindClose(h);
        }
        free(pat);
    }
    g_fonts_dirty = true;
    unlock_gfx();
    return 0;
}

static bool is_valid_sfnt_magic(const uint8_t *b, int32_t len) {
    if (!b || len < 12) return false;
    uint32_t tag = ((uint32_t)b[0] << 24) | ((uint32_t)b[1] << 16) |
                   ((uint32_t)b[2] << 8)  | ((uint32_t)b[3]);
    return tag == 0x00010000u || /* TrueType */
           tag == 0x4F54544Fu || /* 'OTTO' OpenType CFF */
           tag == 0x74727565u || /* 'true' Apple TrueType */
           tag == 0x74797031u || /* 'typ1' */
           tag == 0x74746366u;   /* 'ttcf' TrueType Collection */
}

static int d2d_register_font(const char *alias_utf8, const uint8_t *ttf_bytes, int32_t len) {
    if (!alias_utf8 || !alias_utf8[0] || !is_valid_sfnt_magic(ttf_bytes, len)) return -1;
    lock_gfx();
    if (!g_dw_factory5 || !g_mem_loader || !g_mem_loader_registered) {
        unlock_gfx();
        return 0;
    }

    char al[256];
    to_lower_ascii_buf(alias_utf8, al, sizeof(al));
    for (MemFontNode *mf = g_mem_fonts_head; mf; mf = mf->next) {
        if (strcmp(mf->alias_lower, al) == 0) {
            unlock_gfx();
            return 0;
        }
    }

    MemFontNode *node = (MemFontNode *)calloc(1, sizeof(MemFontNode));
    if (!node) { unlock_gfx(); return -1; }
    memcpy(node->alias_lower, al, sizeof(node->alias_lower));
    to_lower_ascii_buf(find_basename(al), node->base_lower, sizeof(node->base_lower));
    memcpy(node->stem_lower, node->base_lower, sizeof(node->stem_lower));
    {
        char *dot = strrchr(node->stem_lower, '.');
        if (dot && dot > node->stem_lower) *dot = '\0';
    }
    node->len = (uint32_t)len;
    node->bytes = (uint8_t *)malloc((size_t)len);
    if (!node->bytes) {
        free(node);
        unlock_gfx();
        return -1;
    }
    memcpy(node->bytes, ttf_bytes, (size_t)len);

    HRESULT hr = g_mem_loader->CreateInMemoryFontFileReference(
        g_dw_factory, node->bytes, node->len, nullptr, &node->font_file);
    if (FAILED(hr) || !node->font_file) {
        free(node->bytes);
        free(node);
        unlock_gfx();
        return -1;
    }

    BOOL supported = FALSE;
    DWRITE_FONT_FILE_TYPE ftype = DWRITE_FONT_FILE_TYPE_UNKNOWN;
    DWRITE_FONT_FACE_TYPE facetype = DWRITE_FONT_FACE_TYPE_UNKNOWN;
    UINT32 nfaces = 0;
    if (FAILED(node->font_file->Analyze(&supported, &ftype, &facetype, &nfaces)) ||
        !supported || nfaces == 0) {
        safe_release(node->font_file);
        free(node->bytes);
        free(node);
        unlock_gfx();
        return -1;
    }

    extract_family_name_from_file(node->font_file, node->family, sizeof(node->family) / sizeof(wchar_t));
    node->next = g_mem_fonts_head;
    g_mem_fonts_head = node;
    g_fonts_dirty = true;
    unlock_gfx();
    return 0;
}

static int d2d_upload_texture(int32_t tex_id, int32_t generation, int32_t w, int32_t h,
                              const uint32_t *argb_pixels) {
    lock_gfx();
    TexEntry *e = find_texture_slot(tex_id);
    if (e && e->gen == generation && e->w == w && e->h == h && e->premul) {
        e->last_use = ++g_tex_tick;
        unlock_gfx();
        return 0;
    }
    if (!e) {
        int free_idx = -1;
        int victim_idx = 0;
        uint64_t oldest = UINT64_MAX;
        for (size_t i = 0; i < MAX_TEXTURES; i++) {
            if (!g_textures[i].used) {
                free_idx = (int)i;
                break;
            }
            if (g_textures[i].last_use < oldest) {
                oldest = g_textures[i].last_use;
                victim_idx = (int)i;
            }
        }
        int slot = (free_idx >= 0) ? free_idx : victim_idx;
        e = &g_textures[slot];
        if (e->used) {
            safe_release(e->d2d_bmp);
            free(e->premul);
            e->premul = nullptr;
        }
        e->used = 1;
        e->id = tex_id;
    } else {
        safe_release(e->d2d_bmp);
    }

    size_t n = (size_t)w * (size_t)h;
    uint32_t *buf = (uint32_t *)malloc(n * sizeof(uint32_t));
    if (!buf) {
        unlock_gfx();
        return -1;
    }
    for (size_t i = 0; i < n; i++) buf[i] = premul_argb(argb_pixels[i]);
    free(e->premul);
    e->premul = buf;
    e->gen = generation;
    e->w = w;
    e->h = h;
    e->last_use = ++g_tex_tick;
    unlock_gfx();
    return 0;
}

static void d2d_destroy_texture(int32_t tex_id) {
    lock_gfx();
    TexEntry *e = find_texture_slot(tex_id);
    if (e) {
        safe_release(e->d2d_bmp);
        free(e->premul);
        e->premul = nullptr;
        e->used = 0;
    }
    unlock_gfx();
}

static float d2d_measure_text(const char *utf8, const char *family_utf8, float px_size,
                              int32_t weight, int32_t italic, float out_metrics4[4]) {
    if (!utf8 || !utf8[0] || px_size <= 0.0f) return 0.0f;
    lock_gfx();
    if (!g_dw_factory) { unlock_gfx(); return 0.0f; }
    WideBuf wtxt;
    if (!wtxt.assign_utf8(utf8)) { unlock_gfx(); return 0.0f; }
    IDWriteTextFormat *fmt = get_text_format(family_utf8, px_size, weight, italic);
    if (!fmt) { unlock_gfx(); return -1.0f; }
    IDWriteTextLayout *layout = nullptr;
    if (FAILED(g_dw_factory->CreateTextLayout(
            wtxt.ptr, (UINT32)wtxt.len, fmt, 100000.0f, 100000.0f, &layout)) || !layout) {
        unlock_gfx();
        return -1.0f;
    }
    DWRITE_TEXT_METRICS tm;
    memset(&tm, 0, sizeof(tm));
    float width = 0.0f;
    if (SUCCEEDED(layout->GetMetrics(&tm))) {
        width = tm.widthIncludingTrailingWhitespace;
    }
    if (out_metrics4) {
        DWRITE_LINE_METRICS lm;
        memset(&lm, 0, sizeof(lm));
        UINT32 actual = 0;
        if (SUCCEEDED(layout->GetLineMetrics(&lm, 1, &actual)) && actual >= 1 && lm.height > 0.0f) {
            float asc = -lm.baseline;
            float desc = lm.height - lm.baseline;
            out_metrics4[0] = asc * 1.12f;
            out_metrics4[1] = asc;
            out_metrics4[2] = desc;
            out_metrics4[3] = desc * 1.15f;
        } else {
            out_metrics4[0] = -px_size * 1.0f;
            out_metrics4[1] = -px_size * 0.85f;
            out_metrics4[2] =  px_size * 0.20f;
            out_metrics4[3] =  px_size * 0.25f;
        }
    }
    layout->Release();
    unlock_gfx();
    return width;
}

static int d2d_submit_frame(const int32_t *ops, int32_t nops,
                            const float *floats, int32_t nfloats,
                            const char *const *strings, int32_t nstrings,
                            int32_t width, int32_t height) {
    const char *shot = afw_host_get_screenshot_path();
    bool want_shot = (shot && shot[0] != '\0');
    uint32_t *shot_pixels = nullptr;

    lock_gfx();
    /* Cache last frame for flicker-free WM_PAINT repaints in interactive HWND mode */
    if (!g_headless && g_hwnd) {
        clear_last_frame();
        if (nops > 0) {
            g_last_ops = (int32_t *)malloc((size_t)nops * sizeof(int32_t));
            if (g_last_ops) {
                memcpy(g_last_ops, ops, (size_t)nops * sizeof(int32_t));
                g_last_nops = nops;
            }
        }
        if (nfloats > 0) {
            g_last_floats = (float *)malloc((size_t)nfloats * sizeof(float));
            if (g_last_floats) {
                memcpy(g_last_floats, floats, (size_t)nfloats * sizeof(float));
                g_last_nfloats = nfloats;
            }
        }
        if (nstrings > 0) {
            g_last_strings = (char **)calloc((size_t)nstrings, sizeof(char *));
            if (g_last_strings) {
                for (int32_t i = 0; i < nstrings; i++) {
                    g_last_strings[i] = dup_cstr(strings && strings[i] ? strings[i] : "");
                }
                g_last_nstrings = nstrings;
            }
        }
        g_last_w = width;
        g_last_h = height;
    }

    int rc = execute_display_list_locked(ops, nops, floats, nfloats, strings, nstrings,
                                         width, height, want_shot, &shot_pixels);
    int32_t cur_w = g_w, cur_h = g_h;
    unlock_gfx();

    if (rc == 0) {
        afw_host_notify_gpu_frame(cur_w, cur_h, shot_pixels);
    }
    free(shot_pixels);
    return rc;
}

static int d2d_read_pixels(uint32_t *out_argb, int32_t width, int32_t height) {
    if (!out_argb) return -1;
    lock_gfx();
    if (!g_wic_bmp || width != g_w || height != g_h) {
        unlock_gfx();
        return -1;
    }
    WICRect rect = { 0, 0, g_w, g_h };
    IWICBitmapLock *lock = nullptr;
    if (FAILED(g_wic_bmp->Lock(&rect, WICBitmapLockRead, &lock)) || !lock) {
        unlock_gfx();
        return -1;
    }
    UINT cb_buf = 0, stride = 0;
    BYTE *ptr = nullptr;
    int rc = -1;
    if (SUCCEEDED(lock->GetStride(&stride)) && SUCCEEDED(lock->GetDataPointer(&cb_buf, &ptr)) && ptr) {
        for (int32_t y = 0; y < g_h; y++) {
            memcpy(out_argb + (size_t)y * (size_t)g_w, ptr + (size_t)y * stride, (size_t)g_w * 4);
        }
        rc = 0;
    }
    lock->Release();
    unlock_gfx();
    return rc;
}

static void d2d_on_paint() {
    lock_gfx();
    if (!g_headless && g_hwnd && g_last_ops && g_last_nops > 0 && g_last_w > 0 && g_last_h > 0) {
        execute_display_list_locked(g_last_ops, g_last_nops,
                                    g_last_floats, g_last_nfloats,
                                    (const char *const *)g_last_strings, g_last_nstrings,
                                    g_last_w, g_last_h, false, nullptr);
    }
    unlock_gfx();
}

static const afw_gfx_backend_t g_d2d_backend = {
    "d2d",
    d2d_init,
    d2d_resize,
    d2d_shutdown,
    d2d_set_font_dir,
    d2d_register_font,
    d2d_upload_texture,
    d2d_destroy_texture,
    d2d_measure_text,
    d2d_submit_frame,
    d2d_read_pixels,
    d2d_on_paint
};

} /* anonymous namespace */

extern "C" const afw_gfx_backend_t *afw_gfx_d2d_backend(void) {
    return &g_d2d_backend;
}

#endif /* _WIN32 */
