package android.app;

import android.content.res.Configuration;
import java.time.LocalTime;
import java.util.concurrent.Executor;

public class UiModeManager {
    public static String ACTION_ENTER_CAR_MODE = "android.app.action.ENTER_CAR_MODE";
    public static String ACTION_EXIT_CAR_MODE = "android.app.action.EXIT_CAR_MODE";
    public static String ACTION_ENTER_DESK_MODE = "android.app.action.ENTER_DESK_MODE";
    public static String ACTION_EXIT_DESK_MODE = "android.app.action.EXIT_DESK_MODE";

    public static final int MODE_NIGHT_AUTO = 0;
    public static final int MODE_NIGHT_NO = 1;
    public static final int MODE_NIGHT_YES = 2;
    public static final int MODE_NIGHT_CUSTOM = 3;

    public static final int ENABLE_CAR_MODE_GO_CAR_HOME = 1;
    public static final int ENABLE_CAR_MODE_ALLOW_SLEEP = 2;
    public static final int DISABLE_CAR_MODE_GO_HOME = 1;

    public interface ContrastChangeListener {
        void onContrastChanged(float contrast);
    }

    private int mNightMode = MODE_NIGHT_NO;
    private LocalTime mCustomStart = LocalTime.of(22, 0);
    private LocalTime mCustomEnd = LocalTime.of(6, 0);

    public void enableCarMode(int flags) {}
    public void disableCarMode(int flags) {}
    public int getCurrentModeType() { return Configuration.UI_MODE_TYPE_NORMAL; }
    public void setNightMode(int mode) { mNightMode = mode; }
    public void setApplicationNightMode(int mode) { mNightMode = mode; }
    public int getNightMode() { return mNightMode; }
    public LocalTime getCustomNightModeStart() { return mCustomStart; }
    public void setCustomNightModeStart(LocalTime time) { if (time != null) mCustomStart = time; }
    public LocalTime getCustomNightModeEnd() { return mCustomEnd; }
    public void setCustomNightModeEnd(LocalTime time) { if (time != null) mCustomEnd = time; }
    public float getContrast() { return 0.0f; }
    public void addContrastChangeListener(Executor executor, ContrastChangeListener listener) {}
    public void removeContrastChangeListener(ContrastChangeListener listener) {}
}
