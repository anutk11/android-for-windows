/*
 * arm64_emu.h - In-process ARM64 (AArch64 / arm64-v8a) ELF64 loader,
 * ARM64->x86_64 Dynamic Binary Translator (JIT), and ARMv8-A user-mode
 * CPU engine for running arm64-v8a Android native libraries directly on
 * x86_64 Windows without a VM or emulator.
 */
#ifndef AFW_ARM64_EMU_H
#define AFW_ARM64_EMU_H

#include <stddef.h>
#include <stdint.h>
#include "platform.h"

/* Callback invoked when emulated ARM64 code calls a JNIEnv function-table slot. */
typedef uint64_t (SYSV *afw_arm64_jni_cb)(int32_t slot, const uint64_t *xargs,
                                          const double *dargs, void *user_data);

/* Load an ARM64 (EM_AARCH64) ELF64 shared library from disk (supports RELR,
 * RELA, JMPREL, cross-library imports, and DT_INIT_ARRAY constructors).
 * Returns positive handle (> 0) on success, or negative error code. */
SYSV int32_t afw_arm64_load(const char *path);
/* Private, bounded sibling DT_NEEDED graph. Unload the root to release it. */
SYSV int32_t afw_arm64_load_with_needed(const char *path);

/* Unload a loaded ARM64 library handle and flush JIT code cache. */
SYSV int32_t afw_arm64_unload(int32_t handle);
/* Synchronous cleanup callback: runs only after unload preflight; nonzero retains graph. */
typedef int32_t (SYSV *afw_arm64_unload_cb)(int32_t handle, void *user_data);
SYSV int32_t afw_arm64_unload_with_hook(int32_t handle, afw_arm64_unload_cb callback, void *ud);
/* Host native-binding lifetime pins; addresses must be file-backed PF_X. */
SYSV int32_t afw_arm64_pin_native(int32_t handle, uint64_t addr);
SYSV int32_t afw_arm64_unpin_native(int32_t handle);

/* Find exported symbol address (guest virtual address == host address) or 0. */
SYSV uint64_t afw_arm64_sym(int32_t handle, const char *name);

/* Enumerate exported symbol names matching a prefix (e.g. "Java_").
 * Writes NUL-separated names into out_buf and returns count found. */
SYSV int32_t afw_arm64_list_exports(int32_t handle, const char *prefix,
                                    char *out_buf, int32_t out_cap);

/* Execute an ARM64 function at guest address `fn_addr` using the JIT binary
 * translator with seamless interpreter fallback.
 * If `jni_cb` is non-NULL, x0 is automatically populated with an emulated
 * AArch64 JNIEnv* whose vtable slots dispatch to `jni_cb`.
 * Returns 0 on normal RET, or negative error code on fault/unsupported insn. */
SYSV int32_t afw_arm64_exec(uint64_t fn_addr,
                            const uint64_t xargs[8], const double dargs[8],
                            afw_arm64_jni_cb jni_cb, void *jni_ud,
                            uint64_t *x0_out, double *d0_out);

/* Raw AAPCS64 scalar/vector register transport, for descriptor-driven JNI
 * bridges. Registers contain exact bits, not converted double values.
 * The caller classifies arguments and packs stack arguments according to
 * AAPCS64; stack_bytes must be a multiple of 8 and <= 64 KiB.
 * Callback frame pointers are valid only during the callback. stack_bytes
 * is the number of readable bytes to the end of the engine-owned stack,
 * NOT the number of arguments. Callback returns nonzero to abort execution.
 * Results are zero-initialized before the callback and copied into X0/X1
 * and V0..V3 on success. This API does not itself validate JNI descriptors,
 * resolve object references, or implement a JavaVM. */
typedef struct {
    uint64_t x[8];
    uint64_t v[8][2];
    const void *stack;
    size_t stack_bytes;
} afw_arm64_call_args;

typedef struct {
    uint64_t x[2];
    uint64_t v[4][2];
} afw_arm64_call_result;

typedef int32_t (SYSV *afw_arm64_jni_raw_cb)(
    int32_t slot, const afw_arm64_call_args *frame,
    afw_arm64_call_result *result, void *user_data);

/* With a non-null raw JNI callback, X0 normally receives the temporary
 * guest JNIEnv. Set args.x[0] to this reserved entry selector to receive
 * the stable guest JavaVM instead (JNI_OnLoad-style entry). The guest VM
 * currently implements GetEnv on the calling, already-attached thread;
 * it does not create/detach threads or destroy the host VM. Never retain
 * the temporary guest JNIEnv across executions. */
#define AFW_ARM64_RAW_VM_ENTRY UINT64_C(0xffff300000000001)

// Internal raw callback selectors for libjnigraphics host calls.
// Distinct from the real JNIEnv table (slots 0..255).
#define AFW_ARM64_BITMAP_GET_INFO  256
#define AFW_ARM64_BITMAP_LOCK      257
#define AFW_ARM64_BITMAP_UNLOCK    258


SYSV int32_t afw_arm64_exec_raw(uint64_t fn_addr,
                                const afw_arm64_call_args *args,
                                afw_arm64_jni_raw_cb jni_cb, void *jni_ud,
                                afw_arm64_call_result *result);

/* Pack a regular JNI method (not CriticalNative) from its JVM descriptor.
 * values contains one raw uint64_t per Java argument, with F/D represented
 * by IEEE bits and references by opaque handles. X0 is reserved for JNIEnv
 * (installed by exec_raw's callback), X1 receives receiver_or_class.
 * Narrow primitives use their low bits; F uses the low 32 bits.
 * spill is caller-owned storage of spill_slots eight-byte slots, kept alive
 * through execution. No output or spill writes on error. return_kind is
 * V/Z/B/C/S/I/J/F/D/L, with arrays normalized to L. Buffers must not overlap.
 * This handles ordinary, nonvariadic scalar JNI calls, not Call*MethodV,
 * Java object validation, or automatic native registration. */
SYSV int32_t afw_arm64_pack_jni_args(const char *descriptor,
                                     uint64_t receiver_or_class,
                                     const uint64_t *values, size_t value_count,
                                     uint64_t *spill, size_t spill_slots,
                                     afw_arm64_call_args *out, char *return_kind);

/* Enable/disable the ARM64->x86_64 JIT (1=enabled [default], 0=interpreter only)
 * and query JIT counters (blocks, jit_insns, interp_insns, cache_used, cache_cap). */
SYSV void afw_arm64_set_jit(int32_t enabled);
SYSV void afw_arm64_get_stats(uint64_t *blocks_out, uint64_t *jit_insns_out,
                              uint64_t *interp_insns_out, uint32_t *cache_used_out,
                              uint32_t *cache_cap_out);

#endif
