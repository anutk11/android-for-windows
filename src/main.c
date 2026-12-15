/*
 * main.c - afw-loader: Milestone M0 of Android-for-Windows.
 *
 *   afw-loader <library.so>          load a library and show what is inside
 *   afw-loader <library.so> -v       also list every linked import
 *
 * If the library is test/hello.c (libhello.so), the M0 tests run as well.
 */
#if !defined(_WIN32) && !defined(_GNU_SOURCE)
#define _GNU_SOURCE   /* pthread_timedjoin_np: a bounded join in the futex test */
#endif
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "bionic_shim.h"
#include "elf_loader.h"
#include "exec.h"
#include "platform.h"
#include "tls_patch.h"
#include "crash.h"
#include "syscall.h"
#include "attest.h"
#include "tls_static.h"
#include "vma.h"
#include "win_host.h"
#include "net.h"
#include "gfx_backend.h"
#include "startup_prof.h"
#include "module_lifecycle.h"

#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#else
#include <pthread.h>
#include <time.h>
#include <unistd.h>
#endif

#define AFW_VERSION "0.5.0-ART"

static int lazy_net_init_cb(void *ud) {
    (void)ud;
    return afw_net_init();
}

static int lazy_net_syscall(int64_t nr, const int64_t *args, int64_t *ret_out) {
    if (afw_module_acquire(AFW_MOD_NETWORK) != 0) return 0;
    return afw_net_syscall(nr, args, ret_out);
}

static void apk_exit_telemetry(void) {
    afw_prof_print_summary();
    afw_vma_print_mem_profile();
    afw_module_print_report();
    afw_module_shutdown_all();
}

/* Signatures of the test library's functions (Android = System V ABI). */
typedef const char *(SYSV *greeting_fn)(void);
typedef int (SYSV *add_fn)(int, int);
typedef int (SYSV *init_value_fn)(void);
typedef void (SYSV *say_fn)(const char *);
typedef int (SYSV *callback_fn)(int);
typedef int (SYSV *apply_fn)(callback_fn, int);
typedef int (SYSV *stack_test_fn)(int);

/* A Windows function that Android code will call back into. */
static SYSV int times_ten(int x) { return x * 10; }

static int g_failed;
static void check(const char *what, int ok) {
    printf("  [%s] %s\n", ok ? " OK " : "FAIL", what);
    if (!ok) g_failed++;
}

static int run_m0_tests(const afw_lib *lib) {
    greeting_fn greeting = (greeting_fn)afw_sym(lib, "afw_greeting");
    add_fn add = (add_fn)afw_sym(lib, "afw_add");
    init_value_fn init_value = (init_value_fn)afw_sym(lib, "afw_init_value");
    say_fn say = (say_fn)afw_sym(lib, "afw_say");
    apply_fn apply = (apply_fn)afw_sym(lib, "afw_apply");
    stack_test_fn stack_test = (stack_test_fn)afw_sym(lib, "afw_stack_test");

    printf("\n=== M0 tests: calling Android code from Windows ===\n");
    check("exported functions found", greeting && add && init_value && say && apply);
    if (g_failed) return 1;

    {
        const char *g = greeting();
        printf("  afw_greeting()   -> \"%s\"\n", g);
        check("string returned from Android code", strcmp(g, "Hello from Android code!") == 0);
    }
    {
        int r = add(2, 3);
        printf("  afw_add(2, 3)    -> %d\n", r);
        check("arguments passed across ABIs", r == 5);
    }
    {
        int r = init_value();
        printf("  afw_init_value() -> %d\n", r);
        check("library constructor ran (init_array)", r == 42);
    }
    {
        int r = apply(times_ten, 7);
        printf("  afw_apply(times_ten, 7) -> %d\n", r);
        check("Android code called back into Windows code", r == 70);
    }
    if (stack_test) {
        int r = stack_test(4);
        printf("  afw_stack_test(4) -> %d  (fs: instructions rewritten: %ld)\n",
               r, afw_tls_patch_count());
        check("stack protector works (fs:[0x28] TLS emulation)", r == 96);
    }
    printf("  afw_say(\"Windows\") prints:\n");
    say("Windows");
    check("Android code used malloc/strcpy/puts/logcat via bionic-win", 1);

    printf("\n%s\n", g_failed ? "M0 FAILED" : "M0 PASSED - Android code runs natively on this machine!");
    return g_failed ? 1 : 0;
}

/* ---- G1: load-time syscall patching ---- */
typedef long (SYSV *getpid_fn)(void);
typedef long (SYSV *write_fn)(int, const void *, size_t);
typedef double (SYSV *xmm_fn)(double);

#if defined(_WIN32)
#include <process.h>
#define host_pid() ((long)_getpid())
#else
#include <unistd.h>
#define host_pid() ((long)getpid())
#endif

/* A second thread waits on *w (futex WAIT, no timeout) until it is 1; this
 * thread sets it and wakes. The join is bounded: a lost wake fails, never hangs. */
static volatile int32_t *g_fw;
static volatile int g_fw_done;
static void futex_waiter(void) {
    int64_t g[6];
    while (*g_fw == 0) {
        g[0] = (int64_t)(uintptr_t)g_fw; g[1] = 128; g[2] = 0; g[3] = 0; g[4] = 0; g[5] = 0;
        afw_syscall_dispatch(202, g);
    }
    g_fw_done = 1;
}
#if defined(_WIN32)
static DWORD WINAPI futex_waiter_w(LPVOID p) { (void)p; futex_waiter(); return 0; }
#else
static void *futex_waiter_p(void *p) { (void)p; futex_waiter(); return NULL; }
#endif
static int run_futex_threads(volatile int32_t *w) {
    int64_t g[6] = {0};
    int ok;
    *w = 0; g_fw = w; g_fw_done = 0;
#if defined(_WIN32)
    {
        HANDLE h = CreateThread(NULL, 0, futex_waiter_w, NULL, 0, NULL);
        if (!h) return 0;
        Sleep(50);                                   /* let it block */
        *w = 1;
        g[0] = (int64_t)(uintptr_t)w; g[1] = 128 | 1; g[2] = 1;
        afw_syscall_dispatch(202, g);
        ok = WaitForSingleObject(h, 5000) == WAIT_OBJECT_0 && g_fw_done;
        if (!ok) TerminateThread(h, 1);
        CloseHandle(h);
    }
#else
    {
        pthread_t t;
        struct timespec dl;
        if (pthread_create(&t, NULL, futex_waiter_p, NULL) != 0) return 0;
        usleep(50000);
        *w = 1;
        g[0] = (int64_t)(uintptr_t)w; g[1] = 128 | 1; g[2] = 1;
        afw_syscall_dispatch(202, g);
        clock_gettime(CLOCK_REALTIME, &dl); dl.tv_sec += 5;
        ok = pthread_timedjoin_np(t, NULL, &dl) == 0 && g_fw_done;
        if (!ok) pthread_cancel(t);
    }
#endif
    return ok;
}

/* The linker API libdl.so forwards to (loader_api.c), called the way libdl
 * calls it: through the shims, System V ABI. */
static int g_phdr_libs, g_phdr_ok, g_phdr_tls_ok;
static SYSV int phdr_cb(void *vi, size_t size, void *data) {
    struct { uint64_t addr; const char *name; const Elf64_Phdr *phdr; uint16_t phnum;
             unsigned long long adds, subs; size_t tls_modid; void *tls_data; } *i = vi;
    int k, has_load = 0;
    const afw_lib *user = (const afw_lib *)data;
    if (size < sizeof *i) return 1;
    g_phdr_libs++;
    for (k = 0; k < i->phnum; k++) if (i->phdr[k].p_type == PT_LOAD) has_load = 1;
    if (has_load && i->name) g_phdr_ok++;
    if (i->addr == (uint64_t)user->bias)
        g_phdr_tls_ok = i->tls_modid == (size_t)user->tls_module && i->tls_data != NULL;
    return 0;
}
typedef struct {
    SYSV int (*it)(SYSV int (*)(void *, size_t, void *), void *);
    SYSV void *(*dlo)(const char *, int, const void *);
    int depth;
    int inner_seen;
    int dlo_ok;
} reent_ctx;
static SYSV int phdr_reent_cb(void *vp, size_t sz, void *ud) {
    reent_ctx *rc = (reent_ctx *)ud;
    (void)vp; (void)sz;
    if (rc->depth == 0) {
        rc->depth = 1;
        if (rc->dlo("libdeps_base.so", 2, NULL) != NULL) rc->dlo_ok++;
        (void)rc->it(phdr_reent_cb, rc);
        rc->depth = 0;
    } else {
        rc->inner_seen++;
    }
    return 0;
}
static void run_loader_api_tests(const afw_lib *user) {
    typedef SYSV void *(*dlopen_fn)(const char *, int, const void *);
    typedef SYSV void *(*dlsym_fn)(void *, const char *, const void *);
    typedef SYSV char *(*dlerror_fn)(void);
    typedef SYSV int (*iter_fn)(SYSV int (*)(void *, size_t, void *), void *);
    typedef SYSV int (*dladdr_fn)(const void *, void *);
    typedef SYSV int (*ifn)(void);
    dlopen_fn dlo = (dlopen_fn)afw_shim_lookup("__loader_dlopen");
    dlsym_fn dls = (dlsym_fn)afw_shim_lookup("__loader_dlsym");
    dlerror_fn dle = (dlerror_fn)afw_shim_lookup("__loader_dlerror");
    iter_fn it = (iter_fn)afw_shim_lookup("__loader_dl_iterate_phdr");
    dladdr_fn dla = (dladdr_fn)afw_shim_lookup("__loader_dladdr");
    void *main_h, *base_h, *f;
    char *e;
    struct { const char *fname; void *fbase; const char *sname; void *saddr; } info;
    printf("  the linker API (__loader_*, what libdl.so forwards to):\n");
    check("every __loader_* function libdl.so imports is provided", dlo && dls && dle && it && dla);
    if (!(dlo && dls && dle && it && dla)) return;
    main_h = dlo(NULL, 2, NULL);
    f = main_h ? dls(main_h, "afw_deps_check", NULL) : NULL;
    check("dlopen(NULL) + dlsym finds a symbol in any loaded library", f && ((ifn)f)() == 42);
    base_h = dlo("libdeps_base.so", 2, NULL);
    check("dlopen of a loaded library returns it, no second copy", base_h && base_h == afw_find_loaded("libdeps_base.so"));
    f = base_h ? dls(base_h, "afw_base_value", NULL) : NULL;
    check("dlsym on that handle", f && ((ifn)f)() == 30);
    f = base_h ? dls(base_h, "afw_base_pick", NULL) : NULL;
    check("dlsym of an IFUNC returns the resolved function", f && ((ifn)f)() == 5);
    check("dlsym(RTLD_DEFAULT)", dls(NULL, "afw_base_value", NULL) != NULL);
    {   /* RTLD_NEXT: only libraries loaded after the caller's (base, then user) */
        const void *in_base = afw_sym(afw_find_loaded("libdeps_base.so"), "afw_base_value");
        const void *in_user = afw_sym(user, "afw_deps_check");
        void *nx = (void *)(intptr_t)-1;
        check("dlsym(RTLD_NEXT) from the dependency finds the library loaded after it",
              dls(nx, "afw_deps_check", in_base) == in_user);
        check("dlsym(RTLD_NEXT) never returns the caller's own library",
              dls(nx, "afw_base_value", in_base) == NULL);
        check("dlsym(RTLD_NEXT) from the last library -> NULL", dls(nx, "afw_base_value", in_user) == NULL);
        while (dle()) {}
    }
    while (dle()) {}
    check("dlopen of a missing library -> NULL", dlo("libdoes_not_exist.so", 2, NULL) == NULL);
    e = dle();
    check("... dlerror says which, as bionic does", e && strstr(e, "\"libdoes_not_exist.so\" not found"));
    check("... and only once", dle() == NULL);
    check("dlsym of a missing symbol -> NULL", base_h && dls(base_h, "no_such_symbol", NULL) == NULL);
    e = dle();
    check("... dlerror: undefined symbol", e && strstr(e, "undefined symbol: no_such_symbol"));
    check("dlsym on an invalid handle -> NULL, not a crash", dls((void *)(uintptr_t)0x1234, "x", NULL) == NULL);
    e = dle();
    check("... dlerror: invalid handle", e && strstr(e, "invalid handle"));
    g_phdr_libs = g_phdr_ok = g_phdr_tls_ok = 0;
    check("dl_iterate_phdr visits every library", it(phdr_cb, (void *)user) == 0 && g_phdr_libs == 2 && g_phdr_ok == 2);
    check("... with the TLS module and this thread's block", g_phdr_tls_ok);
    memset(&info, 0, sizeof info);
    check("dladdr names the library an address belongs to",
          dla((const void *)afw_sym(user, "afw_deps_check"), &info) == 1 && info.fbase == user->base &&
          info.fname && strstr(info.fname, "libdeps_user.so"));
    check("dladdr on a non-library address (stack) returns 0; NULL info returns 0",
          dla(&info, &info) == 0 && dla((const void *)afw_sym(user, "afw_deps_check"), NULL) == 0);
    {   /* G2-5a: __loader_add/remove_thread_local_dtor refcounting + reentrant dl_iterate_phdr */
        typedef SYSV void (*dtor_fn)(void *);
        dtor_fn add_dtor = (dtor_fn)afw_shim_lookup("__loader_add_thread_local_dtor");
        dtor_fn rem_dtor = (dtor_fn)afw_shim_lookup("__loader_remove_thread_local_dtor");
        void *in_user = afw_sym(user, "afw_deps_check");
        int stack_var = 0;
        check("__loader_add/remove_thread_local_dtor exported", add_dtor && rem_dtor);
        if (add_dtor && rem_dtor) {
            check("tls_dtor_refcount starts at 0", afw_lib_tls_dtor_count(user) == 0);
            add_dtor(in_user);
            add_dtor(in_user);
            check("add_thread_local_dtor increments refcount per DSO", afw_lib_tls_dtor_count(user) == 2);
            rem_dtor(in_user);
            check("remove_thread_local_dtor decrements refcount", afw_lib_tls_dtor_count(user) == 1);
            rem_dtor(in_user);
            rem_dtor(in_user); /* extra remove must clamp at 0, never underflow */
            check("remove_thread_local_dtor clamps at 0 without underflow", afw_lib_tls_dtor_count(user) == 0);
            add_dtor(NULL);
            add_dtor(&stack_var);
            rem_dtor(NULL);
            rem_dtor(&stack_var);
            check("unknown/NULL dso_handle is a safe no-op", afw_lib_tls_dtor_count(user) == 0);
        }
        {
            reent_ctx rctx = { it, dlo, 0, 0, 0 };
            char desc[256];
            check("reentrant dl_iterate_phdr + dlopen inside callback does not deadlock",
                  it(phdr_reent_cb, &rctx) == 0 && rctx.inner_seen == 4 && rctx.dlo_ok == 2);
            check("afw_describe_address finds finished library via atomic crash table",
                  afw_describe_address((uintptr_t)in_user, desc, sizeof desc) == 1 &&
                  strstr(desc, "afw_deps_check") != NULL);
            check("afw_describe_address returns 0 on non-library stack address",
                  afw_describe_address((uintptr_t)&stack_var, desc, sizeof desc) == 0);
        }
    }
}

static int run_syscall_tests(const afw_lib *lib) {
    getpid_fn gp = (getpid_fn)afw_sym(lib, "afw_sys_getpid");
    write_fn wr = (write_fn)afw_sym(lib, "afw_sys_write");
    getpid_fn unk = (getpid_fn)afw_sym(lib, "afw_sys_unknown");
    xmm_fn xmm = (xmm_fn)afw_sym(lib, "afw_sys_keeps_xmm");
    static const char msg[] = "  (this line was written by a Linux write() syscall)\n";
    long before, r;

    printf("\n=== G1 tests: Linux syscalls rewritten at load time ===\n");
    check("test functions found", gp && wr && unk && xmm);
    if (g_failed) return 1;
    check("every safe 'mov eax; syscall' site was patched (6, one behind a switch table)",
          lib->patch.sys_patched == 6);
    /* "jmp reg" without a switch table is usually a tail call through a
     * function pointer (afw_apply, crtbegin): undecided, but harmless as long
     * as no syscall/fs: look-alike sits in the bytes nothing reaches. */
    check("no unproven syscall/fs: look-alikes left", lib->patch.unproven == 0);
    {   /* the watchdog's record of the last syscall points back into the caller */
        uintptr_t gpa = (uintptr_t)gp;
        gp();
        check("last-syscall record: number 39, return address just after the site in afw_sys_getpid",
              afw_last_syscall_nr == 39 && afw_last_syscall_ret > gpa && afw_last_syscall_ret < gpa + 64);
    }
    check("both other sites patched by moving instructions (generic syscall, mov rax)",
          lib->patch.sys_patched_moved == 2);
    check("the site with a branch into its middle was REFUSED", lib->patch.sys_refused_branch == 1);
    {
        const unsigned char *f = (const unsigned char *)afw_sym(lib, "afw_sys_branch_into_site");
        int k, found = 0;
        for (k = 0; f && k < 32; k++)
            if (f[k] == 0x0F && f[k + 1] == 0x0B) found = 1;
        check("...and its syscall became ud2 (a loud trap, not a Windows kernel call)",
              lib->patch.sys_trapped == 1 && found);
    }

    before = afw_syscall_counts[39];
    r = gp();
    printf("  getpid() -> %ld (host pid %ld)\n", r, host_pid());
    check("getpid went through our dispatcher", afw_syscall_counts[39] == before + 1 && r == host_pid());

    r = wr(1, msg, sizeof msg - 1);
    check("write(1, ...) returned the byte count", r == (long)(sizeof msg - 1));

    r = unk();
    printf("  reboot() -> %ld\n", r);
    check("unimplemented syscall returns -ENOSYS", r == -38);

    check("xmm registers survive a syscall", xmm(3.25) == 3.25);
    {
        typedef int (SYSV *flags_fn)(void);
        flags_fn fl = (flags_fn)afw_sym(lib, "afw_sys_keeps_flags");
        if (fl) check("RFLAGS (CF, ZF) survive a syscall, as with sysret", fl() == 3);
    }

    {
        /* int64_t, not long: long is 32 bits on Windows and would cut pointers */
        typedef int64_t (SYSV *gen_fn)(int64_t, int64_t, int64_t, int64_t, int64_t, int64_t, int64_t);
        gen_fn gen = (gen_fn)afw_sym(lib, "afw_generic_syscall");
        getpid_fn rax = (getpid_fn)afw_sym(lib, "afw_sys_getpid_rax");
        check("form B functions found", gen && rax);
        if (gen && rax) {
            before = afw_syscall_counts[39];
            r = (long)gen(39, 0, 0, 0, 0, 0, 0);
            printf("  generic syscall(39) -> %ld\n", r);
            check("generic syscall(): number passed at run time reached the dispatcher",
                  r == host_pid() && afw_syscall_counts[39] == before + 1);
            r = (long)gen(1, 1, (int64_t)(uintptr_t)msg, (int64_t)(sizeof msg - 1), 0, 0, 0);
            check("generic syscall(): 3 arguments shifted correctly (write)", r == (long)(sizeof msg - 1));
            r = rax();
            check("'mov rax, 39; syscall' (the __restore_rt form) works", r == host_pid());
        }
        if (gen && afw_sym(lib, "afw_sys_bss_page")) {
            /* libc's WriteProtected<libc_globals> (issue #12): mprotect on the
             * library's own .bss, through a patched site, as libc does it */
            volatile char *pg = (volatile char *)afw_sym(lib, "afw_sys_bss_page");
            int64_t a = (int64_t)(uintptr_t)pg, mr;
            pg[0] = 5;
            mr = gen(10, a, 4096, 1, 0, 0, 0);
            printf("  mprotect(.bss page at image+0x%llx, PROT_READ) -> %lld\n",
                   (unsigned long long)((uintptr_t)pg - (uintptr_t)lib->base), (long long)mr);
            check("mprotect(PROT_READ) on the library's own .bss succeeds", mr == 0);
            check("... the contents are kept", pg[0] == 5);
            check("mprotect(PROT_READ|PROT_WRITE) back succeeds, and the page is writable",
                  gen(10, a, 4096, 3, 0, 0, 0) == 0 && (pg[0] = 6, pg[0] == 6));
            check("mprotect on the stub area after the image -> -ENOMEM (not Linux memory)",
                  gen(10, (int64_t)(uintptr_t)lib->stub_area, 4096, 7, 0, 0, 0) == -12);
        }
    }

    {
        static const unsigned char want[16] = {0xb8, 0x27, 0, 0, 0, 0x0f, 0x05,
                                               0x64, 0x48, 0x8b, 0x04, 0x25, 0x28, 0, 0, 0};
        const unsigned char *b = (const unsigned char *)afw_sym(lib, "afw_fake_site_bytes");
        getpid_fn fake = (getpid_fn)afw_sym(lib, "afw_fake_site");
        check("never-executed syscall/fs: look-alikes left byte for byte", b && memcmp(b, want, 16) == 0);
        check("...and counted by the audit as unreachable", lib->patch.unreachable_ignored >= 2);
        check("the function around them still works", fake && fake() == 7);
    }
    {
        typedef long (SYSV *sw_fn)(int);
        sw_fn sw = (sw_fn)afw_sym(lib, "afw_switch_syscall");
        long v;
        before = afw_syscall_counts[39];
        v = sw ? sw(4) : 0;
        check("syscall reached only through a switch table was patched and works",
              sw && v == host_pid() && afw_syscall_counts[39] == before + 1 && sw(6) == 16);
    }

    {   /* writev: libc's abort message goes through it (measured on Windows, PR #11) */
        static const char p1[] = "  writev: ", p2[] = "two parts\n";
        uint64_t iov[6] = {(uint64_t)(uintptr_t)p1, sizeof p1 - 1, 0, 0, (uint64_t)(uintptr_t)p2, sizeof p2 - 1};
        int64_t a[6] = {1, (int64_t)(uintptr_t)iov, 3, 0, 0, 0};
        int64_t bad[6] = {1, (int64_t)(uintptr_t)iov, 1025, 0, 0, 0};
        int64_t badfd[6] = {7, (int64_t)(uintptr_t)iov, 3, 0, 0, 0};
        fflush(stdout);
        check("writev writes every iovec (an empty one included) and returns the total",
              afw_syscall_dispatch(20, a) == (int64_t)(sizeof p1 - 1 + sizeof p2 - 1));
        check("writev: more than IOV_MAX iovecs -> -EINVAL", afw_syscall_dispatch(20, bad) == -22);
        check("writev: unknown fd -> -EBADF", afw_syscall_dispatch(20, badfd) == -9)   /* EBADF */;
    }

    {   /* futex, clock_gettime, getrandom, uid: where the real libc stopped (PR #11) */
        static volatile int32_t word;
        int64_t ts[2], t0, t1, now[2];
        int64_t g[6] = {0};
        unsigned char rnd[32] = {0};
        int k, nz = 0;
#define SC(nr, A0, A1, A2, A3, A4, A5) (g[0] = (int64_t)(A0), g[1] = (int64_t)(A1), g[2] = (int64_t)(A2), \
                                        g[3] = (int64_t)(A3), g[4] = (int64_t)(A4), g[5] = (int64_t)(A5), \
                                        afw_syscall_dispatch(nr, g))
        word = 0;
        check("futex WAIT on a changed value -> -EAGAIN at once", SC(202, &word, 128, 1, 0, 0, 0) == -11);
        ts[0] = 0; ts[1] = 20000000;    /* 20ms, relative */
        SC(228, 1, now, 0, 0, 0, 0); t0 = now[0] * 1000000000LL + now[1];
        check("futex WAIT, nobody wakes, 20ms -> -ETIMEDOUT", SC(202, &word, 128, 0, ts, 0, 0) == -110);
        SC(228, 1, now, 0, 0, 0, 0); t1 = now[0] * 1000000000LL + now[1];
        check("... and it waited at least 20ms (never returns early)", t1 - t0 >= 20000000);
        ts[0] = now[0]; ts[1] = now[1] + 20000000;
        if (ts[1] >= 1000000000) { ts[0]++; ts[1] -= 1000000000; }
        check("futex WAIT_BITSET with an absolute MONOTONIC deadline -> -ETIMEDOUT",
              SC(202, &word, 128 | 9, 0, ts, 0, 0xffffffffu) == -110);
        SC(228, 1, now, 0, 0, 0, 0);
        check("... not before the deadline",
              now[0] > ts[0] || (now[0] == ts[0] && now[1] >= ts[1]));
        ts[0] = 0; ts[1] = 1000000000;
        check("futex WAIT with tv_nsec = 1e9 -> -EINVAL", SC(202, &word, 128, 0, ts, 0, 0) == -22);
        check("futex WAKE with nobody waiting -> 0", SC(202, &word, 128 | 1, 1, 0, 0, 0) == 0);
        check("futex wait/wake between two threads", run_futex_threads(&word));
        check("clock_gettime(REALTIME) is after 2020", SC(228, 0, now, 0, 0, 0, 0) == 0 && now[0] > 1577836800);
        check("clock_gettime: unknown clock -> -EINVAL", SC(228, 99, now, 0, 0, 0, 0) == -22);
        check("getrandom fills the buffer", SC(318, rnd, sizeof rnd, 0, 0, 0, 0) == (int64_t)sizeof rnd);
        for (k = 0; k < (int)sizeof rnd; k++) nz |= rnd[k];
        check("... with not-all-zero bytes", nz != 0);
#if defined(_WIN32)
        check("getuid / geteuid: the app uid 10000, as AT_UID says",
              SC(102, 0, 0, 0, 0, 0, 0) == 10000 && SC(107, 0, 0, 0, 0, 0, 0) == 10000);
#endif
#undef SC
    }

    printf("\n");
    afw_syscall_report();
    printf("\n%s\n", g_failed ? "G1 SYSCALL TESTS FAILED" : "G1 SYSCALL TESTS PASSED");
    return g_failed ? 1 : 0;
}


/* ---- G1-TLS (docs/design/G1-TLS.md, section 5) ---------------------- */
typedef int (SYSV *tls_int_fn)(void);
typedef long (SYSV *tls_long_fn)(void);
typedef uintptr_t (SYSV *tls_uptr_fn)(void);
typedef int *(SYSV *tls_ptr_fn)(void);
typedef SYSV void (*tls_wait_fn)(void);
typedef int (SYSV *tls_worker_fn)(int, tls_wait_fn, int);

/* Barrier state: every read and write is atomic (reviewer 2, PR #6 A3). */
static long g_arrived, g_barrier_open;
#if defined(_WIN32)
static long ld(long *p) { return InterlockedCompareExchange(p, 0, 0); }
static void st(long *p, long v) { InterlockedExchange(p, v); }
static void inc(long *p) { InterlockedIncrement(p); }
#else
static long ld(long *p) { return __atomic_load_n(p, __ATOMIC_SEQ_CST); }
static void st(long *p, long v) { __atomic_store_n(p, v, __ATOMIC_SEQ_CST); }
static void inc(long *p) { __atomic_add_fetch(p, 1, __ATOMIC_SEQ_CST); }
#endif
static SYSV void tls_barrier(void) {          /* two threads meet here, unless the barrier was opened */
    inc(&g_arrived);
    while (ld(&g_arrived) < 2 && !ld(&g_barrier_open)) {}
}

typedef struct { tls_worker_fn fn; int id, use_ie, rc; } tls_job;
#if defined(_WIN32)
static DWORD WINAPI tls_thread(LPVOID p) {
#else
static void *tls_thread(void *p) {
#endif
    tls_job *j = (tls_job *)p;
    if (afw_tls_thread_init() != 0) { j->rc = -2; tls_barrier(); return 0; }   /* no partial state */
    j->rc = j->fn(j->id, tls_barrier, j->use_ie);
    return 0;
}

/* Every creation and wait is checked (reviewer 2, PR #6 A3). If a thread
 * cannot be created, the barrier is opened so the other one cannot hang,
 * and the run reports failure. fail_second simulates that (negative test). */
static int run_tls_threads(tls_worker_fn fn, int use_ie, int fail_second) {
    tls_job j[2] = {{fn, 1, use_ie, -1}, {fn, 2, use_ie, -1}};
    int k, created[2] = {0, 0}, ok = 1;
    st(&g_arrived, 0); st(&g_barrier_open, 0);
#if defined(_WIN32)
    HANDLE h[2] = {NULL, NULL};
    for (k = 0; k < 2; k++) {
        h[k] = (k == 1 && fail_second) ? NULL : CreateThread(NULL, 0, tls_thread, &j[k], 0, NULL);
        created[k] = h[k] != NULL;
        if (!created[k]) { ok = 0; st(&g_barrier_open, 1); printf("    thread %d could not be created\n", k + 1); }
    }
    for (k = 0; k < 2; k++)
        if (created[k]) {
            DWORD w = WaitForSingleObject(h[k], 30000);
            if (w == WAIT_TIMEOUT) {          /* open the barrier, then wait for real: j is on our stack */
                ok = 0; st(&g_barrier_open, 1);
                printf("    thread %d did not finish in 30 s\n", k + 1);
                w = WaitForSingleObject(h[k], INFINITE);
            }
            if (w != WAIT_OBJECT_0) {
                printf("    waiting for thread %d failed (error %lu): stopping, its data is on this stack\n",
                       k + 1, GetLastError());
                abort();
            }
            CloseHandle(h[k]);
        }
#else
    pthread_t t[2];
    for (k = 0; k < 2; k++) {
        created[k] = !(k == 1 && fail_second) && pthread_create(&t[k], NULL, tls_thread, &j[k]) == 0;
        if (!created[k]) { ok = 0; st(&g_barrier_open, 1); printf("    thread %d could not be created\n", k + 1); }
    }
    for (k = 0; k < 2; k++)
        if (created[k] && pthread_join(t[k], NULL) != 0) {
            printf("    thread %d could not be joined: stopping, its data is on this stack\n", k + 1);
            abort();
        }
#endif
    if (j[0].rc || j[1].rc) printf("    worker results: thread 1 -> %d, thread 2 -> %d\n", j[0].rc, j[1].rc);
    return ok && j[0].rc == 0 && j[1].rc == 0;
}

/* A new thread whose very first publish fails half way: afterwards it must
 * have no block and nothing published (all its slots still zero). */
static int g_init_fail_ok;
/* p != NULL: go through afw_tls_init(), the entry point a new thread uses
 * first, and retry through it as well */
#if defined(_WIN32)
static DWORD WINAPI init_fail_thread(LPVOID p) {
#else
static void *init_fail_thread(void *p) {
#endif
    int i, clean = 1, via_init = p != NULL;
    afw_tls_test_fail_publish(3);
    if ((via_init ? afw_tls_init() : afw_tls_thread_init()) != -1) clean = 0;
    if (afw_tls_block() != NULL) clean = 0;
#if defined(_WIN32)
    for (i = 0; i < 16; i++) if (afw_tls_published_slot(i) != 0) clean = 0;
#else
    (void)i;
#endif
    if ((via_init ? afw_tls_init() : afw_tls_thread_init()) != 0 || afw_tls_block() == NULL ||
        afw_tls_published_slot(0) != (uintptr_t)afw_tls_block())
        clean = 0;   /* the retry really sets the thread up, not just reports success */
    g_init_fail_ok = clean;
    return 0;
}
static int run_fail_init_thread(int via_init) {
    g_init_fail_ok = 0;
#if defined(_WIN32)
    HANDLE h = CreateThread(NULL, 0, init_fail_thread, via_init ? (LPVOID)1 : NULL, 0, NULL);
    if (!h || WaitForSingleObject(h, INFINITE) != WAIT_OBJECT_0) return 0;
    CloseHandle(h);
#else
    pthread_t t;
    if (pthread_create(&t, NULL, init_fail_thread, via_init ? (void *)1 : NULL) != 0 || pthread_join(t, NULL) != 0)
        return 0;
#endif
    return g_init_fail_ok;
}

static int run_tls_tests(const afw_lib *lib) {
    tls_int_fn tdata = (tls_int_fn)afw_sym(lib, "afw_tls_tdata");
    tls_int_fn tbss = (tls_int_fn)afw_sym(lib, "afw_tls_tbss");
    tls_long_fn local = (tls_long_fn)afw_sym(lib, "afw_tls_local");
    tls_uptr_fn aligned = (tls_uptr_fn)afw_sym(lib, "afw_tls_aligned_addr");
    tls_int_fn first = (tls_int_fn)afw_sym(lib, "afw_tls_aligned_first");
    tls_ptr_fn gd = (tls_ptr_fn)afw_sym(lib, "afw_tls_addr_gd");
    tls_ptr_fn ie = (tls_ptr_fn)afw_sym(lib, "afw_tls_addr_ie");
    tls_worker_fn worker = (tls_worker_fn)afw_sym(lib, "afw_tls_worker");
    printf("\nG1-TLS tests (ELF thread-local storage):\n");
    check(".tdata variable has its initial value", tdata() == 0x5eed1234);
    check(".tbss variable starts at zero", tbss() == 0);
    check("static __thread (relocation with symbol 0)", local() == 77);
    check("aligned(64) variable is 64-byte aligned", (aligned() & 63) == 0);
    check("aligned variable has its initial value", first() == 7);
    check("general-dynamic address lies below tp", (uintptr_t)gd() < (uintptr_t)afw_tls_block());
    {   /* what bionic's __errno does (measured): [[tp] + 8] + 0x300; gettid reads +0x10 */
        uintptr_t *tp = afw_tls_block();
        unsigned char *pti = (unsigned char *)tp[TLS_SLOT_THREAD_ID];
        int32_t tid;
        check("tp[1] points at this thread's pthread_internal_t, inside its allocation",
              pti && (uintptr_t)pti > (uintptr_t)tp && tp[TLS_SLOT_BIONIC_TLS] == (uintptr_t)(pti + AFW_BIONIC_TLS_OFF));
        memcpy(&tid, pti + AFW_PTI_TID, 4);
        check("pthread_internal_t holds the thread id where gettid reads it", tid != 0);
        *(volatile int *)(pti + 0x300) = 34;
        check("errno, written the way bionic writes it, reads back", *(volatile int *)(pti + 0x300) == 34);
    }
#if defined(_WIN32)
    check("initial-exec (fs:[0] + TPOFF64) == general-dynamic", ie() == gd());
    check("two threads, initial-exec: private copies", run_tls_threads(worker, 1, 0));
#else
    (void)ie;   /* on Linux fs: belongs to the host C library: initial-exec runs only on Windows */
#endif
    check("two threads, general-dynamic: private copies", run_tls_threads(worker, 0, 0));
    printf("  negative tests (failures must be reported, never hidden or hung):\n");
    check("second thread cannot be created: reported, no hang", run_tls_threads(worker, 0, 1) == 0);
    {
        int *v = gd();
        int before = *v;
        uintptr_t *tp_before = afw_tls_block();
        afw_tls_test_fail_publish(3);           /* fails after 3 slots were already set */
        check("rebuild whose publish fails after 3 slots returns -1", afw_tls_thread_rebuild() == -1);
        check("... every slot the CPU sees names the old block again",
              afw_tls_published_slot(0) == (uintptr_t)tp_before && afw_tls_published_slot(2) == tp_before[2] &&
              afw_tls_published_slot(5) == tp_before[5]);
        check("... and the thread keeps its old block and values", afw_tls_block() == tp_before && *gd() == before);
        afw_tls_test_fail_publish(16);          /* fails at the very last step (FLS) */
        check("rebuild whose publish fails at the last step returns -1, old block published",
              afw_tls_thread_rebuild() == -1 && afw_tls_published_slot(0) == (uintptr_t)tp_before);
        check("new thread whose publish fails after 3 slots: nothing left published", run_fail_init_thread(0));
        check("... the same through afw_tls_init(): fails, then a retry really sets the thread up",
              run_fail_init_thread(1));
        check("a rebuild that succeeds still works afterwards", afw_tls_thread_rebuild() == 0 && *gd() == before);
        {   /* the old allocation is freed by now: slots 1 and 9 must name the new one */
            uintptr_t *tp = afw_tls_block();
            unsigned char *pti = (unsigned char *)tp[TLS_SLOT_THREAD_ID];
            check("... tp[1] moved with the block (not into the freed one) and errno carried over",
                  (uintptr_t)pti > (uintptr_t)tp && *(volatile int *)(pti + 0x300) == 34 &&
                  afw_tls_published_slot(TLS_SLOT_THREAD_ID) == (uintptr_t)pti);
        }
    }
    {
        afw_tls_index bad;
        uint64_t memsz = 0;
        int m = lib->tls_module;
        (void)bad;
        memsz = afw_tls_static_memsz(m);
        check("__tls_get_addr: last byte of the module resolves", afw_tls_static_resolve((uint64_t)m, memsz - 1) != NULL);
        check("__tls_get_addr: offset == p_memsz refused", afw_tls_static_resolve((uint64_t)m, memsz) == NULL);
        check("__tls_get_addr: offset > p_memsz refused", afw_tls_static_resolve((uint64_t)m, memsz + 64) == NULL);
        check("__tls_get_addr: offset near 2^64 refused", afw_tls_static_resolve((uint64_t)m, ~(uint64_t)0) == NULL);
        check("__tls_get_addr: module 0 / unknown module refused",
              afw_tls_static_resolve(0, 0) == NULL && afw_tls_static_resolve((uint64_t)m + 1, 0) == NULL);
    }
    printf("%s\n", g_failed ? "G1-TLS TESTS FAILED" : "G1-TLS TESTS PASSED");
    return g_failed ? 1 : 0;
}

/* fs:[reg] ELF TLS through trampolines (G1-TLS design, section 6) */
typedef int (SYSV *ie_int_fn)(void);
typedef void (SYSV *ie_set_fn)(int);
typedef int (SYSV *ie_and_fn)(int);
typedef int *(SYSV *ie_ptr_fn)(void);
static ie_int_fn g_ie_read_b;
#if defined(_WIN32)
static DWORD WINAPI ie_thread(LPVOID p) {
    int *out = (int *)p;
    if (afw_tls_thread_init() != 0) { *out = -2; return 0; }
    *out = g_ie_read_b();                    /* this thread's own copy: initial value */
    return 0;
}
#endif
static int run_ie_tests(const afw_lib *lib) {
    ie_int_fn read_b = (ie_int_fn)afw_sym(lib, "afw_ie_read_b");
    ie_set_fn write_a = (ie_set_fn)afw_sym(lib, "afw_ie_write_a");
    ie_and_fn and_b = (ie_and_fn)afw_sym(lib, "afw_ie_and_b");
    ie_ptr_fn addr = (ie_ptr_fn)afw_sym(lib, "afw_ie_addr");
    ie_set_fn store_ret = (ie_set_fn)afw_sym(lib, "afw_ie_store_ret");
    ie_int_fn test_flags = (ie_int_fn)afw_sym(lib, "afw_ie_test_flags");
    ie_and_fn branch_after = (ie_and_fn)afw_sym(lib, "afw_ie_branch_after");
    ie_set_fn incr_a_dummy = NULL;
    typedef void (SYSV *ie_void_fn)(void);
    ie_void_fn incr_a = (ie_void_fn)afw_sym(lib, "afw_ie_incr_a");
    g_ie_read_b = read_b;
    printf("\nG1-TLS fs:[reg] tests (%d accesses rewritten through trampolines):\n", lib->patch.fs_reg_trampolined);
    (void)incr_a_dummy;
    check("all 8 fs:[reg] accesses rewritten", lib->patch.fs_reg_trampolined == 8);
    check("read fs:[reg+4] (initial value)", read_b() == 22);
    write_a(5);
    check("write fs:[reg] lands where tp + TPOFF points", addr()[0] == 5);
    check("and eax, fs:[reg+4]", and_b(0xF0) == (22 & 0xF0));
    store_ret(77);
    check("store right before ret (moved rip-relative mov re-based)", addr()[0] == 77);
    check("flags from test after the stub (b=22: bit 0 clear)", test_flags() == 1);
    addr()[1] = 23;
    check("flags change with the value (b=23)", test_flags() == 0 && read_b() == 23);
    check("branch target right after the access: predecessor moved instead", branch_after(0) == 24);
    check("... and the branch to that target still works", branch_after(7) == 1);
    addr()[0] = 41; incr_a();
    check("two sites sharing an instruction: read, add, write back", addr()[0] == 42);
#if defined(_WIN32)
    {
        int other = -1;
        HANDLE t = CreateThread(NULL, 0, ie_thread, &other, 0, NULL);
        WaitForSingleObject(t, INFINITE); CloseHandle(t);
        check("another thread reads its own copy (22, not 23)", other == 22);
    }
#endif
    printf("%s\n", g_failed ? "G1-TLS fs:[reg] TESTS FAILED" : "G1-TLS fs:[reg] TESTS PASSED");
    return g_failed ? 1 : 0;
}

typedef int (SYSV *art_gs_worker_fn)(uint64_t);
static art_gs_worker_fn g_art_gs_fn;
static void art_gs_thread(void *p) {
    int *out = (int *)p;
    if (afw_tls_thread_init() != 0) { *out = -1; return; }
    *out = g_art_gs_fn(0xCAFEBABE00000042ULL);
}

static int run_art_gs_tests(const afw_lib *lib) {
    static const char *names[11] = {
        "SYS_arch_prctl ARCH_SET_GS / ARCH_GET_GS",
        "movq read (gs:0x0, gs:0xe0) & write (gs:0xb0)",
        "movl read & write (gs:0x28)",
        "movw write & movzwl read (gs:0x8)",
        "cmpl directly on gs:0x28 (EFLAGS preserved)",
        "cmpq directly on gs:0xe0 (EFLAGS preserved)",
        "testl directly on gs:0x28 (EFLAGS preserved)",
        "pushq gs:0xe0 (zero stack clobber)",
        "call *gs:0x228 (all regs & return PC preserved)",
        "gs:[reg] register-based read",
        "0x67 32-bit addr-size gs:(%eax) zero-extended read (Thread::InitCpu)"
    };
    int bits, k;
    g_art_gs_fn = (art_gs_worker_fn)afw_sym(lib, "afw_art_gs_worker");
    printf("\n=== G3 ART %%gs: emulation tests (--art-gs, %d/%d trampolined) ===\n",
           lib->patch.gs_trampolined, lib->patch.gs_feasible);
    check("all gs: sites were trampolined with 0 unsupported",
          lib->patch.gs_feasible >= 13 && lib->patch.gs_trampolined == lib->patch.gs_feasible &&
          lib->patch.gs_unsupported == 0);
    bits = g_art_gs_fn ? g_art_gs_fn(0x1122334455667788ULL) : 0;
    for (k = 0; k < 11; k++) check(names[k], (bits >> k) & 1);
#if defined(_WIN32)
    {
        int t_bits = 0;
        afw_os_thread t = 0;
        if (afw_os_thread_start(art_gs_thread, &t_bits, &t) == 0)
            afw_os_thread_join(t);
        check("second thread runs all 11 gs: checks with independent ARCH_SET_GS base", t_bits == 0x7FF);
    }
#endif
    printf("%s\n", g_failed ? "G3 ART GS TESTS FAILED" : "G3 ART GS TESTS PASSED");
    return g_failed ? 1 : 0;
}

static int run_redzone_tests(const afw_lib *lib) {
    getpid_fn safe = (getpid_fn)afw_sym(lib, "afw_rz_safe");
    printf("\n=== G1 negative test: red zone ===\n");
    check("all 4 red zone sites were REFUSED (incl. lea reg, [rsp-16])", lib->patch.sys_refused_redzone == 4);
    check("every refused site now traps with ud2", lib->patch.sys_trapped == 4);
    check("only the safe site was patched", lib->patch.sys_patched == 1);
    check("the safe site works", safe && safe() == host_pid());
    printf("\n%s\n", g_failed ? "RED ZONE TEST FAILED" : "RED ZONE TEST PASSED");
    return g_failed ? 1 : 0;
}

/* Build the NULL-terminated envp for --exec: inherit host environment unless
 * clean_env is set, then apply --env KEY=VAL overrides (replacing matching
 * KEY= entries in place or appending). Capped at 4096 entries. */
static char **build_exec_env(int clean_env, char **overrides, int noverrides) {
    char **host = clean_env ? NULL : afw_os_get_utf8_environ();
    size_t nhost = 0, cap, n = 0, i;
    int j;
    char **out;
    if (host) {
        while (host[nhost]) {
            if (++nhost > 4096) {
                fprintf(stderr, "error: host environment exceeds 4096 entries (use --clean-env)\n");
                return NULL;
            }
        }
    }
    cap = nhost + (size_t)noverrides;
    if (cap > 4096) cap = 4096;
    out = (char **)calloc(cap + 1, sizeof *out);
    if (!out) { fprintf(stderr, "error: out of memory building envp\n"); return NULL; }
    for (i = 0; i < nhost; i++) out[n++] = host[i];
    for (j = 0; j < noverrides; j++) {
        char *ov = overrides[j];
        const char *eq = strchr(ov, '=');
        size_t klen = eq ? (size_t)(eq - ov) : 0;
        int replaced = 0;
        if (!eq || klen == 0) {
            fprintf(stderr, "error: --env expects KEY=VAL (got \"%s\")\n", ov);
            free(out);
            return NULL;
        }
        for (i = 0; i < n; i++) {
            if (strncmp(out[i], ov, klen + 1) == 0) {
                out[i] = ov;
                replaced = 1;
                break;
            }
        }
        if (!replaced) {
            if (n >= 4096) {
                fprintf(stderr, "error: environment exceeds 4096 entries\n");
                free(out);
                return NULL;
            }
            out[n++] = ov;
        }
    }
    out[n] = NULL;
    return out;
}

static int file_exists_rb(const char *path) {
    return afw_os_file_exists(path);
}

static int ends_with_ci(const char *s, const char *suf) {
    size_t ls = s ? strlen(s) : 0, lf = suf ? strlen(suf) : 0;
    size_t i;
    if (ls < lf) return 0;
    s += ls - lf;
    for (i = 0; i < lf; i++) {
        char a = s[i], b = suf[i];
        if (a >= 'A' && a <= 'Z') a = (char)(a - 'A' + 'a');
        if (b >= 'A' && b <= 'Z') b = (char)(b - 'A' + 'a');
        if (a != b) return 0;
    }
    return 1;
}

static void dir_of_path(const char *path, char *out, size_t outsz) {
    const char *s1 = strrchr(path, '/');
    const char *s2 = strrchr(path, '\\');
    const char *sep = (!s1 || (s2 && s2 > s1)) ? s2 : s1;
    if (sep && sep > path)
        snprintf(out, outsz, "%.*s", (int)(sep - path), path);
    else
        snprintf(out, outsz, ".");
}

static int find_first_file(const char *const *bases, int nbases, const char *rel,
                           char *out, size_t outsz) {
    int i;
    for (i = 0; i < nbases; i++) {
        if (!bases[i] || !bases[i][0]) continue;
        snprintf(out, outsz, "%s/%s", bases[i], rel);
        if (file_exists_rb(out)) return 1;
    }
    return 0;
}

int main(int argc, char **argv) {
    static afw_lib lib;   /* loaded libraries stay loaded: the registry points at it */
    int verbose = 1, rc = 0, strict = 0, min_pads = 0, call_trap = 0;
    const char *preload_fail = NULL;
    const char *finish_fail = NULL;
#ifdef AFW_TEST
    const char *finish_fail_late = NULL;
#endif
    int with_deps = 0;
    int exec_from = 0;   /* --exec ARGS...: start the loaded executable with them */
    int clean_env = 0;   /* --clean-env: do not inherit host environment */
    char *env_overrides[256];
    int nenv_overrides = 0;
    char **penvp = NULL;
    int call_bad_ip = 0;   /* test: execute address 0x28 - must be a crash report, never a hang */
    static afw_lib deps[64];
    afw_os_get_utf8_argv(&argc, &argv);
    int ndeps = 0;
    const char *apk_path = NULL;
    const char *runtime_dir = NULL;
    int win_w = 0, win_h = 0;
    int parse_start = 2;

    setvbuf(stdout, NULL, _IONBF, 0); /* never lose output on a crash */
    afw_prof_mark_start();
    afw_crash_init();
    afw_host_mark_process_start();
    printf("Android-for-Windows loader %s\n", AFW_VERSION);
    printf("bionic-win provides %d functions\n\n", afw_shim_count());

    if (argc < 2) {
        printf("usage:\n"
               "  %s --apk <app.apk> [--runtime-dir=DIR] [--width=W] [--height=H] [--headless]\n"
               "  %s <library.so> [-v]\n", argv[0], argv[0]);
        return 2;
    }
#ifdef AFW_TEST
    if (strcmp(argv[1], "--test-must-queue") == 0)
        return afw_patch_test_must_queue();
#endif
    if (strcmp(argv[1], "--apk") == 0) {
        if (argc < 3) { fprintf(stderr, "error: --apk requires an .apk file path\n"); return 2; }
        apk_path = argv[2];
        parse_start = 3;
    } else if (strncmp(argv[1], "--apk=", 6) == 0) {
        apk_path = argv[1] + 6;
        parse_start = 2;
    } else if (ends_with_ci(argv[1], ".apk") || ends_with_ci(argv[1], ".apks") || ends_with_ci(argv[1], ".xapk")) {
        apk_path = argv[1];
        parse_start = 2;
    } else {
        if (argc > 2 && strcmp(argv[2], "-v") == 0) verbose = 2;
        if (argc > 2 && strcmp(argv[2], "--patch-report") == 0) afw_load_patch_only = 1;
    }
    {
        int a;
        for (a = parse_start; a < argc; a++) {
            if (strcmp(argv[a], "--strict") == 0) strict = 1;
            else if (strcmp(argv[a], "--allow-unproven") == 0) afw_load_allow_unproven = 1;
            else if (strcmp(argv[a], "--attest-dump") == 0) afw_attest_dump = 1;
            else if (strcmp(argv[a], "--art-gs") == 0) { afw_load_enable_art_gs = 1; }
            else if (strcmp(argv[a], "--headless") == 0) afw_host_set_headless(1);
            else if (strncmp(argv[a], "--gfx=", 6) == 0) afw_gfx_set_mode(argv[a] + 6);
            else if (strncmp(argv[a], "--width=", 8) == 0) win_w = atoi(argv[a] + 8);
            else if (strncmp(argv[a], "--height=", 9) == 0) win_h = atoi(argv[a] + 9);
            else if (strncmp(argv[a], "--screenshot=", 13) == 0) afw_host_set_screenshot(argv[a] + 13);
            else if (strncmp(argv[a], "--inject-click=", 15) == 0) {
                int cx = 0, cy = 0;
                if (sscanf(argv[a] + 15, "%d,%d", &cx, &cy) == 2)
                    afw_host_add_inject_click(cx, cy);
                else { fprintf(stderr, "error: --inject-click expects X,Y\n"); return 2; }
            }
            else if (strncmp(argv[a], "--inject-swipe=", 15) == 0) {
                int x1 = 0, y1 = 0, x2 = 0, y2 = 0;
                if (sscanf(argv[a] + 15, "%d,%d,%d,%d", &x1, &y1, &x2, &y2) == 4)
                    afw_host_add_inject_swipe(x1, y1, x2, y2);
                else { fprintf(stderr, "error: --inject-swipe expects X1,Y1,X2,Y2\n"); return 2; }
            }
            else if (strncmp(argv[a], "--auto-exit=", 12) == 0) afw_host_set_auto_exit_ms(atoi(argv[a] + 12));
            else if (strncmp(argv[a], "--runtime-dir=", 14) == 0) runtime_dir = argv[a] + 14;
            else if (strcmp(argv[a], "--apk") == 0 && a + 1 < argc) apk_path = argv[++a];
            else if (strncmp(argv[a], "--apk=", 6) == 0) apk_path = argv[a] + 6;
#ifdef AFW_TEST
            else if (strncmp(argv[a], "--attest-tamper=", 16) == 0) afw_attest_set_tamper(argv[a] + 16);
            else if (strncmp(argv[a], "--attest-add=", 13) == 0) {
                if (afw_attest_add_test(argv[a] + 13) != 0) { fprintf(stderr, "bad --attest-add\n"); return 2; }
            }
#endif
            else if (strcmp(argv[a], "--call-trap") == 0) call_trap = 1;
            else if (strncmp(argv[a], "--min-landing-pads=", 19) == 0) min_pads = atoi(argv[a] + 19);
            else if (strncmp(argv[a], "--preload-fail=", 15) == 0) preload_fail = argv[a] + 15;
            else if (strncmp(argv[a], "--finish-fail=", 14) == 0) finish_fail = argv[a] + 14;
#ifdef AFW_TEST
            else if (strncmp(argv[a], "--finish-fail-late=", 19) == 0) finish_fail_late = argv[a] + 19;
#endif
            else if (strcmp(argv[a], "--with-deps") == 0) with_deps = 1;
            else if (strcmp(argv[a], "--clean-env") == 0) clean_env = 1;
            else if (strcmp(argv[a], "--env") == 0 && a + 1 < argc) {
                if (nenv_overrides >= 256) { fprintf(stderr, "error: too many --env flags\n"); return 2; }
                env_overrides[nenv_overrides++] = argv[++a];
            } else if (strncmp(argv[a], "--env=", 6) == 0) {
                if (nenv_overrides >= 256) { fprintf(stderr, "error: too many --env flags\n"); return 2; }
                env_overrides[nenv_overrides++] = argv[a] + 6;
            }
            else if (strcmp(argv[a], "--exec") == 0) { exec_from = a + 1; break; }   /* the rest: the program's args */
            else if (strcmp(argv[a], "--probe-syscalls") == 0) { afw_syscall_probe_log = 1; afw_crash_enable_probe_veh(); }
            else if (strcmp(argv[a], "--crash-veh") == 0) { afw_crash_enable_probe_veh(); }
            else if (strcmp(argv[a], "--call-bad-ip") == 0) call_bad_ip = 1;
            else if (strncmp(argv[a], "--watchdog=", 11) == 0) {
                int sec = atoi(argv[a] + 11);
                if (sec <= 0 || afw_watchdog_start((unsigned)sec) != 0) {
                    fprintf(stderr, "error: --watchdog=SECONDS needs a positive number\n");
                    return 2;
                }
            }
        }
    }
    if (win_w > 0 || win_h > 0) afw_host_set_size(win_w, win_h);
    if (afw_check_security() != 0) return 1;
    if (afw_tls_init() != 0) return 1;
    afw_syscall_set_gs_ops(afw_tls_set_art_gs, afw_tls_get_art_gs);
    afw_module_register(AFW_MOD_NETWORK, lazy_net_init_cb, NULL, NULL);
    afw_syscall_set_net_cb(lazy_net_syscall);
    if (apk_path) {
        afw_load_enable_art_gs = 1;
    }
    if (afw_load_enable_art_gs) {
        extern void afw_main_abort_diag(uintptr_t sp);
        afw_syscall_set_abort_cb(afw_main_abort_diag);
    }

    /* Turnkey APK runner mode: afw-loader.exe --apk app.apk */
    if (apk_path) {
        char exe_dir[512], launcher[1024], fw_jar[1024], libc_probe[1024], art_probe[1024];
        char bionic_dir[1024], art_dir[1024], lib_path[4096];
        const char *bases[6];
        int nb = 0;
        const char *old_lp = getenv("AFW_LIB_PATH");
        char *pargv[5];
        if (!file_exists_rb(apk_path)) {
            fprintf(stderr, "error: APK file not found: %s\n", apk_path);
            return 2;
        }
        dir_of_path(argv[0], exe_dir, sizeof exe_dir);
        if (runtime_dir && runtime_dir[0]) bases[nb++] = runtime_dir;
        bases[nb++] = exe_dir;
        bases[nb++] = "out";
        bases[nb++] = ".";
        if (!find_first_file(bases, nb, "afw_apk_launcher", launcher, sizeof launcher)) {
            fprintf(stderr, "error: afw_apk_launcher not found (checked %s, %s, out, .)\n",
                    runtime_dir ? runtime_dir : "(none)", exe_dir);
            return 2;
        }
        if (!find_first_file(bases, nb, "afw-framework.jar", fw_jar, sizeof fw_jar)) {
            fprintf(stderr, "error: afw-framework.jar not found\n");
            return 2;
        }
        {
            char rt_bionic[600], rt_runtime[600], exe_rt[600], exe_bionic[600];
            const char *bb[8];
            int nbb = 0;
            if (runtime_dir && runtime_dir[0]) {
                snprintf(rt_bionic, sizeof rt_bionic, "%s/bionic", runtime_dir);
                snprintf(rt_runtime, sizeof rt_runtime, "%s/runtime", runtime_dir);
                bb[nbb++] = rt_bionic;
                bb[nbb++] = rt_runtime;
                bb[nbb++] = runtime_dir;
            }
            snprintf(exe_rt, sizeof exe_rt, "%s/runtime", exe_dir);
            snprintf(exe_bionic, sizeof exe_bionic, "%s/bionic", exe_dir);
            bb[nbb++] = exe_rt;
            bb[nbb++] = exe_bionic;
            bb[nbb++] = "runtime";
            bb[nbb++] = "out/bionic";
            bb[nbb++] = ".";
            if (!find_first_file(bb, nbb, "libc.so", libc_probe, sizeof libc_probe)) {
                fprintf(stderr, "error: Android runtime (libc.so) not found.\n"
                                "Run setup_runtime.bat (or: python tools/fetch_bionic.py runtime --art-full) first.\n");
                return 2;
            }
            dir_of_path(libc_probe, bionic_dir, sizeof bionic_dir);
        }
        {
            char c1[1100], c2[1100], c3[1100];
            const char *ab[5];
            int nab = 0;
            snprintf(c1, sizeof c1, "%s/art", bionic_dir);
            ab[nab++] = c1;
            if (runtime_dir && runtime_dir[0]) {
                snprintf(c2, sizeof c2, "%s/art", runtime_dir);
                ab[nab++] = c2;
            }
            snprintf(c3, sizeof c3, "%s/art", exe_dir);
            ab[nab++] = c3;
            ab[nab++] = "runtime/art";
            ab[nab++] = "out/bionic/art";
            if (!find_first_file(ab, nab, "lib64/libart.so", art_probe, sizeof art_probe)) {
                fprintf(stderr, "error: Android ART runtime (art/lib64/libart.so) not found.\n"
                                "Run setup_runtime.bat (or: python tools/fetch_bionic.py runtime --art-full) first.\n");
                return 2;
            }
            /* art_probe is <art_dir>/lib64/libart.so -> strip /lib64/libart.so */
            dir_of_path(art_probe, art_dir, sizeof art_dir);
            dir_of_path(art_dir, art_dir, sizeof art_dir);
        }
        snprintf(lib_path, sizeof lib_path, "%s;%s/lib64;%s;%s%s%s",
                 bionic_dir, art_dir, exe_dir, runtime_dir ? runtime_dir : ".",
                 (old_lp && old_lp[0]) ? ";" : "", (old_lp && old_lp[0]) ? old_lp : "");
        afw_os_setenv("AFW_LIB_PATH", lib_path);

        printf("APK:       %s\n", apk_path);
        printf("Runtime:   %s\n", bionic_dir);
        printf("ART:       %s\n", art_dir);
        printf("Framework: %s\n\n", fw_jar);

        /* Mount host directories under pure-ASCII virtual prefixes so Android 14's
         * UBSan-instrumented libbase.so (std::basic_stringbuf<char>::overflow) never
         * sees non-ASCII UTF-8 bytes from usernames like C:\Users\שלום\... */
        {
            char fw_dir[1024], apk_dir[1024];
            static char virt_fw[1024], virt_apk[1024];
            const char *fw_base, *apk_base, *p;
            int apk_non_ascii = 0;

            dir_of_path(fw_jar, fw_dir, sizeof fw_dir);
            dir_of_path(apk_path, apk_dir, sizeof apk_dir);

            fw_base = fw_jar;
            for (p = fw_jar; *p; p++) if (*p == '/' || *p == '\\') fw_base = p + 1;
            apk_base = apk_path;
            for (p = apk_path; *p; p++) if (*p == '/' || *p == '\\') apk_base = p + 1;
            for (p = apk_base; *p; p++) {
                if ((unsigned char)*p >= 0x80) { apk_non_ascii = 1; break; }
            }

            afw_os_mount_add("/__afw_rt__", art_dir);
            afw_os_mount_add("/__afw_fw__", fw_dir);
            afw_os_mount_add("/__afw_apk__", apk_dir);
            {
                char host_data_dir[1100];
                snprintf(host_data_dir, sizeof host_data_dir, "%s/.afw_data", apk_dir);
                afw_host_set_app_data_dir("/__afw_apk__", apk_dir, host_data_dir);
            }
            {
                char cacerts_dir[1024], fonts_dir[1024];
                snprintf(cacerts_dir, sizeof cacerts_dir, "%s/etc/security/cacerts", art_dir);
                afw_os_mount_add("/apex/com.android.conscrypt/cacerts", cacerts_dir);
                afw_os_mount_add("/system/etc/security/cacerts", cacerts_dir);
                snprintf(fonts_dir, sizeof fonts_dir, "%s/fonts", art_dir);
                afw_os_mount_add("/system/fonts", fonts_dir);
                afw_gfx_set_font_dir(fonts_dir);
            }
            snprintf(virt_fw, sizeof virt_fw, "/__afw_fw__/%s", fw_base[0] ? fw_base : "afw-framework.jar");
            if (apk_non_ascii) {
                afw_os_mount_add("/__afw_apk__/__app__.apk", apk_path);
                snprintf(virt_apk, sizeof virt_apk, "/__afw_apk__/__app__.apk");
            } else {
                snprintf(virt_apk, sizeof virt_apk, "/__afw_apk__/%s", apk_base[0] ? apk_base : "app.apk");
            }

            penvp = build_exec_env(clean_env, env_overrides, nenv_overrides);
            if (!penvp) return 1;
            afw_shared_globals_set_process(NULL, penvp, "/__afw_fw__/afw_apk_launcher");
            if (afw_load_with_deps(launcher, &lib, deps, 64, &ndeps, 0) != 0) {
                fprintf(stderr, "error: failed to load %s\n", launcher);
                free(penvp);
                return 1;
            }
            pargv[0] = "/__afw_fw__/afw_apk_launcher";
            pargv[1] = "/__afw_rt__";
            pargv[2] = virt_fw;
            pargv[3] = virt_apk;
            pargv[4] = NULL;
            afw_syscall_set_exit_cb(apk_exit_telemetry);
            afw_exec(&lib, 4, pargv, penvp);
        }
        fprintf(stderr, "error: could not start APK launcher\n");
        free(penvp);
        return 1;
    }

    /* test: a library that must FAIL to load leaves nothing behind - not in
     * the library list, and its TLS module does not block the next library */
    if (preload_fail) {
        static afw_lib failed;
        int before = afw_loaded_count();
        printf("Loading %s, which must be refused...\n", preload_fail);
        if (afw_load(preload_fail, &failed, 0) == 0) { printf("FAIL: it loaded\n"); return 1; }
        if (afw_loaded_count() != before || failed.base != NULL || failed.tls_module != 0) {
            printf("FAIL: the failed load left state behind\n"); return 1;
        }
        printf("  [ OK ] refused, and nothing left behind (libraries registered: %d)\n", afw_loaded_count());
    }

    /* test (PR #11, reviewer 2): dlopen fails inside lib_finish() BEFORE TLS closes.
     * Must roll back completely: zero dangling g_libs[], zero quarantined libs,
     * zero orphan TLS modules, and TLS layout still open for subsequent loads. */
    if (finish_fail) {
        typedef SYSV void *(*dlopen_fn)(const char *, int, const void *);
        typedef SYSV int (*dladdr_fn)(const void *, void *);
        dlopen_fn dlo = (dlopen_fn)afw_shim_lookup("__loader_dlopen");
        dladdr_fn dla = (dladdr_fn)afw_shim_lookup("__loader_dladdr");
        struct { const char *fname; void *fbase; const char *sname; void *saddr; } info;
        int before = afw_loaded_count(), before_q = afw_quarantined_count(), before_tls = afw_tls_static_count();
        printf("Loading %s via dlopen with a forced early lib_finish() failure...\n", finish_fail);
        afw_tls_test_fail_publish(3);
        if (!dlo || !dla || dlo(finish_fail, 2, NULL) != NULL) {
            printf("FAIL: dlopen did not fail as expected\n"); return 1;
        }
        /* Touch the registry immediately under ASan: catches dangling g_libs[] entries. */
        if (afw_loaded_count() != before || afw_quarantined_count() != before_q ||
            afw_tls_static_count() != before_tls || afw_tls_static_is_finished() != 0 ||
            afw_find_loaded(finish_fail) != NULL ||
            afw_global_sym("afw_deps_check") != NULL || dla(&info, &info) != 0) {
            printf("FAIL: early lib_finish failure left state behind (loaded=%d quar=%d tls=%d fin=%d)\n",
                   afw_loaded_count(), afw_quarantined_count(), afw_tls_static_count(), afw_tls_static_is_finished());
            return 1;
        }
        printf("  [ OK ] lib_finish failure cleaned up cleanly (no UAF, libraries registered: %d)\n",
               afw_loaded_count());
    }

#ifdef AFW_TEST
    /* test (PR #11, reviewer 2): dlopen fails inside lib_finish() AFTER the point
     * of no return (afw_tls_static_finish() succeeded and/or IFUNC ran), forced at
     * afw_vma_adopt(). Verifies quarantine (no UAF, no orphan TLS module, consistent
     * registry, and subsequent loads still work). */
    if (finish_fail_late) {
        typedef SYSV void *(*dlopen_fn)(const char *, int, const void *);
        typedef SYSV int (*dladdr_fn)(const void *, void *);
        dlopen_fn dlo = (dlopen_fn)afw_shim_lookup("__loader_dlopen");
        dladdr_fn dla = (dladdr_fn)afw_shim_lookup("__loader_dladdr");
        struct { const char *fname; void *fbase; const char *sname; void *saddr; } info;
        int before = afw_loaded_count(), before_q = afw_quarantined_count(), before_tls = afw_tls_static_count();
        const char *libpath = NULL;
        int mode = 0;   /* 1=tls, 2=ifunc, 3=dep, 4=stress (>64 late failures) */
        if (strncmp(finish_fail_late, "tls:", 4) == 0) { mode = 1; libpath = finish_fail_late + 4; }
        else if (strncmp(finish_fail_late, "ifunc:", 6) == 0) { mode = 2; libpath = finish_fail_late + 6; }
        else if (strncmp(finish_fail_late, "dep:", 4) == 0) { mode = 3; libpath = finish_fail_late + 4; }
        else if (strncmp(finish_fail_late, "stress:", 7) == 0) { mode = 4; libpath = finish_fail_late + 7; }
        else { printf("FAIL: bad --finish-fail-late mode: %s\n", finish_fail_late); return 1; }

        if (mode == 4) {
            /* >64 accumulated late failures in one process: verifies unbounded
             * intrusive quarantine list (would overflow and UAF at #65 on a
             * fixed 64-entry table). */
            int iter, total = 70;
            printf("Running %d consecutive late lib_finish() failures on %s...\n", total, libpath);
            for (iter = 0; iter < total; iter++) {
                afw_load_test_fail_adopt(1);
                if (!dlo || !dla || dlo(libpath, 2, NULL) != NULL) {
                    printf("FAIL: stress late dlopen #%d did not fail as expected\n", iter + 1);
                    return 1;
                }
                afw_load_test_fail_adopt(0);
            }
            if (afw_loaded_count() != before || afw_quarantined_count() != before_q + total ||
                afw_find_loaded(libpath) != NULL || afw_global_sym("afw_ifunc_call") != NULL ||
                dla(&info, &info) != 0) {
                printf("FAIL: stress quarantine counts mismatch (loaded=%d quar=%d)\n",
                       afw_loaded_count(), afw_quarantined_count());
                return 1;
            }
            /* Walk every quarantined entry under ASan: dereferences lib, path, and mapping. */
            for (iter = 0; iter < total; iter++) {
                const afw_lib *q = afw_quarantined_at(iter);
                if (!q || !afw_is_retained(q) || afw_is_loaded(q) || !q->quarantined ||
                    !q->code_ran || !q->base || q->size == 0 ||
                    !q->path || !strstr(q->path, "libifunc_test.so")) {
                    printf("FAIL: quarantined entry %d invalid or corrupted\n", iter);
                    return 1;
                }
            }
            printf("  [ OK ] stress test: %d late lib_finish failures quarantined cleanly (no UAF, loaded: %d, quarantined: %d)\n",
                   total, afw_loaded_count(), afw_quarantined_count());
        } else {
            printf("Loading %s via dlopen with a forced late lib_finish() failure (mode=%d)...\n", libpath, mode);
            afw_load_test_fail_adopt(mode == 3 ? 2 : 1);
            if (!dlo || !dla || dlo(libpath, 2, NULL) != NULL) {
                printf("FAIL: late dlopen did not fail as expected\n"); return 1;
            }
            afw_load_test_fail_adopt(0);

            if (mode == 1) {
                /* TLS module was already committed in finished layout -> quarantined, never unregistered */
                if (afw_loaded_count() != before || afw_quarantined_count() != before_q + 1 ||
                    afw_tls_static_is_finished() != 1 || afw_tls_static_count() != before_tls + 1 ||
                    afw_find_loaded(libpath) != NULL || afw_global_sym("afw_tls_worker") != NULL ||
                    dla(&info, &info) != 0) {
                    printf("FAIL: late TLS quarantine mismatch (loaded=%d quar=%d tls=%d fin=%d)\n",
                           afw_loaded_count(), afw_quarantined_count(), afw_tls_static_count(), afw_tls_static_is_finished());
                    return 1;
                }
                printf("  [ OK ] late TLS lib_finish failure quarantined cleanly (loaded: %d, quarantined: %d, tls mods: %d)\n",
                       afw_loaded_count(), afw_quarantined_count(), afw_tls_static_count());
            } else if (mode == 2) {
                /* IFUNC resolver ran (code_ran=1) before adopt failed -> quarantined */
                if (afw_loaded_count() != before || afw_quarantined_count() != before_q + 1 ||
                    afw_tls_static_is_finished() != 1 || afw_find_loaded(libpath) != NULL ||
                    afw_global_sym("afw_ifunc_call") != NULL || dla(&info, &info) != 0) {
                    printf("FAIL: late IFUNC quarantine mismatch (loaded=%d quar=%d fin=%d)\n",
                           afw_loaded_count(), afw_quarantined_count(), afw_tls_static_is_finished());
                    return 1;
                }
                printf("  [ OK ] late IFUNC lib_finish failure quarantined cleanly (loaded: %d, quarantined: %d)\n",
                       afw_loaded_count(), afw_quarantined_count());
            } else {
                /* Dependency (libdeps_base.so) ran constructors -> stays loaded in g_libs[];
                 * dependent (libdeps_user.so, with PT_TLS in closed layout) -> quarantined. */
                if (afw_loaded_count() != before + 1 || afw_quarantined_count() != before_q + 1 ||
                    afw_tls_static_is_finished() != 1 || afw_tls_static_count() != before_tls + 1 ||
                    afw_find_loaded("libdeps_base.so") == NULL || afw_global_sym("afw_base_value") == NULL ||
                    afw_find_loaded(libpath) != NULL || afw_global_sym("afw_deps_check") != NULL ||
                    dla(&info, &info) != 0) {
                    printf("FAIL: late dep-set quarantine mismatch (loaded=%d quar=%d tls=%d fin=%d)\n",
                           afw_loaded_count(), afw_quarantined_count(), afw_tls_static_count(), afw_tls_static_is_finished());
                    return 1;
                }
                printf("  [ OK ] late dep-set lib_finish failure kept base loaded and quarantined user (loaded: %d, quarantined: %d, tls mods: %d)\n",
                       afw_loaded_count(), afw_quarantined_count(), afw_tls_static_count());
            }
        }
    }
#endif

    if (exec_from) {
        penvp = build_exec_env(clean_env, env_overrides, nenv_overrides);
        if (!penvp) return 1;
        /* Set envp and progname before loading dependencies so libc.so's own
         * constructors see the same environment, program name, and AT_RANDOM
         * seed as the executable's initial stack. */
        afw_shared_globals_set_process(NULL, penvp, argv[1]);
    }

    if ((with_deps ? afw_load_with_deps(argv[1], &lib, deps, 64, &ndeps, verbose)
                   : afw_load(argv[1], &lib, verbose)) != 0) {
        printf("\nLoad failed.\n");
        free(penvp);
        return 1;
    }

    if (exec_from) {
        /* argv[0] = the executable, then everything after --exec */
        char **pargv = (char **)calloc((size_t)(argc - exec_from + 2), sizeof *pargv);
        int n = 0, k;
        if (!pargv) { free(penvp); return 1; }
        if (!lib.is_exec) {
            printf("\n%s is not an executable (no PT_INTERP)\n", argv[1]);
            free(pargv); free(penvp);
            return 1;
        }
        pargv[n++] = argv[1];
        for (k = exec_from; k < argc; k++) pargv[n++] = argv[k];
        printf("\nStarting %s at its entry point (%d argument%s)...\n", argv[1], n, n == 1 ? "" : "s");
        afw_exec(&lib, n, pargv, penvp);
        printf("could not start the executable\n");
        free(pargv); free(penvp);
        return 1;
    }
    printf("\nLoaded at %p (%zu KB)\n", (void *)lib.base, lib.size / 1024);
    printf("  relocations applied: %d\n", lib.nrelocs);
    printf("  exports:             %d\n", lib.nexports);
    printf("  imports linked:      %d (to bionic-win), %d (to other loaded libraries)\n", lib.nimports_shimmed, lib.nimports_linked);
    printf("  imports missing:     %d\n", lib.nimports_missing);
    printf("  weak imports empty:  %d\n", lib.nimports_weak_null);

    printf("  syscall sites patched: %d + %d moved (refused: %d branch, %d red zone, %d unknown)\n",
           lib.patch.sys_patched, lib.patch.sys_patched_moved, lib.patch.sys_refused_branch,
           lib.patch.sys_refused_redzone, lib.patch.sys_refused_unknown);
    printf("  fs: accesses patched:  %d (fs:[reg]: %d real, %d data); gs: %d/%d trampolined (unsupported %d)\n",
           lib.patch.fs_patched, lib.patch.fs_reg_in_func, lib.patch.fs_reg_outside,
           lib.patch.gs_trampolined, lib.patch.gs_feasible, lib.patch.gs_unsupported);

    printf("  C++ landing pads followed: %d (exception tables not decodable: %d)\n",
           lib.patch.landing_pads, lib.patch.lsda_failures);
    printf("  audit: %d unreachable look-alikes left alone, %d UNPROVEN (in %d functions with unresolved "
           "indirect jumps); outside .eh_frame: %d syscall, %d fs:\n",
           lib.patch.unreachable_ignored, lib.patch.unproven, lib.patch.funcs_undecided,
           lib.patch.sys_outside_functions, lib.patch.fs_outside_functions);
    if (lib.patch.sys_refused_redzone)
        printf("  red zone refusals: %d [rsp-N], %d [frame reg - N] beyond sub rsp\n",
               lib.patch.redzone_direct, lib.patch.redzone_via_copy);
    if (afw_load_patch_only) {
        printf("SHA256 %s: %s\n", lib.soname ? lib.soname : argv[1], lib.sha256);
        printf("ATTEST %s: %d applied, %d rejected, %d look-alikes reached only through attested entries, "
               "%d unproven left\n", lib.soname ? lib.soname : argv[1], lib.patch.attest_applied,
               lib.patch.attest_rejected, lib.patch.via_attestation, lib.patch.unproven);
        printf("GATE %s: %s\n", lib.soname ? lib.soname : argv[1],
               afw_gate_ok(&lib) ? "would RUN" : "would REFUSE");
    }
    if (afw_load_patch_only && !afw_gate_ok(&lib))
            printf("GATE reasons: unproven %d, lsda failures %d, syscall untouched %d, syscall outside %d, "
                   "fs unsupported %d, fs outside %d, gs unsupported %d, gs outside %d, fs:[reg] %d/%d, gs: %d/%d\n",
                   lib.patch.unproven, lib.patch.lsda_failures, lib.patch.sys_untouched,
                   lib.patch.sys_outside_functions, lib.patch.fs_unsupported, lib.patch.fs_outside_functions,
                   lib.patch.gs_unsupported, lib.patch.gs_outside_functions,
                   lib.patch.fs_reg_trampolined, lib.patch.fs_reg_feasible,
                   lib.patch.gs_trampolined, lib.patch.gs_feasible);
    if (afw_load_patch_only && strict) {
        int bad = lib.patch.unproven || lib.patch.lsda_failures ||
                  lib.patch.landing_pads < min_pads;
        printf("STRICT: %s (unproven %d, undecodable exception tables %d, landing pads %d, required >= %d)\n",
               bad ? "FAILED" : "PASSED", lib.patch.unproven, lib.patch.lsda_failures,
               lib.patch.landing_pads, min_pads);
        if (bad) return 1;
    }
    if (afw_load_patch_only) {
        int total = lib.patch.sys_patched + lib.patch.sys_patched_moved + lib.patch.sys_refused_branch +
                    lib.patch.sys_refused_redzone + lib.patch.sys_refused_unknown;
        printf("\nPATCH REPORT %s: %d syscall sites: %d patched (A), %d patched (B), refused %d "
               "(branch %d, red zone %d, unknown %d); fs:[disp32] %d reachable, %d patched; gs: %d feasible, %d unsupported\n",
               lib.soname ? lib.soname : argv[1], total, lib.patch.sys_patched, lib.patch.sys_patched_moved,
               total - lib.patch.sys_patched - lib.patch.sys_patched_moved, lib.patch.sys_refused_branch,
               lib.patch.sys_refused_redzone, lib.patch.sys_refused_unknown, lib.patch.fs_disp_seen,
               lib.patch.fs_patched, lib.patch.gs_feasible, lib.patch.gs_unsupported);
        {
            int q;
            printf("fs:[disp32] by kind (offset, instruction, access, count):\n");
            for (q = 0; q < lib.patch.nfs_kind; q++)
                printf("  FSKIND fs:[0x%llx] %-8s %s %d\n", (long long)lib.patch.fs_kind[q].disp,
                       afw_mnemonic_name(lib.patch.fs_kind[q].mnemonic),
                       lib.patch.fs_kind[q].write ? "WRITE" : "read ", lib.patch.fs_kind[q].count);
        }
        return 0;
    }

    if (afw_sym(&lib, "afw_add")) rc = run_m0_tests(&lib);
    if (afw_sym(&lib, "afw_sys_getpid")) rc |= run_syscall_tests(&lib);
    if (afw_sym(&lib, "afw_rz_safe")) rc |= run_redzone_tests(&lib);
    if (afw_sym(&lib, "afw_tls_worker")) rc |= run_tls_tests(&lib);
    if (afw_sym(&lib, "afw_ie_read_b")) rc |= run_ie_tests(&lib);
    if (afw_sym(&lib, "afw_art_gs_worker")) rc |= run_art_gs_tests(&lib);
    if (afw_sym(&lib, "afw_deps_check")) {
        typedef int (SYSV *dfn)(void);
        printf("\nDependency test (--with-deps):\n");
        check("imports, an imported IFUNC and TLS: 30 + 5 + 7, constructor of the dependency first",
              ((dfn)afw_sym(&lib, "afw_deps_check"))() == 42);
        check("it was linked to a library, not to bionic-win", lib.nimports_linked >= 3);
        check("it has TLS although the dependency loaded first has none", lib.tls_module >= 1);
        run_loader_api_tests(&lib);
        printf("%s\n", g_failed ? "DEPS TEST FAILED" : "DEPS TEST PASSED");
        rc |= g_failed;
    }
    if (afw_sym(&lib, "afw_real_libc_check")) {
        typedef int (SYSV *rfn)(void);
        static const char *what[] = {"snprintf", "malloc/free (scudo)", "qsort", "errno (strtol ERANGE)",
                                     "pthread_self", "getpid", "clock_gettime", "strdup",
                                     "malloc 8MB (mmap)", "printf", "strerror"};
        int bits, k;
        printf("\nReal bionic libc test (Android code calling the real libc.so):\n");
        fflush(stdout);
        bits = ((rfn)afw_sym(&lib, "afw_real_libc_check"))();
        for (k = 0; k < 11; k++) check(what[k], (bits >> k) & 1);
        printf("%s\n", g_failed ? "REAL LIBC TEST FAILED" : "REAL LIBC TEST PASSED");
        rc |= g_failed;
    }
    if (afw_sym(&lib, "afw_ifunc_call")) {
        typedef int (SYSV *ifn)(void);
        printf("\nIFUNC test (resolver runs after patching, reads the stack guard):\n");
        check("IFUNC symbol (JUMP_SLOT) returns the resolved function's value", ((ifn)afw_sym(&lib, "afw_ifunc_call"))() == 42);
        check("hidden IFUNC (IRELATIVE) returns the resolved function's value",
              ((ifn)afw_sym(&lib, "afw_ifunc_call_hidden"))() == 42);
        printf("%s\n", g_failed ? "IFUNC TEST FAILED" : "IFUNC TEST PASSED");
        rc |= g_failed;
    }
    if (call_bad_ip) {
        typedef void (*bad_fn)(void);
        volatile uintptr_t where = 0x28;   /* low, like an fs: fault address - but an EXECUTE fault */
        printf("\nCalling address 0x28 on purpose (expect a crash report, not a hang)...\n");
        ((bad_fn)where)();
        printf("ERROR: executing 0x28 did not crash\n");
        return 99;
    }
    if (call_trap) {
        typedef long (SYSV *f1)(int);
        f1 f = (f1)afw_sym(&lib, "afw_sys_branch_into_site");
        printf("\nCalling a REFUSED site on purpose (expect a clear crash report)...\n");
        if (f) f(0);
        printf("ERROR: the refused site did not trap\n");
        return 99;
    }

    afw_unload(&lib);
    return rc;
}

void afw_main_abort_diag(uintptr_t sp) {
    const char *msg = afw_shared_globals_abort_msg();
    if (msg && msg[0])
        fprintf(stderr, "[abort_msg] %s\n", msg);
    if (sp && (sp & 7) == 0) {
        const uint64_t *p = (const uint64_t *)sp;
        char where[512];
        int i, shown = 0;
        fprintf(stderr, "[abort_stack] callers:\n");
        for (i = 0; i < 256 && shown < 24; i++) {
            if (afw_describe_address((uintptr_t)p[i], where, sizeof where)) {
                fprintf(stderr, "    %s\n", where);
                shown++;
            }
        }
    }
    fflush(stderr);
}
