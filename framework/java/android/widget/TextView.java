package android.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.MovementMethod;
import android.text.method.TransformationMethod;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

public class TextView extends View implements android.view.ViewTreeObserver.OnPreDrawListener {
    public static final int AUTO_SIZE_TEXT_TYPE_NONE = 0;
    public static final int AUTO_SIZE_TEXT_TYPE_UNIFORM = 1;

    public enum BufferType { NORMAL, SPANNABLE, EDITABLE }

    public interface OnEditorActionListener {
        boolean onEditorAction(TextView v, int actionId, KeyEvent event);
    }

    protected CharSequence mText = "";
    protected CharSequence mHint;
    protected final android.text.TextPaint mPaint = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
    protected int mGravity = Gravity.START | Gravity.CENTER_VERTICAL;
    private ColorStateList mTextColor = ColorStateList.valueOf(Color.WHITE);
    private ColorStateList mHintTextColor = ColorStateList.valueOf(0xFF9E9E9E);
    private ColorStateList mLinkTextColor = ColorStateList.valueOf(0xFF448AFF);
    private TransformationMethod mTransformationMethod;
    private MovementMethod mMovementMethod;
    private TextUtils.TruncateAt mEllipsize;
    private int mMaxLines = Integer.MAX_VALUE;
    private int mMinLines = 0;
    private int mMarqueeRepeatLimit = 3;
    private int mInputType = 0;
    private int mImeOptions = 0;
    private int mCompoundDrawablePadding = 0;
    private float mLineSpacingExtra = 0f;
    private float mLineSpacingMultiplier = 1.0f;
    private boolean mIncludeFontPadding = true;
    private boolean mAllCaps = false;
    private boolean mHorizontallyScrolling = false;
    private final Drawable[] mCompoundDrawables = new Drawable[4];
    private InputFilter[] mFilters = new InputFilter[0];
    private List<TextWatcher> mTextWatchers;
    private CharSequence mError;
    private OnEditorActionListener mEditorActionListener;
    private Drawable mTextCursorDrawable;
    private int mAutoSizeTextType = AUTO_SIZE_TEXT_TYPE_NONE;
    private int mAutoSizeStepGranularity = -1;
    private int mAutoSizeMinTextSize = -1;
    private int mAutoSizeMaxTextSize = -1;
    private int[] mAutoSizeTextAvailableSizes = new int[0];

    public TextView(Context ctx) {
        super(ctx);
        int defaultColor = Color.WHITE;
        if (ctx != null && ctx.getTheme() != null) {
            android.util.TypedValue tv = new android.util.TypedValue();
            if (ctx.getTheme().resolveAttribute(0x01010036 /* textColorPrimary */, tv, true)
                    && tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT
                    && tv.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) {
                defaultColor = tv.data | 0xFF000000;
            } else if ((ctx.getTheme().resolveAttribute(0x01010054 /* windowBackground */, tv, true)
                    || ctx.getTheme().resolveAttribute(0x01010031 /* colorBackground */, tv, true))
                    && tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT
                    && tv.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) {
                int r = (tv.data >> 16) & 0xFF;
                int g = (tv.data >> 8) & 0xFF;
                int b = tv.data & 0xFF;
                if (r + g + b > 384) defaultColor = 0xFF212121;
            }
        }
        mTextColor = ColorStateList.valueOf(defaultColor);
        mPaint.setColor(defaultColor);
        mPaint.setTextSize(16f);
    }
    public TextView(Context ctx, AttributeSet attrs) { this(ctx); }
    public TextView(Context ctx, AttributeSet attrs, int defStyleAttr) { this(ctx); }
    public TextView(Context ctx, AttributeSet attrs, int defStyleAttr, int defStyleRes) { this(ctx); }

    public void setText(CharSequence text) {
        mText = (text != null) ? text : "";
        requestLayout();
    }
    public void setText(CharSequence text, BufferType type) { setText(text); }
    public void setText(char[] text, int start, int len) {
        setText(text != null ? new String(text, start, len) : "");
    }
    public void setText(int resId) {
        if (mContext != null && mContext.getResources() != null) setText(mContext.getString(resId));
    }
    public void setText(int resId, BufferType type) { setText(resId); }
    public CharSequence getText() { return mText; }
    public void setEditableFactory(android.text.Editable.Factory factory) {}
    public void setSpannableFactory(android.text.Spannable.Factory factory) {}
    public int length() { return mText != null ? mText.length() : 0; }
    public void append(CharSequence text) {
        if (text != null) { mText = mText.toString() + text.toString(); requestLayout(); }
    }

    public void setHint(CharSequence hint) { mHint = hint; requestLayout(); }
    public void setHint(int resId) {
        if (mContext != null && mContext.getResources() != null) { mHint = mContext.getString(resId); requestLayout(); }
    }
    public CharSequence getHint() { return mHint; }
    public void setHintTextColor(int color) { mHintTextColor = ColorStateList.valueOf(color); }
    public void setHintTextColor(ColorStateList colors) { if (colors != null) mHintTextColor = colors; }
    public ColorStateList getHintTextColors() { return mHintTextColor; }
    public int getCurrentHintTextColor() { return mHintTextColor != null ? mHintTextColor.getDefaultColor() : 0xFF9E9E9E; }

    public void setTextColor(int color) {
        mTextColor = ColorStateList.valueOf(color);
        mPaint.setColor(color);
        invalidate();
    }
    public void setTextColor(ColorStateList colors) {
        if (colors != null) {
            mTextColor = colors;
            mPaint.setColor(colors.getDefaultColor());
            invalidate();
        }
    }
    public ColorStateList getTextColors() { return mTextColor; }
    public int getCurrentTextColor() { return mPaint.getColor(); }

    public void setLinkTextColor(int color) { mLinkTextColor = ColorStateList.valueOf(color); }
    public void setLinkTextColor(ColorStateList colors) { if (colors != null) mLinkTextColor = colors; }
    public ColorStateList getLinkTextColors() { return mLinkTextColor; }
    public void setAutoLinkMask(int mask) {}
    public void setLinksClickable(boolean whether) {}
    public void setHighlightColor(int color) {}
    public void setCursorVisible(boolean visible) {}
    public Drawable getTextCursorDrawable() { return mTextCursorDrawable; }
    public void setTextCursorDrawable(Drawable textCursorDrawable) { mTextCursorDrawable = textCursorDrawable; }
    public void setTextCursorDrawable(int textCursorDrawable) {
        mTextCursorDrawable = (mContext != null && mContext.getResources() != null && textCursorDrawable != 0)
            ? mContext.getDrawable(textCursorDrawable) : null;
    }

    private void applyTextSize(float size) { if (mPaint.getTextSize() != size) { mPaint.setTextSize(size); requestLayout(); } }
    public void setTextSize(float size) { applyTextSize(size); }
    public void setTextSize(int unit, float size) { applyTextSize(size); }
    public float getTextSize() { return mPaint.getTextSize(); }
    public float getLetterSpacing() { return mPaint.getLetterSpacing(); }
    public void setLetterSpacing(float letterSpacing) { mPaint.setLetterSpacing(letterSpacing); requestLayout(); }

    public int getAutoSizeTextType() { return mAutoSizeTextType; }
    public int getAutoSizeStepGranularity() { return mAutoSizeStepGranularity; }
    public int getAutoSizeMinTextSize() { return mAutoSizeMinTextSize; }
    public int getAutoSizeMaxTextSize() { return mAutoSizeMaxTextSize; }
    public int[] getAutoSizeTextAvailableSizes() { return mAutoSizeTextAvailableSizes.clone(); }

    private int applyAutoSizeUnitPx(int unit, float value) {
        if (mContext != null && mContext.getResources() != null) {
            return Math.round(android.util.TypedValue.applyDimension(
                unit, value, mContext.getResources().getDisplayMetrics()));
        }
        return Math.round(value);
    }

    private void rebuildAutoSizeSteps(int minPx, int maxPx, int stepPx) {
        int count = Math.min(256, ((maxPx - minPx) / stepPx) + 1);
        int[] sizes = new int[count];
        for (int i = 0; i < count; i++) sizes[i] = minPx + i * stepPx;
        mAutoSizeTextAvailableSizes = sizes;
    }

    public void setAutoSizeTextTypeWithDefaults(int autoSizeTextType) {
        if (autoSizeTextType == AUTO_SIZE_TEXT_TYPE_NONE) {
            mAutoSizeTextType = AUTO_SIZE_TEXT_TYPE_NONE;
            mAutoSizeMinTextSize = -1;
            mAutoSizeMaxTextSize = -1;
            mAutoSizeStepGranularity = -1;
            mAutoSizeTextAvailableSizes = new int[0];
        } else if (autoSizeTextType == AUTO_SIZE_TEXT_TYPE_UNIFORM) {
            int minPx = applyAutoSizeUnitPx(android.util.TypedValue.COMPLEX_UNIT_SP, 12f);
            int maxPx = applyAutoSizeUnitPx(android.util.TypedValue.COMPLEX_UNIT_SP, 112f);
            int stepPx = Math.max(1, applyAutoSizeUnitPx(android.util.TypedValue.COMPLEX_UNIT_PX, 1f));
            mAutoSizeTextType = AUTO_SIZE_TEXT_TYPE_UNIFORM;
            mAutoSizeMinTextSize = minPx;
            mAutoSizeMaxTextSize = Math.max(minPx + stepPx, maxPx);
            mAutoSizeStepGranularity = stepPx;
            rebuildAutoSizeSteps(mAutoSizeMinTextSize, mAutoSizeMaxTextSize, mAutoSizeStepGranularity);
        } else {
            throw new IllegalArgumentException("Unknown auto-size text type: " + autoSizeTextType);
        }
    }

    public void setAutoSizeTextTypeUniformWithConfiguration(
            int autoSizeMinTextSize, int autoSizeMaxTextSize, int autoSizeStepGranularity, int unit) {
        int minPx = applyAutoSizeUnitPx(unit, autoSizeMinTextSize);
        int maxPx = applyAutoSizeUnitPx(unit, autoSizeMaxTextSize);
        int stepPx = applyAutoSizeUnitPx(unit, autoSizeStepGranularity);
        if (minPx <= 0) throw new IllegalArgumentException("Minimum auto-size text size (" + minPx + "px) is less or equal to (0px)");
        if (maxPx <= minPx) throw new IllegalArgumentException("Maximum auto-size text size (" + maxPx + "px) is less or equal to minimum auto-size text size (" + minPx + "px)");
        if (stepPx <= 0) throw new IllegalArgumentException("The auto-size step granularity (" + stepPx + "px) is less or equal to (0px)");
        mAutoSizeTextType = AUTO_SIZE_TEXT_TYPE_UNIFORM;
        mAutoSizeMinTextSize = minPx;
        mAutoSizeMaxTextSize = maxPx;
        mAutoSizeStepGranularity = stepPx;
        rebuildAutoSizeSteps(minPx, maxPx, stepPx);
    }

    public void setAutoSizeTextTypeUniformWithPresetSizes(int[] presetSizes, int unit) {
        if (presetSizes == null || presetSizes.length == 0) {
            setAutoSizeTextTypeWithDefaults(AUTO_SIZE_TEXT_TYPE_NONE);
            return;
        }
        java.util.TreeSet<Integer> unique = new java.util.TreeSet<>();
        for (int raw : presetSizes) {
            int px = applyAutoSizeUnitPx(unit, raw);
            if (px > 0) unique.add(px);
        }
        if (unique.isEmpty()) {
            throw new IllegalArgumentException("None of the preset sizes is valid");
        }
        int[] clean = new int[unique.size()];
        int idx = 0;
        for (int px : unique) clean[idx++] = px;
        mAutoSizeTextType = AUTO_SIZE_TEXT_TYPE_UNIFORM;
        mAutoSizeTextAvailableSizes = clean;
        mAutoSizeMinTextSize = clean[0];
        mAutoSizeMaxTextSize = clean[clean.length - 1];
        mAutoSizeStepGranularity = -1;
    }
    public void setTypeface(Typeface tf) { mPaint.setTypeface(tf); }
    public void setTypeface(Typeface tf, int style) { mPaint.setTypeface(Typeface.create(tf, style)); }
    public Typeface getTypeface() { return mPaint.getTypeface(); }
    public android.text.TextPaint getPaint() { return mPaint; }
    public void setPaintFlags(int flags) { mPaint.setFlags(flags); }
    public int getPaintFlags() { return mPaint.getFlags(); }

    public void setGravity(int gravity) { mGravity = gravity; }
    public int getGravity() { return mGravity; }

    public void setMaxLines(int maxLines) { mMaxLines = maxLines; }
    public int getMaxLines() { return mMaxLines; }
    public void setMinLines(int minLines) { mMinLines = minLines; }
    public int getMinLines() { return mMinLines; }
    public void setLines(int lines) { mMinLines = lines; mMaxLines = lines; }
    public void setSingleLine() { setSingleLine(true); }
    public void setSingleLine(boolean singleLine) { mMaxLines = singleLine ? 1 : Integer.MAX_VALUE; }
    public void setEllipsize(TextUtils.TruncateAt where) { mEllipsize = where; }
    public TextUtils.TruncateAt getEllipsize() { return mEllipsize; }
    public void setMarqueeRepeatLimit(int marqueeLimit) { mMarqueeRepeatLimit = marqueeLimit; }
    public int getMarqueeRepeatLimit() { return mMarqueeRepeatLimit; }
    public void setHorizontallyScrolling(boolean whether) { mHorizontallyScrolling = whether; }
    public boolean isHorizontallyScrollable() { return mHorizontallyScrolling; }

    public void setLineSpacing(float add, float mult) {
        mLineSpacingExtra = add;
        mLineSpacingMultiplier = mult;
    }
    public float getLineSpacingExtra() { return mLineSpacingExtra; }
    public float getLineSpacingMultiplier() { return mLineSpacingMultiplier; }
    public int getLineHeight() { return Math.max(1, (int) Math.ceil(mPaint.getTextSize() * 1.35f * mLineSpacingMultiplier + mLineSpacingExtra)); }
    public int getLineCount() {
        String s = mText.toString();
        return s.isEmpty() ? 0 : s.split("\n", -1).length;
    }

    public final android.text.Layout getLayout() {
        int w = getWidth() - getCompoundPaddingLeft() - getCompoundPaddingRight();
        if (w <= 0 || mText == null) return null;
        try {
            return android.text.StaticLayout.Builder.obtain(mText, 0, mText.length(), mPaint, w).build();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public int getLineBounds(int line, android.graphics.Rect bounds) {
        int lh = getLineHeight();
        int top = getExtendedPaddingTop() + Math.max(0, line) * lh;
        if (bounds != null) {
            bounds.set(getCompoundPaddingLeft(), top, Math.max(getCompoundPaddingLeft(), getWidth() - getCompoundPaddingRight()), top + lh);
        }
        return (int) Math.ceil(top - mPaint.ascent());
    }

    public int getHighlightColor() { return 0x6633B5E5; }
    public int getSelectionStart() {
        return mText != null ? android.text.Selection.getSelectionStart(mText) : -1;
    }
    public int getSelectionEnd() {
        return mText != null ? android.text.Selection.getSelectionEnd(mText) : -1;
    }
    public boolean hasSelection() {
        int s = getSelectionStart(), e = getSelectionEnd();
        return s >= 0 && e >= 0 && s != e;
    }

    @Override
    public int getBaseline() {
        return (int) Math.ceil(mPadTop - mPaint.ascent());
    }

    public void setAllCaps(boolean allCaps) { mAllCaps = allCaps; }
    public boolean isAllCaps() { return mAllCaps; }
    public void setIncludeFontPadding(boolean includepad) { mIncludeFontPadding = includepad; }
    public boolean getIncludeFontPadding() { return mIncludeFontPadding; }
    public void setTextAppearance(int resId) {}
    public void setTextAppearance(Context context, int resId) {}

    public TransformationMethod getTransformationMethod() { return mTransformationMethod; }
    public void setTransformationMethod(TransformationMethod method) { mTransformationMethod = method; }
    public MovementMethod getMovementMethod() { return mMovementMethod; }
    public void setMovementMethod(MovementMethod movement) { mMovementMethod = movement; }
    private android.text.method.KeyListener mKeyListener;
    public final android.text.method.KeyListener getKeyListener() { return mKeyListener; }
    public void setKeyListener(android.text.method.KeyListener input) { mKeyListener = input; }

    public void setCompoundDrawables(Drawable left, Drawable top, Drawable right, Drawable bottom) {
        mCompoundDrawables[0] = left;
        mCompoundDrawables[1] = top;
        mCompoundDrawables[2] = right;
        mCompoundDrawables[3] = bottom;
    }
    public void setCompoundDrawablesWithIntrinsicBounds(Drawable left, Drawable top, Drawable right, Drawable bottom) {
        setCompoundDrawables(left, top, right, bottom);
    }
    public void setCompoundDrawablesWithIntrinsicBounds(int left, int top, int right, int bottom) {
        if (mContext == null || mContext.getResources() == null) return;
        android.content.res.Resources r = mContext.getResources();
        setCompoundDrawables(
            left != 0 ? r.getDrawable(left) : null,
            top != 0 ? r.getDrawable(top) : null,
            right != 0 ? r.getDrawable(right) : null,
            bottom != 0 ? r.getDrawable(bottom) : null
        );
    }
    public void setCompoundDrawablesRelative(Drawable start, Drawable top, Drawable end, Drawable bottom) {
        setCompoundDrawables(start, top, end, bottom);
    }
    public void setCompoundDrawablesRelativeWithIntrinsicBounds(Drawable start, Drawable top, Drawable end, Drawable bottom) {
        setCompoundDrawables(start, top, end, bottom);
    }
    public void setCompoundDrawablesRelativeWithIntrinsicBounds(int start, int top, int end, int bottom) {
        setCompoundDrawablesWithIntrinsicBounds(start, top, end, bottom);
    }
    public Drawable[] getCompoundDrawables() {
        return new Drawable[] { mCompoundDrawables[0], mCompoundDrawables[1], mCompoundDrawables[2], mCompoundDrawables[3] };
    }
    public Drawable[] getCompoundDrawablesRelative() { return getCompoundDrawables(); }
    public void setCompoundDrawablePadding(int pad) { mCompoundDrawablePadding = pad; }
    public int getCompoundDrawablePadding() { return mCompoundDrawablePadding; }
    public int getCompoundPaddingLeft() {
        Drawable d = mCompoundDrawables[0];
        return d == null ? mPadLeft : mPadLeft + mCompoundDrawablePadding + Math.max(0, d.getBounds().width() > 0 ? d.getBounds().width() : d.getIntrinsicWidth());
    }
    public int getCompoundPaddingTop() {
        Drawable d = mCompoundDrawables[1];
        return d == null ? mPadTop : mPadTop + mCompoundDrawablePadding + Math.max(0, d.getBounds().height() > 0 ? d.getBounds().height() : d.getIntrinsicHeight());
    }
    public int getCompoundPaddingRight() {
        Drawable d = mCompoundDrawables[2];
        return d == null ? mPadRight : mPadRight + mCompoundDrawablePadding + Math.max(0, d.getBounds().width() > 0 ? d.getBounds().width() : d.getIntrinsicWidth());
    }
    public int getCompoundPaddingBottom() {
        Drawable d = mCompoundDrawables[3];
        return d == null ? mPadBottom : mPadBottom + mCompoundDrawablePadding + Math.max(0, d.getBounds().height() > 0 ? d.getBounds().height() : d.getIntrinsicHeight());
    }
    public int getCompoundPaddingStart() { return getCompoundPaddingLeft(); }
    public int getCompoundPaddingEnd() { return getCompoundPaddingRight(); }
    public int getExtendedPaddingTop() { return getCompoundPaddingTop(); }
    public int getExtendedPaddingBottom() { return getCompoundPaddingBottom(); }
    public int getTotalPaddingLeft() { return getCompoundPaddingLeft(); }
    public int getTotalPaddingTop() { return getExtendedPaddingTop(); }
    public int getTotalPaddingRight() { return getCompoundPaddingRight(); }
    public int getTotalPaddingBottom() { return getExtendedPaddingBottom(); }
    public int getTotalPaddingStart() { return getCompoundPaddingStart(); }
    public int getTotalPaddingEnd() { return getCompoundPaddingEnd(); }
    public void setCompoundDrawableTintList(ColorStateList tint) {}
    public ColorStateList getCompoundDrawableTintList() { return null; }
    public void setCompoundDrawableTintMode(android.graphics.PorterDuff.Mode tintMode) {}
    public android.graphics.PorterDuff.Mode getCompoundDrawableTintMode() { return null; }

    public void addTextChangedListener(TextWatcher watcher) {
        if (watcher == null) return;
        if (mTextWatchers == null) mTextWatchers = new ArrayList<>();
        if (!mTextWatchers.contains(watcher)) mTextWatchers.add(watcher);
    }
    public void removeTextChangedListener(TextWatcher watcher) {
        if (mTextWatchers != null) mTextWatchers.remove(watcher);
    }
    public void setInputType(int type) { mInputType = type; }
    public int getInputType() { return mInputType; }
    public void setImeOptions(int imeOptions) { mImeOptions = imeOptions; }
    public int getImeOptions() { return mImeOptions; }
    public void setOnEditorActionListener(OnEditorActionListener l) { mEditorActionListener = l; }
    public void setFilters(InputFilter[] filters) { mFilters = filters != null ? filters : new InputFilter[0]; }
    public InputFilter[] getFilters() { return mFilters; }
    public void setError(CharSequence error) { mError = error; }
    public void setError(CharSequence error, Drawable icon) { mError = error; }
    public CharSequence getError() { return mError; }
    public void setMaxWidth(int maxPixels) {}
    public void setMinWidth(int minPixels) { setMinimumWidth(minPixels); }
    public void setMaxHeight(int maxPixels) {}
    public void setMinHeight(int minPixels) { setMinimumHeight(minPixels); }
    public void setTextIsSelectable(boolean selectable) {}
    private boolean mShowSoftInputOnFocus = true;
    public void setShowSoftInputOnFocus(boolean show) { mShowSoftInputOnFocus = show; }
    public boolean getShowSoftInputOnFocus() { return mShowSoftInputOnFocus; }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        String s = mText.toString();
        if (s.isEmpty() && mHint != null) s = mHint.toString();
        String[] lines = s.isEmpty() ? new String[]{""} : s.split("\n", -1);
        float maxW = 0f;
        for (String line : lines) maxW = Math.max(maxW, mPaint.measureText(line));
        float asc = -mPaint.ascent();
        float desc = mPaint.descent();
        float glyphH = asc + desc;
        float lineH = Math.max(mPaint.getTextSize() * 1.25f, glyphH);
        int dwL = mCompoundDrawables[0] != null ? Math.max(24, mCompoundDrawables[0].getIntrinsicWidth()) : 0;
        int dwT = mCompoundDrawables[1] != null ? Math.max(24, mCompoundDrawables[1].getIntrinsicWidth()) : 0;
        int dwR = mCompoundDrawables[2] != null ? Math.max(24, mCompoundDrawables[2].getIntrinsicWidth()) : 0;
        int dwB = mCompoundDrawables[3] != null ? Math.max(24, mCompoundDrawables[3].getIntrinsicWidth()) : 0;
        int dhL = mCompoundDrawables[0] != null ? Math.max(24, mCompoundDrawables[0].getIntrinsicHeight()) : 0;
        int dhT = mCompoundDrawables[1] != null ? Math.max(24, mCompoundDrawables[1].getIntrinsicHeight()) : 0;
        int dhR = mCompoundDrawables[2] != null ? Math.max(24, mCompoundDrawables[2].getIntrinsicHeight()) : 0;
        int dhB = mCompoundDrawables[3] != null ? Math.max(24, mCompoundDrawables[3].getIntrinsicHeight()) : 0;
        int textW = s.isEmpty() ? 0 : ((int) Math.ceil(maxW) + 8);
        int textH = s.isEmpty() ? 0 : ((int) Math.ceil(lines.length * lineH) + 6);
        int contentW = Math.max(textW + dwL + dwR, Math.max(dwT, dwB));
        int contentH = Math.max(textH + dhT + dhB, Math.max(dhL, dhR));
        if (contentW == 0) contentW = 8;
        if (contentH == 0) contentH = (int) Math.ceil(lineH) + 6;
        int wantW = Math.max(mMinWidth, contentW + mPadLeft + mPadRight);
        int wantH = Math.max(mMinHeight, contentH + mPadTop + mPadBottom);
        setMeasuredDimension(resolveSize(wantW, widthSpec), resolveSize(wantH, heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (mCompoundDrawables[0] != null) {
            Drawable d = mCompoundDrawables[0];
            int dw = Math.min(w, Math.max(16, d.getIntrinsicWidth()));
            int dh = Math.min(h, Math.max(16, d.getIntrinsicHeight()));
            int y = (h - dh) / 2;
            int x = mText.length() == 0 ? (w - dw) / 2 : mPadLeft;
            d.setBounds(x, y, x + dw, y + dh);
            d.draw(canvas);
        }
        if (mCompoundDrawables[1] != null) {
            Drawable d = mCompoundDrawables[1];
            int dw = Math.min(w, Math.max(16, d.getIntrinsicWidth()));
            int dh = Math.min(h, Math.max(16, d.getIntrinsicHeight()));
            int x = (w - dw) / 2;
            int y = mPadTop;
            d.setBounds(x, y, x + dw, y + dh);
            d.draw(canvas);
        }
        if (mCompoundDrawables[2] != null) {
            Drawable d = mCompoundDrawables[2];
            int dw = Math.min(w, Math.max(16, d.getIntrinsicWidth()));
            int dh = Math.min(h, Math.max(16, d.getIntrinsicHeight()));
            int x = Math.max(0, w - mPadRight - dw);
            int y = (h - dh) / 2;
            d.setBounds(x, y, x + dw, y + dh);
            d.draw(canvas);
        }
        if (mCompoundDrawables[3] != null) {
            Drawable d = mCompoundDrawables[3];
            int dw = Math.min(w, Math.max(16, d.getIntrinsicWidth()));
            int dh = Math.min(h, Math.max(16, d.getIntrinsicHeight()));
            int x = (w - dw) / 2;
            int y = Math.max(0, h - mPadBottom - dh);
            d.setBounds(x, y, x + dw, y + dh);
            d.draw(canvas);
        }
        String s = mText.toString();
        boolean drawingHint = false;
        if (s.isEmpty()) {
            if (mHint == null || mHint.length() == 0) return;
            s = mHint.toString();
            drawingHint = true;
        }
        if (mAllCaps && !drawingHint) s = s.toUpperCase();
        int savedColor = mPaint.getColor();
        if (drawingHint) mPaint.setColor(getCurrentHintTextColor());
        String[] lines = s.split("\n", -1);
        float asc = -mPaint.ascent();
        float desc = mPaint.descent();
        float glyphH = asc + desc;
        float lineH = Math.max(mPaint.getTextSize() * 1.25f, glyphH);
        float totalH = (lines.length == 1) ? glyphH : (lines.length * lineH);
        float availW = Math.max(0, w - mPadLeft - mPadRight);
        float availH = Math.max(0, h - mPadTop - mPadBottom);
        float startY = mPadTop + asc;
        if ((mGravity & Gravity.CENTER_VERTICAL) == Gravity.CENTER_VERTICAL) {
            startY = mPadTop + Math.max(0f, (availH - totalH) * 0.5f) + asc;
        }
        boolean viewRtl = isLayoutRtl();
        int relH = mGravity & Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK;
        int absH = mGravity & Gravity.HORIZONTAL_GRAVITY_MASK;
        if (relH == Gravity.START) absH = viewRtl ? Gravity.RIGHT : Gravity.LEFT;
        else if (relH == Gravity.END) absH = viewRtl ? Gravity.LEFT : Gravity.RIGHT;
        boolean isStartOrNone = (absH == Gravity.NO_GRAVITY) || (relH == Gravity.START);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            float tw = mPaint.measureText(line);
            float x = mPadLeft;
            if (absH == Gravity.CENTER_HORIZONTAL) {
                x = mPadLeft + (availW - tw) * 0.5f;
            } else if (absH == Gravity.RIGHT || (isStartOrNone && (viewRtl || isRtlText(line)))) {
                x = Math.max(mPadLeft, w - mPadRight - tw);
            }
            canvas.drawText(line, x, startY + i * lineH, mPaint);
        }
        if (drawingHint) mPaint.setColor(savedColor);
    }

    @Override
    public boolean onPreDraw() {
        return true;
    }

    private static boolean isRtlText(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 0x0590 && c <= 0x08FF) || (c >= 0xFB1D && c <= 0xFEFC)) return true;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) return false;
        }
        return false;
    }
}
