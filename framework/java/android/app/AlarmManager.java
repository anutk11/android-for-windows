package android.app;

public class AlarmManager {
    public static final int RTC_WAKEUP = 0;
    public static final int RTC = 1;
    public static final int ELAPSED_REALTIME_WAKEUP = 2;
    public static final int ELAPSED_REALTIME = 3;
    public static final long INTERVAL_FIFTEEN_MINUTES = 15 * 60 * 1000L;
    public static final long INTERVAL_HALF_HOUR = 30 * 60 * 1000L;
    public static final long INTERVAL_HOUR = 60 * 60 * 1000L;
    public static final long INTERVAL_HALF_DAY = 12 * 60 * 60 * 1000L;
    public static final long INTERVAL_DAY = 24 * 60 * 60 * 1000L;

    public void set(int type, long triggerAtMillis, PendingIntent operation) {}
    public void setExact(int type, long triggerAtMillis, PendingIntent operation) {}
    public void setExactAndAllowWhileIdle(int type, long triggerAtMillis, PendingIntent operation) {}
    public void setAndAllowWhileIdle(int type, long triggerAtMillis, PendingIntent operation) {}
    public void setRepeating(int type, long triggerAtMillis, long intervalMillis, PendingIntent operation) {}
    public void setInexactRepeating(int type, long triggerAtMillis, long intervalMillis, PendingIntent operation) {}
    public void cancel(PendingIntent operation) {}
    public boolean canScheduleExactAlarms() { return true; }
}
