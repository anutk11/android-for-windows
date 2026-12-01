package android.graphics.drawable;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/** Pure-Java LayerDrawable supporting <layer-list> XML drawables and findDrawableByLayerId. */
public class LayerDrawable extends Drawable implements Drawable.Callback {
    public static final int PADDING_MODE_NEST = 0;
    public static final int PADDING_MODE_STACK = 1;
    public static final int INSET_UNDEFINED = Integer.MIN_VALUE;

    private static final class Layer {
        Drawable drawable;
        int id = View.NO_ID;
        int width = -1, height = -1, gravity = 0;
        int insetL, insetT, insetR, insetB;
        Layer(Drawable d, int id) { this.drawable = d; this.id = id; }
    }

    private final List<Layer> mLayers = new ArrayList<>();
    private int mPaddingMode = PADDING_MODE_NEST;

    public LayerDrawable(Drawable[] layers) {
        if (layers != null) {
            for (Drawable d : layers) {
                addLayer(d != null ? d : new ColorDrawable(0));
            }
        }
    }

    public int addLayer(Drawable dr) {
        Drawable d = dr != null ? dr : new ColorDrawable(0);
        d.setCallback(this);
        mLayers.add(new Layer(d, View.NO_ID));
        return mLayers.size() - 1;
    }

    public int getNumberOfLayers() { return mLayers.size(); }

    public Drawable getDrawable(int index) {
        return (index >= 0 && index < mLayers.size()) ? mLayers.get(index).drawable : null;
    }

    public void setDrawable(int index, Drawable drawable) {
        if (index >= 0 && index < mLayers.size()) {
            mLayers.get(index).drawable = drawable != null ? drawable : new ColorDrawable(0);
        }
    }

    public void setId(int index, int id) {
        if (index >= 0 && index < mLayers.size()) mLayers.get(index).id = id;
    }

    public int getId(int index) {
        return (index >= 0 && index < mLayers.size()) ? mLayers.get(index).id : View.NO_ID;
    }

    public int findIndexByLayerId(int id) {
        for (int i = mLayers.size() - 1; i >= 0; i--) {
            if (mLayers.get(i).id == id) return i;
        }
        return -1;
    }

    public Drawable findDrawableByLayerId(int id) {
        int idx = findIndexByLayerId(id);
        if (idx >= 0) return mLayers.get(idx).drawable;
        return !mLayers.isEmpty() ? mLayers.get(0).drawable : new ColorDrawable(0);
    }

    public boolean setDrawableByLayerId(int id, Drawable drawable) {
        int idx = findIndexByLayerId(id);
        if (idx < 0) return false;
        setDrawable(idx, drawable);
        return true;
    }

    public void setLayerSize(int index, int w, int h) {
        if (index >= 0 && index < mLayers.size()) { mLayers.get(index).width = w; mLayers.get(index).height = h; }
    }
    public void setLayerWidth(int index, int w) { if (index >= 0 && index < mLayers.size()) mLayers.get(index).width = w; }
    public int getLayerWidth(int index) { return (index >= 0 && index < mLayers.size()) ? mLayers.get(index).width : -1; }
    public void setLayerHeight(int index, int h) { if (index >= 0 && index < mLayers.size()) mLayers.get(index).height = h; }
    public int getLayerHeight(int index) { return (index >= 0 && index < mLayers.size()) ? mLayers.get(index).height : -1; }
    public void setLayerGravity(int index, int g) { if (index >= 0 && index < mLayers.size()) mLayers.get(index).gravity = g; }
    public int getLayerGravity(int index) { return (index >= 0 && index < mLayers.size()) ? mLayers.get(index).gravity : 0; }
    public void setLayerInset(int index, int l, int t, int r, int b) {
        if (index >= 0 && index < mLayers.size()) {
            Layer ly = mLayers.get(index);
            ly.insetL = l; ly.insetT = t; ly.insetR = r; ly.insetB = b;
        }
    }
    public void setLayerInsetRelative(int index, int s, int t, int e, int b) { setLayerInset(index, s, t, e, b); }
    public void setPaddingMode(int mode) { mPaddingMode = mode; }
    public int getPaddingMode() { return mPaddingMode; }

    @Override
    protected void onBoundsChange(Rect bounds) {
        for (Layer ly : mLayers) {
            if (ly.drawable != null) {
                ly.drawable.setBounds(bounds.left + ly.insetL, bounds.top + ly.insetT,
                        bounds.right - ly.insetR, bounds.bottom - ly.insetB);
            }
        }
    }

    @Override
    public void draw(Canvas canvas) {
        for (Layer ly : mLayers) {
            if (ly.drawable != null) ly.drawable.draw(canvas);
        }
    }

    @Override
    public int getIntrinsicWidth() {
        int w = -1;
        for (Layer ly : mLayers) {
            if (ly.drawable != null) w = Math.max(w, ly.drawable.getIntrinsicWidth());
        }
        return w;
    }

    @Override
    public int getIntrinsicHeight() {
        int h = -1;
        for (Layer ly : mLayers) {
            if (ly.drawable != null) h = Math.max(h, ly.drawable.getIntrinsicHeight());
        }
        return h;
    }

    @Override public void invalidateDrawable(Drawable who) { invalidateSelf(); }
    @Override public void scheduleDrawable(Drawable who, Runnable what, long when) { scheduleSelf(what, when); }
    @Override public void unscheduleDrawable(Drawable who, Runnable what) { unscheduleSelf(what); }
}
