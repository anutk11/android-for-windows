package android.app;

import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

public class Dialog implements DialogInterface {
    protected final Context mContext;
    protected final Window mWindow;
    protected Activity mOwnerActivity;
    protected CharSequence mTitle;
    protected View mContentView;
    protected boolean mShowing = false;
    protected boolean mCreated = false;
    private boolean mCanceled = false;
    protected boolean mCancelable = true;
    protected boolean mCanceledOnTouchOutside = true;
    private DialogInterface.OnCancelListener mOnCancelListener;
    private DialogInterface.OnDismissListener mOnDismissListener;
    private DialogInterface.OnShowListener mOnShowListener;
    private DialogInterface.OnKeyListener mOnKeyListener;

    public Dialog(Context context) {
        this(context, 0);
    }

    public Dialog(Context context, int themeResId) {
        mContext = context;
        mWindow = new Window(context);
        if (context instanceof Activity) {
            mOwnerActivity = (Activity) context;
        }
    }

    protected Dialog(Context context, boolean cancelable, DialogInterface.OnCancelListener cancelListener) {
        this(context, 0);
        mCancelable = cancelable;
        mOnCancelListener = cancelListener;
    }

    protected void onCreate(Bundle savedInstanceState) {}
    protected void onStart() {}
    protected void onStop() {}

    public void create() {
        if (!mCreated) {
            mCreated = true;
            onCreate(null);
        }
    }

    public void setTitle(CharSequence title) { mTitle = title; }
    public void setTitle(int titleId) {
        if (mContext != null && titleId != 0) {
            setTitle(mContext.getText(titleId));
        }
    }

    public void setContentView(int layoutResID) {
        if (mWindow != null) {
            mWindow.setContentView(layoutResID);
            mContentView = mWindow.getDecorView();
        }
    }

    public void setContentView(View view) {
        mContentView = view;
        if (mWindow != null) mWindow.setContentView(view);
    }

    public void setContentView(View view, ViewGroup.LayoutParams params) {
        mContentView = view;
        if (mWindow != null) mWindow.setContentView(view, params);
    }

    public void addContentView(View view, ViewGroup.LayoutParams params) {
        if (mContentView == null) mContentView = view;
        if (mWindow != null) mWindow.addContentView(view, params);
    }

    public <T extends View> T findViewById(int id) {
        if (mWindow != null) return mWindow.findViewById(id);
        return mContentView != null ? mContentView.findViewById(id) : null;
    }

    public boolean requestWindowFeature(int featureId) { return true; }
    public Window getWindow() { return mWindow; }
    public LayoutInflater getLayoutInflater() { return LayoutInflater.from(mContext); }
    public void setOwnerActivity(Activity activity) { mOwnerActivity = activity; }
    public final Activity getOwnerActivity() { return mOwnerActivity; }

    public void setCancelable(boolean flag) { mCancelable = flag; }
    public void setCanceledOnTouchOutside(boolean cancel) {
        if (cancel && !mCancelable) mCancelable = true;
        mCanceledOnTouchOutside = cancel;
    }

    public void setOnCancelListener(DialogInterface.OnCancelListener listener) { mOnCancelListener = listener; }
    public void setOnDismissListener(DialogInterface.OnDismissListener listener) { mOnDismissListener = listener; }
    public void setOnShowListener(DialogInterface.OnShowListener listener) { mOnShowListener = listener; }
    public void setOnKeyListener(DialogInterface.OnKeyListener listener) { mOnKeyListener = listener; }
    public DialogInterface.OnKeyListener getOnKeyListener() { return mOnKeyListener; }

    public void show() {
        if (mShowing) {
            if (mWindow != null && mWindow.getDecorView() != null) {
                mWindow.getDecorView().setVisibility(View.VISIBLE);
            }
            return;
        }
        mCanceled = false;
        create();
        onStart();
        mShowing = true;
        if (mWindow != null && mWindow.getDecorView() != null) {
            mWindow.getDecorView().setVisibility(View.VISIBLE);
        }
        if (mOnShowListener != null) mOnShowListener.onShow(this);
    }

    public void hide() {
        if (mWindow != null && mWindow.getDecorView() != null) {
            mWindow.getDecorView().setVisibility(View.GONE);
        }
    }

    @Override
    public void dismiss() {
        if (!mShowing) return;
        mShowing = false;
        onStop();
        if (mOnDismissListener != null) mOnDismissListener.onDismiss(this);
    }

    @Override
    public void cancel() {
        if (!mCanceled) {
            mCanceled = true;
            if (mOnCancelListener != null) mOnCancelListener.onCancel(this);
        }
        dismiss();
    }

    public boolean isShowing() { return mShowing; }
    public Context getContext() { return mContext; }
}
