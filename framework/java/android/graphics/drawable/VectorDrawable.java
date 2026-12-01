package android.graphics.drawable;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.AttributeSet;
import java.io.IOException;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

/**
 * Pure-Java android.graphics.drawable.VectorDrawable overriding native Skia VectorDrawable
 * in Android 14 framework.jar. Satisfies AppCompat ResourceManagerInternal.checkVectorDrawableSetup()
 * (abc_vector_test) and renders clean vector placeholders/icons.
 */
public class VectorDrawable extends Drawable {
    private int mWidth = 24;
    private int mHeight = 24;
    private int mTintColor = 0xFFFFFFFF;

    public VectorDrawable() {}

    public VectorDrawable(int width, int height, int tintColor) {
        mWidth = width > 0 ? width : 24;
        mHeight = height > 0 ? height : 24;
        mTintColor = tintColor;
    }

    @Override
    public void draw(Canvas canvas) {
        if (canvas == null) return;
        Rect b = getBounds();
        if (b == null || b.isEmpty()) return;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(mTintColor);
        p.setAlpha(Math.min(mAlpha, 96));
        float pad = Math.min(b.width(), b.height()) * 0.2f;
        canvas.drawRoundRect(b.left + pad, b.top + pad, b.right - pad, b.bottom - pad, 4f, 4f, p);
    }

    @Override public int getIntrinsicWidth() { return mWidth; }
    @Override public int getIntrinsicHeight() { return mHeight; }

    @Override
    public void setTint(int tintColor) {
        super.setTint(tintColor);
        mTintColor = tintColor;
    }

    @Override
    public void inflate(Resources r, XmlPullParser parser, AttributeSet attrs, Resources.Theme theme)
            throws XmlPullParserException, IOException {
        super.inflate(r, parser, attrs, theme);
    }
}
