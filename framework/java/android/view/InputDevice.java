package android.view;

import android.os.Parcel;
import android.os.Parcelable;
import java.util.Collections;
import java.util.List;

/** Clean-room android.view.InputDevice for touch, mouse, and keyboard input queries. */
public final class InputDevice implements Parcelable {
    public static final int SOURCE_UNKNOWN = 0x00000000;
    public static final int SOURCE_CLASS_MASK = 0x000000ff;
    public static final int SOURCE_CLASS_NONE = 0x00000000;
    public static final int SOURCE_CLASS_BUTTON = 0x00000001;
    public static final int SOURCE_CLASS_POINTER = 0x00000002;
    public static final int SOURCE_CLASS_TRACKBALL = 0x00000004;
    public static final int SOURCE_CLASS_POSITION = 0x00000008;
    public static final int SOURCE_CLASS_JOYSTICK = 0x00000010;

    public static final int SOURCE_KEYBOARD = 0x00000100 | SOURCE_CLASS_BUTTON;
    public static final int SOURCE_DPAD = 0x00000200 | SOURCE_CLASS_BUTTON;
    public static final int SOURCE_GAMEPAD = 0x00000400 | SOURCE_CLASS_BUTTON;
    public static final int SOURCE_TOUCHSCREEN = 0x00001000 | SOURCE_CLASS_POINTER;
    public static final int SOURCE_MOUSE = 0x00002000 | SOURCE_CLASS_POINTER;
    public static final int SOURCE_STYLUS = 0x00004000 | SOURCE_CLASS_POINTER;
    public static final int SOURCE_TRACKBALL = 0x00010000 | SOURCE_CLASS_TRACKBALL;
    public static final int SOURCE_TOUCHPAD = 0x00100000 | SOURCE_CLASS_POSITION;
    public static final int SOURCE_JOYSTICK = 0x01000000 | SOURCE_CLASS_JOYSTICK;
    public static final int SOURCE_ROTARY_ENCODER = 0x00400000 | SOURCE_CLASS_NONE;
    public static final int SOURCE_ANY = 0xffffff00;

    public static final int KEYBOARD_TYPE_NONE = 0;
    public static final int KEYBOARD_TYPE_NON_ALPHABETIC = 1;
    public static final int KEYBOARD_TYPE_ALPHABETIC = 2;

    public static final class MotionRange {
        private final int mAxis;
        private final int mSource;
        private final float mMin;
        private final float mMax;
        private final float mFlat;
        private final float mFuzz;
        private final float mResolution;

        MotionRange(int axis, int source, float min, float max, float flat, float fuzz, float res) {
            mAxis = axis; mSource = source; mMin = min; mMax = max;
            mFlat = flat; mFuzz = fuzz; mResolution = res;
        }

        public int getAxis() { return mAxis; }
        public int getSource() { return mSource; }
        public boolean isFromSource(int source) { return (mSource & source) == source; }
        public float getMin() { return mMin; }
        public float getMax() { return mMax; }
        public float getRange() { return mMax - mMin; }
        public float getFlat() { return mFlat; }
        public float getFuzz() { return mFuzz; }
        public float getResolution() { return mResolution; }
    }

    private static final InputDevice sTouchDevice = new InputDevice(0, "afw-touchscreen",
            SOURCE_TOUCHSCREEN | SOURCE_MOUSE | SOURCE_KEYBOARD);

    private final int mId;
    private final String mName;
    private final int mSources;

    private InputDevice(int id, String name, int sources) {
        mId = id; mName = name; mSources = sources;
    }

    public static InputDevice getDevice(int id) { return sTouchDevice; }
    public static int[] getDeviceIds() { return new int[] { 0 }; }

    public int getId() { return mId; }
    public int getControllerNumber() { return 0; }
    public int getVendorId() { return 0; }
    public int getProductId() { return 0; }
    public String getDescriptor() { return mName; }
    public boolean isVirtual() { return false; }
    public boolean isExternal() { return false; }
    public String getName() { return mName; }
    public int getSources() { return mSources; }
    public boolean supportsSource(int source) { return (mSources & source) == source; }
    public int getKeyboardType() { return KEYBOARD_TYPE_ALPHABETIC; }
    public KeyCharacterMap getKeyCharacterMap() { return KeyCharacterMap.load(mId); }
    public boolean[] hasKeys(int... keys) {
        boolean[] res = new boolean[keys != null ? keys.length : 0];
        for (int i = 0; i < res.length; i++) res[i] = true;
        return res;
    }
    public MotionRange getMotionRange(int axis) {
        return getMotionRange(axis, SOURCE_TOUCHSCREEN);
    }
    public MotionRange getMotionRange(int axis, int source) {
        if (axis == MotionEvent.AXIS_X) return new MotionRange(axis, source, 0f, 1920f, 0f, 0f, 1f);
        if (axis == MotionEvent.AXIS_Y) return new MotionRange(axis, source, 0f, 1920f, 0f, 0f, 1f);
        if (axis == MotionEvent.AXIS_PRESSURE) return new MotionRange(axis, source, 0f, 1f, 0f, 0f, 0.01f);
        return null;
    }
    public List<MotionRange> getMotionRanges() { return Collections.emptyList(); }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel out, int flags) {}
    public static final Creator<InputDevice> CREATOR = new Creator<InputDevice>() {
        @Override public InputDevice createFromParcel(Parcel in) { return sTouchDevice; }
        @Override public InputDevice[] newArray(int size) { return new InputDevice[size]; }
    };
}
