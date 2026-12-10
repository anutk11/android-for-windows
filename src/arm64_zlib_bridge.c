#include "arm64_zlib_bridge.h"
#include <string.h>

/* Guest pointers are shared address-space pointers, not a sandbox.
 * The caller must validate accessible ranges before invoking this bridge.
 * Allocator callbacks are deliberately unsupported until guest callback
 * execution can be safely nested. No native call through a guest pointer. */
static int owned(const afw_zlib_bridge *b, const afw_arm64_z_stream *g) {
    return b && g && b->mode && b->owner == g && b->token &&
           g->state == b->token && !g->zalloc && !g->zfree;
}

static void publish(afw_zlib_bridge *b, afw_arm64_z_stream *g) {
    g->total_in = b->total_in;
    g->total_out = b->total_out;
    g->data_type = b->host.data_type;
    g->adler = (uint32_t)b->host.adler;
    /* zlib error strings are immutable host library storage. */
    g->msg = (uint64_t)(uintptr_t)b->host.msg;
}

int afw_zlib_init(afw_zlib_bridge *b, afw_arm64_z_stream *g, uint64_t token,
                  int mode, int level, int window_bits, int mem_level, int strategy,
                  const char *version, uint64_t guest_size) {
    if (!b || !g || b->mode || !token || (mode != 1 && mode != 2))
        return Z_STREAM_ERROR;
    if (!version || version[0] != ZLIB_VERSION[0] || guest_size != sizeof *g)
        return Z_VERSION_ERROR;
    if (g->zalloc || g->zfree) return Z_STREAM_ERROR;
    memset(b, 0, sizeof *b);
    int rc = mode == 1 ? inflateInit2(&b->host, window_bits) :
        deflateInit2(&b->host, level, Z_DEFLATED, window_bits, mem_level, strategy);
    if (rc != Z_OK) {
        g->msg = (uint64_t)(uintptr_t)b->host.msg;
        memset(b, 0, sizeof *b);
        return rc;
    }
    b->mode = mode;
    b->owner = g;
    b->token = token;
    g->state = token;
    g->reserved = 0;
    publish(b, g);
    return Z_OK;
}

int afw_zlib_step(afw_zlib_bridge *b, afw_arm64_z_stream *g, int flush) {
    if (!owned(b, g) || (g->avail_in && !g->next_in) || !g->next_out)
        return Z_STREAM_ERROR;
    b->host.next_in = (Bytef *)(uintptr_t)g->next_in;
    b->host.avail_in = g->avail_in;
    b->host.next_out = (Bytef *)(uintptr_t)g->next_out;
    b->host.avail_out = g->avail_out;
    uint32_t in = g->avail_in, out = g->avail_out;
    int rc = b->mode == 1 ? inflate(&b->host, flush) : deflate(&b->host, flush);
    b->total_in += in - b->host.avail_in;
    b->total_out += out - b->host.avail_out;
    g->next_in = (uint64_t)(uintptr_t)b->host.next_in;
    g->next_out = (uint64_t)(uintptr_t)b->host.next_out;
    g->avail_in = b->host.avail_in;
    g->avail_out = b->host.avail_out;
    publish(b, g);
    return rc;
}

int afw_zlib_reset(afw_zlib_bridge *b, afw_arm64_z_stream *g) {
    if (!owned(b, g)) return Z_STREAM_ERROR;
    int rc = b->mode == 1 ? inflateReset(&b->host) : deflateReset(&b->host);
    if (rc == Z_OK) b->total_in = b->total_out = 0;
    publish(b, g);
    return rc;
}

int afw_zlib_dictionary(afw_zlib_bridge *b, afw_arm64_z_stream *g,
                        const uint8_t *dictionary, uint32_t length) {
    if (!owned(b, g) || (!dictionary && length)) return Z_STREAM_ERROR;
    int rc = b->mode == 1 ? inflateSetDictionary(&b->host, dictionary, length) :
        deflateSetDictionary(&b->host, dictionary, length);
    /* Some zlib operations update total_in independently of step().
     * Dictionary ingestion is not stream input consumption. */
    publish(b, g);
    return rc;
}

int afw_zlib_end(afw_zlib_bridge *b, afw_arm64_z_stream *g) {
    if (!owned(b, g)) return Z_STREAM_ERROR;
    int rc = b->mode == 1 ? inflateEnd(&b->host) : deflateEnd(&b->host);
    if (b->host.state) return rc;
    g->state = 0;
    g->msg = 0;
    memset(b, 0, sizeof *b);
    return rc;
}

void afw_zlib_dispose(afw_zlib_bridge *b) {
    if (!b || !b->mode) return;
    /* Owner may already have gone away. Do not dereference it here. */
    if (b->mode == 1) inflateEnd(&b->host);
    else deflateEnd(&b->host);
    memset(b, 0, sizeof *b);
}
