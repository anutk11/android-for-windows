/*
 * module_lifecycle.c - Stage 6 unified thread-safe Lazy Loading lifecycle manager.
 *
 * State machine:
 *   UNINITIALIZED -> INITIALIZING -> READY | FAILED
 *   READY         -> SHUTDOWN
 *   SHUTDOWN      -> INITIALIZING (re-init safe)
 *   FAILED        -> INITIALIZING (when acquired with retry_failed=1)
 *
 * Concurrency guarantee:
 *   - Init callbacks execute OUTSIDE the registry lock so nested dependencies
 *     (e.g. module A acquiring module B) never deadlock.
 *   - Concurrent callers racing on the same module wait on a condition variable
 *     until the single active initializer finishes, ensuring zero double-init.
 */
#include "module_lifecycle.h"
#include "startup_prof.h"

#include <stdio.h>
#include <string.h>

#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
static SRWLOCK g_mod_lock = SRWLOCK_INIT;
static CONDITION_VARIABLE g_mod_cv = CONDITION_VARIABLE_INIT;
#define MLOCK()    AcquireSRWLockExclusive(&g_mod_lock)
#define MUNLOCK()  ReleaseSRWLockExclusive(&g_mod_lock)
#define MWAIT()    SleepConditionVariableSRW(&g_mod_cv, &g_mod_lock, INFINITE, 0)
#define MBROAD()   WakeAllConditionVariable(&g_mod_cv)
#else
#include <pthread.h>
static pthread_mutex_t g_mod_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t  g_mod_cv   = PTHREAD_COND_INITIALIZER;
#define MLOCK()    pthread_mutex_lock(&g_mod_lock)
#define MUNLOCK()  pthread_mutex_unlock(&g_mod_lock)
#define MWAIT()    pthread_cond_wait(&g_mod_cv, &g_mod_lock)
#define MBROAD()   pthread_cond_broadcast(&g_mod_cv)
#endif

typedef struct {
    afw_module_state_t     state;
    afw_module_init_fn     init_fn;
    afw_module_shutdown_fn shutdown_fn;
    void                  *ud;
    uint32_t               init_count;
    uint32_t               init_order;
    uint64_t               init_us;
} mod_slot;

static mod_slot g_mods[AFW_MOD_COUNT];
static uint32_t g_order_seq;

static const char *const kModNames[AFW_MOD_COUNT] = {
    "arm64_translator",
    "webview2",
    "opengl_angle",
    "media_foundation",
    "audio",
    "camera",
    "bluetooth",
    "location",
    "sensors",
    "google_services",
    "sqlite_db",
    "font_caches",
    "network_winsock",
    "gpu_d2d"
};

const char *afw_module_name(afw_module_id_t id) {
    if ((int)id < 0 || id >= AFW_MOD_COUNT) return "unknown";
    return kModNames[id];
}

const char *afw_module_state_name(afw_module_state_t st) {
    switch (st) {
    case AFW_MOD_UNINITIALIZED: return "Uninitialized";
    case AFW_MOD_INITIALIZING:  return "Initializing";
    case AFW_MOD_READY:         return "Ready";
    case AFW_MOD_FAILED:        return "Failed";
    case AFW_MOD_SHUTDOWN:      return "Shutdown";
    default:                    return "Unknown";
    }
}

void afw_module_reset_all_for_test(void) {
    MLOCK();
    memset(g_mods, 0, sizeof g_mods);
    g_order_seq = 0;
    MBROAD();
    MUNLOCK();
}

int afw_module_register(afw_module_id_t id,
                        afw_module_init_fn init_fn,
                        afw_module_shutdown_fn shutdown_fn,
                        void *ud) {
    if ((int)id < 0 || id >= AFW_MOD_COUNT) return -1;
    MLOCK();
    if (g_mods[id].state == AFW_MOD_INITIALIZING) {
        MUNLOCK();
        return -1;
    }
    g_mods[id].init_fn = init_fn;
    g_mods[id].shutdown_fn = shutdown_fn;
    g_mods[id].ud = ud;
    MUNLOCK();
    return 0;
}

int afw_module_acquire_ex(afw_module_id_t id, int retry_failed) {
    afw_module_init_fn fn;
    void *ud;
    uint64_t t0, elapsed;
    int rc;

    if ((int)id < 0 || id >= AFW_MOD_COUNT) return -1;

    MLOCK();
    for (;;) {
        afw_module_state_t st = g_mods[id].state;
        if (st == AFW_MOD_READY) {
            MUNLOCK();
            return 0;
        }
        if (st == AFW_MOD_FAILED && !retry_failed) {
            MUNLOCK();
            return -1;
        }
        if (st == AFW_MOD_INITIALIZING) {
            MWAIT();
            continue;
        }
        /* Claim initialization ownership: UNINITIALIZED / SHUTDOWN / retryable FAILED -> INITIALIZING */
        g_mods[id].state = AFW_MOD_INITIALIZING;
        fn = g_mods[id].init_fn;
        ud = g_mods[id].ud;
        break;
    }
    MUNLOCK();

    t0 = afw_prof_now_us();
    rc = fn ? fn(ud) : 0;
    elapsed = afw_prof_now_us() - t0;

    MLOCK();
    g_mods[id].init_count += 1;
    g_mods[id].init_us = elapsed;
    if (rc == 0) {
        g_mods[id].state = AFW_MOD_READY;
        g_mods[id].init_order = ++g_order_seq;
    } else {
        g_mods[id].state = AFW_MOD_FAILED;
    }
    MBROAD();
    MUNLOCK();
    return rc == 0 ? 0 : -1;
}

int afw_module_acquire(afw_module_id_t id) {
    return afw_module_acquire_ex(id, 0);
}

int afw_module_mark_external_ready(afw_module_id_t id) {
    if ((int)id < 0 || id >= AFW_MOD_COUNT) return -1;
    MLOCK();
    if (g_mods[id].state != AFW_MOD_READY) {
        g_mods[id].state = AFW_MOD_READY;
        g_mods[id].init_count += 1;
        g_mods[id].init_order = ++g_order_seq;
        MBROAD();
    }
    MUNLOCK();
    return 0;
}

int afw_module_shutdown(afw_module_id_t id) {
    afw_module_shutdown_fn sfn = NULL;
    void *ud = NULL;
    if ((int)id < 0 || id >= AFW_MOD_COUNT) return -1;

    MLOCK();
    while (g_mods[id].state == AFW_MOD_INITIALIZING) {
        MWAIT();
    }
    if (g_mods[id].state != AFW_MOD_READY) {
        MUNLOCK();
        return 0;
    }
    sfn = g_mods[id].shutdown_fn;
    ud = g_mods[id].ud;
    g_mods[id].state = AFW_MOD_SHUTDOWN;
    MBROAD();
    MUNLOCK();

    if (sfn) sfn(ud);
    return 0;
}

void afw_module_shutdown_all(void) {
    int order[AFW_MOD_COUNT];
    uint32_t ord_val[AFW_MOD_COUNT];
    int n = 0, i, j;

    MLOCK();
    for (i = 0; i < AFW_MOD_COUNT; i++) {
        if (g_mods[i].state == AFW_MOD_READY) {
            order[n] = i;
            ord_val[n] = g_mods[i].init_order;
            n++;
        }
    }
    MUNLOCK();

    /* Reverse initialization order (LIFO shutdown) */
    for (i = 0; i < n; i++) {
        int best = i;
        for (j = i + 1; j < n; j++) {
            if (ord_val[j] > ord_val[best]) best = j;
        }
        if (best != i) {
            int ti = order[i]; order[i] = order[best]; order[best] = ti;
            uint32_t tv = ord_val[i]; ord_val[i] = ord_val[best]; ord_val[best] = tv;
        }
        (void)afw_module_shutdown((afw_module_id_t)order[i]);
    }
}

afw_module_state_t afw_module_get_state(afw_module_id_t id) {
    afw_module_state_t st;
    if ((int)id < 0 || id >= AFW_MOD_COUNT) return AFW_MOD_UNINITIALIZED;
    MLOCK();
    st = g_mods[id].state;
    MUNLOCK();
    return st;
}

uint32_t afw_module_init_count(afw_module_id_t id) {
    uint32_t c;
    if ((int)id < 0 || id >= AFW_MOD_COUNT) return 0;
    MLOCK();
    c = g_mods[id].init_count;
    MUNLOCK();
    return c;
}

uint64_t afw_module_init_us(afw_module_id_t id) {
    uint64_t u;
    if ((int)id < 0 || id >= AFW_MOD_COUNT) return 0;
    MLOCK();
    u = g_mods[id].init_us;
    MUNLOCK();
    return u;
}

void afw_module_print_report(void) {
    int i, first = 1;
    printf("[afw] lazy_modules: ready=[");
    for (i = 0; i < AFW_MOD_COUNT; i++) {
        if (afw_module_get_state((afw_module_id_t)i) == AFW_MOD_READY) {
            printf("%s%s(%.1fms)", first ? "" : ",", kModNames[i],
                   afw_module_init_us((afw_module_id_t)i) / 1000.0);
            first = 0;
        }
    }
    printf("] uninitialized=[");
    first = 1;
    for (i = 0; i < AFW_MOD_COUNT; i++) {
        if (afw_module_get_state((afw_module_id_t)i) == AFW_MOD_UNINITIALIZED) {
            printf("%s%s", first ? "" : ",", kModNames[i]);
            first = 0;
        }
    }
    printf("]\n");
}
