package android.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.util.AttributeSet;

/**
 * Clean-room AOSP-conformant android.widget.Switch extending CompoundButton.
 */
public class Switch extends CompoundButton {
    private Drawable mThumbDrawable;
    private Drawable mTrackDrawable;
    private ColorStateList mThumbTintList;
    private ColorStateList mTrackTintList;
    private PorterDuff.Mode mThumbTintMode;
    private PorterDuff.Mode mTrackTintMode;
    private BlendMode mThumbTintBlendMode;
    private BlendMode mTrackTintBlendMode;
    private CharSequence mTextOn = "";
    private CharSequence mTextOff = "";
    private boolean mShowText = false;
    private boolean mSplitTrack = false;
    private int mSwitchPadding = 0;
    private int mSwitchMinWidth = 0;
    private int mThumbTextPadding = 0;
    private final Paint mSwitchPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public Switch(Context context) { super(context); setPadding(8, 8, 56, 8); }
    public Switch(Context context, AttributeSet attrs) { super(context, attrs); setPadding(8, 8, 56, 8); }
    public Switch(Context context, AttributeSet attrs, int defStyleAttr) { super(context, attrs, defStyleAttr); setPadding(8, 8, 56, 8); }
    public Switch(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        setPadding(8, 8, 56, 8);
    }

    public void setSwitchTextAppearance(Context context, int resid) {}
    public void setSwitchTypeface(Typeface tf, int style) {}
    public void setSwitchTypeface(Typeface tf) {}
    public void setSwitchPadding(int pixels) { mSwitchPadding = pixels; }
    public int getSwitchPadding() { return mSwitchPadding; }
    public void setSwitchMinWidth(int pixels) { mSwitchMinWidth = pixels; }
    public int getSwitchMinWidth() { return mSwitchMinWidth; }
    public void setThumbTextPadding(int pixels) { mThumbTextPadding = pixels; }
    public int getThumbTextPadding() { return mThumbTextPadding; }
    public void setTrackDrawable(Drawable track) { mTrackDrawable = track; invalidate(); }
    public void setTrackResource(int resId) {}
    public Drawable getTrackDrawable() { return mTrackDrawable; }
    public void setTrackIcon(Icon icon) {}
    public void setTrackTintList(ColorStateList tint) { mTrackTintList = tint; invalidate(); }
    public ColorStateList getTrackTintList() { return mTrackTintList; }
    public void setTrackTintMode(PorterDuff.Mode tintMode) { mTrackTintMode = tintMode; invalidate(); }
    public PorterDuff.Mode getTrackTintMode() { return mTrackTintMode; }
    public void setTrackTintBlendMode(BlendMode blendMode) { mTrackTintBlendMode = blendMode; invalidate(); }
    public BlendMode getTrackTintBlendMode() { return mTrackTintBlendMode; }
    public void setThumbDrawable(Drawable thumb) { mThumbDrawable = thumb; invalidate(); }
    public void setThumbResource(int resId) {}
    public Drawable getThumbDrawable() { return mThumbDrawable; }
    public void setThumbIcon(Icon icon) {}
    public void setThumbTintList(ColorStateList tint) { mThumbTintList = tint; invalidate(); }
    public ColorStateList getThumbTintList() { return mThumbTintList; }
    public void setThumbTintMode(PorterDuff.Mode tintMode) { mThumbTintMode = tintMode; invalidate(); }
    public PorterDuff.Mode getThumbTintMode() { return mThumbTintMode; }
    public void setThumbTintBlendMode(BlendMode blendMode) { mThumbTintBlendMode = blendMode; invalidate(); }
    public BlendMode getThumbTintBlendMode() { return mThumbTintBlendMode; }
    public void setSplitTrack(boolean splitTrack) { mSplitTrack = splitTrack; }
    public boolean getSplitTrack() { return mSplitTrack; }
    public CharSequence getTextOn() { return mTextOn; }
    public void setTextOn(CharSequence textOn) { mTextOn = textOn; }
    public CharSequence getTextOff() { return mTextOff; }
    public void setTextOff(CharSequence textOff) { mTextOff = textOff; }
    public void setShowText(boolean showText) { mShowText = showText; }
    public boolean getShowText() { return mShowText; }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cy = getHeight() * 0.5f;
        float right = Math.max(46f, getWidth() - 6f);
        float left = right - 40f;
        mSwitchPaint.setStyle(Paint.Style.FILL);
        mSwitchPaint.setColor(mChecked ? 0xFF3B82F6 : 0xFF4B5563);
        canvas.drawRoundRect(left, cy - 10f, right, cy + 10f, 10f, 10f, mSwitchPaint);
        mSwitchPaint.setColor(0xFFFFFFFF);
        float thumbX = mChecked ? (right - 10f) : (left + 10f);
        canvas.drawCircle(thumbX, cy, 8f, mSwitchPaint);
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return Switch.class.getName();
    }
}
