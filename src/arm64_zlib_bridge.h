#ifndef AFW_ARM64_ZLIB_BRIDGE_H
#define AFW_ARM64_ZLIB_BRIDGE_H
#include "arm64_zlib_abi.h"
#include <zlib.h>

/* Execute a guest function with up to three integer arguments. Returns
 * zero on successful execution; result receives guest X0. The implementation
 * must validate executable targets and preserve their lifetime. */
typedef int (*afw_zlib_guest_call)(void *context, uint64_t target,
                                  const uint64_t args[3], uint64_t *result);

/* Caller owns stable storage and serializes access. Never copy or relocate
 * a live context: zlib retains the address of its host z_stream. */
typedef struct {
    z_stream host;
    afw_arm64_z_stream *owner;
    uint64_t token, total_in, total_out;
    int mode; /* 1 = inflate, 2 = deflate */
    afw_zlib_guest_call guest_call;
    void *guest_context;
    uint64_t guest_alloc, guest_free, guest_opaque;
    int callback_failed;
    struct { void *ptr; size_t size; } allocations[64];
    size_t allocated_bytes;
} afw_zlib_bridge;

int afw_zlib_init(afw_zlib_bridge *b, afw_arm64_z_stream *g, uint64_t token,
                  int mode, int level, int window_bits, int mem_level, int strategy,
                  const char *version, uint64_t guest_size);
int afw_zlib_init_callbacks(afw_zlib_bridge *b, afw_arm64_z_stream *g, uint64_t token,
                  int mode, int level, int window_bits, int mem_level, int strategy,
                  const char *version, uint64_t guest_size,
                  afw_zlib_guest_call call, void *context);
int afw_zlib_step(afw_zlib_bridge *b, afw_arm64_z_stream *g, int flush);
int afw_zlib_reset(afw_zlib_bridge *b, afw_arm64_z_stream *g);
int afw_zlib_dictionary(afw_zlib_bridge *b, afw_arm64_z_stream *g,
                        const uint8_t *dictionary, uint32_t length);
/* Return 0 and publish a valid unsigned bound, or -1 without modifying out.
 * Bound queries above INT32_MAX are not yet supported on LLP64. */
int afw_zlib_bound(afw_zlib_bridge *b, afw_arm64_z_stream *g,
                   uint64_t length, uint64_t *out);
int afw_zlib_end(afw_zlib_bridge *b, afw_arm64_z_stream *g);
void afw_zlib_dispose(afw_zlib_bridge *b);
#endif
