/*
 * arm64_emu.c - In-process AArch64 (arm64-v8a) ELF64 loader + ARMv8-A
 * user-mode CPU interpreter + JNIEnv vtable bridge.
 */
#include "arm64_emu.h"

#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define EM_AARCH64           183
#define PT_LOAD              1
#define PT_DYNAMIC           2
#define DT_NULL              0
#define DT_PLTRELSZ          2
#define DT_STRTAB            5
#define DT_SYMTAB            6
#define DT_RELA              7
#define DT_RELASZ            8
#define DT_RELAENT           9
#define DT_JMPREL            23
#define DT_RELRSZ            35
#define DT_RELR              36

#define R_AARCH64_ABS64      257
#define R_AARCH64_GLOB_DAT   1025
#define R_AARCH64_JUMP_SLOT  1026
#define R_AARCH64_RELATIVE   1027

#define MAX_ARM64_LIBS       16
#define MAX_ARM64_IMPORTS    256
#define ARM64_STACK_SIZE     (256 * 1024)
#define ARM64_MAX_STEPS      50000000ULL

/* Sentinel PC ranges (non-canonical / high addresses never mapped by OS) */
#define ARM64_RET_SENTINEL   0xFFFF000000000000ULL
#define ARM64_IMPORT_BASE    0xFFFF100000000000ULL
#define ARM64_IMPORT_END     0xFFFF100000010000ULL
#define ARM64_JNI_BASE       0xFFFF200000000000ULL
#define ARM64_JNI_END        0xFFFF200000010000ULL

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
    int64_t   bias;
    const elf64_sym *symtab;
    const char      *strtab;
    size_t           nsyms;
} arm64_lib;

static arm64_lib g_libs[MAX_ARM64_LIBS];
static char      g_imports[MAX_ARM64_IMPORTS][64];
static int       g_nimports = 0;

static uint64_t register_import(const char *name) {
    int i;
    if (!name || !name[0]) return 0;
    for (i = 0; i < g_nimports; i++) {
        if (strcmp(g_imports[i], name) == 0)
            return ARM64_IMPORT_BASE + (uint64_t)i * 4ULL;
    }
    if (g_nimports >= MAX_ARM64_IMPORTS) return 0;
    snprintf(g_imports[g_nimports], sizeof g_imports[0], "%s", name);
    return ARM64_IMPORT_BASE + (uint64_t)(g_nimports++) * 4ULL;
}

static void apply_rela_table(arm64_lib *lib, const elf64_rela *rela, size_t count) {
    size_t i;
    for (i = 0; i < count; i++) {
        uint32_t rtype = (uint32_t)(rela[i].r_info & 0xFFFFFFFFULL);
        uint32_t symi  = (uint32_t)(rela[i].r_info >> 32);
        uint64_t off   = rela[i].r_offset;
        uint64_t dst_a;
        uint64_t val = 0;
        if (off < lib->min_vaddr || off - lib->min_vaddr + 8 > lib->memsz) continue;
        dst_a = (uint64_t)(uintptr_t)(lib->mem + (off - lib->min_vaddr));

        if (rtype == R_AARCH64_RELATIVE) {
            val = (uint64_t)(lib->bias + rela[i].r_addend);
            memcpy((void *)(uintptr_t)dst_a, &val, 8);
        } else if (rtype == R_AARCH64_GLOB_DAT || rtype == R_AARCH64_JUMP_SLOT || rtype == R_AARCH64_ABS64) {
            if (symi < lib->nsyms && lib->symtab && lib->strtab) {
                const elf64_sym *s = &lib->symtab[symi];
                if (s->st_shndx != 0) {
                    val = (uint64_t)(lib->bias + (int64_t)s->st_value + rela[i].r_addend);
                } else {
                    val = register_import(lib->strtab + s->st_name);
                }
                memcpy((void *)(uintptr_t)dst_a, &val, 8);
            }
        }
    }
}

SYSV int32_t afw_arm64_load(const char *path) {
    FILE *f;
    long fsz;
    uint8_t *filebuf = NULL;
    elf64_ehdr eh;
    uint64_t min_va = UINT64_MAX, max_va = 0, dyn_va = 0;
    size_t dyn_sz = 0;
    int slot = -1, i;
    arm64_lib *lib;

    if (!path) return -1;
    for (i = 0; i < MAX_ARM64_LIBS; i++) if (!g_libs[i].used) { slot = i; break; }
    if (slot < 0) return -2;

    {
        char real_path[1024];
        const char *open_path = path;
        if (strncmp(path, "/__afw_drv__/", 13) == 0 && path[13] && path[14] == '/') {
            snprintf(real_path, sizeof real_path, "%c:%s", path[13], path + 14);
            open_path = real_path;
        }
        f = fopen(open_path, "rb");
    }
    if (!f) return -3;
    fseek(f, 0, SEEK_END);
    fsz = ftell(f);
    fseek(f, 0, SEEK_SET);
    if (fsz < (long)sizeof eh || fsz > 64 * 1024 * 1024) { fclose(f); return -4; }
    filebuf = (uint8_t *)malloc((size_t)fsz);
    if (!filebuf || fread(filebuf, 1, (size_t)fsz, f) != (size_t)fsz) {
        free(filebuf); fclose(f); return -5;
    }
    fclose(f);

    memcpy(&eh, filebuf, sizeof eh);
    if (memcmp(eh.e_ident, "\x7f""ELF", 4) != 0 || eh.e_ident[4] != 2 || eh.e_machine != EM_AARCH64) {
        free(filebuf);
        return -6;
    }
    if (eh.e_phoff + (uint64_t)eh.e_phnum * eh.e_phentsize > (uint64_t)fsz) {
        free(filebuf);
        return -7;
    }

    for (i = 0; i < eh.e_phnum; i++) {
        elf64_phdr ph;
        memcpy(&ph, filebuf + eh.e_phoff + (size_t)i * eh.e_phentsize, sizeof ph);
        if (ph.p_type == PT_LOAD && ph.p_memsz > 0) {
            if (ph.p_vaddr < min_va) min_va = ph.p_vaddr;
            if (ph.p_vaddr + ph.p_memsz > max_va) max_va = ph.p_vaddr + ph.p_memsz;
        } else if (ph.p_type == PT_DYNAMIC) {
            dyn_va = ph.p_vaddr;
            dyn_sz = (size_t)ph.p_memsz;
        }
    }
    if (min_va == UINT64_MAX || max_va <= min_va || max_va - min_va > 128ULL * 1024ULL * 1024ULL) {
        free(filebuf);
        return -8;
    }

    lib = &g_libs[slot];
    memset(lib, 0, sizeof *lib);
    lib->min_vaddr = min_va & ~0xFFFULL;
    lib->memsz = (size_t)((max_va - lib->min_vaddr + 0xFFFULL) & ~0xFFFULL);
    lib->mem = (uint8_t *)calloc(1, lib->memsz);
    if (!lib->mem) { free(filebuf); return -9; }
    lib->bias = (int64_t)(uintptr_t)lib->mem - (int64_t)lib->min_vaddr;

    for (i = 0; i < eh.e_phnum; i++) {
        elf64_phdr ph;
        memcpy(&ph, filebuf + eh.e_phoff + (size_t)i * eh.e_phentsize, sizeof ph);
        if (ph.p_type == PT_LOAD && ph.p_filesz > 0) {
            if (ph.p_offset + ph.p_filesz <= (uint64_t)fsz &&
                ph.p_vaddr - lib->min_vaddr + ph.p_filesz <= lib->memsz) {
                memcpy(lib->mem + (ph.p_vaddr - lib->min_vaddr),
                       filebuf + ph.p_offset, (size_t)ph.p_filesz);
            }
        }
    }
    free(filebuf);

    /* Parse PT_DYNAMIC */
    if (dyn_va >= lib->min_vaddr && dyn_va - lib->min_vaddr + dyn_sz <= lib->memsz) {
        const elf64_dyn *d = (const elf64_dyn *)(lib->mem + (dyn_va - lib->min_vaddr));
        uint64_t sym_va = 0, str_va = 0, rela_va = 0, relasz = 0, jmprel_va = 0, pltrelsz = 0;
        uint64_t relr_va = 0, relrsz = 0;
        for (size_t k = 0; k * sizeof *d < dyn_sz && d[k].d_tag != DT_NULL; k++) {
            switch (d[k].d_tag) {
            case DT_SYMTAB:   sym_va = d[k].d_val; break;
            case DT_STRTAB:   str_va = d[k].d_val; break;
            case DT_RELA:     rela_va = d[k].d_val; break;
            case DT_RELASZ:   relasz = d[k].d_val; break;
            case DT_JMPREL:   jmprel_va = d[k].d_val; break;
            case DT_PLTRELSZ: pltrelsz = d[k].d_val; break;
            case DT_RELR:     relr_va = d[k].d_val; break;
            case DT_RELRSZ:   relrsz = d[k].d_val; break;
            default: break;
            }
        }
        if (sym_va >= lib->min_vaddr && str_va >= lib->min_vaddr &&
            sym_va - lib->min_vaddr < lib->memsz && str_va - lib->min_vaddr < lib->memsz) {
            lib->symtab = (const elf64_sym *)(lib->mem + (sym_va - lib->min_vaddr));
            lib->strtab = (const char *)(lib->mem + (str_va - lib->min_vaddr));
            if (str_va > sym_va)
                lib->nsyms = (size_t)((str_va - sym_va) / sizeof(elf64_sym));
            else
                lib->nsyms = (lib->memsz - (size_t)(sym_va - lib->min_vaddr)) / sizeof(elf64_sym);
        }
        if (relr_va >= lib->min_vaddr && relr_va - lib->min_vaddr + relrsz <= lib->memsz) {
            const uint64_t *rp = (const uint64_t *)(lib->mem + (relr_va - lib->min_vaddr));
            size_t cnt = (size_t)(relrsz / 8u);
            uint64_t where = 0;
            for (size_t k = 0; k < cnt; k++) {
                uint64_t e = rp[k];
                if ((e & 1ULL) == 0) {
                    where = e;
                    if (where >= lib->min_vaddr && where - lib->min_vaddr + 8 <= lib->memsz) {
                        uint64_t *w = (uint64_t *)(lib->mem + (where - lib->min_vaddr));
                        *w = (uint64_t)((int64_t)*w + lib->bias);
                    }
                    where += 8;
                } else {
                    for (int b = 1; b < 64; b++) {
                        if (e & (1ULL << b)) {
                            uint64_t a = where + (uint64_t)(b - 1) * 8ULL;
                            if (a >= lib->min_vaddr && a - lib->min_vaddr + 8 <= lib->memsz) {
                                uint64_t *w = (uint64_t *)(lib->mem + (a - lib->min_vaddr));
                                *w = (uint64_t)((int64_t)*w + lib->bias);
                            }
                        }
                    }
                    where += 63ULL * 8ULL;
                }
            }
        }
        if (rela_va >= lib->min_vaddr && rela_va - lib->min_vaddr + relasz <= lib->memsz) {
            apply_rela_table(lib, (const elf64_rela *)(lib->mem + (rela_va - lib->min_vaddr)),
                             (size_t)(relasz / sizeof(elf64_rela)));
        }
        if (jmprel_va >= lib->min_vaddr && jmprel_va - lib->min_vaddr + pltrelsz <= lib->memsz) {
            apply_rela_table(lib, (const elf64_rela *)(lib->mem + (jmprel_va - lib->min_vaddr)),
                             (size_t)(pltrelsz / sizeof(elf64_rela)));
        }
    }

    lib->used = 1;
    return slot + 1;
}

SYSV int32_t afw_arm64_unload(int32_t handle) {
    if (handle <= 0 || handle > MAX_ARM64_LIBS || !g_libs[handle - 1].used) return -1;
    free(g_libs[handle - 1].mem);
    memset(&g_libs[handle - 1], 0, sizeof g_libs[handle - 1]);
    return 0;
}

SYSV uint64_t afw_arm64_sym(int32_t handle, const char *name) {
    arm64_lib *lib;
    size_t i;
    if (handle <= 0 || handle > MAX_ARM64_LIBS || !g_libs[handle - 1].used || !name) return 0;
    lib = &g_libs[handle - 1];
    if (!lib->symtab || !lib->strtab) return 0;
    for (i = 0; i < lib->nsyms; i++) {
        const elf64_sym *s = &lib->symtab[i];
        if (s->st_shndx == 0 || s->st_value == 0) continue;
        if (strcmp(lib->strtab + s->st_name, name) == 0)
            return (uint64_t)(lib->bias + (int64_t)s->st_value);
    }
    return 0;
}

SYSV int32_t afw_arm64_list_exports(int32_t handle, const char *prefix,
                                    char *out_buf, int32_t out_cap) {
    arm64_lib *lib;
    size_t i, plen = prefix ? strlen(prefix) : 0;
    int32_t pos = 0, count = 0;
    if (handle <= 0 || handle > MAX_ARM64_LIBS || !g_libs[handle - 1].used) return 0;
    lib = &g_libs[handle - 1];
    if (!lib->symtab || !lib->strtab) return 0;
    for (i = 0; i < lib->nsyms; i++) {
        const elf64_sym *s = &lib->symtab[i];
        const char *nm;
        size_t nlen;
        if (s->st_shndx == 0 || s->st_value == 0) continue;
        nm = lib->strtab + s->st_name;
        if (plen && strncmp(nm, prefix, plen) != 0) continue;
        nlen = strlen(nm);
        if (out_buf && pos + (int32_t)nlen + 1 <= out_cap) {
            memcpy(out_buf + pos, nm, nlen + 1);
            pos += (int32_t)nlen + 1;
        }
        count++;
    }
    return count;
}

/* ========================================================================= */
/* ARMv8-A User-Mode CPU Interpreter                                         */
/* ========================================================================= */

typedef struct {
    uint64_t x[31];
    uint64_t sp;
    uint64_t pc;
    union { uint64_t u[2]; double d[2]; float s[4]; uint8_t b[16]; } v[32];
    int N, Z, C, V;
    uint64_t tpidr;
} arm64_cpu;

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

static void handle_import_call(arm64_cpu *c, uint64_t idx) {
    const char *nm = (idx < (uint64_t)g_nimports) ? g_imports[idx] : "";
    if (strcmp(nm, "strlen") == 0) c->x[0] = (uint64_t)strlen((const char *)(uintptr_t)c->x[0]);
    else if (strcmp(nm, "memcpy") == 0) c->x[0] = (uint64_t)(uintptr_t)memcpy((void *)(uintptr_t)c->x[0], (const void *)(uintptr_t)c->x[1], (size_t)c->x[2]);
    else if (strcmp(nm, "memmove") == 0) c->x[0] = (uint64_t)(uintptr_t)memmove((void *)(uintptr_t)c->x[0], (const void *)(uintptr_t)c->x[1], (size_t)c->x[2]);
    else if (strcmp(nm, "memset") == 0) c->x[0] = (uint64_t)(uintptr_t)memset((void *)(uintptr_t)c->x[0], (int)c->x[1], (size_t)c->x[2]);
    else if (strcmp(nm, "malloc") == 0) c->x[0] = (uint64_t)(uintptr_t)malloc((size_t)c->x[0]);
    else if (strcmp(nm, "calloc") == 0) c->x[0] = (uint64_t)(uintptr_t)calloc((size_t)c->x[0], (size_t)c->x[1]);
    else if (strcmp(nm, "free") == 0) free((void *)(uintptr_t)c->x[0]);
    else if (strcmp(nm, "sin") == 0) c->v[0].d[0] = sin(c->v[0].d[0]);
    else if (strcmp(nm, "cos") == 0) c->v[0].d[0] = cos(c->v[0].d[0]);
    else if (strcmp(nm, "sqrt") == 0) c->v[0].d[0] = sqrt(c->v[0].d[0]);
    else if (strcmp(nm, "sinf") == 0) c->v[0].s[0] = sinf(c->v[0].s[0]);
    else if (strcmp(nm, "cosf") == 0) c->v[0].s[0] = cosf(c->v[0].s[0]);
    else if (strcmp(nm, "sqrtf") == 0) c->v[0].s[0] = sqrtf(c->v[0].s[0]);
    else c->x[0] = 0;
}

SYSV int32_t afw_arm64_exec(uint64_t fn_addr,
                            const uint64_t xargs[8], const double dargs[8],
                            afw_arm64_jni_cb jni_cb, void *jni_ud,
                            uint64_t *x0_out, double *d0_out) {
    arm64_cpu cpu;
    uint8_t *stack = NULL;
    uint64_t jni_vtable[256];
    uint64_t jni_env_ptr;
    uint8_t  fake_tls[256];
    uint64_t canary = 0x5A3C9E17B24D8F00ULL;
    uint64_t steps;

    if (!fn_addr) return -1;
    stack = (uint8_t *)calloc(1, ARM64_STACK_SIZE);
    if (!stack) return -2;

    memset(&cpu, 0, sizeof cpu);
    memset(fake_tls, 0, sizeof fake_tls);
    memcpy(fake_tls + 0x28, &canary, 8);
    cpu.tpidr = (uint64_t)(uintptr_t)fake_tls;
    cpu.sp = ((uint64_t)(uintptr_t)(stack + ARM64_STACK_SIZE - 64)) & ~15ULL;
    cpu.x[30] = ARM64_RET_SENTINEL;
    cpu.pc = fn_addr;

    if (xargs) for (int i = 0; i < 8; i++) cpu.x[i] = xargs[i];
    if (dargs) for (int i = 0; i < 8; i++) cpu.v[i].d[0] = dargs[i];

    if (jni_cb) {
        for (int i = 0; i < 256; i++)
            jni_vtable[i] = ARM64_JNI_BASE + (uint64_t)i * 4ULL;
        jni_env_ptr = (uint64_t)(uintptr_t)jni_vtable;
        cpu.x[0] = (uint64_t)(uintptr_t)&jni_env_ptr;
    }

    for (steps = 0; steps < ARM64_MAX_STEPS; steps++) {
        uint32_t insn;
        uint64_t next_pc;

        if (cpu.pc == ARM64_RET_SENTINEL) {
            if (x0_out) *x0_out = cpu.x[0];
            if (d0_out) *d0_out = cpu.v[0].d[0];
            free(stack);
            return 0;
        }
        if (cpu.pc >= ARM64_IMPORT_BASE && cpu.pc < ARM64_IMPORT_END) {
            handle_import_call(&cpu, (cpu.pc - ARM64_IMPORT_BASE) / 4ULL);
            cpu.pc = cpu.x[30];
            continue;
        }
        if (cpu.pc >= ARM64_JNI_BASE && cpu.pc < ARM64_JNI_END) {
            if (jni_cb) {
                int32_t slot = (int32_t)((cpu.pc - ARM64_JNI_BASE) / 4ULL);
                double da[8];
                for (int k = 0; k < 8; k++) da[k] = cpu.v[k].d[0];
                cpu.x[0] = jni_cb(slot, cpu.x, da, jni_ud);
            } else {
                cpu.x[0] = 0;
            }
            cpu.pc = cpu.x[30];
            continue;
        }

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
        else if ((insn & 0xFE1FFC1Fu) == 0xD61F0000u) {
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
        /* 13. PC-relative literal LDR (int & FP) */
        else if ((insn & 0x3B000000u) == 0x18000000u) {
            int opc = (int)((insn >> 30) & 3u), is_fp = (int)((insn >> 26) & 1u);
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
        /* 14. Load / Store single register (unsigned imm, pre/post/unscaled, reg offset) */
        else if ((insn & 0x3B000000u) == 0x39000000u || (insn & 0x3B200000u) == 0x38000000u ||
                 (insn & 0x3B200C00u) == 0x38200800u) {
            int size = (int)((insn >> 30) & 3u), is_fp = (int)((insn >> 26) & 1u);
            int opc = (int)((insn >> 22) & 3u);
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
            } else { /* unscaled (0), post-index (1), pre-index (3) */
                int idxm = (int)((insn >> 10) & 3u);
                int64_t imm9 = sext((insn >> 12) & 0x1FFu, 9);
                if (idxm == 0) addr = (uint64_t)((int64_t)base + imm9);
                else if (idxm == 1) { addr = base; wb = 1; wboff = imm9; }
                else if (idxm == 3) { addr = (uint64_t)((int64_t)base + imm9); wb = 1; wboff = imm9; }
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
        else if ((insn & 0x1FE00800u) == 0x1A800000u) {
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
            set_reg_zr(&cpu, rd, r, sf);
        }
        /* 20. Data processing 3-source (MADD/MSUB/SMADDL/UMADDL) */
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
            } else if (op31 == 5) { /* UMADDL / UMSUBL */
                uint64_t prod = (uint64_t)(uint32_t)get_reg_zr(&cpu, rn, 0) * (uint64_t)(uint32_t)get_reg_zr(&cpu, rm, 0);
                uint64_t acc = get_reg_zr(&cpu, ra, 1);
                r = o0 ? (acc - prod) : (acc + prod);
                sf = 1;
            }
            set_reg_zr(&cpu, rd, r, sf);
        }
        /* 21. Scalar FP arithmetic, converts, FMOV, FCMP */
        else if ((insn & 0x5F200C00u) == 0x1E200800u) { /* FP 2-src: FMUL/FDIV/FADD/FSUB */
            int ftype = (int)((insn >> 22) & 3u), rm = (int)((insn >> 16) & 31u);
            int op = (int)((insn >> 12) & 0xFu), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            if (ftype == 1) {
                double a = cpu.v[rn].d[0], b = cpu.v[rm].d[0], r = 0.0;
                if (op == 0) r = a * b; else if (op == 1) r = a / b;
                else if (op == 2) r = a + b; else if (op == 3) r = a - b;
                cpu.v[rd].d[0] = r;
            } else if (ftype == 0) {
                float a = cpu.v[rn].s[0], b = cpu.v[rm].s[0], r = 0.0f;
                if (op == 0) r = a * b; else if (op == 1) r = a / b;
                else if (op == 2) r = a + b; else if (op == 3) r = a - b;
                cpu.v[rd].s[0] = r;
            }
        }
        else if ((insn & 0x5F000000u) == 0x1F000000u) { /* FMADD / FMSUB */
            int ftype = (int)((insn >> 22) & 3u), o1 = (int)((insn >> 21) & 1u);
            int rm = (int)((insn >> 16) & 31u), o0 = (int)((insn >> 15) & 1u);
            int ra = (int)((insn >> 10) & 31u), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            if (ftype == 1) {
                double a = cpu.v[ra].d[0], n = cpu.v[rn].d[0], m = cpu.v[rm].d[0];
                double r = o0 ? (a - n * m) : (a + n * m);
                if (o1) r = -r;
                cpu.v[rd].d[0] = r;
            } else if (ftype == 0) {
                float a = cpu.v[ra].s[0], n = cpu.v[rn].s[0], m = cpu.v[rm].s[0];
                float r = o0 ? (a - n * m) : (a + n * m);
                if (o1) r = -r;
                cpu.v[rd].s[0] = r;
            }
        }
        else if ((insn & 0x5F20FC00u) == 0x1E202000u) { /* FCMP / FCMPE */
            int ftype = (int)((insn >> 22) & 3u), rm = (int)((insn >> 16) & 31u);
            int rn = (int)((insn >> 5) & 31u), zero = (int)((insn >> 3) & 1u);
            double a = (ftype == 1) ? cpu.v[rn].d[0] : (double)cpu.v[rn].s[0];
            double b = zero ? 0.0 : ((ftype == 1) ? cpu.v[rm].d[0] : (double)cpu.v[rm].s[0]);
            if (isnan(a) || isnan(b)) { cpu.N = 0; cpu.Z = 0; cpu.C = 1; cpu.V = 1; }
            else if (a == b)          { cpu.N = 0; cpu.Z = 1; cpu.C = 1; cpu.V = 0; }
            else if (a < b)           { cpu.N = 1; cpu.Z = 0; cpu.C = 0; cpu.V = 0; }
            else                      { cpu.N = 0; cpu.Z = 0; cpu.C = 1; cpu.V = 0; }
        }
        else if ((insn & 0x5F207C00u) == 0x1E204000u) { /* FP 1-src: FMOV/FABS/FNEG/FSQRT/FCVT */
            int ftype = (int)((insn >> 22) & 3u), opc = (int)((insn >> 15) & 0x3Fu);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            if (opc == 0) { /* FMOV reg */
                if (ftype == 1) cpu.v[rd].u[0] = cpu.v[rn].u[0];
                else cpu.v[rd].s[0] = cpu.v[rn].s[0];
            } else if (opc == 1) { /* FABS */
                if (ftype == 1) cpu.v[rd].d[0] = fabs(cpu.v[rn].d[0]);
                else cpu.v[rd].s[0] = fabsf(cpu.v[rn].s[0]);
            } else if (opc == 2) { /* FNEG */
                if (ftype == 1) cpu.v[rd].d[0] = -cpu.v[rn].d[0];
                else cpu.v[rd].s[0] = -cpu.v[rn].s[0];
            } else if (opc == 3) { /* FSQRT */
                if (ftype == 1) cpu.v[rd].d[0] = sqrt(cpu.v[rn].d[0]);
                else cpu.v[rd].s[0] = sqrtf(cpu.v[rn].s[0]);
            } else if (opc == 4) { /* FCVT -> S */
                cpu.v[rd].s[0] = (float)cpu.v[rn].d[0];
            } else if (opc == 5) { /* FCVT -> D */
                cpu.v[rd].d[0] = (double)cpu.v[rn].s[0];
            }
        }
        else if ((insn & 0x5F20FC00u) == 0x1E200000u) { /* Int <-> FP conversions & FMOV GPR<->FP */
            int sf = (int)(insn >> 31), ftype = (int)((insn >> 22) & 3u);
            int rmode = (int)((insn >> 19) & 3u), opc = (int)((insn >> 16) & 7u);
            int rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            if (rmode == 0 && opc == 2) { /* SCVTF */
                int64_t iv = sf ? (int64_t)get_reg_zr(&cpu, rn, 1) : (int64_t)(int32_t)get_reg_zr(&cpu, rn, 0);
                if (ftype == 1) cpu.v[rd].d[0] = (double)iv; else cpu.v[rd].s[0] = (float)iv;
            } else if (rmode == 0 && opc == 3) { /* UCVTF */
                uint64_t uv = get_reg_zr(&cpu, rn, sf);
                if (ftype == 1) cpu.v[rd].d[0] = (double)uv; else cpu.v[rd].s[0] = (float)uv;
            } else if (rmode == 3 && opc == 0) { /* FCVTZS */
                double dv = (ftype == 1) ? cpu.v[rn].d[0] : (double)cpu.v[rn].s[0];
                set_reg_zr(&cpu, rd, (uint64_t)(int64_t)dv, sf);
            } else if (rmode == 3 && opc == 1) { /* FCVTZU */
                double dv = (ftype == 1) ? cpu.v[rn].d[0] : (double)cpu.v[rn].s[0];
                set_reg_zr(&cpu, rd, (uint64_t)dv, sf);
            } else if (rmode == 0 && opc == 6) { /* FMOV GPR <- FP */
                set_reg_zr(&cpu, rd, cpu.v[rn].u[0], sf);
            } else if (rmode == 0 && opc == 7) { /* FMOV FP <- GPR */
                cpu.v[rd].u[0] = get_reg_zr(&cpu, rn, sf);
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
            }
            set_reg_zr(&cpu, rd, r, sf);
        }
        /* 23. Load/Store Exclusive & Acquire/Release (LDXR/STXR/LDAXR/STLXR/LDAR/STLR) */
        else if ((insn & 0x3F000000u) == 0x08000000u) {
            int size = (int)((insn >> 30) & 3u), o2 = (int)((insn >> 23) & 1u);
            int L = (int)((insn >> 22) & 1u), o1 = (int)((insn >> 21) & 1u);
            int rs = (int)((insn >> 16) & 31u), rn = (int)((insn >> 5) & 31u), rt = (int)(insn & 31u);
            size_t bytes = (size_t)1u << size;
            uint64_t addr = get_reg_sp(&cpu, rn, 1);
            if (!o1) {
                if (L) { /* LDXR / LDAXR / LDAR */
                    uint64_t v = 0;
                    memcpy(&v, (const void *)(uintptr_t)addr, bytes);
                    set_reg_zr(&cpu, rt, v, size == 3);
                } else { /* STXR / STLXR / STLR */
                    uint64_t v = get_reg_zr(&cpu, rt, size == 3);
                    memcpy((void *)(uintptr_t)addr, &v, bytes);
                    if (!o2) set_reg_zr(&cpu, rs, 0, 0); /* exclusive store succeeded (status=0) */
                }
            }
        }
        /* 24. Core 128-bit NEON SIMD (MOVI, ORR/AND/EOR/BIC, ADD/SUB vector) */
        else if ((insn & 0x9F200400u) == 0x0E200400u) { /* SIMD 3-same (ADD/SUB/AND/ORR/EOR) */
            int Q = (int)((insn >> 30) & 1u), U = (int)((insn >> 29) & 1u);
            int size = (int)((insn >> 22) & 3u), rm = (int)((insn >> 16) & 31u);
            int opc = (int)((insn >> 11) & 0x1Fu), rn = (int)((insn >> 5) & 31u), rd = (int)(insn & 31u);
            int nbytes = Q ? 16 : 8;
            uint8_t out[16] = {0};
            if (opc == 3) { /* bitwise: AND(U=0,sz=0), BIC(U=0,sz=1), ORR(U=0,sz=2), ORN(U=0,sz=3), EOR(U=1,sz=0) */
                for (int b = 0; b < nbytes; b++) {
                    uint8_t a = cpu.v[rn].b[b], c = cpu.v[rm].b[b];
                    if (!U && size == 0) out[b] = a & c;
                    else if (!U && size == 1) out[b] = (uint8_t)(a & ~c);
                    else if (!U && size == 2) out[b] = a | c;
                    else if (!U && size == 3) out[b] = (uint8_t)(a | ~c);
                    else if (U && size == 0) out[b] = a ^ c;
                }
            } else if (opc == 16) { /* ADD (U=0) / SUB (U=1) */
                int esz = 1 << size, lanes = nbytes / esz;
                for (int l = 0; l < lanes; l++) {
                    uint64_t a = 0, c = 0, r = 0;
                    memcpy(&a, cpu.v[rn].b + l * esz, (size_t)esz);
                    memcpy(&c, cpu.v[rm].b + l * esz, (size_t)esz);
                    r = U ? (a - c) : (a + c);
                    memcpy(out + l * esz, &r, (size_t)esz);
                }
            }
            memcpy(cpu.v[rd].b, out, 16);
        }
        else if ((insn & 0x9FF80C00u) == 0x0F000400u) { /* SIMD Modified Immediate (MOVI) */
            int Q = (int)((insn >> 30) & 1u), op = (int)((insn >> 29) & 1u);
            int cmode = (int)((insn >> 12) & 0xFu), rd = (int)(insn & 31u);
            uint8_t imm8 = (uint8_t)((((insn >> 16) & 7u) << 5) | ((insn >> 5) & 0x1Fu));
            memset(&cpu.v[rd], 0, 16);
            if (cmode == 0xE && op == 0) { /* MOVI .8B/.16B */
                memset(cpu.v[rd].b, imm8, Q ? 16 : 8);
            } else if (cmode == 0xE && op == 1) { /* MOVI .2D (bitmask per byte) */
                uint64_t pat = 0;
                for (int b = 0; b < 8; b++) if ((imm8 >> b) & 1u) pat |= 0xFFULL << (b * 8);
                cpu.v[rd].u[0] = pat;
                if (Q) cpu.v[rd].u[1] = pat;
            } else if ((cmode & 9) == 0) { /* MOVI .2S/.4S with LSL */
                uint32_t v = (uint32_t)imm8 << (((cmode >> 1) & 3) * 8);
                int lanes = Q ? 4 : 2;
                for (int l = 0; l < lanes; l++) memcpy(cpu.v[rd].b + l * 4, &v, 4);
            }
        }
        /* 25. System / Hints / MRS TPIDR_EL0 */
        else if ((insn & 0xFFFFF01Fu) == 0xD503201Fu || (insn & 0xFFFFF000u) == 0xD5033000u) {
            /* NOP / YIELD / HINT / DMB / DSB / ISB */
        }
        else if ((insn & 0xFFFFFFE0u) == 0xD53BD040u) { /* MRS Xt, TPIDR_EL0 */
            set_reg_zr(&cpu, (int)(insn & 31u), cpu.tpidr, 1);
        }
        else {
            fprintf(stderr, "[arm64] unsupported insn 0x%08x at pc=0x%llx\n",
                    insn, (unsigned long long)cpu.pc);
            free(stack);
            return -10;
        }
        cpu.pc = next_pc;
    }

    free(stack);
    return -11; /* step budget exceeded */
}
