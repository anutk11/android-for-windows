package android.widget;

import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.Gravity;

/**
 * Clean-room AOSP-conformant android.widget.Spinner extending AbsSpinner and
 * implementing DialogInterface.OnClickListener.
 */
public class Spinner extends AbsSpinner implements DialogInterface.OnClickListener {
    public static final int MODE_DIALOG = 0;
    public static final int MODE_DROPDOWN = 1;

    private final Context mPopupContext;
    private CharSequence mPrompt;
    private Drawable mPopupBackground;
    private int mDropDownWidth = LayoutParams.WRAP_CONTENT;
    private int mDropDownHorizontalOffset = 0;
    private int mDropDownVerticalOffset = 0;
    private int mGravity = Gravity.CENTER;

    public Spinner(Context context) { this(context, null); }
    public Spinner(Context context, int mode) { this(context, null, 0, mode); }
    public Spinner(Context context, AttributeSet attrs) { this(context, attrs, 0); }
    public Spinner(Context context, AttributeSet attrs, int defStyleAttr) { this(context, attrs, defStyleAttr, MODE_DROPDOWN); }
    public Spinner(Context context, AttributeSet attrs, int defStyleAttr, int mode) {
        this(context, attrs, defStyleAttr, 0, mode);
    }
    public Spinner(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes, int mode) {
        this(context, attrs, defStyleAttr, defStyleRes, mode, null);
    }
    public Spinner(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes, int mode, Resources.Theme popupTheme) {
        super(context, attrs, defStyleAttr, defStyleRes);
        mPopupContext = context;
        mClickable = true;
    }

    public Context getPopupContext() { return mPopupContext; }
    public void setPopupBackgroundDrawable(Drawable background) { mPopupBackground = background; }
    public void setPopupBackgroundResource(int resId) {
        if (mPopupContext != null && resId != 0) {
            try { mPopupBackground = mPopupContext.getResources().getDrawable(resId, mPopupContext.getTheme()); }
            catch (Throwable ignored) {}
        }
    }
    public Drawable getPopupBackground() { return mPopupBackground; }
    public void setDropDownVerticalOffset(int pixels) { mDropDownVerticalOffset = pixels; }
    public int getDropDownVerticalOffset() { return mDropDownVerticalOffset; }
    public void setDropDownHorizontalOffset(int pixels) { mDropDownHorizontalOffset = pixels; }
    public int getDropDownHorizontalOffset() { return mDropDownHorizontalOffset; }
    public void setDropDownWidth(int pixels) { mDropDownWidth = pixels; }
    public int getDropDownWidth() { return mDropDownWidth; }
    public void setGravity(int gravity) { mGravity = gravity; }
    public int getGravity() { return mGravity; }
    public void setPrompt(CharSequence prompt) { mPrompt = prompt; }
    public void setPromptId(int promptId) {
        if (mContext != null && promptId != 0) mPrompt = mContext.getText(promptId);
    }
    public CharSequence getPrompt() { return mPrompt; }

    @Override
    public boolean performClick() {
        int count = getCount();
        if (count > 0) {
            int next = (mSelectedPosition + 1) % count;
            setSelection(next);
            return true;
        }
        return super.performClick();
    }

    @Override
    public void onClick(DialogInterface dialog, int which) {
        setSelection(which);
        if (dialog != null) dialog.dismiss();
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return Spinner.class.getName();
    }
}
