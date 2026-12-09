package android.widget;

import android.content.Context;
import android.util.AttributeSet;

public class GridView extends ListView {
    private int mNumColumns = 1;

    public GridView(Context context) { super(context); }
    public GridView(Context context, AttributeSet attrs) { super(context, attrs); }
    public GridView(Context context, AttributeSet attrs, int defStyleAttr) { super(context, attrs); }

    public void setNumColumns(int numColumns) { mNumColumns = numColumns; }
    public int getNumColumns() { return mNumColumns; }
}
