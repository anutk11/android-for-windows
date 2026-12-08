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

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <memory>
#include <string>
#include <unordered_map>
#include <vector>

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

static std::wstring utf8_to_wide(const char *s) {
    if (!s || !s[0]) return std::wstring();
    int need = MultiByteToWideChar(CP_UTF8, 0, s, -1, nullptr, 0);
    if (need <= 1) return std::wstring();
    std::wstring out((size_t)(need - 1), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, s, -1, &out[0], need);
    return out;
}

static std::string to_lower_ascii(const char *s) {
    std::string r;
    if (!s) return r;
    while (*s) {
        char c = *s++;
        if (c >= 'A' && c <= 'Z') c = (char)(c - 'A' + 'a');
        r.push_back(c);
    }
    return r;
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
static ID2D1RenderTarget *g_rt = nullptr; /* points to g_hwnd_rt or wic RT */
static ID2D1SolidColorBrush *g_brush = nullptr;
static std::vector<ID2D1Layer *> g_layer_pool;

/* ---- Texture cache (keyed by Android Bitmap mId + mGeneration) ---- */
struct TexEntry {
    int32_t id = 0;
    int32_t gen = 0;
    int32_t w = 0;
    int32_t h = 0;
    uint64_t last_use = 0;
    std::vector<uint32_t> premul;
    ID2D1Bitmap *d2d_bmp = nullptr;
};
static std::unordered_map<int32_t, TexEntry> g_textures;
static uint64_t g_tex_tick = 0;
static const size_t MAX_TEXTURES = 256;

/* ---- Font collection (Android 14 disk fonts + APK in-memory fonts + Windows fallback) ---- */
struct MemFontBlob {
    std::string alias_lower;
    std::unique_ptr<uint8_t[]> bytes;
    uint32_t len = 0;
    IDWriteFontFile *font_file = nullptr;
};

static std::string g_font_dir;
static std::vector<std::wstring> g_disk_font_paths;
static std::deque<MemFontBlob> g_mem_fonts;
static std::unordered_map<std::string, std::wstring> g_alias_to_family;
static IDWriteFontCollection1 *g_font_collection = nullptr;
static bool g_fonts_dirty = true;
static bool g_has_roboto = false;
static bool g_has_roboto_condensed = false;
static bool g_has_noto_serif = false;
static bool g_has_droid_mono = false;

/* ---- TextFormat LRU cache ---- */
struct TextFmtKey {
    std::wstring family;
    int32_t weight;
    int32_t italic;
    int32_t size10; /* round(px_size * 10) */
    bool operator==(const TextFmtKey &o) const {
        return weight == o.weight && italic == o.italic && size10 == o.size10 && family == o.family;
    }
};
struct TextFmtEntry {
    TextFmtKey key;
    IDWriteTextFormat *fmt = nullptr;
    uint64_t tick = 0;
};
static std::vector<TextFmtEntry> g_fmt_cache;
static uint64_t g_fmt_tick = 0;
static const size_t MAX_FMT_CACHE = 64;

/* ---- Cached last frame DisplayList for WM_PAINT repaint ---- */
static std::vector<int32_t> g_last_ops;
static std::vector<float>   g_last_floats;
static std::vector<std::string> g_last_strings;
static int32_t g_last_w = 0, g_last_h = 0;

static void clear_fmt_cache() {
    for (auto &e : g_fmt_cache) safe_release(e.fmt);
    g_fmt_cache.clear();
}

static void release_device_resources() {
    safe_release(g_brush);
    for (auto *l : g_layer_pool) {
        if (l) l->Release();
    }
    g_layer_pool.clear();
    for (auto &kv : g_textures) {
        safe_release(kv.second.d2d_bmp);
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

static std::wstring extract_family_name_from_file(IDWriteFontFile *ff) {
    if (!g_dw_factory5 || !ff) return std::wstring();
    IDWriteFontSetBuilder1 *b = nullptr;
    if (FAILED(g_dw_factory5->CreateFontSetBuilder(&b)) || !b) return std::wstring();
    std::wstring res;
    if (SUCCEEDED(b->AddFontFile(ff))) {
        IDWriteFontSet *fs = nullptr;
        if (SUCCEEDED(b->CreateFontSet(&fs)) && fs) {
            if (fs->GetFontCount() > 0) {
                BOOL exists = FALSE;
                IDWriteLocalizedStrings *strs = nullptr;
                if (SUCCEEDED(fs->GetPropertyValues(0, DWRITE_FONT_PROPERTY_ID_FAMILY_NAME, &exists, &strs))
                    && exists && strs && strs->GetCount() > 0) {
                    UINT32 idx = 0;
                    BOOL found = FALSE;
                    if (FAILED(strs->FindLocaleName(L"en-us", &idx, &found)) || !found) idx = 0;
                    UINT32 len = 0;
                    if (SUCCEEDED(strs->GetStringLength(idx, &len)) && len > 0 && len < 256) {
                        res.resize(len);
                        if (FAILED(strs->GetString(idx, &res[0], len + 1))) res.clear();
                    }
                }
                safe_release(strs);
            }
            safe_release(fs);
        }
    }
    safe_release(b);
    return res;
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
    for (auto &mf : g_mem_fonts) {
        if (mf.font_file) builder->AddFontFile(mf.font_file);
    }

    /* 2. Extracted Android 14 system fonts (art/fonts/*.ttf) */
    for (const auto &wpath : g_disk_font_paths) {
        IDWriteFontFile *ff = nullptr;
        if (SUCCEEDED(g_dw_factory->CreateFontFileReference(wpath.c_str(), nullptr, &ff)) && ff) {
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
    }
}

static std::wstring resolve_family_name(const char *family_utf8, int32_t *weight_io) {
    rebuild_font_collection_if_dirty();
    std::string fl = to_lower_ascii(family_utf8);

    if (!fl.empty()) {
        auto it = g_alias_to_family.find(fl);
        if (it != g_alias_to_family.end()) return it->second;
        /* Also check basename if a path like "fonts/MyFont.ttf" or "res/font/my_font.ttf" was passed */
        size_t slash = fl.find_last_of("/\\");
        if (slash != std::string::npos) {
            std::string base = fl.substr(slash + 1);
            auto it2 = g_alias_to_family.find(base);
            if (it2 != g_alias_to_family.end()) return it2->second;
        }
    }

    if (fl.empty() || fl == "sans-serif" || fl == "roboto" ||
        fl == "sans-serif-thin" || fl == "sans-serif-light" ||
        fl == "sans-serif-medium" || fl == "sans-serif-black") {
        if (weight_io && *weight_io == 400) {
            if (fl == "sans-serif-thin") *weight_io = 100;
            else if (fl == "sans-serif-light") *weight_io = 300;
            else if (fl == "sans-serif-medium") *weight_io = 500;
            else if (fl == "sans-serif-black") *weight_io = 900;
        }
        return g_has_roboto ? L"Roboto" : L"Segoe UI";
    }
    if (fl.rfind("sans-serif-condensed", 0) == 0) {
        if (g_has_roboto_condensed) return L"Roboto Condensed";
        return g_has_roboto ? L"Roboto" : L"Segoe UI";
    }
    if (fl == "serif" || fl == "noto-serif") {
        return g_has_noto_serif ? L"Noto Serif" : L"Georgia";
    }
    if (fl == "monospace" || fl == "droid-sans-mono") {
        return g_has_droid_mono ? L"Droid Sans Mono" : L"Consolas";
    }

    std::wstring w = utf8_to_wide(family_utf8);
    if (!w.empty() && g_font_collection && font_collection_has_family(g_font_collection, w.c_str())) {
        return w;
    }
    return g_has_roboto ? L"Roboto" : L"Segoe UI";
}

static IDWriteTextFormat *get_text_format(const char *family_utf8, float px_size,
                                          int32_t weight, int32_t italic) {
    if (!g_dw_factory) return nullptr;
    if (px_size < 1.0f) px_size = 1.0f;
    if (weight < 100) weight = 100;
    if (weight > 950) weight = 950;
    int32_t w_adj = weight;
    std::wstring fam = resolve_family_name(family_utf8, &w_adj);
    int32_t size10 = (int32_t)(px_size * 10.0f + 0.5f);
    TextFmtKey key{ fam, w_adj, italic ? 1 : 0, size10 };

    for (auto &e : g_fmt_cache) {
        if (e.key == key && e.fmt) {
            e.tick = ++g_fmt_tick;
            return e.fmt;
        }
    }

    IDWriteTextFormat *fmt = nullptr;
    HRESULT hr = g_dw_factory->CreateTextFormat(
        fam.c_str(),
        g_font_collection, /* nullptr falls back to system collection */
        (DWRITE_FONT_WEIGHT)w_adj,
        italic ? DWRITE_FONT_STYLE_ITALIC : DWRITE_FONT_STYLE_NORMAL,
        DWRITE_FONT_STRETCH_NORMAL,
        px_size,
        L"en-us",
        &fmt);
    if (FAILED(hr) || !fmt) {
        hr = g_dw_factory->CreateTextFormat(
            L"Segoe UI", nullptr,
            (DWRITE_FONT_WEIGHT)w_adj,
            italic ? DWRITE_FONT_STYLE_ITALIC : DWRITE_FONT_STYLE_NORMAL,
            DWRITE_FONT_STRETCH_NORMAL,
            px_size,
            L"en-us",
            &fmt);
        if (FAILED(hr) || !fmt) return nullptr;
    }
    fmt->SetWordWrapping(DWRITE_WORD_WRAPPING_NO_WRAP);

    if (g_fmt_cache.size() >= MAX_FMT_CACHE) {
        size_t victim = 0;
        for (size_t i = 1; i < g_fmt_cache.size(); i++) {
            if (g_fmt_cache[i].tick < g_fmt_cache[victim].tick) victim = i;
        }
        safe_release(g_fmt_cache[victim].fmt);
        g_fmt_cache[victim] = TextFmtEntry{ key, fmt, ++g_fmt_tick };
    } else {
        g_fmt_cache.push_back(TextFmtEntry{ key, fmt, ++g_fmt_tick });
    }
    return fmt;
}

static ID2D1Bitmap *get_or_create_d2d_bitmap(int32_t tex_id) {
    auto it = g_textures.find(tex_id);
    if (it == g_textures.end()) return nullptr;
    TexEntry &e = it->second;
    e.last_use = ++g_tex_tick;
    if (e.d2d_bmp) return e.d2d_bmp;
    if (!g_rt || e.premul.empty() || e.w <= 0 || e.h <= 0) return nullptr;
    D2D1_BITMAP_PROPERTIES props = D2D1::BitmapProperties(
        D2D1::PixelFormat(DXGI_FORMAT_B8G8R8A8_UNORM, D2D1_ALPHA_MODE_PREMULTIPLIED),
        96.0f, 96.0f);
    if (FAILED(g_rt->CreateBitmap(D2D1::SizeU((UINT32)e.w, (UINT32)e.h),
                                  e.premul.data(), (UINT32)(e.w * 4), props, &e.d2d_bmp))) {
        e.d2d_bmp = nullptr;
    }
    return e.d2d_bmp;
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
    if (!g_rt) return nullptr;
    while (g_layer_pool.size() <= depth) {
        ID2D1Layer *l = nullptr;
        if (FAILED(g_rt->CreateLayer(nullptr, &l)) || !l) return nullptr;
        g_layer_pool.push_back(l);
    }
    return g_layer_pool[depth];
}

static int execute_display_list(const int32_t *ops, int32_t nops,
                                const float *floats, int32_t nfloats,
                                const char *const *strings, int32_t nstrings,
                                int32_t width, int32_t height,
                                bool notify_host) {
    (void)nfloats;
    (void)nstrings;
    if (!ensure_render_target(width, height)) return -1;

    enum UndoKind { UNDO_CLIP_RECT = 1, UNDO_LAYER = 2 };
    struct SaveFrame {
        D2D1_MATRIX_3X2_F matrix;
        size_t undo_mark;
    };

    std::vector<SaveFrame> save_stack;
    std::vector<UndoKind>  undo_stack;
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
            if (save_stack.size() < 128) {
                save_stack.push_back(SaveFrame{ cur_mat, undo_stack.size() });
            }
            break;
        }
        case AFW_OP_SAVE_LAYER: {
            int32_t alpha = ops[oi++];
            float l = floats[fi++], t = floats[fi++], r = floats[fi++], b = floats[fi++];
            if (save_stack.size() < 128) {
                save_stack.push_back(SaveFrame{ cur_mat, undo_stack.size() });
                ID2D1Layer *layer = acquire_layer(active_layers);
                if (layer) {
                    D2D1_RECT_F bounds = (r > l && b > t)
                        ? D2D1::RectF(l, t, r, b)
                        : D2D1::InfiniteRect();
                    float opf = (alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha)) / 255.0f;
                    g_rt->PushLayer(
                        D2D1::LayerParameters(bounds, nullptr, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE,
                                              D2D1::IdentityMatrix(), opf, nullptr, D2D1_LAYER_OPTIONS_NONE),
                        layer);
                    undo_stack.push_back(UNDO_LAYER);
                    active_layers++;
                }
            }
            break;
        }
        case AFW_OP_RESTORE: {
            if (!save_stack.empty()) {
                SaveFrame sf = save_stack.back();
                save_stack.pop_back();
                while (undo_stack.size() > sf.undo_mark) {
                    UndoKind uk = undo_stack.back();
                    undo_stack.pop_back();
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
            g_rt->PushAxisAlignedClip(D2D1::RectF(l, t, r, b), D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
            undo_stack.push_back(UNDO_CLIP_RECT);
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
                if (layer) {
                    g_rt->PushLayer(
                        D2D1::LayerParameters(D2D1::InfiniteRect(), geom, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE,
                                              D2D1::IdentityMatrix(), 1.0f, nullptr, D2D1_LAYER_OPTIONS_NONE),
                        layer);
                    undo_stack.push_back(UNDO_LAYER);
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
                    std::fabs(r - l) * 0.5f,
                    std::fabs(b - t) * 0.5f);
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
                            std::fabs(r - l) * 0.5f, std::fabs(b - t) * 0.5f);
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
                std::wstring wtxt = utf8_to_wide(txt);
                IDWriteTextFormat *fmt = get_text_format(fam, px_size, weight, (flags & AFW_TEXT_ITALIC) != 0);
                if (!wtxt.empty() && fmt) {
                    IDWriteTextLayout *layout = nullptr;
                    if (SUCCEEDED(g_dw_factory->CreateTextLayout(
                            wtxt.c_str(), (UINT32)wtxt.size(), fmt, 100000.0f, 100000.0f, &layout)) && layout) {
                        if (flags & AFW_TEXT_UNDERLINE) {
                            DWRITE_TEXT_RANGE tr{ 0, (UINT32)wtxt.size() };
                            layout->SetUnderline(TRUE, tr);
                        }
                        if (flags & AFW_TEXT_STRIKETHRU) {
                            DWRITE_TEXT_RANGE tr{ 0, (UINT32)wtxt.size() };
                            layout->SetStrikethrough(TRUE, tr);
                        }
                        DWRITE_TEXT_METRICS tm{};
                        DWRITE_LINE_METRICS lm{};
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
    while (!undo_stack.empty()) {
        UndoKind uk = undo_stack.back();
        undo_stack.pop_back();
        if (uk == UNDO_CLIP_RECT) g_rt->PopAxisAlignedClip();
        else if (uk == UNDO_LAYER) g_rt->PopLayer();
    }

    HRESULT hr = g_rt->EndDraw();
    if (hr == D2DERR_RECREATE_TARGET) {
        release_device_resources();
        return 0;
    }
    if (FAILED(hr)) return -1;

    if (notify_host) {
        const char *shot = afw_host_get_screenshot_path();
        if (shot && shot[0] && g_wic_bmp) {
            WICRect rect = { 0, 0, g_w, g_h };
            IWICBitmapLock *lock = nullptr;
            if (SUCCEEDED(g_wic_bmp->Lock(&rect, WICBitmapLockRead, &lock)) && lock) {
                UINT cb_buf = 0, stride = 0;
                BYTE *ptr = nullptr;
                if (SUCCEEDED(lock->GetStride(&stride)) &&
                    SUCCEEDED(lock->GetDataPointer(&cb_buf, &ptr)) && ptr) {
                    if (stride == (UINT)(g_w * 4)) {
                        afw_host_notify_gpu_frame(g_w, g_h, reinterpret_cast<const uint32_t *>(ptr));
                    } else {
                        std::vector<uint32_t> tmp((size_t)g_w * (size_t)g_h);
                        for (int32_t y = 0; y < g_h; y++) {
                            memcpy(&tmp[(size_t)y * (size_t)g_w], ptr + (size_t)y * stride, (size_t)g_w * 4);
                        }
                        afw_host_notify_gpu_frame(g_w, g_h, tmp.data());
                    }
                } else {
                    afw_host_notify_gpu_frame(g_w, g_h, nullptr);
                }
                lock->Release();
            } else {
                afw_host_notify_gpu_frame(g_w, g_h, nullptr);
            }
        } else {
            afw_host_notify_gpu_frame(g_w, g_h, nullptr);
        }
    }
    return 0;
}

/* ---- Backend vtable methods ---- */

static int d2d_init(int32_t width, int32_t height, void *native_hwnd, int headless) {
    HRESULT co_hr = CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    (void)co_hr;

    if (!g_d2d_dll) g_d2d_dll = LoadLibraryW(L"d2d1.dll");
    if (!g_dw_dll)  g_dw_dll  = LoadLibraryW(L"dwrite.dll");
    if (!g_d2d_dll || !g_dw_dll) return -1;

    PFN_D2D1CreateFactory pD2D = reinterpret_cast<PFN_D2D1CreateFactory>(
        GetProcAddress(g_d2d_dll, "D2D1CreateFactory"));
    PFN_DWriteCreateFactory pDW = reinterpret_cast<PFN_DWriteCreateFactory>(
        GetProcAddress(g_dw_dll, "DWriteCreateFactory"));
    if (!pD2D || !pDW) return -1;

    if (!g_d2d_factory) {
        if (FAILED(pD2D(D2D1_FACTORY_TYPE_SINGLE_THREADED, __uuidof(ID2D1Factory),
                        nullptr, reinterpret_cast<void **>(&g_d2d_factory))) || !g_d2d_factory) {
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
            return -1;
        }
    }

    g_hwnd = reinterpret_cast<HWND>(native_hwnd);
    g_headless = headless ? 1 : 0;
    g_fonts_dirty = true;

    if (!ensure_render_target(width, height)) {
        return -1;
    }
    return 0;
}

static int d2d_resize(int32_t width, int32_t height) {
    return ensure_render_target(width, height) ? 0 : -1;
}

static void d2d_shutdown() {
    clear_fmt_cache();
    release_device_resources();
    g_textures.clear();
    safe_release(g_font_collection);
    for (auto &mf : g_mem_fonts) safe_release(mf.font_file);
    g_mem_fonts.clear();
    g_disk_font_paths.clear();
    g_alias_to_family.clear();
    g_last_ops.clear();
    g_last_floats.clear();
    g_last_strings.clear();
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
}

static int d2d_set_font_dir(const char *dir_utf8) {
    g_disk_font_paths.clear();
    g_font_dir = dir_utf8 ? dir_utf8 : "";
    if (g_font_dir.empty()) {
        g_fonts_dirty = true;
        return 0;
    }
    std::wstring wdir = utf8_to_wide(g_font_dir.c_str());
    if (wdir.empty()) return 0;
    while (!wdir.empty() && (wdir.back() == L'\\' || wdir.back() == L'/')) wdir.pop_back();
    std::wstring pat = wdir + L"\\*";
    WIN32_FIND_DATAW fd{};
    HANDLE h = FindFirstFileW(pat.c_str(), &fd);
    if (h != INVALID_HANDLE_VALUE) {
        do {
            if (fd.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) continue;
            std::wstring name = fd.cFileName;
            if (name.size() >= 4) {
                std::wstring ext = name.substr(name.size() - 4);
                for (auto &ch : ext) {
                    if (ch >= L'A' && ch <= L'Z') ch = (wchar_t)(ch - L'A' + L'a');
                }
                if (ext == L".ttf" || ext == L".otf") {
                    g_disk_font_paths.push_back(wdir + L"\\" + name);
                }
            }
        } while (FindNextFileW(h, &fd));
        FindClose(h);
    }
    g_fonts_dirty = true;
    return 0;
}

static int d2d_register_font(const char *alias_utf8, const uint8_t *ttf_bytes, int32_t len) {
    if (!alias_utf8 || !alias_utf8[0] || !ttf_bytes || len < 12) return -1;
    if (!g_dw_factory5 || !g_mem_loader || !g_mem_loader_registered) return 0;

    std::string al = to_lower_ascii(alias_utf8);
    if (g_alias_to_family.find(al) != g_alias_to_family.end()) return 0;

    g_mem_fonts.emplace_back();
    MemFontBlob &blob = g_mem_fonts.back();
    blob.alias_lower = al;
    blob.len = (uint32_t)len;
    blob.bytes.reset(new uint8_t[(size_t)len]);
    memcpy(blob.bytes.get(), ttf_bytes, (size_t)len);

    HRESULT hr = g_mem_loader->CreateInMemoryFontFileReference(
        g_dw_factory, blob.bytes.get(), blob.len, nullptr, &blob.font_file);
    if (FAILED(hr) || !blob.font_file) {
        g_mem_fonts.pop_back();
        return -1;
    }
    std::wstring fam = extract_family_name_from_file(blob.font_file);
    if (!fam.empty()) {
        g_alias_to_family[al] = fam;
        size_t slash = al.find_last_of("/\\");
        if (slash != std::string::npos) {
            g_alias_to_family[al.substr(slash + 1)] = fam;
        }
    }
    g_fonts_dirty = true;
    return 0;
}

static int d2d_upload_texture(int32_t tex_id, int32_t generation, int32_t w, int32_t h,
                              const uint32_t *argb_pixels) {
    auto it = g_textures.find(tex_id);
    if (it != g_textures.end() && it->second.gen == generation &&
        it->second.w == w && it->second.h == h && !it->second.premul.empty()) {
        it->second.last_use = ++g_tex_tick;
        return 0;
    }
    if (it == g_textures.end() && g_textures.size() >= MAX_TEXTURES) {
        int32_t victim_id = 0;
        uint64_t oldest = UINT64_MAX;
        for (const auto &kv : g_textures) {
            if (kv.second.last_use < oldest) {
                oldest = kv.second.last_use;
                victim_id = kv.first;
            }
        }
        if (victim_id != 0) {
            safe_release(g_textures[victim_id].d2d_bmp);
            g_textures.erase(victim_id);
        }
    }
    TexEntry &e = g_textures[tex_id];
    safe_release(e.d2d_bmp);
    e.id = tex_id;
    e.gen = generation;
    e.w = w;
    e.h = h;
    e.last_use = ++g_tex_tick;
    size_t n = (size_t)w * (size_t)h;
    e.premul.resize(n);
    for (size_t i = 0; i < n; i++) e.premul[i] = premul_argb(argb_pixels[i]);
    return 0;
}

static void d2d_destroy_texture(int32_t tex_id) {
    auto it = g_textures.find(tex_id);
    if (it != g_textures.end()) {
        safe_release(it->second.d2d_bmp);
        g_textures.erase(it);
    }
}

static float d2d_measure_text(const char *utf8, const char *family_utf8, float px_size,
                              int32_t weight, int32_t italic, float out_metrics4[4]) {
    if (!utf8 || !utf8[0] || px_size <= 0.0f || !g_dw_factory) return 0.0f;
    std::wstring wtxt = utf8_to_wide(utf8);
    if (wtxt.empty()) return 0.0f;
    IDWriteTextFormat *fmt = get_text_format(family_utf8, px_size, weight, italic);
    if (!fmt) return -1.0f;
    IDWriteTextLayout *layout = nullptr;
    if (FAILED(g_dw_factory->CreateTextLayout(
            wtxt.c_str(), (UINT32)wtxt.size(), fmt, 100000.0f, 100000.0f, &layout)) || !layout) {
        return -1.0f;
    }
    DWRITE_TEXT_METRICS tm{};
    float width = 0.0f;
    if (SUCCEEDED(layout->GetMetrics(&tm))) {
        width = tm.widthIncludingTrailingWhitespace;
    }
    if (out_metrics4) {
        DWRITE_LINE_METRICS lm{};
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
    return width;
}

static int d2d_submit_frame(const int32_t *ops, int32_t nops,
                            const float *floats, int32_t nfloats,
                            const char *const *strings, int32_t nstrings,
                            int32_t width, int32_t height) {
    /* Cache last frame for flicker-free WM_PAINT repaints in interactive HWND mode */
    if (!g_headless && g_hwnd) {
        g_last_ops.assign(ops, ops + nops);
        g_last_floats.assign(floats, floats + nfloats);
        g_last_strings.clear();
        g_last_strings.reserve((size_t)nstrings);
        for (int32_t i = 0; i < nstrings; i++) {
            g_last_strings.emplace_back(strings && strings[i] ? strings[i] : "");
        }
        g_last_w = width;
        g_last_h = height;
    }
    return execute_display_list(ops, nops, floats, nfloats, strings, nstrings, width, height, true);
}

static int d2d_read_pixels(uint32_t *out_argb, int32_t width, int32_t height) {
    if (!out_argb || !g_wic_bmp || width != g_w || height != g_h) return -1;
    WICRect rect = { 0, 0, g_w, g_h };
    IWICBitmapLock *lock = nullptr;
    if (FAILED(g_wic_bmp->Lock(&rect, WICBitmapLockRead, &lock)) || !lock) return -1;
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
    return rc;
}

static void d2d_on_paint() {
    if (g_headless || !g_hwnd || g_last_ops.empty() || g_last_w <= 0 || g_last_h <= 0) return;
    std::vector<const char *> ptrs;
    ptrs.reserve(g_last_strings.size());
    for (const auto &s : g_last_strings) ptrs.push_back(s.c_str());
    execute_display_list(g_last_ops.data(), (int32_t)g_last_ops.size(),
                         g_last_floats.data(), (int32_t)g_last_floats.size(),
                         ptrs.empty() ? nullptr : ptrs.data(), (int32_t)ptrs.size(),
                         g_last_w, g_last_h, false);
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
