package android.text;

import android.graphics.Paint;

public class TextPaint extends Paint {
    public float density = 1.0f;
    public int linkColor = 0xFF0000FF;
    public int bgColor = 0;
    public int baselineShift = 0;

    public TextPaint() { super(); }
    public TextPaint(int flags) { super(flags); }
    public TextPaint(Paint p) { super(p); }
}
