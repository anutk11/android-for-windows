package android.app;

import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * Real timer-backed android.app.AlarmManager scheduling RTC and ELAPSED_REALTIME
 * one-shot and repeating alarms for both PendingIntent and OnAlarmListener targets.
 */
public class AlarmManager {
    public static final String ACTION_NEXT_ALARM_CLOCK_CHANGED = "android.app.action.NEXT_ALARM_CLOCK_CHANGED";
    public static final String ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED =
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED";

    public static final int RTC_WAKEUP = 0;
    public static final int RTC = 1;
    public static final int ELAPSED_REALTIME_WAKEUP = 2;
    public static final int ELAPSED_REALTIME = 3;

    public static final long INTERVAL_FIFTEEN_MINUTES = 15 * 60 * 1000L;
    public static final long INTERVAL_HALF_HOUR = 30 * 60 * 1000L;
    public static final long INTERVAL_HOUR = 60 * 60 * 1000L;
    public static final long INTERVAL_HALF_DAY = 12 * 60 * 60 * 1000L;
    public static final long INTERVAL_DAY = 24 * 60 * 60 * 1000L;

    public interface OnAlarmListener {
        void onAlarm();
    }

    public static final class AlarmClockInfo implements Parcelable {
        private final long mTriggerTime;
        private final PendingIntent mShowIntent;

        public AlarmClockInfo(long triggerTime, PendingIntent showIntent) {
            mTriggerTime = triggerTime;
            mShowIntent = showIntent;
        }

        public long getTriggerTime() { return mTriggerTime; }
        public PendingIntent getShowIntent() { return mShowIntent; }

        @Override public int describeContents() { return 0; }
        @Override
        public void writeToParcel(Parcel dest, int flags) {
            dest.writeLong(mTriggerTime);
            PendingIntent.writePendingIntentOrNullToParcel(mShowIntent, dest);
        }

        public static final Creator<AlarmClockInfo> CREATOR = new Creator<AlarmClockInfo>() {
            @Override
            public AlarmClockInfo createFromParcel(Parcel in) {
                long t = in.readLong();
                PendingIntent pi = PendingIntent.readPendingIntentOrNullFromParcel(in);
                return new AlarmClockInfo(t, pi);
            }
            @Override
            public AlarmClockInfo[] newArray(int size) { return new AlarmClockInfo[size]; }
        };
    }

    private static final ScheduledExecutorService sScheduler = Executors.newSingleThreadScheduledExecutor(
        new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "AFW-AlarmManager");
                t.setDaemon(true);
                return t;
            }
        }
    );

    private final Map<PendingIntent, ScheduledFuture<?>> mPendingAlarms = new HashMap<>();
    private final Map<OnAlarmListener, ScheduledFuture<?>> mListenerAlarms = new HashMap<>();
    private AlarmClockInfo mNextAlarmClock;

    private static long computeDelayMs(int type, long triggerAtMillis) {
        long now = (type == ELAPSED_REALTIME || type == ELAPSED_REALTIME_WAKEUP)
                ? SystemClock.elapsedRealtime()
                : System.currentTimeMillis();
        return Math.max(0L, triggerAtMillis - now);
    }

    private static void dispatchOnTarget(final Runnable task, Handler handler, Executor executor) {
        if (executor != null) {
            executor.execute(task);
        } else if (handler != null) {
            handler.post(task);
        } else {
            Looper ml = Looper.getMainLooper();
            if (ml != null && ml.getThread().isAlive() && Thread.currentThread() != ml.getThread()) {
                new Handler(ml).post(task);
            } else {
                task.run();
            }
        }
    }

    private synchronized void schedulePending(int type, long triggerAtMillis, long intervalMillis,
                                              final PendingIntent operation) {
        if (operation == null) return;
        ScheduledFuture<?> prev = mPendingAlarms.remove(operation);
        if (prev != null) prev.cancel(false);

        long delayMs = computeDelayMs(type, triggerAtMillis);
        Runnable fire = new Runnable() {
            @Override
            public void run() {
                if (intervalMillis <= 0L) {
                    synchronized (AlarmManager.this) {
                        mPendingAlarms.remove(operation);
                    }
                }
                dispatchOnTarget(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            operation.send();
                        } catch (Throwable ignored) {}
                    }
                }, null, null);
            }
        };

        ScheduledFuture<?> fut;
        if (intervalMillis > 0L) {
            long safeInterval = Math.max(10L, intervalMillis);
            fut = sScheduler.scheduleAtFixedRate(fire, delayMs, safeInterval, TimeUnit.MILLISECONDS);
        } else {
            fut = sScheduler.schedule(fire, delayMs, TimeUnit.MILLISECONDS);
        }
        mPendingAlarms.put(operation, fut);
    }

    private synchronized void scheduleListener(int type, long triggerAtMillis,
                                               final OnAlarmListener listener,
                                               final Handler targetHandler,
                                               final Executor targetExecutor) {
        if (listener == null) return;
        ScheduledFuture<?> prev = mListenerAlarms.remove(listener);
        if (prev != null) prev.cancel(false);

        long delayMs = computeDelayMs(type, triggerAtMillis);
        ScheduledFuture<?> fut = sScheduler.schedule(new Runnable() {
            @Override
            public void run() {
                synchronized (AlarmManager.this) {
                    mListenerAlarms.remove(listener);
                }
                dispatchOnTarget(new Runnable() {
                    @Override public void run() {
                        try { listener.onAlarm(); } catch (Throwable ignored) {}
                    }
                }, targetHandler, targetExecutor);
            }
        }, delayMs, TimeUnit.MILLISECONDS);
        mListenerAlarms.put(listener, fut);
    }

    public void set(int type, long triggerAtMillis, PendingIntent operation) {
        schedulePending(type, triggerAtMillis, 0L, operation);
    }

    public void set(int type, long triggerAtMillis, String tag, OnAlarmListener listener, Handler targetHandler) {
        scheduleListener(type, triggerAtMillis, listener, targetHandler, null);
    }

    public void setExact(int type, long triggerAtMillis, PendingIntent operation) {
        schedulePending(type, triggerAtMillis, 0L, operation);
    }

    public void setExact(int type, long triggerAtMillis, String tag, OnAlarmListener listener, Handler targetHandler) {
        scheduleListener(type, triggerAtMillis, listener, targetHandler, null);
    }

    public void setExactAndAllowWhileIdle(int type, long triggerAtMillis, PendingIntent operation) {
        schedulePending(type, triggerAtMillis, 0L, operation);
    }

    public void setAndAllowWhileIdle(int type, long triggerAtMillis, PendingIntent operation) {
        schedulePending(type, triggerAtMillis, 0L, operation);
    }

    public void setWindow(int type, long windowStartMillis, long windowLengthMillis, PendingIntent operation) {
        schedulePending(type, windowStartMillis, 0L, operation);
    }

    public void setWindow(int type, long windowStartMillis, long windowLengthMillis,
                          String tag, OnAlarmListener listener, Handler targetHandler) {
        scheduleListener(type, windowStartMillis, listener, targetHandler, null);
    }

    public void setWindow(int type, long windowStartMillis, long windowLengthMillis,
                          String tag, Executor executor, OnAlarmListener listener) {
        scheduleListener(type, windowStartMillis, listener, null, executor);
    }

    public void setAlarmClock(AlarmClockInfo info, PendingIntent operation) {
        if (info == null) return;
        mNextAlarmClock = info;
        schedulePending(RTC_WAKEUP, info.getTriggerTime(), 0L, operation);
    }

    public void setRepeating(int type, long triggerAtMillis, long intervalMillis, PendingIntent operation) {
        schedulePending(type, triggerAtMillis, Math.max(10L, intervalMillis), operation);
    }

    public void setInexactRepeating(int type, long triggerAtMillis, long intervalMillis, PendingIntent operation) {
        schedulePending(type, triggerAtMillis, Math.max(10L, intervalMillis), operation);
    }

    public synchronized void cancel(PendingIntent operation) {
        if (operation == null) return;
        ScheduledFuture<?> fut = mPendingAlarms.remove(operation);
        if (fut != null) fut.cancel(false);
    }

    public synchronized void cancel(OnAlarmListener listener) {
        if (listener == null) return;
        ScheduledFuture<?> fut = mListenerAlarms.remove(listener);
        if (fut != null) fut.cancel(false);
    }

    public synchronized void cancelAll() {
        for (ScheduledFuture<?> fut : mPendingAlarms.values()) fut.cancel(false);
        mPendingAlarms.clear();
        for (ScheduledFuture<?> fut : mListenerAlarms.values()) fut.cancel(false);
        mListenerAlarms.clear();
        mNextAlarmClock = null;
    }

    public void setTime(long millis) {}
    public void setTimeZone(String timeZone) {}
    public boolean canScheduleExactAlarms() { return true; }
    public AlarmClockInfo getNextAlarmClock() { return mNextAlarmClock; }
}
