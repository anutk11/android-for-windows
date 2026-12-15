package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

public class ScrollView extends FrameLayout {
    private float mLastY = 0f;
    private boolean mDragging = false;
    private boolean mFillViewport = false;
    private boolean mSmoothScrollingEnabled = true;

    public ScrollView(Context ctx) { super(ctx); }
    public ScrollView(Context ctx, AttributeSet attrs) { super(ctx, attrs); }
    public ScrollView(Context ctx, AttributeSet attrs, int defStyleAttr) { super(ctx, attrs, defStyleAttr); }
    public ScrollView(Context ctx, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(ctx, attrs, defStyleAttr, defStyleRes);
    }

    public boolean isFillViewport() { return mFillViewport; }
    public void setFillViewport(boolean fillViewport) { if (mFillViewport != fillViewport) { mFillViewport = fillViewport; requestLayout(); } }
    public boolean isSmoothScrollingEnabled() { return mSmoothScrollingEnabled; }
    public void setSmoothScrollingEnabled(boolean enabled) { mSmoothScrollingEnabled = enabled; }
    private int maxScrollY() {
        return mChildren.isEmpty() ? 0 : Math.max(0, mChildren.get(0).getMeasuredHeight() - getHeight());
    }
    private void applyScrollY(long target) {
        int next = (int)Math.max(0L, Math.min((long)maxScrollY(), target));
        if (next != mScrollY) { mScrollY = next; markDirtyForFrame(); }
    }
    @Override public void scrollTo(int x, int y) { applyScrollY(y); }
    @Override public void scrollBy(int dx, int dy) { applyScrollY((long)mScrollY + dy); }
    public void smoothScrollTo(int x, int y) { scrollTo(x, y); }
    public void smoothScrollBy(int dx, int dy) { scrollBy(dx, dy); }
    public boolean fullScroll(int direction) { return true; }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int unrestrictedH = MeasureSpec.makeMeasureSpec(16384, MeasureSpec.AT_MOST);
        int maxW = 0, maxH = 0;
        for (int i = 0; i < mChildren.size(); i++) {
            View c = mChildren.get(i);
            if (c.getVisibility() == GONE) continue;
            android.view.ViewGroup.LayoutParams lp = c.getLayoutParams();
            int cw = (lp != null) ? lp.width : LayoutParams.MATCH_PARENT;
            int lm = 0, rm = 0, tm = 0, bm = 0;
            if (lp instanceof MarginLayoutParams) {
                MarginLayoutParams mlp = (MarginLayoutParams) lp;
                lm = mlp.leftMargin; rm = mlp.rightMargin;
                tm = mlp.topMargin; bm = mlp.bottomMargin;
            }
            c.measure(getChildMeasureSpec(widthSpec, mPadLeft + mPadRight + lm + rm, cw), unrestrictedH);
            maxW = Math.max(maxW, c.getMeasuredWidth() + lm + rm);
            maxH = Math.max(maxH, c.getMeasuredHeight() + tm + bm);
        }
        int desiredW = Math.max(getSuggestedMinimumWidth(), maxW + mPadLeft + mPadRight);
        int desiredH = Math.max(getSuggestedMinimumHeight(), maxH + mPadTop + mPadBottom);
        setMeasuredDimension(resolveSize(desiredW, widthSpec), resolveSize(desiredH, heightSpec));
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        int sc = canvas.save();
        canvas.translate(0, -mScrollY);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(sc);
    }

    @Override
    public boolean dispatchMouseWheel(int x, int y, int dy) {
        if (super.dispatchMouseWheel(x, y + mScrollY, dy)) return true;
        if (!mChildren.isEmpty()) {
            int maxScroll = Math.max(0, mChildren.get(0).getMeasuredHeight() - getHeight());
            if (maxScroll > 0) {
                applyScrollY((long)mScrollY + dy);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            mLastY = ev.getY();
            mDragging = false;
        } else if (act == MotionEvent.ACTION_MOVE) {
            float dy = mLastY - ev.getY();
            if (Math.abs(dy) > 4f) mDragging = true;
            if (mDragging && !mChildren.isEmpty()) {
                applyScrollY((long)mScrollY + Math.round(dy));
                mLastY = ev.getY();
                return true;
            }
        }
        MotionEvent shifted = MotionEvent.obtain(ev);
        shifted.offsetLocation(0, mScrollY);
        return super.dispatchTouchEvent(shifted);
    }
}
