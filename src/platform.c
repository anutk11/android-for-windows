/*
 * platform.c - Memory management for Windows (VirtualAlloc) and Linux (mmap).
 */
#if !defined(_WIN32) && !defined(_GNU_SOURCE)
#define _GNU_SOURCE
#endif
#include "platform.h"

#if defined(_WIN32)
#define _CRT_RAND_S        /* rand_s: the OS's cryptographic generator */
#endif
#include <stdio.h>
#include <stdlib.h>
#include <string.h>


/* ---- Virtual ASCII mount table (maps pure-ASCII guest paths to real UTF-8 host paths) ----
 * Android 14's libbase.so is compiled with UBSan implicit-conversion checks that abort
 * inside std::basic_stringbuf<char>::overflow() when formatting non-ASCII UTF-8 paths
 * (e.g. Hebrew/Arabic/CJK Windows usernames like C:\Users\שלום\...).
 * Mounting host directories under pure-ASCII virtual prefixes (/__afw_rt__, /__afw_fw__,
 * /__afw_apk__) ensures ART/libbase never sees bytes >= 0x80 while every host syscall
 * transparently resolves back to the real UTF-8 / UTF-16 host path. */
#define AFW_MAX_MOUNTS 16
typedef struct {
    char  *prefix;
    size_t prefix_len;
    char  *target;
    size_t target_len;
} afw_mount_entry;

static afw_mount_entry g_mounts[AFW_MAX_MOUNTS];
static int g_nmounts = 0;

int afw_os_mount_add(const char *guest_prefix, const char *host_target) {
    size_t plen, tlen;
    char *p, *t;
    if (!guest_prefix || !guest_prefix[0] || !host_target || !host_target[0]) return -1;
    if (g_nmounts >= AFW_MAX_MOUNTS) return -1;
    plen = strlen(guest_prefix);
    while (plen > 1 && guest_prefix[plen - 1] == '/') plen--;
    tlen = strlen(host_target);
    while (tlen > 1 && (host_target[tlen - 1] == '/' || host_target[tlen - 1] == '\\')) {
        /* Preserve Windows drive root like "C:\" or "C:/" */
        if (tlen == 3 && host_target[1] == ':') break;
        tlen--;
    }
    p = (char *)malloc(plen + 1);
    t = (char *)malloc(tlen + 1);
    if (!p || !t) { free(p); free(t); return -1; }
    memcpy(p, guest_prefix, plen); p[plen] = '\0';
    memcpy(t, host_target, tlen);  t[tlen] = '\0';
    g_mounts[g_nmounts].prefix = p;
    g_mounts[g_nmounts].prefix_len = plen;
    g_mounts[g_nmounts].target = t;
    g_mounts[g_nmounts].target_len = tlen;
    g_nmounts++;
    return 0;
}

static const char *afw_os_resolve_mount(const char *path, char *sbuf, size_t scap, char **heap) {
    int i, best = -1;
    size_t best_len = 0, rest_len, total;
    char *dst;
    *heap = NULL;
    if (!path || g_nmounts == 0) return path;
    for (i = 0; i < g_nmounts; i++) {
        size_t plen = g_mounts[i].prefix_len;
        if (plen > best_len &&
            strncmp(path, g_mounts[i].prefix, plen) == 0 &&
            (path[plen] == '\0' || path[plen] == '/')) {
            best = i;
            best_len = plen;
        }
    }
    if (best < 0) return path;
    rest_len = strlen(path + best_len);
    total = g_mounts[best].target_len + rest_len + 1;
    if (total <= scap) {
        dst = sbuf;
    } else {
        dst = (char *)malloc(total);
        if (!dst) return path;
        *heap = dst;
    }
    memcpy(dst, g_mounts[best].target, g_mounts[best].target_len);
    memcpy(dst + g_mounts[best].target_len, path + best_len, rest_len + 1);
    return dst;
}

#if defined(_WIN32)
#ifndef _WIN32_WINNT
#define _WIN32_WINNT 0x0A00
#endif
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <winioctl.h>
#include <malloc.h>
#include <wchar.h>
#pragma comment(lib, "synchronization.lib")
#pragma comment(lib, "user32.lib")

/* Process-lifetime auto-reset event: one UI consumer, many producers. An
 * early signal remains pending across the Java queue-check/wait boundary. */
static INIT_ONCE g_ui_wake_once = INIT_ONCE_STATIC_INIT;
static HANDLE g_ui_wake_event;
static BOOL CALLBACK ui_wake_init(PINIT_ONCE once, PVOID parameter, PVOID *context) {
    (void)once; (void)parameter; (void)context;
    HANDLE event = CreateEventW(NULL, FALSE, FALSE, NULL);
    if (!event) return FALSE;
    g_ui_wake_event = event;
    return TRUE;
}
static int ui_wake_ready(void) {
    return InitOnceExecuteOnce(&g_ui_wake_once, ui_wake_init, NULL, NULL) != 0;
}
SYSV int32_t afw_os_ui_wake(void) {
    return ui_wake_ready() && SetEvent(g_ui_wake_event) ? 0 : -1;
}
SYSV int32_t afw_os_ui_wait(int32_t timeout_ms, int32_t window_messages) {
    DWORD rc, timeout;
    if (timeout_ms < -1 || (window_messages != 0 && window_messages != 1)) return -1;
    if (!ui_wake_ready()) return -1;
    timeout = timeout_ms < 0 ? INFINITE : (DWORD)timeout_ms;
    if (window_messages)
        rc = MsgWaitForMultipleObjectsEx(1, &g_ui_wake_event, timeout,
                                         QS_ALLINPUT, MWMO_INPUTAVAILABLE);
    else
        rc = WaitForSingleObject(g_ui_wake_event, timeout);
    if (rc == WAIT_OBJECT_0) return 1;
    if (window_messages && rc == WAIT_OBJECT_0 + 1) return 2;
    if (rc == WAIT_TIMEOUT) return 0;
    return -1;
}
SYSV int64_t afw_os_process_cpu_ns(void) {
    FILETIME created, exited, kernel, user;
    ULARGE_INTEGER k, u;
    if (!GetProcessTimes(GetCurrentProcess(), &created, &exited, &kernel, &user)) return -1;
    k.LowPart = kernel.dwLowDateTime; k.HighPart = kernel.dwHighDateTime;
    u.LowPart = user.dwLowDateTime; u.HighPart = user.dwHighDateTime;
    if (k.QuadPart > UINT64_MAX - u.QuadPart ||
        k.QuadPart + u.QuadPart > (uint64_t)INT64_MAX / 100u) return -1;
    return (int64_t)((k.QuadPart + u.QuadPart) * 100u);
}

#ifndef CREATE_WAITABLE_TIMER_HIGH_RESOLUTION
#define CREATE_WAITABLE_TIMER_HIGH_RESOLUTION 0x00000002
#endif

SYSV int32_t afw_os_wait_ns(int64_t ns) {
    HANDLE timer;
    LARGE_INTEGER due;
    int32_t rc = 0;
    if (ns < 0 || ns > INT64_C(1000000000)) return -1;
    if (ns == 0) return 0;
    timer = CreateWaitableTimerExW(NULL, NULL, CREATE_WAITABLE_TIMER_HIGH_RESOLUTION,
                                  TIMER_MODIFY_STATE | SYNCHRONIZE);
    if (!timer) {
        DWORD err = GetLastError();
        if (err != ERROR_INVALID_PARAMETER && err != ERROR_NOT_SUPPORTED) return -1;
        timer = CreateWaitableTimerExW(NULL, NULL, 0, TIMER_MODIFY_STATE | SYNCHRONIZE);
        if (!timer) return -1;
        rc = 1;
    }
    /* Negative due time is relative, in 100ns units. Round up, never down.
     * Bounds above ensure this conversion and negation cannot overflow. */
    due.QuadPart = -(ns / 100 + (ns % 100 != 0));
    if (!SetWaitableTimer(timer, &due, 0, NULL, NULL, FALSE) ||
        WaitForSingleObject(timer, INFINITE) != WAIT_OBJECT_0) rc = -1;
    if (!CloseHandle(timer)) rc = -1;
    return rc;
}

int afw_check_security(void) {
    PROCESS_MITIGATION_DYNAMIC_CODE_POLICY dyn = {0};
    PROCESS_MITIGATION_CONTROL_FLOW_GUARD_POLICY cfg = {0};
    int ok = 1;
    if (GetProcessMitigationPolicy(GetCurrentProcess(), ProcessDynamicCodePolicy, &dyn, sizeof dyn) &&
        dyn.ProhibitDynamicCode) {
        fprintf(stderr,
                "error: Arbitrary Code Guard (ACG) is enabled for this program.\n"
                "       Android code must be loaded into memory and patched, which ACG forbids.\n"
                "       Check Windows Security > App & browser control > Exploit protection,\n"
                "       or your organization's policy for afw-loader.exe.\n");
        ok = 0;
    }
    if (GetProcessMitigationPolicy(GetCurrentProcess(), ProcessControlFlowGuardPolicy, &cfg, sizeof cfg) &&
        cfg.EnableControlFlowGuard)
        fprintf(stderr, "warning: Control Flow Guard is on; calls into Android code may be blocked\n");
    return ok ? 0 : -1;
}

void *afw_mem_alloc(size_t size) {
    return VirtualAlloc(NULL, size, MEM_RESERVE | MEM_COMMIT, PAGE_READWRITE);
}

void afw_mem_free(void *addr, size_t size) {
    (void)size;
    if (addr) VirtualFree(addr, 0, MEM_RELEASE);
}

int afw_mem_protect(void *addr, size_t size, int prot) {
    DWORD p, old;
    int x = prot & AFW_PROT_X, w = prot & AFW_PROT_W, r = prot & AFW_PROT_R;
    if (x && w)      p = PAGE_EXECUTE_READWRITE;
    else if (x)      p = PAGE_EXECUTE_READ;
    else if (w)      p = PAGE_READWRITE;
    else if (r)      p = PAGE_READONLY;
    else             p = PAGE_NOACCESS;
    return VirtualProtect(addr, size, p, &old) ? 0 : -1;
}

void afw_flush_icache(void *addr, size_t size) {
    FlushInstructionCache(GetCurrentProcess(), addr, size);
}

int afw_random_bytes(void *buf, size_t n) {
    unsigned char *b = (unsigned char *)buf;
    while (n) {
        unsigned int v;
        size_t k = n < sizeof v ? n : sizeof v;
        if (rand_s(&v) != 0) return -1;
        memcpy(b, &v, k); b += k; n -= k;
    }
    return 0;
}

/* ---- Windows OS file primitives & locks (Rule 8: Win32 stays here) ---- */
static SRWLOCK g_fd_srw = SRWLOCK_INIT;
void afw_fd_lock(void)   { AcquireSRWLockExclusive(&g_fd_srw); }
void afw_fd_unlock(void) { ReleaseSRWLockExclusive(&g_fd_srw); }

static SRWLOCK g_sqlite_srw = SRWLOCK_INIT;
void afw_sqlite_lock(void)   { AcquireSRWLockExclusive(&g_sqlite_srw); }
void afw_sqlite_unlock(void) { ReleaseSRWLockExclusive(&g_sqlite_srw); }

static SRWLOCK g_libs_srw = SRWLOCK_INIT;
void afw_libs_rdlock(void)   { AcquireSRWLockShared(&g_libs_srw); }
void afw_libs_rdunlock(void) { ReleaseSRWLockShared(&g_libs_srw); }
void afw_libs_wrlock(void)   { AcquireSRWLockExclusive(&g_libs_srw); }
void afw_libs_wrunlock(void) { ReleaseSRWLockExclusive(&g_libs_srw); }

static INIT_ONCE g_dlopen_once = INIT_ONCE_STATIC_INIT;
static CRITICAL_SECTION g_dlopen_cs;
static BOOL CALLBACK win_dlopen_cs_init(PINIT_ONCE once, PVOID param, PVOID *ctx) {
    (void)once; (void)param; (void)ctx;
    InitializeCriticalSection(&g_dlopen_cs);
    return TRUE;
}
void afw_dlopen_lock(void) {
    InitOnceExecuteOnce(&g_dlopen_once, win_dlopen_cs_init, NULL, NULL);
    EnterCriticalSection(&g_dlopen_cs);
}
void afw_dlopen_unlock(void) {
    LeaveCriticalSection(&g_dlopen_cs);
}

static int win_err_to_lnx(DWORD e) {
    switch (e) {
    case ERROR_FILE_NOT_FOUND:
    case ERROR_PATH_NOT_FOUND:
    case ERROR_INVALID_DRIVE:      return -2;   /* ENOENT */
    case ERROR_TOO_MANY_OPEN_FILES:return -24;  /* EMFILE */
    case ERROR_ACCESS_DENIED:
    case ERROR_SHARING_VIOLATION:
    case ERROR_LOCK_VIOLATION:
    case ERROR_WRITE_PROTECT:      return -13;  /* EACCES */
    case ERROR_INVALID_HANDLE:     return -9;   /* EBADF */
    case ERROR_NOT_ENOUGH_MEMORY:
    case ERROR_OUTOFMEMORY:        return -12;  /* ENOMEM */
    case ERROR_FILE_EXISTS:
    case ERROR_ALREADY_EXISTS:     return -17;  /* EEXIST */
    case ERROR_DIRECTORY:          return -20;  /* ENOTDIR */
    case ERROR_DIR_NOT_EMPTY:      return -39;  /* ENOTEMPTY */
    case ERROR_DISK_FULL:
    case ERROR_HANDLE_DISK_FULL:   return -28;  /* ENOSPC */
    case ERROR_FILENAME_EXCED_RANGE:return -36; /* ENAMETOOLONG */
    case ERROR_NEGATIVE_SEEK:
    case ERROR_INVALID_PARAMETER:
    case ERROR_INVALID_NAME:       return -22;  /* EINVAL */
    case ERROR_BROKEN_PIPE:        return -32;  /* EPIPE */
    default:                       return -5;   /* EIO */
    }
}

/* Reversible PUA mapping (0xF000 | ch) for POSIX/Android filename characters
 * disallowed by NTFS/Win32 (: * ? " < > |). Idempotent across repeated calls. */
static wchar_t win_escape_fname_wchar(wchar_t c) {
    switch (c) {
    case L':': case L'*': case L'?': case L'"':
    case L'<': case L'>': case L'|':
        return (wchar_t)(0xF000u | (unsigned)c);
    default:
        return c;
    }
}

static wchar_t win_unescape_fname_wchar(wchar_t c) {
    switch (c) {
    case 0xF03Au: return L':';
    case 0xF02Au: return L'*';
    case 0xF03Fu: return L'?';
    case 0xF022u: return L'"';
    case 0xF03Cu: return L'<';
    case 0xF03Eu: return L'>';
    case 0xF07Cu: return L'|';
    default:      return c;
    }
}

static void win_escape_wide_path(wchar_t *w) {
    wchar_t *p = w;
    if (!w) return;
    for (; *p; p++) if (*p == L'/') *p = L'\\';
    p = w;
    if (p[0] == L'\\' && p[1] == L'\\' && (p[2] == L'?' || p[2] == L'.') && p[3] == L'\\') {
        p += 4;
    }
    if (((p[0] >= L'A' && p[0] <= L'Z') || (p[0] >= L'a' && p[0] <= L'z')) &&
        p[1] == L':' && (p[2] == L'\\' || p[2] == L'\0')) {
        p += 2;
    }
    for (; *p; p++) *p = win_escape_fname_wchar(*p);
}

static const wchar_t *utf8_to_wide(const char *path, wchar_t *sbuf, size_t scap, wchar_t **heap) {
    int need;
    wchar_t *w;
    char mnt_stack[1024];
    char *mnt_heap = NULL;
    *heap = NULL;
    if (!path) return NULL;
    path = afw_os_resolve_mount(path, mnt_stack, sizeof mnt_stack, &mnt_heap);
    char drv_stack[1024];
    char *drv_heap = NULL;
    if (strcmp(path, "/dev/null") == 0) { free(mnt_heap); return L"NUL"; }
    if (strncmp(path, "/__afw_drv__/", 13) == 0 &&
        ((path[13] >= 'A' && path[13] <= 'Z') || (path[13] >= 'a' && path[13] <= 'z')) &&
        (path[14] == '/' || path[14] == '\0')) {
        size_t rest_len = strlen(path + 14);
        size_t need_utf8 = 2 + (rest_len ? rest_len : 1) + 1;
        char *dst = drv_stack;
        if (need_utf8 > sizeof drv_stack) {
            drv_heap = (char *)malloc(need_utf8);
            if (!drv_heap) { free(mnt_heap); return NULL; }
            dst = drv_heap;
        }
        dst[0] = path[13];
        dst[1] = ':';
        if (rest_len) memcpy(dst + 2, path + 14, rest_len + 1);
        else { dst[2] = '/'; dst[3] = '\0'; }
        path = dst;
    }
    need = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, path, -1, NULL, 0);
    if (need <= 0) { free(drv_heap); free(mnt_heap); return NULL; }
    if ((size_t)need <= scap) {
        w = sbuf;
    } else {
        w = (wchar_t *)malloc((size_t)need * sizeof(wchar_t));
        if (!w) { free(drv_heap); free(mnt_heap); return NULL; }
        *heap = w;
    }
    if (MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, path, -1, w, need) <= 0) {
        free(drv_heap); free(mnt_heap); free(*heap); *heap = NULL; return NULL;
    }
    free(drv_heap);
    free(mnt_heap);
    win_escape_wide_path(w);
    return w;
}

static void filetime_to_unix(FILETIME ft, int64_t *sec, int64_t *nsec) {
    uint64_t t = ((uint64_t)ft.dwHighDateTime << 32) | ft.dwLowDateTime;
    if (t < 116444736000000000ULL) { *sec = 0; *nsec = 0; return; }
    t -= 116444736000000000ULL;
    *sec = (int64_t)(t / 10000000ULL);
    *nsec = (int64_t)((t % 10000000ULL) * 100ULL);
}

static void fill_stat_from_bhfi(const BY_HANDLE_FILE_INFORMATION *bi, afw_os_stat_info *out) {
    memset(out, 0, sizeof *out);
    out->dev = bi->dwVolumeSerialNumber;
    out->ino = ((uint64_t)bi->nFileIndexHigh << 32) | bi->nFileIndexLow;
    out->nlink = bi->nNumberOfLinks ? bi->nNumberOfLinks : 1;
    if (bi->dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY)
        out->mode = 0040755u;
    else
        out->mode = (bi->dwFileAttributes & FILE_ATTRIBUTE_READONLY) ? 0100444u : 0100644u;
    out->size = (int64_t)(((uint64_t)bi->nFileSizeHigh << 32) | bi->nFileSizeLow);
    filetime_to_unix(bi->ftLastAccessTime, &out->atime_s, &out->atime_ns);
    filetime_to_unix(bi->ftLastWriteTime,  &out->mtime_s, &out->mtime_ns);
    filetime_to_unix(bi->ftCreationTime,   &out->ctime_s, &out->ctime_ns);
}

static DWORD win_reparse_tag(HANDLE h) {
    FILE_ATTRIBUTE_TAG_INFO tag;
    if (!GetFileInformationByHandleEx(h, FileAttributeTagInfo, &tag, sizeof tag))
        return 0;
    if (!(tag.FileAttributes & FILE_ATTRIBUTE_REPARSE_POINT))
        return 0;
    return tag.ReparseTag;
}

static int win_is_symlink_handle(HANDLE h) {
    return win_reparse_tag(h) == IO_REPARSE_TAG_SYMLINK;
}

static int win_is_mount_point_handle(HANDLE h) {
    return win_reparse_tag(h) == IO_REPARSE_TAG_MOUNT_POINT;
}

static int win_probe_is_symlink(const wchar_t *w) {
    HANDLE probe = CreateFileW(w, FILE_READ_ATTRIBUTES,
                               FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE,
                               NULL, OPEN_EXISTING,
                               FILE_FLAG_BACKUP_SEMANTICS | FILE_FLAG_OPEN_REPARSE_POINT, NULL);
    int is_lnk;
    if (probe == INVALID_HANDLE_VALUE) return 0;
    is_lnk = win_is_symlink_handle(probe);
    CloseHandle(probe);
    return is_lnk;
}

int afw_os_open(const char *path, int flags, uint32_t mode, afw_os_file *out) {
    wchar_t wbuf[512], *wheap = NULL;
    const wchar_t *w;
    DWORD access, disp, share = FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE;
    DWORD create_flags = FILE_ATTRIBUTE_NORMAL | FILE_FLAG_BACKUP_SEMANTICS;
    int acc = flags & AFW_O_ACCMODE;
    HANDLE h;
    BY_HANDLE_FILE_INFORMATION bi;
    (void)mode;
    if (!path || !out) return -14;
    if (acc == AFW_O_RDONLY) access = GENERIC_READ;
    else if (acc == AFW_O_WRONLY) access = GENERIC_WRITE;
    else if (acc == AFW_O_RDWR) access = GENERIC_READ | GENERIC_WRITE;
    else return -22;

    if ((flags & AFW_O_CREAT) && (flags & AFW_O_EXCL)) disp = CREATE_NEW;
    else if ((flags & AFW_O_CREAT) && (flags & AFW_O_TRUNC)) disp = CREATE_ALWAYS;
    else if (flags & AFW_O_CREAT) disp = OPEN_ALWAYS;
    else if (flags & AFW_O_TRUNC) disp = TRUNCATE_EXISTING;
    else disp = OPEN_EXISTING;

    w = utf8_to_wide(path, wbuf, sizeof wbuf / sizeof wbuf[0], &wheap);
    if (!w) return -22;

    if (flags & AFW_O_NOFOLLOW) {
        /* Guard O_TRUNC | O_NOFOLLOW before CreateFileW can truncate a symlink. */
        if ((flags & AFW_O_TRUNC) && win_probe_is_symlink(w)) {
            free(wheap);
            return (flags & AFW_O_DIRECTORY) ? -20 : -40; /* ENOTDIR / ELOOP */
        }
        create_flags |= FILE_FLAG_OPEN_REPARSE_POINT;
    }

    h = CreateFileW(w, access, share, NULL, disp, create_flags, NULL);
    if (h == INVALID_HANDLE_VALUE) {
        DWORD err = GetLastError();
        if (err == ERROR_ACCESS_DENIED) {
            if ((flags & AFW_O_NOFOLLOW) && win_probe_is_symlink(w)) {
                free(wheap);
                return (flags & AFW_O_DIRECTORY) ? -20 : -40; /* ENOTDIR / ELOOP */
            }
            if (acc != AFW_O_RDONLY || (flags & (AFW_O_TRUNC | AFW_O_CREAT))) {
                DWORD a = GetFileAttributesW(w);
                if (a != INVALID_FILE_ATTRIBUTES && (a & FILE_ATTRIBUTE_DIRECTORY)) {
                    free(wheap); return -21; /* EISDIR */
                }
            }
        }
        free(wheap);
        return win_err_to_lnx(err);
    }
    if (flags & AFW_O_NOFOLLOW) {
        if (win_is_symlink_handle(h)) {
            CloseHandle(h);
            free(wheap);
            return (flags & AFW_O_DIRECTORY) ? -20 : -40; /* ENOTDIR / ELOOP */
        }
        /* Directory junctions / mount points are not symlinks: follow to the
         * mounted directory, matching Linux O_NOFOLLOW on a mount point. */
        if (win_is_mount_point_handle(h)) {
            HANDLE target = CreateFileW(w, access, share, NULL, disp,
                                        create_flags & ~(DWORD)FILE_FLAG_OPEN_REPARSE_POINT, NULL);
            CloseHandle(h);
            if (target == INVALID_HANDLE_VALUE) {
                DWORD err = GetLastError();
                free(wheap);
                return win_err_to_lnx(err);
            }
            h = target;
        }
    }
    free(wheap);
    if (GetFileInformationByHandle(h, &bi)) {
        int is_dir = (bi.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) != 0;
        if ((flags & AFW_O_DIRECTORY) && !is_dir) { CloseHandle(h); return -20; /* ENOTDIR */ }
        if (is_dir && (acc != AFW_O_RDONLY || (flags & (AFW_O_TRUNC | AFW_O_CREAT)))) {
            CloseHandle(h); return -21; /* EISDIR */
        }
    }
    *out = (afw_os_file)h;
    return 0;
}

int afw_os_close(afw_os_file f) {
    if (f == AFW_OS_FILE_INVALID) return -9;
    return CloseHandle((HANDLE)f) ? 0 : win_err_to_lnx(GetLastError());
}

int64_t afw_os_read(afw_os_file f, void *buf, size_t len) {
    DWORD chunk, got = 0;
    if (f == AFW_OS_FILE_INVALID) return -9;
    if (len == 0) return 0;
    if (!buf) return -14;
    chunk = len > 0x7ffff000u ? 0x7ffff000u : (DWORD)len;
    if (!ReadFile((HANDLE)f, buf, chunk, &got, NULL)) {
        DWORD err = GetLastError();
        if (err == ERROR_BROKEN_PIPE) return 0;
        return win_err_to_lnx(err);
    }
    return (int64_t)got;
}

int64_t afw_os_write(afw_os_file f, const void *buf, size_t len, int append) {
    DWORD chunk, done = 0;
    OVERLAPPED ov;
    LPOVERLAPPED pov = NULL;
    if (f == AFW_OS_FILE_INVALID) return -9;
    if (len == 0) return 0;
    if (!buf) return -14;
    if (append && GetFileType((HANDLE)f) == FILE_TYPE_DISK) {
        /* Single-syscall kernel-atomic EOF append (NT FILE_WRITE_TO_END_OF_FILE):
         * Microsoft WriteFile spec guarantees atomic seek-to-EOF + write when
         * Offset == OffsetHigh == 0xFFFFFFFF on a synchronous disk handle. */
        memset(&ov, 0, sizeof ov);
        ov.Offset = 0xFFFFFFFFu;
        ov.OffsetHigh = 0xFFFFFFFFu;
        pov = &ov;
    }
    chunk = len > 0x7ffff000u ? 0x7ffff000u : (DWORD)len;
    if (!WriteFile((HANDLE)f, buf, chunk, &done, pov))
        return win_err_to_lnx(GetLastError());
    return (int64_t)done;
}

int64_t afw_os_lseek(afw_os_file f, int64_t off, int whence) {
    DWORD method, ftype;
    LARGE_INTEGER dist, pos;
    if (f == AFW_OS_FILE_INVALID) return -9;
    if (whence == AFW_SEEK_SET) { if (off < 0) return -22; method = FILE_BEGIN; }
    else if (whence == AFW_SEEK_CUR) method = FILE_CURRENT;
    else if (whence == AFW_SEEK_END) method = FILE_END;
    else return -22;
    ftype = GetFileType((HANDLE)f);
    if (ftype == FILE_TYPE_CHAR || ftype == FILE_TYPE_PIPE) return -29; /* ESPIPE */
    dist.QuadPart = off;
    if (!SetFilePointerEx((HANDLE)f, dist, &pos, method))
        return win_err_to_lnx(GetLastError());
    return (int64_t)pos.QuadPart;
}

int afw_os_fstat(afw_os_file f, afw_os_stat_info *out) {
    BY_HANDLE_FILE_INFORMATION bi;
    DWORD ftype;
    if (f == AFW_OS_FILE_INVALID) return -9;
    if (!out) return -14;
    ftype = GetFileType((HANDLE)f);
    if (ftype == FILE_TYPE_CHAR || ftype == FILE_TYPE_PIPE) {
        memset(out, 0, sizeof *out);
        out->nlink = 1;
        out->mode = (ftype == FILE_TYPE_CHAR) ? 0020666u : 0010600u;
        return 0;
    }
    if (!GetFileInformationByHandle((HANDLE)f, &bi))
        return win_err_to_lnx(GetLastError());
    fill_stat_from_bhfi(&bi, out);
    return 0;
}

int afw_os_ftruncate(afw_os_file f, int64_t length) {
    LARGE_INTEGER cur, zero, target;
    if (f == AFW_OS_FILE_INVALID) return -9;
    if (length < 0) return -22;
    zero.QuadPart = 0;
    if (!SetFilePointerEx((HANDLE)f, zero, &cur, FILE_CURRENT))
        return win_err_to_lnx(GetLastError());
    target.QuadPart = length;
    if (!SetFilePointerEx((HANDLE)f, target, NULL, FILE_BEGIN))
        return win_err_to_lnx(GetLastError());
    if (!SetEndOfFile((HANDLE)f)) {
        DWORD err = GetLastError();
        (void)SetFilePointerEx((HANDLE)f, cur, NULL, FILE_BEGIN);
        return win_err_to_lnx(err);
    }
    (void)SetFilePointerEx((HANDLE)f, cur, NULL, FILE_BEGIN);
    return 0;
}

int afw_os_truncate(const char *path, int64_t length) {
    wchar_t wbuf[512], *wheap = NULL;
    const wchar_t *w;
    HANDLE h;
    int rc;
    if (!path) return -14;
    if (length < 0) return -22;
    w = utf8_to_wide(path, wbuf, sizeof wbuf / sizeof wbuf[0], &wheap);
    if (!w) return -22;
    h = CreateFileW(w, GENERIC_WRITE, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE,
                    NULL, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
    free(wheap);
    if (h == INVALID_HANDLE_VALUE) return win_err_to_lnx(GetLastError());
    rc = afw_os_ftruncate((afw_os_file)h, length);
    CloseHandle(h);
    return rc;
}

int afw_os_stat(const char *path, int nofollow, afw_os_stat_info *out) {
    wchar_t wbuf[512], *wheap = NULL;
    const wchar_t *w;
    DWORD share = FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE;
    DWORD attr_flags = FILE_FLAG_BACKUP_SEMANTICS | (nofollow ? FILE_FLAG_OPEN_REPARSE_POINT : 0);
    HANDLE h;
    BY_HANDLE_FILE_INFORMATION bi;
    int is_lnk = 0;
    if (!path || !out) return -14;
    w = utf8_to_wide(path, wbuf, sizeof wbuf / sizeof wbuf[0], &wheap);
    if (!w) return -22;
    h = CreateFileW(w, FILE_READ_ATTRIBUTES, share, NULL, OPEN_EXISTING, attr_flags, NULL);
    if (h == INVALID_HANDLE_VALUE) {
        DWORD err = GetLastError();
        free(wheap);
        return win_err_to_lnx(err);
    }
    if (nofollow) {
        is_lnk = win_is_symlink_handle(h);
        if (!is_lnk && win_is_mount_point_handle(h)) {
            /* Mount point / junction: report mounted directory metadata, not S_IFLNK. */
            HANDLE target = CreateFileW(w, FILE_READ_ATTRIBUTES, share, NULL, OPEN_EXISTING,
                                        FILE_FLAG_BACKUP_SEMANTICS, NULL);
            if (target != INVALID_HANDLE_VALUE) {
                CloseHandle(h);
                h = target;
            }
        }
    }
    free(wheap);
    if (!GetFileInformationByHandle(h, &bi)) {
        DWORD err = GetLastError();
        CloseHandle(h);
        return win_err_to_lnx(err);
    }
    fill_stat_from_bhfi(&bi, out);
    if (nofollow && is_lnk)
        out->mode = 0120777u; /* S_IFLNK | 0777 */
    CloseHandle(h);
    return 0;
}

int afw_os_unlink(const char *path, int rmdir_flag) {
    wchar_t wbuf[512], *wheap = NULL;
    const wchar_t *w;
    BOOL ok;
    DWORD err = 0;
    if (!path) return -14;
    w = utf8_to_wide(path, wbuf, sizeof wbuf / sizeof wbuf[0], &wheap);
    if (!w) return -22;
    if (rmdir_flag) {
        if (win_probe_is_symlink(w)) {
            free(wheap);
            return -20; /* ENOTDIR: rmdir on symlink */
        }
        ok = RemoveDirectoryW(w);
        if (!ok) err = GetLastError();
    } else {
        ok = DeleteFileW(w);
        if (!ok) {
            err = GetLastError();
            if (err == ERROR_ACCESS_DENIED && win_probe_is_symlink(w)) {
                ok = RemoveDirectoryW(w); /* directory symlink: unlink removes link */
                if (!ok) err = GetLastError();
            }
        }
    }
    if (!ok) {
        if (!rmdir_flag && err == ERROR_ACCESS_DENIED) {
            DWORD a = GetFileAttributesW(w);
            if (a != INVALID_FILE_ATTRIBUTES && (a & FILE_ATTRIBUTE_DIRECTORY)) {
                free(wheap); return -21; /* EISDIR */
            }
        }
        free(wheap);
        return win_err_to_lnx(err);
    }
    free(wheap);
    return 0;
}

int afw_os_mkdir(const char *path, uint32_t mode) {
    wchar_t wbuf[512], *wheap = NULL;
    const wchar_t *w;
    BOOL ok;
    DWORD err;
    (void)mode;
    if (!path) return -14;
    w = utf8_to_wide(path, wbuf, sizeof wbuf / sizeof wbuf[0], &wheap);
    if (!w) return -22;
    ok = CreateDirectoryW(w, NULL);
    err = ok ? 0 : GetLastError();
    free(wheap);
    return ok ? 0 : win_err_to_lnx(err);
}

int afw_os_rename(const char *oldpath, const char *newpath) {
    wchar_t obuf[512], nbuf[512], *oheap = NULL, *nheap = NULL;
    const wchar_t *wo, *wn;
    BOOL ok;
    DWORD err;
    if (!oldpath || !newpath) return -14;
    wo = utf8_to_wide(oldpath, obuf, sizeof obuf / sizeof obuf[0], &oheap);
    wn = utf8_to_wide(newpath, nbuf, sizeof nbuf / sizeof nbuf[0], &nheap);
    if (!wo || !wn) { free(oheap); free(nheap); return -22; }
    ok = MoveFileExW(wo, wn, MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH);
    err = ok ? 0 : GetLastError();
    free(oheap); free(nheap);
    return ok ? 0 : win_err_to_lnx(err);
}

int afw_os_setenv(const char *name, const char *val) {
    int n1, n2;
    wchar_t *wn = NULL, *wv = NULL;
    if (!name || !val) return -22;
    n1 = MultiByteToWideChar(CP_UTF8, 0, name, -1, NULL, 0);
    n2 = MultiByteToWideChar(CP_UTF8, 0, val, -1, NULL, 0);
    if (n1 > 0 && n2 > 0) {
        wn = (wchar_t *)malloc((size_t)n1 * sizeof(wchar_t));
        wv = (wchar_t *)malloc((size_t)n2 * sizeof(wchar_t));
        if (wn && wv) {
            MultiByteToWideChar(CP_UTF8, 0, name, -1, wn, n1);
            MultiByteToWideChar(CP_UTF8, 0, val, -1, wv, n2);
            SetEnvironmentVariableW(wn, wv);
        }
        free(wn);
        free(wv);
    }
    return _putenv_s(name, val) == 0 ? 0 : -12;
}

#ifndef SYMBOLIC_LINK_FLAG_DIRECTORY
#define SYMBOLIC_LINK_FLAG_DIRECTORY 0x1
#endif
#ifndef SYMBOLIC_LINK_FLAG_ALLOW_UNPRIVILEGED_CREATE
#define SYMBOLIC_LINK_FLAG_ALLOW_UNPRIVILEGED_CREATE 0x2
#endif

static int win_target_is_dir(const char *target, const char *linkpath) {
    wchar_t wbuf[512], *wheap = NULL;
    const wchar_t *w;
    DWORD attr;
    int is_rel = target[0] != '/' && target[0] != '\\' && !(target[0] && target[1] == ':');
    if (is_rel) {
        /* Windows resolves relative symlink targets relative to linkpath's parent directory. */
        const char *slash = strrchr(linkpath, '/');
        const char *bslash = strrchr(linkpath, '\\');
        const char *sep = (!slash || (bslash && bslash > slash)) ? bslash : slash;
        if (sep) {
            size_t dir_len = (size_t)(sep - linkpath) + 1;
            size_t tgt_len = strlen(target);
            char *joined = (tgt_len <= SIZE_MAX - dir_len - 1) ? (char *)malloc(dir_len + tgt_len + 1) : NULL;
            if (!joined) return 0;
            memcpy(joined, linkpath, dir_len);
            memcpy(joined + dir_len, target, tgt_len + 1);
            w = utf8_to_wide(joined, wbuf, sizeof wbuf / sizeof wbuf[0], &wheap);
            free(joined);
            if (!w) return 0;
            attr = GetFileAttributesW(w);
            free(wheap);
            return attr != INVALID_FILE_ATTRIBUTES && (attr & FILE_ATTRIBUTE_DIRECTORY) != 0;
        }
    }
    w = utf8_to_wide(target, wbuf, sizeof wbuf / sizeof wbuf[0], &wheap);
    if (!w) return 0;
    attr = GetFileAttributesW(w);
    free(wheap);
    return attr != INVALID_FILE_ATTRIBUTES && (attr & FILE_ATTRIBUTE_DIRECTORY) != 0;
}

int afw_os_symlink(const char *target, const char *linkpath) {
    wchar_t tbuf[512], lbuf[512], *theap = NULL, *lheap = NULL;
    const wchar_t *wt, *wl;
    DWORD flags = SYMBOLIC_LINK_FLAG_ALLOW_UNPRIVILEGED_CREATE;
    BOOL ok;
    if (!target || !linkpath) return -14;
    if (win_target_is_dir(target, linkpath))
        flags |= SYMBOLIC_LINK_FLAG_DIRECTORY;
    wt = utf8_to_wide(target, tbuf, sizeof tbuf / sizeof tbuf[0], &theap);
    wl = utf8_to_wide(linkpath, lbuf, sizeof lbuf / sizeof lbuf[0], &lheap);
    if (!wt || !wl) { free(theap); free(lheap); return -22; }
    ok = CreateSymbolicLinkW(wl, wt, flags);
    if (!ok && GetLastError() == ERROR_INVALID_PARAMETER)
        ok = CreateSymbolicLinkW(wl, wt, flags & ~(DWORD)SYMBOLIC_LINK_FLAG_ALLOW_UNPRIVILEGED_CREATE);
    if (!ok) {
        DWORD err = GetLastError();
        free(theap); free(lheap);
        return win_err_to_lnx(err);
    }
    free(theap); free(lheap);
    return 0;
}

typedef struct {
    uint32_t tag;
    uint16_t data_len;
    uint16_t reserved;
    uint16_t subst_off;
    uint16_t subst_len;
    uint16_t print_off;
    uint16_t print_len;
    wchar_t  path_buf[];
} afw_mp_reparse;

_Static_assert(offsetof(afw_mp_reparse, path_buf) == 16, "MountPointReparseBuffer header must be 16 bytes");

int afw_os_junction(const char *target, const char *linkpath) {
    wchar_t tbuf[512], lbuf[512], full[512], *theap = NULL, *lheap = NULL;
    const wchar_t *wt, *wl, *print_p;
    DWORD flen, attr, out_bytes = 0;
    size_t print_len, subst_len, subst_bytes, print_bytes, data_len, total_len;
    afw_mp_reparse *rb = NULL;
    HANDLE h;
    if (!target || !linkpath) return -14;
    wt = utf8_to_wide(target, tbuf, sizeof tbuf / sizeof tbuf[0], &theap);
    wl = utf8_to_wide(linkpath, lbuf, sizeof lbuf / sizeof lbuf[0], &lheap);
    if (!wt || !wl) { free(theap); free(lheap); return -22; }

    flen = GetFullPathNameW(wt, (DWORD)(sizeof full / sizeof full[0]), full, NULL);
    free(theap);
    if (flen == 0 || flen >= (sizeof full / sizeof full[0])) {
        free(lheap);
        return -22;
    }
    attr = GetFileAttributesW(full);
    if (attr == INVALID_FILE_ATTRIBUTES) {
        DWORD err = GetLastError();
        free(lheap);
        return win_err_to_lnx(err);
    }
    if (!(attr & FILE_ATTRIBUTE_DIRECTORY)) {
        free(lheap);
        return -20; /* ENOTDIR */
    }
    while (flen > 3 && (full[flen - 1] == L'\\' || full[flen - 1] == L'/'))
        full[--flen] = L'\0';

    print_p = (flen >= 4 && full[0] == L'\\' && full[1] == L'\\' &&
               full[2] == L'?' && full[3] == L'\\') ? (full + 4) : full;
    print_len = wcslen(print_p);
    subst_len = 4 + print_len; /* \??\ + print_p */
    subst_bytes = subst_len * sizeof(wchar_t);
    print_bytes = print_len * sizeof(wchar_t);
    data_len = 8 + subst_bytes + sizeof(wchar_t) + print_bytes + sizeof(wchar_t);
    total_len = 8 + data_len;
    if (data_len > 0xffffu || total_len > MAXIMUM_REPARSE_DATA_BUFFER_SIZE) {
        free(lheap);
        return -36; /* ENAMETOOLONG */
    }
    rb = (afw_mp_reparse *)calloc(1, total_len);
    if (!rb) { free(lheap); return -12; }
    rb->tag       = IO_REPARSE_TAG_MOUNT_POINT;
    rb->data_len  = (uint16_t)data_len;
    rb->reserved  = 0;
    rb->subst_off = 0;
    rb->subst_len = (uint16_t)subst_bytes;
    rb->print_off = (uint16_t)(subst_bytes + sizeof(wchar_t));
    rb->print_len = (uint16_t)print_bytes;
    memcpy(rb->path_buf, L"\\??\\", 4 * sizeof(wchar_t));
    memcpy(rb->path_buf + 4, print_p, print_bytes);
    rb->path_buf[subst_len] = L'\0';
    memcpy(rb->path_buf + subst_len + 1, print_p, print_bytes);
    rb->path_buf[subst_len + 1 + print_len] = L'\0';

    if (!CreateDirectoryW(wl, NULL)) {
        DWORD err = GetLastError();
        free(rb); free(lheap);
        return win_err_to_lnx(err);
    }
    h = CreateFileW(wl, GENERIC_WRITE, 0, NULL, OPEN_EXISTING,
                    FILE_FLAG_BACKUP_SEMANTICS | FILE_FLAG_OPEN_REPARSE_POINT, NULL);
    if (h == INVALID_HANDLE_VALUE) {
        DWORD err = GetLastError();
        RemoveDirectoryW(wl);
        free(rb); free(lheap);
        return win_err_to_lnx(err);
    }
    if (!DeviceIoControl(h, FSCTL_SET_REPARSE_POINT, rb, (DWORD)total_len, NULL, 0, &out_bytes, NULL)) {
        DWORD err = GetLastError();
        CloseHandle(h);
        RemoveDirectoryW(wl);
        free(rb); free(lheap);
        return win_err_to_lnx(err);
    }
    CloseHandle(h);
    free(rb);
    free(lheap);
    return 0;
}

static HANDLE std_handle(int std_fd) {
    if (std_fd == 0) return GetStdHandle(STD_INPUT_HANDLE);
    if (std_fd == 1) return GetStdHandle(STD_OUTPUT_HANDLE);
    if (std_fd == 2) return GetStdHandle(STD_ERROR_HANDLE);
    return INVALID_HANDLE_VALUE;
}

int64_t afw_os_stdio_read(void *buf, size_t len) {
    HANDLE h = std_handle(0);
    if (!h || h == INVALID_HANDLE_VALUE) return -9;
    return afw_os_read((afw_os_file)h, buf, len);
}

int64_t afw_os_stdio_write(int std_fd, const void *buf, size_t len, int append) {
    HANDLE h = std_handle(std_fd);
    if (std_fd != 1 && std_fd != 2) return -9;
    if (!h || h == INVALID_HANDLE_VALUE) return -9;
    return afw_os_write((afw_os_file)h, buf, len, append);
}

int afw_os_stdio_stat(int std_fd, afw_os_stat_info *out) {
    HANDLE h = std_handle(std_fd);
    if (!h || h == INVALID_HANDLE_VALUE) return -9;
    return afw_os_fstat((afw_os_file)h, out);
}

int afw_os_set_append(afw_os_file f, int append) {
    (void)append;
    return f == AFW_OS_FILE_INVALID ? -9 : 0;
}

int afw_os_stdio_set_append(int std_fd, int append) {
    HANDLE h;
    (void)append;
    if (std_fd < 0 || std_fd > 2) return -9;
    h = std_handle(std_fd);
    return (!h || h == INVALID_HANDLE_VALUE) ? -9 : 0;
}

int afw_os_stdio_swap(int std_fd, afw_os_file new_f, afw_os_file *saved) {
    DWORD id = (std_fd == 1) ? STD_OUTPUT_HANDLE : (std_fd == 2) ? STD_ERROR_HANDLE : 0;
    HANDLE cur;
    if (!id || new_f == AFW_OS_FILE_INVALID || !saved) return -22;
    cur = GetStdHandle(id);
    if (!SetStdHandle(id, (HANDLE)new_f)) return win_err_to_lnx(GetLastError());
    *saved = (afw_os_file)cur;
    return 0;
}

int afw_os_stdio_restore(int std_fd, afw_os_file saved) {
    DWORD id = (std_fd == 1) ? STD_OUTPUT_HANDLE : (std_fd == 2) ? STD_ERROR_HANDLE : 0;
    if (!id) return -22;
    return SetStdHandle(id, (HANDLE)saved) ? 0 : win_err_to_lnx(GetLastError());
}

typedef struct { void (*fn)(void *); void *arg; } afw_win_thr;
static DWORD WINAPI afw_win_thr_entry(LPVOID p) {
    afw_win_thr t = *(afw_win_thr *)p;
    free(p);
    t.fn(t.arg);
    return 0;
}

int afw_os_thread_start(void (*fn)(void *), void *arg, afw_os_thread *out) {
    afw_win_thr *p;
    HANDLE h;
    if (!fn || !out) return -22;
    p = (afw_win_thr *)malloc(sizeof *p);
    if (!p) return -12;
    p->fn = fn; p->arg = arg;
    h = CreateThread(NULL, 0, afw_win_thr_entry, p, 0, NULL);
    if (!h) { DWORD e = GetLastError(); free(p); return win_err_to_lnx(e); }
    *out = (afw_os_thread)h;
    return 0;
}

int afw_os_thread_join(afw_os_thread t) {
    HANDLE h = (HANDLE)t;
    DWORD w = WaitForSingleObject(h, INFINITE);
    CloseHandle(h);
    return w == WAIT_OBJECT_0 ? 0 : -5;
}

int afw_os_filemap_ro(afw_os_file f, uint64_t aligned_off, size_t view_len,
                      int shared, void **view_base_out) {
    HANDLE hm;
    void *view;
    (void)shared; /* read-only view: MAP_SHARED and MAP_PRIVATE both use FILE_MAP_READ */
    if (f == AFW_OS_FILE_INVALID || !view_len || !view_base_out) return -22;
    hm = CreateFileMappingW((HANDLE)f, NULL, PAGE_READONLY, 0, 0, NULL);
    if (!hm) return win_err_to_lnx(GetLastError());
    view = MapViewOfFile(hm, FILE_MAP_READ,
                         (DWORD)(aligned_off >> 32),
                         (DWORD)(aligned_off & 0xffffffffu),
                         (SIZE_T)view_len);
    if (!view) {
        DWORD err = GetLastError();
        CloseHandle(hm);
        return win_err_to_lnx(err);
    }
    CloseHandle(hm);
    *view_base_out = view;
    return 0;
}

int afw_os_filemap_rw(afw_os_file f, uint64_t aligned_off, size_t view_len,
                      int shared, void **view_base_out) {
    HANDLE hm;
    void *view;
    DWORD fl_prot, access;
    if (f == AFW_OS_FILE_INVALID || !view_len || !view_base_out) return -22;
    /* MAP_SHARED uses PAGE_READWRITE + FILE_MAP_WRITE (requires O_RDWR handle);
     * MAP_PRIVATE uses PAGE_READONLY + FILE_MAP_COPY (true COW, works on O_RDONLY too). */
    fl_prot = shared ? PAGE_READWRITE : PAGE_READONLY;
    access  = shared ? (FILE_MAP_READ | FILE_MAP_WRITE) : FILE_MAP_COPY;
    hm = CreateFileMappingW((HANDLE)f, NULL, fl_prot, 0, 0, NULL);
    if (!hm) return win_err_to_lnx(GetLastError());
    view = MapViewOfFile(hm, access,
                         (DWORD)(aligned_off >> 32),
                         (DWORD)(aligned_off & 0xffffffffu),
                         (SIZE_T)view_len);
    if (!view) {
        DWORD err = GetLastError();
        CloseHandle(hm);
        return win_err_to_lnx(err);
    }
    CloseHandle(hm);
    *view_base_out = view;
    return 0;
}

int afw_os_filemap_unmap(void *view_base, size_t view_len) {
    (void)view_len;
    if (!view_base) return -22;
    return UnmapViewOfFile(view_base) ? 0 : win_err_to_lnx(GetLastError());
}

int afw_os_filemap_protect(void *addr, size_t len, int prot) {
    DWORD wp, old = 0;
    if (!addr || !len) return -22;
    if (prot & AFW_PROT_X) return -13; /* EACCES: never executable (Rule 6) */
    wp = (prot & AFW_PROT_W) ? PAGE_READWRITE : ((prot & AFW_PROT_R) ? PAGE_READONLY : PAGE_NOACCESS);
    if (VirtualProtect(addr, (SIZE_T)len, wp, &old)) return 0;
    if ((prot & AFW_PROT_W) && VirtualProtect(addr, (SIZE_T)len, PAGE_WRITECOPY, &old)) return 0;
    return win_err_to_lnx(GetLastError());
}

int afw_os_ww_reserve(uint64_t addr, uint64_t size, uint64_t *out, int *ww_out) {
    void *p;
    if (!size || !out || !ww_out) return -1;
    p = VirtualAlloc((void *)(uintptr_t)addr, (SIZE_T)size,
                     MEM_RESERVE | MEM_WRITE_WATCH, PAGE_NOACCESS);
    if (p) {
        *out = (uint64_t)(uintptr_t)p;
        *ww_out = 1;
        return 0;
    }
    /* Fallback to plain MEM_RESERVE if MEM_WRITE_WATCH is unavailable. */
    p = VirtualAlloc((void *)(uintptr_t)addr, (SIZE_T)size, MEM_RESERVE, PAGE_NOACCESS);
    if (!p) return -1;
    *out = (uint64_t)(uintptr_t)p;
    *ww_out = 0;
    return 0;
}

int afw_os_ww_get(uint64_t addr, uint64_t len, int reset,
                  void **addrs, size_t *count_io, uint32_t *gran_out) {
    ULONG_PTR cnt;
    DWORD gran = 0;
    DWORD flags = reset ? WRITE_WATCH_FLAG_RESET : 0;
    if (!addr || !len || !addrs || !count_io || !*count_io || !gran_out) return -1;
    cnt = (ULONG_PTR)*count_io;
    if (GetWriteWatch(flags, (void *)(uintptr_t)addr, (SIZE_T)len,
                      addrs, &cnt, &gran) != 0)
        return -1;
    *count_io = (size_t)cnt;
    *gran_out = (uint32_t)gran;
    return 0;
}

int afw_os_ww_reset(uint64_t addr, uint64_t len) {
    if (!addr || !len) return -1;
    return ResetWriteWatch((void *)(uintptr_t)addr, (SIZE_T)len) == 0 ? 0 : -1;
}

/* ---- G2-4b Windows thread-clone, FLS, event, atomic & NT_TIB trampoline ---- */
_Static_assert(offsetof(afw_os_clone_trampoline, host_rsp)             == 0x00, "host_rsp");
_Static_assert(offsetof(afw_os_clone_trampoline, orig_tib_base)        == 0x08, "orig_tib_base");
_Static_assert(offsetof(afw_os_clone_trampoline, orig_tib_limit)       == 0x10, "orig_tib_limit");
_Static_assert(offsetof(afw_os_clone_trampoline, orig_teb_dealloc)     == 0x18, "orig_teb_dealloc");
_Static_assert(offsetof(afw_os_clone_trampoline, bionic_stack_base)    == 0x20, "bionic_stack_base");
_Static_assert(offsetof(afw_os_clone_trampoline, bionic_stack_limit)   == 0x28, "bionic_stack_limit");
_Static_assert(offsetof(afw_os_clone_trampoline, bionic_dealloc_stack) == 0x30, "bionic_dealloc_stack");
_Static_assert(offsetof(afw_os_clone_trampoline, child_rsp)            == 0x38, "child_rsp");
_Static_assert(offsetof(afw_os_clone_trampoline, child_rip)            == 0x40, "child_rip");
_Static_assert(offsetof(afw_os_clone_trampoline, rbx)                  == 0x48, "rbx");
_Static_assert(offsetof(afw_os_clone_trampoline, rbp)                  == 0x50, "rbp");
_Static_assert(offsetof(afw_os_clone_trampoline, r12)                  == 0x58, "r12");
_Static_assert(offsetof(afw_os_clone_trampoline, r13)                  == 0x60, "r13");
_Static_assert(offsetof(afw_os_clone_trampoline, r14)                  == 0x68, "r14");
_Static_assert(offsetof(afw_os_clone_trampoline, r15)                  == 0x70, "r15");

uint32_t afw_os_current_tid(void) {
    return (uint32_t)GetCurrentThreadId();
}

int afw_os_thread_spawn_detached(void (*fn)(void *), void *arg) {
    afw_win_thr *p;
    HANDLE h;
    if (!fn) return -22;
    p = (afw_win_thr *)malloc(sizeof *p);
    if (!p) return -12;
    p->fn = fn; p->arg = arg;
    h = CreateThread(NULL, 0, afw_win_thr_entry, p, 0, NULL);
    if (!h) {
        DWORD e = GetLastError();
        free(p);
        return win_err_to_lnx(e);
    }
    CloseHandle(h);
    return 0;
}

int afw_os_event_init(afw_os_event *ev) {
    HANDLE h;
    if (!ev) return -22;
    h = CreateEventW(NULL, TRUE, FALSE, NULL);
    if (!h) return win_err_to_lnx(GetLastError());
    *ev = (afw_os_event)h;
    return 0;
}

void afw_os_event_signal(afw_os_event ev) {
    if (ev) SetEvent((HANDLE)ev);
}

void afw_os_event_wait(afw_os_event ev) {
    if (ev) WaitForSingleObject((HANDLE)ev, INFINITE);
}

void afw_os_event_destroy(afw_os_event ev) {
    if (ev) CloseHandle((HANDLE)ev);
}

static INIT_ONCE g_ctx_fls_once = INIT_ONCE_STATIC_INIT;
static DWORD g_ctx_fls = FLS_OUT_OF_INDEXES;
static void (*g_ctx_fls_cb)(void *);

static VOID WINAPI win_ctx_fls_thunk(PVOID p) {
    if (p && g_ctx_fls_cb) g_ctx_fls_cb(p);
}

static BOOL CALLBACK win_ctx_fls_init_cb(PINIT_ONCE once, PVOID param, PVOID *ctx) {
    (void)once; (void)ctx;
    g_ctx_fls_cb = (void (*)(void *))param;
    g_ctx_fls = FlsAlloc(win_ctx_fls_thunk);
    return g_ctx_fls != FLS_OUT_OF_INDEXES;
}

int afw_os_thread_ctx_fls_set(void (*release_cb)(void *), void *ctx) {
    if (!InitOnceExecuteOnce(&g_ctx_fls_once, win_ctx_fls_init_cb, (PVOID)release_cb, NULL))
        return -1;
    if (g_ctx_fls == FLS_OUT_OF_INDEXES) return -1;
    return FlsSetValue(g_ctx_fls, ctx) ? 0 : -1;
}

void afw_os_atomic_store_i32(void *addr, int32_t val) {
    InterlockedExchange((volatile LONG *)addr, (LONG)val);
}

int32_t afw_os_atomic_xchg_i32(int32_t *addr, int32_t val) {
    return (int32_t)InterlockedExchange((volatile LONG *)addr, (LONG)val);
}

int32_t afw_os_atomic_add_i32(int32_t *addr, int32_t delta) {
    return (int32_t)InterlockedExchangeAdd((volatile LONG *)addr, (LONG)delta) + delta;
}

int32_t afw_os_atomic_cmpxchg_i32(int32_t *addr, int32_t expected, int32_t desired) {
    return (int32_t)InterlockedCompareExchange((volatile LONG *)addr, (LONG)desired, (LONG)expected);
}

int32_t afw_os_atomic_load_i32(const int32_t *addr) {
    return __atomic_load_n(addr, __ATOMIC_SEQ_CST);
}

uintptr_t afw_os_atomic_xchg_uptr(uintptr_t *addr, uintptr_t val) {
    return (uintptr_t)InterlockedExchangePointer((PVOID volatile *)addr, (PVOID)val);
}

void afw_os_atomic_store_uptr(uintptr_t *addr, uintptr_t val) {
    (void)InterlockedExchangePointer((PVOID volatile *)addr, (PVOID)val);
}

uintptr_t afw_os_atomic_load_uptr(const uintptr_t *addr) {
    return __atomic_load_n(addr, __ATOMIC_SEQ_CST);
}

void *afw_os_aligned_alloc_zero(size_t align, size_t size) {
    void *p;
    if (size == 0 || align == 0 || (align & (align - 1)) != 0) return NULL;
    if (align < sizeof(void *)) align = sizeof(void *);
    p = _aligned_malloc(size, align);
    if (p) memset(p, 0, size);
    return p;
}

void afw_os_aligned_free(void *p) {
    if (p) _aligned_free(p);
}

static INIT_ONCE g_dtv_fls_once = INIT_ONCE_STATIC_INIT;
static DWORD g_dtv_fls = FLS_OUT_OF_INDEXES;
static int32_t g_dtv_fls_ready = 0;
static void (*g_dtv_fls_cb)(void *);

static VOID WINAPI win_dtv_fls_thunk(PVOID p) {
    if (p && g_dtv_fls_cb) g_dtv_fls_cb(p);
}

static BOOL CALLBACK win_dtv_fls_init_cb(PINIT_ONCE once, PVOID param, PVOID *ctx) {
    DWORD idx;
    (void)once; (void)ctx;
    g_dtv_fls_cb = (void (*)(void *))param;
    idx = FlsAlloc(win_dtv_fls_thunk);
    if (idx == FLS_OUT_OF_INDEXES) return FALSE;
    g_dtv_fls = idx;
    afw_os_atomic_store_i32(&g_dtv_fls_ready, 1);
    return TRUE;
}

#ifdef AFW_TEST
static int32_t g_test_fail_dtv_fls_clear = 0;
void afw_os_test_fail_dtv_fls_clear(int count) {
    afw_os_atomic_store_i32(&g_test_fail_dtv_fls_clear, (int32_t)count);
}
static int consume_dtv_clear_fault(void) {
    for (;;) {
        int32_t cur = afw_os_atomic_load_i32(&g_test_fail_dtv_fls_clear);
        if (cur <= 0) return 0;
        if (afw_os_atomic_cmpxchg_i32(&g_test_fail_dtv_fls_clear, cur, cur - 1) == cur)
            return 1;
    }
}
#endif

int afw_os_dtv_fls_set(void (*release_cb)(void *), void *dtv) {
    if (!release_cb && !dtv) {
#ifdef AFW_TEST
        if (consume_dtv_clear_fault()) return -1;
#endif
        if (!afw_os_atomic_load_i32(&g_dtv_fls_ready)) return 0;
        return FlsSetValue(g_dtv_fls, NULL) ? 0 : -1;
    }
    if (!InitOnceExecuteOnce(&g_dtv_fls_once, win_dtv_fls_init_cb, (PVOID)release_cb, NULL))
        return -1;
    if (!afw_os_atomic_load_i32(&g_dtv_fls_ready)) return -1;
    return FlsSetValue(g_dtv_fls, dtv) ? 0 : -1;
}

void afw_os_wake_address_all(void *addr) {
    WakeByAddressAll(addr);
}

void afw_os_exit_thread(int code) {
    ExitThread((DWORD)code);
}

int afw_os_clone_supported(void) {
    return 1;
}

int afw_os_is_current_stack(uint64_t addr, uint64_t len) {
    ULONG_PTR lo = 0, hi = 0;
    if (len == 0 || addr + len < addr) return 0;
    GetCurrentThreadStackLimits(&lo, &hi);
    return (addr >= (uint64_t)lo && addr + len <= (uint64_t)hi) ? 1 : 0;
}

int afw_os_current_stack_limits(uint64_t *lo_out, uint64_t *hi_out) {
    ULONG_PTR lo = 0, hi = 0;
    GetCurrentThreadStackLimits(&lo, &hi);
    if (hi <= lo) return -1;
    if (lo_out) *lo_out = (uint64_t)lo;
    if (hi_out) *hi_out = (uint64_t)hi;
    return 0;
}

uint32_t afw_os_current_pid(void) {
    return (uint32_t)GetCurrentProcessId();
}

static int proc_maps_append(char **buf, size_t *len, size_t *cap, const char *line, size_t n) {
    if (*len + n + 1 > *cap) {
        size_t ncap = (*cap ? *cap * 2 : 16384);
        char *nb;
        while (ncap < *len + n + 1) ncap *= 2;
        nb = (char *)realloc(*buf, ncap);
        if (!nb) return -1;
        *buf = nb;
        *cap = ncap;
    }
    memcpy(*buf + *len, line, n);
    *len += n;
    (*buf)[*len] = '\0';
    return 0;
}

static void win_prot_to_rwx(DWORD prot, char out[4]) {
    DWORD p = prot & 0xffu;
    out[0] = '-'; out[1] = '-'; out[2] = '-'; out[3] = '\0';
    if (p == PAGE_NOACCESS || (prot & PAGE_GUARD)) return;
    if (p == PAGE_READONLY || p == PAGE_READWRITE || p == PAGE_WRITECOPY ||
        p == PAGE_EXECUTE_READ || p == PAGE_EXECUTE_READWRITE || p == PAGE_EXECUTE_WRITECOPY)
        out[0] = 'r';
    if (p == PAGE_READWRITE || p == PAGE_WRITECOPY ||
        p == PAGE_EXECUTE_READWRITE || p == PAGE_EXECUTE_WRITECOPY)
        out[1] = 'w';
    if (p == PAGE_EXECUTE || p == PAGE_EXECUTE_READ ||
        p == PAGE_EXECUTE_READWRITE || p == PAGE_EXECUTE_WRITECOPY)
        out[2] = 'x';
}

int afw_os_build_proc_maps(char **buf_out, size_t *len_out) {
    ULONG_PTR stk_lo = 0, stk_hi = 0;
    uint64_t addr = 0;
    int stk_emitted = 0;
    char *buf = NULL;
    size_t len = 0, cap = 0;
    uint64_t run_lo = 0, run_hi = 0;
    char run_perm[4] = {0};
    int have_run = 0;
    char line[160];

    GetCurrentThreadStackLimits(&stk_lo, &stk_hi);
    for (;;) {
        MEMORY_BASIC_INFORMATION mbi;
        uint64_t rlo, rhi;
        if (VirtualQuery((LPCVOID)(uintptr_t)addr, &mbi, sizeof mbi) == 0) break;
        rlo = (uint64_t)(uintptr_t)mbi.BaseAddress;
        rhi = rlo + (uint64_t)mbi.RegionSize;
        if (rhi <= addr) break;
        addr = rhi;

        if (!stk_emitted && stk_hi > stk_lo && rlo >= (uint64_t)stk_lo) {
            int n;
            if (have_run) {
                n = snprintf(line, sizeof line, "%llx-%llx %sp 00000000 00:00 0\n",
                             (unsigned long long)run_lo, (unsigned long long)run_hi, run_perm);
                if (n > 0 && proc_maps_append(&buf, &len, &cap, line, (size_t)n) != 0) { free(buf); return -1; }
                have_run = 0;
            }
            n = snprintf(line, sizeof line, "%llx-%llx rw-p 00000000 00:00 0          [stack]\n",
                         (unsigned long long)stk_lo, (unsigned long long)stk_hi);
            if (n > 0 && proc_maps_append(&buf, &len, &cap, line, (size_t)n) != 0) { free(buf); return -1; }
            stk_emitted = 1;
        }
        if (stk_hi > stk_lo && rlo < (uint64_t)stk_hi && rhi > (uint64_t)stk_lo)
            continue;
        if (mbi.State == MEM_COMMIT) {
            char perm[4];
            win_prot_to_rwx(mbi.Protect, perm);
            if (have_run && run_hi == rlo && memcmp(run_perm, perm, 3) == 0) {
                run_hi = rhi;
            } else {
                if (have_run) {
                    int n = snprintf(line, sizeof line, "%llx-%llx %sp 00000000 00:00 0\n",
                                     (unsigned long long)run_lo, (unsigned long long)run_hi, run_perm);
                    if (n > 0 && proc_maps_append(&buf, &len, &cap, line, (size_t)n) != 0) { free(buf); return -1; }
                }
                run_lo = rlo;
                run_hi = rhi;
                memcpy(run_perm, perm, 4);
                have_run = 1;
            }
        }
    }
    if (have_run) {
        int n = snprintf(line, sizeof line, "%llx-%llx %sp 00000000 00:00 0\n",
                         (unsigned long long)run_lo, (unsigned long long)run_hi, run_perm);
        if (n > 0 && proc_maps_append(&buf, &len, &cap, line, (size_t)n) != 0) { free(buf); return -1; }
    }
    if (!stk_emitted && stk_hi > stk_lo) {
        int n = snprintf(line, sizeof line, "%llx-%llx rw-p 00000000 00:00 0          [stack]\n",
                     (unsigned long long)stk_lo, (unsigned long long)stk_hi);
        if (n > 0 && proc_maps_append(&buf, &len, &cap, line, (size_t)n) != 0) { free(buf); return -1; }
    }
    if (!buf) {
        buf = (char *)malloc(1);
        if (!buf) return -1;
        buf[0] = '\0';
        len = 0;
    }
    *buf_out = buf;
    *len_out = len;
    return 0;
}

static int dirent_append(char **buf, size_t *len, size_t *cap, uint64_t ino, uint8_t dtype, const char *name) {
    size_t nlen = strlen(name);
    size_t rec = (19 + nlen + 1 + 7) & ~(size_t)7;
    unsigned char *dst;
    uint64_t off;
    uint16_t reclen;
    if (*len + rec > *cap) {
        size_t nc = *cap ? *cap * 2 : 4096;
        char *nb;
        while (nc < *len + rec) nc *= 2;
        nb = (char *)realloc(*buf, nc);
        if (!nb) return -1;
        *buf = nb; *cap = nc;
    }
    dst = (unsigned char *)(*buf + *len);
    memset(dst, 0, rec);
    off = (uint64_t)(*len + rec);
    reclen = (uint16_t)rec;
    memcpy(dst + 0, &ino, 8);
    memcpy(dst + 8, &off, 8);
    memcpy(dst + 16, &reclen, 2);
    dst[18] = dtype;
    memcpy(dst + 19, name, nlen + 1);
    *len += rec;
    return 0;
}

int afw_os_build_dirents64(const char *path, char **buf_out, size_t *len_out) {
    wchar_t wbuf[512], *wheap = NULL, *wpat_heap = NULL;
    wchar_t wpat_stack[520];
    const wchar_t *wdir;
    wchar_t *wpat;
    size_t wlen;
    WIN32_FIND_DATAW fd;
    HANDLE h;
    char *buf = NULL;
    size_t len = 0, cap = 0;
    uint64_t seq = 1;

    if (!path || !buf_out || !len_out) return -22;
    wdir = utf8_to_wide(path, wbuf, sizeof wbuf / sizeof wbuf[0], &wheap);
    if (!wdir) return -22;
    wlen = wcslen(wdir);
    if (wlen + 3 <= sizeof wpat_stack / sizeof wpat_stack[0]) {
        wpat = wpat_stack;
    } else {
        wpat_heap = (wchar_t *)malloc((wlen + 3) * sizeof(wchar_t));
        if (!wpat_heap) { free(wheap); return -12; }
        wpat = wpat_heap;
    }
    memcpy(wpat, wdir, wlen * sizeof(wchar_t));
    if (wlen > 0 && wpat[wlen - 1] != L'\\') wpat[wlen++] = L'\\';
    wpat[wlen++] = L'*';
    wpat[wlen] = L'\0';
    free(wheap);
    h = FindFirstFileW(wpat, &fd);
    free(wpat_heap);
    if (h == INVALID_HANDLE_VALUE) {
        DWORD err = GetLastError();
        if (err == ERROR_FILE_NOT_FOUND) {
            *buf_out = (char *)calloc(1, 1);
            *len_out = 0;
            return *buf_out ? 0 : -12;
        }
        return win_err_to_lnx(err);
    }
    do {
        wchar_t unesc[MAX_PATH + 4];
        size_t i;
        char utf[768];
        int n;
        for (i = 0; i < MAX_PATH && fd.cFileName[i]; i++)
            unesc[i] = win_unescape_fname_wchar(fd.cFileName[i]);
        unesc[i] = L'\0';
        n = WideCharToMultiByte(CP_UTF8, 0, unesc, -1, utf, sizeof utf, NULL, NULL);
        if (n > 1) {
            uint8_t dt = (fd.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) ? 4 /* DT_DIR */ : 8 /* DT_REG */;
            if (dirent_append(&buf, &len, &cap, seq++, dt, utf) != 0) {
                FindClose(h); free(buf); return -12;
            }
        }
    } while (FindNextFileW(h, &fd));
    FindClose(h);
    if (!buf) { buf = (char *)calloc(1, 1); len = 0; }
    *buf_out = buf;
    *len_out = len;
    return buf ? 0 : -12;
}

/* Windows x64 assembly trampolines for entering Bionic's child_stack on clone(56)
 * and returning to the original Windows host_rsp + NT_TIB on SYS_exit(60).
 * Validated in Stage-0 (tools/g2_stack_probe.c, Items 2a, 4a, 4b, 4c-win, 5). */
__asm__(
    ".att_syntax prefix\n"
    ".text\n"

    /* void afw_os_clone_enter_bionic(afw_os_clone_trampoline *t) [rcx = t] */
    ".globl afw_os_clone_enter_bionic\n"
    "afw_os_clone_enter_bionic:\n\t"
    "mov %rsp, %rax\n\t"
    "sub $64, %rax\n\t"
    "and $-16, %rax\n\t"
    "mov %rax, 0x00(%rcx)\n\t"         /* host_rsp (16-byte aligned, 64B headroom) */
    "mov %gs:0x08, %rax\n\t"
    "mov %rax, 0x08(%rcx)\n\t"         /* orig_tib_base */
    "mov %gs:0x10, %rax\n\t"
    "mov %rax, 0x10(%rcx)\n\t"         /* orig_tib_limit */
    "mov %gs:0x1478, %rax\n\t"
    "mov %rax, 0x18(%rcx)\n\t"         /* orig_teb_dealloc */
    "mov 0x20(%rcx), %rax\n\t"
    "mov %rax, %gs:0x08\n\t"           /* bionic_stack_base */
    "mov 0x28(%rcx), %rax\n\t"
    "mov %rax, %gs:0x10\n\t"           /* bionic_stack_limit */
    "mov 0x30(%rcx), %rax\n\t"
    "mov %rax, %gs:0x1478\n\t"         /* bionic_dealloc_stack */
    /* Note: volatile registers (rdi/rsi/rdx/r8/r9/r10) are not restored in the
     * child — matches Android 14 __bionic_clone, which tests rax == 0 and
     * immediately pops fn/arg into rdi/rsi from child_stack. */
    "cld\n\t"
    "mov 0x40(%rcx), %r11\n\t"         /* child_rip (stub_ret) */
    "mov 0x48(%rcx), %rbx\n\t"
    "mov 0x50(%rcx), %rbp\n\t"
    "mov 0x58(%rcx), %r12\n\t"
    "mov 0x60(%rcx), %r13\n\t"
    "mov 0x68(%rcx), %r14\n\t"
    "mov 0x70(%rcx), %r15\n\t"
    "mov 0x38(%rcx), %rsp\n\t"         /* child_rsp */
    "xor %eax, %eax\n\t"               /* rax = 0 (child return value of clone) */
    "jmp *%r11\n"

    /* void afw_os_clone_exit_on_host(afw_os_clone_trampoline *t, void *ctx,
     *                                int exit_code, void (*fn)(void *, int))
     * rcx = t, rdx = ctx, r8d = exit_code, r9 = fn */
    ".globl afw_os_clone_exit_on_host\n"
    "afw_os_clone_exit_on_host:\n\t"
    "mov 0x00(%rcx), %rsp\n\t"         /* switch to Windows host_rsp FIRST */
    "mov 0x08(%rcx), %rax\n\t"
    "mov %rax, %gs:0x08\n\t"           /* restore orig_tib_base */
    "mov 0x10(%rcx), %rax\n\t"
    "mov %rax, %gs:0x10\n\t"           /* restore orig_tib_limit */
    "mov 0x18(%rcx), %rax\n\t"
    "mov %rax, %gs:0x1478\n\t"         /* restore orig_teb_dealloc */
    "cld\n\t"
    "mov %rdx, %rcx\n\t"               /* arg1 = ctx */
    "mov %r8d, %edx\n\t"               /* arg2 = exit_code */
    "sub $32, %rsp\n\t"                /* host_rsp % 16 == 0; 32B Win64 shadow space */
    "call *%r9\n\t"
    "ud2\n"

    ".intel_syntax noprefix\n"
);

int afw_os_get_utf8_argv(int *argc_out, char ***argv_out) {
    typedef LPWSTR *(WINAPI *pfn_cmd_to_argv_w)(LPCWSTR, int *);
    HMODULE sh32;
    pfn_cmd_to_argv_w fn;
    int wargc = 0, i;
    LPWSTR *wargv;
    char **uargv;
    if (!argc_out || !argv_out) return -1;
    sh32 = LoadLibraryW(L"shell32.dll");
    if (!sh32) return -1;
    fn = (pfn_cmd_to_argv_w)(void *)GetProcAddress(sh32, "CommandLineToArgvW");
    if (!fn) return -1;
    wargv = fn(GetCommandLineW(), &wargc);
    if (!wargv || wargc <= 0) return -1;
    uargv = (char **)calloc((size_t)wargc + 1u, sizeof(char *));
    if (!uargv) { LocalFree(wargv); return -1; }
    for (i = 0; i < wargc; i++) {
        int need = WideCharToMultiByte(CP_UTF8, 0, wargv[i], -1, NULL, 0, NULL, NULL);
        if (need <= 0) {
            uargv[i] = (char *)calloc(1, 1);
        } else {
            uargv[i] = (char *)malloc((size_t)need);
            if (!uargv[i] || WideCharToMultiByte(CP_UTF8, 0, wargv[i], -1, uargv[i], need, NULL, NULL) <= 0) {
                LocalFree(wargv);
                return -1;
            }
        }
    }
    LocalFree(wargv);
    *argc_out = wargc;
    *argv_out = uargv;
    return 0;
}

char **afw_os_get_utf8_environ(void) {
    LPWCH block = GetEnvironmentStringsW();
    const wchar_t *p;
    size_t count = 0, i = 0;
    char **envp;
    if (!block) return _environ;
    for (p = block; *p; p += wcslen(p) + 1) {
        if (p[0] != L'=') count++;
    }
    envp = (char **)calloc(count + 1, sizeof(char *));
    if (!envp) {
        FreeEnvironmentStringsW(block);
        return _environ;
    }
    for (p = block; *p && i < count; p += wcslen(p) + 1) {
        int need;
        char *s;
        if (p[0] == L'=') continue;
        need = WideCharToMultiByte(CP_UTF8, 0, p, -1, NULL, 0, NULL, NULL);
        if (need <= 0) continue;
        s = (char *)malloc((size_t)need);
        if (!s) continue;
        if (WideCharToMultiByte(CP_UTF8, 0, p, -1, s, need, NULL, NULL) > 0) {
            envp[i++] = s;
        } else {
            free(s);
        }
    }
    envp[i] = NULL;
    FreeEnvironmentStringsW(block);
    return envp;
}

int afw_os_file_exists(const char *utf8_path) {
    wchar_t wbuf[512], *wheap = NULL;
    const wchar_t *w;
    DWORD attr;
    if (!utf8_path || !utf8_path[0]) return 0;
    w = utf8_to_wide(utf8_path, wbuf, sizeof wbuf / sizeof wbuf[0], &wheap);
    if (!w) return 0;
    attr = GetFileAttributesW(w);
    free(wheap);
    return (attr != INVALID_FILE_ATTRIBUTES && !(attr & FILE_ATTRIBUTE_DIRECTORY)) ? 1 : 0;
}

void *afw_os_fopen_utf8(const char *utf8_path, const char *mode) {
    wchar_t wbuf[512], *wheap = NULL;
    wchar_t wmode[16];
    const wchar_t *w;
    FILE *f;
    size_t i;
    if (!utf8_path || !utf8_path[0] || !mode || !mode[0]) return NULL;
    w = utf8_to_wide(utf8_path, wbuf, sizeof wbuf / sizeof wbuf[0], &wheap);
    if (!w) return NULL;
    for (i = 0; i < 15 && mode[i]; i++) wmode[i] = (wchar_t)(unsigned char)mode[i];
    wmode[i] = 0;
    f = _wfopen(w, wmode);
    free(wheap);
    return (void *)f;
}

int afw_os_resolve_guest_path(const char *guest_path, char *out, size_t cap) {
    wchar_t wbuf[512], *wheap = NULL;
    const wchar_t *w;
    int need;
    if (!guest_path || !out || cap == 0) return -1;
    w = utf8_to_wide(guest_path, wbuf, sizeof wbuf / sizeof wbuf[0], &wheap);
    if (!w) return -1;
    need = WideCharToMultiByte(CP_UTF8, 0, w, -1, NULL, 0, NULL, NULL);
    if (need <= 0 || (size_t)need > cap) {
        free(wheap);
        return -1;
    }
    if (WideCharToMultiByte(CP_UTF8, 0, w, -1, out, (int)cap, NULL, NULL) <= 0) {
        free(wheap);
        return -1;
    }
    free(wheap);
    return 0;
}

int afw_os_rename_replace(const char *src_utf8, const char *dst_utf8) {
    return afw_os_rename(src_utf8, dst_utf8);
}

#else
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <pthread.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>
#include <time.h>
#include <poll.h>
#include <sys/eventfd.h>

/* Process-lifetime nonblocking eventfd retains signals before poll. A read
 * consumes the coalesced counter; the single UI waiter then rechecks state. */
static pthread_once_t g_ui_wake_once = PTHREAD_ONCE_INIT;
static int g_ui_wake_fd = -1;
static void ui_wake_init(void) {
    g_ui_wake_fd = eventfd(0, EFD_CLOEXEC | EFD_NONBLOCK);
}
static int ui_wake_ready(void) {
    return pthread_once(&g_ui_wake_once, ui_wake_init) == 0 && g_ui_wake_fd >= 0;
}
SYSV int32_t afw_os_ui_wake(void) {
    uint64_t one = 1;
    ssize_t n;
    if (!ui_wake_ready()) return -1;
    do { n = write(g_ui_wake_fd, &one, sizeof one); } while (n < 0 && errno == EINTR);
    /* Full counter already implies a pending wake. */
    return n == (ssize_t)sizeof one || (n < 0 && errno == EAGAIN) ? 0 : -1;
}
SYSV int32_t afw_os_ui_wait(int32_t timeout_ms, int32_t window_messages) {
    struct pollfd pfd;
    uint64_t count;
    ssize_t n;
    int rc;
    if (timeout_ms < -1 || (window_messages != 0 && window_messages != 1)) return -1;
    if (!ui_wake_ready()) return -1;
    pfd.fd = g_ui_wake_fd; pfd.events = POLLIN; pfd.revents = 0;
    rc = poll(&pfd, 1, timeout_ms);
    if (rc == 0) return 0;
    if (rc < 0) return errno == EINTR ? 2 : -1;
    if (!(pfd.revents & POLLIN)) return -1;
    do { n = read(g_ui_wake_fd, &count, sizeof count); } while (n < 0 && errno == EINTR);
    return n == (ssize_t)sizeof count ? 1 : -1;
}
SYSV int64_t afw_os_process_cpu_ns(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_PROCESS_CPUTIME_ID, &ts) != 0 || ts.tv_sec < 0 ||
        ts.tv_nsec < 0 || ts.tv_nsec >= 1000000000L ||
        (uint64_t)ts.tv_sec > ((uint64_t)INT64_MAX - (uint64_t)ts.tv_nsec) / UINT64_C(1000000000)) return -1;
    return (int64_t)ts.tv_sec * INT64_C(1000000000) + (int64_t)ts.tv_nsec;
}

SYSV int32_t afw_os_wait_ns(int64_t ns) {
    struct timespec req, rem;
    if (ns < 0 || ns > INT64_C(1000000000)) return -1;
    if (ns == 0) return 0;
    req.tv_sec = (time_t)(ns / INT64_C(1000000000));
    req.tv_nsec = (long)(ns % INT64_C(1000000000));
    while (nanosleep(&req, &rem) != 0) {
        if (errno != EINTR) return -1;
        req = rem;
    }
    return 0;
}

int afw_check_security(void) { return 0; }

int afw_random_bytes(void *buf, size_t n) {
    FILE *f = fopen("/dev/urandom", "rb");
    size_t got = f ? fread(buf, 1, n, f) : 0;
    if (f) fclose(f);
    return got == n ? 0 : -1;
}

void *afw_mem_alloc(size_t size) {
    void *p = mmap(NULL, size, PROT_READ | PROT_WRITE,
                   MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    return p == MAP_FAILED ? NULL : p;
}

void afw_mem_free(void *addr, size_t size) {
    if (addr) munmap(addr, size);
}

int afw_mem_protect(void *addr, size_t size, int prot) {
    int p = 0;
    if (prot & AFW_PROT_R) p |= PROT_READ;
    if (prot & AFW_PROT_W) p |= PROT_WRITE;
    if (prot & AFW_PROT_X) p |= PROT_EXEC;
    return mprotect(addr, size, p);
}

void afw_flush_icache(void *addr, size_t size) {
    __builtin___clear_cache((char *)addr, (char *)addr + size);
}

/* ---- Linux host OS file primitives & locks ---- */
static pthread_mutex_t g_fd_mu = PTHREAD_MUTEX_INITIALIZER;
void afw_fd_lock(void)   { pthread_mutex_lock(&g_fd_mu); }
void afw_fd_unlock(void) { pthread_mutex_unlock(&g_fd_mu); }

static pthread_mutex_t g_sqlite_mu = PTHREAD_MUTEX_INITIALIZER;
void afw_sqlite_lock(void)   { pthread_mutex_lock(&g_sqlite_mu); }
void afw_sqlite_unlock(void) { pthread_mutex_unlock(&g_sqlite_mu); }

static pthread_rwlock_t g_libs_rw = PTHREAD_RWLOCK_INITIALIZER;
void afw_libs_rdlock(void)   { pthread_rwlock_rdlock(&g_libs_rw); }
void afw_libs_rdunlock(void) { pthread_rwlock_unlock(&g_libs_rw); }
void afw_libs_wrlock(void)   { pthread_rwlock_wrlock(&g_libs_rw); }
void afw_libs_wrunlock(void) { pthread_rwlock_unlock(&g_libs_rw); }

static pthread_once_t g_dlopen_once = PTHREAD_ONCE_INIT;
static pthread_mutex_t g_dlopen_mu;
static void posix_dlopen_mu_init(void) {
    pthread_mutexattr_t a;
    pthread_mutexattr_init(&a);
    pthread_mutexattr_settype(&a, PTHREAD_MUTEX_RECURSIVE);
    pthread_mutex_init(&g_dlopen_mu, &a);
    pthread_mutexattr_destroy(&a);
}
void afw_dlopen_lock(void) {
    pthread_once(&g_dlopen_once, posix_dlopen_mu_init);
    pthread_mutex_lock(&g_dlopen_mu);
}
void afw_dlopen_unlock(void) {
    pthread_mutex_unlock(&g_dlopen_mu);
}

static void fill_stat_from_posix(const struct stat *st, afw_os_stat_info *out) {
    memset(out, 0, sizeof *out);
    out->dev = (uint64_t)st->st_dev;
    out->ino = (uint64_t)st->st_ino;
    out->nlink = (uint64_t)st->st_nlink;
    out->mode = (uint32_t)st->st_mode;
    out->size = (int64_t)st->st_size;
    out->atime_s = (int64_t)st->st_atim.tv_sec;  out->atime_ns = (int64_t)st->st_atim.tv_nsec;
    out->mtime_s = (int64_t)st->st_mtim.tv_sec;  out->mtime_ns = (int64_t)st->st_mtim.tv_nsec;
    out->ctime_s = (int64_t)st->st_ctim.tv_sec;  out->ctime_ns = (int64_t)st->st_ctim.tv_nsec;
}

int afw_os_open(const char *path, int flags, uint32_t mode, afw_os_file *out) {
    int of = 0, acc = flags & AFW_O_ACCMODE, fd, err;
    char mbuf[1024], *mheap = NULL;
    if (!path || !out) return -EFAULT;
    if (acc == AFW_O_RDONLY) of = O_RDONLY;
    else if (acc == AFW_O_WRONLY) of = O_WRONLY;
    else if (acc == AFW_O_RDWR) of = O_RDWR;
    else return -EINVAL;
    if (flags & AFW_O_CREAT) of |= O_CREAT;
    if (flags & AFW_O_EXCL) of |= O_EXCL;
    if (flags & AFW_O_TRUNC) of |= O_TRUNC;
    if (flags & AFW_O_APPEND) of |= O_APPEND;
    if (flags & AFW_O_DIRECTORY) of |= O_DIRECTORY;
    if (flags & AFW_O_NOFOLLOW) of |= O_NOFOLLOW;
    of |= O_CLOEXEC;
    path = afw_os_resolve_mount(path, mbuf, sizeof mbuf, &mheap);
    fd = open(path, of, (mode_t)(mode & 0777u));
    err = fd < 0 ? errno : 0;
    free(mheap);
    if (fd < 0) return -err;
    *out = (afw_os_file)fd;
    return 0;
}

int afw_os_close(afw_os_file f) {
    if (f == AFW_OS_FILE_INVALID) return -EBADF;
    return close((int)f) == 0 ? 0 : -errno;
}

int64_t afw_os_read(afw_os_file f, void *buf, size_t len) {
    ssize_t r;
    if (f == AFW_OS_FILE_INVALID) return -EBADF;
    if (len == 0) return 0;
    if (!buf) return -EFAULT;
    if (len > 0x7ffff000u) len = 0x7ffff000u;
    r = read((int)f, buf, len);
    return r < 0 ? -(int64_t)errno : (int64_t)r;
}

int64_t afw_os_write(afw_os_file f, const void *buf, size_t len, int append) {
    ssize_t r;
    (void)append; /* Kernel O_APPEND is synced via open() and afw_os_set_append(). */
    if (f == AFW_OS_FILE_INVALID) return -EBADF;
    if (len == 0) return 0;
    if (!buf) return -EFAULT;
    if (len > 0x7ffff000u) len = 0x7ffff000u;
    r = write((int)f, buf, len);
    return r < 0 ? -(int64_t)errno : (int64_t)r;
}

int64_t afw_os_lseek(afw_os_file f, int64_t off, int whence) {
    int w;
    off_t r;
    if (f == AFW_OS_FILE_INVALID) return -EBADF;
    if (whence == AFW_SEEK_SET) { if (off < 0) return -EINVAL; w = SEEK_SET; }
    else if (whence == AFW_SEEK_CUR) w = SEEK_CUR;
    else if (whence == AFW_SEEK_END) w = SEEK_END;
    else return -EINVAL;
    r = lseek((int)f, (off_t)off, w);
    return r < 0 ? -(int64_t)errno : (int64_t)r;
}

int afw_os_fstat(afw_os_file f, afw_os_stat_info *out) {
    struct stat st;
    if (f == AFW_OS_FILE_INVALID) return -EBADF;
    if (!out) return -EFAULT;
    if (fstat((int)f, &st) != 0) return -errno;
    fill_stat_from_posix(&st, out);
    return 0;
}

int afw_os_ftruncate(afw_os_file f, int64_t length) {
    if (f == AFW_OS_FILE_INVALID) return -EBADF;
    if (length < 0) return -EINVAL;
    return ftruncate((int)f, (off_t)length) == 0 ? 0 : -errno;
}

int afw_os_truncate(const char *path, int64_t length) {
    char mbuf[1024], *mheap = NULL;
    int rc, err;
    if (!path) return -EFAULT;
    if (length < 0) return -EINVAL;
    path = afw_os_resolve_mount(path, mbuf, sizeof mbuf, &mheap);
    rc = truncate(path, (off_t)length);
    err = rc != 0 ? errno : 0;
    free(mheap);
    return rc == 0 ? 0 : -err;
}

int afw_os_stat(const char *path, int nofollow, afw_os_stat_info *out) {
    struct stat st;
    char mbuf[1024], *mheap = NULL;
    int rc, err;
    if (!path || !out) return -EFAULT;
    path = afw_os_resolve_mount(path, mbuf, sizeof mbuf, &mheap);
    rc = nofollow ? lstat(path, &st) : stat(path, &st);
    err = rc != 0 ? errno : 0;
    free(mheap);
    if (rc != 0) return -err;
    fill_stat_from_posix(&st, out);
    return 0;
}

int afw_os_unlink(const char *path, int rmdir_flag) {
    char mbuf[1024], *mheap = NULL;
    int rc, err;
    if (!path) return -EFAULT;
    path = afw_os_resolve_mount(path, mbuf, sizeof mbuf, &mheap);
    rc = rmdir_flag ? rmdir(path) : unlink(path);
    err = rc != 0 ? errno : 0;
    free(mheap);
    return rc == 0 ? 0 : -err;
}

int afw_os_mkdir(const char *path, uint32_t mode) {
    char mbuf[1024], *mheap = NULL;
    int rc, err;
    if (!path) return -EFAULT;
    path = afw_os_resolve_mount(path, mbuf, sizeof mbuf, &mheap);
    rc = mkdir(path, (mode_t)(mode & 0777u));
    err = rc != 0 ? errno : 0;
    free(mheap);
    return rc == 0 ? 0 : -err;
}

int afw_os_rename(const char *oldpath, const char *newpath) {
    char obuf[1024], nbuf[1024], *oheap = NULL, *nheap = NULL;
    int rc, err;
    if (!oldpath || !newpath) return -EFAULT;
    oldpath = afw_os_resolve_mount(oldpath, obuf, sizeof obuf, &oheap);
    newpath = afw_os_resolve_mount(newpath, nbuf, sizeof nbuf, &nheap);
    rc = rename(oldpath, newpath);
    err = rc != 0 ? errno : 0;
    free(oheap);
    free(nheap);
    return rc == 0 ? 0 : -err;
}

int afw_os_setenv(const char *name, const char *val) {
    if (!name || !val) return -EINVAL;
    return setenv(name, val, 1) == 0 ? 0 : -errno;
}

int afw_os_symlink(const char *target, const char *linkpath) {
    if (!target || !linkpath) return -EFAULT;
    return symlink(target, linkpath) == 0 ? 0 : -errno;
}

int afw_os_junction(const char *target, const char *linkpath) {
    (void)target; (void)linkpath;
    return -ENOSYS;
}

int64_t afw_os_stdio_read(void *buf, size_t len) {
    return afw_os_read((afw_os_file)0, buf, len);
}

int64_t afw_os_stdio_write(int std_fd, const void *buf, size_t len, int append) {
    if (std_fd != 1 && std_fd != 2) return -EBADF;
    return afw_os_write((afw_os_file)std_fd, buf, len, append);
}

int afw_os_stdio_stat(int std_fd, afw_os_stat_info *out) {
    if (std_fd < 0 || std_fd > 2) return -EBADF;
    return afw_os_fstat((afw_os_file)std_fd, out);
}

int afw_os_set_append(afw_os_file f, int append) {
    int fl;
    if (f == AFW_OS_FILE_INVALID) return -EBADF;
    fl = fcntl((int)f, F_GETFL);
    if (fl < 0) return -errno;
    if (append) fl |= O_APPEND;
    else        fl &= ~O_APPEND;
    return fcntl((int)f, F_SETFL, fl) == 0 ? 0 : -errno;
}

int afw_os_stdio_set_append(int std_fd, int append) {
    if (std_fd < 0 || std_fd > 2) return -EBADF;
    return afw_os_set_append((afw_os_file)std_fd, append);
}

int afw_os_stdio_swap(int std_fd, afw_os_file new_f, afw_os_file *saved) {
    int dup_old;
    if ((std_fd != 1 && std_fd != 2) || new_f == AFW_OS_FILE_INVALID || !saved) return -EINVAL;
    dup_old = dup(std_fd);
    if (dup_old < 0) return -errno;
    if (dup2((int)new_f, std_fd) < 0) {
        int e = errno;
        close(dup_old);
        return -e;
    }
    *saved = (afw_os_file)dup_old;
    return 0;
}

int afw_os_stdio_restore(int std_fd, afw_os_file saved) {
    int rc;
    if ((std_fd != 1 && std_fd != 2) || saved == AFW_OS_FILE_INVALID) return -EINVAL;
    rc = dup2((int)saved, std_fd) < 0 ? -errno : 0;
    close((int)saved);
    return rc;
}

typedef struct { void (*fn)(void *); void *arg; } afw_posix_thr;
static void *afw_posix_thr_entry(void *p) {
    afw_posix_thr t = *(afw_posix_thr *)p;
    free(p);
    t.fn(t.arg);
    return NULL;
}

int afw_os_thread_start(void (*fn)(void *), void *arg, afw_os_thread *out) {
    afw_posix_thr *p;
    pthread_t *pt;
    int rc;
    if (!fn || !out) return -EINVAL;
    p = (afw_posix_thr *)malloc(sizeof *p);
    pt = (pthread_t *)malloc(sizeof *pt);
    if (!p || !pt) { free(p); free(pt); return -ENOMEM; }
    p->fn = fn; p->arg = arg;
    rc = pthread_create(pt, NULL, afw_posix_thr_entry, p);
    if (rc != 0) { free(p); free(pt); return -rc; }
    *out = (afw_os_thread)(uintptr_t)pt;
    return 0;
}

int afw_os_thread_join(afw_os_thread t) {
    pthread_t *pt = (pthread_t *)(uintptr_t)t;
    int rc = pthread_join(*pt, NULL);
    free(pt);
    return rc == 0 ? 0 : -rc;
}

int afw_os_filemap_ro(afw_os_file f, uint64_t aligned_off, size_t view_len,
                      int shared, void **view_base_out) {
    void *p;
    int flags;
    if (f == AFW_OS_FILE_INVALID || !view_len || !view_base_out) return -EINVAL;
    flags = shared ? MAP_SHARED : MAP_PRIVATE;
    p = mmap(NULL, view_len, PROT_READ, flags, (int)f, (off_t)aligned_off);
    if (p == MAP_FAILED) return -errno;
    *view_base_out = p;
    return 0;
}

int afw_os_filemap_rw(afw_os_file f, uint64_t aligned_off, size_t view_len,
                      int shared, void **view_base_out) {
    void *p;
    int flags;
    if (f == AFW_OS_FILE_INVALID || !view_len || !view_base_out) return -EINVAL;
    flags = shared ? MAP_SHARED : MAP_PRIVATE;
    p = mmap(NULL, view_len, PROT_READ | PROT_WRITE, flags, (int)f, (off_t)aligned_off);
    if (p == MAP_FAILED) return -errno;
    *view_base_out = p;
    return 0;
}

int afw_os_filemap_unmap(void *view_base, size_t view_len) {
    if (!view_base || !view_len) return -EINVAL;
    return munmap(view_base, view_len) == 0 ? 0 : -errno;
}

int afw_os_filemap_protect(void *addr, size_t len, int prot) {
    int lp;
    if (!addr || !len) return -EINVAL;
    if (prot & AFW_PROT_X) return -EACCES;
    lp = ((prot & AFW_PROT_R) ? PROT_READ : 0) | ((prot & AFW_PROT_W) ? PROT_WRITE : 0);
    return mprotect(addr, len, lp) == 0 ? 0 : -errno;
}

int afw_os_ww_reserve(uint64_t addr, uint64_t size, uint64_t *out, int *ww_out) {
    void *p;
    if (!size || !out || !ww_out) return -1;
    p = mmap((void *)(uintptr_t)addr, (size_t)size, PROT_NONE,
             MAP_PRIVATE | MAP_ANONYMOUS | MAP_NORESERVE | (addr ? MAP_FIXED_NOREPLACE : 0), -1, 0);
    if (p == MAP_FAILED) return -1;
    *out = (uint64_t)(uintptr_t)p;
    *ww_out = 0;
    return 0;
}

int afw_os_ww_get(uint64_t addr, uint64_t len, int reset,
                  void **addrs, size_t *count_io, uint32_t *gran_out) {
    (void)addr; (void)len; (void)reset; (void)addrs; (void)count_io; (void)gran_out;
    return -1;
}

int afw_os_ww_reset(uint64_t addr, uint64_t len) {
    (void)addr; (void)len;
    return -1;
}

uint32_t afw_os_current_tid(void) {
    return (uint32_t)syscall(SYS_gettid);
}

int afw_os_thread_spawn_detached(void (*fn)(void *), void *arg) {
    afw_posix_thr *p;
    pthread_t pt;
    int rc;
    if (!fn) return -EINVAL;
    p = (afw_posix_thr *)malloc(sizeof *p);
    if (!p) return -ENOMEM;
    p->fn = fn; p->arg = arg;
    rc = pthread_create(&pt, NULL, afw_posix_thr_entry, p);
    if (rc != 0) { free(p); return -rc; }
    pthread_detach(pt);
    return 0;
}

typedef struct {
    pthread_mutex_t mu;
    pthread_cond_t  cv;
    int signaled;
} afw_posix_event;

int afw_os_event_init(afw_os_event *ev) {
    afw_posix_event *e;
    if (!ev) return -EINVAL;
    e = (afw_posix_event *)calloc(1, sizeof *e);
    if (!e) return -ENOMEM;
    if (pthread_mutex_init(&e->mu, NULL) != 0) { free(e); return -ENOMEM; }
    if (pthread_cond_init(&e->cv, NULL) != 0) {
        pthread_mutex_destroy(&e->mu); free(e); return -ENOMEM;
    }
    *ev = (afw_os_event)(uintptr_t)e;
    return 0;
}

void afw_os_event_signal(afw_os_event ev) {
    afw_posix_event *e = (afw_posix_event *)(uintptr_t)ev;
    if (!e) return;
    pthread_mutex_lock(&e->mu);
    e->signaled = 1;
    pthread_cond_broadcast(&e->cv);
    pthread_mutex_unlock(&e->mu);
}

void afw_os_event_wait(afw_os_event ev) {
    afw_posix_event *e = (afw_posix_event *)(uintptr_t)ev;
    if (!e) return;
    pthread_mutex_lock(&e->mu);
    while (!e->signaled) pthread_cond_wait(&e->cv, &e->mu);
    pthread_mutex_unlock(&e->mu);
}

void afw_os_event_destroy(afw_os_event ev) {
    afw_posix_event *e = (afw_posix_event *)(uintptr_t)ev;
    if (!e) return;
    pthread_cond_destroy(&e->cv);
    pthread_mutex_destroy(&e->mu);
    free(e);
}

static pthread_once_t g_ctx_key_once = PTHREAD_ONCE_INIT;
static pthread_key_t g_ctx_key;
static int g_ctx_key_ok;
static void (*g_ctx_key_cb)(void *);

static void posix_ctx_key_dtor(void *p) {
    if (p && g_ctx_key_cb) g_ctx_key_cb(p);
}

static void posix_ctx_key_init(void) {
    if (pthread_key_create(&g_ctx_key, posix_ctx_key_dtor) == 0)
        g_ctx_key_ok = 1;
}

int afw_os_thread_ctx_fls_set(void (*release_cb)(void *), void *ctx) {
    if (!g_ctx_key_cb) g_ctx_key_cb = release_cb;
    pthread_once(&g_ctx_key_once, posix_ctx_key_init);
    if (!g_ctx_key_ok) return -1;
    return pthread_setspecific(g_ctx_key, ctx) == 0 ? 0 : -1;
}

void afw_os_atomic_store_i32(void *addr, int32_t val) {
    __atomic_store_n((int32_t *)addr, val, __ATOMIC_SEQ_CST);
}

int32_t afw_os_atomic_xchg_i32(int32_t *addr, int32_t val) {
    return __atomic_exchange_n(addr, val, __ATOMIC_ACQ_REL);
}

int32_t afw_os_atomic_add_i32(int32_t *addr, int32_t delta) {
    return __atomic_add_fetch(addr, delta, __ATOMIC_SEQ_CST);
}

int32_t afw_os_atomic_cmpxchg_i32(int32_t *addr, int32_t expected, int32_t desired) {
    int32_t cur = expected;
    (void)__atomic_compare_exchange_n(addr, &cur, desired, 0, __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST);
    return cur;
}

int32_t afw_os_atomic_load_i32(const int32_t *addr) {
    return __atomic_load_n(addr, __ATOMIC_SEQ_CST);
}

uintptr_t afw_os_atomic_xchg_uptr(uintptr_t *addr, uintptr_t val) {
    return __atomic_exchange_n(addr, val, __ATOMIC_ACQ_REL);
}

void afw_os_atomic_store_uptr(uintptr_t *addr, uintptr_t val) {
    __atomic_store_n(addr, val, __ATOMIC_SEQ_CST);
}

uintptr_t afw_os_atomic_load_uptr(const uintptr_t *addr) {
    return __atomic_load_n(addr, __ATOMIC_SEQ_CST);
}

void *afw_os_aligned_alloc_zero(size_t align, size_t size) {
    void *p = NULL;
    if (size == 0 || align == 0 || (align & (align - 1)) != 0) return NULL;
    if (align < sizeof(void *)) align = sizeof(void *);
    if (posix_memalign(&p, align, size) != 0) return NULL;
    memset(p, 0, size);
    return p;
}

void afw_os_aligned_free(void *p) {
    free(p);
}

static pthread_once_t g_dtv_key_once = PTHREAD_ONCE_INIT;
static pthread_key_t g_dtv_key;
static int32_t g_dtv_key_ok = 0;
static uintptr_t g_dtv_key_cb = 0;

static void posix_dtv_key_dtor(void *p) {
    void (*cb)(void *) = (void (*)(void *))afw_os_atomic_load_uptr(&g_dtv_key_cb);
    if (p && cb) cb(p);
}

static void posix_dtv_key_init(void) {
    if (pthread_key_create(&g_dtv_key, posix_dtv_key_dtor) == 0)
        afw_os_atomic_store_i32(&g_dtv_key_ok, 1);
}

#ifdef AFW_TEST
static int32_t g_test_fail_dtv_fls_clear = 0;
void afw_os_test_fail_dtv_fls_clear(int count) {
    afw_os_atomic_store_i32(&g_test_fail_dtv_fls_clear, (int32_t)count);
}
static int consume_dtv_clear_fault(void) {
    for (;;) {
        int32_t cur = afw_os_atomic_load_i32(&g_test_fail_dtv_fls_clear);
        if (cur <= 0) return 0;
        if (afw_os_atomic_cmpxchg_i32(&g_test_fail_dtv_fls_clear, cur, cur - 1) == cur)
            return 1;
    }
}
#endif

int afw_os_dtv_fls_set(void (*release_cb)(void *), void *dtv) {
    if (!release_cb && !dtv) {
#ifdef AFW_TEST
        if (consume_dtv_clear_fault()) return -1;
#endif
        if (!afw_os_atomic_load_i32(&g_dtv_key_ok)) return 0;
        return pthread_setspecific(g_dtv_key, NULL) == 0 ? 0 : -1;
    }
    if (release_cb)
        afw_os_atomic_store_uptr(&g_dtv_key_cb, (uintptr_t)release_cb);
    pthread_once(&g_dtv_key_once, posix_dtv_key_init);
    if (!afw_os_atomic_load_i32(&g_dtv_key_ok)) return -1;
    return pthread_setspecific(g_dtv_key, dtv) == 0 ? 0 : -1;
}

void afw_os_wake_address_all(void *addr) {
    (void)syscall(SYS_futex, addr, 1 /* FUTEX_WAKE */, INT_MAX, NULL, NULL, 0);
}

void afw_os_exit_thread(int code) {
    (void)code;
    pthread_exit(NULL);
}

int afw_os_clone_supported(void) {
    return 0;
}

void afw_os_clone_enter_bionic(afw_os_clone_trampoline *t) {
    (void)t;
    abort();
}

void afw_os_clone_exit_on_host(afw_os_clone_trampoline *t, void *ctx,
                               int exit_code, void (*fn)(void *, int)) {
    (void)t; (void)ctx; (void)exit_code; (void)fn;
    abort();
}

int afw_os_is_current_stack(uint64_t addr, uint64_t len) {
    (void)addr; (void)len;
    return 0;
}

int afw_os_current_stack_limits(uint64_t *lo_out, uint64_t *hi_out) {
    (void)lo_out; (void)hi_out;
    return -1;
}

uint32_t afw_os_current_pid(void) {
    return (uint32_t)getpid();
}

int afw_os_build_proc_maps(char **buf_out, size_t *len_out) {
    (void)buf_out; (void)len_out;
    return -1; /* Linux uses real /proc/self/maps via afw_os_open */
}

int afw_os_build_dirents64(const char *path, char **buf_out, size_t *len_out) {
    DIR *d;
    struct dirent *e;
    char *buf = NULL;
    char mbuf[1024], *mheap = NULL;
    size_t len = 0, cap = 0;
    int err;
    if (!path || !buf_out || !len_out) return -EINVAL;
    path = afw_os_resolve_mount(path, mbuf, sizeof mbuf, &mheap);
    d = opendir(path);
    err = !d ? errno : 0;
    free(mheap);
    if (!d) return -err;
    while ((e = readdir(d)) != NULL) {
        size_t nlen = strlen(e->d_name);
        size_t rec = (19 + nlen + 1 + 7) & ~(size_t)7;
        unsigned char *dst;
        uint64_t ino = (uint64_t)e->d_ino;
        uint64_t off;
        uint16_t reclen = (uint16_t)rec;
        if (len + rec > cap) {
            size_t nc = cap ? cap * 2 : 4096;
            char *nb;
            while (nc < len + rec) nc *= 2;
            nb = (char *)realloc(buf, nc);
            if (!nb) { closedir(d); free(buf); return -ENOMEM; }
            buf = nb; cap = nc;
        }
        dst = (unsigned char *)(buf + len);
        memset(dst, 0, rec);
        off = (uint64_t)(len + rec);
        memcpy(dst + 0, &ino, 8);
        memcpy(dst + 8, &off, 8);
        memcpy(dst + 16, &reclen, 2);
        dst[18] = (uint8_t)e->d_type;
        memcpy(dst + 19, e->d_name, nlen + 1);
        len += rec;
    }
    closedir(d);
    if (!buf) { buf = (char *)calloc(1, 1); len = 0; }
    *buf_out = buf;
    *len_out = len;
    return buf ? 0 : -ENOMEM;
}

int afw_os_get_utf8_argv(int *argc_out, char ***argv_out) {
    (void)argc_out;
    (void)argv_out;
    return 0;
}

char **afw_os_get_utf8_environ(void) {
    extern char **environ;
    return environ;
}

int afw_os_file_exists(const char *utf8_path) {
    struct stat st;
    char mbuf[1024], *mheap = NULL;
    int ok;
    if (!utf8_path || !utf8_path[0]) return 0;
    utf8_path = afw_os_resolve_mount(utf8_path, mbuf, sizeof mbuf, &mheap);
    ok = (stat(utf8_path, &st) == 0 && S_ISREG(st.st_mode)) ? 1 : 0;
    free(mheap);
    return ok;
}

void *afw_os_fopen_utf8(const char *utf8_path, const char *mode) {
    char mbuf[1024], *mheap = NULL;
    FILE *f;
    if (!utf8_path || !utf8_path[0] || !mode || !mode[0]) return NULL;
    utf8_path = afw_os_resolve_mount(utf8_path, mbuf, sizeof mbuf, &mheap);
    f = fopen(utf8_path, mode);
    free(mheap);
    return (void *)f;
}
int afw_os_resolve_guest_path(const char *guest_path, char *out, size_t cap) {
    char mbuf[1024], *mheap = NULL;
    const char *p;
    size_t len;
    if (!guest_path || !out || cap == 0) return -1;
    p = afw_os_resolve_mount(guest_path, mbuf, sizeof mbuf, &mheap);
    len = strlen(p);
    if (len + 1 > cap) {
        free(mheap);
        return -1;
    }
    memcpy(out, p, len + 1);
    free(mheap);
    return 0;
}

int afw_os_rename_replace(const char *src_utf8, const char *dst_utf8) {
    return afw_os_rename(src_utf8, dst_utf8);
}
#endif
