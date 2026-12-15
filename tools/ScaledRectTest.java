import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import java.util.Arrays;
import java.util.Random;

/** Compare scaled fills pixel-for-pixel to the pre-optimization polygon route. */
public final class ScaledRectTest {
    private static void reference(Canvas c, Paint p, float l, float t, float r, float b) {
        Path path = new Path();
        path.moveTo(l, t);
        path.lineTo(r, t);
        path.lineTo(r, b);
        path.lineTo(l, b);
        path.close();
        c.drawPath(path, p);
    }

    // Report, never gate on hosted JVM speed. Alternate order after warmup.
    private static void benchmark(boolean fast) {
        Bitmap bitmap = Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(1.25f, 1.5f);
        Paint paint = new Paint();
        paint.setColor(0xffaabbcc);
        long start = System.nanoTime();
        for (int i = 0; i < 100000; ++i) {
            float x = i % 17;
            if (fast) canvas.drawRect(x, 1, x + 16, 18, paint);
            else reference(canvas, paint, x, 1, x + 16, 18);
        }
        long elapsed = System.nanoTime() - start;
        System.out.println("ScaledRect JVM fast=" + fast + " ns_per_op=" + elapsed / 100000.0
                + " hash=" + Arrays.hashCode(bitmap.getPixelsArray()));
    }

    public static void main(String[] args) {
        Random random = new Random(3117);
        float[] scales = {-2f, -1f, -0.25f, 0f, 0.5f, 1.25f, 1.5f, 2f, 3.175f};
        Bitmap actual = Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888);
        Bitmap expected = Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888);
        Paint p = new Paint();
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 4096; ++i) {
            int bg = random.nextInt();
            actual.eraseColor(bg);
            expected.eraseColor(bg);
            int alpha = i % 3 == 0 ? 255 : i % 7 == 0 ? 0 : 118;
            p.setColor((alpha << 24) | 0x1379dc);
            float sx = scales[random.nextInt(scales.length)];
            float sy = scales[random.nextInt(scales.length)];
            float tx = 24 + (i % 2) * 0.5f, ty = 16 + (i % 3) * 0.5f;
            Canvas fast = new Canvas(actual), ref = new Canvas(expected);
            for (Canvas c : new Canvas[] {fast, ref}) {
                if (i % 4 != 0) c.clipRect(4, 3, 41, 29);
                c.translate(tx, ty);
                c.scale(sx, sy);
            }
            float x = (random.nextInt(257) - 128) / 4f;
            float y = (random.nextInt(161) - 80) / 4f;
            float r = i % 17 == 0 ? x : (random.nextInt(257) - 128) / 4f;
            float b = i % 19 == 0 ? y : (random.nextInt(161) - 80) / 4f;
            fast.drawRect(x, y, r, b, p);
            reference(ref, p, x, y, r, b);
            if (!Arrays.equals(actual.getPixelsArray(), expected.getPixelsArray())
                    || actual.getGenerationId() != expected.getGenerationId())
                throw new AssertionError("scaled fill mismatch at case " + i);
        }
        for (int j = 0; j < 6; j++) {
            benchmark(j % 2 == 0);
            benchmark(j % 2 != 0);
        }
        System.out.println("ScaledRectTest PASS (4096 pixel and generation comparisons)");
    }
}
