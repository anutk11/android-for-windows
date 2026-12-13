package com.afw;

/** Extracted host frame pacing (legacy fixed sleep, before A2). */
public final class AfwFrameClock {
    public void reset() {}
    public long delayAfterFrame(long startedNs, long finishedNs) { return 16_000_000L; }
}
