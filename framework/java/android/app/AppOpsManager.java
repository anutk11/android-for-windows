package android.app;

public class AppOpsManager {
    public static final int MODE_ALLOWED = 0;
    public static final int MODE_IGNORED = 1;
    public static final int MODE_ERRORED = 2;
    public static final int MODE_DEFAULT = 3;
    public static final int MODE_FOREGROUND = 4;

    public static final String OPSTR_FINE_LOCATION = "android:fine_location";
    public static final String OPSTR_COARSE_LOCATION = "android:coarse_location";
    public static final String OPSTR_READ_EXTERNAL_STORAGE = "android:read_external_storage";
    public static final String OPSTR_WRITE_EXTERNAL_STORAGE = "android:write_external_storage";
    public static final String OPSTR_GET_USAGE_STATS = "android:get_usage_stats";
    public static final String OPSTR_SYSTEM_ALERT_WINDOW = "android:system_alert_window";
    public static final String OPSTR_PICTURE_IN_PICTURE = "android:picture_in_picture";

    public interface OnOpChangedListener {
        void onOpChanged(String op, String packageName);
    }

    public static String permissionToOp(String permission) { return null; }
    public int checkOp(String op, int uid, String packageName) { return MODE_ALLOWED; }
    public int checkOpNoThrow(String op, int uid, String packageName) { return MODE_ALLOWED; }
    public int unsafeCheckOp(String op, int uid, String packageName) { return MODE_ALLOWED; }
    public int unsafeCheckOpNoThrow(String op, int uid, String packageName) { return MODE_ALLOWED; }
    public int noteOp(String op, int uid, String packageName) { return MODE_ALLOWED; }
    public int noteOp(String op, int uid, String packageName, String attributionTag, String message) { return MODE_ALLOWED; }
    public int noteOpNoThrow(String op, int uid, String packageName) { return MODE_ALLOWED; }
    public int noteOpNoThrow(String op, int uid, String packageName, String attributionTag, String message) { return MODE_ALLOWED; }
    public int noteProxyOp(String op, String proxiedPackageName) { return MODE_ALLOWED; }
    public int noteProxyOpNoThrow(String op, String proxiedPackageName) { return MODE_ALLOWED; }
    public int startOp(String op, int uid, String packageName) { return MODE_ALLOWED; }
    public int startOpNoThrow(String op, int uid, String packageName) { return MODE_ALLOWED; }
    public void finishOp(String op, int uid, String packageName) {}
    public void checkPackage(int uid, String packageName) {}
    public void startWatchingMode(String op, String packageName, OnOpChangedListener callback) {}
    public void stopWatchingMode(OnOpChangedListener callback) {}
}
