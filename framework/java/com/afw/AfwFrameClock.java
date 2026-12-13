package com.afw;

/** Monotonic 60Hz frame deadline. Only the remaining frame budget is slept. */
public final class AfwFrameClock {
    private static final long PERIOD_NS = 16_666_666L;
    private long deadlineNs;
    private boolean scheduled;

    public void reset() { scheduled = false; }

    public long delayAfterFrame(long startedNs, long finishedNs) {
        // Differences (rather than absolute comparisons) remain valid across
        // System.nanoTime wraparound, for intervals below 2^63 nanoseconds.
        if (!scheduled || startedNs - deadlineNs >= PERIOD_NS ||
                deadlineNs - startedNs >= PERIOD_NS) {
            deadlineNs = startedNs;
            scheduled = true;
        }
        deadlineNs += PERIOD_NS;
        long remaining = deadlineNs - finishedNs;
        if (remaining <= 0) {
            // No catch-up burst and no extra sleep after an over-budget draw.
            deadlineNs = finishedNs;
            return 0;
        }
        return remaining;
    }
}
