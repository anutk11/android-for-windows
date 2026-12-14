#ifndef AFW_ARM64_ZLIB_ABI_H
#define AFW_ARM64_ZLIB_ABI_H

#include <stdint.h>
#include <stddef.h>

/* Android arm64-v8a uses LP64, unlike the Windows host's LLP64 ABI.
 * These are guest wire fields, never host z_stream or host function pointers.
 * Explicit padding keeps the layout independent of host unsigned long. */
typedef struct afw_arm64_z_stream {
    uint64_t next_in;
    uint32_t avail_in, pad_in;
    uint64_t total_in;
    uint64_t next_out;
    uint32_t avail_out, pad_out;
    uint64_t total_out;
    uint64_t msg, state, zalloc, zfree, opaque;
    int32_t data_type;
    uint32_t pad_type;
    uint64_t adler, reserved;
} afw_arm64_z_stream;

_Static_assert(sizeof(afw_arm64_z_stream) == 112, "Android z_stream size");
_Static_assert(offsetof(afw_arm64_z_stream, total_in) == 16, "total_in");
_Static_assert(offsetof(afw_arm64_z_stream, next_out) == 24, "next_out");
_Static_assert(offsetof(afw_arm64_z_stream, total_out) == 40, "total_out");
_Static_assert(offsetof(afw_arm64_z_stream, state) == 56, "state");
_Static_assert(offsetof(afw_arm64_z_stream, zalloc) == 64, "zalloc");
_Static_assert(offsetof(afw_arm64_z_stream, opaque) == 80, "opaque");
_Static_assert(offsetof(afw_arm64_z_stream, data_type) == 88, "data_type");
_Static_assert(offsetof(afw_arm64_z_stream, adler) == 96, "adler");

#endif
