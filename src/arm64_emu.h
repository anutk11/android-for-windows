/*
 * arm64_emu.h - In-process ARM64 (AArch64 / arm64-v8a) ELF64 loader and
 * user-mode ARMv8-A CPU interpreter for running ARM64 Android native
 * libraries (lib/arm64-v8a/ .so) directly on x86_64 Windows without a VM.
 */
#ifndef AFW_ARM64_EMU_H
#define AFW_ARM64_EMU_H

#include <stddef.h>
#include <stdint.h>
#include "platform.h"

/* Callback invoked when emulated ARM64 code calls a JNIEnv function-table slot. */
typedef uint64_t (SYSV *afw_arm64_jni_cb)(int32_t slot, const uint64_t *xargs,
                                          const double *dargs, void *user_data);

/* Load an ARM64 (EM_AARCH64) ELF64 shared library from disk.
 * Returns positive handle (> 0) on success, or negative error code. */
SYSV int32_t afw_arm64_load(const char *path);

/* Unload a loaded ARM64 library handle. */
SYSV int32_t afw_arm64_unload(int32_t handle);

/* Find exported symbol address (guest virtual address == host address) or 0. */
SYSV uint64_t afw_arm64_sym(int32_t handle, const char *name);

/* Enumerate exported symbol names matching a prefix (e.g. "Java_").
 * Writes NUL-separated names into out_buf and returns count found. */
SYSV int32_t afw_arm64_list_exports(int32_t handle, const char *prefix,
                                    char *out_buf, int32_t out_cap);

/* Execute an ARM64 function at guest address `fn_addr`.
 * If `jni_cb` is non-NULL, x0 is automatically populated with an emulated
 * AArch64 JNIEnv* whose vtable slots dispatch to `jni_cb`.
 * Returns 0 on normal RET, or negative error code on fault/unsupported insn. */
SYSV int32_t afw_arm64_exec(uint64_t fn_addr,
                            const uint64_t xargs[8], const double dargs[8],
                            afw_arm64_jni_cb jni_cb, void *jni_ud,
                            uint64_t *x0_out, double *d0_out);

#endif
