package android.view;

import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;
import java.util.ArrayList;
import java.util.List;

public abstract class ViewGroup extends View implements ViewParent, ViewManager {
    public static class LayoutParams {
        public static final int MATCH_PARENT = -1;
        public static final int FILL_PARENT  = -1;
        public static final int WRAP_CONTENT = -2;

        private static final int[] ATTRS_SIZE = new int[] {
            0x010100f4, // android.R.attr.layout_width
            0x010100f5  // android.R.attr.layout_height
        };

        public int width;
        public int height;

        public LayoutParams(Context c, AttributeSet attrs) {
            width = WRAP_CONTENT;
            height = WRAP_CONTENT;
            if (c != null && attrs != null) {
                try {
                    android.content.res.TypedArray a = c.obtainStyledAttributes(attrs, ATTRS_SIZE);
                    width = a.getLayoutDimension(0, WRAP_CONTENT);
                    height = a.getLayoutDimension(1, WRAP_CONTENT);
                    a.recycle();
                } catch (Throwable ignored) {}
            }
        }
        public LayoutParams(int w, int h) { width = w; height = h; }
        public LayoutParams(LayoutParams src) {
            if (src != null) { width = src.width; height = src.height; }
        }
        public void resolveLayoutDirection(int layoutDirection) {}
    }

    public static class MarginLayoutParams extends LayoutParams {
        private static final int[] ATTRS_MARGIN = new int[] {
            0x010100f6, // android.R.attr.layout_margin
            0x010100f7, // android.R.attr.layout_marginLeft
            0x010100f8, // android.R.attr.layout_marginTop
            0x010100f9, // android.R.attr.layout_marginRight
            0x010100fa, // android.R.attr.layout_marginBottom
            0x010103b5, // android.R.attr.layout_marginStart
            0x010103b6  // android.R.attr.layout_marginEnd
        };

        public int leftMargin, topMargin, rightMargin, bottomMargin;
        private int mLayoutDirection = LAYOUT_DIRECTION_LTR;

        public MarginLayoutParams(Context c, AttributeSet attrs) {
            super(c, attrs);
            if (c != null && attrs != null) {
                try {
                    android.content.res.TypedArray a = c.obtainStyledAttributes(attrs, ATTRS_MARGIN);
                    int margin = a.getDimensionPixelSize(0, -1);
                    if (margin >= 0) {
                        leftMargin = topMargin = rightMargin = bottomMargin = margin;
                    } else {
                        leftMargin = a.getDimensionPixelSize(1, 0);
                        topMargin = a.getDimensionPixelSize(2, 0);
                        rightMargin = a.getDimensionPixelSize(3, 0);
                        bottomMargin = a.getDimensionPixelSize(4, 0);
                        if (a.hasValue(5)) leftMargin = a.getDimensionPixelSize(5, leftMargin);
                        if (a.hasValue(6)) rightMargin = a.getDimensionPixelSize(6, rightMargin);
                    }
                    a.recycle();
                } catch (Throwable ignored) {}
            }
        }
        public MarginLayoutParams(int w, int h) { super(w, h); }
        public MarginLayoutParams(MarginLayoutParams src) {
            super(src);
            if (src != null) {
                leftMargin = src.leftMargin; topMargin = src.topMargin;
                rightMargin = src.rightMargin; bottomMargin = src.bottomMargin;
            }
        }
        public MarginLayoutParams(LayoutParams src) { super(src); }
        public void setMargins(int l, int t, int r, int b) {
            leftMargin = l; topMargin = t; rightMargin = r; bottomMargin = b;
        }
        public void setMarginStart(int start) { leftMargin = start; }
        public void setMarginEnd(int end) { rightMargin = end; }
        public int getMarginStart() { return leftMargin; }
        public int getMarginEnd() { return rightMargin; }
        public boolean isMarginRelative() { return false; }
        public void setLayoutDirection(int layoutDirection) { mLayoutDirection = layoutDirection; }
        public int getLayoutDirection() { return mLayoutDirection; }
    }

    public static final int FOCUS_BEFORE_DESCENDANTS = 0x20000;
    public static final int FOCUS_AFTER_DESCENDANTS = 0x40000;
    public static final int FOCUS_BLOCK_DESCENDANTS = 0x60000;

    public interface OnHierarchyChangeListener {
        void onChildViewAdded(View parent, View child);
        void onChildViewRemoved(View parent, View child);
    }

    protected final List<View> mChildren = new ArrayList<>();
    private View mTouchTarget;
    private View mFocusedChild;
    private OnHierarchyChangeListener mOnHierarchyChangeListener;
    private boolean mClipToPadding = true;
    private boolean mClipChildren = true;
    private int mDescendantFocusability = FOCUS_BEFORE_DESCENDANTS;
    private boolean mChildrenDrawingOrderEnabled = false;
    private boolean mAddStatesFromChildren = false;

    public boolean addStatesFromChildren() { return mAddStatesFromChildren; }
    public void setAddStatesFromChildren(boolean addsStates) { mAddStatesFromChildren = addsStates; }

    public ViewGroup(Context context) { super(context); }
    public ViewGroup(Context context, AttributeSet attrs) { super(context, attrs); }
    public ViewGroup(Context context, AttributeSet attrs, int defStyle) { super(context, attrs, defStyle); }
    public ViewGroup(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    public View getFocusedChild() { return mFocusedChild; }
    public boolean hasFocusable() {
        if (mVisibility != VISIBLE) return false;
        if (mFocusable) return true;
        for (View c : mChildren) {
            if (c.getVisibility() == VISIBLE && (c.isFocusable() || (c instanceof ViewGroup && ((ViewGroup) c).hasFocusable()))) {
                return true;
            }
        }
        return false;
    }

    public void setOnHierarchyChangeListener(OnHierarchyChangeListener listener) {
        mOnHierarchyChangeListener = listener;
    }

    public void onViewAdded(View child) {}
    public void onViewRemoved(View child) {}

    public int getDescendantFocusability() { return mDescendantFocusability; }
    public void setDescendantFocusability(int focusability) { mDescendantFocusability = focusability; }
    public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {}
    public boolean shouldDelayChildPressedState() { return false; }
    public boolean onInterceptTouchEvent(MotionEvent ev) { return false; }
    protected void setChildrenDrawingOrderEnabled(boolean enabled) { mChildrenDrawingOrderEnabled = enabled; }
    protected boolean isChildrenDrawingOrderEnabled() { return mChildrenDrawingOrderEnabled; }
    protected int getChildDrawingOrder(int childCount, int drawingPosition) { return drawingPosition; }

    public int getChildCount() { return mChildren.size(); }
    public View getChildAt(int idx) { return (idx >= 0 && idx < mChildren.size()) ? mChildren.get(idx) : null; }
    public int indexOfChild(View child) { return mChildren.indexOf(child); }

    public void addView(View child) { addView(child, -1); }

    public void addView(View child, int index) {
        if (child == null) return;
        LayoutParams lp = child.getLayoutParams();
        if (lp == null) lp = generateDefaultLayoutParams();
        addView(child, index, lp);
    }

    public void addView(View child, int width, int height) {
        LayoutParams lp = generateDefaultLayoutParams();
        lp.width = width;
        lp.height = height;
        addView(child, -1, lp);
    }

    public void addView(View child, LayoutParams params) {
        addView(child, -1, params);
    }

    private boolean addViewInner(View child, int index, LayoutParams params) {
        if (child == null || child == this) return false;
        for (ViewGroup anc = mParent; anc != null; anc = anc.mParent) {
            if (anc == child) return false;
        }
        if (child.mParent != null) child.mParent.removeView(child);
        child.mParent = this;
        child.setLayoutParams(params != null ? params : generateDefaultLayoutParams());
        if (index < 0 || index >= mChildren.size()) mChildren.add(child);
        else mChildren.add(index, child);
        child.dispatchAttachedToWindowInternal();
        onViewAdded(child);
        if (mOnHierarchyChangeListener != null) mOnHierarchyChangeListener.onChildViewAdded(this, child);
        return true;
    }

    public void addView(View child, int index, LayoutParams params) {
        addViewInner(child, index, params);
    }

    protected boolean addViewInLayout(View child, int index, LayoutParams params) {
        return addViewInner(child, index, params);
    }

    protected boolean addViewInLayout(View child, int index, LayoutParams params, boolean preventRequestLayout) {
        return addViewInner(child, index, params);
    }

    public void scheduleLayoutAnimation() {}
    public void startLayoutAnimation() {}
    public void setLayoutAnimation(android.view.animation.LayoutAnimationController controller) {}

    @Override
    void dispatchAttachedToWindowInternal() {
        super.dispatchAttachedToWindowInternal();
        for (int i = 0; i < mChildren.size(); i++) {
            mChildren.get(i).dispatchAttachedToWindowInternal();
        }
    }

    @Override
    void dispatchDetachedFromWindowInternal() {
        for (int i = 0; i < mChildren.size(); i++) {
            mChildren.get(i).dispatchDetachedFromWindowInternal();
        }
        super.dispatchDetachedFromWindowInternal();
    }

    private void removeViewInternal(View child) {
        if (mChildren.remove(child)) {
            if (mFocusedChild == child) mFocusedChild = null;
            child.mParent = null;
            child.dispatchDetachedFromWindowInternal();
            onViewRemoved(child);
            if (mOnHierarchyChangeListener != null) mOnHierarchyChangeListener.onChildViewRemoved(this, child);
            invalidate();
        }
    }

    private void removeViewAtInternal(int index) {
        if (index >= 0 && index < mChildren.size()) {
            View c = mChildren.remove(index);
            if (mFocusedChild == c) mFocusedChild = null;
            c.mParent = null;
            c.dispatchDetachedFromWindowInternal();
            onViewRemoved(c);
            if (mOnHierarchyChangeListener != null) mOnHierarchyChangeListener.onChildViewRemoved(this, c);
            invalidate();
        }
    }

    private void removeViewsInternal(int start, int count) {
        for (int i = 0; i < count && start >= 0 && start < mChildren.size(); i++) {
            removeViewAtInternal(start);
        }
    }

    public void removeView(View child) {
        int before = mChildren.size();
        removeViewInternal(child);
        if (mChildren.size() != before) requestLayout();
    }

    public void removeViewInLayout(View view) {
        removeViewInternal(view);
    }

    public void removeViewAt(int index) {
        int before = mChildren.size();
        removeViewAtInternal(index);
        if (mChildren.size() != before) requestLayout();
    }

    public void removeViews(int start, int count) {
        int before = mChildren.size();
        removeViewsInternal(start, count);
        if (mChildren.size() != before) requestLayout();
    }

    public void removeViewsInLayout(int start, int count) {
        removeViewsInternal(start, count);
    }

    public void removeAllViews() {
        boolean hadChildren = !mChildren.isEmpty();
        removeAllViewsInLayout();
        if (hadChildren) requestLayout();
    }

    public void removeAllViewsInLayout() {
        List<View> old = new ArrayList<>(mChildren);
        mChildren.clear();
        mFocusedChild = null;
        for (View c : old) {
            c.mParent = null;
            c.onDetachedFromWindow();
            onViewRemoved(c);
            if (mOnHierarchyChangeListener != null) mOnHierarchyChangeListener.onChildViewRemoved(this, c);
        }
        if (!old.isEmpty()) invalidate();
    }

    public void bringChildToFront(View child) {
        if (mChildren.remove(child)) {
            mChildren.add(child);
            invalidate();
        }
    }

    protected void attachViewToParent(View child, int index, LayoutParams params) {
        if (child == null || child == this) return;
        child.mParent = this;
        if (params != null) child.setLayoutParams(params);
        if (index < 0 || index >= mChildren.size()) mChildren.add(child);
        else mChildren.add(index, child);
    }

    protected void detachViewFromParent(View child) {
        if (child != null && mChildren.remove(child)) child.mParent = null;
    }

    protected void detachViewFromParent(int index) {
        if (index >= 0 && index < mChildren.size()) {
            View c = mChildren.remove(index);
            c.mParent = null;
        }
    }

    protected void detachViewsFromParent(int start, int count) {
        for (int i = 0; i < count && start < mChildren.size(); i++) {
            detachViewFromParent(start);
        }
    }

    protected void detachAllViewsFromParent() {
        for (View c : mChildren) c.mParent = null;
        mChildren.clear();
    }

    protected void removeDetachedView(View child, boolean animate) {
        if (child != null) {
            mChildren.remove(child);
            child.mParent = null;
            child.onDetachedFromWindow();
        }
    }

    protected void cleanupLayoutState(View child) {}

    private boolean mMotionEventSplittingEnabled = true;
    private boolean mTransitionGroup = false;
    private boolean mTouchscreenBlocksFocus = false;

    public boolean getClipToPadding() { return mClipToPadding; }
    public void setClipToPadding(boolean clipToPadding) { mClipToPadding = clipToPadding; }
    public boolean getClipChildren() { return mClipChildren; }
    public void setClipChildren(boolean clipChildren) { mClipChildren = clipChildren; }
    public boolean isMotionEventSplittingEnabled() { return mMotionEventSplittingEnabled; }
    public void setMotionEventSplittingEnabled(boolean split) { mMotionEventSplittingEnabled = split; }
    public boolean isTransitionGroup() { return mTransitionGroup; }
    public void setTransitionGroup(boolean isTransitionGroup) { mTransitionGroup = isTransitionGroup; }
    public boolean getTouchscreenBlocksFocus() { return mTouchscreenBlocksFocus; }
    public void setTouchscreenBlocksFocus(boolean touchscreenBlocksFocus) { mTouchscreenBlocksFocus = touchscreenBlocksFocus; }
    @Override
    public void updateViewLayout(View view, LayoutParams params) {
        if (view != null && params != null) {
            view.setLayoutParams(params);
            requestLayout();
        }
    }
    public void offsetDescendantRectToMyCoords(View descendant, android.graphics.Rect rect) {
        if (descendant == null || rect == null) return;
        View cur = descendant;
        while (cur != null && cur != this) {
            ViewParent p = cur.getParent();
            int psx = (p instanceof View) ? ((View) p).getScrollX() : 0;
            int psy = (p instanceof View) ? ((View) p).getScrollY() : 0;
            rect.offset(cur.getLeft() - psx, cur.getTop() - psy);
            cur = (p instanceof View) ? (View) p : null;
        }
    }
    public void offsetRectIntoDescendantCoords(View descendant, android.graphics.Rect rect) {
        if (descendant == null || rect == null) return;
        int dx = 0, dy = 0;
        View cur = descendant;
        while (cur != null && cur != this) {
            ViewParent p = cur.getParent();
            int psx = (p instanceof View) ? ((View) p).getScrollX() : 0;
            int psy = (p instanceof View) ? ((View) p).getScrollY() : 0;
            dx += cur.getLeft() - psx;
            dy += cur.getTop() - psy;
            cur = (p instanceof View) ? (View) p : null;
        }
        rect.offset(-dx, -dy);
    }
    public void startViewTransition(View view) {}
    public void endViewTransition(View view) {}
    public View focusSearch(View focused, int direction) { return null; }

    protected boolean checkLayoutParams(LayoutParams p) { return p != null; }
    public LayoutParams generateLayoutParams(AttributeSet attrs) { return new MarginLayoutParams(getContext(), attrs); }
    protected LayoutParams generateLayoutParams(LayoutParams p) { return p != null ? p : generateDefaultLayoutParams(); }
    protected LayoutParams generateDefaultLayoutParams() {
        return new MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }

    public static int getChildMeasureSpec(int spec, int padding, int childDim) {
        int mode = MeasureSpec.getMode(spec);
        int size = Math.max(0, MeasureSpec.getSize(spec) - padding);
        if (childDim >= 0) return MeasureSpec.makeMeasureSpec(childDim, MeasureSpec.EXACTLY);
        if (childDim == LayoutParams.MATCH_PARENT) {
            if (mode == MeasureSpec.EXACTLY) return MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY);
            if (mode == MeasureSpec.AT_MOST) return MeasureSpec.makeMeasureSpec(size, MeasureSpec.AT_MOST);
            return MeasureSpec.makeMeasureSpec(size, MeasureSpec.UNSPECIFIED);
        }
        // WRAP_CONTENT
        if (mode == MeasureSpec.EXACTLY || mode == MeasureSpec.AT_MOST)
            return MeasureSpec.makeMeasureSpec(size, MeasureSpec.AT_MOST);
        return MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
    }

    protected void measureChildren(int widthMeasureSpec, int heightMeasureSpec) {
        for (int i = 0; i < mChildren.size(); i++) {
            View child = mChildren.get(i);
            if (child.getVisibility() != GONE) {
                measureChild(child, widthMeasureSpec, heightMeasureSpec);
            }
        }
    }

    protected void measureChild(View child, int parentWidthMeasureSpec, int parentHeightMeasureSpec) {
        LayoutParams lp = child.getLayoutParams();
        int cw = getChildMeasureSpec(parentWidthMeasureSpec, mPadLeft + mPadRight,
                lp != null ? lp.width : LayoutParams.WRAP_CONTENT);
        int ch = getChildMeasureSpec(parentHeightMeasureSpec, mPadTop + mPadBottom,
                lp != null ? lp.height : LayoutParams.WRAP_CONTENT);
        child.measure(cw, ch);
    }

    protected void measureChildWithMargins(View child, int parentWidthMeasureSpec, int widthUsed,
                                           int parentHeightMeasureSpec, int heightUsed) {
        LayoutParams lp = child.getLayoutParams();
        int lm = 0, tm = 0, rm = 0, bm = 0;
        if (lp instanceof MarginLayoutParams) {
            MarginLayoutParams mlp = (MarginLayoutParams) lp;
            lm = mlp.leftMargin; tm = mlp.topMargin; rm = mlp.rightMargin; bm = mlp.bottomMargin;
        }
        int cw = getChildMeasureSpec(parentWidthMeasureSpec, mPadLeft + mPadRight + lm + rm + widthUsed,
                lp != null ? lp.width : LayoutParams.WRAP_CONTENT);
        int ch = getChildMeasureSpec(parentHeightMeasureSpec, mPadTop + mPadBottom + tm + bm + heightUsed,
                lp != null ? lp.height : LayoutParams.WRAP_CONTENT);
        child.measure(cw, ch);
    }

    @Override
    public <T extends View> T findViewById(int id) {
        if (id == NO_ID) return null;
        if (mId == id) {
            @SuppressWarnings("unchecked")
            T self = (T) this;
            return self;
        }
        for (View c : mChildren) {
            T f = c.findViewById(id);
            if (f != null) return f;
        }
        return null;
    }

    private android.animation.LayoutTransition mLayoutTransition;
    public void setLayoutTransition(android.animation.LayoutTransition transition) { mLayoutTransition = transition; }
    public android.animation.LayoutTransition getLayoutTransition() { return mLayoutTransition; }

    protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        if (child == null || child.getVisibility() != VISIBLE) return false;
        int sc = canvas.save();
        canvas.translate(child.getLeft(), child.getTop());
        canvas.clipRect(0, 0, child.getWidth(), child.getHeight());
        child.draw(canvas);
        canvas.restoreToCount(sc);
        return false;
    }

    @Override
    public ViewGroupOverlay getOverlay() {
        if (mOverlay == null) {
            mOverlay = new ViewGroupOverlay(this);
        }
        return (ViewGroupOverlay) mOverlay;
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        long t = android.os.SystemClock.uptimeMillis();
        for (int i = 0; i < mChildren.size(); i++) {
            View c = mChildren.get(i);
            if (c.getVisibility() != VISIBLE) continue;
            drawChild(canvas, c, t);
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (mVisibility != VISIBLE || !mEnabled) return false;
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            mTouchTarget = null;
            float x = ev.getX(), y = ev.getY();
            for (int i = mChildren.size() - 1; i >= 0; i--) {
                View c = mChildren.get(i);
                if (c.getVisibility() != VISIBLE || !c.isEnabled()) continue;
                if (x >= c.getLeft() && x < c.getRight() && y >= c.getTop() && y < c.getBottom()) {
                    MotionEvent childEv = MotionEvent.obtain(ev);
                    childEv.offsetLocation(-c.getLeft(), -c.getTop());
                    if (c.dispatchTouchEvent(childEv)) {
                        mTouchTarget = c;
                        return true;
                    }
                }
            }
            return super.dispatchTouchEvent(ev);
        } else if (mTouchTarget != null) {
            View target = mTouchTarget;
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) mTouchTarget = null;
            MotionEvent childEv = MotionEvent.obtain(ev);
            childEv.offsetLocation(-target.getLeft(), -target.getTop());
            return target.dispatchTouchEvent(childEv);
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        for (int i = mChildren.size() - 1; i >= 0; i--) {
            if (mChildren.get(i).dispatchKeyEvent(ev)) return true;
        }
        return super.dispatchKeyEvent(ev);
    }

    @Override
    public boolean dispatchMouseWheel(int x, int y, int dy) {
        if (mVisibility != VISIBLE) return false;
        for (int i = mChildren.size() - 1; i >= 0; i--) {
            View c = mChildren.get(i);
            if (c.getVisibility() != VISIBLE) continue;
            if (x >= c.getLeft() && x < c.getRight() && y >= c.getTop() && y < c.getBottom()) {
                if (c.dispatchMouseWheel(x - c.getLeft(), y - c.getTop(), dy)) return true;
            }
        }
        return false;
    }

    @Override
    public boolean onCharInput(char ch) {
        for (int i = mChildren.size() - 1; i >= 0; i--) {
            if (mChildren.get(i).onCharInput(ch)) return true;
        }
        return false;
    }

    @Override
    public void dispatchCancelPendingInputEvents() {
        super.dispatchCancelPendingInputEvents();
        for (int i = 0; i < mChildren.size(); i++) {
            mChildren.get(i).dispatchCancelPendingInputEvents();
        }
    }

    @Override
    public void dispatchWindowFocusChanged(boolean hasFocus) {
        super.dispatchWindowFocusChanged(hasFocus);
        for (int i = 0; i < mChildren.size(); i++) {
            mChildren.get(i).dispatchWindowFocusChanged(hasFocus);
        }
    }

    @Override
    public boolean hasExplicitFocusable() {
        if (getVisibility() != VISIBLE) return false;
        if (getFocusable() == FOCUSABLE) return true;
        if (mDescendantFocusability == FOCUS_BLOCK_DESCENDANTS) return false;
        for (int i = 0; i < mChildren.size(); i++) {
            if (mChildren.get(i).hasExplicitFocusable()) return true;
        }
        return false;
    }

    // ViewParent implementation
    @Override public void requestTransparentRegion(View child) {}
    @Override public void invalidateChild(View child, android.graphics.Rect r) { invalidate(); }
    @Override public ViewParent invalidateChildInParent(int[] location, android.graphics.Rect r) { return mParent; }
    @Override public void requestChildFocus(View child, View focused) { mFocusedChild = child; }
    @Override public void recomputeViewAttributes(View child) {}
    @Override public void clearChildFocus(View child) { if (mFocusedChild == child) mFocusedChild = null; }
    @Override public boolean getChildVisibleRect(View child, android.graphics.Rect r, android.graphics.Point offset) { return true; }
    @Override public View keyboardNavigationClusterSearch(View currentCluster, int direction) { return null; }
    @Override public void focusableViewAvailable(View v) {}
    @Override public boolean showContextMenuForChild(View originalView) { return false; }
    @Override public boolean showContextMenuForChild(View originalView, float x, float y) { return false; }
    @Override public void createContextMenu(ContextMenu menu) {}
    @Override public ActionMode startActionModeForChild(View originalView, ActionMode.Callback callback) { return null; }
    @Override public ActionMode startActionModeForChild(View originalView, ActionMode.Callback callback, int type) { return null; }
    @Override public void childDrawableStateChanged(View child) {}
    @Override public boolean requestChildRectangleOnScreen(View child, android.graphics.Rect rectangle, boolean immediate) { return false; }
    @Override public boolean requestSendAccessibilityEvent(View child, android.view.accessibility.AccessibilityEvent event) { return false; }
    @Override public void childHasTransientStateChanged(View child, boolean hasTransientState) {}
    @Override public void requestFitSystemWindows() {}
    @Override public void notifySubtreeAccessibilityStateChanged(View child, View source, int changeType) {}
    @Override public boolean onStartNestedScroll(View child, View target, int nestedScrollAxes) { return false; }
    @Override public void onNestedScrollAccepted(View child, View target, int nestedScrollAxes) {}
    @Override public void onStopNestedScroll(View target) {}
    @Override public void onNestedScroll(View target, int dxConsumed, int dyConsumed, int dxUnconsumed, int dyUnconsumed) {}
    @Override public void onNestedPreScroll(View target, int dx, int dy, int[] consumed) {}
    @Override public boolean onNestedFling(View target, float velocityX, float velocityY, boolean consumed) { return false; }
    @Override public boolean onNestedPreFling(View target, float velocityX, float velocityY) { return false; }
    @Override public boolean onNestedPrePerformAccessibilityAction(View target, int action, android.os.Bundle arguments) { return false; }
}
