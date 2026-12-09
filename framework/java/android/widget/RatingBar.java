package android.widget;

import android.content.Context;
import android.util.AttributeSet;

public class RatingBar extends SeekBar {
    private int mNumStars = 5;
    private float mRating = 0f;

    public RatingBar(Context context) { super(context); }
    public RatingBar(Context context, AttributeSet attrs) { super(context, attrs); }
    public RatingBar(Context context, AttributeSet attrs, int defStyleAttr) { super(context, attrs); }

    public void setNumStars(int numStars) { mNumStars = numStars; }
    public int getNumStars() { return mNumStars; }
    public void setRating(float rating) { mRating = rating; }
    public float getRating() { return mRating; }
}
