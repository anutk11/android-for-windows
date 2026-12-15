package android.app;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * AOSP API 34-conformant DownloadManager with real background HTTP/HTTPS file downloads,
 * status/byte progress tracking, Query filtering, openDownloadedFile, and ACTION_DOWNLOAD_COMPLETE broadcast.
 */
public class DownloadManager {
    public static final String ACTION_DOWNLOAD_COMPLETE = "android.intent.action.DOWNLOAD_COMPLETE";
    public static final String ACTION_NOTIFICATION_CLICKED = "android.intent.action.DOWNLOAD_NOTIFICATION_CLICKED";
    public static final String ACTION_VIEW_DOWNLOADS = "android.intent.action.VIEW_DOWNLOADS";
    public static final String EXTRA_DOWNLOAD_ID = "extra_download_id";
    public static final String EXTRA_NOTIFICATION_CLICK_DOWNLOAD_IDS = "extra_click_download_ids";

    public static final String COLUMN_ID = "_id";
    public static final String COLUMN_TITLE = "title";
    public static final String COLUMN_DESCRIPTION = "description";
    public static final String COLUMN_URI = "uri";
    public static final String COLUMN_MEDIA_TYPE = "media_type";
    public static final String COLUMN_TOTAL_SIZE_BYTES = "total_size";
    public static final String COLUMN_LOCAL_URI = "local_uri";
    public static final String COLUMN_LOCAL_FILENAME = "local_filename";
    public static final String COLUMN_STATUS = "status";
    public static final String COLUMN_REASON = "reason";
    public static final String COLUMN_BYTES_DOWNLOADED_SO_FAR = "bytes_so_far";
    public static final String COLUMN_LAST_MODIFIED_TIMESTAMP = "last_modified_timestamp";
    public static final String COLUMN_MEDIAPROVIDER_URI = "mediaprovider_uri";

    public static final int STATUS_PENDING = 1 << 0;
    public static final int STATUS_RUNNING = 1 << 1;
    public static final int STATUS_PAUSED = 1 << 2;
    public static final int STATUS_SUCCESSFUL = 1 << 3;
    public static final int STATUS_FAILED = 1 << 4;

    public static final int ERROR_UNKNOWN = 1000;
    public static final int ERROR_FILE_ERROR = 1001;
    public static final int ERROR_UNHANDLED_HTTP_CODE = 1002;
    public static final int ERROR_HTTP_DATA_ERROR = 1004;
    public static final int ERROR_TOO_MANY_REDIRECTS = 1005;
    public static final int ERROR_INSUFFICIENT_SPACE = 1006;
    public static final int ERROR_DEVICE_NOT_FOUND = 1007;
    public static final int ERROR_CANNOT_RESUME = 1008;
    public static final int ERROR_FILE_ALREADY_EXISTS = 1009;

    public static final int PAUSED_WAITING_TO_RETRY = 1;
    public static final int PAUSED_WAITING_FOR_NETWORK = 2;
    public static final int PAUSED_QUEUED_FOR_WIFI = 3;
    public static final int PAUSED_UNKNOWN = 4;

    private static final long MAX_DOWNLOAD_BYTES = 256L * 1024L * 1024L;

    public static class Request {
        public static final int NETWORK_MOBILE = 1;
        public static final int NETWORK_WIFI = 2;
        public static final int VISIBILITY_VISIBLE = 0;
        public static final int VISIBILITY_VISIBLE_NOTIFY_COMPLETED = 1;
        public static final int VISIBILITY_HIDDEN = 2;
        public static final int VISIBILITY_VISIBLE_NOTIFY_ONLY_COMPLETION = 3;

        final Uri mUri;
        CharSequence mTitle = "";
        CharSequence mDescription = "";
        String mMimeType = "application/octet-stream";
        Uri mDestUri;
        final Map<String, String> mHeaders = new LinkedHashMap<>();

        public Request(Uri uri) {
            if (uri == null) throw new NullPointerException("uri == null");
            mUri = uri;
        }
        public Request setTitle(CharSequence title) { mTitle = title != null ? title : ""; return this; }
        public Request setDescription(CharSequence desc) { mDescription = desc != null ? desc : ""; return this; }
        public Request setMimeType(String mimeType) {
            if (mimeType != null && !mimeType.isEmpty()) mMimeType = mimeType;
            return this;
        }
        public Request setNotificationVisibility(int visibility) { return this; }
        public Request setAllowedNetworkTypes(int flags) { return this; }
        public Request setAllowedOverRoaming(boolean allowed) { return this; }
        public Request setAllowedOverMetered(boolean allow) { return this; }
        public Request setRequiresCharging(boolean requiresCharging) { return this; }
        public Request setRequiresDeviceIdle(boolean requiresDeviceIdle) { return this; }
        public Request setVisibleInDownloadsUi(boolean isVisible) { return this; }
        public Request addRequestHeader(String header, String value) {
            if (header != null && value != null) mHeaders.put(header, value);
            return this;
        }
        public Request setDestinationUri(Uri uri) { mDestUri = uri; return this; }
        public Request setDestinationInExternalPublicDir(String dirType, String subPath) {
            File base = Environment.getExternalStoragePublicDirectory(
                    dirType != null ? dirType : Environment.DIRECTORY_DOWNLOADS);
            File dst = (subPath != null && !subPath.isEmpty()) ? new File(base, subPath) : new File(base, "download.bin");
            mDestUri = Uri.fromFile(dst);
            return this;
        }
        public Request setDestinationInExternalFilesDir(Context ctx, String dirType, String subPath) {
            File base = (ctx != null) ? ctx.getExternalFilesDir(dirType) : null;
            if (base == null) base = new File(System.getProperty("java.io.tmpdir", "/tmp"), "afw_downloads");
            File dst = (subPath != null && !subPath.isEmpty()) ? new File(base, subPath) : new File(base, "download.bin");
            mDestUri = Uri.fromFile(dst);
            return this;
        }
        public Request allowScanningByMediaScanner() { return this; }
    }

    public static class Query {
        long[] mIds;
        int mStatusFlags = 0;

        public Query setFilterById(long... ids) { mIds = ids; return this; }
        public Query setFilterByStatus(int flags) { mStatusFlags = flags; return this; }
    }

    private static final class DownloadRecord {
        final long id;
        final Uri uri;
        final String title;
        final String description;
        final Map<String, String> headers;
        volatile String mimeType;
        volatile File localFile;
        volatile Uri localUri;
        volatile int status;
        volatile int reason;
        volatile long bytesSoFar;
        volatile long totalBytes;
        volatile long lastModified;
        volatile boolean removed;

        DownloadRecord(long id, Uri uri, String title, String desc, String mime,
                       File localFile, Uri localUri, Map<String, String> headers) {
            this.id = id;
            this.uri = uri;
            this.title = title != null ? title : "";
            this.description = desc != null ? desc : "";
            this.mimeType = mime != null ? mime : "application/octet-stream";
            this.localFile = localFile;
            this.localUri = localUri;
            this.headers = headers != null ? new LinkedHashMap<>(headers) : new LinkedHashMap<String, String>();
            this.status = STATUS_PENDING;
            this.lastModified = System.currentTimeMillis();
        }
    }

    private static final ExecutorService sExecutor = Executors.newCachedThreadPool(new ThreadFactory() {
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "afw-download-mgr");
            t.setDaemon(true);
            return t;
        }
    });

    private long mNextId = 1L;
    private final Map<Long, DownloadRecord> mDownloads = new LinkedHashMap<>();

    private static Uri fileToUri(File f) {
        if (f == null) return null;
        return Uri.parse("file://" + f.getAbsolutePath());
    }

    private static File resolveDestFile(Request request, long id) {
        if (request.mDestUri != null && "file".equalsIgnoreCase(request.mDestUri.getScheme())) {
            String raw = request.mDestUri.toString();
            try {
                java.net.URI u = java.net.URI.create(raw);
                if (u.getPath() != null && !u.getPath().isEmpty()) {
                    return new File(u);
                }
            } catch (Throwable ignored) {}
            String p = request.mDestUri.getPath();
            if (p != null && !p.isEmpty() && !p.startsWith("file:")) return new File(p);
        }
        File dir = new File(System.getProperty("java.io.tmpdir", "/tmp"), "afw_downloads");
        dir.mkdirs();
        return new File(dir, "download_" + id + ".bin");
    }

    public synchronized long enqueue(Request request) {
        if (request == null) throw new NullPointerException("request == null");
        final long id = mNextId++;
        File destFile = resolveDestFile(request, id);
        Uri localUri = request.mDestUri != null ? request.mDestUri : fileToUri(destFile);
        final DownloadRecord rec = new DownloadRecord(
                id, request.mUri, String.valueOf(request.mTitle), String.valueOf(request.mDescription),
                request.mMimeType, destFile, localUri, request.mHeaders);
        mDownloads.put(id, rec);

        String scheme = request.mUri != null ? request.mUri.getScheme() : null;
        if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
            sExecutor.execute(new Runnable() {
                @Override public void run() { runHttpDownload(rec); }
            });
        } else {
            rec.status = STATUS_SUCCESSFUL;
            rec.lastModified = System.currentTimeMillis();
        }
        return id;
    }

    private static void runHttpDownload(DownloadRecord rec) {
        if (rec.removed) return;
        rec.status = STATUS_RUNNING;
        rec.lastModified = System.currentTimeMillis();
        HttpURLConnection conn = null;
        File tmp = null;
        try {
            URL url = new URL(rec.uri.toString());
            conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            for (Map.Entry<String, String> h : rec.headers.entrySet()) {
                conn.setRequestProperty(h.getKey(), h.getValue());
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                rec.status = STATUS_FAILED;
                rec.reason = code >= 400 ? code : ERROR_UNHANDLED_HTTP_CODE;
                rec.lastModified = System.currentTimeMillis();
                return;
            }
            String ct = conn.getContentType();
            if (ct != null && !ct.isEmpty()) {
                int semi = ct.indexOf(';');
                rec.mimeType = (semi > 0 ? ct.substring(0, semi) : ct).trim();
            }
            long cl = conn.getContentLengthLong();
            if (cl >= 0) rec.totalBytes = cl;
            File parent = rec.localFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            tmp = new File(parent != null ? parent : new File("."), rec.localFile.getName() + ".part");
            long copied = 0;
            byte[] buf = new byte[16384];
            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                int r;
                while (!rec.removed && (r = in.read(buf)) > 0) {
                    copied += r;
                    if (copied > MAX_DOWNLOAD_BYTES) {
                        throw new java.io.IOException("Download exceeds 256 MiB limit");
                    }
                    out.write(buf, 0, r);
                    rec.bytesSoFar = copied;
                }
                out.flush();
            }
            if (rec.removed) {
                tmp.delete();
                return;
            }
            if (!tmp.renameTo(rec.localFile)) {
                try (InputStream in2 = new java.io.FileInputStream(tmp);
                     FileOutputStream out2 = new FileOutputStream(rec.localFile)) {
                    int r;
                    while ((r = in2.read(buf)) > 0) out2.write(buf, 0, r);
                }
                tmp.delete();
            }
            rec.totalBytes = copied;
            rec.bytesSoFar = copied;
            rec.status = STATUS_SUCCESSFUL;
            rec.reason = 0;
            rec.lastModified = System.currentTimeMillis();
            broadcastComplete(rec.id);
        } catch (Throwable t) {
            if (tmp != null) tmp.delete();
            if (!rec.removed) {
                rec.status = STATUS_FAILED;
                rec.reason = ERROR_HTTP_DATA_ERROR;
                rec.lastModified = System.currentTimeMillis();
                broadcastComplete(rec.id);
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static void broadcastComplete(long id) {
        try {
            Application app = com.afw.AfwLauncher.getApplication();
            if (app != null) {
                Intent done = new Intent(ACTION_DOWNLOAD_COMPLETE);
                done.putExtra(EXTRA_DOWNLOAD_ID, id);
                app.sendBroadcast(done);
            }
        } catch (Throwable ignored) {}
    }

    public synchronized int remove(long... ids) {
        int n = 0;
        if (ids != null) {
            for (long id : ids) {
                DownloadRecord rec = mDownloads.remove(id);
                if (rec != null) {
                    rec.removed = true;
                    n++;
                }
            }
        }
        return n;
    }

    private static boolean matchesId(long[] ids, long id) {
        if (ids == null || ids.length == 0) return true;
        for (long x : ids) if (x == id) return true;
        return false;
    }

    public synchronized Cursor query(Query query) {
        MatrixCursor mc = new MatrixCursor(new String[]{
            COLUMN_ID, COLUMN_TITLE, COLUMN_DESCRIPTION, COLUMN_URI, COLUMN_MEDIA_TYPE,
            COLUMN_LOCAL_URI, COLUMN_LOCAL_FILENAME, COLUMN_STATUS, COLUMN_REASON,
            COLUMN_BYTES_DOWNLOADED_SO_FAR, COLUMN_TOTAL_SIZE_BYTES,
            COLUMN_LAST_MODIFIED_TIMESTAMP, COLUMN_MEDIAPROVIDER_URI
        });
        long[] filterIds = query != null ? query.mIds : null;
        int filterStatus = query != null ? query.mStatusFlags : 0;
        for (DownloadRecord r : mDownloads.values()) {
            if (!matchesId(filterIds, r.id)) continue;
            if (filterStatus != 0 && (r.status & filterStatus) == 0) continue;
            mc.addRow(new Object[]{
                r.id,
                r.title,
                r.description,
                r.uri != null ? r.uri.toString() : "",
                r.mimeType,
                r.localUri != null ? r.localUri.toString() : "",
                r.localFile != null ? r.localFile.getAbsolutePath() : "",
                r.status,
                r.reason,
                r.bytesSoFar,
                r.totalBytes,
                r.lastModified,
                r.localUri != null ? r.localUri.toString() : ""
            });
        }
        return mc;
    }

    public synchronized Uri getUriForDownloadedFile(long id) {
        DownloadRecord r = mDownloads.get(id);
        return (r != null && r.status == STATUS_SUCCESSFUL) ? r.localUri : null;
    }

    public synchronized String getMimeTypeForDownloadedFile(long id) {
        DownloadRecord r = mDownloads.get(id);
        return r != null ? r.mimeType : "application/octet-stream";
    }

    public synchronized ParcelFileDescriptor openDownloadedFile(long id) throws FileNotFoundException {
        DownloadRecord r = mDownloads.get(id);
        if (r == null || r.localFile == null || !r.localFile.isFile()) {
            throw new FileNotFoundException("No downloaded file for id=" + id);
        }
        return ParcelFileDescriptor.open(r.localFile, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Deprecated
    public long addCompletedDownload(String title, String description, boolean isMediaScannerScannable,
            String mimeType, String path, long length, boolean showNotification) {
        return addCompletedDownload(title, description, isMediaScannerScannable, mimeType, path, length, showNotification, null, null);
    }

    @Deprecated
    public synchronized long addCompletedDownload(String title, String description, boolean isMediaScannerScannable,
            String mimeType, String path, long length, boolean showNotification, Uri uri, Uri referer) {
        long id = mNextId++;
        File f = path != null ? new File(path) : null;
        Uri localUri = fileToUri(f);
        DownloadRecord rec = new DownloadRecord(id, uri, title, description, mimeType, f, localUri, null);
        rec.status = STATUS_SUCCESSFUL;
        rec.totalBytes = length;
        rec.bytesSoFar = length;
        mDownloads.put(id, rec);
        return id;
    }

    public static Long getMaxBytesOverMobile(Context context) { return null; }
    public static Long getRecommendedMaxBytesOverMobile(Context context) { return null; }
}
