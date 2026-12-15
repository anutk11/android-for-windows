package android.app;

import android.content.Context;
import android.content.DialogInterface;
import android.database.Cursor;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.ListAdapter;

public class AlertDialog extends Dialog implements DialogInterface {
    public static final int THEME_TRADITIONAL = 1;
    public static final int THEME_HOLO_DARK = 2;
    public static final int THEME_HOLO_LIGHT = 3;
    public static final int THEME_DEVICE_DEFAULT_DARK = 4;
    public static final int THEME_DEVICE_DEFAULT_LIGHT = 5;

    public static final int BUTTON_POSITIVE = DialogInterface.BUTTON_POSITIVE;
    public static final int BUTTON_NEGATIVE = DialogInterface.BUTTON_NEGATIVE;
    public static final int BUTTON_NEUTRAL  = DialogInterface.BUTTON_NEUTRAL;

    private CharSequence mMessage;
    private Button mPositiveButton;
    private Button mNegativeButton;
    private Button mNeutralButton;

    protected AlertDialog(Context context) {
        super(context);
    }

    protected AlertDialog(Context context, int themeResId) {
        super(context, themeResId);
    }

    protected AlertDialog(Context context, boolean cancelable, DialogInterface.OnCancelListener cancelListener) {
        super(context, cancelable, cancelListener);
    }

    public void setMessage(CharSequence message) { mMessage = message; }
    public void setView(View view) { setContentView(view); }
    public void setIcon(int resId) {}
    public void setIcon(Drawable icon) {}
    public void setCustomTitle(View customTitleView) {}

    public void setButton(final int whichButton, CharSequence text, final DialogInterface.OnClickListener listener) {
        Button b = new Button(mContext);
        b.setText(text != null ? text : "");
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (listener != null) listener.onClick(AlertDialog.this, whichButton);
                dismiss();
            }
        });
        if (whichButton == BUTTON_POSITIVE) mPositiveButton = b;
        else if (whichButton == BUTTON_NEGATIVE) mNegativeButton = b;
        else if (whichButton == BUTTON_NEUTRAL) mNeutralButton = b;
    }

    public Button getButton(int whichButton) {
        if (whichButton == BUTTON_POSITIVE) return mPositiveButton;
        if (whichButton == BUTTON_NEGATIVE) return mNegativeButton;
        if (whichButton == BUTTON_NEUTRAL) return mNeutralButton;
        return null;
    }

    @Override
    public void show() {
        super.show();
        Log.i("AlertDialog", "[DIALOG] " + (mTitle != null ? mTitle : "") +
                             (mMessage != null ? (": " + mMessage) : ""));
    }

    public static class Builder {
        private final Context mCtx;
        private final int mTheme;
        private CharSequence mTitle, mMessage;
        private View mView;
        private int mViewResId;
        private boolean mCancelable = true;
        private CharSequence mPosText, mNegText, mNeuText;
        private DialogInterface.OnClickListener mPosListener, mNegListener, mNeuListener;
        private DialogInterface.OnCancelListener mOnCancelListener;
        private DialogInterface.OnDismissListener mOnDismissListener;
        private DialogInterface.OnKeyListener mOnKeyListener;

        public Builder(Context context) {
            this(context, 0);
        }

        public Builder(Context context, int themeResId) {
            mCtx = context;
            mTheme = themeResId;
        }

        public Context getContext() { return mCtx; }

        public Builder setTitle(CharSequence t) { mTitle = t; return this; }
        public Builder setTitle(int resId) {
            if (mCtx != null && resId != 0) mTitle = mCtx.getText(resId);
            return this;
        }
        public Builder setCustomTitle(View customTitleView) { return this; }
        public Builder setMessage(CharSequence m) { mMessage = m; return this; }
        public Builder setMessage(int resId) {
            if (mCtx != null && resId != 0) mMessage = mCtx.getText(resId);
            return this;
        }
        public Builder setIcon(int iconId) { return this; }
        public Builder setIcon(Drawable icon) { return this; }
        public Builder setIconAttribute(int attrId) { return this; }

        public Builder setView(View v) { mView = v; mViewResId = 0; return this; }
        public Builder setView(int layoutResId) { mView = null; mViewResId = layoutResId; return this; }
        public Builder setCancelable(boolean c) { mCancelable = c; return this; }

        public Builder setPositiveButton(int textId, DialogInterface.OnClickListener l) {
            mPosText = (mCtx != null && textId != 0) ? mCtx.getText(textId) : "";
            mPosListener = l;
            return this;
        }
        public Builder setPositiveButton(CharSequence text, DialogInterface.OnClickListener l) {
            mPosText = text;
            mPosListener = l;
            return this;
        }

        public Builder setNegativeButton(int textId, DialogInterface.OnClickListener l) {
            mNegText = (mCtx != null && textId != 0) ? mCtx.getText(textId) : "";
            mNegListener = l;
            return this;
        }
        public Builder setNegativeButton(CharSequence text, DialogInterface.OnClickListener l) {
            mNegText = text;
            mNegListener = l;
            return this;
        }

        public Builder setNeutralButton(int textId, DialogInterface.OnClickListener l) {
            mNeuText = (mCtx != null && textId != 0) ? mCtx.getText(textId) : "";
            mNeuListener = l;
            return this;
        }
        public Builder setNeutralButton(CharSequence text, DialogInterface.OnClickListener l) {
            mNeuText = text;
            mNeuListener = l;
            return this;
        }

        public Builder setOnCancelListener(DialogInterface.OnCancelListener l) { mOnCancelListener = l; return this; }
        public Builder setOnDismissListener(DialogInterface.OnDismissListener l) { mOnDismissListener = l; return this; }
        public Builder setOnKeyListener(DialogInterface.OnKeyListener l) { mOnKeyListener = l; return this; }

        public Builder setItems(int itemsId, DialogInterface.OnClickListener l) { return this; }
        public Builder setItems(CharSequence[] items, DialogInterface.OnClickListener l) { return this; }
        public Builder setAdapter(ListAdapter adapter, DialogInterface.OnClickListener l) { return this; }
        public Builder setCursor(Cursor cursor, DialogInterface.OnClickListener l, String labelColumn) { return this; }
        public Builder setMultiChoiceItems(int itemsId, boolean[] checkedItems, DialogInterface.OnMultiChoiceClickListener l) { return this; }
        public Builder setMultiChoiceItems(CharSequence[] items, boolean[] checkedItems, DialogInterface.OnMultiChoiceClickListener l) { return this; }
        public Builder setMultiChoiceItems(Cursor cursor, String isCheckedColumn, String labelColumn, DialogInterface.OnMultiChoiceClickListener l) { return this; }
        public Builder setSingleChoiceItems(int itemsId, int checkedItem, DialogInterface.OnClickListener l) { return this; }
        public Builder setSingleChoiceItems(Cursor cursor, int checkedItem, String labelColumn, DialogInterface.OnClickListener l) { return this; }
        public Builder setSingleChoiceItems(CharSequence[] items, int checkedItem, DialogInterface.OnClickListener l) { return this; }
        public Builder setSingleChoiceItems(ListAdapter adapter, int checkedItem, DialogInterface.OnClickListener l) { return this; }
        public Builder setOnItemSelectedListener(AdapterView.OnItemSelectedListener l) { return this; }

        public AlertDialog create() {
            AlertDialog d = new AlertDialog(mCtx, mTheme);
            d.setTitle(mTitle);
            d.setMessage(mMessage);
            d.setCancelable(mCancelable);
            if (mOnCancelListener != null) d.setOnCancelListener(mOnCancelListener);
            if (mOnDismissListener != null) d.setOnDismissListener(mOnDismissListener);
            if (mOnKeyListener != null) d.setOnKeyListener(mOnKeyListener);
            if (mPosText != null) d.setButton(BUTTON_POSITIVE, mPosText, mPosListener);
            if (mNegText != null) d.setButton(BUTTON_NEGATIVE, mNegText, mNegListener);
            if (mNeuText != null) d.setButton(BUTTON_NEUTRAL, mNeuText, mNeuListener);
            if (mView != null) {
                d.setContentView(mView);
            } else if (mViewResId != 0 && mCtx != null) {
                d.setContentView(LayoutInflater.from(mCtx).inflate(mViewResId, null));
            }
            return d;
        }

        public AlertDialog show() {
            AlertDialog d = create();
            d.show();
            return d;
        }
    }
}
