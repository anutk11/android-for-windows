#ifndef AFW_ARM64_ZLIB_BRIDGE_H
#define AFW_ARM64_ZLIB_BRIDGE_H
#include "arm64_zlib_abi.h"
#include <zlib.h>

/* Caller owns stable storage and serializes access. Never copy or relocate
 * a live context: zlib retains the address of its host z_stream. */
typedef struct {
    z_stream host;
    afw_arm64_z_stream *owner;
    uint64_t token, total_in, total_out;
    int mode; /* 1 = inflate, 2 = deflate */
} afw_zlib_bridge;

int afw_zlib_init(afw_zlib_bridge *b, afw_arm64_z_stream *g, uint64_t token,
                  int mode, int level, int window_bits, int mem_level, int strategy,
                  const char *version, uint64_t guest_size);
int afw_zlib_step(afw_zlib_bridge *b, afw_arm64_z_stream *g, int flush);
int afw_zlib_reset(afw_zlib_bridge *b, afw_arm64_z_stream *g);
int afw_zlib_dictionary(afw_zlib_bridge *b, afw_arm64_z_stream *g,
                        const uint8_t *dictionary, uint32_t length);
int afw_zlib_end(afw_zlib_bridge *b, afw_arm64_z_stream *g);
void afw_zlib_dispose(afw_zlib_bridge *b);
#endif
