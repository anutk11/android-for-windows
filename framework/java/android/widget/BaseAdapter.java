package android.widget;

import android.database.DataSetObservable;
import android.database.DataSetObserver;
import android.view.View;
import android.view.ViewGroup;

public abstract class BaseAdapter implements ListAdapter, SpinnerAdapter {
    private final DataSetObservable mDataSetObservable = new DataSetObservable();
    private Runnable mObserver;

    @Override public abstract int getCount();
    @Override public abstract Object getItem(int position);
    @Override public abstract long getItemId(int position);
    @Override public abstract View getView(int position, View convertView, ViewGroup parent);

    @Override public boolean hasStableIds() { return false; }
    @Override public void registerDataSetObserver(DataSetObserver observer) {
        if (observer != null) mDataSetObservable.registerObserver(observer);
    }
    @Override public void unregisterDataSetObserver(DataSetObserver observer) {
        if (observer != null) mDataSetObservable.unregisterObserver(observer);
    }
    @Override public boolean areAllItemsEnabled() { return true; }
    @Override public boolean isEnabled(int position) { return true; }
    @Override public View getDropDownView(int position, View convertView, ViewGroup parent) {
        return getView(position, convertView, parent);
    }
    @Override public int getItemViewType(int position) { return 0; }
    @Override public int getViewTypeCount() { return 1; }
    @Override public boolean isEmpty() { return getCount() == 0; }

    public void setAfwObserver(Runnable r) { mObserver = r; }

    public void notifyDataSetChanged() {
        mDataSetObservable.notifyChanged();
        if (mObserver != null) mObserver.run();
    }

    public void notifyDataSetInvalidated() {
        mDataSetObservable.notifyInvalidated();
        if (mObserver != null) mObserver.run();
    }
}
