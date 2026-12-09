package androidx.swiperefreshlayout.widget;

import android.content.Context;
import android.widget.FrameLayout;

public class SwipeRefreshLayout extends FrameLayout {
    public interface OnRefreshListener { void onRefresh(); }
    private boolean mRefreshing = false;
    private OnRefreshListener mListener;

    public SwipeRefreshLayout(Context context) { super(context); }
    public void setOnRefreshListener(OnRefreshListener l) { mListener = l; }
    public void setRefreshing(boolean refreshing) { mRefreshing = refreshing; }
    public boolean isRefreshing() { return mRefreshing; }
    public void setColorSchemeColors(int... colors) {}
}
