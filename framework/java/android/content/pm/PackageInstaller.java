package android.content.pm;

import android.content.IntentSender;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java android.content.pm.PackageInstaller implementation so app store
 * clients (Aurora Store, F-Droid) initialize cleanly on AFW.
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

    private int mNextSessionId = 1;

    public int createSession(SessionParams params) throws IOException {
        return mNextSessionId++;
    }

    public Session openSession(int sessionId) throws IOException {
        return new Session(sessionId);
    }

    public void abandonSession(int sessionId) {}
    public SessionInfo getSessionInfo(int sessionId) { return null; }
    public List<SessionInfo> getAllSessions() { return Collections.emptyList(); }
    public List<SessionInfo> getMySessions() { return Collections.emptyList(); }
    public void uninstall(String packageName, IntentSender statusReceiver) {}
    public void registerSessionCallback(SessionCallback callback) {}
    public void registerSessionCallback(SessionCallback callback, android.os.Handler handler) {}
    public void unregisterSessionCallback(SessionCallback callback) {}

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
        private final int mId;
        Session(int id) { mId = id; }

        public OutputStream openWrite(String name, long offsetBytes, long lengthBytes) throws IOException {
            return new ByteArrayOutputStream();
        }
        public void fsync(OutputStream out) throws IOException {
            if (out != null) out.flush();
        }
        public void setStagingProgress(float progress) {}
        public void commit(IntentSender statusReceiver) {}
        public void abandon() {}
        @Override public void close() {}
    }
}
