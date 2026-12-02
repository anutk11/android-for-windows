package android.view;

public final class MotionEvent {
    public static final int ACTION_MASK = 0xFF;
    public static final int ACTION_DOWN   = 0;
    public static final int ACTION_UP     = 1;
    public static final int ACTION_MOVE   = 2;
    public static final int ACTION_CANCEL = 3;
    public static final int ACTION_OUTSIDE = 4;
    public static final int ACTION_POINTER_DOWN = 5;
    public static final int ACTION_POINTER_UP = 6;
    public static final int ACTION_HOVER_MOVE = 7;
    public static final int ACTION_SCROLL = 8;
    public static final int ACTION_HOVER_ENTER = 9;
    public static final int ACTION_HOVER_EXIT = 10;
    public static final int ACTION_POINTER_INDEX_MASK = 0xFF00;
    public static final int ACTION_POINTER_INDEX_SHIFT = 8;

    public static final int AXIS_X = 0;
    public static final int AXIS_Y = 1;
    public static final int AXIS_VSCROLL = 9;
    public static final int AXIS_HSCROLL = 10;
    public static final int AXIS_SCROLL = 26;

    private final long mDownTime;
    private final long mEventTime;
    private int mAction;
    private float mX;
    private float mY;
    private final int mMetaState;
    private int mSource = 0x1002; // InputDevice.SOURCE_TOUCHSCREEN

    private MotionEvent(long downTime, long eventTime, int action, float x, float y, int metaState) {
        mDownTime = downTime; mEventTime = eventTime; mAction = action;
        mX = x; mY = y; mMetaState = metaState;
    }

    public static MotionEvent obtain(long downTime, long eventTime, int action, float x, float y, int metaState) {
        return new MotionEvent(downTime, eventTime, action, x, y, metaState);
    }

    public static MotionEvent obtain(long downTime, long eventTime, int action, float x, float y,
                                     float pressure, float size, int metaState, float xPrecision, float yPrecision,
                                     int deviceId, int edgeFlags) {
        return new MotionEvent(downTime, eventTime, action, x, y, metaState);
    }

    public static MotionEvent obtain(MotionEvent o) {
        return new MotionEvent(o.mDownTime, o.mEventTime, o.mAction, o.mX, o.mY, o.mMetaState);
    }

    public static MotionEvent obtainNoHistory(MotionEvent o) { return obtain(o); }

    public int getAction() { return mAction; }
    public void setAction(int action) { mAction = action; }
    public int getActionMasked() { return mAction & ACTION_MASK; }
    public int getActionIndex() { return (mAction & ACTION_POINTER_INDEX_MASK) >> ACTION_POINTER_INDEX_SHIFT; }
    public int getPointerCount() { return 1; }
    public int getPointerId(int pointerIndex) { return 0; }
    public int findPointerIndex(int pointerId) { return pointerId == 0 ? 0 : -1; }
    public float getX() { return mX; }
    public float getY() { return mY; }
    public float getX(int pointerIndex) { return mX; }
    public float getY(int pointerIndex) { return mY; }
    public float getRawX() { return mX; }
    public float getRawY() { return mY; }
    public float getAxisValue(int axis) {
        if (axis == AXIS_X) return mX;
        if (axis == AXIS_Y) return mY;
        return 0f;
    }
    public float getAxisValue(int axis, int pointerIndex) { return getAxisValue(axis); }
    public int getSource() { return mSource; }
    public void setSource(int source) { mSource = source; }
    public int getEdgeFlags() { return 0; }
    public long getDownTime() { return mDownTime; }
    public long getEventTime() { return mEventTime; }
    public int getMetaState() { return mMetaState; }
    public void offsetLocation(float dx, float dy) { mX += dx; mY += dy; }
    public void setLocation(float x, float y) { mX = x; mY = y; }
    public void recycle() {}
}
