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

public class Application extends ContextWrapper implements android.content.ComponentCallbacks2 {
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
    private final android.app.job.JobScheduler mJobScheduler = new com.afw.AfwJobScheduler();
    private final UiModeManager mUiModeManager = new UiModeManager();
    private final android.os.UserManager mUserManager = new android.os.UserManager();
    private final android.os.storage.StorageManager mStorageManager = new android.os.storage.StorageManager();
    private final DownloadManager mDownloadManager = new DownloadManager();
    private final KeyguardManager mKeyguardManager = new KeyguardManager();
    private final AppOpsManager mAppOpsManager = new AppOpsManager();
    private final android.accounts.AccountManager mAccountManager = android.accounts.AccountManager.get(null);
    private final android.view.autofill.AutofillManager mAutofillManager = new android.view.autofill.AutofillManager();
    private final LocaleManager mLocaleManager = new LocaleManager();
    private final SearchManager mSearchManager = new SearchManager();
    private final android.media.session.MediaSessionManager mMediaSessionManager =
        new android.media.session.MediaSessionManager();
    private final android.os.BatteryManager mBatteryManager = new android.os.BatteryManager();
    private final android.hardware.input.InputManager mInputManager = new android.hardware.input.InputManager();
    private final android.hardware.camera2.CameraManager mCameraManager = new android.hardware.camera2.CameraManager();
    private final android.hardware.biometrics.BiometricManager mBiometricManager = new android.hardware.biometrics.BiometricManager();
    private final android.content.pm.verify.domain.DomainVerificationManager mDomainVerificationManager =
        new android.content.pm.verify.domain.DomainVerificationManager();
    private final android.appwidget.AppWidgetManager mAppWidgetManager = android.appwidget.AppWidgetManager.getInstance(null);
    private final WindowManager mWindowManager = new WindowManager() {
        private final Display mDisplay = new Display();
        @Override public Display getDefaultDisplay() { return mDisplay; }
    };
    private final Map<String, SharedPreferences> mPrefs = new HashMap<>();
    private Resources.Theme mTheme;
    private int mThemeResource = 0;
    private boolean mBaseAttached = false;

    public Application() { super(null); }

    public static String getProcessName() {
        com.afw.AfwAxml.ManifestInfo mi = com.afw.AfwLauncher.getManifest();
        if (mi != null && mi.packageName != null && !mi.packageName.isEmpty()) {
            return mi.packageName;
        }
        Application app = com.afw.AfwLauncher.getApplication();
        if (app != null && app.mPackageName != null && !app.mPackageName.isEmpty()) {
            return app.mPackageName;
        }
        return "com.afw.app";
    }

    public void initAfw(String pkg, File dataDir, Resources res, AssetManager am) {
        mPackageName = pkg;
        mDataDir = dataDir;
        mResources = res;
        mAssets = am;
        mTheme = null;
    }

    private Resources.Theme getThemeInternal() {
        if (mTheme == null) {
            Resources r = mResources != null ? mResources : Resources.getSystem();
            mTheme = r.newTheme();
            if (mThemeResource != 0) mTheme.applyStyle(mThemeResource, true);
        }
        return mTheme;
    }

    private void setThemeInternal(int resid) {
        mThemeResource = resid;
        if (resid != 0 && mTheme != null) {
            mTheme.applyStyle(resid, true);
        }
    }

    @Override public Resources.Theme getTheme() { return getThemeInternal(); }
    @Override public void setTheme(int resid) { setThemeInternal(resid); }

    /**
     * Attaches a recursion-safe base Context so Application subclasses that
     * override attachBaseContext(Context) (e.g. locale managers, MultiDex)
     * initialize cleanly before ContentProviders and Application.onCreate().
     */
    public void attachBaseAfw() {
        if (mBaseAttached) return;
        mBaseAttached = true;
        attachBaseContext(new BaseAppContext());
    }

    private final class BaseAppContext extends Context {
        @Override public Context getApplicationContext() { return Application.this; }
        @Override public String getPackageName() { return Application.this.mPackageName; }
        @Override public Resources getResources() { return Application.this.mResources; }
        @Override public AssetManager getAssets() { return Application.this.mAssets; }
        @Override public Resources.Theme getTheme() { return Application.this.getThemeInternal(); }
        @Override public void setTheme(int resid) { Application.this.setThemeInternal(resid); }
        @Override public PackageManager getPackageManager() { return Application.this.mPm; }
        @Override public ApplicationInfo getApplicationInfo() {
            return Application.this.mPm.getApplicationInfo(Application.this.mPackageName, 0);
        }
        @Override public android.content.ContentResolver getContentResolver() {
            return Application.this.mContentResolver;
        }
        @Override public File getFilesDir() { return Application.this.getFilesDirInternal(); }
        @Override public File getCacheDir() { return Application.this.getCacheDirInternal(); }
        @Override public File getExternalFilesDir(String type) {
            return Application.this.getExternalFilesDirInternal(type);
        }
        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            return Application.this.getSharedPreferencesInternal(name, mode);
        }
        @Override public Object getSystemService(String name) {
            return Application.this.getSystemServiceInternal(name);
        }
        @Override public android.os.Looper getMainLooper() {
            return android.os.Looper.getMainLooper();
        }
        @Override public ClassLoader getClassLoader() {
            return com.afw.AfwLauncher.getAppClassLoader();
        }
        @Override public void startActivity(android.content.Intent intent) {
            com.afw.AfwLauncher.startActivity(null, intent);
        }
    }

    public interface ActivityLifecycleCallbacks {
        default void onActivityPreCreated(Activity activity, android.os.Bundle savedInstanceState) {}
        void onActivityCreated(Activity activity, android.os.Bundle savedInstanceState);
        default void onActivityPostCreated(Activity activity, android.os.Bundle savedInstanceState) {}
        default void onActivityPreStarted(Activity activity) {}
        void onActivityStarted(Activity activity);
        default void onActivityPostStarted(Activity activity) {}
        default void onActivityPreResumed(Activity activity) {}
        void onActivityResumed(Activity activity);
        default void onActivityPostResumed(Activity activity) {}
        default void onActivityPrePaused(Activity activity) {}
        void onActivityPaused(Activity activity);
        default void onActivityPostPaused(Activity activity) {}
        default void onActivityPreStopped(Activity activity) {}
        void onActivityStopped(Activity activity);
        default void onActivityPostStopped(Activity activity) {}
        default void onActivityPreSaveInstanceState(Activity activity, android.os.Bundle outState) {}
        void onActivitySaveInstanceState(Activity activity, android.os.Bundle outState);
        default void onActivityPostSaveInstanceState(Activity activity, android.os.Bundle outState) {}
        default void onActivityPreDestroyed(Activity activity) {}
        void onActivityDestroyed(Activity activity);
        default void onActivityPostDestroyed(Activity activity) {}
    }

    private final java.util.List<ActivityLifecycleCallbacks> mActivityLifecycleCallbacks = new java.util.ArrayList<>();

    public void registerActivityLifecycleCallbacks(ActivityLifecycleCallbacks callback) {
        synchronized (mActivityLifecycleCallbacks) {
            if (callback != null && !mActivityLifecycleCallbacks.contains(callback)) {
                mActivityLifecycleCallbacks.add(callback);
            }
        }
    }

    public void unregisterActivityLifecycleCallbacks(ActivityLifecycleCallbacks callback) {
        synchronized (mActivityLifecycleCallbacks) {
            mActivityLifecycleCallbacks.remove(callback);
        }
    }

    ActivityLifecycleCallbacks[] snapshotLifecycleCallbacks() {
        synchronized (mActivityLifecycleCallbacks) {
            if (mActivityLifecycleCallbacks.isEmpty()) return null;
            return mActivityLifecycleCallbacks.toArray(new ActivityLifecycleCallbacks[0]);
        }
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

    @Override public File getFilesDir() { return getFilesDirInternal(); }

    private File getFilesDirInternal() {
        File f = new File(mDataDir, "files");
        f.mkdirs();
        return f;
    }

    @Override public File getCacheDir() { return getCacheDirInternal(); }

    private File getCacheDirInternal() {
        File f = new File(mDataDir, "cache");
        f.mkdirs();
        return f;
    }

    @Override public File getExternalFilesDir(String type) { return getExternalFilesDirInternal(type); }

    private File getExternalFilesDirInternal(String type) {
        File f = new File(getFilesDirInternal(), type != null ? type : "external");
        f.mkdirs();
        return f;
    }

    @Override
    public SharedPreferences getSharedPreferences(String name, int mode) {
        return getSharedPreferencesInternal(name, mode);
    }

    private synchronized SharedPreferences getSharedPreferencesInternal(String name, int mode) {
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
        return getSystemServiceInternal(name);
    }

    private Object getSystemServiceInternal(String name) {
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
        if (JOB_SCHEDULER_SERVICE.equals(name)) return mJobScheduler;
        if (UI_MODE_SERVICE.equals(name)) return mUiModeManager;
        if (USER_SERVICE.equals(name)) return mUserManager;
        if (STORAGE_SERVICE.equals(name)) return mStorageManager;
        if (DOWNLOAD_SERVICE.equals(name)) return mDownloadManager;
        if (KEYGUARD_SERVICE.equals(name)) return mKeyguardManager;
        if (APP_OPS_SERVICE.equals(name)) return mAppOpsManager;
        if (ACCOUNT_SERVICE.equals(name)) return mAccountManager;
        if (AUTOFILL_SERVICE.equals(name)) return mAutofillManager;
        if (LOCALE_SERVICE.equals(name)) return mLocaleManager;
        if (SEARCH_SERVICE.equals(name)) return mSearchManager;
        if (MEDIA_SESSION_SERVICE.equals(name)) return mMediaSessionManager;
        if (BATTERY_SERVICE.equals(name)) return mBatteryManager;
        if (INPUT_SERVICE.equals(name)) return mInputManager;
        if (CAMERA_SERVICE.equals(name)) return mCameraManager;
        if (BIOMETRIC_SERVICE.equals(name)) return mBiometricManager;
        if (DOMAIN_VERIFICATION_SERVICE.equals(name)) return mDomainVerificationManager;
        if (APPWIDGET_SERVICE.equals(name)) return mAppWidgetManager;
        if (name != null) System.err.println("[afw] getSystemService(unimplemented): " + name);
        return null;
    }
}
