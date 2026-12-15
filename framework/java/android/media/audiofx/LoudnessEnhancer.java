package android.media.audiofx;

/** Pure-Java android.media.audiofx.LoudnessEnhancer. */
public class LoudnessEnhancer extends AudioEffect {
    public static final int PARAM_TARGET_GAIN_MB = 0;

    private int mTargetGainmB = 0;

    public LoudnessEnhancer(int audioSession)
            throws IllegalStateException, IllegalArgumentException, UnsupportedOperationException, RuntimeException {
        super(EFFECT_TYPE_LOUDNESS_ENHANCER, "AFW LoudnessEnhancer");
    }

    public void setTargetGain(int gainmB) {
        checkState();
        mTargetGainmB = gainmB;
    }

    public float getTargetGain() {
        checkState();
        return (float) mTargetGainmB;
    }
}
