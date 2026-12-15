package android.graphics.drawable;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.Shader;
import android.util.DisplayMetrics;
import android.view.Gravity;
import java.io.InputStream;

/**
 * AOSP-conformant android.graphics.drawable.BitmapDrawable with full Paint,
 * alpha, color filter/tint, gravity, tile-mode, and file/stream constructors.
 */
public class BitmapDrawable extends Drawable {
    private Bitmap mBitmap;
    private final Paint mPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private int mGravity = Gravity.FILL;
    private Shader.TileMode mTileModeX = null;
    private Shader.TileMode mTileModeY = null;
    private int mTargetDensity = DisplayMetrics.DENSITY_DEFAULT;
    private boolean mAutoMirrored = false;
    private ColorStateList mTintList = null;
    private PorterDuff.Mode mTintMode = PorterDuff.Mode.SRC_IN;
    private ColorFilter mColorFilter = null;
    private final Rect mDstRect = new Rect();

    @Deprecated public BitmapDrawable() {}
    @Deprecated public BitmapDrawable(Resources res) { setTargetDensity(res); }
    @Deprecated public BitmapDrawable(Bitmap bitmap) { mBitmap = bitmap; }
    public BitmapDrawable(Resources res, Bitmap bitmap) {
        mBitmap = bitmap;
        setTargetDensity(res);
    }
    @Deprecated public BitmapDrawable(String filepath) {
        mBitmap = filepath != null ? BitmapFactory.decodeFile(filepath) : null;
    }
    public BitmapDrawable(Resources res, String filepath) {
        mBitmap = filepath != null ? BitmapFactory.decodeFile(filepath) : null;
        setTargetDensity(res);
    }
    @Deprecated public BitmapDrawable(InputStream is) {
        mBitmap = is != null ? BitmapFactory.decodeStream(is) : null;
    }
    public BitmapDrawable(Resources res, InputStream is) {
        mBitmap = is != null ? BitmapFactory.decodeStream(is) : null;
        setTargetDensity(res);
    }

    private void setTargetDensity(Resources res) {
        if (res != null && res.getDisplayMetrics() != null && res.getDisplayMetrics().densityDpi > 0) {
            mTargetDensity = res.getDisplayMetrics().densityDpi;
        }
    }

    public final Paint getPaint() { return mPaint; }
    public final Bitmap getBitmap() { return mBitmap; }
    public void setBitmap(Bitmap bitmap) {
        if (mBitmap != bitmap) {
            mBitmap = bitmap;
            invalidateSelf();
        }
    }

    public void setTargetDensity(Canvas canvas) {
        if (canvas != null && canvas.getDensity() > 0) mTargetDensity = canvas.getDensity();
    }
    public void setTargetDensity(DisplayMetrics metrics) {
        if (metrics != null && metrics.densityDpi > 0) mTargetDensity = metrics.densityDpi;
    }
    public void setTargetDensity(int density) {
        mTargetDensity = density == 0 ? DisplayMetrics.DENSITY_DEFAULT : density;
    }

    public int getGravity() { return mGravity; }
    public void setGravity(int gravity) {
        if (mGravity != gravity) {
            mGravity = gravity;
            invalidateSelf();
        }
    }

    public void setMipMap(boolean mipMap) {
        if (mBitmap != null) mBitmap.setHasMipMap(mipMap);
        invalidateSelf();
    }
    public boolean hasMipMap() { return mBitmap != null && mBitmap.hasMipMap(); }

    public void setAntiAlias(boolean aa) {
        mPaint.setAntiAlias(aa);
        invalidateSelf();
    }
    public boolean hasAntiAlias() { return mPaint.isAntiAlias(); }

    @Override public void setFilterBitmap(boolean filter) {
        mPaint.setFilterBitmap(filter);
        invalidateSelf();
    }
    public boolean isFilterBitmap() { return mPaint.isFilterBitmap(); }

    @Override public void setDither(boolean dither) {
        mPaint.setDither(dither);
        invalidateSelf();
    }

    public Shader.TileMode getTileModeX() { return mTileModeX; }
    public Shader.TileMode getTileModeY() { return mTileModeY; }
    public void setTileModeX(Shader.TileMode mode) { setTileModeXY(mode, mTileModeY); }
    public final void setTileModeY(Shader.TileMode mode) { setTileModeXY(mTileModeX, mode); }
    public void setTileModeXY(Shader.TileMode xmode, Shader.TileMode ymode) {
        mTileModeX = xmode;
        mTileModeY = ymode;
        invalidateSelf();
    }

    @Override public void setAutoMirrored(boolean mirrored) { mAutoMirrored = mirrored; }
    @Override public boolean isAutoMirrored() { return mAutoMirrored; }

    @Override public void setAlpha(int alpha) {
        int clamped = Math.max(0, Math.min(255, alpha));
        if (mPaint.getAlpha() != clamped) {
            mPaint.setAlpha(clamped);
            invalidateSelf();
        }
    }
    @Override public int getAlpha() { return mPaint.getAlpha(); }

    @Override public void setColorFilter(ColorFilter colorFilter) {
        mColorFilter = colorFilter;
        updateEffectiveColorFilter();
        invalidateSelf();
    }
    @Override public ColorFilter getColorFilter() { return mColorFilter; }

    @Override public void setTintList(ColorStateList tint) {
        mTintList = tint;
        updateEffectiveColorFilter();
        invalidateSelf();
    }

    @Override public void setTintMode(PorterDuff.Mode tintMode) {
        mTintMode = tintMode != null ? tintMode : PorterDuff.Mode.SRC_IN;
        updateEffectiveColorFilter();
        invalidateSelf();
    }

    private void updateEffectiveColorFilter() {
        if (mColorFilter != null) {
            mPaint.setColorFilter(mColorFilter);
        } else if (mTintList != null) {
            int color = mTintList.getColorForState(getState(), mTintList.getDefaultColor());
            mPaint.setColorFilter(new PorterDuffColorFilter(color, mTintMode));
        } else {
            mPaint.setColorFilter(null);
        }
    }

    @Override protected boolean onStateChange(int[] stateSet) {
        if (mTintList != null) {
            updateEffectiveColorFilter();
            return true;
        }
        return super.onStateChange(stateSet);
    }

    @Override public boolean isStateful() {
        return (mTintList != null && mTintList.isStateful()) || super.isStateful();
    }

    @Override public int getIntrinsicWidth() { return mBitmap != null ? mBitmap.getWidth() : -1; }
    @Override public int getIntrinsicHeight() { return mBitmap != null ? mBitmap.getHeight() : -1; }

    @Override public int getOpacity() {
        if (mGravity != Gravity.FILL || mBitmap == null || mBitmap.hasAlpha() || mPaint.getAlpha() < 255) {
            return PixelFormat.TRANSLUCENT;
        }
        return PixelFormat.OPAQUE;
    }

    @Override
    public void draw(Canvas canvas) {
        if (mBitmap == null || canvas == null) return;
        Rect b = getBounds();
        if (b != null && b.width() > 0 && b.height() > 0) {
            if (mGravity == Gravity.FILL || (mTileModeX != null || mTileModeY != null)) {
                canvas.drawBitmap(mBitmap, null, b, mPaint);
            } else {
                int bw = mBitmap.getWidth();
                int bh = mBitmap.getHeight();
                Gravity.apply(mGravity, bw, bh, b, mDstRect);
                canvas.drawBitmap(mBitmap, null, mDstRect, mPaint);
            }
        } else {
            canvas.drawBitmap(mBitmap, b != null ? b.left : 0f, b != null ? b.top : 0f, mPaint);
        }
    }
}
