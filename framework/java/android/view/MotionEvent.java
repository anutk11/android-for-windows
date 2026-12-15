package android.view;

public final class MotionEvent extends InputEvent {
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
    public static final int AXIS_PRESSURE = 2;
    public static final int AXIS_SIZE = 3;
    public static final int AXIS_ORIENTATION = 8;
    public static final int AXIS_VSCROLL = 9;
    public static final int AXIS_HSCROLL = 10;
    public static final int AXIS_SCROLL = 26;

    public static final int ACTION_BUTTON_PRESS = 11;
    public static final int ACTION_BUTTON_RELEASE = 12;

    public static final int TOOL_TYPE_UNKNOWN = 0;
    public static final int TOOL_TYPE_FINGER = 1;
    public static final int TOOL_TYPE_STYLUS = 2;
    public static final int TOOL_TYPE_MOUSE = 3;
    public static final int TOOL_TYPE_ERASER = 4;

    public static final int BUTTON_PRIMARY = 1 << 0;
    public static final int BUTTON_SECONDARY = 1 << 1;
    public static final int BUTTON_TERTIARY = 1 << 2;
    public static final int BUTTON_BACK = 1 << 3;
    public static final int BUTTON_FORWARD = 1 << 4;

    public static final int CLASSIFICATION_NONE = 0;
    public static final int CLASSIFICATION_AMBIGUOUS_GESTURE = 1;
    public static final int CLASSIFICATION_DEEP_PRESS = 2;

    public static final class PointerCoords {
        public float x, y, pressure = 1f, size = 1f, touchMajor, touchMinor, toolMajor, toolMinor, orientation;
        public PointerCoords() {}
        public PointerCoords(PointerCoords other) { if (other != null) copyFrom(other); }
        public void clear() { x = y = touchMajor = touchMinor = toolMajor = toolMinor = orientation = 0f; pressure = size = 1f; }
        public void copyFrom(PointerCoords o) {
            x = o.x; y = o.y; pressure = o.pressure; size = o.size;
            touchMajor = o.touchMajor; touchMinor = o.touchMinor;
            toolMajor = o.toolMajor; toolMinor = o.toolMinor; orientation = o.orientation;
        }
        public float getAxisValue(int axis) {
            if (axis == AXIS_X) return x;
            if (axis == AXIS_Y) return y;
            if (axis == AXIS_PRESSURE) return pressure;
            if (axis == AXIS_SIZE) return size;
            if (axis == AXIS_ORIENTATION) return orientation;
            return 0f;
        }
        public void setAxisValue(int axis, float value) {
            if (axis == AXIS_X) x = value;
            else if (axis == AXIS_Y) y = value;
            else if (axis == AXIS_PRESSURE) pressure = value;
            else if (axis == AXIS_SIZE) size = value;
            else if (axis == AXIS_ORIENTATION) orientation = value;
        }
    }

    public static final class PointerProperties {
        public int id;
        public int toolType = TOOL_TYPE_FINGER;
        public PointerProperties() {}
        public PointerProperties(PointerProperties other) { if (other != null) copyFrom(other); }
        public void clear() { id = 0; toolType = TOOL_TYPE_FINGER; }
        public void copyFrom(PointerProperties o) { id = o.id; toolType = o.toolType; }
    }

    private final long mDownTime;
    private final long mEventTime;
    private int mAction;
    private float mX;
    private float mY;
    private float mRawX;
    private float mRawY;
    private final int mMetaState;
    private int mSource = InputDevice.SOURCE_TOUCHSCREEN;

    private MotionEvent(long downTime, long eventTime, int action, float x, float y, float rawX, float rawY, int metaState) {
        mDownTime = downTime; mEventTime = eventTime; mAction = action;
        mX = x; mY = y; mRawX = rawX; mRawY = rawY; mMetaState = metaState;
    }

    public static MotionEvent obtain(long downTime, long eventTime, int action, float x, float y, int metaState) {
        return new MotionEvent(downTime, eventTime, action, x, y, x, y, metaState);
    }

    public static MotionEvent obtain(long downTime, long eventTime, int action, float x, float y,
                                     float pressure, float size, int metaState, float xPrecision, float yPrecision,
                                     int deviceId, int edgeFlags) {
        return new MotionEvent(downTime, eventTime, action, x, y, x, y, metaState);
    }

    public static MotionEvent obtain(MotionEvent o) {
        MotionEvent m = new MotionEvent(o.mDownTime, o.mEventTime, o.mAction, o.mX, o.mY, o.mRawX, o.mRawY, o.mMetaState);
        m.mSource = o.mSource;
        return m;
    }

    public static MotionEvent obtainNoHistory(MotionEvent o) { return obtain(o); }

    public int getAction() { return mAction; }
    public void setAction(int action) { mAction = action; }
    public int getActionMasked() { return mAction & ACTION_MASK; }
    public int getActionIndex() { return (mAction & ACTION_POINTER_INDEX_MASK) >> ACTION_POINTER_INDEX_SHIFT; }
    public int getPointerCount() { return 1; }
    public int getPointerId(int pointerIndex) { return 0; }
    public int findPointerIndex(int pointerId) { return pointerId == 0 ? 0 : -1; }
    public int getToolType(int pointerIndex) { return TOOL_TYPE_FINGER; }
    public int getButtonState() { return 0; }
    public int getActionButton() { return 0; }
    public boolean isButtonPressed(int button) { return false; }
    public int getFlags() { return 0; }
    @Override public int getDeviceId() { return 0; }
    public int getClassification() { return CLASSIFICATION_NONE; }
    @Override public boolean isFromSource(int source) { return (mSource & source) == source; }
    public float getX() { return mX; }
    public float getY() { return mY; }
    public float getX(int pointerIndex) { return mX; }
    public float getY(int pointerIndex) { return mY; }
    public float getRawX() { return mRawX; }
    public float getRawY() { return mRawY; }
    public float getRawX(int pointerIndex) { return mRawX; }
    public float getRawY(int pointerIndex) { return mRawY; }
    public float getPressure() { return 1.0f; }
    public float getPressure(int pointerIndex) { return 1.0f; }
    public float getSize() { return 1.0f; }
    public float getSize(int pointerIndex) { return 1.0f; }
    public float getOrientation() { return 0.0f; }
    public float getOrientation(int pointerIndex) { return 0.0f; }
    public float getTouchMajor() { return 0.0f; }
    public float getTouchMajor(int pointerIndex) { return 0.0f; }
    public float getTouchMinor() { return 0.0f; }
    public float getTouchMinor(int pointerIndex) { return 0.0f; }
    public float getToolMajor() { return 0.0f; }
    public float getToolMajor(int pointerIndex) { return 0.0f; }
    public float getToolMinor() { return 0.0f; }
    public float getToolMinor(int pointerIndex) { return 0.0f; }
    public float getXPrecision() { return 1.0f; }
    public float getYPrecision() { return 1.0f; }
    public int getHistorySize() { return 0; }
    public long getHistoricalEventTime(int pos) { return mEventTime; }
    public float getHistoricalX(int pos) { return mX; }
    public float getHistoricalY(int pos) { return mY; }
    public float getHistoricalX(int pointerIndex, int pos) { return mX; }
    public float getHistoricalY(int pointerIndex, int pos) { return mY; }
    public float getHistoricalPressure(int pointerIndex, int pos) { return 1.0f; }
    public float getHistoricalAxisValue(int axis, int pointerIndex, int pos) { return getAxisValue(axis, pointerIndex); }
    public void getPointerCoords(int pointerIndex, PointerCoords outPointerCoords) {
        if (outPointerCoords != null) {
            outPointerCoords.clear();
            outPointerCoords.x = mX;
            outPointerCoords.y = mY;
        }
    }
    public void getPointerProperties(int pointerIndex, PointerProperties outPointerProperties) {
        if (outPointerProperties != null) {
            outPointerProperties.id = 0;
            outPointerProperties.toolType = TOOL_TYPE_FINGER;
        }
    }
    public float getAxisValue(int axis) {
        if (axis == AXIS_X) return mX;
        if (axis == AXIS_Y) return mY;
        if (axis == AXIS_PRESSURE) return 1.0f;
        if (axis == AXIS_SIZE) return 1.0f;
        return 0f;
    }
    public float getAxisValue(int axis, int pointerIndex) { return getAxisValue(axis); }
    @Override public int getSource() { return mSource; }
    public void setSource(int source) { mSource = source; }
    public int getEdgeFlags() { return 0; }
    public long getDownTime() { return mDownTime; }
    @Override public long getEventTime() { return mEventTime; }
    public int getMetaState() { return mMetaState; }
    public void offsetLocation(float dx, float dy) { mX += dx; mY += dy; }
    public void setLocation(float x, float y) { mX = x; mY = y; }
    public void transform(android.graphics.Matrix matrix) {}
    public void recycle() {}
    @Override public void writeToParcel(android.os.Parcel out, int flags) {}
}
