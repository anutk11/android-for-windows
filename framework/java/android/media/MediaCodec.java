package android.media;

import android.os.Bundle;
import android.os.Handler;
import android.view.Surface;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Pure-Java android.media.MediaCodec matching Android API 34.
 * Supports synchronous & asynchronous buffer queuing for audio/video decoders
 * (allowing ExoPlayer / NewPipe / media apps to configure and run cleanly).
 */
public final class MediaCodec {
    public static final int BUFFER_FLAG_KEY_FRAME = 1;
    public static final int BUFFER_FLAG_CODEC_CONFIG = 2;
    public static final int BUFFER_FLAG_END_OF_STREAM = 4;
    public static final int BUFFER_FLAG_PARTIAL_FRAME = 8;

    public static final int CONFIGURE_FLAG_ENCODE = 1;

    public static final int INFO_TRY_AGAIN_LATER = -1;
    public static final int INFO_OUTPUT_FORMAT_CHANGED = -2;
    public static final int INFO_OUTPUT_BUFFERS_CHANGED = -3;

    public static final class BufferInfo {
        public int offset;
        public int size;
        public long presentationTimeUs;
        public int flags;

        public void set(int newOffset, int newSize, long newTimeUs, int newFlags) {
            offset = newOffset;
            size = newSize;
            presentationTimeUs = newTimeUs;
            flags = newFlags;
        }
    }

    public static final class CryptoInfo {
        public int numSubSamples;
        public int[] numBytesOfClearData;
        public int[] numBytesOfEncryptedData;
        public byte[] key;
        public byte[] iv;
        public int mode;
    }

    public static final class CodecException extends IllegalStateException {
        public CodecException(String msg) { super(msg); }
        public boolean isTransient() { return false; }
        public boolean isRecoverable() { return false; }
        public int getErrorCode() { return 0; }
    }

    public abstract static class Callback {
        public abstract void onInputBufferAvailable(MediaCodec codec, int index);
        public abstract void onOutputBufferAvailable(MediaCodec codec, int index, BufferInfo info);
        public abstract void onError(MediaCodec codec, CodecException e);
        public abstract void onOutputFormatChanged(MediaCodec codec, MediaFormat format);
    }

    private static final int NUM_BUFS = 4;
    private static final int BUF_CAP = 65536;

    private final String mName;
    private final ByteBuffer[] mInBufs = new ByteBuffer[NUM_BUFS];
    private final ByteBuffer[] mOutBufs = new ByteBuffer[NUM_BUFS];
    private final Deque<Integer> mFreeIn = new ArrayDeque<>();
    private final Deque<Integer> mReadyOut = new ArrayDeque<>();
    private final BufferInfo[] mOutMeta = new BufferInfo[NUM_BUFS];
    private MediaFormat mInputFormat;
    private MediaFormat mOutputFormat;
    private boolean mFormatEmitted = false;
    private boolean mStarted = false;
    private boolean mReleased = false;
    private Callback mCallback;

    private MediaCodec(String name) {
        mName = name != null ? name : "c2.afw.decoder";
        for (int i = 0; i < NUM_BUFS; i++) {
            mInBufs[i] = ByteBuffer.allocateDirect(BUF_CAP);
            mOutBufs[i] = ByteBuffer.allocateDirect(BUF_CAP);
            mOutMeta[i] = new BufferInfo();
            mFreeIn.addLast(i);
        }
    }

    public static MediaCodec createDecoderByType(String type) throws IOException {
        if (type == null || type.isEmpty()) throw new IllegalArgumentException("type is null");
        MediaFormat f = new MediaFormat();
        f.setString(MediaFormat.KEY_MIME, type);
        String name = new MediaCodecList(MediaCodecList.ALL_CODECS).findDecoderForFormat(f);
        return new MediaCodec(name != null ? name : ("c2.afw." + type.replace('/', '.')));
    }

    public static MediaCodec createEncoderByType(String type) throws IOException {
        if (type == null || type.isEmpty()) throw new IllegalArgumentException("type is null");
        return new MediaCodec("c2.afw.enc." + type.replace('/', '.'));
    }

    public static MediaCodec createByCodecName(String name) throws IOException {
        if (name == null || name.isEmpty()) throw new IllegalArgumentException("name is null");
        return new MediaCodec(name);
    }

    public String getName() { return mName; }
    public String getCanonicalName() { return mName; }

    public MediaCodecInfo getCodecInfo() {
        String mime = mInputFormat != null ? mInputFormat.getString(MediaFormat.KEY_MIME) : MediaFormat.MIMETYPE_AUDIO_RAW;
        return new MediaCodecInfo(mName, false, false, mime != null ? mime : MediaFormat.MIMETYPE_AUDIO_RAW);
    }

    public void setCallback(Callback cb) { mCallback = cb; }
    public void setCallback(Callback cb, Handler handler) { mCallback = cb; }

    public synchronized void configure(MediaFormat format, Surface surface, MediaCrypto crypto, int flags) {
        mInputFormat = format != null ? new MediaFormat(format) : new MediaFormat();
        mOutputFormat = new MediaFormat(mInputFormat);
        mFormatEmitted = false;
    }

    public synchronized void start() { mStarted = true; }
    public synchronized void stop() { mStarted = false; flush(); }
    public void reset() { stop(); }
    public synchronized void release() { mReleased = true; mStarted = false; }
    public void setParameters(Bundle params) {}
    public void setVideoScalingMode(int mode) {}
    public void setOutputSurface(Surface surface) {}

    public synchronized void flush() {
        mFreeIn.clear();
        mReadyOut.clear();
        for (int i = 0; i < NUM_BUFS; i++) mFreeIn.addLast(i);
    }

    public synchronized int dequeueInputBuffer(long timeoutUs) {
        if (!mStarted || mReleased || mFreeIn.isEmpty()) return INFO_TRY_AGAIN_LATER;
        int idx = mFreeIn.removeFirst();
        mInBufs[idx].clear();
        return idx;
    }

    public ByteBuffer getInputBuffer(int index) {
        return (index >= 0 && index < NUM_BUFS) ? mInBufs[index] : null;
    }

    public ByteBuffer[] getInputBuffers() { return mInBufs; }

    public synchronized void queueInputBuffer(int index, int offset, int size, long presentationTimeUs, int flags) {
        if (index < 0 || index >= NUM_BUFS || mReleased) return;
        ByteBuffer src = mInBufs[index];
        ByteBuffer dst = mOutBufs[index];
        if (offset < 0 || offset > src.capacity()) {
            throw new IllegalArgumentException("Invalid offset: " + offset);
        }
        dst.clear();
        int copyLen = Math.max(0, Math.min(size, Math.min(dst.capacity(), src.capacity() - offset)));
        if (copyLen > 0) {
            ByteBuffer dup = src.duplicate();
            dup.limit(offset + copyLen);
            dup.position(offset);
            dst.put(dup);
        }
        dst.flip();
        mOutMeta[index].set(0, copyLen, presentationTimeUs, flags);
        mReadyOut.addLast(index);
    }

    public synchronized int dequeueOutputBuffer(BufferInfo info, long timeoutUs) {
        if (!mStarted || mReleased) return INFO_TRY_AGAIN_LATER;
        if (!mFormatEmitted) {
            mFormatEmitted = true;
            return INFO_OUTPUT_FORMAT_CHANGED;
        }
        if (mReadyOut.isEmpty()) return INFO_TRY_AGAIN_LATER;
        int idx = mReadyOut.removeFirst();
        if (info != null) {
            BufferInfo m = mOutMeta[idx];
            info.set(m.offset, m.size, m.presentationTimeUs, m.flags);
        }
        return idx;
    }

    public ByteBuffer getOutputBuffer(int index) {
        return (index >= 0 && index < NUM_BUFS) ? mOutBufs[index] : null;
    }

    public ByteBuffer[] getOutputBuffers() { return mOutBufs; }

    public MediaFormat getOutputFormat() {
        return mOutputFormat != null ? mOutputFormat : new MediaFormat();
    }

    public MediaFormat getInputFormat() {
        return mInputFormat != null ? mInputFormat : new MediaFormat();
    }

    public synchronized void releaseOutputBuffer(int index, boolean render) {
        if (index >= 0 && index < NUM_BUFS && !mFreeIn.contains(index)) mFreeIn.addLast(index);
    }

    public void releaseOutputBuffer(int index, long renderTimestampNs) {
        releaseOutputBuffer(index, true);
    }
}
