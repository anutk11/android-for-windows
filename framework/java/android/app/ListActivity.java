package android.app;

import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;

/**
 * Pure-Java android.app.ListActivity overriding framework.jar's ListActivity
 * (which relies on com.android.internal.R.layout.list_content_simple).
 * Provides a real header + ListView (android.R.id.list) for classic Android apps like MuPDF.
 */
public class ListActivity extends Activity {
    protected ListAdapter mAdapter;
    protected ListView mList;
    private boolean mFinishedStart = false;

    protected void onListItemClick(ListView l, View v, int position, long id) {}

    @Override
    protected void onRestoreInstanceState(Bundle state) {
        ensureList();
        super.onRestoreInstanceState(state);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }

    @Override
    public void onContentChanged() {
        super.onContentChanged();
        View emptyView = findViewById(0x01020004); // android.R.id.empty
        View lv = findViewById(0x0102000a);        // android.R.id.list
        if (lv instanceof ListView) {
            mList = (ListView) lv;
            if (emptyView != null) mList.setEmptyView(emptyView);
            mList.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                    onListItemClick(mList, view, position, id);
                }
            });
            if (mFinishedStart && mAdapter != null) {
                mList.setAdapter(mAdapter);
            }
            mFinishedStart = true;
        }
    }

    public void setListAdapter(ListAdapter adapter) {
        synchronized (this) {
            ensureList();
            mAdapter = adapter;
            if (mList != null) mList.setAdapter(adapter);
        }
    }

    public void setSelection(int position) {
        ensureList();
        if (mList != null) mList.setSelection(position);
    }

    public int getSelectedItemPosition() {
        ensureList();
        return mList != null ? mList.getSelectedItemPosition() : -1;
    }

    public long getSelectedItemId() {
        ensureList();
        return mList != null ? mList.getSelectedItemId() : -1L;
    }

    public ListView getListView() {
        ensureList();
        return mList;
    }

    public ListAdapter getListAdapter() {
        return mAdapter;
    }

    private void ensureList() {
        if (mList != null) return;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF1A1C22);

        TextView header = new TextView(this);
        CharSequence title = getTitle();
        header.setText((title != null && title.length() > 0) ? title : getPackageName());
        header.setTextColor(Color.WHITE);
        header.setTextSize(18f);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setBackgroundColor(0xFF283593);
        header.setPadding(16, 14, 16, 14);
        header.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        root.addView(header, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 52));

        ListView lv = new ListView(this);
        lv.setId(0x0102000a); // android.R.id.list
        root.addView(lv, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        onContentChanged();
    }
}
