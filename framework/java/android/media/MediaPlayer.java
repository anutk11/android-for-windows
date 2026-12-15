package android.media;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.Handler;
import android.view.Surface;
import android.view.SurfaceHolder;
import com.afw.AfwHost;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpCookie;
import java.util.List;
import java.util.Map;

/**
 * Streaming MediaPlayer backed by Windows Media Foundation (MP3, AAC, M4A, FLAC, OGG, WAV, WMA, MP4)
 * via AfwHost.mediaOpen/Read/Seek/Close (no 32 MiB whole-file PCM cap), with pure-Java WAV fallback
 * and WinMM-backed AudioTrack playback.
 */
public class MediaPlayer implements VolumeAutomation, AudioRouting {
    public static final int MEDIA_ERROR_UNKNOWN = 1;
    public static final int MEDIA_ERROR_SERVER_DIED = 100;
    public static final int MEDIA_ERROR_NOT_VALID_FOR_PROGRESSIVE_PLAYBACK = 200;
    public static final int MEDIA_ERROR_IO = -1004;
    public static final int MEDIA_ERROR_MALFORMED = -1007;
    public static final int MEDIA_ERROR_UNSUPPORTED = -1010;
    public static final int MEDIA_ERROR_TIMED_OUT = -110;

    public static final int MEDIA_INFO_UNKNOWN = 1;
    public static final int MEDIA_INFO_STARTED_AS_NEXT = 2;
    public static final int MEDIA_INFO_VIDEO_RENDERING_START = 3;
    public static final int MEDIA_INFO_VIDEO_TRACK_LAGGING = 700;
    public static final int MEDIA_INFO_BUFFERING_START = 701;
    public static final int MEDIA_INFO_BUFFERING_END = 702;
    public static final int MEDIA_INFO_BAD_INTERLEAVING = 800;
    public static final int MEDIA_INFO_NOT_SEEKABLE = 801;
    public static final int MEDIA_INFO_METADATA_UPDATE = 802;

    public static final int SEEK_PREVIOUS_SYNC = 0;
    public static final int SEEK_NEXT_SYNC = 1;
    public static final int SEEK_CLOSEST_SYNC = 2;
    public static final int SEEK_CLOSEST = 3;

    public static final int VIDEO_SCALING_MODE_SCALE_TO_FIT = 1;
    public static final int VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING = 2;

    private static final int STREAM_CHUNK_SAMPLES = 4096;

    public interface OnCompletionListener { void onCompletion(MediaPlayer mp); }
    public interface OnPreparedListener { void onPrepared(MediaPlayer mp); }
    public interface OnErrorListener { boolean onError(MediaPlayer mp, int what, int extra); }
    public interface OnInfoListener { boolean onInfo(MediaPlayer mp, int what, int extra); }
    public interface OnBufferingUpdateListener { void onBufferingUpdate(MediaPlayer mp, int percent); }
    public interface OnSeekCompleteListener { void onSeekComplete(MediaPlayer mp); }
    public interface OnVideoSizeChangedListener { void onVideoSizeChanged(MediaPlayer mp, int width, int height); }

    public static class TrackInfo {
        public static final int MEDIA_TRACK_TYPE_UNKNOWN = 0;
        public static final int MEDIA_TRACK_TYPE_VIDEO = 1;
        public static final int MEDIA_TRACK_TYPE_AUDIO = 2;
        public static final int MEDIA_TRACK_TYPE_TIMEDTEXT = 3;
        public static final int MEDIA_TRACK_TYPE_SUBTITLE = 4;
        public static final int MEDIA_TRACK_TYPE_METADATA = 5;

        private final int mTrackType;
        private final MediaFormat mFormat;

        TrackInfo(int type, MediaFormat fmt) {
            mTrackType = type;
            mFormat = fmt;
        }
        public int getTrackType() { return mTrackType; }
        public String getLanguage() { return "und"; }
        public MediaFormat getFormat() { return mFormat; }
    }

    private final Object mStreamLock = new Object();
    private String mPath;
    private int mStreamHandle = -1;
    private byte[] mFallbackPcm;
    private int mSampleRate = 44100;
    private int mChannels = 2;
    private int mDurationMs = 0;
    private long mPlayedFrames = 0;
    private int mFallbackPosBytes = 0;
    private int mAudioSessionId = 1;
    private float mLeftVolume = 1.0f;
    private float mRightVolume = 1.0f;
    private boolean mLooping = false;
    private volatile boolean mPlaying = false;
    private volatile boolean mPaused = false;
    private volatile int mPlaybackGen = 0;
    private AudioTrack mTrack;
    private Thread mThread;
    private MediaPlayer mNextPlayer;
    private AudioAttributes mAudioAttributes;
    private AudioDeviceInfo mPreferredDevice;
    private PlaybackParams mPlaybackParams;
    private OnCompletionListener mCompletionListener;
    private OnPreparedListener mPreparedListener;
    private OnErrorListener mErrorListener;
    private OnInfoListener mInfoListener;
    private OnBufferingUpdateListener mBufferingUpdateListener;
    private OnSeekCompleteListener mSeekCompleteListener;
    private OnVideoSizeChangedListener mVideoSizeChangedListener;

    public MediaPlayer() {}
    public MediaPlayer(Context context) {}

    public static MediaPlayer create(Context context, Uri uri) {
        return create(context, uri, null);
    }

    public static MediaPlayer create(Context context, Uri uri, SurfaceHolder holder) {
        return create(context, uri, holder, null, 0);
    }

    public static MediaPlayer create(Context context, Uri uri, SurfaceHolder holder,
                                     AudioAttributes audioAttributes, int audioSessionId) {
        try {
            MediaPlayer mp = new MediaPlayer();
            if (audioAttributes != null) mp.setAudioAttributes(audioAttributes);
            if (audioSessionId > 0) mp.setAudioSessionId(audioSessionId);
            mp.setDataSource(context, uri);
            if (holder != null) mp.setDisplay(holder);
            mp.prepare();
            return mp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static MediaPlayer create(Context context, int resid) {
        return create(context, resid, null, 0);
    }

    public static MediaPlayer create(Context context, int resid,
                                     AudioAttributes audioAttributes, int audioSessionId) {
        if (context == null) return null;
        try {
            InputStream in = context.getResources().openRawResource(resid);
            if (in == null) return null;
            byte[] data = readAllBounded(in, 16 * 1024 * 1024);
            in.close();
            MediaPlayer mp = new MediaPlayer();
            if (audioAttributes != null) mp.setAudioAttributes(audioAttributes);
            if (audioSessionId > 0) mp.setAudioSessionId(audioSessionId);
            mp.parseWav(data);
            mp.prepare();
            return mp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public void setDisplay(SurfaceHolder sh) {}
    public void setSurface(Surface surface) {}
    public void setVideoScalingMode(int mode) {}
    public void setScreenOnWhilePlaying(boolean screenOn) {}
    public int getVideoWidth() { return 0; }
    public int getVideoHeight() { return 0; }

    public void setLooping(boolean looping) { mLooping = looping; }
    public boolean isLooping() { return mLooping; }
    public boolean isPlaying() { return mPlaying; }
    public void setAudioStreamType(int streamtype) {}
    public void setAudioAttributes(AudioAttributes attributes) { mAudioAttributes = attributes; }
    public void setWakeMode(Context context, int mode) {}
    public void setVolume(float leftVolume, float rightVolume) {
        mLeftVolume = Math.max(0.0f, leftVolume);
        mRightVolume = Math.max(0.0f, rightVolume);
    }
    public void setNextMediaPlayer(MediaPlayer next) { mNextPlayer = next; }
    public void attachAuxEffect(int effectId) {}
    public void setAuxEffectSendLevel(float level) {}
    public int getAudioSessionId() { return mAudioSessionId; }
    public void setAudioSessionId(int sessionId) { mAudioSessionId = sessionId; }

    public void setPlaybackParams(PlaybackParams params) { mPlaybackParams = params; }
    public PlaybackParams getPlaybackParams() {
        if (mPlaybackParams == null) {
            try { mPlaybackParams = new PlaybackParams().setSpeed(1.0f).setPitch(1.0f); } catch (Throwable ignored) {}
        }
        return mPlaybackParams;
    }

    @Override
    public VolumeShaper createVolumeShaper(VolumeShaper.Configuration configuration) { return null; }

    @Override
    public boolean setPreferredDevice(AudioDeviceInfo deviceInfo) {
        mPreferredDevice = deviceInfo;
        return true;
    }
    @Override public AudioDeviceInfo getPreferredDevice() { return mPreferredDevice; }
    @Override public AudioDeviceInfo getRoutedDevice() { return mPreferredDevice; }
    @Override public void addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener l, Handler h) {}
    @Override public void removeOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener l) {}

    public TrackInfo[] getTrackInfo() {
        if (mStreamHandle <= 0 && mFallbackPcm == null) return new TrackInfo[0];
        MediaFormat fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_RAW, mSampleRate, mChannels);
        return new TrackInfo[] { new TrackInfo(TrackInfo.MEDIA_TRACK_TYPE_AUDIO, fmt) };
    }
    public int getSelectedTrack(int trackType) {
        return (trackType == TrackInfo.MEDIA_TRACK_TYPE_AUDIO && (mStreamHandle > 0 || mFallbackPcm != null)) ? 0 : -1;
    }
    public void selectTrack(int index) {}
    public void deselectTrack(int index) {}

    public void setOnCompletionListener(OnCompletionListener l) { mCompletionListener = l; }
    public void setOnPreparedListener(OnPreparedListener l) { mPreparedListener = l; }
    public void setOnErrorListener(OnErrorListener l) { mErrorListener = l; }
    public void setOnInfoListener(OnInfoListener l) { mInfoListener = l; }
    public void setOnBufferingUpdateListener(OnBufferingUpdateListener l) { mBufferingUpdateListener = l; }
    public void setOnSeekCompleteListener(OnSeekCompleteListener l) { mSeekCompleteListener = l; }
    public void setOnVideoSizeChangedListener(OnVideoSizeChangedListener l) { mVideoSizeChangedListener = l; }

    public int getDuration() {
        if (mStreamHandle > 0) return mDurationMs;
        if (mFallbackPcm == null || mSampleRate <= 0 || mChannels <= 0) return 0;
        long bytesPerSec = (long) mSampleRate * mChannels * 2L;
        return (int) ((mFallbackPcm.length * 1000L) / bytesPerSec);
    }

    public int getCurrentPosition() {
        if (mSampleRate <= 0 || mChannels <= 0) return 0;
        if (mStreamHandle > 0) {
            return (int) ((mPlayedFrames * 1000L) / (long) mSampleRate);
        }
        long bytesPerSec = (long) mSampleRate * mChannels * 2L;
        return (int) ((mFallbackPosBytes * 1000L) / bytesPerSec);
    }

    public void seekTo(int msec) {
        seekTo((long) msec, SEEK_PREVIOUS_SYNC);
    }

    public void seekTo(long msec, int mode) {
        long clamped = Math.max(0L, msec);
        if (mDurationMs > 0 && clamped > mDurationMs) clamped = mDurationMs;
        synchronized (mStreamLock) {
            if (mStreamHandle > 0) {
                try {
                    if (AfwHost.mediaSeek(mStreamHandle, clamped) == 0) {
                        mPlayedFrames = (clamped * (long) mSampleRate) / 1000L;
                    }
                } catch (Throwable ignored) {}
            } else if (mFallbackPcm != null) {
                long bytesPerSec = (long) mSampleRate * mChannels * 2L;
                int target = (int) Math.max(0, Math.min(mFallbackPcm.length, (clamped * bytesPerSec) / 1000L));
                mFallbackPosBytes = target & ~3;
            }
        }
        if (mSeekCompleteListener != null) mSeekCompleteListener.onSeekComplete(this);
    }

    public void setDataSource(Context context, Uri uri) throws IOException {
        setDataSource(context, uri, null);
    }

    public void setDataSource(Context context, Uri uri, Map<String, String> headers) throws IOException {
        setDataSource(context, uri, headers, null);
    }

    public void setDataSource(Context context, Uri uri, Map<String, String> headers,
                              List<HttpCookie> cookies) throws IOException {
        if (uri == null) throw new IOException("Null URI");
        String path = uri.getPath();
        if (path != null && !path.isEmpty() && ("file".equals(uri.getScheme()) || uri.getScheme() == null)) {
            setDataSource(path);
            return;
        }
        if (context != null && ("content".equals(uri.getScheme()) || "android.resource".equals(uri.getScheme()))) {
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                if (in != null) {
                    closeStreamLocked();
                    mFallbackPcm = null;
                    mFallbackPosBytes = 0;
                    mPlayedFrames = 0;
                    parseWav(readAllBounded(in, 16 * 1024 * 1024));
                    return;
                }
            }
        }
        setDataSource(path != null ? path : uri.toString());
    }

    public void setDataSource(AssetFileDescriptor afd) throws IOException {
        if (afd == null) throw new IOException("Null AssetFileDescriptor");
        setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getDeclaredLength());
    }

    public void setDataSource(FileDescriptor fd) throws IOException {
        setDataSource(fd, 0, Long.MAX_VALUE);
    }

    public void setDataSource(FileDescriptor fd, long offset, long length) throws IOException {
        if (fd == null) throw new IOException("Null FileDescriptor");
        synchronized (mStreamLock) {
            closeStreamLocked();
            mFallbackPcm = null;
            mFallbackPosBytes = 0;
            mPlayedFrames = 0;
        }
        FileInputStream fis = new FileInputStream(fd);
        if (offset > 0) {
            long skipped = fis.skip(offset);
            if (skipped < offset) {
                // Best-effort skip
            }
        }
        int cap = (length > 0 && length < 16 * 1024 * 1024) ? (int) length : (16 * 1024 * 1024);
        parseWav(readAllBounded(fis, cap));
    }

    public void setDataSource(MediaDataSource dataSource) {
        if (dataSource == null) return;
        synchronized (mStreamLock) {
            closeStreamLocked();
            mFallbackPcm = null;
            mFallbackPosBytes = 0;
            mPlayedFrames = 0;
        }
        try {
            long sz = dataSource.getSize();
            int cap = (sz > 0 && sz < 16 * 1024 * 1024) ? (int) sz : (4 * 1024 * 1024);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            long pos = 0;
            while (bos.size() < cap) {
                int n = dataSource.readAt(pos, buf, 0, Math.min(buf.length, cap - bos.size()));
                if (n <= 0) break;
                bos.write(buf, 0, n);
                pos += n;
            }
            parseWav(bos.toByteArray());
        } catch (IOException ignored) {}
    }

    public void setDataSource(String path) throws IOException {
        if (path == null || path.isEmpty()) throw new IOException("Empty media path");
        synchronized (mStreamLock) {
            closeStreamLocked();
            mPath = path;
            mFallbackPcm = null;
            mFallbackPosBytes = 0;
            mPlayedFrames = 0;
            mDurationMs = 0;
        }
        // 1. Streaming Windows Media Foundation + WAV/RIFF host decoder (constant RAM, no 32 MiB cap)
        try {
            int[] meta = new int[4];
            int hnd = AfwHost.mediaOpen(path, meta);
            if (hnd > 0) {
                synchronized (mStreamLock) {
                    mStreamHandle = hnd;
                    mSampleRate = meta[0] > 0 ? meta[0] : 44100;
                    mChannels   = meta[1] > 0 ? meta[1] : 2;
                    mDurationMs = Math.max(0, meta[2]);
                }
                return;
            }
        } catch (UnsatisfiedLinkError ignored) {
            // Standalone JVM unit test without native host bridge
        } catch (Throwable ignored) {}

        // 2. Fallback: raw WAV/RIFF parser from local file
        File f = new File(path);
        if (!f.exists()) throw new IOException("Media file not found: " + path);
        try (InputStream in = new FileInputStream(f)) {
            parseWav(readAllBounded(in, 16 * 1024 * 1024));
        }
    }

    private static byte[] readAllBounded(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while (bos.size() < maxBytes && (n = in.read(buf, 0, Math.min(buf.length, maxBytes - bos.size()))) > 0) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private void parseWav(byte[] all) {
        if (all != null && all.length > 44 && all[0] == 'R' && all[1] == 'I' && all[2] == 'F' && all[3] == 'F') {
            mChannels = (all[22] & 0xFF) | ((all[23] & 0xFF) << 8);
            mSampleRate = (all[24] & 0xFF) | ((all[25] & 0xFF) << 8)
                        | ((all[26] & 0xFF) << 16) | ((all[27] & 0xFF) << 24);
            if (mChannels <= 0) mChannels = 2;
            if (mSampleRate <= 0) mSampleRate = 44100;
            int pos = 12;
            while (pos + 8 <= all.length) {
                int sz = (all[pos + 4] & 0xFF) | ((all[pos + 5] & 0xFF) << 8)
                       | ((all[pos + 6] & 0xFF) << 16) | ((all[pos + 7] & 0xFF) << 24);
                if (all[pos] == 'd' && all[pos + 1] == 'a' && all[pos + 2] == 't' && all[pos + 3] == 'a') {
                    int len = Math.min(Math.max(0, sz), all.length - (pos + 8));
                    mFallbackPcm = new byte[Math.max(0, len)];
                    System.arraycopy(all, pos + 8, mFallbackPcm, 0, mFallbackPcm.length);
                    long bps = (long) mSampleRate * mChannels * 2L;
                    mDurationMs = bps > 0 ? (int) ((mFallbackPcm.length * 1000L) / bps) : 0;
                    return;
                }
                pos += 8 + Math.max(0, sz);
                if ((sz & 1) != 0) pos++;
            }
        }
        mFallbackPcm = all != null ? all : new byte[0];
        long bps = (long) Math.max(1, mSampleRate) * Math.max(1, mChannels) * 2L;
        mDurationMs = (int) ((mFallbackPcm.length * 1000L) / bps);
    }

    private void closeStreamLocked() {
        if (mStreamHandle > 0) {
            int h = mStreamHandle;
            mStreamHandle = -1;
            try { AfwHost.mediaClose(h); } catch (Throwable ignored) {}
        }
    }

    public void prepare() throws IOException {
        if (mPreparedListener != null) mPreparedListener.onPrepared(this);
    }

    public void prepareAsync() {
        try { prepare(); } catch (IOException e) {
            if (mErrorListener != null) mErrorListener.onError(this, MEDIA_ERROR_IO, 0);
        }
    }

    public void start() {
        if (mPlaying) return;
        if (mStreamHandle <= 0 && mFallbackPcm == null) return;
        mPlaying = true;
        mPaused = false;
        final int gen = ++mPlaybackGen;
        int chMask = (mChannels == 1) ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int bufSz = AudioTrack.getMinBufferSize(mSampleRate, chMask, AudioFormat.ENCODING_PCM_16BIT);
        if (mTrack == null) {
            mTrack = new AudioTrack(AudioManager.STREAM_MUSIC, mSampleRate, chMask,
                                    AudioFormat.ENCODING_PCM_16BIT, bufSz, AudioTrack.MODE_STREAM);
        }
        mTrack.play();
        mThread = new Thread(new Runnable() {
            @Override public void run() {
                if (mStreamHandle > 0) {
                    runStreamingLoop(gen);
                } else {
                    runFallbackLoop(gen);
                }
            }
        }, "AFW-MediaPlayer");
        mThread.setDaemon(true);
        mThread.start();
    }

    private void runStreamingLoop(int gen) {
        short[] sbuf = new short[STREAM_CHUNK_SAMPLES];
        byte[] bbuf = new byte[STREAM_CHUNK_SAMPLES * 2];
        boolean completedNaturally = false;
        while (mPlaying && mPlaybackGen == gen) {
            int n;
            synchronized (mStreamLock) {
                if (mStreamHandle <= 0) break;
                n = AfwHost.mediaRead(mStreamHandle, sbuf, 0, STREAM_CHUNK_SAMPLES);
            }
            if (n > 0) {
                int ch = Math.max(1, mChannels);
                float lv = mLeftVolume, rv = mRightVolume;
                boolean scale = (lv != 1.0f || rv != 1.0f);
                for (int i = 0; i < n; i++) {
                    int s = sbuf[i];
                    if (scale) {
                        float g = (ch == 1 || (i & 1) == 0) ? lv : rv;
                        s = Math.round(s * g);
                        if (s > 32767) s = 32767;
                        else if (s < -32768) s = -32768;
                    }
                    bbuf[i * 2]     = (byte) (s & 0xFF);
                    bbuf[i * 2 + 1] = (byte) ((s >> 8) & 0xFF);
                }
                AudioTrack tr = mTrack;
                if (tr != null) tr.write(bbuf, 0, n * 2);
                mPlayedFrames += (n / ch);
            } else if (n == 0) {
                if (mLooping && mPlaying && mPlaybackGen == gen) {
                    synchronized (mStreamLock) {
                        if (mStreamHandle > 0) AfwHost.mediaSeek(mStreamHandle, 0L);
                    }
                    mPlayedFrames = 0;
                    continue;
                }
                completedNaturally = true;
                break;
            } else {
                if (mErrorListener != null) mErrorListener.onError(MediaPlayer.this, MEDIA_ERROR_IO, n);
                break;
            }
        }
        if (mPlaybackGen == gen) mPlaying = false;
        if (completedNaturally && !mPaused) {
            if (mCompletionListener != null) mCompletionListener.onCompletion(MediaPlayer.this);
            MediaPlayer next = mNextPlayer;
            if (next != null) {
                if (mInfoListener != null) mInfoListener.onInfo(MediaPlayer.this, MEDIA_INFO_STARTED_AS_NEXT, 0);
                next.start();
            }
        }
    }

    private void runFallbackLoop(int gen) {
        boolean completedNaturally = false;
        while (mPlaying && mPlaybackGen == gen && mFallbackPcm != null) {
            if (mFallbackPosBytes < mFallbackPcm.length) {
                int chunk = Math.min(4096, mFallbackPcm.length - mFallbackPosBytes);
                AudioTrack tr = mTrack;
                if (tr != null) tr.write(mFallbackPcm, mFallbackPosBytes, chunk);
                mFallbackPosBytes += chunk;
            } else if (mLooping) {
                mFallbackPosBytes = 0;
            } else {
                completedNaturally = true;
                break;
            }
        }
        if (mPlaybackGen == gen) mPlaying = false;
        if (completedNaturally && !mPaused) {
            if (mCompletionListener != null) mCompletionListener.onCompletion(MediaPlayer.this);
            MediaPlayer next = mNextPlayer;
            if (next != null) next.start();
        }
    }

    public void pause() {
        mPlaying = false;
        mPaused = true;
        mPlaybackGen++;
        if (mTrack != null) mTrack.pause();
    }

    public void stop() {
        mPlaying = false;
        mPaused = false;
        mPlaybackGen++;
        if (mTrack != null) mTrack.stop();
        synchronized (mStreamLock) {
            if (mStreamHandle > 0) {
                try { AfwHost.mediaSeek(mStreamHandle, 0L); } catch (Throwable ignored) {}
            }
            mPlayedFrames = 0;
            mFallbackPosBytes = 0;
        }
    }

    public void reset() {
        stop();
        synchronized (mStreamLock) {
            closeStreamLocked();
            mFallbackPcm = null;
            mPath = null;
            mDurationMs = 0;
        }
        if (mTrack != null) { mTrack.release(); mTrack = null; }
    }

    public void release() {
        reset();
        mCompletionListener = null;
        mPreparedListener = null;
        mErrorListener = null;
        mInfoListener = null;
        mSeekCompleteListener = null;
        mBufferingUpdateListener = null;
        mVideoSizeChangedListener = null;
        mNextPlayer = null;
    }
}
