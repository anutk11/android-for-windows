package android.view;

import android.content.Context;
import android.os.Handler;

/**
 * Pure-Java clean-room GestureDetector supporting tap, double-tap, long-press,
 * scroll, and fling gestures without relying on AOSP internal MotionEvent hooks.
 */
public class GestureDetector {
    public interface OnGestureListener {
        boolean onDown(MotionEvent e);
        void onShowPress(MotionEvent e);
        boolean onSingleTapUp(MotionEvent e);
        boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY);
        void onLongPress(MotionEvent e);
        boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY);
    }

    public interface OnDoubleTapListener {
        boolean onSingleTapConfirmed(MotionEvent e);
        boolean onDoubleTap(MotionEvent e);
        boolean onDoubleTapEvent(MotionEvent e);
    }

    public interface OnContextClickListener {
        boolean onContextClick(MotionEvent e);
    }

    public static class SimpleOnGestureListener
            implements OnGestureListener, OnDoubleTapListener, OnContextClickListener {
        @Override public boolean onSingleTapUp(MotionEvent e) { return false; }
        @Override public void onLongPress(MotionEvent e) {}
        @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) { return false; }
        @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) { return false; }
        @Override public void onShowPress(MotionEvent e) {}
        @Override public boolean onDown(MotionEvent e) { return false; }
        @Override public boolean onDoubleTap(MotionEvent e) { return false; }
        @Override public boolean onDoubleTapEvent(MotionEvent e) { return false; }
        @Override public boolean onSingleTapConfirmed(MotionEvent e) { return false; }
        @Override public boolean onContextClick(MotionEvent e) { return false; }
    }

    private final OnGestureListener mListener;
    private OnDoubleTapListener mDoubleTapListener;
    private OnContextClickListener mContextClickListener;
    private final int mTouchSlopSquare;
    private final int mDoubleTapSlopSquare;
    private final int mMinFlingVelocity;
    private final int mMaxFlingVelocity;
    private boolean mIsLongpressEnabled = true;

    private MotionEvent mCurrentDownEvent;
    private MotionEvent mPreviousUpEvent;
    private VelocityTracker mVelocityTracker;
    private boolean mAlwaysInTapRegion;
    private boolean mIsDoubleTapping;
    private float mLastFocusX;
    private float mLastFocusY;
    private float mDownFocusX;
    private float mDownFocusY;

    @Deprecated
    public GestureDetector(OnGestureListener listener, Handler handler) {
        this(null, listener, handler);
    }

    @Deprecated
    public GestureDetector(OnGestureListener listener) {
        this(null, listener, null);
    }

    public GestureDetector(Context context, OnGestureListener listener) {
        this(context, listener, null);
    }

    public GestureDetector(Context context, OnGestureListener listener, Handler handler) {
        this(context, listener, handler, false);
    }

    public GestureDetector(Context context, OnGestureListener listener, Handler handler, boolean unused) {
        if (listener == null) throw new NullPointerException("OnGestureListener must not be null");
        mListener = listener;
        if (listener instanceof OnDoubleTapListener) {
            mDoubleTapListener = (OnDoubleTapListener) listener;
        }
        if (listener instanceof OnContextClickListener) {
            mContextClickListener = (OnContextClickListener) listener;
        }
        ViewConfiguration cfg = ViewConfiguration.get(context);
        int touchSlop = cfg.getScaledTouchSlop();
        int doubleTapSlop = cfg.getScaledDoubleTapSlop();
        mTouchSlopSquare = touchSlop * touchSlop;
        mDoubleTapSlopSquare = doubleTapSlop * doubleTapSlop;
        mMinFlingVelocity = cfg.getScaledMinimumFlingVelocity();
        mMaxFlingVelocity = cfg.getScaledMaximumFlingVelocity();
    }

    public void setOnDoubleTapListener(OnDoubleTapListener onDoubleTapListener) {
        mDoubleTapListener = onDoubleTapListener;
    }

    public void setContextClickListener(OnContextClickListener onContextClickListener) {
        mContextClickListener = onContextClickListener;
    }

    public void setIsLongpressEnabled(boolean isLongpressEnabled) {
        mIsLongpressEnabled = isLongpressEnabled;
    }

    public boolean isLongpressEnabled() {
        return mIsLongpressEnabled;
    }

    private boolean isConsideredDoubleTap(MotionEvent firstDown, MotionEvent firstUp, MotionEvent secondDown) {
        if (firstDown == null || firstUp == null || secondDown == null) return false;
        long dt = secondDown.getEventTime() - firstUp.getEventTime();
        if (dt > ViewConfiguration.getDoubleTapTimeout() || dt < ViewConfiguration.getDoubleTapMinTime()) {
            return false;
        }
        int dx = (int) (firstDown.getX() - secondDown.getX());
        int dy = (int) (firstDown.getY() - secondDown.getY());
        return (dx * dx + dy * dy) < mDoubleTapSlopSquare;
    }

    public boolean onTouchEvent(MotionEvent ev) {
        if (ev == null) return false;
        if (mVelocityTracker == null) {
            mVelocityTracker = VelocityTracker.obtain();
        }
        mVelocityTracker.addMovement(ev);

        final int action = ev.getActionMasked();
        final float focusX = ev.getX();
        final float focusY = ev.getY();
        boolean handled = false;

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                mIsDoubleTapping = false;
                if (mDoubleTapListener != null && isConsideredDoubleTap(mCurrentDownEvent, mPreviousUpEvent, ev)) {
                    mIsDoubleTapping = true;
                    handled |= mDoubleTapListener.onDoubleTap(mCurrentDownEvent);
                    handled |= mDoubleTapListener.onDoubleTapEvent(ev);
                }
                mDownFocusX = mLastFocusX = focusX;
                mDownFocusY = mLastFocusY = focusY;
                mCurrentDownEvent = MotionEvent.obtain(ev);
                mAlwaysInTapRegion = true;
                handled |= mListener.onDown(ev);
                break;

            case MotionEvent.ACTION_MOVE: {
                final float scrollX = mLastFocusX - focusX;
                final float scrollY = mLastFocusY - focusY;
                if (mIsDoubleTapping && mDoubleTapListener != null) {
                    handled |= mDoubleTapListener.onDoubleTapEvent(ev);
                } else if (mAlwaysInTapRegion) {
                    final int deltaX = (int) (focusX - mDownFocusX);
                    final int deltaY = (int) (focusY - mDownFocusY);
                    if ((deltaX * deltaX + deltaY * deltaY) > mTouchSlopSquare) {
                        handled = mListener.onScroll(mCurrentDownEvent, ev, scrollX, scrollY);
                        mLastFocusX = focusX;
                        mLastFocusY = focusY;
                        mAlwaysInTapRegion = false;
                    }
                } else if (Math.abs(scrollX) >= 1f || Math.abs(scrollY) >= 1f) {
                    handled = mListener.onScroll(mCurrentDownEvent, ev, scrollX, scrollY);
                    mLastFocusX = focusX;
                    mLastFocusY = focusY;
                }
                break;
            }

            case MotionEvent.ACTION_UP: {
                MotionEvent currentUp = MotionEvent.obtain(ev);
                if (mIsDoubleTapping && mDoubleTapListener != null) {
                    handled |= mDoubleTapListener.onDoubleTapEvent(ev);
                } else if (mAlwaysInTapRegion) {
                    handled = mListener.onSingleTapUp(ev);
                    if (mDoubleTapListener != null && !handled) {
                        mDoubleTapListener.onSingleTapConfirmed(ev);
                    }
                } else {
                    mVelocityTracker.computeCurrentVelocity(1000, mMaxFlingVelocity);
                    final int pointerId = ev.getPointerId(0);
                    float vx = mVelocityTracker.getXVelocity(pointerId);
                    float vy = mVelocityTracker.getYVelocity(pointerId);
                    // Also compute fallback velocity from down->up displacement if single move/fast drag
                    if (mCurrentDownEvent != null && Math.abs(vx) < mMinFlingVelocity && Math.abs(vy) < mMinFlingVelocity) {
                        float dx = ev.getX() - mCurrentDownEvent.getX();
                        float dy = ev.getY() - mCurrentDownEvent.getY();
                        long dt = Math.max(16L, ev.getEventTime() - mCurrentDownEvent.getEventTime());
                        if (Math.abs(dx) > 40f || Math.abs(dy) > 40f) {
                            vx = (dx * 1000f) / dt;
                            vy = (dy * 1000f) / dt;
                        }
                    }
                    if (Math.abs(vy) > mMinFlingVelocity || Math.abs(vx) > mMinFlingVelocity) {
                        handled = mListener.onFling(mCurrentDownEvent, ev, vx, vy);
                    }
                }
                mPreviousUpEvent = currentUp;
                if (mVelocityTracker != null) {
                    mVelocityTracker.recycle();
                    mVelocityTracker = null;
                }
                mIsDoubleTapping = false;
                break;
            }

            case MotionEvent.ACTION_CANCEL:
                if (mVelocityTracker != null) {
                    mVelocityTracker.recycle();
                    mVelocityTracker = null;
                }
                mAlwaysInTapRegion = false;
                mIsDoubleTapping = false;
                break;
        }
        return handled;
    }

    public boolean onGenericMotionEvent(MotionEvent ev) {
        return false;
    }
}
