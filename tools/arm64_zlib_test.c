#include "../src/arm64_zlib_bridge.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
static int failures;
#define CHECK(x) do { if (!(x)) { fprintf(stderr, "FAIL line %d: %s\n", __LINE__, #x); ++failures; } } while (0)
#define PTR(x) ((uint64_t)(uintptr_t)(x))
typedef struct { int allocations, frees, fail_after, bad_args; } callback_fixture;
static int mock_guest_call(void *context, uint64_t target, const uint64_t args[3], uint64_t *result) {
    callback_fixture *f = context;
    *result = 0;
    if (args[0] != 0x12345678) { ++f->bad_args; return -1; }
    if (target == 0x1000) {
        if (f->fail_after >= 0 && f->allocations >= f->fail_after) return -1;
        void *p = calloc((size_t)args[1], (size_t)args[2]);
        if (p) ++f->allocations;
        *result = PTR(p);
        return 0;
    }
    if (target == 0x2000) {
        free((void *)(uintptr_t)args[1]);
        ++f->frees;
        return 0;
    }
    ++f->bad_args;
    return -1;
}

static void test_callbacks(void) {
    afw_zlib_bridge b = {0};
    afw_arm64_z_stream g = {0};
    callback_fixture fixture = {0, 0, -1, 0};
    g.zalloc = 0x1000; g.zfree = 0x2000; g.opaque = 0x12345678;
    CHECK(afw_zlib_init_callbacks(&b, &g, 31, 2, 6, 15, 8, Z_DEFAULT_STRATEGY,
          "1.2", 112, mock_guest_call, &fixture) == Z_OK);
    CHECK(fixture.allocations > 0 && b.allocated_bytes > 0);
    g.opaque++;
    CHECK(afw_zlib_step(&b, &g, Z_FINISH) == Z_STREAM_ERROR);
    g.opaque--;
    uint8_t input[] = "custom allocator", output[128] = {0};
    g.next_in = PTR(input); g.avail_in = sizeof input;
    g.next_out = PTR(output); g.avail_out = sizeof output;
    CHECK(afw_zlib_step(&b, &g, Z_FINISH) == Z_STREAM_END);
    CHECK(afw_zlib_end(&b, &g) == Z_OK);
    CHECK(fixture.allocations == fixture.frees && !fixture.bad_args && !b.mode);
    fixture.allocations = fixture.frees = 0;
    fixture.fail_after = 1;
    CHECK(afw_zlib_init_callbacks(&b, &g, 32, 2, 6, 15, 8, Z_DEFAULT_STRATEGY,
          "1.2", 112, mock_guest_call, &fixture) == Z_STREAM_ERROR);
    CHECK(fixture.allocations == fixture.frees && !b.mode);
    g.zfree = 0;
    CHECK(afw_zlib_init_callbacks(&b, &g, 33, 1, 0, 15, 0, 0,
          "1.2", 112, mock_guest_call, &fixture) == Z_STREAM_ERROR);
}

static void test_dictionary_counters(void) {
    const uint8_t dictionary[] = "hello world dictionary";
    const uint8_t plain[] = "hello world dictionary hello";
    uint8_t packed[128] = {0}, native_packed[128] = {0};
    uint8_t output[128] = {0}, native_output[128] = {0};
    afw_zlib_bridge b = {0};
    afw_arm64_z_stream g = {0};
    z_stream native = {0};
    int br = afw_zlib_init(&b, &g, 41, 2, 6, 15, 8, Z_DEFAULT_STRATEGY, "1.2", 112);
    int nr = deflateInit(&native, 6);
    CHECK(br == Z_OK && nr == Z_OK);
    if (br != Z_OK || nr != Z_OK) {
        afw_zlib_dispose(&b);
        if (nr == Z_OK) deflateEnd(&native);
        return;
    }
    br = afw_zlib_dictionary(&b, &g, dictionary, sizeof dictionary);
    nr = deflateSetDictionary(&native, dictionary, sizeof dictionary);
    CHECK(br == nr && br == Z_OK && g.total_in == native.total_in && g.adler == native.adler);
    g.next_in = PTR(plain); g.avail_in = sizeof plain;
    g.next_out = PTR(packed); g.avail_out = sizeof packed;
    native.next_in = (Bytef *)plain; native.avail_in = sizeof plain;
    native.next_out = native_packed; native.avail_out = sizeof native_packed;
    br = afw_zlib_step(&b, &g, Z_FINISH);
    nr = deflate(&native, Z_FINISH);
    CHECK(br == nr && br == Z_STREAM_END && g.total_in == native.total_in &&
          g.total_out == native.total_out && !memcmp(packed, native_packed, sizeof packed));
    size_t n = (size_t)g.total_out;
    CHECK(afw_zlib_end(&b, &g) == Z_OK);
    CHECK(deflateEnd(&native) == Z_OK);
    if (n == 0 || n > sizeof packed) return;
    memset(&g, 0, sizeof g);
    memset(&native, 0, sizeof native);
    br = afw_zlib_init(&b, &g, 42, 1, 0, 15, 0, 0, "1.2", 112);
    nr = inflateInit(&native);
    CHECK(br == Z_OK && nr == Z_OK);
    if (br != Z_OK || nr != Z_OK) {
        afw_zlib_dispose(&b);
        if (nr == Z_OK) inflateEnd(&native);
        return;
    }
    g.next_in = PTR(packed); g.avail_in = (uint32_t)n;
    g.next_out = PTR(output); g.avail_out = sizeof output;
    native.next_in = native_packed; native.avail_in = (uInt)n;
    native.next_out = native_output; native.avail_out = sizeof native_output;
    br = afw_zlib_step(&b, &g, Z_NO_FLUSH);
    nr = inflate(&native, Z_NO_FLUSH);
    CHECK(br == nr && br == Z_NEED_DICT && g.total_in == native.total_in &&
          g.avail_in == native.avail_in && g.adler == native.adler);
    br = afw_zlib_dictionary(&b, &g, dictionary, sizeof dictionary);
    nr = inflateSetDictionary(&native, dictionary, sizeof dictionary);
    CHECK(br == nr && br == Z_OK && g.total_in == native.total_in);
    br = afw_zlib_step(&b, &g, Z_FINISH);
    nr = inflate(&native, Z_FINISH);
    CHECK(br == nr && br == Z_STREAM_END && g.total_in == native.total_in &&
          g.total_out == native.total_out && g.total_out == sizeof plain &&
          !memcmp(output, plain, sizeof plain));
    CHECK(afw_zlib_end(&b, &g) == Z_OK);
    CHECK(inflateEnd(&native) == Z_OK);
}

static void test_bounds(void) {
    const int windows[] = {15, -15, 31, 9};
    for (size_t i = 0; i < sizeof windows / sizeof windows[0]; ++i) {
        afw_zlib_bridge b = {0};
        afw_arm64_z_stream g = {0}, wrong;
        z_stream native = {0};
        int br = afw_zlib_init(&b, &g, 51, 2, 6, windows[i], 5,
                               Z_DEFAULT_STRATEGY, "1.2", 112);
        int nr = deflateInit2(&native, 6, Z_DEFLATED, windows[i], 5, Z_DEFAULT_STRATEGY);
        CHECK(br == Z_OK && nr == Z_OK);
        if (br != Z_OK || nr != Z_OK) {
            afw_zlib_dispose(&b);
            if (nr == Z_OK) deflateEnd(&native);
            continue;
        }
        const uint64_t sizes[] = {0, 1, 32768, 65537, INT32_MAX};
        for (size_t k = 0; k < sizeof sizes / sizeof sizes[0]; ++k) {
            uint64_t bound = 0;
            CHECK(afw_zlib_bound(&b, &g, sizes[k], &bound) == 0 &&
                  bound == (uint64_t)deflateBound(&native, (uLong)sizes[k]));
        }
        uint64_t unchanged = 123;
        wrong = g;
        CHECK(afw_zlib_bound(&b, &wrong, 10, &unchanged) == -1 && unchanged == 123);
        CHECK(afw_zlib_bound(&b, &g, UINT64_C(0x100000000), &unchanged) == -1 && unchanged == 123);
        CHECK(afw_zlib_end(&b, &g) == Z_OK);
        CHECK(deflateEnd(&native) == Z_OK);
        CHECK(afw_zlib_bound(&b, &g, 10, &unchanged) == -1 && unchanged == 123);
    }
}

int main(void) {
    test_bounds();
    test_callbacks();
    test_dictionary_counters();
    const uint8_t plain[] = "AFW zlib stream: fragmented input and output, LP64 counters";
    uint8_t compressed[256] = {0}, output[256] = {0};
    afw_zlib_bridge enc = {0}, dec = {0};
    afw_arm64_z_stream g = {0}, a = {0};
    CHECK(afw_zlib_init(&enc, &g, 11, 2, 6, 15, 8, Z_DEFAULT_STRATEGY, "1.2", 88) == Z_VERSION_ERROR);
    g.zalloc = 123;
    CHECK(afw_zlib_init(&enc, &g, 11, 2, 6, 15, 8, Z_DEFAULT_STRATEGY, "1.2", 112) == Z_STREAM_ERROR);
    g.zalloc = 0;
    if (afw_zlib_init(&enc, &g, 11, 2, 6, 15, 8, Z_DEFAULT_STRATEGY, "1.2", 112) != Z_OK) return 1;
    g.next_in = PTR(plain); g.avail_in = sizeof plain;
    g.next_out = PTR(compressed); g.avail_out = sizeof compressed;
    CHECK(afw_zlib_step(&enc, &g, Z_FINISH) == Z_STREAM_END);
    CHECK(g.total_in == sizeof plain && g.total_out > 0 && g.total_out <= sizeof compressed);
    size_t n = (size_t)g.total_out;
    CHECK(afw_zlib_end(&enc, &g) == Z_OK && g.state == 0);
    CHECK(afw_zlib_end(&enc, &g) == Z_STREAM_ERROR);
    if (afw_zlib_init(&dec, &a, 22, 1, 0, 15, 0, 0, "1.2", 112) != Z_OK) return 1;
    afw_arm64_z_stream wrong = a;
    CHECK(afw_zlib_step(&dec, &wrong, Z_NO_FLUSH) == Z_STREAM_ERROR);
    CHECK(afw_zlib_end(&dec, &wrong) == Z_STREAM_ERROR);
    a.state = 999;
    CHECK(afw_zlib_reset(&dec, &a) == Z_STREAM_ERROR);
    a.state = 22;
    a.next_in = PTR(compressed); a.next_out = PTR(output);
    size_t supplied = 0;
    int rc = Z_OK;
    for (int i = 0; i < 1024 && rc != Z_STREAM_END; ++i) {
        if (!a.avail_in && supplied < n) {
            size_t chunk = n - supplied < 3 ? n - supplied : 3;
            a.avail_in = (uint32_t)chunk;
            supplied += chunk;
        }
        a.avail_out = 4;
        rc = afw_zlib_step(&dec, &a, Z_NO_FLUSH);
        CHECK(rc == Z_OK || rc == Z_STREAM_END || rc == Z_BUF_ERROR);
        if (rc < 0 && rc != Z_BUF_ERROR) break;
    }
    CHECK(rc == Z_STREAM_END && a.total_out == sizeof plain && a.total_in == n);
    CHECK(!memcmp(plain, output, sizeof plain));
    CHECK(afw_zlib_reset(&dec, &a) == Z_OK && a.total_in == 0 && a.total_out == 0);
    a.next_in = PTR(compressed); a.avail_in = (uint32_t)(n ? n - 1 : 0);
    a.next_out = PTR(output); a.avail_out = sizeof output;
    rc = afw_zlib_step(&dec, &a, Z_FINISH);
    CHECK(rc != Z_STREAM_END);
    afw_zlib_dispose(&dec);
    CHECK(!dec.mode);
    /* Counter accumulation must not wrap at Windows ULONG_MAX. */
    memset(&a, 0, sizeof a);
    if (afw_zlib_init(&dec, &a, 23, 1, 0, 15, 0, 0, "1.2", 112) != Z_OK) return 1;
    dec.total_in = dec.total_out = UINT64_C(0xffffffff);
    a.next_in = PTR(compressed); a.avail_in = (uint32_t)n;
    a.next_out = PTR(output); a.avail_out = sizeof output;
    CHECK(afw_zlib_step(&dec, &a, Z_FINISH) == Z_STREAM_END);
    CHECK(a.total_in == UINT64_C(0xffffffff) + n);
    CHECK(a.total_out == UINT64_C(0xffffffff) + sizeof plain);
    CHECK(afw_zlib_end(&dec, &a) == Z_OK);
    printf("ARM64 zlib bridge: %s (%d failures)\n", failures ? "FAIL" : "PASS", failures);
    return failures != 0;
}
