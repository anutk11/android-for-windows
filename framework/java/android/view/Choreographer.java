package android.view;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Pure-Java Choreographer backed by Android Looper/Handler at 60 Hz cadence,
 * replacing the JNI-dependent DisplayEventReceiver path in Android 14 framework.jar.
 */
public final class Choreographer {
    public static final int CALLBACK_INPUT = 0;
    public static final int CALLBACK_ANIMATION = 1;
    public static final int CALLBACK_INSETS_ANIMATION = 2;
    public static final int CALLBACK_TRAVERSAL = 3;
    public static final int CALLBACK_COMMIT = 4;

    private static final long FRAME_INTERVAL_MS = 16L;
    private static final long FRAME_INTERVAL_NANOS = 16_666_667L;

    private static final Object FRAME_CALLBACK_TOKEN = new Object();
    private static final Object VSYNC_CALLBACK_TOKEN = new Object();

    public interface FrameCallback {
        void doFrame(long frameTimeNanos);
    }

    public interface VsyncCallback {
        void onVsync(FrameData data);
    }

    public static class FrameTimeline {
        private final long mVsyncId;
        private final long mExpectedPresentationTimeNanos;
        private final long mDeadlineNanos;

        FrameTimeline() {
            this(1L, System.nanoTime() + FRAME_INTERVAL_NANOS, System.nanoTime() + FRAME_INTERVAL_NANOS);
        }

        FrameTimeline(long vsyncId, long expectedPresentationTimeNanos, long deadlineNanos) {
            mVsyncId = vsyncId;
            mExpectedPresentationTimeNanos = expectedPresentationTimeNanos;
            mDeadlineNanos = deadlineNanos;
        }

        public long getVsyncId() { return mVsyncId; }
        public long getExpectedPresentationTimeNanos() { return mExpectedPresentationTimeNanos; }
        public long getDeadlineNanos() { return mDeadlineNanos; }
    }

    public static class FrameData {
        private final long mFrameTimeNanos;
        private final FrameTimeline[] mFrameTimelines;

        FrameData() {
            this(System.nanoTime(), 1L);
        }

        FrameData(long frameTimeNanos, long vsyncId) {
            mFrameTimeNanos = frameTimeNanos;
            mFrameTimelines = new FrameTimeline[] {
                new FrameTimeline(vsyncId, frameTimeNanos + FRAME_INTERVAL_NANOS, frameTimeNanos + FRAME_INTERVAL_NANOS)
            };
        }

        public long getFrameTimeNanos() { return mFrameTimeNanos; }
        public FrameTimeline[] getFrameTimelines() { return mFrameTimelines; }
        public FrameTimeline getPreferredFrameTimeline() { return mFrameTimelines[0]; }
    }

    private static final class PendingItem {
        final int callbackType;
        final Object callback;
        final Object token;
        final Runnable runner;
        boolean cancelled;

        PendingItem(int callbackType, Object callback, Object token, Runnable runner) {
            this.callbackType = callbackType;
            this.callback = callback;
            this.token = token;
            this.runner = runner;
        }
    }

    private static final ThreadLocal<Choreographer> sThreadInstance = new ThreadLocal<Choreographer>() {
        @Override protected Choreographer initialValue() {
            Looper looper = Looper.myLooper();
            if (looper == null) looper = Looper.getMainLooper();
            return new Choreographer(looper);
        }
    };

    private volatile Handler mHandler;
    private final List<PendingItem> mPending = new ArrayList<>();
    private volatile long mLastFrameTimeNanos = System.nanoTime();
    private volatile long mLastFrameTimeMillis = SystemClock.uptimeMillis();
    private long mVsyncSeq = 1L;

    Choreographer() {
        this(Looper.myLooper() != null ? Looper.myLooper() : Looper.getMainLooper());
    }

    private Choreographer(Looper looper) {
        if (looper != null) {
            mHandler = new Handler(looper);
        }
    }

    private Handler resolveHandlerLocked() {
        Handler h = mHandler;
        if (h != null) return h;
        Looper looper = Looper.myLooper();
        if (looper == null) looper = Looper.getMainLooper();
        if (looper != null) {
            h = new Handler(looper);
            mHandler = h;
        }
        return h;
    }

    private long updateFrameTimeNanos() {
        synchronized (mPending) {
            long nowNs = System.nanoTime();
            if (nowNs < mLastFrameTimeNanos) nowNs = mLastFrameTimeNanos;
            mLastFrameTimeNanos = nowNs;
            long nowMs = SystemClock.uptimeMillis();
            if (nowMs < mLastFrameTimeMillis) nowMs = mLastFrameTimeMillis;
            mLastFrameTimeMillis = nowMs;
            return nowNs;
        }
    }

    public static Choreographer getInstance() {
        return sThreadInstance.get();
    }

    public long getFrameTimeNanos() {
        return mLastFrameTimeNanos;
    }

    public long getFrameTime() {
        return mLastFrameTimeMillis;
    }

    public long getFrameIntervalNanos() {
        return FRAME_INTERVAL_NANOS;
    }

    public void postFrameCallback(FrameCallback callback) {
        postFrameCallbackDelayed(callback, 0L);
    }

    public void postFrameCallbackDelayed(final FrameCallback callback, long delayMillis) {
        if (callback == null) throw new IllegalArgumentException("callback must not be null");
        final long delay = Math.max(FRAME_INTERVAL_MS, Math.max(0L, delayMillis));
        final PendingItem[] holder = new PendingItem[1];
        Runnable r = new Runnable() {
            @Override public void run() {
                PendingItem item = holder[0];
                synchronized (mPending) {
                    mPending.remove(item);
                    if (item.cancelled) return;
                }
                long now = updateFrameTimeNanos();
                callback.doFrame(now);
            }
        };
        PendingItem item = new PendingItem(CALLBACK_ANIMATION, callback, FRAME_CALLBACK_TOKEN, r);
        holder[0] = item;
        synchronized (mPending) {
            Handler h = resolveHandlerLocked();
            if (h != null && h.postDelayed(r, delay)) {
                mPending.add(item);
            }
        }
    }

    public void removeFrameCallback(FrameCallback callback) {
        if (callback == null) return;
        synchronized (mPending) {
            Handler h = mHandler;
            Iterator<PendingItem> it = mPending.iterator();
            while (it.hasNext()) {
                PendingItem item = it.next();
                if (item.token == FRAME_CALLBACK_TOKEN && item.callback == callback) {
                    item.cancelled = true;
                    it.remove();
                    if (h != null) h.removeCallbacks(item.runner);
                }
            }
        }
    }

    public void postVsyncCallback(final VsyncCallback callback) {
        if (callback == null) throw new IllegalArgumentException("callback must not be null");
        final PendingItem[] holder = new PendingItem[1];
        Runnable r = new Runnable() {
            @Override public void run() {
                PendingItem item = holder[0];
                long seq;
                synchronized (mPending) {
                    mPending.remove(item);
                    if (item.cancelled) return;
                    seq = mVsyncSeq++;
                }
                long now = updateFrameTimeNanos();
                callback.onVsync(new FrameData(now, seq));
            }
        };
        PendingItem item = new PendingItem(CALLBACK_ANIMATION, callback, VSYNC_CALLBACK_TOKEN, r);
        holder[0] = item;
        synchronized (mPending) {
            Handler h = resolveHandlerLocked();
            if (h != null && h.postDelayed(r, FRAME_INTERVAL_MS)) {
                mPending.add(item);
            }
        }
    }

    public void removeVsyncCallback(VsyncCallback callback) {
        if (callback == null) return;
        synchronized (mPending) {
            Handler h = mHandler;
            Iterator<PendingItem> it = mPending.iterator();
            while (it.hasNext()) {
                PendingItem item = it.next();
                if (item.token == VSYNC_CALLBACK_TOKEN && item.callback == callback) {
                    item.cancelled = true;
                    it.remove();
                    if (h != null) h.removeCallbacks(item.runner);
                }
            }
        }
    }

    public void postCallback(int callbackType, Runnable action, Object token) {
        postCallbackDelayed(callbackType, action, token, 0L);
    }

    public void postCallbackDelayed(int callbackType, final Runnable action, Object token, long delayMillis) {
        if (action == null) throw new IllegalArgumentException("action must not be null");
        final long delay = delayMillis <= 0L ? FRAME_INTERVAL_MS : delayMillis;
        final PendingItem[] holder = new PendingItem[1];
        Runnable r = new Runnable() {
            @Override public void run() {
                PendingItem item = holder[0];
                synchronized (mPending) {
                    mPending.remove(item);
                    if (item.cancelled) return;
                }
                updateFrameTimeNanos();
                action.run();
            }
        };
        PendingItem item = new PendingItem(callbackType, action, token, r);
        holder[0] = item;
        synchronized (mPending) {
            Handler h = resolveHandlerLocked();
            if (h != null && h.postDelayed(r, delay)) {
                mPending.add(item);
            }
        }
    }

    public void removeCallbacks(int callbackType, Runnable action, Object token) {
        synchronized (mPending) {
            Handler h = mHandler;
            Iterator<PendingItem> it = mPending.iterator();
            while (it.hasNext()) {
                PendingItem item = it.next();
                if (item.callbackType == callbackType
                        && (action == null || item.callback == action)
                        && (token == null || item.token == token)) {
                    item.cancelled = true;
                    it.remove();
                    if (h != null) h.removeCallbacks(item.runner);
                }
            }
        }
    }
}
