package android.graphics;

import android.util.DisplayMetrics;
import java.io.OutputStream;
import java.util.Arrays;

public final class Bitmap implements android.os.Parcelable {
    public enum Config {
        ALPHA_8, RGB_565, ARGB_4444, ARGB_8888, RGBA_F16, HARDWARE, RGBA_1010102
    }

    public enum CompressFormat { JPEG, PNG, WEBP, WEBP_LOSSY, WEBP_LOSSLESS }

    public static final int DENSITY_NONE = 0;

    private static final java.util.concurrent.atomic.AtomicInteger sNextId =
        new java.util.concurrent.atomic.AtomicInteger(1);
    private final int mId = sNextId.getAndIncrement();
    private int mGeneration = 1;

    private int mWidth;
    private int mHeight;
    private Config mConfig;
    private int[] mPixels;
    private int mDensity = 160;
    private ColorSpace mColorSpace;
    private boolean mHasAlpha = true;
    private boolean mMutable = true;
    private boolean mRecycled = false;

    private Bitmap(int w, int h, Config cfg) {
        mWidth = Math.max(1, w);
        mHeight = Math.max(1, h);
        mConfig = cfg != null ? cfg : Config.ARGB_8888;
        mPixels = new int[mWidth * mHeight];
    }

    public static Bitmap createBitmap(int width, int height, Config config) {
        return new Bitmap(width, height, config);
    }

    public static Bitmap createBitmap(int width, int height, Config config, boolean hasAlpha) {
        Bitmap b = new Bitmap(width, height, config);
        b.mHasAlpha = hasAlpha;
        return b;
    }

    public static Bitmap createBitmap(int width, int height, Config config, boolean hasAlpha, ColorSpace colorSpace) {
        Bitmap b = new Bitmap(width, height, config);
        b.mHasAlpha = hasAlpha;
        b.mColorSpace = colorSpace;
        return b;
    }

    public static Bitmap createBitmap(DisplayMetrics display, int width, int height, Config config) {
        Bitmap b = new Bitmap(width, height, config);
        if (display != null && display.densityDpi > 0) b.mDensity = display.densityDpi;
        return b;
    }

    public static Bitmap createBitmap(DisplayMetrics display, int width, int height, Config config, boolean hasAlpha) {
        Bitmap b = createBitmap(display, width, height, config);
        b.mHasAlpha = hasAlpha;
        return b;
    }

    public static Bitmap createBitmap(DisplayMetrics display, int width, int height, Config config,
                                      boolean hasAlpha, ColorSpace colorSpace) {
        Bitmap b = createBitmap(display, width, height, config);
        b.mHasAlpha = hasAlpha;
        b.mColorSpace = colorSpace;
        return b;
    }

    public static Bitmap createBitmap(int[] colors, int width, int height, Config config) {
        Bitmap b = new Bitmap(width, height, config);
        if (colors != null) System.arraycopy(colors, 0, b.mPixels, 0, Math.min(colors.length, b.mPixels.length));
        return b;
    }

    public static Bitmap createBitmap(int[] colors, int offset, int stride, int width, int height, Config config) {
        Bitmap b = new Bitmap(width, height, config);
        if (colors != null) {
            for (int r = 0; r < b.mHeight; r++) {
                int srcOff = offset + r * stride;
                if (srcOff >= 0 && srcOff + b.mWidth <= colors.length) {
                    System.arraycopy(colors, srcOff, b.mPixels, r * b.mWidth, b.mWidth);
                }
            }
        }
        return b;
    }

    public static Bitmap createBitmap(DisplayMetrics display, int[] colors, int width, int height, Config config) {
        Bitmap b = createBitmap(colors, width, height, config);
        if (display != null && display.densityDpi > 0) b.mDensity = display.densityDpi;
        return b;
    }

    public static Bitmap createBitmap(DisplayMetrics display, int[] colors, int offset, int stride,
                                      int width, int height, Config config) {
        Bitmap b = createBitmap(colors, offset, stride, width, height, config);
        if (display != null && display.densityDpi > 0) b.mDensity = display.densityDpi;
        return b;
    }

    public static Bitmap createBitmap(Bitmap src) {
        return src != null ? src.copy(src.mConfig, true) : new Bitmap(1, 1, Config.ARGB_8888);
    }

    public static Bitmap createBitmap(Bitmap source, int x, int y, int width, int height) {
        return createBitmap(source, x, y, width, height, null, false);
    }

    public static Bitmap createBitmap(Bitmap source, int x, int y, int width, int height, Matrix m, boolean filter) {
        Bitmap dst = new Bitmap(width, height, source != null ? source.mConfig : Config.ARGB_8888);
        if (source != null) {
            for (int r = 0; r < dst.mHeight; r++) {
                int sy = y + r;
                if (sy < 0 || sy >= source.mHeight) continue;
                for (int c = 0; c < dst.mWidth; c++) {
                    int sx = x + c;
                    if (sx >= 0 && sx < source.mWidth) {
                        dst.mPixels[r * dst.mWidth + c] = source.mPixels[sy * source.mWidth + sx];
                    }
                }
            }
        }
        return dst;
    }

    public static Bitmap createScaledBitmap(Bitmap src, int dstWidth, int dstHeight, boolean filter) {
        Bitmap dst = new Bitmap(dstWidth, dstHeight, src != null ? src.mConfig : Config.ARGB_8888);
        if (src != null) {
            for (int y = 0; y < dst.mHeight; y++) {
                int sy = (int) ((long) y * src.mHeight / dst.mHeight);
                for (int x = 0; x < dst.mWidth; x++) {
                    int sx = (int) ((long) x * src.mWidth / dst.mWidth);
                    dst.mPixels[y * dst.mWidth + x] = src.mPixels[sy * src.mWidth + sx];
                }
            }
        }
        return dst;
    }

    public Bitmap copy(Config config, boolean isMutable) {
        Bitmap b = new Bitmap(mWidth, mHeight, config != null ? config : mConfig);
        System.arraycopy(mPixels, 0, b.mPixels, 0, mPixels.length);
        b.mMutable = isMutable;
        b.mDensity = mDensity;
        b.mHasAlpha = mHasAlpha;
        return b;
    }

    public void reconfigure(int width, int height, Config config) {
        mWidth = Math.max(1, width);
        mHeight = Math.max(1, height);
        if (config != null) mConfig = config;
        if (mPixels.length < mWidth * mHeight) mPixels = new int[mWidth * mHeight];
        mGeneration++;
    }

    public int getBitmapId() { return mId; }
    public void bumpGeneration() { mGeneration++; }
    public int getWidth() { return mWidth; }
    public int getHeight() { return mHeight; }
    public int getScaledWidth(DisplayMetrics metrics) { return mWidth; }
    public int getScaledHeight(DisplayMetrics metrics) { return mHeight; }
    public Config getConfig() { return mConfig; }
    public int[] getPixelsArray() { return mPixels; }
    public int getDensity() { return mDensity; }
    public void setDensity(int density) { mDensity = density; }
    public boolean hasAlpha() { return mHasAlpha; }
    public void setHasAlpha(boolean hasAlpha) { mHasAlpha = hasAlpha; }
    public boolean isMutable() { return mMutable; }
    public boolean isPremultiplied() { return true; }
    public void setPremultiplied(boolean premultiplied) {}

    public int getRowBytes() {
        int bpp = (mConfig == Config.ALPHA_8) ? 1 : (mConfig == Config.RGB_565 || mConfig == Config.ARGB_4444) ? 2 : (mConfig == Config.RGBA_F16 ? 8 : 4);
        return mWidth * bpp;
    }
    public int getByteCount() { return getRowBytes() * mHeight; }
    public int getAllocationByteCount() { return Math.max(getByteCount(), mPixels.length * 4); }

    public int getPixel(int x, int y) {
        if (x < 0 || y < 0 || x >= mWidth || y >= mHeight) return 0;
        return mPixels[y * mWidth + x];
    }

    public void setPixel(int x, int y, int color) {
        if (x < 0 || y < 0 || x >= mWidth || y >= mHeight) return;
        mPixels[y * mWidth + x] = color;
        mGeneration++;
    }

    public void getPixels(int[] pixels, int offset, int stride, int x, int y, int width, int height) {
        if (pixels == null) return;
        for (int r = 0; r < height; r++) {
            int sy = y + r;
            if (sy < 0 || sy >= mHeight) continue;
            for (int c = 0; c < width; c++) {
                int sx = x + c;
                if (sx >= 0 && sx < mWidth) pixels[offset + r * stride + c] = mPixels[sy * mWidth + sx];
            }
        }
    }

    public void setPixels(int[] pixels, int offset, int stride, int x, int y, int width, int height) {
        if (pixels == null) return;
        for (int r = 0; r < height; r++) {
            int sy = y + r;
            if (sy < 0 || sy >= mHeight) continue;
            for (int c = 0; c < width; c++) {
                int sx = x + c;
                if (sx >= 0 && sx < mWidth) mPixels[sy * mWidth + sx] = pixels[offset + r * stride + c];
            }
        }
        mGeneration++;
    }

    public ColorSpace getColorSpace() {
        if (mColorSpace != null) return mColorSpace;
        return ColorSpace.get(ColorSpace.Named.SRGB);
    }
    public void setColorSpace(ColorSpace colorSpace) { mColorSpace = colorSpace; }
    public void prepareToDraw() {}
    public int getGenerationId() { return mGeneration; }
    public boolean sameAs(Bitmap other) { return this == other; }
    public boolean compress(CompressFormat format, int quality, OutputStream stream) { return false; }
    public void eraseColor(int c) { Arrays.fill(mPixels, c); mGeneration++; }
    public void eraseColor(long color) { Arrays.fill(mPixels, Color.toArgb(color)); mGeneration++; }
    private Bitmap mTintedCache;
    private int mTintedColor;
    private int mTintedGen;

    public Bitmap getTintedBitmap(int tintColor) {
        if (mTintedCache != null && mTintedColor == tintColor && mTintedGen == mGeneration
                && mTintedCache.mWidth == mWidth && mTintedCache.mHeight == mHeight) {
            return mTintedCache;
        }
        Bitmap out = (mTintedCache != null && mTintedCache.mWidth == mWidth && mTintedCache.mHeight == mHeight)
            ? mTintedCache : new Bitmap(mWidth, mHeight, Config.ARGB_8888);
        int tintA = (tintColor >>> 24) & 0xFF;
        int tintRgb = tintColor & 0x00FFFFFF;
        int[] src = mPixels;
        int[] dst = out.mPixels;
        for (int i = 0; i < src.length; i++) {
            int a = (src[i] >>> 24) & 0xFF;
            if (a == 0) {
                dst[i] = 0;
            } else {
                int oa = (tintA == 255) ? a : ((a * tintA + 127) / 255);
                dst[i] = (oa << 24) | tintRgb;
            }
        }
        out.bumpGeneration();
        mTintedCache = out;
        mTintedColor = tintColor;
        mTintedGen = mGeneration;
        return out;
    }

    public void recycle() {
        if (!mRecycled) {
            mRecycled = true;
            try { com.afw.AfwHost.gfxDestroyTexture(mId); } catch (Throwable ignored) {}
            if (mTintedCache != null) {
                mTintedCache.recycle();
                mTintedCache = null;
            }
        }
    }
    private boolean mHasMipMap = false;

    public boolean hasMipMap() { return mHasMipMap; }
    public void setHasMipMap(boolean hasMipMap) { mHasMipMap = hasMipMap; }

    public boolean isRecycled() { return mRecycled; }

    @Override public int describeContents() { return 0; }

    @Override
    public void writeToParcel(android.os.Parcel p, int flags) {
        if (p == null) return;
        p.writeInt(mWidth);
        p.writeInt(mHeight);
        p.writeInt(mConfig != null ? mConfig.ordinal() : Config.ARGB_8888.ordinal());
        p.writeInt(mHasAlpha ? 1 : 0);
        p.writeIntArray(mPixels);
    }

    public static final android.os.Parcelable.Creator<Bitmap> CREATOR =
        new android.os.Parcelable.Creator<Bitmap>() {
            @Override
            public Bitmap createFromParcel(android.os.Parcel p) {
                int w = Math.max(1, p.readInt());
                int h = Math.max(1, p.readInt());
                int ord = p.readInt();
                boolean hasAlpha = p.readInt() != 0;
                int[] px = p.createIntArray();
                Config[] vals = Config.values();
                Config cfg = (ord >= 0 && ord < vals.length) ? vals[ord] : Config.ARGB_8888;
                Bitmap b = createBitmap(w, h, cfg, hasAlpha);
                if (px != null) System.arraycopy(px, 0, b.mPixels, 0, Math.min(px.length, b.mPixels.length));
                return b;
            }
            @Override
            public Bitmap[] newArray(int size) { return new Bitmap[size]; }
        };
}
