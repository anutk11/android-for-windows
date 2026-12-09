package android.app;

import android.content.ComponentName;
import android.content.DialogInterface;
import java.util.Collections;
import java.util.List;

public class SearchManager implements DialogInterface.OnDismissListener, DialogInterface.OnCancelListener {
    public static final String QUERY = "query";
    public static final String USER_QUERY = "user_query";
    public static final String APP_DATA = "app_data";

    public interface OnDismissListener { void onDismiss(); }
    public interface OnCancelListener { void onCancel(); }

    public SearchableInfo getSearchableInfo(ComponentName componentName) { return null; }
    public List<SearchableInfo> getSearchablesInGlobalSearch() { return Collections.emptyList(); }
    public void setOnDismissListener(OnDismissListener listener) {}
    public void setOnCancelListener(OnCancelListener listener) {}
    public void stopSearch() {}
    @Override public void onDismiss(DialogInterface dialog) {}
    @Override public void onCancel(DialogInterface dialog) {}
}
