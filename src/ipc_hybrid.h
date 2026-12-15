#ifndef AFW_IPC_HYBRID_H
#define AFW_IPC_HYBRID_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Stage 7 Hybrid Binder/IPC status codes (honest errors, never fake success). */
typedef enum {
    AFW_IPC_OK              = 0,
    AFW_IPC_ERR_INVALID     = -1,
    AFW_IPC_ERR_NOT_FOUND   = -2,
    AFW_IPC_ERR_TOO_LARGE   = -3,
    AFW_IPC_ERR_IO          = -4,
    AFW_IPC_ERR_NOMEM       = -5,
    AFW_IPC_ERR_DENIED      = -6
} afw_ipc_status_t;

typedef enum {
    AFW_IPC_TRANSPORT_DIRECT = 1, /* Same-process trusted direct dispatch (0 copies) */
    AFW_IPC_TRANSPORT_PIPE   = 2, /* Authenticated Win32 Named Pipe / POSIX AF_UNIX control channel */
    AFW_IPC_TRANSPORT_SHM    = 3  /* Control descriptor + Shared Memory bulk payload (>= 4KB) */
} afw_ipc_transport_t;

#define AFW_IPC_MAX_INLINE_BYTES  4096u
#define AFW_IPC_MAX_SHM_BYTES     (16u * 1024u * 1024u)

typedef int (*afw_ipc_handler_fn)(uint32_t code,
                                  const uint8_t *req, size_t req_len,
                                  uint8_t *resp, size_t *resp_len_inout,
                                  void *ud);

typedef struct {
    uint64_t direct_calls;
    uint64_t pipe_calls;
    uint64_t shm_calls;
    uint64_t copy_ops;
    uint64_t bytes_transferred;
} afw_ipc_stats_t;

/* On-demand in-process service registry (direct call fast path). */
void afw_ipc_reset_for_test(void);
int  afw_ipc_register_service(const char *name, afw_ipc_handler_fn handler, void *ud);
int  afw_ipc_unregister_service(const char *name);
int  afw_ipc_has_service(const char *name);

/* Direct in-process dispatch (0-copy input view; returns AFW_IPC_ERR_NOT_FOUND if absent). */
int  afw_ipc_call_direct(const char *service_name, uint32_t code,
                         const uint8_t *req, size_t req_len,
                         uint8_t *resp, size_t *resp_len_inout);

/* Cross-process/isolated control channel (Win32 Named Pipe / POSIX AF_UNIX) + SHM bulk transfer. */
typedef struct afw_ipc_server afw_ipc_server_t;

/* Start an on-demand IPC endpoint for `endpoint_name` handled by `handler`.
 * On Windows creates a message-mode Named Pipe with PIPE_REJECT_REMOTE_CLIENTS. */
afw_ipc_server_t *afw_ipc_server_start(const char *endpoint_name,
                                       afw_ipc_handler_fn handler,
                                       void *ud);
void afw_ipc_server_stop(afw_ipc_server_t *srv);
const char *afw_ipc_server_address(const afw_ipc_server_t *srv);

/* Client call over Named Pipe / AF_UNIX; automatically promotes payloads >= 4KB
 * to Shared Memory bulk transfer when `allow_shm != 0`. */
int afw_ipc_call_remote(const char *endpoint_address, uint32_t code,
                        const uint8_t *req, size_t req_len,
                        uint8_t *resp, size_t *resp_len_inout,
                        int allow_shm,
                        afw_ipc_transport_t *used_transport_out);

/* Shared-memory region primitive (CreateFileMappingW / mmap). */
typedef struct {
    char    name[96];
    void   *ptr;
    size_t  size;
    intptr_t handle;
    int     is_owner;
} afw_shm_region_t;

int  afw_shm_create(const char *name, size_t size, afw_shm_region_t *out);
int  afw_shm_open(const char *name, size_t size, afw_shm_region_t *out);
void afw_shm_close(afw_shm_region_t *reg);

void afw_ipc_get_stats(afw_ipc_stats_t *out);

#ifdef __cplusplus
}
#endif

#endif /* AFW_IPC_HYBRID_H */
