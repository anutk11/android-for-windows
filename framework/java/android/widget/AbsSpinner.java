package android.widget;

import android.content.Context;
import android.database.DataSetObserver;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/**
 * Clean-room AOSP-conformant android.widget.AbsSpinner extending AdapterView<SpinnerAdapter>.
 */
public abstract class AbsSpinner extends AdapterView<SpinnerAdapter> {
    protected SpinnerAdapter mAdapter;
    private final DataSetObserver mDataSetObserver = new DataSetObserver() {
        @Override public void onChanged() { refreshSelectedView(); }
        @Override public void onInvalidated() { refreshSelectedView(); }
    };

    public AbsSpinner(Context context) {
        super(context);
    }

    public AbsSpinner(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public AbsSpinner(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public AbsSpinner(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    public void setAdapter(SpinnerAdapter adapter) {
        if (mAdapter != null) {
            try { mAdapter.unregisterDataSetObserver(mDataSetObserver); } catch (Throwable ignored) {}
        }
        mAdapter = adapter;
        mItemCount = (mAdapter != null) ? mAdapter.getCount() : 0;
        if (mAdapter != null) {
            try { mAdapter.registerDataSetObserver(mDataSetObserver); } catch (Throwable ignored) {}
        }
        setSelectedPositionInt(mItemCount > 0 ? 0 : INVALID_POSITION);
        refreshSelectedView();
    }

    @Override
    public SpinnerAdapter getAdapter() {
        return mAdapter;
    }

    @Override
    public int getCount() {
        return mAdapter != null ? mAdapter.getCount() : 0;
    }

    @Override
    public void setSelection(int position) {
        setSelection(position, false);
    }

    public void setSelection(int position, boolean animate) {
        int count = getCount();
        final int next = (count > 0) ? Math.max(0, Math.min(count - 1, position)) : INVALID_POSITION;
        int prev = mSelectedPosition;
        setSelectedPositionInt(next);
        refreshSelectedView();
        if (next != prev && mOnItemSelectedListener != null) {
            post(new Runnable() {
                @Override public void run() {
                    OnItemSelectedListener l = mOnItemSelectedListener;
                    if (l == null) return;
                    if (mSelectedPosition >= 0 && mSelectedPosition < getCount()) {
                        l.onItemSelected(AbsSpinner.this, getSelectedView(), mSelectedPosition, getSelectedItemId());
                    } else {
                        l.onNothingSelected(AbsSpinner.this);
                    }
                }
            });
        }
    }

    @Override
    public View getSelectedView() {
        return getChildCount() > 0 ? getChildAt(0) : null;
    }

    public int pointToPosition(int x, int y) {
        for (int i = getChildCount() - 1; i >= 0; i--) {
            View c = getChildAt(i);
            if (c.getVisibility() == VISIBLE && x >= c.getLeft() && x < c.getRight()
                    && y >= c.getTop() && y < c.getBottom()) {
                return mFirstPosition + i;
            }
        }
        return INVALID_POSITION;
    }

    protected void refreshSelectedView() {
        removeAllViewsInLayout();
        if (mAdapter != null && mSelectedPosition >= 0 && mSelectedPosition < mAdapter.getCount()) {
            View v = mAdapter.getView(mSelectedPosition, null, this);
            if (v != null) {
                ViewGroup.LayoutParams lp = v.getLayoutParams();
                if (lp == null) lp = generateDefaultLayoutParams();
                addViewInLayout(v, -1, lp, true);
            }
        }
        requestLayout();
        invalidate();
    }

    @Override
    protected ViewGroup.LayoutParams generateDefaultLayoutParams() {
        return new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = 0, h = 0;
        View child = getSelectedView();
        if (child != null) {
            measureChild(child, widthMeasureSpec, heightMeasureSpec);
            w = child.getMeasuredWidth();
            h = child.getMeasuredHeight();
        }
        setMeasuredDimension(
                resolveSize(Math.max(getSuggestedMinimumWidth(), w + mPadLeft + mPadRight), widthMeasureSpec),
                resolveSize(Math.max(getSuggestedMinimumHeight(), h + mPadTop + mPadBottom), heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        View child = getSelectedView();
        if (child != null) {
            child.layout(mPadLeft, mPadTop, (r - l) - mPadRight, (b - t) - mPadBottom);
        }
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return AbsSpinner.class.getName();
    }
}
