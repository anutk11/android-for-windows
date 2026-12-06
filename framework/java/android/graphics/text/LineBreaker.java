package android.graphics.text;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java LineBreaker matching Android API 34 without native Minikin/JNI dependencies.
 * Unblocks AOSP StaticLayout and Jetpack Compose multi-line text layout (aurora_store etc.).
 */
public class LineBreaker {
    public static final int BREAK_STRATEGY_SIMPLE = 0;
    public static final int BREAK_STRATEGY_HIGH_QUALITY = 1;
    public static final int BREAK_STRATEGY_BALANCED = 2;

    public static final int HYPHENATION_FREQUENCY_NONE = 0;
    public static final int HYPHENATION_FREQUENCY_NORMAL = 1;
    public static final int HYPHENATION_FREQUENCY_FULL = 2;

    public static final int JUSTIFICATION_MODE_NONE = 0;
    public static final int JUSTIFICATION_MODE_INTER_WORD = 1;

    private final int mBreakStrategy;
    private final int mHyphenationFrequency;
    private final int mJustificationMode;
    private final int[] mIndents;
    private final boolean mUseBoundsForWidth;

    private LineBreaker(int breakStrategy, int hyphenationFrequency, int justificationMode,
                        int[] indents, boolean useBoundsForWidth) {
        mBreakStrategy = breakStrategy;
        mHyphenationFrequency = hyphenationFrequency;
        mJustificationMode = justificationMode;
        mIndents = indents;
        mUseBoundsForWidth = useBoundsForWidth;
    }

    public static final class Builder {
        private int mBreakStrategy = BREAK_STRATEGY_SIMPLE;
        private int mHyphenationFrequency = HYPHENATION_FREQUENCY_NONE;
        private int mJustificationMode = JUSTIFICATION_MODE_NONE;
        private int[] mIndents = null;
        private boolean mUseBoundsForWidth = false;

        public Builder() {}

        public Builder setBreakStrategy(int breakStrategy) {
            mBreakStrategy = breakStrategy;
            return this;
        }

        public Builder setHyphenationFrequency(int hyphenationFrequency) {
            mHyphenationFrequency = hyphenationFrequency;
            return this;
        }

        public Builder setJustificationMode(int justificationMode) {
            mJustificationMode = justificationMode;
            return this;
        }

        public Builder setIndents(int[] indents) {
            mIndents = indents;
            return this;
        }

        public Builder setUseBoundsForWidth(boolean useBoundsForWidth) {
            mUseBoundsForWidth = useBoundsForWidth;
            return this;
        }

        public LineBreaker build() {
            return new LineBreaker(mBreakStrategy, mHyphenationFrequency, mJustificationMode,
                    mIndents, mUseBoundsForWidth);
        }
    }

    public static class ParagraphConstraints {
        private float mWidth = 0f;
        private float mFirstWidth = 0f;
        private int mFirstWidthLineCount = 0;
        private float[] mVariableTabStops = null;
        private float mDefaultTabStop = 0f;

        public ParagraphConstraints() {}

        public void setWidth(float width) {
            mWidth = width;
        }

        public void setIndent(float firstWidth, int firstWidthLineCount) {
            mFirstWidth = firstWidth;
            mFirstWidthLineCount = firstWidthLineCount;
        }

        public void setTabStops(float[] tabStops, float defaultTabStop) {
            mVariableTabStops = tabStops;
            mDefaultTabStop = defaultTabStop;
        }

        public float getWidth() { return mWidth; }
        public float getFirstWidth() { return mFirstWidth; }
        public int getFirstWidthLineCount() { return mFirstWidthLineCount; }
        public float[] getTabStops() { return mVariableTabStops; }
        public float getDefaultTabStop() { return mDefaultTabStop; }
    }

    public static class Result {
        private final int[] mBreakOffsets;
        private final float[] mWidths;
        private final float[] mAscents;
        private final float[] mDescents;
        private final boolean[] mHasTabs;

        Result(int[] breakOffsets, float[] widths, float[] ascents, float[] descents, boolean[] hasTabs) {
            mBreakOffsets = breakOffsets;
            mWidths = widths;
            mAscents = ascents;
            mDescents = descents;
            mHasTabs = hasTabs;
        }

        public int getLineCount() { return mBreakOffsets.length; }
        public int getLineBreakOffset(int lineIndex) { return mBreakOffsets[lineIndex]; }
        public float getLineWidth(int lineIndex) { return mWidths[lineIndex]; }
        public float getLineAscent(int lineIndex) { return mAscents[lineIndex]; }
        public float getLineDescent(int lineIndex) { return mDescents[lineIndex]; }
        public boolean hasLineTab(int lineIndex) { return mHasTabs[lineIndex]; }
        public int getStartLineHyphenEdit(int lineIndex) { return 0; }
        public int getEndLineHyphenEdit(int lineIndex) { return 0; }
    }

    private float getLineMaxWidth(ParagraphConstraints constraints, int lineIdx, int startLineNumber) {
        float w = (lineIdx < constraints.getFirstWidthLineCount() && constraints.getFirstWidth() > 0f)
                ? constraints.getFirstWidth()
                : constraints.getWidth();
        if (mIndents != null && mIndents.length > 0) {
            int indIdx = Math.min(startLineNumber + lineIdx, mIndents.length - 1);
            if (indIdx >= 0) w = Math.max(0f, w - mIndents[indIdx]);
        }
        return w;
    }

    public Result computeLineBreaks(MeasuredText measuredPara, ParagraphConstraints constraints, int lineNumber) {
        if (measuredPara == null) throw new NullPointerException("measuredPara must not be null");
        if (constraints == null) throw new NullPointerException("constraints must not be null");

        char[] chars = measuredPara.getChars();
        int len = chars != null ? chars.length : 0;
        float ascent = measuredPara.getAscentInternal();
        float descent = measuredPara.getDescentInternal();

        if (len == 0) {
            return new Result(
                new int[] { 0 },
                new float[] { 0f },
                new float[] { ascent },
                new float[] { descent },
                new boolean[] { false }
            );
        }

        List<Integer> breaks = new ArrayList<>();
        List<Float> widths = new ArrayList<>();
        List<Boolean> tabs = new ArrayList<>();

        int pos = 0;
        int lineIdx = 0;
        while (pos < len) {
            float maxW = getLineMaxWidth(constraints, lineIdx, lineNumber);
            if (!Float.isFinite(maxW) || maxW <= 0f) maxW = Float.MAX_VALUE;

            float lineW = 0f;
            boolean hasTab = false;
            int lastBreakPos = -1;
            float lastBreakWidth = 0f;
            int i = pos;

            while (i < len) {
                char c = chars[i];
                if (c == '\n') {
                    i++;
                    break;
                }
                if (c == '\t') hasTab = true;
                float cw = measuredPara.getCharWidthAt(i);
                if (lineW + cw > maxW && i > pos) {
                    if (lastBreakPos > pos) {
                        i = lastBreakPos;
                        lineW = lastBreakWidth;
                    }
                    break;
                }
                lineW += cw;
                i++;
                if (c == ' ' || c == '\t' || c == '-') {
                    lastBreakPos = i;
                    lastBreakWidth = lineW;
                }
            }

            if (i <= pos) i = pos + 1;
            breaks.add(i);
            widths.add(lineW);
            tabs.add(hasTab);
            pos = i;
            lineIdx++;
        }

        int count = breaks.size();
        int[] outBreaks = new int[count];
        float[] outWidths = new float[count];
        float[] outAscents = new float[count];
        float[] outDescents = new float[count];
        boolean[] outTabs = new boolean[count];
        for (int k = 0; k < count; k++) {
            outBreaks[k] = breaks.get(k);
            outWidths[k] = widths.get(k);
            outAscents[k] = ascent;
            outDescents[k] = descent;
            outTabs[k] = tabs.get(k);
        }
        return new Result(outBreaks, outWidths, outAscents, outDescents, outTabs);
    }
}
