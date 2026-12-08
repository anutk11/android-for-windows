package android.view;

import android.graphics.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Pure-Java ViewTreeObserver supporting CoordinatorLayout, RecyclerView, and Material widgets. */
public final class ViewTreeObserver {
    public interface OnWindowAttachListener {
        void onWindowAttached();
        void onWindowDetached();
    }
    public interface OnWindowFocusChangeListener {
        void onWindowFocusChanged(boolean hasFocus);
    }
    public interface OnWindowVisibilityChangeListener {
        void onWindowVisibilityChanged(int visibility);
    }
    public interface OnGlobalFocusChangeListener {
        void onGlobalFocusChanged(View oldFocus, View newFocus);
    }
    public interface OnGlobalLayoutListener {
        void onGlobalLayout();
    }
    public interface OnPreDrawListener {
        boolean onPreDraw();
    }
    public interface OnDrawListener {
        void onDraw();
    }
    public interface OnScrollChangedListener {
        void onScrollChanged();
    }
    public interface OnTouchModeChangeListener {
        void onTouchModeChanged(boolean isInTouchMode);
    }

    private final List<OnGlobalLayoutListener> mGlobalLayoutListeners = new ArrayList<>();
    private final List<OnPreDrawListener> mPreDrawListeners = new ArrayList<>();
    private final List<OnDrawListener> mDrawListeners = new ArrayList<>();
    private final List<OnWindowFocusChangeListener> mWindowFocusListeners = new ArrayList<>();

    ViewTreeObserver() {}

    public boolean isAlive() { return true; }

    public void addOnWindowAttachListener(OnWindowAttachListener l) {}
    public void removeOnWindowAttachListener(OnWindowAttachListener l) {}
    public void addOnWindowFocusChangeListener(OnWindowFocusChangeListener l) {
        if (l != null && !mWindowFocusListeners.contains(l)) mWindowFocusListeners.add(l);
    }
    public void removeOnWindowFocusChangeListener(OnWindowFocusChangeListener l) {
        mWindowFocusListeners.remove(l);
    }
    public void addOnWindowVisibilityChangeListener(OnWindowVisibilityChangeListener l) {}
    public void removeOnWindowVisibilityChangeListener(OnWindowVisibilityChangeListener l) {}
    public void addOnGlobalFocusChangeListener(OnGlobalFocusChangeListener l) {}
    public void removeOnGlobalFocusChangeListener(OnGlobalFocusChangeListener l) {}
    public void addOnScrollChangedListener(OnScrollChangedListener l) {}
    public void removeOnScrollChangedListener(OnScrollChangedListener l) {}
    public void addOnTouchModeChangeListener(OnTouchModeChangeListener l) {}
    public void removeOnTouchModeChangeListener(OnTouchModeChangeListener l) {}
    public void addOnSystemGestureExclusionRectsChangedListener(Consumer<List<Rect>> l) {}
    public void removeOnSystemGestureExclusionRectsChangedListener(Consumer<List<Rect>> l) {}
    public void registerFrameCommitCallback(Runnable callback) { if (callback != null) callback.run(); }
    public boolean unregisterFrameCommitCallback(Runnable callback) { return true; }

    public void addOnGlobalLayoutListener(OnGlobalLayoutListener listener) {
        if (listener != null && !mGlobalLayoutListeners.contains(listener)) mGlobalLayoutListeners.add(listener);
    }
    @Deprecated
    public void removeGlobalOnLayoutListener(OnGlobalLayoutListener victim) { removeOnGlobalLayoutListener(victim); }
    public void removeOnGlobalLayoutListener(OnGlobalLayoutListener victim) { mGlobalLayoutListeners.remove(victim); }

    public void addOnPreDrawListener(OnPreDrawListener listener) {
        if (listener != null && !mPreDrawListeners.contains(listener)) mPreDrawListeners.add(listener);
    }
    public void removeOnPreDrawListener(OnPreDrawListener victim) { mPreDrawListeners.remove(victim); }

    public void addOnDrawListener(OnDrawListener listener) {
        if (listener != null && !mDrawListeners.contains(listener)) mDrawListeners.add(listener);
    }
    public void removeOnDrawListener(OnDrawListener victim) { mDrawListeners.remove(victim); }

    void merge(ViewTreeObserver other) {
        if (other == null || other == this) return;
        for (OnGlobalLayoutListener l : other.mGlobalLayoutListeners) addOnGlobalLayoutListener(l);
        other.mGlobalLayoutListeners.clear();
        for (OnPreDrawListener l : other.mPreDrawListeners) addOnPreDrawListener(l);
        other.mPreDrawListeners.clear();
        for (OnDrawListener l : other.mDrawListeners) addOnDrawListener(l);
        other.mDrawListeners.clear();
        for (OnWindowFocusChangeListener l : other.mWindowFocusListeners) addOnWindowFocusChangeListener(l);
        other.mWindowFocusListeners.clear();
    }

    public void dispatchOnGlobalLayout() {
        for (OnGlobalLayoutListener l : new ArrayList<>(mGlobalLayoutListeners)) l.onGlobalLayout();
    }

    public boolean dispatchOnPreDraw() {
        boolean cancel = false;
        for (OnPreDrawListener l : new ArrayList<>(mPreDrawListeners)) {
            if (!l.onPreDraw()) cancel = true;
        }
        return cancel;
    }

    public void dispatchOnDraw() {
        for (OnDrawListener l : new ArrayList<>(mDrawListeners)) l.onDraw();
    }

    public void dispatchOnWindowFocusChange(boolean hasFocus) {
        for (OnWindowFocusChangeListener l : new ArrayList<>(mWindowFocusListeners)) {
            l.onWindowFocusChanged(hasFocus);
        }
    }
}
