package android.app;

import android.content.AfwSharedPreferences;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.media.AudioManager;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.WindowManager;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

public class Application extends ContextWrapper {
    private String mPackageName = "com.afw.app";
    private File mDataDir = new File(".");
    private Resources mResources;
    private AssetManager mAssets;
    private final PackageManager mPm = new PackageManager();
    private final android.content.ContentResolver mContentResolver = new android.content.ContentResolver();
    private final AudioManager mAudioManager = new AudioManager();
    private final android.content.ClipboardManager mClipboardManager = new android.content.ClipboardManager();
    private final NotificationManager mNotificationManager = new NotificationManager();
    private final android.net.ConnectivityManager mConnectivityManager = new android.net.ConnectivityManager();
    private final ActivityManager mActivityManager = new ActivityManager();
    private final android.view.accessibility.AccessibilityManager mAccessibilityManager =
        new android.view.accessibility.AccessibilityManager();
    private final android.hardware.display.DisplayManager mDisplayManager =
        new android.hardware.display.DisplayManager();
    private final android.content.pm.ShortcutManager mShortcutManager =
        new android.content.pm.ShortcutManager();
    private final android.location.LocationManager mLocationManager =
        new android.location.LocationManager();
    private final android.hardware.SensorManager mSensorManager =
        new android.hardware.SensorManager();
    private final android.os.PowerManager mPowerManager =
        new android.os.PowerManager();
    private final android.os.Vibrator mVibrator =
        new android.os.Vibrator();
    private final android.net.wifi.WifiManager mWifiManager =
        new android.net.wifi.WifiManager();
    private final android.telephony.TelephonyManager mTelephonyManager =
        new android.telephony.TelephonyManager();
    private final android.view.inputmethod.InputMethodManager mImm =
        new android.view.inputmethod.InputMethodManager();
    private final AlarmManager mAlarmManager = new AlarmManager();
    private final WindowManager mWindowManager = new WindowManager() {
        private final Display mDisplay = new Display();
        @Override public Display getDefaultDisplay() { return mDisplay; }
    };
    private final Map<String, SharedPreferences> mPrefs = new HashMap<>();

    public Application() { super(null); }

    public void initAfw(String pkg, File dataDir, Resources res, AssetManager am) {
        mPackageName = pkg;
        mDataDir = dataDir;
        mResources = res;
        mAssets = am;
    }

    public interface ActivityLifecycleCallbacks {
        void onActivityCreated(Activity activity, android.os.Bundle savedInstanceState);
        void onActivityStarted(Activity activity);
        void onActivityResumed(Activity activity);
        void onActivityPaused(Activity activity);
        void onActivityStopped(Activity activity);
        void onActivitySaveInstanceState(Activity activity, android.os.Bundle outState);
        void onActivityDestroyed(Activity activity);
    }

    private final java.util.List<ActivityLifecycleCallbacks> mActivityLifecycleCallbacks = new java.util.ArrayList<>();

    public void registerActivityLifecycleCallbacks(ActivityLifecycleCallbacks callback) {
        if (callback != null && !mActivityLifecycleCallbacks.contains(callback)) {
            mActivityLifecycleCallbacks.add(callback);
        }
    }

    public void unregisterActivityLifecycleCallbacks(ActivityLifecycleCallbacks callback) {
        mActivityLifecycleCallbacks.remove(callback);
    }

    public void onCreate() {}
    public void onTerminate() {}
    public void onLowMemory() {}
    public void onTrimMemory(int level) {}
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {}

    @Override public Context getApplicationContext() { return this; }
    @Override public String getPackageName() { return mPackageName; }
    @Override public Resources getResources() { return mResources; }
    @Override public AssetManager getAssets() { return mAssets; }
    @Override public PackageManager getPackageManager() { return mPm; }
    @Override public ApplicationInfo getApplicationInfo() { return mPm.getApplicationInfo(mPackageName, 0); }
    @Override public android.content.ContentResolver getContentResolver() { return mContentResolver; }

    @Override public File getFilesDir() {
        File f = new File(mDataDir, "files");
        f.mkdirs();
        return f;
    }

    @Override public File getCacheDir() {
        File f = new File(mDataDir, "cache");
        f.mkdirs();
        return f;
    }

    @Override public File getExternalFilesDir(String type) {
        File f = new File(getFilesDir(), type != null ? type : "external");
        f.mkdirs();
        return f;
    }

    @Override
    public synchronized SharedPreferences getSharedPreferences(String name, int mode) {
        String key = (name != null && !name.isEmpty()) ? name : "default";
        SharedPreferences sp = mPrefs.get(key);
        if (sp == null) {
            File dir = new File(mDataDir, "shared_prefs");
            dir.mkdirs();
            sp = new AfwSharedPreferences(new File(dir, key + ".properties"));
            mPrefs.put(key, sp);
        }
        return sp;
    }

    @Override
    public Object getSystemService(String name) {
        if (AUDIO_SERVICE.equals(name)) return mAudioManager;
        if (WINDOW_SERVICE.equals(name)) return mWindowManager;
        if (LAYOUT_INFLATER_SERVICE.equals(name)) return new LayoutInflater(this);
        if (CLIPBOARD_SERVICE.equals(name)) return mClipboardManager;
        if (NOTIFICATION_SERVICE.equals(name)) return mNotificationManager;
        if (CONNECTIVITY_SERVICE.equals(name)) return mConnectivityManager;
        if (ACTIVITY_SERVICE.equals(name)) return mActivityManager;
        if (ACCESSIBILITY_SERVICE.equals(name)) return mAccessibilityManager;
        if (DISPLAY_SERVICE.equals(name)) return mDisplayManager;
        if (SHORTCUT_SERVICE.equals(name)) return mShortcutManager;
        if (LOCATION_SERVICE.equals(name)) return mLocationManager;
        if (SENSOR_SERVICE.equals(name)) return mSensorManager;
        if (POWER_SERVICE.equals(name)) return mPowerManager;
        if (VIBRATOR_SERVICE.equals(name)) return mVibrator;
        if (WIFI_SERVICE.equals(name)) return mWifiManager;
        if (TELEPHONY_SERVICE.equals(name)) return mTelephonyManager;
        if (INPUT_METHOD_SERVICE.equals(name)) return mImm;
        if (ALARM_SERVICE.equals(name)) return mAlarmManager;
        return null;
    }
}
