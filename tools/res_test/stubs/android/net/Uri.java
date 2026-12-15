package android.net;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class Uri {
    private final String mRaw;

    private Uri(String raw) {
        mRaw = raw != null ? raw : "";
    }

    public static Uri parse(String uriString) {
        return new Uri(uriString);
    }

    public String getScheme() {
        int idx = mRaw.indexOf(':');
        return idx > 0 ? mRaw.substring(0, idx) : null;
    }

    public String getAuthority() {
        int idx = mRaw.indexOf("://");
        if (idx < 0) return null;
        int start = idx + 3;
        int slash = mRaw.indexOf('/', start);
        return slash < 0 ? mRaw.substring(start) : mRaw.substring(start, slash);
    }

    public String getPath() {
        int idx = mRaw.indexOf("://");
        if (idx < 0) return mRaw;
        int slash = mRaw.indexOf('/', idx + 3);
        return slash < 0 ? "" : mRaw.substring(slash);
    }

    public List<String> getPathSegments() {
        String p = getPath();
        if (p == null || p.isEmpty()) return Collections.emptyList();
        if (p.startsWith("/")) p = p.substring(1);
        return p.isEmpty() ? Collections.<String>emptyList() : Arrays.asList(p.split("/"));
    }

    @Override public String toString() { return mRaw; }
    @Override public int hashCode() { return mRaw.hashCode(); }
    @Override public boolean equals(Object o) {
        return (o instanceof Uri) && mRaw.equals(((Uri) o).mRaw);
    }
}
