package android.view;

import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java ViewOverlay matching Android API 34.
 * Supports Material BadgeDrawable and View overlay drawables rendered on top of the host View.
 */
public class ViewOverlay {
    final View mHostView;
    final List<Drawable> mDrawables = new ArrayList<>();

    ViewOverlay(View hostView) {
        mHostView = hostView;
    }

    public void add(Drawable drawable) {
        if (drawable == null) {
            throw new IllegalArgumentException("drawable must be non-null");
        }
        if (!mDrawables.contains(drawable)) {
            mDrawables.add(drawable);
            if (mHostView != null) {
                drawable.setCallback(mHostView);
                mHostView.invalidate();
            }
        }
    }

    public void remove(Drawable drawable) {
        if (drawable == null) {
            throw new IllegalArgumentException("drawable must be non-null");
        }
        if (mDrawables.remove(drawable)) {
            drawable.setCallback(null);
            if (mHostView != null) mHostView.invalidate();
        }
    }

    public void clear() {
        for (int i = 0; i < mDrawables.size(); i++) {
            mDrawables.get(i).setCallback(null);
        }
        mDrawables.clear();
        if (mHostView != null) mHostView.invalidate();
    }

    boolean isEmpty() {
        return mDrawables.isEmpty();
    }

    void draw(Canvas canvas) {
        if (canvas == null || mDrawables.isEmpty()) return;
        for (int i = 0; i < mDrawables.size(); i++) {
            Drawable d = mDrawables.get(i);
            if (d != null) d.draw(canvas);
        }
    }
}
