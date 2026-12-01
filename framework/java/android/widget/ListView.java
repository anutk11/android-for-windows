package android.widget;

import android.content.Context;
import android.view.View;

public class ListView extends ScrollView {
    public interface OnItemClickListener {
        void onItemClick(ListView parent, View view, int position, long id);
    }

    private final LinearLayout mContainer;
    private BaseAdapter mAdapter;
    private OnItemClickListener mItemClick;

    public ListView(Context context) { this(context, null); }
    public ListView(Context context, android.util.AttributeSet attrs) {
        super(context, attrs);
        mContainer = new LinearLayout(context);
        mContainer.setOrientation(LinearLayout.VERTICAL);
        addView(mContainer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    public void setAdapter(BaseAdapter adapter) {
        mAdapter = adapter;
        if (mAdapter != null) {
            mAdapter.setAfwObserver(new Runnable() {
                @Override public void run() { rebuild(); }
            });
        }
        rebuild();
    }

    public BaseAdapter getAdapter() { return mAdapter; }
    public void setOnItemClickListener(OnItemClickListener l) { mItemClick = l; rebuild(); }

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
