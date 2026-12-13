package android.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;

/**
 * Clean-room AOSP-conformant android.widget.GridView extending AbsListView.
 */
public class GridView extends AbsListView {
    public static final int NO_STRETCH = 0;
    public static final int STRETCH_SPACING = 1;
    public static final int STRETCH_COLUMN_WIDTH = 2;
    public static final int STRETCH_SPACING_UNIFORM = 3;
    public static final int AUTO_FIT = -1;

    private int mNumColumns = 1;
    private int mHorizontalSpacing = 0;
    private int mVerticalSpacing = 0;
    private int mColumnWidth = 0;
    private int mStretchMode = STRETCH_COLUMN_WIDTH;
    private int mGravity = Gravity.START;

    public GridView(Context context) {
        super(context);
    }

    public GridView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public GridView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public GridView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    public void setNumColumns(int numColumns) { mNumColumns = numColumns; requestLayout(); }
    public int getNumColumns() { return mNumColumns; }
    public void setHorizontalSpacing(int horizontalSpacing) { mHorizontalSpacing = Math.max(0, horizontalSpacing); requestLayout(); }
    public int getHorizontalSpacing() { return mHorizontalSpacing; }
    public int getRequestedHorizontalSpacing() { return mHorizontalSpacing; }
    public void setVerticalSpacing(int verticalSpacing) { mVerticalSpacing = Math.max(0, verticalSpacing); requestLayout(); }
    public int getVerticalSpacing() { return mVerticalSpacing; }
    public void setColumnWidth(int columnWidth) { mColumnWidth = Math.max(0, columnWidth); requestLayout(); }
    public int getColumnWidth() { return mColumnWidth; }
    public int getRequestedColumnWidth() { return mColumnWidth; }
    public void setStretchMode(int stretchMode) { mStretchMode = stretchMode; requestLayout(); }
    public int getStretchMode() { return mStretchMode; }
    public void setGravity(int gravity) { mGravity = gravity; requestLayout(); }
    public int getGravity() { return mGravity; }
    public void smoothScrollByOffset(int offset) { setSelection(Math.max(0, mSelectedPosition + offset)); }

    @Override
    public void setSelection(int position) {
        int count = getCount();
        if (count <= 0) {
            setSelectedPositionInt(INVALID_POSITION);
            return;
        }
        setSelectedPositionInt(Math.max(0, Math.min(count - 1, position)));
        invalidate();
    }

    private int resolveColumns(int availW) {
        if (mNumColumns > 0) return mNumColumns;
        if (mColumnWidth > 0 && availW > 0) {
            return Math.max(1, (availW + mHorizontalSpacing) / (mColumnWidth + mHorizontalSpacing));
        }
        return 2;
    }

    @Override
    protected void rebuildChildren() {
        mNeedsRebuild = false;
        removeAllViewsInLayout();
        if (mAdapter == null) {
            mItemCount = 0;
            updateEmptyStatus(true);
            return;
        }
        int n = mAdapter.getCount();
        int limit = Math.min(n, 200);
        for (int i = 0; i < limit; i++) {
            final int pos = i;
            final long id = mAdapter.getItemId(i);
            View itemView = mAdapter.getView(i, null, this);
            if (itemView != null) {
                ViewGroup.LayoutParams lp = itemView.getLayoutParams();
                if (lp == null) lp = generateDefaultLayoutParams();
                addViewInLayout(itemView, -1, lp, true);
                if (mAdapter.isEnabled(i)) {
                    itemView.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View clicked) { performItemClick(clicked, pos, id); }
                    });
                    itemView.setOnLongClickListener(new View.OnLongClickListener() {
                        @Override public boolean onLongClick(View clicked) {
                            return mOnItemLongClickListener != null
                                    && mOnItemLongClickListener.onItemLongClick(GridView.this, clicked, pos, id);
                        }
                    });
                }
            }
        }
        mItemCount = n;
        updateEmptyStatus(n == 0);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (mNeedsRebuild) rebuildChildren();
        int availW = Math.max(0, MeasureSpec.getSize(widthMeasureSpec) - mPadLeft - mPadRight);
        int cols = resolveColumns(availW);
        int cellW = cols > 0 ? Math.max(1, (availW - (cols - 1) * mHorizontalSpacing) / cols) : availW;
        int cellWSpec = MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY);
        int cellHSpec = MeasureSpec.makeMeasureSpec(16384, MeasureSpec.AT_MOST);

        int count = getChildCount();
        int totalH = mPadTop + mPadBottom;
        for (int rowStart = 0; rowStart < count; rowStart += cols) {
            int rowH = 0;
            for (int c = 0; c < cols && rowStart + c < count; c++) {
                View child = getChildAt(rowStart + c);
                if (child.getVisibility() == GONE) continue;
                child.measure(cellWSpec, cellHSpec);
                rowH = Math.max(rowH, child.getMeasuredHeight());
            }
            totalH += rowH;
            if (rowStart + cols < count) totalH += mVerticalSpacing;
        }
        mContentHeight = totalH;
        setMeasuredDimension(
                resolveSize(Math.max(getSuggestedMinimumWidth(), availW + mPadLeft + mPadRight), widthMeasureSpec),
                resolveSize(Math.max(getSuggestedMinimumHeight(), totalH), heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        layoutChildren();
        int availW = Math.max(0, (r - l) - mPadLeft - mPadRight);
        int cols = resolveColumns(availW);
        int cellW = cols > 0 ? Math.max(1, (availW - (cols - 1) * mHorizontalSpacing) / cols) : availW;
        int count = getChildCount();
        int y = mPadTop;
        for (int rowStart = 0; rowStart < count; rowStart += cols) {
            int rowH = 0;
            for (int c = 0; c < cols && rowStart + c < count; c++) {
                View child = getChildAt(rowStart + c);
                if (child.getVisibility() != GONE) {
                    rowH = Math.max(rowH, child.getMeasuredHeight());
                }
            }
            for (int c = 0; c < cols && rowStart + c < count; c++) {
                View child = getChildAt(rowStart + c);
                if (child.getVisibility() == GONE) continue;
                int x = mPadLeft + c * (cellW + mHorizontalSpacing);
                child.layout(x, y, x + cellW, y + rowH);
            }
            y += rowH + mVerticalSpacing;
        }
        mContentHeight = y + mPadBottom;
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return GridView.class.getName();
    }
}
