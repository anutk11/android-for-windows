package android.widget;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ArrayAdapter<T> extends BaseAdapter {
    private final Context mContext;
    private final List<T> mItems;

    public ArrayAdapter(Context context, int resource, List<T> objects) {
        mContext = context;
        mItems = objects != null ? objects : new ArrayList<T>();
    }

    public ArrayAdapter(Context context, int resource, T[] objects) {
        mContext = context;
        mItems = objects != null ? new ArrayList<>(Arrays.asList(objects)) : new ArrayList<T>();
    }

    public void add(T object) { mItems.add(object); notifyDataSetChanged(); }
    public void clear() { mItems.clear(); notifyDataSetChanged(); }

    @Override public int getCount() { return mItems.size(); }
    @Override public T getItem(int position) { return mItems.get(position); }
    @Override public long getItemId(int position) { return position; }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        TextView tv = (convertView instanceof TextView) ? (TextView) convertView : new TextView(mContext);
        T item = mItems.get(position);
        tv.setText(item != null ? item.toString() : "");
        tv.setPadding(12, 10, 12, 10);
        return tv;
    }
}
