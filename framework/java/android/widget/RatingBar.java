package android.widget;

import android.content.Context;
import android.util.AttributeSet;

/**
 * Clean-room AOSP-conformant android.widget.RatingBar extending AbsSeekBar.
 */
public class RatingBar extends AbsSeekBar {
    public interface OnRatingBarChangeListener {
        void onRatingChanged(RatingBar ratingBar, float rating, boolean fromUser);
    }

    private int mNumStars = 5;
    private float mRating = 0f;
    private float mStepSize = 0.5f;
    private boolean mIsIndicator = false;
    private OnRatingBarChangeListener mListener;

    public RatingBar(Context context) { super(context); }
    public RatingBar(Context context, AttributeSet attrs) { super(context, attrs); }
    public RatingBar(Context context, AttributeSet attrs, int defStyleAttr) { super(context, attrs, defStyleAttr); }
    public RatingBar(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    public void setOnRatingBarChangeListener(OnRatingBarChangeListener listener) { mListener = listener; }
    public OnRatingBarChangeListener getOnRatingBarChangeListener() { return mListener; }
    public void setIsIndicator(boolean isIndicator) { if (mIsIndicator != isIndicator) { mIsIndicator = isIndicator; markDirtyForFrame(); } }
    public boolean isIndicator() { return mIsIndicator; }
    public void setNumStars(int numStars) { int next = Math.max(1, numStars); if (mNumStars != next) { mNumStars = next; requestLayout(); } }
    public int getNumStars() { return mNumStars; }
    public void setRating(float rating) {
        float next = Math.max(0f, Math.min(mNumStars, rating));
        if (Float.compare(mRating, next) != 0) { mRating = next; markDirtyForFrame(); }
        if (mListener != null) mListener.onRatingChanged(this, mRating, false);
    }
    public float getRating() { return mRating; }
    public void setStepSize(float stepSize) { if (stepSize > 0f && mStepSize != stepSize) { mStepSize = stepSize; markDirtyForFrame(); } }
    public float getStepSize() { return mStepSize; }

    @Override
    public CharSequence getAccessibilityClassName() {
        return RatingBar.class.getName();
    }
}
