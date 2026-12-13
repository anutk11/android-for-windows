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
    public void setIsIndicator(boolean isIndicator) { mIsIndicator = isIndicator; }
    public boolean isIndicator() { return mIsIndicator; }
    public void setNumStars(int numStars) { mNumStars = Math.max(1, numStars); }
    public int getNumStars() { return mNumStars; }
    public void setRating(float rating) {
        mRating = Math.max(0f, Math.min(mNumStars, rating));
        if (mListener != null) mListener.onRatingChanged(this, mRating, false);
    }
    public float getRating() { return mRating; }
    public void setStepSize(float stepSize) { if (stepSize > 0f) mStepSize = stepSize; }
    public float getStepSize() { return mStepSize; }

    @Override
    public CharSequence getAccessibilityClassName() {
        return RatingBar.class.getName();
    }
}
