/*
 * arm64_cpu.h - Shared internal AArch64 CPU state layout used by both the
 * ARMv8-A interpreter (src/arm64_emu.c) and the ARM64->x86_64 dynamic binary
 * translator (src/arm64_jit.c).
 */
#ifndef AFW_ARM64_CPU_H
#define AFW_ARM64_CPU_H

#include <stddef.h>
#include <stdint.h>

typedef struct {
    uint64_t x[31];       /* x0..x30 (x30 = LR) */
    uint64_t sp;          /* stack pointer */
    uint64_t pc;          /* guest program counter */
    int32_t  N;           /* Negative flag (0 or 1) */
    int32_t  Z;           /* Zero flag (0 or 1) */
    int32_t  C;           /* Carry flag (0 or 1) */
    int32_t  V;           /* Overflow flag (0 or 1) */
    uint64_t tpidr;       /* TPIDR_EL0 thread pointer */
    union {
        uint64_t u[2];
        double   d[2];
        float    s[4];
        uint8_t  b[16];
    } v[32];              /* v0..v31 128-bit FP/NEON registers */
} afw_arm64_cpu;

#endif
