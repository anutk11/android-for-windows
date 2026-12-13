package android.text;

import android.graphics.Paint;

/**
 * JVM test adapter only: android.jar's TextPaint constructor throws Stub!.
 * Delegate to the actual AFW Paint implementation so TextView tests exercise
 * its production setters, measurement and invalidation. Not packaged in APKs.
 */
public class TextPaint extends Paint {
    public TextPaint() { super(); }
    public TextPaint(int flags) { super(flags); }
    public TextPaint(Paint paint) { super(paint); }
}
