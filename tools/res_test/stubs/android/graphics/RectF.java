package android.graphics;

public class RectF {
    public float left, top, right, bottom;
    public RectF() {}
    public RectF(float l, float t, float r, float b) { left = l; top = t; right = r; bottom = b; }
    public RectF(RectF r) { if (r != null) set(r); }
    public RectF(Rect r) { if (r != null) set(r.left, r.top, r.right, r.bottom); }
    public void set(float l, float t, float r, float b) { left = l; top = t; right = r; bottom = b; }
    public void set(RectF r) { left = r.left; top = r.top; right = r.right; bottom = r.bottom; }
    public void setEmpty() { left = top = right = bottom = 0f; }
    public boolean isEmpty() { return left >= right || top >= bottom; }
    public float width() { return right - left; }
    public float height() { return bottom - top; }
    public float centerX() { return (left + right) * 0.5f; }
    public float centerY() { return (top + bottom) * 0.5f; }
    public void inset(float dx, float dy) { left += dx; top += dy; right -= dx; bottom -= dy; }
    public void offset(float dx, float dy) { left += dx; top += dy; right += dx; bottom += dy; }
}
