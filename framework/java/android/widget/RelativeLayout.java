package android.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

public class RelativeLayout extends ViewGroup {
    public static final int TRUE = -1;
    public static final int LEFT_OF             = 0;
    public static final int RIGHT_OF            = 1;
    public static final int ABOVE               = 2;
    public static final int BELOW               = 3;
    public static final int ALIGN_BASELINE      = 4;
    public static final int ALIGN_LEFT          = 5;
    public static final int ALIGN_TOP           = 6;
    public static final int ALIGN_RIGHT         = 7;
    public static final int ALIGN_BOTTOM        = 8;
    public static final int ALIGN_PARENT_LEFT   = 9;
    public static final int ALIGN_PARENT_TOP    = 10;
    public static final int ALIGN_PARENT_RIGHT  = 11;
    public static final int ALIGN_PARENT_BOTTOM = 12;
    public static final int CENTER_IN_PARENT    = 13;
    public static final int CENTER_HORIZONTAL   = 14;
    public static final int CENTER_VERTICAL     = 15;
    public static final int START_OF            = 16;
    public static final int END_OF              = 17;
    public static final int ALIGN_START         = 18;
    public static final int ALIGN_END           = 19;
    public static final int ALIGN_PARENT_START  = 20;
    public static final int ALIGN_PARENT_END    = 21;

    public static class LayoutParams extends ViewGroup.MarginLayoutParams {
        private final int[] mRules = new int[22];

        public LayoutParams(Context c, AttributeSet attrs) {
            super(c, attrs);
            if (attrs != null) {
                if (attrs.getAttributeBooleanValue(null, "layout_alignParentLeft", false)
                        || attrs.getAttributeBooleanValue(null, "layout_alignParentStart", false)) {
                    mRules[ALIGN_PARENT_LEFT] = TRUE;
                }
                if (attrs.getAttributeBooleanValue(null, "layout_alignParentTop", false)) {
                    mRules[ALIGN_PARENT_TOP] = TRUE;
                }
                if (attrs.getAttributeBooleanValue(null, "layout_alignParentRight", false)
                        || attrs.getAttributeBooleanValue(null, "layout_alignParentEnd", false)) {
                    mRules[ALIGN_PARENT_RIGHT] = TRUE;
                }
                if (attrs.getAttributeBooleanValue(null, "layout_alignParentBottom", false)) {
                    mRules[ALIGN_PARENT_BOTTOM] = TRUE;
                }
                if (attrs.getAttributeBooleanValue(null, "layout_centerInParent", false)) {
                    mRules[CENTER_IN_PARENT] = TRUE;
                }
                if (attrs.getAttributeBooleanValue(null, "layout_centerHorizontal", false)) {
                    mRules[CENTER_HORIZONTAL] = TRUE;
                }
                if (attrs.getAttributeBooleanValue(null, "layout_centerVertical", false)) {
                    mRules[CENTER_VERTICAL] = TRUE;
                }
                int id;
                if ((id = attrs.getAttributeResourceValue(null, "layout_below", 0)) != 0) mRules[BELOW] = id;
                if ((id = attrs.getAttributeResourceValue(null, "layout_above", 0)) != 0) mRules[ABOVE] = id;
                if ((id = attrs.getAttributeResourceValue(null, "layout_toRightOf", 0)) != 0) mRules[RIGHT_OF] = id;
                if ((id = attrs.getAttributeResourceValue(null, "layout_toEndOf", 0)) != 0) mRules[END_OF] = id;
                if ((id = attrs.getAttributeResourceValue(null, "layout_toLeftOf", 0)) != 0) mRules[LEFT_OF] = id;
                if ((id = attrs.getAttributeResourceValue(null, "layout_toStartOf", 0)) != 0) mRules[START_OF] = id;
                if ((id = attrs.getAttributeResourceValue(null, "layout_alignLeft", 0)) != 0) mRules[ALIGN_LEFT] = id;
                if ((id = attrs.getAttributeResourceValue(null, "layout_alignStart", 0)) != 0) mRules[ALIGN_START] = id;
                if ((id = attrs.getAttributeResourceValue(null, "layout_alignTop", 0)) != 0) mRules[ALIGN_TOP] = id;
                if ((id = attrs.getAttributeResourceValue(null, "layout_alignRight", 0)) != 0) mRules[ALIGN_RIGHT] = id;
                if ((id = attrs.getAttributeResourceValue(null, "layout_alignEnd", 0)) != 0) mRules[ALIGN_END] = id;
                if ((id = attrs.getAttributeResourceValue(null, "layout_alignBottom", 0)) != 0) mRules[ALIGN_BOTTOM] = id;
            }
        }
        public LayoutParams(int w, int h) { super(w, h); }
        public LayoutParams(ViewGroup.LayoutParams src) { super(src); }
        public LayoutParams(ViewGroup.MarginLayoutParams src) { super(src); }
        public LayoutParams(LayoutParams src) {
            super(src);
            if (src != null) System.arraycopy(src.mRules, 0, mRules, 0, mRules.length);
        }
        public void addRule(int verb) { if (verb >= 0 && verb < mRules.length) mRules[verb] = TRUE; }
        public void addRule(int verb, int subject) { if (verb >= 0 && verb < mRules.length) mRules[verb] = subject; }
        public void removeRule(int verb) { if (verb >= 0 && verb < mRules.length) mRules[verb] = 0; }
        public int getRule(int verb) { return (verb >= 0 && verb < mRules.length) ? mRules[verb] : 0; }
        public int[] getRules() { return mRules; }
    }

    public RelativeLayout(Context context) { super(context); }
    public RelativeLayout(Context context, AttributeSet attrs) { super(context, attrs); }
    public RelativeLayout(Context context, AttributeSet attrs, int defStyle) { super(context, attrs, defStyle); }
    public RelativeLayout(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    protected boolean checkLayoutParams(ViewGroup.LayoutParams p) { return p instanceof LayoutParams; }

    @Override
    public LayoutParams generateLayoutParams(AttributeSet attrs) { return new LayoutParams(getContext(), attrs); }

    @Override
    protected ViewGroup.LayoutParams generateLayoutParams(ViewGroup.LayoutParams lp) {
        if (lp instanceof LayoutParams) return new LayoutParams((LayoutParams) lp);
        if (lp instanceof MarginLayoutParams) return new LayoutParams((MarginLayoutParams) lp);
        return new LayoutParams(lp);
    }

    @Override
    protected ViewGroup.LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int maxW = 0, maxH = 0;
        for (int i = 0; i < mChildren.size(); i++) {
            View c = mChildren.get(i);
            if (c.getVisibility() == GONE) continue;
            ViewGroup.LayoutParams lp = c.getLayoutParams();
            int lm = 0, tm = 0, rm = 0, bm = 0;
            if (lp instanceof MarginLayoutParams) {
                MarginLayoutParams mlp = (MarginLayoutParams) lp;
                lm = mlp.leftMargin; tm = mlp.topMargin; rm = mlp.rightMargin; bm = mlp.bottomMargin;
            }
            int cw = getChildMeasureSpec(widthSpec, mPadLeft + mPadRight + lm + rm, lp != null ? lp.width : LayoutParams.WRAP_CONTENT);
            int ch = getChildMeasureSpec(heightSpec, mPadTop + mPadBottom + tm + bm, lp != null ? lp.height : LayoutParams.WRAP_CONTENT);
            c.measure(cw, ch);
            maxW = Math.max(maxW, c.getMeasuredWidth() + lm + rm);
            maxH = Math.max(maxH, c.getMeasuredHeight() + tm + bm);
        }
        setMeasuredDimension(
            resolveSize(Math.max(mMinWidth, maxW + mPadLeft + mPadRight), widthSpec),
            resolveSize(Math.max(mMinHeight, maxH + mPadTop + mPadBottom), heightSpec));
    }

    private View findSiblingById(int id) {
        if (id == 0 || id == View.NO_ID) return null;
        for (int i = 0; i < mChildren.size(); i++) {
            View v = mChildren.get(i);
            if (v.getId() == id) return v;
        }
        return null;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int pw = r - l, ph = b - t;
        int n = getChildCount();
        int[] cls = new int[n], cts = new int[n], crs = new int[n], cbs = new int[n];
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < n; i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
                int lm = 0, tm = 0, rm = 0, bm = 0;
                ViewGroup.LayoutParams vlp = c.getLayoutParams();
                if (vlp instanceof MarginLayoutParams) {
                    MarginLayoutParams mlp = (MarginLayoutParams) vlp;
                    lm = mlp.leftMargin; tm = mlp.topMargin; rm = mlp.rightMargin; bm = mlp.bottomMargin;
                }
                int cl = getPaddingLeft() + lm;
                int ct = getPaddingTop() + tm;
                boolean hasRight = false, hasBottom = false;
                int cr = cl + cw, cb = ct + ch;
                if (vlp instanceof LayoutParams) {
                    int[] rules = ((LayoutParams) vlp).getRules();
                    if (rules[ALIGN_PARENT_LEFT] != 0 || rules[ALIGN_PARENT_START] != 0) {
                        cl = getPaddingLeft() + lm;
                    }
                    if (rules[ALIGN_PARENT_TOP] != 0) {
                        ct = getPaddingTop() + tm;
                    }
                    if (rules[ALIGN_PARENT_RIGHT] != 0 || rules[ALIGN_PARENT_END] != 0) {
                        cr = pw - getPaddingRight() - rm;
                        hasRight = true;
                        if (rules[ALIGN_PARENT_LEFT] == 0 && rules[ALIGN_PARENT_START] == 0) cl = cr - cw;
                    }
                    if (rules[ALIGN_PARENT_BOTTOM] != 0) {
                        cb = ph - getPaddingBottom() - bm;
                        hasBottom = true;
                        if (rules[ALIGN_PARENT_TOP] == 0) ct = cb - ch;
                    }
                    View anchor;
                    int rightOfId = rules[RIGHT_OF] != 0 ? rules[RIGHT_OF] : rules[END_OF];
                    if (rightOfId != 0 && (anchor = findSiblingById(rightOfId)) != null) {
                        cl = anchor.getRight() + lm;
                    }
                    int leftOfId = rules[LEFT_OF] != 0 ? rules[LEFT_OF] : rules[START_OF];
                    if (leftOfId != 0 && (anchor = findSiblingById(leftOfId)) != null) {
                        cr = anchor.getLeft() - rm;
                        hasRight = true;
                        if (rightOfId == 0 && rules[ALIGN_PARENT_LEFT] == 0 && rules[ALIGN_PARENT_START] == 0) cl = cr - cw;
                    }
                    if (rules[BELOW] != 0 && (anchor = findSiblingById(rules[BELOW])) != null) {
                        ct = anchor.getBottom() + tm;
                    }
                    if (rules[ABOVE] != 0 && (anchor = findSiblingById(rules[ABOVE])) != null) {
                        cb = anchor.getTop() - bm;
                        hasBottom = true;
                        if (rules[BELOW] == 0 && rules[ALIGN_PARENT_TOP] == 0) ct = cb - ch;
                    }
                    int alignLeftId = rules[ALIGN_LEFT] != 0 ? rules[ALIGN_LEFT] : rules[ALIGN_START];
                    if (alignLeftId != 0 && (anchor = findSiblingById(alignLeftId)) != null) {
                        cl = anchor.getLeft() + lm;
                    }
                    int alignRightId = rules[ALIGN_RIGHT] != 0 ? rules[ALIGN_RIGHT] : rules[ALIGN_END];
                    if (alignRightId != 0 && (anchor = findSiblingById(alignRightId)) != null) {
                        cr = anchor.getRight() - rm;
                        hasRight = true;
                        if (alignLeftId == 0) cl = cr - cw;
                    }
                    if (rules[ALIGN_TOP] != 0 && (anchor = findSiblingById(rules[ALIGN_TOP])) != null) {
                        ct = anchor.getTop() + tm;
                    }
                    if (rules[ALIGN_BOTTOM] != 0 && (anchor = findSiblingById(rules[ALIGN_BOTTOM])) != null) {
                        cb = anchor.getBottom() - bm;
                        hasBottom = true;
                        if (rules[ALIGN_TOP] == 0) ct = cb - ch;
                    }
                    if (rules[CENTER_IN_PARENT] != 0) {
                        cl = (pw - cw) / 2;
                        ct = (ph - ch) / 2;
                        hasRight = false; hasBottom = false;
                    }
                    if (rules[CENTER_HORIZONTAL] != 0) {
                        cl = (pw - cw) / 2;
                        hasRight = false;
                    }
                    if (rules[CENTER_VERTICAL] != 0) {
                        ct = (ph - ch) / 2;
                        hasBottom = false;
                    }
                }
                if (!hasRight) cr = cl + cw;
                if (!hasBottom) cb = ct + ch;
                cls[i] = cl; cts[i] = ct; crs[i] = cr; cbs[i] = cb;
                c.layout(cl, ct, cr, cb);
            }
        }
    }
}
