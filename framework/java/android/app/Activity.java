package android.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.ActionMode;
import android.view.ContextThemeWrapper;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toolbar;
import com.afw.AfwLauncher;

public class Activity extends ContextThemeWrapper
        implements Window.Callback, LayoutInflater.Factory2, KeyEvent.Callback,
                   android.content.ComponentCallbacks2, View.OnCreateContextMenuListener {
    public static final int RESULT_CANCELED = 0;
    public static final int RESULT_OK = -1;
    public static final int RESULT_FIRST_USER = 1;

    private Application mApplication;
    private Intent mIntent;
    private Window mWindow;
    private CharSequence mTitle = "Android App";
    private boolean mFinishing = false;
    private boolean mDestroyed = false;
    private int mVolumeControlStream = Integer.MIN_VALUE;
    private int mRequestedOrientation = -1;
    private int mResultCode = RESULT_CANCELED;
    private Intent mResultData = null;

    public Activity() { super(); }

    public final void attachAfw(Application app, Intent intent) {
        mApplication = app;
        mIntent = intent;
        attachBaseContext(app);
        mWindow = new Window(this);
        mWindow.setCallback(this);
        com.afw.AfwAxml.ManifestInfo mi = com.afw.AfwLauncher.getManifest();
        if (mi != null) {
            if (mi.appLabel != null && !mi.appLabel.isEmpty()) {
                mTitle = mi.appLabel;
            }
            Integer actTheme = mi.activityThemes.get(getClass().getName());
            int themeId = (actTheme != null && actTheme.intValue() != 0)
                ? actTheme.intValue() : mi.appThemeResId;
            if (themeId != 0) {
                setTheme(themeId);
            }
        }
    }

    public final Application getApplication() { return mApplication; }
    public Intent getIntent() { return mIntent; }
    public void setIntent(Intent i) { mIntent = i; }
    public Window getWindow() { return mWindow; }
    public WindowManager getWindowManager() { return (WindowManager) getSystemService(WINDOW_SERVICE); }
    public LayoutInflater getLayoutInflater() {
        return mWindow != null ? mWindow.getLayoutInflater() : new LayoutInflater(this);
    }

    public ComponentName getComponentName() {
        return new ComponentName(getPackageName(), getClass().getName());
    }
    public String getLocalClassName() {
        String pkg = getPackageName();
        String cls = getClass().getName();
        if (pkg != null && cls.startsWith(pkg + ".")) return cls.substring(pkg.length() + 1);
        return cls;
    }
    public ComponentName getCallingActivity() { return null; }
    public String getCallingPackage() { return null; }
    public Activity getParent() { return null; }
    public int getTaskId() { return 1; }
    public boolean isTaskRoot() { return true; }
    public boolean moveTaskToBack(boolean nonRoot) { return false; }

    public SharedPreferences getPreferences(int mode) {
        return getSharedPreferences(getLocalClassName(), mode);
    }

    public final void setVolumeControlStream(int streamType) { mVolumeControlStream = streamType; }
    public final int getVolumeControlStream() { return mVolumeControlStream; }
    public void setRequestedOrientation(int requestedOrientation) { mRequestedOrientation = requestedOrientation; }
    public int getRequestedOrientation() { return mRequestedOrientation; }

    public ActionBar getActionBar() { return null; }
    public void setActionBar(Toolbar toolbar) {}
    public MenuInflater getMenuInflater() { return new MenuInflater(this); }
    public void invalidateOptionsMenu() {}
    public void openOptionsMenu() {}
    public void closeOptionsMenu() {}

    public void setTitle(CharSequence title) {
        mTitle = title != null ? title : "";
        onTitleChanged(mTitle, 0);
    }
    public void setTitle(int titleId) { setTitle(getText(titleId)); }
    public void setTitleColor(int textColor) {}
    public final CharSequence getTitle() { return mTitle; }
    protected void onTitleChanged(CharSequence title, int color) {}

    public void setContentView(View view) { mWindow.setContentView(view); }
    public void setContentView(View view, ViewGroup.LayoutParams params) { mWindow.setContentView(view, params); }
    public void setContentView(int layoutResID) { mWindow.setContentView(layoutResID); }
    public void addContentView(View view, ViewGroup.LayoutParams params) { mWindow.addContentView(view, params); }

    public <T extends View> T findViewById(int id) {
        return mWindow != null ? mWindow.findViewById(id) : null;
    }

    public final void runOnUiThread(Runnable action) {
        if (action == null) return;
        if (Thread.currentThread() == Looper.getMainLooper().getThread()) action.run();
        else new Handler(Looper.getMainLooper()).post(action);
    }

    public final void setResult(int resultCode) { mResultCode = resultCode; mResultData = null; }
    public final void setResult(int resultCode, Intent data) { mResultCode = resultCode; mResultData = data; }

    @Override
    public void startActivity(Intent intent) {
        AfwLauncher.startActivity(this, intent);
    }

    @Override
    public void startActivity(Intent intent, Bundle options) {
        AfwLauncher.startActivity(this, intent);
    }

    @Override
    public void startActivities(Intent[] intents) {
        startActivities(intents, null);
    }

    @Override
    public void startActivities(Intent[] intents, Bundle options) {
        if (intents == null) return;
        for (int i = 0; i < intents.length; i++) {
            if (intents[i] != null) startActivity(intents[i], options);
        }
    }

    public void startActivityForResult(Intent intent, int requestCode) {
        startActivityForResult(intent, requestCode, null);
    }

    public void startActivityForResult(Intent intent, int requestCode, Bundle options) {
        if (intent != null) {
            String act = intent.getAction();
            if ("android.intent.action.OPEN_DOCUMENT".equals(act)
                    || "android.intent.action.GET_CONTENT".equals(act)) {
                String mime = intent.getType() != null ? intent.getType() : "*/*";
                // Host-controlled deterministic document-picker input for
                // headless compatibility probes. Never supplied by an Intent.
                String fixture = System.getenv("AFW_TEST_PICK_FILE");
                String picked;
                if (fixture != null && !fixture.isEmpty()) {
                    java.io.File file = new java.io.File(fixture);
                    picked = file.isAbsolute() && file.isFile() ? file.getPath() : null;
                    System.out.println("[afw] document picker fixture: " +
                            (picked != null ? "selected" : "unavailable"));
                } else {
                    picked = com.afw.AfwHost.pickFile(mime);
                }
                final Intent result;
                if (picked != null && !picked.isEmpty()) {
                    result = new Intent();
                    String path = com.afw.AfwLauncher.toUnixAbsPath(picked);
                    String resultType = path.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")
                            ? "application/pdf" : ("*/*".equals(mime) ? null : mime);
                    result.setDataAndType(android.net.Uri.fromFile(new java.io.File(path)), resultType);
                } else {
                    result = null;
                }
                // Android delivers the result after startActivityForResult
                // returns. Avoid reentering onStart before the caller updates
                // its own selecting-document state.
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    if (!isFinishing() && !isDestroyed())
                        onActivityResult(requestCode, result != null ? RESULT_OK : RESULT_CANCELED, result);
                });
                return;
            }
        }
        startActivity(intent, options);
    }

    public void dispatchMouseWheel(int x, int y, int dy) {
        if (mWindow != null && mWindow.getDecorView() != null) {
            mWindow.getDecorView().dispatchMouseWheel(x, y, dy);
        }
    }

    public void finish() {
        mFinishing = true;
        AfwLauncher.requestFinish(this);
    }
    public void finishAffinity() { finish(); }
    public void finishAfterTransition() { finish(); }
    public void finishAndRemoveTask() { finish(); }
    public void recreate() {}
    public boolean isFinishing() { return mFinishing; }
    public boolean isDestroyed() { return mDestroyed; }
    public boolean isChangingConfigurations() { return false; }
    public void overridePendingTransition(int enterAnim, int exitAnim) {}
    public void requestPermissions(String[] permissions, int requestCode) {
        int[] grants = new int[permissions != null ? permissions.length : 0];
        onRequestPermissionsResult(requestCode, permissions != null ? permissions : new String[0], grants);
    }
    public boolean shouldShowRequestPermissionRationale(String permission) { return false; }
    public void registerForContextMenu(View view) {}
    public void unregisterForContextMenu(View view) {}
    public Object getLastNonConfigurationInstance() { return null; }
    public Object onRetainNonConfigurationInstance() { return null; }
    public void reportFullyDrawn() {}

    private final AfwFragmentManager mFragmentManager = new AfwFragmentManager();
    @SuppressWarnings("deprecation")
    public FragmentManager getFragmentManager() { return mFragmentManager; }

    private final java.util.List<Application.ActivityLifecycleCallbacks> mLifecycleCallbacks = new java.util.ArrayList<>();
    public void registerActivityLifecycleCallbacks(Application.ActivityLifecycleCallbacks callback) {
        synchronized (mLifecycleCallbacks) {
            if (callback != null && !mLifecycleCallbacks.contains(callback)) mLifecycleCallbacks.add(callback);
        }
    }
    public void unregisterActivityLifecycleCallbacks(Application.ActivityLifecycleCallbacks callback) {
        synchronized (mLifecycleCallbacks) {
            mLifecycleCallbacks.remove(callback);
        }
    }
    private Application.ActivityLifecycleCallbacks[] snapshotLocalCallbacks() {
        synchronized (mLifecycleCallbacks) {
            if (mLifecycleCallbacks.isEmpty()) return null;
            return mLifecycleCallbacks.toArray(new Application.ActivityLifecycleCallbacks[0]);
        }
    }

    private final android.window.OnBackInvokedDispatcher mBackDispatcher = new android.window.OnBackInvokedDispatcher() {
        @Override public void registerOnBackInvokedCallback(int priority, android.window.OnBackInvokedCallback callback) {}
        @Override public void unregisterOnBackInvokedCallback(android.window.OnBackInvokedCallback callback) {}
    };
    public android.window.OnBackInvokedDispatcher getOnBackInvokedDispatcher() { return mBackDispatcher; }

    public void onBackPressed() { finish(); }
    public boolean requestWindowFeature(int featureId) { return mWindow.requestFeature(featureId); }
    @Override public void onCreateContextMenu(android.view.ContextMenu menu, View v, android.view.ContextMenu.ContextMenuInfo menuInfo) {}

    protected void onCreate(Bundle savedInstanceState) {}
    protected void onPostCreate(Bundle savedInstanceState) {
        onTitleChanged(mTitle, 0);
    }
    protected void onRestart() {}
    protected void onStart() {}
    protected void onResume() {}
    protected void onPostResume() {}
    protected void onPause() {}
    protected void onStop() {}
    protected void onDestroy() { mDestroyed = true; }
    protected void onSaveInstanceState(Bundle outState) {}
    protected void onRestoreInstanceState(Bundle savedInstanceState) {}
    protected void onNewIntent(Intent intent) {}
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {}
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {}
    @Override public void onConfigurationChanged(Configuration newConfig) {}
    @Override public void onLowMemory() {}
    @Override public void onTrimMemory(int level) {}

    private void invokeCallbacks(int phase, Bundle b) {
        Application.ActivityLifecycleCallbacks[] local = snapshotLocalCallbacks();
        Application.ActivityLifecycleCallbacks[] app = (mApplication != null) ? mApplication.snapshotLifecycleCallbacks() : null;
        if (local != null) for (Application.ActivityLifecycleCallbacks cb : local) invokeOneCallback(cb, phase, b);
        if (app != null) for (Application.ActivityLifecycleCallbacks cb : app) invokeOneCallback(cb, phase, b);
    }

    private void invokeOneCallback(Application.ActivityLifecycleCallbacks cb, int phase, Bundle b) {
        try {
            switch (phase) {
                case 0:  cb.onActivityPreCreated(this, b); break;
                case 1:  cb.onActivityCreated(this, b); break;
                case 2:  cb.onActivityPostCreated(this, b); break;
                case 3:  cb.onActivityPreStarted(this); break;
                case 4:  cb.onActivityStarted(this); break;
                case 5:  cb.onActivityPostStarted(this); break;
                case 6:  cb.onActivityPreResumed(this); break;
                case 7:  cb.onActivityResumed(this); break;
                case 8:  cb.onActivityPostResumed(this); break;
                case 9:  cb.onActivityPrePaused(this); break;
                case 10: cb.onActivityPaused(this); break;
                case 11: cb.onActivityPostPaused(this); break;
                case 12: cb.onActivityPreStopped(this); break;
                case 13: cb.onActivityStopped(this); break;
                case 14: cb.onActivityPostStopped(this); break;
                case 15: cb.onActivityPreDestroyed(this); break;
                case 16: cb.onActivityDestroyed(this); break;
                case 17: cb.onActivityPostDestroyed(this); break;
                default: break;
            }
        } catch (Throwable t) {
            System.err.println("[afw] ActivityLifecycleCallbacks phase=" + phase + " error: " + t);
            t.printStackTrace(System.err);
        }
    }

    public final void dispatchCreate(Bundle b) {
        invokeCallbacks(0, b);
        onCreate(b);
        if (mDestroyed) return;
        invokeCallbacks(1, b);
        if (mDestroyed) return;
        invokeCallbacks(2, b);
        if (mDestroyed) return;
        onPostCreate(b);
    }
    public final void dispatchStart() {
        invokeCallbacks(3, null);
        onStart();
        invokeCallbacks(4, null);
        invokeCallbacks(5, null);
    }
    public final void dispatchResume() {
        invokeCallbacks(6, null);
        onResume();
        invokeCallbacks(7, null);
        invokeCallbacks(8, null);
        onPostResume();
    }
    public final void dispatchPause() {
        invokeCallbacks(9, null);
        onPause();
        invokeCallbacks(10, null);
        invokeCallbacks(11, null);
    }
    public final void dispatchStop() {
        invokeCallbacks(12, null);
        onStop();
        invokeCallbacks(13, null);
        invokeCallbacks(14, null);
    }
    public final void dispatchDestroy() {
        mDestroyed = true;
        invokeCallbacks(15, null);
        onDestroy();
        if (!mManagedDialogs.isEmpty()) {
            java.util.List<Dialog> dialogs = new java.util.ArrayList<>(mManagedDialogs.values());
            mManagedDialogs.clear();
            for (int i = 0; i < dialogs.size(); i++) {
                Dialog d = dialogs.get(i);
                if (d != null) d.dismiss();
            }
        }
        invokeCallbacks(16, null);
        invokeCallbacks(17, null);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (mWindow != null && mWindow.superDispatchTouchEvent(ev)) return true;
        return onTouchEvent(ev);
    }

    public boolean onTouchEvent(MotionEvent ev) { return false; }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (mWindow != null && mWindow.superDispatchKeyEvent(ev)) return true;
        return ev.getAction() == KeyEvent.ACTION_DOWN ? onKeyDown(ev.getKeyCode(), ev) : onKeyUp(ev.getKeyCode(), ev);
    }

    @Override public boolean dispatchKeyShortcutEvent(KeyEvent event) { return false; }
    @Override public boolean dispatchTrackballEvent(MotionEvent event) { return false; }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) { return false; }
    @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) { return false; }
    @Override public View onCreatePanelView(int featureId) { return null; }
    @Override public boolean onCreatePanelMenu(int featureId, Menu menu) {
        return featureId == Window.FEATURE_OPTIONS_PANEL && onCreateOptionsMenu(menu);
    }
    @Override public boolean onPreparePanel(int featureId, View view, Menu menu) {
        return featureId == Window.FEATURE_OPTIONS_PANEL && onPrepareOptionsMenu(menu);
    }
    @Override public boolean onMenuOpened(int featureId, Menu menu) { return true; }
    @Override public boolean onMenuItemSelected(int featureId, MenuItem item) {
        return featureId == Window.FEATURE_OPTIONS_PANEL && onOptionsItemSelected(item);
    }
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

    public boolean onCreateOptionsMenu(Menu menu) { return true; }
    public boolean onPrepareOptionsMenu(Menu menu) { return true; }
    public boolean onOptionsItemSelected(MenuItem item) { return false; }

    @Override public View onCreateView(String name, Context context, AttributeSet attrs) { return null; }
    @Override public View onCreateView(View parent, String name, Context context, AttributeSet attrs) {
        return onCreateView(name, context, attrs);
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent ev) { return false; }
    @Override public boolean onKeyLongPress(int keyCode, KeyEvent event) { return false; }
    @Override public boolean onKeyUp(int keyCode, KeyEvent event) { return false; }
    @Override public boolean onKeyMultiple(int keyCode, int count, KeyEvent event) { return false; }

    private final java.util.Map<Integer, Dialog> mManagedDialogs = new java.util.HashMap<>();

    @Deprecated
    protected Dialog onCreateDialog(int id) { return null; }

    @Deprecated
    protected Dialog onCreateDialog(int id, Bundle args) { return onCreateDialog(id); }

    @Deprecated
    protected void onPrepareDialog(int id, Dialog dialog) {
        if (dialog != null) dialog.setOwnerActivity(this);
    }

    @Deprecated
    protected void onPrepareDialog(int id, Dialog dialog, Bundle args) {
        onPrepareDialog(id, dialog);
    }

    @Deprecated
    public final void showDialog(int id) {
        showDialog(id, null);
    }

    @Deprecated
    public final boolean showDialog(int id, Bundle args) {
        Dialog d = mManagedDialogs.get(id);
        if (d == null) {
            d = onCreateDialog(id, args);
            if (d == null) return false;
            mManagedDialogs.put(id, d);
        }
        onPrepareDialog(id, d, args);
        d.show();
        return true;
    }

    @Deprecated
    public final void dismissDialog(int id) {
        Dialog d = mManagedDialogs.get(id);
        if (d != null) d.dismiss();
    }

    @Deprecated
    public final void removeDialog(int id) {
        Dialog d = mManagedDialogs.remove(id);
        if (d != null) d.dismiss();
    }

    public void dispatchCharInput(char ch) {
        if (mWindow != null) mWindow.getDecorView().onCharInput(ch);
    }
}
