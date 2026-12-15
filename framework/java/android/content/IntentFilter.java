package android.content;

import android.net.Uri;
import android.os.Parcel;
import android.os.Parcelable;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/** Clean-room IntentFilter supporting Context.registerReceiver and LocalBroadcastManager. */
public class IntentFilter implements Parcelable {
    public static final int SYSTEM_HIGH_PRIORITY = 1000;
    public static final int SYSTEM_LOW_PRIORITY = -1000;

    public static final int MATCH_CATEGORY_MASK = 0xfff0000;
    public static final int MATCH_ADJUSTMENT_MASK = 0x000ffff;
    public static final int MATCH_ADJUSTMENT_NORMAL = 0x8000;
    public static final int MATCH_CATEGORY_EMPTY = 0x0100000;
    public static final int MATCH_CATEGORY_SCHEME = 0x0200000;
    public static final int MATCH_CATEGORY_HOST = 0x0300000;
    public static final int MATCH_CATEGORY_PORT = 0x0400000;
    public static final int MATCH_CATEGORY_PATH = 0x0500000;
    public static final int MATCH_CATEGORY_SCHEME_SPECIFIC_PART = 0x0580000;
    public static final int MATCH_CATEGORY_TYPE = 0x0600000;

    public static final int NO_MATCH_TYPE = -1;
    public static final int NO_MATCH_DATA = -2;
    public static final int NO_MATCH_ACTION = -3;
    public static final int NO_MATCH_CATEGORY = -4;

    public static class MalformedMimeTypeException extends Exception {
        public MalformedMimeTypeException() {}
        public MalformedMimeTypeException(String name) { super(name); }
    }

    private int mPriority = 0;
    private final List<String> mActions = new ArrayList<>();
    private final List<String> mCategories = new ArrayList<>();
    private final List<String> mDataSchemes = new ArrayList<>();
    private final List<String> mDataTypes = new ArrayList<>();

    public IntentFilter() {}

    public IntentFilter(String action) {
        addAction(action);
    }

    public IntentFilter(String action, String dataType) throws MalformedMimeTypeException {
        addAction(action);
        addDataType(dataType);
    }

    public IntentFilter(IntentFilter o) {
        if (o != null) {
            mPriority = o.mPriority;
            mActions.addAll(o.mActions);
            mCategories.addAll(o.mCategories);
            mDataSchemes.addAll(o.mDataSchemes);
            mDataTypes.addAll(o.mDataTypes);
        }
    }

    public static IntentFilter create(String action, String dataType) {
        try {
            return new IntentFilter(action, dataType);
        } catch (MalformedMimeTypeException e) {
            throw new RuntimeException("Bad MIME type", e);
        }
    }

    public final void setPriority(int priority) { mPriority = priority; }
    public final int getPriority() { return mPriority; }

    public final void addAction(String action) {
        if (action != null && !mActions.contains(action)) mActions.add(action);
    }
    public final int countActions() { return mActions.size(); }
    public final String getAction(int index) { return mActions.get(index); }
    public final boolean hasAction(String action) { return action != null && mActions.contains(action); }
    public final boolean matchAction(String action) { return hasAction(action); }
    public final Iterator<String> actionsIterator() { return mActions.iterator(); }

    public final void addCategory(String category) {
        if (category != null && !mCategories.contains(category)) mCategories.add(category);
    }
    public final int countCategories() { return mCategories.size(); }
    public final String getCategory(int index) { return mCategories.get(index); }
    public final boolean hasCategory(String category) { return category != null && mCategories.contains(category); }
    public final Iterator<String> categoriesIterator() { return mCategories.iterator(); }

    public final void addDataScheme(String scheme) {
        if (scheme != null && !mDataSchemes.contains(scheme)) mDataSchemes.add(scheme);
    }
    public final int countDataSchemes() { return mDataSchemes.size(); }
    public final String getDataScheme(int index) { return mDataSchemes.get(index); }
    public final boolean hasDataScheme(String scheme) { return scheme != null && mDataSchemes.contains(scheme); }
    public final Iterator<String> schemesIterator() { return mDataSchemes.iterator(); }

    public final void addDataType(String type) throws MalformedMimeTypeException {
        if (type == null || type.indexOf('/') < 0) throw new MalformedMimeTypeException(type);
        if (!mDataTypes.contains(type)) mDataTypes.add(type);
    }
    public final int countDataTypes() { return mDataTypes.size(); }
    public final String getDataType(int index) { return mDataTypes.get(index); }
    public final boolean hasDataType(String type) { return type != null && mDataTypes.contains(type); }
    public final Iterator<String> typesIterator() { return mDataTypes.iterator(); }

    public final String matchCategories(Set<String> categories) {
        if (categories == null) return null;
        for (String c : categories) {
            if (!mCategories.contains(c)) return c;
        }
        return null;
    }

    public final int match(ContentResolver resolver, Intent intent, boolean resolve, String logTag) {
        if (intent == null) return NO_MATCH_ACTION;
        String type = resolve ? intent.resolveTypeIfNeeded(resolver) : intent.getType();
        return match(intent.getAction(), type, intent.getScheme(), intent.getData(), intent.getCategories(), logTag);
    }

    public final int match(String action, String type, String scheme, Uri data, Set<String> categories, String logTag) {
        if (action != null && !matchAction(action)) return NO_MATCH_ACTION;
        if (!mDataSchemes.isEmpty()) {
            if (scheme == null || !mDataSchemes.contains(scheme)) return NO_MATCH_DATA;
        }
        if (!mDataTypes.isEmpty()) {
            if (type == null) return NO_MATCH_TYPE;
            boolean ok = false;
            for (String dt : mDataTypes) {
                if (dt.equals(type) || dt.equals("*/*") || (dt.endsWith("/*") && type.startsWith(dt.substring(0, dt.length() - 1)))) {
                    ok = true; break;
                }
            }
            if (!ok) return NO_MATCH_TYPE;
        }
        if (matchCategories(categories) != null) return NO_MATCH_CATEGORY;
        return MATCH_CATEGORY_EMPTY + MATCH_ADJUSTMENT_NORMAL;
    }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel dest, int flags) {}

    public static final Parcelable.Creator<IntentFilter> CREATOR = new Parcelable.Creator<IntentFilter>() {
        @Override public IntentFilter createFromParcel(Parcel source) { return new IntentFilter(); }
        @Override public IntentFilter[] newArray(int size) { return new IntentFilter[size]; }
    };
}
