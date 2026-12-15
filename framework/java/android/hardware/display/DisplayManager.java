package android.hardware.display;

import android.os.Handler;
import android.view.Display;

/** Pure-Java DisplayManager providing the AFW primary display without Binder IPC. */
public final class DisplayManager {
    public static final String DISPLAY_CATEGORY_PRESENTATION = "android.hardware.display.category.PRESENTATION";
    public static final int MATCH_CONTENT_FRAMERATE_UNKNOWN = -1;
    public static final int MATCH_CONTENT_FRAMERATE_NEVER = 0;
    public static final int MATCH_CONTENT_FRAMERATE_SEAMLESSS_ONLY = 1;
    public static final int MATCH_CONTENT_FRAMERATE_ALWAYS = 2;

    public interface DisplayListener {
        void onDisplayAdded(int displayId);
        void onDisplayRemoved(int displayId);
        void onDisplayChanged(int displayId);
    }

    private final Display mDefaultDisplay = new Display();

    public DisplayManager() {}

    public Display getDisplay(int displayId) { return mDefaultDisplay; }
    public Display[] getDisplays() { return new Display[] { mDefaultDisplay }; }
    public Display[] getDisplays(String category) { return getDisplays(); }
    public void registerDisplayListener(DisplayListener listener, Handler handler) {}
    public void unregisterDisplayListener(DisplayListener listener) {}
    public int getMatchContentFrameRateUserPreference() { return MATCH_CONTENT_FRAMERATE_NEVER; }
}
