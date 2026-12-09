package android.view;

import android.os.IBinder;

public interface WindowManager extends ViewManager {
    class LayoutParams extends ViewGroup.LayoutParams {
        public static final int FLAG_DIM_BEHIND = 0x00000002;
        public static final int FLAG_NOT_FOCUSABLE = 0x00000008;
        public static final int FLAG_NOT_TOUCHABLE = 0x00000010;
        public static final int FLAG_NOT_TOUCH_MODAL = 0x00000020;
        public static final int FLAG_KEEP_SCREEN_ON = 0x00000080;
        public static final int FLAG_LAYOUT_IN_SCREEN = 0x00000100;
        public static final int FLAG_LAYOUT_NO_LIMITS = 0x00000200;
        public static final int FLAG_FULLSCREEN = 0x00000400;
        public static final int FLAG_FORCE_NOT_FULLSCREEN = 0x00000800;
        public static final int FLAG_SHOW_WALLPAPER = 0x00100000;
        public static final int FLAG_TRANSLUCENT_STATUS = 0x04000000;
        public static final int FLAG_TRANSLUCENT_NAVIGATION = 0x08000000;
        public static final int FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS = 0x80000000;
        public static final int SOFT_INPUT_ADJUST_RESIZE = 0x10;
        public static final int SOFT_INPUT_ADJUST_PAN = 0x20;
        public static final int SOFT_INPUT_STATE_UNCHANGED = 1;
        public static final int TYPE_APPLICATION = 2;
        public static final int TYPE_APPLICATION_PANEL = 1000;

        public int x;
        public int y;
        public int type = TYPE_APPLICATION;
        public int flags;
        public int softInputMode;
        public int gravity;
        public int format = -3; // TRANSLUCENT
        public float alpha = 1.0f;
        public float dimAmount = 0.0f;
        public float screenBrightness = -1.0f;
        public int windowAnimations;
        public IBinder token;
        public String packageName;
        public int layoutInDisplayCutoutMode = 0;

        public LayoutParams() { super(MATCH_PARENT, MATCH_PARENT); }
        public LayoutParams(int _type) { super(MATCH_PARENT, MATCH_PARENT); type = _type; }
        public LayoutParams(int w, int h) { super(w, h); }
        public LayoutParams(int _type, int _flags, int _format) {
            super(MATCH_PARENT, MATCH_PARENT); type = _type; flags = _flags; format = _format;
        }
        public LayoutParams(int w, int h, int _type, int _flags, int _format) {
            super(w, h); type = _type; flags = _flags; format = _format;
        }
        public LayoutParams(int w, int h, int xpos, int ypos, int _type, int _flags, int _format) {
            super(w, h); x = xpos; y = ypos; type = _type; flags = _flags; format = _format;
        }
    }

    Display getDefaultDisplay();
    default WindowMetrics getCurrentWindowMetrics() {
        int w = 420, h = 740;
        try {
            int hw = com.afw.AfwHost.getWidth();
            int hh = com.afw.AfwHost.getHeight();
            if (hw > 0) w = hw;
            if (hh > 0) h = hh;
        } catch (Throwable ignored) {}
        return new WindowMetrics(new android.graphics.Rect(0, 0, w, h), WindowInsets.CONSUMED);
    }
    default WindowMetrics getMaximumWindowMetrics() {
        return getCurrentWindowMetrics();
    }
    default void addView(View view, ViewGroup.LayoutParams params) {}
    default void updateViewLayout(View view, ViewGroup.LayoutParams params) {}
    default void removeView(View view) {}
    default void removeViewImmediate(View view) {}
}
