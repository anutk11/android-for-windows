package android.graphics;

import com.afw.AfwHost;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;

/** Decodes PNG, JPEG, GIF, BMP, ICO, and WebP via Windows Imaging Component (WIC). */
public class BitmapFactory {
    public static class Options {
        public Bitmap inBitmap;
        public boolean inMutable = false;
        public boolean inJustDecodeBounds = false;
        public int inSampleSize = 1;
        public Bitmap.Config inPreferredConfig = Bitmap.Config.ARGB_8888;
        public ColorSpace inPreferredColorSpace;
        public boolean inPremultiplied = true;
        public boolean inDither = false;
        public int inDensity = 0;
        public int inTargetDensity = 0;
        public int inScreenDensity = 0;
        public boolean inScaled = true;
        public boolean inPurgeable = false;
        public boolean inInputShareable = false;
        public boolean inPreferQualityOverSpeed = false;
        public byte[] inTempStorage;
        public boolean mCancel = false;
        public int outWidth;
        public int outHeight;
        public String outMimeType;
        public Bitmap.Config outConfig;
        public ColorSpace outColorSpace;
        public void requestCancelDecode() { mCancel = true; }
    }

    public static Bitmap decodeByteArray(byte[] data, int offset, int length) {
        return decodeByteArray(data, offset, length, null);
    }

    public static Bitmap decodeByteArray(byte[] data, int offset, int length, Options opts) {
        if (data == null || length <= 0 || offset < 0 || offset + length > data.length) return null;
        byte[] slice = (offset == 0 && length == data.length) ? data : new byte[length];
        if (slice != data) System.arraycopy(data, offset, slice, 0, length);
        int[] wh = new int[2];
        int[] px = AfwHost.decodeImage(slice, wh);
        if (px == null || wh[0] <= 0 || wh[1] <= 0) return null;
        if (opts != null) {
            opts.outWidth = wh[0];
            opts.outHeight = wh[1];
            opts.outMimeType = "image/png";
            opts.outConfig = Bitmap.Config.ARGB_8888;
            opts.outColorSpace = ColorSpace.get(ColorSpace.Named.SRGB);
        }
        if (opts != null && opts.inJustDecodeBounds) return null;
        return Bitmap.createBitmap(px, wh[0], wh[1], Bitmap.Config.ARGB_8888);
    }

    public static Bitmap decodeStream(InputStream is) {
        return decodeStream(is, null, null);
    }

    public static Bitmap decodeStream(InputStream is, Rect outPadding, Options opts) {
        if (is == null) return null;
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) out.write(buf, 0, n);
            byte[] all = out.toByteArray();
            return decodeByteArray(all, 0, all.length, opts);
        } catch (Throwable t) {
            return null;
        }
    }

    public static Bitmap decodeFile(String pathName) {
        return decodeFile(pathName, null);
    }

    public static Bitmap decodeFile(String pathName, Options opts) {
        if (pathName == null) return null;
        try (FileInputStream fis = new FileInputStream(pathName)) {
            return decodeStream(fis, null, opts);
        } catch (Throwable t) {
            return null;
        }
    }

    public static Bitmap decodeResource(android.content.res.Resources res, int id) {
        return decodeResource(res, id, null);
    }

    public static Bitmap decodeResource(android.content.res.Resources res, int id, Options opts) {
        if (res == null || id == 0) return null;
        try (InputStream is = res.openRawResource(id)) {
            return decodeStream(is, null, opts);
        } catch (Throwable t) {
            return null;
        }
    }
}
