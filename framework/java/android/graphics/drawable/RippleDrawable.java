package android.graphics.drawable;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Outline;

/** Pure-Java RippleDrawable extending AFW's LayerDrawable without touching framework.jar's LayerState. */
public class RippleDrawable extends LayerDrawable {
    public static final int RADIUS_AUTO = -1;

    private ColorStateList mColor;
    private int mRadius = RADIUS_AUTO;
    private Drawable mMask;

    public RippleDrawable(ColorStateList color, Drawable content, Drawable mask) {
        super(content != null ? new Drawable[] { content } : new Drawable[0]);
        mColor = color != null ? color : ColorStateList.valueOf(0x33FFFFFF);
        mMask = mask;
    }

    public void setColor(ColorStateList color) {
        if (color != null) mColor = color;
    }

    public void setEffectColor(ColorStateList color) { setColor(color); }
    public ColorStateList getEffectColor() { return mColor; }

    public void setRadius(int radius) { mRadius = radius; }
    public int getRadius() { return mRadius; }

    @Override public boolean isStateful() { return true; }
    @Override public boolean isProjected() { return getNumberOfLayers() == 0; }

    @Override
    public void getOutline(Outline outline) {
        if (getNumberOfLayers() > 0 && getDrawable(0) != null) {
            getDrawable(0).getOutline(outline);
        } else {
            super.getOutline(outline);
        }
    }

    @Override
    public void draw(Canvas canvas) {
        super.draw(canvas);
    }
}
