package android.app;

import android.util.Log;

public class NotificationManager {
    public static final int IMPORTANCE_DEFAULT = 3;
    public static final int IMPORTANCE_LOW     = 2;
    public static final int IMPORTANCE_HIGH    = 4;

    public void notify(int id, Object notification) {
        Log.i("NotificationManager", "[NOTIFY] id=" + id + " " + notification);
    }

    public void notify(String tag, int id, Object notification) {
        Log.i("NotificationManager", "[NOTIFY] tag=" + tag + " id=" + id);
    }

    public void createNotificationChannel(NotificationChannel channel) {}
    public void cancel(int id) {}
    public void cancel(String tag, int id) {}
    public void cancelAll() {}
    public boolean areNotificationsEnabled() { return true; }
}
