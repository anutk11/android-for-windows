package android.graphics;

import android.content.ContentResolver;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.util.Size;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.Callable;

/**
 * Clean-room android.graphics.ImageDecoder backed by AFW's WIC BitmapFactory.
 * Supports PNG, JPEG, GIF, BMP, ICO, and WebP without AOSP libhwui native JNI.
 */
public final class ImageDecoder implements AutoCloseable {
    public static final int ALLOCATOR_DEFAULT = 0;
    public static final int ALLOCATOR_SOFTWARE = 1;
    public static final int ALLOCATOR_SHARED_MEMORY = 2;
    public static final int ALLOCATOR_HARDWARE = 3;

    public static final int MEMORY_POLICY_DEFAULT = 1;
    public static final int MEMORY_POLICY_LOW_RAM = 0;

    public static final int ERROR_SOURCE_EXCEPTION = 1;
    public static final int ERROR_SOURCE_INCOMPLETE = 2;
    public static final int ERROR_SOURCE_MALFORMED_DATA = 3;

    public static final class DecodeException extends IOException {
        private final int mError;
        private final Source mSource;
        public DecodeException(int error, Throwable cause, Source source) {
            super(cause);
            mError = error;
            mSource = source;
        }
        public DecodeException(int error, String msg, Throwable cause, Source source) {
            super(msg, cause);
            mError = error;
            mSource = source;
        }
        public int getError() { return mError; }
        public Source getSource() { return mSource; }
    }

    public interface OnPartialImageListener {
        boolean onPartialImage(DecodeException exception);
    }

    public interface OnHeaderDecodedListener {
        void onHeaderDecoded(ImageDecoder decoder, ImageInfo info, Source source);
    }

    public static class ImageInfo {
        private final Size mSize;
        private final String mMimeType;
        private final boolean mAnimated;
        private final ColorSpace mColorSpace;

        ImageInfo(int w, int h, String mime, boolean animated) {
            mSize = new Size(Math.max(1, w), Math.max(1, h));
            mMimeType = mime != null ? mime : "image/png";
            mAnimated = animated;
            mColorSpace = ColorSpace.get(ColorSpace.Named.SRGB);
        }

        public Size getSize() { return mSize; }
        public String getMimeType() { return mMimeType; }
        public boolean isAnimated() { return mAnimated; }
        public ColorSpace getColorSpace() { return mColorSpace; }
    }

    public static abstract class Source {
        Source() {}
        abstract byte[] readBytes() throws IOException;
        Resources getResources() { return null; }
    }

    private int mTargetWidth = 0;
    private int mTargetHeight = 0;
    private int mAllocator = ALLOCATOR_DEFAULT;
    private boolean mUnpremultiplied = false;
    private boolean mMutable = false;
    private int mMemoryPolicy = MEMORY_POLICY_DEFAULT;
    private boolean mAlphaMask = false;
    private PostProcessor mPostProcessor;
    private OnPartialImageListener mPartialListener;
    private Rect mCrop;

    ImageDecoder() {}

    public static boolean isMimeTypeSupported(String mimeType) {
        if (mimeType == null) return false;
        String m = mimeType.toLowerCase(java.util.Locale.ROOT);
        return "image/png".equals(m) || "image/jpeg".equals(m) || "image/jpg".equals(m)
            || "image/webp".equals(m) || "image/gif".equals(m) || "image/bmp".equals(m)
            || "image/x-icon".equals(m);
    }

    private static byte[] readAll(InputStream is) throws IOException {
        if (is == null) throw new IOException("null InputStream");
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    public static Source createSource(final Resources res, final int resId) {
        return new Source() {
            @Override byte[] readBytes() throws IOException {
                if (res == null) throw new IOException("null Resources");
                try (InputStream is = res.openRawResource(resId)) {
                    return readAll(is);
                }
            }
            @Override Resources getResources() { return res; }
        };
    }

    public static Source createSource(final ContentResolver cr, final Uri uri) {
        return new Source() {
            @Override byte[] readBytes() throws IOException {
                if (cr == null || uri == null) throw new IOException("null ContentResolver/Uri");
                try (InputStream is = cr.openInputStream(uri)) {
                    return readAll(is);
                }
            }
        };
    }

    public static Source createSource(final AssetManager assets, final String fileName) {
        return new Source() {
            @Override byte[] readBytes() throws IOException {
                if (assets == null || fileName == null) throw new IOException("null AssetManager/fileName");
                try (InputStream is = assets.open(fileName)) {
                    return readAll(is);
                }
            }
        };
    }

    public static Source createSource(final byte[] data, final int offset, final int length) {
        if (data == null) throw new NullPointerException("data is null");
        if (offset < 0 || length < 0 || offset + length > data.length) {
            throw new ArrayIndexOutOfBoundsException("invalid byte range");
        }
        return new Source() {
            @Override byte[] readBytes() {
                if (offset == 0 && length == data.length) return data;
                byte[] copy = new byte[length];
                System.arraycopy(data, offset, copy, 0, length);
                return copy;
            }
        };
    }

    public static Source createSource(byte[] data) {
        if (data == null) throw new NullPointerException("data is null");
        return createSource(data, 0, data.length);
    }

    public static Source createSource(final ByteBuffer buffer) {
        if (buffer == null) throw new NullPointerException("buffer is null");
        return new Source() {
            @Override byte[] readBytes() {
                ByteBuffer dup = buffer.duplicate();
                byte[] out = new byte[dup.remaining()];
                dup.get(out);
                return out;
            }
        };
    }

    public static Source createSource(final File file) {
        if (file == null) throw new NullPointerException("file is null");
        return new Source() {
            @Override byte[] readBytes() throws IOException {
                try (FileInputStream fis = new FileInputStream(file)) {
                    return readAll(fis);
                }
            }
        };
    }

    public static Source createSource(final Callable<AssetFileDescriptor> callable) {
        if (callable == null) throw new NullPointerException("callable is null");
        return new Source() {
            @Override byte[] readBytes() throws IOException {
                try (AssetFileDescriptor afd = callable.call()) {
                    if (afd == null) throw new IOException("null AssetFileDescriptor");
                    try (InputStream is = afd.createInputStream()) {
                        return readAll(is);
                    }
                } catch (IOException ioe) {
                    throw ioe;
                } catch (Exception e) {
                    throw new IOException(e);
                }
            }
        };
    }

    public void setTargetSize(int width, int height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("target size must be positive");
        mTargetWidth = width;
        mTargetHeight = height;
    }

    public void setTargetSampleSize(int sampleSize) {
        if (sampleSize <= 0) throw new IllegalArgumentException("sampleSize must be positive");
    }

    public void setAllocator(int allocator) { mAllocator = allocator; }
    public int getAllocator() { return mAllocator; }
    public void setUnpremultipliedRequired(boolean unpremultipliedRequired) { mUnpremultiplied = unpremultipliedRequired; }
    public boolean isUnpremultipliedRequired() { return mUnpremultiplied; }
    public void setPostProcessor(PostProcessor postProcessor) { mPostProcessor = postProcessor; }
    public PostProcessor getPostProcessor() { return mPostProcessor; }
    public void setOnPartialImageListener(OnPartialImageListener listener) { mPartialListener = listener; }
    public OnPartialImageListener getOnPartialImageListener() { return mPartialListener; }
    public void setCrop(Rect subset) { mCrop = subset != null ? new Rect(subset) : null; }
    public Rect getCrop() { return mCrop; }
    public void setMutableRequired(boolean mutable) { mMutable = mutable; }
    public boolean isMutableRequired() { return mMutable; }
    public void setMemorySizePolicy(int policy) { mMemoryPolicy = policy; }
    public int getMemorySizePolicy() { return mMemoryPolicy; }
    public void setDecodeAsAlphaMaskEnabled(boolean enabled) { mAlphaMask = enabled; }
    public boolean isDecodeAsAlphaMaskEnabled() { return mAlphaMask; }
    public void setTargetColorSpace(ColorSpace colorSpace) {}
    @Override public void close() {}

    private static String sniffMime(byte[] data) {
        if (data == null || data.length < 4) return "image/png";
        if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8) return "image/jpeg";
        if (data[0] == 'G' && data[1] == 'I' && data[2] == 'F') return "image/gif";
        if (data.length >= 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') return "image/webp";
        return "image/png";
    }

    public static Bitmap decodeBitmap(Source src, OnHeaderDecodedListener listener) throws IOException {
        if (src == null) throw new NullPointerException("source is null");
        byte[] bytes;
        try {
            bytes = src.readBytes();
        } catch (IOException ioe) {
            throw new DecodeException(ERROR_SOURCE_EXCEPTION, ioe, src);
        }
        Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        if (bmp == null) {
            throw new DecodeException(ERROR_SOURCE_MALFORMED_DATA, "Failed to decode image", null, src);
        }
        ImageDecoder dec = new ImageDecoder();
        if (listener != null) {
            ImageInfo info = new ImageInfo(bmp.getWidth(), bmp.getHeight(), sniffMime(bytes), false);
            listener.onHeaderDecoded(dec, info, src);
        }
        if (dec.mTargetWidth > 0 && dec.mTargetHeight > 0
                && (dec.mTargetWidth != bmp.getWidth() || dec.mTargetHeight != bmp.getHeight())) {
            bmp = Bitmap.createScaledBitmap(bmp, dec.mTargetWidth, dec.mTargetHeight, true);
        }
        return bmp;
    }

    public static Bitmap decodeBitmap(Source src) throws IOException {
        return decodeBitmap(src, null);
    }

    public static Drawable decodeDrawable(Source src, OnHeaderDecodedListener listener) throws IOException {
        Bitmap bmp = decodeBitmap(src, listener);
        Resources res = src != null ? src.getResources() : null;
        return res != null ? new BitmapDrawable(res, bmp) : new BitmapDrawable(bmp);
    }

    public static Drawable decodeDrawable(Source src) throws IOException {
        return decodeDrawable(src, null);
    }
}
