package android.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

public class ProgressBar extends View {
    protected int mMin = 0;
    protected int mMax = 100;
    protected int mProgress = 0;
    protected int mSecondaryProgress = 0;
    protected boolean mIndeterminate = false;
    protected Drawable mProgressDrawable;
    protected Drawable mIndeterminateDrawable;
    protected ColorStateList mProgressTintList;
    protected ColorStateList mIndeterminateTintList;
    protected PorterDuff.Mode mProgressTintMode;
    protected PorterDuff.Mode mIndeterminateTintMode;
    protected final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public ProgressBar(Context ctx) {
        super(ctx);
        setMinimumHeight(24);
    }
    public ProgressBar(Context ctx, AttributeSet attrs) { this(ctx); }
    public ProgressBar(Context ctx, AttributeSet attrs, int defStyleAttr) { this(ctx); }
    public ProgressBar(Context ctx, AttributeSet attrs, int defStyleAttr, int defStyleRes) { this(ctx); }

    public int getMin() { return mMin; }
    public void setMin(int min) { mMin = min; if (mProgress < mMin) mProgress = mMin; }
    public int getMax() { return mMax; }
    public void setMax(int max) { mMax = Math.max(1, max); if (mProgress > mMax) mProgress = mMax; }
    public int getProgress() { return mProgress; }
    public void setProgress(int progress) { mProgress = Math.max(mMin, Math.min(mMax, progress)); }
    public void setProgress(int progress, boolean animate) { setProgress(progress); }
    public int getSecondaryProgress() { return mSecondaryProgress; }
    public void setSecondaryProgress(int secondaryProgress) { mSecondaryProgress = Math.max(mMin, Math.min(mMax, secondaryProgress)); }
    public void incrementProgressBy(int diff) { setProgress(mProgress + diff); }
    public void incrementSecondaryProgressBy(int diff) { setSecondaryProgress(mSecondaryProgress + diff); }

    public boolean isIndeterminate() { return mIndeterminate; }
    public void setIndeterminate(boolean indeterminate) { mIndeterminate = indeterminate; }

    public Drawable getProgressDrawable() { return mProgressDrawable; }
    public void setProgressDrawable(Drawable d) {
        mProgressDrawable = d;
        if (d != null) d.setCallback(this);
    }
    public void setProgressDrawableTiled(Drawable d) { setProgressDrawable(d); }

    public Drawable getIndeterminateDrawable() { return mIndeterminateDrawable; }
    public void setIndeterminateDrawable(Drawable d) {
        mIndeterminateDrawable = d;
        if (d != null) d.setCallback(this);
    }
    public void setIndeterminateDrawableTiled(Drawable d) { setIndeterminateDrawable(d); }

    public Drawable getCurrentDrawable() {
        return mIndeterminate ? mIndeterminateDrawable : mProgressDrawable;
    }

    public void setProgressTintList(ColorStateList tint) { mProgressTintList = tint; }
    public ColorStateList getProgressTintList() { return mProgressTintList; }
    public void setProgressTintMode(PorterDuff.Mode tintMode) { mProgressTintMode = tintMode; }
    public PorterDuff.Mode getProgressTintMode() { return mProgressTintMode; }
    public void setIndeterminateTintList(ColorStateList tint) { mIndeterminateTintList = tint; }
    public ColorStateList getIndeterminateTintList() { return mIndeterminateTintList; }
    public void setIndeterminateTintMode(PorterDuff.Mode tintMode) { mIndeterminateTintMode = tintMode; }
    public PorterDuff.Mode getIndeterminateTintMode() { return mIndeterminateTintMode; }

    @Override
    protected void onDraw(Canvas canvas) {
        Drawable cur = getCurrentDrawable();
        if (cur != null) {
            cur.setBounds(mPadLeft, mPadTop, getWidth() - mPadRight, getHeight() - mPadBottom);
            cur.draw(canvas);
            return;
        }
        int w = getWidth() - mPadLeft - mPadRight;
        int h = getHeight();
        int cy = h / 2;
        int trackH = 8;
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(0xFF374151);
        canvas.drawRoundRect(mPadLeft, cy - trackH / 2f, mPadLeft + w, cy + trackH / 2f, 4f, 4f, mPaint);
        float frac = (float) mProgress / (float) Math.max(1, mMax);
        mPaint.setColor(0xFF38BDF8);
        canvas.drawRoundRect(mPadLeft, cy - trackH / 2f, mPadLeft + w * frac, cy + trackH / 2f, 4f, 4f, mPaint);
    }
}
