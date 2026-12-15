#ifndef AFW_APPCONTAINER_H
#define AFW_APPCONTAINER_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Stage 8 AppContainer & Security Isolation status codes (strict fail-closed). */
typedef enum {
    AFW_AC_OK                = 0,
    AFW_AC_ERR_INVALID_ARG   = -1,
    AFW_AC_ERR_UNSUPPORTED   = -2,
    AFW_AC_ERR_PROFILE_FAIL  = -3,
    AFW_AC_ERR_ACL_FAIL      = -4,
    AFW_AC_ERR_CAP_FAIL      = -5,
    AFW_AC_ERR_LAUNCH_FAIL   = -6
} afw_ac_status_t;

/* Least-privilege capability bitmask mapped from granted Android permissions. */
#define AFW_AC_CAP_NONE         0u
#define AFW_AC_CAP_INTERNET     (1u << 0)  /* internetClient */
#define AFW_AC_CAP_PRIVATE_NET  (1u << 1)  /* privateNetworkClientServer */
#define AFW_AC_CAP_WEBCAM       (1u << 2)  /* webcam */
#define AFW_AC_CAP_MICROPHONE   (1u << 3)  /* microphone */

typedef struct {
    const char *package_name;      /* Android package name (validated, no traversal) */
    const char *exe_path;          /* Executable to launch inside AppContainer */
    const char *cmdline_args;      /* Optional command-line arguments */
    const char *runtime_ro_dir;    /* Optional runtime directory granted READ+EXEC only */
    const char *app_data_rw_dir;   /* Optional private app data dir granted RW to this app SID only */
    uint32_t    cap_mask;          /* AFW_AC_CAP_* bitmask (0 = zero capabilities) */
    int         wait_ms;           /* >0: wait for child exit up to wait_ms; 0: return immediately */
} afw_ac_launch_cfg_t;

typedef struct {
    uint32_t child_pid;
    uint32_t child_exit_code;
    uint64_t setup_us;             /* Profile + SID + ACL setup overhead */
    uint64_t spawn_us;             /* CreateProcessW(EXTENDED_STARTUPINFO_PRESENT) overhead */
    char     profile_name[65];
} afw_ac_launch_result_t;

/* Validate an Android package name (rejects path traversal, slashes, control chars, >128 chars). */
int afw_ac_validate_package_name(const char *pkg);

/* Derive deterministic per-app AppContainer profile name ("AFW.App.<prefix>.<16hex>", <=64 chars). */
int afw_ac_profile_name(const char *package_name, char *out, size_t out_cap);

/* Map granted Android permission strings to minimal Windows AppContainer capability bitmask. */
uint32_t afw_ac_caps_from_permissions(const char *const *perms, size_t nperms);

/* Returns 1 if the current process token is running inside a Windows AppContainer, 0 otherwise. */
int afw_ac_is_running_in_appcontainer(void);

/* Launch a child process strictly inside a per-app Windows AppContainer.
 * FAIL-CLOSED: on any error (or on non-Windows), returns negative afw_ac_status_t and
 * NEVER silently falls back to unisolated execution. */
int afw_ac_launch_isolated(const afw_ac_launch_cfg_t *cfg, afw_ac_launch_result_t *res_out);

/* Delete a per-app AppContainer profile (cleanup on uninstall or after unit tests). */
int afw_ac_delete_profile(const char *package_name);

#ifdef __cplusplus
}
#endif

#endif /* AFW_APPCONTAINER_H */
