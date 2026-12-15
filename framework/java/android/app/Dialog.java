package android.app;

import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.ActionMode;
import android.view.ContextMenu;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

public class Dialog implements DialogInterface, Window.Callback, KeyEvent.Callback, View.OnCreateContextMenuListener {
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
        if (context != null) {
            int resolved = themeResId;
            if (resolved == 0) {
                android.util.TypedValue outValue = new android.util.TypedValue();
                if (context.getTheme() != null
                        && context.getTheme().resolveAttribute(0x01010308, outValue, true)) { // android.R.attr.dialogTheme
                    resolved = outValue.resourceId;
                }
            }
            mContext = (resolved != 0) ? new android.view.ContextThemeWrapper(context, resolved) : context;
        } else {
            mContext = null;
        }
        mWindow = new Window(mContext);
        mWindow.setCallback(this);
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

    public Bundle onSaveInstanceState() {
        Bundle b = new Bundle();
        b.putBoolean("android:dialogShowing", mShowing);
        return b;
    }

    public void onRestoreInstanceState(Bundle savedInstanceState) {
        if (savedInstanceState != null && savedInstanceState.getBoolean("android:dialogShowing", false)) {
            show();
        }
    }

    public void create() {
        if (!mCreated) {
            mCreated = true;
            onCreate(null);
        }
    }

    public void onBackPressed() {
        if (mCancelable) cancel();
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

    private final android.window.OnBackInvokedDispatcher mOnBackInvokedDispatcher =
        new android.window.OnBackInvokedDispatcher() {
            @Override public void registerOnBackInvokedCallback(int priority, android.window.OnBackInvokedCallback callback) {}
            @Override public void unregisterOnBackInvokedCallback(android.window.OnBackInvokedCallback callback) {}
        };

    public android.window.OnBackInvokedDispatcher getOnBackInvokedDispatcher() {
        return mOnBackInvokedDispatcher;
    }

    public View getCurrentFocus() { return null; }
    public void invalidateOptionsMenu() {}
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

    // KeyEvent.Callback implementation
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            onBackPressed();
            return true;
        }
        return false;
    }
    @Override public boolean onKeyLongPress(int keyCode, KeyEvent event) { return false; }
    @Override public boolean onKeyUp(int keyCode, KeyEvent event) { return false; }
    @Override public boolean onKeyMultiple(int keyCode, int count, KeyEvent event) { return false; }
    public boolean onKeyShortcut(int keyCode, KeyEvent event) { return false; }
    public boolean onTouchEvent(MotionEvent event) { return false; }
    public boolean onTrackballEvent(MotionEvent event) { return false; }
    public boolean onGenericMotionEvent(MotionEvent event) { return false; }

    // View.OnCreateContextMenuListener implementation
    @Override public void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo menuInfo) {}

    // Window.Callback implementation
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event == null) return false;
        if (mOnKeyListener != null && mOnKeyListener.onKey(this, event.getKeyCode(), event)) {
            return true;
        }
        if (mWindow != null && mWindow.getDecorView() != null
                && mWindow.getDecorView().dispatchKeyEvent(event)) {
            return true;
        }
        return event.getAction() == KeyEvent.ACTION_DOWN
            ? onKeyDown(event.getKeyCode(), event)
            : onKeyUp(event.getKeyCode(), event);
    }
    @Override public boolean dispatchKeyShortcutEvent(KeyEvent event) {
        return event != null && onKeyShortcut(event.getKeyCode(), event);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event == null) return false;
        if (mWindow != null && mWindow.getDecorView() != null
                && mWindow.getDecorView().dispatchTouchEvent(event)) {
            return true;
        }
        return onTouchEvent(event);
    }
    @Override public boolean dispatchTrackballEvent(MotionEvent event) {
        return event != null && onTrackballEvent(event);
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        return event != null && onGenericMotionEvent(event);
    }
    @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) { return false; }
    @Override public View onCreatePanelView(int featureId) { return null; }
    @Override public boolean onCreatePanelMenu(int featureId, Menu menu) { return false; }
    @Override public boolean onPreparePanel(int featureId, View view, Menu menu) { return false; }
    @Override public boolean onMenuOpened(int featureId, Menu menu) { return false; }
    @Override public boolean onMenuItemSelected(int featureId, MenuItem item) { return false; }
    @Override public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) {}
    @Override public void onContentChanged() {}
    @Override public void onWindowFocusChanged(boolean hasFocus) {}
    @Override public void onAttachedToWindow() {}
    @Override public void onDetachedFromWindow() {}
    @Override public void onPanelClosed(int featureId, Menu menu) {}
    @Override public boolean onSearchRequested() { return false; }
    @Override public boolean onSearchRequested(SearchEvent searchEvent) { return false; }
    @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) { return null; }
    @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) { return null; }
    @Override public void onActionModeStarted(ActionMode mode) {}
    @Override public void onActionModeFinished(ActionMode mode) {}
}
