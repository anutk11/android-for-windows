package android.content.res;

public class ColorStateList {
    private final int[][] mStateSpecs;
    private final int[] mColors;
    private final int mDefaultColor;

    public ColorStateList(int[][] states, int[] colors) {
        mStateSpecs = states != null ? states : new int[0][];
        mColors = colors != null ? colors : new int[0];
        int def = mColors.length > 0 ? mColors[0] : 0;
        for (int i = 0; i < mStateSpecs.length && i < mColors.length; i++) {
            if (mStateSpecs[i] == null || mStateSpecs[i].length == 0) {
                def = mColors[i];
                break;
            }
        }
        mDefaultColor = def;
    }

    public static ColorStateList valueOf(int color) {
        return new ColorStateList(new int[][] { new int[0] }, new int[] { color });
    }

    public int getDefaultColor() { return mDefaultColor; }

    public boolean isStateful() {
        return mStateSpecs.length > 1 || (mStateSpecs.length == 1 && mStateSpecs[0].length > 0);
    }

    public int getColorForState(int[] stateSet, int defaultColor) {
        for (int i = 0; i < mStateSpecs.length && i < mColors.length; i++) {
            if (matches(mStateSpecs[i], stateSet)) return mColors[i];
        }
        return defaultColor;
    }

    private static boolean matches(int[] spec, int[] stateSet) {
        if (spec == null || spec.length == 0) return true;
        for (int s : spec) {
            boolean mustBePresent = s > 0;
            int id = mustBePresent ? s : -s;
            boolean found = false;
            if (stateSet != null) {
                for (int st : stateSet) {
                    if (st == id) { found = true; break; }
                }
            }
            if (mustBePresent != found) return false;
        }
        return true;
    }
}
