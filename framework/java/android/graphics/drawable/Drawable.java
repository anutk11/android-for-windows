package android.graphics.drawable;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.util.AttributeSet;
import java.io.IOException;
import java.lang.ref.WeakReference;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

public abstract class Drawable {
    public static final BlendMode DEFAULT_BLEND_MODE = BlendMode.SRC_IN;
    public static final PorterDuff.Mode DEFAULT_TINT_MODE = PorterDuff.Mode.SRC_IN;

    public interface Callback {
        void invalidateDrawable(Drawable who);
        void scheduleDrawable(Drawable who, Runnable what, long when);
        void unscheduleDrawable(Drawable who, Runnable what);
    }

    public static abstract class ConstantState {
        public abstract Drawable newDrawable();
        public Drawable newDrawable(Resources res) { return newDrawable(); }
        public Drawable newDrawable(Resources res, Resources.Theme theme) { return newDrawable(res); }
        public abstract int getChangingConfigurations();
        public boolean canApplyTheme() { return false; }
    }

    protected final Rect mBounds = new Rect();
    protected int mAlpha = 255;
    private int mLevel = 0;
    private int mLayoutDirection = 0;
    private int mChangingConfigurations = 0;
    private boolean mVisible = true;
    private boolean mAutoMirrored = false;
    private boolean mFilterBitmap = false;
    private int[] mStateSet = new int[0];
    private ColorFilter mColorFilter;
    private ColorStateList mTintList;
    private PorterDuff.Mode mTintMode;
    private BlendMode mTintBlendMode;
    private WeakReference<Callback> mCallback;

    public abstract void draw(Canvas canvas);

    public void setBounds(int l, int t, int r, int b) {
        if (mBounds.left != l || mBounds.top != t || mBounds.right != r || mBounds.bottom != b) {
            mBounds.set(l, t, r, b);
            onBoundsChange(mBounds);
        }
    }
    public void setBounds(Rect r) { if (r != null) setBounds(r.left, r.top, r.right, r.bottom); }
    public Rect getBounds() { return mBounds; }
    public Rect getDirtyBounds() { return getBounds(); }
    public final void copyBounds(Rect bounds) { if (bounds != null) bounds.set(mBounds); }
    public final Rect copyBounds() { return new Rect(mBounds); }
    protected void onBoundsChange(Rect bounds) {}

    public void setChangingConfigurations(int configs) { mChangingConfigurations = configs; }
    public int getChangingConfigurations() { return mChangingConfigurations; }
    public void setDither(boolean dither) {}
    public void setFilterBitmap(boolean filter) { mFilterBitmap = filter; }
    public boolean isFilterBitmap() { return mFilterBitmap; }

    public final void setCallback(Callback cb) {
        mCallback = cb != null ? new WeakReference<>(cb) : null;
    }
    public Callback getCallback() { return mCallback != null ? mCallback.get() : null; }
    public void invalidateSelf() {
        Callback cb = getCallback();
        if (cb != null) cb.invalidateDrawable(this);
    }
    public void scheduleSelf(Runnable what, long when) {
        Callback cb = getCallback();
        if (cb != null) cb.scheduleDrawable(this, what, when);
    }
    public void unscheduleSelf(Runnable what) {
        Callback cb = getCallback();
        if (cb != null) cb.unscheduleDrawable(this, what);
    }

    public int getLayoutDirection() { return mLayoutDirection; }
    public final boolean setLayoutDirection(int layoutDirection) {
        if (mLayoutDirection != layoutDirection) {
            mLayoutDirection = layoutDirection;
            return onLayoutDirectionChanged(layoutDirection);
        }
        return false;
    }
    public boolean onLayoutDirectionChanged(int layoutDirection) { return false; }

    public void setAlpha(int alpha) { mAlpha = Math.max(0, Math.min(255, alpha)); }
    public int getAlpha() { return mAlpha; }

    public void setColorFilter(ColorFilter colorFilter) { mColorFilter = colorFilter; }
    public void setColorFilter(int color, PorterDuff.Mode mode) {
        if (mode != null) setColorFilter(new PorterDuffColorFilter(color, mode));
    }
    public ColorFilter getColorFilter() { return mColorFilter; }
    public void clearColorFilter() { setColorFilter(null); }

    public void setTint(int tintColor) { setTintList(ColorStateList.valueOf(tintColor)); }
    public void setTintList(ColorStateList tint) { mTintList = tint; }
    public void setTintMode(PorterDuff.Mode tintMode) { mTintMode = tintMode; }
    public void setTintBlendMode(BlendMode blendMode) { mTintBlendMode = blendMode; }

    public android.graphics.BlendModeColorFilter updateBlendModeFilter(
            android.graphics.BlendModeColorFilter tintFilter,
            ColorStateList tint,
            BlendMode tintMode) {
        if (tint == null || tintMode == null) return null;
        int color = tint.getColorForState(getState(), 0);
        return new android.graphics.BlendModeColorFilter(color, tintMode);
    }

    public void setHotspot(float x, float y) {}
    public void setHotspotBounds(int left, int top, int right, int bottom) {}
    public void getHotspotBounds(Rect outRect) { if (outRect != null) outRect.set(mBounds); }

    public boolean isProjected() { return false; }
    public boolean isStateful() { return false; }
    public boolean hasFocusStateSpecified() { return false; }
    public boolean setState(int[] stateSet) {
        mStateSet = stateSet != null ? stateSet : new int[0];
        return onStateChange(mStateSet);
    }
    public int[] getState() { return mStateSet; }
    protected boolean onStateChange(int[] state) { return false; }
    public void jumpToCurrentState() {}
    public Drawable getCurrent() { return this; }

    public final boolean setLevel(int level) {
        if (mLevel != level) {
            mLevel = level;
            return onLevelChange(level);
        }
        return false;
    }
    public final int getLevel() { return mLevel; }
    protected boolean onLevelChange(int level) { return false; }

    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = mVisible != visible;
        mVisible = visible;
        return changed;
    }
    public final boolean isVisible() { return mVisible; }
    public void setAutoMirrored(boolean mirrored) { mAutoMirrored = mirrored; }
    public boolean isAutoMirrored() { return mAutoMirrored; }

    public void applyTheme(Resources.Theme t) {}
    public boolean canApplyTheme() { return false; }
    public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    public static int resolveOpacity(int op1, int op2) {
        if (op1 == op2) return op1;
        if (op1 == PixelFormat.UNKNOWN || op2 == PixelFormat.UNKNOWN) return PixelFormat.UNKNOWN;
        if (op1 == PixelFormat.TRANSLUCENT || op2 == PixelFormat.TRANSLUCENT) return PixelFormat.TRANSLUCENT;
        if (op1 == PixelFormat.TRANSPARENT || op2 == PixelFormat.TRANSPARENT) return PixelFormat.TRANSPARENT;
        return PixelFormat.OPAQUE;
    }

    public static int resolveDensity(Resources r, int parentDensity) {
        int densityDpi = (r != null && r.getDisplayMetrics() != null) ? r.getDisplayMetrics().densityDpi : parentDensity;
        return densityDpi == 0 ? 160 : densityDpi;
    }

    public int getIntrinsicWidth() { return -1; }
    public int getIntrinsicHeight() { return -1; }
    public int getMinimumWidth() { int w = getIntrinsicWidth(); return w > 0 ? w : 0; }
    public int getMinimumHeight() { int h = getIntrinsicHeight(); return h > 0 ? h : 0; }
    public boolean getPadding(Rect padding) {
        if (padding != null) padding.set(0, 0, 0, 0);
        return false;
    }
    public android.graphics.Insets getOpticalInsets() { return android.graphics.Insets.NONE; }
    public void getOutline(Outline outline) {
        if (outline != null) {
            outline.setRect(getBounds());
            outline.setAlpha(0f);
        }
    }
    public Drawable mutate() { return this; }
    public ConstantState getConstantState() { return null; }

    public void inflate(Resources r, XmlPullParser parser, AttributeSet attrs)
            throws XmlPullParserException, IOException {}
    public void inflate(Resources r, XmlPullParser parser, AttributeSet attrs, Resources.Theme theme)
            throws XmlPullParserException, IOException {}
}
