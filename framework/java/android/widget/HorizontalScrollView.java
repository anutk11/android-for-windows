package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

public class HorizontalScrollView extends FrameLayout {
    private int mScrollX = 0;
    private float mLastX = 0f;
    private boolean mDragging = false;
    private boolean mFillViewport = false;
    private boolean mSmoothScrollingEnabled = true;

    public HorizontalScrollView(Context context) { super(context); }
    public HorizontalScrollView(Context context, AttributeSet attrs) { super(context, attrs); }
    public HorizontalScrollView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }
    public HorizontalScrollView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    public boolean isFillViewport() { return mFillViewport; }
    public void setFillViewport(boolean fillViewport) { mFillViewport = fillViewport; }
    public boolean isSmoothScrollingEnabled() { return mSmoothScrollingEnabled; }
    public void setSmoothScrollingEnabled(boolean smoothScrollingEnabled) { mSmoothScrollingEnabled = smoothScrollingEnabled; }
    public void smoothScrollTo(int x, int y) { scrollTo(x, y); }
    public void smoothScrollBy(int dx, int dy) { scrollBy(dx, dy); }
    public boolean fullScroll(int direction) { return true; }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int unrestrictedW = MeasureSpec.makeMeasureSpec(16384, MeasureSpec.AT_MOST);
        int maxW = 0, maxH = 0;
        for (int i = 0; i < mChildren.size(); i++) {
            View c = mChildren.get(i);
            if (c.getVisibility() == GONE) continue;
            android.view.ViewGroup.LayoutParams lp = c.getLayoutParams();
            int ch = (lp != null) ? lp.height : LayoutParams.WRAP_CONTENT;
            int lm = 0, rm = 0, tm = 0, bm = 0;
            if (lp instanceof MarginLayoutParams) {
                MarginLayoutParams mlp = (MarginLayoutParams) lp;
                lm = mlp.leftMargin; rm = mlp.rightMargin;
                tm = mlp.topMargin; bm = mlp.bottomMargin;
            }
            c.measure(unrestrictedW, getChildMeasureSpec(heightSpec, mPadTop + mPadBottom + tm + bm, ch));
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
        canvas.translate(-mScrollX, 0);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(sc);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            mLastX = ev.getX();
            mDragging = false;
        } else if (act == MotionEvent.ACTION_MOVE) {
            float dx = mLastX - ev.getX();
            if (Math.abs(dx) > 4f) mDragging = true;
            if (mDragging && !mChildren.isEmpty()) {
                int maxScroll = Math.max(0, mChildren.get(0).getMeasuredWidth() - getWidth());
                mScrollX = Math.max(0, Math.min(maxScroll, mScrollX + Math.round(dx)));
                mLastX = ev.getX();
                return true;
            }
        }
        MotionEvent shifted = MotionEvent.obtain(ev);
        shifted.offsetLocation(mScrollX, 0);
        return super.dispatchTouchEvent(shifted);
    }
}
