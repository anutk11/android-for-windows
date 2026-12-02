package android.widget;

import android.content.Context;
import android.util.AttributeSet;

public class TableRow extends LinearLayout {
    public static class LayoutParams extends LinearLayout.LayoutParams {
        public int column = -1;
        public int span = 1;
        public LayoutParams() { super(MATCH_PARENT, WRAP_CONTENT); }
        public LayoutParams(int w, int h) { super(w, h); }
        public LayoutParams(Context c, AttributeSet attrs) { super(MATCH_PARENT, WRAP_CONTENT); }
    }

    public TableRow(Context context) { super(context); setOrientation(HORIZONTAL); }
    public TableRow(Context context, AttributeSet attrs) { super(context, attrs); setOrientation(HORIZONTAL); }
}
