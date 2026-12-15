#ifndef AFW_MODULE_LIFECYCLE_H
#define AFW_MODULE_LIFECYCLE_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Unified Stage 6 Lazy Loading Module Lifecycle states. */
typedef enum {
    AFW_MOD_UNINITIALIZED = 0,
    AFW_MOD_INITIALIZING  = 1,
    AFW_MOD_READY         = 2,
    AFW_MOD_FAILED        = 3,
    AFW_MOD_SHUTDOWN      = 4
} afw_module_state_t;

/* Canonical lazy-loaded runtime subsystems (Agent 1 + coordinated hooks for Agents 2 & 3). */
typedef enum {
    AFW_MOD_ARM64            = 0,  /* Coordinated with Agent 2 (ARM64 translator/JIT) */
    AFW_MOD_WEBVIEW2         = 1,
    AFW_MOD_OPENGL_ANGLE     = 2,  /* Coordinated with Agent 3 (ANGLE / GLES) */
    AFW_MOD_MEDIA_FOUNDATION = 3,
    AFW_MOD_AUDIO            = 4,
    AFW_MOD_CAMERA           = 5,
    AFW_MOD_BLUETOOTH        = 6,
    AFW_MOD_LOCATION         = 7,
    AFW_MOD_SENSORS          = 8,
    AFW_MOD_GOOGLE_SERVICES  = 9,
    AFW_MOD_SQLITE_DB        = 10,
    AFW_MOD_FONT_CACHES      = 11, /* Coordinated with Agent 3 (DirectWrite / APK fonts) */
    AFW_MOD_NETWORK          = 12,
    AFW_MOD_GPU_D2D          = 13, /* Coordinated with Agent 3 (Direct2D / GPU display) */
    AFW_MOD_COUNT            = 14
} afw_module_id_t;

typedef int  (*afw_module_init_fn)(void *ud);
typedef void (*afw_module_shutdown_fn)(void *ud);

/* Reset registry (for unit tests only; shuts down nothing, zeroes all state). */
void afw_module_reset_all_for_test(void);

/* Register init/shutdown callbacks for a module (safe before first acquire). */
int afw_module_register(afw_module_id_t id,
                        afw_module_init_fn init_fn,
                        afw_module_shutdown_fn shutdown_fn,
                        void *ud);

/* Thread-safe lazy acquire: initializes once on first demand, concurrent callers wait.
 * Returns 0 on READY, -1 on FAILED/invalid.
 * If retry_failed != 0, a module in AFW_MOD_FAILED may be retried cleanly. */
int afw_module_acquire_ex(afw_module_id_t id, int retry_failed);
int afw_module_acquire(afw_module_id_t id);

/* Mark a module READY when initialized externally (e.g. from Agent 2/3 code paths). */
int afw_module_mark_external_ready(afw_module_id_t id);

/* Shut down one module (transitions READY -> SHUTDOWN) or all READY modules in reverse init order. */
int  afw_module_shutdown(afw_module_id_t id);
void afw_module_shutdown_all(void);

/* Introspection for telemetry & tests. */
afw_module_state_t afw_module_get_state(afw_module_id_t id);
const char        *afw_module_name(afw_module_id_t id);
const char        *afw_module_state_name(afw_module_state_t st);
uint32_t           afw_module_init_count(afw_module_id_t id);
uint64_t           afw_module_init_us(afw_module_id_t id);

/* Print crisp [afw] lazy_modules: ready=[...] uninitialized=[...] summary. */
void afw_module_print_report(void);

#ifdef __cplusplus
}
#endif

#endif /* AFW_MODULE_LIFECYCLE_H */
