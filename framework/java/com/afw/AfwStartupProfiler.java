package com.afw;

import java.util.Arrays;
import java.util.Locale;

/**
 * Stage 4 & Stage 5 Java-side startup phase profiler, frame-time percentile tracker,
 * and heap/resource memory breakdown emitter.
 */
public final class AfwStartupProfiler {
    private static final int MAX_FRAME_SAMPLES = 1024;

    private final long launchStartNs;
    private long apkInspectMs;
    private long zipExtractMs;
    private boolean zipCacheHit;
    private long resourceLoadMs;
    private long dexLoadMs;
    private long appOnCreateMs;
    private long activityOnCreateMs;
    private long firstLayoutMs;
    private long firstFrameMs;
    private long firstInteractiveMs;

    private final double[] frameMs = new double[MAX_FRAME_SAMPLES];
    private int frameCount;
    private double inputLatencyMs = -1.0;

    public AfwStartupProfiler() {
        this.launchStartNs = System.nanoTime();
    }

    public static long nowNs() {
        return System.nanoTime();
    }

    public static long elapsedMs(long startNs) {
        return Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    }

    public void setApkInspectMs(long ms) { apkInspectMs = ms; }
    public void setZipExtractMs(long ms, boolean cacheHit) { zipExtractMs = ms; zipCacheHit = cacheHit; }
    public void setResourceLoadMs(long ms) { resourceLoadMs = ms; }
    public void setDexLoadMs(long ms) { dexLoadMs = ms; }
    public void setAppOnCreateMs(long ms) { appOnCreateMs = ms; }
    public void setActivityOnCreateMs(long ms) { activityOnCreateMs = ms; }

    public void markFirstLayout() {
        if (firstLayoutMs == 0L) firstLayoutMs = elapsedMs(launchStartNs);
    }

    public void markFirstFrame() {
        if (firstFrameMs == 0L) firstFrameMs = Math.max(1L, elapsedMs(launchStartNs));
    }

    public void markFirstInteractive() {
        if (firstInteractiveMs == 0L) firstInteractiveMs = Math.max(firstFrameMs, elapsedMs(launchStartNs));
    }

    public void recordFrameDrawNs(long drawNs) {
        if (frameCount < MAX_FRAME_SAMPLES) {
            frameMs[frameCount++] = drawNs / 1_000_000.0;
        }
    }

    public void recordInputLatencyNs(long latencyNs) {
        double ms = latencyNs / 1_000_000.0;
        if (inputLatencyMs < 0.0 || ms < inputLatencyMs) {
            inputLatencyMs = ms;
        }
    }

    private static double percentile(double[] sorted, int n, double p) {
        if (n <= 0) return 0.0;
        if (n == 1) return sorted[0];
        double k = (n - 1) * (p / 100.0);
        int lo = (int) Math.floor(k);
        int hi = (int) Math.ceil(k);
        if (lo == hi) return sorted[lo];
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (k - lo);
    }

    public void printSummary(int resStrings, int resStyles, int providers, int services) {
        System.out.printf(Locale.US,
            "[afw] phase_summary: apk_inspect_ms=%d zip_extract_ms=%d zip_cache_hit=%s " +
            "res_load_ms=%d dex_load_ms=%d app_oncreate_ms=%d act_oncreate_ms=%d " +
            "first_layout_ms=%d ttff_ms=%d tti_ms=%d%n",
            apkInspectMs, zipExtractMs, zipCacheHit ? "true" : "false",
            resourceLoadMs, dexLoadMs, appOnCreateMs, activityOnCreateMs,
            firstLayoutMs, firstFrameMs, firstInteractiveMs);

        if (frameCount > 0) {
            double[] copy = Arrays.copyOf(frameMs, frameCount);
            Arrays.sort(copy);
            double p50 = percentile(copy, frameCount, 50.0);
            double p95 = percentile(copy, frameCount, 95.0);
            double p99 = percentile(copy, frameCount, 99.0);
            if (inputLatencyMs >= 0.0) {
                System.out.printf(Locale.US,
                    "[afw] frame_times_ms: p50=%.2f p95=%.2f p99=%.2f input_latency_ms=%.2f%n",
                    p50, p95, p99, inputLatencyMs);
            } else {
                System.out.printf(Locale.US,
                    "[afw] frame_times_ms: p50=%.2f p95=%.2f p99=%.2f%n",
                    p50, p95, p99);
            }
        }

        Runtime rt = Runtime.getRuntime();
        long totalMb = rt.totalMemory() / (1024L * 1024L);
        long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
        long maxMb = rt.maxMemory() / (1024L * 1024L);
        System.out.printf(Locale.US,
            "[afw] java_mem_profile: heap_used_mb=%d heap_total_mb=%d heap_max_mb=%d " +
            "res_strings=%d res_styles=%d providers=%d services=%d%n",
            usedMb, totalMb, maxMb, resStrings, resStyles, providers, services);
    }
}
