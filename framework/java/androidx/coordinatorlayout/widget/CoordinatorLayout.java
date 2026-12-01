package androidx.coordinatorlayout.widget;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.FrameLayout;

public class CoordinatorLayout extends FrameLayout {
    public static class Behavior<V> {
        public Behavior() {}
    }

    public static class LayoutParams extends FrameLayout.LayoutParams {
        private Behavior<?> mBehavior;
        public LayoutParams(int width, int height) { super(width, height); }
        public LayoutParams(ViewGroup.LayoutParams src) {
            super(src != null ? src.width : WRAP_CONTENT, src != null ? src.height : WRAP_CONTENT);
        }
        public Behavior<?> getBehavior() { return mBehavior; }
        public void setBehavior(Behavior<?> b) { mBehavior = b; }
    }

    public CoordinatorLayout(Context context) { super(context); }
}
