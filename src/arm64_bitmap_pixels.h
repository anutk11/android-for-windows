/* Pixel conversion for the ARM64 AndroidBitmap bridge.
 * The framework stores Java colors as straight-alpha 0xAARRGGBB integers.
 * ANDROID_BITMAP_FORMAT_RGBA_8888 exposes byte-ordered RGBA, premultiplied
 * when alpha is enabled; an opaque bitmap exposes alpha 255.
 * This helper does not pin Java arrays or implement bitmap lock lifetimes. */
#ifndef AFW_ARM64_BITMAP_PIXELS_H
#define AFW_ARM64_BITMAP_PIXELS_H

#include <stddef.h>
#include <stdint.h>

/* Android NDK android/bitmap.h ABI; these are not Skia alpha enums. */
enum {
    AFW_BITMAP_ALPHA_PREMUL = 0,
    AFW_BITMAP_ALPHA_OPAQUE = 1,
    AFW_BITMAP_ALPHA_MASK = 3
};

static inline int afw_bitmap_rgba_size(uint32_t width, uint32_t height,
                                       size_t *pixels, size_t *bytes) {
    if (!pixels || !bytes || !width || !height || (size_t)width > SIZE_MAX / height)
        return -1;
    size_t n = (size_t)width * height;
    if (n > SIZE_MAX / 4 || width > UINT32_MAX / 4) return -1;
    *pixels = n;
    *bytes = n * 4;
    return 0;
}

/* Each live bitmap lease owns two equally sized buffers (ARGB and RGBA).
 * Check the remaining total budget before multiplying or allocating. */
static inline int afw_bitmap_lease_fits(size_t bytes, size_t used, size_t limit) {
    return used <= limit && bytes <= (limit - used) / 2;
}

static inline uint8_t afw_bitmap_premul(uint8_t c, uint8_t a) {
    return (uint8_t)(((unsigned)c * a + 127u) / 255u);
}

static inline uint8_t afw_bitmap_unpremul(uint8_t c, uint8_t a) {
    if (!a) return 0;
    unsigned value = ((unsigned)c * 255u + a / 2u) / a;
    return (uint8_t)(value > 255u ? 255u : value);
}

static inline void afw_bitmap_argb_to_rgba(const uint32_t *src, uint8_t *dst,
                                          size_t n, int has_alpha) {
    for (size_t i = 0; i < n; ++i) {
        uint32_t p = src[i];
        uint8_t a = has_alpha ? (uint8_t)(p >> 24) : 255u;
        dst[4*i] = afw_bitmap_premul((uint8_t)(p >> 16), a);
        dst[4*i+1] = afw_bitmap_premul((uint8_t)(p >> 8), a);
        dst[4*i+2] = afw_bitmap_premul((uint8_t)p, a);
        dst[4*i+3] = a;
    }
}

static inline void afw_bitmap_rgba_to_argb(const uint8_t *src, uint32_t *dst,
                                          size_t n, int has_alpha) {
    for (size_t i = 0; i < n; ++i) {
        uint8_t a = has_alpha ? src[4*i+3] : 255u;
        uint32_t r = afw_bitmap_unpremul(src[4*i], a);
        uint32_t g = afw_bitmap_unpremul(src[4*i+1], a);
        uint32_t b = afw_bitmap_unpremul(src[4*i+2], a);
        dst[i] = ((uint32_t)a << 24) | (r << 16) | (g << 8) | b;
    }
}
#endif
