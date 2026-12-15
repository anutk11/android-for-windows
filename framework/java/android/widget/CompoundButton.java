package android.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.BlendMode;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.util.AttributeSet;
import android.view.Gravity;

/**
 * Clean-room AOSP-conformant android.widget.CompoundButton extending Button and implementing Checkable.
 */
public abstract class CompoundButton extends Button implements Checkable {
    public interface OnCheckedChangeListener {
        void onCheckedChanged(CompoundButton buttonView, boolean isChecked);
    }

    protected boolean mChecked = false;
    private boolean mBroadcasting = false;
    protected OnCheckedChangeListener mOnCheckedChangeListener;
    protected Drawable mButtonDrawable;
    private ColorStateList mButtonTintList;
    private PorterDuff.Mode mButtonTintMode;
    private BlendMode mButtonTintBlendMode;

    public CompoundButton(Context context) {
        this(context, null);
    }

    public CompoundButton(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public CompoundButton(Context context, AttributeSet attrs, int defStyleAttr) {
        this(context, attrs, defStyleAttr, 0);
    }

    public CompoundButton(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        mClickable = true;
        mGravity = Gravity.START | Gravity.CENTER_VERTICAL;
        setPadding(34, 8, 8, 8);
        setMinimumHeight(36);
    }

    @Override
    public void toggle() {
        setChecked(!mChecked);
    }

    @Override
    public boolean performClick() {
        toggle();
        return super.performClick();
    }

    @Override
    public boolean isChecked() {
        return mChecked;
    }

    @Override
    public void setChecked(boolean checked) {
        if (mChecked != checked) {
            mChecked = checked;
            refreshDrawableState();
            if (!mBroadcasting) {
                mBroadcasting = true;
                try {
                    if (mOnCheckedChangeListener != null) {
                        mOnCheckedChangeListener.onCheckedChanged(this, mChecked);
                    }
                    onCheckedChangedInternal(mChecked);
                } finally {
                    mBroadcasting = false;
                }
            }
            invalidate();
        }
    }

    protected void onCheckedChangedInternal(boolean checked) {}

    public void setOnCheckedChangeListener(OnCheckedChangeListener listener) {
        mOnCheckedChangeListener = listener;
    }

    public void setButtonDrawable(int resId) {
        if (mContext != null && resId != 0) {
            try { setButtonDrawable(mContext.getResources().getDrawable(resId, mContext.getTheme())); }
            catch (Throwable ignored) {}
        } else {
            setButtonDrawable((Drawable) null);
        }
    }

    public void setButtonDrawable(Drawable drawable) {
        mButtonDrawable = drawable;
        if (drawable != null) drawable.setCallback(this);
        invalidate();
    }

    public Drawable getButtonDrawable() { return mButtonDrawable; }
    public void setButtonIcon(Icon icon) {}
    public void setButtonTintList(ColorStateList tint) { mButtonTintList = tint; invalidate(); }
    public ColorStateList getButtonTintList() { return mButtonTintList; }
    public void setButtonTintMode(PorterDuff.Mode tintMode) { mButtonTintMode = tintMode; invalidate(); }
    public PorterDuff.Mode getButtonTintMode() { return mButtonTintMode; }
    public void setButtonTintBlendMode(BlendMode blendMode) { mButtonTintBlendMode = blendMode; invalidate(); }
    public BlendMode getButtonTintBlendMode() { return mButtonTintBlendMode; }

    public CharSequence getAccessibilityClassName() {
        return CompoundButton.class.getName();
    }
}
