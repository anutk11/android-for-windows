package android.widget;

import android.content.Context;
import android.view.View;

public class ListView extends ScrollView {
    public interface OnItemClickListener {
        void onItemClick(ListView parent, View view, int position, long id);
    }

    private final LinearLayout mContainer;
    private ListAdapter mAdapter;
    private OnItemClickListener mItemClick;
    private int mSelectedPosition = -1;
    private View mEmptyView;

    public ListView(Context context) { this(context, null); }
    public ListView(Context context, android.util.AttributeSet attrs) {
        this(context, attrs, 0);
    }
    public ListView(Context context, android.util.AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        mContainer = new LinearLayout(context);
        mContainer.setOrientation(LinearLayout.VERTICAL);
        addView(mContainer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    public void setAdapter(BaseAdapter adapter) {
        setAdapter((ListAdapter) adapter);
    }

    public void setAdapter(ListAdapter adapter) {
        mAdapter = adapter;
        if (mAdapter instanceof BaseAdapter) {
            ((BaseAdapter) mAdapter).setAfwObserver(new Runnable() {
                @Override public void run() { rebuild(); }
            });
        }
        rebuild();
    }

    public ListAdapter getAdapter() { return mAdapter; }
    public void setOnItemClickListener(OnItemClickListener l) { mItemClick = l; rebuild(); }
    public void setSelection(int position) { mSelectedPosition = position; }
    public int getSelectedItemPosition() { return mSelectedPosition; }
    public long getSelectedItemId() {
        return (mAdapter != null && mSelectedPosition >= 0 && mSelectedPosition < mAdapter.getCount())
            ? mAdapter.getItemId(mSelectedPosition) : -1L;
    }
    public void setEmptyView(View emptyView) { mEmptyView = emptyView; }
    public View getEmptyView() { return mEmptyView; }
    public void addHeaderView(View v) { if (v != null) mContainer.addView(v, 0); }
    public void addFooterView(View v) { if (v != null) mContainer.addView(v); }
    public void setDividerHeight(int height) {}
    public void setChoiceMode(int choiceMode) {}

    private void rebuild() {
        mContainer.removeAllViews();
        if (mAdapter == null) return;
        int n = mAdapter.getCount();
        for (int i = 0; i < n; i++) {
            final int pos = i;
            final long id = mAdapter.getItemId(i);
            final View v = mAdapter.getView(i, null, mContainer);
            if (v != null) {
                if (mItemClick != null) {
                    v.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View clicked) {
                            mSelectedPosition = pos;
                            mItemClick.onItemClick(ListView.this, clicked, pos, id);
                        }
                    });
                }
                mContainer.addView(v);
            }
        }
        invalidate();
    }
}
