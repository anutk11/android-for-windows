/*
 * ipc_hybrid.c - Stage 7 Hybrid Binder & System Services IPC.
 *
 * Three-tier transport selection:
 *   1. Direct in-process call (0 copies, sub-microsecond) when same-process & trusted.
 *   2. Authenticated control channel: Win32 Named Pipes (PIPE_REJECT_REMOTE_CLIENTS)
 *      on Windows, POSIX AF_UNIX stream socket on Linux/ASan host.
 *   3. Shared Memory bulk section (CreateFileMappingW / POSIX shm) for payloads
 *      >= AFW_IPC_MAX_INLINE_BYTES so large bitmaps/parcels/CursorWindows avoid
 *      repeated pipe copies.
 *
 * Missing or unregistered services ALWAYS return AFW_IPC_ERR_NOT_FOUND (never fake OK).
 */
#if !defined(_WIN32) && !defined(_GNU_SOURCE)
#define _GNU_SOURCE
#endif

#include "ipc_hybrid.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
static SRWLOCK g_ipc_lock = SRWLOCK_INIT;
#define ILOCK()   AcquireSRWLockExclusive(&g_ipc_lock)
#define IUNLOCK() ReleaseSRWLockExclusive(&g_ipc_lock)
static uint32_t current_pid(void) { return (uint32_t)GetCurrentProcessId(); }
#else
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <unistd.h>
static pthread_mutex_t g_ipc_lock = PTHREAD_MUTEX_INITIALIZER;
#define ILOCK()   pthread_mutex_lock(&g_ipc_lock)
#define IUNLOCK() pthread_mutex_unlock(&g_ipc_lock)
static uint32_t current_pid(void) { return (uint32_t)getpid(); }
#endif

#define MAX_SERVICES 64
#define WIRE_MAGIC   0x41465749u /* 'AFWI' */

typedef struct {
    char               name[64];
    afw_ipc_handler_fn handler;
    void              *ud;
    int                in_use;
} svc_slot;

static svc_slot g_svcs[MAX_SERVICES];
static afw_ipc_stats_t g_stats;
static uint32_t g_shm_seq;

typedef struct {
    uint32_t magic;
    uint32_t code;
    uint32_t flags;      /* bit 0: payload in SHM */
    uint32_t payload_len;
    uint32_t max_resp_len;
    char     shm_name[96];
} wire_req_hdr;

typedef struct {
    uint32_t magic;
    int32_t  status;
    uint32_t flags;      /* bit 0: response in SHM */
    uint32_t resp_len;
    char     shm_name[96];
} wire_resp_hdr;

static int valid_name(const char *s) {
    size_t i, n;
    if (!s || !s[0]) return 0;
    n = strlen(s);
    if (n >= 60) return 0;
    for (i = 0; i < n; i++) {
        unsigned char c = (unsigned char)s[i];
        if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
              (c >= '0' && c <= '9') || c == '_' || c == '.' || c == '-')) {
            return 0;
        }
    }
    return 1;
}

void afw_ipc_reset_for_test(void) {
    ILOCK();
    memset(g_svcs, 0, sizeof g_svcs);
    memset(&g_stats, 0, sizeof g_stats);
    IUNLOCK();
}

int afw_ipc_register_service(const char *name, afw_ipc_handler_fn handler, void *ud) {
    int i, free_idx = -1;
    if (!valid_name(name) || !handler) return AFW_IPC_ERR_INVALID;
    ILOCK();
    for (i = 0; i < MAX_SERVICES; i++) {
        if (g_svcs[i].in_use && strcmp(g_svcs[i].name, name) == 0) {
            g_svcs[i].handler = handler;
            g_svcs[i].ud = ud;
            IUNLOCK();
            return AFW_IPC_OK;
        }
        if (!g_svcs[i].in_use && free_idx < 0) free_idx = i;
    }
    if (free_idx < 0) {
        IUNLOCK();
        return AFW_IPC_ERR_NOMEM;
    }
    snprintf(g_svcs[free_idx].name, sizeof g_svcs[free_idx].name, "%s", name);
    g_svcs[free_idx].handler = handler;
    g_svcs[free_idx].ud = ud;
    g_svcs[free_idx].in_use = 1;
    IUNLOCK();
    return AFW_IPC_OK;
}

int afw_ipc_unregister_service(const char *name) {
    int i;
    if (!name) return AFW_IPC_ERR_INVALID;
    ILOCK();
    for (i = 0; i < MAX_SERVICES; i++) {
        if (g_svcs[i].in_use && strcmp(g_svcs[i].name, name) == 0) {
            memset(&g_svcs[i], 0, sizeof g_svcs[i]);
            IUNLOCK();
            return AFW_IPC_OK;
        }
    }
    IUNLOCK();
    return AFW_IPC_ERR_NOT_FOUND;
}

int afw_ipc_has_service(const char *name) {
    int i, found = 0;
    if (!name) return 0;
    ILOCK();
    for (i = 0; i < MAX_SERVICES; i++) {
        if (g_svcs[i].in_use && strcmp(g_svcs[i].name, name) == 0) {
            found = 1;
            break;
        }
    }
    IUNLOCK();
    return found;
}

int afw_ipc_call_direct(const char *service_name, uint32_t code,
                        const uint8_t *req, size_t req_len,
                        uint8_t *resp, size_t *resp_len_inout) {
    afw_ipc_handler_fn fn = NULL;
    void *ud = NULL;
    int i, rc;
    size_t out_len = resp_len_inout ? *resp_len_inout : 0;

    if (!service_name || !service_name[0]) return AFW_IPC_ERR_INVALID;
    ILOCK();
    for (i = 0; i < MAX_SERVICES; i++) {
        if (g_svcs[i].in_use && strcmp(g_svcs[i].name, service_name) == 0) {
            fn = g_svcs[i].handler;
            ud = g_svcs[i].ud;
            break;
        }
    }
    IUNLOCK();

    if (!fn) return AFW_IPC_ERR_NOT_FOUND;
    rc = fn(code, req, req_len, resp, &out_len, ud);
    if (resp_len_inout) *resp_len_inout = out_len;

    ILOCK();
    g_stats.direct_calls += 1;
    g_stats.bytes_transferred += req_len + (rc == AFW_IPC_OK ? out_len : 0);
    IUNLOCK();
    return rc;
}

void afw_ipc_get_stats(afw_ipc_stats_t *out) {
    if (!out) return;
    ILOCK();
    *out = g_stats;
    IUNLOCK();
}

/* ---- Shared Memory Primitive ---- */

int afw_shm_create(const char *name, size_t size, afw_shm_region_t *out) {
    if (!name || !name[0] || size == 0 || size > AFW_IPC_MAX_SHM_BYTES || !out)
        return AFW_IPC_ERR_INVALID;
    memset(out, 0, sizeof *out);
#if defined(_WIN32)
    snprintf(out->name, sizeof out->name, "Local\\%s", name);
    HANDLE h = CreateFileMappingA(INVALID_HANDLE_VALUE, NULL, PAGE_READWRITE,
                                  (DWORD)((uint64_t)size >> 32), (DWORD)(size & 0xFFFFFFFFu),
                                  out->name);
    if (!h) return AFW_IPC_ERR_IO;
    void *p = MapViewOfFile(h, FILE_MAP_ALL_ACCESS, 0, 0, size);
    if (!p) { CloseHandle(h); return AFW_IPC_ERR_IO; }
    out->ptr = p;
    out->size = size;
    out->handle = (intptr_t)h;
    out->is_owner = 1;
    return AFW_IPC_OK;
#else
    snprintf(out->name, sizeof out->name, "/%s", name);
    int fd = shm_open(out->name, O_CREAT | O_RDWR, 0600);
    if (fd < 0) return AFW_IPC_ERR_IO;
    if (ftruncate(fd, (off_t)size) != 0) {
        close(fd);
        shm_unlink(out->name);
        return AFW_IPC_ERR_IO;
    }
    void *p = mmap(NULL, size, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    if (p == MAP_FAILED) {
        close(fd);
        shm_unlink(out->name);
        return AFW_IPC_ERR_IO;
    }
    out->ptr = p;
    out->size = size;
    out->handle = (intptr_t)fd;
    out->is_owner = 1;
    return AFW_IPC_OK;
#endif
}

int afw_shm_open(const char *name, size_t size, afw_shm_region_t *out) {
    if (!name || !name[0] || size == 0 || size > AFW_IPC_MAX_SHM_BYTES || !out)
        return AFW_IPC_ERR_INVALID;
    memset(out, 0, sizeof *out);
#if defined(_WIN32)
    snprintf(out->name, sizeof out->name, "%s", name);
    HANDLE h = OpenFileMappingA(FILE_MAP_ALL_ACCESS, FALSE, out->name);
    if (!h) return AFW_IPC_ERR_IO;
    void *p = MapViewOfFile(h, FILE_MAP_ALL_ACCESS, 0, 0, size);
    if (!p) { CloseHandle(h); return AFW_IPC_ERR_IO; }
    out->ptr = p;
    out->size = size;
    out->handle = (intptr_t)h;
    out->is_owner = 0;
    return AFW_IPC_OK;
#else
    snprintf(out->name, sizeof out->name, "%s", name);
    int fd = shm_open(out->name, O_RDWR, 0600);
    if (fd < 0) return AFW_IPC_ERR_IO;
    void *p = mmap(NULL, size, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    if (p == MAP_FAILED) {
        close(fd);
        return AFW_IPC_ERR_IO;
    }
    out->ptr = p;
    out->size = size;
    out->handle = (intptr_t)fd;
    out->is_owner = 0;
    return AFW_IPC_OK;
#endif
}

void afw_shm_close(afw_shm_region_t *reg) {
    if (!reg) return;
#if defined(_WIN32)
    if (reg->ptr) UnmapViewOfFile(reg->ptr);
    if (reg->handle) CloseHandle((HANDLE)reg->handle);
#else
    if (reg->ptr && reg->size > 0) munmap(reg->ptr, reg->size);
    if (reg->handle >= 0 && reg->size > 0) close((int)reg->handle);
    if (reg->is_owner && reg->name[0]) shm_unlink(reg->name);
#endif
    memset(reg, 0, sizeof *reg);
}

/* ---- Control Channel (Win32 Named Pipe / POSIX AF_UNIX) + SHM Promotion ---- */

struct afw_ipc_server {
    char               address[96];
    afw_ipc_handler_fn handler;
    void              *ud;
    volatile int       stop;
#if defined(_WIN32)
    HANDLE             thread;
#else
    int                listen_fd;
    pthread_t          thread;
#endif
};

static int handle_wire_transaction(afw_ipc_server_t *srv,
                                   const wire_req_hdr *rq,
                                   const uint8_t *inline_req,
                                   wire_resp_hdr *rp,
                                   uint8_t **inline_resp_out) {
    afw_shm_region_t req_shm;
    const uint8_t *req_ptr = inline_req;
    size_t req_len = rq->payload_len;
    size_t max_resp = rq->max_resp_len > AFW_IPC_MAX_SHM_BYTES ? AFW_IPC_MAX_SHM_BYTES : rq->max_resp_len;
    uint8_t *resp_buf = NULL;
    size_t resp_len = max_resp;
    int rc;

    memset(&req_shm, 0, sizeof req_shm);
    memset(rp, 0, sizeof *rp);
    rp->magic = WIRE_MAGIC;
    *inline_resp_out = NULL;

    if (rq->magic != WIRE_MAGIC || req_len > AFW_IPC_MAX_SHM_BYTES) {
        rp->status = AFW_IPC_ERR_INVALID;
        return 0;
    }

    if (rq->flags & 1u) {
        if (afw_shm_open(rq->shm_name, req_len, &req_shm) != AFW_IPC_OK) {
            rp->status = AFW_IPC_ERR_IO;
            return 0;
        }
        req_ptr = (const uint8_t *)req_shm.ptr;
    }

    if (max_resp > 0) {
        resp_buf = (uint8_t *)malloc(max_resp);
        if (!resp_buf) {
            if (rq->flags & 1u) afw_shm_close(&req_shm);
            rp->status = AFW_IPC_ERR_NOMEM;
            return 0;
        }
    }

    rc = srv->handler(rq->code, req_ptr, req_len, resp_buf, &resp_len, srv->ud);
    if (rq->flags & 1u) afw_shm_close(&req_shm);

    if (rc != AFW_IPC_OK) {
        free(resp_buf);
        rp->status = rc;
        rp->resp_len = 0;
        return 0;
    }
    if (resp_len > max_resp) {
        free(resp_buf);
        rp->status = AFW_IPC_ERR_TOO_LARGE;
        return 0;
    }
    rp->status = AFW_IPC_OK;
    rp->resp_len = (uint32_t)resp_len;
    *inline_resp_out = resp_buf;
    return 0;
}

#if defined(_WIN32)

static int pipe_read_exact(HANDLE h, void *buf, size_t n) {
    uint8_t *p = (uint8_t *)buf;
    size_t got = 0;
    while (got < n) {
        DWORD rd = 0;
        DWORD chunk = (DWORD)((n - got) > 65536u ? 65536u : (n - got));
        if (!ReadFile(h, p + got, chunk, &rd, NULL) || rd == 0) return -1;
        got += rd;
    }
    return 0;
}

static int pipe_write_exact(HANDLE h, const void *buf, size_t n) {
    const uint8_t *p = (const uint8_t *)buf;
    size_t sent = 0;
    while (sent < n) {
        DWORD wr = 0;
        DWORD chunk = (DWORD)((n - sent) > 65536u ? 65536u : (n - sent));
        if (!WriteFile(h, p + sent, chunk, &wr, NULL) || wr == 0) return -1;
        sent += wr;
    }
    return 0;
}

static DWORD WINAPI win_server_loop(LPVOID arg) {
    afw_ipc_server_t *srv = (afw_ipc_server_t *)arg;
    HANDLE hp = CreateNamedPipeA(
        srv->address,
        PIPE_ACCESS_DUPLEX,
        PIPE_TYPE_BYTE | PIPE_READMODE_BYTE | PIPE_WAIT | PIPE_REJECT_REMOTE_CLIENTS,
        PIPE_UNLIMITED_INSTANCES, 65536, 65536, 0, NULL);
    if (hp == INVALID_HANDLE_VALUE) return 0;

    while (!srv->stop) {
        BOOL ok = ConnectNamedPipe(hp, NULL) ? TRUE : (GetLastError() == ERROR_PIPE_CONNECTED);
        if (ok && !srv->stop) {
            wire_req_hdr rq;
            if (pipe_read_exact(hp, &rq, sizeof rq) == 0) {
                uint8_t *in_buf = NULL;
                int rd_ok = 1;
                if (!(rq.flags & 1u) && rq.payload_len > 0 && rq.payload_len <= AFW_IPC_MAX_INLINE_BYTES) {
                    in_buf = (uint8_t *)malloc(rq.payload_len);
                    if (!in_buf || pipe_read_exact(hp, in_buf, rq.payload_len) != 0) rd_ok = 0;
                } else if (!(rq.flags & 1u) && rq.payload_len > AFW_IPC_MAX_INLINE_BYTES) {
                    rd_ok = 0;
                }
                if (rd_ok) {
                    wire_resp_hdr rp;
                    uint8_t *resp_buf = NULL;
                    handle_wire_transaction(srv, &rq, in_buf, &rp, &resp_buf);
                    (void)pipe_write_exact(hp, &rp, sizeof rp);
                    if (rp.status == AFW_IPC_OK && rp.resp_len > 0 && resp_buf) {
                        (void)pipe_write_exact(hp, resp_buf, rp.resp_len);
                    }
                    free(resp_buf);
                }
                free(in_buf);
            }
            FlushFileBuffers(hp);
        }
        DisconnectNamedPipe(hp);
    }
    CloseHandle(hp);
    return 0;
}

afw_ipc_server_t *afw_ipc_server_start(const char *endpoint_name,
                                       afw_ipc_handler_fn handler,
                                       void *ud) {
    afw_ipc_server_t *srv;
    if (!valid_name(endpoint_name) || !handler) return NULL;
    srv = (afw_ipc_server_t *)calloc(1, sizeof *srv);
    if (!srv) return NULL;
    snprintf(srv->address, sizeof srv->address, "\\\\.\\pipe\\afw_ipc_%u_%s",
             current_pid(), endpoint_name);
    srv->handler = handler;
    srv->ud = ud;
    srv->thread = CreateThread(NULL, 0, win_server_loop, srv, 0, NULL);
    if (!srv->thread) { free(srv); return NULL; }
    Sleep(15); /* allow initial CreateNamedPipe to enter listen state */
    return srv;
}

void afw_ipc_server_stop(afw_ipc_server_t *srv) {
    HANDLE wake;
    if (!srv) return;
    srv->stop = 1;
    wake = CreateFileA(srv->address, GENERIC_READ | GENERIC_WRITE, 0, NULL, OPEN_EXISTING, 0, NULL);
    if (wake != INVALID_HANDLE_VALUE) CloseHandle(wake);
    if (srv->thread) {
        WaitForSingleObject(srv->thread, 3000);
        CloseHandle(srv->thread);
    }
    free(srv);
}

int afw_ipc_call_remote(const char *endpoint_address, uint32_t code,
                        const uint8_t *req, size_t req_len,
                        uint8_t *resp, size_t *resp_len_inout,
                        int allow_shm,
                        afw_ipc_transport_t *used_transport_out) {
    HANDLE hp;
    wire_req_hdr rq;
    wire_resp_hdr rp;
    afw_shm_region_t shm;
    int use_shm = 0;
    size_t max_resp = resp_len_inout ? *resp_len_inout : 0;

    if (!endpoint_address || !endpoint_address[0] || req_len > AFW_IPC_MAX_SHM_BYTES)
        return AFW_IPC_ERR_INVALID;
    if (!allow_shm && req_len > AFW_IPC_MAX_INLINE_BYTES)
        return AFW_IPC_ERR_TOO_LARGE;

    memset(&rq, 0, sizeof rq);
    memset(&shm, 0, sizeof shm);
    rq.magic = WIRE_MAGIC;
    rq.code = code;
    rq.payload_len = (uint32_t)req_len;
    rq.max_resp_len = (uint32_t)(max_resp > AFW_IPC_MAX_SHM_BYTES ? AFW_IPC_MAX_SHM_BYTES : max_resp);

    if (allow_shm && req_len >= AFW_IPC_MAX_INLINE_BYTES) {
        char sname[48];
        uint32_t seq;
        ILOCK(); seq = ++g_shm_seq; IUNLOCK();
        snprintf(sname, sizeof sname, "afw_shm_%u_%u", current_pid(), seq);
        if (afw_shm_create(sname, req_len, &shm) != AFW_IPC_OK) return AFW_IPC_ERR_IO;
        memcpy(shm.ptr, req, req_len);
        rq.flags = 1u;
        snprintf(rq.shm_name, sizeof rq.shm_name, "%s", shm.name);
        use_shm = 1;
    }

    hp = INVALID_HANDLE_VALUE;
    {
        int tries;
        for (tries = 0; tries < 20; tries++) {
            hp = CreateFileA(endpoint_address, GENERIC_READ | GENERIC_WRITE, 0, NULL, OPEN_EXISTING, 0, NULL);
            if (hp != INVALID_HANDLE_VALUE) break;
            if (GetLastError() == ERROR_PIPE_BUSY) {
                WaitNamedPipeA(endpoint_address, 500);
                continue;
            }
            break;
        }
    }
    if (hp == INVALID_HANDLE_VALUE) {
        if (use_shm) afw_shm_close(&shm);
        return AFW_IPC_ERR_NOT_FOUND;
    }

    if (pipe_write_exact(hp, &rq, sizeof rq) != 0 ||
        (!use_shm && req_len > 0 && pipe_write_exact(hp, req, req_len) != 0) ||
        pipe_read_exact(hp, &rp, sizeof rp) != 0) {
        CloseHandle(hp);
        if (use_shm) afw_shm_close(&shm);
        return AFW_IPC_ERR_IO;
    }
    if (rp.status == AFW_IPC_OK && rp.resp_len > 0) {
        if (!resp || rp.resp_len > max_resp || pipe_read_exact(hp, resp, rp.resp_len) != 0) {
            CloseHandle(hp);
            if (use_shm) afw_shm_close(&shm);
            return AFW_IPC_ERR_IO;
        }
    }
    CloseHandle(hp);
    if (use_shm) afw_shm_close(&shm);
    if (resp_len_inout) *resp_len_inout = rp.resp_len;
    if (used_transport_out) *used_transport_out = use_shm ? AFW_IPC_TRANSPORT_SHM : AFW_IPC_TRANSPORT_PIPE;

    ILOCK();
    if (use_shm) { g_stats.shm_calls += 1; g_stats.copy_ops += 1; }
    else         { g_stats.pipe_calls += 1; g_stats.copy_ops += 2; }
    g_stats.bytes_transferred += req_len + (rp.status == AFW_IPC_OK ? rp.resp_len : 0);
    IUNLOCK();
    return rp.status;
}

#else /* POSIX host (Linux ASan+UBSan+LSan) */

static int fd_read_exact(int fd, void *buf, size_t n) {
    uint8_t *p = (uint8_t *)buf;
    size_t got = 0;
    while (got < n) {
        ssize_t r = read(fd, p + got, n - got);
        if (r < 0 && errno == EINTR) continue;
        if (r <= 0) return -1;
        got += (size_t)r;
    }
    return 0;
}

static int fd_write_exact(int fd, const void *buf, size_t n) {
    const uint8_t *p = (const uint8_t *)buf;
    size_t sent = 0;
    while (sent < n) {
        ssize_t w = write(fd, p + sent, n - sent);
        if (w < 0 && errno == EINTR) continue;
        if (w <= 0) return -1;
        sent += (size_t)w;
    }
    return 0;
}

static void *posix_server_loop(void *arg) {
    afw_ipc_server_t *srv = (afw_ipc_server_t *)arg;
    while (!srv->stop) {
        int cfd = accept(srv->listen_fd, NULL, NULL);
        if (cfd < 0) {
            if (errno == EINTR) continue;
            break;
        }
        if (!srv->stop) {
            wire_req_hdr rq;
            if (fd_read_exact(cfd, &rq, sizeof rq) == 0) {
                uint8_t *in_buf = NULL;
                int rd_ok = 1;
                if (!(rq.flags & 1u) && rq.payload_len > 0 && rq.payload_len <= AFW_IPC_MAX_INLINE_BYTES) {
                    in_buf = (uint8_t *)malloc(rq.payload_len);
                    if (!in_buf || fd_read_exact(cfd, in_buf, rq.payload_len) != 0) rd_ok = 0;
                } else if (!(rq.flags & 1u) && rq.payload_len > AFW_IPC_MAX_INLINE_BYTES) {
                    rd_ok = 0;
                }
                if (rd_ok) {
                    wire_resp_hdr rp;
                    uint8_t *resp_buf = NULL;
                    handle_wire_transaction(srv, &rq, in_buf, &rp, &resp_buf);
                    (void)fd_write_exact(cfd, &rp, sizeof rp);
                    if (rp.status == AFW_IPC_OK && rp.resp_len > 0 && resp_buf) {
                        (void)fd_write_exact(cfd, resp_buf, rp.resp_len);
                    }
                    free(resp_buf);
                }
                free(in_buf);
            }
        }
        close(cfd);
    }
    return NULL;
}

afw_ipc_server_t *afw_ipc_server_start(const char *endpoint_name,
                                       afw_ipc_handler_fn handler,
                                       void *ud) {
    afw_ipc_server_t *srv;
    struct sockaddr_un sa;
    int fd;
    if (!valid_name(endpoint_name) || !handler) return NULL;
    srv = (afw_ipc_server_t *)calloc(1, sizeof *srv);
    if (!srv) return NULL;
    snprintf(srv->address, sizeof srv->address, "/tmp/afw_ipc_%u_%s.sock",
             current_pid(), endpoint_name);
    unlink(srv->address);
    fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0) { free(srv); return NULL; }
    memset(&sa, 0, sizeof sa);
    sa.sun_family = AF_UNIX;
    snprintf(sa.sun_path, sizeof sa.sun_path, "%s", srv->address);
    if (bind(fd, (struct sockaddr *)&sa, sizeof sa) != 0 ||
        chmod(srv->address, 0600) != 0 ||
        listen(fd, 8) != 0) {
        close(fd);
        unlink(srv->address);
        free(srv);
        return NULL;
    }
    srv->listen_fd = fd;
    srv->handler = handler;
    srv->ud = ud;
    if (pthread_create(&srv->thread, NULL, posix_server_loop, srv) != 0) {
        close(fd);
        unlink(srv->address);
        free(srv);
        return NULL;
    }
    return srv;
}

void afw_ipc_server_stop(afw_ipc_server_t *srv) {
    struct sockaddr_un sa;
    int wfd;
    if (!srv) return;
    srv->stop = 1;
    wfd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (wfd >= 0) {
        memset(&sa, 0, sizeof sa);
        sa.sun_family = AF_UNIX;
        snprintf(sa.sun_path, sizeof sa.sun_path, "%s", srv->address);
        (void)connect(wfd, (struct sockaddr *)&sa, sizeof sa);
        close(wfd);
    }
    pthread_join(srv->thread, NULL);
    close(srv->listen_fd);
    unlink(srv->address);
    free(srv);
}

int afw_ipc_call_remote(const char *endpoint_address, uint32_t code,
                        const uint8_t *req, size_t req_len,
                        uint8_t *resp, size_t *resp_len_inout,
                        int allow_shm,
                        afw_ipc_transport_t *used_transport_out) {
    int fd;
    struct sockaddr_un sa;
    wire_req_hdr rq;
    wire_resp_hdr rp;
    afw_shm_region_t shm;
    int use_shm = 0;
    size_t max_resp = resp_len_inout ? *resp_len_inout : 0;

    if (!endpoint_address || !endpoint_address[0] || req_len > AFW_IPC_MAX_SHM_BYTES)
        return AFW_IPC_ERR_INVALID;
    if (!allow_shm && req_len > AFW_IPC_MAX_INLINE_BYTES)
        return AFW_IPC_ERR_TOO_LARGE;

    memset(&rq, 0, sizeof rq);
    memset(&shm, 0, sizeof shm);
    rq.magic = WIRE_MAGIC;
    rq.code = code;
    rq.payload_len = (uint32_t)req_len;
    rq.max_resp_len = (uint32_t)(max_resp > AFW_IPC_MAX_SHM_BYTES ? AFW_IPC_MAX_SHM_BYTES : max_resp);

    if (allow_shm && req_len >= AFW_IPC_MAX_INLINE_BYTES) {
        char sname[48];
        uint32_t seq;
        ILOCK(); seq = ++g_shm_seq; IUNLOCK();
        snprintf(sname, sizeof sname, "afw_shm_%u_%u", current_pid(), seq);
        if (afw_shm_create(sname, req_len, &shm) != AFW_IPC_OK) return AFW_IPC_ERR_IO;
        memcpy(shm.ptr, req, req_len);
        rq.flags = 1u;
        snprintf(rq.shm_name, sizeof rq.shm_name, "%s", shm.name);
        use_shm = 1;
    }

    fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0) {
        if (use_shm) afw_shm_close(&shm);
        return AFW_IPC_ERR_IO;
    }
    if (strlen(endpoint_address) >= sizeof sa.sun_path) {
        close(fd);
        if (use_shm) afw_shm_close(&shm);
        return AFW_IPC_ERR_INVALID;
    }
    memset(&sa, 0, sizeof sa);
    sa.sun_family = AF_UNIX;
    memcpy(sa.sun_path, endpoint_address, strlen(endpoint_address) + 1);
    if (connect(fd, (struct sockaddr *)&sa, sizeof sa) != 0) {
        close(fd);
        if (use_shm) afw_shm_close(&shm);
        return AFW_IPC_ERR_NOT_FOUND;
    }

    if (fd_write_exact(fd, &rq, sizeof rq) != 0 ||
        (!use_shm && req_len > 0 && fd_write_exact(fd, req, req_len) != 0) ||
        fd_read_exact(fd, &rp, sizeof rp) != 0) {
        close(fd);
        if (use_shm) afw_shm_close(&shm);
        return AFW_IPC_ERR_IO;
    }
    if (rp.status == AFW_IPC_OK && rp.resp_len > 0) {
        if (!resp || rp.resp_len > max_resp || fd_read_exact(fd, resp, rp.resp_len) != 0) {
            close(fd);
            if (use_shm) afw_shm_close(&shm);
            return AFW_IPC_ERR_IO;
        }
    }
    close(fd);
    if (use_shm) afw_shm_close(&shm);
    if (resp_len_inout) *resp_len_inout = rp.resp_len;
    if (used_transport_out) *used_transport_out = use_shm ? AFW_IPC_TRANSPORT_SHM : AFW_IPC_TRANSPORT_PIPE;

    ILOCK();
    if (use_shm) { g_stats.shm_calls += 1; g_stats.copy_ops += 1; }
    else         { g_stats.pipe_calls += 1; g_stats.copy_ops += 2; }
    g_stats.bytes_transferred += req_len + (rp.status == AFW_IPC_OK ? rp.resp_len : 0);
    IUNLOCK();
    return rp.status;
}
#endif

const char *afw_ipc_server_address(const afw_ipc_server_t *srv) {
    return srv ? srv->address : "";
}
