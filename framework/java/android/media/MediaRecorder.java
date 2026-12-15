package android.media;

import android.os.Handler;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.Executor;

/**
 * Pure-Java android.media.MediaRecorder backed by AudioRecord (WinMM waveIn microphone)
 * for voice recording apps on Windows.
 */
public class MediaRecorder implements AudioRouting, AudioRecordingMonitor, MicrophoneDirection {
    public static final class AudioSource {
        public static final int DEFAULT = 0;
        public static final int MIC = 1;
        public static final int VOICE_RECOGNITION = 6;
        public static final int VOICE_COMMUNICATION = 7;
    }

    public static final class OutputFormat {
        public static final int DEFAULT = 0;
        public static final int THREE_GPP = 1;
        public static final int MPEG_4 = 2;
        public static final int AAC_ADTS = 6;
        public static final int OGG = 11;
    }

    public static final class AudioEncoder {
        public static final int DEFAULT = 0;
        public static final int AMR_NB = 1;
        public static final int AAC = 3;
        public static final int OPUS = 7;
    }

    private int mAudioSource = AudioSource.MIC;
    private int mSampleRate = 16000;
    private int mChannels = 1;
    private String mOutputPath;
    private AudioRecord mRecord;
    private volatile boolean mRecording = false;
    private Thread mWorker;
    private volatile int mMaxAmplitude = 0;
    private AudioDeviceInfo mPreferredDevice;

    public MediaRecorder() {}
    public MediaRecorder(android.content.Context context) {}

    public void setAudioSource(int audioSource) { mAudioSource = audioSource; }
    public void setOutputFormat(int outputFormat) {}
    public void setAudioEncoder(int audioEncoder) {}
    public void setAudioSamplingRate(int samplingRate) { if (samplingRate > 0) mSampleRate = samplingRate; }
    public void setAudioChannels(int numChannels) { if (numChannels > 0) mChannels = numChannels; }
    public void setAudioEncodingBitRate(int bitRate) {}
    public void setOutputFile(String path) { mOutputPath = path; }
    public void setOutputFile(File file) { mOutputPath = file != null ? file.getAbsolutePath() : null; }
    public void prepare() throws IOException {}

    public void start() {
        if (mRecording) return;
        mRecording = true;
        int chCfg = (mChannels == 2) ? 12 : 16;
        final AudioRecord rec = new AudioRecord(mAudioSource, mSampleRate, chCfg, 2, 4096);
        mRecord = rec;
        rec.startRecording();
        mWorker = new Thread(new Runnable() {
            @Override public void run() {
                byte[] buf = new byte[2048];
                FileOutputStream fos = null;
                try {
                    if (mOutputPath != null) fos = new FileOutputStream(mOutputPath);
                    while (mRecording) {
                        int n = rec.read(buf, 0, buf.length);
                        if (n > 0) {
                            int peak = 0;
                            for (int i = 0; i + 1 < n; i += 2) {
                                int sample = (short) ((buf[i + 1] << 8) | (buf[i] & 0xFF));
                                int s = Math.abs(sample);
                                if (s > peak) peak = s;
                            }
                            mMaxAmplitude = peak;
                            if (fos != null) fos.write(buf, 0, n);
                        }
                        try { Thread.sleep(20); } catch (InterruptedException ignored) { break; }
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (fos != null) { try { fos.close(); } catch (Throwable ignored) {} }
                }
            }
        }, "afw-media-recorder");
        mWorker.setDaemon(true);
        mWorker.start();
    }

    public synchronized void stop() {
        mRecording = false;
        if (mWorker != null) {
            mWorker.interrupt();
            try { mWorker.join(500); } catch (InterruptedException ignored) {}
            mWorker = null;
        }
        if (mRecord != null) { mRecord.stop(); mRecord.release(); mRecord = null; }
    }

    public void reset() { stop(); mOutputPath = null; mMaxAmplitude = 0; }
    public void release() { reset(); }
    public int getMaxAmplitude() { int a = mMaxAmplitude; mMaxAmplitude = 0; return a; }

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
}
