package androidx.constraintlayout.widget;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.RelativeLayout;

public class ConstraintLayout extends RelativeLayout {
    public static class LayoutParams extends RelativeLayout.LayoutParams {
        public static final int PARENT_ID = 0;
        public static final int UNSET = -1;
        public int startToStart = UNSET, endToEnd = UNSET, topToTop = UNSET, bottomToBottom = UNSET;
        public int topToBottom = UNSET, bottomToTop = UNSET, startToEnd = UNSET, endToStart = UNSET;
        public LayoutParams(int width, int height) { super(width, height); }
        public LayoutParams(ViewGroup.LayoutParams src) { super(src); }
    }

    public ConstraintLayout(Context context) { super(context); }
}
