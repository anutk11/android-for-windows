package com.afw;

public final class AfwFrameProfileTest {
    static void check(String report, String expected) {
        if (!report.contains(expected)) throw new AssertionError(expected + " missing in " + report);
    }

    public static void main(String[] args) {
        AfwFrameProfile p = new AfwFrameProfile();
        check(p.report(), "samples=0");
        check(p.report(), "frame_process_cpu_ns=-1");
        p.waited(50, 3);
        p.waited(10, 5);
        p.input(1);
        p.begin(5, 7);
        p.finish(6, 10, false);
        p.input(7);
        p.input(8);
        p.begin(10, 11);
        p.mark(12); p.measured(14); p.laidOut(17);
        p.mark(20); p.measured(21); p.laidOut(25);
        p.mark(25); p.drawn(35);
        p.mark(36); p.finish(40, 25, true);
        String s = p.report();
        check(s, "presented=1 failed=1 samples=1");
        check(s, "longest_wait_ns=50 longest_wait_process_cpu_ns=3");
        check(s, "frame_process_cpu_ns=14 ");
        check(s, "dispatch_to_submit_avg_ns=33 ");
        check(s, "measure_p50_p95_p99_ns=3,3,3");
        check(s, "layout_p50_p95_p99_ns=7,7,7");
        check(s, "draw_p50_p95_p99_ns=10,10,10");
        check(s, "present_p50_p95_p99_ns=4,4,4");
        check(s, "frame_p50_p95_p99_ns=30,30,30");
        p = new AfwFrameProfile();
        for (int i = 0; i <= 1024; i++) {
            p.begin(0, -1);
            p.mark(0);
            p.finish(i == 0 ? 20000000 : i, -1, true);
        }
        check(p.report(), "samples=1024 over_60hz_budget=1");
        check(p.report(), "frame_p50_p95_p99_ns=512,973,1014");
        check(p.report(), "frame_process_cpu_ns=-1");
        System.out.println("AfwFrameProfileTest PASS");
    }
}
