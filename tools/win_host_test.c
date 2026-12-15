/*
 * win_host_test.c - Host unit tests for src/win_host.c (headless framebuffer,
 * 32-bit BMP screenshot export, injected clicks, auto-exit quit event, and
 * PCM audio bridge accounting).
 */
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "../src/win_host.h"

static int g_pass = 0, g_fail = 0;

static void check(const char *name, int cond) {
    if (cond) {
        g_pass++;
    } else {
        g_fail++;
        fprintf(stderr, "FAIL: %s\n", name);
    }
}

static uint32_t read_le32(const unsigned char *p) {
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) |
           ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}

static uint16_t read_le16(const unsigned char *p) {
    return (uint16_t)((uint32_t)p[0] | ((uint32_t)p[1] << 8));
}

/* Opt-in long headless idle measurement; independent fresh process per run.
 * This deliberately excludes ART, real APK workers, and hardware GPU activity.
 * TIME_UTC is a wall clock: discard measurements if the clock jumps. */
static int long_idle_probe(int seconds) {
    uint32_t pixels[64 * 64];
    int32_t frames = 0;
    int64_t audio_bytes = 0, cpu0, cpu1, wall = 0;
    struct timespec start, end;
    for (size_t i = 0; i < sizeof pixels / sizeof pixels[0]; ++i)
        pixels[i] = 0xff123456u;
    afw_host_set_headless(1);
    afw_host_set_size(64, 64);
    afw_host_set_auto_exit_ms(0);
    afw_host_set_screenshot(NULL);
    if (afw_host_window_create("LongStaticIdle", 64, 64) != 0 ||
        afw_host_present(pixels, 64, 64) != 0) {
        fprintf(stderr, "A3_LONG_IDLE setup failed\n");
        return 1;
    }
    int time0 = timespec_get(&start, TIME_UTC) == TIME_UTC;
    cpu0 = afw_os_process_cpu_ns();
    int rc = afw_host_wait_events((int64_t)seconds * 1000);
    cpu1 = afw_os_process_cpu_ns();
    int time1 = timespec_get(&end, TIME_UTC) == TIME_UTC;
    if (time0 && time1)
        wall = ((int64_t)end.tv_sec - (int64_t)start.tv_sec) * INT64_C(1000000000)
             + (int64_t)end.tv_nsec - (int64_t)start.tv_nsec;
    int64_t expected = (int64_t)seconds * INT64_C(1000000000);
    int valid = time0 && time1 && rc == 0 && cpu0 >= 0 && cpu1 >= cpu0 &&
                wall >= expected - INT64_C(10000000) &&
                wall <= expected + INT64_C(1000000000);
    afw_host_get_stats(&frames, &audio_bytes);
    if (!valid || frames != 1 || audio_bytes != 0) {
        fprintf(stderr, "A3_LONG_IDLE invalid seconds=%d wall_ns=%lld rc=%d frames=%d\n",
                seconds, (long long)wall, rc, (int)frames);
        return 1;
    }
    double pct = 100.0 * (double)(cpu1 - cpu0) / (double)wall;
    printf("A3_LONG_IDLE scope=native_headless requested_s=%d wall_ns=%lld cpu_ns=%lld cpu_pct=%.6f frames=%d target_0_5=%s target_0_1=%s\n",
           seconds, (long long)wall, (long long)(cpu1 - cpu0), pct, (int)frames,
           pct < 0.5 ? "PASS" : "FAIL", pct < 0.1 ? "PASS" : "FAIL");
    return pct < 0.5 ? 0 : 1;
}

int main(int argc, char **argv) {
    if (argc != 1) {
        if (argc == 2) {
            if (strcmp(argv[1], "--idle-seconds=10") == 0) return long_idle_probe(10);
            if (strcmp(argv[1], "--idle-seconds=30") == 0) return long_idle_probe(30);
            if (strcmp(argv[1], "--idle-seconds=60") == 0) return long_idle_probe(60);
        }
        fprintf(stderr, "Usage: win_host_test [--idle-seconds=10|30|60]\n");
        return 2;
    }
    const char *bmp = "afw_win_host_test.bmp";
    int32_t w = 0, h = 0, frames = 0;
    int64_t audio_bytes = 0;
    uint32_t pixels[128 * 96];
    int x, y;
    afw_host_event ev;
    int got_down = 0, got_up = 0, got_quit = 0;
    int32_t ah;
    int16_t pcm[256];

    remove(bmp);

    afw_host_set_headless(1);
    afw_host_set_size(128, 96);
    afw_host_set_screenshot(bmp);
    afw_host_add_inject_click(25, 30);
    afw_host_set_auto_exit_ms(10);

    check("window_create succeeds in headless mode",
          afw_host_window_create("Test App", 400, 600) == 0);
    afw_host_get_size(&w, &h);
    check("window size respects CLI override (128x96)", w == 128 && h == 96);

    for (y = 0; y < 96; y++) {
        for (x = 0; x < 128; x++) {
            uint8_t r = (uint8_t)(x * 2);
            uint8_t g = (uint8_t)(y * 2);
            uint8_t b = 0x80;
            pixels[y * 128 + x] = 0xFF000000u | ((uint32_t)r << 16) | ((uint32_t)g << 8) | b;
        }
    }
    check("present succeeds", afw_host_present(pixels, 128, 96) == 0);
    check("present rejects invalid dimensions", afw_host_present(pixels, 0, 96) < 0);
    check("present rejects NULL pixels", afw_host_present(NULL, 128, 96) < 0);

    /* Present a second frame and poll injected click + auto-exit */
    check("second present succeeds", afw_host_present(pixels, 128, 96) == 0);
    afw_host_sleep_ms(15);
    while (afw_host_poll_event(&ev)) {
        if (ev.type == AFW_EV_TOUCH_DOWN && ev.x == 25 && ev.y == 30) got_down = 1;
        else if (ev.type == AFW_EV_TOUCH_UP && ev.x == 25 && ev.y == 30) got_up = 1;
        else if (ev.type == AFW_EV_QUIT) got_quit = 1;
    }
    check("injected click DOWN received at (25,30)", got_down);
    check("injected click UP received at (25,30)", got_up);
    check("auto-exit QUIT event received", got_quit);

    /* Audio bridge test */
    ah = afw_host_audio_open(44100, 1, 16);
    check("audio_open returns positive handle", ah > 0);
    memset(pcm, 0x22, sizeof pcm);
    check("audio_write writes full buffer",
          afw_host_audio_write(ah, pcm, (int32_t)sizeof pcm) == (int32_t)sizeof pcm);
    check("audio_write rejects invalid handle", afw_host_audio_write(999, pcm, 32) < 0);
    check("audio_close succeeds", afw_host_audio_close(ah) == 0);

    afw_host_get_stats(&frames, &audio_bytes);
    check("frame count == 2", frames == 2);
    check("audio bytes == sizeof(pcm)", audio_bytes == (int64_t)sizeof pcm);

    check("A4 finalize initial screenshot", afw_host_finish_screenshot() == 0);
    /* Verify written 32-bit BMP screenshot */
    {
        FILE *f = fopen(bmp, "rb");
        unsigned char hdr[54];
        size_t nread = f ? fread(hdr, 1, sizeof hdr, f) : 0;
        uint32_t px0 = 0;
        size_t pxread = (f && nread == 54) ? fread(&px0, 4, 1, f) : 0;
        if (f) fclose(f);
        check("BMP screenshot created", f != NULL && nread == 54);
        check("BMP signature 'BM'", hdr[0] == 'B' && hdr[1] == 'M');
        check("BMP width == 128", read_le32(hdr + 18) == 128u);
        check("BMP height == -96 (top-down)", (int32_t)read_le32(hdr + 22) == -96);
        check("BMP bpp == 32", read_le16(hdr + 28) == 32u);
        check("BMP pixel[0] matches ARGB_8888", pxread == 1 && px0 == pixels[0]);
        remove(bmp);
    }

    /* Microphone capture bridge test (headless silence sink) */
    {
        int32_t rh = afw_host_audio_rec_open(16000, 1, 16);
        int16_t rec[128];
        memset(rec, 0x55, sizeof rec);
        check("audio_rec_open returns positive handle", rh > 0);
        check("audio_rec_read returns full requested buffer",
              afw_host_audio_rec_read(rh, rec, (int32_t)sizeof rec) == (int32_t)sizeof rec);
        check("audio_rec_read zeroes headless silence buffer", rec[0] == 0 && rec[127] == 0);
        check("audio_rec_read rejects invalid handle", afw_host_audio_rec_read(999, rec, 32) < 0);
        check("audio_rec_close succeeds", afw_host_audio_rec_close(rh) == 0);
    }

    /* File picker (headless returns 0 safely) & GPS location provider */
    {
        char fbuf[256];
        double loc[6] = { 0 };
        check("pick_file returns 0 cleanly in headless mode",
              afw_host_pick_file("application/pdf", fbuf, (int32_t)sizeof fbuf) == 0);
        check("get_location returns valid fix", afw_host_get_location(loc) == 0);
        check("get_location lat/lon in valid WGS84 range",
              loc[0] >= -90.0 && loc[0] <= 90.0 && loc[1] >= -180.0 && loc[1] <= 180.0 && loc[2] > 0.0);
        check("open_url accepts https in headless mode",
              afw_host_open_url("https://f-droid.org/") == 0);
        check("open_url rejects file:// scheme",
              afw_host_open_url("file:///etc/passwd") < 0);
        check("open_url rejects non-URL shell command",
              afw_host_open_url("cmd.exe /c calc") < 0);
        check("open_url rejects empty authority https:////",
              afw_host_open_url("https:////evil") < 0);
        check("open_url rejects shell metachars",
              afw_host_open_url("https://example.com/?a=1|calc") < 0);
    }

    /* Runtime performance & memory baseline metrics (Stage 69) */
    {
        int64_t m[6] = { -1, -1, -1, -1, -1, -1 };
        check("get_metrics rejects NULL output buffer", afw_host_get_metrics(NULL) < 0);
        check("get_metrics succeeds", afw_host_get_metrics(m) == 0);
        check("get_metrics startup_ms >= 0", m[0] >= 0);
        check("get_metrics frames == 2", m[2] == 2);
        check("get_metrics peak_rss_kb > 0", m[3] > 0);
        check("get_metrics cur_rss_kb > 0", m[4] > 0);
    }

    /* Phase 5: Streaming WAV/RIFF decoder (no whole-file cap), seek, virtual paths,
     * isolated WebView2 profile, and notification bridge */
    {
        const char *wav_file = "afw_stream_test.wav";
        const int32_t rate = 22050;
        const int32_t channels = 2;
        const int32_t frames_total = 33075; /* exact 1500 ms */
        const int32_t samples_total = frames_total * channels;
        const uint32_t data_bytes = (uint32_t)(samples_total * 2);
        unsigned char whdr[44];
        FILE *wf;
        int32_t i;

        remove(wav_file);
        memset(whdr, 0, sizeof whdr);
        memcpy(whdr + 0, "RIFF", 4);
        {
            uint32_t riff_sz = 36u + data_bytes;
            whdr[4] = (unsigned char)(riff_sz & 0xFFu);
            whdr[5] = (unsigned char)((riff_sz >> 8) & 0xFFu);
            whdr[6] = (unsigned char)((riff_sz >> 16) & 0xFFu);
            whdr[7] = (unsigned char)((riff_sz >> 24) & 0xFFu);
        }
        memcpy(whdr + 8, "WAVEfmt ", 8);
        whdr[16] = 16; /* fmt chunk size */
        whdr[20] = 1;  /* PCM */
        whdr[22] = (unsigned char)channels;
        whdr[24] = (unsigned char)(rate & 0xFF);
        whdr[25] = (unsigned char)((rate >> 8) & 0xFF);
        {
            uint32_t byte_rate = (uint32_t)(rate * channels * 2);
            whdr[28] = (unsigned char)(byte_rate & 0xFFu);
            whdr[29] = (unsigned char)((byte_rate >> 8) & 0xFFu);
            whdr[30] = (unsigned char)((byte_rate >> 16) & 0xFFu);
            whdr[31] = (unsigned char)((byte_rate >> 24) & 0xFFu);
        }
        whdr[32] = (unsigned char)(channels * 2); /* block align */
        whdr[34] = 16; /* bits per sample */
        memcpy(whdr + 36, "data", 4);
        whdr[40] = (unsigned char)(data_bytes & 0xFFu);
        whdr[41] = (unsigned char)((data_bytes >> 8) & 0xFFu);
        whdr[42] = (unsigned char)((data_bytes >> 16) & 0xFFu);
        whdr[43] = (unsigned char)((data_bytes >> 24) & 0xFFu);

        wf = fopen(wav_file, "wb");
        check("streaming test WAV created", wf != NULL);
        if (wf) {
            fwrite(whdr, 1, sizeof whdr, wf);
            for (i = 0; i < frames_total; i++) {
                int16_t lr[2];
                lr[0] = (int16_t)((i % 10000) - 5000);
                lr[1] = (int16_t)(5000 - (i % 10000));
                fwrite(lr, 2, 2, wf);
            }
            fclose(wf);
        }

        afw_host_set_app_data_dir("/__afw_apk__", ".", "afw_test_profile");

        {
            int32_t meta[4] = { 0, 0, 0, 0 };
            int32_t mh = afw_host_media_open("/__afw_apk__/afw_stream_test.wav", meta);
            int16_t chunk[4096];
            int32_t total_read = 0, sample_ok = 1;
            int32_t n;

            check("media_open resolves /__afw_apk__ virtual path", mh > 0);
            check("media_open sample_rate == 22050", meta[0] == 22050);
            check("media_open channels == 2", meta[1] == 2);
            check("media_open duration_ms == 1500", meta[2] == 1500);
            check("media_open bits == 16", meta[3] == 16);

            while ((n = afw_host_media_read(mh, chunk, 4096)) > 0) {
                for (i = 0; i < n; i++) {
                    int32_t idx = total_read + i;
                    int32_t fr = idx / 2;
                    int16_t exp = (idx % 2 == 0)
                        ? (int16_t)((fr % 10000) - 5000)
                        : (int16_t)(5000 - (fr % 10000));
                    if (chunk[i] != exp) sample_ok = 0;
                }
                total_read += n;
            }
            check("media_read streams exact total samples", total_read == samples_total);
            check("media_read sample values match PCM ramp", sample_ok);
            check("media_read at EOF returns 0", afw_host_media_read(mh, chunk, 128) == 0);

            /* Seek forward to 500 ms (frame 11025) and verify exact PCM */
            check("media_seek to 500ms succeeds", afw_host_media_seek(mh, 500) == 0);
            n = afw_host_media_read(mh, chunk, 4);
            check("media_read after 500ms seek returns 4 samples", n == 4);
            check("media_read after 500ms seek matches frame 11025",
                  chunk[0] == (int16_t)((11025 % 10000) - 5000) &&
                  chunk[1] == (int16_t)(5000 - (11025 % 10000)));

            /* Seek backward to 0 ms and verify frame 0 */
            check("media_seek backward to 0ms succeeds", afw_host_media_seek(mh, 0) == 0);
            n = afw_host_media_read(mh, chunk, 2);
            check("media_read after rewind matches frame 0",
                  n == 2 && chunk[0] == -5000 && chunk[1] == 5000);

            check("media_close succeeds", afw_host_media_close(mh) == 0);
            check("media_read after close returns -1", afw_host_media_read(mh, chunk, 2) < 0);
            check("media_open rejects nonexistent path",
                  afw_host_media_open("afw_does_not_exist_12345.wav", meta) < 0);
        }

        /* Legacy whole-file wrapper reuses streaming path */
        {
            int32_t ns = 0, sr = 0, ch = 0;
            int16_t *all = afw_host_media_decode_alloc(wav_file, &ns, &sr, &ch);
            check("media_decode_alloc succeeds via streaming backend",
                  all != NULL && ns == samples_total && sr == 22050 && ch == 2);
            if (all) {
                check("media_decode_alloc first & last frames match",
                      all[0] == -5000 && all[1] == 5000 &&
                      all[samples_total - 2] == (int16_t)(((frames_total - 1) % 10000) - 5000));
                afw_host_free_buf(all);
            }
        }

        /* Per-app isolated WebView2 profile & invalid handle/JS checks */
        {
            char dir_buf[256] = { 0 };
            char js_buf[64] = { 0 };
            char url_buf[64] = { 0 };
            int32_t dlen = afw_host_webview_get_user_data_dir(dir_buf, (int32_t)sizeof dir_buf);
            check("webview_get_user_data_dir returns isolated app subdir",
                  dlen > 0 && strstr(dir_buf, "afw_test_profile") != NULL &&
                  strstr(dir_buf, "webview2") != NULL);
            check("webview_poll_js rejects invalid eval_id 0",
                  afw_host_webview_poll_js(0, js_buf, (int32_t)sizeof js_buf) < 0);
            check("webview_poll_js rejects unknown eval_id 99",
                  afw_host_webview_poll_js(99, js_buf, (int32_t)sizeof js_buf) < 0);
            check("webview_get_url rejects invalid handle 0",
                  afw_host_webview_get_url(0, url_buf, (int32_t)sizeof url_buf) < 0);
            check("webview_get_url rejects out-of-range handle 17",
                  afw_host_webview_get_url(17, url_buf, (int32_t)sizeof url_buf) < 0);
        }

        /* Notification host bridge */
        {
            check("notify_show succeeds in headless mode",
                  afw_host_notify_show(42, "AFW Alert", "Alarm fired") == 0);
            check("notify_cancel succeeds in headless mode",
                  afw_host_notify_cancel(42) == 0);
        }

        remove(wav_file);
    }


    /* A1: a static UI can render only once. Scripted input, including a
     * swipe, and auto-exit must progress without more presents. */
    {
        int down = 0, move = 0, up = 0, quit = 0, i;
        afw_host_set_screenshot(NULL);
        afw_host_add_inject_swipe(10, 20, 50, 60);
        afw_host_set_auto_exit_ms(10);
        check("A1 static window create", afw_host_window_create("Static", 128, 96) == 0);
        check("A1 static single present", afw_host_present(pixels, 128, 96) == 0);
        for (i = 0; i < 150 && !quit; i++) {
            while (afw_host_poll_event(&ev)) {
                if (ev.type == AFW_EV_TOUCH_DOWN) down++;
                else if (ev.type == AFW_EV_TOUCH_MOVE) move++;
                else if (ev.type == AFW_EV_TOUCH_UP) up++;
                else if (ev.type == AFW_EV_QUIT) quit++;
            }
            if (!quit) afw_host_sleep_ms(20);
        }
        check("A1 static scripted click and swipe DOWN", down == 2);
        check("A1 static scripted swipe MOVE", move == 5);
        check("A1 static scripted click and swipe UP", up == 2);
        check("A1 static auto-exit QUIT", quit == 1);
        afw_host_get_stats(&frames, &audio_bytes);
        check("A1 static input does not require more presents", frames == 1);
    }

    /* A3: identical static fixture, now driven by event/deadline wait. */
    {
        int down = 0, move = 0, up = 0, quit = 0, i;
        check("A3 static window create", afw_host_window_create("EventWait", 128, 96) == 0);
        check("A3 static single present", afw_host_present(pixels, 128, 96) == 0);
        for (i = 0; i < 20 && !quit; i++) {
            while (afw_host_poll_event(&ev)) {
                if (ev.type == AFW_EV_TOUCH_DOWN) down++;
                else if (ev.type == AFW_EV_TOUCH_MOVE) move++;
                else if (ev.type == AFW_EV_TOUCH_UP) up++;
                else if (ev.type == AFW_EV_QUIT) quit++;
            }
            if (!quit) check("A3 host event wait succeeds", afw_host_wait_events(1000) >= 0);
        }
        check("A3 event-driven fixture DOWN", down == 2);
        check("A3 event-driven fixture MOVE", move == 5);
        check("A3 event-driven fixture UP", up == 2);
        check("A3 event-driven auto-exit", quit == 1);
        afw_host_get_stats(&frames, &audio_bytes);
        check("A3 event-driven fixture only one present", frames == 1);
    }

    /* Native static fixture: no input remains, no redraw, no background audio.
     * This is not a measurement of ART or a real APK's background workers. */
    {
        struct timespec start, end;
        int64_t cpu0, cpu1, wall = 0;
        int time0 = timespec_get(&start, TIME_UTC) == TIME_UTC;
        cpu0 = afw_os_process_cpu_ns();
        int rc = afw_host_wait_events(3000);
        cpu1 = afw_os_process_cpu_ns();
        int time1 = timespec_get(&end, TIME_UTC) == TIME_UTC;
        if (time0 && time1)
            wall = ((int64_t)end.tv_sec - (int64_t)start.tv_sec) * INT64_C(1000000000)
                 + (int64_t)end.tv_nsec - (int64_t)start.tv_nsec;
        int valid = time0 && time1 && wall >= INT64_C(2990000000) && cpu0 >= 0 && cpu1 >= cpu0;
        double pct = valid ? 100.0 * (double)(cpu1 - cpu0) / (double)wall : -1.0;
        check("A3 static idle wait timed out normally", rc == 0);
        check("A3 static idle CPU measurement valid", valid);
        check("A3 native static idle CPU <2 percent of one core", valid && pct < 2.0);
        printf("A3_NATIVE_STATIC_IDLE wall_ns=%lld cpu_pct=%.3f rc=%d\n",
               (long long)wall, pct, rc);
        afw_host_get_stats(&frames, &audio_bytes);
        check("A3 no additional presents during static idle", frames == 1);
    }

    /* A4: identical software frames need no new copy; changed pixels and
     * dimensions must still be copied. A GPU frame invalidates SW cache. */
    {
        uint64_t before;
        afw_host_set_auto_exit_ms(0);
        check("A4 window create", afw_host_window_create("Copies", 128, 96) == 0);
        check("A4 initial present", afw_host_present(pixels, 128, 96) == 0);
        before = afw_host_software_copy_count();
        check("A4 initial frame copied", before == 1);
        check("A4 identical present succeeds", afw_host_present(pixels, 128, 96) == 0);
        check("A4 unchanged pixels do not copy", afw_host_software_copy_count() == before);
        pixels[0] ^= 1u;
        check("A4 changed present succeeds", afw_host_present(pixels, 128, 96) == 0);
        check("A4 changed pixels copy", afw_host_software_copy_count() == before + 1);
        before = afw_host_software_copy_count();
        check("A4 resized present succeeds", afw_host_present(pixels, 64, 96) == 0);
        check("A4 resized frame copies", afw_host_software_copy_count() == before + 1);
        before = afw_host_software_copy_count();
        afw_host_notify_gpu_frame(128, 96, NULL);
        check("A4 software after GPU size change succeeds", afw_host_present(pixels, 128, 96) == 0);
        check("A4 software after GPU frame copies", afw_host_software_copy_count() == before + 1);
    }
    /* A4 screenshot request must capture final pixels once, not per present. */
    {
        const char *shot = "afw_once_test.bmp";
        FILE *f;
        uint32_t px = 0;
        remove(shot);
        afw_host_set_screenshot(shot);
        check("A4 first requested frame", afw_host_present(pixels, 128, 96) == 0);
        f = fopen(shot, "rb");
        check("A4 no BMP written before finalize", f == NULL);
        if (f) fclose(f);
        pixels[0] ^= 0x00010101u;
        check("A4 final requested frame", afw_host_present(pixels, 128, 96) == 0);
        check("A4 finalize screenshot succeeds", afw_host_finish_screenshot() == 0);
        f = fopen(shot, "rb");
        check("A4 final BMP contains last pixels", f && fseek(f, 54, SEEK_SET) == 0 &&
              fread(&px, 4, 1, f) == 1 && px == pixels[0]);
        if (f) fclose(f);
        remove(shot);
        check("A4 repeated finalize succeeds", afw_host_finish_screenshot() == 0);
        check("A4 present after finalize succeeds", afw_host_present(pixels, 128, 96) == 0);
        f = fopen(shot, "rb");
        check("A4 consumed request never rewrites BMP", f == NULL);
        if (f) fclose(f);
        afw_host_set_screenshot(shot);
        check("A4 new request finalizes", afw_host_finish_screenshot() == 0);
        f = fopen(shot, "rb");
        check("A4 same path can be requested again", f != NULL);
        if (f) fclose(f);
        afw_host_set_screenshot(NULL);
        remove(shot);
    }
    printf("win_host_test: %d passed, %d failed\n", g_pass, g_fail);
    return g_fail ? 1 : 0;
}
