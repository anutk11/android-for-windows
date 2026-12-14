package android.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.util.AttributeSet;
import android.view.View;

public class ImageView extends View {
    public enum ScaleType {
        MATRIX(0),
        FIT_XY(1),
        FIT_START(2),
        FIT_CENTER(3),
        FIT_END(4),
        CENTER(5),
        CENTER_CROP(6),
        CENTER_INSIDE(7);
        final int nativeInt;
        ScaleType(int ni) { nativeInt = ni; }
    }

    private Bitmap mBitmap;
    private Drawable mDrawable;
    private ScaleType mScaleType = ScaleType.FIT_CENTER;
    private Matrix mMatrix = null;
    private ColorFilter mColorFilter;
    private ColorStateList mTintList;
    private PorterDuff.Mode mTintMode;
    private int mImageAlpha = 255;
    private int mLevel = 0;
    private boolean mAdjustViewBounds = false;
    private int mMaxWidth = Integer.MAX_VALUE;
    private int mMaxHeight = Integer.MAX_VALUE;

    public ImageView(Context ctx) { super(ctx); }
    public ImageView(Context ctx, AttributeSet attrs) { super(ctx, attrs); }
    public ImageView(Context ctx, AttributeSet attrs, int defStyleAttr) { super(ctx, attrs, defStyleAttr); }

    public void setImageBitmap(Bitmap bm) {
        if (mDrawable != null && mDrawable.getCallback() == this) mDrawable.setCallback(null);
        mBitmap = bm; mDrawable = null; requestLayout();
    }
    public void setImageDrawable(Drawable d) { applyImageDrawable(d); }
    private void applyImageDrawable(Drawable d) {
        if (mDrawable != null && mDrawable.getCallback() == this) mDrawable.setCallback(null);
        mDrawable = d; mBitmap = null;
        if (d != null) d.setCallback(this);
        requestLayout();
    }
    public void setImageResource(int resId) {
        applyImageDrawable(mContext != null && resId != 0 ? mContext.getDrawable(resId) : null);
    }
    public void setImageURI(Uri uri) {}
    public Drawable getDrawable() { return mDrawable; }

    public void setScaleType(ScaleType scaleType) { if (scaleType != null) mScaleType = scaleType; }
    public ScaleType getScaleType() { return mScaleType; }
    public void setImageMatrix(Matrix matrix) { mMatrix = matrix; }
    public Matrix getImageMatrix() { return mMatrix; }

    public final void setColorFilter(int color) {}
    public final void setColorFilter(int color, PorterDuff.Mode mode) {}
    public void setColorFilter(ColorFilter cf) { mColorFilter = cf; }
    public ColorFilter getColorFilter() { return mColorFilter; }
    public final void clearColorFilter() { mColorFilter = null; }

    public void setImageTintList(ColorStateList tint) { mTintList = tint; }
    public ColorStateList getImageTintList() { return mTintList; }
    public void setImageTintMode(PorterDuff.Mode tintMode) { mTintMode = tintMode; }
    public PorterDuff.Mode getImageTintMode() { return mTintMode; }
    public void setImageAlpha(int alpha) { mImageAlpha = alpha; }
    public int getImageAlpha() { return mImageAlpha; }
    public void setImageLevel(int level) { mLevel = level; }
    public void setAdjustViewBounds(boolean adjustViewBounds) { mAdjustViewBounds = adjustViewBounds; }
    public boolean getAdjustViewBounds() { return mAdjustViewBounds; }
    public void setMaxWidth(int maxWidth) { mMaxWidth = maxWidth; }
    public int getMaxWidth() { return mMaxWidth; }
    public void setMaxHeight(int maxHeight) { mMaxHeight = maxHeight; }
    public int getMaxHeight() { return mMaxHeight; }
    protected boolean setFrame(int l, int t, int r, int b) {
        setLeftTopRightBottom(l, t, r, b);
        return true;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int dw = mBitmap != null ? mBitmap.getWidth() : (mDrawable != null ? Math.max(0, mDrawable.getIntrinsicWidth()) : 0);
        int dh = mBitmap != null ? mBitmap.getHeight() : (mDrawable != null ? Math.max(0, mDrawable.getIntrinsicHeight()) : 0);
        setMeasuredDimension(resolveSize(Math.max(mMinWidth, dw), wSpec), resolveSize(Math.max(mMinHeight, dh), hSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (mBitmap != null) canvas.drawBitmap(mBitmap, mPadLeft, mPadTop, null);
        else if (mDrawable != null) {
            mDrawable.setBounds(mPadLeft, mPadTop, getWidth() - mPadRight, getHeight() - mPadBottom);
            mDrawable.draw(canvas);
        }
    }
}
