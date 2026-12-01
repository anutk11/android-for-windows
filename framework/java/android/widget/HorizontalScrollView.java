package android.widget;

import android.content.Context;
import android.util.AttributeSet;

public class HorizontalScrollView extends ScrollView {
    private boolean mFillViewport = false;
    private boolean mSmoothScrollingEnabled = true;

    public HorizontalScrollView(Context context) { super(context); }
    public HorizontalScrollView(Context context, AttributeSet attrs) { super(context, attrs); }
    public HorizontalScrollView(Context context, AttributeSet attrs, int defStyleAttr) { super(context, attrs); }

    public boolean isFillViewport() { return mFillViewport; }
    public void setFillViewport(boolean fillViewport) { mFillViewport = fillViewport; }
    public boolean isSmoothScrollingEnabled() { return mSmoothScrollingEnabled; }
    public void setSmoothScrollingEnabled(boolean smoothScrollingEnabled) { mSmoothScrollingEnabled = smoothScrollingEnabled; }
    public void smoothScrollTo(int x, int y) { scrollTo(x, y); }
    public void smoothScrollBy(int dx, int dy) { scrollBy(dx, dy); }
    public boolean fullScroll(int direction) { return true; }
}
