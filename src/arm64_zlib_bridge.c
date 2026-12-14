#include "arm64_zlib_bridge.h"
#include <string.h>

/* Guest pointers are shared address-space pointers, not a sandbox.
 * The caller must validate accessible ranges before invoking this bridge.
 * Guest allocator callbacks use an injected execution adapter.
 * No native call through a guest pointer. */
static int owned(const afw_zlib_bridge *b, const afw_arm64_z_stream *g) {
    return b && g && b->mode && b->owner == g && b->token &&
           g->state == b->token && g->zalloc == b->guest_alloc &&
           g->zfree == b->guest_free && g->opaque == b->guest_opaque;
}

/* zlib calls these with the host ABI. Only the adapter may execute
 * the guest function; the pointer registry never frees guest memory itself. */
static voidpf bridge_alloc(voidpf opaque, uInt items, uInt size) {
    afw_zlib_bridge *b = opaque;
    const size_t limit = 64u * 1024u * 1024u;
    if (b->callback_failed || (size && items > limit / size)) return NULL;
    size_t bytes = (size_t)items * size;
    if (!bytes) bytes = 1;
    if (b->allocated_bytes > limit || bytes > limit - b->allocated_bytes) return NULL;
    size_t slot = 64;
    for (size_t i = 0; i < 64; ++i)
        if (!b->allocations[i].ptr) { slot = i; break; }
    if (slot == 64) return NULL;
    uint64_t args[3] = {b->guest_opaque, items, size}, result = 0;
    if (b->guest_call(b->guest_context, b->guest_alloc, args, &result)) {
        b->callback_failed = 1;
        return NULL;
    }
    if (!result) return NULL;
    if (result < 4096 || result > UINT64_MAX - bytes ||
        result % _Alignof(max_align_t)) {
        b->callback_failed = 1;
        return NULL;
    }
    for (size_t i = 0; i < 64; ++i) {
        uint64_t start = (uint64_t)(uintptr_t)b->allocations[i].ptr;
        if (start && result < start + b->allocations[i].size && start < result + bytes) {
            b->callback_failed = 1;
            return NULL;
        }
    }
    b->allocations[slot].ptr = (void *)(uintptr_t)result;
    b->allocations[slot].size = bytes;
    b->allocated_bytes += bytes;
    return b->allocations[slot].ptr;
}

static void bridge_free(voidpf opaque, voidpf address) {
    afw_zlib_bridge *b = opaque;
    if (!address) return;
    for (size_t i = 0; i < 64; ++i) {
        if (b->allocations[i].ptr != address) continue;
        uint64_t args[3] = {b->guest_opaque, (uint64_t)(uintptr_t)address, 0}, result = 0;
        /* Remove before dispatch; on failure never retry a possibly completed free. */
        b->allocated_bytes -= b->allocations[i].size;
        b->allocations[i].ptr = NULL;
        b->allocations[i].size = 0;
        if (b->guest_call(b->guest_context, b->guest_free, args, &result))
            b->callback_failed = 1;
        return;
    }
    b->callback_failed = 1;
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
    return afw_zlib_init_callbacks(b, g, token, mode, level, window_bits, mem_level,
                                   strategy, version, guest_size, NULL, NULL);
}

int afw_zlib_init_callbacks(afw_zlib_bridge *b, afw_arm64_z_stream *g, uint64_t token,
                  int mode, int level, int window_bits, int mem_level, int strategy,
                  const char *version, uint64_t guest_size,
                  afw_zlib_guest_call call, void *context) {
    if (!b || !g || b->mode || !token || (mode != 1 && mode != 2))
        return Z_STREAM_ERROR;
    if (!version || version[0] != ZLIB_VERSION[0] || guest_size != sizeof *g)
        return Z_VERSION_ERROR;
    if (!!g->zalloc != !!g->zfree || (g->zalloc && !call)) return Z_STREAM_ERROR;
    memset(b, 0, sizeof *b);
    b->guest_alloc = g->zalloc;
    b->guest_free = g->zfree;
    b->guest_opaque = g->opaque;
    b->guest_call = call;
    b->guest_context = context;
    if (g->zalloc) {
        b->host.zalloc = bridge_alloc;
        b->host.zfree = bridge_free;
        b->host.opaque = b;
    }
    int rc = mode == 1 ? inflateInit2(&b->host, window_bits) :
        deflateInit2(&b->host, level, Z_DEFLATED, window_bits, mem_level, strategy);
    if (rc != Z_OK || b->callback_failed) {
        if (b->host.state) {
            if (mode == 1) inflateEnd(&b->host);
            else deflateEnd(&b->host);
        }
        if (b->callback_failed) rc = Z_STREAM_ERROR;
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
    if (!owned(b, g) || b->callback_failed || (g->avail_in && !g->next_in) || !g->next_out)
        return Z_STREAM_ERROR;
    b->host.next_in = (Bytef *)(uintptr_t)g->next_in;
    b->host.avail_in = g->avail_in;
    b->host.next_out = (Bytef *)(uintptr_t)g->next_out;
    b->host.avail_out = g->avail_out;
    /* Track zlib's own counters, not merely cursor consumption. For
     * example Z_NEED_DICT consumes a header without advancing total_in.
     * Subtraction in host uLong also handles LLP64 counter wrap. */
    uLong before_in = b->host.total_in, before_out = b->host.total_out;
    int rc = b->mode == 1 ? inflate(&b->host, flush) : deflate(&b->host, flush);
    b->total_in += (uLong)(b->host.total_in - before_in);
    b->total_out += (uLong)(b->host.total_out - before_out);
    g->next_in = (uint64_t)(uintptr_t)b->host.next_in;
    g->next_out = (uint64_t)(uintptr_t)b->host.next_out;
    g->avail_in = b->host.avail_in;
    g->avail_out = b->host.avail_out;
    publish(b, g);
    return b->callback_failed ? Z_STREAM_ERROR : rc;
}

int afw_zlib_reset(afw_zlib_bridge *b, afw_arm64_z_stream *g) {
    if (!owned(b, g) || b->callback_failed) return Z_STREAM_ERROR;
    int rc = b->mode == 1 ? inflateReset(&b->host) : deflateReset(&b->host);
    if (rc == Z_OK) b->total_in = b->total_out = 0;
    publish(b, g);
    return rc;
}

int afw_zlib_dictionary(afw_zlib_bridge *b, afw_arm64_z_stream *g,
                        const uint8_t *dictionary, uint32_t length) {
    if (!owned(b, g) || b->callback_failed || (!dictionary && length)) return Z_STREAM_ERROR;
    uLong before_in = b->host.total_in, before_out = b->host.total_out;
    int rc = b->mode == 1 ? inflateSetDictionary(&b->host, dictionary, length) :
        deflateSetDictionary(&b->host, dictionary, length);
    /* deflateSetDictionary may increase total_in even though it does not
     * consume the guest's next_in buffer. Mirror the native API. */
    b->total_in += (uLong)(b->host.total_in - before_in);
    b->total_out += (uLong)(b->host.total_out - before_out);
    publish(b, g);
    return rc;
}

int afw_zlib_bound(afw_zlib_bridge *b, afw_arm64_z_stream *g,
                   uint64_t length, uint64_t *out) {
    /* Do not narrow or allow a 32-bit host bound to wrap. For supported
     * stream configurations and inputs <= INT32_MAX the zlib overhead
     * fits in uLong even on LLP64. */
    if (!out || !owned(b, g) || b->mode != 2 || b->callback_failed ||
        length > INT32_MAX) return -1;
    uint64_t bound = (uint64_t)deflateBound(&b->host, (uLong)length);
    if (bound < length) return -1;
    *out = bound;
    return 0;
}

int afw_zlib_end(afw_zlib_bridge *b, afw_arm64_z_stream *g) {
    if (!owned(b, g)) return Z_STREAM_ERROR;
    int rc = b->mode == 1 ? inflateEnd(&b->host) : deflateEnd(&b->host);
    if (b->callback_failed || b->allocated_bytes) rc = Z_STREAM_ERROR;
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
