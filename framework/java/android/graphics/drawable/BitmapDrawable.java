package android.graphics.drawable;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;

public class BitmapDrawable extends Drawable {
    private final Bitmap mBitmap;

    public BitmapDrawable(Bitmap bitmap) { mBitmap = bitmap; }
    public BitmapDrawable(Resources res, Bitmap bitmap) { mBitmap = bitmap; }
    public Bitmap getBitmap() { return mBitmap; }

    @Override public int getIntrinsicWidth() { return mBitmap != null ? mBitmap.getWidth() : -1; }
    @Override public int getIntrinsicHeight() { return mBitmap != null ? mBitmap.getHeight() : -1; }

    @Override
    public void draw(Canvas canvas) {
        if (mBitmap == null || canvas == null) return;
        Rect b = getBounds();
        if (b != null && b.width() > 0 && b.height() > 0) {
            canvas.drawBitmap(mBitmap, null, b, null);
        } else {
            canvas.drawBitmap(mBitmap, b != null ? b.left : 0f, b != null ? b.top : 0f, null);
        }
    }
}
