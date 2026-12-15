package android.os;

/**
 * Pure-Java android.os.Trace stub placed ahead of Android 14 framework.jar on
 * bootclasspath so TraceCompat and framework classes never invoke missing
 * libandroid_runtime JNI natives.
 */
public final class Trace {
    public static final long TRACE_TAG_NEVER = 0L;
    public static final long TRACE_TAG_ALWAYS = 1L << 0;
    public static final long TRACE_TAG_GRAPHICS = 1L << 1;
    public static final long TRACE_TAG_INPUT = 1L << 2;
    public static final long TRACE_TAG_VIEW = 1L << 3;
    public static final long TRACE_TAG_WEBVIEW = 1L << 4;
    public static final long TRACE_TAG_WINDOW_MANAGER = 1L << 5;
    public static final long TRACE_TAG_ACTIVITY_MANAGER = 1L << 6;
    public static final long TRACE_TAG_SYNC_MANAGER = 1L << 7;
    public static final long TRACE_TAG_AUDIO = 1L << 8;
    public static final long TRACE_TAG_VIDEO = 1L << 9;
    public static final long TRACE_TAG_CAMERA = 1L << 10;
    public static final long TRACE_TAG_HAL = 1L << 11;
    public static final long TRACE_TAG_APP = 1L << 12;
    public static final long TRACE_TAG_RESOURCES = 1L << 13;
    public static final long TRACE_TAG_DALVIK = 1L << 14;
    public static final long TRACE_TAG_DATABASE = 1L << 20;

    private Trace() {}

    public static boolean isEnabled() { return false; }
    public static boolean isTagEnabled(long traceTag) { return false; }
    public static void beginSection(String sectionName) {}
    public static void endSection() {}
    public static void beginAsyncSection(String methodName, int cookie) {}
    public static void endAsyncSection(String methodName, int cookie) {}
    public static void setCounter(String counterName, long counterValue) {}
    public static void traceBegin(long traceTag, String methodName) {}
    public static void traceEnd(long traceTag) {}
    public static void asyncTraceBegin(long traceTag, String methodName, int cookie) {}
    public static void asyncTraceEnd(long traceTag, String methodName, int cookie) {}
    public static void traceCounter(long traceTag, String counterName, int counterValue) {}
    public static void setAppTracingAllowed(boolean allowed) {}
    public static void setTracingEnabled(boolean enabled, int debugFlags) {}
}
