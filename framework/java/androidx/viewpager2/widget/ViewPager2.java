package androidx.viewpager2.widget;

import android.content.Context;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;

public class ViewPager2 extends FrameLayout {
    private int mCurrentItem = 0;
    private RecyclerView.Adapter<?> mAdapter;

    public ViewPager2(Context context) { super(context); }
    public void setAdapter(RecyclerView.Adapter<?> adapter) { mAdapter = adapter; }
    public RecyclerView.Adapter<?> getAdapter() { return mAdapter; }
    public void setCurrentItem(int item) { mCurrentItem = item; }
    public void setCurrentItem(int item, boolean smooth) { mCurrentItem = item; }
    public int getCurrentItem() { return mCurrentItem; }
    public void setOffscreenPageLimit(int limit) {}
}
