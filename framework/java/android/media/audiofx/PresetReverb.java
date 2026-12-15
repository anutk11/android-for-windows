package android.media.audiofx;

/** Pure-Java android.media.audiofx.PresetReverb. */
public class PresetReverb extends AudioEffect {
    public static final int PARAM_PRESET = 0;
    public static final short PRESET_NONE = 0;
    public static final short PRESET_SMALLROOM = 1;
    public static final short PRESET_MEDIUMROOM = 2;
    public static final short PRESET_LARGEROOM = 3;
    public static final short PRESET_MEDIUMHALL = 4;
    public static final short PRESET_LARGEHALL = 5;
    public static final short PRESET_PLATE = 6;

    public interface OnParameterChangeListener {
        void onParameterChange(PresetReverb effect, int status, int param, short value);
    }

    public static class Settings {
        public short preset;
        public Settings() {}
        public Settings(String settings) {
            if (settings != null && settings.contains("preset=")) {
                String tail = settings.substring(settings.indexOf("preset=") + 7);
                int semi = tail.indexOf(';');
                preset = Short.parseShort(semi >= 0 ? tail.substring(0, semi) : tail);
            }
        }
        @Override public String toString() { return "PresetReverb;preset=" + preset; }
    }

    private short mPreset = PRESET_NONE;
    private OnParameterChangeListener mListener;

    public PresetReverb(int priority, int audioSession)
            throws IllegalArgumentException, UnsupportedOperationException, RuntimeException {
        super(EFFECT_TYPE_PRESET_REVERB, "AFW PresetReverb");
    }

    public void setPreset(short preset) {
        checkState();
        mPreset = preset;
        if (mListener != null) mListener.onParameterChange(this, SUCCESS, PARAM_PRESET, mPreset);
    }
    public short getPreset() { checkState(); return mPreset; }
    public void setParameterListener(OnParameterChangeListener listener) { mListener = listener; }
    public Settings getProperties() { checkState(); Settings s = new Settings(); s.preset = mPreset; return s; }
    public void setProperties(Settings settings) {
        checkState();
        if (settings != null) setPreset(settings.preset);
    }
}
