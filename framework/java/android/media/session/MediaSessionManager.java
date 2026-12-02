package android.media.session;

import android.content.ComponentName;
import java.util.Collections;
import java.util.List;

public final class MediaSessionManager {
    public interface OnActiveSessionsChangedListener {
        void onActiveSessionsChanged(List<MediaController> controllers);
    }

    public List<MediaController> getActiveSessions(ComponentName notificationListener) {
        return Collections.emptyList();
    }

    public void addOnActiveSessionsChangedListener(OnActiveSessionsChangedListener sessionListener,
                                                   ComponentName notificationListener) {}

    public void removeOnActiveSessionsChangedListener(OnActiveSessionsChangedListener sessionListener) {}
}
