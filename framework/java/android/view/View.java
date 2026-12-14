package android.view;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcelable;
import android.util.AttributeSet;
import android.util.SparseArray;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class View implements Drawable.Callback, KeyEvent.Callback, android.view.accessibility.AccessibilityEventSource {
    public static final int VISIBLE   = 0x00000000;
    public static final int INVISIBLE = 0x00000004;
    public static final int GONE      = 0x00000008;
    public static final int NO_ID     = -1;
    public static final int LAYOUT_DIRECTION_LTR = 0;
    public static final int LAYOUT_DIRECTION_RTL = 1;
    public static final int IMPORTANT_FOR_ACCESSIBILITY_AUTO = 0;
    public static final int IMPORTANT_FOR_ACCESSIBILITY_YES = 1;
    public static final int IMPORTANT_FOR_ACCESSIBILITY_NO = 2;
    public static final int FOCUS_UP = 33;
    public static final int FOCUS_DOWN = 130;
    public static final int FOCUS_LEFT = 17;
    public static final int FOCUS_RIGHT = 66;
    public static final int FOCUS_FORWARD = 2;
    public static final int FOCUS_BACKWARD = 1;
    public static final int NOT_FOCUSABLE = 0x00000000;
    public static final int FOCUSABLE = 0x00000001;
    public static final int FOCUSABLE_AUTO = 0x00000010;
    public static final int FOCUSABLES_ALL = 0x00000000;
    public static final int FOCUSABLES_TOUCH_MODE = 0x00000001;
    public static final int MEASURED_SIZE_MASK = 0x00ffffff;
    public static final int MEASURED_STATE_MASK = 0xff000000;
    public static final int MEASURED_STATE_TOO_SMALL = 0x01000000;

    protected static final int[] EMPTY_STATE_SET = {};
    protected static final int[] ENABLED_STATE_SET = { 0x0101009e };
    protected static final int[] FOCUSED_STATE_SET = { 0x0101009c };
    protected static final int[] SELECTED_STATE_SET = { 0x010100a1 };
    protected static final int[] PRESSED_STATE_SET = { 0x010100a7 };
    protected static final int[] WINDOW_FOCUSED_STATE_SET = { 0x0101009d };
    protected static final int[] ENABLED_FOCUSED_STATE_SET = { 0x0101009e, 0x0101009c };
    protected static final int[] ENABLED_SELECTED_STATE_SET = { 0x0101009e, 0x010100a1 };
    protected static final int[] ENABLED_WINDOW_FOCUSED_STATE_SET = { 0x0101009e, 0x0101009d };
    protected static final int[] FOCUSED_SELECTED_STATE_SET = { 0x0101009c, 0x010100a1 };
    protected static final int[] FOCUSED_WINDOW_FOCUSED_STATE_SET = { 0x0101009c, 0x0101009d };
    protected static final int[] SELECTED_WINDOW_FOCUSED_STATE_SET = { 0x010100a1, 0x0101009d };
    protected static final int[] ENABLED_FOCUSED_SELECTED_STATE_SET = { 0x0101009e, 0x0101009c, 0x010100a1 };
    protected static final int[] ENABLED_FOCUSED_WINDOW_FOCUSED_STATE_SET = { 0x0101009e, 0x0101009c, 0x0101009d };
    protected static final int[] ENABLED_SELECTED_WINDOW_FOCUSED_STATE_SET = { 0x0101009e, 0x010100a1, 0x0101009d };
    protected static final int[] FOCUSED_SELECTED_WINDOW_FOCUSED_STATE_SET = { 0x0101009c, 0x010100a1, 0x0101009d };
    protected static final int[] ENABLED_FOCUSED_SELECTED_WINDOW_FOCUSED_STATE_SET = { 0x0101009e, 0x0101009c, 0x010100a1, 0x0101009d };
    protected static final int[] PRESSED_ENABLED_STATE_SET = { 0x010100a7, 0x0101009e };
    protected static final int[] PRESSED_FOCUSED_STATE_SET = { 0x010100a7, 0x0101009c };
    protected static final int[] PRESSED_SELECTED_STATE_SET = { 0x010100a7, 0x010100a1 };
    protected static final int[] PRESSED_WINDOW_FOCUSED_STATE_SET = { 0x010100a7, 0x0101009d };
    protected static final int[] PRESSED_ENABLED_FOCUSED_STATE_SET = { 0x010100a7, 0x0101009e, 0x0101009c };
    protected static final int[] PRESSED_ENABLED_SELECTED_STATE_SET = { 0x010100a7, 0x0101009e, 0x010100a1 };
    protected static final int[] PRESSED_ENABLED_WINDOW_FOCUSED_STATE_SET = { 0x010100a7, 0x0101009e, 0x0101009d };
    protected static final int[] PRESSED_FOCUSED_SELECTED_STATE_SET = { 0x010100a7, 0x0101009c, 0x010100a1 };
    protected static final int[] PRESSED_FOCUSED_WINDOW_FOCUSED_STATE_SET = { 0x010100a7, 0x0101009c, 0x0101009d };
    protected static final int[] PRESSED_SELECTED_WINDOW_FOCUSED_STATE_SET = { 0x010100a7, 0x010100a1, 0x0101009d };
    protected static final int[] PRESSED_ENABLED_FOCUSED_SELECTED_STATE_SET = { 0x010100a7, 0x0101009e, 0x0101009c, 0x010100a1 };
    protected static final int[] PRESSED_ENABLED_FOCUSED_WINDOW_FOCUSED_STATE_SET = { 0x010100a7, 0x0101009e, 0x0101009c, 0x0101009d };
    protected static final int[] PRESSED_ENABLED_SELECTED_WINDOW_FOCUSED_STATE_SET = { 0x010100a7, 0x0101009e, 0x010100a1, 0x0101009d };
    protected static final int[] PRESSED_FOCUSED_SELECTED_WINDOW_FOCUSED_STATE_SET = { 0x010100a7, 0x0101009c, 0x010100a1, 0x0101009d };
    protected static final int[] PRESSED_ENABLED_FOCUSED_SELECTED_WINDOW_FOCUSED_STATE_SET = { 0x010100a7, 0x0101009e, 0x0101009c, 0x010100a1, 0x0101009d };

    public static final android.util.Property<View, Float> ALPHA =
        new android.util.FloatProperty<View>("alpha") {
            @Override public void setValue(View v, float value) { v.setAlpha(value); }
            @Override public Float get(View v) { return v.getAlpha(); }
        };
    public static final android.util.Property<View, Float> TRANSLATION_X =
        new android.util.FloatProperty<View>("translationX") {
            @Override public void setValue(View v, float value) { v.setTranslationX(value); }
            @Override public Float get(View v) { return v.getTranslationX(); }
        };
    public static final android.util.Property<View, Float> TRANSLATION_Y =
        new android.util.FloatProperty<View>("translationY") {
            @Override public void setValue(View v, float value) { v.setTranslationY(value); }
            @Override public Float get(View v) { return v.getTranslationY(); }
        };
    public static final android.util.Property<View, Float> TRANSLATION_Z =
        new android.util.FloatProperty<View>("translationZ") {
            @Override public void setValue(View v, float value) { v.setTranslationZ(value); }
            @Override public Float get(View v) { return v.getTranslationZ(); }
        };
    public static final android.util.Property<View, Float> X =
        new android.util.FloatProperty<View>("x") {
            @Override public void setValue(View v, float value) { v.setX(value); }
            @Override public Float get(View v) { return v.getX(); }
        };
    public static final android.util.Property<View, Float> Y =
        new android.util.FloatProperty<View>("y") {
            @Override public void setValue(View v, float value) { v.setY(value); }
            @Override public Float get(View v) { return v.getY(); }
        };
    public static final android.util.Property<View, Float> Z =
        new android.util.FloatProperty<View>("z") {
            @Override public void setValue(View v, float value) { v.setZ(value); }
            @Override public Float get(View v) { return v.getZ(); }
        };
    public static final android.util.Property<View, Float> ROTATION =
        new android.util.FloatProperty<View>("rotation") {
            @Override public void setValue(View v, float value) { v.setRotation(value); }
            @Override public Float get(View v) { return v.getRotation(); }
        };
    public static final android.util.Property<View, Float> ROTATION_X =
        new android.util.FloatProperty<View>("rotationX") {
            @Override public void setValue(View v, float value) { v.setRotationX(value); }
            @Override public Float get(View v) { return v.getRotationX(); }
        };
    public static final android.util.Property<View, Float> ROTATION_Y =
        new android.util.FloatProperty<View>("rotationY") {
            @Override public void setValue(View v, float value) { v.setRotationY(value); }
            @Override public Float get(View v) { return v.getRotationY(); }
        };
    public static final android.util.Property<View, Float> SCALE_X =
        new android.util.FloatProperty<View>("scaleX") {
            @Override public void setValue(View v, float value) { v.setScaleX(value); }
            @Override public Float get(View v) { return v.getScaleX(); }
        };
    public static final android.util.Property<View, Float> SCALE_Y =
        new android.util.FloatProperty<View>("scaleY") {
            @Override public void setValue(View v, float value) { v.setScaleY(value); }
            @Override public Float get(View v) { return v.getScaleY(); }
        };

    public interface OnClickListener { void onClick(View v); }
    public interface OnLongClickListener { boolean onLongClick(View v); }
    public interface OnTouchListener { boolean onTouch(View v, MotionEvent event); }
    public interface OnKeyListener { boolean onKey(View v, int keyCode, KeyEvent event); }
    public interface OnFocusChangeListener { void onFocusChange(View v, boolean hasFocus); }
    public interface OnCreateContextMenuListener {
        void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo menuInfo);
    }
    public void setOnCreateContextMenuListener(OnCreateContextMenuListener l) {}
    public interface OnLayoutChangeListener {
        void onLayoutChange(View v, int left, int top, int right, int bottom,
                            int oldLeft, int oldTop, int oldRight, int oldBottom);
    }
    public interface OnAttachStateChangeListener {
        void onViewAttachedToWindow(View v);
        void onViewDetachedFromWindow(View v);
    }
    public interface OnDragListener { boolean onDrag(View v, DragEvent event); }
    public interface OnHoverListener { boolean onHover(View v, MotionEvent event); }
    public interface OnGenericMotionListener { boolean onGenericMotion(View v, MotionEvent event); }
    public interface OnScrollChangeListener {
        void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX, int oldScrollY);
    }
    public interface OnContextClickListener { boolean onContextClick(View v); }
    public interface OnSystemUiVisibilityChangeListener { void onSystemUiVisibilityChange(int visibility); }
    public interface OnCapturedPointerListener { boolean onCapturedPointer(View view, MotionEvent event); }

    public static class MeasureSpec {
        public static final int UNSPECIFIED = 0 << 30;
        public static final int EXACTLY     = 1 << 30;
        public static final int AT_MOST     = 2 << 30;
        private static final int MODE_MASK  = 0x3 << 30;

        public static int makeMeasureSpec(int size, int mode) {
            return (Math.max(0, size) & ~MODE_MASK) | (mode & MODE_MASK);
        }
        public static int getMode(int spec) { return spec & MODE_MASK; }
        public static int getSize(int spec) { return spec & ~MODE_MASK; }
    }

    private static int sNextGeneratedId = 0x00010000;

    protected Context mContext;
    protected ViewGroup mParent;
    protected ViewGroup.LayoutParams mLayoutParams;
    protected int mId = NO_ID;
    protected Object mTag;
    private Map<Integer, Object> mKeyedTags;
    protected int mVisibility = VISIBLE;
    protected boolean mEnabled = true;
    protected boolean mClickable = false;
    protected boolean mLongClickable = false;
    protected boolean mFocusable = false;
    protected boolean mPressed = false;
    protected boolean mFocused = false;
    protected boolean mSelected = false;
    protected boolean mActivated = false;
    protected boolean mLaidOut = false;
    protected boolean mLayoutRequested = true;
    private volatile boolean mDirty = true;
    protected boolean mWillNotDraw = false;
    protected boolean mNestedScrollingEnabled = false;
    private boolean mSaveEnabled = true;
    private boolean mSaveFromParentEnabled = true;
    private boolean mDuplicateParentState = false;
    protected int mLayoutDirection = LAYOUT_DIRECTION_LTR;
    protected int mSystemUiVisibility = 0;
    protected int mImportantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO;
    protected float mAlpha = 1.0f;
    protected float mTranslationX, mTranslationY, mTranslationZ;
    protected float mScaleX = 1.0f, mScaleY = 1.0f;
    protected float mRotation = 0f, mElevation = 0f;
    protected CharSequence mContentDescription;
    protected Drawable mBackground;
    protected ColorStateList mBackgroundTintList;
    protected PorterDuff.Mode mBackgroundTintMode;
    protected int mLeft, mTop, mRight, mBottom;
    protected int mScrollX, mScrollY;
    protected int mMeasuredWidth, mMeasuredHeight;
    protected int mPadLeft, mPadTop, mPadRight, mPadBottom;
    protected int mMinWidth, mMinHeight;
    protected OnClickListener mOnClickListener;
    protected OnLongClickListener mOnLongClickListener;
    protected OnTouchListener mOnTouchListener;
    protected OnKeyListener mOnKeyListener;
    protected OnFocusChangeListener mOnFocusChangeListener;
    private List<OnLayoutChangeListener> mLayoutChangeListeners;
    private List<OnAttachStateChangeListener> mAttachListeners;

    public View(Context context) { mContext = context; }
    public View(Context context, AttributeSet attrs) { mContext = context; }
    public View(Context context, AttributeSet attrs, int defStyle) { mContext = context; }
    public View(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) { mContext = context; }

    public static int generateViewId() { return ++sNextGeneratedId; }
    public static int combineMeasuredStates(int curState, int newState) { return curState | newState; }
    public static int resolveSizeAndState(int size, int measureSpec, int childMeasuredState) {
        return resolveSize(size, measureSpec) | (childMeasuredState & MEASURED_STATE_MASK);
    }
    public static int getDefaultSize(int size, int measureSpec) {
        int specMode = MeasureSpec.getMode(measureSpec);
        int specSize = MeasureSpec.getSize(measureSpec);
        if (specMode == MeasureSpec.AT_MOST || specMode == MeasureSpec.EXACTLY) return specSize;
        return size;
    }
    protected static int[] mergeDrawableStates(int[] baseState, int[] additionalState) {
        if (baseState == null) return additionalState != null ? additionalState : EMPTY_STATE_SET;
        if (additionalState == null) return baseState;
        int i = baseState.length - 1;
        while (i >= 0 && baseState[i] == 0) i--;
        System.arraycopy(additionalState, 0, baseState, i + 1, Math.min(additionalState.length, baseState.length - (i + 1)));
        return baseState;
    }

    public Context getContext() { return mContext; }
    public Resources getResources() {
        return mContext != null ? mContext.getResources() : Resources.getSystem();
    }
    public final ViewParent getParent() { return mParent; }
    public final ViewParent getParentForAccessibility() { return mParent; }
    public View getRootView() {
        View cur = this;
        while (cur.mParent != null) cur = cur.mParent;
        return cur;
    }
    public Handler getHandler() { return new Handler(Looper.getMainLooper()); }
    private static final IBinder sWindowToken = new android.os.Binder();
    public IBinder getWindowToken() { return sWindowToken; }
    public IBinder getApplicationWindowToken() { return sWindowToken; }
    public WindowId getWindowId() { return null; }
    public int getWindowVisibility() { return mVisibility; }
    boolean mAttachedToWindow;
    public boolean isAttachedToWindow() { return mAttachedToWindow || mParent != null; }
    private boolean mHasWindowFocus = true;
    public boolean hasWindowFocus() { return mHasWindowFocus; }
    public boolean isHardwareAccelerated() { return false; }
    public boolean isLaidOut() { return mLaidOut; }
    public boolean isLayoutRequested() { return mLayoutRequested; }
    public boolean isShown() { return mVisibility == VISIBLE; }
    public boolean isInEditMode() { return false; }
    public void setSaveEnabled(boolean enabled) { mSaveEnabled = enabled; }
    public boolean isSaveEnabled() { return mSaveEnabled; }
    public void setSaveFromParentEnabled(boolean enabled) { mSaveFromParentEnabled = enabled; }
    public boolean isSaveFromParentEnabled() { return mSaveFromParentEnabled; }
    public void setDuplicateParentStateEnabled(boolean enabled) { mDuplicateParentState = enabled; }
    public boolean isDuplicateParentStateEnabled() { return mDuplicateParentState; }
    public void setHapticFeedbackEnabled(boolean hapticFeedbackEnabled) {}
    public boolean isHapticFeedbackEnabled() { return false; }
    public void setSoundEffectsEnabled(boolean soundEffectsEnabled) {}
    public boolean isSoundEffectsEnabled() { return false; }
    public void playSoundEffect(int soundConstant) {}
    public boolean performHapticFeedback(int feedbackConstant) { return false; }
    public boolean performHapticFeedback(int feedbackConstant, int flags) { return false; }
    public void announceForAccessibility(CharSequence text) {}
    public void sendAccessibilityEventUnchecked(android.view.accessibility.AccessibilityEvent event) {}
    public boolean performLongClick() {
        return mOnLongClickListener != null && mEnabled && mOnLongClickListener.onLongClick(this);
    }
    public boolean performLongClick(float x, float y) { return performLongClick(); }
    public boolean performContextClick() { return false; }
    public boolean performContextClick(float x, float y) { return false; }
    public boolean showContextMenu() { return false; }
    public boolean showContextMenu(float x, float y) { return false; }
    public void cancelLongPress() {}
    public boolean dispatchGenericMotionEvent(MotionEvent event) { return onGenericMotionEvent(event); }
    private boolean mKeepScreenOn = false;
    public void setKeepScreenOn(boolean keepScreenOn) { mKeepScreenOn = keepScreenOn; }
    public boolean getKeepScreenOn() { return mKeepScreenOn; }
    public boolean canResolveLayoutDirection() { return true; }
    public boolean isLayoutDirectionResolved() { return true; }
    public boolean canResolveTextDirection() { return true; }
    public boolean isTextDirectionResolved() { return true; }
    public int getTextDirection() { return 0; }
    public boolean canResolveTextAlignment() { return true; }
    public boolean isTextAlignmentResolved() { return true; }
    public int getTextAlignment() { return 0; }
    protected int[] onCreateDrawableState(int extraSpace) {
        int[] tmp = new int[6 + Math.max(0, extraSpace)];
        int n = 0;
        if (mEnabled) tmp[n++] = 0x0101009e;      // state_enabled
        if (mAttachedToWindow) tmp[n++] = 0x0101009d; // state_window_focused
        if (mFocused) tmp[n++] = 0x0101009c;      // state_focused
        if (mSelected) tmp[n++] = 0x010100a1;     // state_selected
        if (mPressed) tmp[n++] = 0x010100a7;      // state_pressed
        if (mActivated) tmp[n++] = 0x010102fe;    // state_activated
        int[] out = new int[n + Math.max(0, extraSpace)];
        System.arraycopy(tmp, 0, out, 0, n);
        return out;
    }

    public int getId() { return mId; }
    public void setId(int id) { mId = id; }
    public Object getTag() { return mTag; }
    public void setTag(Object tag) { mTag = tag; }
    public Object getTag(int key) { return mKeyedTags != null ? mKeyedTags.get(key) : null; }
    public void setTag(int key, Object tag) {
        if (mKeyedTags == null) mKeyedTags = new HashMap<>();
        mKeyedTags.put(key, tag);
    }
    public CharSequence getContentDescription() { return mContentDescription; }
    public void setContentDescription(CharSequence contentDescription) { mContentDescription = contentDescription; }

    public int getVisibility() { return mVisibility; }
    public void setVisibility(int v) {
        if (mVisibility != v) {
            mVisibility = v;
            requestLayout();
        }
    }
    public boolean isEnabled() { return mEnabled; }
    public void setEnabled(boolean e) {
        if (mEnabled != e) {
            mEnabled = e;
            refreshDrawableState();
        }
    }
    public boolean isClickable() { return mClickable; }
    public void setClickable(boolean c) { mClickable = c; }
    public boolean isLongClickable() { return mLongClickable; }
    public void setLongClickable(boolean lc) { mLongClickable = lc; }
    private int mFocusableMode = FOCUSABLE_AUTO;
    private boolean mFocusableInTouchMode = false;
    private boolean mKeyboardNavigationCluster = false;
    private boolean mForceDarkAllowed = true;
    private boolean mPreferKeepClear = false;
    private List<Rect> mSystemGestureExclusionRects = java.util.Collections.emptyList();
    private List<Rect> mPreferKeepClearRects = java.util.Collections.emptyList();
    private int mImportantForContentCapture = 0;
    private android.view.contentcapture.ContentCaptureSession mContentCaptureSession;

    public final boolean isFocusable() { return mFocusable || mFocusableMode == FOCUSABLE; }
    public int getFocusable() { return mFocusableMode; }
    public void setFocusable(boolean f) {
        mFocusable = f;
        mFocusableMode = f ? FOCUSABLE : NOT_FOCUSABLE;
    }
    public void setFocusable(int focusable) {
        mFocusableMode = focusable;
        mFocusable = (focusable == FOCUSABLE);
    }
    public void setFocusableInTouchMode(boolean f) {
        mFocusableInTouchMode = f;
        if (f) setFocusable(true);
    }
    public final boolean isFocusableInTouchMode() { return mFocusableInTouchMode; }
    public boolean hasFocusable() { return mVisibility == VISIBLE && isFocusable(); }
    public boolean hasExplicitFocusable() { return mVisibility == VISIBLE && mFocusableMode == FOCUSABLE; }
    public final boolean isKeyboardNavigationCluster() { return mKeyboardNavigationCluster; }
    public void setKeyboardNavigationCluster(boolean isCluster) { mKeyboardNavigationCluster = isCluster; }
    public boolean restoreDefaultFocus() { return requestFocus(); }
    public boolean isForceDarkAllowed() { return mForceDarkAllowed; }
    public void setForceDarkAllowed(boolean allow) { mForceDarkAllowed = allow; }
    public void setSystemGestureExclusionRects(List<Rect> rects) {
        mSystemGestureExclusionRects = rects != null ? new ArrayList<>(rects) : java.util.Collections.<Rect>emptyList();
    }
    public List<Rect> getSystemGestureExclusionRects() { return mSystemGestureExclusionRects; }
    public final void setPreferKeepClear(boolean preferKeepClear) { mPreferKeepClear = preferKeepClear; }
    public final boolean isPreferKeepClear() { return mPreferKeepClear; }
    public final void setPreferKeepClearRects(List<Rect> rects) {
        mPreferKeepClearRects = rects != null ? new ArrayList<>(rects) : java.util.Collections.<Rect>emptyList();
    }
    public final List<Rect> getPreferKeepClearRects() { return mPreferKeepClearRects; }
    public int getImportantForContentCapture() { return mImportantForContentCapture; }
    public void setImportantForContentCapture(int mode) { mImportantForContentCapture = mode; }
    public final boolean isImportantForContentCapture() { return mImportantForContentCapture != 2 && mImportantForContentCapture != 8; }
    public void setContentCaptureSession(android.view.contentcapture.ContentCaptureSession session) {
        mContentCaptureSession = session;
    }
    public final android.view.contentcapture.ContentCaptureSession getContentCaptureSession() {
        return mContentCaptureSession;
    }
    public void setRenderEffect(android.graphics.RenderEffect renderEffect) {}
    public boolean isPressed() { return mPressed; }
    public void setPressed(boolean p) {
        if (mPressed != p) {
            mPressed = p;
            refreshDrawableState();
        }
    }
    private boolean mHovered = false;
    public boolean isHovered() { return mHovered; }
    public void setHovered(boolean hovered) {
        if (mHovered != hovered) {
            mHovered = hovered;
            onHoverChanged(hovered);
        }
    }
    public void onHoverChanged(boolean hovered) {}
    public boolean isInTouchMode() { return true; }
    public boolean isDirty() { return mDirty; }
    public boolean isTemporaryDetached() { return false; }
    public boolean isOpaque() { return false; }
    public boolean isInLayout() { return false; }
    public boolean isLayoutDirectionInherited() { return true; }
    private TouchDelegate mTouchDelegate;
    public void setTouchDelegate(TouchDelegate delegate) { mTouchDelegate = delegate; }
    public TouchDelegate getTouchDelegate() { return mTouchDelegate; }
    private android.view.translation.ViewTranslationCallback mViewTranslationCallback;
    public void setViewTranslationCallback(android.view.translation.ViewTranslationCallback callback) {
        mViewTranslationCallback = callback;
    }
    public void clearViewTranslationCallback() { mViewTranslationCallback = null; }
    public android.view.translation.ViewTranslationResponse getViewTranslationResponse() { return null; }
    public void onCreateViewTranslationRequest(int[] supportedFormats,
            java.util.function.Consumer<android.view.translation.ViewTranslationRequest> requestsCollector) {}
    public void onViewTranslationResponse(android.view.translation.ViewTranslationResponse response) {}
    public void dispatchCreateViewTranslationRequest(java.util.Map<android.view.autofill.AutofillId, long[]> viewIds,
            int[] supportedFormats, android.view.translation.TranslationCapability capability,
            java.util.List<android.view.translation.ViewTranslationRequest> requests) {}
    private android.view.ScrollCaptureCallback mScrollCaptureCallback;
    private int mScrollCaptureHint = 0;
    public void setScrollCaptureCallback(android.view.ScrollCaptureCallback callback) {
        mScrollCaptureCallback = callback;
    }
    public void setScrollCaptureHint(int hint) { mScrollCaptureHint = hint; }
    public int getScrollCaptureHint() { return mScrollCaptureHint; }
    private String[] mReceiveContentMimeTypes;
    private OnReceiveContentListener mOnReceiveContentListener;
    public void setOnReceiveContentListener(String[] mimeTypes, OnReceiveContentListener listener) {
        if (listener == null || mimeTypes == null || mimeTypes.length == 0) {
            mReceiveContentMimeTypes = null;
            mOnReceiveContentListener = null;
        } else {
            mReceiveContentMimeTypes = mimeTypes.clone();
            mOnReceiveContentListener = listener;
        }
    }
    public String[] getReceiveContentMimeTypes() {
        return mReceiveContentMimeTypes != null ? mReceiveContentMimeTypes.clone() : null;
    }
    public ContentInfo performReceiveContent(ContentInfo payload) {
        if (mOnReceiveContentListener != null) {
            return mOnReceiveContentListener.onReceiveContent(this, payload);
        }
        return onReceiveContent(payload);
    }
    public ContentInfo onReceiveContent(ContentInfo payload) { return payload; }
    public boolean onCheckIsTextEditor() { return false; }
    public android.view.inputmethod.InputConnection onCreateInputConnection(android.view.inputmethod.EditorInfo outAttrs) {
        return null;
    }
    public void dispatchProvideStructure(ViewStructure structure) { onProvideStructure(structure); }
    public void onProvideStructure(ViewStructure structure) {}
    public void onProvideVirtualStructure(ViewStructure structure) {}
    public void dispatchProvideAutofillStructure(ViewStructure structure, int flags) {
        onProvideAutofillStructure(structure, flags);
    }
    public void onProvideAutofillStructure(ViewStructure structure, int flags) {}
    public void onProvideAutofillVirtualStructure(ViewStructure structure, int flags) {}
    public boolean isSelected() { return mSelected; }
    public void setSelected(boolean s) {
        if (mSelected != s) {
            mSelected = s;
            refreshDrawableState();
        }
    }
    public boolean isActivated() { return mActivated; }
    public void setActivated(boolean a) {
        if (mActivated != a) {
            mActivated = a;
            refreshDrawableState();
        }
    }
    public boolean isFocused() { return mFocused; }
    public boolean hasFocus() { return mFocused; }
    public View findFocus() { return mFocused ? this : null; }
    public void setFocused(boolean f) {
        if (mFocused != f) {
            mFocused = f;
            refreshDrawableState();
        }
    }
    public boolean requestFocus() { mFocused = true; return true; }
    public boolean requestFocus(int direction) { mFocused = true; return true; }
    public boolean requestFocus(int direction, Rect previouslyFocusedRect) { mFocused = true; return true; }
    public void clearFocus() { mFocused = false; }

    public float getAlpha() { return mAlpha; }
    public void setAlpha(float alpha) { if (mAlpha != alpha) { mAlpha = alpha; invalidate(); } }
    public float getTranslationX() { return mTranslationX; }
    public void setTranslationX(float tx) { if (mTranslationX != tx) { mTranslationX = tx; invalidate(); } }
    public float getTranslationY() { return mTranslationY; }
    public void setTranslationY(float ty) { if (mTranslationY != ty) { mTranslationY = ty; invalidate(); } }
    public float getTranslationZ() { return mTranslationZ; }
    public void setTranslationZ(float tz) { if (mTranslationZ != tz) { mTranslationZ = tz; invalidate(); } }
    public float getScaleX() { return mScaleX; }
    public void setScaleX(float sx) { if (mScaleX != sx) { mScaleX = sx; invalidate(); } }
    public float getScaleY() { return mScaleY; }
    public void setScaleY(float sy) { if (mScaleY != sy) { mScaleY = sy; invalidate(); } }
    public float getRotation() { return mRotation; }
    public void setRotation(float r) { if (mRotation != r) { mRotation = r; invalidate(); } }
    private float mRotationX, mRotationY, mPivotX, mPivotY;
    public float getRotationX() { return mRotationX; }
    public void setRotationX(float rx) { if (mRotationX != rx) { mRotationX = rx; invalidate(); } }
    public float getRotationY() { return mRotationY; }
    public void setRotationY(float ry) { if (mRotationY != ry) { mRotationY = ry; invalidate(); } }
    public float getPivotX() { return mPivotExplicitlySet ? mPivotX : getWidth() * 0.5f; }
    public void setPivotX(float pivotX) { mPivotX = pivotX; mPivotExplicitlySet = true; }
    public float getPivotY() { return mPivotExplicitlySet ? mPivotY : getHeight() * 0.5f; }
    public void setPivotY(float pivotY) { mPivotY = pivotY; mPivotExplicitlySet = true; }
    public float getX() { return mLeft + mTranslationX; }
    public void setX(float x) { setTranslationX(x - mLeft); }
    public float getY() { return mTop + mTranslationY; }
    public void setY(float y) { setTranslationY(y - mTop); }
    public ViewPropertyAnimator animate() { return new ViewPropertyAnimator(this); }
    public float getElevation() { return mElevation; }
    public void setElevation(float e) { if (mElevation != e) { mElevation = e; invalidate(); } }
    public void setZ(float z) { setTranslationZ(z - mElevation); }
    public float getZ() { return mElevation + mTranslationZ; }
    public static final int OVER_SCROLL_ALWAYS = 0;
    public static final int OVER_SCROLL_IF_CONTENT_SCROLLS = 1;
    public static final int OVER_SCROLL_NEVER = 2;

    public static final int SCROLL_INDICATOR_TOP = 0x1;
    public static final int SCROLL_INDICATOR_BOTTOM = 0x2;
    public static final int SCROLL_INDICATOR_LEFT = 0x4;
    public static final int SCROLL_INDICATOR_RIGHT = 0x8;
    public static final int SCROLL_INDICATOR_START = 0x10;
    public static final int SCROLL_INDICATOR_END = 0x20;

    public static final int SCROLLBARS_INSIDE_OVERLAY = 0x00000000;
    public static final int SCROLLBARS_INSIDE_INSET = 0x01000000;
    public static final int SCROLLBARS_OUTSIDE_OVERLAY = 0x02000000;
    public static final int SCROLLBARS_OUTSIDE_INSET = 0x03000000;

    private boolean mHorizontalScrollBarEnabled = false;
    private boolean mVerticalScrollBarEnabled = false;
    private int mOverScrollMode = OVER_SCROLL_ALWAYS;
    private int mScrollIndicators = 0;
    private int mScrollBarStyle = SCROLLBARS_INSIDE_OVERLAY;

    public void setScrollBarStyle(int style) { mScrollBarStyle = style; }
    public int getScrollBarStyle() { return mScrollBarStyle; }

    public void setScrollIndicators(int indicators) {
        setScrollIndicators(indicators, SCROLL_INDICATOR_TOP | SCROLL_INDICATOR_BOTTOM
                | SCROLL_INDICATOR_LEFT | SCROLL_INDICATOR_RIGHT
                | SCROLL_INDICATOR_START | SCROLL_INDICATOR_END);
    }

    public void setScrollIndicators(int indicators, int mask) {
        mScrollIndicators = (mScrollIndicators & ~mask) | (indicators & mask);
    }

    public int getScrollIndicators() {
        return mScrollIndicators;
    }

    public int getScrollX() { return mScrollX; }
    public int getScrollY() { return mScrollY; }
    public void scrollTo(int x, int y) { if (mScrollX != x || mScrollY != y) { mScrollX = x; mScrollY = y; invalidate(); } }
    public void scrollBy(int x, int y) { if (x != 0 || y != 0) { mScrollX += x; mScrollY += y; markDirtyForFrame(); } }
    public void computeScroll() {}
    public static final int SCROLLBAR_POSITION_DEFAULT = 0;
    public static final int SCROLLBAR_POSITION_LEFT = 1;
    public static final int SCROLLBAR_POSITION_RIGHT = 2;

    private boolean mScrollbarFadingEnabled = true;
    private int mScrollBarFadeDuration = 250;
    private int mScrollBarDefaultDelayBeforeFade = 300;
    private int mScrollBarSize = 4;
    private int mVerticalScrollbarPosition = SCROLLBAR_POSITION_DEFAULT;
    private boolean mHorizontalFadingEdgeEnabled = false;
    private boolean mVerticalFadingEdgeEnabled = false;
    private int mFadingEdgeLength = 0;
    private Drawable mVerticalScrollbarThumbDrawable;
    private Drawable mVerticalScrollbarTrackDrawable;
    private Drawable mHorizontalScrollbarThumbDrawable;
    private Drawable mHorizontalScrollbarTrackDrawable;

    public boolean canScrollHorizontally(int direction) { return false; }
    public boolean canScrollVertically(int direction) { return false; }
    public void setHorizontalScrollBarEnabled(boolean horizontalScrollBarEnabled) { mHorizontalScrollBarEnabled = horizontalScrollBarEnabled; }
    public boolean isHorizontalScrollBarEnabled() { return mHorizontalScrollBarEnabled; }
    public void setVerticalScrollBarEnabled(boolean verticalScrollBarEnabled) { mVerticalScrollBarEnabled = verticalScrollBarEnabled; }
    public boolean isVerticalScrollBarEnabled() { return mVerticalScrollBarEnabled; }
    public void setScrollbarFadingEnabled(boolean fadeScrollbars) { mScrollbarFadingEnabled = fadeScrollbars; }
    public boolean isScrollbarFadingEnabled() { return mScrollbarFadingEnabled; }
    public int getScrollBarFadeDuration() { return mScrollBarFadeDuration; }
    public void setScrollBarFadeDuration(int scrollBarFadeDuration) { mScrollBarFadeDuration = scrollBarFadeDuration; }
    public int getScrollBarDefaultDelayBeforeFade() { return mScrollBarDefaultDelayBeforeFade; }
    public void setScrollBarDefaultDelayBeforeFade(int scrollBarDefaultDelayBeforeFade) { mScrollBarDefaultDelayBeforeFade = scrollBarDefaultDelayBeforeFade; }
    public int getScrollBarSize() { return mScrollBarSize; }
    public void setScrollBarSize(int scrollBarSize) { mScrollBarSize = scrollBarSize; }
    public int getVerticalScrollbarWidth() { return mScrollBarSize; }
    protected int getHorizontalScrollbarHeight() { return mScrollBarSize; }
    public void setVerticalScrollbarPosition(int position) { mVerticalScrollbarPosition = position; }
    public int getVerticalScrollbarPosition() { return mVerticalScrollbarPosition; }
    public void setVerticalScrollbarThumbDrawable(Drawable drawable) { mVerticalScrollbarThumbDrawable = drawable; }
    public void setVerticalScrollbarTrackDrawable(Drawable drawable) { mVerticalScrollbarTrackDrawable = drawable; }
    public void setHorizontalScrollbarThumbDrawable(Drawable drawable) { mHorizontalScrollbarThumbDrawable = drawable; }
    public void setHorizontalScrollbarTrackDrawable(Drawable drawable) { mHorizontalScrollbarTrackDrawable = drawable; }
    public Drawable getVerticalScrollbarThumbDrawable() { return mVerticalScrollbarThumbDrawable; }
    public Drawable getVerticalScrollbarTrackDrawable() { return mVerticalScrollbarTrackDrawable; }
    public Drawable getHorizontalScrollbarThumbDrawable() { return mHorizontalScrollbarThumbDrawable; }
    public Drawable getHorizontalScrollbarTrackDrawable() { return mHorizontalScrollbarTrackDrawable; }
    public int getOverScrollMode() { return mOverScrollMode; }
    public void setOverScrollMode(int overScrollMode) { mOverScrollMode = overScrollMode; }
    public void setFadingEdgeLength(int length) { mFadingEdgeLength = length; }
    public void setHorizontalFadingEdgeEnabled(boolean horizontalFadingEdgeEnabled) { mHorizontalFadingEdgeEnabled = horizontalFadingEdgeEnabled; }
    public boolean isHorizontalFadingEdgeEnabled() { return mHorizontalFadingEdgeEnabled; }
    public void setVerticalFadingEdgeEnabled(boolean verticalFadingEdgeEnabled) { mVerticalFadingEdgeEnabled = verticalFadingEdgeEnabled; }
    public boolean isVerticalFadingEdgeEnabled() { return mVerticalFadingEdgeEnabled; }
    public int getHorizontalFadingEdgeLength() { return mHorizontalFadingEdgeEnabled ? mFadingEdgeLength : 0; }
    public int getVerticalFadingEdgeLength() { return mVerticalFadingEdgeEnabled ? mFadingEdgeLength : 0; }
    protected float getTopFadingEdgeStrength() { return 0f; }
    protected float getBottomFadingEdgeStrength() { return 0f; }
    protected float getLeftFadingEdgeStrength() { return 0f; }
    protected float getRightFadingEdgeStrength() { return 0f; }
    protected boolean awakenScrollBars() { return false; }
    protected boolean awakenScrollBars(int startDelay) { return false; }
    protected boolean awakenScrollBars(int startDelay, boolean invalidate) { return false; }
    protected final void onDrawScrollBars(Canvas canvas) {}

    public int getLayoutDirection() { return mLayoutDirection; }
    public void setLayoutDirection(int dir) { mLayoutDirection = dir; }
    public int getSystemUiVisibility() { return mSystemUiVisibility; }
    public void setSystemUiVisibility(int visibility) { mSystemUiVisibility = visibility; }
    public int getImportantForAccessibility() { return mImportantForAccessibility; }
    public void setImportantForAccessibility(int mode) { mImportantForAccessibility = mode; }
    public void setAccessibilityLiveRegion(int mode) {}
    public void sendAccessibilityEvent(int eventType) {}
    public void setWillNotDraw(boolean willNotDraw) { mWillNotDraw = willNotDraw; }
    public boolean willNotDraw() { return mWillNotDraw; }
    public boolean isNestedScrollingEnabled() { return mNestedScrollingEnabled; }
    public void setNestedScrollingEnabled(boolean enabled) { mNestedScrollingEnabled = enabled; }
    public void stopNestedScroll() {}
    public boolean hasOverlappingRendering() { return true; }
    public void setFitsSystemWindows(boolean fitSystemWindows) {}
    public boolean getFitsSystemWindows() { return false; }
    public void requestApplyInsets() {}
    public void clearAnimation() {}
    private Rect mClipBounds;
    public void setClipBounds(Rect clipBounds) {
        mClipBounds = (clipBounds != null) ? new Rect(clipBounds) : null;
    }
    public Rect getClipBounds() {
        return (mClipBounds != null) ? new Rect(mClipBounds) : null;
    }
    public boolean getClipBounds(Rect outRect) {
        if (mClipBounds == null) return false;
        if (outRect != null) outRect.set(mClipBounds);
        return true;
    }

    public interface OnApplyWindowInsetsListener {
        WindowInsets onApplyWindowInsets(View v, WindowInsets insets);
    }

    private OnApplyWindowInsetsListener mOnApplyWindowInsetsListener;
    private String mTransitionName;
    private CharSequence mTooltipText;
    private android.animation.StateListAnimator mStateListAnimator;

    public void setOnApplyWindowInsetsListener(OnApplyWindowInsetsListener listener) {
        mOnApplyWindowInsetsListener = listener;
    }
    public WindowInsets onApplyWindowInsets(WindowInsets insets) { return insets; }
    public WindowInsets dispatchApplyWindowInsets(WindowInsets insets) {
        if (mOnApplyWindowInsetsListener != null && insets != null) {
            return mOnApplyWindowInsetsListener.onApplyWindowInsets(this, insets);
        }
        return onApplyWindowInsets(insets);
    }
    public WindowInsets getRootWindowInsets() { return null; }
    public WindowInsets computeSystemWindowInsets(WindowInsets in, Rect outLocalInsets) {
        if (outLocalInsets != null) outLocalInsets.setEmpty();
        return in;
    }
    public int getWindowSystemUiVisibility() { return mSystemUiVisibility; }
    public Display getDisplay() { return new Display(); }
    public String getTransitionName() { return mTransitionName; }
    public void setTransitionName(String transitionName) { mTransitionName = transitionName; }
    public void setTooltipText(CharSequence tooltipText) { mTooltipText = tooltipText; }
    public CharSequence getTooltipText() { return mTooltipText; }
    public void setStateListAnimator(android.animation.StateListAnimator sla) { mStateListAnimator = sla; }
    public android.animation.StateListAnimator getStateListAnimator() { return mStateListAnimator; }
    public static class AccessibilityDelegate {
        public void sendAccessibilityEvent(View host, int eventType) {}
        public boolean performAccessibilityAction(View host, int action, android.os.Bundle args) { return false; }
        public void sendAccessibilityEventUnchecked(View host, android.view.accessibility.AccessibilityEvent event) {}
        public boolean dispatchPopulateAccessibilityEvent(View host, android.view.accessibility.AccessibilityEvent event) { return false; }
        public void onPopulateAccessibilityEvent(View host, android.view.accessibility.AccessibilityEvent event) {}
        public void onInitializeAccessibilityEvent(View host, android.view.accessibility.AccessibilityEvent event) {}
        public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {}
        public void addExtraDataToAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info,
                String extraDataKey, android.os.Bundle arguments) {}
        public boolean onRequestSendAccessibilityEvent(ViewGroup host, View child,
                android.view.accessibility.AccessibilityEvent event) { return true; }
        public android.view.accessibility.AccessibilityNodeProvider getAccessibilityNodeProvider(View host) { return null; }
    }

    private AccessibilityDelegate mAccessibilityDelegate;
    private Drawable mForeground;
    private int mImportantForAutofill = 0;
    private String[] mAutofillHints;

    public void setAutofillHints(String... autofillHints) {
        mAutofillHints = autofillHints != null ? autofillHints.clone() : null;
    }
    public void setImportantForAutofill(int mode) { mImportantForAutofill = mode; }
    public int getImportantForAutofill() { return mImportantForAutofill; }
    public void setAccessibilityDelegate(AccessibilityDelegate delegate) { mAccessibilityDelegate = delegate; }
    public AccessibilityDelegate getAccessibilityDelegate() { return mAccessibilityDelegate; }
    public android.window.OnBackInvokedDispatcher findOnBackInvokedDispatcher() {
        Context c = mContext;
        while (c instanceof android.content.ContextWrapper) {
            if (c instanceof android.app.Activity) {
                return ((android.app.Activity) c).getOnBackInvokedDispatcher();
            }
            c = ((android.content.ContextWrapper) c).getBaseContext();
        }
        return new android.window.OnBackInvokedDispatcher() {
            @Override public void registerOnBackInvokedCallback(int priority, android.window.OnBackInvokedCallback callback) {}
            @Override public void unregisterOnBackInvokedCallback(android.window.OnBackInvokedCallback callback) {}
        };
    }
    public void setForeground(Drawable foreground) { mForeground = foreground; }
    public Drawable getForeground() { return mForeground; }
    private final ViewTreeObserver mViewTreeObserver = new ViewTreeObserver();
    private PointerIcon mPointerIcon;
    public ViewTreeObserver getViewTreeObserver() {
        View root = getRootView();
        return (root != null) ? root.mViewTreeObserver : mViewTreeObserver;
    }
    public void setPointerIcon(PointerIcon pointerIcon) { mPointerIcon = pointerIcon; }
    public PointerIcon getPointerIcon() { return mPointerIcon; }
    public int getBaseline() { return -1; }
    @Override public void invalidateDrawable(Drawable drawable) {
        // A custom View.invalidate() may invalidate its own drawable. Do not
        // virtually dispatch back into that override from a drawable callback.
        markDirtyForFrame();
    }
    @Override public void scheduleDrawable(Drawable who, Runnable what, long when) { post(what); }
    @Override public void unscheduleDrawable(Drawable who, Runnable what) { removeCallbacks(what); }
    public void unscheduleDrawable(Drawable who) {}

    public static final int LAYER_TYPE_NONE = 0;
    public static final int LAYER_TYPE_SOFTWARE = 1;
    public static final int LAYER_TYPE_HARDWARE = 2;

    private ViewOutlineProvider mOutlineProvider = ViewOutlineProvider.BACKGROUND;
    private boolean mClipToOutline = false;
    private int mLayerType = LAYER_TYPE_NONE;

    public ViewOutlineProvider getOutlineProvider() { return mOutlineProvider; }
    public void setOutlineProvider(ViewOutlineProvider provider) {
        mOutlineProvider = provider != null ? provider : ViewOutlineProvider.BACKGROUND;
    }
    public void setClipToOutline(boolean clipToOutline) { mClipToOutline = clipToOutline; }
    public boolean getClipToOutline() { return mClipToOutline; }
    public void invalidateOutline() {}
    public void setScrollContainer(boolean isScrollContainer) {}
    public void setLayerType(int layerType, android.graphics.Paint paint) { mLayerType = layerType; }
    public int getLayerType() { return mLayerType; }
    public final void saveAttributeDataForStyleable(Context context, int[] styleable, AttributeSet attrs,
            android.content.res.TypedArray t, int defStyleAttr, int defStyleRes) {}
    public java.util.Map<Integer, Integer> getAttributeSourceResourceMap() { return java.util.Collections.emptyMap(); }
    public int[] getAttributeResolutionStack(int attribute) { return new int[0]; }
    public int getExplicitStyle() { return 0; }
    public int getSourceLayoutResId() { return 0; }

    public int getMinimumWidth() { return mMinWidth; }
    public int getMinimumHeight() { return mMinHeight; }
    protected int getSuggestedMinimumWidth() {
        return (mBackground == null) ? mMinWidth : Math.max(mMinWidth, mBackground.getMinimumWidth());
    }
    protected int getSuggestedMinimumHeight() {
        return (mBackground == null) ? mMinHeight : Math.max(mMinHeight, mBackground.getMinimumHeight());
    }
    public void setMinimumWidth(int w) { if (mMinWidth != w) { mMinWidth = w; requestLayout(); } }
    public void setMinimumHeight(int h) { if (mMinHeight != h) { mMinHeight = h; requestLayout(); } }
    protected void onFinishInflate() {}

    public boolean isLayoutRtl() {
        return getLayoutDirection() == LAYOUT_DIRECTION_RTL;
    }
    public void setPadding(int l, int t, int r, int b) {
        if (mPadLeft == l && mPadTop == t && mPadRight == r && mPadBottom == b) return;
        mPadLeft = l; mPadTop = t; mPadRight = r; mPadBottom = b;
        requestLayout();
    }
    public void setPaddingRelative(int start, int top, int end, int bottom) {
        if (isLayoutRtl()) setPadding(end, top, start, bottom);
        else setPadding(start, top, end, bottom);
    }
    public int getPaddingLeft() { return mPadLeft; }
    public int getPaddingTop() { return mPadTop; }
    public int getPaddingRight() { return mPadRight; }
    public int getPaddingBottom() { return mPadBottom; }
    public int getPaddingStart() { return isLayoutRtl() ? mPadRight : mPadLeft; }
    public int getPaddingEnd() { return isLayoutRtl() ? mPadLeft : mPadRight; }

    public void setBackgroundColor(int color) { applyBackgroundDrawable(new ColorDrawable(color)); }
    public void setBackgroundResource(int resid) {
        if (mContext != null) applyBackgroundDrawable(mContext.getDrawable(resid));
    }
    public void setBackground(Drawable d) { setBackgroundDrawable(d); }
    public void setBackgroundDrawable(Drawable d) { applyBackgroundDrawable(d); }

    // Do not add virtual dispatch between previously independent public setters.
    private void applyBackgroundDrawable(Drawable d) {
        if (mBackground == d) return;
        if (mBackground != null && mBackground.getCallback() == this) mBackground.setCallback(null);
        mBackground = d;
        if (d != null) {
            d.setCallback(this);
            if (d.isStateful()) d.setState(getDrawableState());
        }
        requestLayout();
    }
    public Drawable getBackground() { return mBackground; }
    public void setBackgroundTintList(ColorStateList tint) {
        mBackgroundTintList = tint;
        if (mBackground != null && tint != null) mBackground.setTintList(tint);
    }
    public ColorStateList getBackgroundTintList() { return mBackgroundTintList; }
    public void setBackgroundTintMode(PorterDuff.Mode tintMode) { mBackgroundTintMode = tintMode; }
    public PorterDuff.Mode getBackgroundTintMode() { return mBackgroundTintMode; }
    protected void drawableStateChanged() {
        int[] state = getDrawableState();
        if (mBackground != null && mBackground.isStateful()) mBackground.setState(state);
        if (mForeground != null && mForeground.isStateful()) mForeground.setState(state);
    }
    public void refreshDrawableState() { drawableStateChanged(); invalidate(); }
    public int[] getDrawableState() { return onCreateDrawableState(0); }
    public void jumpDrawablesToCurrentState() {
        if (mBackground != null) mBackground.jumpToCurrentState();
    }
    private boolean mDefaultFocusHighlightEnabled = true;
    public void setDefaultFocusHighlightEnabled(boolean defaultFocusHighlightEnabled) {
        mDefaultFocusHighlightEnabled = defaultFocusHighlightEnabled;
    }
    public boolean getDefaultFocusHighlightEnabled() { return mDefaultFocusHighlightEnabled; }

    public ViewGroup.LayoutParams getLayoutParams() { return mLayoutParams; }
    public void setLayoutParams(ViewGroup.LayoutParams lp) {
        mLayoutParams = lp;
        if (lp != null) lp.resolveLayoutDirection(mLayoutDirection);
        requestLayout();
    }

    public void setOnClickListener(OnClickListener l) {
        mOnClickListener = l;
        if (l != null) mClickable = true;
    }
    public boolean hasOnClickListeners() { return mOnClickListener != null; }
    public void setOnLongClickListener(OnLongClickListener l) {
        mOnLongClickListener = l;
        if (l != null) mLongClickable = true;
    }
    private OnDragListener mOnDragListener;
    private OnHoverListener mOnHoverListener;
    private OnGenericMotionListener mOnGenericMotionListener;
    private OnScrollChangeListener mOnScrollChangeListener;
    private OnContextClickListener mOnContextClickListener;
    private OnSystemUiVisibilityChangeListener mOnSystemUiVisibilityChangeListener;
    private OnCapturedPointerListener mOnCapturedPointerListener;

    public void setOnTouchListener(OnTouchListener l) { mOnTouchListener = l; }
    public void setOnKeyListener(OnKeyListener l) { mOnKeyListener = l; }
    public void setOnFocusChangeListener(OnFocusChangeListener l) { mOnFocusChangeListener = l; }
    public OnFocusChangeListener getOnFocusChangeListener() { return mOnFocusChangeListener; }
    public void setOnDragListener(OnDragListener l) { mOnDragListener = l; }
    public void setOnHoverListener(OnHoverListener l) { mOnHoverListener = l; }
    public void setOnGenericMotionListener(OnGenericMotionListener l) { mOnGenericMotionListener = l; }
    public void setOnScrollChangeListener(OnScrollChangeListener l) { mOnScrollChangeListener = l; }
    public void setOnContextClickListener(OnContextClickListener l) { mOnContextClickListener = l; }
    public void setOnSystemUiVisibilityChangeListener(OnSystemUiVisibilityChangeListener l) {
        mOnSystemUiVisibilityChangeListener = l;
    }
    public void setOnCapturedPointerListener(OnCapturedPointerListener l) { mOnCapturedPointerListener = l; }
    public boolean onDragEvent(DragEvent event) {
        return mOnDragListener != null && event != null && mOnDragListener.onDrag(this, event);
    }
    public boolean onGenericMotionEvent(MotionEvent event) {
        return mOnGenericMotionListener != null && event != null && mOnGenericMotionListener.onGenericMotion(this, event);
    }
    public boolean onHoverEvent(MotionEvent event) {
        return mOnHoverListener != null && event != null && mOnHoverListener.onHover(this, event);
    }
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        if (mOnScrollChangeListener != null) {
            mOnScrollChangeListener.onScrollChange(this, l, t, oldl, oldt);
        }
    }
    protected void onOverScrolled(int scrollX, int scrollY, boolean clampedX, boolean clampedY) {}
    protected boolean overScrollBy(int deltaX, int deltaY, int scrollX, int scrollY,
            int scrollRangeX, int scrollRangeY, int maxOverScrollX, int maxOverScrollY, boolean isTouchEvent) {
        int newX = Math.max(-maxOverScrollX, Math.min(scrollRangeX + maxOverScrollX, scrollX + deltaX));
        int newY = Math.max(-maxOverScrollY, Math.min(scrollRangeY + maxOverScrollY, scrollY + deltaY));
        boolean clampedX = (newX != scrollX + deltaX);
        boolean clampedY = (newY != scrollY + deltaY);
        onOverScrolled(newX, newY, clampedX, clampedY);
        return clampedX || clampedY;
    }
    public void dispatchWindowFocusChanged(boolean hasFocus) {
        mHasWindowFocus = hasFocus;
        onWindowFocusChanged(hasFocus);
    }
    public void onWindowFocusChanged(boolean hasWindowFocus) {}
    public void dispatchWindowVisibilityChanged(int visibility) { onWindowVisibilityChanged(visibility); }
    protected void onWindowVisibilityChanged(int visibility) {}
    public void dispatchConfigurationChanged(android.content.res.Configuration newConfig) {
        onConfigurationChanged(newConfig);
    }
    protected void onConfigurationChanged(android.content.res.Configuration newConfig) {}

    public void addOnLayoutChangeListener(OnLayoutChangeListener listener) {
        if (listener == null) return;
        if (mLayoutChangeListeners == null) mLayoutChangeListeners = new ArrayList<>();
        if (!mLayoutChangeListeners.contains(listener)) mLayoutChangeListeners.add(listener);
    }
    public void removeOnLayoutChangeListener(OnLayoutChangeListener listener) {
        if (mLayoutChangeListeners != null) mLayoutChangeListeners.remove(listener);
    }
    public void addOnAttachStateChangeListener(OnAttachStateChangeListener listener) {
        if (listener == null) return;
        if (mAttachListeners == null) mAttachListeners = new ArrayList<>();
        if (!mAttachListeners.contains(listener)) mAttachListeners.add(listener);
    }
    public void removeOnAttachStateChangeListener(OnAttachStateChangeListener listener) {
        if (mAttachListeners != null) mAttachListeners.remove(listener);
    }

    public boolean performClick() {
        if (mOnClickListener != null && mEnabled) {
            mOnClickListener.onClick(this);
            return true;
        }
        return false;
    }

    public void invalidate() { markDirtyForFrame(); }

    protected final void markDirtyForFrame() {
        // No region tracking: the software and display-list backends redraw
        // the complete decor. Always propagate, even if a child is already
        // dirty (e.g. an invisible child may not have been drawn).
        for (View v = this; v != null; v = v.mParent) v.mDirty = true;
        Looper main = Looper.getMainLooper();
        if (main != null) main.wakeHostForFrame();
    }
    public void invalidate(int l, int t, int r, int b) { invalidate(); }
    public void invalidate(Rect dirty) { invalidate(); }
    public void postInvalidate() {
        Looper main = Looper.getMainLooper();
        if (main != null) new Handler(main).post(this::invalidate);
        else invalidate();
    }
    public void postInvalidateOnAnimation() { postInvalidate(); }
    public void requestLayout() {
        mLayoutRequested = true;
        markDirtyForFrame();
        if (mParent != null && !mParent.isLayoutRequested()) {
            mParent.requestLayout();
        }
    }
    public void forceLayout() { mLayoutRequested = true; invalidate(); }

    public boolean post(Runnable r) {
        return new Handler(Looper.getMainLooper()).post(r);
    }
    public boolean postDelayed(Runnable r, long delayMs) {
        return new Handler(Looper.getMainLooper()).postDelayed(r, delayMs);
    }
    public void postOnAnimation(Runnable action) { post(action); }
    public void postOnAnimationDelayed(Runnable action, long delayMillis) { postDelayed(action, delayMillis); }
    public boolean removeCallbacks(Runnable action) {
        new Handler(Looper.getMainLooper()).removeCallbacks(action);
        return true;
    }

    public <T extends View> T findViewById(int id) {
        @SuppressWarnings("unchecked")
        T r = (id != NO_ID && id == mId) ? (T) this : null;
        return r;
    }
    public <T extends View> T findViewWithTag(Object tag) {
        @SuppressWarnings("unchecked")
        T r = (tag != null && tag.equals(mTag)) ? (T) this : null;
        return r;
    }

    public final int getMeasuredWidth() { return mMeasuredWidth & MEASURED_SIZE_MASK; }
    public final int getMeasuredHeight() { return mMeasuredHeight & MEASURED_SIZE_MASK; }
    public final int getMeasuredWidthAndState() { return mMeasuredWidth; }
    public final int getMeasuredHeightAndState() { return mMeasuredHeight; }
    public final int getMeasuredState() {
        return (mMeasuredWidth & MEASURED_STATE_MASK) | ((mMeasuredHeight >> 16) & (MEASURED_STATE_MASK >> 16));
    }
    public android.graphics.Matrix getMatrix() {
        android.graphics.Matrix m = new android.graphics.Matrix();
        float px = getPivotX();
        float py = getPivotY();
        if (mScaleX != 1f || mScaleY != 1f) m.postScale(mScaleX, mScaleY, px, py);
        if (mRotation != 0f) m.postRotate(mRotation, px, py);
        if (mTranslationX != 0f || mTranslationY != 0f) m.postTranslate(mTranslationX, mTranslationY);
        return m;
    }
    public void transformMatrixToGlobal(android.graphics.Matrix matrix) {
        if (matrix == null) return;
        if (mParent != null) {
            mParent.transformMatrixToGlobal(matrix);
            matrix.preTranslate(-mParent.mScrollX, -mParent.mScrollY);
        }
        matrix.preTranslate(mLeft, mTop);
        android.graphics.Matrix own = getMatrix();
        if (!own.isIdentity()) matrix.preConcat(own);
    }
    public void transformMatrixToLocal(android.graphics.Matrix matrix) {
        if (matrix == null) return;
        if (mParent != null) {
            mParent.transformMatrixToLocal(matrix);
            matrix.postTranslate(mParent.mScrollX, mParent.mScrollY);
        }
        matrix.postTranslate(-mLeft, -mTop);
        android.graphics.Matrix own = getMatrix();
        if (!own.isIdentity()) {
            android.graphics.Matrix inv = new android.graphics.Matrix();
            if (own.invert(inv)) matrix.postConcat(inv);
        }
    }
    private float mCameraDistance = 1280f;
    public float getCameraDistance() { return mCameraDistance; }
    public void setCameraDistance(float distance) { mCameraDistance = Math.abs(distance); }
    private boolean mPivotExplicitlySet = false;
    public boolean isPivotSet() { return mPivotExplicitlySet; }
    public void resetPivot() { mPivotExplicitlySet = false; mPivotX = getWidth() * 0.5f; mPivotY = getHeight() * 0.5f; }
    private boolean mFocusedByDefault = false;
    public boolean isFocusedByDefault() { return mFocusedByDefault; }
    public void setFocusedByDefault(boolean isFocusedByDefault) { mFocusedByDefault = isFocusedByDefault; }
    private boolean mRevealOnFocusHint = true;
    public boolean getRevealOnFocusHint() { return mRevealOnFocusHint; }
    public void setRevealOnFocusHint(boolean revealOnFocus) { mRevealOnFocusHint = revealOnFocus; }
    private boolean mAutoHandwritingEnabled = true;
    public boolean isAutoHandwritingEnabled() { return mAutoHandwritingEnabled; }
    public void setAutoHandwritingEnabled(boolean enabled) { mAutoHandwritingEnabled = enabled; }
    public void setAllowedHandwritingDelegatePackage(String allowedPackageName) {}
    public void setAllowedHandwritingDelegatorPackage(String allowedPackageName) {}
    public long getUniqueDrawingId() { return System.identityHashCode(this) & 0xFFFFFFFFL; }
    private boolean mHasTransientState = false;
    public boolean hasTransientState() { return mHasTransientState; }
    public void setHasTransientState(boolean hasTransientState) { mHasTransientState = hasTransientState; }
    public boolean isPaddingRelative() { return false; }
    public final int getLeft() { return mLeft; }
    public final int getTop() { return mTop; }
    public final int getRight() { return mRight; }
    public final int getBottom() { return mBottom; }
    public final int getWidth() { return Math.max(0, mRight - mLeft); }
    public final int getHeight() { return Math.max(0, mBottom - mTop); }
    public void offsetLeftAndRight(int offset) { mLeft += offset; mRight += offset; }
    public void offsetTopAndBottom(int offset) { mTop += offset; mBottom += offset; }
    public void setLeft(int left) { mLeft = left; }
    public void setTop(int top) { mTop = top; }
    public void setRight(int right) { mRight = right; }
    public void setBottom(int bottom) { mBottom = bottom; }
    public void drawableHotspotChanged(float x, float y) {}
    public void setLeftTopRightBottom(int left, int top, int right, int bottom) {
        mLeft = left; mTop = top; mRight = right; mBottom = bottom;
    }
    public void getHitRect(Rect outRect) {
        if (outRect != null) outRect.set(mLeft, mTop, mRight, mBottom);
    }
    public void getDrawingRect(Rect outRect) {
        if (outRect != null) outRect.set(mScrollX, mScrollY, mScrollX + getWidth(), mScrollY + getHeight());
    }
    public long getDrawingTime() { return android.os.SystemClock.uptimeMillis(); }
    @Deprecated public boolean isDrawingCacheEnabled() { return false; }
    @Deprecated public void setDrawingCacheEnabled(boolean enabled) {}
    @Deprecated public void buildDrawingCache() {}
    @Deprecated public void buildDrawingCache(boolean autoScale) {}
    @Deprecated public void destroyDrawingCache() {}
    @Deprecated public android.graphics.Bitmap getDrawingCache() { return null; }
    @Deprecated public android.graphics.Bitmap getDrawingCache(boolean autoScale) { return null; }
    public boolean getGlobalVisibleRect(Rect r, android.graphics.Point globalOffset) {
        int[] loc = new int[2];
        getLocationOnScreen(loc);
        if (globalOffset != null) globalOffset.set(loc[0], loc[1]);
        if (r != null) r.set(loc[0], loc[1], loc[0] + getWidth(), loc[1] + getHeight());
        return mVisibility == VISIBLE && getWidth() > 0 && getHeight() > 0;
    }
    public final boolean getGlobalVisibleRect(Rect r) {
        return getGlobalVisibleRect(r, null);
    }
    public boolean getLocalVisibleRect(Rect r) {
        if (r != null) r.set(0, 0, getWidth(), getHeight());
        return mVisibility == VISIBLE;
    }
    public boolean requestRectangleOnScreen(Rect rectangle) {
        return requestRectangleOnScreen(rectangle, false);
    }
    public boolean requestRectangleOnScreen(Rect rectangle, boolean immediate) {
        return false;
    }
    public void getLocationOnScreen(int[] outLocation) {
        if (outLocation != null && outLocation.length >= 2) {
            int x = mLeft, y = mTop;
            ViewGroup p = mParent;
            while (p != null) { x += p.mLeft - p.mScrollX; y += p.mTop - p.mScrollY; p = p.mParent; }
            outLocation[0] = x; outLocation[1] = y;
        }
    }
    public void getLocationInWindow(int[] outLocation) { getLocationOnScreen(outLocation); }

    protected Parcelable onSaveInstanceState() { return null; }
    protected void onRestoreInstanceState(Parcelable state) {}
    public void saveHierarchyState(SparseArray<Parcelable> container) {}
    public void restoreHierarchyState(SparseArray<Parcelable> container) {}
    protected void onAttachedToWindow() {}
    protected void onDetachedFromWindow() {}

    void dispatchAttachedToWindowInternal() {
        if (mAttachedToWindow) return;
        mAttachedToWindow = true;
        View root = getRootView();
        if (root != null && root != this) {
            root.mViewTreeObserver.merge(mViewTreeObserver);
        }
        onAttachedToWindow();
        if (mAttachListeners != null && !mAttachListeners.isEmpty()) {
            List<OnAttachStateChangeListener> copy = new ArrayList<>(mAttachListeners);
            for (int i = 0; i < copy.size(); i++) {
                copy.get(i).onViewAttachedToWindow(this);
            }
        }
    }

    void dispatchDetachedFromWindowInternal() {
        if (!mAttachedToWindow) return;
        mAttachedToWindow = false;
        onDetachedFromWindow();
        if (mAttachListeners != null && !mAttachListeners.isEmpty()) {
            List<OnAttachStateChangeListener> copy = new ArrayList<>(mAttachListeners);
            for (int i = 0; i < copy.size(); i++) {
                copy.get(i).onViewDetachedFromWindow(this);
            }
        }
    }
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {}
    protected void onVisibilityChanged(View changedView, int visibility) {}

    protected final void setMeasuredDimension(int w, int h) {
        mMeasuredWidth = Math.max(0, w);
        mMeasuredHeight = Math.max(0, h);
    }

    public static int resolveSize(int desired, int spec) {
        int mode = MeasureSpec.getMode(spec);
        int size = MeasureSpec.getSize(spec);
        if (mode == MeasureSpec.EXACTLY) return size;
        if (mode == MeasureSpec.AT_MOST) return Math.min(desired, size);
        return desired;
    }

    public final void measure(int widthMeasureSpec, int heightMeasureSpec) {
        if (mLayoutParams != null) mLayoutParams.resolveLayoutDirection(mLayoutDirection);
        onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(
            resolveSize(Math.max(mMinWidth, mPadLeft + mPadRight), widthMeasureSpec),
            resolveSize(Math.max(mMinHeight, mPadTop + mPadBottom), heightMeasureSpec));
    }

    public final void layout(int l, int t, int r, int b) {
        int oldL = mLeft, oldT = mTop, oldR = mRight, oldB = mBottom;
        int oldW = getWidth(), oldH = getHeight();
        boolean changed = (l != mLeft || t != mTop || r != mRight || b != mBottom);
        mLeft = l; mTop = t; mRight = r; mBottom = b;
        mLaidOut = true;
        if (getWidth() != oldW || getHeight() != oldH) onSizeChanged(getWidth(), getHeight(), oldW, oldH);
        onLayout(changed, l, t, r, b);
        mLayoutRequested = false;
        if (changed && mLayoutChangeListeners != null) {
            for (OnLayoutChangeListener lcl : mLayoutChangeListeners) {
                lcl.onLayoutChange(this, l, t, r, b, oldL, oldT, oldR, oldB);
            }
        }
    }

    protected void onLayout(boolean changed, int l, int t, int r, int b) {}

    protected ViewOverlay mOverlay;

    public ViewOverlay getOverlay() {
        if (mOverlay == null) {
            mOverlay = new ViewOverlay(this);
        }
        return mOverlay;
    }

    public void draw(Canvas canvas) {
        // Clear before callbacks: an invalidate() from onDraw or a child
        // must remain pending for the next frame.
        mDirty = false;
        if (mVisibility != VISIBLE) return;
        if (mBackground != null) {
            mBackground.setBounds(0, 0, getWidth(), getHeight());
            mBackground.draw(canvas);
        }
        onDraw(canvas);
        dispatchDraw(canvas);
        if (mOverlay != null && !mOverlay.isEmpty()) {
            mOverlay.draw(canvas);
        }
        onDrawForeground(canvas);
    }

    protected void onDraw(Canvas canvas) {}
    protected void dispatchDraw(Canvas canvas) {}

    public final boolean isShowingLayoutBounds() { return false; }

    public void onDrawForeground(Canvas canvas) {
        if (mForeground != null) {
            mForeground.setBounds(0, 0, getWidth(), getHeight());
            mForeground.draw(canvas);
        }
    }

    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (mVisibility != VISIBLE || !mEnabled) return false;
        if (mOnTouchListener != null && mOnTouchListener.onTouch(this, ev)) return true;
        return onTouchEvent(ev);
    }

    public boolean dispatchMouseWheel(int x, int y, int dy) { return false; }
    public boolean dispatchHoverEvent(MotionEvent event) { return false; }
    public final void cancelPendingInputEvents() { dispatchCancelPendingInputEvents(); }
    public void dispatchCancelPendingInputEvents() { onCancelPendingInputEvents(); }
    public void onCancelPendingInputEvents() {}

    public boolean onTouchEvent(MotionEvent ev) {
        if (!mEnabled) return false;
        int act = ev.getActionMasked();
        if (mClickable || mOnClickListener != null) {
            if (act == MotionEvent.ACTION_DOWN) {
                mPressed = true;
                return true;
            } else if (act == MotionEvent.ACTION_UP) {
                boolean was = mPressed;
                mPressed = false;
                if (was && ev.getX() >= 0 && ev.getY() >= 0 && ev.getX() <= getWidth() && ev.getY() <= getHeight()) {
                    performClick();
                }
                return true;
            } else if (act == MotionEvent.ACTION_CANCEL) {
                mPressed = false;
                return true;
            }
            return true;
        }
        return false;
    }

    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (mOnKeyListener != null && mOnKeyListener.onKey(this, ev.getKeyCode(), ev)) return true;
        return onKeyDown(ev.getKeyCode(), ev);
    }
    private CharSequence mAccessibilityPaneTitle;
    private CharSequence mStateDescription;
    private boolean mScreenReaderFocusable = false;
    private boolean mAccessibilityHeading = false;
    private android.view.autofill.AutofillId mAutofillId;
    private android.view.WindowInsetsAnimation.Callback mWindowInsetsAnimationCallback;
    private static final java.util.concurrent.atomic.AtomicInteger sNextAutofillId =
        new java.util.concurrent.atomic.AtomicInteger(1);

    public void setAccessibilityPaneTitle(CharSequence accessibilityPaneTitle) {
        mAccessibilityPaneTitle = accessibilityPaneTitle;
    }
    public CharSequence getAccessibilityPaneTitle() { return mAccessibilityPaneTitle; }
    public void setStateDescription(CharSequence stateDescription) {
        mStateDescription = stateDescription;
    }
    public final CharSequence getStateDescription() { return mStateDescription; }
    public void setScreenReaderFocusable(boolean screenReaderFocusable) {
        mScreenReaderFocusable = screenReaderFocusable;
    }
    public boolean isScreenReaderFocusable() { return mScreenReaderFocusable; }
    public void setAccessibilityHeading(boolean isHeading) {
        mAccessibilityHeading = isHeading;
    }
    public boolean isAccessibilityHeading() { return mAccessibilityHeading; }

    public final android.view.autofill.AutofillId getAutofillId() {
        if (mAutofillId == null) {
            mAutofillId = new android.view.autofill.AutofillId(sNextAutofillId.getAndIncrement());
        }
        return mAutofillId;
    }
    public void setAutofillId(android.view.autofill.AutofillId id) { mAutofillId = id; }
    public final boolean isImportantForAutofill() {
        int mode = getImportantForAutofill();
        return mode != 2 && mode != 8;
    }
    public String[] getAutofillHints() { return mAutofillHints != null ? mAutofillHints.clone() : null; }
    public int getAutofillType() { return 0; }
    public android.view.autofill.AutofillValue getAutofillValue() { return null; }

    public void setWindowInsetsAnimationCallback(android.view.WindowInsetsAnimation.Callback callback) {
        mWindowInsetsAnimationCallback = callback;
    }

    public void bringToFront() {
        if (mParent != null) mParent.bringChildToFront(this);
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent ev) { return false; }
    @Override public boolean onKeyLongPress(int keyCode, KeyEvent ev) { return false; }
    @Override public boolean onKeyUp(int keyCode, KeyEvent ev) { return false; }
    @Override public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent ev) { return false; }
    public boolean onCharInput(char c) { return false; }

    public static View inflate(Context context, int resource, ViewGroup root) {
        if (context == null) throw new NullPointerException("context must not be null");
        return LayoutInflater.from(context).inflate(resource, root);
    }
}
