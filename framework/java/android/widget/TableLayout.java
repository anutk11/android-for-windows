package android.widget;

import android.content.Context;
import android.util.AttributeSet;

public class TableLayout extends LinearLayout {
    public TableLayout(Context context) { super(context); setOrientation(VERTICAL); }
    public TableLayout(Context context, AttributeSet attrs) { super(context, attrs); setOrientation(VERTICAL); }

    public void setStretchAllColumns(boolean stretchAllColumns) {}
    public void setShrinkAllColumns(boolean shrinkAllColumns) {}
    public void setColumnStretchable(int columnIndex, boolean isStretchable) {}
    public void setColumnShrinkable(int columnIndex, boolean isShrinkable) {}
    public void setColumnCollapsed(int columnIndex, boolean isCollapsed) {}
}
