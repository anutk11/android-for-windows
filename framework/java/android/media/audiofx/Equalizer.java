package android.media.audiofx;

import java.util.StringTokenizer;

/**
 * Pure-Java 5-band android.media.audiofx.Equalizer with real band levels, center frequencies,
 * preset profiles, and Settings serialization.
 */
public class Equalizer extends AudioEffect {
    public static final int PARAM_NUM_BANDS = 0;
    public static final int PARAM_LEVEL_RANGE = 1;
    public static final int PARAM_BAND_LEVEL = 2;
    public static final int PARAM_CENTER_FREQ = 3;
    public static final int PARAM_BAND_FREQ_RANGE = 4;
    public static final int PARAM_GET_BAND = 5;
    public static final int PARAM_CURRENT_PRESET = 6;
    public static final int PARAM_GET_NUM_OF_PRESETS = 7;
    public static final int PARAM_GET_PRESET_NAME = 8;
    public static final int PARAM_STRING_SIZE_MAX = 32;

    public interface OnParameterChangeListener {
        void onParameterChange(Equalizer effect, int status, int param1, int param2, int value);
    }

    public static class Settings {
        public short curPreset;
        public short numBands = 0;
        public short[] bandLevels = null;

        public Settings() {}

        public Settings(String settings) {
            if (settings == null) throw new IllegalArgumentException("settings is null");
            StringTokenizer st = new StringTokenizer(settings, "=;");
            if (st.countTokens() < 5) throw new IllegalArgumentException("settings: " + settings);
            String key = st.nextToken();
            if (!"Equalizer".equals(key)) throw new IllegalArgumentException("invalid settings for Equalizer: " + key);
            try {
                if (!"curPreset".equals(st.nextToken())) throw new IllegalArgumentException("missing curPreset");
                curPreset = Short.parseShort(st.nextToken());
                if (!"numBands".equals(st.nextToken())) throw new IllegalArgumentException("missing numBands");
                numBands = Short.parseShort(st.nextToken());
                bandLevels = new short[numBands];
                for (int i = 0; i < numBands; i++) {
                    st.nextToken(); // bandNLevel
                    bandLevels[i] = Short.parseShort(st.nextToken());
                }
            } catch (Exception e) {
                throw new IllegalArgumentException("invalid Equalizer settings: " + settings, e);
            }
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append("Equalizer;curPreset=").append(curPreset).append(";numBands=").append(numBands);
            if (bandLevels != null) {
                for (int i = 0; i < numBands && i < bandLevels.length; i++) {
                    sb.append(";band").append(i + 1).append("Level=").append(bandLevels[i]);
                }
            }
            return sb.toString();
        }
    }

    private static final int[] CENTER_FREQS_MHZ = { 60000, 230000, 910000, 3600000, 14000000 };
    private static final int[][] BAND_RANGES_MHZ = {
        { 30000, 120000 },
        { 120001, 460000 },
        { 460001, 1800000 },
        { 1800001, 7000000 },
        { 7000001, 20000000 }
    };
    private static final String[] PRESET_NAMES = {
        "Normal", "Classical", "Dance", "Flat", "Folk",
        "Heavy Metal", "Hip Hop", "Jazz", "Pop", "Rock"
    };
    private static final short[][] PRESET_LEVELS = {
        { 300, 0, 0, 0, 300 },
        { 500, 300, -200, 400, 400 },
        { 600, 0, 200, 400, 100 },
        { 0, 0, 0, 0, 0 },
        { 300, 0, 0, 200, -100 },
        { 400, 100, 900, 300, 0 },
        { 500, 300, 0, 100, 300 },
        { 400, 200, -200, 200, 500 },
        { -100, 200, 500, 100, -200 },
        { 500, 300, -100, 300, 500 }
    };
    private static final short MIN_LEVEL_MB = -1500;
    private static final short MAX_LEVEL_MB = 1500;

    private final short[] mBandLevels = new short[CENTER_FREQS_MHZ.length];
    private short mCurPreset = 0;
    private OnParameterChangeListener mParamListener;

    public Equalizer(int priority, int audioSession)
            throws IllegalStateException, IllegalArgumentException, UnsupportedOperationException, RuntimeException {
        super(EFFECT_TYPE_EQUALIZER, "AFW Equalizer");
    }

    public short getNumberOfBands() {
        checkState();
        return (short) CENTER_FREQS_MHZ.length;
    }

    public short[] getBandLevelRange() {
        checkState();
        return new short[] { MIN_LEVEL_MB, MAX_LEVEL_MB };
    }

    public void setBandLevel(short band, short level) {
        checkState();
        if (band < 0 || band >= mBandLevels.length) {
            throw new IllegalArgumentException("band out of range: " + band);
        }
        short clamped = (short) Math.max(MIN_LEVEL_MB, Math.min(MAX_LEVEL_MB, level));
        mBandLevels[band] = clamped;
        mCurPreset = -1;
        if (mParamListener != null) {
            mParamListener.onParameterChange(this, SUCCESS, PARAM_BAND_LEVEL, band, clamped);
        }
    }

    public short getBandLevel(short band) {
        checkState();
        if (band < 0 || band >= mBandLevels.length) {
            throw new IllegalArgumentException("band out of range: " + band);
        }
        return mBandLevels[band];
    }

    public int getCenterFreq(short band) {
        checkState();
        if (band < 0 || band >= CENTER_FREQS_MHZ.length) {
            throw new IllegalArgumentException("band out of range: " + band);
        }
        return CENTER_FREQS_MHZ[band];
    }

    public int[] getBandFreqRange(short band) {
        checkState();
        if (band < 0 || band >= BAND_RANGES_MHZ.length) {
            throw new IllegalArgumentException("band out of range: " + band);
        }
        return BAND_RANGES_MHZ[band].clone();
    }

    public short getBand(int frequency) {
        checkState();
        for (int i = 0; i < BAND_RANGES_MHZ.length; i++) {
            if (frequency >= BAND_RANGES_MHZ[i][0] && frequency <= BAND_RANGES_MHZ[i][1]) {
                return (short) i;
            }
        }
        return frequency < BAND_RANGES_MHZ[0][0] ? (short) 0 : (short) (BAND_RANGES_MHZ.length - 1);
    }

    public short getCurrentPreset() {
        checkState();
        return mCurPreset;
    }

    public void usePreset(short preset) {
        checkState();
        if (preset < 0 || preset >= PRESET_LEVELS.length) {
            throw new IllegalArgumentException("preset out of range: " + preset);
        }
        mCurPreset = preset;
        System.arraycopy(PRESET_LEVELS[preset], 0, mBandLevels, 0, mBandLevels.length);
        if (mParamListener != null) {
            mParamListener.onParameterChange(this, SUCCESS, PARAM_CURRENT_PRESET, -1, preset);
        }
    }

    public short getNumberOfPresets() {
        checkState();
        return (short) PRESET_NAMES.length;
    }

    public String getPresetName(short preset) {
        if (preset >= 0 && preset < PRESET_NAMES.length) {
            return PRESET_NAMES[preset];
        }
        return "";
    }

    public void setParameterListener(OnParameterChangeListener listener) {
        mParamListener = listener;
    }

    public Settings getProperties() {
        checkState();
        Settings s = new Settings();
        s.curPreset = mCurPreset;
        s.numBands = (short) mBandLevels.length;
        s.bandLevels = mBandLevels.clone();
        return s;
    }

    public void setProperties(Settings settings) {
        checkState();
        if (settings == null || settings.numBands != mBandLevels.length) {
            throw new IllegalArgumentException("invalid Equalizer.Settings");
        }
        if (settings.curPreset >= 0 && settings.curPreset < PRESET_LEVELS.length) {
            usePreset(settings.curPreset);
        } else if (settings.bandLevels != null && settings.bandLevels.length == mBandLevels.length) {
            for (short i = 0; i < mBandLevels.length; i++) {
                setBandLevel(i, settings.bandLevels[i]);
            }
        }
    }
}
