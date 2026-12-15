/*
 * arm64_jit.c - Lightweight, low-RAM, W^X-enforced ARM64 (AArch64 / arm64-v8a)
 * to x86_64 Dynamic Binary Translator (JIT) for Android-for-Windows.
 *
 * Design:
 * - Fixed 2 MB code cache allocated via afw_mem_alloc() (platform.h, Rule 8).
 * - Strict W^X discipline: RW while emitting, RX + icache flush before execution,
 *   protected by afw_libs_rdlock / afw_libs_wrlock (zero concurrent W+X).
 * - Translates hot AArch64 basic blocks & tight self-loops directly to native
 *   x86_64 + SSE2 instructions operating on afw_arm64_cpu (SysV rdi -> rbp).
 * - Any instruction outside the JIT fast-path cleanly exits to the full ARMv8-A
 *   interpreter in src/arm64_emu.c, which executes that instruction and resumes.
 */
#include "arm64_jit.h"

#include <math.h>
#include <stddef.h>
#include <stdint.h>
#include <string.h>

#define JIT_SLAB_SIZE      (2u * 1024u * 1024u) /* 2 MB fixed low-RAM code cache */
#define JIT_HASH_BUCKETS   2048u                /* power-of-2 direct-mapped table */
#define JIT_MAX_BLOCK_INSN 64
#define JIT_MAX_BLOCK_BYTES 8192u
#define JIT_LOOP_BUDGET    4096u

/* Struct offsets inside afw_arm64_cpu */
#define OFF_X(r)   ((int32_t)(offsetof(afw_arm64_cpu, x) + (size_t)(r) * 8u))
#define OFF_SP     ((int32_t)offsetof(afw_arm64_cpu, sp))
#define OFF_PC     ((int32_t)offsetof(afw_arm64_cpu, pc))
#define OFF_N      ((int32_t)offsetof(afw_arm64_cpu, N))
#define OFF_Z      ((int32_t)offsetof(afw_arm64_cpu, Z))
#define OFF_C      ((int32_t)offsetof(afw_arm64_cpu, C))
#define OFF_V      ((int32_t)offsetof(afw_arm64_cpu, V))
#define OFF_VREG(r) ((int32_t)(offsetof(afw_arm64_cpu, v) + (size_t)(r) * 16u))

typedef struct {
    uint64_t guest_pc;
    afw_arm64_jit_block_fn fn;
    const uint8_t *source; /* immutable copy inside the bounded RX slab */
    uint32_t source_len;
} jit_slot;

static uint8_t  *g_slab = NULL;
static uint32_t  g_slab_used = 0;
static jit_slot  g_cache[JIT_HASH_BUCKETS];
static int32_t   g_jit_enabled = 1;
static afw_arm64_jit_stats g_stats;

/* Sentinel addresses (must match arm64_emu.c) */
#define ARM64_SENTINEL_MIN 0xFFFF000000000000ULL

static uint32_t pc_hash(uint64_t pc) {
    uint64_t h = (pc >> 2) * 0x9E3779B97F4A7C15ULL;
    return (uint32_t)((h >> 32) & (JIT_HASH_BUCKETS - 1u));
}

static int64_t jit_sext(uint64_t val, int bits) {
    uint64_t sh = (uint64_t)(64 - bits);
    return (int64_t)(val << sh) >> sh;
}

/* ========================================================================= */
/* Minimal x86_64 + SSE2 Machine-Code Emitter                                */
/* ========================================================================= */

typedef struct {
    uint8_t *base;
    uint32_t pos;
    uint32_t cap;
    int      oom;
} x64_buf;

static void e8(x64_buf *b, uint8_t v) {
    if (b->pos + 1u > b->cap) { b->oom = 1; return; }
    b->base[b->pos++] = v;
}
static void e32(x64_buf *b, uint32_t v) {
    if (b->pos + 4u > b->cap) { b->oom = 1; return; }
    memcpy(b->base + b->pos, &v, 4);
    b->pos += 4u;
}
static void e64(x64_buf *b, uint64_t v) {
    if (b->pos + 8u > b->cap) { b->oom = 1; return; }
    memcpy(b->base + b->pos, &v, 8);
    b->pos += 8u;
}

/* x86_64 register indices: 0=rax, 1=rcx, 2=rdx, 8=r8, 9=r9, 10=r10, 11=r11 */
static void e_mov_r64_imm64(x64_buf *b, int reg, uint64_t imm) {
    if (imm == 0) {
        if (reg >= 8) e8(b, 0x45);
        e8(b, 0x31);
        e8(b, (uint8_t)(0xC0 | ((reg & 7) << 3) | (reg & 7)));
        return;
    }
    if (imm <= 0xFFFFFFFFULL) {
        if (reg >= 8) e8(b, 0x41);
        e8(b, (uint8_t)(0xB8 + (reg & 7)));
        e32(b, (uint32_t)imm);
        return;
    }
    e8(b, reg >= 8 ? 0x49 : 0x48);
    e8(b, (uint8_t)(0xB8 + (reg & 7)));
    e64(b, imm);
}

static void e_load_m64(x64_buf *b, int reg, int32_t disp) {
    e8(b, reg >= 8 ? 0x4C : 0x48);
    e8(b, 0x8B);
    e8(b, (uint8_t)(0x85 | ((reg & 7) << 3)));
    e32(b, (uint32_t)disp);
}

static void e_load_m32(x64_buf *b, int reg, int32_t disp) {
    if (reg >= 8) e8(b, 0x44);
    e8(b, 0x8B);
    e8(b, (uint8_t)(0x85 | ((reg & 7) << 3)));
    e32(b, (uint32_t)disp);
}

static void e_store_m64(x64_buf *b, int32_t disp, int reg) {
    e8(b, reg >= 8 ? 0x4C : 0x48);
    e8(b, 0x89);
    e8(b, (uint8_t)(0x85 | ((reg & 7) << 3)));
    e32(b, (uint32_t)disp);
}

static void e_store_m32(x64_buf *b, int32_t disp, int reg) {
    if (reg >= 8) e8(b, 0x44);
    e8(b, 0x89);
    e8(b, (uint8_t)(0x85 | ((reg & 7) << 3)));
    e32(b, (uint32_t)disp);
}

/* Hot guest-register cache mapping:
 * X0 -> rbx(3), X1 -> r12(12), X2 -> r13(13), X3 -> r14(14), SP -> r15(15).
 * Loaded once in block prologue and flushed once in block epilogue. */
static int cached_host_reg(int greg, int is_sp) {
    if (greg == 0) return 3;   /* rbx */
    if (greg == 1) return 12;  /* r12 */
    if (greg == 2) return 13;  /* r13 */
    if (greg == 3) return 14;  /* r14 */
    if (greg == 31 && is_sp) return 15; /* r15 */
    return -1;
}

static void e_mov_r_r(x64_buf *b, int dst, int src, int sf) {
    uint8_t rex = (sf ? 0x48 : 0x40) | (src >= 8 ? 4 : 0) | (dst >= 8 ? 1 : 0);
    if (rex != 0x40) e8(b, rex);
    e8(b, 0x89); /* mov r/m, r */
    e8(b, (uint8_t)(0xC0 | ((src & 7) << 3) | (dst & 7)));
}

/* Load guest register (31 = XZR or SP) into host scratch register `hreg`. */
static void e_load_guest(x64_buf *b, int hreg, int greg, int sf, int is_sp) {
    int creg;
    if (greg == 31 && !is_sp) {
        e_mov_r64_imm64(b, hreg, 0);
        return;
    }
    creg = cached_host_reg(greg, is_sp);
    if (creg >= 0) {
        e_mov_r_r(b, hreg, creg, sf);
        return;
    }
    {
        int32_t off = (greg == 31) ? OFF_SP : OFF_X(greg);
        if (sf) e_load_m64(b, hreg, off);
        else    e_load_m32(b, hreg, off);
    }
}

/* Store host register `hreg` into guest register (31 = discard or SP). */
static void e_store_guest(x64_buf *b, int greg, int hreg, int sf, int is_sp) {
    int creg;
    if (greg == 31 && !is_sp) return;
    creg = cached_host_reg(greg, is_sp);
    if (creg >= 0) {
        /* 32-bit mov automatically zero-extends into 64-bit destination register on x86_64 */
        e_mov_r_r(b, creg, hreg, sf);
        return;
    }
    {
        int32_t off = (greg == 31) ? OFF_SP : OFF_X(greg);
        if (!sf) {
            /* Zero-extend 32-bit result to 64-bit guest register: mov hreg32, hreg32 */
            if (hreg >= 8) e8(b, 0x45);
            e8(b, 0x89);
            e8(b, (uint8_t)(0xC0 | ((hreg & 7) << 3) | (hreg & 7)));
        }
        e_store_m64(b, off, hreg);
    }
}

/* Emit shift on host register `reg` (only rax/rcx/rdx/r8/r9) by constant `amt`. */
static void e_shift_imm(x64_buf *b, int reg, int stype, int amt, int sf) {
    int mask = sf ? 63 : 31;
    amt &= mask;
    if (amt == 0) {
        if (!sf) {
            if (reg >= 8) e8(b, 0x45);
            e8(b, 0x89);
            e8(b, (uint8_t)(0xC0 | ((reg & 7) << 3) | (reg & 7)));
        }
        return;
    }
    uint8_t ext = (stype == 0) ? 4 : (stype == 1) ? 5 : (stype == 2) ? 7 : 1; /* shl/shr/sar/ror */
    uint8_t rex = (sf ? 0x48 : 0x40) | (reg >= 8 ? 1 : 0);
    if (rex != 0x40) e8(b, rex);
    e8(b, 0xC1);
    e8(b, (uint8_t)(0xC0 | (ext << 3) | (reg & 7)));
    e8(b, (uint8_t)amt);
}

/* Emit N, Z, C, V capture into cpu->N/Z/C/V immediately after x86 add/sub.
 * Uses edx as scratch; preserves rax and EFLAGS across all 4 setcc stores. */
static void e_capture_addsub_flags(x64_buf *b, int is_sub) {
    /* sets dl; movzx edx, dl; mov [rbp+OFF_N], edx */
    e8(b, 0x0F); e8(b, 0x98); e8(b, 0xC2);
    e8(b, 0x0F); e8(b, 0xB6); e8(b, 0xD2);
    e_store_m32(b, OFF_N, 2);
    /* sete dl -> OFF_Z */
    e8(b, 0x0F); e8(b, 0x94); e8(b, 0xC2);
    e8(b, 0x0F); e8(b, 0xB6); e8(b, 0xD2);
    e_store_m32(b, OFF_Z, 2);
    /* ARM64 C: setc for ADD, setnc (!borrow) for SUB -> OFF_C */
    e8(b, 0x0F); e8(b, is_sub ? 0x93 : 0x92); e8(b, 0xC2);
    e8(b, 0x0F); e8(b, 0xB6); e8(b, 0xD2);
    e_store_m32(b, OFF_C, 2);
    /* seto dl -> OFF_V */
    e8(b, 0x0F); e8(b, 0x90); e8(b, 0xC2);
    e8(b, 0x0F); e8(b, 0xB6); e8(b, 0xD2);
    e_store_m32(b, OFF_V, 2);
}

/* Emit N, Z, C=0, V=0 capture immediately after x86 logical ANDS/TST. */
static void e_capture_logic_flags(x64_buf *b) {
    e8(b, 0x0F); e8(b, 0x98); e8(b, 0xC2); /* sets dl */
    e8(b, 0x0F); e8(b, 0xB6); e8(b, 0xD2);
    e_store_m32(b, OFF_N, 2);
    e8(b, 0x0F); e8(b, 0x94); e8(b, 0xC2); /* sete dl */
    e8(b, 0x0F); e8(b, 0xB6); e8(b, 0xD2);
    e_store_m32(b, OFF_Z, 2);
    e_mov_r64_imm64(b, 2, 0);
    e_store_m32(b, OFF_C, 2);
    e_store_m32(b, OFF_V, 2);
}

/* Evaluate AArch64 condition code `cond` (0..15) into eax (0 or 1). Clobbers edx. */
static void e_eval_cond(x64_buf *b, int cond) {
    switch (cond >> 1) {
    case 0: e_load_m32(b, 0, OFF_Z); break;
    case 1: e_load_m32(b, 0, OFF_C); break;
    case 2: e_load_m32(b, 0, OFF_N); break;
    case 3: e_load_m32(b, 0, OFF_V); break;
    case 4: /* C && !Z */
        e_load_m32(b, 0, OFF_C);
        e_load_m32(b, 2, OFF_Z);
        e8(b, 0x83); e8(b, 0xF2); e8(b, 0x01); /* xor edx, 1 */
        e8(b, 0x21); e8(b, 0xD0);             /* and eax, edx */
        break;
    case 5: /* N == V */
        e_load_m32(b, 0, OFF_N);
        e_load_m32(b, 2, OFF_V);
        e8(b, 0x31); e8(b, 0xD0);             /* xor eax, edx */
        e8(b, 0x83); e8(b, 0xF0); e8(b, 0x01); /* xor eax, 1 */
        break;
    case 6: /* (N == V) && !Z */
        e_load_m32(b, 0, OFF_N);
        e_load_m32(b, 2, OFF_V);
        e8(b, 0x31); e8(b, 0xD0);             /* xor eax, edx */
        e_load_m32(b, 2, OFF_Z);
        e8(b, 0x09); e8(b, 0xD0);             /* or eax, edx */
        e8(b, 0x83); e8(b, 0xF0); e8(b, 0x01); /* xor eax, 1 */
        break;
    default:
        e_mov_r64_imm64(b, 0, 1);
        break;
    }
    if ((cond & 1) && cond != 15) {
        e8(b, 0x83); e8(b, 0xF0); e8(b, 0x01); /* xor eax, 1 */
    }
}

/* Flush cached hot registers (X0..X3, SP) back to afw_arm64_cpu and restore callee-saved regs. */
static void e_epilogue_flush_and_ret(x64_buf *b) {
    e_store_m64(b, OFF_X(0), 3);  /* rbx -> X0 */
    e_store_m64(b, OFF_X(1), 12); /* r12 -> X1 */
    e_store_m64(b, OFF_X(2), 13); /* r13 -> X2 */
    e_store_m64(b, OFF_X(3), 14); /* r14 -> X3 */
    e_store_m64(b, OFF_SP,   15); /* r15 -> SP */
    e8(b, 0x44); e8(b, 0x89); e8(b, 0xD0); /* mov eax, r10d */
    e8(b, 0x41); e8(b, 0x5F); /* pop r15 */
    e8(b, 0x41); e8(b, 0x5E); /* pop r14 */
    e8(b, 0x41); e8(b, 0x5D); /* pop r13 */
    e8(b, 0x41); e8(b, 0x5C); /* pop r12 */
    e8(b, 0x5B);              /* pop rbx */
    e8(b, 0x5D);              /* pop rbp */
    e8(b, 0xC3);              /* ret */
}

/* Epilogue: store constant next_pc into cpu->pc, flush cached regs, return r10d. */
static void e_exit_const(x64_buf *b, uint64_t next_pc) {
    e_mov_r64_imm64(b, 0, next_pc);
    e_store_m64(b, OFF_PC, 0);
    e_epilogue_flush_and_ret(b);
}

/* Epilogue: store rax (dynamic next_pc) into cpu->pc, flush cached regs, return r10d. */
static void e_exit_rax(x64_buf *b) {
    e_store_m64(b, OFF_PC, 0);
    e_epilogue_flush_and_ret(b);
}

/* Emit bounded back-edge jump to host offset `target_off` when guest branch loops inside block. */
static void e_emit_backedge(x64_buf *b, uint32_t target_off, uint64_t target_pc) {
    uint32_t jz_patch;
    int32_t rel;
    /* dec r11d; jz budget_exhausted */
    e8(b, 0x41); e8(b, 0xFF); e8(b, 0xCB);
    e8(b, 0x0F); e8(b, 0x84);
    jz_patch = b->pos;
    e32(b, 0);
    /* jmp target_off */
    e8(b, 0xE9);
    rel = (int32_t)target_off - (int32_t)(b->pos + 4u);
    e32(b, (uint32_t)rel);
    /* budget_exhausted: exit cleanly with cpu->pc = target_pc */
    {
        int32_t jz_rel = (int32_t)b->pos - (int32_t)(jz_patch + 4u);
        if (!b->oom) memcpy(b->base + jz_patch, &jz_rel, 4);
    }
    e_exit_const(b, target_pc);
}

/* Emit SSE2 scalar FP load/store from [rbp + OFF_VREG(vreg)] into xmm0 or xmm1. */
static void e_load_xmm(x64_buf *b, int xmm, int vreg, int is_double) {
    e8(b, is_double ? 0xF2 : 0xF3);
    e8(b, 0x0F); e8(b, 0x10);
    e8(b, (uint8_t)(0x85 | ((xmm & 7) << 3)));
    e32(b, (uint32_t)OFF_VREG(vreg));
}
static void e_store_xmm(x64_buf *b, int vreg, int xmm, int is_double) {
    /* AArch64 requires scalar Sd writes to zero bits [127:32] and Dd writes to zero [127:64]. */
    e_mov_r64_imm64(b, 2, 0);
    e_store_m64(b, OFF_VREG(vreg) + 8, 2);
    if (!is_double) e_store_m64(b, OFF_VREG(vreg), 2);
    e8(b, is_double ? 0xF2 : 0xF3);
    e8(b, 0x0F); e8(b, 0x11);
    e8(b, (uint8_t)(0x85 | ((xmm & 7) << 3)));
    e32(b, (uint32_t)OFF_VREG(vreg));
}

/* ========================================================================= */
/* AArch64 Basic-Block Translator                                            */
/* ========================================================================= */


/* SSE2 multiply followed by add/subtract is NOT a fused operation. Use a
 * native C helper (which works on SSE2-only hosts too) instead of emitting
 * a numerically different instruction or requiring AVX/FMA3 support.
 * No integer guest state is read: X0..X3 and SP may be cached in the block. */
static SYSV void jit_fused_vector(afw_arm64_cpu *cpu, uint32_t insn) {
    unsigned size = (insn >> 22) & 3u, rm = (insn >> 16) & 31u;
    unsigned rn = (insn >> 5) & 31u, rd = insn & 31u;
    int sub = (int)(size >> 1);
    uint8_t out[16];
    if (size & 1u) {
        for (unsigned i = 0; i < 2; ++i) {
            double a = cpu->v[rn].d[i], b = cpu->v[rm].d[i];
            double value = fma(sub ? -a : a, b, cpu->v[rd].d[i]);
            memcpy(out + i * 8u, &value, 8);
        }
    } else {
        for (unsigned i = 0; i < 4; ++i) {
            float a = cpu->v[rn].s[i], b = cpu->v[rm].s[i];
            float value = fmaf(sub ? -a : a, b, cpu->v[rd].s[i]);
            memcpy(out + i * 4u, &value, 4);
        }
    }
    memcpy(cpu->v[rd].b, out, sizeof out);
}

/* Return codes for single-instruction translation */
#define TR_OK       1   /* translated, continue block */
#define TR_TERM     2   /* translated block terminator (already emitted exit/backedge) */
#define TR_FALLBACK 0   /* unsupported by JIT fast-path; stop before this insn */

static int translate_insn(x64_buf *b, uint64_t pc, uint32_t insn,
                          uint64_t block_start_pc, const uint32_t *insn_host_off, int k) {
    /* Helper lambda-like macro: count this executed guest instruction (inc r10d) */
#define EMIT_INC_STEP() do { e8(b, 0x41); e8(b, 0xFF); e8(b, 0xC2); } while (0)

    /* 1. Unconditional branch B / BL */
    if ((insn & 0x7C000000u) == 0x14000000u) {
        int is_bl = (int)(insn >> 31);
        int64_t off = jit_sext(insn & 0x03FFFFFFu, 26) * 4;
        uint64_t tgt = (uint64_t)((int64_t)pc + off);
        EMIT_INC_STEP();
        if (is_bl) {
            e_mov_r64_imm64(b, 0, pc + 4);
            e_store_m64(b, OFF_X(30), 0);
            e_exit_const(b, tgt);
            return TR_TERM;
        }
        /* Direct tight-loop back-edge inside this translated block */
        if (tgt >= block_start_pc && tgt <= pc && ((tgt - block_start_pc) & 3ULL) == 0) {
            int tidx = (int)((tgt - block_start_pc) / 4ULL);
            if (tidx >= 0 && tidx <= k) {
                e_emit_backedge(b, insn_host_off[tidx], tgt);
                return TR_TERM;
            }
        }
        e_exit_const(b, tgt);
        return TR_TERM;
    }

    /* 2. B.cond */
    if ((insn & 0xFF000010u) == 0x54000000u) {
        int cond = (int)(insn & 0xFu);
        int64_t off = jit_sext((insn >> 5) & 0x7FFFFu, 19) * 4;
        uint64_t tgt = (uint64_t)((int64_t)pc + off);
        uint32_t skip_patch;
        EMIT_INC_STEP();
        e_eval_cond(b, cond);
        /* test eax, eax; jz not_taken */
        e8(b, 0x85); e8(b, 0xC0);
        e8(b, 0x0F); e8(b, 0x84);
        skip_patch = b->pos;
        e32(b, 0);
        if (tgt >= block_start_pc && tgt <= pc && ((tgt - block_start_pc) & 3ULL) == 0) {
            int tidx = (int)((tgt - block_start_pc) / 4ULL);
            if (tidx >= 0 && tidx <= k) {
                e_emit_backedge(b, insn_host_off[tidx], tgt);
            } else {
                e_exit_const(b, tgt);
            }
        } else {
            e_exit_const(b, tgt);
        }
        {
            int32_t rel = (int32_t)b->pos - (int32_t)(skip_patch + 4u);
            if (!b->oom) memcpy(b->base + skip_patch, &rel, 4);
        }
        /* Fallthrough continues inside block (enables tight loops with conditional exit!) */
        return TR_OK;
    }

    /* 3. CBZ / CBNZ */
    if ((insn & 0x7E000000u) == 0x34000000u) {
        int sf = (int)(insn >> 31);
        int nz = (int)((insn >> 24) & 1u);
        int rt = (int)(insn & 31u);
        int64_t off = jit_sext((insn >> 5) & 0x7FFFFu, 19) * 4;
        uint64_t tgt = (uint64_t)((int64_t)pc + off);
        uint32_t skip_patch;
        EMIT_INC_STEP();
        e_load_guest(b, 0, rt, sf, 0);
        /* test rax, rax (or eax, eax) */
        if (sf) e8(b, 0x48);
        e8(b, 0x85); e8(b, 0xC0);
        /* Skip taken path if condition fails: for CBZ skip if NZ (0x85), for CBNZ skip if Z (0x84) */
        e8(b, 0x0F); e8(b, nz ? 0x84 : 0x85);
        skip_patch = b->pos;
        e32(b, 0);
        if (tgt >= block_start_pc && tgt <= pc && ((tgt - block_start_pc) & 3ULL) == 0) {
            int tidx = (int)((tgt - block_start_pc) / 4ULL);
            if (tidx >= 0 && tidx <= k) {
                e_emit_backedge(b, insn_host_off[tidx], tgt);
            } else {
                e_exit_const(b, tgt);
            }
        } else {
            e_exit_const(b, tgt);
        }
        {
            int32_t rel = (int32_t)b->pos - (int32_t)(skip_patch + 4u);
            if (!b->oom) memcpy(b->base + skip_patch, &rel, 4);
        }
        return TR_OK;
    }

    /* 4. BR / BLR / RET */
    if ((insn & 0xFF9FFC1Fu) == 0xD61F0000u) {
        int op = (int)((insn >> 21) & 3u);
        int rn = (int)((insn >> 5) & 31u);
        if (op <= 2) {
            EMIT_INC_STEP();
            e_load_guest(b, 0, rn, 1, 0);
            if (op == 1) { /* BLR: save x30 = pc + 4 after reading rn (in case rn == x30) */
                e_mov_r64_imm64(b, 1, pc + 4);
                e_store_m64(b, OFF_X(30), 1);
            }
            e_exit_rax(b);
            return TR_TERM;
        }
    }

    /* 5. ADR / ADRP (compile-time folded!) */
    if ((insn & 0x1F000000u) == 0x10000000u) {
        int is_adrp = (int)(insn >> 31);
        int rd = (int)(insn & 31u);
        int64_t imm = jit_sext((((insn >> 5) & 0x7FFFFu) << 2) | ((insn >> 29) & 3u), 21);
        uint64_t base = is_adrp ? (pc & ~0xFFFULL) : pc;
        uint64_t val = base + (is_adrp ? ((uint64_t)imm << 12) : (uint64_t)imm);
        EMIT_INC_STEP();
        if (rd != 31) {
            e_mov_r64_imm64(b, 0, val);
            e_store_guest(b, rd, 0, 1, 0);
        }
        return TR_OK;
    }

    /* 6. ADD / ADDS / SUB / SUBS (immediate) */
    if ((insn & 0x1F800000u) == 0x11000000u) {
        int sf = (int)(insn >> 31), sub = (int)((insn >> 30) & 1u), setf = (int)((insn >> 29) & 1u);
        int sh = (int)((insn >> 22) & 1u);
        uint32_t imm = ((insn >> 10) & 0xFFFu) << (sh ? 12 : 0);
        int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
        EMIT_INC_STEP();
        e_load_guest(b, 0, rn, sf, 1);
        e_mov_r64_imm64(b, 1, imm);
        if (sf) e8(b, 0x48);
        e8(b, sub ? 0x29 : 0x01); /* sub/add rax, rcx (or eax, ecx) */
        e8(b, 0xC8);
        if (setf) e_capture_addsub_flags(b, sub);
        e_store_guest(b, rd, 0, sf, !setf);
        return TR_OK;
    }

    /* 7. MOVN / MOVZ / MOVK */
    if ((insn & 0x1F800000u) == 0x12800000u) {
        int sf = (int)(insn >> 31), opc = (int)((insn >> 29) & 3u);
        int hw = (int)((insn >> 21) & 3u), rd = (int)(insn & 31u);
        if ((sf || hw < 2) && (opc == 0 || opc == 2 || opc == 3)) {
            uint64_t imm16 = (insn >> 5) & 0xFFFFu;
            uint64_t shifted = imm16 << (hw * 16);
            EMIT_INC_STEP();
            if (rd != 31) {
                if (opc == 2) {
                    e_mov_r64_imm64(b, 0, sf ? shifted : (shifted & 0xFFFFFFFFULL));
                    e_store_guest(b, rd, 0, 1, 0);
                } else if (opc == 0) {
                    uint64_t v = ~shifted;
                    e_mov_r64_imm64(b, 0, sf ? v : (v & 0xFFFFFFFFULL));
                    e_store_guest(b, rd, 0, 1, 0);
                } else {
                    uint64_t clr = ~(0xFFFFULL << (hw * 16));
                    e_load_guest(b, 0, rd, sf, 0);
                    e_mov_r64_imm64(b, 1, sf ? clr : (clr & 0xFFFFFFFFULL));
                    e8(b, 0x48); e8(b, 0x21); e8(b, 0xC8); /* and rax, rcx */
                    if (shifted) {
                        e_mov_r64_imm64(b, 1, shifted);
                        e8(b, 0x48); e8(b, 0x09); e8(b, 0xC8); /* or rax, rcx */
                    }
                    e_store_guest(b, rd, 0, sf, 0);
                }
            }
            return TR_OK;
        }
    }

    /* 8. ADD / ADDS / SUB / SUBS (shifted register) */
    if ((insn & 0x1F200000u) == 0x0B000000u) {
        int sf = (int)(insn >> 31), sub = (int)((insn >> 30) & 1u), setf = (int)((insn >> 29) & 1u);
        int stype = (int)((insn >> 22) & 3u), rm = (int)((insn >> 16) & 31u);
        int imm6 = (int)((insn >> 10) & 0x3Fu), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
        if (stype < 3 && (sf || imm6 < 32)) {
            EMIT_INC_STEP();
            e_load_guest(b, 0, rn, sf, 0);
            e_load_guest(b, 1, rm, sf, 0);
            if (imm6) e_shift_imm(b, 1, stype, imm6, sf);
            if (sf) e8(b, 0x48);
            e8(b, sub ? 0x29 : 0x01); /* sub/add rax, rcx */
            e8(b, 0xC8);
            if (setf) e_capture_addsub_flags(b, sub);
            e_store_guest(b, rd, 0, sf, 0);
            return TR_OK;
        }
    }

    /* 9. Logical shifted register (AND/BIC/ORR/ORN/EOR/EON/ANDS/BICS + MOV Rd, Rm) */
    if ((insn & 0x1F000000u) == 0x0A000000u) {
        int sf = (int)(insn >> 31), opc = (int)((insn >> 29) & 3u), stype = (int)((insn >> 22) & 3u);
        int N = (int)((insn >> 21) & 1u), rm = (int)((insn >> 16) & 31u);
        int imm6 = (int)((insn >> 10) & 0x3Fu), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
        if (sf || imm6 < 32) {
            EMIT_INC_STEP();
            /* Fast-path MOV Rd, Rm (ORR Rd, XZR, Rm, LSL #0) */
            if (opc == 1 && !N && rn == 31 && imm6 == 0) {
                e_load_guest(b, 0, rm, sf, 0);
                e_store_guest(b, rd, 0, sf, 0);
                return TR_OK;
            }
            e_load_guest(b, 0, rn, sf, 0);
            e_load_guest(b, 1, rm, sf, 0);
            if (imm6) e_shift_imm(b, 1, stype, imm6, sf);
            if (N) {
                if (sf) e8(b, 0x48);
                e8(b, 0xF7); e8(b, 0xD1); /* not rcx / ecx */
            }
            if (sf) e8(b, 0x48);
            e8(b, (opc == 0 || opc == 3) ? 0x21 : (opc == 1) ? 0x09 : 0x31); /* and/or/xor rax, rcx */
            e8(b, 0xC8);
            if (opc == 3) e_capture_logic_flags(b);
            e_store_guest(b, rd, 0, sf, 0);
            return TR_OK;
        }
    }

    /* 10. Conditional select (CSEL / CSINC / CSINV / CSNEG) */
    if ((insn & 0x3FE00800u) == 0x1A800000u) {
        int sf = (int)(insn >> 31), op = (int)((insn >> 30) & 1u), op2 = (int)((insn >> 10) & 1u);
        int rm = (int)((insn >> 16) & 31u), cond = (int)((insn >> 12) & 0xFu);
        int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
        uint32_t jz_patch, jmp_patch;
        EMIT_INC_STEP();
        e_eval_cond(b, cond);
        e8(b, 0x85); e8(b, 0xC0); /* test eax, eax */
        e8(b, 0x0F); e8(b, 0x84); /* jz false_branch */
        jz_patch = b->pos; e32(b, 0);
        e_load_guest(b, 0, rn, sf, 0);
        e8(b, 0xE9);              /* jmp done */
        jmp_patch = b->pos; e32(b, 0);
        {
            int32_t r = (int32_t)b->pos - (int32_t)(jz_patch + 4u);
            if (!b->oom) memcpy(b->base + jz_patch, &r, 4);
        }
        e_load_guest(b, 0, rm, sf, 0);
        if (op) {
            if (sf) e8(b, 0x48);
            e8(b, 0xF7); e8(b, 0xD0); /* not rax/eax */
        }
        if (op2) {
            if (sf) e8(b, 0x48);
            e8(b, 0xFF); e8(b, 0xC0); /* inc rax/eax */
        }
        {
            int32_t r = (int32_t)b->pos - (int32_t)(jmp_patch + 4u);
            if (!b->oom) memcpy(b->base + jmp_patch, &r, 4);
        }
        e_store_guest(b, rd, 0, sf, 0);
        return TR_OK;
    }

    /* 11. MUL / MADD / MSUB (3-source op54 == 00, op31 == 000) */
    if ((insn & 0x7FE00000u) == 0x1B000000u) {
        int sf = (int)(insn >> 31), rm = (int)((insn >> 16) & 31u), o0 = (int)((insn >> 15) & 1u);
        int ra = (int)((insn >> 10) & 31u), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
        EMIT_INC_STEP();
        e_load_guest(b, 0, rn, sf, 0);
        e_load_guest(b, 1, rm, sf, 0);
        if (sf) e8(b, 0x48);
        e8(b, 0x0F); e8(b, 0xAF); e8(b, 0xC1); /* imul rax, rcx */
        if (ra != 31 || o0) {
            e_load_guest(b, 2, ra, sf, 0);
            if (o0) {
                /* rdx = rdx - rax; mov rax, rdx */
                if (sf) e8(b, 0x48);
                e8(b, 0x29); e8(b, 0xC2);
                if (sf) e8(b, 0x48);
                e8(b, 0x89); e8(b, 0xD0);
            } else {
                if (sf) e8(b, 0x48);
                e8(b, 0x01); e8(b, 0xD0); /* add rax, rdx */
            }
        }
        e_store_guest(b, rd, 0, sf, 0);
        return TR_OK;
    }

    /* 12. Variable shifts (LSLV / LSRV / ASRV / RORV) */
    if ((insn & 0x7FE0F000u) == 0x1AC02000u) {
        int sf = (int)(insn >> 31), rm = (int)((insn >> 16) & 31u);
        int op2 = (int)((insn >> 10) & 3u), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
        uint8_t ext = (op2 == 0) ? 4 : (op2 == 1) ? 5 : (op2 == 2) ? 7 : 1;
        EMIT_INC_STEP();
        e_load_guest(b, 0, rn, sf, 0);
        e_load_guest(b, 1, rm, sf, 0); /* cl holds shift amount (x86 masks to 5 or 6 bits!) */
        if (sf) e8(b, 0x48);
        e8(b, 0xD3); e8(b, (uint8_t)(0xC0 | (ext << 3) | 0)); /* shl/shr/sar/ror rax/eax, cl */
        e_store_guest(b, rd, 0, sf, 0);
        return TR_OK;
    }

    /* 13. LDP / STP (integer 32-bit & 64-bit, signed offset / pre-index / post-index) */
    if ((insn & 0x3A000000u) == 0x28000000u) {
        int opc = (int)((insn >> 30) & 3u), is_fp = (int)((insn >> 26) & 1u);
        int mode = (int)((insn >> 23) & 3u), load = (int)((insn >> 22) & 1u);
        int64_t imm7 = jit_sext((insn >> 15) & 0x7Fu, 7);
        int rt2 = (int)((insn >> 10) & 31u), rn = (int)((insn >> 5) & 31u), rt = (int)(insn & 31u);
        if (!is_fp && (opc == 0 || opc == 1 || opc == 2) && (mode == 1 || mode == 2 || mode == 3)) {
            int sf = (opc == 2);
            int scale = sf ? 3 : 2;
            int64_t off = (int64_t)((uint64_t)imm7 << scale);
            uint8_t sz = (uint8_t)(1u << scale);
            EMIT_INC_STEP();
            /* r8 = base; rax = effective address */
            e_load_guest(b, 8, rn, 1, 1);
            e8(b, 0x4C); e8(b, 0x89); e8(b, 0xC0); /* mov rax, r8 */
            if (mode != 1 && off != 0) {
                e_mov_r64_imm64(b, 1, (uint64_t)off);
                e8(b, 0x48); e8(b, 0x01); e8(b, 0xC8); /* add rax, rcx */
            }
            if (load) {
                if (opc == 2)      { e8(b, 0x48); e8(b, 0x8B); e8(b, 0x08); } /* mov rcx, [rax] */
                else if (opc == 1) { e8(b, 0x48); e8(b, 0x63); e8(b, 0x08); } /* movsxd rcx, [rax] */
                else               { e8(b, 0x8B); e8(b, 0x08); }              /* mov ecx, [rax] */
                e8(b, 0x48); e8(b, 0x83); e8(b, 0xC0); e8(b, sz);             /* add rax, sz */
                if (opc == 2)      { e8(b, 0x48); e8(b, 0x8B); e8(b, 0x10); } /* mov rdx, [rax] */
                else if (opc == 1) { e8(b, 0x48); e8(b, 0x63); e8(b, 0x10); } /* movsxd rdx, [rax] */
                else               { e8(b, 0x8B); e8(b, 0x10); }              /* mov edx, [rax] */
                if (mode == 1 || mode == 3) {
                    e_mov_r64_imm64(b, 9, (uint64_t)off);
                    e8(b, 0x4D); e8(b, 0x01); e8(b, 0xC8); /* add r8, r9 */
                    e_store_guest(b, rn, 8, 1, 1);
                }
                e_store_guest(b, rt, 1, opc != 0, 0);
                e_store_guest(b, rt2, 2, opc != 0, 0);
            } else {
                e_load_guest(b, 1, rt, sf, 0);
                e_load_guest(b, 2, rt2, sf, 0);
                if (sf) { e8(b, 0x48); e8(b, 0x89); e8(b, 0x08); } /* mov [rax], rcx */
                else    { e8(b, 0x89); e8(b, 0x08); }              /* mov [rax], ecx */
                e8(b, 0x48); e8(b, 0x83); e8(b, 0xC0); e8(b, sz);
                if (sf) { e8(b, 0x48); e8(b, 0x89); e8(b, 0x10); } /* mov [rax], rdx */
                else    { e8(b, 0x89); e8(b, 0x10); }              /* mov [rax], edx */
                if (mode == 1 || mode == 3) {
                    e_mov_r64_imm64(b, 9, (uint64_t)off);
                    e8(b, 0x4D); e8(b, 0x01); e8(b, 0xC8); /* add r8, r9 */
                    e_store_guest(b, rn, 8, 1, 1);
                }
            }
            return TR_OK;
        }
    }

    /* 14. Single-register Load / Store (unsigned imm, unscaled, pre/post index) */
    if ((insn & 0x3B000000u) == 0x39000000u || (insn & 0x3B200000u) == 0x38000000u) {
        int size = (int)((insn >> 30) & 3u), is_fp = (int)((insn >> 26) & 1u);
        int opc = (int)((insn >> 22) & 3u);
        int rn = (int)((insn >> 5) & 31u), rt = (int)(insn & 31u);
        int is_uimm = ((insn & 0x3B000000u) == 0x39000000u);
        int idxm = is_uimm ? 2 : (int)((insn >> 10) & 3u);
        /* Skip 128-bit Q FP loads/stores and unprivileged LDTR/STTR (idxm==2 on non-uimm) */
        if (!is_fp && size == 3 && opc == 2) {
            /* PRFM (prefetch memory hint): architectural NOP */
            EMIT_INC_STEP();
            return TR_OK;
        }
        if ((!is_fp || (opc <= 1 && (size == 2 || size == 3))) && (is_uimm || idxm != 2)) {
            int scale = size;
            int64_t off = is_uimm
                ? (int64_t)(((uint64_t)(insn >> 10) & 0xFFFu) << scale)
                : jit_sext((insn >> 12) & 0x1FFu, 9);
            int wb = (!is_uimm && (idxm == 1 || idxm == 3));
            EMIT_INC_STEP();
            e_load_guest(b, 8, rn, 1, 1); /* r8 = base */
            e8(b, 0x4C); e8(b, 0x89); e8(b, 0xC0); /* mov rax, r8 */
            if ((is_uimm || idxm != 1) && off != 0) {
                e_mov_r64_imm64(b, 1, (uint64_t)off);
                e8(b, 0x48); e8(b, 0x01); e8(b, 0xC8); /* add rax, rcx */
            }
            if (is_fp) {
                int is_double = (size == 3);
                if (opc == 1) { /* LDR S/D */
                    /* Clear upper 64 bits of v[rt] */
                    e_mov_r64_imm64(b, 1, 0);
                    e_store_m64(b, OFF_VREG(rt) + 8, 1);
                    if (!is_double) e_store_m64(b, OFF_VREG(rt), 1);
                    e8(b, is_double ? 0xF2 : 0xF3);
                    e8(b, 0x0F); e8(b, 0x10); e8(b, 0x00); /* movsd/ss xmm0, [rax] */
                    e_store_xmm(b, rt, 0, is_double);
                } else { /* STR S/D */
                    e_load_xmm(b, 0, rt, is_double);
                    e8(b, is_double ? 0xF2 : 0xF3);
                    e8(b, 0x0F); e8(b, 0x11); e8(b, 0x00); /* movsd/ss [rax], xmm0 */
                }
            } else {
                if (opc == 0) { /* STR */
                    e_load_guest(b, 1, rt, size == 3, 0);
                    if (size == 0)      { e8(b, 0x88); e8(b, 0x08); }
                    else if (size == 1) { e8(b, 0x66); e8(b, 0x89); e8(b, 0x08); }
                    else if (size == 2) { e8(b, 0x89); e8(b, 0x08); }
                    else                { e8(b, 0x48); e8(b, 0x89); e8(b, 0x08); }
                } else { /* LDR / LDRS* */
                    int sign = (opc == 2 || opc == 3);
                    int sf = (size == 3) || (opc == 2);
                    if (size == 0) {
                        if (sign) { e8(b, 0x48); e8(b, 0x0F); e8(b, 0xBE); e8(b, 0x08); }
                        else      { e8(b, 0x0F); e8(b, 0xB6); e8(b, 0x08); }
                    } else if (size == 1) {
                        if (sign) { e8(b, 0x48); e8(b, 0x0F); e8(b, 0xBF); e8(b, 0x08); }
                        else      { e8(b, 0x0F); e8(b, 0xB7); e8(b, 0x08); }
                    } else if (size == 2) {
                        if (sign) { e8(b, 0x48); e8(b, 0x63); e8(b, 0x08); }
                        else      { e8(b, 0x8B); e8(b, 0x08); }
                    } else {
                        e8(b, 0x48); e8(b, 0x8B); e8(b, 0x08);
                    }
                    e_store_guest(b, rt, 1, sf, 0);
                }
            }
            if (wb) {
                e_mov_r64_imm64(b, 9, (uint64_t)off);
                e8(b, 0x4D); e8(b, 0x01); e8(b, 0xC8); /* add r8, r9 */
                e_store_guest(b, rn, 8, 1, 1);
            }
            return TR_OK;
        }
    }

    /* 15. Scalar FP 2-source via native SSE2 (FMUL / FDIV / FADD / FSUB) */
    if ((insn & 0xFF200C00u) == 0x1E200800u) {
        int ftype = (int)((insn >> 22) & 3u), rm = (int)((insn >> 16) & 31u);
        int op = (int)((insn >> 12) & 0xFu), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
        if ((ftype == 0 || ftype == 1) && op <= 3) {
            int is_double = (ftype == 1);
            uint8_t sse_op = (op == 0) ? 0x59 : (op == 1) ? 0x5E : (op == 2) ? 0x58 : 0x5C;
            EMIT_INC_STEP();
            e_load_xmm(b, 0, rn, is_double);
            e_load_xmm(b, 1, rm, is_double);
            e8(b, is_double ? 0xF2 : 0xF3);
            e8(b, 0x0F); e8(b, sse_op); e8(b, 0xC1); /* op xmm0, xmm1 */
            e_store_xmm(b, rd, 0, is_double);
            return TR_OK;
        }
    }

    /* 16. TBZ / TBNZ (Test Bit and Branch, with tight-loop backedge support) */
    if ((insn & 0x7E000000u) == 0x36000000u) {
        int nz = (int)((insn >> 24) & 1u);
        int bit = (int)(((insn >> 31) << 5) | ((insn >> 19) & 0x1Fu));
        int rt = (int)(insn & 31u);
        int64_t off = jit_sext((insn >> 5) & 0x3FFFu, 14) * 4;
        uint64_t tgt = (uint64_t)((int64_t)pc + off);
        uint32_t skip_patch;
        EMIT_INC_STEP();
        e_load_guest(b, 0, rt, 1, 0);
        if (bit < 32) {
            /* test eax, (1u << bit) */
            e8(b, 0xA9);
            e32(b, 1u << bit);
        } else {
            /* bt rax, imm8 -> sets CF */
            e8(b, 0x48); e8(b, 0x0F); e8(b, 0xBA); e8(b, 0xE0); e8(b, (uint8_t)bit);
        }
        /* Skip taken path if condition fails */
        if (bit < 32) {
            e8(b, 0x0F); e8(b, nz ? 0x84 : 0x85); /* jz / jnz */
        } else {
            e8(b, 0x0F); e8(b, nz ? 0x83 : 0x82); /* jnc / jc */
        }
        skip_patch = b->pos;
        e32(b, 0);
        if (tgt >= block_start_pc && tgt <= pc && ((tgt - block_start_pc) & 3ULL) == 0) {
            int tidx = (int)((tgt - block_start_pc) / 4ULL);
            if (tidx >= 0 && tidx <= k) {
                e_emit_backedge(b, insn_host_off[tidx], tgt);
            } else {
                e_exit_const(b, tgt);
            }
        } else {
            e_exit_const(b, tgt);
        }
        {
            int32_t rel = (int32_t)b->pos - (int32_t)(skip_patch + 4u);
            if (!b->oom) memcpy(b->base + skip_patch, &rel, 4);
        }
        return TR_OK;
    }

    /* 17. Bitfield fast-paths: UBFM / SBFM (LSL #imm, LSR #imm, ASR #imm, UXTB/UXTH/SXTB/SXTH/SXTW) */
    if ((insn & 0x1F800000u) == 0x13000000u) {
        int sf = (int)(insn >> 31), opc = (int)((insn >> 29) & 3u), N = (int)((insn >> 22) & 1u);
        int immr = (int)((insn >> 16) & 0x3Fu), imms = (int)((insn >> 10) & 0x3Fu);
        int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
        if (N == sf && (opc == 0 || opc == 2)) {
            int maxb = sf ? 63 : 31;
            if (opc == 2 && imms == maxb) { /* LSR #immr */
                EMIT_INC_STEP();
                e_load_guest(b, 0, rn, sf, 0);
                e_shift_imm(b, 0, 1, immr, sf);
                e_store_guest(b, rd, 0, sf, 0);
                return TR_OK;
            }
            if (opc == 0 && imms == maxb) { /* ASR #immr */
                EMIT_INC_STEP();
                e_load_guest(b, 0, rn, sf, 0);
                e_shift_imm(b, 0, 2, immr, sf);
                e_store_guest(b, rd, 0, sf, 0);
                return TR_OK;
            }
            if (opc == 2 && imms != maxb && immr == imms + 1) { /* LSL #(maxb - imms) */
                int amt = maxb - imms;
                EMIT_INC_STEP();
                e_load_guest(b, 0, rn, sf, 0);
                e_shift_imm(b, 0, 0, amt, sf);
                e_store_guest(b, rd, 0, sf, 0);
                return TR_OK;
            }
            if (immr == 0 && (imms == 7 || imms == 15 || (sf && imms == 31))) {
                /* UXTB / UXTH (opc==2) or SXTB / SXTH / SXTW (opc==0) */
                EMIT_INC_STEP();
                e_load_guest(b, 0, rn, sf, 0);
                if (opc == 2) {
                    if (imms == 7)       { e8(b, 0x0F); e8(b, 0xB6); e8(b, 0xC0); } /* movzx eax, al */
                    else if (imms == 15) { e8(b, 0x0F); e8(b, 0xB7); e8(b, 0xC0); } /* movzx eax, ax */
                    else                 { e8(b, 0x89); e8(b, 0xC0); }              /* mov eax, eax */
                } else {
                    if (imms == 7)       { if (sf) e8(b, 0x48); e8(b, 0x0F); e8(b, 0xBE); e8(b, 0xC0); }
                    else if (imms == 15) { if (sf) e8(b, 0x48); e8(b, 0x0F); e8(b, 0xBF); e8(b, 0xC0); }
                    else                 { e8(b, 0x48); e8(b, 0x63); e8(b, 0xC0); } /* movsxd rax, eax */
                }
                e_store_guest(b, rd, 0, sf, 0);
                return TR_OK;
            }
        }
    }

    /* 18. Integer Division (UDIV / SDIV) with exact ARM64 div-by-0 -> 0 & INT_MIN/-1 -> INT_MIN */
    if ((insn & 0x7FE0F800u) == 0x1AC00800u) {
        int sf = (int)(insn >> 31), rm = (int)((insn >> 16) & 31u);
        int is_signed = (int)((insn >> 10) & 1u), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
        uint32_t jz_zero, j_done, j_not_ovf = 0;
        EMIT_INC_STEP();
        e_load_guest(b, 0, rn, sf, 0); /* rax = dividend */
        e_load_guest(b, 1, rm, sf, 0); /* rcx = divisor */
        if (sf) e8(b, 0x48);
        e8(b, 0x85); e8(b, 0xC9);      /* test rcx/ecx, rcx/ecx */
        e8(b, 0x0F); e8(b, 0x84);      /* jz div_zero */
        jz_zero = b->pos; e32(b, 0);
        if (is_signed) {
            /* Guard INT_MIN / -1: if rcx == -1 && rax == INT_MIN -> result is INT_MIN (already in rax) */
            if (sf) e8(b, 0x48);
            e8(b, 0x83); e8(b, 0xF9); e8(b, 0xFF); /* cmp rcx/ecx, -1 */
            e8(b, 0x75); /* jnz do_div (rel8) */
            j_not_ovf = b->pos; e8(b, 0);
            /* cmp rax/eax, INT_MIN -> if equal, skip idiv (rax already holds INT_MIN!) */
            e_mov_r64_imm64(b, 2, sf ? 0x8000000000000000ULL : 0x80000000ULL);
            if (sf) e8(b, 0x48);
            e8(b, 0x39); e8(b, 0xD0); /* cmp rax/eax, rdx/edx */
            e8(b, 0x74); /* je skip_to_store -> patched below */
            {
                uint32_t je_ovf = b->pos; e8(b, 0);
                /* Patch jnz do_div here */
                if (!b->oom) b->base[j_not_ovf] = (uint8_t)(b->pos - (j_not_ovf + 1u));
                if (sf) { e8(b, 0x48); e8(b, 0x99); } /* cqo */
                else    { e8(b, 0x99); }              /* cdq */
                if (sf) e8(b, 0x48);
                e8(b, 0xF7); e8(b, 0xF9);             /* idiv rcx/ecx */
                if (!b->oom) b->base[je_ovf] = (uint8_t)(b->pos - (je_ovf + 1u));
            }
        } else {
            e8(b, 0x31); e8(b, 0xD2); /* xor edx, edx */
            if (sf) e8(b, 0x48);
            e8(b, 0xF7); e8(b, 0xF1); /* div rcx/ecx */
        }
        e8(b, 0xEB); /* jmp done (rel8) */
        j_done = b->pos; e8(b, 0);
        {
            int32_t r = (int32_t)b->pos - (int32_t)(jz_zero + 4u);
            if (!b->oom) memcpy(b->base + jz_zero, &r, 4);
        }
        e_mov_r64_imm64(b, 0, 0); /* div-by-zero -> 0 */
        if (!b->oom) b->base[j_done] = (uint8_t)(b->pos - (j_done + 1u));
        e_store_guest(b, rd, 0, sf, 0);
        return TR_OK;
    }

    /* 19. Register-offset Load / Store (LDR/STR Rt, [Rn, Rm{, UXTW/LSL/SXTW #s}]) */
    if ((insn & 0x3B200C00u) == 0x38200800u) {
        int size = (int)((insn >> 30) & 3u), is_fp = (int)((insn >> 26) & 1u);
        int opc = (int)((insn >> 22) & 3u), rm = (int)((insn >> 16) & 31u);
        int opt = (int)((insn >> 13) & 7u), S = (int)((insn >> 12) & 1u);
        int rn = (int)((insn >> 5) & 31u), rt = (int)(insn & 31u);
        if (!is_fp && !(size == 3 && opc == 2) && (opt == 2 || opt == 3 || opt == 6)) {
            int scale = S ? size : 0;
            EMIT_INC_STEP();
            e_load_guest(b, 8, rn, 1, 1); /* r8 = base */
            e_load_guest(b, 0, rm, opt == 3, 0); /* rax = index */
            if (opt == 6) { e8(b, 0x48); e8(b, 0x63); e8(b, 0xC0); } /* movsxd rax, eax (SXTW) */
            if (scale > 0) e_shift_imm(b, 0, 0, scale, 1);
            e8(b, 0x4C); e8(b, 0x01); e8(b, 0xC0); /* add rax, r8 */
            if (opc == 0) { /* STR */
                e_load_guest(b, 1, rt, size == 3, 0);
                if (size == 0)      { e8(b, 0x88); e8(b, 0x08); }
                else if (size == 1) { e8(b, 0x66); e8(b, 0x89); e8(b, 0x08); }
                else if (size == 2) { e8(b, 0x89); e8(b, 0x08); }
                else                { e8(b, 0x48); e8(b, 0x89); e8(b, 0x08); }
            } else { /* LDR / LDRS* */
                int sign = (opc == 2 || opc == 3);
                int sf = (size == 3) || (opc == 2);
                if (size == 0) {
                    if (sign) { e8(b, 0x48); e8(b, 0x0F); e8(b, 0xBE); e8(b, 0x08); }
                    else      { e8(b, 0x0F); e8(b, 0xB6); e8(b, 0x08); }
                } else if (size == 1) {
                    if (sign) { e8(b, 0x48); e8(b, 0x0F); e8(b, 0xBF); e8(b, 0x08); }
                    else      { e8(b, 0x0F); e8(b, 0xB7); e8(b, 0x08); }
                } else if (size == 2) {
                    if (sign) { e8(b, 0x48); e8(b, 0x63); e8(b, 0x08); }
                    else      { e8(b, 0x8B); e8(b, 0x08); }
                } else {
                    e8(b, 0x48); e8(b, 0x8B); e8(b, 0x08);
                }
                e_store_guest(b, rt, 1, sf, 0);
            }
            return TR_OK;
        }
    }

    /* 20. 128-bit NEON Vector Load / Store (LDR Qt / STR Qt, unsigned imm / pre / post / unscaled) */
    if ((insn & 0xFFC00000u) == 0x3DC00000u || (insn & 0xFFC00000u) == 0x3D800000u ||
        (insn & 0xFFE00000u) == 0x3CC00000u || (insn & 0xFFE00000u) == 0x3C800000u) {
        int is_uimm = ((insn & 0x01000000u) != 0);
        int is_load = ((insn & 0x00400000u) != 0);
        int idxm = is_uimm ? 2 : (int)((insn >> 10) & 3u);
        int rn = (int)((insn >> 5) & 31u), rt = (int)(insn & 31u);
        if (is_uimm || idxm != 2) {
            int64_t off = is_uimm
                ? (int64_t)(((uint64_t)(insn >> 10) & 0xFFFu) << 4)
                : jit_sext((insn >> 12) & 0x1FFu, 9);
            int wb = (!is_uimm && (idxm == 1 || idxm == 3));
            EMIT_INC_STEP();
            e_load_guest(b, 8, rn, 1, 1); /* r8 = base */
            e8(b, 0x4C); e8(b, 0x89); e8(b, 0xC0); /* mov rax, r8 */
            if ((is_uimm || idxm != 1) && off != 0) {
                e_mov_r64_imm64(b, 1, (uint64_t)off);
                e8(b, 0x48); e8(b, 0x01); e8(b, 0xC8); /* add rax, rcx */
            }
            if (is_load) {
                /* movdqu xmm0, [rax]; movdqu [rbp + OFF_VREG(rt)], xmm0 */
                e8(b, 0xF3); e8(b, 0x0F); e8(b, 0x6F); e8(b, 0x00);
                e8(b, 0xF3); e8(b, 0x0F); e8(b, 0x7F); e8(b, 0x85); e32(b, (uint32_t)OFF_VREG(rt));
            } else {
                /* movdqu xmm0, [rbp + OFF_VREG(rt)]; movdqu [rax], xmm0 */
                e8(b, 0xF3); e8(b, 0x0F); e8(b, 0x6F); e8(b, 0x85); e32(b, (uint32_t)OFF_VREG(rt));
                e8(b, 0xF3); e8(b, 0x0F); e8(b, 0x7F); e8(b, 0x00);
            }
            if (wb) {
                e_mov_r64_imm64(b, 9, (uint64_t)off);
                e8(b, 0x4D); e8(b, 0x01); e8(b, 0xC8); /* add r8, r9 */
                e_store_guest(b, rn, 8, 1, 1);
            }
            return TR_OK;
        }
    }

    /* EXT: extract a byte window without requiring SSSE3 PALIGNR.
     * Snapshot both sources before the store, including Vd == Vm. */
    if ((insn & 0xBFE08400u) == 0x2E000000u) {
        unsigned q = (insn >> 30) & 1u, off = (insn >> 11) & 15u;
        unsigned rn = (insn >> 5) & 31u, rm = (insn >> 16) & 31u, rd = insn & 31u;
        if (!q && off >= 8) return TR_FALLBACK;
        EMIT_INC_STEP();
        e8(b, 0xF3); e8(b, 0x0F); e8(b, 0x6F); e8(b, 0x85); e32(b, (uint32_t)OFF_VREG(rn));
        if (off) {
            e8(b, 0xF3); e8(b, 0x0F); e8(b, 0x6F); e8(b, 0x8D); e32(b, (uint32_t)OFF_VREG(rm));
            if (!q) {
                /* PUNPCKLQDQ xmm0,xmm1: concatenate the low halves. */
                e8(b, 0x66); e8(b, 0x0F); e8(b, 0x6C); e8(b, 0xC1);
            }
            /* PSRLDQ xmm0,off */
            e8(b, 0x66); e8(b, 0x0F); e8(b, 0x73); e8(b, 0xD8); e8(b, (uint8_t)off);
            if (q) {
                /* PSLLDQ xmm1,16-off; POR xmm0,xmm1 */
                e8(b, 0x66); e8(b, 0x0F); e8(b, 0x73); e8(b, 0xF9); e8(b, (uint8_t)(16u-off));
                e8(b, 0x66); e8(b, 0x0F); e8(b, 0xEB); e8(b, 0xC1);
            }
        }
        if (!q) { /* MOVQ xmm0,xmm0 clears the upper half. */
            e8(b, 0xF3); e8(b, 0x0F); e8(b, 0x7E); e8(b, 0xC0);
        }
        e8(b, 0xF3); e8(b, 0x0F); e8(b, 0x7F); e8(b, 0x85); e32(b, (uint32_t)OFF_VREG(rd));
        return TR_OK;
    }

    /* 21. 128-bit NEON SIMD 3-same via native SSE2 (Q=1: FADD/FSUB/FMUL/FDIV .4S/.2D, ADD/SUB .16B/.8H/.4S/.2D, AND/ORR/EOR .16B) */
    if ((insn & 0xDF200400u) == 0x4E200400u) { /* Q == 1 */
        int U = (int)((insn >> 29) & 1u), size = (int)((insn >> 22) & 3u);
        int rm = (int)((insn >> 16) & 31u), opc = (int)((insn >> 11) & 0x1Fu);
        int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
        int matched = 0;
        uint8_t pfx = 0, op2 = 0;
        if (opc == 3 && ((!U && (size == 0 || size == 2)) || (U && size == 0))) {
            /* AND (U=0,sz=0 -> 66 0F DB), ORR (U=0,sz=2 -> 66 0F EB), EOR (U=1,sz=0 -> 66 0F EF) */
            matched = 1; pfx = 0x66;
            op2 = (U) ? 0xEF : (size == 0) ? 0xDB : 0xEB;
        } else if (opc == 16) {
            /* Int ADD (U=0) / SUB (U=1) .16B/.8H/.4S/.2D */
            static const uint8_t add_ops[4] = { 0xFC, 0xFD, 0xFE, 0xD4 };
            static const uint8_t sub_ops[4] = { 0xF8, 0xF9, 0xFA, 0xFB };
            matched = 1; pfx = 0x66;
            op2 = U ? sub_ops[size] : add_ops[size];
        } else if ((opc == 26 && !U) || (opc == 27 && U && (size >> 1) == 0) ||
                   (opc == 31 && U && (size >> 1) == 0)) {
            /* FP FADD/FSUB (opc=26), FMUL (opc=27), FDIV (opc=31) .4S (sz&1==0) / .2D (sz&1==1) */
            int is_d = (size & 1), is_sub = (size >> 1) & 1;
            matched = 1;
            pfx = is_d ? 0x66 : 0x00;
            op2 = (opc == 26) ? (is_sub ? 0x5C : 0x58) : (opc == 27) ? 0x59 : 0x5E;
        } else if (opc == 25 && !U) {
            /* FMLA/FMLS: single-rounded native helper. Preserve the block's
             * caller-saved step counter and loop budget (r10/r11). The six
             * prologue pushes leave RSP%16=8; two more pushes and sub 8
             * restore the SysV 16-byte alignment before CALL. */
            EMIT_INC_STEP();
            e8(b, 0x41); e8(b, 0x52); /* push r10 */
            e8(b, 0x41); e8(b, 0x53); /* push r11 */
            e8(b, 0x48); e8(b, 0x83); e8(b, 0xEC); e8(b, 8);
            e8(b, 0x48); e8(b, 0x89); e8(b, 0xEF); /* mov rdi, rbp */
            e8(b, 0xBE); e32(b, insn); /* mov esi, insn */
            e_mov_r64_imm64(b, 0, (uint64_t)(uintptr_t)&jit_fused_vector);
            e8(b, 0xFF); e8(b, 0xD0); /* call rax */
            e8(b, 0x48); e8(b, 0x83); e8(b, 0xC4); e8(b, 8);
            e8(b, 0x41); e8(b, 0x5B); /* pop r11 */
            e8(b, 0x41); e8(b, 0x5A); /* pop r10 */
            return TR_OK;
        }
        if (matched) {
            EMIT_INC_STEP();
            /* movdqu xmm0, [rbp + OFF_VREG(rn)]; movdqu xmm1, [rbp + OFF_VREG(rm)] */
            e8(b, 0xF3); e8(b, 0x0F); e8(b, 0x6F); e8(b, 0x85); e32(b, (uint32_t)OFF_VREG(rn));
            e8(b, 0xF3); e8(b, 0x0F); e8(b, 0x6F); e8(b, 0x8D); e32(b, (uint32_t)OFF_VREG(rm));
            if (pfx) e8(b, pfx);
            e8(b, 0x0F); e8(b, op2); e8(b, 0xC1); /* sse_op xmm0, xmm1 */
            /* movdqu [rbp + OFF_VREG(rd)], xmm0 */
            e8(b, 0xF3); e8(b, 0x0F); e8(b, 0x7F); e8(b, 0x85); e32(b, (uint32_t)OFF_VREG(rd));
            return TR_OK;
        }
    }

    /* 21b. Logical Immediate (AND / ORR / EOR / ANDS #imm — bitmask decoded at JIT compile time!) */
    if ((insn & 0x1F800000u) == 0x12000000u) {
        int sf = (int)(insn >> 31), opc = (int)((insn >> 29) & 3u);
        int N = (int)((insn >> 22) & 1u), immr = (int)((insn >> 16) & 0x3Fu), imms = (int)((insn >> 10) & 0x3Fu);
        int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
        if (sf || !N) {
            int len = 0;
            uint32_t pat = ((uint32_t)N << 6) | ((uint32_t)(~imms) & 0x3Fu);
            int bit;
            for (bit = 6; bit >= 1; bit--) { if ((pat >> bit) & 1u) { len = bit; break; } }
            if (len >= 1) {
                uint32_t esize = 1u << len;
                uint32_t levels = esize - 1u;
                uint32_t S = (uint32_t)imms & levels;
                uint32_t R = (uint32_t)immr & levels;
                if (S != levels) {
                    uint64_t welem = (esize == 64u)
                        ? ((S + 1u == 64u) ? ~0ULL : ((1ULL << (S + 1u)) - 1ULL))
                        : ((1ULL << (S + 1u)) - 1ULL);
                    uint64_t ror_e = (R == 0u) ? welem
                        : ((welem >> R) | (welem << (esize - R)));
                    if (esize < 64u) ror_e &= (1ULL << esize) - 1ULL;
                    uint64_t imm = 0;
                    uint32_t pos;
                    for (pos = 0; pos < (sf ? 64u : 32u); pos += esize) imm |= ror_e << pos;
                    if (!sf) imm &= 0xFFFFFFFFULL;
                    EMIT_INC_STEP();
                    e_load_guest(b, 0, rn, sf, 0);
                    e_mov_r64_imm64(b, 1, imm);
                    if (sf) e8(b, 0x48);
                    e8(b, (opc == 0 || opc == 3) ? 0x21 : (opc == 1) ? 0x09 : 0x31); /* and/or/xor rax, rcx */
                    e8(b, 0xC8);
                    if (opc == 3) e_capture_logic_flags(b);
                    e_store_guest(b, rd, 0, sf, opc != 3);
                    return TR_OK;
                }
            }
        }
    }

    /* 21c. ADD / ADDS / SUB / SUBS (extended register: UXTB/UXTH/UXTW/UXTX/SXTB/SXTH/SXTW/SXTX) */
    if ((insn & 0x1FE00000u) == 0x0B200000u) {
        int sf = (int)(insn >> 31), sub = (int)((insn >> 30) & 1u), setf = (int)((insn >> 29) & 1u);
        int rm = (int)((insn >> 16) & 31u), opt = (int)((insn >> 13) & 7u), imm3 = (int)((insn >> 10) & 7u);
        int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
        if (imm3 <= 4) {
            EMIT_INC_STEP();
            e_load_guest(b, 0, rn, sf, 1); /* SP allowed for Rn */
            e_load_guest(b, 1, rm, (opt & 3) == 3, 0);
            if (opt == 0)      { e8(b, 0x0F); e8(b, 0xB6); e8(b, 0xC9); }              /* movzx ecx, cl (UXTB) */
            else if (opt == 1) { e8(b, 0x0F); e8(b, 0xB7); e8(b, 0xC9); }              /* movzx ecx, cx (UXTH) */
            else if (opt == 2) { e8(b, 0x89); e8(b, 0xC9); }                           /* mov ecx, ecx  (UXTW) */
            else if (opt == 4) { e8(b, 0x48); e8(b, 0x0F); e8(b, 0xBE); e8(b, 0xC9); } /* movsx rcx, cl (SXTB) */
            else if (opt == 5) { e8(b, 0x48); e8(b, 0x0F); e8(b, 0xBF); e8(b, 0xC9); } /* movsx rcx, cx (SXTH) */
            else if (opt == 6) { e8(b, 0x48); e8(b, 0x63); e8(b, 0xC9); }              /* movsxd rcx, ecx (SXTW) */
            if (imm3 > 0) e_shift_imm(b, 1, 0, imm3, sf);
            if (sf) e8(b, 0x48);
            e8(b, sub ? 0x29 : 0x01); /* sub/add rax, rcx */
            e8(b, 0xC8);
            if (setf) e_capture_addsub_flags(b, sub);
            e_store_guest(b, rd, 0, sf, !setf);
            return TR_OK;
        }
    }

    /* CLREX changes interpreter-local reservation state; do not translate it
     * as a hint. The interpreter clears it before JIT execution resumes. */
    if ((insn & 0xFFFFF0FFu) == 0xD503305Fu) return TR_FALLBACK;

    /* 22. NOP / HINT / PACIASP / AUTIASP / BTI / DMB / DSB / ISB / PRFM */
    if ((insn & 0xFFFFF01Fu) == 0xD503201Fu || (insn & 0xFFFFF000u) == 0xD5033000u ||
        (insn & 0xFFC00000u) == 0xF9800000u) {
        EMIT_INC_STEP();
        return TR_OK;
    }

#undef EMIT_INC_STEP
    return TR_FALLBACK;
}

static int ensure_slab_unlocked(void) {
    if (g_slab) return 0;
    g_slab = (uint8_t *)afw_mem_alloc(JIT_SLAB_SIZE);
    if (!g_slab) return -1;
    g_slab_used = 0;
    g_stats.cache_cap_bytes = JIT_SLAB_SIZE;
    g_stats.cache_used_bytes = 0;
    return 0;
}

void afw_arm64_jit_set_enabled(int enabled) {
    int32_t val = enabled ? 1 : 0;
    afw_libs_wrlock();
    afw_os_atomic_store_i32(&g_jit_enabled, val);
    g_stats.enabled = (int)val;
    afw_libs_wrunlock();
}

void afw_arm64_jit_flush_all(void) {
    afw_libs_wrlock();
    memset(g_cache, 0, sizeof g_cache);
    g_slab_used = 0;
    g_stats.cache_used_bytes = 0;
    g_stats.cache_flushes++;
    afw_libs_wrunlock();
}

void afw_arm64_jit_record_exec(uint64_t jit_insns, uint64_t interp_insns) {
    if (jit_insns)
        __atomic_fetch_add(&g_stats.jit_insns_executed, jit_insns, __ATOMIC_RELAXED);
    if (interp_insns)
        __atomic_fetch_add(&g_stats.interp_insns_executed, interp_insns, __ATOMIC_RELAXED);
}

void afw_arm64_jit_get_stats(afw_arm64_jit_stats *out) {
    if (!out) return;
    afw_libs_rdlock();
    out->enabled = (int)afw_os_atomic_load_i32(&g_jit_enabled);
    out->blocks_compiled = g_stats.blocks_compiled;
    out->jit_insns_executed = __atomic_load_n(&g_stats.jit_insns_executed, __ATOMIC_RELAXED);
    out->interp_insns_executed = __atomic_load_n(&g_stats.interp_insns_executed, __ATOMIC_RELAXED);
    out->cache_used_bytes = g_slab_used;
    out->cache_cap_bytes = JIT_SLAB_SIZE;
    out->cache_flushes = g_stats.cache_flushes;
    afw_libs_rdunlock();
}

/* Caller holds the slab lock. A guest address is not a code identity:
 * memory can be reused, or code can change between calls. Compare exact
 * translated source bytes, never only a hash. This assumes externally
 * synchronized writes; concurrent mutation during execution is unsupported. */
static int jit_slot_matches(const jit_slot *slot, uint64_t pc) {
    return slot->guest_pc == pc && slot->fn && slot->source &&
           slot->source_len != 0 &&
           memcmp(slot->source, (const void *)(uintptr_t)pc, slot->source_len) == 0;
}

static int compile_block_locked(uint64_t guest_pc, uint32_t bucket) {
    uint32_t start_off = 0, block_len = 0, source_len = 0;
    int emit_ok = 0;

    if (jit_slot_matches(&g_cache[bucket], guest_pc)) return 1;
    /* Do not retain a stale entry if recompilation fails. */
    memset(&g_cache[bucket], 0, sizeof g_cache[bucket]);
    if (ensure_slab_unlocked() != 0) return 0;
    if (g_slab_used + JIT_MAX_BLOCK_BYTES > JIT_SLAB_SIZE) {
        memset(g_cache, 0, sizeof g_cache);
        g_slab_used = 0;
        g_stats.cache_flushes++;
    }
    if (afw_mem_protect(g_slab, JIT_SLAB_SIZE, AFW_PROT_R | AFW_PROT_W) != 0)
        return 0;

    {
        x64_buf buf;
        uint32_t insn_host_off[JIT_MAX_BLOCK_INSN];
        uint32_t source_words[JIT_MAX_BLOCK_INSN];
        uint32_t total_cap;
        const uint32_t reserve = 128u + (uint32_t)sizeof source_words;
        int k, translated = 0, terminated = 0;

        start_off = (g_slab_used + 15u) & ~15u;
        total_cap = (start_off < JIT_SLAB_SIZE) ? (JIT_SLAB_SIZE - start_off) : 0u;
        if (total_cap > JIT_MAX_BLOCK_BYTES) total_cap = JIT_MAX_BLOCK_BYTES;

        /* Reserve epilogue and source-copy space in the same 2 MiB slab. */
        buf.base = g_slab + start_off;
        buf.pos  = 0;
        buf.cap  = (total_cap > reserve) ? (total_cap - reserve) : 0u;
        buf.oom  = (total_cap <= reserve) ? 1 : 0;

        /* Prologue: save callee-saved regs, set rbp = cpu, load X0..X3 & SP into rbx/r12..r15 */
        e8(&buf, 0x55);                           /* push rbp */
        e8(&buf, 0x53);                           /* push rbx */
        e8(&buf, 0x41); e8(&buf, 0x54);           /* push r12 */
        e8(&buf, 0x41); e8(&buf, 0x55);           /* push r13 */
        e8(&buf, 0x41); e8(&buf, 0x56);           /* push r14 */
        e8(&buf, 0x41); e8(&buf, 0x57);           /* push r15 */
        e8(&buf, 0x48); e8(&buf, 0x89); e8(&buf, 0xFD); /* mov rbp, rdi */
        e_load_m64(&buf, 3,  OFF_X(0));           /* rbx = X0 */
        e_load_m64(&buf, 12, OFF_X(1));           /* r12 = X1 */
        e_load_m64(&buf, 13, OFF_X(2));           /* r13 = X2 */
        e_load_m64(&buf, 14, OFF_X(3));           /* r14 = X3 */
        e_load_m64(&buf, 15, OFF_SP);             /* r15 = SP */
        e8(&buf, 0x45); e8(&buf, 0x31); e8(&buf, 0xD2); /* xor r10d, r10d */
        e8(&buf, 0x41); e8(&buf, 0xBB); e32(&buf, JIT_LOOP_BUDGET); /* mov r11d, budget */

        for (k = 0; k < JIT_MAX_BLOCK_INSN && !buf.oom; k++) {
            uint64_t cur_pc = guest_pc + (uint64_t)k * 4ULL;
            uint32_t insn = 0;
            uint32_t save_pos = buf.pos;
            int rc;
            if (cur_pc >= ARM64_SENTINEL_MIN) break;
            /* Never speculatively read across a 4 KB page boundary into potentially unmapped memory. */
            if (k > 0 && (cur_pc & ~0xFFFULL) != (guest_pc & ~0xFFFULL)) break;
            memcpy(&insn, (const void *)(uintptr_t)cur_pc, 4);
            insn_host_off[k] = buf.pos;
            rc = translate_insn(&buf, cur_pc, insn, guest_pc, insn_host_off, k);
            if (buf.oom || rc == TR_FALLBACK) {
                buf.pos = save_pos;
                buf.oom = 0;
                break;
            }
            source_words[translated++] = insn;
            if (rc == TR_TERM) {
                terminated = 1;
                break;
            }
        }

        if (translated > 0) {
            source_len = (uint32_t)translated * (uint32_t)sizeof(uint32_t);
            buf.cap = total_cap - source_len; /* leave source copy outside emitted code */
            if (!terminated) {
                e_exit_const(&buf, guest_pc + (uint64_t)translated * 4ULL);
            }
            if (!buf.oom) {
                block_len = buf.pos;
                memcpy(buf.base + block_len, source_words, source_len);
                emit_ok = 1;
            }
        }
    }

    if (afw_mem_protect(g_slab, JIT_SLAB_SIZE, AFW_PROT_R | AFW_PROT_X) != 0) {
        /* Never leave cached function pointers targeting non-RX memory. */
        memset(g_cache, 0, sizeof g_cache);
        g_slab_used = 0;
        g_stats.cache_used_bytes = 0;
        return 0;
    }

    if (!emit_ok) return 0;

    afw_flush_icache(g_slab + start_off, block_len);
    g_slab_used = start_off + block_len + source_len;
    g_stats.cache_used_bytes = g_slab_used;
    g_stats.blocks_compiled++;
    g_cache[bucket].guest_pc = guest_pc;
    g_cache[bucket].fn = (afw_arm64_jit_block_fn)(uintptr_t)(g_slab + start_off);
    g_cache[bucket].source = g_slab + start_off + block_len;
    g_cache[bucket].source_len = source_len;
    return 1;
}

static uint32_t exec_chain_rdlocked(afw_arm64_cpu *cpu) {
    uint32_t total = 0;
    int hops;
    for (hops = 0; hops < 64 && total < 65536u; hops++) {
        uint64_t pc = cpu->pc;
        uint32_t bkt;
        if (pc == 0 || pc >= ARM64_SENTINEL_MIN || (pc & 3ULL) != 0) break;
        bkt = pc_hash(pc);
        if (!jit_slot_matches(&g_cache[bkt], pc)) break;
        total += g_cache[bkt].fn(cpu);
    }
    return total;
}

uint32_t afw_arm64_jit_exec_block(afw_arm64_cpu *cpu) {
    uint64_t guest_pc;
    uint32_t bucket;
    uint32_t executed = 0;

    if (!cpu || !afw_os_atomic_load_i32(&g_jit_enabled)) return 0;
    guest_pc = cpu->pc;
    if (guest_pc == 0 || guest_pc >= ARM64_SENTINEL_MIN || (guest_pc & 3ULL) != 0)
        return 0;

    bucket = pc_hash(guest_pc);

    /* Fast path: execute a chain of cached blocks under a single W^X read lock */
    afw_libs_rdlock();
    if (afw_os_atomic_load_i32(&g_jit_enabled) &&
        jit_slot_matches(&g_cache[bucket], guest_pc)) {
        executed = exec_chain_rdlocked(cpu);
        afw_libs_rdunlock();
        return executed;
    }
    afw_libs_rdunlock();

    /* Slow path: compile under exclusive write lock, then chain-execute under read lock */
    afw_libs_wrlock();
    if (!afw_os_atomic_load_i32(&g_jit_enabled) || !compile_block_locked(guest_pc, bucket)) {
        afw_libs_wrunlock();
        return 0;
    }
    afw_libs_wrunlock();

    afw_libs_rdlock();
    if (afw_os_atomic_load_i32(&g_jit_enabled) &&
        jit_slot_matches(&g_cache[bucket], guest_pc)) {
        executed = exec_chain_rdlocked(cpu);
    }
    afw_libs_rdunlock();
    return executed;
}
