package android.view;

import android.os.Parcel;
import android.os.Parcelable;

public class KeyCharacterMap implements Parcelable {
    public static final int VIRTUAL_KEYBOARD = -1;
    public static final int BUILT_IN_KEYBOARD = 0;

    public static final int NUMERIC = 1;
    public static final int PREDICTIVE = 2;
    public static final int ALPHA = 3;
    public static final int FULL = 4;
    public static final int SPECIAL_FUNCTION = 5;

    public static final int MODIFIER_BEHAVIOR_CHORDED = 0;
    public static final int MODIFIER_BEHAVIOR_CHORDED_OR_TOGGLED = 1;

    public static final int COMBINING_ACCENT = 0x80000000;
    public static final int COMBINING_ACCENT_MASK = 0x7FFFFFFF;
    public static final char HEX_INPUT = '\uEF00';
    public static final char PICKER_DIALOG_INPUT = '\uEF01';

    public static class UnavailableException extends RuntimeException {
        public UnavailableException(String msg) { super(msg); }
    }

    public static class KeyData {
        public static final int META_LENGTH = 4;
        public char displayLabel;
        public char number;
        public char[] meta = new char[META_LENGTH];
    }

    private static final KeyCharacterMap sDefault = new KeyCharacterMap();

    private KeyCharacterMap() {}

    public static KeyCharacterMap load(int deviceId) {
        return sDefault;
    }

    public int get(int keyCode, int metaState) { return 0; }
    public char getNumber(int keyCode) { return 0; }
    public char getMatch(int keyCode, char[] chars) { return 0; }
    public char getMatch(int keyCode, char[] chars, int metaState) { return 0; }
    public char getDisplayLabel(int keyCode) { return 0; }
    public static int getDeadChar(int accent, int c) { return 0; }
    public boolean getKeyData(int keyCode, KeyData results) { return false; }
    public KeyEvent[] getEvents(char[] chars) { return new KeyEvent[0]; }
    public boolean isPrintingKey(int keyCode) { return false; }
    public int getKeyboardType() { return FULL; }
    public int getModifierBehavior() { return MODIFIER_BEHAVIOR_CHORDED; }
    public static boolean deviceHasKey(int keyCode) { return false; }
    public static boolean[] deviceHasKeys(int[] keyCodes) {
        return new boolean[keyCodes != null ? keyCodes.length : 0];
    }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel out, int flags) {}

    public static final Creator<KeyCharacterMap> CREATOR = new Creator<KeyCharacterMap>() {
        @Override public KeyCharacterMap createFromParcel(Parcel in) { return sDefault; }
        @Override public KeyCharacterMap[] newArray(int size) { return new KeyCharacterMap[size]; }
    };
}
