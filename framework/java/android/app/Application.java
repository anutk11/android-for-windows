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
    /* Stage 6/7: lazy on-demand system services — lightweight apps (e.g. calculator)
     * never pay class-load or heap cost for Camera, Location, Sensors, Audio, Media,
     * Telephony, Download, or Biometric managers unless explicitly requested. */
    private AudioManager mAudioManager;
    private android.content.ClipboardManager mClipboardManager;
    private NotificationManager mNotificationManager;
    private android.net.ConnectivityManager mConnectivityManager;
    private ActivityManager mActivityManager;
    private android.view.accessibility.AccessibilityManager mAccessibilityManager;
    private android.hardware.display.DisplayManager mDisplayManager;
    private android.content.pm.ShortcutManager mShortcutManager;
    private android.location.LocationManager mLocationManager;
    private android.hardware.SensorManager mSensorManager;
    private android.os.PowerManager mPowerManager;
    private android.os.Vibrator mVibrator;
    private android.net.wifi.WifiManager mWifiManager;
    private android.telephony.TelephonyManager mTelephonyManager;
    private android.view.inputmethod.InputMethodManager mImm;
    private AlarmManager mAlarmManager;
    private android.app.job.JobScheduler mJobScheduler;
    private UiModeManager mUiModeManager;
    private android.os.UserManager mUserManager;
    private android.os.storage.StorageManager mStorageManager;
    private DownloadManager mDownloadManager;
    private KeyguardManager mKeyguardManager;
    private AppOpsManager mAppOpsManager;
    private android.accounts.AccountManager mAccountManager;
    private android.view.autofill.AutofillManager mAutofillManager;
    private LocaleManager mLocaleManager;
    private SearchManager mSearchManager;
    private android.media.session.MediaSessionManager mMediaSessionManager;
    private android.os.BatteryManager mBatteryManager;
    private android.hardware.input.InputManager mInputManager;
    private android.hardware.camera2.CameraManager mCameraManager;
    private android.hardware.biometrics.BiometricManager mBiometricManager;
    private android.content.pm.verify.domain.DomainVerificationManager mDomainVerificationManager;
    private android.appwidget.AppWidgetManager mAppWidgetManager;
    private WindowManager mWindowManager;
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

    private synchronized Object getSystemServiceInternal(String name) {
        if (name == null) return null;
        if (LAYOUT_INFLATER_SERVICE.equals(name)) return new LayoutInflater(this);
        if (WINDOW_SERVICE.equals(name)) {
            if (mWindowManager == null) {
                mWindowManager = new WindowManager() {
                    private final Display mDisplay = new Display();
                    @Override public Display getDefaultDisplay() { return mDisplay; }
                };
            }
            return mWindowManager;
        }
        if (AUDIO_SERVICE.equals(name)) {
            if (mAudioManager == null) {
                mAudioManager = new AudioManager();
                com.afw.AfwModuleRegistry.markReady(com.afw.AfwModuleRegistry.Module.AUDIO);
            }
            return mAudioManager;
        }
        if (CLIPBOARD_SERVICE.equals(name)) {
            if (mClipboardManager == null) mClipboardManager = new android.content.ClipboardManager();
            return mClipboardManager;
        }
        if (NOTIFICATION_SERVICE.equals(name)) {
            if (mNotificationManager == null) mNotificationManager = new NotificationManager();
            return mNotificationManager;
        }
        if (CONNECTIVITY_SERVICE.equals(name)) {
            if (mConnectivityManager == null) {
                mConnectivityManager = new android.net.ConnectivityManager();
                com.afw.AfwModuleRegistry.markReady(com.afw.AfwModuleRegistry.Module.NETWORK);
            }
            return mConnectivityManager;
        }
        if (ACTIVITY_SERVICE.equals(name)) {
            if (mActivityManager == null) mActivityManager = new ActivityManager();
            return mActivityManager;
        }
        if (ACCESSIBILITY_SERVICE.equals(name)) {
            if (mAccessibilityManager == null) mAccessibilityManager = new android.view.accessibility.AccessibilityManager();
            return mAccessibilityManager;
        }
        if (DISPLAY_SERVICE.equals(name)) {
            if (mDisplayManager == null) mDisplayManager = new android.hardware.display.DisplayManager();
            return mDisplayManager;
        }
        if (SHORTCUT_SERVICE.equals(name)) {
            if (mShortcutManager == null) mShortcutManager = new android.content.pm.ShortcutManager();
            return mShortcutManager;
        }
        if (LOCATION_SERVICE.equals(name)) {
            if (mLocationManager == null) {
                mLocationManager = new android.location.LocationManager();
                com.afw.AfwModuleRegistry.markReady(com.afw.AfwModuleRegistry.Module.LOCATION);
            }
            return mLocationManager;
        }
        if (SENSOR_SERVICE.equals(name)) {
            if (mSensorManager == null) {
                mSensorManager = new android.hardware.SensorManager();
                com.afw.AfwModuleRegistry.markReady(com.afw.AfwModuleRegistry.Module.SENSORS);
            }
            return mSensorManager;
        }
        if (POWER_SERVICE.equals(name)) {
            if (mPowerManager == null) mPowerManager = new android.os.PowerManager();
            return mPowerManager;
        }
        if (VIBRATOR_SERVICE.equals(name)) {
            if (mVibrator == null) mVibrator = new android.os.Vibrator();
            return mVibrator;
        }
        if (WIFI_SERVICE.equals(name)) {
            if (mWifiManager == null) {
                mWifiManager = new android.net.wifi.WifiManager();
                com.afw.AfwModuleRegistry.markReady(com.afw.AfwModuleRegistry.Module.NETWORK);
            }
            return mWifiManager;
        }
        if (TELEPHONY_SERVICE.equals(name)) {
            if (mTelephonyManager == null) mTelephonyManager = new android.telephony.TelephonyManager();
            return mTelephonyManager;
        }
        if (INPUT_METHOD_SERVICE.equals(name)) {
            if (mImm == null) mImm = new android.view.inputmethod.InputMethodManager();
            return mImm;
        }
        if (ALARM_SERVICE.equals(name)) {
            if (mAlarmManager == null) mAlarmManager = new AlarmManager();
            return mAlarmManager;
        }
        if (JOB_SCHEDULER_SERVICE.equals(name)) {
            if (mJobScheduler == null) mJobScheduler = new com.afw.AfwJobScheduler();
            return mJobScheduler;
        }
        if (UI_MODE_SERVICE.equals(name)) {
            if (mUiModeManager == null) mUiModeManager = new UiModeManager();
            return mUiModeManager;
        }
        if (USER_SERVICE.equals(name)) {
            if (mUserManager == null) mUserManager = new android.os.UserManager();
            return mUserManager;
        }
        if (STORAGE_SERVICE.equals(name)) {
            if (mStorageManager == null) mStorageManager = new android.os.storage.StorageManager();
            return mStorageManager;
        }
        if (DOWNLOAD_SERVICE.equals(name)) {
            if (mDownloadManager == null) mDownloadManager = new DownloadManager();
            return mDownloadManager;
        }
        if (KEYGUARD_SERVICE.equals(name)) {
            if (mKeyguardManager == null) mKeyguardManager = new KeyguardManager();
            return mKeyguardManager;
        }
        if (APP_OPS_SERVICE.equals(name)) {
            if (mAppOpsManager == null) mAppOpsManager = new AppOpsManager();
            return mAppOpsManager;
        }
        if (ACCOUNT_SERVICE.equals(name)) {
            if (mAccountManager == null) mAccountManager = android.accounts.AccountManager.get(null);
            return mAccountManager;
        }
        if (AUTOFILL_SERVICE.equals(name)) {
            if (mAutofillManager == null) mAutofillManager = new android.view.autofill.AutofillManager();
            return mAutofillManager;
        }
        if (LOCALE_SERVICE.equals(name)) {
            if (mLocaleManager == null) mLocaleManager = new LocaleManager();
            return mLocaleManager;
        }
        if (SEARCH_SERVICE.equals(name)) {
            if (mSearchManager == null) mSearchManager = new SearchManager();
            return mSearchManager;
        }
        if (MEDIA_SESSION_SERVICE.equals(name)) {
            if (mMediaSessionManager == null) {
                mMediaSessionManager = new android.media.session.MediaSessionManager();
                com.afw.AfwModuleRegistry.markReady(com.afw.AfwModuleRegistry.Module.MEDIA_FOUNDATION);
            }
            return mMediaSessionManager;
        }
        if (BATTERY_SERVICE.equals(name)) {
            if (mBatteryManager == null) mBatteryManager = new android.os.BatteryManager();
            return mBatteryManager;
        }
        if (INPUT_SERVICE.equals(name)) {
            if (mInputManager == null) mInputManager = new android.hardware.input.InputManager();
            return mInputManager;
        }
        if (CAMERA_SERVICE.equals(name)) {
            if (mCameraManager == null) {
                mCameraManager = new android.hardware.camera2.CameraManager();
                com.afw.AfwModuleRegistry.markReady(com.afw.AfwModuleRegistry.Module.CAMERA);
            }
            return mCameraManager;
        }
        if (BIOMETRIC_SERVICE.equals(name)) {
            if (mBiometricManager == null) mBiometricManager = new android.hardware.biometrics.BiometricManager();
            return mBiometricManager;
        }
        if (DOMAIN_VERIFICATION_SERVICE.equals(name)) {
            if (mDomainVerificationManager == null) {
                mDomainVerificationManager = new android.content.pm.verify.domain.DomainVerificationManager();
            }
            return mDomainVerificationManager;
        }
        if (APPWIDGET_SERVICE.equals(name)) {
            if (mAppWidgetManager == null) mAppWidgetManager = android.appwidget.AppWidgetManager.getInstance(null);
            return mAppWidgetManager;
        }
        System.err.println("[afw] getSystemService(unimplemented): " + name);
        return null;
    }
}
