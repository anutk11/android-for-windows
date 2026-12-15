package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;

/**
 * Clean-room AOSP-conformant android.widget.CheckBox extending CompoundButton.
 */
public class CheckBox extends CompoundButton {
    /**
     * @deprecated Prefer {@link CompoundButton.OnCheckedChangeListener}.
     */
    @Deprecated
    public interface OnCheckedChangeListener {
        void onCheckedChanged(CheckBox buttonView, boolean isChecked);
    }

    private OnCheckedChangeListener mLegacyListener;
    private final Paint mBoxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public CheckBox(Context ctx) { super(ctx); }
    public CheckBox(Context ctx, AttributeSet attrs) { super(ctx, attrs); }
    public CheckBox(Context ctx, AttributeSet attrs, int defStyleAttr) { super(ctx, attrs, defStyleAttr); }
    public CheckBox(Context ctx, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(ctx, attrs, defStyleAttr, defStyleRes);
    }

    @Deprecated
    public void setOnCheckedChangeListener(OnCheckedChangeListener l) { mLegacyListener = l; }

    @Override
    protected void onCheckedChangedInternal(boolean checked) {
        if (mLegacyListener != null) mLegacyListener.onCheckedChanged(this, checked);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cy = getHeight() * 0.5f;
        mBoxPaint.setStyle(Paint.Style.FILL);
        mBoxPaint.setColor(mChecked ? 0xFF3B82F6 : 0xFF374151);
        canvas.drawRoundRect(6, cy - 10, 26, cy + 10, 4f, 4f, mBoxPaint);
        if (mChecked) {
            mBoxPaint.setColor(0xFFFFFFFF);
            mBoxPaint.setStrokeWidth(2.5f);
            canvas.drawLine(10, cy, 15, cy + 5, mBoxPaint);
            canvas.drawLine(15, cy + 5, 22, cy - 5, mBoxPaint);
        }
        super.onDraw(canvas);
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return CheckBox.class.getName();
    }
}
