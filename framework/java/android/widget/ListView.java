package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;

/**
 * Clean-room AOSP-conformant android.widget.ListView extending AbsListView -> AdapterView.
 * Supports header/footer views, dividers, vertical scrolling, and both standard
 * AdapterView.OnItemClickListener / OnItemLongClickListener as well as legacy callers.
 */
public class ListView extends AbsListView {
    /**
     * @deprecated Prefer standard {@link AdapterView.OnItemClickListener}.
     */
    @Deprecated
    public interface OnItemClickListener {
        void onItemClick(ListView parent, View view, int position, long id);
    }

    public static class FixedViewInfo {
        public View view;
        public Object data;
        public boolean isSelectable;
    }

    private final List<FixedViewInfo> mHeaderViews = new ArrayList<>();
    private final List<FixedViewInfo> mFooterViews = new ArrayList<>();
    private Drawable mDivider;
    private int mDividerHeight = 1;
    private boolean mHeaderDividersEnabled = true;
    private boolean mFooterDividersEnabled = true;
    private boolean mItemsCanFocus = false;
    private final Paint mDividerPaint = new Paint();

    public ListView(Context context) {
        this(context, null);
    }

    public ListView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ListView(Context context, AttributeSet attrs, int defStyleAttr) {
        this(context, attrs, defStyleAttr, 0);
    }

    public ListView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        mDividerPaint.setColor(0x22808080);
    }

    public void setAdapter(BaseAdapter adapter) {
        setAdapter((ListAdapter) adapter);
    }

    @Deprecated
    public void setOnItemClickListener(final OnItemClickListener listener) {
        if (listener == null) {
            super.setOnItemClickListener(null);
            return;
        }
        super.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                listener.onItemClick(ListView.this, view, position, id);
            }
        });
    }

    public void addHeaderView(View v, Object data, boolean isSelectable) {
        if (v == null) return;
        FixedViewInfo info = new FixedViewInfo();
        info.view = v;
        info.data = data;
        info.isSelectable = isSelectable;
        mHeaderViews.add(info);
        handleDataChanged();
    }

    public void addHeaderView(View v) {
        addHeaderView(v, null, true);
    }

    public int getHeaderViewsCount() {
        return mHeaderViews.size();
    }

    public boolean removeHeaderView(View v) {
        for (int i = 0; i < mHeaderViews.size(); i++) {
            if (mHeaderViews.get(i).view == v) {
                mHeaderViews.remove(i);
                handleDataChanged();
                return true;
            }
        }
        return false;
    }

    public void addFooterView(View v, Object data, boolean isSelectable) {
        if (v == null) return;
        FixedViewInfo info = new FixedViewInfo();
        info.view = v;
        info.data = data;
        info.isSelectable = isSelectable;
        mFooterViews.add(info);
        handleDataChanged();
    }

    public void addFooterView(View v) {
        addFooterView(v, null, true);
    }

    public int getFooterViewsCount() {
        return mFooterViews.size();
    }

    public boolean removeFooterView(View v) {
        for (int i = 0; i < mFooterViews.size(); i++) {
            if (mFooterViews.get(i).view == v) {
                mFooterViews.remove(i);
                handleDataChanged();
                return true;
            }
        }
        return false;
    }

    @Override
    public int getCount() {
        int adapterCount = (mAdapter != null) ? mAdapter.getCount() : 0;
        return mHeaderViews.size() + adapterCount + mFooterViews.size();
    }

    @Override
    public Object getItemAtPosition(int position) {
        int hCount = mHeaderViews.size();
        if (position < 0) return null;
        if (position < hCount) return mHeaderViews.get(position).data;
        int adj = position - hCount;
        int aCount = (mAdapter != null) ? mAdapter.getCount() : 0;
        if (adj < aCount) return mAdapter.getItem(adj);
        int fIdx = adj - aCount;
        if (fIdx >= 0 && fIdx < mFooterViews.size()) return mFooterViews.get(fIdx).data;
        return null;
    }

    @Override
    public long getItemIdAtPosition(int position) {
        int hCount = mHeaderViews.size();
        if (position < hCount) return INVALID_ROW_ID;
        int adj = position - hCount;
        if (mAdapter != null && adj >= 0 && adj < mAdapter.getCount()) {
            return mAdapter.getItemId(adj);
        }
        return INVALID_ROW_ID;
    }

    public Drawable getDivider() { return mDivider; }
    public void setDivider(Drawable divider) {
        mDivider = divider;
        if (divider != null && divider.getIntrinsicHeight() >= 0) {
            mDividerHeight = divider.getIntrinsicHeight();
        }
        invalidate();
    }
    public int getDividerHeight() { return mDividerHeight; }
    public void setDividerHeight(int height) { mDividerHeight = Math.max(0, height); requestLayout(); invalidate(); }
    public void setHeaderDividersEnabled(boolean enabled) { mHeaderDividersEnabled = enabled; invalidate(); }
    public boolean areHeaderDividersEnabled() { return mHeaderDividersEnabled; }
    public void setFooterDividersEnabled(boolean enabled) { mFooterDividersEnabled = enabled; invalidate(); }
    public boolean areFooterDividersEnabled() { return mFooterDividersEnabled; }
    public void setItemsCanFocus(boolean itemsCanFocus) { mItemsCanFocus = itemsCanFocus; }
    public boolean getItemsCanFocus() { return mItemsCanFocus; }
    public int getMaxScrollAmount() { return Math.max(1, getHeight() / 3); }
    public void smoothScrollByOffset(int offset) { setSelection(Math.max(0, mSelectedPosition + offset)); }

    @Override
    public void setSelection(int position) {
        int count = getCount();
        if (count == 0) {
            setSelectedPositionInt(INVALID_POSITION);
            return;
        }
        int clamped = Math.max(0, Math.min(count - 1, position));
        setSelectedPositionInt(clamped);
        if (clamped < getChildCount()) {
            View child = getChildAt(clamped);
            if (child != null) {
                int maxScroll = Math.max(0, mContentHeight - getHeight());
                mListScrollY = Math.max(0, Math.min(maxScroll, child.getTop()));
            }
        }
        invalidate();
    }

    public void setSelectionAfterHeaderView() {
        setSelection(mHeaderViews.size());
    }

    private void attachItemListeners(final View v, final int position, final long id, boolean selectable) {
        if (!selectable) return;
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View clicked) {
                performItemClick(clicked, position, id);
            }
        });
        v.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View clicked) {
                if (mOnItemLongClickListener != null) {
                    return mOnItemLongClickListener.onItemLongClick(ListView.this, clicked, position, id);
                }
                return false;
            }
        });
    }

    @Override
    protected void rebuildChildren() {
        mNeedsRebuild = false;
        removeAllViewsInLayout();

        int pos = 0;
        for (int i = 0; i < mHeaderViews.size(); i++) {
            FixedViewInfo info = mHeaderViews.get(i);
            if (info.view != null) {
                ViewGroup.LayoutParams lp = info.view.getLayoutParams();
                if (lp == null) lp = generateDefaultLayoutParams();
                addViewInLayout(info.view, -1, lp, true);
                attachItemListeners(info.view, pos, INVALID_ROW_ID, info.isSelectable);
            }
            pos++;
        }

        if (mAdapter != null) {
            int n = mAdapter.getCount();
            // Cap eager materialization so huge virtual adapters never stall layout.
            int limit = Math.min(n, 200);
            for (int i = 0; i < limit; i++) {
                View itemView = mAdapter.getView(i, null, this);
                if (itemView != null) {
                    ViewGroup.LayoutParams lp = itemView.getLayoutParams();
                    if (lp == null) lp = generateDefaultLayoutParams();
                    addViewInLayout(itemView, -1, lp, true);
                    attachItemListeners(itemView, pos, mAdapter.getItemId(i), mAdapter.isEnabled(i));
                }
                pos++;
            }
        }

        for (int i = 0; i < mFooterViews.size(); i++) {
            FixedViewInfo info = mFooterViews.get(i);
            if (info.view != null) {
                ViewGroup.LayoutParams lp = info.view.getLayoutParams();
                if (lp == null) lp = generateDefaultLayoutParams();
                addViewInLayout(info.view, -1, lp, true);
                attachItemListeners(info.view, pos, INVALID_ROW_ID, info.isSelectable);
            }
            pos++;
        }

        mItemCount = getCount();
        updateEmptyStatus(mItemCount == 0);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (mNeedsRebuild) {
            rebuildChildren();
        }
        int availW = Math.max(0, MeasureSpec.getSize(widthMeasureSpec) - mPadLeft - mPadRight);
        int childWSpec = MeasureSpec.makeMeasureSpec(availW,
                MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                        ? MeasureSpec.UNSPECIFIED : MeasureSpec.EXACTLY);
        int childHSpec = MeasureSpec.makeMeasureSpec(16384, MeasureSpec.AT_MOST);

        int maxW = 0;
        int totalH = mPadTop + mPadBottom;
        int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            ViewGroup.LayoutParams lp = child.getLayoutParams();
            int hSpec = (lp != null && lp.height > 0)
                    ? MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY)
                    : childHSpec;
            child.measure(childWSpec, hSpec);
            maxW = Math.max(maxW, child.getMeasuredWidth());
            totalH += child.getMeasuredHeight();
            if (i + 1 < count) totalH += mDividerHeight;
        }
        mContentHeight = totalH;
        int w = resolveSize(Math.max(getSuggestedMinimumWidth(), maxW + mPadLeft + mPadRight), widthMeasureSpec);
        int h = resolveSize(Math.max(getSuggestedMinimumHeight(), totalH), heightMeasureSpec);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        layoutChildren();
        int left = mPadLeft;
        int right = (r - l) - mPadRight;
        int y = mPadTop;
        int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int ch = child.getMeasuredHeight();
            child.layout(left, y, right, y + ch);
            y += ch + mDividerHeight;
        }
        mContentHeight = y + mPadBottom;
        int maxScroll = Math.max(0, mContentHeight - (b - t));
        if (mListScrollY > maxScroll) mListScrollY = maxScroll;
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (mDividerHeight <= 0) return;
        int count = getChildCount();
        if (count <= 1) return;
        int sc = canvas.save();
        canvas.translate(0, -mListScrollY);
        int left = mPadLeft;
        int right = getWidth() - mPadRight;
        for (int i = 0; i < count - 1; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int top = child.getBottom();
            int bottom = top + mDividerHeight;
            if (mDivider != null) {
                mDivider.setBounds(left, top, right, bottom);
                mDivider.draw(canvas);
            } else {
                canvas.drawRect(left, top, right, bottom, mDividerPaint);
            }
        }
        canvas.restoreToCount(sc);
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return ListView.class.getName();
    }
}
