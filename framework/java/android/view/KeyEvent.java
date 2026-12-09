package android.view;

public class KeyEvent extends InputEvent {
    public static final int ACTION_DOWN = 0;
    public static final int ACTION_UP = 1;
    public static final int ACTION_MULTIPLE = 2;

    public static final int KEYCODE_UNKNOWN = 0;
    public static final int KEYCODE_BACK = 4;
    public static final int KEYCODE_0 = 7;
    public static final int KEYCODE_9 = 16;
    public static final int KEYCODE_DPAD_UP = 19;
    public static final int KEYCODE_DPAD_DOWN = 20;
    public static final int KEYCODE_DPAD_LEFT = 21;
    public static final int KEYCODE_DPAD_RIGHT = 22;
    public static final int KEYCODE_DPAD_CENTER = 23;
    public static final int KEYCODE_VOLUME_UP = 24;
    public static final int KEYCODE_VOLUME_DOWN = 25;
    public static final int KEYCODE_A = 29;
    public static final int KEYCODE_Z = 54;
    public static final int KEYCODE_ALT_LEFT = 57;
    public static final int KEYCODE_ALT_RIGHT = 58;
    public static final int KEYCODE_SHIFT_LEFT = 59;
    public static final int KEYCODE_SHIFT_RIGHT = 60;
    public static final int KEYCODE_TAB = 61;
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
    public static final int KEYCODE_FORWARD_DEL = 112;
    public static final int KEYCODE_CTRL_LEFT = 113;
    public static final int KEYCODE_CTRL_RIGHT = 114;
    public static final int KEYCODE_META_LEFT = 117;
    public static final int KEYCODE_META_RIGHT = 118;

    public static final int META_SHIFT_ON = 0x1;
    public static final int META_ALT_ON = 0x2;
    public static final int META_SYM_ON = 0x4;
    public static final int META_FUNCTION_ON = 0x8;
    public static final int META_ALT_LEFT_ON = 0x10;
    public static final int META_ALT_RIGHT_ON = 0x20;
    public static final int META_SHIFT_LEFT_ON = 0x40;
    public static final int META_SHIFT_RIGHT_ON = 0x80;
    public static final int META_CTRL_ON = 0x1000;
    public static final int META_CTRL_LEFT_ON = 0x2000;
    public static final int META_CTRL_RIGHT_ON = 0x4000;
    public static final int META_META_ON = 0x10000;
    public static final int META_META_LEFT_ON = 0x20000;
    public static final int META_META_RIGHT_ON = 0x40000;
    public static final int META_CAPS_LOCK_ON = 0x100000;
    public static final int META_NUM_LOCK_ON = 0x200000;
    public static final int META_SCROLL_LOCK_ON = 0x400000;

    public static final int FLAG_CANCELED = 0x20;
    public static final int FLAG_LONG_PRESS = 0x80;
    public static final int FLAG_TRACKING = 0x200;
    public static final int FLAG_START_TRACKING = 0x40000000;

    public interface Callback {
        boolean onKeyDown(int keyCode, KeyEvent event);
        boolean onKeyLongPress(int keyCode, KeyEvent event);
        boolean onKeyUp(int keyCode, KeyEvent event);
        boolean onKeyMultiple(int keyCode, int count, KeyEvent event);
    }

    public static class DispatcherState {
        public void reset() {}
        public void reset(Object target) {}
        public void startTracking(KeyEvent event, Object target) {}
        public boolean isTracking(KeyEvent event) { return false; }
        public void performedLongPress(KeyEvent event) {}
        public void handleUpEvent(KeyEvent event) {}
    }

    private int mAction;
    private int mKeyCode;
    private int mRepeatCount;
    private int mMetaState;
    private int mDeviceId;
    private int mScanCode;
    private int mFlags;
    private long mDownTime;
    private long mEventTime;
    private int mSource = InputDevice.SOURCE_KEYBOARD;
    private String mCharacters;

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

    public KeyEvent(long downTime, long eventTime, int action, int code, int repeat,
                    int metaState, int deviceId, int scancode) {
        this(downTime, eventTime, action, code, repeat, metaState);
        mDeviceId = deviceId; mScanCode = scancode;
    }

    public KeyEvent(long downTime, long eventTime, int action, int code, int repeat,
                    int metaState, int deviceId, int scancode, int flags) {
        this(downTime, eventTime, action, code, repeat, metaState, deviceId, scancode);
        mFlags = flags;
    }

    public KeyEvent(long downTime, long eventTime, int action, int code, int repeat,
                    int metaState, int deviceId, int scancode, int flags, int source) {
        this(downTime, eventTime, action, code, repeat, metaState, deviceId, scancode, flags);
        mSource = source;
    }

    public KeyEvent(long time, String characters, int deviceId, int flags) {
        mDownTime = mEventTime = time;
        mCharacters = characters;
        mAction = ACTION_MULTIPLE;
        mKeyCode = KEYCODE_UNKNOWN;
        mDeviceId = deviceId;
        mFlags = flags;
    }

    public KeyEvent(KeyEvent origEvent) {
        if (origEvent != null) {
            mDownTime = origEvent.mDownTime; mEventTime = origEvent.mEventTime;
            mAction = origEvent.mAction; mKeyCode = origEvent.mKeyCode;
            mRepeatCount = origEvent.mRepeatCount; mMetaState = origEvent.mMetaState;
            mDeviceId = origEvent.mDeviceId; mScanCode = origEvent.mScanCode;
            mFlags = origEvent.mFlags; mSource = origEvent.mSource;
            mCharacters = origEvent.mCharacters;
        }
    }

    public KeyEvent(KeyEvent origEvent, long eventTime, int newRepeat) {
        this(origEvent);
        mEventTime = eventTime;
        mRepeatCount = newRepeat;
    }

    public static int getMaxKeyCode() { return 316; }
    public static int getDeadChar(int accent, int c) { return 0; }
    public static KeyEvent changeTimeRepeat(KeyEvent event, long eventTime, int newRepeat) {
        return new KeyEvent(event, eventTime, newRepeat);
    }
    public static KeyEvent changeTimeRepeat(KeyEvent event, long eventTime, int newRepeat, int newFlags) {
        KeyEvent e = new KeyEvent(event, eventTime, newRepeat);
        e.mFlags = newFlags;
        return e;
    }
    public static KeyEvent changeAction(KeyEvent event, int action) {
        KeyEvent e = new KeyEvent(event);
        e.mAction = action;
        return e;
    }
    public static KeyEvent changeFlags(KeyEvent event, int flags) {
        KeyEvent e = new KeyEvent(event);
        e.mFlags = flags;
        return e;
    }

    public final int getAction() { return mAction; }
    public final int getKeyCode() { return mKeyCode; }
    public final int getRepeatCount() { return mRepeatCount; }
    public final int getMetaState() { return mMetaState; }
    public final int getModifiers() { return mMetaState & getModifierMetaStateMask(); }
    public final int getFlags() { return mFlags; }
    public final int getScanCode() { return mScanCode; }
    public final String getCharacters() { return mCharacters; }
    @Override public final int getDeviceId() { return mDeviceId; }
    @Override public final int getSource() { return mSource; }
    public final void setSource(int source) { mSource = source; }
    public final long getDownTime() { return mDownTime; }
    @Override public final long getEventTime() { return mEventTime; }
    public final boolean isSystem() { return false; }
    public final boolean isCanceled() { return (mFlags & FLAG_CANCELED) != 0; }
    public final void startTracking() { mFlags |= FLAG_START_TRACKING; }
    public final boolean isTracking() { return (mFlags & FLAG_TRACKING) != 0; }
    public final boolean isLongPress() { return (mFlags & FLAG_LONG_PRESS) != 0; }

    public final boolean isShiftPressed() { return (mMetaState & META_SHIFT_ON) != 0; }
    public final boolean isAltPressed() { return (mMetaState & META_ALT_ON) != 0; }
    public final boolean isSymPressed() { return (mMetaState & META_SYM_ON) != 0; }
    public final boolean isCtrlPressed() { return (mMetaState & META_CTRL_ON) != 0; }
    public final boolean isMetaPressed() { return (mMetaState & META_META_ON) != 0; }
    public final boolean isFunctionPressed() { return (mMetaState & META_FUNCTION_ON) != 0; }
    public final boolean isCapsLockOn() { return (mMetaState & META_CAPS_LOCK_ON) != 0; }
    public final boolean isNumLockOn() { return (mMetaState & META_NUM_LOCK_ON) != 0; }
    public final boolean isScrollLockOn() { return (mMetaState & META_SCROLL_LOCK_ON) != 0; }

    public static int getModifierMetaStateMask() {
        return META_SHIFT_ON | META_ALT_ON | META_CTRL_ON | META_META_ON
             | META_SYM_ON | META_FUNCTION_ON
             | META_SHIFT_LEFT_ON | META_SHIFT_RIGHT_ON
             | META_ALT_LEFT_ON | META_ALT_RIGHT_ON
             | META_CTRL_LEFT_ON | META_CTRL_RIGHT_ON
             | META_META_LEFT_ON | META_META_RIGHT_ON;
    }

    public static boolean isModifierKey(int keyCode) {
        return keyCode == KEYCODE_SHIFT_LEFT || keyCode == KEYCODE_SHIFT_RIGHT
            || keyCode == KEYCODE_ALT_LEFT || keyCode == KEYCODE_ALT_RIGHT
            || keyCode == KEYCODE_CTRL_LEFT || keyCode == KEYCODE_CTRL_RIGHT
            || keyCode == KEYCODE_META_LEFT || keyCode == KEYCODE_META_RIGHT;
    }

    public static int normalizeMetaState(int metaState) { return metaState; }
    public static boolean metaStateHasNoModifiers(int metaState) {
        return (metaState & getModifierMetaStateMask()) == 0;
    }
    public static boolean metaStateHasModifiers(int metaState, int modifiers) {
        return (metaState & modifiers) == modifiers;
    }
    public final boolean hasNoModifiers() { return metaStateHasNoModifiers(mMetaState); }
    public final boolean hasModifiers(int modifiers) { return metaStateHasModifiers(mMetaState, modifiers); }
    public static final boolean isGamepadButton(int keyCode) { return false; }
    public static final boolean isMediaSessionKey(int keyCode) {
        return keyCode >= KEYCODE_MEDIA_PLAY_PAUSE && keyCode <= KEYCODE_MEDIA_PREVIOUS;
    }

    public int getUnicodeChar() { return getUnicodeChar(mMetaState); }
    public int getUnicodeChar(int metaState) {
        if (mKeyCode >= KEYCODE_A && mKeyCode <= KEYCODE_Z) {
            boolean upper = ((metaState & (META_SHIFT_ON | META_CAPS_LOCK_ON)) != 0);
            return (upper ? 'A' : 'a') + (mKeyCode - KEYCODE_A);
        }
        if (mKeyCode >= KEYCODE_0 && mKeyCode <= KEYCODE_9) {
            return '0' + (mKeyCode - KEYCODE_0);
        }
        if (mKeyCode == KEYCODE_SPACE) return ' ';
        if (mKeyCode == KEYCODE_ENTER) return '\n';
        if (mKeyCode == KEYCODE_TAB) return '\t';
        return 0;
    }

    public char getDisplayLabel() {
        int u = getUnicodeChar(META_SHIFT_ON);
        return u > 0 ? (char) u : 0;
    }

    public char getNumber() {
        if (mKeyCode >= KEYCODE_0 && mKeyCode <= KEYCODE_9) return (char) ('0' + (mKeyCode - KEYCODE_0));
        return 0;
    }

    public boolean isPrintingKey() {
        int u = getUnicodeChar();
        return u >= 32;
    }

    public char getMatch(char[] chars) { return getMatch(chars, 0); }
    public char getMatch(char[] chars, int metaState) {
        if (chars == null) return 0;
        int u = getUnicodeChar(metaState);
        for (int i = 0; i < chars.length; i++) {
            if (chars[i] == u) return chars[i];
        }
        return 0;
    }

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
