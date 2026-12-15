/*
 * startup_prof.c - Stage 4 high-resolution native startup phase profiler.
 *
 * Measures exact time spent in process init, ELF mapping, relocations,
 * Zydis/CFG code patching, TLS init, and ART launch, and tracks the slowest
 * ELF libraries so top-5 startup bottlenecks are always backed by [נמדד] data.
 */
#include "startup_prof.h"

#include <stdio.h>
#include <string.h>

#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
static SRWLOCK g_prof_lock = SRWLOCK_INIT;
#define PLOCK()   AcquireSRWLockExclusive(&g_prof_lock)
#define PUNLOCK() ReleaseSRWLockExclusive(&g_prof_lock)

uint64_t afw_prof_now_us(void) {
    static LARGE_INTEGER freq;
    LARGE_INTEGER now;
    if (freq.QuadPart == 0) QueryPerformanceFrequency(&freq);
    QueryPerformanceCounter(&now);
    if (freq.QuadPart <= 0) return 0;
    return (uint64_t)((now.QuadPart * 1000000ULL) / (uint64_t)freq.QuadPart);
}
#else
#include <pthread.h>
#include <time.h>
static pthread_mutex_t g_prof_lock = PTHREAD_MUTEX_INITIALIZER;
#define PLOCK()   pthread_mutex_lock(&g_prof_lock)
#define PUNLOCK() pthread_mutex_unlock(&g_prof_lock)

uint64_t afw_prof_now_us(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return 0;
    return (uint64_t)ts.tv_sec * 1000000ULL + (uint64_t)(ts.tv_nsec / 1000ULL);
}
#endif

#define MAX_PROF_LIBS 64

static uint64_t g_start_us;
static uint64_t g_phase_us[AFW_PROF_COUNT];
static uint32_t g_phase_calls[AFW_PROF_COUNT];
static afw_prof_lib_entry g_libs[MAX_PROF_LIBS];
static uint32_t g_lib_count;

void afw_prof_mark_start(void) {
    uint64_t now = afw_prof_now_us();
    PLOCK();
    if (g_start_us == 0) g_start_us = now;
    PUNLOCK();
}

void afw_prof_reset_for_test(void) {
    PLOCK();
    g_start_us = afw_prof_now_us();
    memset(g_phase_us, 0, sizeof g_phase_us);
    memset(g_phase_calls, 0, sizeof g_phase_calls);
    memset(g_libs, 0, sizeof g_libs);
    g_lib_count = 0;
    PUNLOCK();
}

void afw_prof_add_us(afw_prof_phase phase, uint64_t delta_us) {
    if ((int)phase < 0 || phase >= AFW_PROF_COUNT) return;
    PLOCK();
    if (g_start_us == 0) g_start_us = afw_prof_now_us();
    g_phase_us[phase] += delta_us;
    g_phase_calls[phase] += 1;
    PUNLOCK();
}

static const char *base_name(const char *p) {
    const char *s, *b = p ? p : "?";
    if (!p) return "?";
    for (s = p; *s; s++) {
        if (*s == '/' || *s == '\\') b = s + 1;
    }
    return b[0] ? b : p;
}

void afw_prof_record_lib(const char *path_or_soname,
                         uint64_t map_us, uint64_t reloc_us, uint64_t patch_us) {
    const char *bn = base_name(path_or_soname);
    uint64_t total = map_us + reloc_us + patch_us;
    PLOCK();
    if (g_start_us == 0) g_start_us = afw_prof_now_us();
    if (g_lib_count < MAX_PROF_LIBS) {
        afw_prof_lib_entry *e = &g_libs[g_lib_count++];
        snprintf(e->name, sizeof e->name, "%s", bn);
        e->map_us = map_us;
        e->reloc_us = reloc_us;
        e->patch_us = patch_us;
        e->total_us = total;
    } else {
        /* Replace smallest entry if this library is slower */
        uint32_t min_i = 0, i;
        for (i = 1; i < MAX_PROF_LIBS; i++) {
            if (g_libs[i].total_us < g_libs[min_i].total_us) min_i = i;
        }
        if (total > g_libs[min_i].total_us) {
            afw_prof_lib_entry *e = &g_libs[min_i];
            snprintf(e->name, sizeof e->name, "%s", bn);
            e->map_us = map_us;
            e->reloc_us = reloc_us;
            e->patch_us = patch_us;
            e->total_us = total;
        }
    }
    PUNLOCK();
}

void afw_prof_snapshot_get(afw_prof_snapshot *out) {
    afw_prof_lib_entry tmp[MAX_PROF_LIBS];
    uint32_t n, i, j;
    uint64_t now;
    if (!out) return;
    memset(out, 0, sizeof *out);
    now = afw_prof_now_us();

    PLOCK();
    out->since_start_us = (g_start_us > 0 && now >= g_start_us) ? (now - g_start_us) : 0;
    memcpy(out->phase_us, g_phase_us, sizeof g_phase_us);
    memcpy(out->phase_calls, g_phase_calls, sizeof g_phase_calls);
    out->lib_count = g_lib_count;
    n = g_lib_count < MAX_PROF_LIBS ? g_lib_count : MAX_PROF_LIBS;
    if (n > 0) memcpy(tmp, g_libs, n * sizeof(afw_prof_lib_entry));
    PUNLOCK();

    /* Selection sort top 8 slowest libraries descending by total_us */
    out->top_lib_count = n < 8 ? n : 8;
    for (i = 0; i < out->top_lib_count; i++) {
        uint32_t best = i;
        for (j = i + 1; j < n; j++) {
            if (tmp[j].total_us > tmp[best].total_us) best = j;
        }
        if (best != i) {
            afw_prof_lib_entry sw = tmp[i];
            tmp[i] = tmp[best];
            tmp[best] = sw;
        }
        out->top_libs[i] = tmp[i];
    }
}

void afw_prof_print_summary(void) {
    afw_prof_snapshot s;
    uint32_t i;
    afw_prof_snapshot_get(&s);
    printf("[afw] native_startup_prof: since_start_ms=%.2f elf_libs=%u "
           "process_init_ms=%.2f elf_map_ms=%.2f reloc_ms=%.2f elf_patch_ms=%.2f "
           "tls_init_ms=%.2f art_launch_ms=%.2f\n",
           s.since_start_us / 1000.0,
           s.lib_count,
           s.phase_us[AFW_PROF_PROCESS_INIT] / 1000.0,
           s.phase_us[AFW_PROF_ELF_MAP] / 1000.0,
           s.phase_us[AFW_PROF_ELF_RELOC] / 1000.0,
           s.phase_us[AFW_PROF_ELF_PATCH] / 1000.0,
           s.phase_us[AFW_PROF_TLS_INIT] / 1000.0,
           s.phase_us[AFW_PROF_ART_LAUNCH] / 1000.0);
    if (s.top_lib_count > 0) {
        uint32_t show = s.top_lib_count < 5 ? s.top_lib_count : 5;
        printf("[afw] native_top_libs:");
        for (i = 0; i < show; i++) {
            printf(" %s=%.1fms(map=%.1f,reloc=%.1f,patch=%.1f)",
                   s.top_libs[i].name,
                   s.top_libs[i].total_us / 1000.0,
                   s.top_libs[i].map_us / 1000.0,
                   s.top_libs[i].reloc_us / 1000.0,
                   s.top_libs[i].patch_us / 1000.0);
        }
        printf("\n");
    }
}
