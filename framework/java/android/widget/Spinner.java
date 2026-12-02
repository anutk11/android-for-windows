package android.widget;

import android.content.Context;
import android.util.AttributeSet;

public class Spinner extends FrameLayout {
    private SpinnerAdapter mAdapter;
    private int mSelection = 0;

    public Spinner(Context context) { super(context); }
    public Spinner(Context context, AttributeSet attrs) { super(context, attrs); }
    public Spinner(Context context, AttributeSet attrs, int defStyleAttr) { super(context, attrs); }

    public void setAdapter(SpinnerAdapter adapter) { mAdapter = adapter; }
    public SpinnerAdapter getAdapter() { return mAdapter; }
    public void setSelection(int position) { mSelection = position; }
    public void setSelection(int position, boolean animate) { mSelection = position; }
    public int getSelectedItemPosition() { return mSelection; }
    public Object getSelectedItem() {
        return (mAdapter != null && mSelection >= 0 && mSelection < mAdapter.getCount())
            ? mAdapter.getItem(mSelection) : null;
    }
}
