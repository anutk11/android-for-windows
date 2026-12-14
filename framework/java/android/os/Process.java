package android.os;

public class Process {
    public static final int THREAD_PRIORITY_DEFAULT = 0;
    public static final int THREAD_PRIORITY_LOWEST = 19;
    public static final int THREAD_PRIORITY_BACKGROUND = 10;
    public static final int THREAD_PRIORITY_FOREGROUND = -2;
    public static final int THREAD_PRIORITY_DISPLAY = -4;
    public static final int THREAD_PRIORITY_URGENT_DISPLAY = -8;
    public static final int THREAD_PRIORITY_AUDIO = -16;
    public static final int THREAD_PRIORITY_URGENT_AUDIO = -19;
    public static final int THREAD_PRIORITY_MORE_FAVORABLE = -1;
    public static final int THREAD_PRIORITY_LESS_FAVORABLE = 1;

    public static final int SYSTEM_UID = 1000;
    public static final int FIRST_APPLICATION_UID = 10000;

    private static final long sStartUptime = SystemClock.uptimeMillis();
    private static final long sStartElapsed = SystemClock.elapsedRealtime();

    public static int myPid() { return 1000; }
    public static int myTid() { return (int) Thread.currentThread().getId(); }
    public static int myUid() { return FIRST_APPLICATION_UID; }
    public static UserHandle myUserHandle() { return UserHandle.getUserHandleForUid(myUid()); }
    public static boolean is64Bit() { return true; }
    public static boolean isApplicationUid(int uid) { return uid >= FIRST_APPLICATION_UID; }
    public static long getStartUptimeMillis() { return sStartUptime; }
    public static long getStartElapsedRealtime() { return sStartElapsed; }
    public static void setThreadPriority(int priority) {}
    public static void setThreadPriority(int tid, int priority) {}
    public static int getThreadPriority(int tid) { return THREAD_PRIORITY_DEFAULT; }
    public static void sendSignal(int pid, int signal) {}
    public static void killProcess(int pid) {
        System.err.println("[afw] Process.killProcess requested");
        // The host framebuffer and final capture are owned by the UI thread.
        // Do not wait on that thread during termination: an app may hold a
        // lock needed by it. Preserve the existing process exit semantics.
        Looper main = Looper.getMainLooper();
        try {
            if (main != null && main.isCurrentThread()) {
                if (com.afw.AfwHost.finishScreenshot() != 0)
                    System.err.println("[afw] killProcess final screenshot unavailable");
            } else {
                System.err.println("[afw] killProcess outside UI thread; final screenshot not attempted");
            }
        } finally {
            System.exit(0);
        }
    }
}
