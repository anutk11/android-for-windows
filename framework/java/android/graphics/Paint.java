package android.graphics;

import android.os.LocaleList;
import com.afw.AfwFont;
import java.util.Locale;

public class Paint {
    public static final int ANTI_ALIAS_FLAG = 0x01;
    public static final int FILTER_BITMAP_FLAG = 0x02;
    public static final int DITHER_FLAG = 0x04;
    public static final int UNDERLINE_TEXT_FLAG = 0x08;
    public static final int STRIKE_THRU_TEXT_FLAG = 0x10;
    public static final int FAKE_BOLD_TEXT_FLAG = 0x20;
    public static final int LINEAR_TEXT_FLAG = 0x40;
    public static final int SUBPIXEL_TEXT_FLAG = 0x80;
    public static final int DEV_KERN_TEXT_FLAG = 0x100;
    public static final int EMBEDDED_BITMAP_TEXT_FLAG = 0x400;
    public static final int HINTING_OFF = 0x0;
    public static final int HINTING_ON = 0x1;

    public static final int START_HYPHEN_EDIT_NO_EDIT = 0x00;
    public static final int START_HYPHEN_EDIT_INSERT_HYPHEN = 0x01;
    public static final int START_HYPHEN_EDIT_INSERT_ZWJ = 0x02;
    public static final int END_HYPHEN_EDIT_NO_EDIT = 0x00;
    public static final int END_HYPHEN_EDIT_REPLACE_WITH_HYPHEN = 0x01;
    public static final int END_HYPHEN_EDIT_INSERT_HYPHEN = 0x02;
    public static final int END_HYPHEN_EDIT_INSERT_ARMENIAN_HYPHEN = 0x03;
    public static final int END_HYPHEN_EDIT_INSERT_MAQAF = 0x04;
    public static final int END_HYPHEN_EDIT_INSERT_UCAS_HYPHEN = 0x05;
    public static final int END_HYPHEN_EDIT_INSERT_ZWJ_AND_HYPHEN = 0x06;

    public static final int CURSOR_AFTER = 0;
    public static final int CURSOR_AT_OR_AFTER = 1;
    public static final int CURSOR_BEFORE = 2;
    public static final int CURSOR_AT_OR_BEFORE = 3;
    public static final int CURSOR_AT = 4;

    public enum Style { FILL, STROKE, FILL_AND_STROKE }
    public enum Align { LEFT, CENTER, RIGHT }
    public enum Cap { BUTT, ROUND, SQUARE }
    public enum Join { MITER, ROUND, BEVEL }

    public static class FontMetrics {
        public float top;
        public float ascent;
        public float descent;
        public float bottom;
        public float leading;
    }

    public static class FontMetricsInt {
        public int top;
        public int ascent;
        public int descent;
        public int bottom;
        public int leading;
    }

    private int mFlags = ANTI_ALIAS_FLAG;
    private int mHinting = HINTING_ON;
    private int mColor = Color.WHITE;
    private long mColorLong = Color.pack(Color.WHITE);
    private float mTextSize = 16f;
    private float mTextScaleX = 1.0f;
    private float mTextSkewX = 0f;
    private float mLetterSpacing = 0f;
    private float mWordSpacing = 0f;
    private boolean mElegantTextHeight = false;
    private String mFontFeatureSettings;
    private String mFontVariationSettings;
    private Locale mTextLocale = Locale.getDefault();
    private LocaleList mTextLocales;
    private int mStartHyphenEdit = START_HYPHEN_EDIT_NO_EDIT;
    private int mEndHyphenEdit = END_HYPHEN_EDIT_NO_EDIT;
    private float mStrokeWidth = 2f;
    private float mStrokeMiter = 4f;
    private Style mStyle = Style.FILL;
    private Align mAlign = Align.LEFT;
    private Cap mStrokeCap = Cap.BUTT;
    private Join mStrokeJoin = Join.MITER;
    private Typeface mTypeface = Typeface.DEFAULT;
    private Shader mShader;
    private ColorFilter mColorFilter;
    private Xfermode mXfermode;
    private BlendMode mBlendMode;
    private PathEffect mPathEffect;
    private MaskFilter mMaskFilter;
    private float mShadowRadius, mShadowDx, mShadowDy;
    private int mShadowColor;
    private long mShadowColorLong;

    public Paint() {}
    public Paint(int flags) { mFlags = flags; }
    public Paint(Paint p) { set(p); }

    public void reset() {
        mFlags = ANTI_ALIAS_FLAG;
        mHinting = HINTING_ON;
        mColor = Color.WHITE;
        mColorLong = Color.pack(Color.WHITE);
        mTextSize = 16f;
        mTextScaleX = 1.0f;
        mTextSkewX = 0f;
        mLetterSpacing = 0f;
        mWordSpacing = 0f;
        mElegantTextHeight = false;
        mFontFeatureSettings = null;
        mFontVariationSettings = null;
        mTextLocale = Locale.getDefault();
        mTextLocales = null;
        mStartHyphenEdit = START_HYPHEN_EDIT_NO_EDIT;
        mEndHyphenEdit = END_HYPHEN_EDIT_NO_EDIT;
        mStrokeWidth = 2f;
        mStrokeMiter = 4f;
        mStyle = Style.FILL;
        mAlign = Align.LEFT;
        mStrokeCap = Cap.BUTT;
        mStrokeJoin = Join.MITER;
        mTypeface = Typeface.DEFAULT;
        mShader = null;
        mColorFilter = null;
        mXfermode = null;
        mBlendMode = null;
        mPathEffect = null;
        mMaskFilter = null;
        clearShadowLayer();
    }

    public void set(Paint p) {
        if (p == null || p == this) return;
        mFlags = p.mFlags;
        mHinting = p.mHinting;
        mColor = p.mColor;
        mColorLong = p.mColorLong;
        mTextSize = p.mTextSize;
        mTextScaleX = p.mTextScaleX;
        mTextSkewX = p.mTextSkewX;
        mLetterSpacing = p.mLetterSpacing;
        mWordSpacing = p.mWordSpacing;
        mElegantTextHeight = p.mElegantTextHeight;
        mFontFeatureSettings = p.mFontFeatureSettings;
        mFontVariationSettings = p.mFontVariationSettings;
        mTextLocale = p.mTextLocale;
        mTextLocales = p.mTextLocales;
        mStartHyphenEdit = p.mStartHyphenEdit;
        mEndHyphenEdit = p.mEndHyphenEdit;
        mStrokeWidth = p.mStrokeWidth;
        mStrokeMiter = p.mStrokeMiter;
        mStyle = p.mStyle;
        mAlign = p.mAlign;
        mStrokeCap = p.mStrokeCap;
        mStrokeJoin = p.mStrokeJoin;
        mTypeface = p.mTypeface;
        mShader = p.mShader;
        mColorFilter = p.mColorFilter;
        mXfermode = p.mXfermode;
        mBlendMode = p.mBlendMode;
        mPathEffect = p.mPathEffect;
        mMaskFilter = p.mMaskFilter;
        mShadowRadius = p.mShadowRadius;
        mShadowDx = p.mShadowDx;
        mShadowDy = p.mShadowDy;
        mShadowColor = p.mShadowColor;
        mShadowColorLong = p.mShadowColorLong;
    }

    public int getFlags() { return mFlags; }
    public void setFlags(int flags) { mFlags = flags; }
    public int getHinting() { return mHinting; }
    public void setHinting(int mode) { mHinting = mode; }

    public final boolean isAntiAlias() { return (mFlags & ANTI_ALIAS_FLAG) != 0; }
    public void setAntiAlias(boolean aa) {
        if (aa) mFlags |= ANTI_ALIAS_FLAG; else mFlags &= ~ANTI_ALIAS_FLAG;
    }
    public final boolean isDither() { return (mFlags & DITHER_FLAG) != 0; }
    public void setDither(boolean dither) {
        if (dither) mFlags |= DITHER_FLAG; else mFlags &= ~DITHER_FLAG;
    }
    public final boolean isFilterBitmap() { return (mFlags & FILTER_BITMAP_FLAG) != 0; }
    public void setFilterBitmap(boolean filter) {
        if (filter) mFlags |= FILTER_BITMAP_FLAG; else mFlags &= ~FILTER_BITMAP_FLAG;
    }
    public final boolean isLinearText() { return (mFlags & LINEAR_TEXT_FLAG) != 0; }
    public void setLinearText(boolean linearText) {
        if (linearText) mFlags |= LINEAR_TEXT_FLAG; else mFlags &= ~LINEAR_TEXT_FLAG;
    }
    public final boolean isSubpixelText() { return (mFlags & SUBPIXEL_TEXT_FLAG) != 0; }
    public void setSubpixelText(boolean subpixelText) {
        if (subpixelText) mFlags |= SUBPIXEL_TEXT_FLAG; else mFlags &= ~SUBPIXEL_TEXT_FLAG;
    }
    public final boolean isUnderlineText() { return (mFlags & UNDERLINE_TEXT_FLAG) != 0; }
    public void setUnderlineText(boolean underlineText) {
        if (underlineText) mFlags |= UNDERLINE_TEXT_FLAG; else mFlags &= ~UNDERLINE_TEXT_FLAG;
    }
    public final boolean isStrikeThruText() { return (mFlags & STRIKE_THRU_TEXT_FLAG) != 0; }
    public void setStrikeThruText(boolean strikeThruText) {
        if (strikeThruText) mFlags |= STRIKE_THRU_TEXT_FLAG; else mFlags &= ~STRIKE_THRU_TEXT_FLAG;
    }
    public final boolean isFakeBoldText() { return (mFlags & FAKE_BOLD_TEXT_FLAG) != 0; }
    public void setFakeBoldText(boolean bold) {
        if (bold) mFlags |= FAKE_BOLD_TEXT_FLAG; else mFlags &= ~FAKE_BOLD_TEXT_FLAG;
        mTypeface = bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
    }

    public void setColor(int color) {
        mColor = color;
        mColorLong = Color.pack(color);
    }
    public void setColor(long color) {
        mColorLong = color;
        mColor = Color.toArgb(color);
    }
    public int getColor() { return mColor; }
    public long getColorLong() { return mColorLong; }
    public void setAlpha(int a) {
        int clamped = a & 0xFF;
        mColor = (clamped << 24) | (mColor & 0x00FFFFFF);
        if ((mColorLong & 0x3FL) == 0L) {
            mColorLong = Color.pack(mColor);
        } else {
            long a10 = Math.round((clamped / 255.0f) * 1023.0f) & 0x3FFL;
            mColorLong = (mColorLong & ~(0x3FFL << 6)) | (a10 << 6);
        }
    }
    public int getAlpha() { return (mColor >>> 24) & 0xFF; }
    public void setARGB(int a, int r, int g, int b) {
        setColor(Color.argb(a, r, g, b));
    }

    public void setTextSize(float sz) { mTextSize = Math.max(8f, sz); }
    public float getTextSize() { return mTextSize; }
    public float getTextScaleX() { return mTextScaleX; }
    public void setTextScaleX(float scaleX) { mTextScaleX = scaleX; }
    public float getTextSkewX() { return mTextSkewX; }
    public void setTextSkewX(float skewX) { mTextSkewX = skewX; }
    public float getLetterSpacing() { return mLetterSpacing; }
    public void setLetterSpacing(float letterSpacing) { mLetterSpacing = letterSpacing; }
    public float getWordSpacing() { return mWordSpacing; }
    public void setWordSpacing(float wordSpacing) { mWordSpacing = wordSpacing; }
    public boolean isElegantTextHeight() { return mElegantTextHeight; }
    public void setElegantTextHeight(boolean elegant) { mElegantTextHeight = elegant; }
    public String getFontFeatureSettings() { return mFontFeatureSettings; }
    public void setFontFeatureSettings(String settings) { mFontFeatureSettings = settings; }
    public String getFontVariationSettings() { return mFontVariationSettings; }
    public boolean setFontVariationSettings(String fontVariationSettings) {
        mFontVariationSettings = fontVariationSettings;
        return true;
    }
    public Locale getTextLocale() {
        return mTextLocale != null ? mTextLocale : Locale.getDefault();
    }
    public void setTextLocale(Locale locale) {
        if (locale == null) throw new IllegalArgumentException("locale cannot be null");
        mTextLocale = locale;
        mTextLocales = null;
    }
    public LocaleList getTextLocales() {
        if (mTextLocales == null) {
            mTextLocales = new LocaleList(getTextLocale());
        }
        return mTextLocales;
    }
    public void setTextLocales(LocaleList locales) {
        if (locales == null || locales.isEmpty()) {
            throw new IllegalArgumentException("locales cannot be null or empty");
        }
        mTextLocales = locales;
        mTextLocale = locales.get(0);
    }
    public int getStartHyphenEdit() { return mStartHyphenEdit; }
    public void setStartHyphenEdit(int startHyphen) { mStartHyphenEdit = startHyphen; }
    public int getEndHyphenEdit() { return mEndHyphenEdit; }
    public void setEndHyphenEdit(int endHyphen) { mEndHyphenEdit = endHyphen; }
    public float getUnderlinePosition() { return mTextSize * 0.1f; }
    public float getUnderlineThickness() { return Math.max(1f, mTextSize * 0.06f); }
    public float getStrikeThruPosition() { return -mTextSize * 0.3f; }
    public float getStrikeThruThickness() { return Math.max(1f, mTextSize * 0.06f); }

    public void setStrokeWidth(float w) { mStrokeWidth = Math.max(0f, w); }
    public float getStrokeWidth() { return mStrokeWidth; }
    public float getStrokeMiter() { return mStrokeMiter; }
    public void setStrokeMiter(float miter) { mStrokeMiter = miter; }
    public Cap getStrokeCap() { return mStrokeCap; }
    public void setStrokeCap(Cap cap) { if (cap != null) mStrokeCap = cap; }
    public Join getStrokeJoin() { return mStrokeJoin; }
    public void setStrokeJoin(Join join) { if (join != null) mStrokeJoin = join; }

    public void setStyle(Style s) { if (s != null) mStyle = s; }
    public Style getStyle() { return mStyle; }
    public void setTextAlign(Align a) { if (a != null) mAlign = a; }
    public Align getTextAlign() { return mAlign; }
    public Typeface setTypeface(Typeface tf) { mTypeface = tf != null ? tf : Typeface.DEFAULT; return mTypeface; }
    public Typeface getTypeface() { return mTypeface; }

    public Shader getShader() { return mShader; }
    public Shader setShader(Shader shader) { mShader = shader; return shader; }
    public ColorFilter getColorFilter() { return mColorFilter; }
    public ColorFilter setColorFilter(ColorFilter filter) { mColorFilter = filter; return filter; }
    public Xfermode getXfermode() { return mXfermode; }
    public Xfermode setXfermode(Xfermode xfermode) { mXfermode = xfermode; return xfermode; }
    public BlendMode getBlendMode() { return mBlendMode; }
    public void setBlendMode(BlendMode blendmode) { mBlendMode = blendmode; }
    public PathEffect getPathEffect() { return mPathEffect; }
    public PathEffect setPathEffect(PathEffect effect) { mPathEffect = effect; return effect; }
    public MaskFilter getMaskFilter() { return mMaskFilter; }
    public MaskFilter setMaskFilter(MaskFilter maskfilter) { mMaskFilter = maskfilter; return maskfilter; }

    public boolean getFillPath(Path src, Path dst) {
        if (dst == null) return false;
        if (src != null) dst.set(src);
        else dst.reset();
        return true;
    }

    public void setShadowLayer(float radius, float dx, float dy, int shadowColor) {
        mShadowRadius = radius;
        mShadowDx = dx;
        mShadowDy = dy;
        mShadowColor = shadowColor;
        mShadowColorLong = Color.pack(shadowColor);
    }
    public void setShadowLayer(float radius, float dx, float dy, long shadowColor) {
        mShadowRadius = radius;
        mShadowDx = dx;
        mShadowDy = dy;
        mShadowColorLong = shadowColor;
        mShadowColor = Color.toArgb(shadowColor);
    }
    public void clearShadowLayer() {
        mShadowRadius = 0f; mShadowDx = 0f; mShadowDy = 0f;
        mShadowColor = 0; mShadowColorLong = 0L;
    }
    public float getShadowLayerRadius() { return mShadowRadius; }
    public float getShadowLayerDx() { return mShadowDx; }
    public float getShadowLayerDy() { return mShadowDy; }
    public int getShadowLayerColor() { return mShadowColor; }
    public long getShadowLayerColorLong() { return mShadowColorLong; }

    public boolean hasGlyph(String string) {
        return string != null && !string.isEmpty();
    }

    public float measureText(String text) {
        if (text == null || text.isEmpty()) return 0f;
        try {
            String fam = (mTypeface != null) ? mTypeface.getSystemFontFamilyName() : "sans-serif";
            int weight = (mTypeface != null) ? mTypeface.getWeight() : 400;
            if ((mFlags & FAKE_BOLD_TEXT_FLAG) != 0 && weight < 700) weight = 700;
            boolean italic = mTypeface != null && mTypeface.isItalic();
            float w = com.afw.AfwHost.gfxMeasureText(text, fam, mTextSize, weight, italic, null);
            if (w >= 0f) return w * mTextScaleX;
        } catch (Throwable ignored) {}
        try {
            float w = com.afw.AfwHost.measureTextTtf(text, mTextSize, mTypeface != null && mTypeface.isBold());
            if (w >= 0f) return w * mTextScaleX;
        } catch (Throwable ignored) {}
        return AfwFont.measureText(text, mTextSize) * mTextScaleX;
    }

    public float measureText(String text, int start, int end) {
        if (text == null || start >= end) return 0f;
        int s = Math.max(0, start), e = Math.min(text.length(), end);
        if (s >= e) return 0f;
        return measureText(text.substring(s, e));
    }

    public float measureText(char[] text, int index, int count) {
        if (text == null || count <= 0 || index < 0 || index >= text.length) return 0f;
        int c = Math.min(count, text.length - index);
        if (c <= 0) return 0f;
        return measureText(new String(text, index, c));
    }

    public float measureText(CharSequence text, int start, int end) {
        if (text == null || start >= end) return 0f;
        int s = Math.max(0, start), e = Math.min(text.length(), end);
        if (s >= e) return 0f;
        return measureText(text.subSequence(s, e).toString());
    }

    public int getTextWidths(String text, int start, int end, float[] widths) {
        if (text == null || widths == null) return 0;
        int s = Math.max(0, start), e = Math.min(text.length(), end);
        if (s >= e) return 0;
        int count = Math.min(e - s, widths.length);
        float total = measureText(text, s, s + count);
        float avg = count > 0 ? (total / count) : 0f;
        for (int i = 0; i < count; i++) widths[i] = avg;
        return count;
    }

    public int getTextWidths(String text, float[] widths) {
        return text == null ? 0 : getTextWidths(text, 0, text.length(), widths);
    }

    public int getTextWidths(CharSequence text, int start, int end, float[] widths) {
        if (text == null || widths == null) return 0;
        int s = Math.max(0, start), e = Math.min(text.length(), end);
        if (s >= e) return 0;
        return getTextWidths(text.subSequence(s, e).toString(), 0, e - s, widths);
    }

    public int getTextWidths(char[] text, int index, int count, float[] widths) {
        if (text == null || widths == null || count <= 0 || index < 0 || index >= text.length) return 0;
        int c = Math.min(count, text.length - index);
        return getTextWidths(new String(text, index, c), 0, c, widths);
    }

    public int breakText(String text, boolean measureForwards, float maxWidth, float[] measuredWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0f) {
            if (measuredWidth != null && measuredWidth.length > 0) measuredWidth[0] = 0f;
            return 0;
        }
        int n = text.length();
        float total = measureText(text);
        if (total <= maxWidth) {
            if (measuredWidth != null && measuredWidth.length > 0) measuredWidth[0] = total;
            return n;
        }
        int lo = 0, hi = n;
        float bestW = 0f;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            float w = measureForwards ? measureText(text, 0, mid) : measureText(text, n - mid, n);
            if (w <= maxWidth) {
                lo = mid;
                bestW = w;
            } else {
                hi = mid - 1;
            }
        }
        if (measuredWidth != null && measuredWidth.length > 0) measuredWidth[0] = bestW;
        return lo;
    }

    public int breakText(CharSequence text, int start, int end, boolean measureForwards,
                         float maxWidth, float[] measuredWidth) {
        if (text == null) {
            if (measuredWidth != null && measuredWidth.length > 0) measuredWidth[0] = 0f;
            return 0;
        }
        int s = Math.max(0, start), e = Math.min(text.length(), end);
        if (s >= e) {
            if (measuredWidth != null && measuredWidth.length > 0) measuredWidth[0] = 0f;
            return 0;
        }
        return breakText(text.subSequence(s, e).toString(), measureForwards, maxWidth, measuredWidth);
    }

    public int breakText(char[] text, int index, int count, float maxWidth, float[] measuredWidth) {
        if (text == null || count == 0 || index < 0 || index >= text.length) {
            if (measuredWidth != null && measuredWidth.length > 0) measuredWidth[0] = 0f;
            return 0;
        }
        boolean forwards = count > 0;
        int absCount = Math.abs(count);
        int s = index;
        int e = Math.min(text.length, s + absCount);
        if (s >= e) {
            if (measuredWidth != null && measuredWidth.length > 0) measuredWidth[0] = 0f;
            return 0;
        }
        return breakText(new String(text, s, e - s), forwards, maxWidth, measuredWidth);
    }

    public float getTextRunAdvances(char[] chars, int index, int count, int contextIndex,
                                    int contextCount, boolean isRtl, float[] advances, int advancesIndex) {
        if (chars == null || count <= 0 || index < 0 || index >= chars.length) return 0f;
        int c = Math.min(count, chars.length - index);
        float total = measureText(chars, index, c);
        if (advances != null && advancesIndex >= 0) {
            int limit = Math.min(c, advances.length - advancesIndex);
            float avg = c > 0 ? (total / c) : 0f;
            for (int i = 0; i < limit; i++) advances[advancesIndex + i] = avg;
        }
        return total;
    }

    public float getRunAdvance(char[] text, int start, int end, int contextStart, int contextEnd,
                               boolean isRtl, int offset) {
        if (text == null || start >= end) return 0f;
        int clampedOff = Math.max(start, Math.min(end, offset));
        return measureText(text, start, clampedOff - start);
    }

    public float getRunAdvance(CharSequence text, int start, int end, int contextStart, int contextEnd,
                               boolean isRtl, int offset) {
        if (text == null || start >= end) return 0f;
        int clampedOff = Math.max(start, Math.min(end, offset));
        return measureText(text, start, clampedOff);
    }

    public float getRunCharacterAdvance(char[] text, int start, int end, int contextStart, int contextEnd,
                                        boolean isRtl, int offset, float[] advances, int advancesIndex) {
        if (text == null || start >= end) return 0f;
        int clampedOff = Math.max(start, Math.min(end, offset));
        if (advances != null) {
            getTextRunAdvances(text, start, end - start, contextStart, contextEnd - contextStart,
                    isRtl, advances, advancesIndex);
        }
        return measureText(text, start, clampedOff - start);
    }

    public float getRunCharacterAdvance(CharSequence text, int start, int end, int contextStart, int contextEnd,
                                        boolean isRtl, int offset, float[] advances, int advancesIndex) {
        if (text == null || start >= end) return 0f;
        int s = Math.max(0, start), e = Math.min(text.length(), end);
        if (s >= e) return 0f;
        int clampedOff = Math.max(s, Math.min(e, offset));
        if (advances != null && advancesIndex >= 0) {
            int count = e - s;
            float total = measureText(text, s, e);
            float avg = count > 0 ? (total / count) : 0f;
            int limit = Math.min(count, advances.length - advancesIndex);
            for (int i = 0; i < limit; i++) advances[advancesIndex + i] = avg;
        }
        return measureText(text, s, clampedOff);
    }

    public int getOffsetForAdvance(char[] text, int start, int end, int contextStart, int contextEnd,
                                   boolean isRtl, float advance) {
        if (text == null || start >= end || advance <= 0f) return start;
        int s = Math.max(0, start), e = Math.min(text.length, end);
        if (s >= e) return s;
        return s + breakText(new String(text, s, e - s), true, advance, null);
    }

    public int getOffsetForAdvance(CharSequence text, int start, int end, int contextStart, int contextEnd,
                                   boolean isRtl, float advance) {
        if (text == null || start >= end || advance <= 0f) return start;
        int s = Math.max(0, start), e = Math.min(text.length(), end);
        if (s >= e) return s;
        return s + breakText(text.subSequence(s, e).toString(), true, advance, null);
    }

    public int getTextRunCursor(char[] text, int contextStart, int contextLength,
                                boolean isRtl, int offset, int cursorOpt) {
        int end = contextStart + Math.max(0, contextLength);
        switch (cursorOpt) {
            case CURSOR_AFTER: return Math.min(end, offset + 1);
            case CURSOR_BEFORE: return Math.max(contextStart, offset - 1);
            default: return Math.max(contextStart, Math.min(end, offset));
        }
    }

    public int getTextRunCursor(CharSequence text, int contextStart, int contextEnd,
                                boolean isRtl, int offset, int cursorOpt) {
        switch (cursorOpt) {
            case CURSOR_AFTER: return Math.min(contextEnd, offset + 1);
            case CURSOR_BEFORE: return Math.max(contextStart, offset - 1);
            default: return Math.max(contextStart, Math.min(contextEnd, offset));
        }
    }

    public void getTextBounds(String text, int start, int end, Rect bounds) {
        if (bounds == null) return;
        float w = measureText(text, start, end);
        bounds.set(0, (int) Math.floor(ascent()), (int) Math.ceil(w), (int) Math.ceil(descent()));
    }

    public void getTextBounds(CharSequence text, int start, int end, Rect bounds) {
        if (bounds == null) return;
        float w = measureText(text, start, end);
        bounds.set(0, (int) Math.floor(ascent()), (int) Math.ceil(w), (int) Math.ceil(descent()));
    }

    public void getTextBounds(char[] text, int index, int count, Rect bounds) {
        if (bounds == null) return;
        float w = measureText(text, index, count);
        bounds.set(0, (int) Math.floor(ascent()), (int) Math.ceil(w), (int) Math.ceil(descent()));
    }

    private float mMetricSize = -1f;
    private Typeface mMetricTypeface;
    private boolean mMetricFakeBold;
    private final float[] mMetricCache = new float[4]; /* [top, ascent, descent, bottom] */

    private float[] ensureMetrics() {
        boolean fb = (mFlags & FAKE_BOLD_TEXT_FLAG) != 0;
        if (mMetricSize == mTextSize && mMetricTypeface == mTypeface && mMetricFakeBold == fb) {
            return mMetricCache;
        }
        mMetricSize = mTextSize;
        mMetricTypeface = mTypeface;
        mMetricFakeBold = fb;
        /* Default to Android 14 Roboto OpenType ratios (1900/2048 ascent, 500/2048 descent) */
        mMetricCache[0] = -mTextSize * 1.056f;
        mMetricCache[1] = -mTextSize * 0.928f;
        mMetricCache[2] =  mTextSize * 0.244f;
        mMetricCache[3] =  mTextSize * 0.271f;
        try {
            String fam = (mTypeface != null) ? mTypeface.getSystemFontFamilyName() : "sans-serif";
            int weight = (mTypeface != null) ? mTypeface.getWeight() : 400;
            if (fb && weight < 700) weight = 700;
            boolean italic = mTypeface != null && mTypeface.isItalic();
            float[] tmp = new float[4];
            float w = com.afw.AfwHost.gfxMeasureText("Hg", fam, mTextSize, weight, italic, tmp);
            if (w > 0f && tmp[1] < 0f && tmp[2] > 0f) {
                mMetricCache[0] = tmp[0];
                mMetricCache[1] = tmp[1];
                mMetricCache[2] = tmp[2];
                mMetricCache[3] = tmp[3];
            }
        } catch (Throwable ignored) {}
        return mMetricCache;
    }

    public float ascent() { return ensureMetrics()[1]; }
    public float descent() { return ensureMetrics()[2]; }

    public float getFontMetrics(FontMetrics metrics) {
        float[] m = ensureMetrics();
        if (metrics != null) {
            metrics.top = m[0];
            metrics.ascent = m[1];
            metrics.descent = m[2];
            metrics.bottom = m[3];
            metrics.leading = 0f;
        }
        return m[2] - m[1];
    }

    public FontMetrics getFontMetrics() {
        FontMetrics fm = new FontMetrics();
        getFontMetrics(fm);
        return fm;
    }

    public int getFontMetricsInt(FontMetricsInt fmi) {
        float[] m = ensureMetrics();
        if (fmi != null) {
            fmi.top = (int) Math.floor(m[0]);
            fmi.ascent = (int) Math.floor(m[1]);
            fmi.descent = (int) Math.ceil(m[2]);
            fmi.bottom = (int) Math.ceil(m[3]);
            fmi.leading = 0;
        }
        return (int) Math.ceil(m[2] - m[1]);
    }

    public FontMetricsInt getFontMetricsInt() {
        FontMetricsInt fmi = new FontMetricsInt();
        getFontMetricsInt(fmi);
        return fmi;
    }

    public void getFontMetricsInt(CharSequence text, int start, int count, int contextStart,
                                  int contextCount, boolean isRtl, FontMetricsInt outMetrics) {
        getFontMetricsInt(outMetrics);
    }

    public void getFontMetricsInt(char[] text, int start, int count, int contextStart,
                                  int contextCount, boolean isRtl, FontMetricsInt outMetrics) {
        getFontMetricsInt(outMetrics);
    }

    public float getFontSpacing() {
        float[] m = ensureMetrics();
        return Math.max(mTextSize * 1.18f, m[2] - m[1]);
    }
}
