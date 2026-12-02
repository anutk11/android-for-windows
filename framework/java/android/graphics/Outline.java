package android.graphics;

/** Pure-Java Outline replacing native libandroid_runtime Outline (avoids Path.mNativePath JNI). */
public final class Outline {
    public static final int MODE_EMPTY = 0;
    public static final int MODE_ROUND_RECT = 1;
    public static final int MODE_PATH = 2;

    public int mMode = MODE_EMPTY;
    public Path mPath;
    public final Rect mRect = new Rect();
    public float mRadius = Float.NEGATIVE_INFINITY;
    public float mAlpha = 0f;

    public Outline() {}

    public Outline(Outline src) {
        set(src);
    }

    public void setEmpty() {
        if (mPath != null) mPath.rewind();
        mMode = MODE_EMPTY;
        mRect.setEmpty();
        mRadius = Float.NEGATIVE_INFINITY;
    }

    public boolean isEmpty() {
        return mMode == MODE_EMPTY;
    }

    public boolean canClip() {
        return mMode != MODE_PATH;
    }

    public void setAlpha(float alpha) {
        mAlpha = Math.max(0f, Math.min(1f, alpha));
    }

    public float getAlpha() {
        return mAlpha;
    }

    public void set(Outline src) {
        if (src == this) return;
        if (src == null) { setEmpty(); return; }
        mMode = src.mMode;
        if (src.mMode == MODE_PATH) {
            if (mPath == null) mPath = new Path();
            mPath.set(src.mPath);
        }
        mRect.set(src.mRect);
        mRadius = src.mRadius;
        mAlpha = src.mAlpha;
    }

    public void setRect(int left, int top, int right, int bottom) {
        setRoundRect(left, top, right, bottom, 0.0f);
    }

    public void setRect(Rect rect) {
        if (rect == null) { setEmpty(); return; }
        setRect(rect.left, rect.top, rect.right, rect.bottom);
    }

    public void setRoundRect(int left, int top, int right, int bottom, float radius) {
        if (left >= right || top >= bottom) {
            setEmpty();
            return;
        }
        if (mMode == MODE_PATH && mPath != null) mPath.rewind();
        mMode = MODE_ROUND_RECT;
        mRect.set(left, top, right, bottom);
        mRadius = radius;
    }

    public void setRoundRect(Rect rect, float radius) {
        if (rect == null) { setEmpty(); return; }
        setRoundRect(rect.left, rect.top, rect.right, rect.bottom, radius);
    }

    public boolean getRect(Rect outRect) {
        if (mMode != MODE_ROUND_RECT) return false;
        if (outRect != null) outRect.set(mRect);
        return true;
    }

    public float getRadius() {
        return mRadius;
    }

    public void setOval(int left, int top, int right, int bottom) {
        if (left >= right || top >= bottom) {
            setEmpty();
            return;
        }
        if ((bottom - top) == (right - left)) {
            setRoundRect(left, top, right, bottom, (bottom - top) / 2.0f);
            return;
        }
        if (mPath == null) mPath = new Path();
        else mPath.rewind();
        mMode = MODE_PATH;
        mPath.addOval(new RectF(left, top, right, bottom), Path.Direction.CW);
        mRect.setEmpty();
        mRadius = Float.NEGATIVE_INFINITY;
    }

    public void setOval(Rect rect) {
        if (rect == null) { setEmpty(); return; }
        setOval(rect.left, rect.top, rect.right, rect.bottom);
    }

    @Deprecated
    public void setConvexPath(Path convexPath) {
        setPath(convexPath);
    }

    public void setPath(Path path) {
        if (path == null || path.isEmpty()) {
            setEmpty();
            return;
        }
        if (mPath == null) mPath = new Path();
        mPath.set(path);
        mMode = MODE_PATH;
        mRect.setEmpty();
        mRadius = Float.NEGATIVE_INFINITY;
    }

    public void offset(int dx, int dy) {
        if (mMode == MODE_ROUND_RECT) {
            mRect.offset(dx, dy);
        } else if (mMode == MODE_PATH && mPath != null) {
            mPath.offset(dx, dy);
        }
    }
}
