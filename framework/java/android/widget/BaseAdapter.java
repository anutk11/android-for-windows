package android.widget;

import android.view.View;
import android.view.ViewGroup;

public abstract class BaseAdapter {
    private Runnable mObserver;

    public abstract int getCount();
    public abstract Object getItem(int position);
    public abstract long getItemId(int position);
    public abstract View getView(int position, View convertView, ViewGroup parent);

    public boolean isEmpty() { return getCount() == 0; }
    public void setAfwObserver(Runnable r) { mObserver = r; }
    public void notifyDataSetChanged() { if (mObserver != null) mObserver.run(); }
}
