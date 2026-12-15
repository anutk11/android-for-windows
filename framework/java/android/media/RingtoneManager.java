package android.media;

import android.app.Activity;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.Settings;

/** Pure-Java RingtoneManager avoiding system RingtonePlayer Binder IPC for Clock/Alarm apps. */
public class RingtoneManager {
    public static final int TYPE_RINGTONE = 1;
    public static final int TYPE_NOTIFICATION = 2;
    public static final int TYPE_ALARM = 4;
    public static final int TYPE_ALL = TYPE_RINGTONE | TYPE_NOTIFICATION | TYPE_ALARM;

    public static final int ID_COLUMN_INDEX = 0;
    public static final int TITLE_COLUMN_INDEX = 1;
    public static final int URI_COLUMN_INDEX = 2;

    public static final String ACTION_RINGTONE_PICKER = "android.intent.action.RINGTONE_PICKER";
    public static final String EXTRA_RINGTONE_SHOW_DEFAULT = "android.intent.extra.ringtone.SHOW_DEFAULT";
    public static final String EXTRA_RINGTONE_SHOW_SILENT = "android.intent.extra.ringtone.SHOW_SILENT";
    public static final String EXTRA_RINGTONE_INCLUDE_DRM = "android.intent.extra.ringtone.INCLUDE_DRM";
    public static final String EXTRA_RINGTONE_EXISTING_URI = "android.intent.extra.ringtone.EXISTING_URI";
    public static final String EXTRA_RINGTONE_DEFAULT_URI = "android.intent.extra.ringtone.DEFAULT_URI";
    public static final String EXTRA_RINGTONE_TYPE = "android.intent.extra.ringtone.TYPE";
    public static final String EXTRA_RINGTONE_TITLE = "android.intent.extra.ringtone.TITLE";
    public static final String EXTRA_RINGTONE_PICKED_URI = "android.intent.extra.ringtone.PICKED_URI";

    private int mType = TYPE_RINGTONE;
    private boolean mStopPrevious = true;

    public RingtoneManager(Activity activity) {}
    public RingtoneManager(Context context) {}

    public void setType(int type) { mType = type; }
    public int inferStreamType() {
        if ((mType & TYPE_ALARM) != 0) return AudioManager.STREAM_ALARM;
        if ((mType & TYPE_NOTIFICATION) != 0) return AudioManager.STREAM_NOTIFICATION;
        return AudioManager.STREAM_RING;
    }
    public void setStopPreviousRingtone(boolean stopPreviousRingtone) { mStopPrevious = stopPreviousRingtone; }
    public boolean getStopPreviousRingtone() { return mStopPrevious; }
    public void stopPreviousRingtone() {}
    public boolean getIncludeDrm() { return false; }
    public void setIncludeDrm(boolean includeDrm) {}

    public Cursor getCursor() {
        return new MatrixCursor(new String[] { "_id", "title", "uri", "signature" });
    }
    public Ringtone getRingtone(int position) { return new Ringtone(getDefaultUri(mType)); }
    public Uri getRingtoneUri(int position) { return getDefaultUri(mType); }
    public int getRingtonePosition(Uri ringtoneUri) { return -1; }

    public static Uri getValidRingtoneUri(Context context) { return Settings.System.DEFAULT_RINGTONE_URI; }
    public static Ringtone getRingtone(Context context, Uri ringtoneUri) { return new Ringtone(ringtoneUri); }
    public static Uri getActualDefaultRingtoneUri(Context context, int type) { return getDefaultUri(type); }
    public static void setActualDefaultRingtoneUri(Context context, int type, Uri ringtoneUri) {}
    public static boolean isDefault(Uri ringtoneUri) { return ringtoneUri != null; }
    public static int getDefaultType(Uri defaultRingtoneUri) {
        if (Settings.System.DEFAULT_ALARM_ALERT_URI.equals(defaultRingtoneUri)) return TYPE_ALARM;
        if (Settings.System.DEFAULT_NOTIFICATION_URI.equals(defaultRingtoneUri)) return TYPE_NOTIFICATION;
        return TYPE_RINGTONE;
    }
    public static Uri getDefaultUri(int type) {
        if ((type & TYPE_ALARM) != 0) return Settings.System.DEFAULT_ALARM_ALERT_URI;
        if ((type & TYPE_NOTIFICATION) != 0) return Settings.System.DEFAULT_NOTIFICATION_URI;
        return Settings.System.DEFAULT_RINGTONE_URI;
    }
    public boolean hasHapticChannels(int position) { return false; }
    public static boolean hasHapticChannels(Uri ringtoneUri) { return false; }
    public static boolean hasHapticChannels(Context context, Uri ringtoneUri) { return false; }
}
