package android.media;

import android.os.Handler;
import com.afw.AfwHost;

/** Real WinMM waveOut-backed android.media.AudioTrack. */
public class AudioTrack implements VolumeAutomation, AudioRouting {
    public static final int MODE_STATIC = 0;
    public static final int MODE_STREAM = 1;
    public static final int PLAYSTATE_STOPPED = 1;
    public static final int PLAYSTATE_PAUSED  = 2;
    public static final int PLAYSTATE_PLAYING = 3;
    public static final int STATE_UNINITIALIZED = 0;
    public static final int STATE_INITIALIZED   = 1;
    public static final int WRITE_BLOCKING = 0;
    public static final int WRITE_NON_BLOCKING = 1;

    private final int mSampleRate;
    private final int mChannels;
    private final int mBits;
    private int mHandle = -1;
    private int mState = STATE_UNINITIALIZED;
    private int mPlayState = PLAYSTATE_STOPPED;
    private float mGain = 1.0f;
    private int mAudioSessionId = 1;
    private AudioDeviceInfo mPreferredDevice;

    public AudioTrack(int streamType, int sampleRateInHz, int channelConfig,
                      int audioFormat, int bufferSizeInBytes, int mode) {
        this(streamType, sampleRateInHz, channelConfig, audioFormat, bufferSizeInBytes, mode, 0);
    }

    public AudioTrack(int streamType, int sampleRateInHz, int channelConfig,
                      int audioFormat, int bufferSizeInBytes, int mode, int sessionId) {
        mSampleRate = sampleRateInHz > 0 ? sampleRateInHz : 44100;
        mChannels = (channelConfig == AudioFormat.CHANNEL_OUT_MONO) ? 1 : 2;
        mBits = (audioFormat == AudioFormat.ENCODING_PCM_8BIT) ? 8 : 16;
        if (sessionId > 0) mAudioSessionId = sessionId;
        try {
            mHandle = AfwHost.audioOpen(mSampleRate, mChannels, mBits);
        } catch (Throwable ignored) {}
        if (mHandle > 0) mState = STATE_INITIALIZED;
    }

    public AudioTrack(AudioAttributes attributes, AudioFormat format, int bufferSizeInBytes,
                      int mode, int sessionId) {
        this(AudioManager.STREAM_MUSIC,
             format != null ? format.getSampleRate() : 44100,
             format != null ? format.getChannelMask() : AudioFormat.CHANNEL_OUT_STEREO,
             format != null ? format.getEncoding() : AudioFormat.ENCODING_PCM_16BIT,
             bufferSizeInBytes, mode, sessionId);
    }

    public static int getMinBufferSize(int sampleRateInHz, int channelConfig, int audioFormat) {
        int ch = (channelConfig == AudioFormat.CHANNEL_OUT_MONO) ? 1 : 2;
        int bps = (audioFormat == AudioFormat.ENCODING_PCM_8BIT) ? 1 : 2;
        return Math.max(4096, (sampleRateInHz / 20) * ch * bps);
    }

    public int getState() { return mState; }
    public int getPlayState() { return mPlayState; }
    public int getSampleRate() { return mSampleRate; }
    public int getChannelCount() { return mChannels; }
    public int getAudioSessionId() { return mAudioSessionId; }
    public int setVolume(float gain) { mGain = Math.max(0f, Math.min(1f, gain)); return 0; }
    public int setStereoVolume(float leftGain, float rightGain) {
        return setVolume((leftGain + rightGain) * 0.5f);
    }

    public void play() {
        if (mState == STATE_INITIALIZED) mPlayState = PLAYSTATE_PLAYING;
    }

    public void pause() {
        if (mPlayState == PLAYSTATE_PLAYING) mPlayState = PLAYSTATE_PAUSED;
    }

    public void stop() {
        mPlayState = PLAYSTATE_STOPPED;
    }

    public int write(byte[] audioData, int offsetInBytes, int sizeInBytes) {
        if (mHandle <= 0 || audioData == null || sizeInBytes <= 0) return -1;
        return AfwHost.audioWrite(mHandle, audioData, offsetInBytes, sizeInBytes);
    }

    public int write(byte[] audioData, int offsetInBytes, int sizeInBytes, int writeMode) {
        return write(audioData, offsetInBytes, sizeInBytes);
    }

    public int write(short[] audioData, int offsetInShorts, int sizeInShorts) {
        if (mHandle <= 0 || audioData == null || sizeInShorts <= 0) return -1;
        int n = Math.min(sizeInShorts, audioData.length - offsetInShorts);
        if (n <= 0) return 0;
        byte[] pcm = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            int s = Math.round(audioData[offsetInShorts + i] * mGain);
            if (s > 32767) s = 32767;
            else if (s < -32768) s = -32768;
            pcm[i * 2]     = (byte) (s & 0xFF);
            pcm[i * 2 + 1] = (byte) ((s >> 8) & 0xFF);
        }
        int wb = AfwHost.audioWrite(mHandle, pcm, 0, pcm.length);
        return wb > 0 ? wb / 2 : wb;
    }

    public void flush() {}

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

    public void release() {
        mPlayState = PLAYSTATE_STOPPED;
        if (mHandle > 0) {
            AfwHost.audioClose(mHandle);
            mHandle = -1;
        }
        mState = STATE_UNINITIALIZED;
    }
}
