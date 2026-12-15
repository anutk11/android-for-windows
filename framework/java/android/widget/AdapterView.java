package android.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.ContextMenu;
import android.view.View;
import android.view.ViewGroup;

/**
 * Clean-room AOSP-conformant android.widget.AdapterView<T extends Adapter>.
 */
public abstract class AdapterView<T extends Adapter> extends ViewGroup {
    public static final int INVALID_POSITION = -1;
    public static final long INVALID_ROW_ID = Long.MIN_VALUE;
    public static final int ITEM_VIEW_TYPE_IGNORE = -1;
    public static final int ITEM_VIEW_TYPE_HEADER_OR_FOOTER = -2;

    public interface OnItemClickListener {
        void onItemClick(AdapterView<?> parent, View view, int position, long id);
    }

    public interface OnItemLongClickListener {
        boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id);
    }

    public interface OnItemSelectedListener {
        void onItemSelected(AdapterView<?> parent, View view, int position, long id);
        void onNothingSelected(AdapterView<?> parent);
    }

    public static class AdapterContextMenuInfo implements ContextMenu.ContextMenuInfo {
        public View targetView;
        public int position;
        public long id;

        public AdapterContextMenuInfo(View targetView, int position, long id) {
            this.targetView = targetView;
            this.position = position;
            this.id = id;
        }
    }

    protected int mFirstPosition = 0;
    protected int mItemCount = 0;
    protected int mSelectedPosition = INVALID_POSITION;
    protected long mSelectedRowId = INVALID_ROW_ID;
    protected OnItemClickListener mOnItemClickListener;
    protected OnItemLongClickListener mOnItemLongClickListener;
    protected OnItemSelectedListener mOnItemSelectedListener;
    protected View mEmptyView;

    public AdapterView(Context context) {
        super(context);
    }

    public AdapterView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public AdapterView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public AdapterView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    public void setOnItemClickListener(OnItemClickListener listener) {
        mOnItemClickListener = listener;
    }

    public final OnItemClickListener getOnItemClickListener() {
        return mOnItemClickListener;
    }

    public boolean performItemClick(View view, int position, long id) {
        if (mOnItemClickListener != null) {
            mOnItemClickListener.onItemClick(this, view, position, id);
            return true;
        }
        return false;
    }

    public void setOnItemLongClickListener(OnItemLongClickListener listener) {
        if (!isLongClickable()) {
            setLongClickable(true);
        }
        mOnItemLongClickListener = listener;
    }

    public final OnItemLongClickListener getOnItemLongClickListener() {
        return mOnItemLongClickListener;
    }

    public void setOnItemSelectedListener(OnItemSelectedListener listener) {
        mOnItemSelectedListener = listener;
    }

    public final OnItemSelectedListener getOnItemSelectedListener() {
        return mOnItemSelectedListener;
    }

    public abstract T getAdapter();

    public abstract void setAdapter(T adapter);

    public int getSelectedItemPosition() {
        return mSelectedPosition;
    }

    public long getSelectedItemId() {
        return mSelectedRowId;
    }

    public abstract View getSelectedView();

    public Object getSelectedItem() {
        T adapter = getAdapter();
        int selection = getSelectedItemPosition();
        if (adapter != null && adapter.getCount() > 0 && selection >= 0 && selection < adapter.getCount()) {
            return adapter.getItem(selection);
        }
        return null;
    }

    public int getCount() {
        T adapter = getAdapter();
        return adapter != null ? adapter.getCount() : mItemCount;
    }

    public int getPositionForView(View view) {
        View cur = view;
        try {
            while (cur != null) {
                Object parent = cur.getParent();
                if (parent == this) {
                    int childCount = getChildCount();
                    for (int i = 0; i < childCount; i++) {
                        if (getChildAt(i) == cur) {
                            return mFirstPosition + i;
                        }
                    }
                    return INVALID_POSITION;
                }
                if (parent instanceof View) {
                    cur = (View) parent;
                } else {
                    break;
                }
            }
        } catch (ClassCastException ignored) {
            return INVALID_POSITION;
        }
        return INVALID_POSITION;
    }

    public int getFirstVisiblePosition() {
        return mFirstPosition;
    }

    public int getLastVisiblePosition() {
        int c = getChildCount();
        return c > 0 ? (mFirstPosition + c - 1) : -1;
    }

    public abstract void setSelection(int position);

    public void setEmptyView(View emptyView) {
        mEmptyView = emptyView;
        updateEmptyStatus(getCount() == 0);
    }

    public View getEmptyView() {
        return mEmptyView;
    }

    protected void updateEmptyStatus(boolean empty) {
        if (mEmptyView != null) {
            mEmptyView.setVisibility(empty ? VISIBLE : GONE);
        }
    }

    public Object getItemAtPosition(int position) {
        T adapter = getAdapter();
        if (adapter == null || position < 0 || position >= adapter.getCount()) {
            return null;
        }
        return adapter.getItem(position);
    }

    public long getItemIdAtPosition(int position) {
        T adapter = getAdapter();
        if (adapter == null || position < 0 || position >= adapter.getCount()) {
            return INVALID_ROW_ID;
        }
        return adapter.getItemId(position);
    }

    protected void setSelectedPositionInt(int position) {
        mSelectedPosition = position;
        mSelectedRowId = getItemIdAtPosition(position);
    }

    protected boolean canAnimate() {
        return getCount() > 0;
    }

    public CharSequence getAccessibilityClassName() {
        return AdapterView.class.getName();
    }
}
