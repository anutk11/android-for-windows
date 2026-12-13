package android.media;

import android.content.Context;
import android.net.Uri;
import com.afw.AfwHost;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Map;

/**
 * Streaming android.media.MediaExtractor backed by Windows Media Foundation
 * and WAV/RIFF host streams (AfwHost.mediaOpen/Read/Seek/Close) — no 32 MiB cap.
 */
public final class MediaExtractor {
    public static final int SAMPLE_FLAG_SYNC = 1;
    public static final int SAMPLE_FLAG_ENCRYPTED = 2;
    public static final int SAMPLE_FLAG_PARTIAL_FRAME = 4;

    public static final int SEEK_TO_PREVIOUS_SYNC = 0;
    public static final int SEEK_TO_NEXT_SYNC = 1;
    public static final int SEEK_TO_CLOSEST_SYNC = 2;

    private static final int CHUNK_SAMPLES = 2048;

    private int mStreamHandle = -1;
    private final short[] mChunk = new short[CHUNK_SAMPLES];
    private int mChunkLen = 0;
    private boolean mEof = false;
    private int mRate = 44100;
    private int mChannels = 2;
    private long mPosFrames = 0;
    private boolean mSelected = false;
    private MediaFormat mTrackFormat;

    public MediaExtractor() {}

    public void setDataSource(String path) throws IOException {
        setDataSource(path, null);
    }

    public void setDataSource(String path, Map<String, String> headers) throws IOException {
        if (path == null || path.isEmpty()) throw new IOException("Empty media path");
        release();
        int[] meta = new int[4];
        int hnd = -1;
        try {
            hnd = AfwHost.mediaOpen(path, meta);
        } catch (Throwable ignored) {}
        if (hnd <= 0) {
            throw new IOException("Failed to open media stream: " + path);
        }
        mStreamHandle = hnd;
        mRate = meta[0] > 0 ? meta[0] : 44100;
        mChannels = meta[1] > 0 ? meta[1] : 2;
        long durationUs = Math.max(0L, (long) meta[2]) * 1000L;
        mPosFrames = 0;
        mChunkLen = 0;
        mEof = false;
        mSelected = false;
        mTrackFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_RAW, mRate, mChannels);
        if (durationUs > 0) {
            mTrackFormat.setLong(MediaFormat.KEY_DURATION, durationUs);
        }
        prefetchChunk();
    }

    public void setDataSource(Context context, Uri uri, Map<String, String> headers) throws IOException {
        if (uri == null) throw new IOException("Null uri");
        setDataSource(uri.getPath() != null ? uri.getPath() : uri.toString(), headers);
    }

    private void prefetchChunk() {
        if (mStreamHandle <= 0) {
            mChunkLen = 0;
            mEof = true;
            return;
        }
        int n = AfwHost.mediaRead(mStreamHandle, mChunk, 0, CHUNK_SAMPLES);
        if (n > 0) {
            mChunkLen = n;
            mEof = false;
        } else {
            mChunkLen = 0;
            mEof = true;
        }
    }

    public int getTrackCount() { return mTrackFormat != null ? 1 : 0; }

    public MediaFormat getTrackFormat(int index) {
        if (index != 0 || mTrackFormat == null) throw new IllegalArgumentException("Invalid track " + index);
        return mTrackFormat;
    }

    public void selectTrack(int index) {
        if (index == 0 && mTrackFormat != null) mSelected = true;
    }

    public void unselectTrack(int index) {
        if (index == 0) mSelected = false;
    }

    public int getSampleTrackIndex() {
        return (mSelected && mStreamHandle > 0 && !mEof && mChunkLen > 0) ? 0 : -1;
    }

    public long getSampleTime() {
        if (mStreamHandle <= 0 || mEof || mChunkLen <= 0) return -1L;
        return (mPosFrames * 1_000_000L) / Math.max(1, mRate);
    }

    public long getSampleSize() {
        if (!mSelected || mStreamHandle <= 0 || mEof || mChunkLen <= 0) return -1L;
        return (long) mChunkLen * 2L;
    }

    public int getSampleFlags() { return SAMPLE_FLAG_SYNC; }

    public int readSampleData(ByteBuffer byteBuf, int offset) {
        if (byteBuf == null || !mSelected || mStreamHandle <= 0 || mEof || mChunkLen <= 0) return -1;
        if (offset < 0 || offset > byteBuf.capacity()) return -1;
        int maxBytes = byteBuf.capacity() - offset;
        int samples = Math.min(mChunkLen, maxBytes / 2);
        byteBuf.limit(offset + samples * 2);
        byteBuf.position(offset);
        for (int i = 0; i < samples; i++) {
            short s = mChunk[i];
            byteBuf.put((byte) (s & 0xFF));
            byteBuf.put((byte) ((s >>> 8) & 0xFF));
        }
        byteBuf.position(offset);
        return samples * 2;
    }

    public boolean advance() {
        if (!mSelected || mStreamHandle <= 0 || mEof) return false;
        mPosFrames += mChunkLen / Math.max(1, mChannels);
        prefetchChunk();
        return !mEof && mChunkLen > 0;
    }

    public void seekTo(long timeUs, int mode) {
        if (mStreamHandle <= 0) return;
        long posMs = Math.max(0L, timeUs / 1000L);
        if (AfwHost.mediaSeek(mStreamHandle, posMs) == 0) {
            mPosFrames = (Math.max(0L, timeUs) * (long) mRate) / 1_000_000L;
            prefetchChunk();
        }
    }

    public long getCachedDuration() { return -1L; }
    public boolean hasCacheReachedEndOfStream() { return mEof; }

    public void release() {
        if (mStreamHandle > 0) {
            int h = mStreamHandle;
            mStreamHandle = -1;
            try { AfwHost.mediaClose(h); } catch (Throwable ignored) {}
        }
        mChunkLen = 0;
        mEof = true;
        mTrackFormat = null;
        mSelected = false;
    }
}
