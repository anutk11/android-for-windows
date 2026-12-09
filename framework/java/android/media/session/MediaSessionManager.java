package android.media.session;

import android.content.ComponentName;
import java.util.Collections;
import java.util.List;

public final class MediaSessionManager {
    public interface OnActiveSessionsChangedListener {
        void onActiveSessionsChanged(List<MediaController> controllers);
    }

    public static final class RemoteUserInfo {
        private final String mPackageName;
        private final int mPid;
        private final int mUid;

        public RemoteUserInfo(String packageName, int pid, int uid) {
            mPackageName = packageName != null ? packageName : "";
            mPid = pid;
            mUid = uid;
        }

        public String getPackageName() { return mPackageName; }
        public int getPid() { return mPid; }
        public int getUid() { return mUid; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof RemoteUserInfo)) return false;
            RemoteUserInfo r = (RemoteUserInfo) o;
            return mPid == r.mPid && mUid == r.mUid && mPackageName.equals(r.mPackageName);
        }

        @Override
        public int hashCode() {
            return mPackageName.hashCode() * 31 + mPid * 17 + mUid;
        }
    }

    public List<MediaController> getActiveSessions(ComponentName notificationListener) {
        return Collections.emptyList();
    }

    public void addOnActiveSessionsChangedListener(OnActiveSessionsChangedListener sessionListener,
                                                   ComponentName notificationListener) {}

    public void removeOnActiveSessionsChangedListener(OnActiveSessionsChangedListener sessionListener) {}
}
