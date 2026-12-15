package android.os;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * AOSP API 34-conformant android.os.PowerManager for AFW.
 */
public final class PowerManager {
    public static final int PARTIAL_WAKE_LOCK = 1;
    public static final int SCREEN_DIM_WAKE_LOCK = 6;
    public static final int SCREEN_BRIGHT_WAKE_LOCK = 10;
    public static final int FULL_WAKE_LOCK = 26;
    public static final int PROXIMITY_SCREEN_OFF_WAKE_LOCK = 32;
    public static final int ACQUIRE_CAUSES_WAKEUP = 0x10000000;
    public static final int ON_AFTER_RELEASE = 0x20000000;
    public static final int RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY = 1;

    public static final String ACTION_POWER_SAVE_MODE_CHANGED = "android.os.action.POWER_SAVE_MODE_CHANGED";
    public static final String ACTION_DEVICE_IDLE_MODE_CHANGED = "android.os.action.DEVICE_IDLE_MODE_CHANGED";
    public static final String ACTION_DEVICE_LIGHT_IDLE_MODE_CHANGED = "android.os.action.DEVICE_LIGHT_IDLE_MODE_CHANGED";
    public static final String ACTION_LOW_POWER_STANDBY_ENABLED_CHANGED = "android.os.action.LOW_POWER_STANDBY_ENABLED_CHANGED";
    public static final String ACTION_LOW_POWER_STANDBY_POLICY_CHANGED = "android.os.action.LOW_POWER_STANDBY_POLICY_CHANGED";
    public static final String FEATURE_WAKE_ON_LAN_IN_LOW_POWER_STANDBY = "com.android.lowpowerstandby.WAKE_ON_LAN";

    public static final int LOCATION_MODE_NO_CHANGE = 0;
    public static final int LOCATION_MODE_GPS_DISABLED_WHEN_SCREEN_OFF = 1;
    public static final int LOCATION_MODE_ALL_DISABLED_WHEN_SCREEN_OFF = 2;
    public static final int LOCATION_MODE_FOREGROUND_ONLY = 3;
    public static final int LOCATION_MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF = 4;

    public static final int LOW_POWER_STANDBY_ALLOWED_REASON_VOICE_INTERACTION = 1;
    public static final int LOW_POWER_STANDBY_ALLOWED_REASON_TEMP_POWER_SAVE_ALLOWLIST = 2;
    public static final int LOW_POWER_STANDBY_ALLOWED_REASON_ONGOING_CALL = 4;

    public static final int THERMAL_STATUS_NONE = 0;
    public static final int THERMAL_STATUS_LIGHT = 1;
    public static final int THERMAL_STATUS_MODERATE = 2;
    public static final int THERMAL_STATUS_SEVERE = 3;
    public static final int THERMAL_STATUS_CRITICAL = 4;
    public static final int THERMAL_STATUS_EMERGENCY = 5;
    public static final int THERMAL_STATUS_SHUTDOWN = 6;

    public interface OnThermalStatusChangedListener {
        void onThermalStatusChanged(int status);
    }

    public interface OnThermalHeadroomChangedListener {
        void onThermalHeadroomChanged(float headroom, float forecastHeadroom, int forecastSeconds, Map<Integer, Float> thresholds);
    }

    public final class WakeLock {
        private final int mLevelAndFlags;
        private final String mTag;
        private boolean mHeld = false;
        private boolean mRefCounted = true;
        private int mCount = 0;

        WakeLock(int levelAndFlags, String tag) {
            mLevelAndFlags = levelAndFlags;
            mTag = tag != null ? tag : "afw";
        }

        public synchronized void setReferenceCounted(boolean value) { mRefCounted = value; }
        public synchronized void acquire() { mCount++; mHeld = true; }
        public synchronized void acquire(long timeout) { acquire(); }
        public synchronized void release() {
            if (!mRefCounted || --mCount <= 0) { mCount = 0; mHeld = false; }
        }
        public synchronized void release(int flags) { release(); }
        public synchronized boolean isHeld() { return mHeld; }
        public void setWorkSource(WorkSource ws) {}
        @Override public String toString() {
            return "WakeLock{" + mTag + " held=" + mHeld + " flags=0x" + Integer.toHexString(mLevelAndFlags) + "}";
        }
    }

    private final List<OnThermalStatusChangedListener> mThermalListeners = new CopyOnWriteArrayList<>();

    public WakeLock newWakeLock(int levelAndFlags, String tag) { return new WakeLock(levelAndFlags, tag); }
    public boolean isWakeLockLevelSupported(int level) {
        return level == PARTIAL_WAKE_LOCK || level == SCREEN_DIM_WAKE_LOCK
                || level == SCREEN_BRIGHT_WAKE_LOCK || level == FULL_WAKE_LOCK;
    }
    public boolean isInteractive() { return true; }
    public boolean isScreenOn() { return true; }
    public boolean isPowerSaveMode() { return false; }
    public boolean isDeviceIdleMode() { return false; }
    public boolean isDeviceLightIdleMode() { return false; }
    public boolean isLowPowerStandbyEnabled() { return false; }
    public boolean isExemptFromLowPowerStandby() { return true; }
    public boolean isAllowedInLowPowerStandby(int reason) { return true; }
    public boolean isAllowedInLowPowerStandby(String feature) { return true; }
    public boolean isIgnoringBatteryOptimizations(String packageName) { return true; }
    public boolean isSustainedPerformanceModeSupported() { return false; }
    public boolean isRebootingUserspaceSupported() { return false; }
    public int getLocationPowerSaveMode() { return LOCATION_MODE_NO_CHANGE; }
    public int getCurrentThermalStatus() { return THERMAL_STATUS_NONE; }
    public float getThermalHeadroom(int forecastSeconds) { return Float.NaN; }
    public Map<Integer, Float> getThermalHeadroomThresholds() { return Collections.emptyMap(); }
    public Duration getBatteryDischargePrediction() { return null; }
    public boolean isBatteryDischargePredictionPersonalized() { return false; }
    public void reboot(String reason) {}

    public void addThermalStatusListener(OnThermalStatusChangedListener listener) {
        if (listener != null && !mThermalListeners.contains(listener)) {
            mThermalListeners.add(listener);
            listener.onThermalStatusChanged(THERMAL_STATUS_NONE);
        }
    }

    public void addThermalStatusListener(Executor executor, final OnThermalStatusChangedListener listener) {
        if (listener != null && !mThermalListeners.contains(listener)) {
            mThermalListeners.add(listener);
            if (executor != null) {
                executor.execute(new Runnable() {
                    @Override public void run() { listener.onThermalStatusChanged(THERMAL_STATUS_NONE); }
                });
            } else {
                listener.onThermalStatusChanged(THERMAL_STATUS_NONE);
            }
        }
    }

    public void removeThermalStatusListener(OnThermalStatusChangedListener listener) {
        if (listener != null) mThermalListeners.remove(listener);
    }

    public void addThermalHeadroomListener(OnThermalHeadroomChangedListener listener) {}
    public void addThermalHeadroomListener(Executor executor, OnThermalHeadroomChangedListener listener) {}
    public void removeThermalHeadroomListener(OnThermalHeadroomChangedListener listener) {}
}
