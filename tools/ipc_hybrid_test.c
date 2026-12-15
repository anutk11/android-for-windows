/*
 * ipc_hybrid_test.c - Stage 7 Hybrid IPC functional, negative, and latency/throughput benchmarks.
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "../src/ipc_hybrid.h"
#include "../src/startup_prof.h"

static int g_pass, g_fail;
#define CHECK(cond, msg) do { \
    if (cond) { g_pass++; } \
    else { g_fail++; fprintf(stderr, "FAIL: %s (line %d)\n", msg, __LINE__); } \
} while (0)

static int checksum_handler(uint32_t code,
                            const uint8_t *req, size_t req_len,
                            uint8_t *resp, size_t *resp_len_inout,
                            void *ud) {
    uint32_t sum = code;
    size_t i;
    (void)ud;
    if (code == 999u) return AFW_IPC_ERR_DENIED;
    for (i = 0; i < req_len; i++) sum = (sum * 31u) ^ req[i];
    if (*resp_len_inout < sizeof sum) return AFW_IPC_ERR_TOO_LARGE;
    memcpy(resp, &sum, sizeof sum);
    *resp_len_inout = sizeof sum;
    return AFW_IPC_OK;
}

int main(void) {
    afw_ipc_stats_t stats;
    uint8_t small_req[64];
    uint8_t *bulk_req;
    uint8_t resp[16];
    size_t rlen;
    uint32_t expected_small = 7u, expected_bulk = 42u, got = 0;
    size_t i;
    afw_ipc_server_t *srv;
    afw_ipc_transport_t tr = AFW_IPC_TRANSPORT_DIRECT;
    uint64_t t0, dt_direct, dt_pipe, dt_shm;

    afw_ipc_reset_for_test();
    for (i = 0; i < sizeof small_req; i++) {
        small_req[i] = (uint8_t)(i * 3 + 1);
        expected_small = (expected_small * 31u) ^ small_req[i];
    }

    /* 1. Missing service MUST fail honestly (never fake success) */
    rlen = sizeof resp;
    CHECK(afw_ipc_call_direct("nonexistent_svc", 1, small_req, sizeof small_req, resp, &rlen) == AFW_IPC_ERR_NOT_FOUND,
          "missing direct service returns NOT_FOUND");
    CHECK(afw_ipc_call_remote("nonexistent_endpoint_xyz", 1, small_req, sizeof small_req, resp, &rlen, 1, &tr) == AFW_IPC_ERR_NOT_FOUND,
          "missing remote endpoint returns NOT_FOUND");

    /* 2. Direct in-process call + latency benchmark (10,000 calls) */
    CHECK(afw_ipc_register_service("activity", checksum_handler, NULL) == AFW_IPC_OK, "register direct service");
    CHECK(afw_ipc_has_service("activity") == 1, "has_service true");
    t0 = afw_prof_now_us();
    for (i = 0; i < 10000; i++) {
        rlen = sizeof resp;
        int rc = afw_ipc_call_direct("activity", 7u, small_req, sizeof small_req, resp, &rlen);
        if (rc != AFW_IPC_OK || rlen != 4) { CHECK(0, "direct call loop"); break; }
    }
    dt_direct = afw_prof_now_us() - t0;
    memcpy(&got, resp, 4);
    CHECK(got == expected_small, "direct checksum matches");
    CHECK(afw_ipc_call_direct("activity", 999u, small_req, sizeof small_req, resp, &rlen) == AFW_IPC_ERR_DENIED,
          "handler error propagates honestly");

    /* 3. Remote Named Pipe / AF_UNIX control channel (200 small calls) */
    srv = afw_ipc_server_start("binder_ctl", checksum_handler, NULL);
    CHECK(srv != NULL, "IPC server started");
    if (srv) {
        const char *addr = afw_ipc_server_address(srv);
        t0 = afw_prof_now_us();
        for (i = 0; i < 200; i++) {
            rlen = sizeof resp;
            int rc = afw_ipc_call_remote(addr, 7u, small_req, sizeof small_req, resp, &rlen, 1, &tr);
            if (rc != AFW_IPC_OK || tr != AFW_IPC_TRANSPORT_PIPE) {
                CHECK(0, "pipe small call loop");
                break;
            }
        }
        dt_pipe = afw_prof_now_us() - t0;
        memcpy(&got, resp, 4);
        CHECK(got == expected_small, "pipe checksum matches");

        /* 4. Shared-Memory bulk transfer (256 KB x 20 calls) */
        const size_t bulk_sz = 256u * 1024u;
        bulk_req = (uint8_t *)malloc(bulk_sz);
        CHECK(bulk_req != NULL, "alloc bulk_req");
        for (i = 0; i < bulk_sz; i++) {
            bulk_req[i] = (uint8_t)((i * 17u) & 0xFFu);
            expected_bulk = (expected_bulk * 31u) ^ bulk_req[i];
        }
        /* Reject >4KB when allow_shm=0 */
        rlen = sizeof resp;
        CHECK(afw_ipc_call_remote(addr, 42u, bulk_req, bulk_sz, resp, &rlen, 0, &tr) == AFW_IPC_ERR_TOO_LARGE,
              "oversized inline call rejected when allow_shm=0");

        t0 = afw_prof_now_us();
        for (i = 0; i < 20; i++) {
            rlen = sizeof resp;
            int rc = afw_ipc_call_remote(addr, 42u, bulk_req, bulk_sz, resp, &rlen, 1, &tr);
            if (rc != AFW_IPC_OK || tr != AFW_IPC_TRANSPORT_SHM) {
                CHECK(0, "shm bulk call loop");
                break;
            }
        }
        dt_shm = afw_prof_now_us() - t0;
        memcpy(&got, resp, 4);
        CHECK(got == expected_bulk, "SHM 256KB bulk checksum matches");
        free(bulk_req);

        afw_ipc_server_stop(srv);

        afw_ipc_get_stats(&stats);
        CHECK(stats.direct_calls >= 10000 && stats.pipe_calls == 200 && stats.shm_calls == 20, "IPC stats accurate");
        double direct_ns = (dt_direct * 1000.0) / 10000.0;
        double pipe_us   = dt_pipe / 200.0;
        double shm_mbps  = dt_shm > 0 ? ((20.0 * 0.25) / (dt_shm / 1000000.0)) : 0.0;
        printf("[afw] ipc_bench: direct=%.1fns/op pipe_rtt=%.1fus/op shm_256kb_mbps=%.1f MB/s "
               "calls=(direct=%llu,pipe=%llu,shm=%llu) copy_ops=%llu\n",
               direct_ns, pipe_us, shm_mbps,
               (unsigned long long)stats.direct_calls,
               (unsigned long long)stats.pipe_calls,
               (unsigned long long)stats.shm_calls,
               (unsigned long long)stats.copy_ops);
    }

    CHECK(afw_ipc_unregister_service("activity") == AFW_IPC_OK, "unregister service");
    CHECK(afw_ipc_has_service("activity") == 0, "service removed");
    printf("ipc_hybrid_test: %d passed, %d failed\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
