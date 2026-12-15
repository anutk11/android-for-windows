package android.widget;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;

public class CheckedTextView extends TextView implements Checkable {
    private boolean mChecked = false;
    private Drawable mCheckMark;

    public CheckedTextView(Context context) { super(context); }
    public CheckedTextView(Context context, AttributeSet attrs) { super(context, attrs); }
    public CheckedTextView(Context context, AttributeSet attrs, int defStyleAttr) { super(context, attrs); }

    @Override public void setChecked(boolean checked) { mChecked = checked; }
    @Override public boolean isChecked() { return mChecked; }
    @Override public void toggle() { setChecked(!mChecked); }
    public void setCheckMarkDrawable(Drawable d) { mCheckMark = d; }
    public void setCheckMarkDrawable(int resId) {}
    public Drawable getCheckMarkDrawable() { return mCheckMark; }
}
