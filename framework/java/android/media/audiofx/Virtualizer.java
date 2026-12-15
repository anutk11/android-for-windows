package android.media.audiofx;

/** Pure-Java android.media.audiofx.Virtualizer. */
public class Virtualizer extends AudioEffect {
    public static final int PARAM_STRENGTH_SUPPORTED = 0;
    public static final int PARAM_STRENGTH = 1;
    public static final int VIRTUALIZATION_MODE_OFF = 0;
    public static final int VIRTUALIZATION_MODE_AUTO = 1;
    public static final int VIRTUALIZATION_MODE_BINAURAL = 2;
    public static final int VIRTUALIZATION_MODE_TRANSAURAL = 3;

    public interface OnParameterChangeListener {
        void onParameterChange(Virtualizer effect, int status, int param, short value);
    }

    public static class Settings {
        public short strength;
        public Settings() {}
        public Settings(String settings) {
            if (settings != null && settings.contains("strength=")) {
                String tail = settings.substring(settings.indexOf("strength=") + 9);
                int semi = tail.indexOf(';');
                strength = Short.parseShort(semi >= 0 ? tail.substring(0, semi) : tail);
            }
        }
        @Override public String toString() { return "Virtualizer;strength=" + strength; }
    }

    private short mStrength = 0;
    private int mMode = VIRTUALIZATION_MODE_AUTO;
    private OnParameterChangeListener mListener;

    public Virtualizer(int priority, int audioSession)
            throws IllegalStateException, IllegalArgumentException, UnsupportedOperationException, RuntimeException {
        super(EFFECT_TYPE_VIRTUALIZER, "AFW Virtualizer");
    }

    public boolean getStrengthSupported() { return true; }
    public void setStrength(short strength) {
        checkState();
        mStrength = (short) Math.max(0, Math.min(1000, strength));
        if (mListener != null) mListener.onParameterChange(this, SUCCESS, PARAM_STRENGTH, mStrength);
    }
    public short getRoundedStrength() { checkState(); return mStrength; }
    public boolean canVirtualize(int inputChannelMask, int virtualizationMode) { checkState(); return true; }
    public boolean getSpeakerAngles(int inputChannelMask, int virtualizationMode, int[] angles) { checkState(); return false; }
    public boolean forceVirtualizationMode(int virtualizationMode) { checkState(); mMode = virtualizationMode; return true; }
    public int getVirtualizationMode() { checkState(); return mMode; }
    public void setParameterListener(OnParameterChangeListener listener) { mListener = listener; }
    public Settings getProperties() { checkState(); Settings s = new Settings(); s.strength = mStrength; return s; }
    public void setProperties(Settings settings) {
        checkState();
        if (settings != null) setStrength(settings.strength);
    }
}
