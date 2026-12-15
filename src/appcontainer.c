/*
 * appcontainer.c - Stage 8 Real Windows AppContainer & Security Isolation.
 *
 * Independent implementation built directly on official Microsoft Win32 APIs:
 *   - CreateAppContainerProfile / DeriveAppContainerSidFromAppContainerName / DeleteAppContainerProfile
 *   - GetNamedSecurityInfoW / SetEntriesInAclW / SetNamedSecurityInfoW
 *   - CreateWellKnownSid / DeriveCapabilitySidsFromName
 *   - InitializeProcThreadAttributeList / UpdateProcThreadAttribute(PROC_THREAD_ATTRIBUTE_SECURITY_CAPABILITIES)
 *   - CreateProcessW(..., EXTENDED_STARTUPINFO_PRESENT, ...)
 *
 * Security invariants:
 *   1. Strict fail-closed: ANY failure in profile creation, SID derivation, ACL scoping,
 *      capability setup, or CreateProcessW aborts and NEVER spawns an unisolated process.
 *   2. Per-app unique SID derived from validated package name (prevents cross-app file access).
 *   3. Runtime directory receives READ+EXECUTE only; private app data dir receives RW for that
 *      app's SID only; host user files outside those ACLs are blocked by the Windows kernel.
 */
#include "appcontainer.h"
#include "sha256.h"
#include "startup_prof.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

int afw_ac_validate_package_name(const char *pkg) {
    size_t i, n;
    int has_dot = 0;
    if (!pkg || !pkg[0]) return 0;
    n = strlen(pkg);
    if (n < 3 || n > 128) return 0;
    if (pkg[0] == '.' || pkg[n - 1] == '.') return 0;
    for (i = 0; i < n; i++) {
        unsigned char c = (unsigned char)pkg[i];
        if (c == '.') {
            if (i > 0 && pkg[i - 1] == '.') return 0; /* rejects ".." traversal */
            has_dot = 1;
            continue;
        }
        if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
              (c >= '0' && c <= '9') || c == '_')) {
            return 0;
        }
    }
    return has_dot;
}

int afw_ac_profile_name(const char *package_name, char *out, size_t out_cap) {
    uint8_t digest[32];
    char prefix[25];
    size_t i, j = 0;
    if (!afw_ac_validate_package_name(package_name) || !out || out_cap < 65) {
        return AFW_AC_ERR_INVALID_ARG;
    }
    afw_sha256(package_name, strlen(package_name), digest);
    for (i = 0; package_name[i] && j < 24; i++) {
        char c = package_name[i];
        prefix[j++] = (c == '_') ? '-' : c;
    }
    prefix[j] = '\0';
    snprintf(out, out_cap, "AFW.App.%s.%02x%02x%02x%02x%02x%02x%02x%02x",
             prefix,
             digest[0], digest[1], digest[2], digest[3],
             digest[4], digest[5], digest[6], digest[7]);
    return AFW_AC_OK;
}

uint32_t afw_ac_caps_from_permissions(const char *const *perms, size_t nperms) {
    uint32_t mask = AFW_AC_CAP_NONE;
    size_t i;
    if (!perms) return mask;
    for (i = 0; i < nperms; i++) {
        const char *p = perms[i];
        if (!p) continue;
        if (strcmp(p, "android.permission.INTERNET") == 0) {
            mask |= AFW_AC_CAP_INTERNET;
        } else if (strcmp(p, "android.permission.NEARBY_WIFI_DEVICES") == 0) {
            mask |= AFW_AC_CAP_PRIVATE_NET;
        } else if (strcmp(p, "android.permission.CAMERA") == 0) {
            mask |= AFW_AC_CAP_WEBCAM;
        } else if (strcmp(p, "android.permission.RECORD_AUDIO") == 0) {
            mask |= AFW_AC_CAP_MICROPHONE;
        }
    }
    return mask;
}

#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <aclapi.h>
#include <sddl.h>
#ifdef _MSC_VER
#pragma comment(lib, "advapi32.lib")
#endif

typedef HRESULT (WINAPI *pfnCreateAppContainerProfile)(
    PCWSTR, PCWSTR, PCWSTR, PSID_AND_ATTRIBUTES, DWORD, PSID *);
typedef HRESULT (WINAPI *pfnDeleteAppContainerProfile)(PCWSTR);
typedef HRESULT (WINAPI *pfnDeriveAppContainerSidFromAppContainerName)(PCWSTR, PSID *);
typedef BOOL (WINAPI *pfnDeriveCapabilitySidsFromName)(
    LPCWSTR, PSID **, DWORD *, PSID **, DWORD *);

static int utf8_to_wide(const char *src, wchar_t *dst, int dst_cap) {
    int n;
    if (!src || !dst || dst_cap <= 0) return 0;
    n = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, src, -1, dst, dst_cap);
    return n > 0;
}

int afw_ac_is_running_in_appcontainer(void) {
    HANDLE tok = NULL;
    DWORD is_ac = 0, ret_len = 0;
    if (!OpenProcessToken(GetCurrentProcess(), TOKEN_QUERY, &tok)) return 0;
    BOOL ok = GetTokenInformation(tok, TokenIsAppContainer, &is_ac, sizeof is_ac, &ret_len);
    CloseHandle(tok);
    return (ok && is_ac != 0) ? 1 : 0;
}

static int apply_dir_acl(const char *path_utf8, PSID sid, int writable) {
    wchar_t wpath[MAX_PATH * 2];
    PACL old_dacl = NULL, new_dacl = NULL;
    PSECURITY_DESCRIPTOR sd = NULL;
    EXPLICIT_ACCESSW ea;
    DWORD err;

    if (!path_utf8 || !path_utf8[0] || !sid) return AFW_AC_ERR_INVALID_ARG;
    if (!utf8_to_wide(path_utf8, wpath, (int)(sizeof wpath / sizeof wpath[0])))
        return AFW_AC_ERR_INVALID_ARG;

    err = GetNamedSecurityInfoW(wpath, SE_FILE_OBJECT, DACL_SECURITY_INFORMATION,
                                NULL, NULL, &old_dacl, NULL, &sd);
    if (err != ERROR_SUCCESS) return AFW_AC_ERR_ACL_FAIL;

    memset(&ea, 0, sizeof ea);
    ea.grfAccessPermissions = writable ? FILE_ALL_ACCESS : (FILE_GENERIC_READ | FILE_GENERIC_EXECUTE);
    ea.grfAccessMode = GRANT_ACCESS;
    ea.grfInheritance = SUB_CONTAINERS_AND_OBJECTS_INHERIT;
    ea.Trustee.TrusteeForm = TRUSTEE_IS_SID;
    ea.Trustee.TrusteeType = TRUSTEE_IS_WELL_KNOWN_GROUP;
    ea.Trustee.ptstrName = (LPWSTR)sid;

    err = SetEntriesInAclW(1, &ea, old_dacl, &new_dacl);
    if (err != ERROR_SUCCESS) {
        if (sd) LocalFree(sd);
        return AFW_AC_ERR_ACL_FAIL;
    }

    err = SetNamedSecurityInfoW(wpath, SE_FILE_OBJECT, DACL_SECURITY_INFORMATION,
                                NULL, NULL, new_dacl, NULL);
    if (new_dacl) LocalFree(new_dacl);
    if (sd) LocalFree(sd);
    return (err == ERROR_SUCCESS) ? AFW_AC_OK : AFW_AC_ERR_ACL_FAIL;
}

static int add_wellknown_cap(WELL_KNOWN_SID_TYPE sid_type,
                             SID_AND_ATTRIBUTES *caps, DWORD *ncaps, DWORD max_caps) {
    DWORD cb = SECURITY_MAX_SID_SIZE;
    PSID s;
    if (*ncaps >= max_caps) return AFW_AC_ERR_CAP_FAIL;
    s = (PSID)LocalAlloc(LPTR, cb);
    if (!s) return AFW_AC_ERR_CAP_FAIL;
    if (!CreateWellKnownSid(sid_type, NULL, s, &cb)) {
        LocalFree(s);
        return AFW_AC_ERR_CAP_FAIL;
    }
    caps[*ncaps].Sid = s;
    caps[*ncaps].Attributes = SE_GROUP_ENABLED;
    (*ncaps)++;
    return AFW_AC_OK;
}

static int add_named_cap(pfnDeriveCapabilitySidsFromName derive_fn, LPCWSTR cap_name,
                         SID_AND_ATTRIBUTES *caps, DWORD *ncaps, DWORD max_caps) {
    PSID *groups = NULL, *cap_sids = NULL;
    DWORD ng = 0, nc = 0, i;
    int rc = AFW_AC_ERR_CAP_FAIL;
    if (!derive_fn || *ncaps >= max_caps) return AFW_AC_ERR_CAP_FAIL;
    if (!derive_fn(cap_name, &groups, &ng, &cap_sids, &nc)) return AFW_AC_ERR_CAP_FAIL;
    if (nc > 0 && cap_sids && cap_sids[0]) {
        DWORD sz = GetLengthSid(cap_sids[0]);
        PSID dup = (PSID)LocalAlloc(LPTR, sz);
        if (dup && CopySid(sz, dup, cap_sids[0])) {
            caps[*ncaps].Sid = dup;
            caps[*ncaps].Attributes = SE_GROUP_ENABLED;
            (*ncaps)++;
            rc = AFW_AC_OK;
        } else if (dup) {
            LocalFree(dup);
        }
    }
    for (i = 0; i < ng; i++) LocalFree(groups[i]);
    for (i = 0; i < nc; i++) LocalFree(cap_sids[i]);
    if (groups) LocalFree(groups);
    if (cap_sids) LocalFree(cap_sids);
    return rc;
}

int afw_ac_delete_profile(const char *package_name) {
    char pname[65];
    wchar_t wpname[65];
    HMODULE h_ue;
    pfnDeleteAppContainerProfile fn_del;
    HRESULT hr;

    if (afw_ac_profile_name(package_name, pname, sizeof pname) != AFW_AC_OK)
        return AFW_AC_ERR_INVALID_ARG;
    if (!utf8_to_wide(pname, wpname, 65)) return AFW_AC_ERR_INVALID_ARG;

    h_ue = LoadLibraryW(L"userenv.dll");
    if (!h_ue) return AFW_AC_ERR_UNSUPPORTED;
    fn_del = (pfnDeleteAppContainerProfile)GetProcAddress(h_ue, "DeleteAppContainerProfile");
    if (!fn_del) { FreeLibrary(h_ue); return AFW_AC_ERR_UNSUPPORTED; }
    hr = fn_del(wpname);
    FreeLibrary(h_ue);
    return (SUCCEEDED(hr) || hr == HRESULT_FROM_WIN32(ERROR_NOT_FOUND)) ? AFW_AC_OK : AFW_AC_ERR_PROFILE_FAIL;
}

int afw_ac_launch_isolated(const afw_ac_launch_cfg_t *cfg, afw_ac_launch_result_t *res_out) {
    char pname[65];
    wchar_t wpname[65], wexe[MAX_PATH * 2], wcmd[4096];
    HMODULE h_ue = NULL, h_kb = NULL;
    pfnCreateAppContainerProfile fn_create = NULL;
    pfnDeriveAppContainerSidFromAppContainerName fn_derive = NULL;
    pfnDeriveCapabilitySidsFromName fn_cap = NULL;
    PSID app_sid = NULL;
    SID_AND_ATTRIBUTES caps[8];
    DWORD ncaps = 0, i;
    SECURITY_CAPABILITIES sc;
    STARTUPINFOEXW si;
    PROCESS_INFORMATION pi;
    SIZE_T attr_sz = 0;
    LPPROC_THREAD_ATTRIBUTE_LIST attr_list = NULL;
    uint64_t t0, t1, t2;
    int rc = AFW_AC_ERR_LAUNCH_FAIL;

    if (!cfg || !cfg->exe_path || !cfg->exe_path[0]) return AFW_AC_ERR_INVALID_ARG;
    if (afw_ac_profile_name(cfg->package_name, pname, sizeof pname) != AFW_AC_OK)
        return AFW_AC_ERR_INVALID_ARG;
    if (res_out) memset(res_out, 0, sizeof *res_out);

    t0 = afw_prof_now_us();
    if (!utf8_to_wide(pname, wpname, 65) ||
        !utf8_to_wide(cfg->exe_path, wexe, (int)(sizeof wexe / sizeof wexe[0]))) {
        return AFW_AC_ERR_INVALID_ARG;
    }
    if (cfg->cmdline_args && cfg->cmdline_args[0]) {
        wchar_t wargs[3072];
        if (!utf8_to_wide(cfg->cmdline_args, wargs, (int)(sizeof wargs / sizeof wargs[0])))
            return AFW_AC_ERR_INVALID_ARG;
        _snwprintf(wcmd, sizeof wcmd / sizeof wcmd[0], L"\"%ls\" %ls", wexe, wargs);
        wcmd[(sizeof wcmd / sizeof wcmd[0]) - 1] = L'\0';
    } else {
        _snwprintf(wcmd, sizeof wcmd / sizeof wcmd[0], L"\"%ls\"", wexe);
        wcmd[(sizeof wcmd / sizeof wcmd[0]) - 1] = L'\0';
    }

    h_ue = LoadLibraryW(L"userenv.dll");
    if (!h_ue) return AFW_AC_ERR_UNSUPPORTED;
    fn_create = (pfnCreateAppContainerProfile)GetProcAddress(h_ue, "CreateAppContainerProfile");
    fn_derive = (pfnDeriveAppContainerSidFromAppContainerName)GetProcAddress(h_ue, "DeriveAppContainerSidFromAppContainerName");
    if (!fn_create || !fn_derive) { rc = AFW_AC_ERR_UNSUPPORTED; goto cleanup; }

    {
        HRESULT hr = fn_create(wpname, wpname, L"Android for Windows Isolated AppContainer", NULL, 0, &app_sid);
        if (hr == HRESULT_FROM_WIN32(ERROR_ALREADY_EXISTS)) {
            hr = fn_derive(wpname, &app_sid);
        }
        if (FAILED(hr) || !app_sid) {
            rc = AFW_AC_ERR_PROFILE_FAIL;
            goto cleanup;
        }
    }

    /* Apply least-privilege filesystem ACLs: RO runtime dir, RW private app dir only */
    if (cfg->runtime_ro_dir && cfg->runtime_ro_dir[0]) {
        if (apply_dir_acl(cfg->runtime_ro_dir, app_sid, 0) != AFW_AC_OK) {
            rc = AFW_AC_ERR_ACL_FAIL;
            goto cleanup;
        }
    }
    if (cfg->app_data_rw_dir && cfg->app_data_rw_dir[0]) {
        if (apply_dir_acl(cfg->app_data_rw_dir, app_sid, 1) != AFW_AC_OK) {
            rc = AFW_AC_ERR_ACL_FAIL;
            goto cleanup;
        }
    }

    /* Build minimal capability list (0 capabilities by default for offline apps) */
    memset(caps, 0, sizeof caps);
    if (cfg->cap_mask & AFW_AC_CAP_INTERNET) {
        if (add_wellknown_cap(WinCapabilityInternetClientSid, caps, &ncaps, 8) != AFW_AC_OK) {
            rc = AFW_AC_ERR_CAP_FAIL; goto cleanup;
        }
    }
    if (cfg->cap_mask & AFW_AC_CAP_PRIVATE_NET) {
        if (add_wellknown_cap(WinCapabilityPrivateNetworkClientServerSid, caps, &ncaps, 8) != AFW_AC_OK) {
            rc = AFW_AC_ERR_CAP_FAIL; goto cleanup;
        }
    }
    if (cfg->cap_mask & (AFW_AC_CAP_WEBCAM | AFW_AC_CAP_MICROPHONE)) {
        h_kb = LoadLibraryW(L"kernelbase.dll");
        if (h_kb) fn_cap = (pfnDeriveCapabilitySidsFromName)GetProcAddress(h_kb, "DeriveCapabilitySidsFromName");
        if (cfg->cap_mask & AFW_AC_CAP_WEBCAM) {
            if (add_named_cap(fn_cap, L"webcam", caps, &ncaps, 8) != AFW_AC_OK) {
                rc = AFW_AC_ERR_CAP_FAIL; goto cleanup;
            }
        }
        if (cfg->cap_mask & AFW_AC_CAP_MICROPHONE) {
            if (add_named_cap(fn_cap, L"microphone", caps, &ncaps, 8) != AFW_AC_OK) {
                rc = AFW_AC_ERR_CAP_FAIL; goto cleanup;
            }
        }
    }

    memset(&sc, 0, sizeof sc);
    sc.AppContainerSid = app_sid;
    sc.Capabilities = ncaps > 0 ? caps : NULL;
    sc.CapabilityCount = ncaps;

    InitializeProcThreadAttributeList(NULL, 1, 0, &attr_sz);
    attr_list = (LPPROC_THREAD_ATTRIBUTE_LIST)HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, attr_sz);
    if (!attr_list ||
        !InitializeProcThreadAttributeList(attr_list, 1, 0, &attr_sz) ||
        !UpdateProcThreadAttribute(attr_list, 0, PROC_THREAD_ATTRIBUTE_SECURITY_CAPABILITIES,
                                   &sc, sizeof sc, NULL, NULL)) {
        rc = AFW_AC_ERR_LAUNCH_FAIL;
        goto cleanup;
    }

    memset(&si, 0, sizeof si);
    si.StartupInfo.cb = sizeof si;
    si.lpAttributeList = attr_list;
    memset(&pi, 0, sizeof pi);

    t1 = afw_prof_now_us();
    /* Strict fail-closed: ONLY CreateProcessW with EXTENDED_STARTUPINFO_PRESENT (AppContainer).
     * Never retry without security capabilities if this fails. */
    if (!CreateProcessW(wexe, wcmd, NULL, NULL, FALSE,
                        EXTENDED_STARTUPINFO_PRESENT, NULL, NULL,
                        &si.StartupInfo, &pi)) {
        rc = AFW_AC_ERR_LAUNCH_FAIL;
        goto cleanup;
    }
    t2 = afw_prof_now_us();

    if (res_out) {
        res_out->child_pid = (uint32_t)pi.dwProcessId;
        res_out->setup_us = t1 - t0;
        res_out->spawn_us = t2 - t1;
        snprintf(res_out->profile_name, sizeof res_out->profile_name, "%s", pname);
    }
    if (cfg->wait_ms > 0) {
        DWORD wr = WaitForSingleObject(pi.hProcess, (DWORD)cfg->wait_ms);
        DWORD ec = 255;
        if (wr == WAIT_OBJECT_0) {
            GetExitCodeProcess(pi.hProcess, &ec);
        } else {
            TerminateProcess(pi.hProcess, 124);
            ec = 124;
        }
        if (res_out) res_out->child_exit_code = (uint32_t)ec;
    }
    CloseHandle(pi.hThread);
    CloseHandle(pi.hProcess);
    rc = AFW_AC_OK;

cleanup:
    if (attr_list) {
        DeleteProcThreadAttributeList(attr_list);
        HeapFree(GetProcessHeap(), 0, attr_list);
    }
    for (i = 0; i < ncaps; i++) {
        if (caps[i].Sid) LocalFree(caps[i].Sid);
    }
    if (app_sid) FreeSid(app_sid);
    if (h_kb) FreeLibrary(h_kb);
    if (h_ue) FreeLibrary(h_ue);
    return rc;
}

#else /* Non-Windows host: strict fail-closed (never silently launch unisolated!) */

int afw_ac_is_running_in_appcontainer(void) { return 0; }

int afw_ac_launch_isolated(const afw_ac_launch_cfg_t *cfg, afw_ac_launch_result_t *res_out) {
    char pname[65];
    if (!cfg || !cfg->exe_path || !cfg->exe_path[0]) return AFW_AC_ERR_INVALID_ARG;
    if (afw_ac_profile_name(cfg->package_name, pname, sizeof pname) != AFW_AC_OK)
        return AFW_AC_ERR_INVALID_ARG;
    if (res_out) memset(res_out, 0, sizeof *res_out);
    return AFW_AC_ERR_UNSUPPORTED; /* Fail-closed: never fall back to unisolated spawn */
}

int afw_ac_delete_profile(const char *package_name) {
    char pname[65];
    if (afw_ac_profile_name(package_name, pname, sizeof pname) != AFW_AC_OK)
        return AFW_AC_ERR_INVALID_ARG;
    return AFW_AC_ERR_UNSUPPORTED;
}

#endif
