package android.os;

public class PowerManager {
    public static final int PARTIAL_WAKE_LOCK = 1;
    public static final int SCREEN_DIM_WAKE_LOCK = 6;
    public static final int SCREEN_BRIGHT_WAKE_LOCK = 10;
    public static final int FULL_WAKE_LOCK = 26;
    public static final int ACQUIRE_CAUSES_WAKEUP = 0x10000000;
    public static final int ON_AFTER_RELEASE = 0x20000000;

    public final class WakeLock {
        private boolean mHeld = false;
        private boolean mRefCounted = true;
        private int mCount = 0;

        public void setReferenceCounted(boolean value) { mRefCounted = value; }
        public void acquire() { mCount++; mHeld = true; }
        public void acquire(long timeout) { acquire(); }
        public void release() {
            if (!mRefCounted || --mCount <= 0) { mCount = 0; mHeld = false; }
        }
        public void release(int flags) { release(); }
        public boolean isHeld() { return mHeld; }
    }

    public WakeLock newWakeLock(int levelAndFlags, String tag) { return new WakeLock(); }
    public boolean isInteractive() { return true; }
    public boolean isScreenOn() { return true; }
    public boolean isPowerSaveMode() { return false; }
    public boolean isDeviceIdleMode() { return false; }
    public boolean isIgnoringBatteryOptimizations(String packageName) { return true; }
}
