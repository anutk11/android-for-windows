package android.widget;

import android.content.Context;
import android.util.AttributeSet;

public class RadioGroup extends LinearLayout {
    public interface OnCheckedChangeListener {
        void onCheckedChanged(RadioGroup group, int checkedId);
    }

    private int mCheckedId = NO_ID;
    private OnCheckedChangeListener mListener;

    public RadioGroup(Context context) { super(context); setOrientation(VERTICAL); }
    public RadioGroup(Context context, AttributeSet attrs) { super(context, attrs); setOrientation(VERTICAL); }

    public void check(int id) {
        mCheckedId = id;
        if (mListener != null) mListener.onCheckedChanged(this, id);
    }
    public int getCheckedRadioButtonId() { return mCheckedId; }
    public void clearCheck() { check(NO_ID); }
    public void setOnCheckedChangeListener(OnCheckedChangeListener listener) { mListener = listener; }
}
