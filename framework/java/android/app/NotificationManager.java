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
    private final Map<String, NotificationChannelGroup> mChannelGroups = new HashMap<>();

    public void notify(int id, Notification notification) {
        Log.i("NotificationManager", "[NOTIFY] id=" + id + " " + notification);
    }

    public void notify(String tag, int id, Notification notification) {
        Log.i("NotificationManager", "[NOTIFY] tag=" + tag + " id=" + id);
    }

    public void notify(int id, Object notification) {
        Log.i("NotificationManager", "[NOTIFY] id=" + id + " " + notification);
    }

    public void notify(String tag, int id, Object notification) {
        Log.i("NotificationManager", "[NOTIFY] tag=" + tag + " id=" + id);
    }

    public synchronized void createNotificationChannelGroup(NotificationChannelGroup group) {
        if (group != null && group.getId() != null) mChannelGroups.put(group.getId(), group);
    }

    public synchronized void createNotificationChannelGroups(List<NotificationChannelGroup> groups) {
        if (groups != null) {
            for (NotificationChannelGroup g : groups) createNotificationChannelGroup(g);
        }
    }

    public synchronized NotificationChannelGroup getNotificationChannelGroup(String channelGroupId) {
        return channelGroupId != null ? mChannelGroups.get(channelGroupId) : null;
    }

    public synchronized List<NotificationChannelGroup> getNotificationChannelGroups() {
        return new ArrayList<>(mChannelGroups.values());
    }

    public synchronized void deleteNotificationChannelGroup(String groupId) {
        if (groupId != null) {
            mChannelGroups.remove(groupId);
            java.util.Iterator<NotificationChannel> it = mChannels.values().iterator();
            while (it.hasNext()) {
                NotificationChannel ch = it.next();
                if (groupId.equals(ch.getGroup())) it.remove();
            }
        }
    }

    public synchronized void createNotificationChannel(NotificationChannel channel) {
        if (channel != null && channel.getId() != null) mChannels.put(channel.getId(), channel);
    }

    public synchronized void createNotificationChannels(List<NotificationChannel> channels) {
        if (channels != null) {
            for (NotificationChannel c : channels) createNotificationChannel(c);
        }
    }

    public synchronized NotificationChannel getNotificationChannel(String channelId) {
        return channelId != null ? mChannels.get(channelId) : null;
    }

    public NotificationChannel getNotificationChannel(String channelId, String conversationId) {
        return getNotificationChannel(channelId);
    }

    public synchronized List<NotificationChannel> getNotificationChannels() {
        return new ArrayList<>(mChannels.values());
    }

    public synchronized void deleteNotificationChannel(String channelId) {
        if (channelId != null) mChannels.remove(channelId);
    }

    public void cancel(int id) {}
    public void cancel(String tag, int id) {}
    public void cancelAll() {}
    public boolean areNotificationsEnabled() { return true; }
}
