package android.widget;

import android.content.Context;
import android.database.DataSetObserver;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Parcelable;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.AttributeSet;
import android.util.SparseBooleanArray;
import android.view.ActionMode;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import java.util.List;

/**
 * Clean-room AOSP-conformant android.widget.AbsListView base class for ListView & GridView.
 */
public abstract class AbsListView extends AdapterView<ListAdapter>
        implements TextWatcher,
                   ViewTreeObserver.OnGlobalLayoutListener,
                   Filter.FilterListener,
                   ViewTreeObserver.OnTouchModeChangeListener {

    public static final int TRANSCRIPT_MODE_DISABLED = 0;
    public static final int TRANSCRIPT_MODE_NORMAL = 1;
    public static final int TRANSCRIPT_MODE_ALWAYS_SCROLL = 2;

    public static final int CHOICE_MODE_NONE = 0;
    public static final int CHOICE_MODE_SINGLE = 1;
    public static final int CHOICE_MODE_MULTIPLE = 2;
    public static final int CHOICE_MODE_MULTIPLE_MODAL = 3;

    public interface OnScrollListener {
        int SCROLL_STATE_IDLE = 0;
        int SCROLL_STATE_TOUCH_SCROLL = 1;
        int SCROLL_STATE_FLING = 2;

        void onScrollStateChanged(AbsListView view, int scrollState);
        void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount);
    }

    public interface MultiChoiceModeListener extends ActionMode.Callback {
        void onItemCheckedStateChanged(ActionMode mode, int position, long id, boolean checked);
    }

    public interface RecyclerListener {
        void onMovedToScrapHeap(View view);
    }

    public static class LayoutParams extends ViewGroup.LayoutParams {
        public int viewType;

        public LayoutParams(Context c, AttributeSet attrs) {
            super(c, attrs);
        }

        public LayoutParams(int w, int h) {
            super(w, h);
        }

        public LayoutParams(int w, int h, int viewType) {
            super(w, h);
            this.viewType = viewType;
        }

        public LayoutParams(ViewGroup.LayoutParams source) {
            super(source);
        }
    }

    protected ListAdapter mAdapter;
    protected final DataSetObserver mDataSetObserver = new DataSetObserver() {
        @Override
        public void onChanged() {
            handleDataChanged();
        }

        @Override
        public void onInvalidated() {
            handleDataChanged();
        }
    };

    protected int mChoiceMode = CHOICE_MODE_NONE;
    protected SparseBooleanArray mCheckStates;
    protected int mCheckedItemCount = 0;
    protected MultiChoiceModeListener mMultiChoiceModeListener;
    protected OnScrollListener mOnScrollListener;
    protected RecyclerListener mRecyclerListener;

    protected Drawable mSelector;
    protected boolean mDrawSelectorOnTop = false;
    protected boolean mFastScrollEnabled = false;
    protected boolean mFastScrollAlwaysVisible = false;
    protected boolean mSmoothScrollbarEnabled = true;
    protected boolean mScrollingCacheEnabled = true;
    protected boolean mTextFilterEnabled = false;
    protected boolean mStackFromBottom = false;
    protected int mTranscriptMode = TRANSCRIPT_MODE_DISABLED;
    protected int mCacheColorHint = 0;
    protected String mFilterText;

    protected int mListScrollY = 0;
    protected int mContentHeight = 0;
    protected float mLastTouchY = 0f;
    protected boolean mDragging = false;
    protected boolean mNeedsRebuild = true;

    public AbsListView(Context context) {
        super(context);
    }

    public AbsListView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public AbsListView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public AbsListView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    public ListAdapter getAdapter() {
        return mAdapter;
    }

    @Override
    public void setAdapter(ListAdapter adapter) {
        if (mAdapter != null) {
            try { mAdapter.unregisterDataSetObserver(mDataSetObserver); } catch (Throwable ignored) {}
            if (mAdapter instanceof BaseAdapter) {
                ((BaseAdapter) mAdapter).setAfwObserver(null);
            }
        }
        mAdapter = adapter;
        mItemCount = (mAdapter != null) ? mAdapter.getCount() : 0;
        clearChoices();
        if (mAdapter != null) {
            try { mAdapter.registerDataSetObserver(mDataSetObserver); } catch (Throwable ignored) {}
            if (mAdapter instanceof BaseAdapter) {
                ((BaseAdapter) mAdapter).setAfwObserver(new Runnable() {
                    @Override public void run() { handleDataChanged(); }
                });
            }
        }
        mListScrollY = 0;
        mNeedsRebuild = true;
        updateEmptyStatus(getCount() == 0);
        rebuildChildren();
        requestLayout();
        invalidate();
    }

    protected void handleDataChanged() {
        mItemCount = getCount();
        mNeedsRebuild = true;
        updateEmptyStatus(mItemCount == 0);
        rebuildChildren();
        requestLayout();
        invalidate();
    }

    protected void rebuildChildren() {
        // Implemented by subclasses (ListView / GridView).
    }

    protected void layoutChildren() {
        if (mNeedsRebuild) {
            rebuildChildren();
        }
    }

    public void invalidateViews() {
        handleDataChanged();
    }

    public int getChoiceMode() {
        return mChoiceMode;
    }

    public void setChoiceMode(int choiceMode) {
        mChoiceMode = choiceMode;
        if (mChoiceMode != CHOICE_MODE_NONE && mCheckStates == null) {
            mCheckStates = new SparseBooleanArray();
        }
    }

    public void setMultiChoiceModeListener(MultiChoiceModeListener listener) {
        mMultiChoiceModeListener = listener;
    }

    public int getCheckedItemCount() {
        return mCheckedItemCount;
    }

    public boolean isItemChecked(int position) {
        return mChoiceMode != CHOICE_MODE_NONE && mCheckStates != null && mCheckStates.get(position);
    }

    public int getCheckedItemPosition() {
        if (mChoiceMode == CHOICE_MODE_SINGLE && mCheckStates != null && mCheckStates.size() == 1) {
            return mCheckStates.keyAt(0);
        }
        return INVALID_POSITION;
    }

    public SparseBooleanArray getCheckedItemPositions() {
        if (mChoiceMode != CHOICE_MODE_NONE) {
            return mCheckStates;
        }
        return null;
    }

    public long[] getCheckedItemIds() {
        if (mChoiceMode == CHOICE_MODE_NONE || mCheckStates == null || mAdapter == null) {
            return new long[0];
        }
        int n = mCheckStates.size();
        long[] ids = new long[n];
        int k = 0;
        for (int i = 0; i < n; i++) {
            if (mCheckStates.valueAt(i)) {
                ids[k++] = getItemIdAtPosition(mCheckStates.keyAt(i));
            }
        }
        if (k == n) return ids;
        long[] trimmed = new long[k];
        System.arraycopy(ids, 0, trimmed, 0, k);
        return trimmed;
    }

    public void clearChoices() {
        if (mCheckStates != null) mCheckStates.clear();
        mCheckedItemCount = 0;
    }

    public void setItemChecked(int position, boolean value) {
        if (mChoiceMode == CHOICE_MODE_NONE) return;
        if (mCheckStates == null) mCheckStates = new SparseBooleanArray();
        if (mChoiceMode == CHOICE_MODE_SINGLE) {
            mCheckStates.clear();
            mCheckedItemCount = 0;
            if (value) {
                mCheckStates.put(position, true);
                mCheckedItemCount = 1;
            }
        } else {
            boolean oldValue = mCheckStates.get(position);
            mCheckStates.put(position, value);
            if (oldValue != value) {
                mCheckedItemCount += value ? 1 : -1;
            }
        }
        invalidate();
    }

    @Override
    public boolean performItemClick(View view, int position, long id) {
        boolean handled = false;
        if (mChoiceMode != CHOICE_MODE_NONE) {
            if (mChoiceMode == CHOICE_MODE_SINGLE) {
                setItemChecked(position, true);
            } else {
                setItemChecked(position, !isItemChecked(position));
            }
            handled = true;
        }
        setSelectedPositionInt(position);
        return super.performItemClick(view, position, id) || handled;
    }

    @Override
    public View getSelectedView() {
        if (mSelectedPosition >= mFirstPosition && mSelectedPosition < mFirstPosition + getChildCount()) {
            return getChildAt(mSelectedPosition - mFirstPosition);
        }
        return null;
    }

    public void setSelectionFromTop(int position, int y) {
        setSelection(position);
    }

    public void setOnScrollListener(OnScrollListener l) {
        mOnScrollListener = l;
        if (mOnScrollListener != null) {
            mOnScrollListener.onScroll(this, getFirstVisiblePosition(), getChildCount(), getCount());
        }
    }

    public void setRecyclerListener(RecyclerListener listener) {
        mRecyclerListener = listener;
    }

    public void setFastScrollEnabled(boolean enabled) { mFastScrollEnabled = enabled; }
    public boolean isFastScrollEnabled() { return mFastScrollEnabled; }
    public void setFastScrollStyle(int styleResId) {}
    public void setFastScrollAlwaysVisible(boolean alwaysShow) {
        mFastScrollAlwaysVisible = alwaysShow;
        if (alwaysShow) mFastScrollEnabled = true;
    }
    public boolean isFastScrollAlwaysVisible() { return mFastScrollAlwaysVisible; }
    public void setSmoothScrollbarEnabled(boolean enabled) { mSmoothScrollbarEnabled = enabled; }
    public boolean isSmoothScrollbarEnabled() { return mSmoothScrollbarEnabled; }
    public void setScrollingCacheEnabled(boolean enabled) { mScrollingCacheEnabled = enabled; }
    public boolean isScrollingCacheEnabled() { return mScrollingCacheEnabled; }
    public void setTextFilterEnabled(boolean textFilterEnabled) { mTextFilterEnabled = textFilterEnabled; }
    public boolean isTextFilterEnabled() { return mTextFilterEnabled; }
    public void setStackFromBottom(boolean stackFromBottom) { mStackFromBottom = stackFromBottom; }
    public boolean isStackFromBottom() { return mStackFromBottom; }
    public void setTranscriptMode(int mode) { mTranscriptMode = mode; }
    public int getTranscriptMode() { return mTranscriptMode; }
    public void setCacheColorHint(int color) { mCacheColorHint = color; }
    public int getCacheColorHint() { return mCacheColorHint; }
    public void setDrawSelectorOnTop(boolean onTop) { mDrawSelectorOnTop = onTop; }
    public boolean isDrawSelectorOnTop() { return mDrawSelectorOnTop; }
    public void setSelector(int resID) {
        if (mContext != null && resID != 0) {
            try { setSelector(mContext.getResources().getDrawable(resID, mContext.getTheme())); }
            catch (Throwable ignored) {}
        }
    }
    public void setSelector(Drawable sel) { mSelector = sel; }
    public Drawable getSelector() { return mSelector; }
    public void setFriction(float friction) {}
    public void setVelocityScale(float scale) {}
    public void setEdgeEffectColor(int color) {}
    public void setTopEdgeEffectColor(int color) {}
    public void setBottomEdgeEffectColor(int color) {}
    public int getTopEdgeEffectColor() { return 0; }
    public int getBottomEdgeEffectColor() { return 0; }

    public int getListPaddingLeft() { return mPadLeft; }
    public int getListPaddingTop() { return mPadTop; }
    public int getListPaddingRight() { return mPadRight; }
    public int getListPaddingBottom() { return mPadBottom; }

    public int pointToPosition(int x, int y) {
        int shiftedY = y + mListScrollY;
        int count = getChildCount();
        for (int i = count - 1; i >= 0; i--) {
            View child = getChildAt(i);
            if (child.getVisibility() == VISIBLE
                    && x >= child.getLeft() && x < child.getRight()
                    && shiftedY >= child.getTop() && shiftedY < child.getBottom()) {
                return mFirstPosition + i;
            }
        }
        return INVALID_POSITION;
    }

    public long pointToRowId(int x, int y) {
        int pos = pointToPosition(x, y);
        return pos != INVALID_POSITION ? getItemIdAtPosition(pos) : INVALID_ROW_ID;
    }

    public void smoothScrollToPosition(int position) {
        setSelection(position);
    }

    public void smoothScrollToPosition(int position, int boundPosition) {
        setSelection(position);
    }

    public void smoothScrollToPositionFromTop(int position, int offset) {
        setSelectionFromTop(position, offset);
    }

    public void smoothScrollToPositionFromTop(int position, int offset, int duration) {
        setSelectionFromTop(position, offset);
    }

    public void smoothScrollBy(int distance, int duration) {
        scrollListBy(distance);
    }

    public void scrollListBy(int y) {
        int maxScroll = Math.max(0, mContentHeight - getHeight());
        int next = Math.max(0, Math.min(maxScroll, mListScrollY + y));
        if (next != mListScrollY) {
            mListScrollY = next;
            if (mOnScrollListener != null) {
                mOnScrollListener.onScroll(this, getFirstVisiblePosition(), getChildCount(), getCount());
            }
            invalidate();
        }
    }

    public boolean canScrollList(int direction) {
        int maxScroll = Math.max(0, mContentHeight - getHeight());
        if (direction > 0) return mListScrollY < maxScroll;
        if (direction < 0) return mListScrollY > 0;
        return false;
    }

    public void fling(int velocityY) {}
    public void deferNotifyDataSetChanged() { handleDataChanged(); }
    public void reclaimViews(List<View> views) {}

    public void setFilterText(String filterText) {
        mFilterText = filterText;
        if (mAdapter instanceof Filterable) {
            Filter f = ((Filterable) mAdapter).getFilter();
            if (f != null) f.filter(filterText, this);
        }
    }

    public CharSequence getTextFilter() {
        return mFilterText;
    }

    public void clearTextFilter() {
        mFilterText = null;
    }

    public boolean hasTextFilter() {
        return mFilterText != null && !mFilterText.isEmpty();
    }

    protected int computeVerticalScrollExtent() {
        return Math.max(1, getHeight());
    }

    protected int computeVerticalScrollOffset() {
        return mListScrollY;
    }

    protected int computeVerticalScrollRange() {
        return Math.max(getHeight(), mContentHeight);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        int sc = canvas.save();
        canvas.translate(0, -mListScrollY);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(sc);
    }

    @Override
    public boolean dispatchMouseWheel(int x, int y, int dy) {
        if (super.dispatchMouseWheel(x, y + mListScrollY, dy)) return true;
        int maxScroll = Math.max(0, mContentHeight - getHeight());
        if (maxScroll > 0) {
            int prev = mListScrollY;
            mListScrollY = Math.max(0, Math.min(maxScroll, mListScrollY + dy));
            if (mListScrollY != prev) {
                if (mOnScrollListener != null) {
                    mOnScrollListener.onScroll(this, getFirstVisiblePosition(), getChildCount(), getCount());
                }
                invalidate();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            mLastTouchY = ev.getY();
            mDragging = false;
        } else if (act == MotionEvent.ACTION_MOVE) {
            float dy = mLastTouchY - ev.getY();
            if (Math.abs(dy) > 6f) mDragging = true;
            if (mDragging) {
                int maxScroll = Math.max(0, mContentHeight - getHeight());
                if (maxScroll > 0) {
                    mListScrollY = Math.max(0, Math.min(maxScroll, mListScrollY + Math.round(dy)));
                    mLastTouchY = ev.getY();
                    if (mOnScrollListener != null) {
                        mOnScrollListener.onScroll(this, getFirstVisiblePosition(), getChildCount(), getCount());
                    }
                    invalidate();
                    return true;
                }
            }
        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            if (mDragging) {
                mDragging = false;
                if (mOnScrollListener != null) {
                    mOnScrollListener.onScrollStateChanged(this, OnScrollListener.SCROLL_STATE_IDLE);
                }
                return true;
            }
        }
        MotionEvent shifted = MotionEvent.obtain(ev);
        shifted.offsetLocation(0, mListScrollY);
        return super.dispatchTouchEvent(shifted);
    }

    @Override
    protected ViewGroup.LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0);
    }

    @Override
    protected ViewGroup.LayoutParams generateLayoutParams(ViewGroup.LayoutParams p) {
        return new LayoutParams(p);
    }

    @Override
    public LayoutParams generateLayoutParams(AttributeSet attrs) {
        return new LayoutParams(getContext(), attrs);
    }

    @Override
    protected boolean checkLayoutParams(ViewGroup.LayoutParams p) {
        return p instanceof LayoutParams;
    }

    @Override
    public void onGlobalLayout() {}

    @Override
    public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

    @Override
    public void onTextChanged(CharSequence s, int start, int before, int count) {}

    @Override
    public void afterTextChanged(Editable s) {}

    @Override
    public void onFilterComplete(int count) {
        handleDataChanged();
    }

    @Override
    public void onTouchModeChanged(boolean isInTouchMode) {}

    @Override
    public CharSequence getAccessibilityClassName() {
        return AbsListView.class.getName();
    }
}
