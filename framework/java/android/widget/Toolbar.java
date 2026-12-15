package android.widget;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;

/**
 * Clean-room AOSP-conformant android.widget.Toolbar extending ViewGroup.
 */
public class Toolbar extends ViewGroup {
    public static class LayoutParams extends ViewGroup.MarginLayoutParams {
        public int gravity = Gravity.START | Gravity.CENTER_VERTICAL;

        public LayoutParams(Context c, AttributeSet attrs) { super(c, attrs); }
        public LayoutParams(int width, int height) { super(width, height); }
        public LayoutParams(int width, int height, int gravity) { super(width, height); this.gravity = gravity; }
        public LayoutParams(ViewGroup.LayoutParams source) { super(source); }
    }

    private final TextView mTitleView;
    private CharSequence mSubtitle;
    private Drawable mNavigationIcon;

    public Toolbar(Context context) { this(context, null); }
    public Toolbar(Context context, AttributeSet attrs) { this(context, attrs, 0); }
    public Toolbar(Context context, AttributeSet attrs, int defStyleAttr) { this(context, attrs, defStyleAttr, 0); }
    public Toolbar(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        setBackgroundColor(0xFF1E293B);
        setPadding(16, 12, 16, 12);
        mTitleView = new TextView(context);
        mTitleView.setTextSize(18f);
        mTitleView.setTextColor(0xFFF8FAFC);
        mTitleView.setGravity(Gravity.CENTER_VERTICAL);
        addView(mTitleView, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    public void setTitle(CharSequence title) { mTitleView.setText(title); }
    public void setTitle(int resId) { mTitleView.setText(resId); }
    public CharSequence getTitle() { return mTitleView.getText(); }
    public void setSubtitle(CharSequence sub) { mSubtitle = sub; markDirtyForFrame(); }
    public void setSubtitle(int resId) { if (mContext != null && resId != 0) { mSubtitle = mContext.getText(resId); markDirtyForFrame(); } }
    public CharSequence getSubtitle() { return mSubtitle; }
    public void setTitleTextColor(int color) { mTitleView.setTextColor(color); }
    public void setSubtitleTextColor(int color) {}
    public void setNavigationIcon(Drawable icon) { mNavigationIcon = icon; markDirtyForFrame(); }
    public void setNavigationIcon(int resId) {}
    public Drawable getNavigationIcon() { return mNavigationIcon; }
    public void setNavigationOnClickListener(OnClickListener listener) {}
    public void setContentInsetsRelative(int start, int end) {}
    public void setContentInsetsAbsolute(int left, int right) {}

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int maxH = 0;
        int totalW = mPadLeft + mPadRight;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            measureChild(c, widthMeasureSpec, heightMeasureSpec);
            totalW += c.getMeasuredWidth();
            maxH = Math.max(maxH, c.getMeasuredHeight());
        }
        setMeasuredDimension(
                resolveSize(Math.max(getSuggestedMinimumWidth(), totalW), widthMeasureSpec),
                resolveSize(Math.max(getSuggestedMinimumHeight(), maxH + mPadTop + mPadBottom), heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int x = mPadLeft;
        int availH = Math.max(0, (b - t) - mPadTop - mPadBottom);
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            int cw = c.getMeasuredWidth();
            int ch = c.getMeasuredHeight();
            int top = mPadTop + Math.max(0, (availH - ch) / 2);
            c.layout(x, top, x + cw, top + ch);
            x += cw + 8;
        }
    }

    @Override
    protected ViewGroup.LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    @Override
    public ViewGroup.LayoutParams generateLayoutParams(AttributeSet attrs) {
        return new LayoutParams(getContext(), attrs);
    }
}
