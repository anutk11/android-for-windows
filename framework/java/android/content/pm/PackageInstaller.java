package android.content.pm;

import android.content.Intent;
import android.content.IntentSender;
import android.os.Handler;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.ZipFile;

/**
 * Pure-Java android.content.pm.PackageInstaller with real on-disk APK staging,
 * ZIP + AndroidManifest.xml integrity verification, SessionCallback notifications,
 * and IntentSender commit/uninstall status delivery.
 */
public class PackageInstaller {
    public static final int STATUS_PENDING_USER_ACTION = -1;
    public static final int STATUS_SUCCESS = 0;
    public static final int STATUS_FAILURE = 1;
    public static final int STATUS_FAILURE_BLOCKED = 2;
    public static final int STATUS_FAILURE_ABORTED = 3;
    public static final int STATUS_FAILURE_INVALID = 4;
    public static final int STATUS_FAILURE_CONFLICT = 5;
    public static final int STATUS_FAILURE_STORAGE = 6;
    public static final int STATUS_FAILURE_INCOMPATIBLE = 7;

    public static final String EXTRA_STATUS = "android.content.pm.extra.STATUS";
    public static final String EXTRA_STATUS_MESSAGE = "android.content.pm.extra.STATUS_MESSAGE";
    public static final String EXTRA_SESSION_ID = "android.content.pm.extra.SESSION_ID";
    public static final String EXTRA_PACKAGE_NAME = "android.content.pm.extra.PACKAGE_NAME";

    private static final class CallbackEntry {
        final SessionCallback callback;
        final Handler handler;
        CallbackEntry(SessionCallback cb, Handler h) { callback = cb; handler = h; }
    }

    final class SessionRecord {
        final int id;
        final SessionInfo info;
        final File stageDir;
        final List<File> stagedFiles = new ArrayList<>();
        boolean abandoned;
        boolean committed;

        SessionRecord(int id, SessionParams params, File stageDir) {
            this.id = id;
            this.info = new SessionInfo();
            this.info.sessionId = id;
            this.info.appPackageName = (params != null) ? params.appPackageName : null;
            this.info.progress = 0.0f;
            this.stageDir = stageDir;
        }
    }

    private int mNextSessionId = 1;
    private final Map<Integer, SessionRecord> mSessions = new LinkedHashMap<>();
    private final List<CallbackEntry> mCallbacks = new CopyOnWriteArrayList<>();

    private File getStagingRoot() {
        try {
            android.app.Application app = com.afw.AfwLauncher.getApplication();
            if (app != null && app.getFilesDir() != null) {
                File f = new File(app.getFilesDir(), "package_staging");
                f.mkdirs();
                return f;
            }
        } catch (Throwable ignored) {}
        File tmp = new File(System.getProperty("java.io.tmpdir", "/tmp"), "afw_package_staging");
        tmp.mkdirs();
        return tmp;
    }

    private void dispatchCallback(final Runnable r, Handler h) {
        if (h != null) h.post(r);
        else r.run();
    }

    void notifyCreated(final int sessionId) {
        for (final CallbackEntry e : mCallbacks) {
            dispatchCallback(new Runnable() {
                @Override public void run() { e.callback.onCreated(sessionId); }
            }, e.handler);
        }
    }

    void notifyProgress(final int sessionId, final float progress) {
        for (final CallbackEntry e : mCallbacks) {
            dispatchCallback(new Runnable() {
                @Override public void run() { e.callback.onProgressChanged(sessionId, progress); }
            }, e.handler);
        }
    }

    void notifyFinished(final int sessionId, final boolean success) {
        for (final CallbackEntry e : mCallbacks) {
            dispatchCallback(new Runnable() {
                @Override public void run() { e.callback.onFinished(sessionId, success); }
            }, e.handler);
        }
    }

    public synchronized int createSession(SessionParams params) throws IOException {
        int id = mNextSessionId++;
        File dir = new File(getStagingRoot(), "session_" + id);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Unable to create staging directory: " + dir);
        }
        SessionRecord rec = new SessionRecord(id, params, dir);
        mSessions.put(id, rec);
        notifyCreated(id);
        return id;
    }

    public synchronized Session openSession(int sessionId) throws IOException {
        SessionRecord rec = mSessions.get(sessionId);
        if (rec == null || rec.abandoned) {
            throw new IOException("Session not found or abandoned: " + sessionId);
        }
        return new Session(this, rec);
    }

    public synchronized void abandonSession(int sessionId) {
        SessionRecord rec = mSessions.remove(sessionId);
        if (rec != null && !rec.abandoned) {
            rec.abandoned = true;
            cleanupDir(rec.stageDir);
            notifyFinished(sessionId, false);
        }
    }

    public synchronized SessionInfo getSessionInfo(int sessionId) {
        SessionRecord rec = mSessions.get(sessionId);
        return rec != null ? rec.info : null;
    }

    public synchronized List<SessionInfo> getAllSessions() {
        List<SessionInfo> out = new ArrayList<>();
        for (SessionRecord rec : mSessions.values()) out.add(rec.info);
        return out;
    }

    public List<SessionInfo> getMySessions() { return getAllSessions(); }

    public void uninstall(String packageName, IntentSender statusReceiver) {
        if (statusReceiver != null) {
            Intent res = new Intent();
            res.putExtra(EXTRA_PACKAGE_NAME, packageName);
            res.putExtra(EXTRA_STATUS, STATUS_SUCCESS);
            res.putExtra(EXTRA_STATUS_MESSAGE, "Uninstalled " + packageName);
            try {
                statusReceiver.sendIntent(null, 0, res, null, null);
            } catch (Throwable ignored) {}
        }
    }

    public void registerSessionCallback(SessionCallback callback) {
        registerSessionCallback(callback, null);
    }

    public void registerSessionCallback(SessionCallback callback, Handler handler) {
        if (callback != null) mCallbacks.add(new CallbackEntry(callback, handler));
    }

    public void unregisterSessionCallback(SessionCallback callback) {
        if (callback == null) return;
        for (CallbackEntry e : mCallbacks) {
            if (e.callback == callback) mCallbacks.remove(e);
        }
    }

    static void cleanupDir(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] kids = dir.listFiles();
        if (kids != null) {
            for (File k : kids) {
                if (k.isDirectory()) cleanupDir(k);
                else k.delete();
            }
        }
        dir.delete();
    }

    public static abstract class SessionCallback {
        public abstract void onCreated(int sessionId);
        public abstract void onBadgingChanged(int sessionId);
        public abstract void onActiveChanged(int sessionId, boolean active);
        public abstract void onProgressChanged(int sessionId, float progress);
        public abstract void onFinished(int sessionId, boolean success);
    }

    public static class SessionParams {
        public static final int MODE_FULL_INSTALL = 1;
        public static final int MODE_INHERIT_EXISTING = 2;
        public static final int USER_ACTION_UNSPECIFIED = 0;
        public static final int USER_ACTION_REQUIRED = 1;
        public static final int USER_ACTION_NOT_REQUIRED = 2;

        public final int mode;
        public String appPackageName;
        public long sizeBytes = -1;

        public SessionParams(int mode) { this.mode = mode; }
        public void setAppPackageName(String pkg) { this.appPackageName = pkg; }
        public void setSize(long sizeBytes) { this.sizeBytes = sizeBytes; }
        public void setInstallLocation(int loc) {}
        public void setInstallReason(int reason) {}
        public void setOriginatingUid(int uid) {}
        public void setRequireUserAction(int require) {}
    }

    public static class SessionInfo {
        public int sessionId;
        public String appPackageName;
        public float progress;
        public int getSessionId() { return sessionId; }
        public String getAppPackageName() { return appPackageName; }
        public float getProgress() { return progress; }
    }

    public static class Session implements Closeable {
        private final PackageInstaller mInstaller;
        private final SessionRecord mRecord;
        private final List<OutputStream> mOpenStreams = new ArrayList<>();

        Session(PackageInstaller installer, SessionRecord record) {
            mInstaller = installer;
            mRecord = record;
        }

        private static String sanitizeName(String name) throws IOException {
            if (name == null || name.isEmpty()) throw new IOException("Empty split name");
            if (name.contains("/") || name.contains("\\") || name.contains("..")) {
                throw new IOException("Invalid split name: " + name);
            }
            return name.endsWith(".apk") ? name : (name + ".apk");
        }

        public OutputStream openWrite(String name, long offsetBytes, long lengthBytes) throws IOException {
            if (mRecord.abandoned) throw new IOException("Session abandoned");
            String safe = sanitizeName(name);
            File target = new File(mRecord.stageDir, safe);
            FileOutputStream fos = new FileOutputStream(target, offsetBytes > 0);
            synchronized (mRecord) {
                if (!mRecord.stagedFiles.contains(target)) mRecord.stagedFiles.add(target);
            }
            synchronized (mOpenStreams) {
                mOpenStreams.add(fos);
            }
            return fos;
        }

        public void fsync(OutputStream out) throws IOException {
            if (out != null) {
                out.flush();
                if (out instanceof FileOutputStream) {
                    try { ((FileOutputStream) out).getFD().sync(); } catch (Throwable ignored) {}
                }
            }
        }

        public String[] getNames() throws IOException {
            synchronized (mRecord) {
                String[] names = new String[mRecord.stagedFiles.size()];
                for (int i = 0; i < mRecord.stagedFiles.size(); i++) {
                    names[i] = mRecord.stagedFiles.get(i).getName();
                }
                return names;
            }
        }

        public void setStagingProgress(float progress) {
            float clamped = Math.max(0.0f, Math.min(1.0f, progress));
            mRecord.info.progress = clamped;
            mInstaller.notifyProgress(mRecord.id, clamped);
        }

        public void commit(IntentSender statusReceiver) {
            closeOpenStreams();
            int status = STATUS_SUCCESS;
            String msg = "Install staged and validated";

            List<File> files;
            synchronized (mRecord) {
                files = new ArrayList<>(mRecord.stagedFiles);
            }
            if (mRecord.abandoned) {
                status = STATUS_FAILURE_ABORTED;
                msg = "Session was abandoned";
            } else if (files.isEmpty()) {
                status = STATUS_FAILURE_INVALID;
                msg = "No APK files written to session";
            } else {
                for (File f : files) {
                    if (!f.isFile() || f.length() < 22) {
                        status = STATUS_FAILURE_INVALID;
                        msg = "Invalid or truncated APK: " + f.getName();
                        break;
                    }
                    try (ZipFile zf = new ZipFile(f)) {
                        if (zf.getEntry("AndroidManifest.xml") == null) {
                            status = STATUS_FAILURE_INVALID;
                            msg = "APK missing AndroidManifest.xml: " + f.getName();
                            break;
                        }
                    } catch (IOException e) {
                        status = STATUS_FAILURE_INVALID;
                        msg = "Corrupt APK archive (" + f.getName() + "): " + e.getMessage();
                        break;
                    }
                }
            }

            boolean ok = (status == STATUS_SUCCESS);
            mRecord.committed = true;
            mRecord.info.progress = ok ? 1.0f : mRecord.info.progress;
            synchronized (mInstaller) {
                mInstaller.mSessions.remove(mRecord.id);
            }
            mInstaller.notifyFinished(mRecord.id, ok);

            if (statusReceiver != null) {
                Intent result = new Intent();
                result.putExtra(EXTRA_SESSION_ID, mRecord.id);
                result.putExtra(EXTRA_STATUS, status);
                result.putExtra(EXTRA_STATUS_MESSAGE, msg);
                if (mRecord.info.appPackageName != null) {
                    result.putExtra(EXTRA_PACKAGE_NAME, mRecord.info.appPackageName);
                }
                try {
                    statusReceiver.sendIntent(null, 0, result, null, null);
                } catch (Throwable ignored) {}
            }
        }

        public void abandon() {
            closeOpenStreams();
            mInstaller.abandonSession(mRecord.id);
        }

        private void closeOpenStreams() {
            synchronized (mOpenStreams) {
                for (OutputStream os : mOpenStreams) {
                    try { os.close(); } catch (Throwable ignored) {}
                }
                mOpenStreams.clear();
            }
        }

        @Override
        public void close() {
            closeOpenStreams();
        }
    }
}
