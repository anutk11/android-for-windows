package androidx.core.view;

import android.view.View;

public class ViewCompat {
    public static final int LAYOUT_DIRECTION_LTR = 0;
    public static final int LAYOUT_DIRECTION_RTL = 1;

    public interface OnApplyWindowInsetsListener {
        WindowInsetsCompat onApplyWindowInsets(View v, WindowInsetsCompat insets);
    }

    public static void setOnApplyWindowInsetsListener(View v, OnApplyWindowInsetsListener l) {
        if (v != null && l != null) l.onApplyWindowInsets(v, new WindowInsetsCompat());
    }
    public static void setElevation(View v, float elevation) {}
    public static void postInvalidateOnAnimation(View v) { if (v != null) v.invalidate(); }
    public static void postOnAnimation(View v, Runnable action) { if (action != null) action.run(); }
    public static int getLayoutDirection(View v) { return LAYOUT_DIRECTION_LTR; }
}
