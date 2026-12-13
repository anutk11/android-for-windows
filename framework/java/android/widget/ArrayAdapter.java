package android.widget;

import android.content.Context;
import android.content.res.Resources;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * Clean-room AOSP-conformant android.widget.ArrayAdapter<T> implementing Filterable and ThemedSpinnerAdapter.
 */
public class ArrayAdapter<T> extends BaseAdapter implements Filterable, ThemedSpinnerAdapter {
    private final Context mContext;
    private final int mResource;
    private final int mFieldId;
    private int mDropDownResource;
    private Resources.Theme mDropDownTheme;
    private List<T> mItems;
    private List<T> mOriginalValues;
    private Filter mFilter;

    public ArrayAdapter(Context context, int resource) {
        this(context, resource, 0, new ArrayList<T>());
    }

    public ArrayAdapter(Context context, int resource, int textViewResourceId) {
        this(context, resource, textViewResourceId, new ArrayList<T>());
    }

    public ArrayAdapter(Context context, int resource, List<T> objects) {
        this(context, resource, 0, objects);
    }

    public ArrayAdapter(Context context, int resource, int textViewResourceId, List<T> objects) {
        mContext = context;
        mResource = resource;
        mDropDownResource = resource;
        mFieldId = textViewResourceId;
        mItems = objects != null ? objects : new ArrayList<T>();
    }

    public ArrayAdapter(Context context, int resource, T[] objects) {
        this(context, resource, 0, objects);
    }

    public ArrayAdapter(Context context, int resource, int textViewResourceId, T[] objects) {
        this(context, resource, textViewResourceId,
                objects != null ? new ArrayList<>(Arrays.asList(objects)) : new ArrayList<T>());
    }

    public static ArrayAdapter<CharSequence> createFromResource(Context context, int textArrayResId, int textViewResId) {
        CharSequence[] strings = (context != null && context.getResources() != null)
                ? context.getResources().getTextArray(textArrayResId) : new CharSequence[0];
        return new ArrayAdapter<>(context, textViewResId, strings != null ? strings : new CharSequence[0]);
    }

    public Context getContext() { return mContext; }
    public void setDropDownViewResource(int resource) { mDropDownResource = resource; }
    @Override public void setDropDownViewTheme(Resources.Theme theme) { mDropDownTheme = theme; }
    @Override public Resources.Theme getDropDownViewTheme() { return mDropDownTheme; }

    public void add(T object) { mItems.add(object); notifyDataSetChanged(); }
    public void addAll(Collection<? extends T> collection) { if (collection != null) mItems.addAll(collection); notifyDataSetChanged(); }
    @SafeVarargs
    public final void addAll(T... items) { if (items != null) mItems.addAll(Arrays.asList(items)); notifyDataSetChanged(); }
    public void insert(T object, int index) { mItems.add(index, object); notifyDataSetChanged(); }
    public void remove(T object) { mItems.remove(object); notifyDataSetChanged(); }
    public void clear() { mItems.clear(); notifyDataSetChanged(); }
    public int getPosition(T item) { return mItems.indexOf(item); }

    @Override public int getCount() { return mItems.size(); }
    @Override public T getItem(int position) { return mItems.get(position); }
    @Override public long getItemId(int position) { return position; }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        return createViewFromResource(position, convertView, parent, mResource);
    }

    @Override
    public View getDropDownView(int position, View convertView, ViewGroup parent) {
        return createViewFromResource(position, convertView, parent, mDropDownResource);
    }

    private View createViewFromResource(int position, View convertView, ViewGroup parent, int resource) {
        View view = convertView;
        TextView tv = null;
        if (view == null && resource != 0 && mContext != null) {
            try {
                view = LayoutInflater.from(mContext).inflate(resource, parent, false);
            } catch (Throwable ignored) {}
        }
        if (view != null) {
            if (mFieldId != 0) {
                View found = view.findViewById(mFieldId);
                if (found instanceof TextView) tv = (TextView) found;
            } else if (view instanceof TextView) {
                tv = (TextView) view;
            }
        }
        if (tv == null) {
            tv = new TextView(mContext);
            tv.setPadding(12, 10, 12, 10);
            view = tv;
        }
        T item = mItems.get(position);
        tv.setText(item instanceof CharSequence ? (CharSequence) item : (item != null ? item.toString() : ""));
        return view;
    }

    @Override
    public Filter getFilter() {
        if (mFilter == null) {
            mFilter = new Filter() {
                @Override
                protected FilterResults performFiltering(CharSequence prefix) {
                    FilterResults results = new FilterResults();
                    if (mOriginalValues == null) mOriginalValues = new ArrayList<>(mItems);
                    if (prefix == null || prefix.length() == 0) {
                        ArrayList<T> list = new ArrayList<>(mOriginalValues);
                        results.values = list;
                        results.count = list.size();
                    } else {
                        String q = prefix.toString().toLowerCase();
                        ArrayList<T> matches = new ArrayList<>();
                        for (T item : mOriginalValues) {
                            if (item != null && item.toString().toLowerCase().contains(q)) {
                                matches.add(item);
                            }
                        }
                        results.values = matches;
                        results.count = matches.size();
                    }
                    return results;
                }

                @SuppressWarnings("unchecked")
                @Override
                protected void publishResults(CharSequence constraint, FilterResults results) {
                    mItems = (results != null && results.values instanceof List)
                            ? (List<T>) results.values : new ArrayList<T>();
                    if (results != null && results.count > 0) notifyDataSetChanged();
                    else notifyDataSetInvalidated();
                }
            };
        }
        return mFilter;
    }
}
