/*
 * arm64_emu_test.c - Host unit tests for src/arm64_emu.c + src/arm64_jit.c:
 * - ARM64->x86_64 JIT vs Interpreter bit-for-bit equivalence
 * - 100,000-iteration tight loop native JIT self-chaining + low-RAM cache stats
 * - ADDS/SUBS flag capture (N/Z/C/V), CSEL, MADD, LDP/STP stack frames, SSE2 FP
 * - ARMv8.1 LSE Atomics (CAS, LDADD, SWP) & ARMv8.3 PAC/BTI/PRFM hints
 * - SMULH/UMULH, ADC, CCMP, NEON FP (.4S FADD/FMUL), NEON DUP/UMOV
 * - JNIEnv vtable callback interception
 */
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <stdio.h>
#include <string.h>

#include "../src/arm64_emu.h"
#include "../src/arm64_bitmap_pixels.h"
#include "../src/arm64_zlib_abi.h"
#include "../src/fd.h"
#include <zlib.h>

static int g_pass = 0, g_fail = 0;
static void check(const char *what, int ok) {
    if (ok) g_pass++;
    else { g_fail++; fprintf(stderr, "FAIL: %s\n", what); }
}

static SYSV uint64_t mock_jni_cb(int32_t slot, const uint64_t *xargs, const double *dargs, void *ud) {
    (void)dargs;
    int *called = (int *)ud;
    *called = slot;
    /* Slot 167 = NewStringUTF(env, const char *str) -> return magic handle 0x7777 + x1 */
    return 0x77770000ULL + (xargs[1] & 0xFFFFULL);
}

static void run_both_modes(const char *label, const uint32_t *code,
                           const uint64_t xargs[8], const double dargs[8],
                           uint64_t expect_x0, int check_d0, double expect_d0) {
    uint64_t r_interp = 0, r_jit = 0;
    double d_interp = 0.0, d_jit = 0.0;
    int rc_i, rc_j;

    afw_arm64_set_jit(0);
    rc_i = afw_arm64_exec((uint64_t)(uintptr_t)code, xargs, dargs, NULL, NULL, &r_interp, &d_interp);
    afw_arm64_set_jit(1);
    rc_j = afw_arm64_exec((uint64_t)(uintptr_t)code, xargs, dargs, NULL, NULL, &r_jit, &d_jit);

    check(label, rc_i == 0 && rc_j == 0 &&
          (!check_d0 ? (r_interp == expect_x0 && r_jit == expect_x0)
                     : (fabs(d_interp - expect_d0) < 1e-9 && fabs(d_jit - expect_d0) < 1e-9)));
}


/* Generate ELF fixtures rather than depending on Android image binaries.
 * All multi-byte fields are written explicitly little-endian. */
static void elf_put(uint8_t *p, uint64_t value, size_t n) {
    for (size_t i = 0; i < n; i++) p[i] = (uint8_t)(value >> (8u * i));
}
static void elf_fixture(uint8_t b[512]) {
    memset(b, 0, 512);
    memcpy(b, "\x7f""ELF", 4);
    b[4] = 2; b[5] = 1; b[6] = 1;
    elf_put(b + 16, 3, 2);    /* ET_DYN */
    elf_put(b + 18, 183, 2);  /* EM_AARCH64 */
    elf_put(b + 20, 1, 4);
    elf_put(b + 32, 64, 8);   /* program header offset */
    elf_put(b + 52, 64, 2);
    elf_put(b + 54, 56, 2);
    elf_put(b + 56, 2, 2);
    elf_put(b + 64, 1, 4);   /* PT_LOAD, maps whole file at VA 0 */
    elf_put(b + 68, 6, 4);
    elf_put(b + 96, 512, 8);
    elf_put(b + 104, 512, 8);
    elf_put(b + 112, 1, 8);
    elf_put(b + 120, 2, 4);  /* PT_DYNAMIC at 0x100 */
    elf_put(b + 128, 0x100, 8);
    elf_put(b + 136, 0x100, 8);
    elf_put(b + 152, 64, 8);
    elf_put(b + 160, 64, 8);
    elf_put(b + 168, 8, 8);
    elf_put(b + 0x100, 7, 8);   /* DT_RELA */
    elf_put(b + 0x108, 0x180, 8);
    elf_put(b + 0x110, 8, 8);   /* DT_RELASZ */
    elf_put(b + 0x118, 24, 8);
    elf_put(b + 0x120, 9, 8);   /* DT_RELAENT */
    elf_put(b + 0x128, 24, 8);
    /* 0x130: DT_NULL */
    elf_put(b + 0x180, 0x1c0, 8);
    elf_put(b + 0x188, 1027, 8); /* R_AARCH64_RELATIVE */
    elf_put(b + 0x190, 0x1d0, 8);
}
static void check_elf(const char *label, const uint8_t b[512], int valid) {
    const char *path = "afw-arm64-elf-fixture-test.tmp";
    FILE *f = fopen(path, "wb");
    int ok, handle;
    if (!f) { check(label, 0); return; }
    ok = fwrite(b, 1, 512, f) == 512;
    if (fclose(f) != 0) ok = 0;
    if (!ok) { remove(path); check(label, 0); return; }
    handle = afw_arm64_load(path);
    remove(path);
    ok = valid ? handle > 0 : handle < 0;
    if (handle > 0 && afw_arm64_unload(handle) != 0) ok = 0;
    check(label, ok);
}
static void test_elf_validation(void) {
    uint8_t b[512];
    elf_fixture(b);
    check_elf("valid ELF64 RELATIVE relocation accepted", b, 1);
    elf_fixture(b); b[5] = 2;
    check_elf("reject big-endian ELF", b, 0);
    elf_fixture(b); elf_put(b + 16, 2, 2);
    check_elf("reject ET_EXEC in shared-object loader", b, 0);
    elf_fixture(b); elf_put(b + 96, 513, 8);
    check_elf("reject PT_LOAD filesz > memsz", b, 0);
    elf_fixture(b); elf_put(b + 72, 1, 8);
    check_elf("reject PT_LOAD beyond end of file", b, 0);
    elf_fixture(b); elf_put(b + 112, 3, 8);
    check_elf("reject non-power-of-two PT_LOAD alignment", b, 0);
    elf_fixture(b); elf_put(b + 136, 0x140, 8);
    check_elf("reject PT_DYNAMIC not matching file-backed load mapping", b, 0);
    elf_fixture(b); elf_put(b + 0x130, 1, 8);
    check_elf("reject dynamic table without DT_NULL", b, 0);
    elf_fixture(b); elf_put(b + 0x118, 25, 8);
    check_elf("reject partial RELA record", b, 0);
    elf_fixture(b); elf_put(b + 0x128, 16, 8);
    check_elf("reject incorrect DT_RELAENT", b, 0);
    elf_fixture(b); elf_put(b + 0x108, 4090, 8);
    check_elf("reject RELA table outside allocated image", b, 0);
    elf_fixture(b); elf_put(b + 0x180, 4092, 8);
    check_elf("reject relocation write outside allocated image", b, 0);
    elf_fixture(b); elf_put(b + 0x188, 9999, 8);
    check_elf("reject unsupported relocation type", b, 0);
    elf_fixture(b); elf_put(b + 0x100, 36, 8); /* DT_RELR */
    elf_put(b + 0x110, 35, 8); elf_put(b + 0x118, 8, 8);
    elf_put(b + 0x120, 37, 8); elf_put(b + 0x128, 8, 8);
    elf_put(b + 0x180, 3, 8); /* bitmap without a preceding direct address */
    check_elf("reject RELR bitmap without base address", b, 0);
    elf_fixture(b);
    check_elf("valid ELF still accepted after malformed inputs", b, 1);
}


/* Three symbol-sized slots precede dynstr, but only two are in the hash
 * table's actual symbol count. The third is deliberately convincing padding. */
static void elf_symbol_fixture(uint8_t b[512], int gnu) {
    elf_fixture(b);
    memset(b + 0x100, 0, 0x100);
    elf_put(b + 152, 96, 8);
    elf_put(b + 160, 96, 8);
    elf_put(b + 0x100, 6, 8); elf_put(b + 0x108, 0x180, 8);
    elf_put(b + 0x110, 5, 8); elf_put(b + 0x118, 0x1d0, 8);
    elf_put(b + 0x120, 10, 8); elf_put(b + 0x128, 11, 8);
    elf_put(b + 0x130, 11, 8); elf_put(b + 0x138, 24, 8);
    elf_put(b + 0x140, gnu ? 0x6ffffef5 : 4, 8);
    elf_put(b + 0x148, 0x1e0, 8);
    elf_put(b + 0x198, 1, 4); b[0x19c] = 0x12;
    elf_put(b + 0x19e, 1, 2); elf_put(b + 0x1a0, 0x80, 8);
    elf_put(b + 0x1b0, 6, 4); b[0x1b4] = 0x12;
    elf_put(b + 0x1b6, 1, 2); elf_put(b + 0x1b8, 0x90, 8);
    memcpy(b + 0x1d0, "\0real\0fake\0", 11);
    if (gnu) {
        elf_put(b + 0x1e0, 1, 4); /* nbuckets */
        elf_put(b + 0x1e4, 1, 4); /* symoffset */
        elf_put(b + 0x1e8, 1, 4); /* bloom size */
        elf_put(b + 0x1ec, 5, 4);
        elf_put(b + 0x1f8, 1, 4); /* bucket */
        elf_put(b + 0x1fc, 1, 4); /* terminal chain */
    } else {
        elf_put(b + 0x1e0, 1, 4); /* nbuckets */
        elf_put(b + 0x1e4, 2, 4); /* nchain */
        elf_put(b + 0x1e8, 1, 4); /* bucket */
    }
}
static void check_symbol_count(const char *label, int gnu) {
    uint8_t b[512];
    const char *path = "afw-arm64-symbol-fixture-test.tmp";
    FILE *f;
    int ok, handle;
    char names[32] = {0};
    elf_symbol_fixture(b, gnu);
    f = fopen(path, "wb");
    if (!f) { check(label, 0); return; }
    ok = fwrite(b, 1, sizeof b, f) == sizeof b;
    if (fclose(f) != 0) ok = 0;
    if (!ok) { remove(path); check(label, 0); return; }
    handle = afw_arm64_load(path);
    remove(path);
    ok = handle > 0 &&
         afw_arm64_sym(handle, "real") != 0 &&
         afw_arm64_sym(handle, "fake") == 0 &&
         afw_arm64_list_exports(handle, NULL, names, sizeof names) == 1 &&
         strcmp(names, "real") == 0;
    if (handle > 0 && afw_arm64_unload(handle) != 0) ok = 0;
    check(label, ok);
}
static void test_elf_symbols(void) {
    uint8_t b[512];
    check_symbol_count("DT_HASH counts only actual dynamic symbols", 0);
    check_symbol_count("DT_GNU_HASH counts only actual dynamic symbols", 1);
    elf_symbol_fixture(b, 0); elf_put(b + 0x1e4, 4, 4);
    check_elf("reject DT_HASH nchain beyond symbol capacity", b, 0);
    elf_symbol_fixture(b, 0); elf_put(b + 0x1e8, 2, 4);
    check_elf("reject DT_HASH invalid bucket index", b, 0);
    elf_symbol_fixture(b, 0); elf_put(b + 0x1e0, 0xffffffffu, 4);
    check_elf("reject DT_HASH oversized bucket table", b, 0);
    elf_symbol_fixture(b, 1); elf_put(b + 0x1e8, 0, 4);
    check_elf("reject DT_GNU_HASH zero bloom size", b, 0);
    elf_symbol_fixture(b, 1); elf_put(b + 0x1e8, 3, 4);
    check_elf("reject DT_GNU_HASH non-power-of-two bloom size", b, 0);
    elf_symbol_fixture(b, 1); elf_put(b + 0x1e0, 0xffffffffu, 4);
    check_elf("reject DT_GNU_HASH oversized bucket table", b, 0);
    elf_symbol_fixture(b, 1); elf_put(b + 0x1f8, 3, 4);
    check_elf("reject DT_GNU_HASH bucket beyond symbol capacity", b, 0);
    elf_symbol_fixture(b, 1); elf_put(b + 0x1fc, 0, 4);
    check_elf("reject unterminated final GNU hash chain", b, 0);
    elf_symbol_fixture(b, 0); elf_put(b + 0x138, 8, 8);
    check_elf("reject wrong DT_SYMENT", b, 0);
    elf_symbol_fixture(b, 0); elf_put(b + 0x128, 4096, 8);
    check_elf("reject DT_STRSZ outside image", b, 0);
    elf_symbol_fixture(b, 0); elf_put(b + 0x100, 1, 8);
    check_elf("reject string/hash table without DT_SYMTAB", b, 0);
    check_symbol_count("valid dynamic symbols after rejected metadata", 1);
}


/* A packed table in the padding after the two actual symbols. Relocations
 * write to 0x70/0x78; these bytes are inspected through the exported symbol.
 * The load headers have already been parsed before relocation is applied. */
static void elf_aps2_fixture(uint8_t b[512], const uint8_t *stream, size_t n) {
    elf_symbol_fixture(b, 0);
    elf_put(b + 152, 128, 8);
    elf_put(b + 160, 128, 8);
    elf_put(b + 0x150, 0x60000011, 8);
    elf_put(b + 0x158, 0x1b0, 8);
    elf_put(b + 0x160, 0x60000012, 8);
    elf_put(b + 0x168, n, 8);
    elf_put(b + 0x1a0, 0x70, 8); /* "real" points to first relocation */
    memset(b + 0x1b0, 0, 32);
    memcpy(b + 0x1b0, stream, n);
}
static void check_aps2_values(const char *label, const uint8_t *stream,
                              size_t n, uint64_t first, uint64_t second) {
    uint8_t b[512];
    const char *path = "afw-arm64-aps2-fixture-test.tmp";
    FILE *f;
    int ok, handle;
    uint64_t addr, vals[2];
    elf_aps2_fixture(b, stream, n);
    f = fopen(path, "wb");
    if (!f) { check(label, 0); return; }
    ok = fwrite(b, 1, sizeof b, f) == sizeof b;
    if (fclose(f) != 0) ok = 0;
    if (!ok) { remove(path); check(label, 0); return; }
    handle = afw_arm64_load(path);
    remove(path);
    addr = handle > 0 ? afw_arm64_sym(handle, "real") : 0;
    ok = addr != 0;
    if (ok) {
        memcpy(vals, (const void *)(uintptr_t)addr, sizeof vals);
        ok = vals[0] == addr - 0x70 + first &&
             vals[1] == addr - 0x70 + second;
    }
    if (handle > 0 && afw_arm64_unload(handle) != 0) ok = 0;
    check(label, ok);
}
static void test_elf_aps2(void) {
    /* count=2, initial=0x68, group=2, flags=11 (grouped info/stride,
     * separate addend deltas), stride=8, R_AARCH64_RELATIVE=1027,
     * addend=0x80 then -8 -> 0x78. */
    static const uint8_t mixed[] = {
        'A','P','S','2', 2, 0xe8,0x00, 2,11,8,0x83,0x08,0x80,0x01,0x78
    };
    /* Fully grouped values: addend applied once for the whole group. */
    static const uint8_t grouped[] = {
        'A','P','S','2', 2, 0xe8,0x00, 2,15,8,0x83,0x08,0x80,0x01
    };
    /* Two groups: first supplies addend, second resets it to zero. */
    static const uint8_t reset[] = {
        'A','P','S','2', 2, 0xe8,0x00, 1,8,8,0x83,0x08,0x80,0x01,
        1,0,8,0x83,0x08
    };
    uint8_t b[512], bad[sizeof mixed];
    check_aps2_values("APS2 per-record signed addend deltas", mixed, sizeof mixed, 0x80, 0x78);
    check_aps2_values("APS2 fully grouped addend and offset", grouped, sizeof grouped, 0x80, 0x80);
    check_aps2_values("APS2 ungrouped records and addend reset", reset, sizeof reset, 0x80, 0);
    elf_aps2_fixture(b, mixed, sizeof mixed - 1);
    check_elf("reject truncated APS2 stream", b, 0);
    memcpy(bad, mixed, sizeof bad); bad[0] = 'X';
    elf_aps2_fixture(b, bad, sizeof bad);
    check_elf("reject invalid APS2 signature", b, 0);
    memcpy(bad, mixed, sizeof bad); bad[7] = 0;
    elf_aps2_fixture(b, bad, sizeof bad);
    check_elf("reject zero APS2 group size", b, 0);
    memcpy(bad, mixed, sizeof bad); bad[7] = 3;
    elf_aps2_fixture(b, bad, sizeof bad);
    check_elf("reject APS2 group exceeds relocation count", b, 0);
    memcpy(bad, mixed, sizeof bad); bad[8] = 16;
    elf_aps2_fixture(b, bad, sizeof bad);
    check_elf("reject unknown APS2 group flags", b, 0);
    memcpy(bad, mixed, sizeof bad); bad[8] = 7;
    elf_aps2_fixture(b, bad, sizeof bad);
    check_elf("reject grouped addend without HAS_ADDEND", b, 0);
    memcpy(bad, mixed, sizeof bad); bad[4] = 1; bad[7] = 1;
    elf_aps2_fixture(b, bad, sizeof bad);
    check_elf("reject trailing bytes in APS2 stream", b, 0);
    elf_aps2_fixture(b, mixed, sizeof mixed); elf_put(b + 0x160, 1, 8);
    check_elf("reject APS2 pointer without size tag", b, 0);
    elf_aps2_fixture(b, mixed, sizeof mixed); elf_put(b + 0x168, 4096, 8);
    check_elf("reject APS2 data outside mapped image", b, 0);
    check_aps2_values("valid APS2 after malformed streams", mixed, sizeof mixed, 0x80, 0x78);
}


/* Consumer imports "real" from a separately loaded provider and exports
 * "fake", an eight-byte slot containing the relocated external pointer. */
static void elf_dependency_fixture(uint8_t b[512], int64_t addend) {
    elf_symbol_fixture(b, 0);
    memmove(b + 0xb0, b + 0x100, 96);
    elf_put(b + 128, 0xb0, 8);
    elf_put(b + 136, 0xb0, 8);
    elf_put(b + 152, 144, 8);
    elf_put(b + 160, 144, 8);
    elf_put(b + 0x100, 7, 8); elf_put(b + 0x108, 0x150, 8);
    elf_put(b + 0x110, 8, 8); elf_put(b + 0x118, 24, 8);
    elf_put(b + 0x120, 9, 8); elf_put(b + 0x128, 24, 8);
    memset(b + 0x130, 0, 16); /* DT_NULL */
    elf_put(b + 0x150, 0x1c8, 8);
    elf_put(b + 0x158, (UINT64_C(1) << 32) | 257u, 8); /* sym=1, ABS64 */
    elf_put(b + 0x160, (uint64_t)addend, 8);
    elf_put(b + 0x19e, 0, 2); elf_put(b + 0x1a0, 0, 8); /* real undefined */
    elf_put(b + 0x1b8, 0x1c8, 8); /* fake defined */
    elf_put(b + 0x1e4, 3, 4); /* three actual symbols */
    elf_put(b + 0x1f0, 2, 4); /* valid chain index */
}
static int load_dependency_fixture(const uint8_t b[512]) {
    const char *path = "afw-arm64-dependency-fixture-test.tmp";
    FILE *f = fopen(path, "wb");
    int ok, handle;
    if (!f) return -1;
    ok = fwrite(b, 1, 512, f) == 512;
    if (fclose(f) != 0) ok = 0;
    if (!ok) { remove(path); return -1; }
    handle = afw_arm64_load(path);
    remove(path);
    return handle;
}
static void test_elf_dependencies(void) {
    uint8_t b[512];
    int provider, consumer, negative;
    uint64_t addr = 0, slot = 0, value = 0;
    elf_dependency_fixture(b, 8);
    check_elf("reject nonzero addend for unresolved synthetic import", b, 0);
    elf_symbol_fixture(b, 0);
    provider = load_dependency_fixture(b);
    check("cross-library provider loads", provider > 0);
    if (provider <= 0) return;
    addr = afw_arm64_sym(provider, "real");
    elf_dependency_fixture(b, 8);
    consumer = load_dependency_fixture(b);
    check("cross-library ABS64 consumer loads", consumer > 0);
    if (consumer > 0) {
        slot = afw_arm64_sym(consumer, "fake");
        if (slot) memcpy(&value, (const void *)(uintptr_t)slot, 8);
        check("cross-library ABS64 relocation preserves positive addend",
              addr && slot && value == addr + 8);
    }
    elf_dependency_fixture(b, -8);
    negative = load_dependency_fixture(b);
    check("cross-library negative addend consumer loads", negative > 0);
    if (negative > 0) {
        slot = afw_arm64_sym(negative, "fake");
        value = 0;
        if (slot) memcpy(&value, (const void *)(uintptr_t)slot, 8);
        check("cross-library ABS64 relocation preserves negative addend",
              addr && slot && value == addr - 8);
    }
    /* Multiple consumers must independently pin the same provider. */
    if (consumer > 0 && negative > 0) {
        int rc = afw_arm64_unload(provider);
        check("provider unload refused with two live consumers", rc == -2);
        if (rc == 0) provider = -1;
        check("first consumer unload succeeds", afw_arm64_unload(consumer) == 0);
        consumer = -1;
        if (provider > 0) {
            rc = afw_arm64_unload(provider);
            check("provider still pinned by second consumer", rc == -2);
            if (rc == 0) provider = -1;
        }
    }
    if (consumer > 0) check("consumer unload succeeds", afw_arm64_unload(consumer) == 0);
    if (negative > 0) check("last consumer unload succeeds", afw_arm64_unload(negative) == 0);
    if (provider > 0) check("provider unload succeeds after all consumers",
                            afw_arm64_unload(provider) == 0);
}


/* Obtain a real import sentinel through the normal loader, then invoke it
 * with the public CPU interface. No test-only hook into the import table. */
static int load_checked_import(const char *name, uint64_t *pc) {
    uint8_t b[1024] = {0};
    size_t n = strlen(name);
    uint64_t slot;
    int handle;
    *pc = 0;
    /* Match the loader's 96-byte import-name slot. Keep dynstr and
     * DT_HASH in separate regions, outside the relocation destination. */
    if (!n || n >= 96) return -1;
    elf_dependency_fixture(b, 0);
    elf_put(b + 96, sizeof b, 8);
    elf_put(b + 104, sizeof b, 8);
    elf_put(b + 0xc8, 0x200, 8); /* DT_STRTAB */
    memcpy(b + 0x201, name, n);
    b[0x202 + n] = 'p';
    elf_put(b + 0x1b0, n + 2, 4);
    elf_put(b + 0xd8, n + 4, 8); /* DT_STRSZ */
    elf_put(b + 0xf8, 0x300, 8); /* DT_HASH */
    elf_put(b + 0x300, 1, 4); elf_put(b + 0x304, 3, 4);
    elf_put(b + 0x308, 1, 4); elf_put(b + 0x310, 2, 4);
    const char *path = "afw-arm64-import-fixture-test.tmp";
    FILE *stream = fopen(path, "wb");
    if (!stream) return -1;
    int ok = fwrite(b, 1, sizeof b, stream) == sizeof b;
    if (fclose(stream) != 0) ok = 0;
    if (!ok) { remove(path); return -1; }
    handle = afw_arm64_load(path);
    remove(path);
    if (handle <= 0) return handle;
    slot = afw_arm64_sym(handle, "p");
    if (!slot) { afw_arm64_unload(handle); return -1; }
    memcpy(pc, (const void *)(uintptr_t)slot, 8);
    return handle;
}

static void test_import_fixture_name_lengths(void) {
    char name[97];
    uint64_t first = 0, second = 0, rejected = 1;
    memset(name, 'a', 95); name[95] = 0;
    int a = load_checked_import(name, &first);
    name[94] = 'b';
    int b = load_checked_import(name, &second);
    check("95-byte import names relocate without truncation",
          a > 0 && b > 0 && first != 0 && second != 0 && first != second);
    name[95] = 'c'; name[96] = 0;
    check("96-byte import name rejected by fixture contract",
          load_checked_import(name, &rejected) < 0 && rejected == 0);
    if (a > 0) check("first long-name fixture unloads", afw_arm64_unload(a) == 0);
    if (b > 0) check("second long-name fixture unloads", afw_arm64_unload(b) == 0);
}
/* Exercise the real relocated import paths. LeakSanitizer detects a
 * regression to the old no-op sdallocx behavior on the Linux gate. */
static void test_zlib_import_dispatch(void) {
    static const char *names[] = {"deflateInit_", "deflate", "deflateEnd",
        "inflateInit_", "inflate", "inflateEnd", "crc32", "inflateReset2"};
    uint64_t pc[8] = {0};
    int handles[8], ok = 1;
    for (int i = 0; i < 8; ++i) {
        handles[i] = load_checked_import(names[i], &pc[i]);
        if (handles[i] <= 0 || !pc[i]) ok = 0;
    }
    check("zlib imports resolve via ELF relocation", ok);
    if (ok) {
        const uint8_t input[] = "ARM64 imported zlib roundtrip";
        uint8_t packed[128] = {0}, output[128] = {0};
        afw_arm64_z_stream g = {0};
        uint64_t x[8] = {(uint64_t)(uintptr_t)&g, 6, (uint64_t)(uintptr_t)"1.2", 112}, r = 0;
        int rc = afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &r, NULL);
        check("imported deflate init", rc == 0 && (int32_t)r == Z_OK);
        if (rc == 0 && (int32_t)r == Z_OK) {
            g.next_in = (uint64_t)(uintptr_t)input; g.avail_in = sizeof input;
            g.next_out = (uint64_t)(uintptr_t)packed; g.avail_out = sizeof packed;
            x[1] = Z_FINISH;
            check("imported deflate step", afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                (int32_t)r == Z_STREAM_END && g.total_in == sizeof input);
            uint64_t n = g.total_out;
            check("imported deflate end", afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                (int32_t)r == Z_OK && !g.state);
            memset(&g, 0, sizeof g);
            x[1] = (uint64_t)(uintptr_t)"1.2"; x[2] = 112;
            rc = afw_arm64_exec(pc[3], x, NULL, NULL, NULL, &r, NULL);
            check("imported inflate init", rc == 0 && (int32_t)r == Z_OK);
            if (rc == 0 && (int32_t)r == Z_OK) {
                g.next_in = (uint64_t)(uintptr_t)packed; g.avail_in = (uint32_t)n;
                g.next_out = (uint64_t)(uintptr_t)output; g.avail_out = sizeof output;
                x[1] = Z_FINISH;
                check("wrong zlib operation family rejected",
                    afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == 0 && (int32_t)r == Z_STREAM_ERROR);
                check("unsupported zlib operation fails explicitly",
                    afw_arm64_exec(pc[7], x, NULL, NULL, NULL, &r, NULL) == 0 && (int32_t)r == Z_STREAM_ERROR);
                check("imported inflate step", afw_arm64_exec(pc[4], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                    (int32_t)r == Z_STREAM_END && g.total_out == sizeof input && !memcmp(input, output, sizeof input));
                check("imported inflate end", afw_arm64_exec(pc[5], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                    (int32_t)r == Z_OK && !g.state);
                check("stale imported stream rejected",
                    afw_arm64_exec(pc[5], x, NULL, NULL, NULL, &r, NULL) == 0 && (int32_t)r == Z_STREAM_ERROR);
            }
        }
        x[0] = 0; x[1] = (uint64_t)(uintptr_t)"123456789"; x[2] = 9;
        check("imported crc32 known vector", afw_arm64_exec(pc[6], x, NULL, NULL, NULL, &r, NULL) == 0 &&
              r == UINT64_C(0xcbf43926));
    }
    for (int i = 0; i < 8; ++i)
        if (handles[i] > 0) check("zlib import fixture unload", afw_arm64_unload(handles[i]) == 0);
}

static void test_zlib_bound_import(void) {
    const char *names[] = {"deflateInit_", "deflateBound", "deflateEnd"};
    int handles[3], ok = 1;
    uint64_t pc[3] = {0};
    for (int i = 0; i < 3; ++i) {
        handles[i] = load_checked_import(names[i], &pc[i]);
        if (handles[i] <= 0 || !pc[i]) ok = 0;
    }
    check("deflateBound import relocated", ok);
    if (ok) {
        afw_arm64_z_stream g = {0};
        uint64_t x[8] = {(uint64_t)(uintptr_t)&g, 6, (uint64_t)(uintptr_t)"1.2", 112}, r = 0;
        int rc = afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &r, NULL);
        check("bound stream init", rc == 0 && (int32_t)r == Z_OK);
        if (rc == 0 && (int32_t)r == Z_OK) {
            x[1] = 32768;
            check("deflateBound import returns unsigned bound",
                  afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == 0 && r > x[1] && r < 65536);
            x[1] = UINT64_C(0x100000000);
            check("oversized bound fails rather than returning a wrapped size",
                  afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == -12);
            check("bound stream end", afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 && (int32_t)r == Z_OK);
            x[1] = 10;
            check("bound rejects stale stream", afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == -12);
        }
    }
    for (int i = 0; i < 3; ++i) if (handles[i] > 0)
        check("bound import fixture unload", afw_arm64_unload(handles[i]) == 0);
}

/* Exercise MuPDF's remaining audited libm imports through the ELF
 * relocation and raw AAPCS64 register interface, not host-only calls. */
static void test_mupdf_math_imports(void) {
    static const char *names[] = {"log2", "ldexp", "acosf", "ldexpf",
                                 "hypotf", "sincos", "sincosf"};
    for (size_t i = 0; i < sizeof names / sizeof names[0]; ++i) {
        uint64_t pc = 0;
        int h = load_checked_import(names[i], &pc);
        check("MuPDF libm import relocation", h > 0 && pc != 0);
        if (h <= 0) continue;
        for (int jit = 0; jit <= 1 && pc; ++jit) {
            afw_arm64_set_jit(jit);
            afw_arm64_call_args a = {0};
            afw_arm64_call_result r = {0};
            double d = i == 0 ? 8.0 : i == 1 ? 12.0 : -0.75;
            float f = i == 2 ? 0.5f : i == 3 ? 12.0f : i == 4 ? 3.0f : -0.75f;
            float second = 4.0f;
            double ds = 99.0, dc = 99.0;
            float fs = 99.0f, fc = 99.0f;
            a.v[0][1] = UINT64_MAX;
            a.v[0][0] = UINT64_MAX;
            if (i == 0 || i == 1 || i == 5) memcpy(a.v[0], &d, sizeof d);
            else memcpy(a.v[0], &f, sizeof f);
            memcpy(a.v[1], &second, sizeof second);
            /* W0 holds the exponent. Deliberately poison the upper half. */
            a.x[0] = UINT64_C(0x12345678fffffffe);
            if (i == 5 || i == 6) {
                a.x[0] = (uint64_t)(uintptr_t)(i == 5 ? (void *)&ds : (void *)&fs);
                a.x[1] = (uint64_t)(uintptr_t)(i == 5 ? (void *)&dc : (void *)&fc);
            }
            int rc = afw_arm64_exec_raw(pc, &a, NULL, NULL, &r);
            int ok = rc == 0;
            if (i <= 1) {
                double actual = 0, expected = i == 0 ? log2(d) : ldexp(d, -2);
                memcpy(&actual, r.v[0], sizeof actual);
                ok = ok && fabs(actual - expected) < 1e-12 && r.v[0][1] == 0;
            } else if (i <= 4) {
                float actual = 0, expected = i == 2 ? acosf(f) : i == 3 ? ldexpf(f, -2) : hypotf(f, second);
                memcpy(&actual, r.v[0], sizeof actual);
                ok = ok && fabsf(actual - expected) < 1e-6f &&
                     (r.v[0][0] >> 32) == 0 && r.v[0][1] == 0;
            } else if (i == 5) {
                ok = ok && fabs(ds - sin(d)) < 1e-12 && fabs(dc - cos(d)) < 1e-12;
            } else {
                ok = ok && fabsf(fs - sinf(f)) < 1e-6f && fabsf(fc - cosf(f)) < 1e-6f;
            }
            check("MuPDF libm AAPCS64 values and result registers", ok);
            if (i >= 5) {
                a.x[1] = 0;
                check("sincos rejects null output before writes",
                    afw_arm64_exec_raw(pc, &a, NULL, NULL, &r) == -12);
            }
        }
        check("MuPDF libm fixture unload", afw_arm64_unload(h) == 0);
    }
    afw_arm64_set_jit(1);
}

typedef struct { uint64_t pc, address; int ok; } guest_errno_probe;

static void test_guest_errno_worker(void *ud) {
    guest_errno_probe *p = (guest_errno_probe *)ud;
    uint64_t again = 0;
    if (afw_arm64_exec(p->pc, NULL, NULL, NULL, NULL, &p->address, NULL) ||
        p->address < 4096) return;
    int32_t *value = (int32_t *)(uintptr_t)p->address;
    if (*value != 0) return;
    *value = 91;
    p->ok = afw_arm64_exec(p->pc, NULL, NULL, NULL, NULL, &again, NULL) == 0 &&
            again == p->address && *value == 91;
}

static void test_guest_errno(void) {
    uint64_t pc = 0, addr = 0;
    int h = load_checked_import("__errno", &pc);
    check("Bionic errno import relocation", h > 0 && pc != 0);
    if (h <= 0) return;
    int rc = pc ? afw_arm64_exec(pc, NULL, NULL, NULL, NULL, &addr, NULL) : -1;
    check("Bionic errno returns writable guest TLS", rc == 0 && addr >= 4096);
    if (!rc && addr >= 4096) {
        int32_t *value = (int32_t *)(uintptr_t)addr;
        int32_t previous = *value;
        *value = 73;
        for (int jit = 0; jit <= 1; ++jit) {
            uint64_t again = 0;
            afw_arm64_set_jit(jit);
            check("Bionic errno persists across invocations",
                afw_arm64_exec(pc, NULL, NULL, NULL, NULL, &again, NULL) == 0 &&
                again == addr && *value == 73);
        }
        guest_errno_probe p = {pc, 0, 0};
        afw_os_thread t;
        int started = afw_os_thread_start(test_guest_errno_worker, &p, &t) == 0;
        int joined = started && afw_os_thread_join(t) == 0;
        check("Bionic errno independent per host thread",
              joined && p.ok && p.address != addr && *value == 73);
        *value = previous;
    }
    afw_arm64_set_jit(1);
    check("Bionic errno fixture unload", afw_arm64_unload(h) == 0);
}

/* Real ELF relocation -> import dispatcher -> host CSPRNG. Check that
 * output is written only in the requested range and errors are not success. */
static void test_guest_entropy(void) {
    static const char *names[] = {"arc4random_buf", "getentropy", "getrandom", "__errno"};
    uint64_t pc[4] = {0};
    int h[4], ready = 1;
    for (int i = 0; i < 4; ++i) {
        h[i] = load_checked_import(names[i], &pc[i]);
        if (h[i] <= 0 || !pc[i]) ready = 0;
    }
    check("guest entropy imports relocated", ready);
    if (ready) {
        uint64_t addr = 0, r = 0;
        int rc = afw_arm64_exec(pc[3], NULL, NULL, NULL, NULL, &addr, NULL);
        check("guest entropy errno storage available", rc == 0 && addr >= 4096);
        if (!rc && addr >= 4096) {
            int32_t *err = (int32_t *)(uintptr_t)addr;
            int32_t saved = *err;
            for (int jit = 0; jit <= 1; ++jit) {
                afw_arm64_set_jit(jit);
                for (int i = 0; i < 3; ++i) {
                    uint8_t a[34], b[34], initial[32];
                    memset(a, 0xa5, sizeof a); memset(b, 0xa5, sizeof b);
                    memset(initial, 0xa5, sizeof initial);
                    uint64_t x[8] = {(uint64_t)(uintptr_t)(a + 1), 32, 0};
                    int ok = afw_arm64_exec(pc[i], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                             (i == 0 || r == (i == 1 ? 0 : 32));
                    x[0] = (uint64_t)(uintptr_t)(b + 1);
                    ok = ok && afw_arm64_exec(pc[i], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                         (i == 0 || r == (i == 1 ? 0 : 32));
                    check("guest entropy fills requested bytes with fresh OS randomness",
                          ok && a[0] == 0xa5 && a[33] == 0xa5 &&
                          b[0] == 0xa5 && b[33] == 0xa5 &&
                          memcmp(a + 1, initial, 32) != 0 &&
                          memcmp(b + 1, initial, 32) != 0 &&
                          memcmp(a + 1, b + 1, 32) != 0);
                    x[0] = 0; x[1] = 0;
                    check("guest entropy accepts zero length",
                          afw_arm64_exec(pc[i], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                          (i == 0 || r == 0));
                    x[1] = 1;
                    rc = afw_arm64_exec(pc[i], x, NULL, NULL, NULL, &r, NULL);
                    check("guest entropy rejects null nonempty buffer",
                          *err == 14 && (i == 0 ? rc == -12 : rc == 0 && r == UINT64_MAX));
                    x[0] = UINT64_MAX - 1; x[1] = 4;
                    rc = afw_arm64_exec(pc[i], x, NULL, NULL, NULL, &r, NULL);
                    check("guest entropy rejects wrapping pointer",
                          *err == 14 && (i == 0 ? rc == -12 : rc == 0 && r == UINT64_MAX));
                }
                uint8_t guard[257];
                memset(guard, 0x5a, sizeof guard);
                uint64_t x[8] = {(uint64_t)(uintptr_t)guard, sizeof guard, 0};
                check("getentropy rejects oversized request",
                      afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                      r == UINT64_MAX && *err == 5);
                x[1] = 1; x[2] = 2;
                check("getrandom rejects unsupported source flag",
                      afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                      r == UINT64_MAX && *err == 22);
                int unchanged = 1;
                for (size_t j = 0; j < sizeof guard; ++j)
                    if (guard[j] != 0x5a) unchanged = 0;
                check("rejected entropy requests do not write output", unchanged);
                x[2] = 1;
                check("getrandom supports nonblocking flag",
                      afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 1);
            }
            *err = saved;
        }
    }
    for (int i = 0; i < 4; ++i) if (h[i] > 0)
        check("guest entropy fixture unload", afw_arm64_unload(h[i]) == 0);
    afw_arm64_set_jit(1);
}

static void test_guest_fd_imports(void) {
    static const char *names[] = {"open", "read", "__read_chk", "close", "lseek", "write", "__errno"};
    int h[7], ok = 1;
    uint64_t pc[7] = {0};
    for (int i = 0; i < 7; ++i) {
        h[i] = load_checked_import(names[i], &pc[i]);
        if (h[i] <= 0 || !pc[i]) ok = 0;
    }
    check("guest FD imports relocated", ok);
    if (ok) {
        uint64_t e = 0, r = 0;
        int rc = afw_arm64_exec(pc[6], NULL, NULL, NULL, NULL, &e, NULL);
        if (!rc && e >= 4096) {
            int32_t *err = (int32_t *)(uintptr_t)e, saved = *err;
            for (int jit = 0; jit <= 1; ++jit) {
                afw_arm64_set_jit(jit);
                uint64_t x[8] = {(uint64_t)(uintptr_t)"/dev/urandom", 0x80000};
                rc = afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &r, NULL);
                check("guest opens OS-backed urandom", rc == 0 && r < AFW_MAX_FDS);
                if (rc || r >= AFW_MAX_FDS) continue;
                int64_t fd = (int64_t)r;
                uint8_t a[18], b[18], unchanged[16];
                memset(a, 0xa5, sizeof a); memset(b, 0xa5, sizeof b);
                memset(unchanged, 0xa5, sizeof unchanged);
                x[0] = (uint64_t)fd; x[1] = (uint64_t)(uintptr_t)(a + 1); x[2] = 16; x[3] = 16;
                check("guest checked read returns real bytes",
                    afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 16 &&
                    a[0] == 0xa5 && a[17] == 0xa5 && memcmp(a + 1, unchanged, 16));
                x[1] = (uint64_t)(uintptr_t)(b + 1); x[3] = 15;
                check("guest checked read rejects overflow before write",
                    afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == -12 &&
                    !memcmp(b + 1, unchanged, 16));
                check("shared FD table produces fresh entropy",
                    afw_fd_read(fd, b + 1, 16) == 16 &&
                    b[0] == 0xa5 && b[17] == 0xa5 && memcmp(a + 1, b + 1, 16));
                check("read-only urandom rejects writes",
                    afw_arm64_exec(pc[5], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                    r == UINT64_MAX && *err == 9);
                x[1] = 0; x[2] = 0;
                check("guest random device seek",
                    afw_arm64_exec(pc[4], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 0);
                check("guest closes shared FD",
                    afw_arm64_exec(pc[3], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                    (int32_t)r == 0 && afw_fd_read(fd, a, 1) == -9);
                x[1] = (uint64_t)(uintptr_t)a; x[2] = 1;
                check("guest read closed FD translates EBADF",
                    afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                    r == UINT64_MAX && *err == 9);
            }
            *err = saved;
        } else check("guest FD errno available", 0);
    }
    for (int i = 0; i < 7; ++i) if (h[i] > 0)
        check("guest FD fixture unload", afw_arm64_unload(h[i]) == 0);
    afw_arm64_set_jit(1);
}

typedef struct {
    uint64_t lock, unlock, trylock;
    int32_t *mutex;
    int *counter;
    int mode, ok;
} mutex_test_thread;

static int mutex_call(uint64_t pc, int32_t *m, uint64_t attr) {
    uint64_t x[8] = {(uint64_t)(uintptr_t)m, attr}, r = UINT64_MAX;
    int rc = afw_arm64_exec(pc, x, NULL, NULL, NULL, &r, NULL);
    return rc ? -1 : (int32_t)r;
}

static void mutex_test_worker(void *ud) {
    mutex_test_thread *p = (mutex_test_thread *)ud;
    if (p->mode == 0) {
        p->ok = mutex_call(p->trylock, p->mutex, 0) == 16 &&
                mutex_call(p->unlock, p->mutex, 0) == 1;
        return;
    }
    for (int i = 0; i < 32; ++i) {
        if (mutex_call(p->lock, p->mutex, 0) != 0) return;
        ++*p->counter;
        if (mutex_call(p->unlock, p->mutex, 0) != 0) return;
    }
    p->ok = 1;
}

static void test_guest_mutex(void) {
    const char *names[] = {"pthread_mutex_init", "pthread_mutex_lock",
        "pthread_mutex_trylock", "pthread_mutex_unlock", "pthread_mutex_destroy"};
    uint64_t pc[5] = {0};
    int h[5], ok = 1;
    for (int i = 0; i < 5; ++i) {
        h[i] = load_checked_import(names[i], &pc[i]);
        if (h[i] <= 0 || !pc[i]) ok = 0;
    }
    check("guest mutex imports relocated", ok);
    if (ok) {
        for (int jit = 0; jit <= 1; ++jit) {
            afw_arm64_set_jit(jit);
            int32_t buf[12] = {0}, attr = 1;
            int32_t *m = buf + 1;
            buf[0] = buf[11] = 0x12345678;
            check("guest static normal mutex acquires", mutex_call(pc[1], m, 0) == 0);
            check("guest trylock detects busy mutex", mutex_call(pc[2], m, 0) == 16);
            check("guest recursive normal lock rejects deadlock", mutex_call(pc[1], m, 0) == 35);
            check("guest destroy rejects locked mutex", mutex_call(pc[4], m, 0) == 16);
            check("guest mutex owner releases", mutex_call(pc[3], m, 0) == 0);
            check("guest mutex trylock acquires after release", mutex_call(pc[2], m, 0) == 0);
            check("guest mutex releases again", mutex_call(pc[3], m, 0) == 0);
            check("guest destroy marks unlocked mutex", mutex_call(pc[4], m, 0) == 0);
            check("guest destroyed mutex rejects lock", mutex_call(pc[1], m, 0) == 22);
            check("guest unsupported mutex attribute rejected",
                  mutex_call(pc[0], m, (uint64_t)(uintptr_t)&attr) == 95);
            check("guest mutex init resets 40-byte object",
                  mutex_call(pc[0], m, 0) == 0 && m[0] == 0 &&
                  buf[0] == 0x12345678 && buf[11] == 0x12345678);
            m[0] = 0x4000;
            check("guest recursive static initializer not silently treated as normal",
                  mutex_call(pc[1], m, 0) == 22);
        }
        afw_arm64_set_jit(0);
        int32_t m[10] = {0};
        int counter = 0;
        mutex_test_thread a = {pc[1], pc[3], pc[2], m, &counter, 0, 0};
        afw_os_thread t1, t2;
        int acquired = mutex_call(pc[1], m, 0) == 0;
        int started = acquired && afw_os_thread_start(mutex_test_worker, &a, &t1) == 0;
        int joined = started && afw_os_thread_join(t1) == 0;
        check("guest mutex rejects non-owner unlock", joined && a.ok);
        if (acquired) check("guest mutex owner releases after contention", mutex_call(pc[3], m, 0) == 0);
        a.mode = 1; a.ok = 0;
        mutex_test_thread b = a;
        int s1 = afw_os_thread_start(mutex_test_worker, &a, &t1) == 0;
        int s2 = afw_os_thread_start(mutex_test_worker, &b, &t2) == 0;
        int j1 = s1 && afw_os_thread_join(t1) == 0;
        int j2 = s2 && afw_os_thread_join(t2) == 0;
        check("guest mutex serializes concurrent critical sections",
              j1 && j2 && a.ok && b.ok && counter == 64);
        check("guest concurrent mutex destroys", mutex_call(pc[4], m, 0) == 0);
    }
    for (int i = 0; i < 5; ++i) if (h[i] > 0)
        check("guest mutex import unload", afw_arm64_unload(h[i]) == 0);
    afw_arm64_set_jit(1);
}

typedef struct {
    uint64_t *pc;
    int32_t *lock;
    int *counter;
    int mode, ok;
} rwlock_test_thread;

static void rwlock_test_worker(void *ud) {
    rwlock_test_thread *p = (rwlock_test_thread *)ud;
    uint64_t *pc = p->pc;
    int32_t *m = p->lock;
    if (p->mode == 0) {
        p->ok = mutex_call(pc[5], m, 0) == 1 &&
                mutex_call(pc[4], m, 0) == 16 &&
                mutex_call(pc[3], m, 0) == 0 &&
                mutex_call(pc[5], m, 0) == 0;
    } else if (p->mode == 1) {
        p->ok = mutex_call(pc[3], m, 0) == 16 &&
                mutex_call(pc[4], m, 0) == 16 &&
                mutex_call(pc[5], m, 0) == 1;
    } else {
        for (int i = 0; i < 32; ++i) {
            if (mutex_call(pc[2], m, 0) != 0) return;
            ++*p->counter;
            if (mutex_call(pc[5], m, 0) != 0) return;
        }
        p->ok = 1;
    }
}

static void test_guest_rwlock(void) {
    const char *names[] = {"pthread_rwlock_init", "pthread_rwlock_rdlock",
        "pthread_rwlock_wrlock", "pthread_rwlock_tryrdlock",
        "pthread_rwlock_trywrlock", "pthread_rwlock_unlock", "pthread_rwlock_destroy"};
    uint64_t pc[7] = {0};
    int h[7], ok = 1;
    for (int i = 0; i < 7; ++i) {
        h[i] = load_checked_import(names[i], &pc[i]);
        if (h[i] <= 0 || !pc[i]) ok = 0;
    }
    check("guest rwlock imports relocated", ok);
    if (ok) {
        for (int jit = 0; jit <= 1; ++jit) {
            afw_arm64_set_jit(jit);
            int32_t buf[16] = {0};
            int32_t *m = buf + 1;
            uint64_t attr = UINT64_C(0x100000000);
            buf[0] = buf[15] = 0x12345678;
            check("rwlock rejects nondefault LP64 attributes",
                  mutex_call(pc[0], m, (uint64_t)(uintptr_t)&attr) == 95);
            check("rwlock init preserves object boundaries",
                  mutex_call(pc[0], m, 0) == 0 && buf[0] == 0x12345678 && buf[15] == 0x12345678);
            check("rwlock reader acquires", mutex_call(pc[1], m, 0) == 0);
            check("rwlock recursive reader acquires", mutex_call(pc[3], m, 0) == 0);
            check("rwlock reader blocks writer", mutex_call(pc[4], m, 0) == 16);
            check("rwlock reader upgrade fails", mutex_call(pc[2], m, 0) == 35);
            check("rwlock busy destroy rejected", mutex_call(pc[6], m, 0) == 16);
            check("rwlock nested reader releases", mutex_call(pc[5], m, 0) == 0);
            check("rwlock final reader releases", mutex_call(pc[5], m, 0) == 0);
            check("rwlock extra unlock rejected", mutex_call(pc[5], m, 0) == 1);
            check("rwlock writer acquires", mutex_call(pc[2], m, 0) == 0);
            check("rwlock writer blocks reader", mutex_call(pc[3], m, 0) == 16);
            check("rwlock writer self-lock fails", mutex_call(pc[2], m, 0) == 35);
            check("rwlock writer releases", mutex_call(pc[5], m, 0) == 0);
            check("rwlock trywriter acquires free lock", mutex_call(pc[4], m, 0) == 0);
            check("rwlock trywriter releases", mutex_call(pc[5], m, 0) == 0);
            check("rwlock destroy succeeds", mutex_call(pc[6], m, 0) == 0);
            check("rwlock destroyed state rejects read", mutex_call(pc[1], m, 0) == 22);
        }
        afw_arm64_set_jit(0);
        int32_t m[14] = {0};
        int counter = 0;
        rwlock_test_thread a = {pc, m, &counter, 0, 0};
        afw_os_thread t1, t2;
        int got = mutex_call(pc[1], m, 0) == 0;
        int s = got && afw_os_thread_start(rwlock_test_worker, &a, &t1) == 0;
        int j = s && afw_os_thread_join(t1) == 0;
        check("rwlock permits parallel readers and rejects foreign unlock", j && a.ok);
        if (got) check("rwlock main reader releases", mutex_call(pc[5], m, 0) == 0);
        got = mutex_call(pc[2], m, 0) == 0;
        a.mode = 1; a.ok = 0;
        s = got && afw_os_thread_start(rwlock_test_worker, &a, &t1) == 0;
        j = s && afw_os_thread_join(t1) == 0;
        check("rwlock writer excludes other readers and writers", j && a.ok);
        if (got) check("rwlock main writer releases", mutex_call(pc[5], m, 0) == 0);
        a.mode = 2; a.ok = 0;
        rwlock_test_thread b = a;
        int s1 = afw_os_thread_start(rwlock_test_worker, &a, &t1) == 0;
        int s2 = afw_os_thread_start(rwlock_test_worker, &b, &t2) == 0;
        int j1 = s1 && afw_os_thread_join(t1) == 0;
        int j2 = s2 && afw_os_thread_join(t2) == 0;
        check("rwlock concurrent writers serialize", j1 && j2 && a.ok && b.ok && counter == 64);
        check("rwlock concurrent object destroys", mutex_call(pc[6], m, 0) == 0);
    }
    for (int i = 0; i < 7; ++i) if (h[i] > 0)
        check("guest rwlock import unload", afw_arm64_unload(h[i]) == 0);
    afw_arm64_set_jit(1);
}

static void test_guest_system_queries(void) {
    const char *names[] = {"syscall", "sysconf", "getauxval", "getpagesize", "gettid", "__errno"};
    int h[6], ok = 1;
    uint64_t pc[6] = {0};
    for (int i = 0; i < 6; ++i) {
        h[i] = load_checked_import(names[i], &pc[i]);
        if (h[i] <= 0 || !pc[i]) ok = 0;
    }
    check("guest system query imports relocate", ok);
    if (ok) {
        uint64_t e = 0, r = 0;
        int rc = afw_arm64_exec(pc[5], NULL, NULL, NULL, NULL, &e, NULL);
        check("guest system query errno storage", rc == 0 && e >= 4096);
        if (!rc && e >= 4096) {
            int32_t *err = (int32_t *)(uintptr_t)e, saved = *err;
            for (int jit = 0; jit <= 1; ++jit) {
                afw_arm64_set_jit(jit);
                uint64_t x[8] = {UINT64_C(0xdeadbeef00000027)};
                check("Bionic sysconf page size reads W0",
                    afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 4096);
                x[0] = 0x28;
                check("Bionic alternate page-size selector",
                    afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 4096);
                x[0] = 0x60;
                check("Bionic configured virtual CPUs",
                    afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 4);
                x[0] = 0x61;
                check("Bionic online virtual CPUs",
                    afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 4);
                x[0] = UINT64_MAX;
                check("unsupported sysconf reports EINVAL",
                    afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == 0 && r == UINT64_MAX && *err == 22);
                check("guest getpagesize",
                    afw_arm64_exec(pc[3], NULL, NULL, NULL, NULL, &r, NULL) == 0 && r == 4096);
                x[0] = 6;
                check("guest auxv page size",
                    afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 4096);
                *err = 71; x[0] = 16;
                check("guest auxv conservatively reports no optional HWCAP",
                    afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 0 && *err == 71);
                x[0] = 26;
                check("guest auxv HWCAP2 likewise conservative",
                    afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 0 && *err == 71);
                x[0] = 0x12345;
                check("guest auxv missing tag reports ENOENT",
                    afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 0 && *err == 2);
                x[0] = 178;
                uint64_t tid = 0;
                check("AArch64 syscall gettid uses the mutex owner identity",
                    afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &tid, NULL) == 0 &&
                    tid == afw_os_current_tid() && tid != 0);
                check("guest gettid agrees with syscall",
                    afw_arm64_exec(pc[4], NULL, NULL, NULL, NULL, &r, NULL) == 0 && r == tid);
                uint8_t buf[34], initial[32];
                memset(buf, 0x5a, sizeof buf); memset(initial, 0x5a, sizeof initial);
                x[0] = 278; x[1] = (uint64_t)(uintptr_t)(buf + 1); x[2] = 32; x[3] = 1;
                check("AArch64 syscall getrandom uses shifted arguments and OS entropy",
                    afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                    r == 32 && buf[0] == 0x5a && buf[33] == 0x5a && memcmp(buf + 1, initial, 32));
                x[3] = 2;
                check("AArch64 getrandom rejects unsupported flag",
                    afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &r, NULL) == 0 && r == UINT64_MAX && *err == 22);
                x[3] = 0; x[1] = 0;
                check("AArch64 getrandom rejects null nonempty buffer",
                    afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &r, NULL) == 0 && r == UINT64_MAX && *err == 14);
                x[2] = 0;
                check("AArch64 getrandom accepts empty buffer",
                    afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 0);
                x[0] = 318; /* x86-64 getrandom is NOT ARM64 getrandom */
                check("unsupported syscall returns ENOSYS, not host syscall",
                    afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &r, NULL) == 0 && r == UINT64_MAX && *err == 38);
            }
            *err = saved;
        }
    }
    for (int i = 0; i < 6; ++i) if (h[i] > 0)
        check("guest system query fixture unload", afw_arm64_unload(h[i]) == 0);
    afw_arm64_set_jit(1);
}

static void test_guest_mappings(void) {
    const char *names[] = {"mmap", "mmap64", "munmap", "mprotect", "madvise", "__errno"};
    uint64_t pc[6] = {0};
    int h[6], ok = 1;
    for (int i = 0; i < 6; ++i) {
        h[i] = load_checked_import(names[i], &pc[i]);
        if (h[i] <= 0 || !pc[i]) ok = 0;
    }
    check("guest mapping imports relocate", ok);
    if (ok) {
        uint64_t e = 0, r = 0;
        int rc = afw_arm64_exec(pc[5], NULL, NULL, NULL, NULL, &e, NULL);
        check("guest mapping errno available", rc == 0 && e >= 4096);
        if (!rc && e >= 4096) {
            int32_t *err = (int32_t *)(uintptr_t)e, saved = *err;
            for (int jit = 0; jit <= 1; ++jit) {
                afw_arm64_set_jit(jit);
                uint64_t x[8] = {0, 4097, 3, 0x22, UINT64_MAX, 0};
                rc = afw_arm64_exec(pc[jit], x, NULL, NULL, NULL, &r, NULL);
                int mapped = rc == 0 && r != UINT64_MAX && r >= 4096 && !(r & 4095);
                check("anonymous mmap rounds up and returns aligned address", mapped);
                if (mapped) {
                    uint64_t address = r;
                    uint8_t *p = (uint8_t *)(uintptr_t)address;
                    int zero = 1;
                    for (size_t k = 0; k < 8192; ++k) if (p[k]) zero = 0;
                    check("anonymous mmap is zero initialized", zero);
                    p[0] = 0x35; p[8191] = 0xa7;
                    x[0] = address; x[1] = 8192; x[2] = 1;
                    rc = afw_arm64_exec(pc[3], x, NULL, NULL, NULL, &r, NULL);
                    check("mprotect supports whole mapping read-only", rc == 0 && r == 0);
                    x[2] = 3;
                    rc = afw_arm64_exec(pc[3], x, NULL, NULL, NULL, &r, NULL);
                    check("mprotect restores write permission", rc == 0 && r == 0);
                    check("mprotect preserves original contents", p[0] == 0x35 && p[8191] == 0xa7);
                    x[2] = 7;
                    check("mprotect rejects executable protection",
                        afw_arm64_exec(pc[3], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                        r == UINT64_MAX && *err == 22);
                    x[2] = 18; /* MADV_WIPEONFORK */
                    check("madvise does not fake security-sensitive advice",
                        afw_arm64_exec(pc[4], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                        r == UINT64_MAX && *err == 22);
                    x[2] = 0;
                    check("madvise normal supported on whole mapping",
                        afw_arm64_exec(pc[4], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 0);
                    x[1] = 4096;
                    check("partial unmap rejected without freeing region",
                        afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                        r == UINT64_MAX && *err == 22 && p[8191] == 0xa7);
                    x[0] = address + 4096;
                    check("interior unmap rejected",
                        afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                        r == UINT64_MAX && *err == 22);
                    x[0] = address; x[1] = 4097;
                    check("whole rounded mapping releases",
                        afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 && r == 0);
                    check("duplicate unmap rejected",
                        afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                        r == UINT64_MAX && *err == 22);
                }
                x[0] = 0; x[1] = 4096; x[2] = 7; x[3] = 0x22; x[4] = UINT64_MAX;
                check("mmap rejects executable permissions",
                    afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                    r == UINT64_MAX && *err == 22);
                x[2] = 3; x[3] = 0x32;
                check("mmap rejects MAP_FIXED",
                    afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                    r == UINT64_MAX && *err == 22);
                x[3] = 0x22; x[1] = UINT64_MAX;
                check("mmap rejects length overflow",
                    afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                    r == UINT64_MAX && *err == 22);
                x[1] = UINT64_C(257)*1024*1024;
                check("mmap rejects request above resource budget",
                    afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                    r == UINT64_MAX && *err == 12);
                x[0] = (uint64_t)(uintptr_t)&x & ~UINT64_C(4095);
                x[1] = 4096;
                check("munmap rejects unrelated host memory",
                    afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                    r == UINT64_MAX && *err == 22);
            }
            *err = saved;
        }
    }
    for (int i = 0; i < 6; ++i) if (h[i] > 0)
        check("guest mapping fixture unload", afw_arm64_unload(h[i]) == 0);
    afw_arm64_set_jit(1);
}

static void test_sized_deallocation(void) {
    uint64_t alloc_pc = 0, aligned_pc = 0, free_pc[2] = {0};
    int ah = load_checked_import("malloc", &alloc_pc);
    int ph = load_checked_import("posix_memalign", &aligned_pc);
    int fh[2] = {load_checked_import("sdallocx", &free_pc[0]),
                 load_checked_import("dallocx", &free_pc[1])};
    check("sized deallocation imports resolve",
          ah > 0 && ph > 0 && fh[0] > 0 && fh[1] > 0 &&
          alloc_pc && aligned_pc && free_pc[0] && free_pc[1]);
    if (ah > 0 && ph > 0 && fh[0] > 0 && fh[1] > 0) {
        for (int i = 0; i < 2; ++i) {
            uint64_t args[8] = {64}, ptr = 0, result = 0;
            int rc = afw_arm64_exec(alloc_pc, args, NULL, NULL, NULL, &ptr, NULL);
            check("guest malloc for sized free", rc == 0 && ptr != 0);
            if (rc == 0 && ptr) {
                memset((void *)(uintptr_t)ptr, 0xa5, 64);
                args[0] = ptr; args[1] = i == 0 ? 64 : 0; args[2] = 0;
                check("guest sized free releases malloc allocation",
                      afw_arm64_exec(free_pc[i], args, NULL, NULL, NULL, NULL, NULL) == 0);
            }
            void *aligned = NULL;
            args[0] = (uint64_t)(uintptr_t)&aligned; args[1] = 64; args[2] = 128;
            rc = afw_arm64_exec(aligned_pc, args, NULL, NULL, NULL, &result, NULL);
            check("guest aligned allocation for sized free",
                  rc == 0 && result == 0 && aligned && ((uintptr_t)aligned & 63u) == 0);
            if (rc == 0 && result == 0 && aligned) {
                memset(aligned, 0x5a, 128);
                args[0] = (uint64_t)(uintptr_t)aligned; args[1] = i == 0 ? 128 : 0; args[2] = 0;
                check("guest sized free uses matching aligned allocator",
                      afw_arm64_exec(free_pc[i], args, NULL, NULL, NULL, NULL, NULL) == 0);
            }
        }
    }
    if (ah > 0) check("malloc fixture unload", afw_arm64_unload(ah) == 0);
    if (ph > 0) check("memalign fixture unload", afw_arm64_unload(ph) == 0);
    for (int i = 0; i < 2; ++i)
        if (fh[i] > 0) check("sized free fixture unload", afw_arm64_unload(fh[i]) == 0);
}

static void test_checked_imports(void) {
    static const char *const names[] = {"__memcpy_chk", "__memmove_chk", "__memset_chk"};
    const char input[] = "abcde";
    char dst[8];
    uint64_t pc, args[8] = {0}, result;
    int h, rc;
    for (size_t i = 0; i < sizeof names / sizeof names[0]; ++i) {
        h = load_checked_import(names[i], &pc);
        check("FORTIFY memory import resolves", h > 0 && pc != 0);
        if (h <= 0) continue;
        memset(dst, '#', sizeof dst);
        args[0] = (uint64_t)(uintptr_t)dst;
        args[1] = i == 2 ? 'x' : (uint64_t)(uintptr_t)input;
        args[2] = 5; args[3] = 4;
        result = UINT64_C(0x1234);
        rc = afw_arm64_exec(pc, args, NULL, NULL, NULL, &result, NULL);
        check("FORTIFY oversized memory operation fails without writing",
              rc < 0 && result == UINT64_C(0x1234) && memcmp(dst, "########", 8) == 0);
        args[2] = 4;
        rc = afw_arm64_exec(pc, args, NULL, NULL, NULL, &result, NULL);
        check("FORTIFY exact-size memory operation succeeds",
              rc == 0 && result == args[0] &&
              memcmp(dst, i == 2 ? "xxxx####" : "abcd####", 8) == 0);
        check("FORTIFY memory fixture unloads", afw_arm64_unload(h) == 0);
    }
    h = load_checked_import("__strcpy_chk", &pc);
    check("FORTIFY strcpy import resolves", h > 0 && pc != 0);
    if (h > 0) {
        memset(dst, '#', sizeof dst);
        args[0] = (uint64_t)(uintptr_t)dst;
        args[1] = (uint64_t)(uintptr_t)input;
        args[2] = 5;
        check("FORTIFY strcpy refuses missing NUL space",
              afw_arm64_exec(pc, args, NULL, NULL, NULL, NULL, NULL) < 0 &&
              memcmp(dst, "########", 8) == 0);
        args[2] = 6;
        check("FORTIFY strcpy includes NUL in capacity",
              afw_arm64_exec(pc, args, NULL, NULL, NULL, NULL, NULL) == 0 &&
              memcmp(dst, "abcde\0##", 8) == 0);
        check("FORTIFY strcpy fixture unloads", afw_arm64_unload(h) == 0);
    }
    h = load_checked_import("__strcat_chk", &pc);
    check("FORTIFY strcat import resolves", h > 0 && pc != 0);
    if (h > 0) {
        memcpy(dst, "x\0######", 8);
        args[0] = (uint64_t)(uintptr_t)dst;
        args[1] = (uint64_t)(uintptr_t)input;
        args[2] = 6;
        check("FORTIFY strcat refuses insufficient remaining capacity",
              afw_arm64_exec(pc, args, NULL, NULL, NULL, NULL, NULL) < 0 &&
              memcmp(dst, "x\0######", 8) == 0);
        args[2] = 7;
        check("FORTIFY strcat succeeds with exact capacity",
              afw_arm64_exec(pc, args, NULL, NULL, NULL, NULL, NULL) == 0 &&
              memcmp(dst, "xabcde\0#", 8) == 0);
        memset(dst, '#', sizeof dst);
        args[2] = 8;
        check("FORTIFY strcat refuses unterminated destination",
              afw_arm64_exec(pc, args, NULL, NULL, NULL, NULL, NULL) < 0 &&
              memcmp(dst, "########", 8) == 0);
        check("FORTIFY strcat fixture unloads", afw_arm64_unload(h) == 0);
    }
    h = load_checked_import("__strlen_chk", &pc);
    check("FORTIFY strlen import resolves", h > 0 && pc != 0);
    if (h > 0) {
        args[0] = (uint64_t)(uintptr_t)input; args[1] = 5;
        check("FORTIFY strlen refuses missing NUL in object",
              afw_arm64_exec(pc, args, NULL, NULL, NULL, NULL, NULL) < 0);
        args[1] = sizeof input;
        check("FORTIFY strlen accepts NUL inside bound",
              afw_arm64_exec(pc, args, NULL, NULL, NULL, &result, NULL) == 0 && result == 5);
        check("FORTIFY strlen fixture unloads", afw_arm64_unload(h) == 0);
    }
    h = load_checked_import("abort", &pc);
    check("abort import resolves", h > 0 && pc != 0);
    if (h > 0) {
        result = UINT64_C(0x1234);
        check("guest abort is not reported as normal RET",
              afw_arm64_exec(pc, NULL, NULL, NULL, NULL, &result, NULL) < 0 &&
              result == UINT64_C(0x1234));
        check("abort fixture unloads", afw_arm64_unload(h) == 0);
    }
    check("unregistered import index fails",
          afw_arm64_exec(UINT64_C(0xFFFF10000000FFFC), NULL, NULL, NULL, NULL, NULL, NULL) < 0);
    check("JNI sentinel without callback fails",
          afw_arm64_exec(UINT64_C(0xFFFF200000000000), NULL, NULL, NULL, NULL, NULL, NULL) < 0);
    {
        int called = -1;
        check("out-of-range JNI slot fails without calling callback",
              afw_arm64_exec(UINT64_C(0xFFFF200000000400), NULL, NULL, mock_jni_cb, &called, NULL, NULL) < 0 &&
              called == -1);
    }
}


/* Exact cancellation oracle: (1+2^-k)*(1-2^-k)-1 == -2^(-2k).
 * Two rounded operations return zero instead. Expected values are fixed
 * mathematical results, not the interpreter or the same C fma routine. */
static void test_fused_rounding(void) {
    static const uint32_t scalar[][2] = {
        {0x1F410800u, 0xD65F03C0u}, /* FMADD d0,d0,d1,d2 */
        {0x1F418800u, 0xD65F03C0u}, /* FMSUB */
        {0x1F610800u, 0xD65F03C0u}, /* FNMADD */
        {0x1F618800u, 0xD65F03C0u}, /* FNMSUB */
    };
    static const uint32_t vector[][7] = {
        {0x3DC00000u,0x3DC00021u,0x3DC00042u,0x4E22CC20u,0x3D800060u,0xD2800000u,0xD65F03C0u},
        {0x3DC00000u,0x3DC00021u,0x3DC00042u,0x4EA2CC20u,0x3D800060u,0xD2800000u,0xD65F03C0u},
        {0x3DC00000u,0x3DC00021u,0x3DC00042u,0x4E62CC20u,0x3D800060u,0xD2800000u,0xD65F03C0u},
        {0x3DC00000u,0x3DC00021u,0x3DC00042u,0x4EE2CC20u,0x3D800060u,0xD2800000u,0xD65F03C0u},
    };
    for (int mode = 0; mode <= 1; ++mode) {
        afw_arm64_set_jit(mode);
        for (int op = 0; op < 4; ++op) {
            double d[8] = {1.0 + ldexp(1.0,-27), 1.0 - ldexp(1.0,-27),
                           (op & 1) ? 1.0 : -1.0};
            double out = 0;
            double expect = ((op == 1 || op == 2) ? 1.0 : -1.0) * ldexp(1.0,-54);
            int rc = afw_arm64_exec((uint64_t)(uintptr_t)scalar[op], NULL, d,
                                    NULL, NULL, NULL, &out);
            check("scalar fused rounding: exact cancellation", rc == 0 && out == expect);
        }
        for (int op = 0; op < 4; ++op) {
            int sub = op & 1, is_d = op >= 2;
            double ad[2], bd[2], cd[2], od[2] = {0};
            float af[4], bf[4], cf[4], of[4] = {0};
            uint64_t args[8] = {0}, r = 1;
            int ok;
            if (is_d) {
                for (int i = 0; i < 2; ++i) {
                    ad[i] = 1.0 + ldexp(1.0,-27);
                    bd[i] = 1.0 - ldexp(1.0,-27);
                    cd[i] = sub ? 1.0 : -1.0;
                }
                args[0] = (uint64_t)(uintptr_t)cd;
                args[1] = (uint64_t)(uintptr_t)ad;
                args[2] = (uint64_t)(uintptr_t)bd;
                args[3] = (uint64_t)(uintptr_t)od;
            } else {
                for (int i = 0; i < 4; ++i) {
                    af[i] = 1.0f + ldexpf(1.0f,-13);
                    bf[i] = 1.0f - ldexpf(1.0f,-13);
                    cf[i] = sub ? 1.0f : -1.0f;
                }
                args[0] = (uint64_t)(uintptr_t)cf;
                args[1] = (uint64_t)(uintptr_t)af;
                args[2] = (uint64_t)(uintptr_t)bf;
                args[3] = (uint64_t)(uintptr_t)of;
            }
            ok = afw_arm64_exec((uint64_t)(uintptr_t)vector[op], args, NULL,
                                NULL, NULL, &r, NULL) == 0 && r == 0;
            if (is_d) {
                for (int i = 0; i < 2; ++i)
                    ok = ok && od[i] == (sub ? 1.0 : -1.0) * ldexp(1.0,-54);
            } else {
                for (int i = 0; i < 4; ++i)
                    ok = ok && of[i] == (sub ? 1.0f : -1.0f) * ldexpf(1.0f,-26);
            }
            check("vector fused rounding: exact cancellation in every lane", ok);
        }
    }
    afw_arm64_set_jit(1);
}


/* AArch64 instruction words checked with clang -target aarch64-linux-gnu
 * and llvm-objdump. Each case runs in both interpreter and mixed JIT mode. */
static void test_exclusive_reservations(void) {
    static const uint32_t no_load[] = {0xC8027C01u,0xAA0203E0u,0xD65F03C0u};
    static const uint32_t success[] = {0xC85FFC01u,0x91001421u,0xC802FC01u,0xAA0203E0u,0xD65F03C0u};
    static const uint32_t cleared[] = {0xC85F7C01u,0x91001421u,0xD503335Fu,0xC8027C01u,0xAA0203E0u,0xD65F03C0u};
    static const uint32_t other_addr[] = {0xC85F7C01u,0x91001421u,0xC8027C61u,0xAA0203E0u,0xD65F03C0u};
    static const uint32_t changed[] = {0xC85F7C01u,0x91001421u,0xF9000003u,0xC8027C01u,0xAA0203E0u,0xD65F03C0u};
    static const uint32_t repeated[] = {0xC85F7C01u,0x91001421u,0xC8027C01u,0x91001421u,0xC8047C01u,0xAA0403E0u,0xD65F03C0u};
    static const uint32_t width[] = {0x885F7C01u,0x91001421u,0xC8027C01u,0xAA0203E0u,0xD65F03C0u};
    static const uint32_t ldar[] = {0xC8DFFC01u,0x91001421u,0xC8027C01u,0xAA0203E0u,0xD65F03C0u};
    static const uint32_t ordered[] = {0xC8DFFC01u,0x91001421u,0xC89FFC01u,0xAA0103E0u,0xD65F03C0u};
    static const uint32_t fail_then_retry[] = {0xC85F7C01u,0xC8027C61u,0xC8047C01u,0xAA0403E0u,0xD65F03C0u};
    static const uint32_t word[] = {0x885F7C01u,0x91001421u,0x88027C01u,0xAA0203E0u,0xD65F03C0u};
    static const uint32_t *const cases[] = {no_load,success,cleared,other_addr,changed,repeated,width,ldar,ordered,fail_then_retry,word};
    static const uint64_t expected_cell[] = {37,42,37,37,99,42,37,37,42,37,42};
    static const uint64_t expected_status[] = {1,0,1,1,1,1,1,1,42,1,0};
    for (int mode = 0; mode <= 1; ++mode) {
        afw_arm64_set_jit(mode);
        for (size_t i = 0; i < sizeof cases / sizeof cases[0]; ++i) {
            uint64_t cell = 37, second = 71, r = 999;
            uint64_t args[8] = {(uint64_t)(uintptr_t)&cell, 42, 0,
                i == 4 ? 99 : (uint64_t)(uintptr_t)&second};
            int rc = afw_arm64_exec((uint64_t)(uintptr_t)cases[i], args, NULL, NULL, NULL, &r, NULL);
            check("exclusive reservation status and memory semantics",
                  rc == 0 && r == expected_status[i] && cell == expected_cell[i] && second == 71);
        }
        {
            uint64_t cell[2] = {37,71}, args[8] = {(uint64_t)(uintptr_t)cell + 1};
            check("misaligned exclusive load fails without writing",
                  afw_arm64_exec((uint64_t)(uintptr_t)success,args,NULL,NULL,NULL,NULL,NULL) < 0 &&
                  cell[0] == 37 && cell[1] == 71);
        }
    }
    afw_arm64_set_jit(1);
}


/* The same guest PC may hold new code. Warm both a single translated
 * block and its chained successor, then overwrite an instruction at
 * exactly the same address. Do not call the explicit cache flush API. */
static void test_jit_source_identity(void) {
    static uint32_t code[2] = {0xD2800160u,0xD65F03C0u};
    static uint32_t chain[4] = {0x14000002u,0xD65F03C0u,0xD2800160u,0xD65F03C0u};
    static uint32_t mid[3] = {0xD2800160u,0x91000400u,0xD65F03C0u};
    uint64_t r, b0, b1;
    afw_arm64_set_jit(1);
    r = 0;
    check("warm mutable JIT block",afw_arm64_exec((uint64_t)(uintptr_t)code,NULL,NULL,NULL,NULL,&r,NULL)==0 && r==11);
    code[0] = 0xD28002C0u; /* mov x0,#22 */
    r = 0;
    check("JIT recompiles changed first instruction",afw_arm64_exec((uint64_t)(uintptr_t)code,NULL,NULL,NULL,NULL,&r,NULL)==0 && r==22);
    r = 0;
    afw_arm64_get_stats(&b0,NULL,NULL,NULL,NULL);
    check("unchanged translated source remains reusable",afw_arm64_exec((uint64_t)(uintptr_t)code,NULL,NULL,NULL,NULL,&r,NULL)==0 && r==22);
    afw_arm64_get_stats(&b1,NULL,NULL,NULL,NULL);
    check("unchanged block does not recompile",b0==b1);
    r = 0;
    check("warm translated branch and successor",afw_arm64_exec((uint64_t)(uintptr_t)chain,NULL,NULL,NULL,NULL,&r,NULL)==0 && r==11);
    chain[2] = 0xD28002C0u;
    r = 0;
    check("JIT chain validates changed successor",afw_arm64_exec((uint64_t)(uintptr_t)chain,NULL,NULL,NULL,NULL,&r,NULL)==0 && r==22);
    r = 0;
    check("warm multi-instruction JIT block",afw_arm64_exec((uint64_t)(uintptr_t)mid,NULL,NULL,NULL,NULL,&r,NULL)==0 && r==12);
    mid[1] = 0x91000C00u; /* add x0,x0,#3 */
    r = 0;
    check("JIT validates later instruction, not only first word",afw_arm64_exec((uint64_t)(uintptr_t)mid,NULL,NULL,NULL,NULL,&r,NULL)==0 && r==14);
}


typedef struct {
    int calls;
    int fail;
    int valid;
} raw_jni_test_state;

static SYSV int32_t test_raw_jni_cb(int32_t slot, const afw_arm64_call_args *frame,
                                 afw_arm64_call_result *result, void *ud) {
    raw_jni_test_state *state = (raw_jni_test_state *)ud;
    uint64_t spill = 0;
    state->calls++;
    if (frame->stack_bytes >= sizeof spill)
        memcpy(&spill, frame->stack, sizeof spill);
    state->valid = slot == 167 && frame->x[0] != 0 && frame->x[7] == 77 &&
                   frame->v[0][0] == UINT64_C(0x7fc01234) &&
                   frame->v[7][1] == UINT64_C(0x0123456789abcdef) &&
                   spill == UINT64_C(0xfedcba9876543210) &&
                   (((uintptr_t)frame->stack & 15u) == 0);
    result->x[0] = 123;
    result->x[1] = 456;
    result->v[0][0] = UINT64_C(0x80000000); /* negative float zero */
    result->v[3][1] = UINT64_C(0xaabbccddeeff0011);
    return state->fail ? -1 : 0;
}

static void test_raw_call_abi(void) {
    static const uint32_t ret[] = {0xD65F03C0u};
    static const uint32_t spill_code[] = {
        0xF94003E0u, /* ldr x0,[sp] */
        0xF94007E1u, /* ldr x1,[sp,#8] */
        0xD65F03C0u
    };
    uint64_t spill[2] = {UINT64_C(0xfedcba9876543210), UINT64_C(0x1122334455667788)};
    afw_arm64_call_args args = {0};
    afw_arm64_call_result out;
    raw_jni_test_state state;
    args.x[0] = 11;
    args.x[1] = 22;
    args.x[7] = 77;
    args.v[0][0] = UINT64_C(0x7fc01234);
    args.v[0][1] = UINT64_C(0x123456789abcdef0);
    args.v[3][1] = UINT64_C(0x0102030405060708);
    args.v[7][1] = UINT64_C(0x0123456789abcdef);
    args.stack = spill;
    args.stack_bytes = sizeof spill;
    for (int mode = 0; mode <= 1; ++mode) {
        afw_arm64_set_jit(mode);
        memset(&out, 0, sizeof out);
        check("raw ABI preserves integer and SIMD register bits",
              afw_arm64_exec_raw((uint64_t)(uintptr_t)ret,&args,NULL,NULL,&out)==0 &&
              out.x[0]==11 && out.x[1]==22 &&
              out.v[0][0]==args.v[0][0] && out.v[0][1]==args.v[0][1] &&
              out.v[3][1]==args.v[3][1]);
        check("raw ABI stack argument order and width",
              afw_arm64_exec_raw((uint64_t)(uintptr_t)spill_code,&args,NULL,NULL,&out)==0 &&
              out.x[0]==spill[0] && out.x[1]==spill[1]);
        /* JNI slot 167 through the engine's normal sentinel dispatcher.
         * A direct entry emulates the register state at the call boundary. */
        memset(&state,0,sizeof state);
        check("raw JNI callback receives register and stack frame",
              afw_arm64_exec_raw(UINT64_C(0xFFFF200000000000)+167u*4u,
                                &args,test_raw_jni_cb,&state,&out)==0 &&
              state.calls==1 && state.valid);
        check("raw JNI preserves integer and FP result bits",
              out.x[0]==123 && out.x[1]==456 &&
              out.v[0][0]==UINT64_C(0x80000000) &&
              out.v[3][1]==UINT64_C(0xaabbccddeeff0011));
        state.fail=1;
        memset(&out,0xa5,sizeof out);
        check("raw JNI failure leaves result untouched",
              afw_arm64_exec_raw(UINT64_C(0xFFFF200000000000)+167u*4u,
                                &args,test_raw_jni_cb,&state,&out)<0 &&
              out.x[0]==UINT64_C(0xa5a5a5a5a5a5a5a5) && state.calls==2);
        args.stack_bytes=7;
        check("raw ABI rejects mis-sized stack arguments",
              afw_arm64_exec_raw((uint64_t)(uintptr_t)ret,&args,NULL,NULL,&out)<0);
        args.stack_bytes=65544;
        check("raw ABI rejects excessive stack arguments",
              afw_arm64_exec_raw((uint64_t)(uintptr_t)ret,&args,NULL,NULL,&out)<0);
        args.stack_bytes=8; args.stack=NULL;
        check("raw ABI rejects missing stack input",
              afw_arm64_exec_raw((uint64_t)(uintptr_t)ret,&args,NULL,NULL,&out)<0);
        args.stack=spill; args.stack_bytes=sizeof spill;
    }
    afw_arm64_set_jit(1);
}


static SYSV int32_t test_vm_jni_cb(int32_t slot, const afw_arm64_call_args *frame,
                                   afw_arm64_call_result *out, void *ud) {
    (void)ud;
    if (slot != 219 || !frame->x[0] || !frame->x[1]) return -1;
    out->x[0] = 0;
    return 0;
}

static void test_guest_vm(void) {
    static const uint32_t ret[] = {0xd65f03c0u};
    static const uint32_t getenv_code[] = {
        0xf9400008u, /* ldr x8,[x0] */
        0xf9401908u, /* ldr x8,[x8,#48] */
        0xd61f0100u  /* br x8 */
    };
    static const uint32_t detach_code[] = {
        0xf9400008u, 0xf9401508u, 0xd61f0100u
    };
    uint64_t vm = 0, env = 0;
    afw_arm64_call_args args = {0};
    afw_arm64_call_result out;
    for (int mode = 0; mode <= 1; ++mode) {
        afw_arm64_set_jit(mode);
        args.x[0] = 0;
        args.x[1] = (uint64_t)(uintptr_t)&vm;
        check("JNI GetJavaVM returns stable guest handle",
              afw_arm64_exec_raw(UINT64_C(0xffff200000000000) + 219u * 4u,
                                &args, test_vm_jni_cb, NULL, &out) == 0 &&
              out.x[0] == 0 && vm != 0);
        args.x[0] = AFW_ARM64_RAW_VM_ENTRY;
        check("raw VM entry receives same JavaVM",
              afw_arm64_exec_raw((uint64_t)(uintptr_t)ret, &args,
                                test_vm_jni_cb, NULL, &out) == 0 && out.x[0] == vm);
        args.x[1] = (uint64_t)(uintptr_t)&env;
        args.x[2] = 0x00010006u;
        env = 0;
        check("guest JavaVM GetEnv succeeds on attached thread",
              afw_arm64_exec_raw((uint64_t)(uintptr_t)getenv_code, &args,
                                test_vm_jni_cb, NULL, &out) == 0 &&
              out.x[0] == 0 && env != 0 && env != vm);
        args.x[2] = 0x7fff0000u;
        env = 123;
        check("guest JavaVM rejects unsupported version and clears output",
              afw_arm64_exec_raw((uint64_t)(uintptr_t)getenv_code, &args,
                                test_vm_jni_cb, NULL, &out) == 0 &&
              (uint32_t)out.x[0] == (uint32_t)-3 && env == 0);
        check("guest JavaVM cannot detach host thread",
              afw_arm64_exec_raw((uint64_t)(uintptr_t)detach_code, &args,
                                test_vm_jni_cb, NULL, &out) == 0 &&
              (uint32_t)out.x[0] == (uint32_t)-1);
    }
    afw_arm64_set_jit(1);
}

static void test_jni_descriptor_packing(void) {
    afw_arm64_call_args args;
    afw_arm64_call_result out;
    uint64_t spill[16], vals[20];
    char kind = '?';
    for (size_t i = 0; i < 20; ++i) vals[i] = UINT64_C(0xabc0000000000000) + i;
    check("JNI empty descriptor reserves env and receiver",
          afw_arm64_pack_jni_args("()V",77,NULL,0,NULL,0,&args,&kind)==0 &&
          kind=='V' && args.x[0]==0 && args.x[1]==77 && args.stack_bytes==0);
    {
        const uint64_t v[] = {UINT64_C(0xffffffffffffff80),UINT64_C(0xffffffffffffff01),
            UINT64_C(0xffffffffffffabcd),UINT64_C(0xffffffffffff8000),
            UINT64_C(0xffffffff80000000),UINT64_C(0xfedcba9876543210),
            UINT64_C(0xaaaaaaaaffc01234),UINT64_C(0x8000000000000000)};
        check("JNI scalar descriptors preserve meaningful bits",
              afw_arm64_pack_jni_args("(BZCSIJFD)D",19,v,8,spill,16,&args,&kind)==0 &&
              args.x[2]==0x80 && args.x[3]==1 && args.x[4]==0xabcd && args.x[5]==0x8000 &&
              args.x[6]==UINT64_C(0x80000000) && args.x[7]==v[5] &&
              args.v[0][0]==UINT64_C(0xffc01234) && args.v[1][0]==v[7] &&
              args.v[0][1]==0 && args.stack_bytes==0 && kind=='D');
    }
    check("JNI arrays and objects are opaque integer handles",
          afw_arm64_pack_jni_args("([F[[DLjava/lang/String;[Ljava/lang/Object;)[[I",
                                  5,vals,4,spill,16,&args,&kind)==0 &&
          args.x[2]==vals[0] && args.x[3]==vals[1] && args.x[4]==vals[2] &&
          args.x[5]==vals[3] && kind=='L' && args.v[0][0]==0);
    check("JNI independent GP and FP banks with ordered overflow",
          afw_arm64_pack_jni_args("(JJJJJJJDDDDDDDDDIFJ)J",
                                  9,vals,19,spill,16,&args,&kind)==0 &&
          args.x[2]==vals[0] && args.x[7]==vals[5] &&
          args.v[0][0]==vals[7] && args.v[7][0]==vals[14] &&
          args.stack_bytes==40 && spill[0]==vals[6] && spill[1]==vals[15] &&
          spill[2]==(uint32_t)vals[16] && spill[3]==(uint32_t)vals[17] &&
          spill[4]==vals[18] && kind=='J');
    {
        static const uint32_t code[] = {0xF94003E0u,0xF94007E1u,0xD65F03C0u};
        for (int mode=0; mode<=1; ++mode) {
            afw_arm64_set_jit(mode);
            check("packed JNI spill executes in AArch64 ABI order",
                  afw_arm64_exec_raw((uint64_t)(uintptr_t)code,&args,NULL,NULL,&out)==0 &&
                  out.x[0]==vals[6] && out.x[1]==vals[15]);
        }
    }
    {
        static const char *const bad[] = {
            "", "I", "(V)V", "([V)V", "(L;)V", "(Ljava//lang/X;)V",
            "(Ljava/lang/;)V", "(Ljava.lang.X;)V", "(Ljava/lang/X)V",
            "(I", "(I)", "(I)VV", "()Q", "(Q)V", "()[", "()[V"
        };
        for (size_t i=0;i<sizeof bad/sizeof bad[0];++i) {
            afw_arm64_call_args before;
            memset(&args,0xa5,sizeof args);
            memcpy(&before,&args,sizeof args);
            kind='?'; spill[0]=1234;
            /* Give malformed argument types a value to ensure parser checks them. */
            size_t n = (i==0 || i==1 || i==12 || i==14 || i==15) ? 0 : 1;
            check("malformed JNI descriptor rejects without output writes",
                  afw_arm64_pack_jni_args(bad[i],0,vals,n,spill,16,&args,&kind)<0 &&
                  memcmp(&args,&before,sizeof args)==0 && kind=='?' && spill[0]==1234);
        }
    }
    check("JNI missing argument rejected",afw_arm64_pack_jni_args("(II)V",0,vals,1,spill,16,&args,&kind)<0);
    check("JNI surplus argument rejected",afw_arm64_pack_jni_args("(I)V",0,vals,2,spill,16,&args,&kind)<0);
    spill[0]=4321;
    check("JNI insufficient spill storage does not write",
          afw_arm64_pack_jni_args("(JJJJJJJJ)V",0,vals,8,spill,1,&args,&kind)<0 && spill[0]==4321);
    {
        char sig[260];
        uint64_t many[255]={0}, large_spill[255];
        sig[0]='('; memset(sig+1,'J',128); memcpy(sig+129,")V",3);
        check("JNI rejects descriptor exceeding JVM parameter slot limit",
              afw_arm64_pack_jni_args(sig,0,many,128,large_spill,255,&args,&kind)<0);
    }
    {
        char sig[262];
        sig[0]='('; memset(sig+1,'[',256); memcpy(sig+257,"I)V",4);
        check("JNI rejects array dimension overflow",
              afw_arm64_pack_jni_args(sig,0,vals,1,spill,16,&args,&kind)<0);
    }
    afw_arm64_set_jit(1);
}


/* Realistic compiled JNI call sequence: x19/x20/x21 and stack data survive
 * two callbacks, CMP/B.NE controls the second call, and the original
 * object reference is returned. Assembled from a minimal C++ equivalent
 * with clang 17 targeting aarch64-linux-android24; slot offsets 171/211. */
typedef struct {
    int calls;
    int valid;
    int32_t written;
    int length;
} ref_sequence_state;

static SYSV int32_t reference_sequence_cb(int32_t slot, const afw_arm64_call_args *frame,
                                      afw_arm64_call_result *result, void *ud) {
    ref_sequence_state *st = (ref_sequence_state *)ud;
    ++st->calls;
    if (slot == 171 && st->calls == 1) {
        st->valid = frame->x[1] == UINT64_C(0x11223344);
        result->x[0] = (uint64_t)st->length;
        return 0;
    }
    if (slot == 211 && st->calls == 2) {
        const void *src = (const void *)(uintptr_t)frame->x[4];
        uintptr_t base = (uintptr_t)frame->stack, ptr = (uintptr_t)src;
        if (ptr < base || ptr-base > frame->stack_bytes ||
            frame->stack_bytes-(ptr-base) < sizeof st->written)
            return -1;
        memcpy(&st->written, src, sizeof st->written);
        st->valid = st->valid && frame->x[1] == UINT64_C(0x11223344) &&
                    frame->x[2] == 1 && frame->x[3] == 1;
        return 0;
    }
    return -1;
}

static void test_reference_callback_sequence(void) {
    static const uint32_t code[] = {
        0xa9bd7bfdu,0xf9000bf5u,0xa9024ff4u,0x910003fdu,
        0xf9400008u,0xaa0203e1u,0xaa0303f3u,0xaa0203f4u,
        0xaa0003f5u,0xb9001fa4u,0xf942ad08u,0xd63f0100u,
        0x7100081fu,0x54000141u,0xf94002a8u,0x910073a4u,
        0xaa1503e0u,0xaa1403e1u,0x52800022u,0x52800023u,
        0xf9434d08u,0xd63f0100u,0x14000002u,0xaa1f03f3u,
        0xaa1303e0u,0xa9424ff4u,0xf9400bf5u,0xa8c37bfdu,0xd65f03c0u
    };
    afw_arm64_call_args args = {0};
    afw_arm64_call_result result;
    args.x[2] = UINT64_C(0x11223344);
    args.x[3] = UINT64_C(0x55667788);
    args.x[4] = 42;
    for (int mode = 0; mode <= 1; ++mode) {
        ref_sequence_state st = {0,0,0,2};
        afw_arm64_set_jit(mode);
        int rc = afw_arm64_exec_raw((uint64_t)(uintptr_t)code, &args,
                                    reference_sequence_cb, &st, &result);
        check("compiled reference callback sequence preserves handle and stack int",
              rc == 0 && st.calls == 2 && st.valid && st.written == 42 &&
              result.x[0] == args.x[3]);
        st = (ref_sequence_state){0,0,0,3};
        rc = afw_arm64_exec_raw((uint64_t)(uintptr_t)code,&args,
                                 reference_sequence_cb,&st,&result);
        check("compiled reference callback sequence skips second call on length mismatch",
              rc == 0 && st.calls == 1 && st.valid && st.written == 0 && result.x[0] == 0);
    }
    afw_arm64_set_jit(1);
}


/* A real ELF-loaded ADRP+ADD sequence must reconstruct the address of
 * file-backed data from the guest PC, irrespective of host allocator
 * placement. The load bias must preserve all 12 low address bits. */
static void test_elf_page_bias(void) {
    uint8_t b[512];
    const uint64_t expected = UINT64_C(0x1122334455667788);
    elf_symbol_fixture(b, 0);
    elf_put(b + 0x1a0, 0x170, 8); /* real symbol points to code */
    elf_put(b + 0x170, 0x90000000u, 4); /* adrp x0, current page */
    elf_put(b + 0x174, 0x91072000u, 4); /* add x0, x0, #0x1c8 */
    elf_put(b + 0x178, 0xf9400000u, 4); /* ldr x0, [x0] */
    elf_put(b + 0x17c, 0xd65f03c0u, 4); /* ret */
    elf_put(b + 0x1c8, expected, 8);
    /* Hold several mappings at once; a coincidentally aligned malloc
     * must not hide the incorrect allocation contract. */
    int handles[4] = {0};
    for (size_t i = 0; i < 4; ++i) {
        handles[i] = load_dependency_fixture(b);
        check("ELF page-bias fixture loads", handles[i] > 0);
        if (handles[i] <= 0) continue;
        uint64_t pc = afw_arm64_sym(handles[i], "real");
        int aligned = pc && (pc & UINT64_C(0xfff)) == UINT64_C(0x170);
        check("ELF load bias preserves guest low 12 bits", aligned);
        if (!aligned) continue; /* don't dereference an invalid ADRP target */
        run_both_modes("ELF ADRP+ADD resolves file-backed data", (const uint32_t *)(uintptr_t)pc,
                       NULL, NULL, expected, 0, 0);
    }
    for (size_t i = 0; i < 4; ++i)
        if (handles[i] > 0)
            check("page-aligned ELF allocation unloads", afw_arm64_unload(handles[i]) == 0);
}

/* A larger PT_LOAD alignment constrains the load bias, not just the
 * first host allocation. Exercise both normal and mixed-alignment images. */
static void test_elf_large_alignment(void) {
    uint8_t b[512];
    const uint64_t aligns[] = {16384, 65536};
    for (size_t i = 0; i < sizeof aligns / sizeof aligns[0]; ++i) {
        elf_symbol_fixture(b, 0);
        elf_put(b + 112, aligns[i], 8);
        int h = load_dependency_fixture(b);
        check("large-alignment ELF loads", h > 0);
        if (h > 0) {
            uint64_t p = afw_arm64_sym(h, "real");
            check("ELF load bias respects PT_LOAD alignment",
                  p && (p & (aligns[i] - 1)) == 0x80);
            check("large-alignment ELF unloads", afw_arm64_unload(h) == 0);
        }
    }

    /* First PT_LOAD starts at 0x1000; a second empty-file/BSS PT_LOAD
     * at 0x10000 requires 64 KiB. The load bias must still be 64 KiB
     * aligned, rather than just the host address of the first segment. */
    elf_symbol_fixture(b, 0);
    elf_put(b + 56, 3, 2);
    elf_put(b + 80, 0x1000, 8);
    elf_put(b + 112, 4096, 8);
    elf_put(b + 136, 0x1100, 8);
    elf_put(b + 176, 1, 4);
    elf_put(b + 180, 6, 4);
    elf_put(b + 192, 0x10000, 8);
    elf_put(b + 216, 1, 8);
    elf_put(b + 224, 65536, 8);
    elf_put(b + 0x108, 0x1180, 8);
    elf_put(b + 0x118, 0x11d0, 8);
    elf_put(b + 0x148, 0x11e0, 8);
    elf_put(b + 0x1a0, 0x1080, 8);
    elf_put(b + 0x1b8, 0x1090, 8);
    int h = load_dependency_fixture(b);
    check("mixed-alignment nonzero-base ELF loads", h > 0);
    if (h > 0) {
        uint64_t p = afw_arm64_sym(h, "real");
        check("mixed-alignment ELF preserves nonzero virtual base",
              p && (p & UINT64_C(0xffff)) == UINT64_C(0x1080));
        check("mixed-alignment ELF unloads", afw_arm64_unload(h) == 0);
    }
    elf_fixture(b);
    elf_put(b + 112, 131072, 8);
    check_elf("reject unsupported alignment above 64 KiB", b, 0);
}

static void test_native_pin(void) {
    uint8_t b[512];
    elf_symbol_fixture(b, 0);
    int h = load_dependency_fixture(b);
    check("native pin data-only ELF loads", h > 0);
    if (h > 0) {
        uint64_t pc = afw_arm64_sym(h, "real");
        check("native pin rejects non-executable address",
              pc && afw_arm64_pin_native(h, pc) < 0);
        check("data-only ELF unloads", afw_arm64_unload(h) == 0);
    }
    elf_symbol_fixture(b, 0);
    elf_put(b + 68, 5, 4); /* PF_R | PF_X */
    h = load_dependency_fixture(b);
    check("native pin executable ELF loads", h > 0);
    if (h > 0) {
        uint64_t pc = afw_arm64_sym(h, "real");
        check("native pin rejects unaligned function",
              pc && afw_arm64_pin_native(h, pc + 1) < 0);
        check("native pin rejects out-of-image function",
              afw_arm64_pin_native(h, pc + 4096) < 0);
        check("native pin accepts executable address",
              afw_arm64_pin_native(h, pc) == 0);
        check("pinned native library refuses unload", afw_arm64_unload(h) < 0);
        check("native pin releases", afw_arm64_unpin_native(h) == 0);
        check("native pin rejects underflow", afw_arm64_unpin_native(h) < 0);
        check("unpinned library unloads", afw_arm64_unload(h) == 0);
    }
}

/* Move dynstr into a larger file-backed area to fit actual sibling names. */
static void graph_fixture(uint8_t b[1024], int consumer, const char *needed) {
    memset(b, 0, 1024);
    if (consumer) elf_dependency_fixture(b, 8);
    else elf_symbol_fixture(b, 0);
    elf_put(b + 96, 1024, 8);
    elf_put(b + 104, 1024, 8);
    uint64_t dynamic = consumer ? 0xb0 : 0x100;
    elf_put(b + dynamic + 24, 0x200, 8);
    elf_put(b + dynamic + 40, 128, 8);
    memcpy(b + 0x200, "\0real\0fake\0", 11);
    if (needed) {
        size_t null_at = consumer ? 0x130 : 0x150;
        size_t dyn_size = consumer ? 160 : 112;
        /* Provider uses the slot at 0x150 for DT_NEEDED and 0x160 for
         * DT_NULL, both before its symbol table at 0x180. */
        elf_put(b + 152, dyn_size, 8);
        elf_put(b + 160, dyn_size, 8);
        elf_put(b + null_at, 1, 8);
        elf_put(b + null_at + 8, 11, 8);
        memset(b + null_at + 16, 0, 16);
        memcpy(b + 0x20b, needed, strlen(needed) + 1);
    }
    if (!consumer) {
        elf_put(b + 0x1a0, 0x170, 8);
        elf_put(b + 0x178, UINT64_C(0x1122334455667788), 8);
    }
}
static int write_graph_fixture(const char *path, const uint8_t b[1024]) {
    FILE *f = fopen(path, "wb");
    if (!f) return 0;
    int ok = fwrite(b, 1, 1024, f) == 1024;
    if (fclose(f) != 0) ok = 0;
    return ok;
}
/* Internal bitmap import selectors must be distinguishable from real JNI
 * slots and must not route through the legacy, untyped callback. */
static SYSV int32_t mock_bitmap_import(int32_t slot, const afw_arm64_call_args *frame,
                                     afw_arm64_call_result *result, void *ud) {
    int *seen = (int *)ud;
    if (!frame->x[0] || frame->x[1] != 0x1234u || frame->x[2] != 0x5678u)
        return -1;
    *seen = slot;
    result->x[0] = 0x42u;
    return 0;
}
static void test_bitmap_import_routes(void) {
    static const char *const imports[] = {
        "AndroidBitmap_getInfo", "AndroidBitmap_lockPixels", "AndroidBitmap_unlockPixels"
    };
    static const int slots[] = {
        AFW_ARM64_BITMAP_GET_INFO, AFW_ARM64_BITMAP_LOCK, AFW_ARM64_BITMAP_UNLOCK
    };
    const char *path = "afw-arm64-bitmap-import.tmp";
    for (size_t i = 0; i < sizeof(imports)/sizeof(imports[0]); ++i) {
        uint8_t b[1024];
        size_t len = strlen(imports[i]);
        graph_fixture(b, 1, "libjnigraphics.so");
        elf_put(b + 0x160, 0, 8); /* ABS64 addend */
        memset(b + 0x200, 0, 128);
        memcpy(b + 0x201, imports[i], len);
        memcpy(b + 0x202 + len, "fake", 5);
        memcpy(b + 0x207 + len, "libjnigraphics.so", sizeof "libjnigraphics.so");
        elf_put(b + 0x138, len + 7, 8); /* DT_NEEDED name offset */
        elf_put(b + 0x1b0, len + 2, 4); /* exported relocation slot name */
        if (!write_graph_fixture(path, b)) { check("write bitmap import fixture", 0); continue; }
        int h = afw_arm64_load_with_needed(path);
        remove(path);
        check("system libjnigraphics dependency resolved through bridge", h > 0);
        if (h <= 0) continue;
        uint64_t sym = afw_arm64_sym(h, "fake"), target = 0, r = 0;
        if (sym) memcpy(&target, (const void *)(uintptr_t)sym, sizeof target);
        afw_arm64_call_args args = {0};
        afw_arm64_call_result result = {0};
        int seen = -1;
        args.x[1] = 0x1234;
        args.x[2] = 0x5678;
        check("bitmap import dispatches matching internal callback",
              target && afw_arm64_exec_raw(target, &args, mock_bitmap_import, &seen, &result) == 0 &&
              seen == slots[i] && result.x[0] == 0x42);
        check("bitmap import rejects execution without raw JNI context",
              target && afw_arm64_exec(target, NULL, NULL, NULL, NULL, &r, NULL) == -12);
        check("bitmap import fixture unload", afw_arm64_unload(h) == 0);
    }
}
static void test_zlib_guest_layout(void) {
    afw_arm64_z_stream stream = {0};
    stream.total_in = UINT64_C(0x100000001);
    stream.total_out = UINT64_C(0x200000002);
    stream.avail_in = 19;
    stream.avail_out = 23;
    stream.opaque = UINT64_C(0x123456789abcdef0);
    uint8_t expected[112] = {0};
    elf_put(expected + 8, 19, 4);
    elf_put(expected + 16, UINT64_C(0x100000001), 8);
    elf_put(expected + 32, 23, 4);
    elf_put(expected + 40, UINT64_C(0x200000002), 8);
    elf_put(expected + 80, UINT64_C(0x123456789abcdef0), 8);
    check("Android LP64 z_stream wire layout and 64-bit totals",
          memcmp(&stream, expected, sizeof expected) == 0);
}

/* Real AArch64 callback code in a file-backed executable ELF segment.
 * Opaque points to relocated calloc/free import targets. The allocator
 * tail-calls the import with (items, size); free passes the address. */
typedef struct {
    uint64_t pc, target;
    int32_t *control;
    int ok;
} once_test_thread;

static void once_test_worker(void *ud) {
    once_test_thread *t = (once_test_thread *)ud;
    uint64_t x[8] = {(uint64_t)(uintptr_t)t->control, t->target}, r = 1;
    t->ok = afw_arm64_exec(t->pc, x, NULL, NULL, NULL, &r, NULL) == 0 && r == 0;
}

typedef struct {
    uint64_t set, get;
    uint32_t key;
    uint32_t counter;
    int ok;
} tsd_test_worker;

static int tsd_call(uint64_t pc, uint64_t a, uint64_t b, uint64_t *r) {
    uint64_t x[8] = {a,b};
    return afw_arm64_exec(pc,x,NULL,NULL,NULL,r,NULL);
}
static void tsd_test_thread(void *ud) {
    tsd_test_worker *w = (tsd_test_worker *)ud;
    uint64_t r = 1, p = (uint64_t)(uintptr_t)&w->counter;
    w->ok = tsd_call(w->get,w->key,0,&r) == 0 && r == 0 &&
            tsd_call(w->set,w->key,p,&r) == 0 && r == 0 &&
            tsd_call(w->get,w->key,0,&r) == 0 && r == p;
}

static void test_guest_tsd(void) {
    uint8_t b[1024];
    graph_fixture(b,0,NULL);
    elf_put(b+68,5,4);
    elf_put(b+0x1a0,0x280,8);
    elf_put(b+0x280,0xb9400001,4); /* ldr w1,[x0] */
    elf_put(b+0x284,0x11000421,4); /* add w1,w1,#1 */
    elf_put(b+0x288,0xb9000001,4); /* str w1,[x0] */
    elf_put(b+0x28c,0xd65f03c0,4);
    const char *path = "afw-arm64-tsd.tmp";
    int provider = write_graph_fixture(path,b) ? afw_arm64_load(path) : -1;
    remove(path);
    uint64_t dtor = provider > 0 ? afw_arm64_sym(provider,"real") : 0;
    const char *names[] = {"pthread_key_create","pthread_key_delete","pthread_getspecific","pthread_setspecific"};
    uint64_t pc[4] = {0};
    int h[4], ok = dtor != 0;
    for (int i=0;i<4;++i) {
        h[i] = load_checked_import(names[i],&pc[i]);
        if (h[i]<=0 || !pc[i]) ok=0;
    }
    check("guest TSD imports and destructor relocated",ok);
    if (ok) for (int jit=0;jit<=1;++jit) {
        afw_arm64_set_jit(jit);
        uint32_t keys[3] = {0xfeedface,0,0xdeadbeef}, second=0;
        uint64_t r=1;
        check("TSD invalid destructor rejected",
            tsd_call(pc[0],(uint64_t)(uintptr_t)&keys[1],dtor+1,&r)==0 && r==22);
        int created = tsd_call(pc[0],(uint64_t)(uintptr_t)&keys[1],dtor,&r)==0 && r==0;
        check("TSD key uses four-byte guest output",created && keys[0]==0xfeedface && keys[2]==0xdeadbeef);
        if (!created) continue;
        uint32_t key=keys[1], main_count=0;
        check("TSD live destructor prevents image unload",afw_arm64_unload(provider)==-2);
        check("TSD new key initially null",tsd_call(pc[2],key,0,&r)==0 && r==0);
        uint64_t p=(uint64_t)(uintptr_t)&main_count;
        check("TSD main thread stores value",tsd_call(pc[3],key,p,&r)==0 && r==0);
        tsd_test_worker a={pc[3],pc[2],key,0,0}, c=a;
        afw_os_thread t1,t2;
        int s1=afw_os_thread_start(tsd_test_thread,&a,&t1)==0;
        int s2=afw_os_thread_start(tsd_test_thread,&c,&t2)==0;
        int j1=s1 && afw_os_thread_join(t1)==0, j2=s2 && afw_os_thread_join(t2)==0;
        check("TSD isolates host threads",j1 && j2 && a.ok && c.ok &&
            tsd_call(pc[2],key,0,&r)==0 && r==p);
        check("TSD translated destructors execute at thread exit",j1 && j2 &&
              a.counter==1 && c.counter==1 && main_count==0);
        check("TSD delete never calls destructor",tsd_call(pc[1],key,0,&r)==0 && r==0 && main_count==0);
        check("TSD deleted key rejects set",tsd_call(pc[3],key,p,&r)==0 && r==22);
        int recreated=tsd_call(pc[0],(uint64_t)(uintptr_t)&second,0,&r)==0 && r==0;
        check("TSD reallocated key changes generation",recreated && second!=key);
        if (recreated) {
            check("TSD reallocated key cannot see stale data",tsd_call(pc[2],second,0,&r)==0 && r==0);
            check("TSD new key deletes",tsd_call(pc[1],second,0,&r)==0 && r==0);
        }
    }
    afw_arm64_set_jit(1);
    for (int i=0;i<4;++i) if(h[i]>0) check("TSD import fixture unload",afw_arm64_unload(h[i])==0);
    if(provider>0) check("TSD destructor image unload after key deletion",afw_arm64_unload(provider)==0);
}

static void test_guest_once(void) {
    uint8_t b[1024];
    graph_fixture(b, 0, NULL);
    elf_put(b + 68, 7, 4); /* fixture code plus writable counter */
    elf_put(b + 0x1a0, 0x280, 8);
    elf_put(b + 0x1b8, 0x2a0, 8);
    elf_put(b + 0x1e4, 3, 4);
    elf_put(b + 0x1f0, 0, 4);
    elf_put(b + 0x280, 0x10000100, 4); /* adr x0, counter (+32) */
    elf_put(b + 0x284, 0xb9400001, 4); /* ldr w1, [x0] */
    elf_put(b + 0x288, 0x11000421, 4); /* add w1,w1,#1 */
    elf_put(b + 0x28c, 0xb9000001, 4); /* str w1,[x0] */
    elf_put(b + 0x290, 0xd65f03c0, 4);
    elf_put(b + 0x294, 0xffffffff, 4); /* failing initializer */
    const char *path = "afw-arm64-once.tmp";
    int h = write_graph_fixture(path, b) ? afw_arm64_load(path) : -1;
    remove(path);
    uint64_t pc = 0;
    int ih = load_checked_import("pthread_once", &pc);
    uint64_t target = h > 0 ? afw_arm64_sym(h, "real") : 0;
    uint64_t data = h > 0 ? afw_arm64_sym(h, "fake") : 0;
    check("pthread_once ELF fixtures loaded", h > 0 && ih > 0 && pc && target && data == target + 32);
    if (h > 0 && ih > 0 && pc && target && data == target + 32) {
        int32_t *counter = (int32_t *)(uintptr_t)data;
        for (int jit = 0; jit <= 1; ++jit) {
            afw_arm64_set_jit(jit);
            int32_t control = 0;
            *counter = 0;
            uint64_t x[8] = {(uint64_t)(uintptr_t)&control, target}, r = 1;
            check("pthread_once invokes real guest initializer",
                  afw_arm64_exec(pc, x, NULL, NULL, NULL, &r, NULL) == 0 &&
                  r == 0 && control == 2 && *counter == 1);
            check("pthread_once does not repeat completed initialization",
                  afw_arm64_exec(pc, x, NULL, NULL, NULL, &r, NULL) == 0 &&
                  r == 0 && *counter == 1);
            control = 0; x[1] = target + 20;
            check("pthread_once never publishes failed callback as done",
                  afw_arm64_exec(pc, x, NULL, NULL, NULL, &r, NULL) == -12 &&
                  control == 0);
            x[1] = target + 1;
            check("pthread_once rejects invalid target",
                  afw_arm64_exec(pc, x, NULL, NULL, NULL, &r, NULL) == -12 &&
                  control == 0);
            x[1] = target; control = 7;
            check("pthread_once rejects invalid state",
                  afw_arm64_exec(pc, x, NULL, NULL, NULL, &r, NULL) == -12 &&
                  control == 7);
        }
        afw_arm64_set_jit(0);
        int32_t control = 0;
        *counter = 0;
        once_test_thread a = {pc, target, &control, 0}, c = a;
        afw_os_thread t1, t2;
        int started1 = afw_os_thread_start(once_test_worker, &a, &t1) == 0;
        int started2 = afw_os_thread_start(once_test_worker, &c, &t2) == 0;
        int joined1 = started1 && afw_os_thread_join(t1) == 0;
        int joined2 = started2 && afw_os_thread_join(t2) == 0;
        check("pthread_once shared control initializes once across host threads",
              joined1 && joined2 && a.ok && c.ok && control == 2 && *counter == 1);
    }
    afw_arm64_set_jit(1);
    if (ih > 0) check("pthread_once import unload", afw_arm64_unload(ih) == 0);
    if (h > 0) check("pthread_once callback fixture unload", afw_arm64_unload(h) == 0);
}

static void test_zlib_guest_callbacks(void) {
    uint8_t b[1024];
    graph_fixture(b, 0, NULL);
    elf_put(b + 68, 5, 4); /* PF_R | PF_X */
    elf_put(b + 0x1a0, 0x280, 8);
    elf_put(b + 0x1b8, 0x290, 8);
    elf_put(b + 0x1e4, 3, 4);
    elf_put(b + 0x1f0, 0, 4);
    elf_put(b + 0x280, 0xf9400010, 4); /* ldr x16, [x0] */
    elf_put(b + 0x284, 0xaa0103e0, 4); /* mov x0, x1 */
    elf_put(b + 0x288, 0xaa0203e1, 4); /* mov x1, x2 */
    elf_put(b + 0x28c, 0xd61f0200, 4); /* br x16 */
    elf_put(b + 0x290, 0xf9400410, 4); /* ldr x16, [x0,#8] */
    elf_put(b + 0x294, 0xaa0103e0, 4); /* mov x0, x1 */
    elf_put(b + 0x298, 0xd61f0200, 4); /* br x16 */
    const char *path = "afw-arm64-zlib-callback.tmp";
    int h = write_graph_fixture(path, b) ? afw_arm64_load(path) : -1;
    remove(path);
    uint64_t imports[4] = {0};
    int handles[4], ok = h > 0;
    const char *names[4] = {"calloc", "free", "deflateInit_", "deflateEnd"};
    for (int i = 0; i < 4; ++i) {
        handles[i] = load_checked_import(names[i], &imports[i]);
        if (handles[i] <= 0 || !imports[i]) ok = 0;
    }
    uint64_t alloc = h > 0 ? afw_arm64_sym(h, "real") : 0;
    uint64_t release = h > 0 ? afw_arm64_sym(h, "fake") : 0;
    check("mapped executable zlib callbacks and relocated imports", ok && alloc && release);
    if (ok && alloc && release) {
        afw_arm64_z_stream g = {0};
        g.zalloc = alloc; g.zfree = release; g.opaque = (uint64_t)(uintptr_t)imports;
        uint64_t x[8] = {(uint64_t)(uintptr_t)&g, 6, (uint64_t)(uintptr_t)"1.2", 112}, r = 0;
        g.zalloc = alloc + 1;
        check("misaligned callback rejected",
            afw_arm64_exec(imports[2], x, NULL, NULL, NULL, &r, NULL) == 0 &&
            (int32_t)r == Z_STREAM_ERROR && !g.state);
        g.zalloc = alloc;
        int rc = afw_arm64_exec(imports[2], x, NULL, NULL, NULL, &r, NULL);
        check("actual guest callbacks initialize zlib", rc == 0 && (int32_t)r == Z_OK && g.state);
        if (rc == 0 && (int32_t)r == Z_OK) {
            int unload_rc = afw_arm64_unload(h);
            check("live callback stream prevents image unload", unload_rc == -2);
            if (unload_rc == 0) h = -1;
            else check("actual guest free callbacks end zlib",
                afw_arm64_exec(imports[3], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                (int32_t)r == Z_OK && !g.state);
        }
    }
    if (h > 0) check("callback image unloads after end", afw_arm64_unload(h) == 0);
    for (int i = 0; i < 4; ++i)
        if (handles[i] > 0) check("callback import fixture unload", afw_arm64_unload(handles[i]) == 0);
}

static void test_zlib_needed(void) {
    const char *path = "afw-arm64-zlib-needed.tmp";
    const char *names[] = {"compress2", "uncompress2", "compressBound", "gzopen"};
    int handles[4] = {0}, ok = 1;
    uint64_t pc[4] = {0};
    for (int i = 0; i < 4; ++i) {
        uint8_t b[1024];
        size_t n = strlen(names[i]);
        graph_fixture(b, 1, "libz.so");
        elf_put(b + 0x160, 0, 8);
        memset(b + 0x200, 0, 128);
        memcpy(b + 0x201, names[i], n);
        memcpy(b + 0x202 + n, "fake", 5);
        memcpy(b + 0x207 + n, "libz.so", sizeof "libz.so");
        elf_put(b + 0x138, n + 7, 8);
        elf_put(b + 0x1b0, n + 2, 4);
        handles[i] = write_graph_fixture(path, b) ? afw_arm64_load_with_needed(path) : -1;
        remove(path);
        uint64_t sym = handles[i] > 0 ? afw_arm64_sym(handles[i], "fake") : 0;
        if (sym) memcpy(&pc[i], (const void *)(uintptr_t)sym, 8);
        if (!pc[i]) ok = 0;
    }
    check("libz.so DT_NEEDED resolved through real host bridge", ok);
    if (ok) {
        uint8_t plain[] = "libz DT_NEEDED roundtrip", packed[128] = {0}, output[128] = {0};
        uint64_t n = sizeof packed, out = sizeof output, r = 0;
        uint64_t x[8] = {(uint64_t)(uintptr_t)packed, (uint64_t)(uintptr_t)&n,
            (uint64_t)(uintptr_t)plain, sizeof plain, 6};
        int rc = afw_arm64_exec(pc[0], x, NULL, NULL, NULL, &r, NULL);
        check("DT_NEEDED compress2", rc == 0 && (int32_t)r == Z_OK && n > 0 && n <= sizeof packed);
        if (rc == 0 && (int32_t)r == Z_OK) {
            x[0] = (uint64_t)(uintptr_t)output; x[1] = (uint64_t)(uintptr_t)&out;
            x[2] = (uint64_t)(uintptr_t)packed; x[3] = (uint64_t)(uintptr_t)&n;
            check("DT_NEEDED uncompress2 LP64 lengths",
                afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                (int32_t)r == Z_OK && out == sizeof plain && !memcmp(plain, output, sizeof plain));
            out = UINT64_C(0x100000000);
            check("single-shot LP64 overflow rejected",
                afw_arm64_exec(pc[1], x, NULL, NULL, NULL, &r, NULL) == 0 &&
                (int32_t)r == Z_STREAM_ERROR && out == UINT64_C(0x100000000));
        }
        x[0] = UINT64_C(0x100000000);
        check("compressBound preserves LP64 width",
            afw_arm64_exec(pc[2], x, NULL, NULL, NULL, &r, NULL) == 0 && r > x[0]);
        check("unsupported gzopen fails execution instead of fabricating result",
            afw_arm64_exec(pc[3], x, NULL, NULL, NULL, &r, NULL) == -12);
    }
    for (int i = 0; i < 4; ++i)
        if (handles[i] > 0) check("libz dependency fixture unload", afw_arm64_unload(handles[i]) == 0);
}

static void test_legacy_provider(void) {
    const char *env = "AFW_ARM64_LIBSTDCXX";
    const char *old = getenv(env);
    char saved[1024] = {0};
    if (old && strlen(old) >= sizeof saved) { check("legacy provider environment length",0); return; }
    if (old) strcpy(saved,old);
    const char *dir = "afw-arm64-provider-test";
    const char *root = "afw-arm64-provider-test/root.so";
    const char *provider = "afw-arm64-provider-test/provider.so";
    const char *sibling = "afw-arm64-provider-test/libstdc++.so";
    uint8_t b[1024];
    if (afw_os_mkdir(dir,0700) != 0) { check("legacy provider test directory",0); return; }
    graph_fixture(b,1,"libstdc++.so");
    if (!write_graph_fixture(root,b)) { check("write legacy consumer",0); goto done; }
    check("clear legacy provider config",afw_os_setenv(env,"")==0);
    check("legacy dependency stays mandatory without provider",afw_arm64_load_with_needed(root)==-13);
    graph_fixture(b,0,NULL);
    /* A provider with the expected SONAME and a real symbol definition. */
    elf_put(b+152,112,8); elf_put(b+160,112,8);
    elf_put(b+0x150,14,8); elf_put(b+0x158,11,8);
    memset(b+0x160,0,16);
    memcpy(b+0x20b,"libstdc++.so",sizeof "libstdc++.so");
    if (!write_graph_fixture(provider,b)) { check("write legacy provider",0); goto done; }
    check("configure legacy provider",afw_os_setenv(env,provider)==0);
    int h=afw_arm64_load_with_needed(root);
    check("configured legacy ELF resolves real relocation",h>0);
    if(h>0) {
        uint64_t slot=afw_arm64_sym(h,"fake"), ptr=0, value=0;
        if(slot) memcpy(&ptr,(const void *)(uintptr_t)slot,8);
        if(ptr && !(ptr>>48)) memcpy(&value,(const void *)(uintptr_t)ptr,8);
        check("configured provider supplies actual symbol",value==UINT64_C(0x1122334455667788));
        check("configured provider graph unloads",afw_arm64_unload(h)==0);
    }
    if (!write_graph_fixture(sibling,b)) { check("write legacy sibling",0); goto done; }
    elf_put(b+18,62,2); /* wrong architecture */
    if (!write_graph_fixture(provider,b)) { check("write wrong architecture provider",0); goto done; }
    h=afw_arm64_load_with_needed(root);
    check("valid sibling takes precedence over configured path",h>0);
    if(h>0) check("legacy sibling graph unloads",afw_arm64_unload(h)==0);
    remove(sibling);
    check("configured x86-64 ELF rejected",afw_arm64_load_with_needed(root)<0);
    elf_put(b+18,183,2);
    memcpy(b+0x20b,"libwrong.so",sizeof "libwrong.so");
    if (!write_graph_fixture(provider,b)) { check("write wrong SONAME provider",0); goto done; }
    check("configured wrong SONAME rejected",afw_arm64_load_with_needed(root)<0);
    memcpy(b+0x20b,"libstdc++.so",sizeof "libstdc++.so");
    if (!write_graph_fixture(provider,b)) { check("restore legacy provider",0); goto done; }
    elf_put(b+18,62,2);
    if (!write_graph_fixture(sibling,b)) { check("write invalid sibling",0); goto done; }
    check("invalid sibling not bypassed by configured provider",afw_arm64_load_with_needed(root)<0);
    remove(sibling);
    graph_fixture(b,1,"unrelated.so");
    if (!write_graph_fixture(root,b)) { check("write unrelated consumer",0); goto done; }
    check("legacy provider not used for unrelated dependency",afw_arm64_load_with_needed(root)<0);
done:
    check("restore legacy provider config",afw_os_setenv(env,saved)==0);
    remove(root); remove(provider); remove(sibling);
    check("remove legacy provider test directory",afw_os_unlink(dir,1)==0);
}

static void test_needed_graph(void) {
    const char *root = "afw-arm64-graph-root.tmp";
    const char *dep = "afw-arm64-graph-dep.tmp";
    uint8_t b[1024];
    remove(root); remove(dep);
    graph_fixture(b, 1, dep);
    if (!write_graph_fixture(root, b)) { check("write graph root", 0); return; }
    check("missing DT_NEEDED rejects root", afw_arm64_load_with_needed(root) < 0);
    graph_fixture(b, 0, root);
    if (!write_graph_fixture(dep, b)) { check("write graph dependency", 0); goto done; }
    check("DT_NEEDED cycle rejected", afw_arm64_load_with_needed(root) < 0);
    graph_fixture(b, 0, NULL);
    if (!write_graph_fixture(dep, b)) { check("write graph provider", 0); goto done; }

    /* A legacy provider with the same exported name must not shadow the
     * root's declared sibling dependency. */
    uint8_t unrelated_bytes[512];
    elf_symbol_fixture(unrelated_bytes, 0);
    int unrelated = load_dependency_fixture(unrelated_bytes);
    check("unrelated provider loads", unrelated > 0);
    int h = afw_arm64_load_with_needed(root);
    check("DT_NEEDED graph loads provider before consumer", h > 0);
    if (h > 0) {
        uint64_t slot = afw_arm64_sym(h, "fake"), ptr = 0, value = 0;
        if (slot) memcpy(&ptr, (const void *)(uintptr_t)slot, 8);
        /* Avoid dereferencing an unexpected sentinel in a failing test. */
        if (ptr && (ptr >> 48) == 0)
            memcpy(&value, (const void *)(uintptr_t)ptr, 8);
        check("graph relocation uses declared sibling, not global symbol",
              value == UINT64_C(0x1122334455667788));
        check("unload releases entire private graph", afw_arm64_unload(h) == 0);
    }
    if (unrelated > 0)
        check("unrelated provider remains independent", afw_arm64_unload(unrelated) == 0);
    /* Repeated loads detect leaked dependency slots after root unload. */
    int ok = 1;
    for (int i = 0; i < 40; ++i) {
        h = afw_arm64_load_with_needed(root);
        if (h <= 0 || afw_arm64_unload(h) != 0) { ok = 0; break; }
    }
    check("40 graph load/unload cycles without slot exhaustion", ok);
    /* First dependency succeeds, second is missing. Repeat beyond the
     * slot count, then verify that a valid graph can still load. */
    graph_fixture(b, 1, dep);
    memcpy(b + 0x300, b + 0xb0, 160);
    elf_put(b + 128, 0x300, 8);
    elf_put(b + 136, 0x300, 8);
    elf_put(b + 152, 176, 8);
    elf_put(b + 160, 176, 8);
    elf_put(b + 0x390, 1, 8);
    elf_put(b + 0x398, 64, 8);
    memset(b + 0x3a0, 0, 16);
    memcpy(b + 0x240, "afw-arm64-graph-missing.tmp", sizeof "afw-arm64-graph-missing.tmp");
    remove("afw-arm64-graph-missing.tmp");
    if (!write_graph_fixture(root, b)) { check("write failing graph", 0); goto done; }
    ok = 1;
    for (int i = 0; i < 40; ++i) {
        h = afw_arm64_load_with_needed(root);
        if (h > 0) { afw_arm64_unload(h); ok = 0; break; }
    }
    check("late missing dependency always rejects graph", ok);
    graph_fixture(b, 1, dep);
    if (!write_graph_fixture(root, b)) { check("restore graph", 0); goto done; }
    h = afw_arm64_load_with_needed(root);
    check("failed graphs roll back earlier loaded dependency slots", h > 0);
    if (h > 0) check("recovered graph unloads", afw_arm64_unload(h) == 0);
    graph_fixture(b, 1, "../invalid.so");
    if (!write_graph_fixture(root, b)) { check("write invalid graph", 0); goto done; }
    check("DT_NEEDED rejects path traversal", afw_arm64_load_with_needed(root) < 0);
    graph_fixture(b, 1, dep);
    elf_put(b + 0x138, 128, 8);
    if (!write_graph_fixture(root, b)) { check("write invalid offset", 0); goto done; }
    check("DT_NEEDED rejects string offset outside dynstr", afw_arm64_load_with_needed(root) < 0);
done:
    remove(root); remove(dep);
}

typedef struct {
    int calls, fail, reentry_ok, thread_blocked;
} unload_hook_probe;

static void unload_hook_other_thread(void *ud) {
    unload_hook_probe *probe = (unload_hook_probe *)ud;
    static const uint32_t ret[] = {0xd65f03c0u};
    uint64_t out = 0;
    probe->thread_blocked = afw_arm64_exec((uint64_t)(uintptr_t)ret, NULL, NULL,
                                           NULL, NULL, &out, NULL) == -2;
}

static SYSV int32_t test_unload_callback(int32_t handle, void *ud) {
    unload_hook_probe *probe = (unload_hook_probe *)ud;
    static const uint32_t ret[] = {0xd65f03c0u};
    uint64_t out = 0;
    afw_os_thread thread;
    ++probe->calls;
    probe->reentry_ok =
        afw_arm64_exec((uint64_t)(uintptr_t)ret, NULL, NULL, NULL, NULL, &out, NULL) == 0 &&
        afw_arm64_unload(handle) == -2 &&
        afw_arm64_load("not-opened-during-hook.tmp") == -2;
    if (afw_os_thread_start(unload_hook_other_thread, probe, &thread) == 0)
        (void)afw_os_thread_join(thread);
    return probe->fail ? -14 : 0;
}

static void test_unload_hook(void) {
    uint8_t b[512];
    elf_symbol_fixture(b, 0);
    elf_put(b + 68, 5, 4);
    int h = load_dependency_fixture(b);
    unload_hook_probe probe = {0};
    check("unload hook fixture loads", h > 0);
    if (h <= 0) return;
    uint64_t pc = afw_arm64_sym(h, "real");
    int pinned = pc && afw_arm64_pin_native(h, pc) == 0;
    check("unload hook fixture pin", pinned);
    if (pinned) {
        check("busy unload never calls hook",
              afw_arm64_unload_with_hook(h, test_unload_callback, &probe) == -2 &&
              probe.calls == 0);
        check("release fixture pin", afw_arm64_unpin_native(h) == 0);
    }
    probe.fail = 1;
    check("failed unload hook retains mapping",
          afw_arm64_unload_with_hook(h, test_unload_callback, &probe) == -14 &&
          probe.calls == 1 && afw_arm64_sym(h, "real") == pc);
    check("hook thread can execute but recursive lifecycle operations blocked", probe.reentry_ok);
    check("concurrent execution rejected during cleanup", probe.thread_blocked);
    probe.fail = 0;
    check("successful unload hook releases mapping",
          afw_arm64_unload_with_hook(h, test_unload_callback, &probe) == 0 &&
          probe.calls == 2 && afw_arm64_sym(h, "real") == 0);
}

/* Real AArch64 constructors mutate exported data; verify DT_INIT runs
 * first, then the relocated array entry. */
static void constructor_fixture(uint8_t b[1024]) {
    graph_fixture(b, 0, NULL);
    elf_put(b + 68, 7, 4);
    memcpy(b + 0x300, b + 0x100, 96);
    elf_put(b + 128, 0x300, 8);
    elf_put(b + 136, 0x300, 8);
    elf_put(b + 152, 192, 8);
    elf_put(b + 160, 192, 8);
    const uint64_t tags[][2] = {
        {12, 0x280}, {25, 0x2e0}, {27, 8},
        {7, 0x2e8}, {8, 24}, {9, 24}, {0, 0}
    };
    for (size_t i = 0; i < sizeof tags / sizeof tags[0]; ++i) {
        elf_put(b + 0x350 + i * 16, tags[i][0], 8);
        elf_put(b + 0x358 + i * 16, tags[i][1], 8);
    }
    const uint32_t init[] = {0x10fff780u, 0xd2800221u, 0xf9000001u, 0xd65f03c0u};
    const uint32_t array[] = {0x10fff700u, 0xf9400001u, 0x91006421u, 0xf9000001u, 0xd65f03c0u};
    memcpy(b + 0x280, init, sizeof init);
    memcpy(b + 0x290, array, sizeof array);
    elf_put(b + 0x2e8, 0x2e0, 8);
    elf_put(b + 0x2f0, 1027, 8);
    elf_put(b + 0x2f8, 0x290, 8);
}
static void test_graph_constructors(void) {
    const char *path = "afw-arm64-ctor-fixture.tmp";
    uint8_t b[1024];
    constructor_fixture(b);
    if (!write_graph_fixture(path, b)) { check("write constructor fixture", 0); return; }
    int h = afw_arm64_load_with_needed(path);
    check("DT_INIT and DT_INIT_ARRAY load", h > 0);
    if (h > 0) {
        uint64_t addr = afw_arm64_sym(h, "real"), v = 0;
        if (addr) memcpy(&v, (const void *)(uintptr_t)addr, 8);
        check("constructor execution order and relocated target", v == 42);
        check("initialized graph unloads", afw_arm64_unload(h) == 0);
    }
    constructor_fixture(b);
    elf_put(b + 0x280, 0xffffffffu, 4);
    if (!write_graph_fixture(path, b)) { check("write bad init fixture", 0); goto done; }
    check("failed DT_INIT rejects graph", afw_arm64_load_with_needed(path) == -15);
    constructor_fixture(b);
    elf_put(b + 0x290, 0xffffffffu, 4);
    if (!write_graph_fixture(path, b)) { check("write bad array fixture", 0); goto done; }
    int ok = 1;
    for (int i = 0; i < 40; ++i) {
        h = afw_arm64_load_with_needed(path);
        if (h != -15) { if (h > 0) afw_arm64_unload(h); ok = 0; break; }
    }
    check("failed DT_INIT_ARRAY rolls back forty graph loads", ok);
    constructor_fixture(b);
    elf_put(b + 0x2f8, 0x400, 8);
    if (!write_graph_fixture(path, b)) { check("write invalid target fixture", 0); goto done; }
    check("constructor target outside file-backed executable range rejected",
          afw_arm64_load_with_needed(path) == -15);
    constructor_fixture(b);
    if (!write_graph_fixture(path, b)) { check("restore constructor fixture", 0); goto done; }
    h = afw_arm64_load_with_needed(path);
    check("valid graph still loads after constructor errors", h > 0);
    if (h > 0) check("recovered graph unloads", afw_arm64_unload(h) == 0);
done:
    remove(path);
}

int main(void) {
    test_graph_constructors();
    test_unload_hook();
    test_needed_graph();
    test_legacy_provider();
    test_native_pin();
    test_elf_large_alignment();
    test_elf_validation();
    test_elf_symbols();
    test_elf_aps2();
    test_elf_dependencies();
    test_zlib_guest_layout();
    test_checked_imports();
    test_import_fixture_name_lengths();
    test_guest_mutex();
    test_guest_rwlock();
    test_guest_system_queries();
    test_guest_mappings();
    test_guest_fd_imports();
    test_guest_entropy();
    test_guest_errno();
    test_mupdf_math_imports();
    test_sized_deallocation();
    test_zlib_import_dispatch();
    test_zlib_bound_import();
    test_guest_tsd();
    test_guest_once();
    test_zlib_guest_callbacks();
    test_zlib_needed();
    test_fused_rounding();
    test_exclusive_reservations();
    test_jit_source_identity();
    test_raw_call_abi();
    test_guest_vm();
    test_jni_descriptor_packing();
    test_reference_callback_sequence();
    test_elf_page_bias();
    /* Test 1: ARM64 tight loop sum(1..n) = n*(n+1)/2 for n=10 (JIT + Interp) and n=100000 (JIT)
     *   mov x1, #0          ; 0xD2800001
     * loop:
     *   cbz x0, done        ; 0xB4000080 (off=+4 insns)
     *   add x1, x1, x0      ; 0x8B000021
     *   sub x0, x0, #1      ; 0xD1000400
     *   b loop              ; 0x17FFFFFD (off=-3 insns -> loops inside JIT block!)
     * done:
     *   mov x0, x1          ; 0xAA0103E0
     *   ret                 ; 0xD65F03C0
     */
    {
        static const uint32_t code[] = {
            0xD2800001u, 0xB4000080u, 0x8B000021u, 0xD1000400u,
            0x17FFFFFDu, 0xAA0103E0u, 0xD65F03C0u,
        };
        uint64_t args10[8] = { 10, 0, 0, 0, 0, 0, 0, 0 };
        uint64_t args100k[8] = { 100000, 0, 0, 0, 0, 0, 0, 0 };
        uint64_t r = 0;
        run_both_modes("ARM64 loop sum(1..10) == 55 (JIT == Interp)", code, args10, NULL, 55ULL, 0, 0.0);
        afw_arm64_set_jit(1);
        check("ARM64 100k-iteration tight loop via JIT executes cleanly",
              afw_arm64_exec((uint64_t)(uintptr_t)code, args100k, NULL, NULL, NULL, &r, NULL) == 0);
        check("ARM64 100k-iteration tight loop == 5000050000", r == 5000050000ULL);
    }

    /* Test 2: SSE2 JIT scalar FP (d0 = (d0 + d1) * d2 / d3 = (3.5 + 1.5) * 4.0 / 2.0 = 10.0)
     *   fadd d0, d0, d1     ; 0x1E612800
     *   fmul d0, d0, d2     ; 0x1E620800
     *   fdiv d0, d0, d3     ; 0x1E631800
     *   ret                 ; 0xD65F03C0
     */
    {
        static const uint32_t code[] = { 0x1E612800u, 0x1E620800u, 0x1E631800u, 0xD65F03C0u };
        double dargs[8] = { 3.5, 1.5, 4.0, 2.0, 0, 0, 0, 0 };
        run_both_modes("ARM64 SSE2 JIT FADD+FMUL+FDIV == 10.0 (JIT == Interp)", code, NULL, dargs, 0, 1, 10.0);
    }

    /* Test 3: FP FMADD (interpreter fallback seamlessly resumes JIT RET) */
    {
        static const uint32_t code[] = { 0x1F410800u, 0xD65F03C0u };
        double dargs[8] = { 3.5, 2.0, 1.25, 0, 0, 0, 0, 0 };
        run_both_modes("ARM64 FP fmadd == 8.25 (JIT+fallback == Interp)", code, NULL, dargs, 0, 1, 8.25);
    }

    /* Test 4: ADDS/SUBS flag capture + B.LT + CSEL + MADD (JIT == Interp)
     *   subs x2, x0, x1        ; 0xEB010002 (if x0 < x1 -> LT)
     *   csel x3, x0, x1, lt    ; 0x9A81B003 (min(x0, x1))
     *   madd x0, x3, x1, x0    ; 0x9B010060 (x3 * x1 + x0)
     *   ret                    ; 0xD65F03C0
     */
    {
        static const uint32_t code[] = { 0xEB010002u, 0x9A81B003u, 0x9B010060u, 0xD65F03C0u };
        uint64_t a1[8] = { 5, 9, 0, 0, 0, 0, 0, 0 };  /* min=5 -> 5*9+5 = 50 */
        uint64_t a2[8] = { 12, 4, 0, 0, 0, 0, 0, 0 }; /* min=4 -> 4*4+12 = 28 */
        run_both_modes("ARM64 SUBS+CSEL(lt)+MADD case 1 == 50 (JIT == Interp)", code, a1, NULL, 50ULL, 0, 0.0);
        run_both_modes("ARM64 SUBS+CSEL(lt)+MADD case 2 == 28 (JIT == Interp)", code, a2, NULL, 28ULL, 0, 0.0);
    }

    /* Test 5: JNIEnv vtable call + LDP/STP stack frame (JIT translates prologue/epilogue!) */
    {
        static const uint32_t code[] = {
            0xA9BF7BFDu, /* stp x29, x30, [sp, #-16]! */
            0xF9400008u, /* ldr x8, [x0] */
            0xF9429D08u, /* ldr x8, [x8, #0x538] */
            0xD2824681u, /* movz x1, #0x1234 */
            0xD63F0100u, /* blr x8 */
            0xA8C17BFDu, /* ldp x29, x30, [sp], #16 */
            0xD65F03C0u, /* ret */
        };
        int called_slot = -1;
        uint64_t r = 0;
        afw_arm64_set_jit(1);
        check("ARM64 JNIEnv vtable call via JIT executes cleanly",
              afw_arm64_exec((uint64_t)(uintptr_t)code, NULL, NULL, mock_jni_cb, &called_slot, &r, NULL) == 0);
        check("JNI callback received exact slot 167 (NewStringUTF)", called_slot == 167);
        check("JNI return value propagated in x0", r == 0x77771234ULL);
    }

    /* Test 6: ARMv8.3 PACIASP / BTI / PRFM hints + CLZ + REV */
    {
        static const uint32_t code[] = {
            0xD503233Fu, /* paciasp */
            0xD503245Fu, /* bti c */
            0xF9800000u, /* prfm pldl1keep, [x0] (x0 is NOT a valid pointer — must be NOP!) */
            0xDAC01001u, /* clz x1, x0 */
            0xDAC00C02u, /* rev x2, x0 */
            0x8B020020u, /* add x0, x1, x2 */
            0xD50323BFu, /* autiasp */
            0xD65F03C0u, /* ret */
        };
        uint64_t args[8] = { 0x0000000100000000ULL, 0, 0, 0, 0, 0, 0, 0 };
        run_both_modes("ARM64 PACIASP/BTI/PRFM + CLZ + REV == 0x0100001F (JIT == Interp)",
                       code, args, NULL, 0x0100001FULL, 0, 0.0);
    }

    /* Test 7: ARMv8.1 LSE Atomics: CASAL + LDADDAL + SWPAL on [x0]
     *   movz x1, #10           ; 0xD2800141 (expected)
     *   movz x2, #25           ; 0xD2800322 (desired)
     *   casal x1, x2, [x0]     ; 0xC8E1FC02 (size=3, L=1, o0=1, Rs=1, Rn=0, Rt=2 -> [x0]: 10->25, x1=10)
     *   movz x3, #17           ; 0xD2800223
     *   ldaddal x3, x4, [x0]   ; 0xF8E30004 (size=3, A=1, R=1, Rs=3, o3=0, opc=0, Rn=0, Rt=4 -> [x0]: 25->42, x4=25)
     *   movz x5, #100          ; 0xD2800C85
     *   swpal x5, x6, [x0]     ; 0xF8E58006 (size=3, A=1, R=1, Rs=5, o3=1, opc=0, Rn=0, Rt=6 -> [x0]: 42->100, x6=42)
     *   add x0, x1, x4         ; 0x8B040020 (10 + 25 = 35)
     *   add x0, x0, x6         ; 0x8B060000 (35 + 42 = 77)
     *   ret                    ; 0xD65F03C0
     */
    {
        static const uint32_t code[] = {
            0xD2800141u, 0xD2800322u, 0xC8E1FC02u,
            0xD2800223u, 0xF8E30004u,
            0xD2800C85u, 0xF8E58006u,
            0x8B040020u, 0x8B060000u, 0xD65F03C0u,
        };
        uint64_t cell = 10;
        uint64_t args[8] = { (uint64_t)(uintptr_t)&cell, 0, 0, 0, 0, 0, 0, 0 };
        uint64_t r = 0;
        afw_arm64_set_jit(1);
        check("ARM64 LSE CASAL+LDADDAL+SWPAL executes cleanly",
              afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) == 0);
        check("ARM64 LSE result == 77 and cell == 100", r == 77ULL && cell == 100ULL);
    }

    /* Test 8: SMULH/UMULH + ADDS/ADC (128-bit arithmetic) + CCMP
     *   umulh x2, x0, x1       ; 0x9BC17C02 (0x8000000000000000 * 4 >> 64 = 2)
     *   adds  x3, x0, x0       ; 0xAB000003 (sets C=1, Z=1)
     *   adc   x0, x2, xzr      ; 0x9A1F0040 (2 + 0 + C(1) = 3)
     *   ret                    ; 0xD65F03C0
     */
    {
        static const uint32_t code[] = { 0x9BC17C02u, 0xAB000003u, 0x9A1F0040u, 0xD65F03C0u };
        uint64_t args[8] = { 0x8000000000000000ULL, 4ULL, 0, 0, 0, 0, 0, 0 };
        run_both_modes("ARM64 UMULH + ADDS(C=1) + ADC == 3 (JIT == Interp)", code, args, NULL, 3ULL, 0, 0.0);
    }

    /* Test 9: Atomic exclusive increment (LDXR / ADD / STXR on [x0]) */
    {
        static const uint32_t code[] = { 0xC85F7C01u, 0x91001421u, 0xC8027C01u, 0xAA0203E0u, 0xD65F03C0u };
        uint64_t cell = 37;
        uint64_t args[8] = { (uint64_t)(uintptr_t)&cell, 0, 0, 0, 0, 0, 0, 0 };
        uint64_t r = 99;
        check("ARM64 LDXR/STXR atomic executes cleanly",
              afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) == 0);
        check("ARM64 STXR status == 0 and cell == 42", r == 0 && cell == 42ULL);
    }

    /* Test 10: 128-bit NEON SIMD integer (MOVI + ADD.4S) + NEON DUP/UMOV + NEON FP FADD.4S
     *   ldr  q0, [x0]            ; 0x3DC00000 (4 floats: {1.5, 2.5, 3.5, 4.5})
     *   ldr  q1, [x1]            ; 0x3DC00021 (4 floats: {0.5, 1.5, 2.5, 3.5})
     *   fadd v2.4s, v0.4s, v1.4s ; 0x4E21D402 (Q=1,U=0,sz=0,rm=1,opc=26,rn=0,rd=2 -> {2,4,6,8})
     *   str  q2, [x2]            ; 0x3D800042
     *   movz w3, #99             ; 0x52800C63
     *   dup  v4.4s, w3           ; 0x4E040C64 (Q=1,op=0,imm5=4,imm4=1,rn=3,rd=4)
     *   umov w0, v4.s[2]         ; 0x0E143C80 (Q=0,op=0,imm5=0b10100=0x14,imm4=7,rn=4,rd=0)
     *   ret                      ; 0xD65F03C0
     */
    {
        static const uint32_t code[] = {
            0x3DC00000u, 0x3DC00021u, 0x4E21D402u, 0x3D800042u,
            0x52800C63u, 0x4E040C64u, 0x0E143C80u, 0xD65F03C0u,
        };
        float a[4] = { 1.5f, 2.5f, 3.5f, 4.5f };
        float b[4] = { 0.5f, 1.5f, 2.5f, 3.5f };
        float out[4] = { 0, 0, 0, 0 };
        uint64_t args[8] = { (uint64_t)(uintptr_t)a, (uint64_t)(uintptr_t)b, (uint64_t)(uintptr_t)out, 0, 0, 0, 0, 0 };
        uint64_t r = 0;
        check("ARM64 NEON FADD.4S + DUP + UMOV executes cleanly",
              afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) == 0);
        check("ARM64 NEON FADD.4S == {2,4,6,8} and UMOV == 99",
              fabsf(out[0] - 2.0f) < 1e-6f && fabsf(out[1] - 4.0f) < 1e-6f &&
              fabsf(out[2] - 6.0f) < 1e-6f && fabsf(out[3] - 8.0f) < 1e-6f && r == 99ULL);
    }

    /* Test 12: FMOV #imm8 (VFPExpandImm double & single: 1.0 + 2.0 + 1.0f == 4.0) */
    {
        static const uint32_t code[] = {
            0x1E6E1000u, /* fmov d0, #1.0 */
            0x1E601001u, /* fmov d1, #2.0 */
            0x1E612800u, /* fadd d0, d0, d1 -> 3.0 */
            0x1E2E1002u, /* fmov s2, #1.0f */
            0x1E22C042u, /* fcvt d2, s2 */
            0x1E622800u, /* fadd d0, d0, d2 -> 4.0 */
            0xD65F03C0u, /* ret */
        };
        run_both_modes("ARM64 FMOV #imm8 (1.0 + 2.0 + 1.0f == 4.0)", code, NULL, NULL, 0, 1, 4.0);
    }

    /* Test 13: NEON MVNI v0.4s, #0 -> 0xFFFFFFFF */
    {
        static const uint32_t code[] = {
            0x6F000400u, /* mvni v0.4s, #0 */
            0x0E1C3C00u, /* umov w0, v0.s[3] */
            0xD65F03C0u, /* ret */
        };
        run_both_modes("ARM64 NEON MVNI v0.4s, #0 == 0xFFFFFFFF", code, NULL, NULL, 0xFFFFFFFFULL, 0, 0.0);
    }

    /* Regression: exact MOVI opcode encountered in sample APK JNI_OnLoad. */
    {
        static const uint32_t code[] = {
            0x4F008544u, /* movi v4.8h, #0x0a */
            0x0E143C80u, /* umov w0, v4.s[2] */
            0xD65F03C0u,
        };
        run_both_modes("ARM64 MOVI .8H immediate", code, NULL, NULL, 0x000A000AULL, 0, 0.0);
    }
    {
        static const uint32_t code[] = {
            0x6F00A544u, /* mvni v4.8h, #0x0a, lsl #8 */
            0x0E143C80u,
            0xD65F03C0u,
        };
        run_both_modes("ARM64 MVNI .8H shifted immediate", code, NULL, NULL, 0xF5FFF5FFULL, 0, 0.0);
    }

    /* Regression: INS v21.h[1], w22 from sample APK JNI_OnLoad.
     * Preserve the other halfwords, including the high 64 bits. */
    {
        static const uint32_t code[] = {
            0x4F008555u, /* movi v21.8h, #10 */
            0x52824696u, /* movz w22, #0x1234 */
            0x4E061ED5u, /* ins v21.h[1], w22 */
            0x0E043EA0u, /* umov w0, v21.s[0] */
            0xD65F03C0u,
        };
        run_both_modes("ARM64 INS halfword preserves adjacent lane", code, NULL, NULL, 0x1234000AULL, 0, 0.0);
    }
    {
        static const uint32_t code[] = {
            0x4F008555u,
            0x52824696u,
            0x4E061ED5u,
            0x0E1C3EA0u, /* umov w0, v21.s[3] */
            0xD65F03C0u,
        };
        run_both_modes("ARM64 INS preserves upper vector lanes", code, NULL, NULL, 0x000A000AULL, 0, 0.0);
    }

    /* Base SIMD modified-immediate coverage; encodings checked with AArch64 assembler. */
    {
        static const struct {
            const char *name;
            uint32_t code[4];
            uint64_t expected;
        } cases[] = {
            { "ARM64 MOVI MSL #8", {0x4F00C640u, 0x0E043C00u, 0xD65F03C0u, 0}, 0x000012FFULL },
            { "ARM64 MVNI MSL #16", {0x6F00D640u, 0x0E043C00u, 0xD65F03C0u, 0}, 0xFFED0000ULL },
            { "ARM64 ORR immediate preserves other bits", {0x4F00E620u, 0x4F043400u, 0x0E1C3C00u, 0xD65F03C0u}, 0x11119111ULL },
            { "ARM64 BIC halfword immediate", {0x4F00E620u, 0x6F00B600u, 0x0E1C3C00u, 0xD65F03C0u}, 0x01110111ULL },
            { "ARM64 ORR Q=0 clears upper lanes", {0x4F00E620u, 0x0F043400u, 0x0E1C3C00u, 0xD65F03C0u}, 0 },
            { "ARM64 FMOV .4S #1.0", {0x4F03F600u, 0x0E1C3C00u, 0xD65F03C0u, 0}, 0x3F800000ULL },
            { "ARM64 FMOV .2D #-2.0", {0x6F04F400u, 0x4E183C00u, 0xD65F03C0u, 0}, 0xC000000000000000ULL },
        };
        for (size_t i = 0; i < sizeof(cases) / sizeof(cases[0]); i++)
            run_both_modes(cases[i].name, cases[i].code, NULL, NULL, cases[i].expected, 0, 0.0);
    }

    /* Vector-element copy: encodings assembled with clang --target=aarch64-linux-gnu. */
    {
        static const uint32_t dup_alias[] = {
            0x4F00E620u, 0x52824681u, 0x4E1E1C20u,
            0x4E1E0400u, 0x0E1C3C00u, 0xD65F03C0u,
        };
        static const uint32_t dup_q0[] = {
            0x4F00E620u, 0x52824681u, 0x4E1E1C20u,
            0x0E1E0400u, 0x4E183C00u, 0xD65F03C0u,
        };
        static const uint32_t ins_alias[] = {
            0x4F00E620u, 0x52824681u, 0x4E1E1C20u,
            0x6E067400u, 0x0E043C00u, 0xD65F03C0u,
        };
        static const uint32_t ins_byte[] = {
            0x4F00E620u, 0x4F01E441u, 0x6E077C20u,
            0x0E043C00u, 0xD65F03C0u,
        };
        run_both_modes("ARM64 DUP vector element with source alias", dup_alias, NULL, NULL, 0x12341234ULL, 0, 0.0);
        run_both_modes("ARM64 DUP Q=0 zeroes upper vector", dup_q0, NULL, NULL, 0, 0, 0.0);
        run_both_modes("ARM64 INS vector element with source alias", ins_alias, NULL, NULL, 0x12341111ULL, 0, 0.0);
        run_both_modes("ARM64 INS byte from highest source lane", ins_byte, NULL, NULL, 0x22111111ULL, 0, 0.0);
    }

    /* Signed and unsigned lane extraction: verify register width and reject reserved forms. */
    {
        static const struct {
            const char *name;
            uint32_t code[3];
            uint64_t expected;
        } cases[] = {
            {"ARM64 SMOV Wd sign extends byte then zeroes high word", {0x4F04E400u, 0x0E1F2C00u, 0xD65F03C0u}, 0xFFFFFF80ULL},
            {"ARM64 SMOV Xd sign extends byte", {0x4F04E400u, 0x4E1F2C00u, 0xD65F03C0u}, 0xFFFFFFFFFFFFFF80ULL},
            {"ARM64 SMOV Xd sign extends word", {0x4F04E400u, 0x4E1C2C00u, 0xD65F03C0u}, 0xFFFFFFFF80808080ULL},
            {"ARM64 UMOV Wd zero extends byte", {0x4F04E400u, 0x0E1F3C00u, 0xD65F03C0u}, 0x80ULL},
            {"ARM64 UMOV Xd extracts full doubleword", {0x4F04E400u, 0x4E183C00u, 0xD65F03C0u}, 0x8080808080808080ULL},
        };
        static const uint32_t invalid[][2] = {
            {0x4E1F3C00u, 0xD65F03C0u}, /* UMOV Xd from byte */
            {0x0E183C00u, 0xD65F03C0u}, /* UMOV Wd from doubleword */
            {0x0E1C2C00u, 0xD65F03C0u}, /* SMOV Wd from word */
            {0x4E182C00u, 0xD65F03C0u}, /* SMOV Xd from doubleword */
        };
        for (size_t i = 0; i < sizeof(cases) / sizeof(cases[0]); i++)
            run_both_modes(cases[i].name, cases[i].code, NULL, NULL, cases[i].expected, 0, 0.0);
        for (int jit = 0; jit <= 1; jit++) {
            afw_arm64_set_jit(jit);
            for (size_t i = 0; i < sizeof(invalid) / sizeof(invalid[0]); i++) {
                uint64_t r = 0;
                check("ARM64 rejects reserved lane extraction encoding",
                    afw_arm64_exec((uint64_t)(uintptr_t)invalid[i], NULL, NULL, NULL, NULL, &r, NULL) == -10);
            }
        }
    }

    /* CMEQ: exact bitmap smoke-test opcode, all valid lane widths,
     * destination alias, and clearing the high half for Q=0. */
    {
        uint8_t a[16], b[16], out[16], expected[16];
        uint64_t args[8] = {(uint64_t)(uintptr_t)a, (uint64_t)(uintptr_t)b,
                            (uint64_t)(uintptr_t)out};
        for (int i = 0; i < 16; ++i) { a[i] = (uint8_t)i; b[i] = a[i]; }
        b[0] ^= 1; b[9] ^= 1;
        for (int q = 0; q <= 1; ++q) for (int size = 0; size <= (q ? 3 : 2); ++size) {
            uint32_t code[] = {0x3DC00000u, 0x3DC00021u,
                0x2E218C00u | ((uint32_t)q << 30) | ((uint32_t)size << 22),
                0x3D800040u, 0xD65F03C0u};
            int esz = 1 << size, ok = 1;
            memset(expected, 0, sizeof expected);
            for (int i = 0; i < (q ? 16 : 8); i += esz)
                if (!memcmp(a+i, b+i, (size_t)esz)) memset(expected+i, 255, (size_t)esz);
            for (int jit = 0; jit <= 1; ++jit) {
                uint64_t r = 0;
                memset(out, 0x55, sizeof out);
                afw_arm64_set_jit(jit);
                if (afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) ||
                    memcmp(out, expected, sizeof out)) ok = 0;
            }
            check("ARM64 CMEQ vector lane masks and upper-half clearing", ok);
        }
        afw_arm64_set_jit(1);
    }

    /* MVN/NOT: exact NDK zlib APK opcode, Q=0/1 and alias/non-alias. */
    {
        uint8_t in[16], out[16], expected[16];
        uint64_t args[8] = {(uint64_t)(uintptr_t)in, (uint64_t)(uintptr_t)out};
        for (int i = 0; i < 16; ++i) in[i] = (uint8_t)(i * 17);
        for (int q = 0; q <= 1; ++q) for (int rd = 0; rd <= 1; ++rd) {
            uint32_t code[] = {0x3DC00000u, 0x3DC00001u,
                0x2E205800u | ((uint32_t)q << 30) | (uint32_t)rd,
                0x3D800020u | (uint32_t)rd, 0xD65F03C0u};
            memset(expected, 0, sizeof expected);
            for (int i = 0; i < (q ? 16 : 8); ++i) expected[i] = (uint8_t)~in[i];
            for (int jit = 0; jit <= 1; ++jit) {
                afw_arm64_set_jit(jit);
                memset(out, 0x77, sizeof out);
                uint64_t r = 0;
                check("ARM64 MVN vector complement and upper-half clearing",
                    afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) == 0 &&
                    !memcmp(out, expected, sizeof out));
            }
        }
        afw_arm64_set_jit(1);
    }

    /* AntennaPod Conscrypt's exact TBL opcode. */
    {
        uint8_t table[16], indices[16], out[16], expected[16];
        for (unsigned i = 0; i < 16; ++i) {
            table[i] = (uint8_t)(i + 77);
            indices[i] = (uint8_t)((i & 1) ? 255 : 15 - i);
        }
        /* Compute the oracle only after every table byte is initialized. */
        for (unsigned i = 0; i < 16; ++i) {
            expected[i] = indices[i] < 16 ? table[indices[i]] : 0;
        }
        uint32_t code[] = {0x3DC00014u, 0x3DC00021u, 0x4E010282u,
                           0x3D800042u, 0xD65F03C0u};
        uint64_t args[8] = {(uint64_t)(uintptr_t)table, (uint64_t)(uintptr_t)indices,
                            (uint64_t)(uintptr_t)out};
        for (int jit = 0; jit <= 1; ++jit) {
            afw_arm64_set_jit(jit);
            uint64_t r = 0;
            memset(out, 0x55, sizeof out);
            check("Conscrypt exact TBL opcode executes",
                  afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) == 0 &&
                  !memcmp(out, expected, 16));
        }
        afw_arm64_set_jit(1);
    }

    /* All TBL/TBX forms: wrapping table register list, boundary indices,
     * out-of-range unsigned indices, destination aliasing every input,
     * and Q=0 clearing the upper half even for TBX. */
    {
        uint8_t table[64], indices[16], prior[16], out[16], expected[16];
        const unsigned dest[] = {30,31,0,1,2,3};
        for (unsigned i = 0; i < 64; ++i) table[i] = (uint8_t)(101 + i);
        for (unsigned i = 0; i < 16; ++i) prior[i] = (uint8_t)(210 + i);
        uint64_t args[8] = {(uint64_t)(uintptr_t)table, (uint64_t)(uintptr_t)indices,
                            (uint64_t)(uintptr_t)prior, (uint64_t)(uintptr_t)out};
        for (unsigned count = 1; count <= 4; ++count) {
            unsigned lim = count * 16;
            uint8_t pattern[16] = {0,15,16,31,32,47,48,63,
                (uint8_t)(lim - 1), (uint8_t)lim, 64,127,128,255,1,7};
            memcpy(indices, pattern, 16);
            for (unsigned q = 0; q <= 1; ++q) for (unsigned ext = 0; ext <= 1; ++ext)
                for (unsigned d = 0; d < sizeof dest / sizeof dest[0]; ++d) {
                    unsigned rd = dest[d];
                    const uint8_t *old = d < 4 ? table + 16*d : d == 4 ? indices : prior;
                    memset(expected, 0, 16);
                    for (unsigned i = 0; i < (q ? 16u : 8u); ++i)
                        expected[i] = indices[i] < lim ? table[indices[i]] : ext ? old[i] : 0;
                    uint32_t code[] = {
                        0x3DC0001Eu, 0x3DC0041Fu, 0x3DC00800u, 0x3DC00C01u,
                        0x3DC00022u, 0x3DC00043u,
                        0x0E000000u | (q << 30) | (2u << 16) | ((count-1) << 13) |
                        (ext << 12) | (30u << 5) | rd,
                        0x3D800060u | rd, 0xD65F03C0u};
                    int ok = 1;
                    for (int jit = 0; jit <= 1; ++jit) {
                        uint64_t r = 0;
                        memset(out, 0x55, 16);
                        afw_arm64_set_jit(jit);
                        if (afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) ||
                            memcmp(out, expected, 16)) ok = 0;
                    }
                    check("ARM64 TBL/TBX table lengths, aliasing and unsigned misses", ok);
                }
        }
        afw_arm64_set_jit(1);
    }

    /* EXT: exact Conscrypt opcode and every legal offset, both widths,
     * independent sources and destination aliases. */
    {
        uint8_t a[16], b[16], joined[32], out[16], expected[16];
        for (unsigned i = 0; i < 16; ++i) {
            a[i] = (uint8_t)(0x10u + i);
            b[i] = (uint8_t)(0x80u + i);
        }
        uint64_t args[8] = {(uint64_t)(uintptr_t)a, (uint64_t)(uintptr_t)b,
                            (uint64_t)(uintptr_t)out};
        const unsigned dest[] = {1, 8, 4};
        for (unsigned q = 0; q <= 1; ++q) {
            unsigned width = q ? 16u : 8u;
            memcpy(joined, a, width);
            memcpy(joined + width, b, width);
            for (unsigned off = 0; off < width; ++off) {
                memset(expected, 0, sizeof expected);
                memcpy(expected, joined + off, width);
                for (unsigned d = 0; d < sizeof dest / sizeof dest[0]; ++d) {
                    unsigned rd = dest[d];
                    uint32_t code[] = {0x3DC00008u, 0x3DC00024u,
                        0x2E000000u | (q << 30) | (4u << 16) |
                        (off << 11) | (8u << 5) | rd,
                        0x3D800040u | rd, 0xD65F03C0u};
                    for (int jit = 0; jit <= 1; ++jit) {
                        uint64_t r = 0;
                        afw_arm64_set_jit(jit);
                        memset(out, 0x55, sizeof out);
                        uint64_t b0, j0, i0, b1, j1, i1;
                        uint32_t used, cap;
                        afw_arm64_get_stats(&b0, &j0, &i0, &used, &cap);
                        check("ARM64 EXT byte window, alias and upper-half clearing",
                            afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) == 0 &&
                            !memcmp(out, expected, sizeof out));
                        afw_arm64_get_stats(&b1, &j1, &i1, &used, &cap);
                        check("EXT five-instruction path uses the selected engine exclusively",
                              jit ? (j1-j0 == 5 && i1 == i0) : (i1-i0 == 5 && j1 == j0));
                        if (code[2] == 0x6E047901u)
                            printf("EXT 0x6e047901 jit=%d native=%llu interpreted=%llu\n",
                                   jit, (unsigned long long)(j1-j0), (unsigned long long)(i1-i0));
                    }
                }
            }
        }
        /* Reserved Q=0 offsets must fail, not silently wrap. */
        for (int jit = 0; jit <= 1; ++jit) {
            uint32_t code[] = {0x2E044101u, 0xD65F03C0u};
            uint64_t r = 0;
            afw_arm64_set_jit(jit);
            check("ARM64 EXT rejects reserved offset", afw_arm64_exec(
                (uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) != 0);
        }
        afw_arm64_set_jit(1);
    }

    /* UMAXV: real NDK zlib opcode, all allocated arrangements, unsigned
     * ordering, source/destination aliasing and scalar zero extension. */
    {
        uint8_t in[16], out[16], expected[16];
        uint64_t args[8] = {(uint64_t)(uintptr_t)in, (uint64_t)(uintptr_t)out};
        for (int q = 0; q <= 1; ++q) for (int size = 0; size <= (q ? 2 : 1); ++size) {
            int esz = 1 << size, nbytes = q ? 16 : 8;
            uint32_t maximum = (uint32_t)1 << (esz * 8 - 1);
            for (int pos = 0; pos < nbytes; pos += esz) {
                memset(in, 0x7f, (size_t)nbytes);
                if (!q) memset(in + 8, 0xff, 8); /* inactive lanes must be ignored */
                memcpy(in + pos, &maximum, (size_t)esz);
                memset(expected, 0, sizeof expected);
                memcpy(expected, &maximum, (size_t)esz);
                for (int rd = 0; rd <= 1; ++rd) {
                    uint32_t code[] = {0x3DC00000u, 0x3DC00001u,
                        0x2E30A800u | ((uint32_t)q << 30) | ((uint32_t)size << 22) | (uint32_t)rd,
                        0x3D800020u | (uint32_t)rd, 0xD65F03C0u};
                    int ok = 1;
                    for (int jit = 0; jit <= 1; ++jit) {
                        uint64_t r = 0;
                        memset(out, 0x55, sizeof out);
                        afw_arm64_set_jit(jit);
                        if (afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) ||
                            memcmp(out, expected, sizeof out)) ok = 0;
                    }
                    check("ARM64 UMAXV unsigned maximum and scalar clearing", ok);
                }
            }
        }
        static const uint32_t invalid[][2] = {
            {0x2EB0A800u, 0xD65F03C0u},
            {0x2EF0A800u, 0xD65F03C0u},
            {0x6EF0A800u, 0xD65F03C0u},
        };
        for (int jit = 0; jit <= 1; ++jit) {
            afw_arm64_set_jit(jit);
            for (size_t i = 0; i < sizeof invalid / sizeof invalid[0]; ++i) {
                uint64_t r = 0;
                check("ARM64 rejects reserved UMAXV encoding",
                    afw_arm64_exec((uint64_t)(uintptr_t)invalid[i], NULL, NULL, NULL, NULL, &r, NULL) == -10);
            }
        }
        afw_arm64_set_jit(1);
    }

    /* ADDV: exact Bitmap opcode, all five legal shapes, modulo overflow,
     * destination alias/non-alias and zeroing the upper scalar register bits. */
    {
        uint8_t a[16], out[16], expected[16];
        uint64_t args[8] = {(uint64_t)(uintptr_t)a, (uint64_t)(uintptr_t)out};
        memset(a, 0xff, sizeof a);
        for (int q = 0; q <= 1; ++q) for (int size = 0; size <= (q ? 2 : 1); ++size) {
            int esz = 1 << size, lanes = (q ? 16 : 8) / esz;
            uint32_t sum = (uint32_t)(-lanes);
            memset(expected, 0, sizeof expected);
            memcpy(expected, &sum, (size_t)esz);
            for (int rd = 0; rd <= 1; ++rd) {
                uint32_t code[] = {0x3DC00000u, 0x3DC00001u,
                    0x0E31B800u | ((uint32_t)q << 30) | ((uint32_t)size << 22) | (uint32_t)rd,
                    0x3D800020u | (uint32_t)rd, 0xD65F03C0u};
                int ok = 1;
                for (int jit = 0; jit <= 1; ++jit) {
                    uint64_t r = 0;
                    memset(out, 0x55, sizeof out);
                    afw_arm64_set_jit(jit);
                    if (afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) ||
                        memcmp(out, expected, sizeof out)) ok = 0;
                }
                check("ARM64 ADDV scalar sum, wrap and upper clearing", ok);
            }
        }
        static const uint32_t invalid[][2] = {
            {0x0EB1B800u, 0xD65F03C0u}, /* reserved .2S */
            {0x0EF1B800u, 0xD65F03C0u}, /* reserved .1D */
            {0x4EF1B800u, 0xD65F03C0u}, /* reserved .2D */
        };
        for (int jit = 0; jit <= 1; ++jit) {
            afw_arm64_set_jit(jit);
            for (size_t i = 0; i < sizeof invalid / sizeof invalid[0]; ++i) {
                uint64_t r = 0;
                check("ARM64 rejects reserved ADDV encoding",
                    afw_arm64_exec((uint64_t)(uintptr_t)invalid[i], NULL, NULL, NULL, NULL, &r, NULL) == -10);
            }
        }
        afw_arm64_set_jit(1);
    }

    /* SIMD permutes, including the exact UZP1 opcode from JNI_OnLoad.
     * Distinct source bytes detect ordering errors and destination aliasing. */
    {
        static const struct {
            const char *name;
            uint32_t code[5];
            uint8_t expected[16];
        } cases[] = {
            {"ARM64 UZP1 .16B (APK regression)", {0x3DC00015u, 0x3DC00036u, 0x4E161AB5u, 0x3D800055u, 0xD65F03C0u},
                {0,2,4,6,8,10,12,14,16,18,20,22,24,26,28,30}},
            {"ARM64 UZP2 .16B", {0x3DC00015u, 0x3DC00036u, 0x4E165AB5u, 0x3D800055u, 0xD65F03C0u},
                {1,3,5,7,9,11,13,15,17,19,21,23,25,27,29,31}},
            {"ARM64 TRN1 .16B", {0x3DC00015u, 0x3DC00036u, 0x4E162AB5u, 0x3D800055u, 0xD65F03C0u},
                {0,16,2,18,4,20,6,22,8,24,10,26,12,28,14,30}},
            {"ARM64 TRN2 .16B", {0x3DC00015u, 0x3DC00036u, 0x4E166AB5u, 0x3D800055u, 0xD65F03C0u},
                {1,17,3,19,5,21,7,23,9,25,11,27,13,29,15,31}},
            {"ARM64 ZIP1 .16B", {0x3DC00015u, 0x3DC00036u, 0x4E163AB5u, 0x3D800055u, 0xD65F03C0u},
                {0,16,1,17,2,18,3,19,4,20,5,21,6,22,7,23}},
            {"ARM64 ZIP2 .16B", {0x3DC00015u, 0x3DC00036u, 0x4E167AB5u, 0x3D800055u, 0xD65F03C0u},
                {8,24,9,25,10,26,11,27,12,28,13,29,14,30,15,31}},
            {"ARM64 UZP1 .4H clears upper half", {0x3DC00015u, 0x3DC00036u, 0x0E561AB5u, 0x3D800055u, 0xD65F03C0u},
                {0,1,4,5,16,17,20,21,0,0,0,0,0,0,0,0}},
            {"ARM64 ZIP2 .2D", {0x3DC00015u, 0x3DC00036u, 0x4ED67AB5u, 0x3D800055u, 0xD65F03C0u},
                {8,9,10,11,12,13,14,15,24,25,26,27,28,29,30,31}},
        };
        uint8_t a[16], b[16], out[16];
        uint64_t args[8] = {(uint64_t)(uintptr_t)a, (uint64_t)(uintptr_t)b, (uint64_t)(uintptr_t)out};
        for (int i = 0; i < 16; i++) { a[i] = (uint8_t)i; b[i] = (uint8_t)(i + 16); }
        for (size_t i = 0; i < sizeof(cases) / sizeof(cases[0]); i++) {
            int ok = 1;
            for (int jit = 0; jit <= 1; jit++) {
                uint64_t r = 0;
                memset(out, 0xFF, sizeof(out));
                afw_arm64_set_jit(jit);
                if (afw_arm64_exec((uint64_t)(uintptr_t)cases[i].code, args, NULL, NULL, NULL, &r, NULL) != 0 ||
                    memcmp(out, cases[i].expected, sizeof(out)) != 0) ok = 0;
            }
            check(cases[i].name, ok);
        }
    }

    /* Widening multiplies: independently assembled AArch64 opcodes.
     * Inputs have different low/high halves and signed/unsigned interpretations. */
    {
        static const struct {
            const char *name;
            uint32_t code[6];
            uint16_t expected[8];
        } cases[] = {
            {"ARM64 UMULL2 APK opcode", {0x3DC00016u,0x3DC00025u,0x3DC00055u,0x6E25C2D5u,0x3D800055u,0xD65F03C0u},
                {2295,2550,2805,3060,3315,3570,3825,4080}},
            {"ARM64 UMULL low half", {0x3DC00016u,0x3DC00025u,0x3DC00055u,0x2E25C2D5u,0x3D800055u,0xD65F03C0u},
                {255,510,765,1020,1275,1530,1785,2040}},
            {"ARM64 SMULL2 signed byte", {0x3DC00016u,0x3DC00025u,0x3DC00055u,0x4E25C2D5u,0x3D800055u,0xD65F03C0u},
                {65527,65526,65525,65524,65523,65522,65521,65520}},
            {"ARM64 UMLAL2 wrapping accumulator", {0x3DC00016u,0x3DC00025u,0x3DC00055u,0x6E2582D5u,0x3D800055u,0xD65F03C0u},
                {2294,2549,2804,3059,3314,3569,3824,4079}},
            {"ARM64 SMLSL signed subtract", {0x3DC00016u,0x3DC00025u,0x3DC00055u,0x0E25A2D5u,0x3D800055u,0xD65F03C0u},
                {0,1,2,3,4,5,6,7}},
        };
        uint8_t a[16], b[16];
        uint16_t out[8];
        uint64_t args[8] = {(uint64_t)(uintptr_t)a, (uint64_t)(uintptr_t)b, (uint64_t)(uintptr_t)out};
        for (int i = 0; i < 16; i++) { a[i] = (uint8_t)(i + 1); b[i] = 255; }
        for (size_t i = 0; i < sizeof(cases) / sizeof(cases[0]); i++) {
            int ok = 1;
            for (int jit = 0; jit <= 1; jit++) {
                uint64_t r = 0;
                memset(out, 0xFF, sizeof(out));
                afw_arm64_set_jit(jit);
                if (afw_arm64_exec((uint64_t)(uintptr_t)cases[i].code, args, NULL, NULL, NULL, &r, NULL) != 0 ||
                    memcmp(out, cases[i].expected, sizeof(out)) != 0) ok = 0;
            }
            check(cases[i].name, ok);
        }
    }

    /* Wider lane inputs, aliasing both operands and modular 64-bit arithmetic.
     * Encodings assembled with clang --target=aarch64-linux-gnu and llvm-objdump. */
    {
        static const uint32_t umull_h[] = {
            0x3DC00000u, 0x3DC00021u, 0x2E61C000u, 0x3D800040u, 0xD65F03C0u
        };
        static const uint32_t smull2_s[] = {
            0x3DC00000u, 0x3DC00021u, 0x4EA1C001u, 0x3D800041u, 0xD65F03C0u
        };
        static const uint32_t umlsl_s[] = {
            0x3DC00000u, 0x3DC00021u, 0x3DC00042u, 0x2EA1A002u, 0x3D800042u, 0xD65F03C0u
        };
        static const uint16_t ah[8] = {65535, 32768, 2, 0, 1, 2, 3, 4};
        static const uint16_t bh[8] = {65535, 2, 32768, 9, 5, 6, 7, 8};
        static const uint32_t expected_h[4] = {0xFFFE0001u, 65536u, 65536u, 0};
        static const uint32_t as[4] = {0xFFFFFFFFu, 2, 0x80000000u, 0x7FFFFFFFu};
        static const uint32_t bs[4] = {0xFFFFFFFFu, 3, 0xFFFFFFFFu, 0x80000000u};
        static const uint64_t expected_s[2] = {0x80000000ULL, 0xC000000080000000ULL};
        static const uint64_t expected_sub[2] = {0x00000001FFFFFFFFULL, 0xFFFFFFFFFFFFFFFEULL};
        static const uint32_t invalid[] = {0x2EE1C000u, 0xD65F03C0u}; /* reserved size=3 */
        for (int jit = 0; jit <= 1; jit++) {
            uint64_t out[2] = {0, 0}, r = 0;
            uint64_t args[8] = {(uint64_t)(uintptr_t)ah, (uint64_t)(uintptr_t)bh, (uint64_t)(uintptr_t)out};
            afw_arm64_set_jit(jit);
            check("ARM64 UMULL halfwords with destination aliasing first source",
                afw_arm64_exec((uint64_t)(uintptr_t)umull_h, args, NULL, NULL, NULL, &r, NULL) == 0 &&
                memcmp(out, expected_h, sizeof(out)) == 0);
            args[0] = (uint64_t)(uintptr_t)as;
            args[1] = (uint64_t)(uintptr_t)bs;
            check("ARM64 SMULL2 signed words with destination aliasing second source",
                afw_arm64_exec((uint64_t)(uintptr_t)smull2_s, args, NULL, NULL, NULL, &r, NULL) == 0 &&
                memcmp(out, expected_s, sizeof(out)) == 0);
            out[0] = 0; out[1] = 4;
            check("ARM64 UMLSL wraps full 64-bit accumulator",
                afw_arm64_exec((uint64_t)(uintptr_t)umlsl_s, args, NULL, NULL, NULL, &r, NULL) == 0 &&
                memcmp(out, expected_sub, sizeof(out)) == 0);
            check("ARM64 widening multiply rejects reserved 64-bit source size",
                afw_arm64_exec((uint64_t)(uintptr_t)invalid, NULL, NULL, NULL, NULL, &r, NULL) == -10);
        }
    }

    /* Scalar SIMD lane copies (MOV aliases of DUP): clear all other bits. */
    {
        static const struct {
            const char *name;
            uint32_t code[5];
            uint8_t expected[16];
        } cases[] = {
            {"ARM64 scalar MOV B25 exact APK opcode", {0x3DC00017u,0x3DC00039u,0x5E0306F9u,0x3D800059u,0xD65F03C0u}, {1}},
            {"ARM64 scalar MOV H0 self alias", {0x3DC00000u,0x5E1E0400u,0x3D800040u,0xD65F03C0u,0}, {14,15}},
            {"ARM64 scalar MOV S1", {0x3DC00002u,0x3DC00021u,0x5E1C0441u,0x3D800041u,0xD65F03C0u}, {12,13,14,15}},
            {"ARM64 scalar MOV D3", {0x3DC00004u,0x3DC00023u,0x5E180483u,0x3D800043u,0xD65F03C0u}, {8,9,10,11,12,13,14,15}},
        };
        uint8_t a[16], b[16], out[16];
        uint64_t args[8] = {(uint64_t)(uintptr_t)a, (uint64_t)(uintptr_t)b, (uint64_t)(uintptr_t)out};
        for (int i = 0; i < 16; i++) { a[i] = (uint8_t)i; b[i] = 255; }
        for (size_t i = 0; i < sizeof(cases) / sizeof(cases[0]); i++) {
            for (int jit = 0; jit <= 1; jit++) {
                uint64_t r = 0;
                memset(out, 0xFF, sizeof(out));
                afw_arm64_set_jit(jit);
                check(cases[i].name,
                    afw_arm64_exec((uint64_t)(uintptr_t)cases[i].code, args, NULL, NULL, NULL, &r, NULL) == 0 &&
                    memcmp(out, cases[i].expected, sizeof(out)) == 0);
            }
        }
    }

    /* SIMD shift instructions assembled and disassembled using Clang/LLVM.
     * Exercise full-width shifts, rounding, modular accumulation and aliasing. */
    {
        static const struct {
            const char *name;
            uint32_t code[5];
            uint8_t expected[16];
        } cases[] = {
            {"ARM64 USHR exact APK opcode", {0x3DC00015u, 0xD503201Fu, 0x6F0D06B5u, 0x3D800055u, 0xD65F03C0u}, {16,16,16,16,16,16,16,16,15,15,15,15,15,15,15,15}},
            {"ARM64 SSHR Q=0", {0x3DC00001u, 0x3DC00020u, 0xF0F0420u, 0x3D800040u, 0xD65F03C0u}, {192,192,192,192,192,192,192,192,0,0,0,0,0,0,0,0}},
            {"ARM64 USHR full byte width", {0x3DC00001u, 0x3DC00020u, 0x6F080420u, 0x3D800040u, 0xD65F03C0u}, {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0}},
            {"ARM64 SRSHR signed round", {0x3DC00001u, 0x3DC00020u, 0x4F082420u, 0x3D800040u, 0xD65F03C0u}, {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0}},
            {"ARM64 URSHR unsigned round", {0x3DC00001u, 0x3DC00020u, 0x6F082420u, 0x3D800040u, 0xD65F03C0u}, {1,1,1,1,1,1,1,1,0,0,0,0,0,0,0,0}},
            {"ARM64 SSRA signed accumulate", {0x3DC00001u, 0x3DC00020u, 0x4F081420u, 0x3D800040u, 0xD65F03C0u}, {254,254,254,254,254,254,254,254,255,255,255,255,255,255,255,255}},
            {"ARM64 USRA unsigned accumulate", {0x3DC00001u, 0x3DC00020u, 0x6F081420u, 0x3D800040u, 0xD65F03C0u}, {255,255,255,255,255,255,255,255,255,255,255,255,255,255,255,255}},
            {"ARM64 SRSRA signed rounded accumulate", {0x3DC00001u, 0x3DC00020u, 0x4F083420u, 0x3D800040u, 0xD65F03C0u}, {255,255,255,255,255,255,255,255,255,255,255,255,255,255,255,255}},
            {"ARM64 URSRA unsigned rounded wrap", {0x3DC00001u, 0x3DC00020u, 0x6F083420u, 0x3D800040u, 0xD65F03C0u}, {0,0,0,0,0,0,0,0,255,255,255,255,255,255,255,255}},
            {"ARM64 USHR full doubleword width", {0x3DC00001u, 0x3DC00020u, 0x6F400420u, 0x3D800040u, 0xD65F03C0u}, {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0}},
            {"ARM64 URSHR full doubleword width", {0x3DC00001u, 0x3DC00020u, 0x6F402420u, 0x3D800040u, 0xD65F03C0u}, {1,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0}},
            {"ARM64 SSHR full doubleword width", {0x3DC00001u, 0x3DC00020u, 0x4F400420u, 0x3D800040u, 0xD65F03C0u}, {255,255,255,255,255,255,255,255,0,0,0,0,0,0,0,0}},
            {"ARM64 SRSHR full doubleword width", {0x3DC00001u, 0x3DC00020u, 0x4F402420u, 0x3D800040u, 0xD65F03C0u}, {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0}},
        };
        uint8_t a[16], b[16], out[16];
        uint64_t args[8] = {(uint64_t)(uintptr_t)a, (uint64_t)(uintptr_t)b, (uint64_t)(uintptr_t)out};
        for (int i = 0; i < 16; i++) { a[i] = i < 8 ? 128 : 127; b[i] = 255; }
        for (size_t i = 0; i < sizeof(cases) / sizeof(cases[0]); i++) {
            for (int jit = 0; jit <= 1; jit++) {
                uint64_t r = 0;
                memset(out, 0xAA, sizeof(out));
                afw_arm64_set_jit(jit);
                check(cases[i].name,
                    afw_arm64_exec((uint64_t)(uintptr_t)cases[i].code, args, NULL, NULL, NULL, &r, NULL) == 0 &&
                    memcmp(out, cases[i].expected, sizeof(out)) == 0);
            }
        }
    }

    /* Integer MLA/MLS: encodings verified with AArch64 clang/llvm-objdump. */
    {
        static const uint8_t a[16] = {255,255,255,255,2,0,0,128,128,9,1,0,0,0,0,0}, b[16] = {255,255,255,255,3,0,0,128,7,255,2,0,255,1,2,3}, c[16] = {0,0,0,0,255,255,255,255,1,2,3,4,255,255,255,255};
        static const struct {
            const char *name;
            uint32_t code[6];
            uint8_t expected[16];
        } cases[] = {
            {"ARM64 MLS exact APK opcode", {0x3DC00015u,0x3DC00026u,0x3DC00056u,0x6E2696B6u,0x3D800076u,0xD65F03C0u}, {255,255,255,255,249,255,255,255,129,11,1,4,255,255,255,255}},
            {"ARM64 MLA halfword wrapping", {0x3DC00001u,0x3DC00022u,0x3DC00040u,0x4E629420u,0x3D800060u,0xD65F03C0u}, {1,0,1,0,5,0,255,255,129,196,5,4,255,255,255,255}},
            {"ARM64 MLS word Q=0 upper clear", {0x3DC00001u,0x3DC00022u,0x3DC00040u,0x2EA29420u,0x3D800060u,0xD65F03C0u}, {255,255,255,255,249,255,255,127,0,0,0,0,0,0,0,0}},
            {"ARM64 MLA all registers alias", {0x3DC00000u,0x4EA09400u,0x3D800060u,0xD65F03C0u,0,0}, {0,0,0,0,6,0,0,128,128,73,91,19,0,0,0,0}},
        };
        static const uint32_t invalid[] = {0x4EE09400u, 0xD65F03C0u};
        uint8_t out[16];
        uint64_t args[8] = {(uint64_t)(uintptr_t)a, (uint64_t)(uintptr_t)b,
                            (uint64_t)(uintptr_t)c, (uint64_t)(uintptr_t)out};
        for (int jit = 0; jit <= 1; jit++) {
            afw_arm64_set_jit(jit);
            for (size_t i = 0; i < sizeof(cases) / sizeof(cases[0]); i++) {
                uint64_t r = 0;
                memset(out, 0xAA, sizeof(out));
                check(cases[i].name,
                    afw_arm64_exec((uint64_t)(uintptr_t)cases[i].code, args, NULL, NULL, NULL, &r, NULL) == 0 &&
                    memcmp(out, cases[i].expected, sizeof(out)) == 0);
            }
            uint64_t r = 0;
            check("ARM64 MLA rejects reserved doubleword size",
                afw_arm64_exec((uint64_t)(uintptr_t)invalid, NULL, NULL, NULL, NULL, &r, NULL) == -10);
        }
    }

    /* SIMD structure transfers: encodings verified with clang/llvm-objdump.
     * Distinct lanes, guard bytes, vector register wraparound and writeback. */
    {
        static const uint32_t st3[] = {
            0x3DC00010u, 0x3DC00031u, 0x3DC00052u, 0x4C9F4CF0u, 0xAA0703E0u, 0xD65F03C0u
        };
        static const uint32_t ld3[] = {
            0x0CDF401Fu, 0x3D80003Fu, 0x3D800040u, 0x3D800061u, 0xD65F03C0u
        };
        static const uint32_t ld2[] = {
            0x0CC48000u, 0x3D800020u, 0x3D800041u, 0xD65F03C0u
        };
        static const uint32_t ld1_st1[] = {
            0x4C40AC00u, 0x4C9FAC20u, 0xAA0103E0u, 0xD65F03C0u
        };
        uint8_t input[48], out[50], expected[48], vec[3][16], want[3][16];
        for (int i = 0; i < 48; i++) input[i] = (uint8_t)i;
        for (int l = 0; l < 2; l++)
            for (int v = 0; v < 3; v++)
                memcpy(expected + (l * 3 + v) * 8, input + v * 16 + l * 8, 8);
        for (int jit = 0; jit <= 1; jit++) {
            uint64_t r = 0, args[8] = {(uint64_t)(uintptr_t)input,
                (uint64_t)(uintptr_t)(input + 16), (uint64_t)(uintptr_t)(input + 32),
                0, 0, 0, 0, (uint64_t)(uintptr_t)(out + 1)};
            afw_arm64_set_jit(jit);
            memset(out, 0xAA, sizeof(out));
            check("ARM64 ST3 exact APK opcode interleaves doublewords and advances base",
                afw_arm64_exec((uint64_t)(uintptr_t)st3, args, NULL, NULL, NULL, &r, NULL) == 0 &&
                r == (uint64_t)(uintptr_t)(out + 49) &&
                memcmp(out + 1, expected, 48) == 0 && out[0] == 0xAA && out[49] == 0xAA);
            args[1] = (uint64_t)(uintptr_t)vec[0];
            args[2] = (uint64_t)(uintptr_t)vec[1];
            args[3] = (uint64_t)(uintptr_t)vec[2];
            memset(vec, 0xAA, sizeof(vec));
            memset(want, 0, sizeof(want));
            for (int v = 0; v < 3; v++)
                for (int l = 0; l < 8; l++) want[v][l] = input[l * 3 + v];
            check("ARM64 LD3 wraps register list and clears upper halves",
                afw_arm64_exec((uint64_t)(uintptr_t)ld3, args, NULL, NULL, NULL, &r, NULL) == 0 &&
                r == (uint64_t)(uintptr_t)(input + 24) && memcmp(vec, want, sizeof(vec)) == 0);
            args[4] = 19;
            memset(vec, 0xAA, sizeof(vec));
            memset(want, 0, sizeof(want));
            for (int v = 0; v < 2; v++)
                for (int l = 0; l < 8; l++) want[v][l] = input[l * 2 + v];
            check("ARM64 LD2 uses register post-index increment",
                afw_arm64_exec((uint64_t)(uintptr_t)ld2, args, NULL, NULL, NULL, &r, NULL) == 0 &&
                r == (uint64_t)(uintptr_t)(input + 19) && memcmp(vec, want, 32) == 0);
            args[1] = (uint64_t)(uintptr_t)(out + 1);
            memset(out, 0xAA, sizeof(out));
            check("ARM64 LD1/ST1 register lists remain contiguous",
                afw_arm64_exec((uint64_t)(uintptr_t)ld1_st1, args, NULL, NULL, NULL, &r, NULL) == 0 &&
                r == (uint64_t)(uintptr_t)(out + 33) && memcmp(out + 1, input, 32) == 0 &&
                out[0] == 0xAA && out[33] == 0xAA);
        }
    }

    /* Four-register structure transfers, independently verified memory layouts.
     * Valid opcodes assembled with Clang targeting AArch64 and llvm-objdump. */
    {
        static const uint32_t ld4[] = {0x4C40041Eu,0x3D80003Eu,0x3D80043Fu,0x3D800820u,0x3D800C21u,0xD65F03C0u};
        static const uint32_t st4[] = {0x3DC0001Eu,0x3DC0041Fu,0x3DC00800u,0x3DC00C01u,0x4C84043Eu,0xAA0103E0u,0xD65F03C0u};
        static const uint32_t ld1[] = {0x0C402C00u,0x3D800020u,0x3D800421u,0x3D800822u,0x3D800C23u,0xD65F03C0u};
        static const uint32_t st1[] = {0x0C402C00u,0x0C9F2C20u,0xAA0103E0u,0xD65F03C0u};
        uint8_t input[64], out[66], want[64];
        for (int i = 0; i < 64; i++) input[i] = (uint8_t)(i + 1);
        for (int jit = 0; jit <= 1; jit++) {
            uint64_t r = 0, args[8] = {(uint64_t)(uintptr_t)input,(uint64_t)(uintptr_t)(out+1),0,0,71};
            afw_arm64_set_jit(jit);
            for (int v = 0; v < 4; v++)
                for (int l = 0; l < 8; l++) memcpy(want + v*16 + l*2, input + (l*4+v)*2, 2);
            memset(out, 0xAA, sizeof(out));
            check("ARM64 LD4 halfword deinterleave and register wrap",
                afw_arm64_exec((uint64_t)(uintptr_t)ld4,args,NULL,NULL,NULL,&r,NULL) == 0 &&
                memcmp(out+1,want,64)==0 && out[0]==0xAA && out[65]==0xAA);
            for (int v = 0; v < 4; v++)
                for (int l = 0; l < 8; l++) memcpy(want + (l*4+v)*2, input + v*16 + l*2, 2);
            memset(out, 0xAA, sizeof(out));
            check("ARM64 ST4 halfword interleave and register writeback",
                afw_arm64_exec((uint64_t)(uintptr_t)st4,args,NULL,NULL,NULL,&r,NULL) == 0 &&
                r == (uint64_t)(uintptr_t)(out+1)+71 && memcmp(out+1,want,64)==0 &&
                out[0]==0xAA && out[65]==0xAA);
            memset(want,0,sizeof(want));
            for (int v = 0; v < 4; v++) memcpy(want + v*16,input + v*8,8);
            memset(out,0xAA,sizeof(out));
            check("ARM64 LD1 four doublewords clears upper lanes",
                afw_arm64_exec((uint64_t)(uintptr_t)ld1,args,NULL,NULL,NULL,&r,NULL) == 0 &&
                memcmp(out+1,want,64)==0 && out[0]==0xAA && out[65]==0xAA);
            memset(out,0xAA,sizeof(out));
            check("ARM64 ST1 four doublewords writes exactly 32 bytes",
                afw_arm64_exec((uint64_t)(uintptr_t)st1,args,NULL,NULL,NULL,&r,NULL) == 0 &&
                r == (uint64_t)(uintptr_t)(out+33) && memcmp(out+1,input,32)==0 &&
                out[0]==0xAA && out[33]==0xAA);
        }
    }

    /* Interpreter must reject low-address scalar memory accesses before
     * touching host memory, including pre/post-index and SIMD forms. */
    {
        static const uint32_t code[][2] = {
            {0xF9400400u, 0xD65F03C0u}, /* ldr x0, [x0,#8] */
            {0xF9000401u, 0xD65F03C0u}, /* str x1, [x0,#8] */
            {0x3DC00000u, 0xD65F03C0u}, /* ldr q0, [x0] */
            {0xF8408401u, 0xD65F03C0u}, /* ldr x1, [x0],#8 */
        };
        uint64_t args[8] = {0}, r = 0;
        afw_arm64_set_jit(0);
        for (size_t i = 0; i < sizeof(code)/sizeof(code[0]); i++)
            check("ARM64 interpreter rejects low-address memory access",
                afw_arm64_exec((uint64_t)(uintptr_t)code[i], args, NULL, NULL, NULL, &r, NULL) == -12);
        afw_arm64_set_jit(1);
    }

    /* Pixel codec for the future AndroidBitmap JNI bridge.
     * Exact opaque colors; premultiplied RGBA with bounded rounding. */
    {
        static const uint32_t argb[] = {0xff123456u, 0x80ff8040u, 0x00123456u};
        static const uint8_t want[] = {0x12,0x34,0x56,0xff,0x80,0x40,0x20,0x80,0,0,0,0};
        uint8_t rgba[14];
        uint32_t roundtrip[3];
        size_t pixels = 0, bytes = 0;
        memset(rgba, 0xaa, sizeof(rgba));
        afw_bitmap_argb_to_rgba(argb, rgba+1, 3, 1);
        check("AndroidBitmap RGBA premultiplication and byte order",
              memcmp(rgba+1,want,sizeof(want))==0 && rgba[0]==0xaa && rgba[13]==0xaa);
        afw_bitmap_rgba_to_argb(rgba+1, roundtrip, 3, 1);
        check("AndroidBitmap RGBA to Java ARGB with transparent pixel normalization",
              roundtrip[0]==0xff123456u && roundtrip[1]==0x80ff8040u && roundtrip[2]==0);
        afw_bitmap_argb_to_rgba(argb, rgba+1, 3, 0);
        afw_bitmap_rgba_to_argb(rgba+1, roundtrip, 3, 0);
        check("AndroidBitmap opaque RGB channels unchanged",
              roundtrip[0]==0xff123456u && roundtrip[1]==0xffff8040u && roundtrip[2]==0xff123456u);
        static const uint8_t malformed[] = {255, 128, 0, 1};
        afw_bitmap_rgba_to_argb(malformed, roundtrip, 1, 1);
        check("AndroidBitmap unpremultiplication clamps invalid components", roundtrip[0]==0x01ffff00u);
        check("AndroidBitmap RGBA size accepts ordinary bitmap",
              afw_bitmap_rgba_size(640,480,&pixels,&bytes)==0 && pixels==307200 && bytes==1228800);
        const size_t limit = 64u * 1024u * 1024u;
        check("AndroidBitmap lease counts both buffers at exact limit",
              afw_bitmap_lease_fits(limit / 2, 0, limit) &&
              !afw_bitmap_lease_fits(limit / 2 + 1, 0, limit));
        check("AndroidBitmap lease respects remaining aggregate budget",
              afw_bitmap_lease_fits(4, limit - 8, limit) &&
              !afw_bitmap_lease_fits(4, limit - 7, limit));
        check("AndroidBitmap lease rejects overflow and exhausted budgets",
              !afw_bitmap_lease_fits(SIZE_MAX, 0, limit) &&
              !afw_bitmap_lease_fits(1, limit, limit) &&
              !afw_bitmap_lease_fits(1, limit + 1, limit));
        check("AndroidBitmap RGBA size rejects zero dimensions and overflowing stride",
              afw_bitmap_rgba_size(0,480,&pixels,&bytes)==-1 &&
              afw_bitmap_rgba_size(UINT32_MAX,1,&pixels,&bytes)==-1);
    }

    /* Optional BoringSSL allocator hooks: a missing weak definition must
     * not be turned into a callable synthetic host sentinel. */
    {
        static const char *const hooks[] = {"OPENSSL_memory_alloc", "OPENSSL_memory_free",
                                           "OPENSSL_memory_get_size"};
        for (size_t i = 0; i < sizeof(hooks)/sizeof(hooks[0]); ++i) {
            uint8_t b[512];
            size_t len = strlen(hooks[i]);
            for (int weak = 0; weak <= 1; ++weak) {
                elf_dependency_fixture(b, 0);
                /* Keep dynstr and hash disjoint from program headers and RELA. */
                elf_put(b + 0xc8, 0x1d0, 8);
                elf_put(b + 0xd8, len + 7, 8);
                /* Move the SysV hash into 0x168..0x17f (six words). */
                memmove(b + 0x168, b + 0x1e0, 24);
                elf_put(b + 0xf8, 0x168, 8);
                memset(b + 0x1d0, 0, 48);
                memcpy(b + 0x1d1, hooks[i], len);
                memcpy(b + 0x1d2 + len, "fake", 5);
                elf_put(b + 0x1b0, len + 2, 4);
                b[0x19c] = weak ? 0x22 : 0x12;
                int h = load_dependency_fixture(b);
                uint64_t value = 0, slot = h > 0 ? afw_arm64_sym(h, "fake") : 0;
                if (slot) memcpy(&value, (const void *)(uintptr_t)slot, 8);
                check(weak ? "absent weak BoringSSL override resolves to null" :
                             "strong BoringSSL import does not silently resolve to null",
                      slot && (weak ? value == 0 : value != 0));
                if (h > 0) check("allocator fixture unload", afw_arm64_unload(h) == 0);
            }
        }
    }

    test_bitmap_import_routes();

    /* Test 14: ARMv8.3 LDAPR (read-only) + ARMv8.1 LDSMAX (signed) */
    {
        static const uint64_t ro_val = 100ULL;
        static const uint32_t code[] = {
            0xF8BFC001u, /* ldapr x1, [x0] (must not write to ro_val!) */
            0xF8234044u, /* ldsmax x3, x4, [x2] (signed max(-5, 2) -> cell=2, x4=-5) */
            0x8B040020u, /* add x0, x1, x4 -> 100 + (-5) = 95 */
            0xD65F03C0u, /* ret */
        };
        int64_t cell = -5;
        uint64_t args[8] = { (uint64_t)(uintptr_t)&ro_val, 0, (uint64_t)(uintptr_t)&cell, 2ULL, 0, 0, 0, 0 };
        uint64_t r = 0;
        afw_arm64_set_jit(1);
        check("ARM64 LDAPR + LDSMAX executes cleanly",
              afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) == 0);
        check("ARM64 LDAPR + LDSMAX result == 95 and cell == 2", r == 95ULL && cell == 2);
    }

    /* Test 15: Variable shifts LSRV / ASRV / RORV via JIT == Interpreter */
    {
        static const uint32_t code[] = {
            0x9AC12402u, /* lsrv x2, x0, x1 */
            0x9AC12803u, /* asrv x3, x0, x1 */
            0x9AC12C04u, /* rorv x4, x0, x1 */
            0xCA030040u, /* eor  x0, x2, x3 */
            0xCA040000u, /* eor  x0, x0, x4 */
            0xD65F03C0u, /* ret */
        };
        uint64_t args[8] = { 0x8000000000000010ULL, 4ULL, 0, 0, 0, 0, 0, 0 };
        run_both_modes("ARM64 LSRV+ASRV+RORV == 0xF800000000000001 (JIT == Interp)",
                       code, args, NULL, 0xF800000000000001ULL, 0, 0.0);
    }

    /* Test 16: Saturating FCVTZS on NaN, +overflow, -overflow (UBSan-clean) */
    {
        static const uint32_t code[] = {
            0x9E780000u, /* fcvtzs x0, d0 */
            0xD65F03C0u, /* ret */
        };
        double d_nan[8]  = { NAN, 0, 0, 0, 0, 0, 0, 0 };
        double d_pos[8]  = { 1e30, 0, 0, 0, 0, 0, 0, 0 };
        double d_neg[8]  = { -1e30, 0, 0, 0, 0, 0, 0, 0 };
        run_both_modes("ARM64 FCVTZS(NaN) == 0", code, NULL, d_nan, 0ULL, 0, 0.0);
        run_both_modes("ARM64 FCVTZS(+1e30) == INT64_MAX", code, NULL, d_pos, (uint64_t)INT64_MAX, 0, 0.0);
        run_both_modes("ARM64 FCVTZS(-1e30) == INT64_MIN", code, NULL, d_neg, (uint64_t)INT64_MIN, 0, 0.0);
    }

    /* Test 17: Scalar FP upper-64-bit zeroing (JIT == Interpreter) */
    {
        static const uint32_t code[] = {
            0x3DC00000u, /* ldr q0, [x0] (upper 64 bits = 0xDEADBEEFCAFEBABE) */
            0x1E612800u, /* fadd d0, d0, d1 (must zero upper 64 bits of v0) */
            0x3D800020u, /* str q0, [x1] */
            0xF9400420u, /* ldr x0, [x1, #8] */
            0xD65F03C0u, /* ret */
        };
        uint64_t in_q[2]  = { 0x4000000000000000ULL /* 2.0 */, 0xDEADBEEFCAFEBABEULL };
        uint64_t out_q[2] = { 0, 0x1111111111111111ULL };
        uint64_t args[8]  = { (uint64_t)(uintptr_t)in_q, (uint64_t)(uintptr_t)out_q, 0, 0, 0, 0, 0, 0 };
        double dargs[8]   = { 0.0, 3.0, 0, 0, 0, 0, 0, 0 };
        run_both_modes("ARM64 scalar FADD zeroes upper 64 bits of Vd (JIT == Interp)",
                       code, args, dargs, 0ULL, 0, 0.0);
    }

    /* Test 18: Negative test — unimplemented LDXP (o1=1) must return -10, never silent NOP */
    {
        static const uint32_t code[] = { 0xC87F0801u, 0xD65F03C0u };
        uint64_t pair[2] = { 1, 2 };
        uint64_t args[8] = { (uint64_t)(uintptr_t)pair, 0, 0, 0, 0, 0, 0, 0 };
        uint64_t r = 0;
        check("ARM64 unimplemented LDXP fails cleanly with -10",
              afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) == -10);
    }

    /* Test 20: TBZ / TBNZ (bit < 32 and bit >= 32, JIT == Interpreter) */
    {
        static const uint32_t code[] = {
            0x36000040u, /* tbz  x0, #0, +8 (if bit 0 == 0, skip add) */
            0x91002800u, /* add  x0, x0, #10 */
            0xB7F80040u, /* tbnz x0, #63, +8 (if bit 63 == 1, skip add) */
            0x91005000u, /* add  x0, x0, #20 */
            0xD65F03C0u, /* ret */
        };
        uint64_t a1[8] = { 0x8000000000000001ULL, 0, 0, 0, 0, 0, 0, 0 }; /* bit0=1, bit63=1 -> +10 */
        uint64_t a2[8] = { 0x0000000000000002ULL, 0, 0, 0, 0, 0, 0, 0 }; /* bit0=0, bit63=0 -> +20 */
        run_both_modes("ARM64 TBZ/TBNZ (bit0=1, bit63=1) -> +10", code, a1, NULL, 0x800000000000000BULL, 0, 0.0);
        run_both_modes("ARM64 TBZ/TBNZ (bit0=0, bit63=0) -> +20", code, a2, NULL, 22ULL, 0, 0.0);
    }

    /* Test 21: UBFM / SBFM (LSL #4, LSR #2, ASR #2, UXTB, SXTW, JIT == Interpreter) */
    {
        static const uint32_t code[] = {
            0xD37CE801u, /* lsl  x1, x0, #4  (UBFM x1, x0, #60, #59) -> 0xFFFFFFFF0 */
            0xD342FC22u, /* lsr  x2, x1, #2  (UBFM x2, x1, #2, #63)  -> 0x3FFFFFFFC */
            0x9342FC23u, /* asr  x3, x1, #2  (SBFM x3, x1, #2, #63)  -> 0x3FFFFFFFC (pos 64b) */
            0x53001C04u, /* uxtb w4, w0      (UBFM w4, w0, #0, #7)   -> 0xFF */
            0x93407C05u, /* sxtw x5, w0      (SBFM x5, x0, #0, #31)  -> -1 */
            0x8B020060u, /* add  x0, x3, x2 */
            0x8B040000u, /* add  x0, x0, x4 */
            0x8B050000u, /* add  x0, x0, x5 */
            0xD65F03C0u, /* ret */
        };
        uint64_t args[8] = { 0xFFFFFFFFULL, 0, 0, 0, 0, 0, 0, 0 };
        uint64_t expected = 0x3FFFFFFFCULL + 0x3FFFFFFFCULL + 0xFFULL + (uint64_t)-1LL;
        run_both_modes("ARM64 UBFM/SBFM (LSL/LSR/ASR/UXTB/SXTW) JIT == Interp", code, args, NULL, expected, 0, 0.0);
    }

    /* Test 22: UDIV / SDIV (including div-by-zero -> 0 and INT64_MIN/-1 -> INT64_MIN) */
    {
        static const uint32_t code[] = {
            0x9AC10C02u, /* sdiv x2, x0, x1 */
            0x9AC10803u, /* udiv x3, x0, x1 */
            0x8B030040u, /* add  x0, x2, x3 */
            0xD65F03C0u, /* ret */
        };
        uint64_t a_norm[8] = { 100ULL, 7ULL, 0, 0, 0, 0, 0, 0 };
        uint64_t a_zero[8] = { 100ULL, 0ULL, 0, 0, 0, 0, 0, 0 };
        uint64_t a_ovf[8]  = { 0x8000000000000000ULL, (uint64_t)-1LL, 0, 0, 0, 0, 0, 0 };
        run_both_modes("ARM64 SDIV+UDIV (100/7 == 28)", code, a_norm, NULL, 28ULL, 0, 0.0);
        run_both_modes("ARM64 SDIV+UDIV (100/0 == 0)", code, a_zero, NULL, 0ULL, 0, 0.0);
        run_both_modes("ARM64 SDIV+UDIV (INT64_MIN/-1 == INT64_MIN)", code, a_ovf, NULL, 0x8000000000000000ULL, 0, 0.0);
        {
            uint64_t b0 = 0, j0 = 0, i0 = 0, b1 = 0, j1 = 0, i1 = 0, r = 0;
            uint32_t u = 0, cap = 0;
            afw_arm64_set_jit(1);
            afw_arm64_get_stats(&b0, &j0, &i0, &u, &cap);
            afw_arm64_exec((uint64_t)(uintptr_t)code, a_ovf, NULL, NULL, NULL, &r, NULL);
            afw_arm64_get_stats(&b1, &j1, &i1, &u, &cap);
            check("ARM64 SDIV+UDIV executed 100% natively in JIT (0 interp fallbacks)", i1 == i0 && r == 0x8000000000000000ULL);
        }
    }

    /* Test 23: Register-offset LDR/STR array sum loop [x0, x1, LSL #2] */
    {
        static const uint32_t code[] = {
            0xD2800002u, /* mov  x2, #0 (sum) */
            0xD2800003u, /* mov  x3, #0 (i) */
            /* loop: */
            0xB8637804u, /* ldr  w4, [x0, x3, lsl #2] */
            0x8B040042u, /* add  x2, x2, x4 */
            0x91000463u, /* add  x3, x3, #1 */
            0xEB01007Fu, /* cmp  x3, x1 */
            0x54FFFF8Bu, /* b.lt loop (-16) */
            0xAA0203E0u, /* mov  x0, x2 */
            0xD65F03C0u, /* ret */
        };
        uint32_t arr[8] = { 10, 20, 30, 40, 50, 60, 70, 80 };
        uint64_t args[8] = { (uint64_t)(uintptr_t)arr, 8ULL, 0, 0, 0, 0, 0, 0 };
        run_both_modes("ARM64 register-offset LDR [x0, x3, lsl #2] sum == 360", code, args, NULL, 360ULL, 0, 0.0);
    }

    /* Test 24: 128-bit NEON SIMD hot loop translated natively to SSE2 (10,000 iters, 0 interp fallbacks!) */
    {
        static const uint32_t code[] = {
            0x3DC00000u, /* ldr  q0, [x0] (acc = {1,2,3,4}) */
            0x3DC00021u, /* ldr  q1, [x1] (step = {1,1,1,1}) */
            /* loop: */
            0x4E21D400u, /* fadd v0.4s, v0.4s, v1.4s */
            0xF1000442u, /* subs x2, x2, #1 */
            0x54FFFFC1u, /* b.ne loop (-8) */
            0x3D800060u, /* str  q0, [x3] */
            0xD2800000u, /* mov  x0, #0 */
            0xD65F03C0u, /* ret */
        };
        float init_v[4] = { 1.0f, 2.0f, 3.0f, 4.0f };
        float step_v[4] = { 1.0f, 1.0f, 1.0f, 1.0f };
        float out_v[4]  = { 0, 0, 0, 0 };
        uint64_t args[8] = { (uint64_t)(uintptr_t)init_v, (uint64_t)(uintptr_t)step_v, 10000ULL, (uint64_t)(uintptr_t)out_v, 0, 0, 0, 0 };
        uint64_t r = 1;
        uint64_t b0 = 0, j0 = 0, i0 = 0, b1 = 0, j1 = 0, i1 = 0;
        uint32_t u = 0, cap = 0;
        afw_arm64_set_jit(1);
        afw_arm64_get_stats(&b0, &j0, &i0, &u, &cap);
        check("ARM64 128-bit NEON SSE2 hot loop executes cleanly",
              afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) == 0);
        afw_arm64_get_stats(&b1, &j1, &i1, &u, &cap);
        check("ARM64 128-bit NEON SSE2 hot loop result == {10001,10002,10003,10004} with 0 interp fallbacks",
              fabsf(out_v[0] - 10001.0f) < 1e-3f && fabsf(out_v[1] - 10002.0f) < 1e-3f &&
              fabsf(out_v[2] - 10003.0f) < 1e-3f && fabsf(out_v[3] - 10004.0f) < 1e-3f &&
              (i1 == i0) && (j1 - j0 >= 30000ULL));
    }

    /* Test 25: Logical Immediate (AND/ORR/EOR #imm) + Extended-Reg ADD (SXTW #2) — 0 interp fallbacks */
    {
        static const uint32_t code[] = {
            0x92401C00u, /* and  x0, x0, #0xFF */
            0xB2780C00u, /* orr  x0, x0, #0xF00 */
            0xD2400000u, /* eor  x0, x0, #1 */
            0x8B21C800u, /* add  x0, x0, w1, sxtw #2  (x0 + (-5)*4) */
            0xD65F03C0u, /* ret */
        };
        uint64_t args[8] = { 0x123456ABULL, (uint64_t)(uint32_t)-5, 0, 0, 0, 0, 0, 0 };
        uint64_t expected = (uint64_t)(((0xABu | 0xF00u) ^ 1u) - 20u);
        uint64_t b0 = 0, j0 = 0, i0 = 0, b1 = 0, j1 = 0, i1 = 0, r = 0;
        uint32_t u = 0, cap = 0;
        run_both_modes("ARM64 Logical Imm + Extended ADD (SXTW #2) JIT == Interp", code, args, NULL, expected, 0, 0.0);
        afw_arm64_set_jit(1);
        afw_arm64_get_stats(&b0, &j0, &i0, &u, &cap);
        afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL);
        afw_arm64_get_stats(&b1, &j1, &i1, &u, &cap);
        check("ARM64 Logical Imm + Extended ADD ran 100% natively in JIT (0 interp fallbacks)", i1 == i0 && r == expected);
    }

    /* Test 26: 128-bit NEON FMLA.4S via native fused helper with 0 interp fallbacks */
    {
        static const uint32_t code[] = {
            0x3DC00000u, /* ldr  q0, [x0] (acc) */
            0x3DC00021u, /* ldr  q1, [x1] (a) */
            0x3DC00042u, /* ldr  q2, [x2] (b) */
            0x4E22CC20u, /* fmla v0.4s, v1.4s, v2.4s (Q=1,U=0,sz=0,rm=2,opc=25,rn=1,rd=0) */
            0x3D800060u, /* str  q0, [x3] */
            0xD2800000u, /* mov  x0, #0 */
            0xD65F03C0u, /* ret */
        };
        float acc[4] = { 10.0f, 20.0f, 30.0f, 40.0f };
        float a[4]   = { 2.0f, 3.0f, 4.0f, 5.0f };
        float b[4]   = { 5.0f, 6.0f, 7.0f, 8.0f };
        float out[4] = { 0, 0, 0, 0 };
        uint64_t args[8] = { (uint64_t)(uintptr_t)acc, (uint64_t)(uintptr_t)a, (uint64_t)(uintptr_t)b, (uint64_t)(uintptr_t)out, 0,0,0,0 };
        uint64_t b0 = 0, j0 = 0, i0 = 0, b1 = 0, j1 = 0, i1 = 0, r = 1;
        uint32_t u = 0, cap = 0;
        afw_arm64_set_jit(1);
        afw_arm64_get_stats(&b0, &j0, &i0, &u, &cap);
        check("ARM64 NEON FMLA.4S executes cleanly",
              afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) == 0);
        afw_arm64_get_stats(&b1, &j1, &i1, &u, &cap);
        check("ARM64 NEON FMLA.4S == {20,38,58,80} with 0 interp fallbacks",
              fabsf(out[0] - 20.0f) < 1e-4f && fabsf(out[1] - 38.0f) < 1e-4f &&
              fabsf(out[2] - 58.0f) < 1e-4f && fabsf(out[3] - 80.0f) < 1e-4f && (i1 == i0));
    }

    /* Test 19: Verify JIT telemetry and low-RAM footprint (< 2 MB fixed cache) */
    {
        uint64_t blocks = 0, jit_insns = 0, interp_insns = 0;
        uint32_t used = 0, cap = 0;
        afw_arm64_get_stats(&blocks, &jit_insns, &interp_insns, &used, &cap);
        printf("arm64_jit_stats: blocks=%llu jit_insns=%llu interp_insns=%llu cache=%u/%u bytes\n",
               (unsigned long long)blocks, (unsigned long long)jit_insns,
               (unsigned long long)interp_insns, used, cap);
        check("JIT compiled native x86_64 blocks", blocks >= 5);
        check("JIT executed > 400,000 guest ARM64 instructions natively", jit_insns >= 400000ULL);
        check("JIT cache stays strictly bounded to 2 MB low-RAM cap", cap == 2u * 1024u * 1024u && used > 0 && used < cap);
    }

    printf("arm64_emu_test: %d passed, %d failed\n", g_pass, g_fail);
    return g_fail ? 1 : 0;
}
