package android.app;

import android.util.Log;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class NotificationManager {
    public static final int IMPORTANCE_NONE    = 0;
    public static final int IMPORTANCE_MIN     = 1;
    public static final int IMPORTANCE_LOW     = 2;
    public static final int IMPORTANCE_DEFAULT = 3;
    public static final int IMPORTANCE_HIGH    = 4;

    private final Map<String, NotificationChannel> mChannels = new HashMap<>();

    public void notify(int id, Object notification) {
        Log.i("NotificationManager", "[NOTIFY] id=" + id + " " + notification);
    }

    public void notify(String tag, int id, Object notification) {
        Log.i("NotificationManager", "[NOTIFY] tag=" + tag + " id=" + id);
    }

    public void createNotificationChannel(NotificationChannel channel) {
        if (channel != null && channel.getId() != null) mChannels.put(channel.getId(), channel);
    }

    public void createNotificationChannels(List<NotificationChannel> channels) {
        if (channels != null) {
            for (NotificationChannel c : channels) createNotificationChannel(c);
        }
    }

    public NotificationChannel getNotificationChannel(String channelId) {
        return channelId != null ? mChannels.get(channelId) : null;
    }

    public List<NotificationChannel> getNotificationChannels() {
        return new ArrayList<>(mChannels.values());
    }

    public void deleteNotificationChannel(String channelId) {
        if (channelId != null) mChannels.remove(channelId);
    }

    public void cancel(int id) {}
    public void cancel(String tag, int id) {}
    public void cancelAll() {}
    public boolean areNotificationsEnabled() { return true; }
}
