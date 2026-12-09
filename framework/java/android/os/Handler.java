package android.os;

public class Handler {
    public interface Callback {
        boolean handleMessage(Message msg);
    }

    private final Looper mLooper;
    private final Callback mCallback;

    public Handler() { this(Looper.myLooper() != null ? Looper.myLooper() : Looper.getMainLooper(), null); }
    public Handler(Callback cb) { this(Looper.myLooper() != null ? Looper.myLooper() : Looper.getMainLooper(), cb); }
    public Handler(Looper looper) { this(looper, null); }
    public Handler(Looper looper, Callback cb) {
        mLooper = (looper != null) ? looper : Looper.getMainLooper();
        mCallback = cb;
    }

    public static Handler createAsync(Looper looper) {
        if (looper == null) throw new NullPointerException("looper must not be null");
        return new Handler(looper);
    }

    public static Handler createAsync(Looper looper, Callback callback) {
        if (looper == null) throw new NullPointerException("looper must not be null");
        if (callback == null) throw new NullPointerException("callback must not be null");
        return new Handler(looper, callback);
    }

    public final Looper getLooper() { return mLooper; }
    public void handleMessage(Message msg) {}

    public void dispatchMessage(Message msg) {
        if (msg.callback != null) {
            msg.callback.run();
        } else {
            if (mCallback != null && mCallback.handleMessage(msg)) return;
            handleMessage(msg);
        }
    }

    public final Message obtainMessage() { return Message.obtain(this); }
    public final Message obtainMessage(int what) { return Message.obtain(this, what); }
    public final Message obtainMessage(int what, Object obj) {
        Message m = Message.obtain(this, what);
        m.obj = obj;
        return m;
    }
    public final Message obtainMessage(int what, int arg1, int arg2) {
        Message m = Message.obtain(this, what);
        m.arg1 = arg1; m.arg2 = arg2;
        return m;
    }
    public final Message obtainMessage(int what, int arg1, int arg2, Object obj) {
        Message m = Message.obtain(this, what);
        m.arg1 = arg1; m.arg2 = arg2; m.obj = obj;
        return m;
    }

    public final boolean post(Runnable r) { return postDelayed(r, 0); }
    public final boolean postDelayed(Runnable r, long delayMillis) {
        if (r == null || mLooper == null) return false;
        Message m = Message.obtain(this, r);
        mLooper.enqueue(m, SystemClock.uptimeMillis() + Math.max(0, delayMillis));
        return true;
    }
    public final boolean postDelayed(Runnable r, Object token, long delayMillis) {
        if (r == null || mLooper == null) return false;
        Message m = Message.obtain(this, r);
        m.obj = token;
        mLooper.enqueue(m, SystemClock.uptimeMillis() + Math.max(0, delayMillis));
        return true;
    }
    public final boolean postAtTime(Runnable r, long uptimeMillis) {
        if (r == null || mLooper == null) return false;
        mLooper.enqueue(Message.obtain(this, r), uptimeMillis);
        return true;
    }
    public final boolean postAtTime(Runnable r, Object token, long uptimeMillis) {
        if (r == null || mLooper == null) return false;
        Message m = Message.obtain(this, r);
        m.obj = token;
        mLooper.enqueue(m, uptimeMillis);
        return true;
    }
    public final boolean postAtFrontOfQueue(Runnable r) {
        if (r == null || mLooper == null) return false;
        mLooper.enqueue(Message.obtain(this, r), 0);
        return true;
    }

    public final boolean sendEmptyMessage(int what) { return sendEmptyMessageDelayed(what, 0); }
    public final boolean sendEmptyMessageDelayed(int what, long delayMillis) {
        return sendMessageDelayed(Message.obtain(this, what), delayMillis);
    }
    public final boolean sendEmptyMessageAtTime(int what, long uptimeMillis) {
        return sendMessageAtTime(Message.obtain(this, what), uptimeMillis);
    }
    public final boolean sendMessage(Message msg) { return sendMessageDelayed(msg, 0); }
    public final boolean sendMessageDelayed(Message msg, long delayMillis) {
        return sendMessageAtTime(msg, SystemClock.uptimeMillis() + Math.max(0, delayMillis));
    }
    public boolean sendMessageAtTime(Message msg, long uptimeMillis) {
        if (msg == null || mLooper == null) return false;
        msg.target = this;
        mLooper.enqueue(msg, uptimeMillis);
        return true;
    }
    public final boolean sendMessageAtFrontOfQueue(Message msg) {
        return sendMessageAtTime(msg, 0);
    }

    public final boolean hasMessages(int what) { return false; }
    public final boolean hasMessages(int what, Object obj) { return false; }
    public final boolean hasCallbacks(Runnable r) { return false; }
    public final void removeMessages(int what) { if (mLooper != null) mLooper.removeMessages(this, what); }
    public final void removeMessages(int what, Object obj) { if (mLooper != null) mLooper.removeMessages(this, what); }
    public final void removeCallbacks(Runnable r) { if (mLooper != null) mLooper.removeCallbacks(this, r); }
    public final void removeCallbacks(Runnable r, Object token) { if (mLooper != null) mLooper.removeCallbacks(this, r); }
    public final void removeCallbacksAndMessages(Object token) { if (mLooper != null) mLooper.removeAll(this); }
}
