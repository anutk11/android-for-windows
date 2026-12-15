package android.media;

import android.os.Handler;
import com.afw.AfwHost;
import java.nio.ByteBuffer;
import java.util.concurrent.Executor;

/**
 * Pure-Java android.media.AudioRecord backed by Windows WinMM waveIn microphone capture
 * via AfwHost.audioRecOpen/Read/Close (graceful silence fallback in headless mode).
 */
public class AudioRecord implements AudioRouting, AudioRecordingMonitor, MicrophoneDirection {
    public static final int STATE_UNINITIALIZED = 0;
    public static final int STATE_INITIALIZED   = 1;
    public static final int RECORDSTATE_STOPPED   = 1;
    public static final int RECORDSTATE_RECORDING = 3;
    public static final int SUCCESS = 0;
    public static final int ERROR = -1;
    public static final int ERROR_BAD_VALUE = -2;
    public static final int ERROR_INVALID_OPERATION = -3;

    private final int mSampleRate;
    private final int mChannels;
    private final int mBits;
    private final int mBufferSize;
    private int mState = STATE_INITIALIZED;
    private int mRecordState = RECORDSTATE_STOPPED;
    private int mHandle = -1;
    private AudioDeviceInfo mPreferredDevice;

    public AudioRecord(int audioSource, int sampleRateInHz, int channelConfig,
                       int audioFormat, int bufferSizeInBytes) {
        mSampleRate = sampleRateInHz > 0 ? sampleRateInHz : 16000;
        mChannels = (channelConfig == 12 /* CHANNEL_IN_STEREO */) ? 2 : 1;
        mBits = (audioFormat == 3 /* ENCODING_PCM_8BIT */) ? 8 : 16;
        mBufferSize = Math.max(bufferSizeInBytes, getMinBufferSize(mSampleRate, channelConfig, audioFormat));
    }

    public static int getMinBufferSize(int sampleRateInHz, int channelConfig, int audioFormat) {
        int ch = (channelConfig == 12) ? 2 : 1;
        int bps = (audioFormat == 3) ? 1 : 2;
        return Math.max(2048, (sampleRateInHz / 10) * ch * bps);
    }

    public int getState() { return mState; }
    public int getRecordingState() { return mRecordState; }
    public int getSampleRate() { return mSampleRate; }
    public int getChannelCount() { return mChannels; }
    public int getBufferSizeInFrames() { return mBufferSize / Math.max(1, mChannels * (mBits / 8)); }
    public int getAudioSessionId() { return 1; }

    public synchronized void startRecording() {
        if (mState != STATE_INITIALIZED) return;
        if (mHandle < 0) mHandle = AfwHost.audioRecOpen(mSampleRate, mChannels, mBits);
        if (mHandle > 0) mRecordState = RECORDSTATE_RECORDING;
    }

    public synchronized void stop() {
        if (mHandle > 0) {
            AfwHost.audioRecClose(mHandle);
            mHandle = -1;
        }
        mRecordState = RECORDSTATE_STOPPED;
    }

    public synchronized void release() {
        stop();
        mState = STATE_UNINITIALIZED;
    }

    public synchronized int read(byte[] audioData, int offsetInBytes, int sizeInBytes) {
        if (audioData == null || offsetInBytes < 0 || sizeInBytes <= 0 ||
            offsetInBytes > audioData.length || sizeInBytes > audioData.length - offsetInBytes) {
            return ERROR_BAD_VALUE;
        }
        if (mRecordState != RECORDSTATE_RECORDING || mHandle <= 0) return ERROR_INVALID_OPERATION;
        return AfwHost.audioRecRead(mHandle, audioData, offsetInBytes, sizeInBytes);
    }

    public int read(byte[] audioData, int offsetInBytes, int sizeInBytes, int readMode) {
        return read(audioData, offsetInBytes, sizeInBytes);
    }

    public synchronized int read(short[] audioData, int offsetInShorts, int sizeInShorts) {
        if (audioData == null || offsetInShorts < 0 || sizeInShorts <= 0 ||
            sizeInShorts > Integer.MAX_VALUE / 2 ||
            offsetInShorts > audioData.length || sizeInShorts > audioData.length - offsetInShorts) {
            return ERROR_BAD_VALUE;
        }
        byte[] tmp = new byte[sizeInShorts * 2];
        int n = read(tmp, 0, tmp.length);
        if (n <= 0) return n;
        int ns = n / 2;
        for (int i = 0; i < ns; i++) {
            int lo = tmp[i * 2] & 0xFF;
            int hi = tmp[i * 2 + 1];
            audioData[offsetInShorts + i] = (short) ((hi << 8) | lo);
        }
        return ns;
    }

    public int read(short[] audioData, int offsetInShorts, int sizeInShorts, int readMode) {
        return read(audioData, offsetInShorts, sizeInShorts);
    }

    public synchronized int read(ByteBuffer audioBuffer, int sizeInBytes) {
        if (audioBuffer == null || sizeInBytes <= 0) return ERROR_BAD_VALUE;
        int want = Math.min(sizeInBytes, audioBuffer.remaining());
        if (want <= 0) return 0;
        byte[] tmp = new byte[want];
        int n = read(tmp, 0, want);
        if (n > 0) audioBuffer.put(tmp, 0, n);
        return n;
    }

    @Override public boolean setPreferredDevice(AudioDeviceInfo deviceInfo) { mPreferredDevice = deviceInfo; return true; }
    @Override public AudioDeviceInfo getPreferredDevice() { return mPreferredDevice; }
    @Override public AudioDeviceInfo getRoutedDevice() { return mPreferredDevice; }
    @Override public void addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener listener, Handler handler) {}
    @Override public void removeOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener listener) {}
    @Override public void registerAudioRecordingCallback(Executor executor, AudioManager.AudioRecordingCallback cb) {}
    @Override public void unregisterAudioRecordingCallback(AudioManager.AudioRecordingCallback cb) {}
    @Override public AudioRecordingConfiguration getActiveRecordingConfiguration() { return null; }
    @Override public boolean setPreferredMicrophoneDirection(int direction) { return true; }
    @Override public boolean setPreferredMicrophoneFieldDimension(float zoom) { return true; }

    public static class Builder {
        private int mSource = 1;
        private int mRate = 16000;
        private int mChan = 16;
        private int mFmt = 2;
        private int mBuf = 4096;

        public Builder setAudioSource(int source) { mSource = source; return this; }
        public Builder setBufferSizeInBytes(int bufferSizeInBytes) { mBuf = bufferSizeInBytes; return this; }
        public AudioRecord build() { return new AudioRecord(mSource, mRate, mChan, mFmt, mBuf); }
    }
}
