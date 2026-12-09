package android.view;

import android.graphics.Canvas;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java ViewGroupOverlay extending ViewOverlay matching Android API 34.
 */
public class ViewGroupOverlay extends ViewOverlay {
    private final List<View> mViews = new ArrayList<>();

    ViewGroupOverlay(ViewGroup hostView) {
        super(hostView);
    }

    public void add(View view) {
        if (view == null) {
            throw new IllegalArgumentException("view must be non-null");
        }
        if (view.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) view.getParent();
            if (mHostView != null && parent != mHostView) {
                int[] pLoc = new int[2];
                int[] hLoc = new int[2];
                parent.getLocationOnScreen(pLoc);
                mHostView.getLocationOnScreen(hLoc);
                view.offsetLeftAndRight(pLoc[0] - hLoc[0]);
                view.offsetTopAndBottom(pLoc[1] - hLoc[1]);
            }
            parent.removeView(view);
        }
        if (!mViews.contains(view)) {
            mViews.add(view);
            if (mHostView != null) mHostView.invalidate();
        }
    }

    public void remove(View view) {
        if (view == null) {
            throw new IllegalArgumentException("view must be non-null");
        }
        if (mViews.remove(view)) {
            if (mHostView != null) mHostView.invalidate();
        }
    }

    @Override
    public void clear() {
        super.clear();
        mViews.clear();
    }

    @Override
    boolean isEmpty() {
        return super.isEmpty() && mViews.isEmpty();
    }

    @Override
    void draw(Canvas canvas) {
        if (canvas == null) return;
        for (int i = 0; i < mViews.size(); i++) {
            View v = mViews.get(i);
            if (v != null && v.getVisibility() == View.VISIBLE) {
                int sc = canvas.save();
                canvas.translate(v.getLeft(), v.getTop());
                v.draw(canvas);
                canvas.restoreToCount(sc);
            }
        }
        super.draw(canvas);
    }
}
