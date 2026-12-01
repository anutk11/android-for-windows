package android.widget;

import android.content.Context;
import android.view.Gravity;

public class Toolbar extends LinearLayout {
    private final TextView mTitleView;

    public Toolbar(Context context) { this(context, null); }
    public Toolbar(Context context, android.util.AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        setBackgroundColor(0xFF1E293B);
        setPadding(16, 12, 16, 12);
        mTitleView = new TextView(context);
        mTitleView.setTextSize(18f);
        mTitleView.setTextColor(0xFFF8FAFC);
        mTitleView.setGravity(Gravity.CENTER_VERTICAL);
        addView(mTitleView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    public void setTitle(CharSequence title) { mTitleView.setText(title); }
    public void setTitle(int resId) { mTitleView.setText(resId); }
    public CharSequence getTitle() { return mTitleView.getText(); }
    public void setSubtitle(CharSequence sub) {}
    public void setTitleTextColor(int color) { mTitleView.setTextColor(color); }
}
