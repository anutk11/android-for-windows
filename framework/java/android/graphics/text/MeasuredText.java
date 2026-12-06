package android.graphics.text;

import android.graphics.Paint;
import android.graphics.Rect;
import java.util.Arrays;

/**
 * Pure-Java MeasuredText matching Android API 34 without native Minikin/JNI dependencies.
 * Used by AOSP StaticLayout / MeasuredParagraph and Jetpack Compose text layout.
 */
public class MeasuredText {
    private final char[] mChars;
    private final float[] mCharWidths;
    private final float mTop;
    private final float mAscent;
    private final float mDescent;
    private final float mBottom;
    private final boolean mComputeLayout;

    MeasuredText(char[] chars, float[] charWidths, float top, float ascent,
                 float descent, float bottom, boolean computeLayout) {
        mChars = chars;
        mCharWidths = charWidths;
        mTop = top;
        mAscent = ascent;
        mDescent = descent;
        mBottom = bottom;
        mComputeLayout = computeLayout;
    }

    /** Hidden AOSP accessor used by MeasuredParagraph and Canvas.drawTextRun. */
    public char[] getChars() {
        return mChars;
    }

    public float getWidth(int start, int end) {
        if (start < 0 || end < start || end > mChars.length) {
            throw new IllegalArgumentException("start(" + start + ") end(" + end + ") out of range [0," + mChars.length + "]");
        }
        float sum = 0f;
        for (int i = start; i < end; i++) {
            sum += mCharWidths[i];
        }
        return sum;
    }

    public int getMemoryUsage() {
        return mChars.length * 6;
    }

    public void getBounds(int start, int end, Rect rect) {
        if (rect == null) throw new NullPointerException("rect must not be null");
        float w = getWidth(start, end);
        rect.set(0, (int) Math.floor(mAscent), (int) Math.ceil(w), (int) Math.ceil(mDescent));
    }

    public void getFontMetricsInt(int start, int end, Paint.FontMetricsInt fmi) {
        if (fmi == null) throw new NullPointerException("fmi must not be null");
        if (start < 0 || end < start || end > mChars.length) {
            throw new IllegalArgumentException("start(" + start + ") end(" + end + ") out of range [0," + mChars.length + "]");
        }
        fmi.top = (int) Math.floor(mTop);
        fmi.ascent = (int) Math.floor(mAscent);
        fmi.descent = (int) Math.ceil(mDescent);
        fmi.bottom = (int) Math.ceil(mBottom);
        fmi.leading = 0;
    }

    public float getCharWidthAt(int offset) {
        if (offset < 0 || offset >= mChars.length) {
            throw new IllegalArgumentException("offset(" + offset + ") out of range [0," + mChars.length + ")");
        }
        return mCharWidths[offset];
    }

    public long getNativePtr() {
        return 0L;
    }

    float getAscentInternal() { return mAscent; }
    float getDescentInternal() { return mDescent; }

    public static final class Builder {
        public static final int HYPHENATION_MODE_NONE = 0;
        public static final int HYPHENATION_MODE_NORMAL = 1;
        public static final int HYPHENATION_MODE_FAST = 2;

        private final char[] mText;
        private final float[] mWidths;
        private int mCurrentOffset = 0;
        private float mTop = -16f;
        private float mAscent = -13.6f;
        private float mDescent = 3.2f;
        private float mBottom = 4.0f;
        private boolean mHasMetrics = false;
        private boolean mComputeLayout = true;
        private int mHyphenationMode = HYPHENATION_MODE_NONE;
        private boolean mBuilt = false;

        public Builder(char[] text) {
            if (text == null) throw new NullPointerException("text must not be null");
            mText = text;
            mWidths = new float[text.length];
        }

        public Builder(MeasuredText text) {
            if (text == null) throw new NullPointerException("text must not be null");
            mText = text.mChars;
            mWidths = Arrays.copyOf(text.mCharWidths, text.mCharWidths.length);
            mTop = text.mTop;
            mAscent = text.mAscent;
            mDescent = text.mDescent;
            mBottom = text.mBottom;
            mHasMetrics = true;
            mCurrentOffset = mText.length;
        }

        private void updateMetrics(Paint paint) {
            if (paint == null) return;
            Paint.FontMetrics fm = paint.getFontMetrics();
            if (!mHasMetrics) {
                mTop = fm.top;
                mAscent = fm.ascent;
                mDescent = fm.descent;
                mBottom = fm.bottom;
                mHasMetrics = true;
            } else {
                mTop = Math.min(mTop, fm.top);
                mAscent = Math.min(mAscent, fm.ascent);
                mDescent = Math.max(mDescent, fm.descent);
                mBottom = Math.max(mBottom, fm.bottom);
            }
        }

        public Builder appendStyleRun(Paint paint, int length, boolean isRtl) {
            return appendStyleRun(paint, null, length, isRtl);
        }

        public Builder appendStyleRun(Paint paint, LineBreakConfig lineBreakConfig, int length, boolean isRtl) {
            if (paint == null) throw new NullPointerException("paint must not be null");
            if (length <= 0) throw new IllegalArgumentException("length can not be negative or zero");
            int end = mCurrentOffset + length;
            if (end > mText.length) {
                throw new IllegalArgumentException("Style exceeds the text length");
            }
            updateMetrics(paint);
            float total = paint.measureText(mText, mCurrentOffset, length);
            float avg = total / length;
            for (int i = mCurrentOffset; i < end; i++) {
                char c = mText[i];
                mWidths[i] = (c == '\n' || c == '\r') ? 0f : avg;
            }
            mCurrentOffset = end;
            return this;
        }

        public Builder appendReplacementRun(Paint paint, int length, float width) {
            if (length <= 0) throw new IllegalArgumentException("length can not be negative or zero");
            int end = mCurrentOffset + length;
            if (end > mText.length) {
                throw new IllegalArgumentException("Replacement exceeds the text length");
            }
            updateMetrics(paint);
            mWidths[mCurrentOffset] = Math.max(0f, width);
            for (int i = mCurrentOffset + 1; i < end; i++) {
                mWidths[i] = 0f;
            }
            mCurrentOffset = end;
            return this;
        }

        @Deprecated
        public Builder setComputeHyphenation(boolean computeHyphenation) {
            mHyphenationMode = computeHyphenation ? HYPHENATION_MODE_NORMAL : HYPHENATION_MODE_NONE;
            return this;
        }

        public Builder setComputeHyphenation(int mode) {
            mHyphenationMode = mode;
            return this;
        }

        public Builder setComputeLayout(boolean computeLayout) {
            mComputeLayout = computeLayout;
            return this;
        }

        public MeasuredText build() {
            if (mBuilt) throw new IllegalStateException("Builder can not be reused");
            mBuilt = true;
            return new MeasuredText(mText, mWidths, mTop, mAscent, mDescent, mBottom, mComputeLayout);
        }
    }
}
