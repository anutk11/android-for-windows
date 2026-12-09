package com.afw;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.Arrays;

/**
 * Virtual camera frame producer for Android-for-Windows.
 * Allows banking / check-deposit / document-scanner apps to receive a sharp, flat
 * scanned image chosen from the user's PC (or AFW_CAMERA_IMAGE) as a live camera stream
 * (ARGB_8888 preview, NV21 YUV 4:2:0 frames for OCR/edge detection, and still JPEG/image capture).
 */
public final class AfwCameraSource {
    private static final int MAX_IMAGE_BYTES = 32 * 1024 * 1024; // 32 MiB safety cap
    private static final int MAX_DIM = 8192;
    private static final long MAX_PIXELS = 33_554_432L; // 32 MP

    private final byte[] mRawBytes;
    private final boolean mIsJpeg;
    private final int[] mSrcPixels;
    private final int mSrcW;
    private final int mSrcH;

    private AfwCameraSource(byte[] rawBytes, boolean isJpeg, int[] srcPixels, int srcW, int srcH) {
        mRawBytes = rawBytes;
        mIsJpeg = isJpeg;
        mSrcPixels = srcPixels;
        mSrcW = srcW;
        mSrcH = srcH;
    }

    /**
     * Opens a virtual camera source by checking AFW_CAMERA_IMAGE or prompting the user
     * via the Windows file picker (AfwHost.pickFile). Returns null if the user cancels
     * or if the selected file is invalid / unreadable.
     */
    public static AfwCameraSource openFromUserOrEnv() {
        String path = System.getenv("AFW_CAMERA_IMAGE");
        if (path == null || path.trim().isEmpty()) {
            try {
                path = AfwHost.pickFile("image/*");
            } catch (Throwable ignored) {
                path = null;
            }
        }
        if (path == null || path.trim().isEmpty()) return null;
        return fromFile(new File(path.trim()));
    }

    public static AfwCameraSource fromFile(File file) {
        if (file == null || !file.isFile() || !file.canRead()) return null;
        long len = file.length();
        if (len <= 0 || len > MAX_IMAGE_BYTES) return null;
        byte[] bytes;
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream((int) len)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (out.size() + n > MAX_IMAGE_BYTES) return null;
                out.write(buf, 0, n);
            }
            bytes = out.toByteArray();
        } catch (Throwable t) {
            return null;
        }
        return fromEncodedBytes(bytes);
    }

    public static AfwCameraSource fromEncodedBytes(byte[] bytes) {
        if (bytes == null || bytes.length < 4 || bytes.length > MAX_IMAGE_BYTES) return null;
        int[] wh = new int[2];
        int[] px = null;
        try {
            px = AfwHost.decodeImage(bytes, wh);
        } catch (Throwable ignored) {}
        if (px == null || wh[0] <= 0 || wh[1] <= 0) return null;
        long needed = (long) wh[0] * (long) wh[1];
        if (needed <= 0 || needed > MAX_PIXELS || needed > px.length) {
            return null;
        }
        boolean isJpeg = (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8;
        return new AfwCameraSource(bytes, isJpeg, px, wh[0], wh[1]);
    }

    /** Creates an in-memory source from raw ARGB pixels (for tests or fallback). */
    public static AfwCameraSource fromArgb(int[] argb, int width, int height) {
        if (argb == null || width <= 0 || height <= 0) return null;
        long needed = (long) width * (long) height;
        if (needed <= 0 || needed > MAX_PIXELS || needed > argb.length) return null;
        int[] copy = Arrays.copyOf(argb, (int) needed);
        return new AfwCameraSource(null, false, copy, width, height);
    }

    public int getSourceWidth() { return mSrcW; }
    public int getSourceHeight() { return mSrcH; }

    private static int clampDim(int d, int minVal) {
        if (d < minVal) return minVal;
        if (d > MAX_DIM) return MAX_DIM;
        return d;
    }

    private static int[] clampPair(int dstW, int dstH, int minVal, boolean even) {
        int w = clampDim(dstW, minVal);
        int h = clampDim(dstH, minVal);
        if (even) { w &= ~1; h &= ~1; if (w < 2) w = 2; if (h < 2) h = 2; }
        if ((long) w * (long) h > MAX_PIXELS) {
            double scale = Math.sqrt((double) MAX_PIXELS / ((double) w * (double) h));
            w = Math.max(minVal, (int) (w * scale));
            h = Math.max(minVal, (int) (h * scale));
            if (even) { w &= ~1; h &= ~1; if (w < 2) w = 2; if (h < 2) h = 2; }
        }
        return new int[]{ w, h };
    }

    /**
     * Produces a letterboxed ARGB_8888 frame of size (dstW x dstH) preserving the
     * original aspect ratio (centered on black) so scanned checks are never distorted.
     */
    public int[] renderLetterboxedArgb(int dstW, int dstH) {
        int[] dims = clampPair(dstW, dstH, 1, false);
        int w = dims[0];
        int h = dims[1];
        int[] out = new int[w * h];
        Arrays.fill(out, 0xFF000000);

        double scaleX = (double) w / (double) mSrcW;
        double scaleY = (double) h / (double) mSrcH;
        double scale = Math.min(scaleX, scaleY);
        int drawW = Math.max(1, Math.min(w, (int) Math.round(mSrcW * scale)));
        int drawH = Math.max(1, Math.min(h, (int) Math.round(mSrcH * scale)));
        int offX = (w - drawW) / 2;
        int offY = (h - drawH) / 2;

        for (int y = 0; y < drawH; y++) {
            int sy = Math.min(mSrcH - 1, (int) ((long) y * mSrcH / drawH));
            int sRow = sy * mSrcW;
            int dRow = (offY + y) * w + offX;
            for (int x = 0; x < drawW; x++) {
                int sx = Math.min(mSrcW - 1, (int) ((long) x * mSrcW / drawW));
                out[dRow + x] = 0xFF000000 | mSrcPixels[sRow + sx];
            }
        }
        return out;
    }

    /**
     * Converts a letterboxed (dstW x dstH) frame into Android's standard NV21 (YUV 4:2:0
     * semi-planar, Y plane followed by interleaved V, U pairs) for Camera preview & OCR/ML analysis.
     */
    public byte[] renderNv21(int dstW, int dstH) {
        int[] dims = clampPair(dstW, dstH, 2, true);
        int w = dims[0];
        int h = dims[1];
        int[] argb = renderLetterboxedArgb(w, h);
        return argbToNv21(argb, w, h);
    }

    public static byte[] argbToNv21(int[] argb, int width, int height) {
        if (argb == null || width <= 0 || height <= 0) return new byte[0];
        long frameSizeL = (long) width * (long) height;
        if (frameSizeL <= 0 || frameSizeL > MAX_PIXELS || frameSizeL > argb.length) return new byte[0];
        long totalL = frameSizeL + (frameSizeL / 2L);
        if (totalL > Integer.MAX_VALUE) return new byte[0];
        int frameSize = (int) frameSizeL;
        byte[] nv21 = new byte[(int) totalL];
        int yIndex = 0;
        int uvIndex = frameSize;

        for (int j = 0; j < height; j++) {
            int row = j * width;
            for (int i = 0; i < width; i++) {
                int c = argb[row + i];
                int r = (c >>> 16) & 0xFF;
                int g = (c >>> 8) & 0xFF;
                int b = c & 0xFF;

                int y = ((66 * r + 129 * g + 25 * b + 128) >> 8) + 16;
                nv21[yIndex++] = (byte) clampByte(y);

                if ((j & 1) == 0 && (i & 1) == 0 && uvIndex + 1 < nv21.length) {
                    int v = ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128;
                    int u = ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128;
                    nv21[uvIndex++] = (byte) clampByte(v);
                    nv21[uvIndex++] = (byte) clampByte(u);
                }
            }
        }
        return nv21;
    }

    private static int clampByte(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    /** Returns encoded still-capture bytes (original JPEG if JPEG, otherwise 24-bit BMP fallback). */
    public byte[] getStillImageBytes(int targetW, int targetH) {
        if (mIsJpeg && mRawBytes != null) {
            return Arrays.copyOf(mRawBytes, mRawBytes.length);
        }
        int[] dims = clampPair(targetW, targetH, 1, false);
        int w = dims[0];
        int h = dims[1];
        int[] px = renderLetterboxedArgb(w, h);
        return encodeBmp24(px, w, h);
    }

    public void drawPreviewToCanvas(Canvas canvas, int dstW, int dstH) {
        if (canvas == null || dstW <= 0 || dstH <= 0) return;
        int[] dims = clampPair(dstW, dstH, 1, false);
        int w = dims[0];
        int h = dims[1];
        int[] argb = renderLetterboxedArgb(w, h);
        Bitmap bmp = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
        canvas.drawBitmap(bmp, new Rect(0, 0, w, h), new Rect(0, 0, dstW, dstH), null);
    }

    private static byte[] encodeBmp24(int[] argb, int w, int h) {
        long rowStrideL = (((long) w * 3L) + 3L) & ~3L;
        long pixelBytesL = rowStrideL * (long) h;
        long fileSizeL = 54L + pixelBytesL;
        if (pixelBytesL <= 0 || fileSizeL > 128L * 1024L * 1024L) return new byte[0];
        int rowStride = (int) rowStrideL;
        int pixelBytes = (int) pixelBytesL;
        int fileSize = (int) fileSizeL;
        byte[] bmp = new byte[fileSize];
        bmp[0] = 'B'; bmp[1] = 'M';
        putLe32(bmp, 2, fileSize);
        putLe32(bmp, 10, 54);
        putLe32(bmp, 14, 40);
        putLe32(bmp, 18, w);
        putLe32(bmp, 22, h);
        bmp[26] = 1; bmp[28] = 24;
        putLe32(bmp, 34, pixelBytes);
        for (int y = 0; y < h; y++) {
            int srcRow = (h - 1 - y) * w;
            int dstRow = 54 + y * rowStride;
            for (int x = 0; x < w; x++) {
                int c = argb[srcRow + x];
                bmp[dstRow + x * 3] = (byte) (c & 0xFF);
                bmp[dstRow + x * 3 + 1] = (byte) ((c >>> 8) & 0xFF);
                bmp[dstRow + x * 3 + 2] = (byte) ((c >>> 16) & 0xFF);
            }
        }
        return bmp;
    }

    private static void putLe32(byte[] buf, int off, int val) {
        buf[off] = (byte) (val & 0xFF);
        buf[off + 1] = (byte) ((val >>> 8) & 0xFF);
        buf[off + 2] = (byte) ((val >>> 16) & 0xFF);
        buf[off + 3] = (byte) ((val >>> 24) & 0xFF);
    }
}
