package android.os;

import java.io.FileDescriptor;
import java.util.ArrayList;
import java.util.List;

/** Pure-Java MessageQueue backing Looper.mQueue (used by StrictMode, Jetpack Compose, FragmentManager). */
public final class MessageQueue {
    public interface IdleHandler {
        boolean queueIdle();
    }

    public interface OnFileDescriptorEventListener {
        int EVENT_INPUT = 1 << 0;
        int EVENT_OUTPUT = 1 << 1;
        int EVENT_ERROR = 1 << 2;

        int onFileDescriptorEvents(FileDescriptor fd, int events);
    }

    private final Looper mLooper;
    private final List<IdleHandler> mIdleHandlers = new ArrayList<>();
    private boolean mRunningIdle = false;
    private int mNextBarrierToken = 1;

    MessageQueue() {
        this(null);
    }

    MessageQueue(Looper looper) {
        mLooper = looper;
    }

    public boolean isIdle() {
        return mLooper == null || mLooper.isQueueIdle();
    }

    public void addIdleHandler(IdleHandler handler) {
        if (handler == null) {
            throw new NullPointerException("Can't add a null IdleHandler");
        }
        boolean added = false;
        synchronized (this) {
            if (!mIdleHandlers.contains(handler)) {
                mIdleHandlers.add(handler);
                added = true;
            }
        }
        // Never call Looper while holding the queue lock (opposite lock order).
        if (added && mLooper != null) mLooper.onIdleHandlerAdded();
    }

    synchronized boolean hasIdleHandlers() { return !mIdleHandlers.isEmpty(); }

    public void removeIdleHandler(IdleHandler handler) {
        synchronized (this) {
            mIdleHandlers.remove(handler);
        }
    }

    void runIdleHandlers() { runIdleHandlersAndReportWork(); }

    boolean runIdleHandlersAndReportWork() {
        IdleHandler[] snapshot;
        boolean handled = false;
        synchronized (this) {
            if (mRunningIdle || mIdleHandlers.isEmpty()) return false;
            mRunningIdle = true;
            snapshot = mIdleHandlers.toArray(new IdleHandler[0]);
        }
        try {
            for (IdleHandler h : snapshot) {
                boolean active;
                synchronized (this) {
                    active = mIdleHandlers.contains(h);
                }
                if (!active) continue;
                handled = true;
                boolean keep = false;
                try {
                    keep = h.queueIdle();
                } catch (RuntimeException ex) {
                    System.err.println("[afw] IdleHandler exception: " + ex);
                }
                if (!keep) {
                    synchronized (this) {
                        mIdleHandlers.remove(h);
                    }
                }
            }
        } finally {
            synchronized (this) {
                mRunningIdle = false;
            }
        }
        return handled;
    }

    public void addOnFileDescriptorEventListener(FileDescriptor fd, int events,
                                                 OnFileDescriptorEventListener listener) {
        if (fd == null || listener == null) {
            throw new IllegalArgumentException("fd and listener must not be null");
        }
    }

    public void removeOnFileDescriptorEventListener(FileDescriptor fd) {}

    public synchronized int postSyncBarrier() {
        return mNextBarrierToken++;
    }

    public void removeSyncBarrier(int token) {}
}
