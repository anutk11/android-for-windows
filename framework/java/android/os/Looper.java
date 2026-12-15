package android.os;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public final class Looper {
    private static final ThreadLocal<Looper> sThreadLocal = new ThreadLocal<>();
    private static Looper sMainLooper;
    private final Thread mThread;
    private final List<Message> mMessages = new ArrayList<>();
    final MessageQueue mQueue;
    private volatile boolean mQuit = false;
    private boolean mIdleDirty = true;
    private volatile Runnable mHostWakeCallback;

    private Looper(Thread t) {
        mThread = t;
        mQueue = new MessageQueue(this);
    }

    public static void prepare() {
        if (sThreadLocal.get() == null) sThreadLocal.set(new Looper(Thread.currentThread()));
    }

    public static void prepareMainLooper() {
        prepare();
        synchronized (Looper.class) {
            if (sMainLooper == null) sMainLooper = myLooper();
        }
    }

    public static Looper getMainLooper() {
        synchronized (Looper.class) { return sMainLooper; }
    }

    public static Looper myLooper() { return sThreadLocal.get(); }

    public static MessageQueue myQueue() {
        Looper l = myLooper();
        return l != null ? l.mQueue : null;
    }

    public MessageQueue getQueue() { return mQueue; }
    public Thread getThread() { return mThread; }
    public boolean isCurrentThread() { return Thread.currentThread() == mThread; }

    boolean isQueueIdle() {
        long now = SystemClock.uptimeMillis();
        synchronized (mMessages) {
            return mMessages.isEmpty() || mMessages.get(0).when > now;
        }
    }

    void enqueue(Message msg, long uptimeMillis) {
        synchronized (mMessages) {
            msg.when = uptimeMillis;
            int idx = mMessages.size();
            for (int i = 0; i < mMessages.size(); i++) {
                if (uptimeMillis < mMessages.get(i).when) { idx = i; break; }
            }
            mMessages.add(idx, msg);
            mIdleDirty = true;
            notifyWorkChangedLocked();
        }
    }

    void removeMessages(Handler h, int what) {
        synchronized (mMessages) {
            int oldSize = mMessages.size();
            Iterator<Message> it = mMessages.iterator();
            while (it.hasNext()) {
                Message m = it.next();
                if (m.target == h && m.what == what) it.remove();
            }
            // Recompute the deadline if a queued message was removed.
            if (mMessages.size() != oldSize) notifyWorkChangedLocked();
        }
    }

    void removeCallbacks(Handler h, Runnable r) {
        synchronized (mMessages) {
            int oldSize = mMessages.size();
            Iterator<Message> it = mMessages.iterator();
            while (it.hasNext()) {
                Message m = it.next();
                if (m.target == h && (r == null || m.callback == r)) it.remove();
            }
            // Recompute the deadline if a queued message was removed.
            if (mMessages.size() != oldSize) notifyWorkChangedLocked();
        }
    }

    void removeAll(Handler h) {
        synchronized (mMessages) {
            int oldSize = mMessages.size();
            Iterator<Message> it = mMessages.iterator();
            while (it.hasNext()) {
                if (it.next().target == h) it.remove();
            }
            // Recompute the deadline if a queued message was removed.
            if (mMessages.size() != oldSize) notifyWorkChangedLocked();
        }
    }

    /** -1 means no deadline, 0 means work is ready, positive means wait in ms. */
    public long millisUntilNextWork() {
        synchronized (mMessages) {
            if (mQuit) return 0;
            long now = SystemClock.uptimeMillis();
            if (!mMessages.isEmpty() && mMessages.get(0).when <= now) return 0;
            if (mIdleDirty && mQueue.hasIdleHandlers()) return 0;
            return mMessages.isEmpty() ? -1 : mMessages.get(0).when - now;
        }
    }

    /** Internal host hook: callback must be nonblocking and must not acquire a View lock. */
    public void setHostWakeCallback(Runnable callback) { mHostWakeCallback = callback; }

    private void notifyWorkChangedLocked() {
        mMessages.notifyAll();
        Runnable callback = mHostWakeCallback;
        if (callback != null) callback.run();
    }

    void onIdleHandlerAdded() {
        synchronized (mMessages) {
            mIdleDirty = true;
            notifyWorkChangedLocked();
        }
    }

    /** A background invalidation must wake the host even without a Handler message. */
    public void wakeHostForFrame() {
        if (isCurrentThread()) return;
        Runnable callback = mHostWakeCallback;
        if (callback != null) callback.run();
    }

    public void drainDueMessages() { drainDueMessagesAndReportWork(); }

    /** Host render loop: true only if a message or an idle callback actually ran. */
    public boolean drainDueMessagesAndReportWork() {
        long cutoff = SystemClock.uptimeMillis();
        int dispatched = 0;
        final int maxPerTick = 512;
        while (dispatched < maxPerTick) {
            Message next = null;
            synchronized (mMessages) {
                if (!mMessages.isEmpty() && mMessages.get(0).when <= cutoff) {
                    next = mMessages.remove(0);
                    mIdleDirty = true;
                }
            }
            if (next == null) break;
            dispatched++;
            if (next.target != null) next.target.dispatchMessage(next);
            else if (next.callback != null) next.callback.run();
        }
        boolean runIdle = false;
        synchronized (mMessages) {
            if (mIdleDirty && (mMessages.isEmpty() || mMessages.get(0).when > SystemClock.uptimeMillis())) {
                mIdleDirty = false;
                runIdle = true;
            }
        }
        boolean idleHandled = runIdle && mQueue.runIdleHandlersAndReportWork();
        return dispatched != 0 || idleHandled;
    }

    public static void loop() {
        Looper looper = myLooper();
        if (looper == null) throw new RuntimeException("No Looper; Looper.prepare() wasn't called");
        while (!looper.mQuit) {
            looper.drainDueMessages();
            synchronized (looper.mMessages) {
                if (looper.mQuit) break;
                if (looper.mIdleDirty && looper.mQueue.hasIdleHandlers()) {
                    if (looper.mMessages.isEmpty() || looper.mMessages.get(0).when > SystemClock.uptimeMillis()) continue;
                }
                try {
                    if (looper.mMessages.isEmpty()) {
                        // enqueue() and quit() notify under this same monitor.
                        looper.mMessages.wait();
                    } else {
                        long when = looper.mMessages.get(0).when;
                        long now = SystemClock.uptimeMillis();
                        if (when <= now) continue;
                        looper.mMessages.wait(when - now);
                    }
                } catch (InterruptedException ignored) {}
            }
        }
    }

    public void quit() {
        synchronized (mMessages) { mQuit = true; notifyWorkChangedLocked(); }
    }
    public boolean isQuitRequested() { return mQuit; }
    public void quitSafely() { quit(); }
}
