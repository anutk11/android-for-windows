package android.graphics;

import com.afw.AfwFont;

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
    private int mColor = Color.WHITE;
    private long mColorLong = Color.pack(Color.WHITE);
    private float mTextSize = 16f;
    private float mTextScaleX = 1.0f;
    private float mTextSkewX = 0f;
    private float mLetterSpacing = 0f;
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

    public Paint() {}
    public Paint(int flags) { mFlags = flags; }
    public Paint(Paint p) { set(p); }

    public void reset() {
        mFlags = ANTI_ALIAS_FLAG;
        mColor = Color.WHITE;
        mColorLong = Color.pack(Color.WHITE);
        mTextSize = 16f;
        mTextScaleX = 1.0f;
        mTextSkewX = 0f;
        mLetterSpacing = 0f;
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
        if (p == null) return;
        mFlags = p.mFlags;
        mColor = p.mColor;
        mColorLong = p.mColorLong;
        mTextSize = p.mTextSize;
        mTextScaleX = p.mTextScaleX;
        mTextSkewX = p.mTextSkewX;
        mLetterSpacing = p.mLetterSpacing;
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
    }

    public int getFlags() { return mFlags; }
    public void setFlags(int flags) { mFlags = flags; }
    public int getHinting() { return HINTING_ON; }
    public void setHinting(int mode) {}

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

    public void setShadowLayer(float radius, float dx, float dy, int shadowColor) {
        mShadowRadius = radius; mShadowDx = dx; mShadowDy = dy; mShadowColor = shadowColor;
    }
    public void clearShadowLayer() { mShadowRadius = 0f; mShadowDx = 0f; mShadowDy = 0f; mShadowColor = 0; }
    public float getShadowLayerRadius() { return mShadowRadius; }
    public float getShadowLayerDx() { return mShadowDx; }
    public float getShadowLayerDy() { return mShadowDy; }
    public int getShadowLayerColor() { return mShadowColor; }

    public float measureText(String text) {
        if (text == null || text.isEmpty()) return 0f;
        try {
            float w = com.afw.AfwHost.measureTextTtf(text, mTextSize, mTypeface != null && mTypeface.isBold());
            if (w >= 0f) return w;
        } catch (Throwable ignored) {}
        return AfwFont.measureText(text, mTextSize);
    }

    public float measureText(String text, int start, int end) {
        if (text == null || start >= end) return 0f;
        return measureText(text.substring(Math.max(0, start), Math.min(text.length(), end)));
    }

    public float measureText(char[] text, int index, int count) {
        if (text == null || count <= 0) return 0f;
        return measureText(new String(text, index, count));
    }

    public float measureText(CharSequence text, int start, int end) {
        if (text == null || start >= end) return 0f;
        return measureText(text.subSequence(Math.max(0, start), Math.min(text.length(), end)).toString());
    }

    public void getTextBounds(String text, int start, int end, Rect bounds) {
        if (bounds == null) return;
        float w = measureText(text, start, end);
        bounds.set(0, (int) Math.floor(ascent()), (int) Math.ceil(w), (int) Math.ceil(descent()));
    }

    public void getTextBounds(char[] text, int index, int count, Rect bounds) {
        if (bounds == null) return;
        float w = measureText(text, index, count);
        bounds.set(0, (int) Math.floor(ascent()), (int) Math.ceil(w), (int) Math.ceil(descent()));
    }

    public float ascent() { return -mTextSize * 0.85f; }
    public float descent() { return mTextSize * 0.2f; }

    public float getFontMetrics(FontMetrics metrics) {
        if (metrics != null) {
            metrics.top = -mTextSize * 1.0f;
            metrics.ascent = ascent();
            metrics.descent = descent();
            metrics.bottom = mTextSize * 0.25f;
            metrics.leading = 0f;
        }
        return descent() - ascent();
    }

    public FontMetrics getFontMetrics() {
        FontMetrics fm = new FontMetrics();
        getFontMetrics(fm);
        return fm;
    }

    public int getFontMetricsInt(FontMetricsInt fmi) {
        if (fmi != null) {
            fmi.top = (int) Math.floor(-mTextSize * 1.0f);
            fmi.ascent = (int) Math.floor(ascent());
            fmi.descent = (int) Math.ceil(descent());
            fmi.bottom = (int) Math.ceil(mTextSize * 0.25f);
            fmi.leading = 0;
        }
        return (int) Math.ceil(descent() - ascent());
    }

    public FontMetricsInt getFontMetricsInt() {
        FontMetricsInt fmi = new FontMetricsInt();
        getFontMetricsInt(fmi);
        return fmi;
    }

    public float getFontSpacing() { return mTextSize * 1.25f; }
}
