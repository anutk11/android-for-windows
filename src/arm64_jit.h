/*
 * arm64_jit.h - Lightweight, low-RAM, W^X-enforced ARM64 (AArch64) to x86_64
 * Dynamic Binary Translator (JIT) for Android-for-Windows.
 *
 * Uses a fixed 2 MB code cache allocated via platform.h (Rule 8 compliant:
 * zero direct Win32 calls). Translates hot AArch64 basic blocks and tight
 * loops directly into native x86_64 + SSE2 instructions.
 */
#ifndef AFW_ARM64_JIT_H
#define AFW_ARM64_JIT_H

#include <stdint.h>
#include "arm64_cpu.h"
#include "platform.h"

/* Translated block entry point: receives SysV rdi = cpu, returns guest insns executed. */
typedef SYSV uint32_t (*afw_arm64_jit_block_fn)(afw_arm64_cpu *cpu);

typedef struct {
    uint64_t blocks_compiled;
    uint64_t jit_insns_executed;
    uint64_t interp_insns_executed;
    uint64_t cache_flushes;
    uint32_t cache_used_bytes;
    uint32_t cache_cap_bytes;
    int32_t  enabled;
} afw_arm64_jit_stats;

/* Enable or disable the JIT translator (1 = enabled by default, 0 = pure interpreter). */
void afw_arm64_jit_set_enabled(int enabled);

/* Execute one translated x86_64 block (or tight loop) starting at cpu->pc
 * while holding the W^X read lock. Compiles and caches the block on first hit.
 * Returns number of guest AArch64 instructions executed (> 0), or 0 if JIT is
 * disabled or the instruction at cpu->pc requires the interpreter fallback. */
uint32_t afw_arm64_jit_exec_block(afw_arm64_cpu *cpu);

/* Flush all translated blocks (called on library unload or code invalidation). */
void afw_arm64_jit_flush_all(void);

/* Record interpreter fallback steps and retrieve current JIT telemetry. */
void afw_arm64_jit_record_exec(uint64_t jit_insns, uint64_t interp_insns);
void afw_arm64_jit_get_stats(afw_arm64_jit_stats *out);

#endif
