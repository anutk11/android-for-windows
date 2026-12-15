/*
 * afw_apk_launcher.cpp - Android x86_64 PIE executable that boots real
 * Android 14 libart.so, binds com.afw.AfwHost JNI methods to the Windows
 * GUI/input/audio host shims (__afw_host_*), and launches any Android APK
 * via com.afw.AfwLauncher.launch(apkPath, dataDir).
 *
 * Usage:
 *   afw_apk_launcher <art_dir> <framework_jar> <apk_path> [data_dir]
 */
#include <dlfcn.h>
#include <jni.h>
#include <sys/stat.h>
#include <unistd.h>
#include <cstddef>
#include <cstdarg>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <utility>
#include <string>
#include <type_traits>
#include <vector>
#include "../src/arm64_emu.h"
#include "../src/arm64_bitmap_pixels.h"

struct AfwHostEvent {
    int32_t type;
    int32_t x;
    int32_t y;
    int32_t mods;
};

typedef int32_t (*fn_window_create)(const char *, int32_t, int32_t);
typedef int32_t (*fn_present)(const uint32_t *, int32_t, int32_t);
typedef int32_t (*fn_poll_event)(AfwHostEvent *);
typedef void    (*fn_get_size)(int32_t *, int32_t *);
typedef int32_t (*fn_audio_open)(int32_t, int32_t, int32_t);
typedef int32_t (*fn_audio_write)(int32_t, const void *, int32_t);
typedef int32_t (*fn_audio_close)(int32_t);
typedef int32_t (*fn_audio_rec_open)(int32_t, int32_t, int32_t);
typedef int32_t (*fn_audio_rec_read)(int32_t, void *, int32_t);
typedef int32_t (*fn_audio_rec_close)(int32_t);
typedef void    (*fn_sleep_ms)(int32_t);
typedef void    (*fn_get_stats)(int32_t *, int64_t *);
typedef int32_t (*fn_get_metrics)(int64_t *);
typedef uint32_t *(*fn_decode_image)(const uint8_t *, int32_t, int32_t *, int32_t *);
typedef int16_t  *(*fn_decode_media)(const char *, int32_t *, int32_t *, int32_t *);
typedef int32_t   (*fn_media_open)(const char *, int32_t *);
typedef int32_t   (*fn_media_read)(int32_t, int16_t *, int32_t);
typedef int32_t   (*fn_media_seek)(int32_t, int64_t);
typedef int32_t   (*fn_media_close)(int32_t);
typedef void      (*fn_free_buf)(void *);
typedef int32_t   (*fn_draw_text_ttf)(uint32_t *, int32_t, int32_t, const int32_t *, const char *,
                                      float, float, float, uint32_t, int32_t);
typedef float     (*fn_measure_text_ttf)(const char *, float, int32_t);
typedef int32_t   (*fn_get_user_dir)(const char *, char *, int32_t);
typedef int32_t   (*fn_clipboard_set)(const char *);
typedef int32_t   (*fn_clipboard_get)(char *, int32_t);
typedef int32_t   (*fn_pick_file)(const char *, char *, int32_t);
typedef int32_t   (*fn_get_location)(double *);
typedef int32_t   (*fn_open_url)(const char *);
typedef int32_t   (*fn_verify_user)(const char *, const char *);
typedef int32_t   (*fn_notify_show)(int32_t, const char *, const char *);
typedef int32_t   (*fn_notify_cancel)(int32_t);
typedef int32_t   (*fn_webview_create)(int32_t, int32_t, int32_t, int32_t);
typedef int32_t   (*fn_webview_navigate)(int32_t, const char *);
typedef int32_t   (*fn_webview_load_html)(int32_t, const char *);
typedef int32_t   (*fn_webview_eval_js)(int32_t, const char *);
typedef int32_t   (*fn_webview_poll_js)(int32_t, char *, int32_t);
typedef int32_t   (*fn_webview_get_url)(int32_t, char *, int32_t);
typedef int32_t   (*fn_webview_get_user_data_dir)(char *, int32_t);
typedef int32_t   (*fn_webview_set_bounds)(int32_t, int32_t, int32_t, int32_t, int32_t, int32_t);
typedef int32_t   (*fn_webview_go_back)(int32_t);
typedef int32_t   (*fn_webview_go_forward)(int32_t);
typedef int32_t   (*fn_webview_reload)(int32_t);
typedef int32_t   (*fn_webview_destroy)(int32_t);

/* OpenGL ES 2.0 host renderer shims */
typedef int32_t  (*fn_gles_create_surface)(int32_t, int32_t);
typedef int32_t  (*fn_gles_resize_surface)(int32_t, int32_t, int32_t);
typedef int32_t  (*fn_gles_destroy_surface)(int32_t);
typedef int32_t  (*fn_gles_make_current)(int32_t);
typedef int32_t  (*fn_gles_read_argb)(int32_t, uint32_t *, int32_t);
typedef void     (*fn_gles_viewport)(int32_t, int32_t, int32_t, int32_t);
typedef void     (*fn_gles_clear_color)(float, float, float, float);
typedef void     (*fn_gles_clear)(uint32_t);
typedef void     (*fn_gles_enable)(uint32_t);
typedef void     (*fn_gles_disable)(uint32_t);
typedef uint32_t (*fn_gles_create_shader)(uint32_t);
typedef void     (*fn_gles_shader_source)(uint32_t, const char *);
typedef void     (*fn_gles_compile_shader)(uint32_t);
typedef uint32_t (*fn_gles_create_program)(void);
typedef void     (*fn_gles_attach_shader)(uint32_t, uint32_t);
typedef void     (*fn_gles_link_program)(uint32_t);
typedef void     (*fn_gles_use_program)(uint32_t);
typedef int32_t  (*fn_gles_get_attrib_loc)(uint32_t, const char *);
typedef int32_t  (*fn_gles_get_uniform_loc)(uint32_t, const char *);
typedef void     (*fn_gles_uniform4f)(int32_t, float, float, float, float);
typedef void     (*fn_gles_uniform_mat4fv)(int32_t, int32_t, int32_t, const float *);
typedef uint32_t (*fn_gles_gen_buffer)(void);
typedef void     (*fn_gles_bind_buffer)(uint32_t, uint32_t);
typedef void     (*fn_gles_buffer_data)(uint32_t, int32_t, const void *);
typedef uint32_t (*fn_gles_gen_texture)(void);
typedef void     (*fn_gles_bind_texture)(uint32_t, uint32_t);
typedef void     (*fn_gles_tex_image_2d)(uint32_t, int32_t, int32_t, const uint8_t *);
typedef void     (*fn_gles_vertex_attrib_ptr)(uint32_t, int32_t, uint32_t, int32_t, const void *);
typedef void     (*fn_gles_enable_va)(uint32_t);
typedef void     (*fn_gles_disable_va)(uint32_t);
typedef void     (*fn_gles_draw_arrays)(uint32_t, int32_t, int32_t);
typedef uint32_t (*fn_gles_get_error)(void);

/* In-process ARM64 (arm64-v8a) ELF64 loader + interpreter shims */
typedef uint64_t (*fn_arm64_jni_cb)(int32_t, const uint64_t *, const double *, void *);
typedef int32_t  (*fn_arm64_load)(const char *);
typedef int32_t  (*fn_arm64_unload)(int32_t);
typedef uint64_t (*fn_arm64_sym)(int32_t, const char *);
typedef int32_t  (*fn_arm64_exec)(uint64_t, const uint64_t *, const double *,
                                  fn_arm64_jni_cb, void *, uint64_t *, double *);
typedef int32_t  (*fn_net_resolve_host)(const char *, int32_t, int32_t,
                                        uint8_t *, int32_t *, int32_t);
struct AfwSqlVal {
    int32_t     type;
    int32_t     len;
    int64_t     i64;
    double      f64;
    const void *ptr;
};
typedef int32_t (*fn_sqlite_open)(const char *, int32_t, char *, int32_t);
typedef int32_t (*fn_sqlite_close)(int32_t);
typedef int32_t (*fn_sqlite_exec)(int32_t, const char *, const AfwSqlVal *, int32_t,
                                  int64_t *, int32_t *, char *, int32_t);
typedef int32_t (*fn_sqlite_query)(int32_t, const char *, const AfwSqlVal *, int32_t,
                                   uint8_t **, int32_t *, char *, int32_t);
typedef int32_t (*fn_sqlite_errcode)(int32_t);
typedef void    (*fn_sqlite_free)(void *);

/* Modular 2D Graphics & Typography Backend shims */
typedef int32_t (*fn_gfx_init)(int32_t, int32_t);
typedef int32_t (*fn_gfx_resize)(int32_t, int32_t);
typedef int32_t (*fn_gfx_get_backend_name)(char *, int32_t);
typedef int32_t (*fn_gfx_register_font)(const char *, const uint8_t *, int32_t);
typedef int32_t (*fn_gfx_upload_texture)(int32_t, int32_t, int32_t, int32_t, const uint32_t *);
typedef void    (*fn_gfx_destroy_texture)(int32_t);
typedef float   (*fn_gfx_measure_text)(const char *, const char *, float, int32_t, int32_t, float *);
typedef int32_t (*fn_gfx_submit_frame)(const int32_t *, int32_t, const float *, int32_t,
                                       const char *const *, int32_t, int32_t, int32_t);

static fn_window_create g_win_create = nullptr;
static fn_present       g_present    = nullptr;
static fn_poll_event    g_poll_event = nullptr;
static fn_get_size      g_get_size   = nullptr;
static fn_audio_open    g_audio_open = nullptr;
static fn_audio_write   g_audio_write = nullptr;
static fn_audio_close   g_audio_close = nullptr;
static fn_audio_rec_open  g_audio_rec_open = nullptr;
static fn_audio_rec_read  g_audio_rec_read = nullptr;
static fn_audio_rec_close g_audio_rec_close = nullptr;
static fn_sleep_ms      g_sleep_ms   = nullptr;
static fn_get_stats     g_get_stats  = nullptr;
static fn_get_metrics   g_get_metrics = nullptr;
static fn_decode_image  g_decode_image = nullptr;
static fn_decode_media  g_decode_media = nullptr;
static fn_media_open    g_media_open   = nullptr;
static fn_media_read    g_media_read   = nullptr;
static fn_media_seek    g_media_seek   = nullptr;
static fn_media_close   g_media_close  = nullptr;
static fn_free_buf      g_free_buf     = nullptr;
static fn_draw_text_ttf g_draw_text_ttf = nullptr;
static fn_measure_text_ttf g_measure_text_ttf = nullptr;
static fn_get_user_dir  g_get_user_dir = nullptr;
static fn_clipboard_set g_clipboard_set = nullptr;
static fn_clipboard_get g_clipboard_get = nullptr;
static fn_pick_file     g_pick_file     = nullptr;
static fn_get_location  g_get_location  = nullptr;
static fn_open_url      g_open_url      = nullptr;
static fn_verify_user   g_verify_user   = nullptr;
static fn_notify_show   g_notify_show   = nullptr;
static fn_notify_cancel g_notify_cancel = nullptr;
static fn_webview_create     g_webview_create     = nullptr;
static fn_webview_navigate   g_webview_navigate   = nullptr;
static fn_webview_load_html  g_webview_load_html  = nullptr;
static fn_webview_eval_js    g_webview_eval_js    = nullptr;
static fn_webview_poll_js    g_webview_poll_js    = nullptr;
static fn_webview_get_url    g_webview_get_url    = nullptr;
static fn_webview_get_user_data_dir g_webview_get_user_data_dir = nullptr;
static fn_webview_set_bounds g_webview_set_bounds = nullptr;
static fn_webview_go_back    g_webview_go_back    = nullptr;
static fn_webview_go_forward g_webview_go_forward = nullptr;
static fn_webview_reload     g_webview_reload     = nullptr;
static fn_webview_destroy    g_webview_destroy    = nullptr;

static fn_gles_create_surface  g_gles_create_surface = nullptr;
static fn_gles_resize_surface  g_gles_resize_surface = nullptr;
static fn_gles_destroy_surface g_gles_destroy_surface = nullptr;
static fn_gles_make_current    g_gles_make_current = nullptr;
static fn_gles_read_argb       g_gles_read_argb = nullptr;
static fn_gles_viewport        g_gles_viewport = nullptr;
static fn_gles_clear_color     g_gles_clear_color = nullptr;
static fn_gles_clear           g_gles_clear = nullptr;
static fn_gles_enable          g_gles_enable = nullptr;
static fn_gles_disable         g_gles_disable = nullptr;
static fn_gles_create_shader   g_gles_create_shader = nullptr;
static fn_gles_shader_source   g_gles_shader_source = nullptr;
static fn_gles_compile_shader  g_gles_compile_shader = nullptr;
static fn_gles_create_program  g_gles_create_program = nullptr;
static fn_gles_attach_shader   g_gles_attach_shader = nullptr;
static fn_gles_link_program    g_gles_link_program = nullptr;
static fn_gles_use_program     g_gles_use_program = nullptr;
static fn_gles_get_attrib_loc  g_gles_get_attrib_loc = nullptr;
static fn_gles_get_uniform_loc g_gles_get_uniform_loc = nullptr;
static fn_gles_uniform4f       g_gles_uniform4f = nullptr;
static fn_gles_uniform_mat4fv  g_gles_uniform_mat4fv = nullptr;
static fn_gles_gen_buffer      g_gles_gen_buffer = nullptr;
static fn_gles_bind_buffer     g_gles_bind_buffer = nullptr;
static fn_gles_buffer_data     g_gles_buffer_data = nullptr;
static fn_gles_gen_texture     g_gles_gen_texture = nullptr;
static fn_gles_bind_texture    g_gles_bind_texture = nullptr;
static fn_gles_tex_image_2d    g_gles_tex_image_2d = nullptr;
static fn_gles_vertex_attrib_ptr g_gles_vertex_attrib_ptr = nullptr;
static fn_gles_enable_va       g_gles_enable_va = nullptr;
static fn_gles_disable_va      g_gles_disable_va = nullptr;
static fn_gles_draw_arrays     g_gles_draw_arrays = nullptr;
static fn_gles_get_error       g_gles_get_error = nullptr;

static fn_arm64_load           g_arm64_load = nullptr;
static fn_arm64_load           g_arm64_load_with_needed = nullptr;
static fn_arm64_unload         g_arm64_unload = nullptr;
static decltype(&afw_arm64_unload_with_hook) g_arm64_unload_with_hook = nullptr;
static fn_arm64_sym            g_arm64_sym = nullptr;
static decltype(&afw_arm64_list_exports) g_arm64_list_exports = nullptr;
static fn_arm64_exec           g_arm64_exec = nullptr;
static decltype(&afw_arm64_exec_raw) g_arm64_exec_raw = nullptr;
static decltype(&afw_arm64_pin_native) g_arm64_pin_native = nullptr;
static decltype(&afw_arm64_unpin_native) g_arm64_unpin_native = nullptr;
static decltype(&afw_arm64_pack_jni_args) g_arm64_pack_jni_args = nullptr;
static fn_net_resolve_host     g_net_resolve_host = nullptr;
static fn_sqlite_open          g_sqlite_open = nullptr;
static fn_sqlite_close         g_sqlite_close = nullptr;
static fn_sqlite_exec          g_sqlite_exec = nullptr;
static fn_sqlite_query         g_sqlite_query = nullptr;
static fn_sqlite_errcode       g_sqlite_errcode = nullptr;
static fn_sqlite_free          g_sqlite_free = nullptr;
static fn_gfx_init             g_gfx_init = nullptr;
static fn_gfx_resize           g_gfx_resize = nullptr;
static fn_gfx_get_backend_name g_gfx_get_backend_name = nullptr;
static fn_gfx_register_font    g_gfx_register_font = nullptr;
static fn_gfx_upload_texture   g_gfx_upload_texture = nullptr;
static fn_gfx_destroy_texture  g_gfx_destroy_texture = nullptr;
static fn_gfx_measure_text     g_gfx_measure_text = nullptr;
static fn_gfx_submit_frame     g_gfx_submit_frame = nullptr;

static bool resolve_host_shims() {
    g_win_create  = reinterpret_cast<fn_window_create>(dlsym(RTLD_DEFAULT, "__afw_host_window_create"));
    g_present     = reinterpret_cast<fn_present>(dlsym(RTLD_DEFAULT, "__afw_host_present"));
    g_poll_event  = reinterpret_cast<fn_poll_event>(dlsym(RTLD_DEFAULT, "__afw_host_poll_event"));
    g_get_size    = reinterpret_cast<fn_get_size>(dlsym(RTLD_DEFAULT, "__afw_host_get_size"));
    g_audio_open  = reinterpret_cast<fn_audio_open>(dlsym(RTLD_DEFAULT, "__afw_host_audio_open"));
    g_audio_write = reinterpret_cast<fn_audio_write>(dlsym(RTLD_DEFAULT, "__afw_host_audio_write"));
    g_audio_close = reinterpret_cast<fn_audio_close>(dlsym(RTLD_DEFAULT, "__afw_host_audio_close"));
    g_audio_rec_open  = reinterpret_cast<fn_audio_rec_open>(dlsym(RTLD_DEFAULT, "__afw_host_audio_rec_open"));
    g_audio_rec_read  = reinterpret_cast<fn_audio_rec_read>(dlsym(RTLD_DEFAULT, "__afw_host_audio_rec_read"));
    g_audio_rec_close = reinterpret_cast<fn_audio_rec_close>(dlsym(RTLD_DEFAULT, "__afw_host_audio_rec_close"));
    g_sleep_ms    = reinterpret_cast<fn_sleep_ms>(dlsym(RTLD_DEFAULT, "__afw_host_sleep_ms"));
    g_get_stats   = reinterpret_cast<fn_get_stats>(dlsym(RTLD_DEFAULT, "__afw_host_get_stats"));
    g_get_metrics = reinterpret_cast<fn_get_metrics>(dlsym(RTLD_DEFAULT, "__afw_host_get_metrics"));
    g_decode_image = reinterpret_cast<fn_decode_image>(dlsym(RTLD_DEFAULT, "__afw_host_decode_image_alloc"));
    g_decode_media = reinterpret_cast<fn_decode_media>(dlsym(RTLD_DEFAULT, "__afw_host_media_decode_alloc"));
    g_media_open   = reinterpret_cast<fn_media_open>(dlsym(RTLD_DEFAULT, "__afw_host_media_open"));
    g_media_read   = reinterpret_cast<fn_media_read>(dlsym(RTLD_DEFAULT, "__afw_host_media_read"));
    g_media_seek   = reinterpret_cast<fn_media_seek>(dlsym(RTLD_DEFAULT, "__afw_host_media_seek"));
    g_media_close  = reinterpret_cast<fn_media_close>(dlsym(RTLD_DEFAULT, "__afw_host_media_close"));
    g_free_buf     = reinterpret_cast<fn_free_buf>(dlsym(RTLD_DEFAULT, "__afw_host_free_buf"));
    g_draw_text_ttf = reinterpret_cast<fn_draw_text_ttf>(dlsym(RTLD_DEFAULT, "__afw_host_draw_text_ttf"));
    g_measure_text_ttf = reinterpret_cast<fn_measure_text_ttf>(dlsym(RTLD_DEFAULT, "__afw_host_measure_text_ttf"));
    g_get_user_dir = reinterpret_cast<fn_get_user_dir>(dlsym(RTLD_DEFAULT, "__afw_host_get_user_dir"));
    g_clipboard_set = reinterpret_cast<fn_clipboard_set>(dlsym(RTLD_DEFAULT, "__afw_host_clipboard_set"));
    g_clipboard_get = reinterpret_cast<fn_clipboard_get>(dlsym(RTLD_DEFAULT, "__afw_host_clipboard_get"));
    g_pick_file     = reinterpret_cast<fn_pick_file>(dlsym(RTLD_DEFAULT, "__afw_host_pick_file"));
    g_get_location  = reinterpret_cast<fn_get_location>(dlsym(RTLD_DEFAULT, "__afw_host_get_location"));
    g_open_url      = reinterpret_cast<fn_open_url>(dlsym(RTLD_DEFAULT, "__afw_host_open_url"));
    g_verify_user   = reinterpret_cast<fn_verify_user>(dlsym(RTLD_DEFAULT, "__afw_host_verify_user"));
    g_notify_show   = reinterpret_cast<fn_notify_show>(dlsym(RTLD_DEFAULT, "__afw_host_notify_show"));
    g_notify_cancel = reinterpret_cast<fn_notify_cancel>(dlsym(RTLD_DEFAULT, "__afw_host_notify_cancel"));
    g_webview_create     = reinterpret_cast<fn_webview_create>(dlsym(RTLD_DEFAULT, "__afw_host_webview_create"));
    g_webview_navigate   = reinterpret_cast<fn_webview_navigate>(dlsym(RTLD_DEFAULT, "__afw_host_webview_navigate"));
    g_webview_load_html  = reinterpret_cast<fn_webview_load_html>(dlsym(RTLD_DEFAULT, "__afw_host_webview_load_html"));
    g_webview_eval_js    = reinterpret_cast<fn_webview_eval_js>(dlsym(RTLD_DEFAULT, "__afw_host_webview_eval_js"));
    g_webview_poll_js    = reinterpret_cast<fn_webview_poll_js>(dlsym(RTLD_DEFAULT, "__afw_host_webview_poll_js"));
    g_webview_get_url    = reinterpret_cast<fn_webview_get_url>(dlsym(RTLD_DEFAULT, "__afw_host_webview_get_url"));
    g_webview_get_user_data_dir = reinterpret_cast<fn_webview_get_user_data_dir>(dlsym(RTLD_DEFAULT, "__afw_host_webview_get_user_data_dir"));
    g_webview_set_bounds = reinterpret_cast<fn_webview_set_bounds>(dlsym(RTLD_DEFAULT, "__afw_host_webview_set_bounds"));
    g_webview_go_back    = reinterpret_cast<fn_webview_go_back>(dlsym(RTLD_DEFAULT, "__afw_host_webview_go_back"));
    g_webview_go_forward = reinterpret_cast<fn_webview_go_forward>(dlsym(RTLD_DEFAULT, "__afw_host_webview_go_forward"));
    g_webview_reload     = reinterpret_cast<fn_webview_reload>(dlsym(RTLD_DEFAULT, "__afw_host_webview_reload"));
    g_webview_destroy    = reinterpret_cast<fn_webview_destroy>(dlsym(RTLD_DEFAULT, "__afw_host_webview_destroy"));

    g_gles_create_surface  = reinterpret_cast<fn_gles_create_surface>(dlsym(RTLD_DEFAULT, "__afw_gles_create_surface"));
    g_gles_resize_surface  = reinterpret_cast<fn_gles_resize_surface>(dlsym(RTLD_DEFAULT, "__afw_gles_resize_surface"));
    g_gles_destroy_surface = reinterpret_cast<fn_gles_destroy_surface>(dlsym(RTLD_DEFAULT, "__afw_gles_destroy_surface"));
    g_gles_make_current    = reinterpret_cast<fn_gles_make_current>(dlsym(RTLD_DEFAULT, "__afw_gles_make_current"));
    g_gles_read_argb       = reinterpret_cast<fn_gles_read_argb>(dlsym(RTLD_DEFAULT, "__afw_gles_read_argb"));
    g_gles_viewport        = reinterpret_cast<fn_gles_viewport>(dlsym(RTLD_DEFAULT, "__afw_gles_viewport"));
    g_gles_clear_color     = reinterpret_cast<fn_gles_clear_color>(dlsym(RTLD_DEFAULT, "__afw_gles_clear_color"));
    g_gles_clear           = reinterpret_cast<fn_gles_clear>(dlsym(RTLD_DEFAULT, "__afw_gles_clear"));
    g_gles_enable          = reinterpret_cast<fn_gles_enable>(dlsym(RTLD_DEFAULT, "__afw_gles_enable"));
    g_gles_disable         = reinterpret_cast<fn_gles_disable>(dlsym(RTLD_DEFAULT, "__afw_gles_disable"));
    g_gles_create_shader   = reinterpret_cast<fn_gles_create_shader>(dlsym(RTLD_DEFAULT, "__afw_gles_create_shader"));
    g_gles_shader_source   = reinterpret_cast<fn_gles_shader_source>(dlsym(RTLD_DEFAULT, "__afw_gles_shader_source"));
    g_gles_compile_shader  = reinterpret_cast<fn_gles_compile_shader>(dlsym(RTLD_DEFAULT, "__afw_gles_compile_shader"));
    g_gles_create_program  = reinterpret_cast<fn_gles_create_program>(dlsym(RTLD_DEFAULT, "__afw_gles_create_program"));
    g_gles_attach_shader   = reinterpret_cast<fn_gles_attach_shader>(dlsym(RTLD_DEFAULT, "__afw_gles_attach_shader"));
    g_gles_link_program    = reinterpret_cast<fn_gles_link_program>(dlsym(RTLD_DEFAULT, "__afw_gles_link_program"));
    g_gles_use_program     = reinterpret_cast<fn_gles_use_program>(dlsym(RTLD_DEFAULT, "__afw_gles_use_program"));
    g_gles_get_attrib_loc  = reinterpret_cast<fn_gles_get_attrib_loc>(dlsym(RTLD_DEFAULT, "__afw_gles_get_attrib_location"));
    g_gles_get_uniform_loc = reinterpret_cast<fn_gles_get_uniform_loc>(dlsym(RTLD_DEFAULT, "__afw_gles_get_uniform_location"));
    g_gles_uniform4f       = reinterpret_cast<fn_gles_uniform4f>(dlsym(RTLD_DEFAULT, "__afw_gles_uniform4f"));
    g_gles_uniform_mat4fv  = reinterpret_cast<fn_gles_uniform_mat4fv>(dlsym(RTLD_DEFAULT, "__afw_gles_uniform_matrix4fv"));
    g_gles_gen_buffer      = reinterpret_cast<fn_gles_gen_buffer>(dlsym(RTLD_DEFAULT, "__afw_gles_gen_buffer"));
    g_gles_bind_buffer     = reinterpret_cast<fn_gles_bind_buffer>(dlsym(RTLD_DEFAULT, "__afw_gles_bind_buffer"));
    g_gles_buffer_data     = reinterpret_cast<fn_gles_buffer_data>(dlsym(RTLD_DEFAULT, "__afw_gles_buffer_data"));
    g_gles_gen_texture     = reinterpret_cast<fn_gles_gen_texture>(dlsym(RTLD_DEFAULT, "__afw_gles_gen_texture"));
    g_gles_bind_texture    = reinterpret_cast<fn_gles_bind_texture>(dlsym(RTLD_DEFAULT, "__afw_gles_bind_texture"));
    g_gles_tex_image_2d    = reinterpret_cast<fn_gles_tex_image_2d>(dlsym(RTLD_DEFAULT, "__afw_gles_tex_image_2d"));
    g_gles_vertex_attrib_ptr = reinterpret_cast<fn_gles_vertex_attrib_ptr>(dlsym(RTLD_DEFAULT, "__afw_gles_vertex_attrib_pointer"));
    g_gles_enable_va       = reinterpret_cast<fn_gles_enable_va>(dlsym(RTLD_DEFAULT, "__afw_gles_enable_vertex_attrib"));
    g_gles_disable_va      = reinterpret_cast<fn_gles_disable_va>(dlsym(RTLD_DEFAULT, "__afw_gles_disable_vertex_attrib"));
    g_gles_draw_arrays     = reinterpret_cast<fn_gles_draw_arrays>(dlsym(RTLD_DEFAULT, "__afw_gles_draw_arrays"));
    g_gles_get_error       = reinterpret_cast<fn_gles_get_error>(dlsym(RTLD_DEFAULT, "__afw_gles_get_error"));

    g_arm64_load           = reinterpret_cast<fn_arm64_load>(dlsym(RTLD_DEFAULT, "__afw_arm64_load"));
    g_arm64_load_with_needed = reinterpret_cast<fn_arm64_load>(dlsym(RTLD_DEFAULT, "__afw_arm64_load_with_needed"));
    g_arm64_unload         = reinterpret_cast<fn_arm64_unload>(dlsym(RTLD_DEFAULT, "__afw_arm64_unload"));
    g_arm64_unload_with_hook = reinterpret_cast<decltype(g_arm64_unload_with_hook)>(dlsym(RTLD_DEFAULT, "__afw_arm64_unload_with_hook"));
    g_arm64_sym            = reinterpret_cast<fn_arm64_sym>(dlsym(RTLD_DEFAULT, "__afw_arm64_sym"));
    g_arm64_list_exports = reinterpret_cast<decltype(g_arm64_list_exports)>(dlsym(RTLD_DEFAULT, "__afw_arm64_list_exports"));
    g_arm64_exec           = reinterpret_cast<fn_arm64_exec>(dlsym(RTLD_DEFAULT, "__afw_arm64_exec"));
    g_arm64_exec_raw = reinterpret_cast<decltype(g_arm64_exec_raw)>(dlsym(RTLD_DEFAULT, "__afw_arm64_exec_raw"));
    g_arm64_pin_native = reinterpret_cast<decltype(g_arm64_pin_native)>(dlsym(RTLD_DEFAULT, "__afw_arm64_pin_native"));
    g_arm64_unpin_native = reinterpret_cast<decltype(g_arm64_unpin_native)>(dlsym(RTLD_DEFAULT, "__afw_arm64_unpin_native"));
    g_arm64_pack_jni_args = reinterpret_cast<decltype(g_arm64_pack_jni_args)>(dlsym(RTLD_DEFAULT, "__afw_arm64_pack_jni_args"));
    g_net_resolve_host     = reinterpret_cast<fn_net_resolve_host>(dlsym(RTLD_DEFAULT, "__afw_net_resolve_host"));
    g_sqlite_open          = reinterpret_cast<fn_sqlite_open>(dlsym(RTLD_DEFAULT, "__afw_sqlite_open"));
    g_sqlite_close         = reinterpret_cast<fn_sqlite_close>(dlsym(RTLD_DEFAULT, "__afw_sqlite_close"));
    g_sqlite_exec          = reinterpret_cast<fn_sqlite_exec>(dlsym(RTLD_DEFAULT, "__afw_sqlite_exec"));
    g_sqlite_query         = reinterpret_cast<fn_sqlite_query>(dlsym(RTLD_DEFAULT, "__afw_sqlite_query"));
    g_sqlite_errcode       = reinterpret_cast<fn_sqlite_errcode>(dlsym(RTLD_DEFAULT, "__afw_sqlite_errcode"));
    g_sqlite_free          = reinterpret_cast<fn_sqlite_free>(dlsym(RTLD_DEFAULT, "__afw_sqlite_free"));
    g_gfx_init             = reinterpret_cast<fn_gfx_init>(dlsym(RTLD_DEFAULT, "__afw_gfx_init"));
    g_gfx_resize           = reinterpret_cast<fn_gfx_resize>(dlsym(RTLD_DEFAULT, "__afw_gfx_resize"));
    g_gfx_get_backend_name = reinterpret_cast<fn_gfx_get_backend_name>(dlsym(RTLD_DEFAULT, "__afw_gfx_get_backend_name"));
    g_gfx_register_font    = reinterpret_cast<fn_gfx_register_font>(dlsym(RTLD_DEFAULT, "__afw_gfx_register_font"));
    g_gfx_upload_texture   = reinterpret_cast<fn_gfx_upload_texture>(dlsym(RTLD_DEFAULT, "__afw_gfx_upload_texture"));
    g_gfx_destroy_texture  = reinterpret_cast<fn_gfx_destroy_texture>(dlsym(RTLD_DEFAULT, "__afw_gfx_destroy_texture"));
    g_gfx_measure_text     = reinterpret_cast<fn_gfx_measure_text>(dlsym(RTLD_DEFAULT, "__afw_gfx_measure_text"));
    g_gfx_submit_frame     = reinterpret_cast<fn_gfx_submit_frame>(dlsym(RTLD_DEFAULT, "__afw_gfx_submit_frame"));

    return g_win_create && g_present && g_poll_event && g_get_size &&
           g_audio_open && g_audio_write && g_audio_close && g_sleep_ms && g_get_stats;
}

static jint JNICALL jni_window_create(JNIEnv *env, jclass, jstring jtitle, jint w, jint h) {
    const char *title = jtitle ? env->GetStringUTFChars(jtitle, nullptr) : "Android for Windows";
    int32_t rc = g_win_create(title ? title : "Android for Windows", w, h);
    if (jtitle && title) env->ReleaseStringUTFChars(jtitle, title);
    return rc;
}

static jint JNICALL jni_present(JNIEnv *env, jclass, jintArray jpixels, jint w, jint h) {
    if (!jpixels || w <= 0 || h <= 0) return -1;
    jsize len = env->GetArrayLength(jpixels);
    if (static_cast<int64_t>(len) < static_cast<int64_t>(w) * static_cast<int64_t>(h)) return -1;
    jint *ptr = env->GetIntArrayElements(jpixels, nullptr);
    if (!ptr) return -1;
    int32_t rc = g_present(reinterpret_cast<const uint32_t *>(ptr), w, h);
    env->ReleaseIntArrayElements(jpixels, ptr, JNI_ABORT);
    return rc;
}

static jint JNICALL jni_poll_event(JNIEnv *env, jclass, jintArray jout) {
    if (!jout || env->GetArrayLength(jout) < 4) return 0;
    AfwHostEvent ev{};
    int32_t got = g_poll_event(&ev);
    if (got) {
        jint vals[4] = { ev.type, ev.x, ev.y, ev.mods };
        env->SetIntArrayRegion(jout, 0, 4, vals);
    }
    return got;
}

static jint JNICALL jni_get_width(JNIEnv *, jclass) {
    int32_t w = 420, h = 740;
    g_get_size(&w, &h);
    return w;
}

static jint JNICALL jni_get_height(JNIEnv *, jclass) {
    int32_t w = 420, h = 740;
    g_get_size(&w, &h);
    return h;
}

static jint JNICALL jni_audio_open(JNIEnv *, jclass, jint rate, jint ch, jint bits) {
    return g_audio_open(rate, ch, bits);
}

static jint JNICALL jni_audio_write(JNIEnv *env, jclass, jint handle, jbyteArray jbuf, jint off, jint len) {
    if (!jbuf || off < 0 || len <= 0) return 0;
    jsize alen = env->GetArrayLength(jbuf);
    if (off >= alen) return 0;
    if (len > alen - off) len = alen - off;
    if (len <= 0) return 0;
    jbyte *ptr = env->GetByteArrayElements(jbuf, nullptr);
    if (!ptr) return -1;
    int32_t written = g_audio_write(handle, ptr + off, len);
    env->ReleaseByteArrayElements(jbuf, ptr, JNI_ABORT);
    return written;
}

static jint JNICALL jni_audio_close(JNIEnv *, jclass, jint handle) {
    return g_audio_close(handle);
}

static void JNICALL jni_sleep_ms(JNIEnv *, jclass, jint ms) {
    g_sleep_ms(ms);
}

static jint JNICALL jni_get_frames(JNIEnv *, jclass) {
    int32_t f = 0; int64_t ab = 0;
    g_get_stats(&f, &ab);
    return f;
}

static jlong JNICALL jni_get_audio_bytes(JNIEnv *, jclass) {
    int32_t f = 0; int64_t ab = 0;
    g_get_stats(&f, &ab);
    return ab;
}

static jint JNICALL jni_get_metrics(JNIEnv *env, jclass, jlongArray jout6) {
    if (!g_get_metrics || !jout6 || env->GetArrayLength(jout6) < 6) return -1;
    int64_t m[6] = { 0, 0, 0, 0, 0, 0 };
    int32_t rc = g_get_metrics(m);
    if (rc == 0) {
        jlong jm[6];
        for (int i = 0; i < 6; i++) jm[i] = static_cast<jlong>(m[i]);
        env->SetLongArrayRegion(jout6, 0, 6, jm);
    }
    return rc;
}

static jintArray JNICALL jni_decode_image(JNIEnv *env, jclass, jbyteArray jdata, jintArray jwh) {
    if (!g_decode_image || !g_free_buf || !jdata) return nullptr;
    jsize len = env->GetArrayLength(jdata);
    if (len <= 0) return nullptr;
    jbyte *ptr = env->GetByteArrayElements(jdata, nullptr);
    if (!ptr) return nullptr;
    int32_t w = 0, h = 0;
    uint32_t *px = g_decode_image(reinterpret_cast<const uint8_t *>(ptr), len, &w, &h);
    env->ReleaseByteArrayElements(jdata, ptr, JNI_ABORT);
    if (!px || w <= 0 || h <= 0) { if (px) g_free_buf(px); return nullptr; }
    if (jwh && env->GetArrayLength(jwh) >= 2) {
        jint wh[2] = { w, h };
        env->SetIntArrayRegion(jwh, 0, 2, wh);
    }
    jintArray out = env->NewIntArray(w * h);
    if (out) env->SetIntArrayRegion(out, 0, w * h, reinterpret_cast<const jint *>(px));
    g_free_buf(px);
    return out;
}

static jshortArray JNICALL jni_decode_media(JNIEnv *env, jclass, jstring jpath, jintArray jmeta) {
    if (!g_decode_media || !g_free_buf || !jpath) return nullptr;
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    if (!path) return nullptr;
    int32_t samples = 0, rate = 44100, ch = 2;
    int16_t *pcm = g_decode_media(path, &samples, &rate, &ch);
    env->ReleaseStringUTFChars(jpath, path);
    if (!pcm || samples <= 0) { if (pcm) g_free_buf(pcm); return nullptr; }
    if (jmeta && env->GetArrayLength(jmeta) >= 2) {
        jint meta[2] = { rate, ch };
        env->SetIntArrayRegion(jmeta, 0, 2, meta);
    }
    jshortArray out = env->NewShortArray(samples);
    if (out) env->SetShortArrayRegion(out, 0, samples, pcm);
    g_free_buf(pcm);
    return out;
}

static jint JNICALL jni_draw_text_ttf(JNIEnv *env, jclass, jintArray jfb, jint w, jint h,
                                      jint cl, jint ct, jint cr, jint cb,
                                      jstring jtext, jfloat x, jfloat by, jfloat sz,
                                      jint argb, jboolean bold) {
    if (!g_draw_text_ttf || !jfb || !jtext || w <= 0 || h <= 0) return -1;
    if (static_cast<int64_t>(w) * static_cast<int64_t>(h) > env->GetArrayLength(jfb)) return -1;
    const char *utf = env->GetStringUTFChars(jtext, nullptr);
    if (!utf) return -1;
    jint *fb = env->GetIntArrayElements(jfb, nullptr);
    if (!fb) { env->ReleaseStringUTFChars(jtext, utf); return -1; }
    int32_t clip[4] = { cl, ct, cr, cb };
    int32_t rc = g_draw_text_ttf(reinterpret_cast<uint32_t *>(fb), w, h, clip, utf,
                                 x, by, sz, static_cast<uint32_t>(argb), bold ? 1 : 0);
    env->ReleaseIntArrayElements(jfb, fb, 0);
    env->ReleaseStringUTFChars(jtext, utf);
    return rc;
}

static jfloat JNICALL jni_measure_text_ttf(JNIEnv *env, jclass, jstring jtext, jfloat sz, jboolean bold) {
    if (!g_measure_text_ttf || !jtext) return -1.0f;
    const char *utf = env->GetStringUTFChars(jtext, nullptr);
    if (!utf) return -1.0f;
    float w = g_measure_text_ttf(utf, sz, bold ? 1 : 0);
    env->ReleaseStringUTFChars(jtext, utf);
    return w;
}

static jstring JNICALL jni_get_user_dir(JNIEnv *env, jclass, jstring jkind) {
    if (!g_get_user_dir) return nullptr;
    const char *kind = jkind ? env->GetStringUTFChars(jkind, nullptr) : "";
    char buf[1024] = {0};
    int32_t n = g_get_user_dir(kind ? kind : "", buf, static_cast<int32_t>(sizeof buf));
    if (jkind && kind) env->ReleaseStringUTFChars(jkind, kind);
    return n > 0 ? env->NewStringUTF(buf) : nullptr;
}

static jint JNICALL jni_clipboard_set(JNIEnv *env, jclass, jstring jtext) {
    if (!g_clipboard_set) return -1;
    const char *txt = jtext ? env->GetStringUTFChars(jtext, nullptr) : "";
    int32_t rc = g_clipboard_set(txt ? txt : "");
    if (jtext && txt) env->ReleaseStringUTFChars(jtext, txt);
    return rc;
}

static jstring JNICALL jni_clipboard_get(JNIEnv *env, jclass) {
    if (!g_clipboard_get) return env->NewStringUTF("");
    char buf[4096] = {0};
    int32_t n = g_clipboard_get(buf, static_cast<int32_t>(sizeof buf));
    return env->NewStringUTF(n > 0 ? buf : "");
}

static jint JNICALL jni_audio_rec_open(JNIEnv *, jclass, jint rate, jint ch, jint bits) {
    return g_audio_rec_open ? g_audio_rec_open(rate, ch, bits) : -1;
}

static jint JNICALL jni_audio_rec_read(JNIEnv *env, jclass, jint handle, jbyteArray jbuf, jint off, jint len) {
    if (!g_audio_rec_read || !jbuf || off < 0 || len <= 0) return -1;
    jsize alen = env->GetArrayLength(jbuf);
    if (off >= alen) return 0;
    if (len > alen - off) len = alen - off;
    if (len <= 0) return 0;
    jbyte *ptr = env->GetByteArrayElements(jbuf, nullptr);
    if (!ptr) return -1;
    int32_t n = g_audio_rec_read(handle, ptr + off, len);
    env->ReleaseByteArrayElements(jbuf, ptr, 0);
    return n;
}

static jint JNICALL jni_audio_rec_close(JNIEnv *, jclass, jint handle) {
    return g_audio_rec_close ? g_audio_rec_close(handle) : 0;
}

static jstring JNICALL jni_pick_file(JNIEnv *env, jclass, jstring jmime) {
    if (!g_pick_file) return nullptr;
    const char *mime = jmime ? env->GetStringUTFChars(jmime, nullptr) : "*/*";
    char buf[1024] = {0};
    int32_t n = g_pick_file(mime ? mime : "*/*", buf, static_cast<int32_t>(sizeof buf));
    if (jmime && mime) env->ReleaseStringUTFChars(jmime, mime);
    return n > 0 ? env->NewStringUTF(buf) : nullptr;
}

static jint JNICALL jni_get_location(JNIEnv *env, jclass, jdoubleArray jout) {
    if (!g_get_location || !jout || env->GetArrayLength(jout) < 6) return -1;
    double vals[6] = { 0 };
    int32_t rc = g_get_location(vals);
    if (rc == 0) env->SetDoubleArrayRegion(jout, 0, 6, vals);
    return rc;
}

static jint JNICALL jni_open_url(JNIEnv *env, jclass, jstring jurl) {
    if (!g_open_url || !jurl) return -1;
    const char *u = env->GetStringUTFChars(jurl, nullptr);
    int32_t rc = u ? g_open_url(u) : -1;
    if (u) env->ReleaseStringUTFChars(jurl, u);
    return rc;
}

static jint JNICALL jni_verify_user(JNIEnv *env, jclass, jstring jtitle, jstring jsub) {
    if (!g_verify_user) return 0;
    const char *t = jtitle ? env->GetStringUTFChars(jtitle, nullptr) : nullptr;
    const char *s = jsub ? env->GetStringUTFChars(jsub, nullptr) : nullptr;
    int32_t rc = g_verify_user(t ? t : "", s ? s : "");
    if (t) env->ReleaseStringUTFChars(jtitle, t);
    if (s) env->ReleaseStringUTFChars(jsub, s);
    return rc;
}

static jint JNICALL jni_webview_create(JNIEnv *, jclass, jint x, jint y, jint w, jint h) {
    return g_webview_create ? g_webview_create(x, y, w, h) : 0;
}

static jint JNICALL jni_webview_navigate(JNIEnv *env, jclass, jint handle, jstring jurl) {
    if (!g_webview_navigate || !jurl) return -1;
    const char *u = env->GetStringUTFChars(jurl, nullptr);
    int32_t rc = u ? g_webview_navigate(handle, u) : -1;
    if (u) env->ReleaseStringUTFChars(jurl, u);
    return rc;
}

static jint JNICALL jni_webview_load_html(JNIEnv *env, jclass, jint handle, jstring jhtml) {
    if (!g_webview_load_html || !jhtml) return -1;
    const char *h = env->GetStringUTFChars(jhtml, nullptr);
    int32_t rc = h ? g_webview_load_html(handle, h) : -1;
    if (h) env->ReleaseStringUTFChars(jhtml, h);
    return rc;
}

static jint JNICALL jni_webview_eval_js(JNIEnv *env, jclass, jint handle, jstring jscript) {
    if (!g_webview_eval_js || !jscript) return -1;
    const char *s = env->GetStringUTFChars(jscript, nullptr);
    int32_t rc = s ? g_webview_eval_js(handle, s) : -1;
    if (s) env->ReleaseStringUTFChars(jscript, s);
    return rc;
}

static jint JNICALL jni_webview_set_bounds(JNIEnv *, jclass, jint handle, jint x, jint y, jint w, jint h, jboolean vis) {
    return g_webview_set_bounds ? g_webview_set_bounds(handle, x, y, w, h, vis ? 1 : 0) : -1;
}

static jint JNICALL jni_webview_go_back(JNIEnv *, jclass, jint handle) {
    return g_webview_go_back ? g_webview_go_back(handle) : -1;
}

static jint JNICALL jni_webview_go_forward(JNIEnv *, jclass, jint handle) {
    return g_webview_go_forward ? g_webview_go_forward(handle) : -1;
}

static jint JNICALL jni_webview_reload(JNIEnv *, jclass, jint handle) {
    return g_webview_reload ? g_webview_reload(handle) : -1;
}

static jint JNICALL jni_webview_destroy(JNIEnv *, jclass, jint handle) {
    return g_webview_destroy ? g_webview_destroy(handle) : 0;
}

/* ---------- V2 Phase 5: Streaming Media, Notifications, WebView2 JS/URL/Profile ---------- */
static jint JNICALL jni_media_open(JNIEnv *env, jclass, jstring jpath, jintArray jmeta4) {
    if (!g_media_open || !jpath) return -1;
    const char *p = env->GetStringUTFChars(jpath, nullptr);
    if (!p) return -1;
    int32_t meta[4] = { 0, 0, 0, 16 };
    int32_t hnd = g_media_open(p, meta);
    env->ReleaseStringUTFChars(jpath, p);
    if (hnd > 0 && jmeta4 && env->GetArrayLength(jmeta4) >= 4) {
        jint jmeta[4] = { meta[0], meta[1], meta[2], meta[3] };
        env->SetIntArrayRegion(jmeta4, 0, 4, jmeta);
    }
    return hnd;
}

static jint JNICALL jni_media_read(JNIEnv *env, jclass, jint handle, jshortArray jout,
                                   jint offset, jint maxSamples) {
    if (!g_media_read || !jout || offset < 0 || maxSamples <= 0) return -1;
    jsize alen = env->GetArrayLength(jout);
    if (offset >= alen) return 0;
    if (maxSamples > alen - offset) maxSamples = alen - offset;
    if (maxSamples <= 0) return 0;
    jshort *ptr = env->GetShortArrayElements(jout, nullptr);
    if (!ptr) return -1;
    int32_t n = g_media_read(handle, ptr + offset, maxSamples);
    env->ReleaseShortArrayElements(jout, ptr, n > 0 ? 0 : JNI_ABORT);
    return n;
}

static jint JNICALL jni_media_seek(JNIEnv *, jclass, jint handle, jlong posMs) {
    return g_media_seek ? g_media_seek(handle, static_cast<int64_t>(posMs)) : -1;
}

static jint JNICALL jni_media_close(JNIEnv *, jclass, jint handle) {
    return g_media_close ? g_media_close(handle) : 0;
}

static jint JNICALL jni_notify_show(JNIEnv *env, jclass, jint id, jstring jtitle, jstring jtext) {
    if (!g_notify_show) return 0;
    const char *t = jtitle ? env->GetStringUTFChars(jtitle, nullptr) : nullptr;
    const char *s = jtext ? env->GetStringUTFChars(jtext, nullptr) : nullptr;
    int32_t rc = g_notify_show(id, t ? t : "", s ? s : "");
    if (t) env->ReleaseStringUTFChars(jtitle, t);
    if (s) env->ReleaseStringUTFChars(jtext, s);
    return rc;
}

static jint JNICALL jni_notify_cancel(JNIEnv *, jclass, jint id) {
    return g_notify_cancel ? g_notify_cancel(id) : 0;
}

static jint JNICALL jni_webview_poll_js(JNIEnv *env, jclass, jint evalId, jobjectArray jout1) {
    if (!g_webview_poll_js) return -1;
    std::vector<char> buf(32768, '\0');
    int32_t rc = g_webview_poll_js(evalId, buf.data(), static_cast<int32_t>(buf.size()));
    if (rc == 1 && jout1 && env->GetArrayLength(jout1) >= 1) {
        jstring jres = env->NewStringUTF(buf.data());
        env->SetObjectArrayElement(jout1, 0, jres);
        if (jres) env->DeleteLocalRef(jres);
    }
    return rc;
}

static jstring JNICALL jni_webview_get_url(JNIEnv *env, jclass, jint handle) {
    if (!g_webview_get_url) return nullptr;
    char buf[4096] = { 0 };
    int32_t n = g_webview_get_url(handle, buf, static_cast<int32_t>(sizeof(buf)));
    return n > 0 ? env->NewStringUTF(buf) : nullptr;
}

static jstring JNICALL jni_webview_get_user_data_dir(JNIEnv *env, jclass) {
    if (!g_webview_get_user_data_dir) return nullptr;
    char buf[1024] = { 0 };
    int32_t n = g_webview_get_user_data_dir(buf, static_cast<int32_t>(sizeof(buf)));
    return n > 0 ? env->NewStringUTF(buf) : nullptr;
}

/* ---------- V2 Phase 4: Modular 2D Graphics & Typography JNI bindings ---------- */
static jint JNICALL jni_gfx_init(JNIEnv *, jclass, jint w, jint h) {
    return g_gfx_init ? g_gfx_init(w, h) : 0;
}

static jint JNICALL jni_gfx_resize(JNIEnv *, jclass, jint w, jint h) {
    return g_gfx_resize ? g_gfx_resize(w, h) : -1;
}

static jstring JNICALL jni_gfx_get_backend_name(JNIEnv *env, jclass) {
    char buf[64] = "software";
    if (g_gfx_get_backend_name) {
        g_gfx_get_backend_name(buf, static_cast<int32_t>(sizeof(buf)));
    }
    return env->NewStringUTF(buf);
}

static jint JNICALL jni_gfx_register_font(JNIEnv *env, jclass, jstring jalias, jbyteArray jbytes) {
    if (!g_gfx_register_font || !jalias || !jbytes) return -1;
    jsize len = env->GetArrayLength(jbytes);
    if (len < 12) return -1;
    const char *alias = env->GetStringUTFChars(jalias, nullptr);
    if (!alias) return -1;
    jbyte *ptr = env->GetByteArrayElements(jbytes, nullptr);
    int32_t rc = -1;
    if (ptr) {
        rc = g_gfx_register_font(alias, reinterpret_cast<const uint8_t *>(ptr), static_cast<int32_t>(len));
        env->ReleaseByteArrayElements(jbytes, ptr, JNI_ABORT);
    }
    env->ReleaseStringUTFChars(jalias, alias);
    return rc;
}

static jint JNICALL jni_gfx_upload_texture(JNIEnv *env, jclass, jint texId, jint gen,
                                           jint w, jint h, jintArray jpixels) {
    if (!g_gfx_upload_texture || !jpixels || w <= 0 || h <= 0) return -1;
    jsize len = env->GetArrayLength(jpixels);
    if (static_cast<int64_t>(len) < static_cast<int64_t>(w) * static_cast<int64_t>(h)) return -1;
    jint *ptr = env->GetIntArrayElements(jpixels, nullptr);
    if (!ptr) return -1;
    int32_t rc = g_gfx_upload_texture(texId, gen, w, h, reinterpret_cast<const uint32_t *>(ptr));
    env->ReleaseIntArrayElements(jpixels, ptr, JNI_ABORT);
    return rc;
}

static void JNICALL jni_gfx_destroy_texture(JNIEnv *, jclass, jint texId) {
    if (g_gfx_destroy_texture) g_gfx_destroy_texture(texId);
}

static jfloat JNICALL jni_gfx_measure_text(JNIEnv *env, jclass, jstring jtext, jstring jfamily,
                                           jfloat pxSize, jint weight, jboolean italic, jfloatArray jmetrics4) {
    if (!g_gfx_measure_text || !jtext) return -1.0f;
    const char *txt = env->GetStringUTFChars(jtext, nullptr);
    if (!txt) return -1.0f;
    const char *fam = jfamily ? env->GetStringUTFChars(jfamily, nullptr) : nullptr;
    float m4[4] = { 0.0f, 0.0f, 0.0f, 0.0f };
    float w = g_gfx_measure_text(txt, fam, pxSize, weight, italic ? 1 : 0, jmetrics4 ? m4 : nullptr);
    if (jmetrics4 && w >= 0.0f && env->GetArrayLength(jmetrics4) >= 4) {
        env->SetFloatArrayRegion(jmetrics4, 0, 4, m4);
    }
    if (jfamily && fam) env->ReleaseStringUTFChars(jfamily, fam);
    env->ReleaseStringUTFChars(jtext, txt);
    return w;
}

static jint JNICALL jni_gfx_submit_frame(JNIEnv *env, jclass,
                                         jintArray jops, jint nops,
                                         jfloatArray jfloats, jint nfloats,
                                         jobjectArray jstrings, jint nstrings,
                                         jint width, jint height) {
    if (!g_gfx_submit_frame || nops < 0 || nfloats < 0 || nstrings < 0) return -1;
    if (nops > 0 && (!jops || env->GetArrayLength(jops) < nops)) return -1;
    if (nfloats > 0 && (!jfloats || env->GetArrayLength(jfloats) < nfloats)) return -1;
    if (nstrings > 0 && (!jstrings || env->GetArrayLength(jstrings) < nstrings)) return -1;

    jint *ops_ptr = (nops > 0) ? env->GetIntArrayElements(jops, nullptr) : nullptr;
    jfloat *flt_ptr = (nfloats > 0) ? env->GetFloatArrayElements(jfloats, nullptr) : nullptr;
    if ((nops > 0 && !ops_ptr) || (nfloats > 0 && !flt_ptr)) {
        if (ops_ptr) env->ReleaseIntArrayElements(jops, ops_ptr, JNI_ABORT);
        if (flt_ptr) env->ReleaseFloatArrayElements(jfloats, flt_ptr, JNI_ABORT);
        return -1;
    }

    std::vector<std::string> str_storage;
    std::vector<const char *> str_ptrs;
    if (nstrings > 0) {
        str_storage.reserve(static_cast<size_t>(nstrings));
        str_ptrs.reserve(static_cast<size_t>(nstrings));
        for (jint i = 0; i < nstrings; i++) {
            jstring js = static_cast<jstring>(env->GetObjectArrayElement(jstrings, i));
            if (js) {
                const char *utf = env->GetStringUTFChars(js, nullptr);
                str_storage.emplace_back(utf ? utf : "");
                if (utf) env->ReleaseStringUTFChars(js, utf);
                env->DeleteLocalRef(js);
            } else {
                str_storage.emplace_back("");
            }
        }
        for (const auto &s : str_storage) str_ptrs.push_back(s.c_str());
    }

    int32_t rc = g_gfx_submit_frame(
        reinterpret_cast<const int32_t *>(ops_ptr), nops,
        flt_ptr, nfloats,
        str_ptrs.empty() ? nullptr : str_ptrs.data(), nstrings,
        width, height);

    if (flt_ptr) env->ReleaseFloatArrayElements(jfloats, flt_ptr, JNI_ABORT);
    if (ops_ptr) env->ReleaseIntArrayElements(jops, ops_ptr, JNI_ABORT);
    return rc;
}

/* ---------- OpenGL ES 2.0 JNI bindings (com.afw.AfwGles) ---------- */
static jint JNICALL jni_gles_create_surface(JNIEnv *, jclass, jint w, jint h) {
    return g_gles_create_surface ? g_gles_create_surface(w, h) : -1;
}
static jint JNICALL jni_gles_resize_surface(JNIEnv *, jclass, jint ctx, jint w, jint h) {
    return g_gles_resize_surface ? g_gles_resize_surface(ctx, w, h) : -1;
}
static jint JNICALL jni_gles_destroy_surface(JNIEnv *, jclass, jint ctx) {
    return g_gles_destroy_surface ? g_gles_destroy_surface(ctx) : -1;
}
static jint JNICALL jni_gles_make_current(JNIEnv *, jclass, jint ctx) {
    return g_gles_make_current ? g_gles_make_current(ctx) : -1;
}
static jint JNICALL jni_gles_read_argb(JNIEnv *env, jclass, jint ctx, jintArray jout) {
    if (!g_gles_read_argb || !jout) return -1;
    jsize len = env->GetArrayLength(jout);
    jint *ptr = env->GetIntArrayElements(jout, nullptr);
    if (!ptr) return -1;
    int32_t n = g_gles_read_argb(ctx, reinterpret_cast<uint32_t *>(ptr), len);
    env->ReleaseIntArrayElements(jout, ptr, 0);
    return n;
}
static void JNICALL jni_gles_viewport(JNIEnv *, jclass, jint x, jint y, jint w, jint h) {
    if (g_gles_viewport) g_gles_viewport(x, y, w, h);
}
static void JNICALL jni_gles_clear_color(JNIEnv *, jclass, jfloat r, jfloat g, jfloat b, jfloat a) {
    if (g_gles_clear_color) g_gles_clear_color(r, g, b, a);
}
static void JNICALL jni_gles_clear(JNIEnv *, jclass, jint mask) {
    if (g_gles_clear) g_gles_clear(static_cast<uint32_t>(mask));
}
static void JNICALL jni_gles_enable(JNIEnv *, jclass, jint cap) {
    if (g_gles_enable) g_gles_enable(static_cast<uint32_t>(cap));
}
static void JNICALL jni_gles_disable(JNIEnv *, jclass, jint cap) {
    if (g_gles_disable) g_gles_disable(static_cast<uint32_t>(cap));
}
static jint JNICALL jni_gles_create_shader(JNIEnv *, jclass, jint type) {
    return g_gles_create_shader ? static_cast<jint>(g_gles_create_shader(static_cast<uint32_t>(type))) : 0;
}
static void JNICALL jni_gles_shader_source(JNIEnv *env, jclass, jint sh, jstring jsrc) {
    if (!g_gles_shader_source || !jsrc) return;
    const char *s = env->GetStringUTFChars(jsrc, nullptr);
    if (s) { g_gles_shader_source(static_cast<uint32_t>(sh), s); env->ReleaseStringUTFChars(jsrc, s); }
}
static void JNICALL jni_gles_compile_shader(JNIEnv *, jclass, jint sh) {
    if (g_gles_compile_shader) g_gles_compile_shader(static_cast<uint32_t>(sh));
}
static jint JNICALL jni_gles_create_program(JNIEnv *, jclass) {
    return g_gles_create_program ? static_cast<jint>(g_gles_create_program()) : 0;
}
static void JNICALL jni_gles_attach_shader(JNIEnv *, jclass, jint prog, jint sh) {
    if (g_gles_attach_shader) g_gles_attach_shader(static_cast<uint32_t>(prog), static_cast<uint32_t>(sh));
}
static void JNICALL jni_gles_link_program(JNIEnv *, jclass, jint prog) {
    if (g_gles_link_program) g_gles_link_program(static_cast<uint32_t>(prog));
}
static void JNICALL jni_gles_use_program(JNIEnv *, jclass, jint prog) {
    if (g_gles_use_program) g_gles_use_program(static_cast<uint32_t>(prog));
}
static jint JNICALL jni_gles_get_attrib_loc(JNIEnv *env, jclass, jint prog, jstring jname) {
    if (!g_gles_get_attrib_loc || !jname) return -1;
    const char *s = env->GetStringUTFChars(jname, nullptr);
    int32_t r = s ? g_gles_get_attrib_loc(static_cast<uint32_t>(prog), s) : -1;
    if (s) env->ReleaseStringUTFChars(jname, s);
    return r;
}
static jint JNICALL jni_gles_get_uniform_loc(JNIEnv *env, jclass, jint prog, jstring jname) {
    if (!g_gles_get_uniform_loc || !jname) return -1;
    const char *s = env->GetStringUTFChars(jname, nullptr);
    int32_t r = s ? g_gles_get_uniform_loc(static_cast<uint32_t>(prog), s) : -1;
    if (s) env->ReleaseStringUTFChars(jname, s);
    return r;
}
static void JNICALL jni_gles_uniform4f(JNIEnv *, jclass, jint loc, jfloat x, jfloat y, jfloat z, jfloat w) {
    if (g_gles_uniform4f) g_gles_uniform4f(loc, x, y, z, w);
}
static void JNICALL jni_gles_uniform_mat4fv(JNIEnv *env, jclass, jint loc, jint count, jboolean transp, jfloatArray jm, jint off) {
    if (!g_gles_uniform_mat4fv || !jm) return;
    jsize len = env->GetArrayLength(jm);
    if (off < 0 || len < 16 || off > len - 16) return;
    jfloat *ptr = env->GetFloatArrayElements(jm, nullptr);
    if (!ptr) return;
    g_gles_uniform_mat4fv(loc, count, transp ? 1 : 0, ptr + off);
    env->ReleaseFloatArrayElements(jm, ptr, JNI_ABORT);
}
static jint JNICALL jni_gles_gen_buffer(JNIEnv *, jclass) {
    return g_gles_gen_buffer ? static_cast<jint>(g_gles_gen_buffer()) : 0;
}
static void JNICALL jni_gles_bind_buffer(JNIEnv *, jclass, jint target, jint buf) {
    if (g_gles_bind_buffer) g_gles_bind_buffer(static_cast<uint32_t>(target), static_cast<uint32_t>(buf));
}
static void JNICALL jni_gles_buffer_data_floats(JNIEnv *env, jclass, jint target, jfloatArray jdata, jint count) {
    if (!g_gles_buffer_data || !jdata || count <= 0) return;
    jsize len = env->GetArrayLength(jdata);
    if (count > len) count = len;
    if (count > (64 * 1024 * 1024) / static_cast<int32_t>(sizeof(float))) return;
    jfloat *ptr = env->GetFloatArrayElements(jdata, nullptr);
    if (!ptr) return;
    g_gles_buffer_data(static_cast<uint32_t>(target), count * static_cast<int32_t>(sizeof(float)), ptr);
    env->ReleaseFloatArrayElements(jdata, ptr, JNI_ABORT);
}
static jint JNICALL jni_gles_gen_texture(JNIEnv *, jclass) {
    return g_gles_gen_texture ? static_cast<jint>(g_gles_gen_texture()) : 0;
}
static void JNICALL jni_gles_bind_texture(JNIEnv *, jclass, jint target, jint tex) {
    if (g_gles_bind_texture) g_gles_bind_texture(static_cast<uint32_t>(target), static_cast<uint32_t>(tex));
}
static void JNICALL jni_gles_tex_image_2d(JNIEnv *env, jclass, jint target, jint w, jint h, jbyteArray jrgba) {
    if (!g_gles_tex_image_2d || w <= 0 || h <= 0) return;
    if (!jrgba) { g_gles_tex_image_2d(static_cast<uint32_t>(target), w, h, nullptr); return; }
    jsize len = env->GetArrayLength(jrgba);
    if (static_cast<int64_t>(len) < static_cast<int64_t>(w) * static_cast<int64_t>(h) * 4) return;
    jbyte *ptr = env->GetByteArrayElements(jrgba, nullptr);
    if (!ptr) return;
    g_gles_tex_image_2d(static_cast<uint32_t>(target), w, h, reinterpret_cast<const uint8_t *>(ptr));
    env->ReleaseByteArrayElements(jrgba, ptr, JNI_ABORT);
}
static void JNICALL jni_gles_vertex_attrib_ptr(JNIEnv *, jclass, jint idx, jint size, jint type, jint stride, jint offBytes) {
    if (g_gles_vertex_attrib_ptr) {
        g_gles_vertex_attrib_ptr(static_cast<uint32_t>(idx), size, static_cast<uint32_t>(type),
                                 stride, reinterpret_cast<const void *>(static_cast<uintptr_t>(offBytes)));
    }
}
static void JNICALL jni_gles_enable_va(JNIEnv *, jclass, jint idx) {
    if (g_gles_enable_va) g_gles_enable_va(static_cast<uint32_t>(idx));
}
static void JNICALL jni_gles_disable_va(JNIEnv *, jclass, jint idx) {
    if (g_gles_disable_va) g_gles_disable_va(static_cast<uint32_t>(idx));
}
static void JNICALL jni_gles_draw_arrays(JNIEnv *, jclass, jint mode, jint first, jint count) {
    if (g_gles_draw_arrays) g_gles_draw_arrays(static_cast<uint32_t>(mode), first, count);
}
static jint JNICALL jni_gles_get_error(JNIEnv *, jclass) {
    return g_gles_get_error ? static_cast<jint>(g_gles_get_error()) : 0;
}

/* ---------- In-Process ARM64 (arm64-v8a) JNI Bridge (com.afw.AfwArm64) ---------- */
static uint64_t arm64_jni_dispatch_impl(int32_t slot, const uint64_t *xargs, void *ud, bool *supported) {
    JNIEnv *env = static_cast<JNIEnv *>(ud);
    *supported = false;
    if (!env || !xargs) return 0;
    *supported = true;
    using JniTable = std::remove_const_t<std::remove_pointer_t<decltype(env->functions)>>;
    constexpr int32_t kGetVersion              = static_cast<int32_t>(offsetof(JniTable, GetVersion) / sizeof(void *));
    constexpr int32_t kNewStringUTF            = static_cast<int32_t>(offsetof(JniTable, NewStringUTF) / sizeof(void *));
    constexpr int32_t kGetStringUTFLength      = static_cast<int32_t>(offsetof(JniTable, GetStringUTFLength) / sizeof(void *));
    constexpr int32_t kGetStringUTFChars       = static_cast<int32_t>(offsetof(JniTable, GetStringUTFChars) / sizeof(void *));
    constexpr int32_t kReleaseStringUTFChars   = static_cast<int32_t>(offsetof(JniTable, ReleaseStringUTFChars) / sizeof(void *));
    constexpr int32_t kGetArrayLength          = static_cast<int32_t>(offsetof(JniTable, GetArrayLength) / sizeof(void *));
    constexpr int32_t kNewIntArray             = static_cast<int32_t>(offsetof(JniTable, NewIntArray) / sizeof(void *));
    constexpr int32_t kGetShortArrayElements   = static_cast<int32_t>(offsetof(JniTable, GetShortArrayElements) / sizeof(void *));
    constexpr int32_t kGetIntArrayElements     = static_cast<int32_t>(offsetof(JniTable, GetIntArrayElements) / sizeof(void *));
    constexpr int32_t kReleaseShortArrayElems  = static_cast<int32_t>(offsetof(JniTable, ReleaseShortArrayElements) / sizeof(void *));
    constexpr int32_t kReleaseIntArrayElems    = static_cast<int32_t>(offsetof(JniTable, ReleaseIntArrayElements) / sizeof(void *));
    constexpr int32_t kSetIntArrayRegion       = static_cast<int32_t>(offsetof(JniTable, SetIntArrayRegion) / sizeof(void *));

    if (slot == kGetVersion) {
        return static_cast<uint64_t>(env->GetVersion());
    } else if (slot == kNewStringUTF) {
        const char *utf = reinterpret_cast<const char *>(static_cast<uintptr_t>(xargs[1]));
        jstring s = env->NewStringUTF(utf ? utf : "");
        return static_cast<uint64_t>(reinterpret_cast<uintptr_t>(s));
    } else if (slot == kGetStringUTFLength) {
        jstring s = reinterpret_cast<jstring>(static_cast<uintptr_t>(xargs[1]));
        return s ? static_cast<uint64_t>(env->GetStringUTFLength(s)) : 0;
    } else if (slot == kGetStringUTFChars) {
        jstring s = reinterpret_cast<jstring>(static_cast<uintptr_t>(xargs[1]));
        jboolean *isCopy = reinterpret_cast<jboolean *>(static_cast<uintptr_t>(xargs[2]));
        if (!s) return 0;
        const char *p = env->GetStringUTFChars(s, isCopy);
        return static_cast<uint64_t>(reinterpret_cast<uintptr_t>(p));
    } else if (slot == kReleaseStringUTFChars) {
        jstring s = reinterpret_cast<jstring>(static_cast<uintptr_t>(xargs[1]));
        const char *p = reinterpret_cast<const char *>(static_cast<uintptr_t>(xargs[2]));
        if (s && p) env->ReleaseStringUTFChars(s, p);
        return 0;
    } else if (slot == kGetArrayLength) {
        jarray a = reinterpret_cast<jarray>(static_cast<uintptr_t>(xargs[1]));
        return a ? static_cast<uint64_t>(env->GetArrayLength(a)) : 0;
    } else if (slot == kNewIntArray) {
        jintArray a = env->NewIntArray(static_cast<jsize>(xargs[1]));
        return static_cast<uint64_t>(reinterpret_cast<uintptr_t>(a));
    } else if (slot == kGetShortArrayElements) {
        jshortArray a = reinterpret_cast<jshortArray>(static_cast<uintptr_t>(xargs[1]));
        jboolean *isCopy = reinterpret_cast<jboolean *>(static_cast<uintptr_t>(xargs[2]));
        return a ? static_cast<uint64_t>(reinterpret_cast<uintptr_t>(env->GetShortArrayElements(a, isCopy))) : 0;
    } else if (slot == kGetIntArrayElements) {
        jintArray a = reinterpret_cast<jintArray>(static_cast<uintptr_t>(xargs[1]));
        jboolean *isCopy = reinterpret_cast<jboolean *>(static_cast<uintptr_t>(xargs[2]));
        return a ? static_cast<uint64_t>(reinterpret_cast<uintptr_t>(env->GetIntArrayElements(a, isCopy))) : 0;
    } else if (slot == kReleaseShortArrayElems) {
        jshortArray a = reinterpret_cast<jshortArray>(static_cast<uintptr_t>(xargs[1]));
        jshort *elems = reinterpret_cast<jshort *>(static_cast<uintptr_t>(xargs[2]));
        if (a && elems) env->ReleaseShortArrayElements(a, elems, static_cast<jint>(xargs[3]));
        return 0;
    } else if (slot == kReleaseIntArrayElems) {
        jintArray a = reinterpret_cast<jintArray>(static_cast<uintptr_t>(xargs[1]));
        jint *elems = reinterpret_cast<jint *>(static_cast<uintptr_t>(xargs[2]));
        if (a && elems) env->ReleaseIntArrayElements(a, elems, static_cast<jint>(xargs[3]));
        return 0;
    } else if (slot == kSetIntArrayRegion) {
        jintArray a = reinterpret_cast<jintArray>(static_cast<uintptr_t>(xargs[1]));
        const jint *buf = reinterpret_cast<const jint *>(static_cast<uintptr_t>(xargs[4]));
        if (a && buf) env->SetIntArrayRegion(a, static_cast<jsize>(xargs[2]), static_cast<jsize>(xargs[3]), buf);
        return 0;
    }
    *supported = false;
    return 0;
}

static uint64_t arm64_jni_dispatch(int32_t slot, const uint64_t *xargs, const double *, void *ud) {
    bool supported;
    return arm64_jni_dispatch_impl(slot, xargs, ud, &supported);
}

/* Reuse the existing supported JNI slots, but fail explicitly on unknown
 * calls on the new path instead of manufacturing a successful zero result. */
static int32_t arm64_jni_raw_dispatch(int32_t slot, const afw_arm64_call_args *frame,
                                      afw_arm64_call_result *result, void *ud) {
    bool supported;
    result->x[0] = arm64_jni_dispatch_impl(slot, frame->x, ud, &supported);
    return supported ? 0 : -1;
}

static void arm64_throw(JNIEnv *env, const char *type, const char *message) {
    if (env->ExceptionCheck()) return;
    jclass cls = env->FindClass(type);
    if (cls) {
        env->ThrowNew(cls, message);
        env->DeleteLocalRef(cls);
    }
}

static jlong arm64_primitive_bits(char kind, const afw_arm64_call_result &result) {
    uint64_t bits = 0;
    switch (kind) {
    case 'V': break;
    case 'Z': case 'B': bits = result.x[0] & UINT64_C(0xff); break;
    case 'C': case 'S': bits = result.x[0] & UINT64_C(0xffff); break;
    case 'I': bits = result.x[0] & UINT64_C(0xffffffff); break;
    case 'J': bits = result.x[0]; break;
    case 'F': bits = result.v[0][0] & UINT64_C(0xffffffff); break;
    case 'D': bits = result.v[0][0]; break;
    default: return 0;
    }
    jlong out;
    std::memcpy(&out, &bits, sizeof out);
    return out;
}

/* Explicit, static primitive-only calls. Do not accept raw numeric object
 * references from Java: reference arguments need a dedicated JNI bridge. */
static jlong JNICALL jni_arm64_call_primitive(JNIEnv *env, jclass, jint handle,
                                              jstring jsym, jstring jdesc,
                                              jclass receiver, jlongArray jvalues) {
    if (!g_arm64_sym || !g_arm64_exec_raw || !g_arm64_pack_jni_args) {
        arm64_throw(env, "java/lang/UnsupportedOperationException", "ARM64 raw bridge unavailable");
        return 0;
    }
    if (!jsym || !jdesc || !receiver || !jvalues) {
        arm64_throw(env, "java/lang/IllegalArgumentException", "Missing ARM64 call argument");
        return 0;
    }
    jsize count = env->GetArrayLength(jvalues);
    if (count < 0 || count > 255) {
        arm64_throw(env, "java/lang/IllegalArgumentException", "Too many ARM64 arguments");
        return 0;
    }
    jlong java_values[255] = {};
    uint64_t values[255] = {}, spill[255] = {};
    if (count) env->GetLongArrayRegion(jvalues, 0, count, java_values);
    if (env->ExceptionCheck()) return 0;
    std::memcpy(values, java_values, static_cast<size_t>(count) * sizeof(jlong));
    const char *desc = env->GetStringUTFChars(jdesc, nullptr);
    if (!desc) return 0;
    bool scalar = std::strspn(desc, "()VZBCSIJFD") == std::strlen(desc);
    afw_arm64_call_args args{};
    afw_arm64_call_result result{};
    char kind = 0;
    int rc = scalar ? g_arm64_pack_jni_args(desc,
        static_cast<uint64_t>(reinterpret_cast<uintptr_t>(receiver)), values,
        static_cast<size_t>(count), spill, 255, &args, &kind) : -1;
    env->ReleaseStringUTFChars(jdesc, desc);
    if (rc != 0) {
        arm64_throw(env, "java/lang/IllegalArgumentException", "Invalid primitive JNI signature or arguments");
        return 0;
    }
    const char *sym = env->GetStringUTFChars(jsym, nullptr);
    if (!sym) return 0;
    uint64_t addr = g_arm64_sym(handle, sym);
    env->ReleaseStringUTFChars(jsym, sym);
    if (!addr) {
        arm64_throw(env, "java/lang/UnsatisfiedLinkError", "ARM64 symbol not found");
        return 0;
    }
    rc = g_arm64_exec_raw(addr, &args, arm64_jni_raw_dispatch, env, &result);
    if (env->ExceptionCheck()) return 0;
    if (rc != 0) {
        arm64_throw(env, "java/lang/IllegalStateException", "ARM64 execution failed");
        return 0;
    }
    return arm64_primitive_bits(kind, result);
}

/* Scope reference handles to a single explicit call. This is not a guest
 * memory sandbox: the native code itself must still be trusted. */
struct Arm64MethodEntry {
    jmethodID id;
    jclass owner;
    size_t argument_count;
    char return_kind;
    bool is_static;
    bool is_constructor;
    bool reference_args[255];
    char argument_kinds[255];
    jobjectArray parameter_types;
};

struct Arm64FieldEntry {
    jfieldID id;
    jclass owner;
    jclass reference_type;
    char kind;
    bool is_static;
};

struct Arm64NativeSpec {
    std::string name, descriptor;
    uint64_t target;
    Arm64MethodEntry signature;
    jclass return_type;
};

struct Arm64NativeBatch {
    jclass owner;
    std::vector<Arm64NativeSpec> methods;
};

/* Serialize native bitmap leases across invocations; Java-side mutation
 * is detected on unlock via generation and backing-array identity. */
static std::mutex g_arm64_bitmap_mutex;
static jobject g_arm64_bitmap_pins[32] = {};
static jobject arm64_bitmap_pin(JNIEnv *env, jobject bitmap) {
    std::lock_guard<std::mutex> lock(g_arm64_bitmap_mutex);
    jobject *empty = nullptr;
    for (auto &pin : g_arm64_bitmap_pins) {
        if (pin && env->IsSameObject(pin, bitmap)) return nullptr;
        if (!pin && !empty) empty = &pin;
    }
    if (!empty) return nullptr;
    *empty = env->NewGlobalRef(bitmap);
    return *empty;
}
static void arm64_bitmap_unpin(JNIEnv *env, jobject pin) {
    std::lock_guard<std::mutex> lock(g_arm64_bitmap_mutex);
    for (auto &entry : g_arm64_bitmap_pins) {
        if (entry != pin) continue;
        entry = nullptr;
        env->DeleteGlobalRef(pin);
        return;
    }
}

struct Arm64ReferenceCall {
    JNIEnv *env;
    jclass bridge_class;
    jclass declaring_class;
    uint64_t known[512];
    bool deletable[512];
    size_t used;
    struct { uint64_t token; jobject pin; } globals[512];
    size_t global_count;
    bool initializing;
    jint library_handle;
    std::vector<Arm64NativeBatch> registration_batches;
    size_t registration_total;
    bool named_exports;
    // Copy-based primitive array leases scoped to this guest invocation.
    // One shared slot and byte budget across all eight primitive kinds.
    struct ArrayLease { jarray array; void *buffer; jsize length; size_t bytes; char kind; bool critical; };
    ArrayLease array_leases[128] = {};
    struct StringLease { jstring string; void *buffer; size_t bytes; char kind; };
    StringLease string_leases[128] = {};
    // Retain Java-owned direct storage through the current invocation.
    jobject direct_buffer_pins[128] = {};
    struct BitmapLease {
        jobject bitmap; // global pin owned by registry until unlock/cleanup
        jintArray array;
        uint32_t info[5];
        jint generation;
        jint *argb;
        uint8_t *rgba;
        size_t count;
        size_t bytes;
    };
    BitmapLease bitmap_leases[8] = {};
    ~Arm64ReferenceCall() {
        for (auto &lease : array_leases) {
            if (lease.array) env->DeleteLocalRef(lease.array);
            std::free(lease.buffer);
        }
        for (auto &lease : string_leases) {
            if (lease.string) env->DeleteLocalRef(lease.string);
            std::free(lease.buffer);
        }
        for (auto pin : direct_buffer_pins) if (pin) env->DeleteLocalRef(pin);
        for (auto &lease : bitmap_leases) {
            if (lease.array) env->DeleteLocalRef(lease.array);
            if (lease.bitmap) arm64_bitmap_unpin(env, lease.bitmap);
            std::free(lease.argb);
            std::free(lease.rgba);
        }
    }
};

/* VM-wide strong references use opaque, never-recycled guest tokens.
 * Pin a local copy under the registry lock before use so a concurrent
 * DeleteGlobalRef cannot free an ART handle currently in a callback.
 * Tokens are not pointers and must never be passed directly to ART. */
static constexpr uint64_t kArm64GlobalTag = UINT64_C(0xaf64000000000000);
static constexpr uint64_t kArm64GlobalMask = UINT64_C(0xffff000000000000);
static std::mutex g_arm64_global_lock;
static struct { uint64_t token; jobject ref; const Arm64ReferenceCall *init_owner; } g_arm64_globals[512];
static uint64_t g_arm64_global_next = 1;

static bool arm64_global_token(uint64_t bits) {
    return (bits & kArm64GlobalMask) == kArm64GlobalTag;
}

static bool arm64_new_global(Arm64ReferenceCall *ctx, jobject obj, uint64_t *out) {
    *out = 0;
    if (!obj) return true;
    std::lock_guard<std::mutex> lock(g_arm64_global_lock);
    for (auto &entry : g_arm64_globals) {
        if (entry.token) continue;
        if (g_arm64_global_next > ~kArm64GlobalMask) return false;
        jobject ref = ctx->env->NewGlobalRef(obj);
        if (!ref || ctx->env->ExceptionCheck()) return ctx->env->ExceptionCheck();
        entry.ref = ref;
        entry.init_owner = ctx->initializing ? ctx : nullptr;
        entry.token = kArm64GlobalTag | g_arm64_global_next++;
        *out = entry.token;
        return true;
    }
    return false;
}

static bool arm64_delete_global(JNIEnv *env, uint64_t token) {
    if (!token) return true;
    std::lock_guard<std::mutex> lock(g_arm64_global_lock);
    for (auto &entry : g_arm64_globals) {
        if (entry.token != token) continue;
        env->DeleteGlobalRef(entry.ref);
        entry.ref = nullptr;
        entry.init_owner = nullptr;
        entry.token = 0;
        return true;
    }
    return false;
}

static void arm64_finish_init_globals(Arm64ReferenceCall *ctx, bool success) {
    std::lock_guard<std::mutex> lock(g_arm64_global_lock);
    for (auto &entry : g_arm64_globals) {
        if (entry.init_owner != ctx) continue;
        entry.init_owner = nullptr;
        if (!success) {
            ctx->env->DeleteGlobalRef(entry.ref);
            entry.ref = nullptr;
            entry.token = 0;
        }
    }
}

static bool arm64_resolve_ref(Arm64ReferenceCall *ctx, uint64_t bits, jobject *out) {
    *out = nullptr;
    if (!bits) return true;
    if (arm64_global_token(bits)) {
        std::lock_guard<std::mutex> lock(g_arm64_global_lock);
        for (const auto &entry : g_arm64_globals) {
            if (entry.token != bits) continue;
            for (size_t i = 0; i < ctx->global_count; ++i) {
                if (ctx->globals[i].token == bits) {
                    *out = ctx->globals[i].pin;
                    return true;
                }
            }
            if (ctx->global_count == sizeof ctx->globals / sizeof ctx->globals[0])
                return false;
            jobject pin = ctx->env->NewLocalRef(entry.ref);
            if (!pin || ctx->env->ExceptionCheck()) return false;
            ctx->globals[ctx->global_count].token = bits;
            ctx->globals[ctx->global_count++].pin = pin;
            *out = pin;
            return true;
        }
        return false;
    }
    for (size_t i = 0; i < ctx->used; ++i) {
        if (ctx->known[i] == bits) {
            *out = reinterpret_cast<jobject>(static_cast<uintptr_t>(bits));
            return true;
        }
    }
    return false;
}

static bool arm64_known_ref(Arm64ReferenceCall *ctx, uint64_t ref) {
    jobject resolved;
    return arm64_resolve_ref(ctx, ref, &resolved);
}

static jobject arm64_object(Arm64ReferenceCall *ctx, uint64_t bits) {
    // The caller has already validated the token and pinned its referent.
    if (arm64_global_token(bits)) {
        for (size_t i = 0; i < ctx->global_count; ++i)
            if (ctx->globals[i].token == bits) return ctx->globals[i].pin;
        return nullptr;
    }
    return reinterpret_cast<jobject>(static_cast<uintptr_t>(bits));
}

static bool arm64_track_ref(Arm64ReferenceCall *ctx, uint64_t ref,
                            bool deletable = false) {
    if (!ref) return true;
    if (arm64_global_token(ref)) return false;
    for (size_t i = 0; i < ctx->used; ++i)
        if (ctx->known[i] == ref) return true;
    if (ctx->used == sizeof ctx->known / sizeof ctx->known[0]) return false;
    ctx->known[ctx->used] = ref;
    ctx->deletable[ctx->used++] = deletable;
    return true;
}

/* Only refs created within the guest call may be explicitly deleted.
 * Keep the initial receiver/arguments live. Cached members now have
 * independent global class roots, so their lookup locals may be deleted.
 * Reject invalid or stale handles rather than handing them to ART. */
static bool arm64_delete_ref(Arm64ReferenceCall *ctx, uint64_t ref) {
    if (!ref) return true;
    for (size_t i = 0; i < ctx->used; ++i) {
        if (ctx->known[i] != ref) continue;
        if (!ctx->deletable[i]) return false;
        ctx->env->DeleteLocalRef(reinterpret_cast<jobject>(static_cast<uintptr_t>(ref)));
        --ctx->used;
        ctx->known[i] = ctx->known[ctx->used];
        ctx->deletable[i] = ctx->deletable[ctx->used];
        return true;
    }
    return false;
}

/* Bootstrap identities are VM-wide. Initialize on the first ARM64
 * type lookup, publish only a complete immutable cache.
 * The launcher owns one VM and exits the process at shutdown; these
 * twelve global references live for that VM's lifetime. Never expose
 * cache handles to guest code or mix them with app class-loader lookup. */
static struct {
    const char *name;
    jclass ref;
} g_arm64_bootstrap[] = {
    {"java/lang/Class", nullptr}, {"java/lang/String", nullptr},
    {"java/lang/Throwable", nullptr}, {"[Ljava/lang/Object;", nullptr},
    {"[Z", nullptr}, {"[B", nullptr}, {"[C", nullptr}, {"[S", nullptr},
    {"[I", nullptr}, {"[J", nullptr}, {"[F", nullptr}, {"[D", nullptr}
};

static bool arm64_init_bootstrap(JNIEnv *env) {
    for (auto &entry : g_arm64_bootstrap) {
        jclass local = env->FindClass(entry.name);
        if (local && !env->ExceptionCheck())
            entry.ref = static_cast<jclass>(env->NewGlobalRef(local));
        if (local) env->DeleteLocalRef(local);
        if (!entry.ref || env->ExceptionCheck()) {
            // Roll back every partial entry; the optional cache must not
            // prevent local lookup. The caller clears/reports the init exception.
            for (auto &old : g_arm64_bootstrap) {
                if (old.ref) env->DeleteGlobalRef(old.ref);
                old.ref = nullptr;
            }
            return false;
        }
    }
    return true;
}

static jclass arm64_bootstrap_class(JNIEnv *env, const char *name, bool *local) {
    // Never consume an exception that belongs to the calling application.
    *local = true;
    if (env->ExceptionCheck()) return nullptr;
    static std::once_flag once;
    std::call_once(once, [env] {
        if (!arm64_init_bootstrap(env)) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            std::fprintf(stderr, "[afw] WARN: ARM64 bootstrap cache unavailable; using local lookup\n");
        } else {
            std::printf("[afw] ARM64 bootstrap cache: 12 classes\n");
        }
    });
    for (const auto &entry : g_arm64_bootstrap) {
        if (entry.ref && std::strcmp(entry.name, name) == 0) {
            *local = false;
            return entry.ref;
        }
    }
    return env->FindClass(name);
}

/* A known local handle can still have the wrong JNI type. */
static bool arm64_ref_is(Arm64ReferenceCall *ctx, uint64_t bits, const char *name) {
    if (!bits || !arm64_known_ref(ctx, bits)) return false;
    bool local = false;
    jclass cls = arm64_bootstrap_class(ctx->env, name, &local);
    if (!cls || ctx->env->ExceptionCheck()) return false;
    bool yes = ctx->env->IsInstanceOf(
        arm64_object(ctx, bits), cls) == JNI_TRUE;
    if (local) ctx->env->DeleteLocalRef(cls);
    return yes && !ctx->env->ExceptionCheck();
}

static bool arm64_ref_is_array(Arm64ReferenceCall *ctx, uint64_t bits) {
    static const char *const types[] = {
        "[Ljava/lang/Object;", "[Z", "[B", "[C", "[S", "[I", "[J", "[F", "[D"
    };
    for (const char *type : types) {
        if (arm64_ref_is(ctx, bits, type)) return true;
        if (ctx->env->ExceptionCheck()) return false;
    }
    return false;
}

/* Parse reference positions separately from scalar register classification.
 * The existing engine packer validates the complete method descriptor.
 * The actual Java Class objects used below come from reflection on the
 * resolved method, not from a potentially unrelated class loader. */
static bool arm64_method_signature(const char *sig, Arm64MethodEntry *entry) {
    if (!sig || *sig != '(') return false;
    const char *p = sig + 1;
    size_t n = 0;
    while (*p && *p != ')') {
        if (n == 255) return false;
        entry->reference_args[n] = *p == '[' || *p == 'L';
        entry->argument_kinds[n] = entry->reference_args[n] ? 'L' : *p;
        ++n;
        while (*p == '[') ++p;
        if (*p == 'L') {
            p = std::strchr(p, ';');
            if (!p) return false;
            ++p;
        } else {
            if (!*p || !std::strchr("ZBCSIJFD", *p)) return false;
            ++p;
        }
    }
    if (*p != ')') return false;
    uint64_t values[255] = {}, spill[255] = {};
    afw_arm64_call_args packed{};
    if (g_arm64_pack_jni_args(sig, 0, values, n, spill, 255, &packed, &entry->return_kind))
        return false;
    entry->argument_count = n;
    return true;
}

/* JNI IDs are not local references. Keep their metadata immutable and
 * VM-wide, rooting the actual lookup class and reflected reference types.
 * Opaque guest tokens distinguish lookup classes even when ART uses the
 * same underlying ID for inherited members. Slots are never recycled.
 * This deliberately pins classes until process exit; no class unloading
 * or unbounded ID growth is supported by this launcher. */
static constexpr size_t kArm64MemberLimit = 1024;
static constexpr uint64_t kArm64MethodTag = UINT64_C(0xaf65000000000000);
static constexpr uint64_t kArm64FieldTag = UINT64_C(0xaf66000000000000);
static std::mutex g_arm64_member_lock;
static Arm64MethodEntry g_arm64_methods[kArm64MemberLimit];
static Arm64FieldEntry g_arm64_fields[kArm64MemberLimit];
static size_t g_arm64_method_count, g_arm64_field_count;

static uint64_t arm64_save_method(JNIEnv *env, const Arm64MethodEntry &entry) {
    std::lock_guard<std::mutex> lock(g_arm64_member_lock);
    for (size_t i = 0; i < g_arm64_method_count; ++i) {
        const auto &old = g_arm64_methods[i];
        if (old.id == entry.id && old.is_static == entry.is_static &&
            old.is_constructor == entry.is_constructor &&
            env->IsSameObject(old.owner, entry.owner))
            return kArm64MethodTag | (i + 1);
    }
    if (g_arm64_method_count == kArm64MemberLimit) return 0;
    Arm64MethodEntry saved = entry;
    saved.owner = static_cast<jclass>(env->NewGlobalRef(entry.owner));
    if (!saved.owner || env->ExceptionCheck()) {
        if (saved.owner) env->DeleteGlobalRef(saved.owner);
        return 0;
    }
    saved.parameter_types = entry.parameter_types ? static_cast<jobjectArray>(
        env->NewGlobalRef(entry.parameter_types)) : nullptr;
    if (env->ExceptionCheck() || (entry.parameter_types && !saved.parameter_types)) {
        if (saved.parameter_types) env->DeleteGlobalRef(saved.parameter_types);
        env->DeleteGlobalRef(saved.owner);
        return 0;
    }
    g_arm64_methods[g_arm64_method_count++] = saved;
    return kArm64MethodTag | g_arm64_method_count;
}

static uint64_t arm64_save_field(JNIEnv *env, const Arm64FieldEntry &entry) {
    std::lock_guard<std::mutex> lock(g_arm64_member_lock);
    for (size_t i = 0; i < g_arm64_field_count; ++i) {
        const auto &old = g_arm64_fields[i];
        if (old.id == entry.id && old.is_static == entry.is_static &&
            env->IsSameObject(old.owner, entry.owner))
            return kArm64FieldTag | (i + 1);
    }
    if (g_arm64_field_count == kArm64MemberLimit) return 0;
    Arm64FieldEntry saved = entry;
    saved.owner = static_cast<jclass>(env->NewGlobalRef(entry.owner));
    if (!saved.owner || env->ExceptionCheck()) {
        if (saved.owner) env->DeleteGlobalRef(saved.owner);
        return 0;
    }
    saved.reference_type = entry.reference_type ? static_cast<jclass>(
        env->NewGlobalRef(entry.reference_type)) : nullptr;
    if (env->ExceptionCheck() || (entry.reference_type && !saved.reference_type)) {
        if (saved.reference_type) env->DeleteGlobalRef(saved.reference_type);
        env->DeleteGlobalRef(saved.owner);
        return 0;
    }
    g_arm64_fields[g_arm64_field_count++] = saved;
    return kArm64FieldTag | g_arm64_field_count;
}

static const Arm64MethodEntry *arm64_find_method(uint64_t token) {
    if ((token & UINT64_C(0xffff000000000000)) != kArm64MethodTag) return nullptr;
    uint64_t index = token & UINT64_C(0x0000ffffffffffff);
    std::lock_guard<std::mutex> lock(g_arm64_member_lock);
    return index && index <= g_arm64_method_count ? &g_arm64_methods[index - 1] : nullptr;
}

static const Arm64FieldEntry *arm64_find_field(uint64_t token) {
    if ((token & UINT64_C(0xffff000000000000)) != kArm64FieldTag) return nullptr;
    uint64_t index = token & UINT64_C(0x0000ffffffffffff);
    std::lock_guard<std::mutex> lock(g_arm64_member_lock);
    return index && index <= g_arm64_field_count ? &g_arm64_fields[index - 1] : nullptr;
}

static bool arm64_method_parameter_types(JNIEnv *env, Arm64MethodEntry *entry) {
    bool needs_types = false;
    for (size_t i = 0; i < entry->argument_count; ++i)
        needs_types |= entry->reference_args[i];
    if (!needs_types) return true;
    jobject reflected = env->ToReflectedMethod(entry->owner, entry->id,
                                                entry->is_static ? JNI_TRUE : JNI_FALSE);
    if (!reflected || env->ExceptionCheck()) return false;
    jclass cls = env->GetObjectClass(reflected);
    jmethodID parameters = cls ? env->GetMethodID(cls, "getParameterTypes", "()[Ljava/lang/Class;") : nullptr;
    jobjectArray types = parameters ? static_cast<jobjectArray>(
        env->CallObjectMethodA(reflected, parameters, nullptr)) : nullptr;
    if (cls) env->DeleteLocalRef(cls);
    env->DeleteLocalRef(reflected);
    if (!types || env->ExceptionCheck()) return false;
    if (env->GetArrayLength(types) != static_cast<jsize>(entry->argument_count)) {
        env->DeleteLocalRef(types);
        return false;
    }
    entry->parameter_types = types;
    return true;
}

/* Convert the Android AArch64 variadic ABI to host jvalue[]; never pass
 * a guest va_list to host ART. Only scalar/reference descriptors are accepted.
 * The V form is a 32-byte AAPCS64 structure passed indirectly. Restrict its
 * save areas and argument reads to the live engine-owned stack. */
static bool arm64_variadic_args(const afw_arm64_call_args *frame,
                                const Arm64MethodEntry *method, unsigned first,
                                bool list, jvalue *argv) {
    struct GuestVaList {
        uint64_t stack, gr_top, vr_top;
        int32_t gr_offs, vr_offs;
    };
    static_assert(sizeof(GuestVaList) == 32, "AAPCS64 va_list layout");
    const uintptr_t base = reinterpret_cast<uintptr_t>(frame->stack);
    auto read_stack = [&](uint64_t addr, void *dst, size_t size) {
        if (addr < base || addr - base > frame->stack_bytes ||
            size > frame->stack_bytes - static_cast<size_t>(addr - base))
            return false;
        std::memcpy(dst, reinterpret_cast<const void *>(static_cast<uintptr_t>(addr)), size);
        return true;
    };
    if (!method->argument_count) return true;
    GuestVaList va{};
    if (list) {
        if (!frame->x[first] || !read_stack(frame->x[first], &va, sizeof va) ||
            va.gr_offs < -64 || va.gr_offs > 0 || va.gr_offs % 8 ||
            va.vr_offs < -128 || va.vr_offs > 0 || va.vr_offs % 16)
            return false;
    }
    unsigned gr = first, vr = 0;
    size_t spill = 0;
    for (size_t i = 0; i < method->argument_count; ++i) {
        const char k = method->argument_kinds[i];
        const bool fp = k == 'F' || k == 'D';
        uint64_t bits = 0;
        if (list) {
            int32_t &off = fp ? va.vr_offs : va.gr_offs;
            uint64_t top = fp ? va.vr_top : va.gr_top;
            if (off < 0) {
                uint64_t distance = static_cast<uint64_t>(-off);
                if (top < distance || !read_stack(top - distance, &bits, sizeof bits))
                    return false;
                off += fp ? 16 : 8;
            } else {
                if (!read_stack(va.stack, &bits, sizeof bits) ||
                    va.stack > UINT64_MAX - 8) return false;
                va.stack += 8;
            }
        } else if (fp && vr < 8) {
            bits = frame->v[vr++][0];
        } else if (!fp && gr < 8) {
            bits = frame->x[gr++];
        } else {
            if (spill > frame->stack_bytes || frame->stack_bytes - spill < 8)
                return false;
            std::memcpy(&bits, static_cast<const unsigned char *>(frame->stack) + spill, 8);
            spill += 8;
        }
        // C default argument promotions: float -> double, narrow ints -> int.
        switch (k) {
        case 'F': {
            double d;
            std::memcpy(&d, &bits, sizeof d);
            argv[i].f = static_cast<jfloat>(d);
            break;
        }
        case 'D': std::memcpy(&argv[i].d, &bits, sizeof bits); break;
        case 'J': std::memcpy(&argv[i].j, &bits, sizeof bits); break;
        case 'L': argv[i].l = reinterpret_cast<jobject>(static_cast<uintptr_t>(bits)); break;
        case 'Z': argv[i].z = static_cast<jboolean>(bits); break;
        case 'B': argv[i].b = static_cast<jbyte>(bits); break;
        case 'C': argv[i].c = static_cast<jchar>(bits); break;
        case 'S': argv[i].s = static_cast<jshort>(bits); break;
        case 'I': argv[i].i = static_cast<jint>(bits); break;
        default: return false;
        }
    }
    return true;
}

/* First registration slice: one bounded batch in JNI_OnLoad, using
 * compiler-generated host ABI thunks for explicitly supported descriptors.
 * Never give ART an ARM64 instruction address. Defer publication until
 * OnLoad has returned a supported JNI version. */
static bool arm64_stage_registration(Arm64ReferenceCall *ctx, jclass owner,
                                     uint64_t methods, jint count) {
    if (!ctx->initializing || !g_arm64_pin_native ||
        !g_arm64_unpin_native || !methods || count <= 0 || count > 512 ||
        ctx->registration_total + static_cast<size_t>(count) > 1024)
        return false;
    Arm64NativeBatch *existing = nullptr;
    for (auto &batch : ctx->registration_batches)
        if (ctx->env->IsSameObject(batch.owner, owner)) { existing = &batch; break; }
    if ((!existing && ctx->registration_batches.size() >= 64) ||
        (existing && existing->methods.size() + static_cast<size_t>(count) > 512))
        return false;
    if (ctx->env->EnsureLocalCapacity(count + 8) < 0) return false;
    // Guest JNINativeMethod contains three 64-bit pointers, as on host.
    // Raw guest memory is trusted, not a sandbox.
    struct GuestMethod { uint64_t name, sig, target; };
    static_assert(sizeof(GuestMethod) == 24, "guest native method layout");
    const auto *table = reinterpret_cast<const unsigned char *>(static_cast<uintptr_t>(methods));
    std::vector<Arm64NativeSpec> staged;
    staged.reserve(static_cast<size_t>(count));
    for (jint i = 0; i < count; ++i) {
        GuestMethod entry{};
        std::memcpy(&entry, table + static_cast<size_t>(i) * sizeof entry, sizeof entry);
        if (!entry.name || !entry.sig || !entry.target) return false;
        const char *name = reinterpret_cast<const char *>(static_cast<uintptr_t>(entry.name));
        const char *sig = reinterpret_cast<const char *>(static_cast<uintptr_t>(entry.sig));
        Arm64MethodEntry signature{};
        if (!*name || *name == '<' || std::strlen(name) > 255 ||
            !arm64_method_signature(sig, &signature)) {
            std::fprintf(stderr, "[afw] ARM64 RegisterNatives: invalid descriptor at entry %d\n", i);
            return false;
        }
        for (const auto &old : staged)
            if (old.name == name && old.descriptor == sig) return false;
        if (existing) for (const auto &old : existing->methods)
            if (old.name == name && old.descriptor == sig) return false;
        JNIEnv *env = ctx->env;
        jmethodID resolve = env->GetStaticMethodID(ctx->bridge_class, "registeredNativeReturn",
                "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/Class;");
        if (!resolve || env->ExceptionCheck()) return false;
        jstring jname = env->NewStringUTF(name);
        if (!jname || env->ExceptionCheck()) return false;
        jstring jsig = env->NewStringUTF(sig);
        if (!jsig || env->ExceptionCheck()) { env->DeleteLocalRef(jname); return false; }
        jvalue argv[3] = {};
        argv[0].l = owner; argv[1].l = jname; argv[2].l = jsig;
        jclass return_type = static_cast<jclass>(
            env->CallStaticObjectMethodA(ctx->bridge_class, resolve, argv));
        env->DeleteLocalRef(jname);
        env->DeleteLocalRef(jsig);
        if (!return_type || env->ExceptionCheck()) {
            std::fprintf(stderr, "[afw] ARM64 RegisterNatives: reflection rejected method %s%s\n", name, sig);
            return false;
        }
        staged.push_back({name, sig, entry.target, signature, return_type});
    }
    jclass saved = static_cast<jclass>(ctx->env->NewLocalRef(owner));
    if (!saved || ctx->env->ExceptionCheck()) return false;
    size_t pinned = 0;
    for (const auto &entry : staged) {
        if (g_arm64_pin_native(ctx->library_handle, entry.target) != 0) {
            while (pinned) { --pinned; g_arm64_unpin_native(ctx->library_handle); }
            ctx->env->DeleteLocalRef(saved);
            return false;
        }
        ++pinned;
    }
    if (existing) {
        existing->methods.insert(existing->methods.end(), staged.begin(), staged.end());
        ctx->env->DeleteLocalRef(saved);
    } else {
        ctx->registration_batches.push_back({saved, std::move(staged)});
    }
    ctx->registration_total += static_cast<size_t>(count);
    return true;
}

static bool arm64_unregister_class(Arm64ReferenceCall *ctx, jclass owner);

/* AndroidBitmap ABI: width, height, stride, format, flags (five u32).
 * Only the actually backed ARGB_8888 format is accepted. Other Java
 * Bitmap.Config values must not be advertised as native pixel storage. */
static int32_t arm64_bitmap_read_info(Arm64ReferenceCall *ctx, uint64_t bits, uint32_t info[5]) {
    JNIEnv *env = ctx->env;
    if (!arm64_ref_is(ctx, bits, "android/graphics/Bitmap"))
        return env->ExceptionCheck() ? -1 : 0;
    jobject bitmap = arm64_object(ctx, bits);
    if (env->PushLocalFrame(16) < 0) return -1;
    jclass cls = env->GetObjectClass(bitmap);
    bool ok = false;
    if (cls && !env->ExceptionCheck()) {
        jmethodID width = env->GetMethodID(cls, "getWidth", "()I");
        jmethodID height = width ? env->GetMethodID(cls, "getHeight", "()I") : nullptr;
        jmethodID recycled = height ? env->GetMethodID(cls, "isRecycled", "()Z") : nullptr;
        jmethodID config = recycled ? env->GetMethodID(cls, "getConfig", "()Landroid/graphics/Bitmap$Config;") : nullptr;
        jmethodID alpha = config ? env->GetMethodID(cls, "hasAlpha", "()Z") : nullptr;
        if (alpha && !env->ExceptionCheck()) {
            jint w = env->CallIntMethod(bitmap, width);
            jint h = env->ExceptionCheck() ? 0 : env->CallIntMethod(bitmap, height);
            jboolean dead = env->ExceptionCheck() ? JNI_TRUE : env->CallBooleanMethod(bitmap, recycled);
            jobject cfg = env->ExceptionCheck() ? nullptr : env->CallObjectMethod(bitmap, config);
            jboolean has_alpha = env->ExceptionCheck() ? JNI_FALSE : env->CallBooleanMethod(bitmap, alpha);
            jclass cfg_cls = cfg && !env->ExceptionCheck() ? env->GetObjectClass(cfg) : nullptr;
            jfieldID argb = cfg_cls && !env->ExceptionCheck() ?
                env->GetStaticFieldID(cfg_cls, "ARGB_8888", "Landroid/graphics/Bitmap$Config;") : nullptr;
            jobject expected = argb && !env->ExceptionCheck() ? env->GetStaticObjectField(cfg_cls, argb) : nullptr;
            size_t pixels = 0, bytes = 0;
            if (!env->ExceptionCheck() && expected && env->IsSameObject(cfg, expected) &&
                !dead && w > 0 && h > 0 &&
                afw_bitmap_rgba_size(static_cast<uint32_t>(w), static_cast<uint32_t>(h), &pixels, &bytes) == 0) {
                info[0] = static_cast<uint32_t>(w);
                info[1] = static_cast<uint32_t>(h);
                info[2] = static_cast<uint32_t>(w) * 4u;
                info[3] = 1; // ANDROID_BITMAP_FORMAT_RGBA_8888
                info[4] = has_alpha ? AFW_BITMAP_ALPHA_PREMUL : AFW_BITMAP_ALPHA_OPAQUE;
                ok = true;
            }
        }
    }
    env->PopLocalFrame(nullptr);
    if (env->ExceptionCheck()) return -1;
    return ok ? 1 : 0;
}

static int32_t arm64_bitmap_get_info(Arm64ReferenceCall *ctx, const uint64_t *x,
                                     afw_arm64_call_result *result) {
    result->x[0] = static_cast<uint32_t>(-1);
    if (x[2] < 4096) return 0;
    uint32_t info[5] = {};
    int rc = arm64_bitmap_read_info(ctx, x[1], info);
    if (rc > 0) {
        std::memcpy(reinterpret_cast<void *>(static_cast<uintptr_t>(x[2])), info, sizeof(info));
        result->x[0] = 0;
    }
    return rc < 0 ? -1 : 0;
}

static jintArray arm64_bitmap_array(JNIEnv *env, jobject bitmap, jint *generation,
                                    bool *mutable_bitmap, bool bump) {
    jclass cls = env->GetObjectClass(bitmap);
    if (!cls || env->ExceptionCheck()) return nullptr;
    jmethodID array = env->GetMethodID(cls, "getPixelsArray", "()[I");
    jmethodID gen = array && !env->ExceptionCheck() ?
        env->GetMethodID(cls, "getGenerationId", "()I") : nullptr;
    jmethodID mut = gen && !env->ExceptionCheck() ?
        env->GetMethodID(cls, "isMutable", "()Z") : nullptr;
    jmethodID bump_id = bump && mut && !env->ExceptionCheck() ?
        env->GetMethodID(cls, "bumpGeneration", "()V") : nullptr;
    env->DeleteLocalRef(cls);
    if (!mut || (bump && !bump_id) || env->ExceptionCheck()) return nullptr;
    if (bump) {
        env->CallVoidMethod(bitmap, bump_id);
        return nullptr;
    }
    *generation = env->CallIntMethod(bitmap, gen);
    *mutable_bitmap = !env->ExceptionCheck() && env->CallBooleanMethod(bitmap, mut) == JNI_TRUE;
    return env->ExceptionCheck() ? nullptr :
        static_cast<jintArray>(env->CallObjectMethod(bitmap, array));
}

static int32_t arm64_bitmap_lock_pixels(Arm64ReferenceCall *ctx, const uint64_t *x,
                                        afw_arm64_call_result *result) {
    JNIEnv *env = ctx->env;
    result->x[0] = static_cast<uint32_t>(-1);
    if (x[2] < 4096) return 0;
    Arm64ReferenceCall::BitmapLease *available = nullptr;
    for (auto &entry : ctx->bitmap_leases)
        if (!entry.bitmap) { available = &entry; break; }
    if (!available) return 0;
    Arm64ReferenceCall::BitmapLease lease{};
    int rc = arm64_bitmap_read_info(ctx, x[1], lease.info);
    if (rc <= 0) return rc;
    size_t n = 0, bytes = 0, used = 0;
    for (const auto &other : ctx->bitmap_leases) used += 2 * other.bytes;
    if (afw_bitmap_rgba_size(lease.info[0], lease.info[1], &n, &bytes) ||
        n > INT32_MAX || !afw_bitmap_lease_fits(bytes, used, 64u * 1024u * 1024u)) {
        result->x[0] = static_cast<uint32_t>(-3);
        return 0;
    }
    jobject bitmap = arm64_object(ctx, x[1]);
    lease.bitmap = arm64_bitmap_pin(env, bitmap);
    if (!lease.bitmap) return env->ExceptionCheck() ? -1 : 0;
    bool mutable_bitmap = false;
    lease.array = arm64_bitmap_array(env, lease.bitmap, &lease.generation, &mutable_bitmap, false);
    bool ok = lease.array && !env->ExceptionCheck() && mutable_bitmap &&
              env->GetArrayLength(lease.array) >= static_cast<jsize>(n);
    if (ok && !env->ExceptionCheck()) {
        lease.argb = static_cast<jint *>(std::malloc(bytes));
        lease.rgba = static_cast<uint8_t *>(std::malloc(bytes));
        if (lease.argb && lease.rgba) {
            env->GetIntArrayRegion(lease.array, 0, static_cast<jsize>(n), lease.argb);
            if (!env->ExceptionCheck()) {
                afw_bitmap_argb_to_rgba(reinterpret_cast<const uint32_t *>(lease.argb),
                                       lease.rgba, n, (lease.info[4] & AFW_BITMAP_ALPHA_MASK) == AFW_BITMAP_ALPHA_PREMUL);
                lease.count = n;
                lease.bytes = bytes;
                *available = lease;
                uint64_t ptr = reinterpret_cast<uintptr_t>(lease.rgba);
                std::memcpy(reinterpret_cast<void *>(static_cast<uintptr_t>(x[2])), &ptr, sizeof ptr);
                result->x[0] = 0;
                return 0;
            }
        } else {
            result->x[0] = static_cast<uint32_t>(-3);
        }
        std::free(lease.argb);
        std::free(lease.rgba);
    }
    if (lease.array) env->DeleteLocalRef(lease.array);
    arm64_bitmap_unpin(env, lease.bitmap);
    return env->ExceptionCheck() ? -1 : 0;
}

static int32_t arm64_bitmap_unlock_pixels(Arm64ReferenceCall *ctx, const uint64_t *x,
                                          afw_arm64_call_result *result) {
    JNIEnv *env = ctx->env;
    result->x[0] = static_cast<uint32_t>(-1);
    if (!arm64_ref_is(ctx, x[1], "android/graphics/Bitmap"))
        return env->ExceptionCheck() ? -1 : 0;
    jobject bitmap = arm64_object(ctx, x[1]);
    for (auto &entry : ctx->bitmap_leases) {
        auto *it = &entry;
        if (!it->bitmap || !env->IsSameObject(it->bitmap, bitmap)) continue;
        uint32_t info[5] = {};
        int rc = arm64_bitmap_read_info(ctx, x[1], info);
        jint generation = 0;
        bool mutable_bitmap = false;
        jintArray current = rc > 0 ? arm64_bitmap_array(env, bitmap, &generation, &mutable_bitmap, false) : nullptr;
        if (current && !env->ExceptionCheck() && mutable_bitmap &&
            env->IsSameObject(current, it->array) && generation == it->generation &&
            std::memcmp(info, it->info, sizeof info) == 0 &&
            env->GetArrayLength(current) >= static_cast<jsize>(it->count)) {
            afw_bitmap_rgba_to_argb(it->rgba, reinterpret_cast<uint32_t *>(it->argb),
                                   it->count, (info[4] & AFW_BITMAP_ALPHA_MASK) == AFW_BITMAP_ALPHA_PREMUL);
            env->SetIntArrayRegion(current, 0, static_cast<jsize>(it->count), it->argb);
            if (!env->ExceptionCheck()) {
                arm64_bitmap_array(env, bitmap, &generation, &mutable_bitmap, true);
                if (!env->ExceptionCheck()) result->x[0] = 0;
            }
        }
        if (current) env->DeleteLocalRef(current);
        env->DeleteLocalRef(it->array);
        arm64_bitmap_unpin(env, it->bitmap);
        std::free(it->argb);
        std::free(it->rgba);
        *it = {};
        return env->ExceptionCheck() ? -1 : 0;
    }
    return 0;
}

enum class Arm64ArrayOp { Acquire, Release, Read, Write };

template<class Array, class Element, class Read, class Write>
static int32_t arm64_primitive_array(Arm64ReferenceCall *ctx, Array array, char kind,
                                    Arm64ArrayOp op, const uint64_t *x,
                                    afw_arm64_call_result *result, Read read, Write write, bool critical = false) {
    JNIEnv *env = ctx->env;
    if (op == Arm64ArrayOp::Read || op == Arm64ArrayOp::Write) {
        jsize length = static_cast<jsize>(x[3]);
        if (length < 0 || (length && x[4] < 4096)) return -1;
        Element *buffer = reinterpret_cast<Element *>(static_cast<uintptr_t>(x[4]));
        Element empty{};
        if (!length && !buffer) buffer = &empty;
        if (op == Arm64ArrayOp::Read) read(array, static_cast<jsize>(x[2]), length, buffer);
        else write(array, static_cast<jsize>(x[2]), length, buffer);
        return 0; // preserve pending Java exceptions from region bounds checks
    }
    if (op == Arm64ArrayOp::Acquire) {
        if (x[2] && x[2] < 4096) return -1;
        jsize length = env->GetArrayLength(array);
        if (env->ExceptionCheck() || length < 0) return -1;
        constexpr size_t limit = 64u * 1024u * 1024u;
        size_t count = length ? static_cast<size_t>(length) : 1u;
        if (count > limit / sizeof(Element)) return -1;
        size_t bytes = count * sizeof(Element), used = 0;
        Arm64ReferenceCall::ArrayLease *available = nullptr;
        for (auto &entry : ctx->array_leases) {
            if (!entry.array && !available) available = &entry;
            if (entry.array) used += entry.bytes;
        }
        if (!available || used > limit || bytes > limit - used) return -1;
        auto pin = static_cast<Array>(env->NewLocalRef(array));
        if (!pin || env->ExceptionCheck()) return -1;
        auto *buffer = static_cast<Element *>(std::malloc(bytes));
        if (!buffer) { env->DeleteLocalRef(pin); return -1; }
        if (length) read(pin, 0, length, buffer);
        if (env->ExceptionCheck()) {
            std::free(buffer);
            env->DeleteLocalRef(pin);
            return -1;
        }
        *available = {pin, buffer, length, bytes, kind, critical};
        if (x[2]) *reinterpret_cast<jboolean *>(static_cast<uintptr_t>(x[2])) = JNI_TRUE;
        result->x[0] = reinterpret_cast<uintptr_t>(buffer);
        return 0;
    }
    jint mode = static_cast<jint>(x[3]);
    if (!x[2] || (mode != 0 && mode != JNI_COMMIT && mode != JNI_ABORT)) return -1;
    for (auto &entry : ctx->array_leases) {
        if (!entry.array || entry.kind != kind || entry.critical != critical ||
            reinterpret_cast<uintptr_t>(entry.buffer) != x[2] ||
            !env->IsSameObject(entry.array, array)) continue;
        if (mode != JNI_ABORT && entry.length)
            write(static_cast<Array>(entry.array), 0, entry.length, static_cast<Element *>(entry.buffer));
        if (mode != JNI_COMMIT) {
            env->DeleteLocalRef(entry.array);
            std::free(entry.buffer);
            entry = {};
        }
        return env->ExceptionCheck() ? -1 : 0;
    }
    return -1;
}

// Read-only, invocation-scoped copies avoid retaining ART pins and prevent
// mismatched string/pointer/family releases from reaching host JNI.
static int32_t arm64_string_lease(Arm64ReferenceCall *ctx, jstring string, char kind,
                                  bool acquire, const uint64_t *x,
                                  afw_arm64_call_result *result) {
    JNIEnv *env = ctx->env;
    if (!acquire) {
        if (!x[2]) return -1;
        for (auto &lease : ctx->string_leases) {
            if (!lease.string || lease.kind != kind ||
                reinterpret_cast<uintptr_t>(lease.buffer) != x[2] ||
                !env->IsSameObject(lease.string, string)) continue;
            env->DeleteLocalRef(lease.string);
            std::free(lease.buffer);
            lease = {};
            return 0;
        }
        return -1;
    }
    if (x[2] && x[2] < 4096) return -1;
    jsize length = env->GetStringLength(string);
    if (env->ExceptionCheck() || length < 0) return -1;
    constexpr size_t limit = 64u * 1024u * 1024u;
    size_t bytes = 0, used = 0;
    if (kind == '8') {
        jsize utf = env->GetStringUTFLength(string);
        if (env->ExceptionCheck() || utf < 0) return -1;
        bytes = static_cast<size_t>(utf) + 1;
    } else {
        if (static_cast<size_t>(length) > limit / sizeof(jchar)) return -1;
        bytes = (length ? static_cast<size_t>(length) : 1u) * sizeof(jchar);
    }
    Arm64ReferenceCall::StringLease *available = nullptr;
    for (auto &lease : ctx->string_leases) {
        if (!lease.string && !available) available = &lease;
        if (lease.string) used += lease.bytes;
    }
    if (!available || used > limit || bytes > limit - used) return -1;
    auto pin = static_cast<jstring>(env->NewLocalRef(string));
    if (!pin || env->ExceptionCheck()) return -1;
    void *buffer = std::malloc(bytes);
    if (!buffer) { env->DeleteLocalRef(pin); return -1; }
    bool ok = true;
    if (kind == '8') {
        const char *utf = env->GetStringUTFChars(pin, nullptr);
        if (!utf) ok = false;
        else {
            size_t actual = std::strlen(utf);
            if (actual != bytes - 1) ok = false;
            else std::memcpy(buffer, utf, bytes);
            env->ReleaseStringUTFChars(pin, utf);
        }
    } else if (length) {
        env->GetStringRegion(pin, 0, length, static_cast<jchar *>(buffer));
    } else {
        *static_cast<jchar *>(buffer) = 0;
    }
    if (!ok || env->ExceptionCheck()) {
        std::free(buffer);
        env->DeleteLocalRef(pin);
        return env->ExceptionCheck() ? 0 : -1;
    }
    *available = {pin, buffer, bytes, kind};
    if (x[2]) *reinterpret_cast<jboolean *>(static_cast<uintptr_t>(x[2])) = JNI_TRUE;
    result->x[0] = reinterpret_cast<uintptr_t>(buffer);
    return 0;
}

static int32_t arm64_reference_dispatch(int32_t slot, const afw_arm64_call_args *frame,
                                        afw_arm64_call_result *result, void *ud) {
    auto *ctx = static_cast<Arm64ReferenceCall *>(ud);
    JNIEnv *env = ctx->env;
    const uint64_t *x = frame->x;
    using JniTable = std::remove_const_t<std::remove_pointer_t<decltype(env->functions)>>;
#define AFW_JNI_SLOT(name) static_cast<int32_t>(offsetof(JniTable, name) / sizeof(void *))
    auto object = [&](uint64_t bits) -> jobject { return arm64_object(ctx, bits); };
    auto track = [&](jobject ref) -> int32_t {
        result->x[0] = static_cast<uint64_t>(reinterpret_cast<uintptr_t>(ref));
        if (env->ExceptionCheck()) {
            result->x[0] = 0;
            return 0; // Java exception remains pending, not a bridge failure.
        }
        return arm64_track_ref(ctx, result->x[0], true) ? 0 : -1;
    };
    // Only explicitly supported pending-exception-safe operations may run
    // while ART has a pending exception. Do not perform class/type lookup
    // in that state. Invalid guest ABI still aborts the translation.
    switch (slot) {
    case AFW_JNI_SLOT(ExceptionCheck):
        result->x[0] = env->ExceptionCheck() == JNI_TRUE ? 1 : 0;
        return 0;
    case AFW_JNI_SLOT(ExceptionOccurred): {
        jthrowable ex = env->ExceptionOccurred();
        result->x[0] = reinterpret_cast<uintptr_t>(ex);
        return arm64_track_ref(ctx, result->x[0], true) ? 0 : -1;
    }
    case AFW_JNI_SLOT(ExceptionClear):
        env->ExceptionClear();
        return 0;
    case AFW_JNI_SLOT(DeleteLocalRef):
        return arm64_delete_ref(ctx, x[1]) ? 0 : -1;
    case AFW_JNI_SLOT(DeleteGlobalRef):
        return arm64_delete_global(env, x[1]) ? 0 : -1;
    default: break;
    }
    if (env->ExceptionCheck()) return -1;
    if (slot == AFW_ARM64_BITMAP_GET_INFO) return arm64_bitmap_get_info(ctx, x, result);
    if (slot == AFW_ARM64_BITMAP_LOCK) return arm64_bitmap_lock_pixels(ctx, x, result);
    if (slot == AFW_ARM64_BITMAP_UNLOCK) return arm64_bitmap_unlock_pixels(ctx, x, result);
    if (slot == AFW_JNI_SLOT(UnregisterNatives)) {
        if (!arm64_ref_is(ctx, x[1], "java/lang/Class")) return -1;
        bool ok = arm64_unregister_class(ctx, static_cast<jclass>(object(x[1])));
        result->x[0] = static_cast<uint32_t>(ok ? JNI_OK : JNI_ERR);
        return 0;
    }
    if (slot == AFW_JNI_SLOT(RegisterNatives)) {
        if (!arm64_ref_is(ctx, x[1], "java/lang/Class")) return -1;
        bool ok = arm64_stage_registration(ctx, static_cast<jclass>(object(x[1])),
                                           x[2], static_cast<jint>(x[3]));
        std::fprintf(stderr, "[afw] ARM64 RegisterNatives: count=%d result=%s staged=%zu classes=%zu\n",
                     static_cast<jint>(x[3]), ok ? "ok" : "rejected",
                     ctx->registration_total, ctx->registration_batches.size());
        result->x[0] = static_cast<uint32_t>(ok ? JNI_OK : JNI_ERR);
        return 0;
    }
    if (slot == AFW_JNI_SLOT(GetJavaVM)) {
        // The engine writes its stable guest JavaVM, never ART's host VM.
        if (!x[1]) return -1;
        result->x[0] = JNI_OK;
        return 0;
    }
    if (slot == AFW_JNI_SLOT(Throw)) {
        if (!arm64_ref_is(ctx, x[1], "java/lang/Throwable")) return -1;
        result->x[0] = static_cast<uint32_t>(env->Throw(static_cast<jthrowable>(object(x[1]))));
        return 0;
    }
    if (slot == AFW_JNI_SLOT(ThrowNew)) {
        if (!arm64_ref_is(ctx, x[1], "java/lang/Class")) return -1;
        jclass cls = static_cast<jclass>(object(x[1]));
        bool local = false;
        jclass throwable = arm64_bootstrap_class(env, "java/lang/Throwable", &local);
        if (!throwable || env->ExceptionCheck()) return -1;
        bool valid = env->IsAssignableFrom(cls, throwable) == JNI_TRUE;
        if (local) env->DeleteLocalRef(throwable);
        if (!valid || env->ExceptionCheck()) return -1;
        result->x[0] = static_cast<uint32_t>(env->ThrowNew(cls,
            reinterpret_cast<const char *>(static_cast<uintptr_t>(x[2]))));
        return 0;
    }
    enum class ArgMode { Array, Variadic, VaList };
    ArgMode mode = ArgMode::Array;
    switch (slot) {
    case AFW_JNI_SLOT(NewObject): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(NewObjectA); break;
    case AFW_JNI_SLOT(NewObjectV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(NewObjectA); break;
    case AFW_JNI_SLOT(CallObjectMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallObjectMethodA); break;
    case AFW_JNI_SLOT(CallObjectMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallObjectMethodA); break;
    case AFW_JNI_SLOT(CallBooleanMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallBooleanMethodA); break;
    case AFW_JNI_SLOT(CallBooleanMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallBooleanMethodA); break;
    case AFW_JNI_SLOT(CallByteMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallByteMethodA); break;
    case AFW_JNI_SLOT(CallByteMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallByteMethodA); break;
    case AFW_JNI_SLOT(CallCharMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallCharMethodA); break;
    case AFW_JNI_SLOT(CallCharMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallCharMethodA); break;
    case AFW_JNI_SLOT(CallShortMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallShortMethodA); break;
    case AFW_JNI_SLOT(CallShortMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallShortMethodA); break;
    case AFW_JNI_SLOT(CallIntMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallIntMethodA); break;
    case AFW_JNI_SLOT(CallIntMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallIntMethodA); break;
    case AFW_JNI_SLOT(CallLongMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallLongMethodA); break;
    case AFW_JNI_SLOT(CallLongMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallLongMethodA); break;
    case AFW_JNI_SLOT(CallFloatMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallFloatMethodA); break;
    case AFW_JNI_SLOT(CallFloatMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallFloatMethodA); break;
    case AFW_JNI_SLOT(CallDoubleMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallDoubleMethodA); break;
    case AFW_JNI_SLOT(CallDoubleMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallDoubleMethodA); break;
    case AFW_JNI_SLOT(CallVoidMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallVoidMethodA); break;
    case AFW_JNI_SLOT(CallVoidMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallVoidMethodA); break;
    case AFW_JNI_SLOT(CallStaticObjectMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallStaticObjectMethodA); break;
    case AFW_JNI_SLOT(CallStaticObjectMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallStaticObjectMethodA); break;
    case AFW_JNI_SLOT(CallStaticBooleanMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallStaticBooleanMethodA); break;
    case AFW_JNI_SLOT(CallStaticBooleanMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallStaticBooleanMethodA); break;
    case AFW_JNI_SLOT(CallStaticByteMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallStaticByteMethodA); break;
    case AFW_JNI_SLOT(CallStaticByteMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallStaticByteMethodA); break;
    case AFW_JNI_SLOT(CallStaticCharMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallStaticCharMethodA); break;
    case AFW_JNI_SLOT(CallStaticCharMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallStaticCharMethodA); break;
    case AFW_JNI_SLOT(CallStaticShortMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallStaticShortMethodA); break;
    case AFW_JNI_SLOT(CallStaticShortMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallStaticShortMethodA); break;
    case AFW_JNI_SLOT(CallStaticIntMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallStaticIntMethodA); break;
    case AFW_JNI_SLOT(CallStaticIntMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallStaticIntMethodA); break;
    case AFW_JNI_SLOT(CallStaticLongMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallStaticLongMethodA); break;
    case AFW_JNI_SLOT(CallStaticLongMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallStaticLongMethodA); break;
    case AFW_JNI_SLOT(CallStaticFloatMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallStaticFloatMethodA); break;
    case AFW_JNI_SLOT(CallStaticFloatMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallStaticFloatMethodA); break;
    case AFW_JNI_SLOT(CallStaticDoubleMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallStaticDoubleMethodA); break;
    case AFW_JNI_SLOT(CallStaticDoubleMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallStaticDoubleMethodA); break;
    case AFW_JNI_SLOT(CallStaticVoidMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallStaticVoidMethodA); break;
    case AFW_JNI_SLOT(CallStaticVoidMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallStaticVoidMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualObjectMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallNonvirtualObjectMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualObjectMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallNonvirtualObjectMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualBooleanMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallNonvirtualBooleanMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualBooleanMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallNonvirtualBooleanMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualByteMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallNonvirtualByteMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualByteMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallNonvirtualByteMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualCharMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallNonvirtualCharMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualCharMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallNonvirtualCharMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualShortMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallNonvirtualShortMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualShortMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallNonvirtualShortMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualIntMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallNonvirtualIntMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualIntMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallNonvirtualIntMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualLongMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallNonvirtualLongMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualLongMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallNonvirtualLongMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualFloatMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallNonvirtualFloatMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualFloatMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallNonvirtualFloatMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualDoubleMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallNonvirtualDoubleMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualDoubleMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallNonvirtualDoubleMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualVoidMethod): mode = ArgMode::Variadic; slot = AFW_JNI_SLOT(CallNonvirtualVoidMethodA); break;
    case AFW_JNI_SLOT(CallNonvirtualVoidMethodV): mode = ArgMode::VaList; slot = AFW_JNI_SLOT(CallNonvirtualVoidMethodA); break;
    default: break;
    }
    switch (slot) {
    case AFW_JNI_SLOT(GetMethodID):
    case AFW_JNI_SLOT(GetStaticMethodID): {
        if (!arm64_ref_is(ctx, x[1], "java/lang/Class") || !x[2] || !x[3])
            return -1;
        const char *name = reinterpret_cast<const char *>(static_cast<uintptr_t>(x[2]));
        const char *sig = reinterpret_cast<const char *>(static_cast<uintptr_t>(x[3]));
        Arm64MethodEntry entry{};
        entry.owner = static_cast<jclass>(object(x[1]));
        entry.is_static = slot == AFW_JNI_SLOT(GetStaticMethodID);
        entry.is_constructor = std::strcmp(name, "<init>") == 0;
        if (!*name || (*name == '<' && !entry.is_constructor) ||
            !arm64_method_signature(sig, &entry) ||
            (entry.is_constructor && (entry.is_static || entry.return_kind != 'V')))
            return -1;
        entry.id = entry.is_static ? env->GetStaticMethodID(entry.owner, name, sig)
                                   : env->GetMethodID(entry.owner, name, sig);
        if (env->ExceptionCheck()) return 0; // GetMethodID may fail normally.
        if (!entry.id || !arm64_method_parameter_types(env, &entry)) return -1;
        result->x[0] = arm64_save_method(env, entry);
        if (entry.parameter_types) env->DeleteLocalRef(entry.parameter_types);
        return result->x[0] || env->ExceptionCheck() ? 0 : -1;
    }
    case AFW_JNI_SLOT(NewObjectA):
    case AFW_JNI_SLOT(CallObjectMethodA):
    case AFW_JNI_SLOT(CallNonvirtualObjectMethodA):
    case AFW_JNI_SLOT(CallStaticObjectMethodA):
    case AFW_JNI_SLOT(CallBooleanMethodA):
    case AFW_JNI_SLOT(CallNonvirtualBooleanMethodA):
    case AFW_JNI_SLOT(CallStaticBooleanMethodA):
    case AFW_JNI_SLOT(CallByteMethodA):
    case AFW_JNI_SLOT(CallNonvirtualByteMethodA):
    case AFW_JNI_SLOT(CallStaticByteMethodA):
    case AFW_JNI_SLOT(CallCharMethodA):
    case AFW_JNI_SLOT(CallNonvirtualCharMethodA):
    case AFW_JNI_SLOT(CallStaticCharMethodA):
    case AFW_JNI_SLOT(CallShortMethodA):
    case AFW_JNI_SLOT(CallNonvirtualShortMethodA):
    case AFW_JNI_SLOT(CallStaticShortMethodA):
    case AFW_JNI_SLOT(CallIntMethodA):
    case AFW_JNI_SLOT(CallNonvirtualIntMethodA):
    case AFW_JNI_SLOT(CallStaticIntMethodA):
    case AFW_JNI_SLOT(CallLongMethodA):
    case AFW_JNI_SLOT(CallNonvirtualLongMethodA):
    case AFW_JNI_SLOT(CallStaticLongMethodA):
    case AFW_JNI_SLOT(CallFloatMethodA):
    case AFW_JNI_SLOT(CallNonvirtualFloatMethodA):
    case AFW_JNI_SLOT(CallStaticFloatMethodA):
    case AFW_JNI_SLOT(CallDoubleMethodA):
    case AFW_JNI_SLOT(CallNonvirtualDoubleMethodA):
    case AFW_JNI_SLOT(CallStaticDoubleMethodA):
    case AFW_JNI_SLOT(CallVoidMethodA):
    case AFW_JNI_SLOT(CallNonvirtualVoidMethodA):
    case AFW_JNI_SLOT(CallStaticVoidMethodA): {
        if (!x[1] || !arm64_known_ref(ctx, x[1]) || !x[2]) return -1;
        jobject receiver = object(x[1]);
        char kind = 0;
        bool is_static = false;
        bool is_nonvirtual = false;
        const bool is_constructor = slot == AFW_JNI_SLOT(NewObjectA);
        switch (slot) {
        case AFW_JNI_SLOT(NewObjectA): kind = 'V'; break;
        case AFW_JNI_SLOT(CallStaticObjectMethodA): is_static = true; kind = 'L'; break;
        case AFW_JNI_SLOT(CallObjectMethodA): kind = 'L'; break;
        case AFW_JNI_SLOT(CallNonvirtualObjectMethodA): is_nonvirtual = true; kind = 'L'; break;
        case AFW_JNI_SLOT(CallStaticBooleanMethodA): is_static = true; kind = 'Z'; break;
        case AFW_JNI_SLOT(CallBooleanMethodA): kind = 'Z'; break;
        case AFW_JNI_SLOT(CallNonvirtualBooleanMethodA): is_nonvirtual = true; kind = 'Z'; break;
        case AFW_JNI_SLOT(CallStaticByteMethodA): is_static = true; kind = 'B'; break;
        case AFW_JNI_SLOT(CallByteMethodA): kind = 'B'; break;
        case AFW_JNI_SLOT(CallNonvirtualByteMethodA): is_nonvirtual = true; kind = 'B'; break;
        case AFW_JNI_SLOT(CallStaticCharMethodA): is_static = true; kind = 'C'; break;
        case AFW_JNI_SLOT(CallCharMethodA): kind = 'C'; break;
        case AFW_JNI_SLOT(CallNonvirtualCharMethodA): is_nonvirtual = true; kind = 'C'; break;
        case AFW_JNI_SLOT(CallStaticShortMethodA): is_static = true; kind = 'S'; break;
        case AFW_JNI_SLOT(CallShortMethodA): kind = 'S'; break;
        case AFW_JNI_SLOT(CallNonvirtualShortMethodA): is_nonvirtual = true; kind = 'S'; break;
        case AFW_JNI_SLOT(CallStaticIntMethodA): is_static = true; kind = 'I'; break;
        case AFW_JNI_SLOT(CallIntMethodA): kind = 'I'; break;
        case AFW_JNI_SLOT(CallNonvirtualIntMethodA): is_nonvirtual = true; kind = 'I'; break;
        case AFW_JNI_SLOT(CallStaticLongMethodA): is_static = true; kind = 'J'; break;
        case AFW_JNI_SLOT(CallLongMethodA): kind = 'J'; break;
        case AFW_JNI_SLOT(CallNonvirtualLongMethodA): is_nonvirtual = true; kind = 'J'; break;
        case AFW_JNI_SLOT(CallStaticFloatMethodA): is_static = true; kind = 'F'; break;
        case AFW_JNI_SLOT(CallFloatMethodA): kind = 'F'; break;
        case AFW_JNI_SLOT(CallNonvirtualFloatMethodA): is_nonvirtual = true; kind = 'F'; break;
        case AFW_JNI_SLOT(CallStaticDoubleMethodA): is_static = true; kind = 'D'; break;
        case AFW_JNI_SLOT(CallDoubleMethodA): kind = 'D'; break;
        case AFW_JNI_SLOT(CallNonvirtualDoubleMethodA): is_nonvirtual = true; kind = 'D'; break;
        case AFW_JNI_SLOT(CallStaticVoidMethodA): is_static = true; kind = 'V'; break;
        case AFW_JNI_SLOT(CallVoidMethodA): kind = 'V'; break;
        case AFW_JNI_SLOT(CallNonvirtualVoidMethodA): is_nonvirtual = true; kind = 'V'; break;
        default: return -1;
        }
        if (is_nonvirtual && !arm64_ref_is(ctx, x[2], "java/lang/Class")) return -1;
        const uint64_t id_bits = x[is_nonvirtual ? 3 : 2];
        const uint64_t argv_bits = x[is_nonvirtual ? 4 : 3];
        if (!id_bits) return -1;
        const Arm64MethodEntry *method = arm64_find_method(id_bits);
        if (!method || method->return_kind != kind || method->is_static != is_static ||
            method->is_constructor != is_constructor) return -1;
        bool compatible = (is_static || is_constructor) ? env->IsSameObject(receiver, method->owner)
                                    : env->IsInstanceOf(receiver, method->owner);
        if (compatible && is_nonvirtual)
            compatible = env->IsSameObject(object(x[2]), method->owner) == JNI_TRUE;
        if (!compatible || env->ExceptionCheck() ||
            (mode == ArgMode::Array && method->argument_count && !argv_bits))
            return -1;
        jmethodID id = method->id;
        static_assert(sizeof(jvalue) == 8, "JNI A argument layout");
        jvalue argv[255] = {};
        if (mode != ArgMode::Array) {
            if (!arm64_variadic_args(frame, method, is_nonvirtual ? 4 : 3,
                                     mode == ArgMode::VaList, argv)) return -1;
        } else if (method->argument_count) {
            std::memcpy(argv, reinterpret_cast<const void *>(static_cast<uintptr_t>(argv_bits)),
                        method->argument_count * sizeof(jvalue));
        }
        for (size_t i = 0; i < method->argument_count; ++i) {
            if (!method->reference_args[i]) continue;
            uint64_t bits = 0;
            std::memcpy(&bits, &argv[i], sizeof bits);
            if (!arm64_known_ref(ctx, bits)) return -1;
            if (!bits) continue;
            jclass parameter = static_cast<jclass>(env->GetObjectArrayElement(
                method->parameter_types, static_cast<jsize>(i)));
            if (!parameter || env->ExceptionCheck()) return -1;
            bool compatible = env->IsInstanceOf(object(bits), parameter) == JNI_TRUE;
            env->DeleteLocalRef(parameter);
            if (!compatible || env->ExceptionCheck()) return -1;
            argv[i].l = object(bits);
        }
        jclass owner = method->owner;
        if (is_constructor) return track(env->NewObjectA(owner, id, argv));
        switch (kind) {
        case 'L': return track(is_static ? env->CallStaticObjectMethodA(owner, id, argv) : is_nonvirtual ? env->CallNonvirtualObjectMethodA(receiver, owner, id, argv) : env->CallObjectMethodA(receiver, id, argv));
        case 'Z': result->x[0] = static_cast<jboolean>(is_static ? env->CallStaticBooleanMethodA(owner, id, argv) : is_nonvirtual ? env->CallNonvirtualBooleanMethodA(receiver, owner, id, argv) : env->CallBooleanMethodA(receiver, id, argv)); break;
        case 'B': result->x[0] = static_cast<uint8_t>(is_static ? env->CallStaticByteMethodA(owner, id, argv) : is_nonvirtual ? env->CallNonvirtualByteMethodA(receiver, owner, id, argv) : env->CallByteMethodA(receiver, id, argv)); break;
        case 'C': result->x[0] = static_cast<jchar>(is_static ? env->CallStaticCharMethodA(owner, id, argv) : is_nonvirtual ? env->CallNonvirtualCharMethodA(receiver, owner, id, argv) : env->CallCharMethodA(receiver, id, argv)); break;
        case 'S': result->x[0] = static_cast<uint16_t>(is_static ? env->CallStaticShortMethodA(owner, id, argv) : is_nonvirtual ? env->CallNonvirtualShortMethodA(receiver, owner, id, argv) : env->CallShortMethodA(receiver, id, argv)); break;
        case 'I': result->x[0] = static_cast<uint32_t>(is_static ? env->CallStaticIntMethodA(owner, id, argv) : is_nonvirtual ? env->CallNonvirtualIntMethodA(receiver, owner, id, argv) : env->CallIntMethodA(receiver, id, argv)); break;
        case 'J': result->x[0] = static_cast<uint64_t>(is_static ? env->CallStaticLongMethodA(owner, id, argv) : is_nonvirtual ? env->CallNonvirtualLongMethodA(receiver, owner, id, argv) : env->CallLongMethodA(receiver, id, argv)); break;
        case 'F': {
            jfloat v = is_static ? env->CallStaticFloatMethodA(owner, id, argv) : is_nonvirtual ? env->CallNonvirtualFloatMethodA(receiver, owner, id, argv) : env->CallFloatMethodA(receiver, id, argv);
            std::memcpy(&result->v[0][0], &v, sizeof v);
            break;
        }
        case 'D': {
            jdouble v = is_static ? env->CallStaticDoubleMethodA(owner, id, argv) : is_nonvirtual ? env->CallNonvirtualDoubleMethodA(receiver, owner, id, argv) : env->CallDoubleMethodA(receiver, id, argv);
            std::memcpy(&result->v[0][0], &v, sizeof v);
            break;
        }
        case 'V': if (is_static) env->CallStaticVoidMethodA(owner, id, argv); else if (is_nonvirtual) env->CallNonvirtualVoidMethodA(receiver, owner, id, argv); else env->CallVoidMethodA(receiver, id, argv); break;
        default: return -1;
        }
        if (env->ExceptionCheck()) std::memset(result, 0, sizeof *result);
        return 0;
    }
    case AFW_JNI_SLOT(GetFieldID):
    case AFW_JNI_SLOT(GetStaticFieldID): {
        if (!arm64_ref_is(ctx, x[1], "java/lang/Class") || !x[2] || !x[3])
            return -1;
        const char *name = reinterpret_cast<const char *>(static_cast<uintptr_t>(x[2]));
        const char *sig = reinterpret_cast<const char *>(static_cast<uintptr_t>(x[3]));
        if (!*name || !*sig || *name == '<') return -1;
        std::string descriptor = std::string("()") + sig;
        afw_arm64_call_args packed{};
        Arm64FieldEntry field{};
        if (g_arm64_pack_jni_args(descriptor.c_str(), 0, nullptr, 0, nullptr, 0,
                                 &packed, &field.kind) || field.kind == 'V')
            return -1;
        field.owner = static_cast<jclass>(object(x[1]));
        field.is_static = slot == AFW_JNI_SLOT(GetStaticFieldID);
        field.id = field.is_static ? env->GetStaticFieldID(field.owner, name, sig)
                                   : env->GetFieldID(field.owner, name, sig);
        if (env->ExceptionCheck()) return 0;
        if (!field.id) return -1;
        if (field.kind == 'L') {
            jobject reflected = env->ToReflectedField(field.owner, field.id,
                                            field.is_static ? JNI_TRUE : JNI_FALSE);
            if (!reflected || env->ExceptionCheck()) return -1;
            jclass cls = env->GetObjectClass(reflected);
            jmethodID get_type = cls ? env->GetMethodID(cls, "getType", "()Ljava/lang/Class;") : nullptr;
            field.reference_type = get_type ? static_cast<jclass>(
                env->CallObjectMethodA(reflected, get_type, nullptr)) : nullptr;
            if (cls) env->DeleteLocalRef(cls);
            env->DeleteLocalRef(reflected);
            if (!field.reference_type || env->ExceptionCheck()) return -1;
        }
        result->x[0] = arm64_save_field(env, field);
        if (field.reference_type) env->DeleteLocalRef(field.reference_type);
        return result->x[0] || env->ExceptionCheck() ? 0 : -1;
    }
    case AFW_JNI_SLOT(GetObjectField):
    case AFW_JNI_SLOT(SetObjectField):
    case AFW_JNI_SLOT(GetStaticObjectField):
    case AFW_JNI_SLOT(SetStaticObjectField):
    case AFW_JNI_SLOT(GetBooleanField):
    case AFW_JNI_SLOT(SetBooleanField):
    case AFW_JNI_SLOT(GetStaticBooleanField):
    case AFW_JNI_SLOT(SetStaticBooleanField):
    case AFW_JNI_SLOT(GetByteField):
    case AFW_JNI_SLOT(SetByteField):
    case AFW_JNI_SLOT(GetStaticByteField):
    case AFW_JNI_SLOT(SetStaticByteField):
    case AFW_JNI_SLOT(GetCharField):
    case AFW_JNI_SLOT(SetCharField):
    case AFW_JNI_SLOT(GetStaticCharField):
    case AFW_JNI_SLOT(SetStaticCharField):
    case AFW_JNI_SLOT(GetShortField):
    case AFW_JNI_SLOT(SetShortField):
    case AFW_JNI_SLOT(GetStaticShortField):
    case AFW_JNI_SLOT(SetStaticShortField):
    case AFW_JNI_SLOT(GetIntField):
    case AFW_JNI_SLOT(SetIntField):
    case AFW_JNI_SLOT(GetStaticIntField):
    case AFW_JNI_SLOT(SetStaticIntField):
    case AFW_JNI_SLOT(GetLongField):
    case AFW_JNI_SLOT(SetLongField):
    case AFW_JNI_SLOT(GetStaticLongField):
    case AFW_JNI_SLOT(SetStaticLongField):
    case AFW_JNI_SLOT(GetFloatField):
    case AFW_JNI_SLOT(SetFloatField):
    case AFW_JNI_SLOT(GetStaticFloatField):
    case AFW_JNI_SLOT(SetStaticFloatField):
    case AFW_JNI_SLOT(GetDoubleField):
    case AFW_JNI_SLOT(SetDoubleField):
    case AFW_JNI_SLOT(GetStaticDoubleField):
    case AFW_JNI_SLOT(SetStaticDoubleField): {
        if (!x[1] || !arm64_known_ref(ctx, x[1]) || !x[2]) return -1;
        const jobject receiver = object(x[1]);
        char kind = 0;
        bool is_static = false, set = false;
        switch (slot) {
        case AFW_JNI_SLOT(GetObjectField): kind = 'L'; is_static = false; set = false; break;
        case AFW_JNI_SLOT(SetObjectField): kind = 'L'; is_static = false; set = true; break;
        case AFW_JNI_SLOT(GetStaticObjectField): kind = 'L'; is_static = true; set = false; break;
        case AFW_JNI_SLOT(SetStaticObjectField): kind = 'L'; is_static = true; set = true; break;
        case AFW_JNI_SLOT(GetBooleanField): kind = 'Z'; is_static = false; set = false; break;
        case AFW_JNI_SLOT(SetBooleanField): kind = 'Z'; is_static = false; set = true; break;
        case AFW_JNI_SLOT(GetStaticBooleanField): kind = 'Z'; is_static = true; set = false; break;
        case AFW_JNI_SLOT(SetStaticBooleanField): kind = 'Z'; is_static = true; set = true; break;
        case AFW_JNI_SLOT(GetByteField): kind = 'B'; is_static = false; set = false; break;
        case AFW_JNI_SLOT(SetByteField): kind = 'B'; is_static = false; set = true; break;
        case AFW_JNI_SLOT(GetStaticByteField): kind = 'B'; is_static = true; set = false; break;
        case AFW_JNI_SLOT(SetStaticByteField): kind = 'B'; is_static = true; set = true; break;
        case AFW_JNI_SLOT(GetCharField): kind = 'C'; is_static = false; set = false; break;
        case AFW_JNI_SLOT(SetCharField): kind = 'C'; is_static = false; set = true; break;
        case AFW_JNI_SLOT(GetStaticCharField): kind = 'C'; is_static = true; set = false; break;
        case AFW_JNI_SLOT(SetStaticCharField): kind = 'C'; is_static = true; set = true; break;
        case AFW_JNI_SLOT(GetShortField): kind = 'S'; is_static = false; set = false; break;
        case AFW_JNI_SLOT(SetShortField): kind = 'S'; is_static = false; set = true; break;
        case AFW_JNI_SLOT(GetStaticShortField): kind = 'S'; is_static = true; set = false; break;
        case AFW_JNI_SLOT(SetStaticShortField): kind = 'S'; is_static = true; set = true; break;
        case AFW_JNI_SLOT(GetIntField): kind = 'I'; is_static = false; set = false; break;
        case AFW_JNI_SLOT(SetIntField): kind = 'I'; is_static = false; set = true; break;
        case AFW_JNI_SLOT(GetStaticIntField): kind = 'I'; is_static = true; set = false; break;
        case AFW_JNI_SLOT(SetStaticIntField): kind = 'I'; is_static = true; set = true; break;
        case AFW_JNI_SLOT(GetLongField): kind = 'J'; is_static = false; set = false; break;
        case AFW_JNI_SLOT(SetLongField): kind = 'J'; is_static = false; set = true; break;
        case AFW_JNI_SLOT(GetStaticLongField): kind = 'J'; is_static = true; set = false; break;
        case AFW_JNI_SLOT(SetStaticLongField): kind = 'J'; is_static = true; set = true; break;
        case AFW_JNI_SLOT(GetFloatField): kind = 'F'; is_static = false; set = false; break;
        case AFW_JNI_SLOT(SetFloatField): kind = 'F'; is_static = false; set = true; break;
        case AFW_JNI_SLOT(GetStaticFloatField): kind = 'F'; is_static = true; set = false; break;
        case AFW_JNI_SLOT(SetStaticFloatField): kind = 'F'; is_static = true; set = true; break;
        case AFW_JNI_SLOT(GetDoubleField): kind = 'D'; is_static = false; set = false; break;
        case AFW_JNI_SLOT(SetDoubleField): kind = 'D'; is_static = false; set = true; break;
        case AFW_JNI_SLOT(GetStaticDoubleField): kind = 'D'; is_static = true; set = false; break;
        case AFW_JNI_SLOT(SetStaticDoubleField): kind = 'D'; is_static = true; set = true; break;
        default: return -1;
        }
        const Arm64FieldEntry *field = arm64_find_field(x[2]);
        if (!field || field->kind != kind || field->is_static != is_static) return -1;
        bool compatible = is_static ? env->IsSameObject(receiver, field->owner) :
                                      env->IsInstanceOf(receiver, field->owner);
        if (!compatible || env->ExceptionCheck()) return -1;
        jfieldID id = field->id;
        jclass owner = field->owner;
        if (set) {
            switch (kind) {
            case 'L': {
                if (!arm64_known_ref(ctx, x[3])) return -1;
                jobject val = object(x[3]);
                if (val && !env->IsInstanceOf(val, field->reference_type)) return -1;
                if (env->ExceptionCheck()) return -1;
                if (is_static) env->SetStaticObjectField(owner, id, val);
                else env->SetObjectField(receiver, id, val);
                break;
            }
            case 'Z': {
                jboolean val;
                val = static_cast<jboolean>(x[3]);
                if (is_static) env->SetStaticBooleanField(owner, id, val);
                else env->SetBooleanField(receiver, id, val);
                break;
            }
            case 'B': {
                jbyte val;
                val = static_cast<jbyte>(x[3]);
                if (is_static) env->SetStaticByteField(owner, id, val);
                else env->SetByteField(receiver, id, val);
                break;
            }
            case 'C': {
                jchar val;
                val = static_cast<jchar>(x[3]);
                if (is_static) env->SetStaticCharField(owner, id, val);
                else env->SetCharField(receiver, id, val);
                break;
            }
            case 'S': {
                jshort val;
                val = static_cast<jshort>(x[3]);
                if (is_static) env->SetStaticShortField(owner, id, val);
                else env->SetShortField(receiver, id, val);
                break;
            }
            case 'I': {
                jint val;
                val = static_cast<jint>(x[3]);
                if (is_static) env->SetStaticIntField(owner, id, val);
                else env->SetIntField(receiver, id, val);
                break;
            }
            case 'J': {
                jlong val;
                val = static_cast<jlong>(x[3]);
                if (is_static) env->SetStaticLongField(owner, id, val);
                else env->SetLongField(receiver, id, val);
                break;
            }
            case 'F': {
                jfloat val;
                std::memcpy(&val, &frame->v[0][0], sizeof val);
                if (is_static) env->SetStaticFloatField(owner, id, val);
                else env->SetFloatField(receiver, id, val);
                break;
            }
            case 'D': {
                jdouble val;
                std::memcpy(&val, &frame->v[0][0], sizeof val);
                if (is_static) env->SetStaticDoubleField(owner, id, val);
                else env->SetDoubleField(receiver, id, val);
                break;
            }
            default: return -1;
            }
            return 0;
        }
        switch (kind) {
        case 'L': return track(is_static ? env->GetStaticObjectField(owner, id)
                                        : env->GetObjectField(receiver, id));
        case 'Z': result->x[0] = static_cast<uint8_t>(is_static ? env->GetStaticBooleanField(owner, id) : env->GetBooleanField(receiver, id)); break;
        case 'B': result->x[0] = static_cast<uint8_t>(is_static ? env->GetStaticByteField(owner, id) : env->GetByteField(receiver, id)); break;
        case 'C': result->x[0] = static_cast<uint16_t>(is_static ? env->GetStaticCharField(owner, id) : env->GetCharField(receiver, id)); break;
        case 'S': result->x[0] = static_cast<uint16_t>(is_static ? env->GetStaticShortField(owner, id) : env->GetShortField(receiver, id)); break;
        case 'I': result->x[0] = static_cast<uint32_t>(is_static ? env->GetStaticIntField(owner, id) : env->GetIntField(receiver, id)); break;
        case 'J': result->x[0] = static_cast<uint64_t>(is_static ? env->GetStaticLongField(owner, id) : env->GetLongField(receiver, id)); break;
        case 'F': {
            jfloat val = is_static ? env->GetStaticFloatField(owner, id) : env->GetFloatField(receiver, id);
            std::memcpy(&result->v[0][0], &val, sizeof val);
            break;
        }
        case 'D': {
            jdouble val = is_static ? env->GetStaticDoubleField(owner, id) : env->GetDoubleField(receiver, id);
            std::memcpy(&result->v[0][0], &val, sizeof val);
            break;
        }
        default: return -1;
        }
        if (env->ExceptionCheck()) std::memset(result, 0, sizeof *result);
        return 0;
    }
    case AFW_JNI_SLOT(FindClass): {
        if (!x[1]) return -1;
        const char *name = reinterpret_cast<const char *>(static_cast<uintptr_t>(x[1]));
        // Raw guest pointers are trusted, as in GetMethodID.
        if (!*name) return -1;
        jmethodID resolve = env->GetStaticMethodID(ctx->bridge_class, "resolveNativeClass",
                "(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/Class;");
        if (!resolve || env->ExceptionCheck()) return -1;
        jstring text = env->NewStringUTF(name);
        if (env->ExceptionCheck()) return 0;
        if (!text) return -1;
        jvalue args[2] = {};
        args[0].l = ctx->declaring_class;
        args[1].l = text;
        jobject resolved = env->CallStaticObjectMethodA(ctx->bridge_class, resolve, args);
        env->DeleteLocalRef(text);
        return track(resolved);
    }
    case AFW_JNI_SLOT(NewGlobalRef):
        if (!arm64_known_ref(ctx, x[1])) return -1;
        return arm64_new_global(ctx, object(x[1]), &result->x[0]) ? 0 : -1;
    case AFW_JNI_SLOT(NewLocalRef):
        if (!arm64_known_ref(ctx, x[1])) return -1;
        return track(env->NewLocalRef(object(x[1])));
    case AFW_JNI_SLOT(GetObjectClass):
        if (!x[1] || !arm64_known_ref(ctx, x[1])) return -1;
        return track(env->GetObjectClass(object(x[1])));
    case AFW_JNI_SLOT(IsSameObject):
        if (!arm64_known_ref(ctx, x[1]) || !arm64_known_ref(ctx, x[2])) return -1;
        result->x[0] = env->IsSameObject(object(x[1]), object(x[2]));
        return env->ExceptionCheck() ? -1 : 0;
    case AFW_JNI_SLOT(IsInstanceOf):
        if (!arm64_known_ref(ctx, x[1]) ||
            !arm64_ref_is(ctx, x[2], "java/lang/Class")) return -1;
        result->x[0] = env->IsInstanceOf(object(x[1]), static_cast<jclass>(object(x[2])));
        return env->ExceptionCheck() ? -1 : 0;
    case AFW_JNI_SLOT(NewObjectArray):
        if (!arm64_ref_is(ctx, x[2], "java/lang/Class") ||
            !arm64_known_ref(ctx, x[3])) return -1;
        return track(env->NewObjectArray(static_cast<jsize>(x[1]),
                     static_cast<jclass>(object(x[2])), object(x[3])));
    case AFW_JNI_SLOT(GetObjectArrayElement):
        if (!arm64_ref_is(ctx, x[1], "[Ljava/lang/Object;")) return -1;
        return track(env->GetObjectArrayElement(static_cast<jobjectArray>(object(x[1])),
                                                static_cast<jsize>(x[2])));
    case AFW_JNI_SLOT(SetObjectArrayElement):
        if (!arm64_ref_is(ctx, x[1], "[Ljava/lang/Object;") ||
            !arm64_known_ref(ctx, x[3])) return -1;
        env->SetObjectArrayElement(static_cast<jobjectArray>(object(x[1])),
                                   static_cast<jsize>(x[2]), object(x[3]));
        return 0;
#define AFW_ARRAY_CASE(Name, Type, Sig) \
    case AFW_JNI_SLOT(New##Name##Array): \
        return track(env->New##Name##Array(static_cast<jsize>(x[1]))); \
    case AFW_JNI_SLOT(Get##Name##ArrayElements): \
    case AFW_JNI_SLOT(Release##Name##ArrayElements): \
    case AFW_JNI_SLOT(Get##Name##ArrayRegion): \
    case AFW_JNI_SLOT(Set##Name##ArrayRegion): { \
        if (!arm64_ref_is(ctx, x[1], "[" Sig)) return -1; \
        auto array = static_cast<Type##Array>(object(x[1])); \
        auto op = slot == AFW_JNI_SLOT(Get##Name##ArrayElements) ? Arm64ArrayOp::Acquire : \
                  slot == AFW_JNI_SLOT(Release##Name##ArrayElements) ? Arm64ArrayOp::Release : \
                  slot == AFW_JNI_SLOT(Get##Name##ArrayRegion) ? Arm64ArrayOp::Read : Arm64ArrayOp::Write; \
        return arm64_primitive_array<Type##Array, Type>(ctx, array, Sig[0], op, x, result, \
            [&](Type##Array a, jsize o, jsize n, Type *p) { env->Get##Name##ArrayRegion(a, o, n, p); }, \
            [&](Type##Array a, jsize o, jsize n, const Type *p) { env->Set##Name##ArrayRegion(a, o, n, p); }); \
    }
    AFW_ARRAY_CASE(Boolean, jboolean, "Z")
    AFW_ARRAY_CASE(Byte, jbyte, "B")
    AFW_ARRAY_CASE(Char, jchar, "C")
    AFW_ARRAY_CASE(Short, jshort, "S")
    AFW_ARRAY_CASE(Int, jint, "I")
    AFW_ARRAY_CASE(Long, jlong, "J")
    AFW_ARRAY_CASE(Float, jfloat, "F")
    AFW_ARRAY_CASE(Double, jdouble, "D")
#undef AFW_ARRAY_CASE
    case AFW_JNI_SLOT(GetPrimitiveArrayCritical):
    case AFW_JNI_SLOT(ReleasePrimitiveArrayCritical): {
        // Copy rather than pin ART's moving heap across translated guest execution.
        // Critical and Elements leases share the budget but cannot release one another.
        auto op = slot == AFW_JNI_SLOT(GetPrimitiveArrayCritical) ? Arm64ArrayOp::Acquire : Arm64ArrayOp::Release;
#define AFW_CRITICAL_CASE(Name, Type, Sig) \
        if (arm64_ref_is(ctx, x[1], "[" Sig)) { \
            return arm64_primitive_array<Type##Array, Type>(ctx, static_cast<Type##Array>(object(x[1])), Sig[0], op, x, result, \
                [&](Type##Array a, jsize o, jsize n, Type *p) { env->Get##Name##ArrayRegion(a, o, n, p); }, \
                [&](Type##Array a, jsize o, jsize n, const Type *p) { env->Set##Name##ArrayRegion(a, o, n, p); }, true); \
        } \
        if (env->ExceptionCheck()) return -1;
        AFW_CRITICAL_CASE(Boolean, jboolean, "Z")
        AFW_CRITICAL_CASE(Byte, jbyte, "B")
        AFW_CRITICAL_CASE(Char, jchar, "C")
        AFW_CRITICAL_CASE(Short, jshort, "S")
        AFW_CRITICAL_CASE(Int, jint, "I")
        AFW_CRITICAL_CASE(Long, jlong, "J")
        AFW_CRITICAL_CASE(Float, jfloat, "F")
        AFW_CRITICAL_CASE(Double, jdouble, "D")
#undef AFW_CRITICAL_CASE
        return -1;
    }
    case AFW_JNI_SLOT(GetStringChars):
    case AFW_JNI_SLOT(ReleaseStringChars):
    case AFW_JNI_SLOT(GetStringUTFChars):
    case AFW_JNI_SLOT(ReleaseStringUTFChars):
    case AFW_JNI_SLOT(GetStringCritical):
    case AFW_JNI_SLOT(ReleaseStringCritical): {
        if (!arm64_ref_is(ctx, x[1], "java/lang/String")) return -1;
        bool acquire = slot == AFW_JNI_SLOT(GetStringChars) ||
                       slot == AFW_JNI_SLOT(GetStringUTFChars) ||
                       slot == AFW_JNI_SLOT(GetStringCritical);
        char kind = slot == AFW_JNI_SLOT(GetStringUTFChars) ||
                    slot == AFW_JNI_SLOT(ReleaseStringUTFChars) ? '8' :
                    slot == AFW_JNI_SLOT(GetStringCritical) ||
                    slot == AFW_JNI_SLOT(ReleaseStringCritical) ? 'C' : 'W';
        return arm64_string_lease(ctx, static_cast<jstring>(object(x[1])), kind, acquire, x, result);
    }
    case AFW_JNI_SLOT(GetStringRegion):
    case AFW_JNI_SLOT(GetStringUTFRegion): {
        if (!arm64_ref_is(ctx, x[1], "java/lang/String")) return -1;
        jsize start = static_cast<jsize>(x[2]), length = static_cast<jsize>(x[3]);
        if (x[4] < 4096 && (length != 0 || x[4])) return -1;
        auto string = static_cast<jstring>(object(x[1]));
        jchar empty[2] = {};
        void *buffer = x[4] ? reinterpret_cast<void *>(static_cast<uintptr_t>(x[4])) : empty;
        if (slot == AFW_JNI_SLOT(GetStringRegion))
            env->GetStringRegion(string, start, length, static_cast<jchar *>(buffer));
        else
            env->GetStringUTFRegion(string, start, length, static_cast<char *>(buffer));
        return 0;
    }
    case AFW_JNI_SLOT(GetDirectBufferCapacity):
    case AFW_JNI_SLOT(GetDirectBufferAddress): {
        bool capacity = slot == AFW_JNI_SLOT(GetDirectBufferCapacity);
        result->x[0] = capacity ? UINT64_MAX : 0;
        if (!x[1] || !arm64_known_ref(ctx, x[1])) return -1;
        if (!arm64_ref_is(ctx, x[1], "java/nio/Buffer"))
            return env->ExceptionCheck() ? -1 : 0;
        jobject buffer = object(x[1]);
        jlong n = env->GetDirectBufferCapacity(buffer);
        if (env->ExceptionCheck()) return -1;
        if (capacity) {
            result->x[0] = static_cast<uint64_t>(n);
            return 0;
        }
        if (n < 0) return 0;
        void *address = env->GetDirectBufferAddress(buffer);
        if (env->ExceptionCheck()) return -1;
        if (!address) return 0;
        jobject *available = nullptr;
        for (auto &pin : ctx->direct_buffer_pins) {
            if (pin && env->IsSameObject(pin, buffer)) {
                result->x[0] = reinterpret_cast<uintptr_t>(address);
                return 0;
            }
            if (!pin && !available) available = &pin;
        }
        if (!available) return -1;
        *available = env->NewLocalRef(buffer);
        if (!*available || env->ExceptionCheck()) return -1;
        result->x[0] = reinterpret_cast<uintptr_t>(address);
        return 0;
    }
    case AFW_JNI_SLOT(NewDirectByteBuffer): {
        // Only construct escaping views of already exposed Java ByteBuffers.
        // Typed view capacities are in elements, not bytes; don't use them.
        // Reject native stack, array leases and unknown guest allocations.
        result->x[0] = 0;
        jlong requested = static_cast<jlong>(x[2]);
        if (!x[1] || requested < 0 || requested > INT32_MAX) return 0;
        bool local = false;
        jclass byte_buffer = arm64_bootstrap_class(env, "java/nio/ByteBuffer", &local);
        if (!byte_buffer || env->ExceptionCheck()) return -1;
        jobject owner = nullptr;
        jint offset = 0;
        for (auto pin : ctx->direct_buffer_pins) {
            if (!pin || !env->IsInstanceOf(pin, byte_buffer)) continue;
            jlong capacity = env->GetDirectBufferCapacity(pin);
            uintptr_t base = reinterpret_cast<uintptr_t>(env->GetDirectBufferAddress(pin));
            if (env->ExceptionCheck()) break;
            if (!base || capacity < 0 || capacity > INT32_MAX || x[1] < base) continue;
            uint64_t delta = x[1] - base;
            if (delta > static_cast<uint64_t>(capacity) ||
                static_cast<uint64_t>(requested) > static_cast<uint64_t>(capacity) - delta) continue;
            owner = pin;
            offset = static_cast<jint>(delta);
            break;
        }
        if (local) env->DeleteLocalRef(byte_buffer);
        if (env->ExceptionCheck()) return -1;
        if (!owner) return 0;
        jmethodID make = env->GetStaticMethodID(ctx->bridge_class, "directBufferView",
                "(Ljava/nio/ByteBuffer;II)Ljava/nio/ByteBuffer;");
        if (!make || env->ExceptionCheck()) return -1;
        jvalue args[3] = {};
        args[0].l = owner;
        args[1].i = offset;
        args[2].i = static_cast<jint>(requested);
        return track(env->CallStaticObjectMethodA(ctx->bridge_class, make, args));
    }
    case AFW_JNI_SLOT(GetStringLength):
        if (!arm64_ref_is(ctx, x[1], "java/lang/String")) return -1;
        result->x[0] = static_cast<uint64_t>(env->GetStringLength(static_cast<jstring>(object(x[1]))));
        return env->ExceptionCheck() ? -1 : 0;
    case AFW_JNI_SLOT(NewString):
        if (static_cast<jsize>(x[2]) < 0 || (static_cast<jsize>(x[2]) && !x[1])) return -1;
        return track(env->NewString(reinterpret_cast<const jchar *>(static_cast<uintptr_t>(x[1])),
                                    static_cast<jsize>(x[2])));
    default: break;
    }

    /* Existing slots have a smaller, known set of reference types. */
    bool creates = slot == AFW_JNI_SLOT(NewStringUTF);
    switch (slot) {
    case AFW_JNI_SLOT(GetStringUTFLength):
        if (!arm64_ref_is(ctx, x[1], "java/lang/String")) return -1;
        break;
    case AFW_JNI_SLOT(GetArrayLength):
        if (!arm64_ref_is_array(ctx, x[1])) return -1;
        break;
    default: break;
    }
    if (!creates && slot != AFW_JNI_SLOT(GetVersion) && !arm64_known_ref(ctx, x[1]))
        return -1;
    bool supported = false;
    uint64_t host_x[8];
    std::memcpy(host_x, x, sizeof host_x);
    if (!creates && slot != AFW_JNI_SLOT(GetVersion))
        host_x[1] = reinterpret_cast<uintptr_t>(object(x[1]));
    result->x[0] = arm64_jni_dispatch_impl(slot, host_x, env, &supported);
    if (!supported) return -1;
    if (env->ExceptionCheck()) { result->x[0] = 0; return 0; }
    if (creates && !arm64_track_ref(ctx, result->x[0], true)) return -1;
#undef AFW_JNI_SLOT
    return 0;
}

/* Each slot is published at most once. Failed ART registration disables
 * its thunks permanently: ART may have accepted a prefix of the batch.
 * Keep those libraries pinned and do not recycle potentially visible slots.
 * The immutable owner/bridge references live for the VM lifetime. */
/* SysV x86-64 scalar JNI ABI. The launcher itself is an Android x86-64
 * ELF, not a Windows-ABI executable. The fixed, linked RX stubs capture
 * the two independent argument banks and original stack arguments;
 * no executable heap or dynamically generated host code is required. */
static constexpr size_t kArm64NativeSlots = 2048;
static constexpr size_t kArm64NativeStubSize = 16;
static std::mutex g_arm64_native_lock;
/* Serialize class-wide registration operations, separately from the
 * invocation lock. Do not wait for running guests during unregister. */
static std::mutex g_arm64_registration_lock;
static struct Arm64NativeBinding {
    bool active;
    bool pinned;
    bool retired;
    size_t invocations;
    jint library_handle;
    uint64_t target;
    jclass owner, bridge, return_type;
    std::string descriptor;
    Arm64MethodEntry signature;
    std::string name;
    bool logged_return;
} g_arm64_native_bindings[kArm64NativeSlots];
static size_t g_arm64_native_used;

/* Caller holds the native lock. A retired slot is never reused; keep
 * the metadata and global class refs for VM lifetime. Release its code
 * pin only after its last admitted invocation has finished. */
static void arm64_release_retired(Arm64NativeBinding &binding) {
    if (binding.retired && binding.pinned && !binding.invocations &&
        g_arm64_unpin_native(binding.library_handle) == 0)
        binding.pinned = false;
}

struct Arm64NativeInvocation {
    Arm64NativeBinding *binding;
    ~Arm64NativeInvocation() {
        std::lock_guard<std::mutex> lock(g_arm64_native_lock);
        --binding->invocations;
        arm64_release_retired(*binding);
    }
};

static bool arm64_unregister_class(Arm64ReferenceCall *ctx, jclass owner) {
    if (ctx->initializing || ctx->library_handle <= 0) return false;
    JNIEnv *env = ctx->env;
    std::lock_guard<std::mutex> serial(g_arm64_registration_lock);
    std::vector<size_t> matched;
    {
        std::lock_guard<std::mutex> lock(g_arm64_native_lock);
        for (size_t i = 0; i < g_arm64_native_used; ++i) {
            const auto &binding = g_arm64_native_bindings[i];
            if (!binding.pinned || binding.retired ||
                !env->IsSameObject(owner, binding.owner)) continue;
            if (binding.library_handle != ctx->library_handle) return false;
            matched.push_back(i);
        }
    }
    if (matched.empty() || env->ExceptionCheck()) return false;
    // JNI UnregisterNatives is class-wide, not a per-method operation.
    // On failure, retain every pin and leave the bridge state intact.
    if (env->UnregisterNatives(owner) != JNI_OK || env->ExceptionCheck())
        return false;
    std::lock_guard<std::mutex> lock(g_arm64_native_lock);
    for (size_t i : matched) {
        auto &binding = g_arm64_native_bindings[i];
        binding.active = false;
        binding.retired = true;
        arm64_release_retired(binding);
    }
    return true;
}

struct Arm64HostNativeFrame {
    uint64_t gp[6];
    uint64_t fp[8];
    const uint64_t *stack;
    uint64_t integer_result, floating_result;
};
static_assert(offsetof(Arm64HostNativeFrame, fp) == 48 &&
              offsetof(Arm64HostNativeFrame, stack) == 112 &&
              offsetof(Arm64HostNativeFrame, integer_result) == 120 &&
              offsetof(Arm64HostNativeFrame, floating_result) == 128 &&
              sizeof(Arm64HostNativeFrame) == 136, "host thunk ABI layout");
static_assert(kArm64NativeSlots == 2048 && kArm64NativeStubSize == 16,
              "host thunk assembly table layout");

extern "C" const unsigned char afw_arm64_native_stubs[];
extern "C" __attribute__((visibility("hidden"), used))
void afw_arm64_registered_dispatch(uint32_t slot, Arm64HostNativeFrame *frame) {
    frame->integer_result = frame->floating_result = 0;
    JNIEnv *env = reinterpret_cast<JNIEnv *>(frame->gp[0]);
    jobject receiver = reinterpret_cast<jobject>(frame->gp[1]);
    if (!env || slot >= kArm64NativeSlots) return;
    Arm64NativeBinding *binding;
    {
        std::lock_guard<std::mutex> lock(g_arm64_native_lock);
        binding = &g_arm64_native_bindings[slot];
        if (!binding->active) {
            binding = nullptr;
        } else {
            ++binding->invocations;
        }
    }
    if (!binding) {
        arm64_throw(env, "java/lang/UnsatisfiedLinkError", "Inactive ARM64 native binding");
        return;
    }
    Arm64NativeInvocation invocation{binding};
    // Opt-in diagnostic only: never print argument values, JNI references or
    // addresses. Flush immediately so an access violation cannot hide entry.
    const char *trace_env = std::getenv("AFW_TRACE_ARM64_NATIVE");
    const bool trace_native = trace_env && std::strcmp(trace_env, "1") == 0;
    if (trace_native) {
        std::fprintf(stderr, "[afw] ARM64 native enter: handle=%d slot=%u %s%s\n",
                     binding->library_handle, static_cast<unsigned>(slot),
                     binding->name.c_str(), binding->descriptor.c_str());
        std::fflush(stderr);
    }

    // Immutable metadata and class refs survive retirement. The invocation
    // guard keeps the library pin alive through guest execution.
    if (!receiver || env->EnsureLocalCapacity(1536) < 0) return;
    Arm64ReferenceCall ctx{};
    ctx.env = env;
    ctx.bridge_class = binding->bridge;
    ctx.declaring_class = binding->owner;
    ctx.library_handle = binding->library_handle;
    uint64_t self = reinterpret_cast<uintptr_t>(receiver);
    if (!arm64_track_ref(&ctx, self)) return;
    uint64_t values[255] = {}, spill[255] = {};
    size_t gp = 2, fp = 0, stk = 0;
    const auto &sig = binding->signature;
    for (size_t i = 0; i < sig.argument_count; ++i) {
        char kind = sig.argument_kinds[i];
        bool floating = kind == 'F' || kind == 'D';
        if (floating && fp < 8) values[i] = frame->fp[fp++];
        else if (!floating && gp < 6) values[i] = frame->gp[gp++];
        else values[i] = frame->stack[stk++];
        if (kind == 'L' && !arm64_track_ref(&ctx, values[i])) return;
    }
    afw_arm64_call_args args{};
    afw_arm64_call_result out{};
    char kind = 0;
    if (g_arm64_pack_jni_args(binding->descriptor.c_str(), self, values,
            sig.argument_count, spill, 255, &args, &kind) != 0 ||
        g_arm64_exec_raw(binding->target, &args, arm64_reference_dispatch, &ctx, &out) != 0) {
        arm64_throw(env, "java/lang/IllegalStateException", "Registered ARM64 execution failed");
        return;
    }
    if (env->ExceptionCheck()) return;
    if (kind == 'L') {
        jobject ref = nullptr;
        if (!arm64_resolve_ref(&ctx, out.x[0], &ref) ||
            (ref && !env->IsInstanceOf(ref, binding->return_type))) {
            arm64_throw(env, "java/lang/ClassCastException", "ARM64 native returned invalid reference");
            return;
        }
        frame->integer_result = reinterpret_cast<uintptr_t>(ref);
    } else if (kind == 'F' || kind == 'D') {
        frame->floating_result = out.v[0][0];
    } else if (kind != 'V') {
        frame->integer_result = out.x[0];
    }
    if (trace_native) {
        std::fprintf(stderr, "[afw] ARM64 native leave: handle=%d slot=%u %s%s\n",
                     binding->library_handle, static_cast<unsigned>(slot),
                     binding->name.c_str(), binding->descriptor.c_str());
        std::fflush(stderr);
    }
    if (!env->ExceptionCheck()) {
        std::lock_guard<std::mutex> lock(g_arm64_native_lock);
        if (!binding->logged_return) {
            binding->logged_return = true;
            std::fprintf(stdout, "[afw] ARM64 native first return: handle=%d %s%s\n",
                         binding->library_handle, binding->name.c_str(), binding->descriptor.c_str());
        }
    }
}

asm(
    ".pushsection .text.afw_arm64_native_stubs,\"ax\",@progbits\n"
    ".balign 16\n"
    ".globl afw_arm64_native_stubs\n"
    ".hidden afw_arm64_native_stubs\n"
    ".type afw_arm64_native_stubs,@function\n"
    "afw_arm64_native_stubs:\n"
    ".set afw_native_slot,0\n"
    ".rept 2048\n"
    ".byte 0xf3,0x0f,0x1e,0xfa\n" // endbr64
    ".byte 0x41,0xba\n"           // mov imm32,r10d
    ".long afw_native_slot\n"
    ".byte 0xe9\n"                // fixed-width rel32 jmp
    ".long .Lafw_native_entry - . - 4\n"
    ".byte 0x90\n"
    ".set afw_native_slot,afw_native_slot+1\n"
    ".endr\n"
    ".size afw_arm64_native_stubs,.-afw_arm64_native_stubs\n"
    ".Lafw_native_entry:\n"
    ".cfi_startproc\n"
    "subq $152,%rsp\n"
    ".cfi_def_cfa_offset 160\n"
    "movq %rdi,0(%rsp)\n"
    "movq %rsi,8(%rsp)\n"
    "movq %rdx,16(%rsp)\n"
    "movq %rcx,24(%rsp)\n"
    "movq %r8,32(%rsp)\n"
    "movq %r9,40(%rsp)\n"
    "movq %xmm0,48(%rsp)\n"
    "movq %xmm1,56(%rsp)\n"
    "movq %xmm2,64(%rsp)\n"
    "movq %xmm3,72(%rsp)\n"
    "movq %xmm4,80(%rsp)\n"
    "movq %xmm5,88(%rsp)\n"
    "movq %xmm6,96(%rsp)\n"
    "movq %xmm7,104(%rsp)\n"
    "leaq 160(%rsp),%rax\n"
    "movq %rax,112(%rsp)\n"
    "movl %r10d,%edi\n"
    "movq %rsp,%rsi\n"
    "call afw_arm64_registered_dispatch\n"
    "movq 120(%rsp),%rax\n"
    "movq 128(%rsp),%xmm0\n"
    "addq $152,%rsp\n"
    ".cfi_def_cfa_offset 8\n"
    "ret\n"
    ".cfi_endproc\n"
    ".popsection\n");

static void *arm64_native_thunk(size_t slot) {
    return reinterpret_cast<void *>(reinterpret_cast<uintptr_t>(afw_arm64_native_stubs) +
                                     slot * kArm64NativeStubSize);
}

static bool arm64_publish_batch(Arm64ReferenceCall *ctx, Arm64NativeBatch &batch, bool success) {
    if (batch.methods.empty()) return success;
    JNIEnv *env = ctx->env;
    auto release_pins = [&]() {
        for (const auto &entry : batch.methods) {
            (void)entry;
            g_arm64_unpin_native(ctx->library_handle);
        }
    };
    if (!success) { release_pins(); return false; }
    // Caller serializes the entire publication transaction. Named
    // exports supplement explicit registration from the same library,
    // without replacing an already registered name+descriptor pair.
    std::vector<bool> skip(batch.methods.size(), false);
    {
        std::lock_guard<std::mutex> lock(g_arm64_native_lock);
        for (size_t i = 0; i < g_arm64_native_used; ++i) {
            const auto &old = g_arm64_native_bindings[i];
            if (!old.pinned || old.retired ||
                !env->IsSameObject(old.owner, batch.owner)) continue;
            if (!ctx->named_exports || old.library_handle != ctx->library_handle ||
                !old.active) {
                release_pins();
                return false;
            }
            for (size_t j = 0; j < batch.methods.size(); ++j)
                if (old.name == batch.methods[j].name &&
                    old.descriptor == batch.methods[j].descriptor) skip[j] = true;
        }
    }
    for (size_t j = skip.size(); j > 0; --j) {
        if (!skip[j - 1]) continue;
        g_arm64_unpin_native(ctx->library_handle);
        batch.methods.erase(batch.methods.begin() + (j - 1));
    }
    if (batch.methods.empty()) return true;
    jclass owner = static_cast<jclass>(env->NewGlobalRef(batch.owner));
    jclass bridge = owner && !env->ExceptionCheck()
        ? static_cast<jclass>(env->NewGlobalRef(ctx->bridge_class)) : nullptr;
    if (!owner || !bridge || env->ExceptionCheck()) {
        if (owner) env->DeleteGlobalRef(owner);
        if (bridge) env->DeleteGlobalRef(bridge);
        release_pins();
        return false;
    }
    std::vector<jclass> return_types;
    for (const auto &entry : batch.methods) {
        jclass type = static_cast<jclass>(env->NewGlobalRef(entry.return_type));
        if (!type || env->ExceptionCheck()) {
            if (type) env->DeleteGlobalRef(type);
            for (jclass old : return_types) env->DeleteGlobalRef(old);
            env->DeleteGlobalRef(owner);
            env->DeleteGlobalRef(bridge);
            release_pins();
            return false;
        }
        return_types.push_back(type);
    }
    std::vector<JNINativeMethod> methods;
    size_t base;
    {
        std::lock_guard<std::mutex> lock(g_arm64_native_lock);
        if (batch.methods.size() > kArm64NativeSlots - g_arm64_native_used) {
            for (jclass type : return_types) env->DeleteGlobalRef(type);
            env->DeleteGlobalRef(owner);
            env->DeleteGlobalRef(bridge);
            release_pins();
            return false;
        }
        base = g_arm64_native_used;
        methods.reserve(batch.methods.size());
        for (auto &entry : batch.methods) {
            size_t slot = g_arm64_native_used++;
            g_arm64_native_bindings[slot] = {true, true, false, 0, ctx->library_handle,
                                             entry.target, owner, bridge,
                                             return_types[slot - base], entry.descriptor, entry.signature, entry.name, false};
            methods.push_back({const_cast<char *>(entry.name.c_str()),
                               const_cast<char *>(entry.descriptor.c_str()),
                               arm64_native_thunk(slot)});
        }
    }
    if (env->RegisterNatives(batch.owner, methods.data(),
                             static_cast<jint>(methods.size())) != JNI_OK || env->ExceptionCheck()) {
        std::lock_guard<std::mutex> lock(g_arm64_native_lock);
        for (size_t i = 0; i < methods.size(); ++i)
            g_arm64_native_bindings[base + i].active = false;
        // A partial ART registration can still hold these thunk addresses.
        // Retain pins and class refs rather than risk a use-after-unload.
        return false;
    }
    return true;
}

/* Multiple OnLoad registrations are staged before publication. A failed
 * later ART batch may have exposed a prefix of thunks; disable every
 * slot published by this transaction and retain those pins permanently.
 * Unpublished batches release their pins. No stale thunk is recycled. */
static bool arm64_publish_registration(Arm64ReferenceCall *ctx, bool success) {
    // Serialize the complete transaction against other publishers/retirement.
    std::lock_guard<std::mutex> serial(g_arm64_registration_lock);
    size_t first;
    {
        std::lock_guard<std::mutex> lock(g_arm64_native_lock);
        first = g_arm64_native_used;
    }
    bool ok = success;
    for (auto &batch : ctx->registration_batches)
        ok = arm64_publish_batch(ctx, batch, ok) && ok;
    if (!ok) {
        std::lock_guard<std::mutex> lock(g_arm64_native_lock);
        for (size_t n = first; n < g_arm64_native_used; ++n)
            if (g_arm64_native_bindings[n].library_handle == ctx->library_handle)
                g_arm64_native_bindings[n].active = false;
    }
    return ok;
}

static jobjectArray JNICALL jni_arm64_exported_symbols(JNIEnv *env, jclass, jint handle) {
    if (!g_arm64_list_exports) return nullptr;
    std::vector<char> buf(256 * 1024, 0);
    int32_t count = g_arm64_list_exports(handle, "Java_", buf.data(), static_cast<int32_t>(buf.size()));
    if (count < 0 || count > 4096) return nullptr;
    jclass string = env->FindClass("java/lang/String");
    if (!string) return nullptr;
    jobjectArray result = env->NewObjectArray(count, string, nullptr);
    env->DeleteLocalRef(string);
    if (!result) return nullptr;
    size_t pos = 0;
    for (int32_t i = 0; i < count; ++i) {
        if (pos >= buf.size() || !buf[pos]) return nullptr;
        const char *end = static_cast<const char *>(std::memchr(buf.data() + pos, 0, buf.size() - pos));
        if (!end) return nullptr;
        jstring item = env->NewStringUTF(buf.data() + pos);
        if (!item) return nullptr;
        env->SetObjectArrayElement(result, i, item);
        env->DeleteLocalRef(item);
        if (env->ExceptionCheck()) return nullptr;
        pos = static_cast<size_t>(end - buf.data()) + 1;
    }
    return result;
}

static jboolean JNICALL jni_arm64_bind_exported_class(JNIEnv *env, jclass bridge,
        jint handle, jclass owner, jobjectArray triples) {
    if (!owner || !triples || !g_arm64_sym || !g_arm64_pin_native ||
        !g_arm64_unpin_native) return JNI_FALSE;
    jsize n = env->GetArrayLength(triples);
    if (n <= 0 || n % 3 || n > 1536) return JNI_FALSE;
    if (env->EnsureLocalCapacity(1536) < 0) return JNI_FALSE;
    std::vector<std::string> strings;
    strings.reserve(static_cast<size_t>(n));
    for (jsize i = 0; i < n; ++i) {
        jstring str = static_cast<jstring>(env->GetObjectArrayElement(triples, i));
        if (!str || env->ExceptionCheck()) return JNI_FALSE;
        const char *p = env->GetStringUTFChars(str, nullptr);
        if (!p) { env->DeleteLocalRef(str); return JNI_FALSE; }
        strings.emplace_back(p);
        env->ReleaseStringUTFChars(str, p);
        env->DeleteLocalRef(str);
    }
    struct GuestMethod { uint64_t name, sig, target; };
    std::vector<GuestMethod> methods;
    for (size_t i = 0; i < strings.size(); i += 3) {
        uint64_t addr = g_arm64_sym(handle, strings[i+2].c_str());
        if (!addr) return JNI_FALSE;
        methods.push_back({reinterpret_cast<uintptr_t>(strings[i].c_str()),
                           reinterpret_cast<uintptr_t>(strings[i+1].c_str()), addr});
    }
    Arm64ReferenceCall ctx{};
    ctx.env = env;
    ctx.bridge_class = bridge;
    ctx.declaring_class = owner;
    ctx.library_handle = handle;
    ctx.initializing = true;
    ctx.named_exports = true;
    if (!arm64_stage_registration(&ctx, owner, reinterpret_cast<uintptr_t>(methods.data()),
                                  static_cast<jint>(methods.size()))) return JNI_FALSE;
    return arm64_publish_registration(&ctx, true) ? JNI_TRUE : JNI_FALSE;
}

/* Java constructs the descriptor from actual Class objects and validates
 * argument types. Independently parse it with the existing packer, then
 * replace reference positions with scoped local JNI handles. */
static jobject JNICALL jni_arm64_call_typed(JNIEnv *env, jclass bridge_class, jint handle,
    jstring jsym, jstring jdesc, jclass receiver, jlongArray jvalues,
    jobjectArray jrefs, jclass return_class, jlongArray result_bits) {
    if (!g_arm64_sym || !g_arm64_exec_raw || !g_arm64_pack_jni_args) {
        arm64_throw(env, "java/lang/UnsupportedOperationException", "ARM64 raw bridge unavailable");
        return nullptr;
    }
    if (!jsym || !jdesc || !receiver || !jvalues || !jrefs || !return_class ||
        !result_bits || env->GetArrayLength(result_bits) != 1) {
        arm64_throw(env, "java/lang/IllegalArgumentException", "Missing ARM64 reference argument");
        return nullptr;
    }
    jsize count = env->GetArrayLength(jvalues);
    if (count < 0 || count > 255 || env->GetArrayLength(jrefs) != count) {
        arm64_throw(env, "java/lang/IllegalArgumentException", "Invalid ARM64 argument count");
        return nullptr;
    }
    jlong java_values[255] = {};
    uint64_t values[255] = {}, spill[255] = {};
    if (count) env->GetLongArrayRegion(jvalues, 0, count, java_values);
    if (env->ExceptionCheck()) return nullptr;
    std::memcpy(values, java_values, static_cast<size_t>(count) * sizeof(jlong));
    const char *desc = env->GetStringUTFChars(jdesc, nullptr);
    if (!desc) return nullptr;
    afw_arm64_call_args args{};
    afw_arm64_call_result result{};
    char kind = 0;
    uint64_t cls = static_cast<uint64_t>(reinterpret_cast<uintptr_t>(receiver));
    int rc = g_arm64_pack_jni_args(desc, cls, values,
                static_cast<size_t>(count), spill, 255, &args, &kind);
    if (rc) {
        env->ReleaseStringUTFChars(jdesc, desc);
        arm64_throw(env, "java/lang/IllegalArgumentException", "Invalid typed JNI signature");
        return nullptr;
    }
    /* The enclosing Java native method already owns a local reference
     * frame. Returning a local reference directly is standard JNI.
     * Avoid a second frame/promotion across the translated boundary. */
    if (env->EnsureLocalCapacity(1536) < 0) {
        env->ReleaseStringUTFChars(jdesc, desc);
        return nullptr;
    }
    Arm64ReferenceCall ctx{};
    ctx.env = env;
    ctx.bridge_class = bridge_class;
    ctx.declaring_class = receiver;
    ctx.library_handle = handle;
    arm64_track_ref(&ctx, cls);
    const char *cursor = desc + 1;
    for (jsize i = 0; i < count; ++i) {
        /* Syntax/count already validated by packer; consume one field type. */
        bool is_ref = *cursor == '[' || *cursor == 'L';
        while (*cursor == '[') ++cursor;
        if (*cursor == 'L') cursor = std::strchr(cursor, ';') + 1;
        else ++cursor;
        if (is_ref) {
            jobject ref = env->GetObjectArrayElement(jrefs, i);
            if (env->ExceptionCheck()) { rc = -1; break; }
            values[i] = static_cast<uint64_t>(reinterpret_cast<uintptr_t>(ref));
            if (!arm64_track_ref(&ctx, values[i])) { rc = -1; break; }
        }
    }
    if (!rc) rc = g_arm64_pack_jni_args(desc, cls, values,
                      static_cast<size_t>(count), spill, 255, &args, &kind);
    env->ReleaseStringUTFChars(jdesc, desc);
    uint64_t addr = 0;
    if (!rc) {
        const char *sym = env->GetStringUTFChars(jsym, nullptr);
        if (sym) {
            addr = g_arm64_sym(handle, sym);
            env->ReleaseStringUTFChars(jsym, sym);
        }
        if (!addr) {
            arm64_throw(env, "java/lang/UnsatisfiedLinkError", "ARM64 symbol not found");
            rc = -1;
        }
    }
    if (!rc) rc = g_arm64_exec_raw(addr, &args, arm64_reference_dispatch, &ctx, &result);
    jobject ret = nullptr;
    if (!rc && !env->ExceptionCheck() && kind == 'L') {
        if (!arm64_known_ref(&ctx, result.x[0])) {
            rc = -1; // never hand an untracked guest value to ART
        } else {
            ret = arm64_object(&ctx, result.x[0]);
            if (ret && !env->IsInstanceOf(ret, return_class)) {
                ret = nullptr;
                arm64_throw(env, "java/lang/ClassCastException", "ARM64 result has wrong reference type");
                rc = -1;
            }
        }
    }
    if (rc || env->ExceptionCheck()) {
        arm64_throw(env, "java/lang/IllegalStateException", "ARM64 typed execution failed");
        return nullptr;
    }
    if (kind != 'L') {
        jlong bits = arm64_primitive_bits(kind, result);
        env->SetLongArrayRegion(result_bits, 0, 1, &bits);
        return nullptr;
    }
    return ret;
}

/* Keep handle-slot lifecycle metadata synchronized with loader reuse.
 * Reject overlapping/reentrant explicit load/unload without holding a
 * mutex across Java callbacks or guest code. */
static std::mutex g_arm64_lifecycle_lock;
static bool g_arm64_lifecycle_operation;
struct Arm64LifecycleOperation {
    bool admitted;
    Arm64LifecycleOperation() {
        std::lock_guard<std::mutex> lock(g_arm64_lifecycle_lock);
        admitted = !g_arm64_lifecycle_operation;
        if (admitted) g_arm64_lifecycle_operation = true;
    }
    ~Arm64LifecycleOperation() {
        if (admitted) {
            std::lock_guard<std::mutex> lock(g_arm64_lifecycle_lock);
            g_arm64_lifecycle_operation = false;
        }
    }
};

static jint JNICALL jni_arm64_load(JNIEnv *env, jclass, jstring jpath) {
    Arm64LifecycleOperation operation;
    if (!operation.admitted) return -2;
    if (!g_arm64_load || !jpath) return -1;
    const char *p = env->GetStringUTFChars(jpath, nullptr);
    int32_t h = p ? g_arm64_load(p) : -1;
    if (p) env->ReleaseStringUTFChars(jpath, p);
    return h;
}

/* Explicit loading path with the native declaring class's loader. The
 * caller must not publish the handle before initialization completes. */
/* Explicit initialized root loads only. A successful load records an
 * optional JNI_OnUnload hook. Keep metadata alive until unloading succeeds.
 * The callback runs in an attached Java thread with bootstrap FindClass
 * semantics (JNI_OnUnload has no application declaring class). */
static struct Arm64Lifecycle {
    jclass bridge;
    jclass bootstrap;
    bool busy;
    bool failed;
} g_arm64_lifecycle[32];

static int32_t SYSV arm64_run_unload_hook(int32_t handle, void *ud) {
    auto *ctx = static_cast<Arm64ReferenceCall *>(ud);
    ctx->library_handle = handle;
    uint64_t addr = g_arm64_sym(handle, "JNI_OnUnload");
    if (!addr) return 0;
    afw_arm64_call_args args{};
    afw_arm64_call_result result{};
    args.x[0] = AFW_ARM64_RAW_VM_ENTRY;
    int rc = g_arm64_exec_raw(addr, &args, arm64_reference_dispatch, ctx, &result);
    if (rc || ctx->env->ExceptionCheck()) return -14;
    return 0;
}

static jint JNICALL jni_arm64_load_initialized(JNIEnv *env, jclass bridge_class,
                                               jstring path, jclass declaring_class) {
    Arm64LifecycleOperation operation;
    if (!operation.admitted) return -2;
    if (!path || !declaring_class || !g_arm64_load_with_needed || !g_arm64_unload ||
        !g_arm64_unload_with_hook || !g_arm64_sym || !g_arm64_exec_raw || !g_arm64_pack_jni_args) {
        arm64_throw(env, "java/lang/IllegalArgumentException", "Missing ARM64 load context");
        return -1;
    }
    if (env->EnsureLocalCapacity(1536) < 0) return -1;
    const char *native_path = env->GetStringUTFChars(path, nullptr);
    if (!native_path) return -1;
    int32_t h = g_arm64_load_with_needed(native_path);
    env->ReleaseStringUTFChars(path, native_path);
    if (h <= 0 || env->ExceptionCheck()) return h;
    uint64_t onload = g_arm64_sym(h, "JNI_OnLoad");
    uint64_t onunload = g_arm64_sym(h, "JNI_OnUnload");
    Arm64Lifecycle lifecycle{};
    if (onunload) {
        bool local = false;
        jclass bootstrap = arm64_bootstrap_class(env, "java/lang/String", &local);
        lifecycle.bridge = bootstrap && !env->ExceptionCheck()
            ? static_cast<jclass>(env->NewGlobalRef(bridge_class)) : nullptr;
        lifecycle.bootstrap = lifecycle.bridge && !env->ExceptionCheck()
            ? static_cast<jclass>(env->NewGlobalRef(bootstrap)) : nullptr;
        if (local && bootstrap) env->DeleteLocalRef(bootstrap);
        if (!lifecycle.bridge || !lifecycle.bootstrap || env->ExceptionCheck()) {
            if (lifecycle.bridge) env->DeleteGlobalRef(lifecycle.bridge);
            if (lifecycle.bootstrap) env->DeleteGlobalRef(lifecycle.bootstrap);
            g_arm64_unload(h);
            arm64_throw(env, "java/lang/UnsatisfiedLinkError", "ARM64 unload metadata unavailable");
            return -1;
        }
    }
    Arm64ReferenceCall ctx{};
    ctx.env = env;
    ctx.bridge_class = bridge_class;
    ctx.declaring_class = declaring_class;
    ctx.initializing = true;
    ctx.library_handle = h;
    afw_arm64_call_args args{};
    afw_arm64_call_result result{};
    args.x[0] = AFW_ARM64_RAW_VM_ENTRY;
    int rc = onload ? g_arm64_exec_raw(onload, &args, arm64_reference_dispatch, &ctx, &result) : 0;
    uint32_t version = onload ? static_cast<uint32_t>(result.x[0]) : JNI_VERSION_1_6;
    bool ok = rc == 0 && !env->ExceptionCheck() &&
              (version == JNI_VERSION_1_2 || version == JNI_VERSION_1_4 ||
               version == JNI_VERSION_1_6);
    if (!ok) std::fprintf(stderr, "[afw] ARM64 JNI_OnLoad: exec=%d version=0x%x batches=%zu methods=%zu pending=%d\n",
                         rc, version, ctx.registration_batches.size(), ctx.registration_total,
                         env->ExceptionCheck());
    ok = arm64_publish_registration(&ctx, ok);
    arm64_finish_init_globals(&ctx, ok);
    if (!ok) {
        if (lifecycle.bridge) env->DeleteGlobalRef(lifecycle.bridge);
        if (lifecycle.bootstrap) env->DeleteGlobalRef(lifecycle.bootstrap);
        if (g_arm64_unload(h) != 0)
            std::fprintf(stderr, "[afw] WARN: failed to unload ARM64 library after JNI_OnLoad failure\n");
        arm64_throw(env, "java/lang/UnsatisfiedLinkError", "ARM64 JNI_OnLoad failed");
        return -1;
    }
    if (onunload) {
        std::lock_guard<std::mutex> lock(g_arm64_lifecycle_lock);
        g_arm64_lifecycle[h - 1] = lifecycle;
    }
    return h;
}

static jint JNICALL jni_arm64_unload(JNIEnv *env, jclass, jint handle) {
    Arm64LifecycleOperation operation;
    if (!operation.admitted) return -2;
    if (!g_arm64_unload || handle <= 0 || handle > 32) return -1;
    Arm64Lifecycle lifecycle{};
    {
        std::lock_guard<std::mutex> lock(g_arm64_lifecycle_lock);
        auto &entry = g_arm64_lifecycle[handle - 1];
        if (entry.busy || entry.failed) return -2;
        entry.busy = true;
        lifecycle = entry;
    }
    int32_t rc;
    if (lifecycle.bridge) {
        Arm64ReferenceCall ctx{};
        ctx.env = env;
        ctx.bridge_class = lifecycle.bridge;
        ctx.declaring_class = lifecycle.bootstrap;
        rc = env->EnsureLocalCapacity(1536) < 0 ? -2 :
            g_arm64_unload_with_hook(handle, arm64_run_unload_hook, &ctx);
    } else {
        rc = g_arm64_unload(handle);
    }
    {
        std::lock_guard<std::mutex> lock(g_arm64_lifecycle_lock);
        auto &entry = g_arm64_lifecycle[handle - 1];
        if (rc == 0) {
            if (entry.bridge) env->DeleteGlobalRef(entry.bridge);
            if (entry.bootstrap) env->DeleteGlobalRef(entry.bootstrap);
            entry = {};
        } else {
            entry.busy = false;
            // A partially executed cleanup is not safe to retry.
            if (rc == -14) entry.failed = true;
        }
    }
    return rc;
}

/* Android 14 Runtime.nativeLoad delegates to JVM_NativeLoad. Retain
 * the original implementation for every non-AFW path. No ART code patch,
 * no guessing offsets in ArtMethod, and no replacement of x86 libraries. */
using fn_jvm_native_load = jstring (*)(JNIEnv *, jstring, jobject, jclass);
static fn_jvm_native_load g_jvm_native_load;
static jclass g_arm64_runtime_bridge;
static jmethodID g_arm64_runtime_route;

static jstring JNICALL arm64_runtime_native_load(JNIEnv *env, jclass,
                                                jstring path, jobject loader, jclass caller) {
    jvalue args[3] = {};
    args[0].l = path; args[1].l = loader; args[2].l = caller;
    jstring route = static_cast<jstring>(
        env->CallStaticObjectMethodA(g_arm64_runtime_bridge, g_arm64_runtime_route, args));
    if (env->ExceptionCheck()) return nullptr;
    if (!route) return g_jvm_native_load(env, path, loader, caller);
    if (env->GetStringLength(route) == 0) {
        env->DeleteLocalRef(route);
        return nullptr;
    }
    return route;
}

static jboolean JNICALL jni_arm64_install_runtime_hook(JNIEnv *env, jclass bridge) {
    // Only called during launcher startup, before publishing the app loader.
    if (g_arm64_runtime_bridge) return JNI_TRUE;
    auto original = reinterpret_cast<fn_jvm_native_load>(
        dlsym(RTLD_DEFAULT, "JVM_NativeLoad"));
    if (!original) {
        void *jvm = dlopen("libopenjdkjvm.so", RTLD_NOW);
        if (jvm) original = reinterpret_cast<fn_jvm_native_load>(dlsym(jvm, "JVM_NativeLoad"));
        // Keep the module loaded for the lifetime of the hook.
    }
    if (!original) {
        std::fprintf(stderr, "[afw] WARN: JVM_NativeLoad unavailable; ARM64 routing disabled\n");
        return JNI_FALSE;
    }
    jclass runtime = env->FindClass("java/lang/Runtime");
    const char *descriptor = "(Ljava/lang/String;Ljava/lang/ClassLoader;Ljava/lang/Class;)Ljava/lang/String;";
    jmethodID route = runtime ? env->GetStaticMethodID(bridge, "tryAutomaticLoad", descriptor) : nullptr;
    jmethodID native_load = route ? env->GetStaticMethodID(runtime, "nativeLoad", descriptor) : nullptr;
    jclass saved = native_load && !env->ExceptionCheck()
        ? static_cast<jclass>(env->NewGlobalRef(bridge)) : nullptr;
    if (!saved || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (saved) env->DeleteGlobalRef(saved);
        if (runtime) env->DeleteLocalRef(runtime);
        return JNI_FALSE;
    }
    g_jvm_native_load = original;
    g_arm64_runtime_bridge = saved;
    g_arm64_runtime_route = route;
    JNINativeMethod hook = {const_cast<char *>("nativeLoad"), const_cast<char *>(descriptor),
                            reinterpret_cast<void *>(arm64_runtime_native_load)};
    int rc = env->RegisterNatives(runtime, &hook, 1);
    env->DeleteLocalRef(runtime);
    if (rc != JNI_OK || env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        // Retain metadata if ART could have published the hook. Disable
        // app path search (return false); existing paths still delegate.
        std::fprintf(stderr, "[afw] WARN: Runtime.nativeLoad hook registration failed\n");
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

static jint JNICALL jni_arm64_call_int2(JNIEnv *env, jclass cls, jint handle, jstring jsym, jint a, jint b) {
    if (!g_arm64_sym || !g_arm64_exec || !jsym) return -999999;
    const char *sym = env->GetStringUTFChars(jsym, nullptr);
    if (!sym) return -999999;
    uint64_t addr = g_arm64_sym(handle, sym);
    env->ReleaseStringUTFChars(jsym, sym);
    if (!addr) return -999998;
    uint64_t xargs[8] = { 0, static_cast<uint64_t>(reinterpret_cast<uintptr_t>(cls)),
                          static_cast<uint64_t>(static_cast<uint32_t>(a)),
                          static_cast<uint64_t>(static_cast<uint32_t>(b)), 0, 0, 0, 0 };
    uint64_t out = 0;
    int32_t rc = g_arm64_exec(addr, xargs, nullptr, arm64_jni_dispatch, env, &out, nullptr);
    return (rc == 0) ? static_cast<jint>(static_cast<int32_t>(out)) : rc;
}

static jstring JNICALL jni_arm64_call_string0(JNIEnv *env, jclass cls, jint handle, jstring jsym) {
    if (!g_arm64_sym || !g_arm64_exec || !jsym) return nullptr;
    const char *sym = env->GetStringUTFChars(jsym, nullptr);
    if (!sym) return nullptr;
    uint64_t addr = g_arm64_sym(handle, sym);
    env->ReleaseStringUTFChars(jsym, sym);
    if (!addr) return nullptr;
    uint64_t xargs[8] = { 0, static_cast<uint64_t>(reinterpret_cast<uintptr_t>(cls)), 0, 0, 0, 0, 0, 0 };
    uint64_t out = 0;
    int32_t rc = g_arm64_exec(addr, xargs, nullptr, arm64_jni_dispatch, env, &out, nullptr);
    return (rc == 0 && out != 0) ? reinterpret_cast<jstring>(static_cast<uintptr_t>(out)) : nullptr;
}

static void afw_noop_finalizer(void *) {}

static jlong JNICALL jni_colorspace_rgb_native_create(
        JNIEnv *, jclass, jfloat, jfloat, jfloat, jfloat, jfloat, jfloat, jfloat, jfloatArray) {
    return static_cast<jlong>(1);
}

static jlong JNICALL jni_colorspace_rgb_finalizer(JNIEnv *, jclass) {
    return static_cast<jlong>(reinterpret_cast<uintptr_t>(afw_noop_finalizer));
}

static void throw_gai_exception(JNIEnv *env, int32_t gai_err) {
    jclass gai_cls = env->FindClass("android/system/GaiException");
    if (gai_cls) {
        jmethodID ctor = env->GetMethodID(gai_cls, "<init>", "(Ljava/lang/String;I)V");
        if (ctor) {
            jstring fn = env->NewStringUTF("android_getaddrinfo");
            jthrowable ex = static_cast<jthrowable>(env->NewObject(gai_cls, ctor, fn, static_cast<jint>(gai_err)));
            if (ex) {
                env->Throw(ex);
                return;
            }
        }
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    jclass uhe = env->FindClass("java/net/UnknownHostException");
    if (uhe) env->ThrowNew(uhe, "Unable to resolve host");
}

static jobjectArray JNICALL jni_android_getaddrinfo(
        JNIEnv *env, jobject, jstring jnode, jobject jhints, jint) {
    int32_t ai_family = 0;
    int32_t ai_flags = 0;
    if (jhints) {
        jclass hcls = env->GetObjectClass(jhints);
        if (hcls) {
            jfieldID ff = env->GetFieldID(hcls, "ai_family", "I");
            jfieldID fl = env->GetFieldID(hcls, "ai_flags", "I");
            if (ff) ai_family = env->GetIntField(jhints, ff);
            if (fl) ai_flags = env->GetIntField(jhints, fl);
            if (env->ExceptionCheck()) env->ExceptionClear();
        }
    }

    jclass ia_cls = env->FindClass("java/net/InetAddress");
    jmethodID get_by_addr = ia_cls
        ? env->GetStaticMethodID(ia_cls, "getByAddress", "(Ljava/lang/String;[B)Ljava/net/InetAddress;")
        : nullptr;
    if (!ia_cls || !get_by_addr) {
        throw_gai_exception(env, 7);
        return nullptr;
    }

    if (!jnode) {
        if (ai_flags & 0x0004 /* AI_NUMERICHOST */) {
            throw_gai_exception(env, 7);
            return nullptr;
        }
        jbyte lo[4] = { 127, 0, 0, 1 };
        jbyteArray ba = env->NewByteArray(4);
        env->SetByteArrayRegion(ba, 0, 4, lo);
        jstring lh = env->NewStringUTF("localhost");
        jobject addr = env->CallStaticObjectMethod(ia_cls, get_by_addr, lh, ba);
        jobjectArray arr = env->NewObjectArray(1, ia_cls, nullptr);
        env->SetObjectArrayElement(arr, 0, addr);
        return arr;
    }

    const char *host = env->GetStringUTFChars(jnode, nullptr);
    if (!host || !host[0]) {
        if (host) env->ReleaseStringUTFChars(jnode, host);
        throw_gai_exception(env, 7);
        return nullptr;
    }

    uint8_t addrs[16 * 16];
    int32_t lens[16];
    int32_t count = g_net_resolve_host
        ? g_net_resolve_host(host, ai_family, ai_flags, addrs, lens, 16)
        : 0;
    if (count <= 0) {
        if (!(ai_flags & 0x0004)) {
            std::fprintf(stderr, "[afw] DNS resolve failed: host='%s' family=%d flags=0x%x\n",
                         host, ai_family, ai_flags);
        }
        env->ReleaseStringUTFChars(jnode, host);
        throw_gai_exception(env, (ai_flags & 0x0004) ? 8 /* EAI_NONAME */ : 7 /* EAI_NODATA */);
        return nullptr;
    }
    env->ReleaseStringUTFChars(jnode, host);

    std::vector<jobject> resolved;
    resolved.reserve(static_cast<size_t>(count));
    for (int32_t i = 0; i < count; i++) {
        int32_t blen = lens[i];
        if (blen != 4 && blen != 16) continue;
        jbyteArray ba = env->NewByteArray(blen);
        if (!ba) break;
        env->SetByteArrayRegion(ba, 0, blen, reinterpret_cast<const jbyte *>(addrs + i * 16));
        jobject ia = env->CallStaticObjectMethod(ia_cls, get_by_addr, jnode, ba);
        env->DeleteLocalRef(ba);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            continue;
        }
        if (ia) resolved.push_back(ia);
    }
    if (resolved.empty()) {
        throw_gai_exception(env, 7 /* EAI_NODATA */);
        return nullptr;
    }
    jobjectArray arr = env->NewObjectArray(static_cast<jsize>(resolved.size()), ia_cls, nullptr);
    for (size_t i = 0; i < resolved.size(); i++) {
        if (arr) env->SetObjectArrayElement(arr, static_cast<jsize>(i), resolved[i]);
        env->DeleteLocalRef(resolved[i]);
    }
    return arr;
}

/* Convert backslashes and escape Windows drive letters ("C:/..." -> "/__afw_drv__/C/...")
 * so ART's colon-separated -Xbootclasspath / -Djava.class.path never splits a drive letter. */
static std::string to_art_path(std::string p) {
    for (char &c : p) if (c == '\\') c = '/';
    if (p.size() >= 2 && ((p[0] >= 'A' && p[0] <= 'Z') || (p[0] >= 'a' && p[0] <= 'z')) && p[1] == ':') {
        std::string out = "/__afw_drv__/";
        out.push_back(p[0]);
        if (p.size() > 2 && p[2] == '/') out += p.substr(2);
        else if (p.size() > 2) { out.push_back('/'); out += p.substr(2); }
        else out.push_back('/');
        return out;
    }
    return p;
}

static void mkdir_p(const std::string &dir) {
    std::string cur;
    for (size_t i = 0; i < dir.size(); i++) {
        cur.push_back(dir[i]);
        if (dir[i] == '/' && cur.size() > 1)
            mkdir(cur.c_str(), 0755);
    }
    if (!cur.empty()) mkdir(cur.c_str(), 0755);
}

static void sqlite_set_err_out(JNIEnv *env, jobjectArray jerr, const char *msg) {
    if (!jerr || env->GetArrayLength(jerr) < 1) return;
    jstring js = env->NewStringUTF(msg ? msg : "");
    if (js) {
        env->SetObjectArrayElement(jerr, 0, js);
        env->DeleteLocalRef(js);
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
}

struct AfwSqlBindGuard {
    JNIEnv *env;
    jintArray jtypes;
    jlongArray jlongs;
    jdoubleArray jdoubles;
    jint *types = nullptr;
    jlong *longs = nullptr;
    jdouble *doubles = nullptr;
    struct PinnedBytes {
        jbyteArray arr;
        jbyte *ptr;
    };
    std::vector<PinnedBytes> pinned;
    std::vector<AfwSqlVal> vals;

    AfwSqlBindGuard(JNIEnv *e, jintArray jt, jlongArray jl, jdoubleArray jd, jobjectArray jo)
        : env(e), jtypes(jt), jlongs(jl), jdoubles(jd) {
        if (!jtypes) return;
        jsize n = env->GetArrayLength(jtypes);
        if (n <= 0) return;
        types = env->GetIntArrayElements(jtypes, nullptr);
        if (!types) return;
        jsize nl = jlongs ? env->GetArrayLength(jlongs) : 0;
        jsize nd = jdoubles ? env->GetArrayLength(jdoubles) : 0;
        jsize no = jo ? env->GetArrayLength(jo) : 0;
        if (jlongs && nl > 0) longs = env->GetLongArrayElements(jlongs, nullptr);
        if (jdoubles && nd > 0) doubles = env->GetDoubleArrayElements(jdoubles, nullptr);
        vals.resize(static_cast<size_t>(n));
        for (jsize i = 0; i < n; i++) {
            AfwSqlVal &v = vals[static_cast<size_t>(i)];
            v.type = types[i];
            v.len = 0;
            v.i64 = 0;
            v.f64 = 0.0;
            v.ptr = nullptr;
            if (v.type == 1) {
                v.i64 = (longs && i < nl) ? static_cast<int64_t>(longs[i]) : 0;
            } else if (v.type == 2) {
                v.f64 = (doubles && i < nd) ? static_cast<double>(doubles[i]) : 0.0;
            } else if (v.type == 3 || v.type == 4) {
                jobject obj = (jo && i < no) ? env->GetObjectArrayElement(jo, i) : nullptr;
                if (obj) {
                    jbyteArray ba = static_cast<jbyteArray>(obj);
                    jsize bl = env->GetArrayLength(ba);
                    jbyte *bp = (bl > 0) ? env->GetByteArrayElements(ba, nullptr) : nullptr;
                    v.len = static_cast<int32_t>(bl);
                    v.ptr = bp;
                    pinned.push_back({ ba, bp });
                } else {
                    v.type = 0; /* NULL */
                }
            } else {
                v.type = 0;
            }
        }
    }

    ~AfwSqlBindGuard() {
        for (auto &pb : pinned) {
            if (pb.ptr) env->ReleaseByteArrayElements(pb.arr, pb.ptr, JNI_ABORT);
            env->DeleteLocalRef(pb.arr);
        }
        if (doubles) env->ReleaseDoubleArrayElements(jdoubles, doubles, JNI_ABORT);
        if (longs)   env->ReleaseLongArrayElements(jlongs, longs, JNI_ABORT);
        if (types)   env->ReleaseIntArrayElements(jtypes, types, JNI_ABORT);
    }
};

static jint JNICALL jni_sqlite_open(JNIEnv *env, jclass, jstring jpath, jint flags, jobjectArray jerr) {
    if (!g_sqlite_open) {
        sqlite_set_err_out(env, jerr, "SQLite host shim unavailable");
        return -1;
    }
    const char *path = jpath ? env->GetStringUTFChars(jpath, nullptr) : ":memory:";
    char err[512] = { 0 };
    int32_t rc = g_sqlite_open(path ? path : ":memory:", flags, err, static_cast<int32_t>(sizeof err));
    if (jpath && path) env->ReleaseStringUTFChars(jpath, path);
    if (rc < 0) sqlite_set_err_out(env, jerr, err);
    return rc;
}

static jint JNICALL jni_sqlite_close(JNIEnv *, jclass, jint handle) {
    return g_sqlite_close ? g_sqlite_close(handle) : -1;
}

static jint JNICALL jni_sqlite_exec(JNIEnv *env, jclass, jint handle, jstring jsql,
                                    jintArray jtypes, jlongArray jlongs, jdoubleArray jdoubles,
                                    jobjectArray jobjs, jlongArray jstats, jobjectArray jerr) {
    if (!g_sqlite_exec || !jsql) {
        sqlite_set_err_out(env, jerr, "SQLite exec invalid arguments");
        return -21;
    }
    const char *sql = env->GetStringUTFChars(jsql, nullptr);
    if (!sql) return -7;
    AfwSqlBindGuard bg(env, jtypes, jlongs, jdoubles, jobjs);
    int64_t last_rowid = 0;
    int32_t changes = 0;
    char err[512] = { 0 };
    int32_t rc = g_sqlite_exec(handle, sql,
                               bg.vals.empty() ? nullptr : bg.vals.data(),
                               static_cast<int32_t>(bg.vals.size()),
                               &last_rowid, &changes,
                               err, static_cast<int32_t>(sizeof err));
    env->ReleaseStringUTFChars(jsql, sql);
    if (rc == 0) {
        if (jstats && env->GetArrayLength(jstats) >= 2) {
            jlong out[2] = { static_cast<jlong>(last_rowid), static_cast<jlong>(changes) };
            env->SetLongArrayRegion(jstats, 0, 2, out);
        }
    } else {
        sqlite_set_err_out(env, jerr, err);
    }
    return rc;
}

static jbyteArray JNICALL jni_sqlite_query(JNIEnv *env, jclass, jint handle, jstring jsql,
                                           jintArray jtypes, jlongArray jlongs, jdoubleArray jdoubles,
                                           jobjectArray jobjs, jobjectArray jerr) {
    if (!g_sqlite_query || !g_sqlite_free || !jsql) {
        sqlite_set_err_out(env, jerr, "SQLite query invalid arguments");
        return nullptr;
    }
    const char *sql = env->GetStringUTFChars(jsql, nullptr);
    if (!sql) return nullptr;
    AfwSqlBindGuard bg(env, jtypes, jlongs, jdoubles, jobjs);
    uint8_t *blob = nullptr;
    int32_t blen = 0;
    char err[512] = { 0 };
    int32_t rc = g_sqlite_query(handle, sql,
                                bg.vals.empty() ? nullptr : bg.vals.data(),
                                static_cast<int32_t>(bg.vals.size()),
                                &blob, &blen,
                                err, static_cast<int32_t>(sizeof err));
    env->ReleaseStringUTFChars(jsql, sql);
    if (rc != 0 || !blob) {
        if (blob) g_sqlite_free(blob);
        sqlite_set_err_out(env, jerr, err);
        return nullptr;
    }
    jbyteArray jres = env->NewByteArray(blen);
    if (jres && blen > 0) {
        env->SetByteArrayRegion(jres, 0, blen, reinterpret_cast<const jbyte *>(blob));
    }
    g_sqlite_free(blob);
    return jres;
}

static jint JNICALL jni_sqlite_errcode(JNIEnv *, jclass, jint handle) {
    return g_sqlite_errcode ? g_sqlite_errcode(handle) : 21;
}

int main(int argc, char **argv) {
    std::setvbuf(stdout, nullptr, _IONBF, 0);
    std::setvbuf(stderr, nullptr, _IONBF, 0);
    if (argc < 4) {
        std::fprintf(stderr, "usage: %s <art_dir> <framework_jar> <apk_path> [data_dir]\n", argv[0]);
        return 2;
    }

    if (!resolve_host_shims()) {
        std::fprintf(stderr, "[afw] FAIL: host GUI/audio shims (__afw_host_*) not available\n");
        return 1;
    }

    std::string art_dir  = to_art_path(argv[1]);
    std::string fw_jar   = to_art_path(argv[2]);
    std::string apk_path = to_art_path(argv[3]);
    std::string data_dir;
    if (argc >= 5 && argv[4][0]) {
        data_dir = to_art_path(argv[4]);
    } else {
        size_t sl = apk_path.find_last_of('/');
        std::string base = (sl == std::string::npos) ? "." : apk_path.substr(0, sl);
        data_dir = base + "/.afw_data";
    }
    std::string app_lib_dir = data_dir + "/lib64";
    mkdir_p(app_lib_dir);

    std::string javalib = art_dir + "/javalib";
    std::string lib64   = art_dir + "/lib64";

    setenv("ANDROID_ART_ROOT", art_dir.c_str(), 1);
    setenv("ANDROID_I18N_ROOT", art_dir.c_str(), 1);
    setenv("ANDROID_TZDATA_ROOT", art_dir.c_str(), 1);
    setenv("ANDROID_ROOT", art_dir.c_str(), 1);
    setenv("ANDROID_DATA", data_dir.c_str(), 1);
    setenv("ANDROID_LOG_TAGS", "*:w", 1);
    if (!std::getenv("PATH")) {
        setenv("PATH", "/system/bin:/system/xbin", 1);
    }

    /* Redirect Android liblog to stderr for warnings/errors. */
    void *h_log = dlopen("liblog.so", RTLD_NOW);
    if (h_log) {
        typedef void (*logger_fn)(const void *);
        typedef void (*set_logger_fn)(logger_fn);
        typedef int (*set_min_prio_fn)(int);
        auto set_logger = reinterpret_cast<set_logger_fn>(dlsym(h_log, "__android_log_set_logger"));
        auto stderr_logger = reinterpret_cast<logger_fn>(dlsym(h_log, "__android_log_stderr_logger"));
        auto set_min = reinterpret_cast<set_min_prio_fn>(dlsym(h_log, "__android_log_set_minimum_priority"));
        if (set_logger && stderr_logger) {
            set_logger(stderr_logger);
            if (set_min) set_min(5 /* ANDROID_LOG_WARN */);
        }
    }

    void *h_art = dlopen("libart.so", RTLD_NOW);
    if (!h_art) {
        std::fprintf(stderr, "[afw] FAIL: dlopen(libart.so): %s\n", dlerror());
        return 1;
    }
    typedef jint (*create_vm_fn)(JavaVM **, JNIEnv **, void *);
    auto create_vm = reinterpret_cast<create_vm_fn>(dlsym(h_art, "JNI_CreateJavaVM"));
    if (!create_vm) {
        std::fprintf(stderr, "[afw] FAIL: dlsym(JNI_CreateJavaVM): %s\n", dlerror());
        return 1;
    }

    std::string bcp = "-Xbootclasspath:" +
        javalib + "/core-oj.jar:" +
        javalib + "/core-libart.jar:" +
        javalib + "/core-icu4j.jar:" +
        javalib + "/bouncycastle.jar:" +
        javalib + "/apache-xml.jar:" +
        javalib + "/okhttp.jar:" +
        javalib + "/conscrypt.jar:" +
        fw_jar;
    const char *sys_jars[] = {
        "framework.jar",
        "framework-graphics.jar",
        "framework-mediaprovider.jar",
        "updatable-media.jar",
        "framework-permission.jar",
        "framework-permission-s.jar",
        "framework-sdkextensions.jar",
        "framework-connectivity.jar",
        "framework-connectivity-t.jar",
        "ext.jar",
        "org.apache.http.legacy.jar"
    };
    for (const char *sj : sys_jars) {
        std::string p = javalib + "/" + sj;
        struct stat st{};
        if (stat(p.c_str(), &st) == 0 && st.st_size > 0) {
            bcp += ":" + p;
        }
    }
    /* Leave system classpath empty so AfwLauncher loads classes.dex + classes2..N.dex
     * + split APKs together in a single unified dalvik.system.PathClassLoader. */
    std::string cp = "-Djava.class.path=";
    std::string lp = "-Djava.library.path=" + app_lib_dir + ":" + lib64;

    std::vector<std::string> opt_strs = {
        bcp,
        cp,
        lp,
        "-Xnoimage-dex2oat",
        "-Xusejit:false",
        "-Xint",
        "-Xms16m",
        "-Xmx256m",
        "-Xnorelocate",
        "-Xverify:none"
    };
    std::vector<JavaVMOption> opts(opt_strs.size() + 1);
    for (size_t i = 0; i < opt_strs.size(); i++) {
        opts[i].optionString = const_cast<char *>(opt_strs[i].c_str());
        opts[i].extraInfo = nullptr;
    }
    opts[opt_strs.size()].optionString = const_cast<char *>("vfprintf");
    opts[opt_strs.size()].extraInfo = reinterpret_cast<void *>(+[](FILE *, const char *fmt, va_list ap) -> int {
        int r = std::vfprintf(stderr, fmt, ap);
        std::fflush(stderr);
        return r;
    });

    JavaVMInitArgs args;
    args.version = JNI_VERSION_1_6;
    args.nOptions = static_cast<jint>(opts.size());
    args.options = opts.data();
    args.ignoreUnrecognized = JNI_TRUE;

    JavaVM *vm = nullptr;
    JNIEnv *env = nullptr;
    if (create_vm(&vm, &env, &args) != JNI_OK || !vm || !env) {
        std::fprintf(stderr, "[afw] FAIL: JNI_CreateJavaVM failed\n");
        return 1;
    }

    /* Register native host bridge methods on com.afw.AfwHost */
    jclass host_cls = env->FindClass("com/afw/AfwHost");
    if (!host_cls) {
        if (env->ExceptionCheck()) env->ExceptionDescribe();
        std::fprintf(stderr, "[afw] FAIL: FindClass(com/afw/AfwHost) failed\n");
        vm->DestroyJavaVM();
        return 1;
    }
    static const JNINativeMethod host_methods[] = {
        { const_cast<char *>("windowCreate"),  const_cast<char *>("(Ljava/lang/String;II)I"), reinterpret_cast<void *>(jni_window_create) },
        { const_cast<char *>("present"),       const_cast<char *>("([III)I"),                 reinterpret_cast<void *>(jni_present) },
        { const_cast<char *>("pollEvent"),     const_cast<char *>("([I)I"),                   reinterpret_cast<void *>(jni_poll_event) },
        { const_cast<char *>("getWidth"),      const_cast<char *>("()I"),                     reinterpret_cast<void *>(jni_get_width) },
        { const_cast<char *>("getHeight"),     const_cast<char *>("()I"),                     reinterpret_cast<void *>(jni_get_height) },
        { const_cast<char *>("audioOpen"),     const_cast<char *>("(III)I"),                  reinterpret_cast<void *>(jni_audio_open) },
        { const_cast<char *>("audioWrite"),    const_cast<char *>("(I[BII)I"),                reinterpret_cast<void *>(jni_audio_write) },
        { const_cast<char *>("audioClose"),    const_cast<char *>("(I)I"),                    reinterpret_cast<void *>(jni_audio_close) },
        { const_cast<char *>("audioRecOpen"),  const_cast<char *>("(III)I"),                  reinterpret_cast<void *>(jni_audio_rec_open) },
        { const_cast<char *>("audioRecRead"),  const_cast<char *>("(I[BII)I"),                reinterpret_cast<void *>(jni_audio_rec_read) },
        { const_cast<char *>("audioRecClose"), const_cast<char *>("(I)I"),                    reinterpret_cast<void *>(jni_audio_rec_close) },
        { const_cast<char *>("sleepMs"),        const_cast<char *>("(I)V"),                                      reinterpret_cast<void *>(jni_sleep_ms) },
        { const_cast<char *>("getFrames"),      const_cast<char *>("()I"),                                       reinterpret_cast<void *>(jni_get_frames) },
        { const_cast<char *>("getAudioBytes"),  const_cast<char *>("()J"),                                       reinterpret_cast<void *>(jni_get_audio_bytes) },
        { const_cast<char *>("getMetrics"),     const_cast<char *>("([J)I"),                                     reinterpret_cast<void *>(jni_get_metrics) },
        { const_cast<char *>("decodeImage"),    const_cast<char *>("([B[I)[I"),                                  reinterpret_cast<void *>(jni_decode_image) },
        { const_cast<char *>("decodeMedia"),    const_cast<char *>("(Ljava/lang/String;[I)[S"),                  reinterpret_cast<void *>(jni_decode_media) },
        { const_cast<char *>("mediaOpen"),      const_cast<char *>("(Ljava/lang/String;[I)I"),                   reinterpret_cast<void *>(jni_media_open) },
        { const_cast<char *>("mediaRead"),      const_cast<char *>("(I[SII)I"),                                  reinterpret_cast<void *>(jni_media_read) },
        { const_cast<char *>("mediaSeek"),      const_cast<char *>("(IJ)I"),                                     reinterpret_cast<void *>(jni_media_seek) },
        { const_cast<char *>("mediaClose"),     const_cast<char *>("(I)I"),                                      reinterpret_cast<void *>(jni_media_close) },
        { const_cast<char *>("drawTextTtf"),    const_cast<char *>("([IIIIIIILjava/lang/String;FFFIZ)I"),        reinterpret_cast<void *>(jni_draw_text_ttf) },
        { const_cast<char *>("measureTextTtf"), const_cast<char *>("(Ljava/lang/String;FZ)F"),                   reinterpret_cast<void *>(jni_measure_text_ttf) },
        { const_cast<char *>("getUserDir"),     const_cast<char *>("(Ljava/lang/String;)Ljava/lang/String;"),    reinterpret_cast<void *>(jni_get_user_dir) },
        { const_cast<char *>("clipboardSet"),   const_cast<char *>("(Ljava/lang/String;)I"),                     reinterpret_cast<void *>(jni_clipboard_set) },
        { const_cast<char *>("clipboardGet"),   const_cast<char *>("()Ljava/lang/String;"),                      reinterpret_cast<void *>(jni_clipboard_get) },
        { const_cast<char *>("pickFile"),       const_cast<char *>("(Ljava/lang/String;)Ljava/lang/String;"),    reinterpret_cast<void *>(jni_pick_file) },
        { const_cast<char *>("getLocation"),    const_cast<char *>("([D)I"),                                     reinterpret_cast<void *>(jni_get_location) },
        { const_cast<char *>("openUrl"),          const_cast<char *>("(Ljava/lang/String;)I"),                     reinterpret_cast<void *>(jni_open_url) },
        { const_cast<char *>("verifyUser"),       const_cast<char *>("(Ljava/lang/String;Ljava/lang/String;)I"),   reinterpret_cast<void *>(jni_verify_user) },
        { const_cast<char *>("notifyShow"),       const_cast<char *>("(ILjava/lang/String;Ljava/lang/String;)I"),  reinterpret_cast<void *>(jni_notify_show) },
        { const_cast<char *>("notifyCancel"),     const_cast<char *>("(I)I"),                                      reinterpret_cast<void *>(jni_notify_cancel) },
        { const_cast<char *>("webviewCreate"),    const_cast<char *>("(IIII)I"),                                   reinterpret_cast<void *>(jni_webview_create) },
        { const_cast<char *>("webviewNavigate"),  const_cast<char *>("(ILjava/lang/String;)I"),                    reinterpret_cast<void *>(jni_webview_navigate) },
        { const_cast<char *>("webviewLoadHtml"),  const_cast<char *>("(ILjava/lang/String;)I"),                    reinterpret_cast<void *>(jni_webview_load_html) },
        { const_cast<char *>("webviewEvalJs"),    const_cast<char *>("(ILjava/lang/String;)I"),                    reinterpret_cast<void *>(jni_webview_eval_js) },
        { const_cast<char *>("webviewPollJs"),    const_cast<char *>("(I[Ljava/lang/String;)I"),                   reinterpret_cast<void *>(jni_webview_poll_js) },
        { const_cast<char *>("webviewGetUrl"),    const_cast<char *>("(I)Ljava/lang/String;"),                     reinterpret_cast<void *>(jni_webview_get_url) },
        { const_cast<char *>("webviewGetUserDataDir"), const_cast<char *>("()Ljava/lang/String;"),                 reinterpret_cast<void *>(jni_webview_get_user_data_dir) },
        { const_cast<char *>("webviewSetBounds"), const_cast<char *>("(IIIIIZ)I"),                                 reinterpret_cast<void *>(jni_webview_set_bounds) },
        { const_cast<char *>("webviewGoBack"),    const_cast<char *>("(I)I"),                                      reinterpret_cast<void *>(jni_webview_go_back) },
        { const_cast<char *>("webviewGoForward"), const_cast<char *>("(I)I"),                                      reinterpret_cast<void *>(jni_webview_go_forward) },
        { const_cast<char *>("webviewReload"),    const_cast<char *>("(I)I"),                                      reinterpret_cast<void *>(jni_webview_reload) },
        { const_cast<char *>("webviewDestroy"),   const_cast<char *>("(I)I"),                                      reinterpret_cast<void *>(jni_webview_destroy) },
        { const_cast<char *>("gfxInit"),          const_cast<char *>("(II)I"),                                     reinterpret_cast<void *>(jni_gfx_init) },
        { const_cast<char *>("gfxResize"),        const_cast<char *>("(II)I"),                                     reinterpret_cast<void *>(jni_gfx_resize) },
        { const_cast<char *>("gfxGetBackendName"),const_cast<char *>("()Ljava/lang/String;"),                      reinterpret_cast<void *>(jni_gfx_get_backend_name) },
        { const_cast<char *>("gfxRegisterFont"),  const_cast<char *>("(Ljava/lang/String;[B)I"),                   reinterpret_cast<void *>(jni_gfx_register_font) },
        { const_cast<char *>("gfxUploadTexture"), const_cast<char *>("(IIII[I)I"),                                 reinterpret_cast<void *>(jni_gfx_upload_texture) },
        { const_cast<char *>("gfxDestroyTexture"),const_cast<char *>("(I)V"),                                      reinterpret_cast<void *>(jni_gfx_destroy_texture) },
        { const_cast<char *>("gfxMeasureText"),   const_cast<char *>("(Ljava/lang/String;Ljava/lang/String;FIZ[F)F"), reinterpret_cast<void *>(jni_gfx_measure_text) },
        { const_cast<char *>("gfxSubmitFrame"),   const_cast<char *>("([II[FI[Ljava/lang/String;III)I"),           reinterpret_cast<void *>(jni_gfx_submit_frame) },
    };
    if (env->RegisterNatives(host_cls, host_methods,
                             static_cast<jint>(sizeof(host_methods) / sizeof(host_methods[0]))) != 0) {
        if (env->ExceptionCheck()) env->ExceptionDescribe();
        std::fprintf(stderr, "[afw] FAIL: RegisterNatives(com/afw/AfwHost) failed\n");
        vm->DestroyJavaVM();
        return 1;
    }

    /* Register OpenGL ES 2.0 host renderer natives on com.afw.AfwGles */
    jclass gles_cls = env->FindClass("com/afw/AfwGles");
    if (gles_cls) {
        static const JNINativeMethod gles_methods[] = {
            { const_cast<char *>("createSurface"),      const_cast<char *>("(II)I"),                   reinterpret_cast<void *>(jni_gles_create_surface) },
            { const_cast<char *>("resizeSurface"),      const_cast<char *>("(III)I"),                  reinterpret_cast<void *>(jni_gles_resize_surface) },
            { const_cast<char *>("destroySurface"),     const_cast<char *>("(I)I"),                    reinterpret_cast<void *>(jni_gles_destroy_surface) },
            { const_cast<char *>("makeCurrent"),        const_cast<char *>("(I)I"),                    reinterpret_cast<void *>(jni_gles_make_current) },
            { const_cast<char *>("readArgb"),           const_cast<char *>("(I[I)I"),                  reinterpret_cast<void *>(jni_gles_read_argb) },
            { const_cast<char *>("viewport"),           const_cast<char *>("(IIII)V"),                 reinterpret_cast<void *>(jni_gles_viewport) },
            { const_cast<char *>("clearColor"),         const_cast<char *>("(FFFF)V"),                 reinterpret_cast<void *>(jni_gles_clear_color) },
            { const_cast<char *>("clear"),              const_cast<char *>("(I)V"),                    reinterpret_cast<void *>(jni_gles_clear) },
            { const_cast<char *>("enable"),             const_cast<char *>("(I)V"),                    reinterpret_cast<void *>(jni_gles_enable) },
            { const_cast<char *>("disable"),            const_cast<char *>("(I)V"),                    reinterpret_cast<void *>(jni_gles_disable) },
            { const_cast<char *>("createShader"),       const_cast<char *>("(I)I"),                    reinterpret_cast<void *>(jni_gles_create_shader) },
            { const_cast<char *>("shaderSource"),       const_cast<char *>("(ILjava/lang/String;)V"),  reinterpret_cast<void *>(jni_gles_shader_source) },
            { const_cast<char *>("compileShader"),      const_cast<char *>("(I)V"),                    reinterpret_cast<void *>(jni_gles_compile_shader) },
            { const_cast<char *>("createProgram"),      const_cast<char *>("()I"),                     reinterpret_cast<void *>(jni_gles_create_program) },
            { const_cast<char *>("attachShader"),       const_cast<char *>("(II)V"),                   reinterpret_cast<void *>(jni_gles_attach_shader) },
            { const_cast<char *>("linkProgram"),        const_cast<char *>("(I)V"),                    reinterpret_cast<void *>(jni_gles_link_program) },
            { const_cast<char *>("useProgram"),         const_cast<char *>("(I)V"),                    reinterpret_cast<void *>(jni_gles_use_program) },
            { const_cast<char *>("getAttribLocation"),  const_cast<char *>("(ILjava/lang/String;)I"),  reinterpret_cast<void *>(jni_gles_get_attrib_loc) },
            { const_cast<char *>("getUniformLocation"), const_cast<char *>("(ILjava/lang/String;)I"),  reinterpret_cast<void *>(jni_gles_get_uniform_loc) },
            { const_cast<char *>("uniform4f"),          const_cast<char *>("(IFFFF)V"),                reinterpret_cast<void *>(jni_gles_uniform4f) },
            { const_cast<char *>("uniformMatrix4fv"),   const_cast<char *>("(IIZ[FI)V"),               reinterpret_cast<void *>(jni_gles_uniform_mat4fv) },
            { const_cast<char *>("genBuffer"),          const_cast<char *>("()I"),                     reinterpret_cast<void *>(jni_gles_gen_buffer) },
            { const_cast<char *>("bindBuffer"),         const_cast<char *>("(II)V"),                   reinterpret_cast<void *>(jni_gles_bind_buffer) },
            { const_cast<char *>("bufferDataFloats"),   const_cast<char *>("(I[FI)V"),                 reinterpret_cast<void *>(jni_gles_buffer_data_floats) },
            { const_cast<char *>("genTexture"),         const_cast<char *>("()I"),                     reinterpret_cast<void *>(jni_gles_gen_texture) },
            { const_cast<char *>("bindTexture"),        const_cast<char *>("(II)V"),                   reinterpret_cast<void *>(jni_gles_bind_texture) },
            { const_cast<char *>("texImage2d"),         const_cast<char *>("(III[B)V"),                reinterpret_cast<void *>(jni_gles_tex_image_2d) },
            { const_cast<char *>("vertexAttribPointer"),const_cast<char *>("(IIIII)V"),                reinterpret_cast<void *>(jni_gles_vertex_attrib_ptr) },
            { const_cast<char *>("enableVertexAttrib"), const_cast<char *>("(I)V"),                    reinterpret_cast<void *>(jni_gles_enable_va) },
            { const_cast<char *>("disableVertexAttrib"),const_cast<char *>("(I)V"),                    reinterpret_cast<void *>(jni_gles_disable_va) },
            { const_cast<char *>("drawArrays"),         const_cast<char *>("(III)V"),                  reinterpret_cast<void *>(jni_gles_draw_arrays) },
            { const_cast<char *>("getError"),           const_cast<char *>("()I"),                     reinterpret_cast<void *>(jni_gles_get_error) },
        };
        if (env->RegisterNatives(gles_cls, gles_methods,
                                 static_cast<jint>(sizeof(gles_methods) / sizeof(gles_methods[0]))) != 0) {
            if (env->ExceptionCheck()) env->ExceptionDescribe();
            env->ExceptionClear();
        }
    } else {
        env->ExceptionClear();
    }

    /* Register ARM64 (arm64-v8a) in-process interpreter natives on com.afw.AfwArm64 */
    jclass arm64_cls = env->FindClass("com/afw/AfwArm64");
    if (arm64_cls) {
        static const JNINativeMethod arm64_methods[] = {
            { const_cast<char *>("load"),        const_cast<char *>("(Ljava/lang/String;)I"),                    reinterpret_cast<void *>(jni_arm64_load) },
            { const_cast<char *>("loadInitialized"), const_cast<char *>("(Ljava/lang/String;Ljava/lang/Class;)I"), reinterpret_cast<void *>(jni_arm64_load_initialized) },
            { const_cast<char *>("installRuntimeHook"), const_cast<char *>("()Z"), reinterpret_cast<void *>(jni_arm64_install_runtime_hook) },
            { const_cast<char *>("exportedJniSymbols"), const_cast<char *>("(I)[Ljava/lang/String;"), reinterpret_cast<void *>(jni_arm64_exported_symbols) },
            { const_cast<char *>("bindExportedClass"), const_cast<char *>("(ILjava/lang/Class;[Ljava/lang/String;)Z"), reinterpret_cast<void *>(jni_arm64_bind_exported_class) },
            { const_cast<char *>("unload"),      const_cast<char *>("(I)I"),                                     reinterpret_cast<void *>(jni_arm64_unload) },
            { const_cast<char *>("callInt2"),    const_cast<char *>("(ILjava/lang/String;II)I"),                 reinterpret_cast<void *>(jni_arm64_call_int2) },
            { const_cast<char *>("callString0"), const_cast<char *>("(ILjava/lang/String;)Ljava/lang/String;"),  reinterpret_cast<void *>(jni_arm64_call_string0) },
            { const_cast<char *>("callPrimitive"), const_cast<char *>("(ILjava/lang/String;Ljava/lang/String;Ljava/lang/Class;[J)J"), reinterpret_cast<void *>(jni_arm64_call_primitive) },
            { const_cast<char *>("callTypedRaw"), const_cast<char *>("(ILjava/lang/String;Ljava/lang/String;Ljava/lang/Class;[J[Ljava/lang/Object;Ljava/lang/Class;[J)Ljava/lang/Object;"), reinterpret_cast<void *>(jni_arm64_call_typed) },
        };
        if (env->RegisterNatives(arm64_cls, arm64_methods,
                                 static_cast<jint>(sizeof(arm64_methods) / sizeof(arm64_methods[0]))) != 0) {
            if (env->ExceptionCheck()) env->ExceptionDescribe();
            env->ExceptionClear();
        }
    } else {
        env->ExceptionClear();
    }

    /* Register real SQLite 3 host engine bridge on com.afw.AfwSqlite */
    if (g_sqlite_open) {
        jclass sql_cls = env->FindClass("com/afw/AfwSqlite");
        if (sql_cls) {
            static const JNINativeMethod sql_methods[] = {
                { const_cast<char *>("open"),    const_cast<char *>("(Ljava/lang/String;I[Ljava/lang/String;)I"),                                       reinterpret_cast<void *>(jni_sqlite_open) },
                { const_cast<char *>("close"),   const_cast<char *>("(I)I"),                                                                             reinterpret_cast<void *>(jni_sqlite_close) },
                { const_cast<char *>("exec"),    const_cast<char *>("(ILjava/lang/String;[I[J[D[Ljava/lang/Object;[J[Ljava/lang/String;)I"),             reinterpret_cast<void *>(jni_sqlite_exec) },
                { const_cast<char *>("query"),   const_cast<char *>("(ILjava/lang/String;[I[J[D[Ljava/lang/Object;[Ljava/lang/String;)[B"),              reinterpret_cast<void *>(jni_sqlite_query) },
                { const_cast<char *>("errcode"), const_cast<char *>("(I)I"),                                                                             reinterpret_cast<void *>(jni_sqlite_errcode) },
            };
            if (env->RegisterNatives(sql_cls, sql_methods,
                                     static_cast<jint>(sizeof(sql_methods) / sizeof(sql_methods[0]))) != 0) {
                std::fprintf(stderr, "[afw] WARN: RegisterNatives(com/afw/AfwSqlite) failed\n");
                if (env->ExceptionCheck()) env->ExceptionDescribe();
                env->ExceptionClear();
            } else {
                std::printf("[afw] SQLite engine: real SQLite 3 host bridge active\n");
            }
        } else {
            std::fprintf(stderr, "[afw] WARN: FindClass(com/afw/AfwSqlite) failed\n");
            if (env->ExceptionCheck()) env->ExceptionClear();
        }
    } else {
        std::fprintf(stderr, "[afw] WARN: __afw_sqlite_open shim not available\n");
    }

    /* Register AOSP android.graphics.ColorSpace$Rgb natives (normally in libhwui.so).
     * Load with Class.forName(..., false, null) so ColorSpace.<clinit> does not run
     * before RegisterNatives binds nativeCreate. */
    {
        jclass cls_cls = env->FindClass("java/lang/Class");
        jmethodID for_name = cls_cls
            ? env->GetStaticMethodID(cls_cls, "forName",
                    "(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;")
            : nullptr;
        if (for_name) {
            jstring cname = env->NewStringUTF("android.graphics.ColorSpace$Rgb");
            jclass rgb_cls = static_cast<jclass>(
                env->CallStaticObjectMethod(cls_cls, for_name, cname, JNI_FALSE, nullptr));
            if (env->ExceptionCheck()) env->ExceptionClear();
            if (rgb_cls) {
                static const JNINativeMethod m_create = {
                    const_cast<char *>("nativeCreate"),
                    const_cast<char *>("(FFFFFFF[F)J"),
                    reinterpret_cast<void *>(jni_colorspace_rgb_native_create)
                };
                static const JNINativeMethod m_fin = {
                    const_cast<char *>("nativeGetNativeFinalizer"),
                    const_cast<char *>("()J"),
                    reinterpret_cast<void *>(jni_colorspace_rgb_finalizer)
                };
                if (env->RegisterNatives(rgb_cls, &m_create, 1) != 0 && env->ExceptionCheck())
                    env->ExceptionClear();
                if (env->RegisterNatives(rgb_cls, &m_fin, 1) != 0 && env->ExceptionCheck())
                    env->ExceptionClear();
            }
        }
        if (env->ExceptionCheck()) env->ExceptionClear();
    }

    /* Route Java DNS (libcore.io.Linux.android_getaddrinfo) through host OS getaddrinfo
     * (Winsock2 on Windows) since Android's /dev/socket/dnsproxyd daemon does not exist on Windows.
     * Force Libcore.<clinit> first so libjavacore.so registers its natives before our override. */
    if (g_net_resolve_host) {
        jclass libcore_cls = env->FindClass("libcore/io/Libcore");
        if (libcore_cls) {
            jfieldID os_fid = env->GetStaticFieldID(libcore_cls, "os", "Llibcore/io/Os;");
            if (os_fid) {
                jobject os_obj = env->GetStaticObjectField(libcore_cls, os_fid);
                if (os_obj) env->DeleteLocalRef(os_obj);
            }
            if (env->ExceptionCheck()) env->ExceptionClear();
        } else if (env->ExceptionCheck()) {
            env->ExceptionClear();
        }

        jclass linux_cls = env->FindClass("libcore/io/Linux");
        if (linux_cls) {
            static const JNINativeMethod m_gai = {
                const_cast<char *>("android_getaddrinfo"),
                const_cast<char *>("(Ljava/lang/String;Landroid/system/StructAddrinfo;I)[Ljava/net/InetAddress;"),
                reinterpret_cast<void *>(jni_android_getaddrinfo)
            };
            if (env->RegisterNatives(linux_cls, &m_gai, 1) != 0) {
                std::fprintf(stderr, "[afw] WARN: RegisterNatives(libcore/io/Linux.android_getaddrinfo) failed\n");
                if (env->ExceptionCheck()) env->ExceptionClear();
            } else {
                std::printf("[afw] DNS hook: libcore.io.Linux.android_getaddrinfo -> host OS\n");
            }
        } else if (env->ExceptionCheck()) {
            std::fprintf(stderr, "[afw] WARN: FindClass(libcore/io/Linux) failed\n");
            env->ExceptionClear();
        }
    } else {
        std::fprintf(stderr, "[afw] WARN: __afw_net_resolve_host shim not available\n");
    }

    jclass launcher_cls = env->FindClass("com/afw/AfwLauncher");
    if (!launcher_cls) {
        if (env->ExceptionCheck()) env->ExceptionDescribe();
        std::fprintf(stderr, "[afw] FAIL: FindClass(com/afw/AfwLauncher) failed\n");
        vm->DestroyJavaVM();
        return 1;
    }
    std::string compat_jar;
    {
        size_t sl = fw_jar.find_last_of('/');
        std::string fw_dir = (sl == std::string::npos) ? "." : fw_jar.substr(0, sl);
        std::string cand = fw_dir + "/afw-compat.jar";
        struct stat st{};
        if (stat(cand.c_str(), &st) == 0 && st.st_size > 0) {
            compat_jar = cand;
        }
    }

    jmethodID launch_mid3 = env->GetStaticMethodID(launcher_cls, "launch", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)I");
    jint exit_rc = 1;
    jstring japk  = env->NewStringUTF(apk_path.c_str());
    jstring jdata = env->NewStringUTF(data_dir.c_str());
    if (launch_mid3) {
        jstring jcompat = compat_jar.empty() ? nullptr : env->NewStringUTF(compat_jar.c_str());
        exit_rc = env->CallStaticIntMethod(launcher_cls, launch_mid3, japk, jdata, jcompat);
    } else {
        env->ExceptionClear();
        jmethodID launch_mid = env->GetStaticMethodID(launcher_cls, "launch", "(Ljava/lang/String;Ljava/lang/String;)I");
        if (!launch_mid) {
            if (env->ExceptionCheck()) env->ExceptionDescribe();
            std::fprintf(stderr, "[afw] FAIL: GetStaticMethodID(AfwLauncher.launch) failed\n");
            vm->DestroyJavaVM();
            return 1;
        }
        exit_rc = env->CallStaticIntMethod(launcher_cls, launch_mid, japk, jdata);
    }
    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
        exit_rc = 1;
    }

    /* Real Android apps spawn non-daemon HandlerThread / ExecutorService workers;
     * DestroyJavaVM() waits indefinitely for them (WaitForOtherNonDaemonThreadsToExit).
     * Flush stdio and terminate cleanly just like Android's Process.killProcess. */
    std::fflush(stdout);
    std::fflush(stderr);
    _exit(static_cast<int>(exit_rc));
}
