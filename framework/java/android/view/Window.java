package android.view;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;

public class Window {
    public static final int FEATURE_OPTIONS_PANEL = 0;
    public static final int FEATURE_NO_TITLE = 1;
    public static final int FEATURE_PROGRESS = 2;
    public static final int FEATURE_LEFT_ICON = 3;
    public static final int FEATURE_RIGHT_ICON = 4;
    public static final int FEATURE_INDETERMINATE_PROGRESS = 5;
    public static final int FEATURE_CONTEXT_MENU = 6;
    public static final int FEATURE_CUSTOM_TITLE = 7;
    public static final int FEATURE_ACTION_BAR = 8;
    public static final int FEATURE_ACTION_BAR_OVERLAY = 9;
    public static final int FEATURE_ACTION_MODE_OVERLAY = 10;
    public static final int FEATURE_SWIPE_TO_DISMISS = 11;
    public static final int FEATURE_CONTENT_TRANSITIONS = 12;
    public static final int FEATURE_ACTIVITY_TRANSITIONS = 13;
    public static final int ID_ANDROID_CONTENT = 0x01020002; // android.R.id.content

    public interface Callback {
        boolean dispatchKeyEvent(KeyEvent event);
        boolean dispatchKeyShortcutEvent(KeyEvent event);
        boolean dispatchTouchEvent(MotionEvent event);
        boolean dispatchTrackballEvent(MotionEvent event);
        boolean dispatchGenericMotionEvent(MotionEvent event);
        boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event);
        View onCreatePanelView(int featureId);
        boolean onCreatePanelMenu(int featureId, Menu menu);
        boolean onPreparePanel(int featureId, View view, Menu menu);
        boolean onMenuOpened(int featureId, Menu menu);
        boolean onMenuItemSelected(int featureId, MenuItem item);
        void onWindowAttributesChanged(WindowManager.LayoutParams attrs);
        void onContentChanged();
        void onWindowFocusChanged(boolean hasFocus);
        void onAttachedToWindow();
        void onDetachedFromWindow();
        void onPanelClosed(int featureId, Menu menu);
        boolean onSearchRequested();
        boolean onSearchRequested(SearchEvent searchEvent);
        ActionMode onWindowStartingActionMode(ActionMode.Callback callback);
        ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type);
        void onActionModeStarted(ActionMode mode);
        void onActionModeFinished(ActionMode mode);
        default void onProvideKeyboardShortcuts(java.util.List<KeyboardShortcutGroup> data, Menu menu, int deviceId) {}
        default void onPointerCaptureChanged(boolean hasCapture) {}
    }

    private final Context mContext;
    private final FrameLayout mDecor;
    private final FrameLayout mContentParent;
    private final WindowManager.LayoutParams mAttributes = new WindowManager.LayoutParams();
    private Callback mCallback;
    private int mFeatures = (1 << FEATURE_OPTIONS_PANEL) | (1 << FEATURE_CONTEXT_MENU);
    private int mStatusBarColor = 0xFF000000;
    private int mNavBarColor = 0xFF000000;
    private LayoutInflater mLayoutInflater;

    public Window(Context context) {
        mContext = context;
        mDecor = new FrameLayout(context);
        mDecor.setLayoutParams(new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // Real Android DecorView always contains a FrameLayout with id android.R.id.content (0x01020002).
        mContentParent = new FrameLayout(context);
        mContentParent.setId(ID_ANDROID_CONTENT);
        mContentParent.setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mDecor.addView(mContentParent);
        mLayoutInflater = new LayoutInflater(context);
    }

    public Context getContext() { return mContext; }
    public Callback getCallback() { return mCallback; }
    public void setCallback(Callback cb) { mCallback = cb; }
    public WindowManager.LayoutParams getAttributes() { return mAttributes; }
    public void setAttributes(WindowManager.LayoutParams a) {
        if (a != null) {
            mAttributes.flags = a.flags;
            mAttributes.softInputMode = a.softInputMode;
            mAttributes.width = a.width;
            mAttributes.height = a.height;
        }
    }
    public LayoutInflater getLayoutInflater() { return mLayoutInflater; }
    public TypedArray getWindowStyle() { return mContext.obtainStyledAttributes(new int[0]); }

    public View getDecorView() { return mDecor; }
    public View peekDecorView() { return mDecor; }

    public void setContentView(int layoutResID) {
        setContentView(mLayoutInflater.inflate(layoutResID, null, false));
    }

    public void setContentView(View view) {
        setContentView(view, view != null ? view.getLayoutParams() : null);
    }

    public void setContentView(View view, ViewGroup.LayoutParams params) {
        mContentParent.removeAllViews();
        if (view != null) {
            ViewGroup.LayoutParams lp = params != null ? params : new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            mContentParent.addView(view, lp);
        }
        if (mCallback != null) mCallback.onContentChanged();
    }

    public void addContentView(View view, ViewGroup.LayoutParams params) {
        if (view != null) {
            ViewGroup.LayoutParams lp = params != null ? params : new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            mContentParent.addView(view, lp);
        }
    }

    public <T extends View> T findViewById(int id) {
        @SuppressWarnings("unchecked")
        T v = (T) mDecor.findViewById(id);
        return v;
    }

    public boolean requestFeature(int featureId) {
        mFeatures |= (1 << featureId);
        return true;
    }

    public boolean hasFeature(int featureId) {
        return (mFeatures & (1 << featureId)) != 0;
    }

    public void setFlags(int flags, int mask) { mAttributes.flags = (mAttributes.flags & ~mask) | (flags & mask); }
    public void addFlags(int flags) { mAttributes.flags |= flags; }
    public void clearFlags(int flags) { mAttributes.flags &= ~flags; }
    public void setSoftInputMode(int mode) { mAttributes.softInputMode = mode; }
    public void setLayout(int width, int height) { mAttributes.width = width; mAttributes.height = height; }
    public void setGravity(int gravity) { mAttributes.gravity = gravity; }
    public void setType(int type) { mAttributes.type = type; }
    public void setFormat(int format) { mAttributes.format = format; }
    public void setWindowAnimations(int resId) { mAttributes.windowAnimations = resId; }
    public void setDimAmount(float amount) { mAttributes.dimAmount = amount; }
    public void setElevation(float elevation) { mDecor.setElevation(elevation); }
    public void setClipToOutline(boolean clipToOutline) { mDecor.setClipToOutline(clipToOutline); }
    public void setBackgroundBlurRadius(int blurRadius) {}
    public void setColorMode(int colorMode) {}
    public int getColorMode() { return 0; }
    public boolean isWideColorGamut() { return false; }
    public void setUiOptions(int uiOptions) {}
    public void setUiOptions(int uiOptions, int mask) {}
    public void setIcon(int resId) {}
    public void setLogo(int resId) {}
    public void setLocalFocus(boolean hasFocus, boolean inTouchMode) {}
    public void setContainer(Window container) {}
    public void setWindowManager(WindowManager wm, android.os.IBinder appToken, String appName) {}
    public void setWindowManager(WindowManager wm, android.os.IBinder appToken, String appName, boolean hardwareAccelerated) {}
    public void setMediaController(android.media.session.MediaController controller) {}
    public void setTitle(CharSequence title) {}
    public void setBackgroundDrawable(Drawable d) { mDecor.setBackground(d); }
    public void setBackgroundDrawableResource(int resId) {
        if (mContext != null && mContext.getResources() != null) mDecor.setBackground(mContext.getDrawable(resId));
    }
    private boolean mStatusBarContrastEnforced = false;
    private boolean mNavBarContrastEnforced = false;
    private int mNavBarDividerColor = 0;
    private int mSystemBarsAppearance = 0;
    private int mSystemBarsBehavior = 0;

    private final WindowInsetsController mInsetsController = new WindowInsetsController() {
        @Override public void show(int types) {}
        @Override public void hide(int types) {}
        @Override public void controlWindowInsetsAnimation(int types, long durationMillis,
                android.view.animation.Interpolator interpolator, android.os.CancellationSignal cancellationSignal,
                WindowInsetsAnimationControlListener listener) {}
        @Override public void setSystemBarsAppearance(int appearance, int mask) {
            mSystemBarsAppearance = (mSystemBarsAppearance & ~mask) | (appearance & mask);
        }
        @Override public int getSystemBarsAppearance() { return mSystemBarsAppearance; }
        @Override public void setSystemBarsBehavior(int behavior) { mSystemBarsBehavior = behavior; }
        @Override public int getSystemBarsBehavior() { return mSystemBarsBehavior; }
        @Override public void addOnControllableInsetsChangedListener(OnControllableInsetsChangedListener listener) {}
        @Override public void removeOnControllableInsetsChangedListener(OnControllableInsetsChangedListener listener) {}
    };

    public void setStatusBarColor(int color) { mStatusBarColor = color; }
    public int getStatusBarColor() { return mStatusBarColor; }
    public void setNavigationBarColor(int color) { mNavBarColor = color; }
    public int getNavigationBarColor() { return mNavBarColor; }
    public void setStatusBarContrastEnforced(boolean ensureContrast) { mStatusBarContrastEnforced = ensureContrast; }
    public boolean isStatusBarContrastEnforced() { return mStatusBarContrastEnforced; }
    public void setNavigationBarContrastEnforced(boolean enforceContrast) { mNavBarContrastEnforced = enforceContrast; }
    public boolean isNavigationBarContrastEnforced() { return mNavBarContrastEnforced; }
    public void setNavigationBarDividerColor(int dividerColor) { mNavBarDividerColor = dividerColor; }
    public int getNavigationBarDividerColor() { return mNavBarDividerColor; }
    public void setDecorFitsSystemWindows(boolean decorFitsSystemWindows) {}
    public WindowInsetsController getInsetsController() { return mInsetsController; }
    public boolean superDispatchKeyEvent(KeyEvent event) { return mDecor.dispatchKeyEvent(event); }
    public boolean superDispatchTouchEvent(MotionEvent event) { return mDecor.dispatchTouchEvent(event); }
    public void invalidatePanelMenu(int featureId) {}
    public void openPanel(int featureId, KeyEvent event) {}
    public void closePanel(int featureId) {}
    public boolean isActive() { return true; }
    public View getCurrentFocus() { return mDecor.findFocus(); }

    private android.transition.Transition mEnterTransition, mExitTransition, mReturnTransition, mReenterTransition;
    public void setEnterTransition(android.transition.Transition t) { mEnterTransition = t; }
    public android.transition.Transition getEnterTransition() { return mEnterTransition; }
    public void setExitTransition(android.transition.Transition t) { mExitTransition = t; }
    public android.transition.Transition getExitTransition() { return mExitTransition; }
    public void setReturnTransition(android.transition.Transition t) { mReturnTransition = t; }
    public android.transition.Transition getReturnTransition() { return mReturnTransition; }
    public void setReenterTransition(android.transition.Transition t) { mReenterTransition = t; }
    public android.transition.Transition getReenterTransition() { return mReenterTransition; }
    public void setSharedElementEnterTransition(android.transition.Transition t) {}
    public void setSharedElementExitTransition(android.transition.Transition t) {}
    public void setAllowEnterTransitionOverlap(boolean allow) {}
    public void setAllowReturnTransitionOverlap(boolean allow) {}
    public void setTransitionBackgroundFadeDuration(long fadeDurationMillis) {}
}
