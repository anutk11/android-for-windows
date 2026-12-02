package android.app;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import java.util.LinkedHashMap;
import java.util.Map;

public class DownloadManager {
    public static final String ACTION_DOWNLOAD_COMPLETE = "android.intent.action.DOWNLOAD_COMPLETE";
    public static final String ACTION_NOTIFICATION_CLICKED = "android.intent.action.DOWNLOAD_NOTIFICATION_CLICKED";
    public static final String ACTION_VIEW_DOWNLOADS = "android.intent.action.VIEW_DOWNLOADS";
    public static final String EXTRA_DOWNLOAD_ID = "extra_download_id";

    public static final String COLUMN_ID = "_id";
    public static final String COLUMN_TITLE = "title";
    public static final String COLUMN_DESCRIPTION = "description";
    public static final String COLUMN_URI = "uri";
    public static final String COLUMN_LOCAL_URI = "local_uri";
    public static final String COLUMN_STATUS = "status";
    public static final String COLUMN_REASON = "reason";
    public static final String COLUMN_BYTES_DOWNLOADED_SO_FAR = "bytes_so_far";
    public static final String COLUMN_TOTAL_SIZE_BYTES = "total_size";

    public static final int STATUS_PENDING = 1;
    public static final int STATUS_RUNNING = 2;
    public static final int STATUS_PAUSED = 4;
    public static final int STATUS_SUCCESSFUL = 8;
    public static final int STATUS_FAILED = 16;

    public static class Request {
        public static final int NETWORK_MOBILE = 1;
        public static final int NETWORK_WIFI = 2;
        public static final int VISIBILITY_VISIBLE = 0;
        public static final int VISIBILITY_VISIBLE_NOTIFY_COMPLETED = 1;
        public static final int VISIBILITY_HIDDEN = 2;

        final Uri mUri;
        CharSequence mTitle = "";
        CharSequence mDescription = "";
        Uri mDestUri;

        public Request(Uri uri) { mUri = uri; }
        public Request setTitle(CharSequence title) { mTitle = title != null ? title : ""; return this; }
        public Request setDescription(CharSequence desc) { mDescription = desc != null ? desc : ""; return this; }
        public Request setMimeType(String mimeType) { return this; }
        public Request setNotificationVisibility(int visibility) { return this; }
        public Request setAllowedNetworkTypes(int flags) { return this; }
        public Request setAllowedOverRoaming(boolean allowed) { return this; }
        public Request setAllowedOverMetered(boolean allow) { return this; }
        public Request addRequestHeader(String header, String value) { return this; }
        public Request setDestinationUri(Uri uri) { mDestUri = uri; return this; }
        public Request setDestinationInExternalPublicDir(String dirType, String subPath) { return this; }
        public Request setDestinationInExternalFilesDir(android.content.Context ctx, String dirType, String subPath) { return this; }
        public Request allowScanningByMediaScanner() { return this; }
    }

    public static class Query {
        long[] mIds;
        public Query setFilterById(long... ids) { mIds = ids; return this; }
        public Query setFilterByStatus(int flags) { return this; }
    }

    private long mNextId = 1L;
    private final Map<Long, Request> mDownloads = new LinkedHashMap<>();

    public synchronized long enqueue(Request request) {
        long id = mNextId++;
        if (request != null) mDownloads.put(id, request);
        return id;
    }

    public synchronized int remove(long... ids) {
        int n = 0;
        if (ids != null) {
            for (long id : ids) if (mDownloads.remove(id) != null) n++;
        }
        return n;
    }

    public synchronized Cursor query(Query query) {
        MatrixCursor mc = new MatrixCursor(new String[]{
            COLUMN_ID, COLUMN_TITLE, COLUMN_DESCRIPTION, COLUMN_URI, COLUMN_LOCAL_URI,
            COLUMN_STATUS, COLUMN_REASON, COLUMN_BYTES_DOWNLOADED_SO_FAR, COLUMN_TOTAL_SIZE_BYTES
        });
        for (Map.Entry<Long, Request> e : mDownloads.entrySet()) {
            Request r = e.getValue();
            mc.addRow(new Object[]{
                e.getKey(),
                String.valueOf(r.mTitle),
                String.valueOf(r.mDescription),
                r.mUri != null ? r.mUri.toString() : "",
                r.mDestUri != null ? r.mDestUri.toString() : "",
                STATUS_SUCCESSFUL, 0, 0L, 0L
            });
        }
        return mc;
    }

    public synchronized Uri getUriForDownloadedFile(long id) {
        Request r = mDownloads.get(id);
        return r != null ? r.mDestUri : null;
    }

    public String getMimeTypeForDownloadedFile(long id) { return "application/octet-stream"; }
}
