package android.content;

import android.database.ContentObserver;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * ContentResolver supporting MediaStore.Audio queries (including COUNT(*)/_count projections)
 * backed by the user's real Windows Music directory (%USERPROFILE%\Music), real ContentObserver
 * registration/notification dispatch, and file/content InputStreams.
 */
public class ContentResolver {
    public static final int NOTIFY_SYNC_TO_NETWORK = 1 << 0;
    public static final int NOTIFY_SKIP_NOTIFY_FOR_DESCENDANTS = 1 << 1;

    private static final String[] AUDIO_EXTS = { ".mp3", ".flac", ".m4a", ".wav", ".ogg", ".aac", ".wma" };

    private static final class ObserverEntry {
        final String uriStr;
        final boolean notifyForDescendants;
        final ContentObserver observer;

        ObserverEntry(String uriStr, boolean descendants, ContentObserver obs) {
            this.uriStr = uriStr;
            this.notifyForDescendants = descendants;
            this.observer = obs;
        }
    }

    private static final List<ObserverEntry> sObservers = new CopyOnWriteArrayList<>();

    private static boolean isCountProjection(String[] projection) {
        if (projection == null || projection.length == 0) return false;
        for (String col : projection) {
            if (col == null) continue;
            String low = col.trim().toLowerCase(Locale.ROOT);
            if ("_count".equals(low) || low.startsWith("count(") || low.contains(" as _count")) {
                return true;
            }
        }
        return false;
    }

    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        String u = uri != null ? uri.toString() : "";
        boolean countQuery = isCountProjection(projection);
        if (u.contains("audio/media")) {
            File musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC);
            List<File> found = new ArrayList<>();
            scanAudio(musicDir, found, 0);
            if (countQuery) {
                MatrixCursor cc = new MatrixCursor(projection);
                Object[] row = new Object[projection.length];
                for (int i = 0; i < projection.length; i++) row[i] = found.size();
                cc.addRow(row);
                return cc;
            }
            String[] cols = (projection != null && projection.length > 0) ? projection : new String[] {
                MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION
            };
            MatrixCursor c = new MatrixCursor(cols);
            long id = 1;
            for (File f : found) {
                Object[] row = new Object[cols.length];
                String name = f.getName();
                int dot = name.lastIndexOf('.');
                String title = dot > 0 ? name.substring(0, dot) : name;
                for (int i = 0; i < cols.length; i++) {
                    String col = cols[i];
                    if (MediaStore.Audio.Media._ID.equals(col)) row[i] = id;
                    else if (MediaStore.Audio.Media.DATA.equals(col)) row[i] = f.getAbsolutePath();
                    else if (MediaStore.Audio.Media.DISPLAY_NAME.equals(col)) row[i] = name;
                    else if (MediaStore.Audio.Media.TITLE.equals(col)) row[i] = title;
                    else if (MediaStore.Audio.Media.ARTIST.equals(col)) row[i] = "Local Library";
                    else if (MediaStore.Audio.Media.ALBUM.equals(col)) row[i] = f.getParentFile() != null ? f.getParentFile().getName() : "Music";
                    else if (MediaStore.Audio.Media.DURATION.equals(col)) row[i] = 0L;
                    else row[i] = "";
                }
                c.addRow(row);
                id++;
            }
            return c;
        }
        if (countQuery) {
            MatrixCursor cc = new MatrixCursor(projection);
            Object[] row = new Object[projection.length];
            for (int i = 0; i < projection.length; i++) row[i] = 0;
            cc.addRow(row);
            return cc;
        }
        return new MatrixCursor(projection != null ? projection : new String[0]);
    }

    private void scanAudio(File dir, List<File> out, int depth) {
        if (dir == null || !dir.isDirectory() || depth > 4 || out.size() >= 500) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (out.size() >= 500) break;
            if (f.isDirectory()) {
                scanAudio(f, out, depth + 1);
            } else {
                String lo = f.getName().toLowerCase(Locale.ROOT);
                for (String ext : AUDIO_EXTS) {
                    if (lo.endsWith(ext)) { out.add(f); break; }
                }
            }
        }
    }

    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder, android.os.CancellationSignal cancellationSignal) {
        return query(uri, projection, selection, selectionArgs, sortOrder);
    }

    public Cursor query(Uri uri, String[] projection, android.os.Bundle queryArgs,
                        android.os.CancellationSignal cancellationSignal) {
        return query(uri, projection, null, null, null);
    }

    public Uri insert(Uri url, ContentValues values) {
        if (url != null) notifyChange(url, null);
        return url;
    }

    public int update(Uri uri, ContentValues values, String where, String[] selectionArgs) {
        if (uri != null) notifyChange(uri, null);
        return 0;
    }

    public int delete(Uri url, String where, String[] selectionArgs) {
        if (url != null) notifyChange(url, null);
        return 0;
    }

    public String getType(Uri url) { return null; }

    public void registerContentObserver(Uri uri, boolean notifyForDescendants, ContentObserver observer) {
        if (uri == null || observer == null) return;
        sObservers.add(new ObserverEntry(uri.toString(), notifyForDescendants, observer));
    }

    public void registerContentObserver(Uri uri, boolean notifyForDescendants, ContentObserver observer, int userHandle) {
        registerContentObserver(uri, notifyForDescendants, observer);
    }

    public void unregisterContentObserver(ContentObserver observer) {
        if (observer == null) return;
        for (ObserverEntry e : sObservers) {
            if (e.observer == observer) sObservers.remove(e);
        }
    }

    public void notifyChange(Uri uri, ContentObserver observer) {
        notifyChange(uri, observer, 0);
    }

    public void notifyChange(Uri uri, ContentObserver observer, boolean syncToNetwork) {
        notifyChange(uri, observer, syncToNetwork ? NOTIFY_SYNC_TO_NETWORK : 0);
    }

    public void notifyChange(Uri uri, ContentObserver observer, int flags) {
        if (uri == null) return;
        String target = uri.toString();
        boolean skipDescendants = (flags & NOTIFY_SKIP_NOTIFY_FOR_DESCENDANTS) != 0;
        for (ObserverEntry e : sObservers) {
            boolean exact = target.equals(e.uriStr);
            boolean descendant = !skipDescendants && e.notifyForDescendants
                    && (target.startsWith(e.uriStr + "/") || target.startsWith(e.uriStr + "?"));
            if (!exact && !descendant) continue;
            boolean self = (e.observer == observer);
            if (self && !e.observer.deliverSelfNotifications()) continue;
            try {
                e.observer.dispatchChange(self, uri);
            } catch (Throwable ignored) {}
        }
    }

    public int getUserId() { return 0; }
    public String getPackageName() {
        android.app.Application app = com.afw.AfwLauncher.getApplication();
        return app != null ? app.getPackageName() : "com.afw.app";
    }

    public InputStream openInputStream(Uri uri) throws IOException {
        if (uri == null) throw new IOException("Null URI");
        if ("android.resource".equals(uri.getScheme())) {
            android.content.res.Resources res = android.content.res.Resources.getSystem();
            java.util.List<String> segs = uri.getPathSegments();
            if (segs != null && !segs.isEmpty()) {
                if (segs.size() == 1) {
                    try {
                        int id = Integer.parseInt(segs.get(0));
                        return res.openRawResource(id);
                    } catch (NumberFormatException ignored) {}
                } else if (segs.size() >= 2) {
                    int id = res.getIdentifier(segs.get(1), segs.get(0), uri.getAuthority());
                    if (id != 0) return res.openRawResource(id);
                }
            }
            throw new IOException("Resource not found: " + uri);
        }
        String p = uri.getPath();
        if (p == null) throw new IOException("No path in URI: " + uri);
        return new FileInputStream(p);
    }
}
