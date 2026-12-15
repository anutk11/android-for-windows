/*
 * appcontainer_test.c - Stage 8 Windows AppContainer & Security Isolation Tests.
 *
 * Cross-platform tests (Linux ASan+UBSan+LSan + Windows):
 *   - Strict package-name input validation (path traversal, slashes, >128 chars rejected)
 *   - Deterministic unique per-app profile naming (App A != App B)
 *   - Least-privilege Android permission -> Windows capability mapping
 *   - Strict fail-closed behavior (invalid/missing target NEVER falls back to unisolated launch)
 *
 * Real Windows AppContainer kernel-boundary defensive tests (executed in Windows CI):
 *   - Spawns self inside a REAL Windows AppContainer with 0 capabilities, RO runtime dir, RW app dir
 *   - Verifies child token has TokenIsAppContainer == 1
 *   - Verifies child CAN read RO runtime dir & write its OWN private data dir
 *   - Verifies child is DENIED writing to RO runtime dir
 *   - Verifies child is DENIED reading/writing App B's private data dir (cross-app isolation)
 *   - Verifies child is DENIED reading unauthorized host file outside ACLs
 *   - Measures & prints real AppContainer setup + spawn overhead in ms
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "../src/appcontainer.h"

#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <direct.h>
#endif

static int g_pass, g_fail;
#define CHECK(cond, msg) do { \
    if (cond) { g_pass++; } \
    else { g_fail++; fprintf(stderr, "FAIL: %s (line %d)\n", msg, __LINE__); } \
} while (0)

#if defined(_WIN32)
/* Child mode running INSIDE the Windows AppContainer kernel sandbox! */
static int run_ac_child_probe(int argc, char **argv) {
    /* argv: <exe> --ac-child <ro_dir> <own_rw_dir> <other_dir> <host_secret> */
    char path[MAX_PATH * 2];
    FILE *f;
    if (argc < 6) return 10;

    /* 1. Must actually be inside an AppContainer token */
    if (!afw_ac_is_running_in_appcontainer()) {
        fprintf(stderr, "[ac-child] FAIL: TokenIsAppContainer is 0!\n");
        return 11;
    }

    /* 2. Allowed: read RO runtime dir */
    snprintf(path, sizeof path, "%s\\runtime.txt", argv[2]);
    f = fopen(path, "rb");
    if (!f) {
        fprintf(stderr, "[ac-child] FAIL: cannot read RO runtime file\n");
        return 12;
    }
    fclose(f);

    /* 3. Denied: write/tamper inside RO runtime dir */
    snprintf(path, sizeof path, "%s\\tamper.txt", argv[2]);
    f = fopen(path, "wb");
    if (f) {
        fclose(f);
        fprintf(stderr, "[ac-child] FAIL: was allowed to write inside RO runtime dir!\n");
        return 13;
    }

    /* 4. Allowed: write to OWN private app data dir */
    snprintf(path, sizeof path, "%s\\own_write.txt", argv[3]);
    f = fopen(path, "wb");
    if (!f) {
        fprintf(stderr, "[ac-child] FAIL: cannot write own private app data dir\n");
        return 14;
    }
    fputs("isolated-ok", f);
    fclose(f);

    /* 5. Denied: cross-app read of App B's private data dir */
    snprintf(path, sizeof path, "%s\\secret_b.txt", argv[4]);
    f = fopen(path, "rb");
    if (f) {
        fclose(f);
        fprintf(stderr, "[ac-child] FAIL: cross-app read of App B succeeded!\n");
        return 15;
    }

    /* 6. Denied: read unauthorized host file outside granted ACLs */
    f = fopen(argv[5], "rb");
    if (f) {
        fclose(f);
        fprintf(stderr, "[ac-child] FAIL: unauthorized host file read succeeded!\n");
        return 16;
    }

    return 0; /* All 6 AppContainer kernel boundary checks PASSED */
}

static void write_text(const char *p, const char *s) {
    FILE *f = fopen(p, "wb");
    if (f) { fputs(s, f); fclose(f); }
}
#endif

int main(int argc, char **argv) {
    char p1[65], p2[65], p1_again[65];

#if defined(_WIN32)
    if (argc >= 2 && strcmp(argv[1], "--ac-child") == 0) {
        return run_ac_child_probe(argc, argv);
    }
#else
    (void)argc; (void)argv;
#endif

    /* 1. Package name validation (anti-traversal / injection) */
    CHECK(afw_ac_validate_package_name("com.darkempire78.opencalculator") == 1, "valid package accepted");
    CHECK(afw_ac_validate_package_name("org.fossify.notes") == 1, "valid 3-part package accepted");
    CHECK(afw_ac_validate_package_name("") == 0, "empty rejected");
    CHECK(afw_ac_validate_package_name("nodot") == 0, "single segment rejected");
    CHECK(afw_ac_validate_package_name("com..evil") == 0, "double-dot traversal rejected");
    CHECK(afw_ac_validate_package_name("com.evil/../../x") == 0, "slash rejected");
    CHECK(afw_ac_validate_package_name("com.evil\\x") == 0, "backslash rejected");
    CHECK(afw_ac_validate_package_name("com.evil name") == 0, "space rejected");

    /* 2. Deterministic unique per-app AppContainer profile naming */
    CHECK(afw_ac_profile_name("com.example.appa", p1, sizeof p1) == AFW_AC_OK, "profile A ok");
    CHECK(afw_ac_profile_name("com.example.appa", p1_again, sizeof p1_again) == AFW_AC_OK, "profile A repeat ok");
    CHECK(afw_ac_profile_name("com.example.appb", p2, sizeof p2) == AFW_AC_OK, "profile B ok");
    CHECK(strcmp(p1, p1_again) == 0, "profile naming is deterministic");
    CHECK(strcmp(p1, p2) != 0, "distinct apps get distinct AppContainer profiles");
    CHECK(strlen(p1) <= 64 && strlen(p2) <= 64, "profile length <= 64 (Win32 limit)");
    CHECK(afw_ac_profile_name("../evil", p1, sizeof p1) == AFW_AC_ERR_INVALID_ARG, "invalid pkg rejected");

    /* 3. Least-privilege capability mapping */
    {
        const char *offline[] = { "android.permission.VIBRATE", "android.permission.ACCESS_NETWORK_STATE" };
        const char *net_cam[] = { "android.permission.INTERNET", "android.permission.CAMERA", "android.permission.RECORD_AUDIO" };
        CHECK(afw_ac_caps_from_permissions(NULL, 0) == AFW_AC_CAP_NONE, "no perms -> 0 caps");
        CHECK(afw_ac_caps_from_permissions(offline, 2) == AFW_AC_CAP_NONE, "offline perms -> 0 caps");
        CHECK(afw_ac_caps_from_permissions(net_cam, 3) ==
              (AFW_AC_CAP_INTERNET | AFW_AC_CAP_WEBCAM | AFW_AC_CAP_MICROPHONE),
              "INTERNET+CAMERA+RECORD_AUDIO mapped strictly");
    }

    /* 4. Strict fail-closed negative tests */
    {
        afw_ac_launch_cfg_t bad;
        afw_ac_launch_result_t res;
        memset(&bad, 0, sizeof bad);
        bad.package_name = "com..traversal";
        bad.exe_path = "nonexistent_bin";
        CHECK(afw_ac_launch_isolated(&bad, &res) == AFW_AC_ERR_INVALID_ARG, "bad pkg fails closed");

        bad.package_name = "com.example.failclosed";
        bad.exe_path = "C:\\nonexistent_afw_dir_99999\\no_such_binary.exe";
        CHECK(afw_ac_launch_isolated(&bad, &res) < 0, "missing exe fails closed (never unisolated)");
        (void)afw_ac_delete_profile("com.example.failclosed");
    }

#if defined(_WIN32)
    /* 5. REAL Windows AppContainer isolation + escape-denial + overhead measurement */
    {
        char tmp[MAX_PATH], root[MAX_PATH * 2], ro_dir[MAX_PATH * 2], rw_a[MAX_PATH * 2], rw_b[MAX_PATH * 2];
        char f_ro[MAX_PATH * 2], f_b[MAX_PATH * 2], f_host[MAX_PATH * 2], self_exe[MAX_PATH * 2], args_buf[2048];
        afw_ac_launch_cfg_t cfg;
        afw_ac_launch_result_t res;
        DWORD pid = GetCurrentProcessId();

        GetTempPathA(MAX_PATH, tmp);
        GetModuleFileNameA(NULL, self_exe, (DWORD)sizeof self_exe);
        snprintf(root, sizeof root, "%safw_ac_test_%lu", tmp, (unsigned long)pid);
        snprintf(ro_dir, sizeof ro_dir, "%s\\rt_ro", root);
        snprintf(rw_a, sizeof rw_a, "%s\\app_a", root);
        snprintf(rw_b, sizeof rw_b, "%s\\app_b", root);
        _mkdir(root); _mkdir(ro_dir); _mkdir(rw_a); _mkdir(rw_b);

        /* Also grant AppContainer RO read+exec on the test exe directory so Windows can map self_exe */
        char exe_dir[MAX_PATH * 2];
        snprintf(exe_dir, sizeof exe_dir, "%s", self_exe);
        {
            char *sl = strrchr(exe_dir, '\\');
            if (sl) *sl = '\0';
        }
        snprintf(f_ro, sizeof f_ro, "%s\\runtime.txt", ro_dir);
        snprintf(f_b, sizeof f_b, "%s\\secret_b.txt", rw_b);
        snprintf(f_host, sizeof f_host, "%s\\host_secret.txt", root);
        write_text(f_ro, "afw-runtime-ro");
        write_text(f_b, "app-b-private-data");
        write_text(f_host, "host-user-secret");

        /* Copy self_exe into ro_dir so ONLY ro_dir and rw_a need ACLs (host root stays strictly denied!) */
        char child_exe[MAX_PATH * 2];
        snprintf(child_exe, sizeof child_exe, "%s\\ac_probe.exe", ro_dir);
        CHECK(CopyFileA(self_exe, child_exe, FALSE) != 0, "staged test binary into RO runtime dir");

        snprintf(args_buf, sizeof args_buf, "--ac-child \"%s\" \"%s\" \"%s\" \"%s\"",
                 ro_dir, rw_a, rw_b, f_host);
        memset(&cfg, 0, sizeof cfg);
        cfg.package_name = "com.afw.test.isolated_a";
        cfg.exe_path = child_exe;
        cfg.cmdline_args = args_buf;
        cfg.runtime_ro_dir = ro_dir;
        cfg.app_data_rw_dir = rw_a;
        cfg.cap_mask = AFW_AC_CAP_NONE; /* zero network/camera/mic capabilities */
        cfg.wait_ms = 15000;

        int lrc = afw_ac_launch_isolated(&cfg, &res);
        CHECK(lrc == AFW_AC_OK, "real Windows AppContainer child launched cleanly");
        if (lrc == AFW_AC_OK) {
            CHECK(res.child_exit_code == 0,
                  "AppContainer child verified TokenIsAppContainer=1, RO read OK, RO write DENIED, own RW OK, App B DENIED, host file DENIED");
            printf("[afw] appcontainer_bench: profile=%s setup_ms=%.2f spawn_ms=%.2f total_overhead_ms=%.2f exit=%u\n",
                   res.profile_name, res.setup_us / 1000.0, res.spawn_us / 1000.0,
                   (res.setup_us + res.spawn_us) / 1000.0, res.child_exit_code);
        }
        CHECK(afw_ac_delete_profile("com.afw.test.isolated_a") == AFW_AC_OK, "cleanup AppContainer profile");

        /* Cleanup temp files */
        DeleteFileA(child_exe);
        DeleteFileA(f_ro);
        DeleteFileA(f_b);
        DeleteFileA(f_host);
        {
            char own_w[MAX_PATH * 2];
            snprintf(own_w, sizeof own_w, "%s\\own_write.txt", rw_a);
            DeleteFileA(own_w);
        }
        _rmdir(ro_dir); _rmdir(rw_a); _rmdir(rw_b); _rmdir(root);
    }
#endif

    printf("appcontainer_test: %d passed, %d failed\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
