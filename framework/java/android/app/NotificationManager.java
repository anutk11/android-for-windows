package android.app;

import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import com.afw.AfwHost;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * NotificationManager with channel importance filtering, active notification tracking,
 * and native Windows notification bridge via AfwHost.notifyShow/notifyCancel.
 */
public class NotificationManager {
    public static final int IMPORTANCE_UNSPECIFIED = -1000;
    public static final int IMPORTANCE_NONE    = 0;
    public static final int IMPORTANCE_MIN     = 1;
    public static final int IMPORTANCE_LOW     = 2;
    public static final int IMPORTANCE_DEFAULT = 3;
    public static final int IMPORTANCE_HIGH    = 4;
    public static final int IMPORTANCE_MAX     = 5;

    public static final int INTERRUPTION_FILTER_UNKNOWN = 0;
    public static final int INTERRUPTION_FILTER_ALL = 1;
    public static final int INTERRUPTION_FILTER_PRIORITY = 2;
    public static final int INTERRUPTION_FILTER_NONE = 3;
    public static final int INTERRUPTION_FILTER_ALARMS = 4;

    private static final class ActiveEntry {
        final String tag;
        final int id;
        final Notification notification;
        final String title;
        final String text;
        final long postTime;

        ActiveEntry(String tag, int id, Notification n, String title, String text, long postTime) {
            this.tag = tag;
            this.id = id;
            this.notification = n;
            this.title = title;
            this.text = text;
            this.postTime = postTime;
        }
    }

    private final Map<String, NotificationChannel> mChannels = new HashMap<>();
    private final Map<String, NotificationChannelGroup> mChannelGroups = new HashMap<>();
    private final Map<String, ActiveEntry> mActive = new LinkedHashMap<>();

    private static String activeKey(String tag, int id) {
        return (tag != null ? tag : "") + "#" + id;
    }

    private static String extractCharSeq(Bundle extras, String key) {
        if (extras == null || key == null) return "";
        try {
            Object v = extras.get(key);
            return v != null ? v.toString() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private boolean isChannelSuppressed(Notification notification) {
        if (notification == null) return false;
        try {
            String chId = notification.getChannelId();
            if (chId != null) {
                NotificationChannel ch = mChannels.get(chId);
                if (ch != null && ch.getImportance() == IMPORTANCE_NONE) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public void notify(int id, Notification notification) {
        notify(null, id, notification);
    }

    public synchronized void notify(String tag, int id, Notification notification) {
        if (notification == null) return;
        if (isChannelSuppressed(notification)) return;

        String title = "";
        String text = "";
        try {
            Bundle extras = notification.extras;
            title = extractCharSeq(extras, "android.title");
            text = extractCharSeq(extras, "android.text");
            if (text.isEmpty() && notification.tickerText != null) {
                text = notification.tickerText.toString();
            }
        } catch (Throwable ignored) {}

        mActive.put(activeKey(tag, id),
                    new ActiveEntry(tag, id, notification, title, text, System.currentTimeMillis()));
        Log.i("NotificationManager", "[NOTIFY] tag=" + tag + " id=" + id + " title=" + title);
        try {
            AfwHost.notifyShow(id, title, text);
        } catch (Throwable ignored) {}
    }

    public void notify(int id, Object notification) {
        if (notification instanceof Notification) {
            notify(null, id, (Notification) notification);
            return;
        }
        synchronized (this) {
            String text = notification != null ? notification.toString() : "";
            mActive.put(activeKey(null, id),
                        new ActiveEntry(null, id, null, "", text, System.currentTimeMillis()));
        }
        Log.i("NotificationManager", "[NOTIFY] id=" + id + " " + notification);
        try {
            AfwHost.notifyShow(id, "", notification != null ? notification.toString() : "");
        } catch (Throwable ignored) {}
    }

    public void notify(String tag, int id, Object notification) {
        if (notification instanceof Notification) {
            notify(tag, id, (Notification) notification);
            return;
        }
        synchronized (this) {
            String text = notification != null ? notification.toString() : "";
            mActive.put(activeKey(tag, id),
                        new ActiveEntry(tag, id, null, "", text, System.currentTimeMillis()));
        }
        Log.i("NotificationManager", "[NOTIFY] tag=" + tag + " id=" + id);
        try {
            AfwHost.notifyShow(id, "", notification != null ? notification.toString() : "");
        } catch (Throwable ignored) {}
    }

    public synchronized StatusBarNotification[] getActiveNotifications() {
        List<StatusBarNotification> out = new ArrayList<>();
        String pkg = "com.afw.app";
        try {
            Application app = com.afw.AfwLauncher.getApplication();
            if (app != null && app.getPackageName() != null) pkg = app.getPackageName();
        } catch (Throwable ignored) {}
        for (ActiveEntry e : mActive.values()) {
            try {
                out.add(new StatusBarNotification(pkg, pkg, e.id, e.tag, 10000, 1, 0,
                                                  e.notification, null, e.postTime));
            } catch (Throwable ignored) {}
        }
        return out.toArray(new StatusBarNotification[0]);
    }

    public synchronized int getActiveNotificationCountInternal() {
        return mActive.size();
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

    public void cancel(int id) {
        cancel(null, id);
    }

    public synchronized void cancel(String tag, int id) {
        mActive.remove(activeKey(tag, id));
        try { AfwHost.notifyCancel(id); } catch (Throwable ignored) {}
    }

    public synchronized void cancelAll() {
        for (ActiveEntry e : mActive.values()) {
            try { AfwHost.notifyCancel(e.id); } catch (Throwable ignored) {}
        }
        mActive.clear();
    }

    public boolean areNotificationsEnabled() { return true; }
    public int getImportance() { return IMPORTANCE_DEFAULT; }
    public int getCurrentInterruptionFilter() { return INTERRUPTION_FILTER_ALL; }
    public boolean isNotificationPolicyAccessGranted() { return false; }
}
