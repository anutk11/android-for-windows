package com.afw;

import java.util.Arrays;

/** Optional wall-time instrumentation. No allocations on the per-frame path.
 * CPU counters cover the process (including workers), not just the UI thread.
 * Present measures return from submission, not display scanout or GPU completion.
 */
final class AfwFrameProfile {
    static final int LIMIT = 1024;
    private final long[][] samples = new long[5][LIMIT];
    private int count, overBudget, failed, waits;
    private long start, mark, measure, layout, draw, cpuStart, inputStart;
    private long cpuTotal, wallTotal, inputTotal, longestWait, longestCpu = -1;
    private int inputs;
    private boolean cpuValid = true;

    void input(long now) {
        if (inputStart == 0) inputStart = now;
    }

    void waited(long wall, long cpu) {
        waits++;
        if (wall > longestWait) {
            longestWait = wall;
            longestCpu = cpu;
        }
    }

    void begin(long now, long cpu) {
        start = now;
        cpuStart = cpu;
        measure = layout = draw = 0;
    }

    void mark(long now) { mark = now; }
    void measured(long now) { measure += now - mark; mark = now; }
    void laidOut(long now) { layout += now - mark; }
    void drawn(long now) { draw = now - mark; }

    void finish(long now, long cpu, boolean ok) {
        if (!ok) {
            failed++;
            inputStart = 0;
            return;
        }
        int i = count++ % LIMIT;
        long wall = now - start;
        samples[0][i] = measure;
        samples[1][i] = layout;
        samples[2][i] = draw;
        samples[3][i] = now - mark;
        samples[4][i] = wall;
        wallTotal += wall;
        if (wall > 16666667L) overBudget++;
        if (cpuStart < 0 || cpu < cpuStart) cpuValid = false;
        else cpuTotal += cpu - cpuStart;
        if (inputStart != 0) {
            inputs++;
            inputTotal += now - inputStart;
            inputStart = 0;
        }
    }

    static long percentile(long[] sorted, int n, int pct) {
        return sorted[(n * pct + 99) / 100 - 1];
    }

    String report() {
        int n = Math.min(count, LIMIT);
        StringBuilder s = new StringBuilder("[afw] frame_profile presented=").append(count)
            .append(" failed=").append(failed).append(" samples=").append(n)
            .append(" over_60hz_budget=").append(overBudget)
            .append(" frame_wall_ns=").append(wallTotal)
            .append(" frame_process_cpu_ns=").append(cpuValid && n > 0 ? cpuTotal : -1)
            .append(" input_frames=").append(inputs)
            .append(" dispatch_to_submit_avg_ns=").append(inputs > 0 ? inputTotal / inputs : -1)
            .append(" waits=").append(waits).append(" longest_wait_ns=").append(longestWait)
            .append(" longest_wait_process_cpu_ns=").append(longestCpu);
        if (n == 0) return s.toString();
        String[] labels = {"measure", "layout", "draw", "present", "frame"};
        for (int j = 0; j < samples.length; j++) {
            long[] a = Arrays.copyOf(samples[j], n);
            Arrays.sort(a);
            s.append(' ').append(labels[j]).append("_p50_p95_p99_ns=")
                .append(percentile(a, n, 50)).append(',')
                .append(percentile(a, n, 95)).append(',')
                .append(percentile(a, n, 99));
        }
        return s.toString();
    }
}
