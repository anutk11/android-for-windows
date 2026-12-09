package android.os;

import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java SystemProperties override placed ahead of Android 14 framework.jar
 * on bootclasspath so framework classes calling SystemProperties.get* never
 * invoke missing libandroid_runtime JNI natives.
 */
public final class SystemProperties {
    private static final Map<String, String> sProps = new HashMap<>();

    static {
        sProps.put("ro.build.version.release", Build.VERSION.RELEASE);
        sProps.put("ro.build.version.sdk", Integer.toString(Build.VERSION.SDK_INT));
        sProps.put("ro.build.version.codename", Build.VERSION.CODENAME);
        sProps.put("ro.build.type", Build.TYPE);
        sProps.put("ro.build.tags", Build.TAGS);
        sProps.put("ro.product.model", Build.MODEL);
        sProps.put("ro.product.manufacturer", Build.MANUFACTURER);
        sProps.put("ro.product.brand", Build.BRAND);
        sProps.put("ro.product.device", Build.DEVICE);
        sProps.put("ro.product.cpu.abi", Build.CPU_ABI);
        sProps.put("ro.product.cpu.abilist", "x86_64");
        sProps.put("ro.debuggable", "1");
        sProps.put("ro.sf.lcd_density", "160");
    }

    private SystemProperties() {}

    public static String get(String key) {
        return get(key, "");
    }

    public static String get(String key, String def) {
        if (key == null) return def != null ? def : "";
        String v = sProps.get(key);
        return v != null ? v : (def != null ? def : "");
    }

    public static int getInt(String key, int def) {
        String v = sProps.get(key);
        if (v == null || v.isEmpty()) return def;
        try { return Integer.parseInt(v.trim()); } catch (Throwable t) { return def; }
    }

    public static long getLong(String key, long def) {
        String v = sProps.get(key);
        if (v == null || v.isEmpty()) return def;
        try { return Long.parseLong(v.trim()); } catch (Throwable t) { return def; }
    }

    public static boolean getBoolean(String key, boolean def) {
        String v = sProps.get(key);
        if (v == null || v.isEmpty()) return def;
        if ("1".equals(v) || "y".equalsIgnoreCase(v) || "yes".equalsIgnoreCase(v) ||
            "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v)) return true;
        if ("0".equals(v) || "n".equalsIgnoreCase(v) || "no".equalsIgnoreCase(v) ||
            "false".equalsIgnoreCase(v) || "off".equalsIgnoreCase(v)) return false;
        return def;
    }

    public static void set(String key, String val) {
        if (key != null) sProps.put(key, val != null ? val : "");
    }

    public static void addChangeCallback(Runnable callback) {}
    public static void reportSyspropChanged() {}
}
