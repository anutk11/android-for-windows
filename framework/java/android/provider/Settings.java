package android.provider;

import android.content.ContentResolver;
import android.net.Uri;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java android.provider.Settings override avoiding SettingsProvider Binder IPC
 * when Material 3 widgets query ANIMATOR_DURATION_SCALE, ANDROID_ID, or system settings.
 */
public final class Settings {
    public static final String ACTION_SETTINGS = "android.settings.SETTINGS";
    public static final String ACTION_APPLICATION_DETAILS_SETTINGS = "android.settings.APPLICATION_DETAILS_SETTINGS";
    public static final String ACTION_MANAGE_OVERLAY_PERMISSION = "android.settings.action.MANAGE_OVERLAY_PERMISSION";
    public static final String ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION = "android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION";

    public static class SettingNotFoundException extends android.util.AndroidException {
        public SettingNotFoundException(String msg) { super(msg); }
    }

    public static class NameValueTable implements BaseColumns {
        public static final String NAME = "name";
        public static final String VALUE = "value";
    }

    public static final class Global extends NameValueTable {
        public static final Uri CONTENT_URI = Uri.parse("content://settings/global");
        public static final String ANIMATOR_DURATION_SCALE = "animator_duration_scale";
        public static final String TRANSITION_ANIMATION_SCALE = "transition_animation_scale";
        public static final String WINDOW_ANIMATION_SCALE = "window_animation_scale";
        public static final String AIRPLANE_MODE_ON = "airplane_mode_on";
        public static final String AUTO_TIME = "auto_time";
        public static final String DEVICE_NAME = "device_name";

        private static final Map<String, String> sValues = new HashMap<>();
        static {
            sValues.put(ANIMATOR_DURATION_SCALE, "1.0");
            sValues.put(TRANSITION_ANIMATION_SCALE, "1.0");
            sValues.put(WINDOW_ANIMATION_SCALE, "1.0");
            sValues.put(AIRPLANE_MODE_ON, "0");
            sValues.put(AUTO_TIME, "1");
            sValues.put(DEVICE_NAME, "AndroidForWindows");
        }

        public static String getString(ContentResolver cr, String name) { return sValues.get(name); }
        public static String getStringForUser(ContentResolver cr, String name, int userHandle) { return getString(cr, name); }
        public static boolean putString(ContentResolver cr, String name, String value) { sValues.put(name, value); return true; }
        public static int getInt(ContentResolver cr, String name, int def) {
            String v = sValues.get(name);
            if (v == null) return def;
            try { return Integer.parseInt(v); } catch (Throwable t) { return def; }
        }
        public static int getIntForUser(ContentResolver cr, String name, int def, int userHandle) { return getInt(cr, name, def); }
        public static int getInt(ContentResolver cr, String name) throws SettingNotFoundException {
            String v = sValues.get(name);
            if (v == null) throw new SettingNotFoundException(name);
            try { return Integer.parseInt(v); } catch (Throwable t) { throw new SettingNotFoundException(name); }
        }
        public static float getFloat(ContentResolver cr, String name, float def) {
            String v = sValues.get(name);
            if (v == null) return def;
            try { return Float.parseFloat(v); } catch (Throwable t) { return def; }
        }
        public static float getFloatForUser(ContentResolver cr, String name, float def, int userHandle) { return getFloat(cr, name, def); }
        public static float getFloat(ContentResolver cr, String name) throws SettingNotFoundException {
            String v = sValues.get(name);
            if (v == null) throw new SettingNotFoundException(name);
            try { return Float.parseFloat(v); } catch (Throwable t) { throw new SettingNotFoundException(name); }
        }
        public static long getLong(ContentResolver cr, String name, long def) {
            String v = sValues.get(name);
            if (v == null) return def;
            try { return Long.parseLong(v); } catch (Throwable t) { return def; }
        }
        public static long getLongForUser(ContentResolver cr, String name, long def, int userHandle) { return getLong(cr, name, def); }
        public static Uri getUriFor(String name) { return Uri.parse("content://settings/global/" + name); }
    }

    public static final class System extends NameValueTable {
        public static final Uri CONTENT_URI = Uri.parse("content://settings/system");
        public static final Uri DEFAULT_RINGTONE_URI = Uri.parse("content://settings/system/ringtone");
        public static final Uri DEFAULT_NOTIFICATION_URI = Uri.parse("content://settings/system/notification_sound");
        public static final Uri DEFAULT_ALARM_ALERT_URI = Uri.parse("content://settings/system/alarm_alert");
        public static final String FONT_SCALE = "font_scale";
        public static final String SCREEN_BRIGHTNESS = "screen_brightness";
        public static final String TIME_12_24 = "time_12_24";
        public static final String HAPTIC_FEEDBACK_ENABLED = "haptic_feedback_enabled";
        public static final String SOUND_EFFECTS_ENABLED = "sound_effects_enabled";
        public static final String ACCELEROMETER_ROTATION = "accelerometer_rotation";

        private static final Map<String, String> sValues = new HashMap<>();
        static {
            sValues.put(FONT_SCALE, "1.0");
            sValues.put(SCREEN_BRIGHTNESS, "200");
            sValues.put(TIME_12_24, "24");
            sValues.put(HAPTIC_FEEDBACK_ENABLED, "0");
            sValues.put(SOUND_EFFECTS_ENABLED, "0");
            sValues.put(ACCELEROMETER_ROTATION, "0");
        }

        public static String getString(ContentResolver cr, String name) { return sValues.get(name); }
        public static String getStringForUser(ContentResolver cr, String name, int userHandle) { return getString(cr, name); }
        public static boolean putString(ContentResolver cr, String name, String value) { sValues.put(name, value); return true; }
        public static int getInt(ContentResolver cr, String name, int def) {
            String v = sValues.get(name);
            if (v == null) return def;
            try { return Integer.parseInt(v); } catch (Throwable t) { return def; }
        }
        public static int getIntForUser(ContentResolver cr, String name, int def, int userHandle) { return getInt(cr, name, def); }
        public static int getInt(ContentResolver cr, String name) throws SettingNotFoundException {
            String v = sValues.get(name);
            if (v == null) throw new SettingNotFoundException(name);
            try { return Integer.parseInt(v); } catch (Throwable t) { throw new SettingNotFoundException(name); }
        }
        public static float getFloat(ContentResolver cr, String name, float def) {
            String v = sValues.get(name);
            if (v == null) return def;
            try { return Float.parseFloat(v); } catch (Throwable t) { return def; }
        }
        public static float getFloatForUser(ContentResolver cr, String name, float def, int userHandle) { return getFloat(cr, name, def); }
        public static float getFloat(ContentResolver cr, String name) throws SettingNotFoundException {
            String v = sValues.get(name);
            if (v == null) throw new SettingNotFoundException(name);
            try { return Float.parseFloat(v); } catch (Throwable t) { throw new SettingNotFoundException(name); }
        }
        public static long getLong(ContentResolver cr, String name, long def) {
            String v = sValues.get(name);
            if (v == null) return def;
            try { return Long.parseLong(v); } catch (Throwable t) { return def; }
        }
        public static long getLongForUser(ContentResolver cr, String name, long def, int userHandle) { return getLong(cr, name, def); }
        public static boolean canWrite(android.content.Context context) { return true; }
        public static Uri getUriFor(String name) { return Uri.parse("content://settings/system/" + name); }
    }

    public static final class Secure extends NameValueTable {
        public static final Uri CONTENT_URI = Uri.parse("content://settings/secure");
        public static final String ANDROID_ID = "android_id";
        public static final String DEFAULT_INPUT_METHOD = "default_input_method";

        private static final Map<String, String> sValues = new HashMap<>();
        static {
            sValues.put(ANDROID_ID, "afw0123456789abcdef");
        }

        public static String getString(ContentResolver cr, String name) { return sValues.get(name); }
        public static String getStringForUser(ContentResolver cr, String name, int userHandle) { return getString(cr, name); }
        public static boolean putString(ContentResolver cr, String name, String value) { sValues.put(name, value); return true; }
        public static int getInt(ContentResolver cr, String name, int def) {
            String v = sValues.get(name);
            if (v == null) return def;
            try { return Integer.parseInt(v); } catch (Throwable t) { return def; }
        }
        public static int getIntForUser(ContentResolver cr, String name, int def, int userHandle) { return getInt(cr, name, def); }
        public static float getFloat(ContentResolver cr, String name, float def) {
            String v = sValues.get(name);
            if (v == null) return def;
            try { return Float.parseFloat(v); } catch (Throwable t) { return def; }
        }
        public static float getFloatForUser(ContentResolver cr, String name, float def, int userHandle) { return getFloat(cr, name, def); }
        public static long getLong(ContentResolver cr, String name, long def) {
            String v = sValues.get(name);
            if (v == null) return def;
            try { return Long.parseLong(v); } catch (Throwable t) { return def; }
        }
        public static long getLongForUser(ContentResolver cr, String name, long def, int userHandle) { return getLong(cr, name, def); }
        public static Uri getUriFor(String name) { return Uri.parse("content://settings/secure/" + name); }
    }

    public static boolean canDrawOverlays(android.content.Context context) { return true; }
}
