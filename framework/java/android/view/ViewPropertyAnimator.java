package android.view;

import android.animation.Animator;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;

/** Pure-Java ViewPropertyAnimator immediately applying animated property targets on Windows. */
public class ViewPropertyAnimator {
    private final View mView;
    private long mDuration = 300;
    private long mStartDelay = 0;
    private TimeInterpolator mInterpolator;
    private Animator.AnimatorListener mListener;
    private Runnable mStartAction;
    private Runnable mEndAction;

    ViewPropertyAnimator(View view) { mView = view; }

    public ViewPropertyAnimator setDuration(long duration) { mDuration = Math.max(0, duration); return this; }
    public long getDuration() { return mDuration; }
    public ViewPropertyAnimator setStartDelay(long startDelay) { mStartDelay = Math.max(0, startDelay); return this; }
    public long getStartDelay() { return mStartDelay; }
    public ViewPropertyAnimator setInterpolator(TimeInterpolator interpolator) { mInterpolator = interpolator; return this; }
    public TimeInterpolator getInterpolator() { return mInterpolator; }
    public ViewPropertyAnimator setListener(Animator.AnimatorListener listener) { mListener = listener; return this; }
    public ViewPropertyAnimator setUpdateListener(ValueAnimator.AnimatorUpdateListener listener) { return this; }
    public ViewPropertyAnimator withStartAction(Runnable runnable) { mStartAction = runnable; return this; }
    public ViewPropertyAnimator withEndAction(Runnable runnable) { mEndAction = runnable; return this; }
    public ViewPropertyAnimator withLayer() { return this; }

    public ViewPropertyAnimator alpha(float value) { if (mView != null) mView.setAlpha(value); return this; }
    public ViewPropertyAnimator alphaBy(float value) { if (mView != null) mView.setAlpha(mView.getAlpha() + value); return this; }
    public ViewPropertyAnimator translationX(float value) { if (mView != null) mView.setTranslationX(value); return this; }
    public ViewPropertyAnimator translationXBy(float value) { if (mView != null) mView.setTranslationX(mView.getTranslationX() + value); return this; }
    public ViewPropertyAnimator translationY(float value) { if (mView != null) mView.setTranslationY(value); return this; }
    public ViewPropertyAnimator translationYBy(float value) { if (mView != null) mView.setTranslationY(mView.getTranslationY() + value); return this; }
    public ViewPropertyAnimator translationZ(float value) { if (mView != null) mView.setTranslationZ(value); return this; }
    public ViewPropertyAnimator translationZBy(float value) { if (mView != null) mView.setTranslationZ(mView.getTranslationZ() + value); return this; }
    public ViewPropertyAnimator scaleX(float value) { if (mView != null) mView.setScaleX(value); return this; }
    public ViewPropertyAnimator scaleXBy(float value) { if (mView != null) mView.setScaleX(mView.getScaleX() + value); return this; }
    public ViewPropertyAnimator scaleY(float value) { if (mView != null) mView.setScaleY(value); return this; }
    public ViewPropertyAnimator scaleYBy(float value) { if (mView != null) mView.setScaleY(mView.getScaleY() + value); return this; }
    public ViewPropertyAnimator rotation(float value) { if (mView != null) mView.setRotation(value); return this; }
    public ViewPropertyAnimator rotationBy(float value) { if (mView != null) mView.setRotation(mView.getRotation() + value); return this; }
    public ViewPropertyAnimator rotationX(float value) { if (mView != null) mView.setRotationX(value); return this; }
    public ViewPropertyAnimator rotationXBy(float value) { if (mView != null) mView.setRotationX(mView.getRotationX() + value); return this; }
    public ViewPropertyAnimator rotationY(float value) { if (mView != null) mView.setRotationY(value); return this; }
    public ViewPropertyAnimator rotationYBy(float value) { if (mView != null) mView.setRotationY(mView.getRotationY() + value); return this; }
    public ViewPropertyAnimator x(float value) { if (mView != null) mView.setX(value); return this; }
    public ViewPropertyAnimator xBy(float value) { if (mView != null) mView.setX(mView.getX() + value); return this; }
    public ViewPropertyAnimator y(float value) { if (mView != null) mView.setY(value); return this; }
    public ViewPropertyAnimator yBy(float value) { if (mView != null) mView.setY(mView.getY() + value); return this; }
    public ViewPropertyAnimator z(float value) { if (mView != null) mView.setZ(value); return this; }
    public ViewPropertyAnimator zBy(float value) { if (mView != null) mView.setZ(mView.getZ() + value); return this; }

    public void start() {
        if (mStartAction != null) { Runnable r = mStartAction; mStartAction = null; r.run(); }
        if (mListener != null) {
            Animator anim = new ValueAnimator();
            mListener.onAnimationStart(anim);
            mListener.onAnimationEnd(anim);
        }
        if (mEndAction != null) { Runnable r = mEndAction; mEndAction = null; r.run(); }
    }

    public void cancel() {
        if (mListener != null) mListener.onAnimationCancel(new ValueAnimator());
    }
}
