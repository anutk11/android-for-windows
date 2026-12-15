package androidx.cardview.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.widget.FrameLayout;

public class CardView extends FrameLayout {
    private float mRadius = 12f;
    private int mCardBg = 0xFF1E293B;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public CardView(Context context) {
        super(context);
        setPadding(12, 12, 12, 12);
    }

    public void setRadius(float radius) { mRadius = radius; invalidate(); }
    public float getRadius() { return mRadius; }
    public void setCardBackgroundColor(int color) { mCardBg = color; invalidate(); }
    public void setCardElevation(float elevation) {}

    @Override
    protected void onDraw(Canvas canvas) {
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(mCardBg);
        canvas.drawRoundRect(0, 0, getWidth(), getHeight(), mRadius, mRadius, mPaint);
    }
}
