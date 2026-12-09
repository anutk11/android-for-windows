package android.graphics.drawable;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;

/**
 * Full-featured Android GradientDrawable supporting RECTANGLE, OVAL, LINE, RING shapes,
 * per-corner radii, ColorStateList fill & stroke, and real multi-stop LINEAR/RADIAL gradients.
 */
public class GradientDrawable extends Drawable {
    public static final int RECTANGLE = 0;
    public static final int OVAL = 1;
    public static final int LINE = 2;
    public static final int RING = 3;

    public static final int LINEAR_GRADIENT = 0;
    public static final int RADIAL_GRADIENT = 1;
    public static final int SWEEP_GRADIENT = 2;

    public enum Orientation {
        TOP_BOTTOM,
        TR_BL,
        RIGHT_LEFT,
        BR_TL,
        BOTTOM_TOP,
        BL_TR,
        LEFT_RIGHT,
        TL_BR
    }

    private int mShape = RECTANGLE;
    private int mGradientType = LINEAR_GRADIENT;
    private Orientation mOrientation = Orientation.TOP_BOTTOM;
    private int mColor = 0;
    private ColorStateList mColorStateList;
    private int[] mGradientColors;
    private float[] mGradientOffsets;
    private float mCenterX = 0.5f;
    private float mCenterY = 0.5f;
    private float mGradientRadius = 0.5f;
    private int mStrokeWidth = 0;
    private int mStrokeColor = 0;
    private ColorStateList mStrokeColorStateList;
    private float mRadius = 0f;
    private float[] mCornerRadii;
    private int mIntrinsicWidth = -1;
    private int mIntrinsicHeight = -1;
    private int mInnerRadius = -1;
    private float mInnerRadiusRatio = 3.0f;
    private int mThickness = -1;
    private float mThicknessRatio = 9.0f;
    private boolean mUseLevel = false;
    private Rect mPadding;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public GradientDrawable() {}

    public GradientDrawable(Orientation orientation, int[] colors) {
        if (orientation != null) mOrientation = orientation;
        setColors(colors);
    }

    public void setColor(int argb) {
        mColor = argb;
        mColorStateList = ColorStateList.valueOf(argb);
        mGradientColors = null;
    }

    public void setColor(ColorStateList colorStateList) {
        mColorStateList = colorStateList;
        mGradientColors = null;
        if (colorStateList != null) {
            mColor = colorStateList.getColorForState(getState(), colorStateList.getDefaultColor());
        } else {
            mColor = 0;
        }
    }

    public ColorStateList getColor() {
        return mColorStateList;
    }

    public void setColors(int[] colors) {
        setColors(colors, null);
    }

    public void setColors(int[] colors, float[] offsets) {
        mGradientColors = (colors != null && colors.length > 0) ? colors.clone() : null;
        mGradientOffsets = (offsets != null) ? offsets.clone() : null;
        if (mGradientColors != null && mGradientColors.length == 1) {
            mColor = mGradientColors[0];
        }
    }

    public int[] getColors() {
        return mGradientColors != null ? mGradientColors.clone() : null;
    }

    public void setOrientation(Orientation orientation) {
        if (orientation != null) mOrientation = orientation;
    }

    public Orientation getOrientation() { return mOrientation; }

    public void setGradientType(int gradient) { mGradientType = gradient; }
    public int getGradientType() { return mGradientType; }
    public void setGradientCenter(float x, float y) { mCenterX = x; mCenterY = y; }
    public float getGradientCenterX() { return mCenterX; }
    public float getGradientCenterY() { return mCenterY; }
    public void setGradientRadius(float gradientRadius) { mGradientRadius = gradientRadius; }
    public float getGradientRadius() { return mGradientRadius; }
    public void setUseLevel(boolean useLevel) { mUseLevel = useLevel; }
    public boolean getUseLevel() { return mUseLevel; }

    public void setCornerRadius(float radius) {
        mRadius = Math.max(0f, radius);
        mCornerRadii = null;
    }

    public float getCornerRadius() { return mRadius; }

    public void setCornerRadii(float[] radii) {
        mCornerRadii = (radii != null && radii.length >= 8) ? radii.clone() : null;
        if (mCornerRadii != null) mRadius = mCornerRadii[0];
    }

    public float[] getCornerRadii() {
        return mCornerRadii != null ? mCornerRadii.clone() : null;
    }

    public void setShape(int shape) { mShape = shape; }
    public int getShape() { return mShape; }

    public void setSize(int width, int height) {
        mIntrinsicWidth = width;
        mIntrinsicHeight = height;
    }

    @Override public int getIntrinsicWidth() { return mIntrinsicWidth; }
    @Override public int getIntrinsicHeight() { return mIntrinsicHeight; }

    public void setStroke(int width, int color) {
        mStrokeWidth = width;
        mStrokeColor = color;
        mStrokeColorStateList = ColorStateList.valueOf(color);
    }

    public void setStroke(int width, ColorStateList colorStateList) {
        mStrokeWidth = width;
        mStrokeColorStateList = colorStateList;
        mStrokeColor = (colorStateList != null)
            ? colorStateList.getColorForState(getState(), colorStateList.getDefaultColor()) : 0;
    }

    public void setStroke(int width, int color, float dashWidth, float dashGap) {
        setStroke(width, color);
    }

    public void setStroke(int width, ColorStateList colorStateList, float dashWidth, float dashGap) {
        setStroke(width, colorStateList);
    }

    public void setInnerRadius(int innerRadius) { mInnerRadius = innerRadius; }
    public int getInnerRadius() { return mInnerRadius; }
    public void setInnerRadiusRatio(float innerRadiusRatio) { mInnerRadiusRatio = innerRadiusRatio; }
    public float getInnerRadiusRatio() { return mInnerRadiusRatio; }
    public void setThickness(int thickness) { mThickness = thickness; }
    public int getThickness() { return mThickness; }
    public void setThicknessRatio(float thicknessRatio) { mThicknessRatio = thicknessRatio; }
    public float getThicknessRatio() { return mThicknessRatio; }

    public void setPadding(int left, int top, int right, int bottom) {
        if (mPadding == null) mPadding = new Rect();
        mPadding.set(left, top, right, bottom);
    }

    @Override
    public boolean getPadding(Rect padding) {
        if (mPadding != null && padding != null) {
            padding.set(mPadding);
            return true;
        }
        return super.getPadding(padding);
    }

    @Override
    public boolean isStateful() {
        return super.isStateful()
            || (mColorStateList != null && mColorStateList.isStateful())
            || (mStrokeColorStateList != null && mStrokeColorStateList.isStateful());
    }

    @Override
    protected boolean onStateChange(int[] stateSet) {
        boolean changed = false;
        if (mColorStateList != null) {
            int nc = mColorStateList.getColorForState(stateSet, mColor);
            if (nc != mColor) { mColor = nc; changed = true; }
        }
        if (mStrokeColorStateList != null) {
            int ns = mStrokeColorStateList.getColorForState(stateSet, mStrokeColor);
            if (ns != mStrokeColor) { mStrokeColor = ns; changed = true; }
        }
        return changed;
    }

    private int applyAlpha(int color) {
        if (mAlpha >= 255) return color;
        int a = (((color >>> 24) & 0xFF) * mAlpha) / 255;
        return (a << 24) | (color & 0x00FFFFFF);
    }

    private static int lerpColor(int c0, int c1, float t) {
        if (t <= 0f) return c0;
        if (t >= 1f) return c1;
        int a0 = (c0 >>> 24) & 0xFF, r0 = (c0 >>> 16) & 0xFF, g0 = (c0 >>> 8) & 0xFF, b0 = c0 & 0xFF;
        int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >>> 16) & 0xFF, g1 = (c1 >>> 8) & 0xFF, b1 = c1 & 0xFF;
        int a = Math.round(a0 + (a1 - a0) * t);
        int r = Math.round(r0 + (r1 - r0) * t);
        int g = Math.round(g0 + (g1 - g0) * t);
        int b = Math.round(b0 + (b1 - b0) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private int sampleGradient(float t) {
        int[] cols = mGradientColors;
        if (cols == null || cols.length == 0) return mColor;
        if (cols.length == 1) return cols[0];
        t = Math.max(0f, Math.min(1f, t));
        float scaled = t * (cols.length - 1);
        int idx = Math.min(cols.length - 2, (int) scaled);
        return lerpColor(cols[idx], cols[idx + 1], scaled - idx);
    }

    private void drawGradientFill(Canvas canvas, RectF rf) {
        float w = rf.width(), h = rf.height();
        if (w <= 0f || h <= 0f) return;
        if (canvas.isHardwareAccelerated() && mGradientColors != null && mGradientColors.length >= 2) {
            int n = Math.min(mGradientColors.length, 16);
            int[] cols = new int[n];
            for (int i = 0; i < n; i++) cols[i] = applyAlpha(mGradientColors[i]);
            float rx = (mShape == OVAL) ? -1f : (mCornerRadii != null ? mCornerRadii[0] : mRadius);
            float ry = (mShape == OVAL) ? -1f : (mCornerRadii != null ? mCornerRadii[1] : mRadius);
            if (mGradientType == RADIAL_GRADIENT) {
                float cx = rf.left + w * mCenterX;
                float cy = rf.top + h * mCenterY;
                float maxR = mGradientRadius > 1.5f ? mGradientRadius : (Math.max(w, h) * Math.max(0.25f, mGradientRadius));
                canvas.drawGradientRoundRect(com.afw.AfwDisplayList.GRAD_RADIAL, cols, mGradientOffsets,
                    rf.left, rf.top, rf.right, rf.bottom, rx, ry, cx, cy, maxR, maxR);
                return;
            }
            float gx0 = rf.left, gy0 = rf.top, gx1 = rf.left, gy1 = rf.bottom;
            if (mOrientation == Orientation.BOTTOM_TOP) { gx0 = rf.left; gy0 = rf.bottom; gx1 = rf.left; gy1 = rf.top; }
            else if (mOrientation == Orientation.LEFT_RIGHT) { gx0 = rf.left; gy0 = rf.top; gx1 = rf.right; gy1 = rf.top; }
            else if (mOrientation == Orientation.RIGHT_LEFT) { gx0 = rf.right; gy0 = rf.top; gx1 = rf.left; gy1 = rf.top; }
            else if (mOrientation == Orientation.TL_BR) { gx0 = rf.left; gy0 = rf.top; gx1 = rf.right; gy1 = rf.bottom; }
            else if (mOrientation == Orientation.BR_TL) { gx0 = rf.right; gy0 = rf.bottom; gx1 = rf.left; gy1 = rf.top; }
            else if (mOrientation == Orientation.TR_BL) { gx0 = rf.right; gy0 = rf.top; gx1 = rf.left; gy1 = rf.bottom; }
            else if (mOrientation == Orientation.BL_TR) { gx0 = rf.left; gy0 = rf.bottom; gx1 = rf.right; gy1 = rf.top; }
            canvas.drawGradientRoundRect(com.afw.AfwDisplayList.GRAD_LINEAR, cols, mGradientOffsets,
                rf.left, rf.top, rf.right, rf.bottom, rx, ry, gx0, gy0, gx1, gy1);
            return;
        }
        mPaint.setStyle(Paint.Style.FILL);
        if (mGradientType == RADIAL_GRADIENT) {
            float cx = rf.left + w * mCenterX;
            float cy = rf.top + h * mCenterY;
            float maxR = mGradientRadius > 1.5f ? mGradientRadius : (Math.max(w, h) * Math.max(0.25f, mGradientRadius));
            int steps = Math.max(8, Math.min(32, Math.round(maxR / 4f)));
            canvas.save();
            canvas.clipRect(rf);
            for (int i = steps; i >= 1; i--) {
                float frac = (float) i / steps;
                mPaint.setColor(applyAlpha(sampleGradient(frac)));
                canvas.drawCircle(cx, cy, maxR * frac, mPaint);
            }
            canvas.restore();
            return;
        }
        // Linear gradient across strips (clipped cleanly to bounds)
        boolean horiz = (mOrientation == Orientation.LEFT_RIGHT || mOrientation == Orientation.RIGHT_LEFT);
        boolean reverse = (mOrientation == Orientation.BOTTOM_TOP || mOrientation == Orientation.RIGHT_LEFT
                || mOrientation == Orientation.BR_TL || mOrientation == Orientation.BL_TR);
        int steps = Math.max(12, Math.min(48, Math.round((horiz ? w : h) / 4f)));
        canvas.save();
        canvas.clipRect(rf);
        for (int i = 0; i < steps; i++) {
            float t0 = (float) i / steps;
            float t1 = (float) (i + 1) / steps;
            float tm = (t0 + t1) * 0.5f;
            int col = applyAlpha(sampleGradient(reverse ? (1f - tm) : tm));
            mPaint.setColor(col);
            if (horiz) {
                canvas.drawRect(rf.left + w * t0, rf.top, rf.left + w * t1 + 0.5f, rf.bottom, mPaint);
            } else {
                canvas.drawRect(rf.left, rf.top + h * t0, rf.right, rf.top + h * t1 + 0.5f, mPaint);
            }
        }
        canvas.restore();
    }

    @Override
    public void draw(Canvas canvas) {
        if (canvas == null || mBounds == null || mBounds.isEmpty()) return;
        RectF rf = new RectF(mBounds);

        if (mShape == LINE) {
            if (mStrokeWidth > 0 && (mStrokeColor >>> 24) != 0) {
                mPaint.setStyle(Paint.Style.STROKE);
                mPaint.setStrokeWidth(mStrokeWidth);
                mPaint.setColor(applyAlpha(mStrokeColor));
                float cy = rf.centerY();
                canvas.drawLine(rf.left, cy, rf.right, cy, mPaint);
            }
            return;
        }

        if (mShape == RING) {
            float minDim = Math.min(rf.width(), rf.height());
            float thick = (mThickness > 0) ? mThickness : (minDim / Math.max(1f, mThicknessRatio));
            float inner = (mInnerRadius > 0) ? mInnerRadius : (minDim / Math.max(1f, mInnerRadiusRatio));
            int c = (mGradientColors != null && mGradientColors.length > 0) ? mGradientColors[0] : mColor;
            if ((c >>> 24) != 0) {
                mPaint.setStyle(Paint.Style.STROKE);
                mPaint.setStrokeWidth(Math.max(1f, thick));
                mPaint.setColor(applyAlpha(c));
                canvas.drawCircle(rf.centerX(), rf.centerY(), inner + thick * 0.5f, mPaint);
            }
            return;
        }

        // Fill
        if (mGradientColors != null && mGradientColors.length >= 2) {
            drawGradientFill(canvas, rf);
        } else {
            int fillCol = (mGradientColors != null && mGradientColors.length == 1) ? mGradientColors[0] : mColor;
            if ((fillCol >>> 24) != 0) {
                mPaint.setStyle(Paint.Style.FILL);
                mPaint.setColor(applyAlpha(fillCol));
                if (mShape == OVAL) {
                    canvas.drawOval(rf, mPaint);
                } else if (mCornerRadii != null) {
                    Path p = new Path();
                    p.addRoundRect(rf, mCornerRadii, Path.Direction.CW);
                    canvas.drawPath(p, mPaint);
                } else if (mRadius > 0f) {
                    canvas.drawRoundRect(rf, mRadius, mRadius, mPaint);
                } else {
                    canvas.drawRect(rf, mPaint);
                }
            }
        }

        // Stroke
        if (mStrokeWidth > 0 && (mStrokeColor >>> 24) != 0) {
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(mStrokeWidth);
            mPaint.setColor(applyAlpha(mStrokeColor));
            if (mShape == OVAL) {
                canvas.drawOval(rf, mPaint);
            } else if (mCornerRadii != null) {
                Path p = new Path();
                p.addRoundRect(rf, mCornerRadii, Path.Direction.CW);
                canvas.drawPath(p, mPaint);
            } else if (mRadius > 0f) {
                canvas.drawRoundRect(rf, mRadius, mRadius, mPaint);
            } else {
                canvas.drawRect(rf, mPaint);
            }
        }
    }
}
