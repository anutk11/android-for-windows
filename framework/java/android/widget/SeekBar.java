package android.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;

/**
 * Clean-room AOSP-conformant android.widget.SeekBar extending AbsSeekBar.
 */
public class SeekBar extends AbsSeekBar {
    public interface OnSeekBarChangeListener {
        void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser);
        void onStartTrackingTouch(SeekBar seekBar);
        void onStopTrackingTouch(SeekBar seekBar);
    }

    private OnSeekBarChangeListener mListener;

    public SeekBar(Context ctx) { super(ctx); }
    public SeekBar(Context ctx, AttributeSet attrs) { super(ctx, attrs); }
    public SeekBar(Context ctx, AttributeSet attrs, int defStyleAttr) { super(ctx, attrs, defStyleAttr); }
    public SeekBar(Context ctx, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(ctx, attrs, defStyleAttr, defStyleRes);
    }

    public void setOnSeekBarChangeListener(OnSeekBarChangeListener l) { mListener = l; }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!mEnabled) return false;
        int act = ev.getActionMasked();
        int w = Math.max(1, getWidth() - mPadLeft - mPadRight);
        float frac = Math.max(0f, Math.min(1f, (ev.getX() - mPadLeft) / w));
        int newP = Math.round(frac * mMax);
        if (act == MotionEvent.ACTION_DOWN) {
            if (mListener != null) mListener.onStartTrackingTouch(this);
        }
        if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE || act == MotionEvent.ACTION_UP) {
            if (newP != mProgress) {
                mProgress = newP;
                markDirtyForFrame();
                if (mListener != null) mListener.onProgressChanged(this, mProgress, true);
            }
        }
        if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            if (mListener != null) mListener.onStopTrackingTouch(this);
        }
        return true;
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return SeekBar.class.getName();
    }
}
