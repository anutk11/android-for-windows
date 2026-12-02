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

/* Unload a loaded ARM64 library handle and flush JIT code cache. */
SYSV int32_t afw_arm64_unload(int32_t handle);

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

/* Enable/disable the ARM64->x86_64 JIT (1=enabled [default], 0=interpreter only)
 * and query JIT counters (blocks, jit_insns, interp_insns, cache_used, cache_cap). */
SYSV void afw_arm64_set_jit(int32_t enabled);
SYSV void afw_arm64_get_stats(uint64_t *blocks_out, uint64_t *jit_insns_out,
                              uint64_t *interp_insns_out, uint32_t *cache_used_out,
                              uint32_t *cache_cap_out);

#endif
