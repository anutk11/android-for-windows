/*
 * perf_lifecycle_test.c - Unit tests for Stage 4 (startup_prof),
 * Stage 5 (VMA per-component memory profiler), and Stage 6 (thread-safe
 * 5-state lazy-loading module_lifecycle).
 */
#include <assert.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "../src/startup_prof.h"
#include "../src/module_lifecycle.h"
#include "../src/vma.h"

#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#else
#include <pthread.h>
#include <unistd.h>
#endif

static int g_pass, g_fail;
#define CHECK(cond, msg) do { \
    if (cond) { g_pass++; } \
    else { g_fail++; fprintf(stderr, "FAIL: %s (line %d)\n", msg, __LINE__); } \
} while (0)

static void sleep_ms_portable(int ms) {
#if defined(_WIN32)
    Sleep((DWORD)ms);
#else
    usleep((useconds_t)ms * 1000u);
#endif
}

/* ---- Stage 4 tests ---- */
static void test_startup_prof(void) {
    afw_prof_snapshot s;
    afw_prof_reset_for_test();
    afw_prof_add_us(AFW_PROF_ELF_MAP, 1200);
    afw_prof_add_us(AFW_PROF_ELF_MAP, 800);
    afw_prof_add_us(AFW_PROF_ELF_RELOC, 500);
    afw_prof_add_us(AFW_PROF_ELF_PATCH, 9500);
    afw_prof_add_us(AFW_PROF_TLS_INIT, 300);

    afw_prof_record_lib("/system/lib64/libc.so", 100, 50, 2000);
    afw_prof_record_lib("/apex/art/lib64/libart.so", 500, 200, 7000);
    afw_prof_record_lib("/system/lib64/libm.so", 20, 10, 50);

    afw_prof_snapshot_get(&s);
    CHECK(s.phase_us[AFW_PROF_ELF_MAP] == 2000, "ELF_MAP cumulative us");
    CHECK(s.phase_calls[AFW_PROF_ELF_MAP] == 2, "ELF_MAP call count");
    CHECK(s.phase_us[AFW_PROF_ELF_PATCH] == 9500, "ELF_PATCH cumulative us");
    CHECK(s.lib_count == 3, "recorded lib count");
    CHECK(s.top_lib_count == 3, "top lib count");
    CHECK(strcmp(s.top_libs[0].name, "libart.so") == 0, "slowest lib sorted first");
    CHECK(strcmp(s.top_libs[1].name, "libc.so") == 0, "second slowest lib sorted second");
    afw_prof_print_summary();
}

/* ---- Stage 5 tests ---- */
static void test_vma_mem_profile(void) {
    afw_vma_mem_stats st;
    int64_t a1 = afw_mmap(0, 256 * 1024, LNX_PROT_READ | LNX_PROT_WRITE,
                          LNX_MAP_PRIVATE | LNX_MAP_ANONYMOUS, -1, 0);
    int64_t a2 = afw_mmap(0, 512 * 1024, 0 /* PROT_NONE */,
                          LNX_MAP_PRIVATE | LNX_MAP_ANONYMOUS, -1, 0);
    CHECK(a1 > 0 && a2 > 0, "vma test mappings succeeded");
    afw_vma_collect_mem_stats(&st);
    CHECK(st.anon_committed_bytes >= 256 * 1024, "committed bytes tracks RW anon mapping");
    CHECK(st.anon_reserved_bytes >= (256 + 512) * 1024, "reserved bytes includes PROT_NONE");
    CHECK(st.anon_committed_bytes < st.anon_reserved_bytes, "PROT_NONE does not count as committed");
    CHECK(st.top_anon_count >= 1 && st.top_anon_commit_bytes[0] >= 256 * 1024, "top anon list tracks largest");
    afw_vma_print_mem_profile();
    CHECK(afw_munmap((uint64_t)a1, 256 * 1024) == 0, "munmap a1");
    CHECK(afw_munmap((uint64_t)a2, 512 * 1024) == 0, "munmap a2");
}

/* ---- Stage 6 tests (multi-threaded racing acquire + nested dep + fail/retry + LIFO shutdown) ---- */
static volatile int g_slow_init_calls;
static int g_shutdown_seq[4];
static int g_shutdown_pos;

static int slow_init_fn(void *ud) {
    (void)ud;
    sleep_ms_portable(20);
    g_slow_init_calls++;
    return 0;
}

static void rec_shutdown_fn(void *ud) {
    int id = *(int *)ud;
    if (g_shutdown_pos < 4) g_shutdown_seq[g_shutdown_pos++] = id;
}

static int g_fail_once_flag;
static int fail_once_init_fn(void *ud) {
    (void)ud;
    if (!g_fail_once_flag) {
        g_fail_once_flag = 1;
        return -1;
    }
    return 0;
}

static int nested_outer_init(void *ud) {
    (void)ud;
    /* Must NOT deadlock when acquiring another module inside init_fn */
    return afw_module_acquire(AFW_MOD_SQLITE_DB);
}

#if defined(_WIN32)
static DWORD WINAPI racer_thread(LPVOID unused) {
    (void)unused;
    return (DWORD)(afw_module_acquire(AFW_MOD_ARM64) == 0 ? 0 : 1);
}
#else
static void *racer_thread(void *unused) {
    (void)unused;
    return (void *)(intptr_t)(afw_module_acquire(AFW_MOD_ARM64) == 0 ? 0 : 1);
}
#endif

static void test_module_lifecycle(void) {
    static int id_arm64 = AFW_MOD_ARM64;
    static int id_sql   = AFW_MOD_SQLITE_DB;
    static int id_web   = AFW_MOD_WEBVIEW2;
    int i;

    afw_module_reset_all_for_test();
    g_slow_init_calls = 0;
    g_shutdown_pos = 0;
    g_fail_once_flag = 0;

    CHECK(afw_module_get_state(AFW_MOD_ARM64) == AFW_MOD_UNINITIALIZED, "starts Uninitialized");
    CHECK(afw_module_get_state(AFW_MOD_CAMERA) == AFW_MOD_UNINITIALIZED, "camera stays Uninitialized");

    afw_module_register(AFW_MOD_ARM64, slow_init_fn, rec_shutdown_fn, &id_arm64);
    afw_module_register(AFW_MOD_SQLITE_DB, NULL, rec_shutdown_fn, &id_sql);
    afw_module_register(AFW_MOD_WEBVIEW2, nested_outer_init, rec_shutdown_fn, &id_web);
    afw_module_register(AFW_MOD_OPENGL_ANGLE, fail_once_init_fn, NULL, NULL);

    /* 6 threads race to acquire AFW_MOD_ARM64 simultaneously -> must initialize EXACTLY ONCE */
#if defined(_WIN32)
    HANDLE th[6];
    for (i = 0; i < 6; i++) th[i] = CreateThread(NULL, 0, racer_thread, NULL, 0, NULL);
    WaitForMultipleObjects(6, th, TRUE, INFINITE);
    for (i = 0; i < 6; i++) {
        DWORD code = 1;
        GetExitCodeThread(th[i], &code);
        CHECK(code == 0, "racer thread acquire succeeded");
        CloseHandle(th[i]);
    }
#else
    pthread_t th[6];
    for (i = 0; i < 6; i++) pthread_create(&th[i], NULL, racer_thread, NULL);
    for (i = 0; i < 6; i++) {
        void *ret = NULL;
        pthread_join(th[i], &ret);
        CHECK((intptr_t)ret == 0, "racer thread acquire succeeded");
    }
#endif
    CHECK(g_slow_init_calls == 1, "concurrent acquire ran init_fn exactly once");
    CHECK(afw_module_init_count(AFW_MOD_ARM64) == 1, "init_count == 1");
    CHECK(afw_module_get_state(AFW_MOD_ARM64) == AFW_MOD_READY, "state is Ready");

    /* Nested acquire (WEBVIEW2 -> SQLITE_DB) must succeed without deadlock */
    CHECK(afw_module_acquire(AFW_MOD_WEBVIEW2) == 0, "nested acquire succeeded");
    CHECK(afw_module_get_state(AFW_MOD_SQLITE_DB) == AFW_MOD_READY, "nested dependency Ready");
    CHECK(afw_module_get_state(AFW_MOD_WEBVIEW2) == AFW_MOD_READY, "outer module Ready");

    /* Failure state sticks unless retry_failed=1 */
    CHECK(afw_module_acquire(AFW_MOD_OPENGL_ANGLE) != 0, "first acquire fails");
    CHECK(afw_module_get_state(AFW_MOD_OPENGL_ANGLE) == AFW_MOD_FAILED, "state is Failed");
    CHECK(afw_module_acquire(AFW_MOD_OPENGL_ANGLE) != 0, "default acquire does not retry Failed");
    CHECK(afw_module_acquire_ex(AFW_MOD_OPENGL_ANGLE, 1) == 0, "explicit retry_failed recovers to Ready");
    CHECK(afw_module_get_state(AFW_MOD_OPENGL_ANGLE) == AFW_MOD_READY, "recovered Ready");

    /* Untouched heavy modules stay UNINITIALIZED */
    CHECK(afw_module_get_state(AFW_MOD_MEDIA_FOUNDATION) == AFW_MOD_UNINITIALIZED, "media_foundation untouched");
    CHECK(afw_module_get_state(AFW_MOD_BLUETOOTH) == AFW_MOD_UNINITIALIZED, "bluetooth untouched");
    afw_module_print_report();

    /* LIFO shutdown order: WEBVIEW2 (3rd) -> SQLITE_DB (2nd) -> ARM64 (1st) */
    afw_module_shutdown_all();
    CHECK(afw_module_get_state(AFW_MOD_ARM64) == AFW_MOD_SHUTDOWN, "ARM64 Shutdown");
    CHECK(g_shutdown_pos == 3, "3 shutdown hooks executed");
    CHECK(g_shutdown_seq[0] == AFW_MOD_WEBVIEW2 &&
          g_shutdown_seq[1] == AFW_MOD_SQLITE_DB &&
          g_shutdown_seq[2] == AFW_MOD_ARM64, "LIFO reverse init shutdown order");

    /* Safe re-initialization after Shutdown */
    CHECK(afw_module_acquire(AFW_MOD_ARM64) == 0, "re-init after Shutdown succeeds");
    CHECK(afw_module_init_count(AFW_MOD_ARM64) == 2, "re-init incremented init_count");
    afw_module_shutdown_all();
}

int main(void) {
    test_startup_prof();
    test_vma_mem_profile();
    test_module_lifecycle();
    printf("perf_lifecycle_test: %d passed, %d failed\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
