package android.media;

import android.content.Context;
import android.net.Uri;

/** Pure-Java Ringtone avoiding hidden IRingtonePlayer Binder IPC on Windows. */
public class Ringtone {
    private final Uri mUri;
    private int mStreamType = AudioManager.STREAM_RING;
    private AudioAttributes mAudioAttributes;
    private boolean mLooping = false;
    private float mVolume = 1.0f;
    private boolean mPlaying = false;

    Ringtone() { mUri = null; }
    Ringtone(Uri uri) { mUri = uri; }

    public void setStreamType(int streamType) { mStreamType = streamType; }
    public int getStreamType() { return mStreamType; }
    public void setAudioAttributes(AudioAttributes attributes) {
        if (attributes == null) throw new IllegalArgumentException("Invalid null AudioAttributes");
        mAudioAttributes = attributes;
    }
    public AudioAttributes getAudioAttributes() { return mAudioAttributes; }
    public void setLooping(boolean looping) { mLooping = looping; }
    public boolean isLooping() { return mLooping; }
    public void setVolume(float volume) { mVolume = Math.max(0f, Math.min(1f, volume)); }
    public float getVolume() { return mVolume; }
    public boolean setHapticGeneratorEnabled(boolean enabled) { return false; }
    public boolean isHapticGeneratorEnabled() { return false; }
    public String getTitle(Context context) { return mUri != null ? mUri.getLastPathSegment() : "Default"; }
    public void play() { mPlaying = true; }
    public void stop() { mPlaying = false; }
    public boolean isPlaying() { return mPlaying; }
}
