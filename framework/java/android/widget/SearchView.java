package android.widget;

import android.content.Context;
import android.util.AttributeSet;

public class SearchView extends LinearLayout implements android.view.CollapsibleActionView {
    public interface OnQueryTextListener {
        boolean onQueryTextSubmit(String query);
        boolean onQueryTextChange(String newText);
    }

    private final EditText mQuery;
    private OnQueryTextListener mListener;

    public SearchView(Context context) { this(context, null); }
    public SearchView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mQuery = new EditText(context, attrs);
        addView(mQuery, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    public CharSequence getQuery() { return mQuery.getText(); }
    public void setQuery(CharSequence query, boolean submit) {
        mQuery.setText(query);
        if (submit && mListener != null) mListener.onQueryTextSubmit(query != null ? query.toString() : "");
    }
    public void setOnQueryTextListener(OnQueryTextListener listener) { mListener = listener; }
    public void setIconifiedByDefault(boolean iconified) {}
    public void setIconified(boolean iconify) {}
    public void setQueryHint(CharSequence hint) {}
    @Override public void onActionViewExpanded() {}
    @Override public void onActionViewCollapsed() {}
}
