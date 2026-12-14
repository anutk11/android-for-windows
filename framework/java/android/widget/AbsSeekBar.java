package android.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;

/**
 * Clean-room AOSP-conformant android.widget.AbsSeekBar extending ProgressBar.
 */
public abstract class AbsSeekBar extends ProgressBar {
    protected Drawable mThumb;
    protected ColorStateList mThumbTintList;
    protected PorterDuff.Mode mThumbTintMode;
    protected BlendMode mThumbTintBlendMode;
    protected Drawable mTickMark;
    protected ColorStateList mTickMarkTintList;
    protected PorterDuff.Mode mTickMarkTintMode;
    protected BlendMode mTickMarkTintBlendMode;
    protected int mThumbOffset = 0;
    protected boolean mSplitTrack = false;
    protected int mKeyProgressIncrement = 1;

    public AbsSeekBar(Context context) {
        super(context);
        mClickable = true;
        setMinimumHeight(36);
        setPadding(12, 6, 12, 6);
    }

    public AbsSeekBar(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public AbsSeekBar(Context context, AttributeSet attrs, int defStyleAttr) {
        this(context, attrs, defStyleAttr, 0);
    }

    public AbsSeekBar(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        mClickable = true;
        setMinimumHeight(36);
        setPadding(12, 6, 12, 6);
    }

    public void setThumb(Drawable thumb) { mThumb = thumb; invalidate(); }
    public Drawable getThumb() { return mThumb; }
    public void setThumbTintList(ColorStateList tint) { mThumbTintList = tint; invalidate(); }
    public ColorStateList getThumbTintList() { return mThumbTintList; }
    public void setThumbTintMode(PorterDuff.Mode tintMode) { mThumbTintMode = tintMode; invalidate(); }
    public PorterDuff.Mode getThumbTintMode() { return mThumbTintMode; }
    public void setThumbTintBlendMode(BlendMode blendMode) { mThumbTintBlendMode = blendMode; invalidate(); }
    public BlendMode getThumbTintBlendMode() { return mThumbTintBlendMode; }
    public int getThumbOffset() { return mThumbOffset; }
    public void setThumbOffset(int thumbOffset) { mThumbOffset = thumbOffset; markDirtyForFrame(); }
    public void setSplitTrack(boolean splitTrack) { mSplitTrack = splitTrack; markDirtyForFrame(); }
    public boolean getSplitTrack() { return mSplitTrack; }
    public void setTickMark(Drawable tickMark) { mTickMark = tickMark; invalidate(); }
    public Drawable getTickMark() { return mTickMark; }
    public void setTickMarkTintList(ColorStateList tint) { mTickMarkTintList = tint; }
    public ColorStateList getTickMarkTintList() { return mTickMarkTintList; }
    public void setTickMarkTintMode(PorterDuff.Mode tintMode) { mTickMarkTintMode = tintMode; }
    public PorterDuff.Mode getTickMarkTintMode() { return mTickMarkTintMode; }
    public void setTickMarkTintBlendMode(BlendMode blendMode) { mTickMarkTintBlendMode = blendMode; markDirtyForFrame(); }
    public BlendMode getTickMarkTintBlendMode() { return mTickMarkTintBlendMode; }
    public void setKeyProgressIncrement(int increment) { mKeyProgressIncrement = Math.abs(increment); }
    public int getKeyProgressIncrement() { return mKeyProgressIncrement; }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth() - mPadLeft - mPadRight;
        float frac = (float) mProgress / (float) Math.max(1, mMax);
        float tx = mPadLeft + w * frac;
        float ty = getHeight() * 0.5f;
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(0xFFFFFFFF);
        canvas.drawCircle(tx, ty, 10f, mPaint);
    }

    public CharSequence getAccessibilityClassName() {
        return AbsSeekBar.class.getName();
    }
}
