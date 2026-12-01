package android.view;

import android.content.Context;
import android.util.DisplayMetrics;

/**
 * Pure-Java android.view.ViewConfiguration placed ahead of Android 14 framework.jar
 * so ViewPager, RecyclerView, BottomNavigationView, and ScrollView never dereference
 * a null IWindowManager via WindowManagerGlobal.getWindowManagerService().
 */
public class ViewConfiguration {
    private static final int SCROLL_BAR_SIZE = 4;
    private static final int FADING_EDGE_LENGTH = 12;
    private static final int TOUCH_SLOP = 8;
    private static final int PAGING_TOUCH_SLOP = 16;
    private static final int DOUBLE_TAP_SLOP = 100;
    private static final int WINDOW_TOUCH_SLOP = 16;
    private static final int EDGE_SLOP = 12;
    private static final int MINIMUM_FLING_VELOCITY = 50;
    private static final int MAXIMUM_FLING_VELOCITY = 8000;
    private static final int OVERFLING_DISTANCE = 6;
    private static final int OVERSCROLL_DISTANCE = 0;

    private final float mDensity;

    @Deprecated
    public ViewConfiguration() { mDensity = 1.0f; }

    private ViewConfiguration(Context context) {
        DisplayMetrics dm = (context != null && context.getResources() != null)
            ? context.getResources().getDisplayMetrics() : null;
        mDensity = (dm != null && dm.density > 0f) ? dm.density : 1.0f;
    }

    public static ViewConfiguration get(Context context) {
        return new ViewConfiguration(context);
    }

    public static int getScrollBarFadeDuration() { return 250; }
    public static int getScrollDefaultDelay() { return 300; }
    public static int getFadingEdgeLength() { return FADING_EDGE_LENGTH; }
    public int getScaledFadingEdgeLength() { return (int) (FADING_EDGE_LENGTH * mDensity + 0.5f); }
    public int getScaledScrollBarSize() { return (int) (SCROLL_BAR_SIZE * mDensity + 0.5f); }
    public static int getPressedStateDuration() { return 64; }
    public static int getLongPressTimeout() { return 400; }
    public static int getMultiPressTimeout() { return 300; }
    public static int getKeyRepeatTimeout() { return 400; }
    public static int getKeyRepeatDelay() { return 50; }
    public static int getTapTimeout() { return 100; }
    public static int getJumpTapTimeout() { return 500; }
    public static int getDoubleTapTimeout() { return 300; }
    public static int getDoubleTapMinTime() { return 40; }
    public static int getHoverTapTimeout() { return 150; }
    public static int getHoverTapSlop() { return 20; }
    public static int getEdgeSlop() { return EDGE_SLOP; }
    public int getScaledEdgeSlop() { return (int) (EDGE_SLOP * mDensity + 0.5f); }
    public static int getTouchSlop() { return TOUCH_SLOP; }
    public int getScaledTouchSlop() { return (int) (TOUCH_SLOP * mDensity + 0.5f); }
    public int getScaledHoverSlop() { return (int) (TOUCH_SLOP * mDensity + 0.5f); }
    public int getScaledDoubleTapTouchSlop() { return (int) (TOUCH_SLOP * mDensity + 0.5f); }
    public int getScaledPagingTouchSlop() { return (int) (PAGING_TOUCH_SLOP * mDensity + 0.5f); }
    public static int getDoubleTapSlop() { return DOUBLE_TAP_SLOP; }
    public int getScaledDoubleTapSlop() { return (int) (DOUBLE_TAP_SLOP * mDensity + 0.5f); }
    public static int getWindowTouchSlop() { return WINDOW_TOUCH_SLOP; }
    public int getScaledWindowTouchSlop() { return (int) (WINDOW_TOUCH_SLOP * mDensity + 0.5f); }
    public static int getMinimumFlingVelocity() { return MINIMUM_FLING_VELOCITY; }
    public int getScaledMinimumFlingVelocity() { return (int) (MINIMUM_FLING_VELOCITY * mDensity + 0.5f); }
    public static int getMaximumFlingVelocity() { return MAXIMUM_FLING_VELOCITY; }
    public int getScaledMaximumFlingVelocity() { return (int) (MAXIMUM_FLING_VELOCITY * mDensity + 0.5f); }
    public int getScaledMinimumFlingVelocity(int inputDeviceId, int axis, int source) { return getScaledMinimumFlingVelocity(); }
    public int getScaledMaximumFlingVelocity(int inputDeviceId, int axis, int source) { return getScaledMaximumFlingVelocity(); }
    public float getScaledHorizontalScrollFactor() { return 64f * mDensity; }
    public float getScaledVerticalScrollFactor() { return 64f * mDensity; }
    public int getScaledMaximumDrawingCacheSize() { return 480 * 800 * 4; }
    public int getScaledOverscrollDistance() { return (int) (OVERSCROLL_DISTANCE * mDensity + 0.5f); }
    public int getScaledOverflingDistance() { return (int) (OVERFLING_DISTANCE * mDensity + 0.5f); }
    public static long getZoomControlsTimeout() { return 3000L; }
    public static long getGlobalActionKeyTimeout() { return 500L; }
    public static float getScrollFriction() { return 0.015f; }
    public static long getDefaultActionModeHideDuration() { return 2000L; }
    public static float getAmbiguousGestureMultiplier() { return 2.0f; }
    public float getScaledAmbiguousGestureMultiplier() { return 2.0f; }
    public boolean hasPermanentMenuKey() { return true; }
    public boolean shouldShowMenuShortcutsWhenKeyboardPresent() { return true; }
    public int getScaledMinimumScalingSpan() { return (int) (27 * mDensity + 0.5f); }
}
