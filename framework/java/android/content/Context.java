package android.content;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.util.concurrent.Executor;

public abstract class Context {
    public static final int MODE_PRIVATE = 0;
    public static final int MODE_MULTI_PROCESS = 0x0004;
    public static final int MODE_ENABLE_WRITE_AHEAD_LOGGING = 0x0008;
    public static final int MODE_NO_LOCALIZED_COLLATORS = 0x0010;
    public static final int MODE_APPEND = 32768;
    public static final int BIND_AUTO_CREATE = 1;
    public static final int RECEIVER_EXPORTED = 2;
    public static final int RECEIVER_NOT_EXPORTED = 4;

    public static final String AUDIO_SERVICE = "audio";
    public static final String WINDOW_SERVICE = "window";
    public static final String LAYOUT_INFLATER_SERVICE = "layout_inflater";
    public static final String CLIPBOARD_SERVICE = "clipboard";
    public static final String NOTIFICATION_SERVICE = "notification";
    public static final String CONNECTIVITY_SERVICE = "connectivity";
    public static final String ACTIVITY_SERVICE = "activity";
    public static final String POWER_SERVICE = "power";
    public static final String INPUT_METHOD_SERVICE = "input_method";
    public static final String ALARM_SERVICE = "alarm";
    public static final String DISPLAY_SERVICE = "display";
    public static final String STORAGE_SERVICE = "storage";
    public static final String TELEPHONY_SERVICE = "phone";
    public static final String WIFI_SERVICE = "wifi";
    public static final String UI_MODE_SERVICE = "uimode";
    public static final String JOB_SCHEDULER_SERVICE = "jobscheduler";
    public static final String KEYGUARD_SERVICE = "keyguard";
    public static final String SENSOR_SERVICE = "sensor";
    public static final String VIBRATOR_SERVICE = "vibrator";
    public static final String SEARCH_SERVICE = "search";
    public static final String DOWNLOAD_SERVICE = "download";
    public static final String ACCESSIBILITY_SERVICE = "accessibility";
    public static final String MEDIA_SESSION_SERVICE = "media_session";
    public static final String SHORTCUT_SERVICE = "shortcut";
    public static final String USER_SERVICE = "user";
    public static final String LOCALE_SERVICE = "locale";
    public static final String APP_OPS_SERVICE = "appops";
    public static final String LOCATION_SERVICE = "location";
    public static final String ACCOUNT_SERVICE = "account";
    public static final String AUTOFILL_SERVICE = "autofill";
    public static final String BATTERY_SERVICE = "batterymanager";
    public static final String INPUT_SERVICE = "input";
    public static final String CAMERA_SERVICE = "camera";
    public static final String BIOMETRIC_SERVICE = "biometric";
    public static final String DOMAIN_VERIFICATION_SERVICE = "domain_verification";
    public static final String APPWIDGET_SERVICE = "appwidget";

    public abstract Context getApplicationContext();
    public abstract String getPackageName();
    public abstract Resources getResources();
    public abstract AssetManager getAssets();
    public abstract PackageManager getPackageManager();
    public abstract ApplicationInfo getApplicationInfo();
    public abstract ContentResolver getContentResolver();
    public abstract File getFilesDir();
    public abstract File getCacheDir();
    public abstract File getExternalFilesDir(String type);
    public abstract SharedPreferences getSharedPreferences(String name, int mode);
    public abstract Object getSystemService(String name);
    public abstract Looper getMainLooper();
    public abstract ClassLoader getClassLoader();

    public static final int DEVICE_ID_DEFAULT = 0;
    public static final int DEVICE_ID_INVALID = -1;

    public String getOpPackageName() { return getPackageName(); }
    public String getAttributionTag() { return null; }
    public int getDeviceId() { return DEVICE_ID_DEFAULT; }
    public Context createDeviceContext(int deviceId) { return this; }
    public Context createAttributionContext(String attributionTag) { return this; }
    public void registerDeviceIdChangeListener(Executor executor, java.util.function.IntConsumer listener) {}
    public void unregisterDeviceIdChangeListener(java.util.function.IntConsumer listener) {}
    public int getDisplayId() { return 0; }
    public int getAssociatedDisplayId() { return 0; }
    public android.view.Display getDisplay() { return new android.view.Display(); }
    public android.view.Display getDisplayNoVerify() { return getDisplay(); }
    public boolean isUiContext() { return true; }
    public int getUserId() { return 0; }

    public Resources.Theme getTheme() {
        Resources r = getResources();
        return (r != null ? r : Resources.getSystem()).newTheme();
    }

    public void setTheme(int resid) {}

    public final TypedArray obtainStyledAttributes(int[] attrs) {
        return getTheme().obtainStyledAttributes(attrs);
    }

    public final TypedArray obtainStyledAttributes(int resid, int[] attrs) throws Resources.NotFoundException {
        return getTheme().obtainStyledAttributes(resid, attrs);
    }

    public final TypedArray obtainStyledAttributes(AttributeSet set, int[] attrs) {
        return getTheme().obtainStyledAttributes(set, attrs, 0, 0);
    }

    public final TypedArray obtainStyledAttributes(AttributeSet set, int[] attrs, int defStyleAttr, int defStyleRes) {
        return getTheme().obtainStyledAttributes(set, attrs, defStyleAttr, defStyleRes);
    }

    public final CharSequence getText(int resId) {
        return getResources().getText(resId);
    }

    public final String getString(int resId) {
        return getResources().getString(resId);
    }

    public final String getString(int resId, Object... formatArgs) {
        return getResources().getString(resId, formatArgs);
    }

    public final int getColor(int id) {
        return getResources().getColor(id, getTheme());
    }

    public final ColorStateList getColorStateList(int id) {
        return getResources().getColorStateList(id, getTheme());
    }

    public final Drawable getDrawable(int id) {
        return getResources().getDrawable(id, getTheme());
    }

    public String getSystemServiceName(Class<?> serviceClass) {
        if (serviceClass == null) return null;
        String n = serviceClass.getSimpleName();
        if ("AudioManager".equals(n)) return AUDIO_SERVICE;
        if ("WindowManager".equals(n)) return WINDOW_SERVICE;
        if ("LayoutInflater".equals(n)) return LAYOUT_INFLATER_SERVICE;
        if ("ClipboardManager".equals(n)) return CLIPBOARD_SERVICE;
        if ("NotificationManager".equals(n)) return NOTIFICATION_SERVICE;
        if ("ConnectivityManager".equals(n)) return CONNECTIVITY_SERVICE;
        if ("ActivityManager".equals(n)) return ACTIVITY_SERVICE;
        if ("AccessibilityManager".equals(n)) return ACCESSIBILITY_SERVICE;
        if ("DisplayManager".equals(n)) return DISPLAY_SERVICE;
        if ("ShortcutManager".equals(n)) return SHORTCUT_SERVICE;
        if ("LocationManager".equals(n)) return LOCATION_SERVICE;
        if ("SensorManager".equals(n)) return SENSOR_SERVICE;
        if ("PowerManager".equals(n)) return POWER_SERVICE;
        if ("Vibrator".equals(n)) return VIBRATOR_SERVICE;
        if ("WifiManager".equals(n)) return WIFI_SERVICE;
        if ("TelephonyManager".equals(n)) return TELEPHONY_SERVICE;
        if ("InputMethodManager".equals(n)) return INPUT_METHOD_SERVICE;
        if ("AlarmManager".equals(n)) return ALARM_SERVICE;
        if ("JobScheduler".equals(n)) return JOB_SCHEDULER_SERVICE;
        if ("UiModeManager".equals(n)) return UI_MODE_SERVICE;
        if ("UserManager".equals(n)) return USER_SERVICE;
        if ("StorageManager".equals(n)) return STORAGE_SERVICE;
        if ("DownloadManager".equals(n)) return DOWNLOAD_SERVICE;
        if ("KeyguardManager".equals(n)) return KEYGUARD_SERVICE;
        if ("AppOpsManager".equals(n)) return APP_OPS_SERVICE;
        if ("AccountManager".equals(n)) return ACCOUNT_SERVICE;
        if ("AutofillManager".equals(n)) return AUTOFILL_SERVICE;
        if ("LocaleManager".equals(n)) return LOCALE_SERVICE;
        if ("SearchManager".equals(n)) return SEARCH_SERVICE;
        if ("MediaSessionManager".equals(n)) return MEDIA_SESSION_SERVICE;
        if ("BatteryManager".equals(n)) return BATTERY_SERVICE;
        if ("InputManager".equals(n)) return INPUT_SERVICE;
        if ("CameraManager".equals(n)) return CAMERA_SERVICE;
        if ("BiometricManager".equals(n)) return BIOMETRIC_SERVICE;
        if ("DomainVerificationManager".equals(n)) return DOMAIN_VERIFICATION_SERVICE;
        if ("AppWidgetManager".equals(n)) return APPWIDGET_SERVICE;
        return null;
    }

    @SuppressWarnings("unchecked")
    public final <T> T getSystemService(Class<T> serviceClass) {
        String name = getSystemServiceName(serviceClass);
        if (name == null && serviceClass != null) {
            System.err.println("[afw] getSystemService(unimplemented class): " + serviceClass.getName());
            return null;
        }
        return name != null ? (T) getSystemService(name) : null;
    }

    public File getNoBackupFilesDir() { return getFilesDir(); }
    public File getCodeCacheDir() { return getCacheDir(); }
    public File getExternalCacheDir() { return getCacheDir(); }
    public File[] getExternalFilesDirs(String type) { return new File[] { getExternalFilesDir(type) }; }
    public File[] getExternalCacheDirs() { return new File[] { getExternalCacheDir() }; }
    public File[] getExternalMediaDirs() { return new File[] { getExternalFilesDir(null) }; }
    public File getDataDir() {
        File f = getFilesDir().getParentFile();
        return f != null ? f : getFilesDir();
    }
    public File getDir(String name, int mode) {
        File d = new File(getDataDir(), "app_" + name);
        d.mkdirs();
        return d;
    }
    private static boolean isAbsoluteDbPath(String name) {
        if (name == null || name.isEmpty()) return false;
        if (name.startsWith("/") || name.startsWith("\\")) return true;
        if (name.length() >= 2 && name.charAt(1) == ':') {
            char c = name.charAt(0);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) return true;
        }
        return new File(name).isAbsolute();
    }
    public File getDatabasePath(String name) {
        if (isAbsoluteDbPath(name)) {
            File f = new File(name);
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            return f;
        }
        File dir = new File(getDataDir(), "databases");
        dir.mkdirs();
        return new File(dir, name);
    }
    public android.database.sqlite.SQLiteDatabase openOrCreateDatabase(
            String name, int mode, android.database.sqlite.SQLiteDatabase.CursorFactory factory) {
        return openOrCreateDatabase(name, mode, factory, null);
    }
    public android.database.sqlite.SQLiteDatabase openOrCreateDatabase(
            String name, int mode, android.database.sqlite.SQLiteDatabase.CursorFactory factory,
            android.database.DatabaseErrorHandler errorHandler) {
        if (name == null || name.isEmpty() || ":memory:".equals(name)) {
            return android.database.sqlite.SQLiteDatabase.create(factory);
        }
        File f = getDatabasePath(name);
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        int flags = android.database.sqlite.SQLiteDatabase.OPEN_READWRITE
                  | android.database.sqlite.SQLiteDatabase.CREATE_IF_NECESSARY;
        if ((mode & MODE_ENABLE_WRITE_AHEAD_LOGGING) != 0) {
            flags |= android.database.sqlite.SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING;
        }
        if ((mode & MODE_NO_LOCALIZED_COLLATORS) != 0) {
            flags |= android.database.sqlite.SQLiteDatabase.NO_LOCALIZED_COLLATORS;
        }
        return android.database.sqlite.SQLiteDatabase.openDatabase(f.getPath(), factory, flags, errorHandler);
    }
    public boolean deleteDatabase(String name) {
        if (name == null || name.isEmpty() || ":memory:".equals(name)) return false;
        File f = getDatabasePath(name);
        return android.database.sqlite.SQLiteDatabase.deleteDatabase(f);
    }
    public String[] databaseList() {
        File dir = new File(getDataDir(), "databases");
        String[] list = dir.list();
        return list != null ? list : new String[0];
    }
    public File getFileStreamPath(String name) { return new File(getFilesDir(), name); }
    public FileInputStream openFileInput(String name) throws FileNotFoundException {
        return new FileInputStream(getFileStreamPath(name));
    }
    public FileOutputStream openFileOutput(String name, int mode) throws FileNotFoundException {
        return new FileOutputStream(getFileStreamPath(name), (mode & MODE_APPEND) != 0);
    }
    public boolean deleteFile(String name) { return getFileStreamPath(name).delete(); }
    public String[] fileList() {
        String[] list = getFilesDir().list();
        return list != null ? list : new String[0];
    }

    public String getPackageCodePath() { return com.afw.AfwLauncher.getApkPath(); }
    public String getPackageResourcePath() { return com.afw.AfwLauncher.getApkPath(); }

    public int checkSelfPermission(String permission) {
        return com.afw.AfwPermissionManager.checkPermission(this, permission);
    }
    public int checkPermission(String permission, int pid, int uid) {
        return com.afw.AfwPermissionManager.checkPermission(this, permission);
    }
    public int checkCallingOrSelfPermission(String permission) {
        return com.afw.AfwPermissionManager.checkPermission(this, permission);
    }

    public void startActivity(Intent intent) {
        com.afw.AfwLauncher.startActivity(null, intent);
    }
    public void startActivity(Intent intent, Bundle options) { startActivity(intent); }
    public void startActivities(Intent[] intents) { startActivities(intents, null); }
    public void startActivities(Intent[] intents, Bundle options) {
        if (intents == null) return;
        for (int i = 0; i < intents.length; i++) {
            if (intents[i] != null) startActivity(intents[i], options);
        }
    }
    public ComponentName startService(Intent service) {
        return com.afw.AfwLauncher.startService(this, service);
    }
    public ComponentName startForegroundService(Intent service) { return startService(service); }
    public boolean stopService(Intent service) {
        return com.afw.AfwLauncher.stopService(service);
    }
    public boolean bindService(Intent service, ServiceConnection conn, int flags) {
        return com.afw.AfwLauncher.bindService(this, service, conn, flags);
    }
    public boolean bindService(Intent service, int flags, Executor executor, ServiceConnection conn) {
        return bindService(service, conn, flags);
    }
    public void unbindService(ServiceConnection conn) {
        com.afw.AfwLauncher.unbindService(conn);
    }
    public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter) {
        return com.afw.AfwLauncher.registerReceiver(receiver, filter, null);
    }
    public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter, int flags) {
        return com.afw.AfwLauncher.registerReceiver(receiver, filter, null);
    }
    public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter, String broadcastPermission, Handler scheduler) {
        return com.afw.AfwLauncher.registerReceiver(receiver, filter, scheduler);
    }
    public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter, String broadcastPermission, Handler scheduler, int flags) {
        return com.afw.AfwLauncher.registerReceiver(receiver, filter, scheduler);
    }
    public Intent registerReceiverAsUser(BroadcastReceiver receiver, android.os.UserHandle user,
            IntentFilter filter, String broadcastPermission, Handler scheduler) {
        return registerReceiver(receiver, filter, broadcastPermission, scheduler);
    }
    public void unregisterReceiver(BroadcastReceiver receiver) {
        com.afw.AfwLauncher.unregisterReceiver(receiver);
    }
    public void sendBroadcast(Intent intent) {
        com.afw.AfwLauncher.sendBroadcast(this, intent);
    }
    public void sendBroadcast(Intent intent, String receiverPermission) {
        com.afw.AfwLauncher.sendBroadcast(this, intent);
    }

    public Context createConfigurationContext(Configuration overrideConfiguration) { return this; }
    public Context createDeviceProtectedStorageContext() { return this; }
    public boolean isDeviceProtectedStorage() { return false; }
    public boolean isRestricted() { return false; }

    public Executor getMainExecutor() {
        final Handler h = new Handler(getMainLooper());
        return new Executor() {
            @Override public void execute(Runnable command) { h.post(command); }
        };
    }

    public void registerComponentCallbacks(ComponentCallbacks callback) {}
    public void unregisterComponentCallbacks(ComponentCallbacks callback) {}
}
