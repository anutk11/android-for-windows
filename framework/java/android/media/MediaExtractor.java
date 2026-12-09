package android.media;

import android.content.Context;
import android.net.Uri;
import com.afw.AfwHost;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Map;

/**
 * Pure-Java android.media.MediaExtractor backed by Windows Media Foundation
 * (AfwHost.decodeMedia) for audio track extraction on Android-for-Windows.
 */
public final class MediaExtractor {
    public static final int SAMPLE_FLAG_SYNC = 1;
    public static final int SAMPLE_FLAG_ENCRYPTED = 2;
    public static final int SAMPLE_FLAG_PARTIAL_FRAME = 4;

    public static final int SEEK_TO_PREVIOUS_SYNC = 0;
    public static final int SEEK_TO_NEXT_SYNC = 1;
    public static final int SEEK_TO_CLOSEST_SYNC = 2;

    private static final int CHUNK_SAMPLES = 2048;

    private short[] mPcm;
    private int mRate = 44100;
    private int mChannels = 2;
    private int mPosSamples = 0;
    private boolean mSelected = false;
    private MediaFormat mTrackFormat;

    public MediaExtractor() {}

    public void setDataSource(String path) throws IOException {
        setDataSource(path, null);
    }

    public void setDataSource(String path, Map<String, String> headers) throws IOException {
        if (path == null || path.isEmpty()) throw new IOException("Empty media path");
        int[] meta = new int[2];
        short[] pcm = null;
        try {
            pcm = AfwHost.decodeMedia(path, meta);
        } catch (Throwable ignored) {}
        if (pcm == null || pcm.length == 0) {
            throw new IOException("Failed to decode media: " + path);
        }
        mPcm = pcm;
        mRate = meta[0] > 0 ? meta[0] : 44100;
        mChannels = meta[1] > 0 ? meta[1] : 2;
        mPosSamples = 0;
        mSelected = false;
        mTrackFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_RAW, mRate, mChannels);
        long frames = (long) mPcm.length / Math.max(1, mChannels);
        mTrackFormat.setLong(MediaFormat.KEY_DURATION, (frames * 1_000_000L) / Math.max(1, mRate));
    }

    public void setDataSource(Context context, Uri uri, Map<String, String> headers) throws IOException {
        if (uri == null) throw new IOException("Null uri");
        setDataSource(uri.getPath() != null ? uri.getPath() : uri.toString(), headers);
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
        return (mSelected && mPcm != null && mPosSamples < mPcm.length) ? 0 : -1;
    }

    public long getSampleTime() {
        if (mPcm == null || mPosSamples >= mPcm.length) return -1L;
        long frames = (long) mPosSamples / Math.max(1, mChannels);
        return (frames * 1_000_000L) / Math.max(1, mRate);
    }

    public long getSampleSize() {
        if (!mSelected || mPcm == null || mPosSamples >= mPcm.length) return -1L;
        return (long) Math.min(CHUNK_SAMPLES, mPcm.length - mPosSamples) * 2L;
    }

    public int getSampleFlags() { return SAMPLE_FLAG_SYNC; }

    public int readSampleData(ByteBuffer byteBuf, int offset) {
        if (byteBuf == null || !mSelected || mPcm == null || mPosSamples >= mPcm.length) return -1;
        if (offset < 0 || offset > byteBuf.capacity()) return -1;
        int availSamples = Math.min(CHUNK_SAMPLES, mPcm.length - mPosSamples);
        int maxBytes = byteBuf.capacity() - offset;
        int samples = Math.min(availSamples, maxBytes / 2);
        byteBuf.limit(offset + samples * 2);
        byteBuf.position(offset);
        for (int i = 0; i < samples; i++) {
            short s = mPcm[mPosSamples + i];
            byteBuf.put((byte) (s & 0xFF));
            byteBuf.put((byte) ((s >>> 8) & 0xFF));
        }
        byteBuf.position(offset);
        return samples * 2;
    }

    public boolean advance() {
        if (!mSelected || mPcm == null || mPosSamples >= mPcm.length) return false;
        mPosSamples = Math.min(mPcm.length, mPosSamples + CHUNK_SAMPLES);
        return mPosSamples < mPcm.length;
    }

    public void seekTo(long timeUs, int mode) {
        if (mPcm == null) return;
        long frames = (Math.max(0L, timeUs) * (long) mRate) / 1_000_000L;
        long sampleOff = frames * (long) Math.max(1, mChannels);
        mPosSamples = (int) Math.min((long) mPcm.length, sampleOff);
    }

    public long getCachedDuration() { return -1L; }
    public boolean hasCacheReachedEndOfStream() { return true; }

    public void release() {
        mPcm = null;
        mTrackFormat = null;
        mSelected = false;
    }
}
