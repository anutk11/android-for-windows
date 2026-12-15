/*
 * arm64_emu.c - In-process AArch64 (arm64-v8a) ELF64 loader + ARMv8-A
 * user-mode CPU interpreter + JNIEnv vtable bridge.
 */
#include "arm64_emu.h"
#include "arm64_cpu.h"
#include "arm64_jit.h"
#include "arm64_zlib_bridge.h"
#include "fd.h"

#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define EM_AARCH64           183
#define PT_LOAD              1
#define PT_DYNAMIC           2
#define DT_NULL              0
#define DT_NEEDED            1
#define DT_PLTRELSZ          2
#define DT_HASH              4
#define DT_STRTAB            5
#define DT_SYMTAB            6
#define DT_RELA              7
#define DT_RELASZ            8
#define DT_RELAENT           9
#define DT_STRSZ             10
#define DT_SYMENT            11
#define DT_SONAME            14
#define DT_INIT              12
#define DT_PLTREL            20
#define DT_JMPREL            23
#define DT_INIT_ARRAY        25
#define DT_INIT_ARRAYSZ      27
#define DT_RELRSZ            35
#define DT_RELR              36
#define DT_RELRENT           37
#define DT_GNU_HASH          0x6ffffef5
#define DT_ANDROID_RELA      0x60000011
#define DT_ANDROID_RELASZ    0x60000012

#define R_AARCH64_ABS64      257
#define R_AARCH64_GLOB_DAT   1025
#define R_AARCH64_JUMP_SLOT  1026
#define R_AARCH64_RELATIVE   1027

#define MAX_ARM64_LIBS       32
#define MAX_ARM64_IMPORTS    1024
#define ARM64_STACK_SIZE     (512 * 1024)
#define ARM64_MAX_STEPS      50000000ULL

/* Sentinel PC ranges (non-canonical / high addresses never mapped by OS) */
#define ARM64_RET_SENTINEL   0xFFFF000000000000ULL
#define ARM64_IMPORT_BASE    0xFFFF100000000000ULL
#define ARM64_IMPORT_END     0xFFFF100000010000ULL
#define ARM64_JNI_BASE       0xFFFF200000000000ULL
#define ARM64_JNI_END        0xFFFF200000010000ULL
#define ARM64_VM_BASE        0xFFFF300000000000ULL
#define ARM64_VM_END         (ARM64_VM_BASE + 32ULL)
#define ARM64_JNI_GET_VM     219u

/* JavaVM is stable for the process; JNIEnv is local to the executing
 * guest invocation. The invocation table never contains host functions. */
static const uint64_t g_arm64_vm_vtable[8] = {
    0, 0, 0, ARM64_VM_BASE + 12, ARM64_VM_BASE + 16,
    ARM64_VM_BASE + 20, ARM64_VM_BASE + 24, ARM64_VM_BASE + 28
};
static const uint64_t *const g_arm64_vm_interface = g_arm64_vm_vtable;

typedef struct {
    uint8_t  e_ident[16];
    uint16_t e_type, e_machine;
    uint32_t e_version;
    uint64_t e_entry, e_phoff, e_shoff;
    uint32_t e_flags;
    uint16_t e_ehsize, e_phentsize, e_phnum, e_shentsize, e_shnum, e_shstrndx;
} elf64_ehdr;

typedef struct {
    uint32_t p_type, p_flags;
    uint64_t p_offset, p_vaddr, p_paddr, p_filesz, p_memsz, p_align;
} elf64_phdr;

typedef struct {
    int64_t  d_tag;
    uint64_t d_val;
} elf64_dyn;

typedef struct {
    uint32_t st_name;
    uint8_t  st_info, st_other;
    uint16_t st_shndx;
    uint64_t st_value, st_size;
} elf64_sym;

typedef struct {
    uint64_t r_offset, r_info;
    int64_t  r_addend;
} elf64_rela;

typedef struct {
    int       used;
    uint8_t  *mem;
    size_t    memsz;
    uint64_t  min_vaddr;
    uint64_t  bias;
    const elf64_sym *symtab;
    const char      *strtab;
    size_t           strsz;
    size_t           nsyms;
    uint32_t         dependencies; /* bit per directly referenced library slot */
    uint32_t         native_pins;
    uint32_t         graph_members; /* root owns its entire private graph */
    int              graph_member;
    int              scoped_imports;
    size_t           exec_count;
    struct { uint64_t va, size; } exec_ranges[64];
} arm64_lib;

_Static_assert(MAX_ARM64_LIBS <= 32, "dependency mask must cover all library slots");

static arm64_lib g_libs[MAX_ARM64_LIBS];
static char      g_imports[MAX_ARM64_IMPORTS][96];
static int       g_nimports = 0;
static int32_t   g_exec_active = 0;
/* Unload hook admission is VM-wide, intentionally conservative. */
static int g_unload_hook_active;
/* Bionic errno is a guest int, not the host UCRT errno numbering.
 * Stable per host thread across JNI calls and nested guest invocations. */
static _Thread_local int32_t g_arm64_guest_errno;
static _Thread_local int g_unload_hook_thread;

/* Stable host stream slots. Reserve each slot under the registry lock,
 * then run zlib without the lock: guest allocators can reenter libc.
 * Active custom streams keep callback images mapped until explicit End. */
#define AFW_ZLIB_STREAMS 128
static struct {
    afw_zlib_bridge bridge;
    uint32_t image, callbacks;
    afw_arm64_z_stream *owner;
    int busy;
} g_zlib[AFW_ZLIB_STREAMS];
static uint64_t g_zlib_serial;

static uint32_t arm64_zlib_image(uint64_t pc) {
    uint32_t image = 0;
    afw_libs_rdlock();
    for (int i = 0; i < MAX_ARM64_LIBS; ++i) {
        uint64_t base = (uint64_t)(uintptr_t)g_libs[i].mem;
        if (g_libs[i].used && pc >= base && pc - base < g_libs[i].memsz) {
            image = UINT32_C(1) << (unsigned)i;
            break;
        }
    }
    afw_libs_rdunlock();
    return image;
}

/* Callback targets must be aligned and within mapped, file-backed PF_X
 * ranges. The enclosing execution prevents unload while the target runs. */
static uint32_t arm64_zlib_callback_image(uint64_t pc) {
    uint32_t mask = 0;
    if (!pc || (pc & 3u)) return 0;
    afw_libs_rdlock();
    for (int i = 0; i < MAX_ARM64_LIBS; ++i) {
        arm64_lib *lib = &g_libs[i];
        if (!lib->used || pc < lib->bias) continue;
        uint64_t va = pc - lib->bias;
        for (size_t j = 0; j < lib->exec_count; ++j) {
            uint64_t start = lib->exec_ranges[j].va, n = lib->exec_ranges[j].size;
            if (va >= start && n >= 4 && va - start <= n - 4)
                mask |= UINT32_C(1) << (unsigned)i;
        }
    }
    afw_libs_rdunlock();
    return mask;
}
/* Bionic pthread_once uses a 32-bit control with states 0/1/2.
 * Track active initializers to reject recursive use rather than deadlock. */
static _Thread_local int32_t *g_once_stack[8];
static _Thread_local unsigned g_once_depth;

static int arm64_pthread_once(uint64_t control, uint64_t target) {
    if (control < 4096 || (control & 3u) || control > UINT64_MAX - 4) return -1;
    int32_t *p = (int32_t *)(uintptr_t)control;
    for (unsigned i = 0; i < g_once_depth; ++i)
        if (g_once_stack[i] == p) return -1;
    for (unsigned waits = 0;;) {
        int32_t state = afw_os_atomic_load_i32(p);
        if (state == 2) return 0;
        if (state == 0) {
            if (g_once_depth == 8 || !arm64_zlib_callback_image(target)) return -1;
            if (afw_os_atomic_cmpxchg_i32(p, 0, 1) != 0) continue;
            g_once_stack[g_once_depth++] = p;
            int rc = afw_arm64_exec(target, NULL, NULL, NULL, NULL, NULL, NULL);
            g_once_stack[--g_once_depth] = NULL;
            /* Publish completion only after the translated callback returns.
             * On translation failure restore the uninitialized state. */
            afw_os_atomic_store_i32(p, rc == 0 ? 2 : 0);
            afw_os_wake_address_all(p);
            return rc == 0 ? 0 : -1;
        }
        if (state != 1 || waits++ >= 300) return -1;
        afw_os_wait_i32_100ms(p, 1);
    }
}

/* Imported private NORMAL mutexes only. Bionic LP64 reserves 40 bytes,
 * aligned to four; the first word holds the state and the next the owner.
 * Do not accept recursive/errorcheck/shared/PI layouts as normal mutexes.
 * The owner word is used by this bridge even for NORMAL mutexes. */
static int arm64_pthread_mutex(const char *name, uint64_t address, uint64_t attr) {
    if (address < 4096 || (address & 3u) || address > UINT64_MAX - 40) return 22;
    int32_t *state = (int32_t *)(uintptr_t)address;
    int32_t *owner = state + 1;
    int32_t tid = (int32_t)afw_os_current_tid();
    if (!strcmp(name, "pthread_mutex_init")) {
        int32_t flags = 0;
        if (attr) {
            if (attr < 4096 || (attr & 3u) || attr > UINT64_MAX - 4) return 22;
            memcpy(&flags, (const void *)(uintptr_t)attr, sizeof flags);
        }
        if (flags != 0) return 95; /* ENOTSUP */
        /* POSIX requires no concurrent use during init. */
        memset(state, 0, 40);
        return 0;
    }
    if (!strcmp(name, "pthread_mutex_destroy")) {
        int32_t old = afw_os_atomic_cmpxchg_i32(state, 0, 0xffff);
        return old == 0 ? 0 : old == 1 ? 16 : 22;
    }
    if (!strcmp(name, "pthread_mutex_unlock")) {
        if (afw_os_atomic_load_i32(state) != 1 ||
            afw_os_atomic_load_i32(owner) != tid) return 1; /* EPERM */
        afw_os_atomic_store_i32(owner, 0);
        afw_os_atomic_store_i32(state, 0);
        afw_os_wake_address_all(state);
        return 0;
    }
    int try_only = !strcmp(name, "pthread_mutex_trylock");
    for (unsigned waits = 0;;) {
        int32_t old = afw_os_atomic_cmpxchg_i32(state, 0, 1);
        if (old == 0) {
            afw_os_atomic_store_i32(owner, tid);
            return 0;
        }
        if (old != 1) return 22;
        if (try_only) return 16;
        if (afw_os_atomic_load_i32(owner) == tid) return 35; /* EDEADLK */
        if (waits++ >= 300) return 110; /* ETIMEDOUT, bounded compatibility wait */
        afw_os_wait_i32_100ms(state, 1);
    }
}

/* Default private rwlock, used only through this import bridge.
 * Guest storage is 56 bytes, four-byte aligned. State: 0 free,
 * positive reader count, -1 writer, -2 destroyed. Per-thread reader
 * ownership is bounded; no host pointers are embedded in guest storage. */
static _Thread_local struct { int32_t *lock; unsigned count; } g_read_locks[64];

static int arm64_pthread_rwlock(const char *name, uint64_t address, uint64_t attr) {
    if (address < 4096 || (address & 3u) || address > UINT64_MAX - 56) return 22;
    int32_t *state = (int32_t *)(uintptr_t)address, *owner = state + 1;
    int32_t tid = (int32_t)afw_os_current_tid();
    int slot = -1, free_slot = -1;
    for (int i = 0; i < 64; ++i) {
        if (g_read_locks[i].lock == state) slot = i;
        else if (!g_read_locks[i].lock && free_slot < 0) free_slot = i;
    }
    if (!strcmp(name, "pthread_rwlock_init")) {
        uint64_t flags = 0; /* Bionic LP64 long */
        if (attr) {
            if (attr < 4096 || (attr & 7u) || attr > UINT64_MAX - 8) return 22;
            memcpy(&flags, (const void *)(uintptr_t)attr, 8);
        }
        if (flags) return 95;
        memset(state, 0, 56);
        return 0;
    }
    if (!strcmp(name, "pthread_rwlock_destroy")) {
        int32_t old = afw_os_atomic_cmpxchg_i32(state, 0, -2);
        return old == 0 ? 0 : old == -2 ? 22 : 16;
    }
    if (!strcmp(name, "pthread_rwlock_unlock")) {
        int32_t old = afw_os_atomic_load_i32(state);
        if (old == -1 && afw_os_atomic_load_i32(owner) == tid) {
            afw_os_atomic_store_i32(owner, 0);
            afw_os_atomic_store_i32(state, 0);
            afw_os_wake_address_all(state);
            return 0;
        }
        if (old <= 0 || slot < 0 || !g_read_locks[slot].count) return 1;
        /* Holding a reader reference prevents transition to writer/free
         * until this decrement. Other readers may update the count. */
        int32_t remaining = afw_os_atomic_add_i32(state, -1);
        if (--g_read_locks[slot].count == 0) g_read_locks[slot].lock = NULL;
        if (remaining == 0) afw_os_wake_address_all(state);
        return 0;
    }
    int write = !strcmp(name, "pthread_rwlock_wrlock") ||
                !strcmp(name, "pthread_rwlock_trywrlock");
    int try_only = !strcmp(name, "pthread_rwlock_trywrlock") ||
                   !strcmp(name, "pthread_rwlock_tryrdlock");
    if (write && slot >= 0) return try_only ? 16 : 35;
    if (!write && slot < 0 && free_slot < 0) return 11;
    for (unsigned waits = 0;;) {
        int32_t old = afw_os_atomic_load_i32(state);
        if (old < -1) return 22;
        if (old == -1 && afw_os_atomic_load_i32(owner) == tid)
            return try_only ? 16 : 35;
        if (write ? old == 0 : old >= 0) {
            if (!write && old == INT32_MAX) return 11;
            if (afw_os_atomic_cmpxchg_i32(state, old, write ? -1 : old + 1) != old)
                continue;
            if (write) afw_os_atomic_store_i32(owner, tid);
            else {
                if (slot < 0) slot = free_slot;
                g_read_locks[slot].lock = state;
                ++g_read_locks[slot].count;
            }
            return 0;
        }
        if (try_only) return 16;
        if (waits++ >= 300) return 110;
        afw_os_wait_i32_100ms(state, old);
    }
}

/* ARM64 anonymous mappings are separately tracked: do not let an
 * imported munmap/mprotect operate on the x86 ART VMA registry, heap,
 * loaded ELF images or arbitrary host addresses. Process-lifetime
 * registry, shared by ARM64 threads; callers must unmap when finished. */
#define ARM64_MAP_SLOTS 128
#define ARM64_MAP_LIMIT (UINT64_C(256) * 1024 * 1024)
static struct { void *base; size_t bytes; } g_arm64_maps[ARM64_MAP_SLOTS];
static uint64_t g_arm64_map_bytes;

static int64_t arm64_guest_mapping(const char *name, const uint64_t *x) {
    int create = !strcmp(name, "mmap") || !strcmp(name, "mmap64");
    int unmap = !strcmp(name, "munmap");
    int protect = !strcmp(name, "mprotect");
    uint64_t address = x[0], len = x[1];
    uint32_t arg = (uint32_t)x[2];
    if (!len || len > UINT64_MAX - (AFW_PAGE_SIZE - 1)) return -22;
    uint64_t rounded = (len + AFW_PAGE_SIZE - 1) & ~(uint64_t)(AFW_PAGE_SIZE - 1);
    if (rounded > ARM64_MAP_LIMIT) return -12;
    int host_prot = 0;
    if (create || protect) {
        /* Linux PROT flags differ from AFW_PROT flags. No executable
         * or write-only mapping (host may silently make it readable). */
        if (arg != 0 && arg != 1 && arg != 3) return -22;
        host_prot = (arg & 1 ? AFW_PROT_R : 0) | (arg & 2 ? AFW_PROT_W : 0);
    }
    if (create) {
        /* No hints, MAP_FIXED, shared, file, or architecture-specific
         * flags. Linux MAP_PRIVATE|MAP_ANONYMOUS is 0x22. */
        if (address || (uint32_t)x[3] != 0x22 || (int32_t)x[4] != -1 || x[5])
            return -22;
        afw_fd_lock();
        int slot = -1;
        for (int i = 0; i < ARM64_MAP_SLOTS; ++i)
            if (!g_arm64_maps[i].base) { slot = i; break; }
        if (slot < 0 || rounded > ARM64_MAP_LIMIT - g_arm64_map_bytes) {
            afw_fd_unlock(); return -12;
        }
        void *p = afw_mem_alloc((size_t)rounded);
        if (!p) { afw_fd_unlock(); return -12; }
        if (host_prot != (AFW_PROT_R | AFW_PROT_W) &&
            afw_mem_protect(p, (size_t)rounded, host_prot)) {
            afw_mem_free(p, (size_t)rounded);
            afw_fd_unlock(); return -12;
        }
        g_arm64_maps[slot].base = p;
        g_arm64_maps[slot].bytes = (size_t)rounded;
        g_arm64_map_bytes += rounded;
        afw_fd_unlock();
        return (int64_t)(uintptr_t)p;
    }
    if (!address || (address & (AFW_PAGE_SIZE - 1)) ||
        address > UINT64_MAX - rounded) return -22;
    /* Whole mappings only. Never pass guest-selected arbitrary regions
     * to host memory protection or release APIs. */
    afw_fd_lock();
    for (int i = 0; i < ARM64_MAP_SLOTS; ++i) {
        if ((uint64_t)(uintptr_t)g_arm64_maps[i].base != address ||
            g_arm64_maps[i].bytes != rounded) continue;
        void *p = g_arm64_maps[i].base;
        int64_t rc = 0;
        if (unmap) {
            afw_mem_free(p, (size_t)rounded);
            g_arm64_maps[i].base = NULL;
            g_arm64_maps[i].bytes = 0;
            g_arm64_map_bytes -= rounded;
        } else if (protect) {
            if (afw_mem_protect(p, (size_t)rounded, host_prot)) rc = -13;
        } else {
            /* MADV_NORMAL is the default. In particular, never pretend
             * MADV_WIPEONFORK/DONTDUMP are implemented. */
            if (arg != 0) rc = -22;
        }
        afw_fd_unlock();
        return rc;
    }
    afw_fd_unlock();
    return -22;
}

/* Bionic pthread_key_t is a 32-bit key. Generation tags prevent values
 * from deleted keys becoming visible if the same slot is allocated again.
 * No native OS key or pointer is exposed as a guest key. */
#define ARM64_TSD_KEYS 128
typedef struct { uint32_t key; uint64_t value; } arm64_tsd_value;
typedef struct { arm64_tsd_value values[ARM64_TSD_KEYS]; } arm64_tsd_thread;
static struct {
    uint32_t generation, image;
    uint64_t destructor;
    unsigned live, busy;
} g_arm64_keys[ARM64_TSD_KEYS];
static _Thread_local arm64_tsd_thread *g_arm64_tsd;

static int arm64_key_valid_locked(uint32_t key) {
    unsigned slot = key & (ARM64_TSD_KEYS - 1);
    return g_arm64_keys[slot].live &&
           g_arm64_keys[slot].generation == (key >> 7);
}

static void arm64_tsd_release(void *ptr) {
    arm64_tsd_thread *t = (arm64_tsd_thread *)ptr;
    g_arm64_tsd = t;
    /* POSIX destructor iteration: clear before calling, permit the
     * destructor to set another value, stop after four passes. */
    for (unsigned pass = 0; pass < 4; ++pass) {
        int called = 0;
        for (unsigned i = 0; i < ARM64_TSD_KEYS; ++i) {
            uint64_t target = 0, value = 0;
            afw_fd_lock();
            arm64_tsd_value *v = &t->values[i];
            if (v->value && arm64_key_valid_locked(v->key) &&
                (v->key & 127u) == i && g_arm64_keys[i].destructor) {
                target = g_arm64_keys[i].destructor;
                value = v->value;
                v->value = 0;
                ++g_arm64_keys[i].busy;
            }
            afw_fd_unlock();
            if (!target) continue;
            uint64_t args[8] = {value};
            if (afw_arm64_exec(target, args, NULL, NULL, NULL, NULL, NULL))
                fprintf(stderr, "[arm64] pthread TSD destructor failed\n");
            afw_fd_lock();
            --g_arm64_keys[i].busy;
            afw_fd_unlock();
            called = 1;
        }
        if (!called) break;
    }
    g_arm64_tsd = NULL;
    free(t);
}

static uint64_t arm64_pthread_tsd(const char *name, const uint64_t *x) {
    if (!strcmp(name, "pthread_key_create")) {
        if (x[0] < 4096 || (x[0] & 3u) || x[0] > UINT64_MAX - 4) return 22;
        uint32_t image = x[1] ? arm64_zlib_callback_image(x[1]) : 0;
        if (x[1] && !image) return 22;
        afw_fd_lock();
        for (unsigned i = 0; i < ARM64_TSD_KEYS; ++i) {
            if (g_arm64_keys[i].live || g_arm64_keys[i].generation == 0xffffffu) continue;
            uint32_t key = (++g_arm64_keys[i].generation << 7) | i;
            g_arm64_keys[i].live = 1;
            g_arm64_keys[i].image = image;
            g_arm64_keys[i].destructor = x[1];
            memcpy((void *)(uintptr_t)x[0], &key, 4);
            afw_fd_unlock();
            return 0;
        }
        afw_fd_unlock();
        return 11; /* EAGAIN */
    }
    uint32_t key = (uint32_t)x[0], slot = key & 127u;
    afw_fd_lock();
    if (!arm64_key_valid_locked(key)) {
        afw_fd_unlock();
        return !strcmp(name, "pthread_getspecific") ? 0 : 22;
    }
    if (!strcmp(name, "pthread_key_delete")) {
        if (g_arm64_keys[slot].busy) { afw_fd_unlock(); return 16; }
        g_arm64_keys[slot].live = 0;
        g_arm64_keys[slot].image = 0;
        g_arm64_keys[slot].destructor = 0;
        afw_fd_unlock();
        return 0;
    }
    if (!strcmp(name, "pthread_getspecific")) {
        uint64_t value = g_arm64_tsd && g_arm64_tsd->values[slot].key == key
                         ? g_arm64_tsd->values[slot].value : 0;
        afw_fd_unlock();
        return value;
    }
    /* Allocate/register outside the FD lock; then revalidate generation. */
    afw_fd_unlock();
    if (!g_arm64_tsd && x[1]) {
        arm64_tsd_thread *t = (arm64_tsd_thread *)calloc(1, sizeof *t);
        if (!t) return 12;
        if (afw_os_arm64_tsd_set(arm64_tsd_release, t)) { free(t); return 12; }
        g_arm64_tsd = t;
    }
    afw_fd_lock();
    if (!arm64_key_valid_locked(key)) { afw_fd_unlock(); return 22; }
    if (g_arm64_tsd) {
        g_arm64_tsd->values[slot].key = key;
        g_arm64_tsd->values[slot].value = x[1];
    }
    afw_fd_unlock();
    return 0;
}

/* Called with the loader write lock: a live destructor key pins its
 * executable image, including during a concurrent destructor callback. */
static int arm64_tsd_blocks_unload(uint32_t mask) {
    int blocked = 0;
    afw_fd_lock();
    for (unsigned i = 0; i < ARM64_TSD_KEYS; ++i)
        if (g_arm64_keys[i].live && (g_arm64_keys[i].image & mask)) {
            blocked = 1; break;
        }
    afw_fd_unlock();
    return blocked;
}

static _Thread_local unsigned g_zlib_callback_depth;
static int arm64_zlib_guest_call(void *context, uint64_t target,
                                const uint64_t args[3], uint64_t *result) {
    (void)context;
    if (g_zlib_callback_depth >= 8 || !arm64_zlib_callback_image(target)) return -1;
    uint64_t x[8] = {args[0], args[1], args[2]};
    ++g_zlib_callback_depth;
    int rc = afw_arm64_exec(target, x, NULL, NULL, NULL, result, NULL);
    --g_zlib_callback_depth;
    return rc;
}

/* Called with the library write lock and no active guest executions.
 * Registry operations never acquire the library lock while holding FD. */
static int arm64_zlib_blocks_unload(uint32_t mask) {
    int blocked = 0;
    afw_fd_lock();
    for (int i = 0; i < AFW_ZLIB_STREAMS; ++i) {
        if (g_zlib[i].owner && g_zlib[i].callbacks &&
                ((g_zlib[i].image | g_zlib[i].callbacks) & mask)) {
            blocked = 1; break;
        }
    }
    afw_fd_unlock();
    return blocked;
}

static void arm64_zlib_cleanup(uint32_t mask) {
    afw_fd_lock();
    for (int i = 0; i < AFW_ZLIB_STREAMS; ++i) {
        if ((g_zlib[i].image & mask) && !g_zlib[i].callbacks && !g_zlib[i].busy) {
            afw_zlib_dispose(&g_zlib[i].bridge);
            memset(&g_zlib[i], 0, sizeof g_zlib[i]);
        }
    }
    afw_fd_unlock();
}

/* Returns 1 for handled imports, 0 for unrelated names. Like the existing
 * JNI/libc bridge, this is for trusted in-process guest memory, not a sandbox.
 * Numeric range checks reject null/overflow but do not prove accessibility. */
static int arm64_zlib_name(const char *name) {
    return !strncmp(name, "inflate", 7) || !strncmp(name, "deflate", 7) ||
           !strncmp(name, "crc32", 5) || !strncmp(name, "adler32", 7) ||
           !strncmp(name, "compress", 8) || !strncmp(name, "uncompress", 10) ||
           !strncmp(name, "zlib", 4) || !strncmp(name, "gz", 2) ||
           !strcmp(name, "get_crc_table") || !strcmp(name, "zError");
}

static int arm64_zlib_import(const char *name, uint64_t x[8], uint32_t image) {
    if (!strcmp(name, "compressBound")) {
        /* zlib's bound for the default compression settings. Keep LP64
         * arithmetic on both hosts, rather than truncating Windows uLong. */
        uint64_t n = x[0], extra = (n >> 12) + (n >> 14) + (n >> 25) + 13;
        x[0] = n <= UINT64_MAX - extra ? n + extra : UINT64_MAX;
        return 1;
    }
    if (!strcmp(name, "compress") || !strcmp(name, "compress2") ||
        !strcmp(name, "uncompress") || !strcmp(name, "uncompress2")) {
        int rc = Z_STREAM_ERROR;
        uint64_t out_cap = 0, in_size = x[3];
        int read_size = !strcmp(name, "uncompress2");
        if (x[1] >= 4096 && x[1] <= UINT64_MAX - 8 &&
            (!read_size || (x[3] >= 4096 && x[3] <= UINT64_MAX - 8))) {
            memcpy(&out_cap, (const void *)(uintptr_t)x[1], 8);
            if (read_size) memcpy(&in_size, (const void *)(uintptr_t)x[3], 8);
            /* Single-shot lengths larger than 4 GiB are not supported on
             * LLP64; use the streaming API instead. No narrowing silently. */
            if (out_cap <= UINT32_MAX && in_size <= UINT32_MAX &&
                x[0] >= 4096 && x[0] <= UINT64_MAX - out_cap &&
                x[2] >= 4096 && x[2] <= UINT64_MAX - in_size) {
                uLongf out = (uLongf)out_cap;
                uLong in = (uLong)in_size;
                Bytef *dst = (Bytef *)(uintptr_t)x[0];
                const Bytef *src = (const Bytef *)(uintptr_t)x[2];
                if (!strcmp(name, "compress"))
                    rc = compress(dst, &out, src, in);
                else if (!strcmp(name, "compress2"))
                    rc = compress2(dst, &out, src, in, (int32_t)x[4]);
                else if (read_size)
                    rc = uncompress2(dst, &out, src, &in);
                else rc = uncompress(dst, &out, src, in);
                out_cap = (uint64_t)out;
                memcpy((void *)(uintptr_t)x[1], &out_cap, 8);
                if (read_size) {
                    in_size = (uint64_t)in;
                    memcpy((void *)(uintptr_t)x[3], &in_size, 8);
                }
            }
        }
        x[0] = (uint32_t)rc;
        return 1;
    }
    if (!strcmp(name, "zError")) {
        x[0] = (uint64_t)(uintptr_t)zError((int32_t)x[0]);
        return 1;
    }
    if (!strcmp(name, "zlibVersion")) {
        x[0] = (uint64_t)(uintptr_t)zlibVersion();
        return 1;
    }
    if (!strcmp(name, "crc32") || !strcmp(name, "adler32")) {
        const Bytef *buf = (const Bytef *)(uintptr_t)x[1];
        uint32_t n = (uint32_t)x[2];
        if (buf && x[1] > UINT64_MAX - n) { x[0] = 0; return 1; }
        x[0] = (uint32_t)(!strcmp(name, "crc32") ?
            crc32((uLong)(uint32_t)x[0], buf, n) :
            adler32((uLong)(uint32_t)x[0], buf, n));
        return 1;
    }
    int mode = 0, op = 0, level = Z_DEFAULT_COMPRESSION, window = 15;
    int mem = 8, strategy = Z_DEFAULT_STRATEGY;
    uint64_t version = 0, size = 0;
    if (!strcmp(name, "inflateInit_")) {
        mode = 1; op = 1; version = x[1]; size = x[2];
    } else if (!strcmp(name, "inflateInit2_")) {
        mode = 1; op = 1; window = (int32_t)x[1]; version = x[2]; size = x[3];
    } else if (!strcmp(name, "deflateInit_")) {
        mode = 2; op = 1; level = (int32_t)x[1]; version = x[2]; size = x[3];
    } else if (!strcmp(name, "deflateInit2_")) {
        mode = 2; op = 1; level = (int32_t)x[1];
        if ((int32_t)x[2] != Z_DEFLATED) { x[0] = (uint32_t)Z_STREAM_ERROR; return 1; }
        window = (int32_t)x[3]; mem = (int32_t)x[4]; strategy = (int32_t)x[5];
        version = x[6]; size = x[7];
    } else if (!strcmp(name, "inflate") || !strcmp(name, "deflate")) {
        mode = name[0] == 'i' ? 1 : 2; op = 2;
    } else if (!strcmp(name, "inflateReset") || !strcmp(name, "deflateReset")) {
        mode = name[0] == 'i' ? 1 : 2; op = 3;
    } else if (!strcmp(name, "inflateEnd") || !strcmp(name, "deflateEnd")) {
        mode = name[0] == 'i' ? 1 : 2; op = 4;
    } else if (!strcmp(name, "deflateBound")) {
        mode = 2; op = 6;
    } else if (!strcmp(name, "inflateSetDictionary") || !strcmp(name, "deflateSetDictionary")) {
        mode = name[0] == 'i' ? 1 : 2; op = 5;
    } else if (!strncmp(name, "inflate", 7) || !strncmp(name, "deflate", 7)) {
        fprintf(stderr, "[arm64] unsupported zlib operation: %s\n", name);
        x[0] = (uint32_t)Z_STREAM_ERROR;
        return 1;
    } else if (arm64_zlib_name(name)) {
        /* Not every zlib API has an int error result; do not manufacture
         * a success, pointer, or checksum for unsupported operations. */
        fprintf(stderr, "[arm64] unsupported zlib import: %s\n", name);
        return -1;
    } else return 0;
    int rc = Z_STREAM_ERROR;
    if (x[0] < 4096 || (x[0] & 7) || x[0] > UINT64_MAX - sizeof(afw_arm64_z_stream)) {
        if (op == 6) return -1;
        x[0] = (uint32_t)rc;
        return 1;
    }
    afw_arm64_z_stream *g = (afw_arm64_z_stream *)(uintptr_t)x[0];
    uint32_t callback_mask = 0;
    if (op == 1 && (g->zalloc || g->zfree)) {
        uint32_t a = arm64_zlib_callback_image(g->zalloc);
        uint32_t f = arm64_zlib_callback_image(g->zfree);
        if (!a || !f) { x[0] = (uint32_t)rc; return 1; }
        callback_mask = a | f;
    }
    afw_fd_lock();
    int found = -1, vacant = -1, selected = -1;
    uint64_t token = 0;
    for (int i = 0; i < AFW_ZLIB_STREAMS; ++i) {
        if (g_zlib[i].owner == g) { found = i; break; }
        if (!g_zlib[i].owner && vacant < 0) vacant = i;
    }
    if (op == 1) {
        if (found < 0 && vacant >= 0 && g_zlib_serial < UINT64_C(0x0000ffffffffffff)) {
            selected = vacant;
            token = UINT64_C(0xaf65000000000000) | ++g_zlib_serial;
            g_zlib[selected].owner = g;
            g_zlib[selected].image = image;
            g_zlib[selected].callbacks = callback_mask;
        } else if (found < 0) rc = Z_MEM_ERROR;
    } else if (found >= 0 && !g_zlib[found].busy && g_zlib[found].bridge.mode == mode) {
        selected = found;
    }
    if (selected >= 0) g_zlib[selected].busy = 1;
    afw_fd_unlock();
    uint64_t bound = 0;
    if (selected >= 0) {
        afw_zlib_bridge *b = &g_zlib[selected].bridge;
        if (op == 1) {
            rc = afw_zlib_init_callbacks(b, g, token, mode, level, window, mem, strategy,
                version >= 4096 ? (const char *)(uintptr_t)version : NULL, (uint32_t)size,
                callback_mask ? arm64_zlib_guest_call : NULL, NULL);
        } else if (op == 2) {
            if ((!g->avail_in || (g->next_in >= 4096 && g->next_in <= UINT64_MAX - g->avail_in)) &&
                g->next_out >= 4096 && g->next_out <= UINT64_MAX - g->avail_out)
                rc = afw_zlib_step(b, g, (int32_t)x[1]);
        } else if (op == 6) rc = afw_zlib_bound(b, g, x[1], &bound);
        else if (op == 3) rc = afw_zlib_reset(b, g);
        else if (op == 4) rc = afw_zlib_end(b, g);
        else if (op == 5 && (!((uint32_t)x[2]) ||
                   (x[1] >= 4096 && x[1] <= UINT64_MAX - (uint32_t)x[2])))
            rc = afw_zlib_dictionary(b, g, (const uint8_t *)(uintptr_t)x[1], (uint32_t)x[2]);
        afw_fd_lock();
        if (!b->mode) memset(&g_zlib[selected], 0, sizeof g_zlib[selected]);
        else g_zlib[selected].busy = 0;
        afw_fd_unlock();
    }
    if (op == 6) {
        if (rc != 0) {
            fprintf(stderr, "[arm64] deflateBound: invalid stream or unsupported length\n");
            return -1;
        }
        x[0] = bound;
        return 1;
    }
    x[0] = (uint32_t)rc;
    return 1;
}

/* Track posix_memalign() allocations so free()/realloc() never mismatch Windows UCRT heaps */
#define MAX_ALIGNED_ALLOCS 1024
typedef struct {
    void   *ptr;
    size_t  size;
    size_t  align;
} aligned_alloc_rec;
static aligned_alloc_rec g_aligned_allocs[MAX_ALIGNED_ALLOCS];

static int aligned_track_add(void *ptr, size_t size, size_t align) {
    int i, ok = 0;
    afw_fd_lock();
    for (i = 0; i < MAX_ALIGNED_ALLOCS; i++) {
        if (!g_aligned_allocs[i].ptr) {
            g_aligned_allocs[i].ptr = ptr;
            g_aligned_allocs[i].size = size;
            g_aligned_allocs[i].align = align;
            ok = 1;
            break;
        }
    }
    afw_fd_unlock();
    return ok;
}

static int aligned_track_take(void *ptr, size_t *size_out, size_t *align_out) {
    int i, found = 0;
    if (!ptr) return 0;
    afw_fd_lock();
    for (i = 0; i < MAX_ALIGNED_ALLOCS; i++) {
        if (g_aligned_allocs[i].ptr == ptr) {
            if (size_out)  *size_out  = g_aligned_allocs[i].size;
            if (align_out) *align_out = g_aligned_allocs[i].align;
            g_aligned_allocs[i].ptr = NULL;
            g_aligned_allocs[i].size = 0;
            g_aligned_allocs[i].align = 0;
            found = 1;
            break;
        }
    }
    afw_fd_unlock();
    return found;
}

static int in_range_u64(uint64_t base, size_t total, uint64_t off, uint64_t len) {
    if (off < base) return 0;
    uint64_t rel = off - base;
    if (rel > (uint64_t)total) return 0;
    if (len > (uint64_t)total - rel) return 0;
    return 1;
}


/* ELF dynamic symbol counts must come from hash metadata when available,
 * not from padding between .dynsym and .dynstr. The caller supplies an
 * upper bound based on the mapped image and adjacent string table. */
static uint32_t arm64_read_u32(const uint8_t *p) {
    uint32_t v;
    memcpy(&v, p, sizeof v);
    return v;
}
static int arm64_sysv_hash_count(const arm64_lib *lib, uint64_t va,
                               size_t limit, size_t *count) {
    const uint8_t *p;
    uint32_t nbucket, nchain;
    uint64_t words;
    if (!in_range_u64(lib->min_vaddr, lib->memsz, va, 8)) return -1;
    p = lib->mem + (va - lib->min_vaddr);
    nbucket = arm64_read_u32(p);
    nchain = arm64_read_u32(p + 4);
    if (!nbucket || !nchain || nchain > limit) return -1;
    words = 2ULL + nbucket + nchain;
    if (!in_range_u64(lib->min_vaddr, lib->memsz, va, words * 4ULL)) return -1;
    /* A valid bucket or chain index is either STN_UNDEF (0) or < nchain. */
    for (uint64_t i = 2; i < words; i++) {
        if (arm64_read_u32(p + i * 4ULL) >= nchain) return -1;
    }
    *count = nchain;
    return 0;
}
static int arm64_gnu_hash_count(const arm64_lib *lib, uint64_t va,
                              size_t limit, size_t *count) {
    const uint8_t *p, *buckets, *chains;
    uint32_t nbucket, symoffset, bloom_size, bloom_shift, highest = 0;
    uint64_t fixed_size;
    size_t chain_capacity, index;
    if (!in_range_u64(lib->min_vaddr, lib->memsz, va, 16)) return -1;
    p = lib->mem + (va - lib->min_vaddr);
    nbucket = arm64_read_u32(p);
    symoffset = arm64_read_u32(p + 4);
    bloom_size = arm64_read_u32(p + 8);
    bloom_shift = arm64_read_u32(p + 12);
    if (!nbucket || !symoffset || symoffset > limit || !bloom_size ||
        (bloom_size & (bloom_size - 1)) || bloom_shift >= 32) return -1;
    /* ELF64 bloom words are 8 bytes. Use widened arithmetic before adding. */
    fixed_size = 16ULL + (uint64_t)bloom_size * 8ULL + (uint64_t)nbucket * 4ULL;
    if (!in_range_u64(lib->min_vaddr, lib->memsz, va, fixed_size)) return -1;
    buckets = p + 16ULL + (uint64_t)bloom_size * 8ULL;
    chains = p + fixed_size;
    for (uint32_t i = 0; i < nbucket; i++) {
        uint32_t b = arm64_read_u32(buckets + (uint64_t)i * 4ULL);
        if (b && (b < symoffset || b >= limit)) return -1;
        if (b > highest) highest = b;
    }
    if (!highest) { *count = symoffset; return 0; }
    /* GNU hash orders hashed symbols by bucket. The highest starting index
     * therefore belongs to the final chain. Bound its walk by both the
     * symbol table capacity and the available chain bytes. */
    chain_capacity = (lib->memsz - (size_t)(va - lib->min_vaddr) - (size_t)fixed_size) / 4;
    for (index = (size_t)(highest - symoffset);
         index < chain_capacity && index < limit - symoffset; index++) {
        if (arm64_read_u32(chains + index * 4) & 1u) {
            *count = (size_t)symoffset + index + 1;
            return 0;
        }
    }
    return -1;
}

static const char *lib_sym_name(const arm64_lib *lib, uint32_t st_name) {
    const char *p;
    if (!lib || !lib->strtab || st_name >= lib->strsz) return NULL;
    p = lib->strtab + st_name;
    if (!memchr(p, '\0', lib->strsz - st_name)) return NULL;
    return p;
}

/* Caller must hold afw_libs_rdlock or afw_libs_wrlock */
static uint64_t find_global_arm64_sym_locked(const char *name, int *provider, uint32_t scope) {
    int i;
    if (!name || !name[0]) return 0;
    for (i = 0; i < MAX_ARM64_LIBS; i++) {
        size_t j;
        if (!(scope & (UINT32_C(1) << (unsigned)i)) ||
            g_libs[i].used != 1 || !g_libs[i].symtab || !g_libs[i].strtab) continue;
        for (j = 0; j < g_libs[i].nsyms; j++) {
            elf64_sym s;
            const char *nm;
            memcpy(&s, &g_libs[i].symtab[j], sizeof s);
            if (s.st_shndx == 0 || s.st_value == 0) continue;
            nm = lib_sym_name(&g_libs[i], s.st_name);
            if (nm && strcmp(nm, name) == 0) {
                *provider = i;
                return g_libs[i].bias + s.st_value;
            }
        }
    }
    return 0;
}

/* Caller must hold afw_libs_wrlock */
static uint64_t register_import_locked(arm64_lib *consumer, const char *name,
                                       int64_t addend) {
    int i, provider = -1;
    uint64_t cross;
    if (!name || !name[0]) return 0;
    cross = find_global_arm64_sym_locked(name, &provider,
        consumer->scoped_imports ? consumer->dependencies : UINT32_MAX);
    if (cross) {
        /* Real ELF S + A; keep the provider alive as long as this consumer
         * contains direct references. Both operations are under the write lock. */
        consumer->dependencies |= UINT32_C(1) << (unsigned)provider;
        return cross + (uint64_t)addend;
    }
    /* A synthetic host-call sentinel cannot represent an offset into data
     * or code. Do not silently discard a nonzero addend or truncate names. */
    if (addend != 0 || strlen(name) >= sizeof g_imports[0]) return 0;
    for (i = 0; i < g_nimports; i++) {
        if (strcmp(g_imports[i], name) == 0)
            return ARM64_IMPORT_BASE + (uint64_t)i * 4ULL;
    }
    if (g_nimports >= MAX_ARM64_IMPORTS) return 0;
    snprintf(g_imports[g_nimports], sizeof g_imports[0], "%s", name);
    return ARM64_IMPORT_BASE + (uint64_t)(g_nimports++) * 4ULL;
}

/* Caller must hold afw_libs_wrlock */
static int apply_rela_table_locked(arm64_lib *lib, const elf64_rela *rela, size_t count) {
    size_t i;
    for (i = 0; i < count; i++) {
        elf64_rela r;
        uint32_t rtype, symi;
        uint64_t off, dst_a, val = 0;
        memcpy(&r, &rela[i], sizeof r);
        rtype = (uint32_t)(r.r_info & 0xFFFFFFFFULL);
        symi  = (uint32_t)(r.r_info >> 32);
        off   = r.r_offset;
        if (rtype == 0) continue; /* R_AARCH64_NONE has no destination. */
        if (!in_range_u64(lib->min_vaddr, lib->memsz, off, 8)) return -1;
        dst_a = (uint64_t)(uintptr_t)(lib->mem + (off - lib->min_vaddr));

        if (rtype == R_AARCH64_RELATIVE) {
            val = lib->bias + (uint64_t)r.r_addend;
            memcpy((void *)(uintptr_t)dst_a, &val, 8);
        } else if (rtype == R_AARCH64_GLOB_DAT || rtype == R_AARCH64_JUMP_SLOT || rtype == R_AARCH64_ABS64) {
            if (symi < lib->nsyms && lib->symtab && lib->strtab) {
                elf64_sym s;
                memcpy(&s, &lib->symtab[symi], sizeof s);
                if (s.st_shndx != 0) {
                    val = lib->bias + s.st_value + (uint64_t)r.r_addend;
                } else {
                    const char *name = lib_sym_name(lib, s.st_name);
                    if (!name || !name[0]) return -1;
                    /* BoringSSL's optional weak allocator overrides must remain
                     * null if no actual provider exists. A host-call sentinel
                     * would incorrectly activate the custom allocator path.
                     * Do not synthesize an allocator or override strong imports.
                     * Other weak host imports retain the existing bridge policy. */
                    if ((s.st_info >> 4) == 2 &&
                        (!strcmp(name, "OPENSSL_memory_alloc") ||
                         !strcmp(name, "OPENSSL_memory_free") ||
                         !strcmp(name, "OPENSSL_memory_get_size"))) {
                        int provider = -1;
                        uint64_t cross = find_global_arm64_sym_locked(name, &provider,
                            lib->scoped_imports ? lib->dependencies : UINT32_MAX);
                        if (cross) lib->dependencies |= UINT32_C(1) << (unsigned)provider;
                        val = cross + (uint64_t)r.r_addend;
                    } else {
                        val = register_import_locked(lib, name, r.r_addend);
                        if (!val) return -1;
                    }
                }
                memcpy((void *)(uintptr_t)dst_a, &val, 8);
            } else return -1;
        } else return -1; /* Unsupported relocations cannot be reported as loaded. */
    }
    return 0;
}


/* APS2 packed RELA records: signed LEB128 values in relocation groups.
 * Format reference: Android bionic linker/linker_reloc_iterators.h
 * (blob c6a8cf620ab2f7d3ea1c7e921f12e06743265fa2).
 * Independent C implementation; every read and delta is checked. */
static int aps2_sleb(const uint8_t **cursor, const uint8_t *end, int64_t *out) {
    uint64_t value = 0;
    for (unsigned i = 0; i < 10; ++i) {
        uint8_t byte, payload;
        unsigned shift = i * 7u;
        if (*cursor == end) return -1;
        byte = *(*cursor)++;
        payload = byte & 0x7fu;
        if (i == 9 && (payload != 0 && payload != 0x7f)) return -1;
        if (i == 9) value |= (uint64_t)(payload & 1u) << 63;
        else value |= (uint64_t)payload << shift;
        if (!(byte & 0x80u)) {
            if (i < 9 && (byte & 0x40u))
                value |= UINT64_MAX << (shift + 7u);
            /* Avoid a conversion of out-of-range unsigned values to signed. */
            *out = value <= INT64_MAX ? (int64_t)value :
                   -1 - (int64_t)(UINT64_MAX - value);
            return 0;
        }
    }
    return -1;
}
static int aps2_add_signed(int64_t *a, int64_t b) {
    if ((b > 0 && *a > INT64_MAX - b) ||
        (b < 0 && *a < INT64_MIN - b)) return -1;
    *a += b;
    return 0;
}
static int aps2_add_offset(uint64_t *a, int64_t b) {
    if (b < 0) {
        uint64_t magnitude = 0ULL - (uint64_t)b;
        if (*a < magnitude) return -1;
        *a -= magnitude;
    } else {
        if (*a > UINT64_MAX - (uint64_t)b) return -1;
        *a += (uint64_t)b;
    }
    return 0;
}
/* Caller holds the library write lock. Read from a private copy so a
 * relocation cannot modify the compressed stream while it is decoded. */
static int apply_aps2_locked(arm64_lib *lib, uint64_t va, uint64_t size) {
    uint8_t *encoded;
    const uint8_t *p, *end;
    int64_t count, initial, addend = 0;
    uint64_t offset, remaining;
    int result = -1;
    if (size < 4 || !in_range_u64(lib->min_vaddr, lib->memsz, va, size))
        return -1;
    encoded = (uint8_t *)malloc((size_t)size);
    if (!encoded) return -1;
    memcpy(encoded, lib->mem + (va - lib->min_vaddr), (size_t)size);
    if (memcmp(encoded, "APS2", 4) != 0) goto finish;
    p = encoded + 4;
    end = encoded + (size_t)size;
    if (aps2_sleb(&p, end, &count) || aps2_sleb(&p, end, &initial) ||
        count < 0 || initial < 0 ||
        (uint64_t)count > lib->memsz / 8u) goto finish;
    remaining = (uint64_t)count;
    offset = (uint64_t)initial;
    while (remaining) {
        int64_t n, flags, stride = 0, info = 0, delta;
        if (aps2_sleb(&p, end, &n) || aps2_sleb(&p, end, &flags) ||
            n <= 0 || (uint64_t)n > remaining ||
            flags < 0 || flags > 15 || ((flags & 4) && !(flags & 8)))
            goto finish;
        if ((flags & 2) && aps2_sleb(&p, end, &stride)) goto finish;
        if ((flags & 1) && aps2_sleb(&p, end, &info)) goto finish;
        if (!(flags & 8)) addend = 0;
        else if (flags & 4) {
            if (aps2_sleb(&p, end, &delta) || aps2_add_signed(&addend, delta))
                goto finish;
        }
        for (int64_t i = 0; i < n; ++i) {
            elf64_rela r;
            if (!(flags & 2) && aps2_sleb(&p, end, &stride)) goto finish;
            if (aps2_add_offset(&offset, stride)) goto finish;
            if (!(flags & 1) && aps2_sleb(&p, end, &info)) goto finish;
            if ((flags & 8) && !(flags & 4)) {
                if (aps2_sleb(&p, end, &delta) || aps2_add_signed(&addend, delta))
                    goto finish;
            }
            r.r_offset = offset;
            r.r_info = (uint64_t)info;
            r.r_addend = addend;
            if (apply_rela_table_locked(lib, &r, 1)) goto finish;
        }
        remaining -= (uint64_t)n;
    }
    /* Require an exact stream; no silently ignored trailing relocations. */
    if (p == end) result = 0;
finish:
    free(encoded);
    return result;
}

/* A private graph transaction: identical sibling paths within one graph
 * share a mapping; separate root loads retain independent instances.
 * Restrict dependency names to a single basename, never a path. */
typedef struct {
    struct { char path[1024]; int32_t handle; uint32_t closure; int legacy_provider; } nodes[MAX_ARM64_LIBS];
    size_t count;
    uint32_t loaded;
} arm64_load_graph;

static int32_t arm64_load_impl(const char *path, arm64_load_graph *graph, size_t node);

static int32_t arm64_graph_visit(arm64_load_graph *graph, const char *path,
                                  uint32_t *closure, int legacy_provider) {
    for (size_t i = 0; i < graph->count; ++i) {
        if (strcmp(graph->nodes[i].path, path) != 0) continue;
        if (graph->nodes[i].handle <= 0) {
            fprintf(stderr, "[arm64] DT_NEEDED cycle: %s\n", path);
            return -13;
        }
        if (legacy_provider && !graph->nodes[i].legacy_provider) return -13;
        *closure = graph->nodes[i].closure;
        return graph->nodes[i].handle;
    }
    if (graph->count == MAX_ARM64_LIBS ||
        strlen(path) >= sizeof graph->nodes[0].path) return -13;
    size_t node = graph->count++;
    strcpy(graph->nodes[node].path, path);
    graph->nodes[node].legacy_provider = legacy_provider;
    int32_t h = arm64_load_impl(path, graph, node);
    if (h > 0) {
        graph->nodes[node].handle = h;
        graph->loaded |= UINT32_C(1) << (unsigned)(h - 1);
        graph->nodes[node].closure |= UINT32_C(1) << (unsigned)(h - 1);
        *closure = graph->nodes[node].closure;
    }
    return h;
}

static int arm64_platform_needed(const char *name) {
    /* These are serviced by the existing host-import bridge, not loaded
     * as x86-64 Android ELF files into the ARM64 interpreter. */
    return !strcmp(name, "libc.so") || !strcmp(name, "libm.so") ||
           !strcmp(name, "libdl.so") || !strcmp(name, "liblog.so") ||
           !strcmp(name, "libjnigraphics.so") || !strcmp(name, "libz.so");
}

static int arm64_sibling_path(const char *parent, const char *name,
                              char *out, size_t cap) {
    size_t prefix = 0, len = strlen(name);
    if (!len || !strcmp(name, ".") || !strcmp(name, "..")) return -1;
    for (size_t i = 0; i < len; ++i) {
        unsigned char c = (unsigned char)name[i];
        if (c < 32 || c == '/' || c == '\\' || c == ':') return -1;
    }
    for (size_t i = 0; parent[i]; ++i)
        if (parent[i] == '/' || parent[i] == '\\') prefix = i + 1;
    if (prefix >= cap || len >= cap - prefix) return -1;
    memcpy(out, parent, prefix);
    memcpy(out + prefix, name, len + 1);
    return 0;
}

/* Resolve DT_NEEDED before relocation while the graph's current image
 * is private. Dynamic string addresses must be in a file-backed PT_LOAD
 * (validated against the original headers, not zero-filled padding). */
static int arm64_load_needed(arm64_lib *lib, const uint8_t *filebuf,
        const elf64_ehdr *eh, uint64_t dyn_va, uint64_t dyn_sz,
        const char *path, arm64_load_graph *graph, size_t node) {
    int legacy_provider = graph->nodes[node].legacy_provider;
    if (!dyn_sz) return legacy_provider ? -1 : 0;
    const uint8_t *dyn = lib->mem + (dyn_va - lib->min_vaddr);
    uint64_t str = 0, size = 0;
    int have_str = 0, have_size = 0, terminated = 0, needed = 0;
    uint64_t soname = 0;
    int have_soname = 0;
    for (size_t k = 0; k < dyn_sz / sizeof(elf64_dyn); ++k) {
        elf64_dyn d;
        memcpy(&d, dyn + k * sizeof d, sizeof d);
        if (d.d_tag == DT_NULL) { terminated = 1; break; }
        if (d.d_tag == DT_STRTAB) { str = d.d_val; have_str = 1; }
        if (d.d_tag == DT_STRSZ) { size = d.d_val; have_size = 1; }
        if (d.d_tag == DT_NEEDED) needed = 1;
        if (d.d_tag == DT_SONAME) {
            if (legacy_provider && have_soname) return -1;
            soname = d.d_val; have_soname = 1;
        }
    }
    if (!terminated) return -1;
    if (!needed && !legacy_provider) return 0;
    if (!have_str || !have_size || !size ||
        !in_range_u64(lib->min_vaddr, lib->memsz, str, size)) return -1;
    int covered = 0;
    for (size_t i = 0; i < eh->e_phnum; ++i) {
        elf64_phdr ph;
        memcpy(&ph, filebuf + eh->e_phoff + i * eh->e_phentsize, sizeof ph);
        if (ph.p_type == PT_LOAD && str >= ph.p_vaddr &&
            str - ph.p_vaddr <= ph.p_filesz &&
            size <= ph.p_filesz - (str - ph.p_vaddr)) { covered = 1; break; }
    }
    if (!covered) return -1;
    const char *strings = (const char *)(lib->mem + (str - lib->min_vaddr));
    if (legacy_provider && (!have_soname || soname >= size ||
        !memchr(strings + soname, 0, (size_t)(size - soname)) ||
        strcmp(strings + soname, "libstdc++.so"))) {
        fprintf(stderr, "[arm64] configured legacy provider has invalid SONAME\n");
        return -1;
    }
    for (size_t k = 0; k < dyn_sz / sizeof(elf64_dyn); ++k) {
        elf64_dyn d;
        memcpy(&d, dyn + k * sizeof d, sizeof d);
        if (d.d_tag == DT_NULL) break;
        if (d.d_tag != DT_NEEDED) continue;
        if (d.d_val >= size ||
            !memchr(strings + d.d_val, 0, (size_t)(size - d.d_val))) return -1;
        const char *name = strings + d.d_val;
        char sibling[1024];
        uint32_t closure = 0;
        if (arm64_sibling_path(path, name, sibling, sizeof sibling)) return -1;
        if (arm64_platform_needed(name)) continue;
        size_t before = graph->count;
        int32_t dependency = arm64_graph_visit(graph, sibling, &closure, 0);
        /* Only this exact Android legacy SONAME may fall back to an
         * explicitly configured local ARM64 ELF. Never substitute a
         * malformed sibling or swallow a dependency/constructor failure.
         * -3 is the initial file-open failure, before any image is loaded. */
        if (dependency == -3 && !strcmp(name, "libstdc++.so") &&
            graph->count == before + 1) {
            const char *provider = getenv("AFW_ARM64_LIBSTDCXX");
            if (provider && *provider && strlen(provider) < sizeof sibling) {
                memset(&graph->nodes[before], 0, sizeof graph->nodes[before]);
                graph->count = before;
                fprintf(stderr, "[arm64] loading configured ARM64 legacy C++ provider: %s\n", provider);
                dependency = arm64_graph_visit(graph, provider, &closure, 1);
            }
        }
        if (dependency <= 0) {
            fprintf(stderr, "[arm64] unresolved/cyclic DT_NEEDED: %s (parent=%s, rc=%d) "
                    "stage=DT_NEEDED cause=%s parent_elf=mapped-not-relocated "
                    "JNI_OnLoad=not-started\n", name, path, (int)dependency,
                    dependency == -3 ? "file-open" : "dependency-load");
            return -1;
        }
        lib->dependencies |= closure;
        graph->nodes[node].closure |= closure;
    }
    return 0;
}

static int32_t arm64_load_impl(const char *path, arm64_load_graph *graph, size_t node) {
    FILE *f;
    long fsz;
    uint8_t *filebuf = NULL;
    elf64_ehdr eh;
    uint64_t min_va = UINT64_MAX, max_va = 0, dyn_va = 0, dyn_sz = 0, dyn_off = 0;
    uint64_t init_arr_va = 0, init_arr_sz = 0, init_va = 0;
    int have_init = 0;
    int slot = -1, i, imports_before;
    arm64_lib tmp;
    uint8_t *lib_mem = NULL;
    size_t lib_memsz = 0;
    uint64_t lib_min_vaddr = 0;
    uint64_t load_align = 4096;

    if (!path) return -1;

    {
        char real_path[1024];
        const char *open_path = path;
        if (strncmp(path, "/__afw_drv__/", 13) == 0 && path[13] && path[14] == '/') {
            snprintf(real_path, sizeof real_path, "%c:%s", path[13], path + 14);
            open_path = real_path;
        }
        f = (FILE *)afw_os_fopen_utf8(open_path, "rb");
    }
    if (!f) {
        fprintf(stderr, "[arm64] cannot open ELF: %s\n", path);
        return -3;
    }
    if (fseek(f, 0, SEEK_END) != 0) { fclose(f); return -4; }
    fsz = ftell(f);
    if (fseek(f, 0, SEEK_SET) != 0) { fclose(f); return -4; }
    if (fsz < (long)sizeof eh || fsz > 128 * 1024 * 1024) { fclose(f); return -4; }
    filebuf = (uint8_t *)malloc((size_t)fsz);
    if (!filebuf || fread(filebuf, 1, (size_t)fsz, f) != (size_t)fsz) {
        free(filebuf); fclose(f); return -5;
    }
    fclose(f);

    memcpy(&eh, filebuf, sizeof eh);
    /* Only little-endian ELF64 shared objects, not executables or relocatable files. */
    if (memcmp(eh.e_ident, "\x7f""ELF", 4) != 0 || eh.e_ident[4] != 2 ||
        eh.e_ident[5] != 1 || eh.e_ident[6] != 1 || eh.e_type != 3 ||
        eh.e_version != 1 || eh.e_ehsize != sizeof(elf64_ehdr) || eh.e_machine != EM_AARCH64) {
        free(filebuf);
        return -6;
    }
    if (eh.e_phentsize != sizeof(elf64_phdr) || eh.e_phnum == 0 ||
        eh.e_phoff < sizeof(elf64_ehdr) || eh.e_phoff > (uint64_t)fsz ||
        (uint64_t)eh.e_phnum * eh.e_phentsize > (uint64_t)fsz - eh.e_phoff) {
        free(filebuf);
        return -7;
    }

    for (i = 0; i < eh.e_phnum; i++) {
        elf64_phdr ph;
        memcpy(&ph, filebuf + eh.e_phoff + (size_t)i * eh.e_phentsize, sizeof ph);
        if (ph.p_type == PT_LOAD || ph.p_type == PT_DYNAMIC) {
            /* Validate before allocating or copying: a malformed segment must not
             * become a silently zero-filled library. Check subtraction first. */
            if (ph.p_filesz > ph.p_memsz ||
                (ph.p_filesz && (ph.p_offset > (uint64_t)fsz ||
                 ph.p_filesz > (uint64_t)fsz - ph.p_offset)) ||
                (ph.p_align > 1 && ((ph.p_align & (ph.p_align - 1)) != 0 ||
                 (ph.p_vaddr & (ph.p_align - 1)) != (ph.p_offset & (ph.p_align - 1)))) ||
                ph.p_memsz > UINT64_MAX - ph.p_vaddr) {
                free(filebuf);
                return -8;
            }
        }
        if (ph.p_type == PT_LOAD && ph.p_memsz > 0) {
            /* Bound supported alignment rather than silently under-aligning. */
            if (ph.p_align > 65536u) { free(filebuf); return -8; }
            if (ph.p_align > load_align) load_align = ph.p_align;
            if (ph.p_vaddr < min_va) min_va = ph.p_vaddr;
            if (ph.p_vaddr + ph.p_memsz > max_va) max_va = ph.p_vaddr + ph.p_memsz;
        } else if (ph.p_type == PT_DYNAMIC) {
            if (dyn_sz != 0 || ph.p_filesz == 0 || ph.p_filesz % sizeof(elf64_dyn) != 0) {
                free(filebuf); return -8;
            }
            dyn_va = ph.p_vaddr;
            dyn_sz = ph.p_filesz;
            dyn_off = ph.p_offset;
        }
    }
    if (min_va == UINT64_MAX || max_va <= min_va || max_va - min_va > 256ULL * 1024ULL * 1024ULL) {
        free(filebuf);
        return -8;
    }

    if (dyn_sz) {
        int covered = 0;
        for (i = 0; i < eh.e_phnum; i++) {
            elf64_phdr ph;
            memcpy(&ph, filebuf + eh.e_phoff + (size_t)i * eh.e_phentsize, sizeof ph);
            if (ph.p_type == PT_LOAD && dyn_va >= ph.p_vaddr && dyn_off >= ph.p_offset &&
                dyn_va - ph.p_vaddr == dyn_off - ph.p_offset &&
                dyn_va - ph.p_vaddr <= ph.p_filesz &&
                dyn_sz <= ph.p_filesz - (dyn_va - ph.p_vaddr)) {
                covered = 1; break;
            }
        }
        if (!covered) { free(filebuf); return -8; }
    }

    memset(&tmp, 0, sizeof tmp);
    const uint64_t align_mask = load_align - 1;
    tmp.min_vaddr = min_va & ~align_mask;
    if (max_va - tmp.min_vaddr > 256ULL * 1024ULL * 1024ULL + align_mask) {
        free(filebuf);
        return -8;
    }
    tmp.memsz = (size_t)((max_va - tmp.min_vaddr + align_mask) & ~align_mask);
    /* Preserve the load bias modulo every PT_LOAD alignment, including
     * AArch64 ADRP's fixed 4 KiB pages. Both the virtual base and the host
     * allocation must be aligned, even when the first segment is not. */
    tmp.mem = (uint8_t *)afw_os_aligned_alloc_zero((size_t)load_align, tmp.memsz);
    if (!tmp.mem) { free(filebuf); return -9; }
    tmp.bias = (uint64_t)(uintptr_t)tmp.mem - tmp.min_vaddr;

    for (i = 0; i < eh.e_phnum; i++) {
        elf64_phdr ph;
        memcpy(&ph, filebuf + eh.e_phoff + (size_t)i * eh.e_phentsize, sizeof ph);
        if (ph.p_type == PT_LOAD && ph.p_filesz > 0) {
            if (ph.p_flags & 1u) { /* PF_X, file-backed instruction bytes */
                if (tmp.exec_count == sizeof tmp.exec_ranges / sizeof tmp.exec_ranges[0]) {
                    free(filebuf);
                    afw_os_aligned_free(tmp.mem);
                    return -8;
                }
                tmp.exec_ranges[tmp.exec_count].va = ph.p_vaddr;
                tmp.exec_ranges[tmp.exec_count++].size = ph.p_filesz;
            }
            if (ph.p_offset <= (uint64_t)fsz && ph.p_filesz <= (uint64_t)fsz - ph.p_offset &&
                in_range_u64(tmp.min_vaddr, tmp.memsz, ph.p_vaddr, ph.p_filesz)) {
                memcpy(tmp.mem + (ph.p_vaddr - tmp.min_vaddr),
                       filebuf + ph.p_offset, (size_t)ph.p_filesz);
            }
        }
    }
    if (graph) {
        tmp.graph_member = 1;
        tmp.scoped_imports = 1;
        if (arm64_load_needed(&tmp, filebuf, &eh, dyn_va, dyn_sz, path, graph, node)) {
            free(filebuf);
            afw_os_aligned_free(tmp.mem);
            return -13;
        }
    }
    free(filebuf);

    /* Claim library slot and apply relocations/imports under exclusive lock */
    afw_libs_wrlock();
    for (i = 0; i < MAX_ARM64_LIBS; i++) if (!g_libs[i].used) { slot = i; break; }
    if (slot < 0) {
        afw_libs_wrunlock();
        afw_os_aligned_free(tmp.mem);
        return -2;
    }

    imports_before = g_nimports;
    /* Parse PT_DYNAMIC. Its file-backed range was validated above. */
    if (dyn_sz > 0) {
        const uint8_t *dyn_base = tmp.mem + (dyn_va - tmp.min_vaddr);
        uint64_t sym_va = 0, str_va = 0, str_sz = 0, rela_va = 0, relasz = 0, jmprel_va = 0, pltrelsz = 0;
        uint64_t relr_va = 0, relrsz = 0;
        uint64_t relaent = sizeof(elf64_rela), relrent = 8, pltrel = DT_RELA;
        uint64_t syment = sizeof(elf64_sym), hash_va = 0, gnu_hash_va = 0;
        uint64_t aps2_va = 0, aps2_size = 0;
        int have_aps2 = 0, have_aps2_size = 0;
        int terminated = 0, have_sym = 0, have_str = 0, have_strsz = 0;
        int have_hash = 0, have_gnu_hash = 0;
        for (size_t k = 0; k * sizeof(elf64_dyn) + sizeof(elf64_dyn) <= (size_t)dyn_sz; k++) {
            elf64_dyn dk;
            memcpy(&dk, dyn_base + k * sizeof(elf64_dyn), sizeof dk);
            if (dk.d_tag == DT_NULL) { terminated = 1; break; }
            switch (dk.d_tag) {
            case DT_SYMTAB:      sym_va = dk.d_val; have_sym = 1; break;
            case DT_STRTAB:      str_va = dk.d_val; have_str = 1; break;
            case DT_STRSZ:       str_sz = dk.d_val; have_strsz = 1; break;
            case DT_SYMENT:      syment = dk.d_val; break;
            case DT_HASH:        hash_va = dk.d_val; have_hash = 1; break;
            case DT_GNU_HASH:    gnu_hash_va = dk.d_val; have_gnu_hash = 1; break;
            case DT_ANDROID_RELA:   aps2_va = dk.d_val; have_aps2 = 1; break;
            case DT_ANDROID_RELASZ: aps2_size = dk.d_val; have_aps2_size = 1; break;
            case DT_RELA:        rela_va = dk.d_val; break;
            case DT_RELASZ:      relasz = dk.d_val; break;
            case DT_RELAENT:     relaent = dk.d_val; break;
            case DT_PLTREL:      pltrel = dk.d_val; break;
            case DT_JMPREL:      jmprel_va = dk.d_val; break;
            case DT_PLTRELSZ:    pltrelsz = dk.d_val; break;
            case DT_RELR:        relr_va = dk.d_val; break;
            case DT_RELRSZ:      relrsz = dk.d_val; break;
            case DT_RELRENT:     relrent = dk.d_val; break;
            case DT_INIT:        init_va = dk.d_val; have_init = 1; break;
            case DT_INIT_ARRAY:  init_arr_va = dk.d_val; break;
            case DT_INIT_ARRAYSZ:init_arr_sz = dk.d_val; break;
            default: break;
            }
        }
        if (!terminated || have_aps2 != have_aps2_size ||
            (have_aps2 && (aps2_size < 4 ||
                           !in_range_u64(tmp.min_vaddr, tmp.memsz, aps2_va, aps2_size))) ||
            (relasz && (relaent != sizeof(elf64_rela) || relasz % sizeof(elf64_rela) != 0 ||
                        !in_range_u64(tmp.min_vaddr, tmp.memsz, rela_va, relasz))) ||
            (pltrelsz && (pltrel != DT_RELA || pltrelsz % sizeof(elf64_rela) != 0 ||
                          !in_range_u64(tmp.min_vaddr, tmp.memsz, jmprel_va, pltrelsz))) ||
            (relrsz && (relrent != 8 || relrsz % 8 != 0 ||
                        !in_range_u64(tmp.min_vaddr, tmp.memsz, relr_va, relrsz))) ||
            (init_arr_sz && (init_arr_sz % 8 != 0 ||
                             !in_range_u64(tmp.min_vaddr, tmp.memsz, init_arr_va, init_arr_sz))))
            goto invalid_dynamic;
        if (have_sym || have_str || have_strsz || have_hash || have_gnu_hash) {
            size_t limit, nsysv = 0, ngnu = 0;
            if (!have_sym || !have_str || !have_strsz || !str_sz ||
                syment != sizeof(elf64_sym) ||
                !in_range_u64(tmp.min_vaddr, tmp.memsz, sym_va, sizeof(elf64_sym)) ||
                !in_range_u64(tmp.min_vaddr, tmp.memsz, str_va, str_sz))
                goto invalid_dynamic;
            /* Distinct non-overlapping symbol and string tables. */
            if (str_va <= sym_va && sym_va - str_va < str_sz) goto invalid_dynamic;
            limit = (tmp.memsz - (size_t)(sym_va - tmp.min_vaddr)) / sizeof(elf64_sym);
            if (str_va > sym_va && (str_va - sym_va) / sizeof(elf64_sym) < limit)
                limit = (size_t)((str_va - sym_va) / sizeof(elf64_sym));
            if (!limit) goto invalid_dynamic;
            if (have_hash && arm64_sysv_hash_count(&tmp, hash_va, limit, &nsysv) != 0)
                goto invalid_dynamic;
            if (have_gnu_hash && arm64_gnu_hash_count(&tmp, gnu_hash_va,
                                                     nsysv ? nsysv : limit, &ngnu) != 0)
                goto invalid_dynamic;
            tmp.symtab = (const elf64_sym *)(tmp.mem + (sym_va - tmp.min_vaddr));
            tmp.strtab = (const char *)(tmp.mem + (str_va - tmp.min_vaddr));
            tmp.strsz = (size_t)str_sz;
            /* Legacy hashless objects retain the previous bounded heuristic;
             * the hash-derived count is authoritative whenever present. */
            tmp.nsyms = nsysv ? nsysv : (ngnu ? ngnu : limit);
        }
        if (relrsz >= 8 && in_range_u64(tmp.min_vaddr, tmp.memsz, relr_va, relrsz)) {
            const uint8_t *rp = tmp.mem + (relr_va - tmp.min_vaddr);
            size_t cnt = (size_t)(relrsz / 8u);
            uint64_t where = 0;
            int have_base = 0;
            for (size_t k = 0; k < cnt; k++) {
                uint64_t e = 0;
                memcpy(&e, rp + k * 8u, 8);
                if ((e & 1ULL) == 0) {
                    where = e;
                    if ((where & 7ULL) || where > UINT64_MAX - 8 ||
                        !in_range_u64(tmp.min_vaddr, tmp.memsz, where, 8)) goto invalid_dynamic;
                    have_base = 1;
                    {
                        uint8_t *wp = tmp.mem + (where - tmp.min_vaddr);
                        uint64_t v = 0;
                        memcpy(&v, wp, 8);
                        v += tmp.bias;
                        memcpy(wp, &v, 8);
                    }
                    where += 8;
                } else {
                    if (!have_base || where > UINT64_MAX - 63ULL * 8ULL) goto invalid_dynamic;
                    for (int b = 1; b < 64; b++) {
                        if (e & (1ULL << b)) {
                            uint64_t a = where + (uint64_t)(b - 1) * 8ULL;
                            if (!in_range_u64(tmp.min_vaddr, tmp.memsz, a, 8)) goto invalid_dynamic;
                            {
                                uint8_t *wp = tmp.mem + (a - tmp.min_vaddr);
                                uint64_t v = 0;
                                memcpy(&v, wp, 8);
                                v += tmp.bias;
                                memcpy(wp, &v, 8);
                            }
                        }
                    }
                    where += 63ULL * 8ULL;
                }
            }
        }
        if (have_aps2 && apply_aps2_locked(&tmp, aps2_va, aps2_size) != 0)
            goto invalid_dynamic;
        if (relasz >= sizeof(elf64_rela) && in_range_u64(tmp.min_vaddr, tmp.memsz, rela_va, relasz)) {
            if (apply_rela_table_locked(&tmp, (const elf64_rela *)(tmp.mem + (rela_va - tmp.min_vaddr)),
                                        (size_t)(relasz / sizeof(elf64_rela))) != 0) goto invalid_dynamic;
        }
        if (pltrelsz >= sizeof(elf64_rela) && in_range_u64(tmp.min_vaddr, tmp.memsz, jmprel_va, pltrelsz)) {
            if (apply_rela_table_locked(&tmp, (const elf64_rela *)(tmp.mem + (jmprel_va - tmp.min_vaddr)),
                                        (size_t)(pltrelsz / sizeof(elf64_rela))) != 0) goto invalid_dynamic;
        }
    }

    tmp.used = 1;
    g_libs[slot] = tmp;
    lib_mem = tmp.mem;
    lib_memsz = tmp.memsz;
    lib_min_vaddr = tmp.min_vaddr;
    afw_libs_wrunlock();

    /* The strict graph transaction owns this mapping even if a constructor
     * fails. The outer transaction will remove all newly mapped nodes. */
    if (graph) {
        graph->loaded |= UINT32_C(1) << (unsigned)slot;
        if (have_init && init_va) {
            uint64_t fn = tmp.bias + init_va;
            int valid = 0;
            for (size_t j = 0; j < tmp.exec_count; ++j)
                if (in_range_u64(tmp.exec_ranges[j].va, tmp.exec_ranges[j].size, init_va, 4))
                    valid = 1;
            if (!valid || (fn & 3u) ||
                afw_arm64_exec(fn, NULL, NULL, NULL, NULL, NULL, NULL) != 0) {
                fprintf(stderr, "[arm64] DT_INIT failed: %s\n", path);
                return -15;
            }
        }
    }
    /* DT_INIT precedes DT_INIT_ARRAY. Legacy explicit loads retain the
     * historical best-effort array behavior; scoped automatic loads fail
     * closed on invalid targets and execution errors. */
    if (init_arr_sz >= 8 && in_range_u64(lib_min_vaddr, lib_memsz, init_arr_va, init_arr_sz)) {
        const uint8_t *ctors = lib_mem + (init_arr_va - lib_min_vaddr);
        size_t nctors = (size_t)(init_arr_sz / 8u);
        uint64_t mem_lo = (uint64_t)(uintptr_t)lib_mem;
        uint64_t mem_hi = (lib_memsz >= 4) ? (mem_lo + (uint64_t)lib_memsz - 4ULL) : 0ULL;
        for (size_t k = 0; k < nctors; k++) {
            uint64_t fn = 0;
            memcpy(&fn, ctors + k * 8u, 8);
            if (!fn || fn == ~0ULL) continue;
            if (graph) {
                int valid = 0;
                uint64_t va = fn - tmp.bias;
                for (size_t j = 0; j < tmp.exec_count; ++j)
                    if (in_range_u64(tmp.exec_ranges[j].va, tmp.exec_ranges[j].size, va, 4))
                        valid = 1;
                if (!valid || (fn & 3u) ||
                    afw_arm64_exec(fn, NULL, NULL, NULL, NULL, NULL, NULL) != 0) {
                    fprintf(stderr, "[arm64] DT_INIT_ARRAY[%zu] failed: %s\n", k, path);
                    return -15;
                }
            } else if ((fn & 3ULL) == 0 && lib_memsz >= 4 && fn >= mem_lo && fn <= mem_hi) {
                (void)afw_arm64_exec(fn, NULL, NULL, NULL, NULL, NULL, NULL);
            }
        }
    }

    return slot + 1;

invalid_dynamic:
    /* No slot was published. Undo import entries allocated by this attempt. */
    g_nimports = imports_before;
    afw_libs_wrunlock();
    afw_os_aligned_free(tmp.mem);
    fprintf(stderr, "[arm64] malformed or unsupported ELF dynamic metadata\n");
    return -10;
}

/* Remove an entire graph atomically with respect to the library registry.
 * A separately loaded consumer or registered JNI target can keep it live.
 * Caller holds the recursive load/unload serialization lock. */
static int arm64_can_unload_locked(uint32_t mask) {
    if (!mask || afw_os_atomic_load_i32(&g_exec_active) > 0 ||
        arm64_zlib_blocks_unload(mask) || arm64_tsd_blocks_unload(mask)) return 0;
    for (int i = 0; i < MAX_ARM64_LIBS; ++i) {
        uint32_t bit = UINT32_C(1) << (unsigned)i;
        if (mask & bit) {
            if (!g_libs[i].used || g_libs[i].native_pins) return 0;
        } else if (g_libs[i].used && (g_libs[i].dependencies & mask)) return 0;
    }
    return 1;
}

static uint32_t arm64_root_mask_locked(int32_t handle) {
    const arm64_lib *lib = &g_libs[handle - 1];
    return !lib->used ? 0 : lib->graph_member ? lib->graph_members :
           (UINT32_C(1) << (unsigned)(handle - 1));
}

static int32_t arm64_unload_mask(uint32_t mask) {
    uint8_t *mem[MAX_ARM64_LIBS] = {0};
    if (!mask) return -1;
    afw_libs_wrlock();
    if (!arm64_can_unload_locked(mask)) goto busy;
    for (int i = 0; i < MAX_ARM64_LIBS; ++i) {
        if (!(mask & (UINT32_C(1) << (unsigned)i))) continue;
        mem[i] = g_libs[i].mem;
        memset(&g_libs[i], 0, sizeof g_libs[i]);
    }
    afw_libs_wrunlock();
    arm64_zlib_cleanup(mask);
    afw_arm64_jit_flush_all();
    for (int i = 0; i < MAX_ARM64_LIBS; ++i)
        if (mem[i]) afw_os_aligned_free(mem[i]);
    return 0;
busy:
    afw_libs_wrunlock();
    return -2;
}

SYSV int32_t afw_arm64_load(const char *path) {
    afw_dlopen_lock();
    int32_t h = g_unload_hook_active ? -2 : arm64_load_impl(path, NULL, 0);
    afw_dlopen_unlock();
    return h;
}

SYSV int32_t afw_arm64_load_with_needed(const char *path) {
    if (!path || !*path) return -1;
    arm64_load_graph *graph = (arm64_load_graph *)calloc(1, sizeof *graph);
    if (!graph) return -9;
    afw_dlopen_lock();
    uint32_t closure = 0;
    int32_t h = g_unload_hook_active ? -2 : arm64_graph_visit(graph, path, &closure, 0);
    if (h > 0) {
        afw_libs_wrlock();
        g_libs[h - 1].graph_members = graph->loaded;
        afw_libs_wrunlock();
    } else if (graph->loaded && arm64_unload_mask(graph->loaded) != 0) {
        fprintf(stderr, "[arm64] failed DT_NEEDED graph retained (busy)\n");
    }
    afw_dlopen_unlock();
    free(graph);
    return h;
}

SYSV int32_t afw_arm64_unload(int32_t handle) {
    if (handle <= 0 || handle > MAX_ARM64_LIBS) return -1;
    afw_dlopen_lock();
    afw_libs_rdlock();
    uint32_t mask = arm64_root_mask_locked(handle);
    afw_libs_rdunlock();
    int32_t rc = g_unload_hook_active ? -2 : mask ? arm64_unload_mask(mask) : -1;
    afw_dlopen_unlock();
    return rc;
}

/* Preflight and reserve the entire engine before running a host cleanup
 * callback. No loader lock is held across the callback. Only its thread
 * may execute guest code, and no new native target may be pinned. The
 * callback must return synchronously; failed cleanup keeps the graph.
 * Existing raw address lookup/execute races outside this transaction
 * are not a safe handle-based invocation API. */
SYSV int32_t afw_arm64_unload_with_hook(int32_t handle,
                                       afw_arm64_unload_cb callback, void *ud) {
    if (handle <= 0 || handle > MAX_ARM64_LIBS || !callback) return -1;
    afw_dlopen_lock();
    afw_libs_wrlock();
    uint32_t mask = arm64_root_mask_locked(handle);
    if (g_unload_hook_active || !arm64_can_unload_locked(mask)) {
        afw_libs_wrunlock();
        afw_dlopen_unlock();
        return mask ? -2 : -1;
    }
    g_unload_hook_active = 1;
    g_unload_hook_thread = 1;
    afw_libs_wrunlock();
    afw_dlopen_unlock();

    int32_t rc = callback(handle, ud);
    afw_dlopen_lock();
    if (rc == 0) rc = arm64_unload_mask(mask);
    afw_libs_wrlock();
    g_unload_hook_thread = 0;
    g_unload_hook_active = 0;
    afw_libs_wrunlock();
    afw_dlopen_unlock();
    return rc;
}

/* Validate and pin an instruction address before publishing a native
 * thunk to ART. Pinning and unload share the same library write lock. */
SYSV int32_t afw_arm64_pin_native(int32_t handle, uint64_t addr) {
    int32_t rc = -1;
    if (handle <= 0 || handle > MAX_ARM64_LIBS || !addr || (addr & 3u))
        return -1;
    afw_libs_wrlock();
    arm64_lib *lib = &g_libs[handle - 1];
    if (!g_unload_hook_active && lib->used == 1 && lib->native_pins != UINT32_MAX) {
        uint64_t va = addr - lib->bias;
        for (size_t i = 0; i < lib->exec_count; ++i) {
            if (in_range_u64(lib->exec_ranges[i].va, lib->exec_ranges[i].size, va, 4)) {
                ++lib->native_pins;
                rc = 0;
                break;
            }
        }
    }
    afw_libs_wrunlock();
    return rc;
}

SYSV int32_t afw_arm64_unpin_native(int32_t handle) {
    int32_t rc = -1;
    if (handle <= 0 || handle > MAX_ARM64_LIBS) return -1;
    afw_libs_wrlock();
    arm64_lib *lib = &g_libs[handle - 1];
    if (lib->used == 1 && lib->native_pins) {
        --lib->native_pins;
        rc = 0;
    }
    afw_libs_wrunlock();
    return rc;
}

SYSV void afw_arm64_set_jit(int32_t enabled) {
    afw_arm64_jit_set_enabled(enabled ? 1 : 0);
}

SYSV void afw_arm64_get_stats(uint64_t *blocks_out, uint64_t *jit_insns_out,
                              uint64_t *interp_insns_out, uint32_t *cache_used_out,
                              uint32_t *cache_cap_out) {
    afw_arm64_jit_stats st;
    afw_arm64_jit_get_stats(&st);
    if (blocks_out)       *blocks_out       = st.blocks_compiled;
    if (jit_insns_out)    *jit_insns_out    = st.jit_insns_executed;
    if (interp_insns_out) *interp_insns_out = st.interp_insns_executed;
    if (cache_used_out)   *cache_used_out   = st.cache_used_bytes;
    if (cache_cap_out)    *cache_cap_out    = st.cache_cap_bytes;
}

SYSV uint64_t afw_arm64_sym(int32_t handle, const char *name) {
    const arm64_lib *lib;
    size_t i;
    uint64_t res = 0;
    if (handle <= 0 || handle > MAX_ARM64_LIBS || !name) return 0;
    afw_libs_rdlock();
    lib = &g_libs[handle - 1];
    if (lib->used == 1 && lib->symtab && lib->strtab) {
        for (i = 0; i < lib->nsyms; i++) {
            elf64_sym s;
            const char *nm;
            memcpy(&s, &lib->symtab[i], sizeof s);
            if (s.st_shndx == 0 || s.st_value == 0) continue;
            nm = lib_sym_name(lib, s.st_name);
            if (nm && strcmp(nm, name) == 0) {
                res = lib->bias + s.st_value;
                break;
            }
        }
    }
    afw_libs_rdunlock();
    return res;
}

SYSV int32_t afw_arm64_list_exports(int32_t handle, const char *prefix,
                                    char *out_buf, int32_t out_cap) {
    const arm64_lib *lib;
    size_t i, plen = prefix ? strlen(prefix) : 0;
    int32_t pos = 0, count = 0;
    if (handle <= 0 || handle > MAX_ARM64_LIBS) return 0;
    afw_libs_rdlock();
    lib = &g_libs[handle - 1];
    if (lib->used == 1 && lib->symtab && lib->strtab) {
        for (i = 0; i < lib->nsyms; i++) {
            elf64_sym s;
            const char *nm;
            size_t nlen;
            memcpy(&s, &lib->symtab[i], sizeof s);
            if (s.st_shndx == 0 || s.st_value == 0) continue;
            nm = lib_sym_name(lib, s.st_name);
            if (!nm) continue;
            if (plen && strncmp(nm, prefix, plen) != 0) continue;
            nlen = strlen(nm);
            if (out_buf && out_cap > 0 && pos < out_cap && nlen < (size_t)(out_cap - pos)) {
                memcpy(out_buf + pos, nm, nlen + 1);
                pos += (int32_t)nlen + 1;
            }
            count++;
        }
    }
    afw_libs_rdunlock();
    return count;
}

/* ========================================================================= */
/* ARMv8-A User-Mode CPU Interpreter + JIT Dispatch                          */
/* ========================================================================= */

typedef afw_arm64_cpu arm64_cpu;

static uint64_t get_reg_zr(const arm64_cpu *c, int r, int sf) {
    uint64_t val = (r == 31) ? 0ULL : c->x[r];
    return sf ? val : (val & 0xFFFFFFFFULL);
}
static uint64_t get_reg_sp(const arm64_cpu *c, int r, int sf) {
    uint64_t val = (r == 31) ? c->sp : c->x[r];
    return sf ? val : (val & 0xFFFFFFFFULL);
}
static void set_reg_zr(arm64_cpu *c, int r, uint64_t val, int sf) {
    if (r == 31) return;
    c->x[r] = sf ? val : (val & 0xFFFFFFFFULL);
}
static void set_reg_sp(arm64_cpu *c, int r, uint64_t val, int sf) {
    if (r == 31) c->sp = sf ? val : (val & 0xFFFFFFFFULL);
    else c->x[r] = sf ? val : (val & 0xFFFFFFFFULL);
}

static int64_t sext(uint64_t val, int bits) {
    uint64_t shift = (uint64_t)(64 - bits);
    return (int64_t)(val << shift) >> shift;
}

static int cond_holds(const arm64_cpu *c, int cond) {
    int res;
    switch (cond >> 1) {
    case 0: res = c->Z; break;
    case 1: res = c->C; break;
    case 2: res = c->N; break;
    case 3: res = c->V; break;
    case 4: res = c->C && !c->Z; break;
    case 5: res = (c->N == c->V); break;
    case 6: res = (c->N == c->V) && !c->Z; break;
    default: res = 1; break;
    }
    if ((cond & 1) && cond != 15) res = !res;
    return res;
}

static uint64_t add_with_flags(arm64_cpu *c, uint64_t a, uint64_t b, int sub, int sf, int setf) {
    uint64_t op2 = sub ? ~b : b;
    uint64_t carry_in = sub ? 1ULL : 0ULL;
    uint64_t res;
    if (sf) {
        unsigned __int128 sum = (unsigned __int128)a + (unsigned __int128)op2 + carry_in;
        res = (uint64_t)sum;
        if (setf) {
            c->N = (int)(res >> 63);
            c->Z = (res == 0);
            c->C = (int)(sum >> 64);
            c->V = (int)(((~(a ^ op2) & (a ^ res)) >> 63) & 1ULL);
        }
    } else {
        uint64_t a32 = a & 0xFFFFFFFFULL, b32 = op2 & 0xFFFFFFFFULL;
        uint64_t sum = a32 + b32 + carry_in;
        res = sum & 0xFFFFFFFFULL;
        if (setf) {
            c->N = (int)((res >> 31) & 1ULL);
            c->Z = (res == 0);
            c->C = (int)((sum >> 32) & 1ULL);
            c->V = (int)(((~(a32 ^ b32) & (a32 ^ res)) >> 31) & 1ULL);
        }
    }
    return res;
}

static uint64_t decode_bitmask(int N, int imms, int immr, int sf) {
    int len = 0;
    uint32_t comb = (uint32_t)((N << 6) | (~imms & 0x3F));
    for (int i = 6; i >= 0; i--) if (comb & (1u << i)) { len = i; break; }
    if (len < 1) return 0;
    int esize = 1 << len;
    int levels = esize - 1;
    int s = imms & levels;
    int r = immr & levels;
    uint64_t welem = (s + 1 == 64) ? ~0ULL : ((1ULL << (s + 1)) - 1ULL);
    if (r != 0) {
        if (esize == 64) welem = (welem >> r) | (welem << (64 - r));
        else {
            uint64_t emask = (1ULL << esize) - 1ULL;
            welem = ((welem >> r) | (welem << (esize - r))) & emask;
        }
    }
    uint64_t res = 0;
    for (int bit = 0; bit < (sf ? 64 : 32); bit += esize)
        res |= (welem << bit);
    return sf ? res : (res & 0xFFFFFFFFULL);
}

static uint64_t shift_reg(uint64_t v, int stype, int amt, int sf) {
    if (!sf) {
        uint32_t w = (uint32_t)v;
        amt &= 31;
        if (amt == 0) return w;
        if (stype == 0) return (uint32_t)(w << amt);
        if (stype == 1) return (uint32_t)(w >> amt);
        if (stype == 2) return (uint32_t)((int32_t)w >> amt);
        return (uint32_t)((w >> amt) | (w << (32 - amt)));
    }
    amt &= 63;
    if (amt == 0) return v;
    if (stype == 0) return v << amt;
    if (stype == 1) return v >> amt;
    if (stype == 2) return (uint64_t)((int64_t)v >> amt);
    return (v >> amt) | (v << (64 - amt));
}

static uint64_t extend_reg(uint64_t v, int opt, int amt) {
    uint64_t e;
    switch (opt) {
    case 0: e = v & 0xFFULL; break;
    case 1: e = v & 0xFFFFULL; break;
    case 2: e = v & 0xFFFFFFFFULL; break;
    case 3: e = v; break;
    case 4: e = (uint64_t)(int64_t)(int8_t)v; break;
    case 5: e = (uint64_t)(int64_t)(int16_t)v; break;
    case 6: e = (uint64_t)(int64_t)(int32_t)v; break;
    default: e = v; break;
    }
    return e << (amt & 7);
}

static void set_v_d(arm64_cpu *c, int rd, double val) {
    memset(&c->v[rd], 0, 16);
    c->v[rd].d[0] = val;
}
static void set_v_s(arm64_cpu *c, int rd, float val) {
    memset(&c->v[rd], 0, 16);
    c->v[rd].s[0] = val;
}
static void set_v_u64(arm64_cpu *c, int rd, uint64_t val) {
    c->v[rd].u[0] = val;
    c->v[rd].u[1] = 0;
}

/* Saturating IEEE-754 -> integer conversions matching ARM64 FCVTZS / FCVTZU without UB */
static uint64_t fcvtzs_sat(double dv, int sf) {
    if (isnan(dv)) return 0;
    if (sf) {
        if (dv >= 9223372036854775808.0) return (uint64_t)INT64_MAX;
        if (dv <= -9223372036854775808.0) return (uint64_t)INT64_MIN;
        return (uint64_t)(int64_t)dv;
    } else {
        if (dv >= 2147483647.0) return (uint64_t)(uint32_t)INT32_MAX;
        if (dv <= -2147483648.0) return (uint64_t)(uint32_t)INT32_MIN;
        return (uint64_t)(uint32_t)(int32_t)dv;
    }
}

static uint64_t fcvtzu_sat(double dv, int sf) {
    if (isnan(dv) || dv <= 0.0) return 0;
    if (sf) {
        if (dv >= 18446744073709551616.0) return UINT64_MAX;
        return (uint64_t)dv;
    } else {
        if (dv >= 4294967295.0) return UINT32_MAX;
        return (uint64_t)(uint32_t)dv;
    }
}

static int handle_import_call(arm64_cpu *c, uint64_t idx,
                              afw_arm64_jni_raw_cb raw_cb, void *ud,
                              uint64_t guest_env, uint64_t entry_pc) {
    char nm[96];
    nm[0] = '\0';
    afw_libs_rdlock();
    if (idx < (uint64_t)g_nimports) {
        memcpy(nm, g_imports[idx], sizeof nm);
        nm[sizeof(nm) - 1] = '\0';
    }
    afw_libs_rdunlock();
    if (!nm[0]) return -1;
    if (arm64_zlib_name(nm)) {
        uint32_t image = arm64_zlib_image(c->x[30]);
        if (!image) image = arm64_zlib_image(entry_pc);
        int zrc = arm64_zlib_import(nm, c->x, image);
        if (zrc) return zrc > 0 ? 0 : -1;
    }
    int32_t bitmap_slot = -1;
    if (!strcmp(nm, "AndroidBitmap_getInfo")) bitmap_slot = AFW_ARM64_BITMAP_GET_INFO;
    else if (!strcmp(nm, "AndroidBitmap_lockPixels")) bitmap_slot = AFW_ARM64_BITMAP_LOCK;
    else if (!strcmp(nm, "AndroidBitmap_unlockPixels")) bitmap_slot = AFW_ARM64_BITMAP_UNLOCK;
    if (bitmap_slot >= 0) {
        if (!raw_cb || !guest_env || c->x[0] != guest_env) return -1;
        afw_arm64_call_args frame = {0};
        afw_arm64_call_result result = {0};
        memcpy(frame.x, c->x, sizeof frame.x);
        if (raw_cb(bitmap_slot, &frame, &result, ud)) return -1;
        c->x[0] = result.x[0];
        return 0;
    }


    /* Bionic FORTIFY supplies object sizes, not guest-memory permissions.
     * Check its contract before invoking a host routine. SIZE_MAX means
     * that the caller has no known compile-time object bound. */
    if (strcmp(nm, "__memcpy_chk") == 0 || strcmp(nm, "__memmove_chk") == 0 ||
        strcmp(nm, "__memset_chk") == 0) {
        if (c->x[2] > c->x[3] ||
            (c->x[2] && (!c->x[0] || (!c->x[1] && strcmp(nm, "__memset_chk") != 0))))
            goto fortify_failure;
    } else if (strcmp(nm, "__strlen_chk") == 0) {
        const char *str = (const char *)(uintptr_t)c->x[0];
        if (!str || (c->x[1] != SIZE_MAX && !memchr(str, 0, (size_t)c->x[1])))
            goto fortify_failure;
    } else if (strcmp(nm, "__strcpy_chk") == 0 || strcmp(nm, "__strcat_chk") == 0) {
        char *dst = (char *)(uintptr_t)c->x[0];
        const char *str = (const char *)(uintptr_t)c->x[1];
        size_t cap = (size_t)c->x[2];
        if (!dst || !str) goto fortify_failure;
        if (cap != SIZE_MAX) {
            size_t used = 0;
            if (strcmp(nm, "__strcat_chk") == 0) {
                const char *nul = (const char *)memchr(dst, 0, cap);
                if (!nul) goto fortify_failure;
                used = (size_t)(nul - dst);
            }
            /* Inspect only up to the remaining destination capacity.
             * Do not modify the destination before the bound is established. */
            size_t i = 0;
            while (i < cap - used && str[i]) ++i;
            if (i == cap - used) goto fortify_failure;
        }
    }

    if (strcmp(nm, "__errno") == 0) {
        c->x[0] = (uint64_t)(uintptr_t)&g_arm64_guest_errno;
        return 0;
    }

    /* Use the guest Bionic ABI, not the host's sysconf enumeration or
     * Linux x86-64 syscall numbers. The current virtual CPU topology
     * is the four CPUs advertised by fd.c's /sys/devices/system/cpu. */
    if (!strcmp(nm, "sysconf") || !strcmp(nm, "getpagesize")) {
        uint32_t key = (uint32_t)c->x[0];
        if (!strcmp(nm, "getpagesize") || key == 0x27 || key == 0x28)
            c->x[0] = AFW_PAGE_SIZE;
        else if (key == 0x60 || key == 0x61) c->x[0] = 4;
        else {
            fprintf(stderr, "[arm64] unsupported sysconf selector: %u\n", (unsigned)key);
            g_arm64_guest_errno = 22;
            c->x[0] = UINT64_MAX;
        }
        return 0;
    }
    if (!strcmp(nm, "getauxval")) {
        /* Do not expose host x86 feature flags or promise any optional
         * guest ARM cryptographic/vector instructions. Zero masks
         * deliberately select portable code paths. */
        switch (c->x[0]) {
        case 6: c->x[0] = AFW_PAGE_SIZE; break; /* AT_PAGESZ */
        case 16: case 26: c->x[0] = 0; break; /* AT_HWCAP, AT_HWCAP2 */
        default: g_arm64_guest_errno = 2; c->x[0] = 0; break; /* ENOENT */
        }
        return 0;
    }
    if (!strcmp(nm, "perror")) {
        /* UCRT strerror numbers are not Bionic errno numbers. Report
         * the guest number without inventing a host error description. */
        const char *prefix = (const char *)(uintptr_t)c->x[0];
        if (c->x[0] && c->x[0] < 4096) return -1;
        fprintf(stderr, "[arm64] %s%sBionic errno %d\n",
                prefix ? prefix : "", prefix && *prefix ? ": " : "",
                (int)g_arm64_guest_errno);
        return 0;
    }
    int entropy_syscall = !strcmp(nm, "syscall") && c->x[0] == 278;
    if (!strcmp(nm, "gettid") || (!strcmp(nm, "syscall") && c->x[0] == 178)) {
        c->x[0] = afw_os_current_tid();
        return 0;
    }
    if (!strcmp(nm, "syscall") && !entropy_syscall) {
        fprintf(stderr, "[arm64] unsupported AArch64 syscall: %llu\n",
                (unsigned long long)c->x[0]);
        g_arm64_guest_errno = 38; /* ENOSYS */
        c->x[0] = UINT64_MAX;
        return 0;
    }

    /* Cryptographic entropy comes from the host OS, never rand(), a
     * fabricated success, or an emulated deterministic PRNG. The guest
     * memory contract is still trusted in-process pointers. */
    if (!strcmp(nm, "arc4random_buf") || !strcmp(nm, "getentropy") ||
        !strcmp(nm, "getrandom") || entropy_syscall) {
        int arc = !strcmp(nm, "arc4random_buf");
        int entropy = !strcmp(nm, "getentropy");
        unsigned arg = entropy_syscall ? 1 : 0;
        uint64_t ptr = c->x[arg], len = c->x[arg + 1];
        int32_t err = 0;
        /* getentropy's API limits requests to 256 bytes. getrandom's
         * supported flags are 0 and GRND_NONBLOCK on an initialized OS
         * source; do not silently treat GRND_RANDOM as the same source. */
        if (entropy && len > 256) err = 5; /* EIO */
        else if (!arc && !entropy &&
                 (((uint32_t)c->x[arg + 2] & ~UINT32_C(1)) || len > INT64_MAX))
            err = 22; /* EINVAL */
        else if (len && (ptr < 4096 || ptr > UINT64_MAX - len))
            err = 14; /* EFAULT */
        else if (len && afw_random_bytes((void *)(uintptr_t)ptr, (size_t)len))
            err = 5; /* EIO */
        if (err) {
            g_arm64_guest_errno = err;
            if (arc) {
                /* void API: a failure cannot be returned to the guest
                 * as success. Abort this translated invocation. */
                fprintf(stderr, "[arm64] arc4random_buf failed: %d\n", (int)err);
                return -1;
            }
            c->x[0] = UINT64_MAX;
        } else if (!arc) {
            c->x[0] = entropy ? 0 : len;
        }
        return 0;
    }

    if (!strcmp(nm, "mmap") || !strcmp(nm, "mmap64") ||
        !strcmp(nm, "munmap") || !strcmp(nm, "mprotect") || !strcmp(nm, "madvise")) {
        int64_t result = arm64_guest_mapping(nm, c->x);
        if (result < 0) {
            g_arm64_guest_errno = (int32_t)-result;
            c->x[0] = UINT64_MAX;
        } else c->x[0] = (uint64_t)result;
        return 0;
    }

    if (!strcmp(nm, "pthread_key_create") || !strcmp(nm, "pthread_key_delete") ||
        !strcmp(nm, "pthread_getspecific") || !strcmp(nm, "pthread_setspecific")) {
        c->x[0] = arm64_pthread_tsd(nm, c->x);
        return 0;
    }

    if (!strcmp(nm, "pthread_rwlock_init") || !strcmp(nm, "pthread_rwlock_rdlock") ||
        !strcmp(nm, "pthread_rwlock_wrlock") || !strcmp(nm, "pthread_rwlock_tryrdlock") ||
        !strcmp(nm, "pthread_rwlock_trywrlock") || !strcmp(nm, "pthread_rwlock_unlock") ||
        !strcmp(nm, "pthread_rwlock_destroy")) {
        c->x[0] = (uint64_t)arm64_pthread_rwlock(nm, c->x[0], c->x[1]);
        return 0;
    }

    if (!strcmp(nm, "pthread_mutex_init") || !strcmp(nm, "pthread_mutex_lock") ||
        !strcmp(nm, "pthread_mutex_trylock") || !strcmp(nm, "pthread_mutex_unlock") ||
        !strcmp(nm, "pthread_mutex_destroy")) {
        c->x[0] = (uint64_t)arm64_pthread_mutex(nm, c->x[0], c->x[1]);
        return 0;
    }

    if (!strcmp(nm, "pthread_once")) {
        if (arm64_pthread_once(c->x[0], c->x[1])) {
            fprintf(stderr, "[arm64] pthread_once failed or timed out\n");
            return -1;
        }
        c->x[0] = 0;
        return 0;
    }

    /* Reuse the runtime FD table; never reinterpret a guest int as a
     * host HANDLE or FILE*. Translate Linux negative errno to libc -1.
     * Restrict open flags to those shared by AArch64 and x86-64. */
    if (!strcmp(nm, "open") || !strcmp(nm, "open64") || !strcmp(nm, "openat") ||
        !strcmp(nm, "close") || !strcmp(nm, "read") || !strcmp(nm, "__read_chk") ||
        !strcmp(nm, "write") || !strcmp(nm, "__write_chk") ||
        !strcmp(nm, "lseek") || !strcmp(nm, "lseek64")) {
        int64_t result;
        if (!strcmp(nm, "open") || !strcmp(nm, "open64") || !strcmp(nm, "openat")) {
            int at = !strcmp(nm, "openat");
            uint64_t path = c->x[at ? 1 : 0];
            uint32_t flags = (uint32_t)c->x[at ? 2 : 1];
            const uint32_t common_flags = 3u | 0x40u | 0x80u | 0x100u |
                                          0x200u | 0x400u | 0x80000u;
            if (path < 4096) result = -14;
            else if (flags & ~common_flags) result = -22;
            else result = afw_fd_openat(at ? (int32_t)c->x[0] : -100,
                (const char *)(uintptr_t)path, flags, (uint32_t)c->x[at ? 3 : 2]);
        } else if (!strcmp(nm, "close")) {
            result = afw_fd_close((int32_t)c->x[0]);
        } else if (!strcmp(nm, "lseek") || !strcmp(nm, "lseek64")) {
            result = afw_fd_lseek((int32_t)c->x[0], (int64_t)c->x[1], (int32_t)c->x[2]);
        } else {
            uint64_t ptr = c->x[1], len = c->x[2];
            if (nm[0] == '_' && len > c->x[3]) goto fortify_failure;
            if (len && (ptr < 4096 || ptr > UINT64_MAX - len)) result = -14;
            else if (!strcmp(nm, "read") || !strcmp(nm, "__read_chk"))
                result = afw_fd_read((int32_t)c->x[0], (void *)(uintptr_t)ptr, len);
            else result = afw_fd_write((int32_t)c->x[0], (const void *)(uintptr_t)ptr, len);
        }
        if (result < 0) {
            g_arm64_guest_errno = (int32_t)-result;
            c->x[0] = UINT64_MAX;
        } else c->x[0] = (uint64_t)result;
        return 0;
    }

    /* String & memory functions (including Bionic FORTIFY variants, NULL/zero-len safe) */
    if (strcmp(nm, "strlen") == 0 || strcmp(nm, "__strlen_chk") == 0) {
        const char *s = (const char *)(uintptr_t)c->x[0];
        c->x[0] = s ? (uint64_t)strlen(s) : 0;
    } else if (strcmp(nm, "strnlen") == 0) {
        const char *s = (const char *)(uintptr_t)c->x[0];
        size_t n = (size_t)c->x[1], k = 0;
        if (s) while (k < n && s[k]) k++;
        c->x[0] = (uint64_t)k;
    } else if (strcmp(nm, "strcmp") == 0) {
        const char *a = (const char *)(uintptr_t)c->x[0], *b = (const char *)(uintptr_t)c->x[1];
        c->x[0] = (a && b) ? (uint64_t)(int64_t)strcmp(a, b) : 0;
    } else if (strcmp(nm, "strncmp") == 0) {
        const char *a = (const char *)(uintptr_t)c->x[0], *b = (const char *)(uintptr_t)c->x[1];
        size_t n = (size_t)c->x[2];
        c->x[0] = (n > 0 && a && b) ? (uint64_t)(int64_t)strncmp(a, b, n) : 0;
    } else if (strcmp(nm, "strcpy") == 0 || strcmp(nm, "__strcpy_chk") == 0) {
        char *d = (char *)(uintptr_t)c->x[0];
        const char *s = (const char *)(uintptr_t)c->x[1];
        c->x[0] = (d && s) ? (uint64_t)(uintptr_t)strcpy(d, s) : (uint64_t)(uintptr_t)d;
    } else if (strcmp(nm, "strncpy") == 0) {
        char *d = (char *)(uintptr_t)c->x[0];
        const char *s = (const char *)(uintptr_t)c->x[1];
        size_t n = (size_t)c->x[2];
        c->x[0] = (n > 0 && d && s) ? (uint64_t)(uintptr_t)strncpy(d, s, n) : (uint64_t)(uintptr_t)d;
    } else if (strcmp(nm, "strcat") == 0 || strcmp(nm, "__strcat_chk") == 0) {
        char *d = (char *)(uintptr_t)c->x[0];
        const char *s = (const char *)(uintptr_t)c->x[1];
        c->x[0] = (d && s) ? (uint64_t)(uintptr_t)strcat(d, s) : (uint64_t)(uintptr_t)d;
    } else if (strcmp(nm, "strchr") == 0) {
        const char *s = (const char *)(uintptr_t)c->x[0];
        c->x[0] = s ? (uint64_t)(uintptr_t)strchr(s, (int)c->x[1]) : 0;
    } else if (strcmp(nm, "strrchr") == 0) {
        const char *s = (const char *)(uintptr_t)c->x[0];
        c->x[0] = s ? (uint64_t)(uintptr_t)strrchr(s, (int)c->x[1]) : 0;
    } else if (strcmp(nm, "strstr") == 0) {
        const char *h = (const char *)(uintptr_t)c->x[0], *nd = (const char *)(uintptr_t)c->x[1];
        c->x[0] = (h && nd) ? (uint64_t)(uintptr_t)strstr(h, nd) : 0;
    } else if (strcmp(nm, "strdup") == 0) {
        const char *s = (const char *)(uintptr_t)c->x[0];
        if (!s) c->x[0] = 0;
        else {
            size_t n = strlen(s) + 1;
            char *p = (char *)malloc(n);
            if (p) memcpy(p, s, n);
            c->x[0] = (uint64_t)(uintptr_t)p;
        }
    } else if (strcmp(nm, "memcpy") == 0 || strcmp(nm, "__memcpy_chk") == 0) {
        void *d = (void *)(uintptr_t)c->x[0];
        const void *s = (const void *)(uintptr_t)c->x[1];
        size_t n = (size_t)c->x[2];
        if (n > 0 && d && s) memcpy(d, s, n);
        c->x[0] = (uint64_t)(uintptr_t)d;
    } else if (strcmp(nm, "memmove") == 0 || strcmp(nm, "__memmove_chk") == 0) {
        void *d = (void *)(uintptr_t)c->x[0];
        const void *s = (const void *)(uintptr_t)c->x[1];
        size_t n = (size_t)c->x[2];
        if (n > 0 && d && s) memmove(d, s, n);
        c->x[0] = (uint64_t)(uintptr_t)d;
    } else if (strcmp(nm, "memset") == 0 || strcmp(nm, "__memset_chk") == 0) {
        void *d = (void *)(uintptr_t)c->x[0];
        size_t n = (size_t)c->x[2];
        if (n > 0 && d) memset(d, (int)c->x[1], n);
        c->x[0] = (uint64_t)(uintptr_t)d;
    } else if (strcmp(nm, "memcmp") == 0) {
        const void *a = (const void *)(uintptr_t)c->x[0];
        const void *b = (const void *)(uintptr_t)c->x[1];
        size_t n = (size_t)c->x[2];
        c->x[0] = (n > 0 && a && b) ? (uint64_t)(int64_t)memcmp(a, b, n) : 0;
    } else if (strcmp(nm, "memchr") == 0) {
        const void *s = (const void *)(uintptr_t)c->x[0];
        size_t n = (size_t)c->x[2];
        c->x[0] = (n > 0 && s) ? (uint64_t)(uintptr_t)memchr(s, (int)c->x[1], n) : 0;
    /* Heap & C++ new/delete (aligned-alloc aware for Windows UCRT compatibility) */
    } else if (strcmp(nm, "malloc") == 0 || strcmp(nm, "_Znwm") == 0 || strcmp(nm, "_Znam") == 0) {
        size_t sz = (size_t)c->x[0];
        c->x[0] = (uint64_t)(uintptr_t)malloc(sz ? sz : 1u);
    } else if (strcmp(nm, "calloc") == 0) {
        c->x[0] = (uint64_t)(uintptr_t)calloc((size_t)c->x[0], (size_t)c->x[1]);
    } else if (strcmp(nm, "realloc") == 0) {
        void *oldp = (void *)(uintptr_t)c->x[0];
        size_t newsz = (size_t)c->x[1];
        size_t oldsz = 0, oldalign = 0;
        if (!oldp) {
            c->x[0] = (uint64_t)(uintptr_t)malloc(newsz ? newsz : 1u);
        } else if (aligned_track_take(oldp, &oldsz, &oldalign)) {
            if (newsz == 0) {
                afw_os_aligned_free(oldp);
                c->x[0] = 0;
            } else {
                void *np = malloc(newsz);
                if (np) {
                    size_t cpy = (oldsz < newsz) ? oldsz : newsz;
                    if (cpy) memcpy(np, oldp, cpy);
                    afw_os_aligned_free(oldp);
                } else {
                    (void)aligned_track_add(oldp, oldsz, oldalign);
                }
                c->x[0] = (uint64_t)(uintptr_t)np;
            }
        } else {
            c->x[0] = (uint64_t)(uintptr_t)realloc(oldp, newsz);
        }
    } else if (strcmp(nm, "free") == 0 || strcmp(nm, "_ZdlPv") == 0 || strcmp(nm, "_ZdaPv") == 0 ||
               strcmp(nm, "_ZdlPvm") == 0 || strcmp(nm, "_ZdaPvm") == 0 ||
               strcmp(nm, "sdallocx") == 0 || strcmp(nm, "dallocx") == 0) {
        /* Bionic/jemalloc sized deallocation: allocation ownership is
         * determined by our host allocator, not by the guest size hint.
         * Arena/tcache flags do not select a different host heap. */
        void *p = (void *)(uintptr_t)c->x[0];
        if (p) {
            if (aligned_track_take(p, NULL, NULL))
                afw_os_aligned_free(p);
            else
                free(p);
        }
    } else if (strcmp(nm, "posix_memalign") == 0) {
        void **outp = (void **)(uintptr_t)c->x[0];
        size_t align = (size_t)c->x[1], sz = (size_t)c->x[2];
        if (!outp || align < sizeof(void *) || (align & (align - 1u)) != 0) {
            c->x[0] = 22; /* EINVAL */
        } else {
            size_t alloc_sz = sz ? sz : 1u;
            void *p = afw_os_aligned_alloc_zero(align, alloc_sz);
            if (p && aligned_track_add(p, alloc_sz, align)) {
                *outp = p;
                c->x[0] = 0;
            } else {
                if (p) afw_os_aligned_free(p);
                c->x[0] = 12; /* ENOMEM */
            }
        }
    /* Double-precision libm */
    } else if (strcmp(nm, "sin") == 0)   set_v_d(c, 0, sin(c->v[0].d[0]));
    else if (strcmp(nm, "cos") == 0)     set_v_d(c, 0, cos(c->v[0].d[0]));
    else if (strcmp(nm, "tan") == 0)     set_v_d(c, 0, tan(c->v[0].d[0]));
    else if (strcmp(nm, "asin") == 0)    set_v_d(c, 0, asin(c->v[0].d[0]));
    else if (strcmp(nm, "acos") == 0)    set_v_d(c, 0, acos(c->v[0].d[0]));
    else if (strcmp(nm, "atan") == 0)    set_v_d(c, 0, atan(c->v[0].d[0]));
    else if (strcmp(nm, "atan2") == 0)   set_v_d(c, 0, atan2(c->v[0].d[0], c->v[1].d[0]));
    else if (strcmp(nm, "sqrt") == 0)    set_v_d(c, 0, sqrt(c->v[0].d[0]));
    else if (strcmp(nm, "pow") == 0)     set_v_d(c, 0, pow(c->v[0].d[0], c->v[1].d[0]));
    else if (strcmp(nm, "exp") == 0)     set_v_d(c, 0, exp(c->v[0].d[0]));
    else if (strcmp(nm, "log") == 0)     set_v_d(c, 0, log(c->v[0].d[0]));
    else if (strcmp(nm, "log2") == 0)    set_v_d(c, 0, log2(c->v[0].d[0]));
    else if (strcmp(nm, "ldexp") == 0)   set_v_d(c, 0, ldexp(c->v[0].d[0], (int32_t)c->x[0]));
    else if (strcmp(nm, "log10") == 0)   set_v_d(c, 0, log10(c->v[0].d[0]));
    else if (strcmp(nm, "floor") == 0)   set_v_d(c, 0, floor(c->v[0].d[0]));
    else if (strcmp(nm, "ceil") == 0)    set_v_d(c, 0, ceil(c->v[0].d[0]));
    else if (strcmp(nm, "round") == 0)   set_v_d(c, 0, round(c->v[0].d[0]));
    else if (strcmp(nm, "fmod") == 0)    set_v_d(c, 0, fmod(c->v[0].d[0], c->v[1].d[0]));
    else if (strcmp(nm, "fabs") == 0)    set_v_d(c, 0, fabs(c->v[0].d[0]));
    /* Single-precision libm */
    else if (strcmp(nm, "sinf") == 0)    set_v_s(c, 0, sinf(c->v[0].s[0]));
    else if (strcmp(nm, "cosf") == 0)    set_v_s(c, 0, cosf(c->v[0].s[0]));
    else if (strcmp(nm, "tanf") == 0)    set_v_s(c, 0, tanf(c->v[0].s[0]));
    else if (strcmp(nm, "acosf") == 0)   set_v_s(c, 0, acosf(c->v[0].s[0]));
    else if (strcmp(nm, "ldexpf") == 0)  set_v_s(c, 0, ldexpf(c->v[0].s[0], (int32_t)c->x[0]));
    else if (strcmp(nm, "hypotf") == 0)  set_v_s(c, 0, hypotf(c->v[0].s[0], c->v[1].s[0]));
    else if (strcmp(nm, "atan2f") == 0)  set_v_s(c, 0, atan2f(c->v[0].s[0], c->v[1].s[0]));
    else if (strcmp(nm, "sqrtf") == 0)   set_v_s(c, 0, sqrtf(c->v[0].s[0]));
    else if (strcmp(nm, "powf") == 0)    set_v_s(c, 0, powf(c->v[0].s[0], c->v[1].s[0]));
    else if (strcmp(nm, "expf") == 0)    set_v_s(c, 0, expf(c->v[0].s[0]));
    else if (strcmp(nm, "logf") == 0)    set_v_s(c, 0, logf(c->v[0].s[0]));
    else if (strcmp(nm, "floorf") == 0)  set_v_s(c, 0, floorf(c->v[0].s[0]));
    else if (strcmp(nm, "ceilf") == 0)   set_v_s(c, 0, ceilf(c->v[0].s[0]));
    else if (strcmp(nm, "roundf") == 0)  set_v_s(c, 0, roundf(c->v[0].s[0]));
    else if (strcmp(nm, "fmodf") == 0)   set_v_s(c, 0, fmodf(c->v[0].s[0], c->v[1].s[0]));
    else if (strcmp(nm, "fabsf") == 0)   set_v_s(c, 0, fabsf(c->v[0].s[0]));
    /* AAPCS64 allocates integer and FP argument registers independently:
     * angle in V0, output pointers in X0 and X1. Windows has no sincos API. */
    else if (strcmp(nm, "sincos") == 0 || strcmp(nm, "sincosf") == 0) {
        size_t width = nm[6] == 'f' ? sizeof(float) : sizeof(double);
        if (c->x[0] < 4096 || c->x[1] < 4096 ||
            c->x[0] > UINT64_MAX - width || c->x[1] > UINT64_MAX - width)
            return -1;
        if (width == sizeof(float)) {
            float angle = c->v[0].s[0], sv = sinf(angle), cv = cosf(angle);
            memcpy((void *)(uintptr_t)c->x[0], &sv, sizeof sv);
            memcpy((void *)(uintptr_t)c->x[1], &cv, sizeof cv);
        } else {
            double angle = c->v[0].d[0], sv = sin(angle), cv = cos(angle);
            memcpy((void *)(uintptr_t)c->x[0], &sv, sizeof sv);
            memcpy((void *)(uintptr_t)c->x[1], &cv, sizeof cv);
        }
    }
    /* Android logging, C++ runtime & time/mutex shims */
    else if (strcmp(nm, "__android_log_write") == 0 || strcmp(nm, "__android_log_print") == 0) {
        const char *tag = (const char *)(uintptr_t)c->x[1];
        const char *msg = (const char *)(uintptr_t)c->x[2];
        fprintf(stderr, "[arm64-log/%s] %s\n", tag ? tag : "", msg ? msg : "");
        c->x[0] = 1;
    } else if (strcmp(nm, "clock_gettime") == 0) {
        int64_t *ts = (int64_t *)(uintptr_t)c->x[1];
        if (ts) {
            struct timespec now;
            if (timespec_get(&now, TIME_UTC) == TIME_UTC) {
                ts[0] = (int64_t)now.tv_sec;
                ts[1] = (int64_t)now.tv_nsec;
            } else {
                ts[0] = (int64_t)time(NULL);
                ts[1] = 0;
            }
        }
        c->x[0] = 0;
    } else if (strcmp(nm, "__cxa_atexit") == 0 ||
               strcmp(nm, "__cxa_finalize") == 0) {
        c->x[0] = 0;
    } else if (strcmp(nm, "__stack_chk_fail") == 0 || strcmp(nm, "abort") == 0) {
        fprintf(stderr, "[arm64] guest called %s\n", nm);
        return -1;
    } else {
        /* A missing implementation must be visible in diagnostics.
         * Strict mode is opt-in while legacy compatibility is audited. */
        const char *strict = getenv("AFW_ARM64_STRICT_IMPORTS");
        fprintf(stderr, "[arm64] unsupported host import: %s\n", nm);
        if (strict && strcmp(strict, "1") == 0) return -1;
        c->x[0] = 0;
    }
    return 0;

fortify_failure:
    fprintf(stderr, "[arm64] FORTIFY bounds violation: %s\n", nm);
    return -1;
}

static int32_t arm64_exec_impl(uint64_t fn_addr,
                            const uint64_t xargs[8], const double dargs[8],
                            afw_arm64_jni_cb jni_cb, void *jni_ud,
                            uint64_t *x0_out, double *d0_out,
                            const afw_arm64_call_args *raw_args,
                            afw_arm64_jni_raw_cb raw_cb,
                            afw_arm64_call_result *raw_result) {
    arm64_cpu cpu;
    uint8_t *stack = NULL;
    uint64_t jni_vtable[256];
    uint64_t jni_env_ptr;
    uint8_t  fake_tls[256];
    uint64_t canary = 0x5A3C9E17B24D8F00ULL;
    uint64_t steps = 0, jit_steps = 0, interp_steps = 0;
    /* Local exclusive reservation: exact address, width and observed value.
     * CAS detects intervening value changes, but not same-value writes/ABA. */
    uint64_t exclusive_addr = 0, exclusive_value = 0;
    size_t exclusive_bytes = 0;
    int32_t  ret_code = -11;

    const char *interp_env = getenv("AFW_ARM64_INTERPRETER_ONLY");
    const int interpreter_only = interp_env && strcmp(interp_env, "1") == 0;
    size_t spill = raw_args ? raw_args->stack_bytes : 0;
    if (!fn_addr || spill > 65536u || (spill & 7u) ||
        (spill && !raw_args->stack)) return -1;
    stack = (uint8_t *)calloc(1, ARM64_STACK_SIZE);
    if (!stack) return -2;

    afw_libs_rdlock();
    if (g_unload_hook_active && !g_unload_hook_thread) {
        afw_libs_rdunlock();
        free(stack);
        return -2;
    }
    afw_os_atomic_add_i32(&g_exec_active, 1);
    afw_libs_rdunlock();

    memset(&cpu, 0, sizeof cpu);
    memset(fake_tls, 0, sizeof fake_tls);
    memcpy(fake_tls + 0x28, &canary, 8);
    cpu.tpidr = (uint64_t)(uintptr_t)fake_tls;
    cpu.sp = ((uint64_t)(uintptr_t)(stack + ARM64_STACK_SIZE - 64 - spill)) & ~15ULL;
    if (spill) memcpy((void *)(uintptr_t)cpu.sp, raw_args->stack, spill);
    cpu.x[30] = ARM64_RET_SENTINEL;
    cpu.pc = fn_addr;

    if (xargs) for (int i = 0; i < 8; i++) cpu.x[i] = xargs[i];
    if (dargs) for (int i = 0; i < 8; i++) cpu.v[i].d[0] = dargs[i];
    if (raw_args) {
        memcpy(cpu.x, raw_args->x, sizeof raw_args->x);
        memcpy(cpu.v, raw_args->v, sizeof raw_args->v);
    }

    if (jni_cb || raw_cb) {
        for (int i = 0; i < 256; i++)
            jni_vtable[i] = ARM64_JNI_BASE + (uint64_t)i * 4ULL;
        jni_env_ptr = (uint64_t)(uintptr_t)jni_vtable;
        cpu.x[0] = raw_cb && raw_args && raw_args->x[0] == AFW_ARM64_RAW_VM_ENTRY
            ? (uint64_t)(uintptr_t)&g_arm64_vm_interface
            : (uint64_t)(uintptr_t)&jni_env_ptr;
    }

    while (steps < ARM64_MAX_STEPS) {
        uint32_t insn;
        uint64_t next_pc;

        if (cpu.pc == ARM64_RET_SENTINEL) {
            if (x0_out) *x0_out = cpu.x[0];
            if (d0_out) *d0_out = cpu.v[0].d[0];
            if (raw_result) {
                memcpy(raw_result->x, cpu.x, sizeof raw_result->x);
                memcpy(raw_result->v, cpu.v, sizeof raw_result->v);
            }
            ret_code = 0;
            goto done;
        }
        if (cpu.pc >= ARM64_IMPORT_BASE && cpu.pc < ARM64_IMPORT_END) {
            if ((cpu.pc & 3u) != 0 ||
                handle_import_call(&cpu, (cpu.pc - ARM64_IMPORT_BASE) / 4ULL,
                                   raw_cb, jni_ud, (uint64_t)(uintptr_t)&jni_env_ptr, fn_addr) != 0) {
                ret_code = -12; /* guest import failed; not a normal RET */
                goto done;
            }
            cpu.pc = cpu.x[30];
            steps++;
            continue;
        }
        if (cpu.pc >= ARM64_VM_BASE && cpu.pc < ARM64_VM_END) {
            uint64_t slot = (cpu.pc - ARM64_VM_BASE) / 4ULL;
            if (!raw_cb || (cpu.pc & 3u) || slot < 3 ||
                cpu.x[0] != (uint64_t)(uintptr_t)&g_arm64_vm_interface) {
                ret_code = -12;
                goto done;
            }
            /* Only GetEnv is implemented. The callback originates in an
             * attached Java thread; never detach or destroy that thread/VM.
             * Output pointers have the same trusted-guest contract as JNI. */
            if (slot == 6 && cpu.x[1]) {
                uint32_t version = (uint32_t)cpu.x[2];
                uint64_t env_out = 0;
                int32_t status = -3; /* JNI_EVERSION */
                if (version == 0x00010001u || version == 0x00010002u ||
                    version == 0x00010004u || version == 0x00010006u) {
                    env_out = (uint64_t)(uintptr_t)&jni_env_ptr;
                    status = 0;
                }
                memcpy((void *)(uintptr_t)cpu.x[1], &env_out, sizeof env_out);
                cpu.x[0] = (uint32_t)status;
            } else {
                cpu.x[0] = (uint32_t)-1; /* JNI_ERR, unsupported/null output */
            }
            cpu.pc = cpu.x[30];
            steps++;
            continue;
        }
        if (cpu.pc >= ARM64_JNI_BASE && cpu.pc < ARM64_JNI_END) {
            uint64_t slot = (cpu.pc - ARM64_JNI_BASE) / 4ULL;
            if ((!jni_cb && !raw_cb) || (cpu.pc & 3u) != 0 || slot >= 256) {
                ret_code = -12; /* invalid JNI dispatch */
                goto done;
            }
            if (raw_cb) {
                afw_arm64_call_args frame;
                afw_arm64_call_result result = {0};
                uint64_t lo = (uint64_t)(uintptr_t)stack;
                uint64_t hi = lo + ARM64_STACK_SIZE;
                if (cpu.sp < lo || cpu.sp > hi || (cpu.sp & 15u)) {
                    ret_code = -12;
                    goto done;
                }
                memcpy(frame.x, cpu.x, sizeof frame.x);
                memcpy(frame.v, cpu.v, sizeof frame.v);
                frame.stack = (const void *)(uintptr_t)cpu.sp;
                frame.stack_bytes = (size_t)(hi - cpu.sp);
                if (slot == ARM64_JNI_GET_VM &&
                    (cpu.x[0] != (uint64_t)(uintptr_t)&jni_env_ptr || !cpu.x[1])) {
                    ret_code = -12;
                    goto done;
                }
                if (raw_cb((int32_t)slot, &frame, &result, jni_ud) != 0) {
                    fprintf(stderr, "[arm64] JNI callback failed: slot=%llu\n", (unsigned long long)slot);
                    ret_code = -12;
                    goto done;
                }
                if (slot == ARM64_JNI_GET_VM && result.x[0] == 0) {
                    uint64_t vm_out = (uint64_t)(uintptr_t)&g_arm64_vm_interface;
                    memcpy((void *)(uintptr_t)cpu.x[1], &vm_out, sizeof vm_out);
                }
                memcpy(cpu.x, result.x, sizeof result.x);
                memcpy(cpu.v, result.v, sizeof result.v);
            } else {
                double da[8];
                for (int k = 0; k < 8; k++) da[k] = cpu.v[k].d[0];
                cpu.x[0] = jni_cb((int32_t)slot, cpu.x, da, jni_ud);
            }
            cpu.pc = cpu.x[30];
            steps++;
            continue;
        }

        /* Fast path: execute native x86_64 JIT-translated basic block / tight loop */
        {
            uint32_t ran = interpreter_only ? 0 : afw_arm64_jit_exec_block(&cpu);
            if (ran > 0) {
                steps += ran;
                jit_steps += ran;
                continue;
            }
        }

        /* Fallback: single-step full ARMv8-A / NEON / LSE-Atomics interpreter */
        steps++;
        interp_steps++;

        memcpy(&insn, (const void *)(uintptr_t)cpu.pc, 4);
        next_pc = cpu.pc + 4;

        /* 1. Unconditional branch B / BL */
        if ((insn & 0x7C000000u) == 0x14000000u) {
            int64_t off = sext(insn & 0x03FFFFFFu, 26) * 4;
            if (insn & 0x80000000u) cpu.x[30] = next_pc;
            next_pc = (uint64_t)((int64_t)cpu.pc + off);
        }
        /* 2. B.cond */
        else if ((insn & 0xFF000010u) == 0x54000000u) {
            if (cond_holds(&cpu, (int)(insn & 0xFu)))
                next_pc = (uint64_t)((int64_t)cpu.pc + sext((insn >> 5) & 0x7FFFFu, 19) * 4);
        }
        /* 3. CBZ / CBNZ */
        else if ((insn & 0x7E000000u) == 0x34000000u) {
            int sf = (int)(insn >> 31);
            int nz = (int)((insn >> 24) & 1u);
            uint64_t v = get_reg_zr(&cpu, (int)(insn & 31u), sf);
            if ((v == 0) != (nz != 0))
                next_pc = (uint64_t)((int64_t)cpu.pc + sext((insn >> 5) & 0x7FFFFu, 19) * 4);
        }
        /* 4. TBZ / TBNZ */
        else if ((insn & 0x7E000000u) == 0x36000000u) {
            int bit = (int)(((insn >> 31) << 5) | ((insn >> 19) & 31u));
            int nz = (int)((insn >> 24) & 1u);
            uint64_t v = get_reg_zr(&cpu, (int)(insn & 31u), 1);
            if ((((v >> bit) & 1ULL) != 0) == (nz != 0))
                next_pc = (uint64_t)((int64_t)cpu.pc + sext((insn >> 5) & 0x3FFFu, 14) * 4);
        }
        /* 5. BR / BLR / RET */
        else if ((insn & 0xFF9FFC1Fu) == 0xD61F0000u && ((insn >> 21) & 3u) <= 2u) {
            int op = (int)((insn >> 21) & 3u);
            int rn = (int)((insn >> 5) & 31u);
            uint64_t tgt = get_reg_zr(&cpu, rn, 1);
            if (op == 1) cpu.x[30] = next_pc; /* BLR */
            next_pc = tgt;
        }
        /* 6. ADR / ADRP */
        else if ((insn & 0x1F000000u) == 0x10000000u) {
            int is_adrp = (int)(insn >> 31);
            int rd = (int)(insn & 31u);
            int64_t imm = sext((((insn >> 5) & 0x7FFFFu) << 2) | ((insn >> 29) & 3u), 21);
            uint64_t base = is_adrp ? (cpu.pc & ~0xFFFULL) : cpu.pc;
            uint64_t delta = is_adrp ? ((uint64_t)imm << 12) : (uint64_t)imm;
            set_reg_zr(&cpu, rd, base + delta, 1);
        }
        /* 7. ADD / ADDS / SUB / SUBS (immediate) */
        else if ((insn & 0x1F800000u) == 0x11000000u) {
            int sf = (int)(insn >> 31), sub = (int)((insn >> 30) & 1u), setf = (int)((insn >> 29) & 1u);
            int sh = (int)((insn >> 22) & 1u);
            uint64_t imm = ((insn >> 10) & 0xFFFu) << (sh ? 12 : 0);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint64_t a = get_reg_sp(&cpu, rn, sf);
            uint64_t r = add_with_flags(&cpu, a, imm, sub, sf, setf);
            if (setf) set_reg_zr(&cpu, rd, r, sf); else set_reg_sp(&cpu, rd, r, sf);
        }
        /* 8. Logical immediate (AND / ORR / EOR / ANDS) */
        else if ((insn & 0x1F800000u) == 0x12000000u) {
            int sf = (int)(insn >> 31), opc = (int)((insn >> 29) & 3u);
            int N = (int)((insn >> 22) & 1u), immr = (int)((insn >> 16) & 0x3Fu), imms = (int)((insn >> 10) & 0x3Fu);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint64_t a = get_reg_zr(&cpu, rn, sf), imm = decode_bitmask(N, imms, immr, sf), r = 0;
            if (opc == 0 || opc == 3) r = a & imm;
            else if (opc == 1) r = a | imm;
            else r = a ^ imm;
            if (opc == 3) {
                cpu.N = (int)((r >> (sf ? 63 : 31)) & 1ULL);
                cpu.Z = (r == 0); cpu.C = 0; cpu.V = 0;
                set_reg_zr(&cpu, rd, r, sf);
            } else {
                set_reg_sp(&cpu, rd, r, sf);
            }
        }
        /* 9. MOVN / MOVZ / MOVK */
        else if ((insn & 0x1F800000u) == 0x12800000u) {
            int sf = (int)(insn >> 31), opc = (int)((insn >> 29) & 3u);
            int hw = (int)((insn >> 21) & 3u), rd = (int)(insn & 31u);
            uint64_t imm16 = (insn >> 5) & 0xFFFFu;
            uint64_t shifted = imm16 << (hw * 16);
            uint64_t r = 0;
            if (opc == 0) r = ~shifted;
            else if (opc == 2) r = shifted;
            else if (opc == 3) r = (get_reg_zr(&cpu, rd, sf) & ~(0xFFFFULL << (hw * 16))) | shifted;
            set_reg_zr(&cpu, rd, r, sf);
        }
        /* 10. Bitfield: SBFM / BFM / UBFM */
        else if ((insn & 0x1F800000u) == 0x13000000u) {
            int sf = (int)(insn >> 31), opc = (int)((insn >> 29) & 3u);
            int immr = (int)((insn >> 16) & 0x3Fu), imms = (int)((insn >> 10) & 0x3Fu);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            int width = sf ? 64 : 32;
            uint64_t src = get_reg_zr(&cpu, rn, sf);
            uint64_t dst = (opc == 1) ? get_reg_zr(&cpu, rd, sf) : 0ULL;
            uint64_t res = dst;
            if (imms >= immr) {
                int bits = imms - immr + 1;
                uint64_t mask = (bits == 64) ? ~0ULL : ((1ULL << bits) - 1ULL);
                uint64_t field = (src >> immr) & mask;
                if (opc == 0) res = (uint64_t)sext(field, bits);
                else if (opc == 2) res = field;
                else res = (dst & ~mask) | field;
            } else {
                int lshift = width - immr;
                int bits = imms + 1;
                uint64_t mask = (bits == 64) ? ~0ULL : ((1ULL << bits) - 1ULL);
                uint64_t field = (src & mask) << lshift;
                if (opc == 0) res = (uint64_t)sext(src & mask, bits) << lshift;
                else if (opc == 2) res = field;
                else res = (dst & ~(mask << lshift)) | field;
            }
            set_reg_zr(&cpu, rd, res, sf);
        }
        /* 11. EXTR */
        else if ((insn & 0x1F800000u) == 0x13800000u) {
            int sf = (int)(insn >> 31), rm = (int)((insn >> 16) & 31u);
            int imms = (int)((insn >> 10) & 0x3Fu), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint64_t hi = get_reg_zr(&cpu, rn, sf), lo = get_reg_zr(&cpu, rm, sf);
            int w = sf ? 64 : 32;
            uint64_t r = (imms == 0) ? lo : ((lo >> imms) | (hi << (w - imms)));
            set_reg_zr(&cpu, rd, r, sf);
        }
        /* Advanced SIMD multiple-structure LD1/ST1 through LD4/ST4.
         * LD1/ST1 register lists are contiguous; LD2-4/ST2-4 interleave lanes. */
        else if ((insn & 0xBF200000u) == 0x0C000000u) {
            int Q = (int)((insn >> 30) & 1u), post = (int)((insn >> 23) & 1u);
            int load = (int)((insn >> 22) & 1u), rm = (int)((insn >> 16) & 31u);
            int opc = (int)((insn >> 12) & 15u), esz = 1 << ((insn >> 10) & 3u);
            int rn = (int)((insn >> 5) & 31u), rt = (int)(insn & 31u);
            int count, interleave = 0, nbytes = Q ? 16 : 8;
            switch (opc) {
                case 0: count = 4; interleave = 1; break;
                case 2: count = 4; break;
                case 4: count = 3; interleave = 1; break;
                case 6: count = 3; break;
                case 7: count = 1; break;
                case 8: count = 2; interleave = 1; break;
                case 10: count = 2; break;
                default: goto unsupported_insn;
            }
            if ((!post && rm != 0) || (interleave && !Q && esz == 8))
                goto unsupported_insn;
            uint64_t base = get_reg_sp(&cpu, rn, 1);
            uint64_t increment = post && rm != 31 ? get_reg_zr(&cpu, rm, 1) : (uint64_t)(count * nbytes);
            if (load)
                for (int r = 0; r < count; r++) memset(&cpu.v[(rt + r) & 31], 0, 16);
            for (int r = 0; r < count; r++) {
                for (int l = 0; l < nbytes / esz; l++) {
                    size_t off = (size_t)(interleave ? (l * count + r) * esz : r * nbytes + l * esz);
                    uint8_t *lane = cpu.v[(rt + r) & 31].b + l * esz;
                    void *mem = (void *)(uintptr_t)(base + off);
                    if (load) memcpy(lane, mem, (size_t)esz);
                    else memcpy(mem, lane, (size_t)esz);
                }
            }
            if (post) set_reg_sp(&cpu, rn, base + increment, 1);
        }
        /* 12. LDP / STP (integer & FP/SIMD) */
        else if ((insn & 0x3A000000u) == 0x28000000u) {
            int opc = (int)((insn >> 30) & 3u), is_fp = (int)((insn >> 26) & 1u);
            int mode = (int)((insn >> 23) & 3u), load = (int)((insn >> 22) & 1u);
            int64_t imm7 = sext((insn >> 15) & 0x7Fu, 7);
            int rt2 = (int)((insn >> 10) & 31u), rn = (int)((insn >> 5) & 31u), rt = (int)(insn & 31u);
            int scale = is_fp ? (2 + opc) : (2 + (opc >> 1));
            int64_t off = (int64_t)((uint64_t)imm7 << scale);
            uint64_t base = get_reg_sp(&cpu, rn, 1);
            uint64_t addr = (mode == 1) ? base : (uint64_t)((int64_t)base + off);
            size_t sz = (size_t)1u << scale;
            if (is_fp) {
                if (load) {
                    memset(&cpu.v[rt], 0, 16); memset(&cpu.v[rt2], 0, 16);
                    memcpy(&cpu.v[rt], (const void *)(uintptr_t)addr, sz);
                    memcpy(&cpu.v[rt2], (const void *)(uintptr_t)(addr + sz), sz);
                } else {
                    memcpy((void *)(uintptr_t)addr, &cpu.v[rt], sz);
                    memcpy((void *)(uintptr_t)(addr + sz), &cpu.v[rt2], sz);
                }
            } else {
                if (load) {
                    uint64_t v1 = 0, v2 = 0;
                    memcpy(&v1, (const void *)(uintptr_t)addr, sz);
                    memcpy(&v2, (const void *)(uintptr_t)(addr + sz), sz);
                    if (opc == 1) { v1 = (uint64_t)(int64_t)(int32_t)v1; v2 = (uint64_t)(int64_t)(int32_t)v2; }
                    set_reg_zr(&cpu, rt, v1, opc != 0);
                    set_reg_zr(&cpu, rt2, v2, opc != 0);
                } else {
                    uint64_t v1 = get_reg_zr(&cpu, rt, opc == 2), v2 = get_reg_zr(&cpu, rt2, opc == 2);
                    memcpy((void *)(uintptr_t)addr, &v1, sz);
                    memcpy((void *)(uintptr_t)(addr + sz), &v2, sz);
                }
            }
            if (mode == 1 || mode == 3)
                set_reg_sp(&cpu, rn, (uint64_t)((int64_t)base + off), 1);
        }
        /* 13. PC-relative literal LDR (int & FP) & PRFM (literal) */
        else if ((insn & 0x3B000000u) == 0x18000000u) {
            int opc = (int)((insn >> 30) & 3u), is_fp = (int)((insn >> 26) & 1u);
            if (!is_fp && opc == 3) {
                /* PRFM (literal): architectural prefetch hint NOP */
            } else {
                int64_t off = sext((insn >> 5) & 0x7FFFFu, 19) * 4;
                int rt = (int)(insn & 31u);
                uint64_t addr = (uint64_t)((int64_t)cpu.pc + off);
                if (is_fp) {
                    size_t sz = (opc == 0) ? 4 : (opc == 1) ? 8 : 16;
                    memset(&cpu.v[rt], 0, 16);
                    memcpy(&cpu.v[rt], (const void *)(uintptr_t)addr, sz);
                } else {
                    uint64_t v = 0;
                    size_t sz = (opc == 1) ? 8 : 4;
                    memcpy(&v, (const void *)(uintptr_t)addr, sz);
                    if (opc == 2) v = (uint64_t)(int64_t)(int32_t)v;
                    set_reg_zr(&cpu, rt, v, opc != 0);
                }
            }
        }
        /* 14. Load / Store single register (unsigned imm, pre/post/unscaled/LDTR, reg offset) */
        else if ((insn & 0x3B000000u) == 0x39000000u || (insn & 0x3B200000u) == 0x38000000u ||
                 (insn & 0x3B200C00u) == 0x38200800u) {
            int size = (int)((insn >> 30) & 3u), is_fp = (int)((insn >> 26) & 1u);
            int opc = (int)((insn >> 22) & 3u);
            if (!is_fp && size == 3 && opc == 2) {
                /* PRFM (prefetch memory hint): architectural NOP */
                cpu.pc = next_pc;
                continue;
            }
            int rn = (int)((insn >> 5) & 31u), rt = (int)(insn & 31u);
            int scale = (is_fp && (opc & 2)) ? 4 : size;
            size_t bytes = (size_t)1u << scale;
            uint64_t base = get_reg_sp(&cpu, rn, 1), addr = base;
            int wb = 0; int64_t wboff = 0;

            if ((insn & 0x3B000000u) == 0x39000000u) { /* unsigned offset */
                addr = base + (((uint64_t)(insn >> 10) & 0xFFFu) << scale);
            } else if ((insn & 0x3B200C00u) == 0x38200800u) { /* register offset */
                int rm = (int)((insn >> 16) & 31u), opt = (int)((insn >> 13) & 7u), S = (int)((insn >> 12) & 1u);
                uint64_t idx = extend_reg(get_reg_zr(&cpu, rm, 1), opt, S ? scale : 0);
                addr = base + idx;
            } else { /* unscaled (0), post-index (1), unprivileged LDTR/STTR (2), pre-index (3) */
                int idxm = (int)((insn >> 10) & 3u);
                int64_t imm9 = sext((insn >> 12) & 0x1FFu, 9);
                if (idxm == 0 || idxm == 2) addr = (uint64_t)((int64_t)base + imm9);
                else if (idxm == 1) { addr = base; wb = 1; wboff = imm9; }
                else if (idxm == 3) { addr = (uint64_t)((int64_t)base + imm9); wb = 1; wboff = imm9; }
            }

            if (addr < 4096u) {
                fprintf(stderr, "[arm64] low-address memory fault: insn=0x%08x address=0x%llx\n",
                        insn, (unsigned long long)addr);
                ret_code = -12;
                goto done;
            }
            if (is_fp) {
                int load = (opc & 1);
                if (load) {
                    memset(&cpu.v[rt], 0, 16);
                    memcpy(&cpu.v[rt], (const void *)(uintptr_t)addr, bytes);
                } else {
                    memcpy((void *)(uintptr_t)addr, &cpu.v[rt], bytes);
                }
            } else {
                if (opc == 0) { /* STR */
                    uint64_t v = get_reg_zr(&cpu, rt, size == 3);
                    memcpy((void *)(uintptr_t)addr, &v, bytes);
                } else { /* LDR / LDRS* */
                    uint64_t v = 0;
                    memcpy(&v, (const void *)(uintptr_t)addr, bytes);
                    if (opc == 2 || opc == 3) v = (uint64_t)sext(v, (int)(bytes * 8));
                    int sf = (size == 3) || (opc == 2);
                    set_reg_zr(&cpu, rt, v, sf);
                }
            }
            if (wb) set_reg_sp(&cpu, rn, (uint64_t)((int64_t)base + wboff), 1);
        }
        /* 15. ADD/SUB shifted register */
        else if ((insn & 0x1F200000u) == 0x0B000000u) {
            int sf = (int)(insn >> 31), sub = (int)((insn >> 30) & 1u), setf = (int)((insn >> 29) & 1u);
            int stype = (int)((insn >> 22) & 3u), rm = (int)((insn >> 16) & 31u);
            int imm6 = (int)((insn >> 10) & 0x3Fu), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint64_t a = get_reg_zr(&cpu, rn, sf);
            uint64_t b = shift_reg(get_reg_zr(&cpu, rm, sf), stype, imm6, sf);
            set_reg_zr(&cpu, rd, add_with_flags(&cpu, a, b, sub, sf, setf), sf);
        }
        /* 16. ADD/SUB extended register */
        else if ((insn & 0x1F200000u) == 0x0B200000u) {
            int sf = (int)(insn >> 31), sub = (int)((insn >> 30) & 1u), setf = (int)((insn >> 29) & 1u);
            int rm = (int)((insn >> 16) & 31u), opt = (int)((insn >> 13) & 7u), imm3 = (int)((insn >> 10) & 7u);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint64_t a = get_reg_sp(&cpu, rn, sf);
            uint64_t b = extend_reg(get_reg_zr(&cpu, rm, 1), opt, imm3);
            uint64_t r = add_with_flags(&cpu, a, b, sub, sf, setf);
            if (setf) set_reg_zr(&cpu, rd, r, sf); else set_reg_sp(&cpu, rd, r, sf);
        }
        /* 17. Logical shifted register (AND/BIC/ORR/ORN/EOR/EON/ANDS/BICS) */
        else if ((insn & 0x1F000000u) == 0x0A000000u) {
            int sf = (int)(insn >> 31), opc = (int)((insn >> 29) & 3u), stype = (int)((insn >> 22) & 3u);
            int N = (int)((insn >> 21) & 1u), rm = (int)((insn >> 16) & 31u);
            int imm6 = (int)((insn >> 10) & 0x3Fu), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint64_t a = get_reg_zr(&cpu, rn, sf);
            uint64_t b = shift_reg(get_reg_zr(&cpu, rm, sf), stype, imm6, sf);
            if (N) b = sf ? ~b : (~b & 0xFFFFFFFFULL);
            uint64_t r = (opc == 0 || opc == 3) ? (a & b) : (opc == 1) ? (a | b) : (a ^ b);
            if (opc == 3) {
                cpu.N = (int)((r >> (sf ? 63 : 31)) & 1ULL);
                cpu.Z = (r == 0); cpu.C = 0; cpu.V = 0;
            }
            set_reg_zr(&cpu, rd, r, sf);
        }
        /* 18. Conditional select (CSEL / CSINC / CSINV / CSNEG) */
        else if ((insn & 0x3FE00800u) == 0x1A800000u) {
            int sf = (int)(insn >> 31), op = (int)((insn >> 30) & 1u), op2 = (int)((insn >> 10) & 1u);
            int rm = (int)((insn >> 16) & 31u), cond = (int)((insn >> 12) & 0xFu);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint64_t r;
            if (cond_holds(&cpu, cond)) {
                r = get_reg_zr(&cpu, rn, sf);
            } else {
                r = get_reg_zr(&cpu, rm, sf);
                if (op) r = ~r;
                if (op2) r = r + 1ULL;
            }
            set_reg_zr(&cpu, rd, r, sf);
        }
        /* 19. Data processing 2-source (UDIV/SDIV/LSLV/LSRV/ASRV/RORV) */
        else if ((insn & 0x5FE00000u) == 0x1AC00000u) {
            int sf = (int)(insn >> 31), rm = (int)((insn >> 16) & 31u);
            int opc = (int)((insn >> 10) & 0x3Fu), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint64_t a = get_reg_zr(&cpu, rn, sf), b = get_reg_zr(&cpu, rm, sf), r = 0;
            if (opc == 2) r = b ? (sf ? (a / b) : ((uint32_t)a / (uint32_t)b)) : 0;
            else if (opc == 3) {
                if (!b) r = 0;
                else if (sf) r = ((int64_t)a == INT64_MIN && (int64_t)b == -1) ? (uint64_t)INT64_MIN : (uint64_t)((int64_t)a / (int64_t)b);
                else r = ((int32_t)a == INT32_MIN && (int32_t)b == -1) ? (uint32_t)INT32_MIN : (uint32_t)((int32_t)a / (int32_t)b);
            }
            else if (opc >= 8 && opc <= 11) r = shift_reg(a, opc - 8, (int)b, sf);
            else goto unsupported_insn;
            set_reg_zr(&cpu, rd, r, sf);
        }
        /* 20. Data processing 3-source (MADD/MSUB/SMADDL/UMADDL/SMULH/UMULH) */
        else if ((insn & 0x1F000000u) == 0x1B000000u) {
            int sf = (int)(insn >> 31), op31 = (int)((insn >> 21) & 7u);
            int rm = (int)((insn >> 16) & 31u), o0 = (int)((insn >> 15) & 1u);
            int ra = (int)((insn >> 10) & 31u), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint64_t r = 0;
            if (op31 == 0) {
                uint64_t prod = get_reg_zr(&cpu, rn, sf) * get_reg_zr(&cpu, rm, sf);
                uint64_t acc  = get_reg_zr(&cpu, ra, sf);
                r = o0 ? (acc - prod) : (acc + prod);
            } else if (op31 == 1) { /* SMADDL / SMSUBL */
                int64_t prod = (int64_t)(int32_t)get_reg_zr(&cpu, rn, 0) * (int64_t)(int32_t)get_reg_zr(&cpu, rm, 0);
                uint64_t acc = get_reg_zr(&cpu, ra, 1);
                r = o0 ? (acc - (uint64_t)prod) : (acc + (uint64_t)prod);
                sf = 1;
            } else if (op31 == 2) { /* SMULH */
                __int128 prod = (__int128)(int64_t)get_reg_zr(&cpu, rn, 1) * (__int128)(int64_t)get_reg_zr(&cpu, rm, 1);
                r = (uint64_t)((unsigned __int128)prod >> 64);
                sf = 1;
            } else if (op31 == 5) { /* UMADDL / UMSUBL */
                uint64_t prod = (uint64_t)(uint32_t)get_reg_zr(&cpu, rn, 0) * (uint64_t)(uint32_t)get_reg_zr(&cpu, rm, 0);
                uint64_t acc = get_reg_zr(&cpu, ra, 1);
                r = o0 ? (acc - prod) : (acc + prod);
                sf = 1;
            } else if (op31 == 6) { /* UMULH */
                unsigned __int128 prod = (unsigned __int128)get_reg_zr(&cpu, rn, 1) * (unsigned __int128)get_reg_zr(&cpu, rm, 1);
                r = (uint64_t)(prod >> 64);
                sf = 1;
            } else {
                goto unsupported_insn;
            }
            set_reg_zr(&cpu, rd, r, sf);
        }
        /* 20b. ADC / ADCS / SBC / SBCS */
        else if ((insn & 0x1FE0FC00u) == 0x1A000000u) {
            int sf = (int)(insn >> 31), sub = (int)((insn >> 30) & 1u), setf = (int)((insn >> 29) & 1u);
            int rm = (int)((insn >> 16) & 31u), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint64_t a = get_reg_zr(&cpu, rn, sf), b = get_reg_zr(&cpu, rm, sf);
            uint64_t op2 = sub ? ~b : b;
            uint64_t cin = cpu.C ? 1ULL : 0ULL;
            uint64_t res;
            if (sf) {
                unsigned __int128 sum = (unsigned __int128)a + (unsigned __int128)op2 + cin;
                res = (uint64_t)sum;
                if (setf) {
                    cpu.N = (int)(res >> 63); cpu.Z = (res == 0);
                    cpu.C = (int)(sum >> 64);
                    cpu.V = (int)(((~(a ^ op2) & (a ^ res)) >> 63) & 1ULL);
                }
            } else {
                uint64_t a32 = a & 0xFFFFFFFFULL, b32 = op2 & 0xFFFFFFFFULL;
                uint64_t sum = a32 + b32 + cin;
                res = sum & 0xFFFFFFFFULL;
                if (setf) {
                    cpu.N = (int)((res >> 31) & 1ULL); cpu.Z = (res == 0);
                    cpu.C = (int)((sum >> 32) & 1ULL);
                    cpu.V = (int)(((~(a32 ^ b32) & (a32 ^ res)) >> 31) & 1ULL);
                }
            }
            set_reg_zr(&cpu, rd, res, sf);
        }
        /* 20c. CCMP / CCMN (register & immediate, S=1) */
        else if ((insn & 0x3FE00410u) == 0x3A400000u) {
            int sf = (int)(insn >> 31), sub = (int)((insn >> 30) & 1u);
            int is_imm = (int)((insn >> 11) & 1u);
            int rm_imm = (int)((insn >> 16) & 31u), cond = (int)((insn >> 12) & 0xFu);
            int rn = (int)((insn >> 5) & 31u), nzcv = (int)(insn & 0xFu);
            if (cond_holds(&cpu, cond)) {
                uint64_t a = get_reg_zr(&cpu, rn, sf);
                uint64_t b = is_imm ? (uint64_t)rm_imm : get_reg_zr(&cpu, rm_imm, sf);
                (void)add_with_flags(&cpu, a, b, sub, sf, 1);
            } else {
                cpu.N = (nzcv >> 3) & 1; cpu.Z = (nzcv >> 2) & 1;
                cpu.C = (nzcv >> 1) & 1; cpu.V = nzcv & 1;
            }
        }
        /* 21. Scalar FP arithmetic, converts, FMOV, FCMP, FCSEL, FMOV #imm8, FRINT */
        else if ((insn & 0xFF200C00u) == 0x1E200800u) { /* FP 2-src: FMUL/FDIV/FADD/FSUB/FMAX/FMIN/FNMUL */
            int ftype = (int)((insn >> 22) & 3u), rm = (int)((insn >> 16) & 31u);
            int op = (int)((insn >> 12) & 0xFu), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            if (op > 8 || (ftype != 0 && ftype != 1)) goto unsupported_insn;
            if (ftype == 1) {
                double a = cpu.v[rn].d[0], b = cpu.v[rm].d[0], r = 0.0;
                if (op == 0) r = a * b; else if (op == 1) r = a / b;
                else if (op == 2) r = a + b; else if (op == 3) r = a - b;
                else if (op == 4 || op == 6) r = (a > b || isnan(b)) ? a : b;
                else if (op == 5 || op == 7) r = (a < b || isnan(b)) ? a : b;
                else r = -(a * b);
                set_v_d(&cpu, rd, r);
            } else {
                float a = cpu.v[rn].s[0], b = cpu.v[rm].s[0], r = 0.0f;
                if (op == 0) r = a * b; else if (op == 1) r = a / b;
                else if (op == 2) r = a + b; else if (op == 3) r = a - b;
                else if (op == 4 || op == 6) r = (a > b || isnan(b)) ? a : b;
                else if (op == 5 || op == 7) r = (a < b || isnan(b)) ? a : b;
                else r = -(a * b);
                set_v_s(&cpu, rd, r);
            }
        }
        else if ((insn & 0xFF200C00u) == 0x1E200C00u) { /* FCSEL */
            int ftype = (int)((insn >> 22) & 3u), rm = (int)((insn >> 16) & 31u);
            int cond = (int)((insn >> 12) & 0xFu), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            int src = cond_holds(&cpu, cond) ? rn : rm;
            if (ftype == 1) set_v_u64(&cpu, rd, cpu.v[src].u[0]);
            else if (ftype == 0) set_v_s(&cpu, rd, cpu.v[src].s[0]);
            else goto unsupported_insn;
        }
        else if ((insn & 0xFF201FE0u) == 0x1E201000u) { /* FMOV #imm8 (VFPExpandImm) */
            int ftype = (int)((insn >> 22) & 3u), rd = (int)(insn & 31u);
            uint32_t imm8 = (insn >> 13) & 0xFFu;
            uint32_t sign = (imm8 >> 7) & 1u;
            uint32_t exp3 = (imm8 >> 4) & 7u;
            uint32_t frac = imm8 & 0xFu;
            if (ftype == 1) {
                uint64_t b6 = ((exp3 >> 2) & 1u) ^ 1u;
                uint64_t exp = (b6 << 10) | (((exp3 & 4u) ? 0xFFULL : 0ULL) << 2) | (exp3 & 3u);
                uint64_t bits = ((uint64_t)sign << 63) | (exp << 52) | ((uint64_t)frac << 48);
                set_v_u64(&cpu, rd, bits);
            } else if (ftype == 0) {
                uint32_t b6 = ((exp3 >> 2) & 1u) ^ 1u;
                uint32_t exp = (b6 << 7) | (((exp3 & 4u) ? 0x1Fu : 0u) << 2) | (exp3 & 3u);
                uint32_t bits = (sign << 31) | (exp << 23) | (frac << 19);
                set_v_u64(&cpu, rd, (uint64_t)bits);
            } else {
                goto unsupported_insn;
            }
        }
        else if ((insn & 0xFF000000u) == 0x1F000000u) { /* FMADD / FMSUB / FNMADD / FNMSUB */
            int ftype = (int)((insn >> 22) & 3u), o1 = (int)((insn >> 21) & 1u);
            int rm = (int)((insn >> 16) & 31u), o0 = (int)((insn >> 15) & 1u);
            int ra = (int)((insn >> 10) & 31u), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            if (ftype == 1) {
                double a = cpu.v[ra].d[0], n = cpu.v[rn].d[0], m = cpu.v[rm].d[0];
                /* Negate operands before the single rounded operation. */
                double r = fma((o0 ^ o1) ? -n : n, m, o1 ? -a : a);
                set_v_d(&cpu, rd, r);
            } else if (ftype == 0) {
                float a = cpu.v[ra].s[0], n = cpu.v[rn].s[0], m = cpu.v[rm].s[0];
                float r = fmaf((o0 ^ o1) ? -n : n, m, o1 ? -a : a);
                set_v_s(&cpu, rd, r);
            } else {
                goto unsupported_insn;
            }
        }
        else if ((insn & 0xFF20FC00u) == 0x1E202000u) { /* FCMP / FCMPE */
            int ftype = (int)((insn >> 22) & 3u), rm = (int)((insn >> 16) & 31u);
            int rn = (int)((insn >> 5) & 31u), zero = (int)((insn >> 3) & 1u);
            if (ftype != 0 && ftype != 1) goto unsupported_insn;
            double a = (ftype == 1) ? cpu.v[rn].d[0] : (double)cpu.v[rn].s[0];
            double b = zero ? 0.0 : ((ftype == 1) ? cpu.v[rm].d[0] : (double)cpu.v[rm].s[0]);
            if (isnan(a) || isnan(b)) { cpu.N = 0; cpu.Z = 0; cpu.C = 1; cpu.V = 1; }
            else if (a == b)          { cpu.N = 0; cpu.Z = 1; cpu.C = 1; cpu.V = 0; }
            else if (a < b)           { cpu.N = 1; cpu.Z = 0; cpu.C = 0; cpu.V = 0; }
            else                      { cpu.N = 0; cpu.Z = 0; cpu.C = 1; cpu.V = 0; }
        }
        else if ((insn & 0xFF207C00u) == 0x1E204000u) { /* FP 1-src: FMOV/FABS/FNEG/FSQRT/FCVT/FRINT */
            int ftype = (int)((insn >> 22) & 3u), opc = (int)((insn >> 15) & 0x3Fu);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            if (ftype != 0 && ftype != 1) goto unsupported_insn;
            if (opc == 0) { /* FMOV reg */
                if (ftype == 1) set_v_u64(&cpu, rd, cpu.v[rn].u[0]);
                else set_v_s(&cpu, rd, cpu.v[rn].s[0]);
            } else if (opc == 1) { /* FABS */
                if (ftype == 1) set_v_d(&cpu, rd, fabs(cpu.v[rn].d[0]));
                else set_v_s(&cpu, rd, fabsf(cpu.v[rn].s[0]));
            } else if (opc == 2) { /* FNEG */
                if (ftype == 1) set_v_d(&cpu, rd, -cpu.v[rn].d[0]);
                else set_v_s(&cpu, rd, -cpu.v[rn].s[0]);
            } else if (opc == 3) { /* FSQRT */
                if (ftype == 1) set_v_d(&cpu, rd, sqrt(cpu.v[rn].d[0]));
                else set_v_s(&cpu, rd, sqrtf(cpu.v[rn].s[0]));
            } else if (opc == 4) { /* FCVT -> S */
                set_v_s(&cpu, rd, (float)cpu.v[rn].d[0]);
            } else if (opc == 5) { /* FCVT -> D */
                set_v_d(&cpu, rd, (double)cpu.v[rn].s[0]);
            } else if (opc == 8 || opc == 14) { /* FRINTN / FRINTX (round-to-nearest-even) */
                if (ftype == 1) set_v_d(&cpu, rd, nearbyint(cpu.v[rn].d[0]));
                else set_v_s(&cpu, rd, nearbyintf(cpu.v[rn].s[0]));
            } else if (opc == 12) { /* FRINTA (ties away from zero) */
                if (ftype == 1) set_v_d(&cpu, rd, round(cpu.v[rn].d[0]));
                else set_v_s(&cpu, rd, roundf(cpu.v[rn].s[0]));
            } else if (opc == 9) { /* FRINTP (ceil) */
                if (ftype == 1) set_v_d(&cpu, rd, ceil(cpu.v[rn].d[0]));
                else set_v_s(&cpu, rd, ceilf(cpu.v[rn].s[0]));
            } else if (opc == 10) { /* FRINTM (floor) */
                if (ftype == 1) set_v_d(&cpu, rd, floor(cpu.v[rn].d[0]));
                else set_v_s(&cpu, rd, floorf(cpu.v[rn].s[0]));
            } else if (opc == 11) { /* FRINTZ (trunc) */
                if (ftype == 1) set_v_d(&cpu, rd, trunc(cpu.v[rn].d[0]));
                else set_v_s(&cpu, rd, truncf(cpu.v[rn].s[0]));
            } else {
                goto unsupported_insn;
            }
        }
        else if ((insn & 0x7F20FC00u) == 0x1E200000u) { /* Int <-> FP conversions & FMOV GPR<->FP */
            int sf = (int)(insn >> 31), ftype = (int)((insn >> 22) & 3u);
            int rmode = (int)((insn >> 19) & 3u), opc = (int)((insn >> 16) & 7u);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            if (ftype != 0 && ftype != 1) goto unsupported_insn;
            if (rmode == 0 && opc == 2) { /* SCVTF */
                int64_t iv = sf ? (int64_t)get_reg_zr(&cpu, rn, 1) : (int64_t)(int32_t)get_reg_zr(&cpu, rn, 0);
                if (ftype == 1) set_v_d(&cpu, rd, (double)iv); else set_v_s(&cpu, rd, (float)iv);
            } else if (rmode == 0 && opc == 3) { /* UCVTF */
                uint64_t uv = get_reg_zr(&cpu, rn, sf);
                if (ftype == 1) set_v_d(&cpu, rd, (double)uv); else set_v_s(&cpu, rd, (float)uv);
            } else if (rmode == 3 && opc == 0) { /* FCVTZS (saturating) */
                double dv = (ftype == 1) ? cpu.v[rn].d[0] : (double)cpu.v[rn].s[0];
                set_reg_zr(&cpu, rd, fcvtzs_sat(dv, sf), sf);
            } else if (rmode == 3 && opc == 1) { /* FCVTZU (saturating) */
                double dv = (ftype == 1) ? cpu.v[rn].d[0] : (double)cpu.v[rn].s[0];
                set_reg_zr(&cpu, rd, fcvtzu_sat(dv, sf), sf);
            } else if (rmode == 0 && opc == 6) { /* FMOV GPR <- FP */
                set_reg_zr(&cpu, rd, cpu.v[rn].u[0], sf);
            } else if (rmode == 0 && opc == 7) { /* FMOV FP <- GPR */
                set_v_u64(&cpu, rd, get_reg_zr(&cpu, rn, sf));
            } else {
                goto unsupported_insn;
            }
        }
        /* 22. Data processing 1-source (RBIT/REV16/REV32/REV/CLZ/CLS) */
        else if ((insn & 0x5FE00000u) == 0x5AC00000u) {
            int sf = (int)(insn >> 31), opc = (int)((insn >> 10) & 0x3Fu);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint64_t a = get_reg_zr(&cpu, rn, sf), r = 0;
            int w = sf ? 64 : 32;
            if (opc == 0) { /* RBIT */
                for (int b = 0; b < w; b++) if ((a >> b) & 1ULL) r |= 1ULL << (w - 1 - b);
            } else if (opc == 1) { /* REV16 */
                for (int b = 0; b < w; b += 16) {
                    uint64_t hi = (a >> (b + 8)) & 0xFFULL, lo = (a >> b) & 0xFFULL;
                    r |= (lo << (b + 8)) | (hi << b);
                }
            } else if (opc == 2) { /* REV32 */
                for (int b = 0; b < w; b += 32) {
                    uint32_t v = (uint32_t)(a >> b);
                    uint32_t rv = ((v & 0xFFu) << 24) | ((v & 0xFF00u) << 8) | ((v >> 8) & 0xFF00u) | ((v >> 24) & 0xFFu);
                    r |= ((uint64_t)rv) << b;
                }
            } else if (opc == 3 && sf) { /* REV (64-bit) */
                for (int b = 0; b < 8; b++) r |= ((a >> (b * 8)) & 0xFFULL) << ((7 - b) * 8);
            } else if (opc == 4) { /* CLZ */
                int cnt = 0;
                for (int b = w - 1; b >= 0; b--) { if ((a >> b) & 1ULL) break; cnt++; }
                r = (uint64_t)cnt;
            } else if (opc == 5) { /* CLS */
                uint64_t sbit = (a >> (w - 1)) & 1ULL;
                int cnt = 0;
                for (int b = w - 2; b >= 0; b--) { if (((a >> b) & 1ULL) != sbit) break; cnt++; }
                r = (uint64_t)cnt;
            } else {
                goto unsupported_insn;
            }
            set_reg_zr(&cpu, rd, r, sf);
        }
        /* 23a. ARMv8.1 LSE Compare-and-Swap (CAS / CASA / CASL / CASAL) */
        else if ((insn & 0x3FA07C00u) == 0x08A07C00u) {
            int size = (int)((insn >> 30) & 3u);
            int rs = (int)((insn >> 16) & 31u), rn = (int)((insn >> 5) & 31u), rt = (int)(insn & 31u);
            size_t bytes = (size_t)1u << size;
            uint64_t mask = (bytes == 8) ? ~0ULL : ((1ULL << (bytes * 8)) - 1ULL);
            uint64_t addr = get_reg_sp(&cpu, rn, 1);
            uint64_t exp = get_reg_zr(&cpu, rs, size == 3) & mask;
            uint64_t des = get_reg_zr(&cpu, rt, size == 3) & mask;
            uint64_t old = 0;
            if (((uintptr_t)addr & (bytes - 1u)) == 0) {
                if (bytes == 1) {
                    uint8_t e = (uint8_t)exp;
                    __atomic_compare_exchange_n((uint8_t *)(uintptr_t)addr, &e, (uint8_t)des,
                                                0, __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST);
                    old = e;
                } else if (bytes == 2) {
                    uint16_t e = (uint16_t)exp;
                    __atomic_compare_exchange_n((uint16_t *)(uintptr_t)addr, &e, (uint16_t)des,
                                                0, __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST);
                    old = e;
                } else if (bytes == 4) {
                    uint32_t e = (uint32_t)exp;
                    __atomic_compare_exchange_n((uint32_t *)(uintptr_t)addr, &e, (uint32_t)des,
                                                0, __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST);
                    old = e;
                } else {
                    uint64_t e = exp;
                    __atomic_compare_exchange_n((uint64_t *)(uintptr_t)addr, &e, des,
                                                0, __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST);
                    old = e;
                }
            } else {
                afw_fd_lock();
                memcpy(&old, (const void *)(uintptr_t)addr, bytes);
                if ((old & mask) == exp) memcpy((void *)(uintptr_t)addr, &des, bytes);
                afw_fd_unlock();
            }
            set_reg_zr(&cpu, rs, old & mask, size == 3);
        }
        /* 23b. ARMv8.1 LSE Atomics (LDADD/LDCLR/LDEOR/LDSET/LDSMAX/LDSMIN/LDUMAX/LDUMIN/SWP) & ARMv8.3 LDAPR */
        else if ((insn & 0x3F200C00u) == 0x38200000u) {
            int size = (int)((insn >> 30) & 3u);
            int rs = (int)((insn >> 16) & 31u), o3 = (int)((insn >> 15) & 1u);
            int opc = (int)((insn >> 12) & 7u), rn = (int)((insn >> 5) & 31u), rt = (int)(insn & 31u);
            size_t bytes = (size_t)1u << size;
            int bits = (int)(bytes * 8);
            uint64_t mask = (bytes == 8) ? ~0ULL : ((1ULL << bits) - 1ULL);
            uint64_t addr = get_reg_sp(&cpu, rn, 1);

            if (o3 == 1 && opc == 4) {
                /* ARMv8.3 LDAPR / LDAPRB / LDAPRH: read-only acquire load (never write back!) */
                uint64_t old = 0;
                if (((uintptr_t)addr & (bytes - 1u)) == 0) {
                    if (bytes == 1)      old = __atomic_load_n((const uint8_t *)(uintptr_t)addr, __ATOMIC_ACQUIRE);
                    else if (bytes == 2) old = __atomic_load_n((const uint16_t *)(uintptr_t)addr, __ATOMIC_ACQUIRE);
                    else if (bytes == 4) old = __atomic_load_n((const uint32_t *)(uintptr_t)addr, __ATOMIC_ACQUIRE);
                    else                 old = __atomic_load_n((const uint64_t *)(uintptr_t)addr, __ATOMIC_ACQUIRE);
                } else {
                    memcpy(&old, (const void *)(uintptr_t)addr, bytes);
                }
                set_reg_zr(&cpu, rt, old & mask, size == 3);
            } else if ((o3 == 1 && opc == 0) || (!o3 && opc <= 7)) {
                uint64_t val = get_reg_zr(&cpu, rs, size == 3) & mask;
                uint64_t old = 0;
                if (((uintptr_t)addr & (bytes - 1u)) == 0) {
                    for (;;) {
                        uint64_t cur = 0, nv = 0;
                        if (bytes == 1)      cur = __atomic_load_n((const uint8_t *)(uintptr_t)addr, __ATOMIC_RELAXED);
                        else if (bytes == 2) cur = __atomic_load_n((const uint16_t *)(uintptr_t)addr, __ATOMIC_RELAXED);
                        else if (bytes == 4) cur = __atomic_load_n((const uint32_t *)(uintptr_t)addr, __ATOMIC_RELAXED);
                        else                 cur = __atomic_load_n((const uint64_t *)(uintptr_t)addr, __ATOMIC_RELAXED);

                        if (o3)           nv = val;                                              /* SWP */
                        else if (opc == 0) nv = cur + val;                                       /* LDADD */
                        else if (opc == 1) nv = cur & ~val;                                      /* LDCLR */
                        else if (opc == 2) nv = cur ^ val;                                       /* LDEOR */
                        else if (opc == 3) nv = cur | val;                                       /* LDSET */
                        else if (opc == 4) nv = (sext(cur, bits) > sext(val, bits)) ? cur : val; /* LDSMAX */
                        else if (opc == 5) nv = (sext(cur, bits) < sext(val, bits)) ? cur : val; /* LDSMIN */
                        else if (opc == 6) nv = (cur > val) ? cur : val;                         /* LDUMAX */
                        else               nv = (cur < val) ? cur : val;                         /* LDUMIN */
                        nv &= mask;

                        if (bytes == 1) {
                            uint8_t e = (uint8_t)cur;
                            if (__atomic_compare_exchange_n((uint8_t *)(uintptr_t)addr, &e, (uint8_t)nv, 1, __ATOMIC_SEQ_CST, __ATOMIC_RELAXED)) { old = e; break; }
                        } else if (bytes == 2) {
                            uint16_t e = (uint16_t)cur;
                            if (__atomic_compare_exchange_n((uint16_t *)(uintptr_t)addr, &e, (uint16_t)nv, 1, __ATOMIC_SEQ_CST, __ATOMIC_RELAXED)) { old = e; break; }
                        } else if (bytes == 4) {
                            uint32_t e = (uint32_t)cur;
                            if (__atomic_compare_exchange_n((uint32_t *)(uintptr_t)addr, &e, (uint32_t)nv, 1, __ATOMIC_SEQ_CST, __ATOMIC_RELAXED)) { old = e; break; }
                        } else {
                            uint64_t e = cur;
                            if (__atomic_compare_exchange_n((uint64_t *)(uintptr_t)addr, &e, nv, 1, __ATOMIC_SEQ_CST, __ATOMIC_RELAXED)) { old = e; break; }
                        }
                    }
                } else {
                    uint64_t nv = 0;
                    afw_fd_lock();
                    memcpy(&old, (const void *)(uintptr_t)addr, bytes);
                    old &= mask;
                    if (o3)           nv = val;
                    else if (opc == 0) nv = old + val;
                    else if (opc == 1) nv = old & ~val;
                    else if (opc == 2) nv = old ^ val;
                    else if (opc == 3) nv = old | val;
                    else if (opc == 4) nv = (sext(old, bits) > sext(val, bits)) ? old : val;
                    else if (opc == 5) nv = (sext(old, bits) < sext(val, bits)) ? old : val;
                    else if (opc == 6) nv = (old > val) ? old : val;
                    else               nv = (old < val) ? old : val;
                    nv &= mask;
                    memcpy((void *)(uintptr_t)addr, &nv, bytes);
                    afw_fd_unlock();
                }
                set_reg_zr(&cpu, rt, old & mask, size == 3);
            } else {
                goto unsupported_insn;
            }
        }
        /* 23c. Single-register exclusive / ordered loads and stores.
         * Exclusive stores consume a matching local reservation and use a
         * host CAS, rather than unconditionally reporting success. */
        else if ((insn & 0x3F200000u) == 0x08000000u) {
            int size = (int)((insn >> 30) & 3u), o2 = (int)((insn >> 23) & 1u);
            int L = (int)((insn >> 22) & 1u);
            int rs = (int)((insn >> 16) & 31u), rn = (int)((insn >> 5) & 31u), rt = (int)(insn & 31u);
            size_t bytes = (size_t)1u << size;
            uint64_t addr = get_reg_sp(&cpu, rn, 1);
            /* Unsupported encodings and misaligned atomics are faults, not
             * ordinary memcpy operations. */
            if (!addr || (addr & (bytes - 1u)) ||
                ((insn >> 10) & 31u) != 31u ||
                ((L || o2) && rs != 31) ||
                (o2 && !(insn & 0x8000u)))
                goto unsupported_insn;
            if (L) {
                uint64_t v;
                if (bytes == 1)      v = __atomic_load_n((const uint8_t *)(uintptr_t)addr, __ATOMIC_ACQUIRE);
                else if (bytes == 2) v = __atomic_load_n((const uint16_t *)(uintptr_t)addr, __ATOMIC_ACQUIRE);
                else if (bytes == 4) v = __atomic_load_n((const uint32_t *)(uintptr_t)addr, __ATOMIC_ACQUIRE);
                else                 v = __atomic_load_n((const uint64_t *)(uintptr_t)addr, __ATOMIC_ACQUIRE);
                if (!o2) {
                    exclusive_addr = addr;
                    exclusive_bytes = bytes;
                    exclusive_value = v;
                }
                set_reg_zr(&cpu, rt, v, size == 3);
            } else {
                uint64_t v = get_reg_zr(&cpu, rt, size == 3);
                if (o2) {
                    if (bytes == 1)      __atomic_store_n((uint8_t *)(uintptr_t)addr, (uint8_t)v, __ATOMIC_RELEASE);
                    else if (bytes == 2) __atomic_store_n((uint16_t *)(uintptr_t)addr, (uint16_t)v, __ATOMIC_RELEASE);
                    else if (bytes == 4) __atomic_store_n((uint32_t *)(uintptr_t)addr, (uint32_t)v, __ATOMIC_RELEASE);
                    else                 __atomic_store_n((uint64_t *)(uintptr_t)addr, v, __ATOMIC_RELEASE);
                } else {
                    int success = 0;
                    if (exclusive_bytes == bytes && exclusive_addr == addr) {
                        if (bytes == 1) {
                            uint8_t expected = (uint8_t)exclusive_value;
                            success = __atomic_compare_exchange_n((uint8_t *)(uintptr_t)addr,
                                &expected, (uint8_t)v, 0, __ATOMIC_SEQ_CST, __ATOMIC_RELAXED);
                        } else if (bytes == 2) {
                            uint16_t expected = (uint16_t)exclusive_value;
                            success = __atomic_compare_exchange_n((uint16_t *)(uintptr_t)addr,
                                &expected, (uint16_t)v, 0, __ATOMIC_SEQ_CST, __ATOMIC_RELAXED);
                        } else if (bytes == 4) {
                            uint32_t expected = (uint32_t)exclusive_value;
                            success = __atomic_compare_exchange_n((uint32_t *)(uintptr_t)addr,
                                &expected, (uint32_t)v, 0, __ATOMIC_SEQ_CST, __ATOMIC_RELAXED);
                        } else {
                            uint64_t expected = exclusive_value;
                            success = __atomic_compare_exchange_n((uint64_t *)(uintptr_t)addr,
                                &expected, v, 0, __ATOMIC_SEQ_CST, __ATOMIC_RELAXED);
                        }
                    }
                    exclusive_bytes = 0; /* consumed on success OR failure */
                    set_reg_zr(&cpu, rs, success ? 0 : 1, 0);
                }
            }
        }
        /* Advanced SIMD NOT/MVN: byte-wise complement. Q=0 clears
         * the upper half; reading and writing the same register is valid. */
        else if ((insn & 0xBFFFFC00u) == 0x2E205800u) {
            int nbytes = (insn & (1u << 30)) ? 16 : 8;
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint8_t out[16] = {0};
            for (int i = 0; i < nbytes; ++i)
                out[i] = (uint8_t)~cpu.v[rn].b[i];
            memcpy(cpu.v[rd].b, out, sizeof out);
        }
        /* Advanced SIMD TBL/TBX: one to four consecutive 16-byte
         * tables (register numbers wrap modulo 32), unsigned byte indices.
         * Q selects output/index width, not table width. TBL zeroes misses;
         * TBX preserves the original destination lane. Snapshot by building
         * the full result before modifying any aliased source. */
        else if ((insn & 0xBFE08C00u) == 0x0E000000u) {
            int nbytes = (insn & (1u << 30)) ? 16 : 8;
            unsigned rm = (insn >> 16) & 31u, rn = (insn >> 5) & 31u;
            unsigned rd = insn & 31u, count = ((insn >> 13) & 3u) + 1u;
            int extend = (insn & (1u << 12)) != 0;
            uint8_t out[16] = {0};
            for (int i = 0; i < nbytes; ++i) {
                unsigned index = cpu.v[rm].b[i];
                if (index < 16u * count)
                    out[i] = cpu.v[(rn + index / 16u) & 31u].b[index % 16u];
                else if (extend)
                    out[i] = cpu.v[rd].b[i];
            }
            memcpy(cpu.v[rd].b, out, sizeof out);
        }
        /* Advanced SIMD UMAXV: unsigned maximum across vector lanes.
         * Only five arrangements are allocated. Read all lanes before
         * writing the scalar destination (which clears the remaining bits). */
        else if ((insn & 0xBF3FFC00u) == 0x2E30A800u) {
            int Q = (int)((insn >> 30) & 1u);
            int size = (int)((insn >> 22) & 3u);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            if (size == 3 || (size == 2 && !Q)) goto unsupported_insn;
            int esz = 1 << size, nbytes = Q ? 16 : 8;
            uint64_t maximum = 0;
            for (int off = 0; off < nbytes; off += esz) {
                uint64_t lane = 0;
                memcpy(&lane, cpu.v[rn].b + off, (size_t)esz);
                if (lane > maximum) maximum = lane;
            }
            memset(cpu.v[rd].b, 0, 16);
            memcpy(cpu.v[rd].b, &maximum, (size_t)esz);
        }
        /* Advanced SIMD ADDV: sum lanes modulo the scalar element width.
         * The scalar write clears the rest of Vd; read all lanes first for aliases. */
        else if ((insn & 0xBF3FFC00u) == 0x0E31B800u) {
            int Q = (int)((insn >> 30) & 1u);
            int size = (int)((insn >> 22) & 3u);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            if (size == 3 || (size == 2 && !Q)) goto unsupported_insn;
            int esz = 1 << size, nbytes = Q ? 16 : 8;
            uint64_t sum = 0;
            for (int off = 0; off < nbytes; off += esz) {
                uint64_t lane = 0;
                memcpy(&lane, cpu.v[rn].b + off, (size_t)esz);
                sum += lane;
            }
            memset(cpu.v[rd].b, 0, 16);
            memcpy(cpu.v[rd].b, &sum, (size_t)esz);
        }
        /* 24a. 128-bit NEON SIMD 3-same (Int ADD/SUB/MUL/bitwise + FP FADD/FSUB/FMUL/FDIV/FMLA/FMLS) */
        else if ((insn & 0x9F200400u) == 0x0E200400u) {
            int Q = (int)((insn >> 30) & 1u), U = (int)((insn >> 29) & 1u);
            int size = (int)((insn >> 22) & 3u), rm = (int)((insn >> 16) & 31u);
            int opc = (int)((insn >> 11) & 0x1Fu), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            int nbytes = Q ? 16 : 8, handled = 0;
            uint8_t out[16] = {0};
            if (opc == 3 && (!U || size == 0)) { /* bitwise: AND/BIC/ORR/ORN/EOR */
                handled = 1;
                for (int b = 0; b < nbytes; b++) {
                    uint8_t a = cpu.v[rn].b[b], c = cpu.v[rm].b[b];
                    if (!U && size == 0) out[b] = a & c;
                    else if (!U && size == 1) out[b] = (uint8_t)(a & ~c);
                    else if (!U && size == 2) out[b] = a | c;
                    else if (!U && size == 3) out[b] = (uint8_t)(a | ~c);
                    else out[b] = a ^ c;
                }
            } else if (opc == 16 && (Q || size < 3)) { /* Int ADD (U=0) / SUB (U=1) */
                int esz = 1 << size, lanes = nbytes / esz;
                handled = 1;
                for (int l = 0; l < lanes; l++) {
                    uint64_t a = 0, c = 0, r = 0;
                    memcpy(&a, cpu.v[rn].b + l * esz, (size_t)esz);
                    memcpy(&c, cpu.v[rm].b + l * esz, (size_t)esz);
                    r = U ? (a - c) : (a + c);
                    memcpy(out + l * esz, &r, (size_t)esz);
                }
            } else if (opc == 17 && U && (Q || size < 3)) { /* CMEQ vector */
                int esz = 1 << size;
                handled = 1;
                for (int l = 0; l < nbytes; l += esz) {
                    if (memcmp(cpu.v[rn].b + l, cpu.v[rm].b + l, (size_t)esz) == 0)
                        memset(out + l, 0xff, (size_t)esz);
                }
            } else if (opc == 18 && size <= 2) { /* Int MLA (U=0) / MLS (U=1) */
                int esz = 1 << size, lanes = nbytes / esz;
                handled = 1;
                for (int l = 0; l < lanes; l++) {
                    uint64_t a = 0, b = 0, acc = 0, r;
                    memcpy(&a, cpu.v[rn].b + l * esz, (size_t)esz);
                    memcpy(&b, cpu.v[rm].b + l * esz, (size_t)esz);
                    memcpy(&acc, cpu.v[rd].b + l * esz, (size_t)esz);
                    r = U ? acc - a * b : acc + a * b;
                    memcpy(out + l * esz, &r, (size_t)esz);
                }
            } else if (opc == 19 && !U && size <= 2) { /* Int MUL .8B/.16B/.4H/.8H/.2S/.4S */
                int esz = 1 << size, lanes = nbytes / esz;
                handled = 1;
                for (int l = 0; l < lanes; l++) {
                    uint64_t a = 0, c = 0, r = 0;
                    memcpy(&a, cpu.v[rn].b + l * esz, (size_t)esz);
                    memcpy(&c, cpu.v[rm].b + l * esz, (size_t)esz);
                    r = a * c;
                    memcpy(out + l * esz, &r, (size_t)esz);
                }
            } else if ((opc == 25 && !U) || (opc == 26 && !U) ||
                       (opc == 27 && U && (size >> 1) == 0) ||
                       (opc == 31 && U && (size >> 1) == 0)) {
                /* NEON FP: FADD(26,sz1=0), FSUB(26,sz1=1), FMUL(27,U=1,sz1=0), FDIV(31,U=1,sz1=0), FMLA/FMLS(25,U=0) */
                int is_d = (size & 1);
                int is_sub = (size >> 1) & 1;
                if (is_d && Q) {
                    handled = 1;
                    for (int l = 0; l < 2; l++) {
                        double a = cpu.v[rn].d[l], b = cpu.v[rm].d[l], acc = cpu.v[rd].d[l], r = 0.0;
                        if (opc == 26) r = is_sub ? (a - b) : (a + b);
                        else if (opc == 27) r = a * b;
                        else if (opc == 31) r = a / b;
                        else r = fma(is_sub ? -a : a, b, acc);
                        memcpy(out + l * 8, &r, 8);
                    }
                } else if (!is_d) {
                    int lanes = Q ? 4 : 2;
                    handled = 1;
                    for (int l = 0; l < lanes; l++) {
                        float a = cpu.v[rn].s[l], b = cpu.v[rm].s[l], acc = cpu.v[rd].s[l], r = 0.0f;
                        if (opc == 26) r = is_sub ? (a - b) : (a + b);
                        else if (opc == 27) r = a * b;
                        else if (opc == 31) r = a / b;
                        else r = fmaf(is_sub ? -a : a, b, acc);
                        memcpy(out + l * 4, &r, 4);
                    }
                }
            }
            if (!handled) goto unsupported_insn;
            memcpy(cpu.v[rd].b, out, 16);
        }
        /* Widening integer multiply: SMULL/UMULL, SMLAL/UMLAL,
         * SMLSL/UMLSL, including the upper-half (2) forms. */
        else if ((insn & 0x9F20FC00u) == 0x0E20C000u ||
                 (insn & 0x9F20FC00u) == 0x0E208000u ||
                 (insn & 0x9F20FC00u) == 0x0E20A000u) {
            int Q = (int)((insn >> 30) & 1u), U = (int)((insn >> 29) & 1u);
            int esz = 1 << ((insn >> 22) & 3u);
            int opc = (int)((insn >> 12) & 15u);
            int rm = (int)((insn >> 16) & 31u);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint8_t out[16] = {0};
            if (esz > 4) goto unsupported_insn;
            for (int i = 0; i < 8 / esz; i++) {
                uint64_t a = 0, b = 0, acc = 0, v;
                int off = (Q ? 8 : 0) + i * esz;
                memcpy(&a, cpu.v[rn].b + off, (size_t)esz);
                memcpy(&b, cpu.v[rm].b + off, (size_t)esz);
                v = U ? a * b : (uint64_t)(sext(a, esz * 8) * sext(b, esz * 8));
                if (opc != 12) {
                    memcpy(&acc, cpu.v[rd].b + i * 2 * esz, (size_t)(2 * esz));
                    v = opc == 8 ? acc + v : acc - v;
                }
                memcpy(out + i * 2 * esz, &v, (size_t)(2 * esz));
            }
            memcpy(cpu.v[rd].b, out, 16);
        }
        /* Advanced SIMD EXT: extract a byte window from Vn:Vm.
         * Q=0 permits offsets 0..7 only and clears the upper half.
         * Build the result before writing Vd, including source aliases. */
        else if ((insn & 0xBFE08400u) == 0x2E000000u) {
            unsigned nbytes = (insn & (1u << 30)) ? 16u : 8u;
            unsigned offset = (insn >> 11) & 15u;
            unsigned rm = (insn >> 16) & 31u, rn = (insn >> 5) & 31u;
            unsigned rd = insn & 31u;
            uint8_t out[16] = {0};
            if (offset >= nbytes) goto unsupported_insn;
            for (unsigned i = 0; i < nbytes; ++i) {
                unsigned j = offset + i;
                out[i] = j < nbytes ? cpu.v[rn].b[j] : cpu.v[rm].b[j - nbytes];
            }
            memcpy(cpu.v[rd].b, out, sizeof out);
        }
        /* Advanced SIMD permute: UZP1/2, TRN1/2, ZIP1/2. */
        else if ((insn & 0xBF208C00u) == 0x0E000800u) {
            int Q = (int)((insn >> 30) & 1u);
            int esz = 1 << ((insn >> 22) & 3u);
            int opc = (int)((insn >> 12) & 7u);
            int rm = (int)((insn >> 16) & 31u);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            int lanes = (Q ? 16 : 8) / esz, half = lanes / 2;
            int part = opc >> 2, kind = opc & 3;
            uint8_t out[16] = {0};
            if (lanes < 2 || kind == 0) goto unsupported_insn;
            for (int i = 0; i < lanes; i++) {
                int src, idx;
                if (kind == 1) { /* UZP */
                    src = i < half ? rn : rm;
                    idx = 2 * (i % half) + part;
                } else if (kind == 2) { /* TRN */
                    src = (i & 1) ? rm : rn;
                    idx = 2 * (i / 2) + part;
                } else { /* ZIP */
                    src = (i & 1) ? rm : rn;
                    idx = i / 2 + part * half;
                }
                memcpy(out + i * esz, cpu.v[src].b + idx * esz, (size_t)esz);
            }
            memcpy(cpu.v[rd].b, out, 16);
        }
        /* Scalar SIMD DUP (MOV Bd/Hd/Sd/Dd, Vn.<T>[index]).
         * Capture the lane before clearing Rd, since Rd may alias Rn. */
        else if ((insn & 0xFFE0FC00u) == 0x5E000400u) {
            int imm5 = (int)((insn >> 16) & 31u);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            int esz = (imm5 & 1) ? 1 : (imm5 & 2) ? 2 : (imm5 & 4) ? 4 : (imm5 & 8) ? 8 : 0;
            uint64_t v = 0;
            if (!esz) goto unsupported_insn;
            int idx = imm5 / (2 * esz);
            memcpy(&v, cpu.v[rn].b + idx * esz, (size_t)esz);
            memset(&cpu.v[rd], 0, 16);
            memcpy(cpu.v[rd].b, &v, (size_t)esz);
        }
        /* 24b. NEON Copy: DUP, INS, UMOV, SMOV */
        else if ((insn & 0x9FE08400u) == 0x0E000400u) {
            int Q = (int)((insn >> 30) & 1u), op = (int)((insn >> 29) & 1u);
            int imm5 = (int)((insn >> 16) & 0x1Fu), imm4 = (int)((insn >> 11) & 0xFu);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            int esz = (imm5 & 1) ? 1 : (imm5 & 2) ? 2 : (imm5 & 4) ? 4 : (imm5 & 8) ? 8 : 0;
            int handled = 0;
            if (op && Q && esz > 0 && (imm4 & (esz - 1)) == 0) { /* INS Vd.<T>[i], Vn.<T>[j] */
                int idx = imm5 / (2 * esz), src = imm4 / esz;
                uint64_t v = 0;
                memcpy(&v, cpu.v[rn].b + src * esz, (size_t)esz);
                memcpy(cpu.v[rd].b + idx * esz, &v, (size_t)esz);
                handled = 1;
            } else if (!op && esz > 0) {
                if (imm4 == 0 && (Q || esz < 8)) { /* DUP Vd.<T>, Vn.<T>[index] */
                    int idx = imm5 / (2 * esz), nbytes = Q ? 16 : 8;
                    uint64_t v = 0;
                    memcpy(&v, cpu.v[rn].b + idx * esz, (size_t)esz);
                    memset(&cpu.v[rd], 0, 16);
                    for (int l = 0; l < nbytes; l += esz) memcpy(cpu.v[rd].b + l, &v, (size_t)esz);
                    handled = 1;
                } else if (imm4 == 1 && imm5 == esz && (Q || esz < 8)) { /* DUP Vd.<T>, Rn */
                    int nbytes = Q ? 16 : 8, lanes = nbytes / esz;
                    uint64_t v = get_reg_zr(&cpu, rn, esz == 8);
                    memset(&cpu.v[rd], 0, 16);
                    for (int l = 0; l < lanes; l++) memcpy(cpu.v[rd].b + l * esz, &v, (size_t)esz);
                    handled = 1;
                } else if (Q && imm4 == 3) { /* INS Vd.<T>[index], Rn */
                    int idx = imm5 >> (esz == 1 ? 1 : esz == 2 ? 2 : esz == 4 ? 3 : 4);
                    uint64_t v = get_reg_zr(&cpu, rn, esz == 8);
                    if ((idx + 1) * esz <= 16) {
                        memcpy(cpu.v[rd].b + idx * esz, &v, (size_t)esz);
                        handled = 1;
                    }
                } else if (imm4 == 7 || imm4 == 5) { /* UMOV (7) / SMOV (5) */
                    int idx = imm5 / (2 * esz);
                    /* UMOV Wd accepts B/H/S; Xd accepts D only.
                     * SMOV Wd accepts B/H; Xd accepts B/H/S. */
                    int valid = imm4 == 7 ? (Q ? esz == 8 : esz < 8)
                                          : (Q ? esz < 8 : esz < 4);
                    if (valid && (idx + 1) * esz <= 16) {
                        uint64_t v = 0;
                        memcpy(&v, cpu.v[rn].b + idx * esz, (size_t)esz);
                        if (imm4 == 5) v = (uint64_t)sext(v, esz * 8);
                        set_reg_zr(&cpu, rd, v, Q);
                        handled = 1;
                    }
                }
            }
            if (!handled) goto unsupported_insn;
        }
        /* SIMD immediate right shifts: SSHR/USHR, SSRA/USRA,
         * SRSHR/URSHR and SRSRA/URSRA. immh=0 belongs to modified immediates. */
        else if ((insn & 0x9F80CC00u) == 0x0F000400u && (insn & 0x00780000u)) {
            int Q = (int)((insn >> 30) & 1u), U = (int)((insn >> 29) & 1u);
            unsigned imm = (insn >> 16) & 127u, immh = imm >> 3;
            int esz = immh >= 8 ? 8 : immh >= 4 ? 4 : immh >= 2 ? 2 : 1;
            int bits = esz * 8, shift = 2 * bits - (int)imm;
            int opc = (int)((insn >> 12) & 3u);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            uint8_t out[16] = {0};
            if ((!Q && esz == 8) || shift < 1 || shift > bits) goto unsupported_insn;
            for (int i = 0; i < (Q ? 16 : 8); i += esz) {
                uint64_t v = 0, r, acc = 0;
                memcpy(&v, cpu.v[rn].b + i, (size_t)esz);
                int neg = !U && ((v >> (bits - 1)) & 1u);
                /* Avoid undefined shifts by 64 and signed overflow. */
                if (shift == bits) r = neg ? UINT64_MAX : 0;
                else {
                    r = v >> shift;
                    if (neg) r |= UINT64_MAX << (bits - shift);
                }
                if (opc & 2) r += (v >> (shift - 1)) & 1u;
                if (opc & 1) {
                    memcpy(&acc, cpu.v[rd].b + i, (size_t)esz);
                    r += acc;
                }
                memcpy(out + i, &r, (size_t)esz);
            }
            memcpy(cpu.v[rd].b, out, 16);
        }
        else if ((insn & 0x9FF80C00u) == 0x0F000400u) { /* SIMD Modified Immediate */
            int Q = (int)((insn >> 30) & 1u), op = (int)((insn >> 29) & 1u);
            int cmode = (int)((insn >> 12) & 0xFu), rd = (int)(insn & 31u);
            uint8_t imm8 = (uint8_t)((((insn >> 16) & 7u) << 5) | ((insn >> 5) & 0x1Fu));
            uint8_t out[16] = {0};
            int nbytes = Q ? 16 : 8;
            if (cmode < 12) { /* LSL MOVI/MVNI or ORR/BIC immediate */
                int esz = cmode < 8 ? 4 : 2;
                int shift = ((cmode >> 1) & (esz - 1)) * 8;
                uint32_t v = (uint32_t)imm8 << shift;
                if (op) v = ~v;
                for (int l = 0; l < nbytes; l += esz) {
                    for (int b = 0; b < esz; b++) {
                        uint8_t byte = (uint8_t)(v >> (8 * b));
                        if (!(cmode & 1)) out[l + b] = byte;
                        else if (op) out[l + b] = cpu.v[rd].b[l + b] & byte;
                        else out[l + b] = cpu.v[rd].b[l + b] | byte;
                    }
                }
            } else if (cmode < 14) { /* MOVI/MVNI .S with MSL */
                int shift = cmode == 12 ? 8 : 16;
                uint32_t v = ((uint32_t)imm8 << shift) | ((1u << shift) - 1u);
                if (op) v = ~v;
                for (int l = 0; l < nbytes; l += 4) memcpy(out + l, &v, 4);
            } else if (cmode == 14 && !op) { /* MOVI .8B/.16B */
                memset(out, imm8, (size_t)nbytes);
            } else if (cmode == 14) { /* MOVI Dd / .2D (bitmask per byte) */
                uint64_t pat = 0;
                for (int b = 0; b < 8; b++) if ((imm8 >> b) & 1u) pat |= 0xFFULL << (b * 8);
                memcpy(out, &pat, 8);
                if (Q) memcpy(out + 8, &pat, 8);
            } else if (!op) { /* FMOV .2S/.4S (VFPExpandImm) */
                uint32_t e = (imm8 >> 4) & 7u;
                uint32_t exp = (((e >> 2) ^ 1u) << 7) | ((e & 4u ? 0x1Fu : 0u) << 2) | (e & 3u);
                uint32_t bits = ((uint32_t)(imm8 >> 7) << 31) | (exp << 23) | ((uint32_t)(imm8 & 15u) << 19);
                for (int l = 0; l < nbytes; l += 4) memcpy(out + l, &bits, 4);
            } else if (Q) { /* FMOV .2D (VFPExpandImm) */
                uint64_t e = (imm8 >> 4) & 7u;
                uint64_t exp = (((e >> 2) ^ 1u) << 10) | ((e & 4u ? 0xFFULL : 0ULL) << 2) | (e & 3u);
                uint64_t bits = ((uint64_t)(imm8 >> 7) << 63) | (exp << 52) | ((uint64_t)(imm8 & 15u) << 48);
                memcpy(out, &bits, 8);
                memcpy(out + 8, &bits, 8);
            } else goto unsupported_insn; /* reserved Q=0, op=1, cmode=15 */
            memcpy(cpu.v[rd].b, out, 16);
        }
        /* CLREX #imm: clear local reservation, including non-default immediates. */
        else if ((insn & 0xFFFFF0FFu) == 0xD503305Fu) {
            exclusive_bytes = 0;
        }
        /* 25. System / Hints (NOP/YIELD/PACIASP/AUTIASP/BTI/DMB/DSB/ISB) / PRFM / MRS TPIDR_EL0 */
        else if ((insn & 0xFFFFF01Fu) == 0xD503201Fu || (insn & 0xFFFFF000u) == 0xD5033000u ||
                 (insn & 0xFFC00000u) == 0xF9800000u) {
            /* Safe architectural hint / barrier / prefetch NOP */
        }
        else if ((insn & 0xFFFFFFE0u) == 0xD53BD040u) { /* MRS Xt, TPIDR_EL0 */
            set_reg_zr(&cpu, (int)(insn & 31u), cpu.tpidr, 1);
        }
        else {
        unsupported_insn:
            fprintf(stderr, "[arm64] unsupported insn 0x%08x at pc=0x%llx\n",
                    insn, (unsigned long long)cpu.pc);
            ret_code = -10;
            goto done;
        }
        cpu.pc = next_pc;
    }

done:
    afw_arm64_jit_record_exec(jit_steps, interp_steps);
    free(stack);
    afw_os_atomic_add_i32(&g_exec_active, -1);
    return ret_code;
}


/* Preserve the original bridge ABI and its register semantics. */
SYSV int32_t afw_arm64_exec(uint64_t fn_addr,
                            const uint64_t xargs[8], const double dargs[8],
                            afw_arm64_jni_cb jni_cb, void *jni_ud,
                            uint64_t *x0_out, double *d0_out) {
    return arm64_exec_impl(fn_addr, xargs, dargs, jni_cb, jni_ud,
                           x0_out, d0_out, NULL, NULL, NULL);
}

SYSV int32_t afw_arm64_exec_raw(uint64_t fn_addr,
                                const afw_arm64_call_args *args,
                                afw_arm64_jni_raw_cb jni_cb, void *jni_ud,
                                afw_arm64_call_result *result) {
    return arm64_exec_impl(fn_addr, NULL, NULL, NULL, jni_ud,
                           NULL, NULL, args, jni_cb, result);
}


/* Consume exactly one JVM field type. Method descriptors are trusted
 * NUL-terminated input from the bridge, not lengthless guest pointers. */
static int jni_descriptor_type(const char **cursor, int allow_void, char *kind) {
    const char *p = *cursor;
    unsigned dims = 0;
    while (*p == '[') {
        if (++dims > 255u) return -1;
        ++p;
    }
    switch (*p) {
    case 'V':
        if (dims || !allow_void) return -1;
        *kind = 'V'; ++p; break;
    case 'Z': case 'B': case 'C': case 'S': case 'I':
    case 'J': case 'F': case 'D':
        *kind = dims ? 'L' : *p;
        ++p; break;
    case 'L': {
        int nonempty = 0;
        ++p;
        while (*p && *p != ';') {
            if (*p == '.' || *p == '[' || *p == '(' || *p == ')')
                return -1;
            if (*p == '/') {
                if (!nonempty) return -1;
                nonempty = 0;
            } else {
                nonempty = 1;
            }
            ++p;
        }
        if (*p != ';' || !nonempty) return -1;
        ++p;
        *kind = 'L';
        break;
    }
    default: return -1;
    }
    *cursor = p;
    return 0;
}

SYSV int32_t afw_arm64_pack_jni_args(const char *descriptor,
                                     uint64_t receiver_or_class,
                                     const uint64_t *values, size_t value_count,
                                     uint64_t *spill, size_t spill_slots,
                                     afw_arm64_call_args *out, char *return_kind) {
    afw_arm64_call_args packed = {0};
    uint64_t temporary[255];
    size_t gp = 2, fp = 0, used = 0, index = 0, java_slots = 0;
    const char *p = descriptor;
    char kind;
    if (!p || !out || !return_kind || (value_count && !values) ||
        value_count > 255 || *p++ != '(') return -1;
    packed.x[1] = receiver_or_class;
    while (*p != ')') {
        uint64_t bits;
        int floating;
        if (index >= value_count || jni_descriptor_type(&p, 0, &kind))
            return -1;
        java_slots += (kind == 'J' || kind == 'D') ? 2u : 1u;
        if (java_slots > 255u) return -1;
        bits = values[index++];
        /* JNI's declared scalar types determine the meaningful low bits.
         * AAPCS64 does not require extension to all 64 bits for narrow
         * arguments. Leave high bits zero rather than passing caller junk. */
        switch (kind) {
        case 'Z': case 'B': bits &= UINT64_C(0xff); break;
        case 'C': case 'S': bits &= UINT64_C(0xffff); break;
        case 'I': case 'F': bits &= UINT64_C(0xffffffff); break;
        default: break;
        }
        floating = kind == 'F' || kind == 'D';
        if (floating && fp < 8) packed.v[fp++][0] = bits;
        else if (!floating && gp < 8) packed.x[gp++] = bits;
        else {
            if (used >= spill_slots || !spill || used >= 255u) return -1;
            temporary[used++] = bits;
        }
    }
    ++p;
    if (index != value_count || jni_descriptor_type(&p, 1, &kind) || *p)
        return -1;
    if (used) memcpy(spill, temporary, used * sizeof temporary[0]);
    packed.stack = used ? spill : NULL;
    packed.stack_bytes = used * sizeof temporary[0];
    *out = packed;
    *return_kind = kind;
    return 0;
}
