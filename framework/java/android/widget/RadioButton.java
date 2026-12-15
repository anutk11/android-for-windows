package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;

/**
 * Clean-room AOSP-conformant android.widget.RadioButton extending CompoundButton.
 */
public class RadioButton extends CompoundButton {
    private final Paint mRadioPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public RadioButton(Context context) { super(context); }
    public RadioButton(Context context, AttributeSet attrs) { super(context, attrs); }
    public RadioButton(Context context, AttributeSet attrs, int defStyleAttr) { super(context, attrs, defStyleAttr); }
    public RadioButton(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    public void toggle() {
        if (!isChecked()) super.toggle();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cy = getHeight() * 0.5f;
        mRadioPaint.setStyle(Paint.Style.STROKE);
        mRadioPaint.setStrokeWidth(2f);
        mRadioPaint.setColor(mChecked ? 0xFF3B82F6 : 0xFF6B7280);
        canvas.drawCircle(16f, cy, 9f, mRadioPaint);
        if (mChecked) {
            mRadioPaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(16f, cy, 5f, mRadioPaint);
        }
        super.onDraw(canvas);
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return RadioButton.class.getName();
    }
}
