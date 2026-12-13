package android.media;

import android.content.ComponentName;
import android.view.KeyEvent;
import java.util.concurrent.atomic.AtomicInteger;

public class AudioManager {
    public static final String ACTION_AUDIO_BECOMING_NOISY = "android.media.AUDIO_BECOMING_NOISY";
    public static final String ACTION_HEADSET_PLUG = "android.intent.action.HEADSET_PLUG";
    public static final String ACTION_SCO_AUDIO_STATE_UPDATED = "android.media.ACTION_SCO_AUDIO_STATE_UPDATED";
    public static final String RINGER_MODE_CHANGED_ACTION = "android.media.RINGER_MODE_CHANGED";

    public static final int STREAM_VOICE_CALL = 0;
    public static final int STREAM_SYSTEM = 1;
    public static final int STREAM_RING = 2;
    public static final int STREAM_MUSIC = 3;
    public static final int STREAM_ALARM = 4;
    public static final int STREAM_NOTIFICATION = 5;
    public static final int STREAM_DTMF = 8;
    public static final int STREAM_ACCESSIBILITY = 10;

    public static final int ADJUST_RAISE = 1;
    public static final int ADJUST_LOWER = -1;
    public static final int ADJUST_SAME = 0;
    public static final int ADJUST_MUTE = -100;
    public static final int ADJUST_UNMUTE = 100;
    public static final int ADJUST_TOGGLE_MUTE = 101;

    public static final int FLAG_SHOW_UI = 1 << 0;
    public static final int FLAG_ALLOW_RINGER_MODES = 1 << 1;
    public static final int FLAG_PLAY_SOUND = 1 << 2;
    public static final int FLAG_REMOVE_SOUND_AND_VIBRATE = 1 << 3;
    public static final int FLAG_VIBRATE = 1 << 4;

    public static final int RINGER_MODE_SILENT = 0;
    public static final int RINGER_MODE_VIBRATE = 1;
    public static final int RINGER_MODE_NORMAL = 2;

    public static final int MODE_INVALID = -2;
    public static final int MODE_CURRENT = -1;
    public static final int MODE_NORMAL = 0;
    public static final int MODE_RINGTONE = 1;
    public static final int MODE_IN_CALL = 2;
    public static final int MODE_IN_COMMUNICATION = 3;

    public static final int GET_DEVICES_INPUTS = 1;
    public static final int GET_DEVICES_OUTPUTS = 2;
    public static final int GET_DEVICES_ALL = GET_DEVICES_INPUTS | GET_DEVICES_OUTPUTS;

    public static final String PROPERTY_OUTPUT_SAMPLE_RATE = "android.media.property.OUTPUT_SAMPLE_RATE";
    public static final String PROPERTY_OUTPUT_FRAMES_PER_BUFFER = "android.media.property.OUTPUT_FRAMES_PER_BUFFER";

    public static final int AUDIOFOCUS_NONE = 0;
    public static final int AUDIOFOCUS_GAIN = 1;
    public static final int AUDIOFOCUS_GAIN_TRANSIENT = 2;
    public static final int AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK = 3;
    public static final int AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE = 4;
    public static final int AUDIOFOCUS_LOSS = -1;
    public static final int AUDIOFOCUS_LOSS_TRANSIENT = -2;
    public static final int AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK = -3;
    public static final int AUDIOFOCUS_REQUEST_FAILED = 0;
    public static final int AUDIOFOCUS_REQUEST_GRANTED = 1;
    public static final int AUDIOFOCUS_REQUEST_DELAYED = 2;
    public static final int AUDIO_SESSION_ID_GENERATE = 0;

    public interface OnAudioFocusChangeListener {
        void onAudioFocusChange(int focusChange);
    }

    public static abstract class AudioRecordingCallback {
        public AudioRecordingCallback() {}
        public void onRecordingConfigChanged(java.util.List<AudioRecordingConfiguration> configs) {}
    }

    private static final AtomicInteger sNextSessionId = new AtomicInteger(1);
    private int mVolume = 12;
    private int mRingerMode = RINGER_MODE_NORMAL;
    private int mMode = MODE_NORMAL;
    private boolean mSpeakerphoneOn = true;
    private boolean mMicrophoneMute = false;
    private OnAudioFocusChangeListener mFocusOwner;

    public int getStreamMaxVolume(int streamType) { return 15; }
    public int getStreamMinVolume(int streamType) { return 0; }
    public int getStreamVolume(int streamType) { return mVolume; }
    public void setStreamVolume(int streamType, int index, int flags) {
        mVolume = Math.max(0, Math.min(15, index));
    }
    public void adjustStreamVolume(int streamType, int direction, int flags) {
        if (direction == ADJUST_RAISE) setStreamVolume(streamType, mVolume + 1, flags);
        else if (direction == ADJUST_LOWER) setStreamVolume(streamType, mVolume - 1, flags);
        else if (direction == ADJUST_MUTE) setStreamVolume(streamType, 0, flags);
    }
    public void adjustVolume(int direction, int flags) {
        adjustStreamVolume(STREAM_MUSIC, direction, flags);
    }
    public void adjustSuggestedStreamVolume(int direction, int suggestedStreamType, int flags) {
        adjustStreamVolume(suggestedStreamType, direction, flags);
    }
    public boolean isVolumeFixed() { return false; }

    public int getRingerMode() { return mRingerMode; }
    public void setRingerMode(int ringerMode) { mRingerMode = ringerMode; }
    public int getMode() { return mMode; }
    public void setMode(int mode) { mMode = mode; }

    public boolean isMusicActive() { return false; }
    public boolean isWiredHeadsetOn() { return false; }
    public boolean isBluetoothA2dpOn() { return false; }
    public boolean isBluetoothScoOn() { return false; }
    public boolean isSpeakerphoneOn() { return mSpeakerphoneOn; }
    public void setSpeakerphoneOn(boolean on) { mSpeakerphoneOn = on; }
    public boolean isMicrophoneMute() { return mMicrophoneMute; }
    public void setMicrophoneMute(boolean on) { mMicrophoneMute = on; }
    public boolean isStreamMute(int streamType) { return mVolume == 0; }

    public synchronized int requestAudioFocus(OnAudioFocusChangeListener l, int streamType, int durationHint) {
        if (mFocusOwner != null && mFocusOwner != l) {
            try {
                mFocusOwner.onAudioFocusChange(durationHint == AUDIOFOCUS_GAIN ? AUDIOFOCUS_LOSS : AUDIOFOCUS_LOSS_TRANSIENT);
            } catch (Throwable ignored) {}
        }
        mFocusOwner = l;
        return AUDIOFOCUS_REQUEST_GRANTED;
    }

    public synchronized int abandonAudioFocus(OnAudioFocusChangeListener l) {
        if (mFocusOwner == l) mFocusOwner = null;
        return AUDIOFOCUS_REQUEST_GRANTED;
    }

    private static OnAudioFocusChangeListener extractFocusListener(AudioFocusRequest req) {
        if (req == null) return null;
        try {
            java.lang.reflect.Method m = req.getClass().getMethod("getOnAudioFocusChangeListener");
            Object v = m.invoke(req);
            return (v instanceof OnAudioFocusChangeListener) ? (OnAudioFocusChangeListener) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public int requestAudioFocus(AudioFocusRequest focusRequest) {
        if (focusRequest == null) return AUDIOFOCUS_REQUEST_FAILED;
        return requestAudioFocus(extractFocusListener(focusRequest),
                                 STREAM_MUSIC, focusRequest.getFocusGain());
    }

    public int abandonAudioFocusRequest(AudioFocusRequest focusRequest) {
        if (focusRequest == null) return AUDIOFOCUS_REQUEST_FAILED;
        return abandonAudioFocus(extractFocusListener(focusRequest));
    }

    public void registerMediaButtonEventReceiver(ComponentName eventReceiver) {}
    public void unregisterMediaButtonEventReceiver(ComponentName eventReceiver) {}
    public void dispatchMediaKeyEvent(KeyEvent keyEvent) {}

    public AudioDeviceInfo[] getDevices(int flags) { return new AudioDeviceInfo[0]; }
    public String getProperty(String key) {
        if (PROPERTY_OUTPUT_SAMPLE_RATE.equals(key)) return "44100";
        if (PROPERTY_OUTPUT_FRAMES_PER_BUFFER.equals(key)) return "512";
        return null;
    }
    public void setParameters(String keyValuePairs) {}
    public String getParameters(String keys) { return ""; }
    public int generateAudioSessionId() { return sNextSessionId.getAndIncrement(); }
}
