package android.app;

import android.content.Context;
import android.view.View;

public class Dialog {
    protected final Context mContext;
    protected CharSequence mTitle;
    protected View mContentView;
    protected boolean mShowing = false;

    public Dialog(Context context) { mContext = context; }
    public void setTitle(CharSequence title) { mTitle = title; }
    public void setContentView(View view) { mContentView = view; }
    public void setCancelable(boolean flag) {}
    public void show() { mShowing = true; }
    public void dismiss() { mShowing = false; }
    public void cancel() { dismiss(); }
    public boolean isShowing() { return mShowing; }
    public Context getContext() { return mContext; }
}
