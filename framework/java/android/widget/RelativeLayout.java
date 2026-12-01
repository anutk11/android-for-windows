package android.widget;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

public class RelativeLayout extends FrameLayout {
    public static final int TRUE = -1;
    public static final int ALIGN_PARENT_LEFT   = 9;
    public static final int ALIGN_PARENT_TOP    = 10;
    public static final int ALIGN_PARENT_RIGHT  = 11;
    public static final int ALIGN_PARENT_BOTTOM = 12;
    public static final int CENTER_IN_PARENT    = 13;
    public static final int CENTER_HORIZONTAL   = 14;
    public static final int CENTER_VERTICAL     = 15;

    public static class LayoutParams extends ViewGroup.MarginLayoutParams {
        private final int[] mRules = new int[22];
        public LayoutParams(int w, int h) { super(w, h); }
        public LayoutParams(ViewGroup.LayoutParams src) { super(src); }
        public void addRule(int verb) { if (verb >= 0 && verb < mRules.length) mRules[verb] = TRUE; }
        public void addRule(int verb, int subject) { if (verb >= 0 && verb < mRules.length) mRules[verb] = subject; }
        public int[] getRules() { return mRules; }
    }

    public RelativeLayout(Context context) { super(context); }
    public RelativeLayout(Context context, android.util.AttributeSet attrs) { super(context, attrs); }
    public RelativeLayout(Context context, android.util.AttributeSet attrs, int defStyle) { super(context, attrs); }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int pw = r - l, ph = b - t;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            int cl = getPaddingLeft(), ct = getPaddingTop();
            if (c.getLayoutParams() instanceof LayoutParams) {
                int[] rules = ((LayoutParams) c.getLayoutParams()).getRules();
                if (rules[CENTER_IN_PARENT] != 0) { cl = (pw - cw) / 2; ct = (ph - ch) / 2; }
                if (rules[CENTER_HORIZONTAL] != 0) cl = (pw - cw) / 2;
                if (rules[CENTER_VERTICAL] != 0) ct = (ph - ch) / 2;
                if (rules[ALIGN_PARENT_RIGHT] != 0) cl = pw - getPaddingRight() - cw;
                if (rules[ALIGN_PARENT_BOTTOM] != 0) ct = ph - getPaddingBottom() - ch;
            }
            c.layout(cl, ct, cl + cw, ct + ch);
        }
    }
}
