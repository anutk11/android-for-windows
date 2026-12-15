#ifndef AFW_STARTUP_PROF_H
#define AFW_STARTUP_PROF_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef enum {
    AFW_PROF_PROCESS_INIT = 0,
    AFW_PROF_ELF_MAP      = 1,
    AFW_PROF_ELF_RELOC    = 2,
    AFW_PROF_ELF_PATCH    = 3,
    AFW_PROF_TLS_INIT     = 4,
    AFW_PROF_ART_LAUNCH   = 5,
    AFW_PROF_COUNT        = 6
} afw_prof_phase;

typedef struct {
    char     name[64];
    uint64_t map_us;
    uint64_t reloc_us;
    uint64_t patch_us;
    uint64_t total_us;
} afw_prof_lib_entry;

typedef struct {
    uint64_t since_start_us;
    uint64_t phase_us[AFW_PROF_COUNT];
    uint32_t phase_calls[AFW_PROF_COUNT];
    uint32_t lib_count;
    afw_prof_lib_entry top_libs[8];
    uint32_t top_lib_count;
} afw_prof_snapshot;

/* Monotonic microsecond clock (QPC on Windows, CLOCK_MONOTONIC on POSIX). */
uint64_t afw_prof_now_us(void);

/* Mark process start (idempotent unless reset is called in unit tests). */
void afw_prof_mark_start(void);
void afw_prof_reset_for_test(void);

/* Add elapsed microseconds to a native startup phase (thread-safe). */
void afw_prof_add_us(afw_prof_phase phase, uint64_t delta_us);

/* Record per-library ELF load/reloc/patch timings to surface top-5 bottlenecks. */
void afw_prof_record_lib(const char *path_or_soname,
                         uint64_t map_us, uint64_t reloc_us, uint64_t patch_us);

/* Copy current profiler snapshot (thread-safe). */
void afw_prof_snapshot_get(afw_prof_snapshot *out);

/* Print structured [afw] native_startup_prof and top slowest ELF libraries. */
void afw_prof_print_summary(void);

#ifdef __cplusplus
}
#endif

#endif /* AFW_STARTUP_PROF_H */
