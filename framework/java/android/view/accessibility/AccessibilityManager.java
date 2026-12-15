package android.view.accessibility;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;

/** Pure-Java AccessibilityManager avoiding IAccessibilityManager Binder IPC on Windows. */
public final class AccessibilityManager {
    public static final int FLAG_CONTENT_ICONS = 1;
    public static final int FLAG_CONTENT_TEXT = 2;
    public static final int FLAG_CONTENT_CONTROLS = 4;

    public interface AccessibilityStateChangeListener {
        void onAccessibilityStateChanged(boolean enabled);
    }
    public interface TouchExplorationStateChangeListener {
        void onTouchExplorationStateChanged(boolean enabled);
    }
    public interface AccessibilityServicesStateChangeListener {
        void onAccessibilityServicesStateChanged(AccessibilityManager manager);
    }
    public interface AudioDescriptionRequestedChangeListener {
        void onAudioDescriptionRequestedChanged(boolean enabled);
    }

    public AccessibilityManager() {}

    public boolean isEnabled() { return false; }
    public boolean isTouchExplorationEnabled() { return false; }
    public boolean isRequestFromAccessibilityTool() { return false; }
    public boolean isAudioDescriptionRequested() { return false; }
    public static boolean isAccessibilityButtonSupported() { return false; }
    public void sendAccessibilityEvent(AccessibilityEvent event) {}
    public void interrupt() {}
    public List<ServiceInfo> getAccessibilityServiceList() { return Collections.emptyList(); }
    public List<AccessibilityServiceInfo> getInstalledAccessibilityServiceList() { return Collections.emptyList(); }
    public List<AccessibilityServiceInfo> getEnabledAccessibilityServiceList(int feedbackTypeFlags) { return Collections.emptyList(); }
    public boolean addAccessibilityStateChangeListener(AccessibilityStateChangeListener l) { return true; }
    public void addAccessibilityStateChangeListener(AccessibilityStateChangeListener l, Handler h) {}
    public boolean removeAccessibilityStateChangeListener(AccessibilityStateChangeListener l) { return true; }
    public boolean addTouchExplorationStateChangeListener(TouchExplorationStateChangeListener l) { return true; }
    public void addTouchExplorationStateChangeListener(TouchExplorationStateChangeListener l, Handler h) {}
    public boolean removeTouchExplorationStateChangeListener(TouchExplorationStateChangeListener l) { return true; }
    public void addAccessibilityServicesStateChangeListener(Executor e, AccessibilityServicesStateChangeListener l) {}
    public void addAccessibilityServicesStateChangeListener(AccessibilityServicesStateChangeListener l) {}
    public boolean removeAccessibilityServicesStateChangeListener(AccessibilityServicesStateChangeListener l) { return true; }
    public void addAudioDescriptionRequestedChangeListener(Executor e, AudioDescriptionRequestedChangeListener l) {}
    public boolean removeAudioDescriptionRequestedChangeListener(AudioDescriptionRequestedChangeListener l) { return true; }
    public int getRecommendedTimeoutMillis(int originalTimeout, int uiContentFlags) { return originalTimeout; }
    public int getAccessibilityFocusStrokeWidth() { return 4; }
    public int getAccessibilityFocusColor() { return 0xFF6200EE; }
}
