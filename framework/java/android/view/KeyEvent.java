package android.view;

public class KeyEvent extends InputEvent {
    public static final int ACTION_DOWN = 0;
    public static final int ACTION_UP = 1;
    public static final int ACTION_MULTIPLE = 2;

    public static final int KEYCODE_UNKNOWN = 0;
    public static final int KEYCODE_BACK = 4;
    public static final int KEYCODE_DPAD_UP = 19;
    public static final int KEYCODE_DPAD_DOWN = 20;
    public static final int KEYCODE_DPAD_LEFT = 21;
    public static final int KEYCODE_DPAD_RIGHT = 22;
    public static final int KEYCODE_DPAD_CENTER = 23;
    public static final int KEYCODE_VOLUME_UP = 24;
    public static final int KEYCODE_VOLUME_DOWN = 25;
    public static final int KEYCODE_SPACE = 62;
    public static final int KEYCODE_ENTER = 66;
    public static final int KEYCODE_DEL = 67;
    public static final int KEYCODE_MENU = 82;
    public static final int KEYCODE_SEARCH = 84;
    public static final int KEYCODE_MEDIA_PLAY_PAUSE = 85;
    public static final int KEYCODE_MEDIA_STOP = 86;
    public static final int KEYCODE_MEDIA_NEXT = 87;
    public static final int KEYCODE_MEDIA_PREVIOUS = 88;
    public static final int KEYCODE_ESCAPE = 111;

    public static final int FLAG_CANCELED = 0x20;
    public static final int FLAG_TRACKING = 0x200;

    public interface Callback {
        boolean onKeyDown(int keyCode, KeyEvent event);
        boolean onKeyLongPress(int keyCode, KeyEvent event);
        boolean onKeyUp(int keyCode, KeyEvent event);
        boolean onKeyMultiple(int keyCode, int count, KeyEvent event);
    }

    public static class DispatcherState {
        public void reset() {}
        public void startTracking(KeyEvent event, Object target) {}
        public boolean isTracking(KeyEvent event) { return false; }
    }

    private final int mAction;
    private final int mKeyCode;
    private int mRepeatCount;
    private int mMetaState;
    private int mFlags;
    private long mDownTime;
    private long mEventTime;
    private int mSource = InputDevice.SOURCE_KEYBOARD;

    public KeyEvent(int action, int keyCode) {
        mAction = action;
        mKeyCode = keyCode;
        mDownTime = mEventTime = android.os.SystemClock.uptimeMillis();
    }

    public KeyEvent(long downTime, long eventTime, int action, int code, int repeat) {
        mDownTime = downTime; mEventTime = eventTime;
        mAction = action; mKeyCode = code; mRepeatCount = repeat;
    }

    public KeyEvent(long downTime, long eventTime, int action, int code, int repeat, int metaState) {
        mDownTime = downTime; mEventTime = eventTime;
        mAction = action; mKeyCode = code; mRepeatCount = repeat; mMetaState = metaState;
    }

    public int getAction() { return mAction; }
    public int getKeyCode() { return mKeyCode; }
    public int getRepeatCount() { return mRepeatCount; }
    public int getMetaState() { return mMetaState; }
    public int getModifiers() { return mMetaState; }
    public int getFlags() { return mFlags; }
    @Override public int getDeviceId() { return 0; }
    @Override public int getSource() { return mSource; }
    public void setSource(int source) { mSource = source; }
    public long getDownTime() { return mDownTime; }
    @Override public long getEventTime() { return mEventTime; }
    public boolean isSystem() { return false; }
    public boolean isCanceled() { return (mFlags & FLAG_CANCELED) != 0; }
    public boolean isTracking() { return (mFlags & FLAG_TRACKING) != 0; }
    public boolean isShiftPressed() { return false; }
    public boolean isAltPressed() { return false; }
    public boolean hasNoModifiers() { return mMetaState == 0; }
    public boolean hasModifiers(int modifiers) { return (mMetaState & modifiers) == modifiers; }
    public static boolean metaStateHasNoModifiers(int metaState) { return metaState == 0; }
    public static int normalizeMetaState(int metaState) { return metaState; }
    public static boolean isModifierKey(int keyCode) { return false; }

    public final boolean dispatch(Callback receiver) { return dispatch(receiver, null, null); }
    public final boolean dispatch(Callback receiver, DispatcherState state, Object target) {
        if (receiver == null) return false;
        if (mAction == ACTION_DOWN) return receiver.onKeyDown(mKeyCode, this);
        if (mAction == ACTION_UP) return receiver.onKeyUp(mKeyCode, this);
        if (mAction == ACTION_MULTIPLE) return receiver.onKeyMultiple(mKeyCode, mRepeatCount, this);
        return false;
    }
    @Override public void writeToParcel(android.os.Parcel out, int flags) {}
}
