/*
 * arm64_emu_test.c - Host unit tests for src/arm64_emu.c (AArch64 machine code
 * execution: loops, arithmetic, bitfields, memory load/store, floating-point,
 * and JNIEnv vtable callback interception).
 */
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "../src/arm64_emu.h"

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

int main(void) {
    /* Test 1: ARM64 loop computing sum(1..n) = n*(n+1)/2 for n=10 -> 55
     *   mov x1, #0          ; 0xD2800001
     * loop:
     *   cbz x0, done        ; 0xB4000080 (off=+4 insns -> +16B)
     *   add x1, x1, x0      ; 0x8B000021
     *   sub x0, x0, #1      ; 0xD1000400
     *   b loop              ; 0x17FFFFFD (off=-3 insns)
     * done:
     *   mov x0, x1          ; 0xAA0103E0 (ORR x0, xzr, x1)
     *   ret                 ; 0xD65F03C0
     */
    {
        static const uint32_t code[] = {
            0xD2800001u,
            0xB4000080u,
            0x8B000021u,
            0xD1000400u,
            0x17FFFFFDu,
            0xAA0103E0u,
            0xD65F03C0u,
        };
        uint64_t args[8] = { 10, 0, 0, 0, 0, 0, 0, 0 };
        uint64_t r = 0;
        check("ARM64 loop sum(1..10) executes cleanly",
              afw_arm64_exec((uint64_t)(uintptr_t)code, args, NULL, NULL, NULL, &r, NULL) == 0);
        check("ARM64 loop sum(1..10) == 55", r == 55ULL);
    }

    /* Test 2: ARM64 floating-point d0 = d0 * d1 + d2 (3.5 * 2.0 + 1.25 = 8.25)
     *   fmadd d0, d0, d1, d2 ; 0x1F410800
     *   ret                  ; 0xD65F03C0
     */
    {
        static const uint32_t code[] = {
            0x1F410800u,
            0xD65F03C0u,
        };
        double dargs[8] = { 3.5, 2.0, 1.25, 0, 0, 0, 0, 0 };
        double d0 = 0.0;
        check("ARM64 FP fmadd executes cleanly",
              afw_arm64_exec((uint64_t)(uintptr_t)code, NULL, dargs, NULL, NULL, NULL, &d0) == 0);
        check("ARM64 FP fmadd == 8.25", fabs(d0 - 8.25) < 1e-9);
    }

    /* Test 3: ARM64 JNIEnv vtable call (env->NewStringUTF at slot 167 = offset 167*8 = 0x538)
     *   stp x29, x30, [sp, #-16]! ; 0xA9BF7BFDu
     *   ldr x8, [x0]              ; 0xF9400008u
     *   ldr x8, [x8, #0x538]      ; 0xF9429D08u (0x538/8 = 167 -> imm12=167)
     *   movz x1, #0x1234          ; 0xD2824681u
     *   blr x8                    ; 0xD63F0100u
     *   ldp x29, x30, [sp], #16   ; 0xA8C17BFDu
     *   ret                       ; 0xD65F03C0u
     */
    {
        static const uint32_t code[] = {
            0xA9BF7BFDu,
            0xF9400008u,
            0xF9429D08u,
            0xD2824681u,
            0xD63F0100u,
            0xA8C17BFDu,
            0xD65F03C0u,
        };
        int called_slot = -1;
        uint64_t r = 0;
        check("ARM64 JNIEnv vtable call executes cleanly",
              afw_arm64_exec((uint64_t)(uintptr_t)code, NULL, NULL, mock_jni_cb, &called_slot, &r, NULL) == 0);
        check("JNI callback received exact slot 167 (NewStringUTF)", called_slot == 167);
        check("JNI return value propagated in x0", r == 0x77771234ULL);
    }

    printf("arm64_emu_test: %d passed, %d failed\n", g_pass, g_fail);
    return g_fail ? 1 : 0;
}
