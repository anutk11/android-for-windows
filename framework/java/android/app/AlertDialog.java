package android.app;

import android.content.Context;
import android.util.Log;
import android.view.View;

public class AlertDialog extends Dialog {
    public interface OnClickListener {
        void onClick(Dialog dialog, int which);
    }

    public static final int BUTTON_POSITIVE = -1;
    public static final int BUTTON_NEGATIVE = -2;
    public static final int BUTTON_NEUTRAL  = -3;

    private CharSequence mMessage;

    protected AlertDialog(Context context) { super(context); }

    public void setMessage(CharSequence message) { mMessage = message; }

    @Override
    public void show() {
        super.show();
        Log.i("AlertDialog", "[DIALOG] " + (mTitle != null ? mTitle : "") +
                             (mMessage != null ? (": " + mMessage) : ""));
    }

    public static class Builder {
        private final Context mCtx;
        private CharSequence mTitle, mMessage;
        private View mView;

        public Builder(Context context) { mCtx = context; }
        public Builder setTitle(CharSequence t) { mTitle = t; return this; }
        public Builder setTitle(int resId) { mTitle = mCtx != null ? mCtx.getString(resId) : ""; return this; }
        public Builder setMessage(CharSequence m) { mMessage = m; return this; }
        public Builder setMessage(int resId) { mMessage = mCtx != null ? mCtx.getString(resId) : ""; return this; }
        public Builder setView(View v) { mView = v; return this; }
        public Builder setCancelable(boolean c) { return this; }
        public Builder setPositiveButton(CharSequence text, OnClickListener l) { return this; }
        public Builder setNegativeButton(CharSequence text, OnClickListener l) { return this; }
        public Builder setNeutralButton(CharSequence text, OnClickListener l) { return this; }

        public AlertDialog create() {
            AlertDialog d = new AlertDialog(mCtx);
            d.setTitle(mTitle);
            d.setMessage(mMessage);
            if (mView != null) d.setContentView(mView);
            return d;
        }

        public AlertDialog show() {
            AlertDialog d = create();
            d.show();
            return d;
        }
    }
}
