package android.media.session;

import android.app.PendingIntent;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaMetadata;
import android.media.Rating;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.ResultReceiver;
import android.view.KeyEvent;
import java.util.List;

/**
 * Pure-Java android.media.session.MediaController paired with MediaSession.
 */
public final class MediaController {
    private final MediaSession.Token mToken;
    private final TransportControls mTransportControls = new TransportControls();

    public MediaController(Context context, MediaSession.Token token) {
        if (token == null) throw new IllegalArgumentException("Session token cannot be null");
        mToken = token;
    }

    private MediaSession session() { return mToken != null ? mToken.mSession : null; }

    public TransportControls getTransportControls() { return mTransportControls; }
    public boolean dispatchMediaButtonEvent(KeyEvent keyEvent) { return false; }
    public PlaybackState getPlaybackState() { return session() != null ? session().getPlaybackStateInternal() : null; }
    public MediaMetadata getMetadata() { return session() != null ? session().getMetadataInternal() : null; }
    public List<MediaSession.QueueItem> getQueue() { return session() != null ? session().getQueueInternal() : null; }
    public CharSequence getQueueTitle() { return session() != null ? session().getQueueTitleInternal() : null; }
    public Bundle getExtras() { return session() != null ? session().getExtrasInternal() : null; }
    public int getRatingType() { return session() != null ? session().getRatingTypeInternal() : 0; }
    public long getFlags() { return session() != null ? session().getFlagsInternal() : 0L; }
    public PlaybackInfo getPlaybackInfo() { return new PlaybackInfo(); }
    public PendingIntent getSessionActivity() { return session() != null ? session().getSessionActivityInternal() : null; }
    public MediaSession.Token getSessionToken() { return mToken; }
    public void setVolumeTo(int value, int flags) {}
    public void adjustVolume(int direction, int flags) {}
    public void registerCallback(Callback callback) {}
    public void registerCallback(Callback callback, Handler handler) {}
    public void unregisterCallback(Callback callback) {}
    public void sendCommand(String command, Bundle args, ResultReceiver cb) {
        MediaSession s = session();
        if (s != null && s.getCallbackInternal() != null) {
            s.getCallbackInternal().onCommand(command, args, cb);
        }
    }
    public String getPackageName() { return session() != null ? session().getPackageNameInternal() : "com.afw.app"; }
    public Bundle getSessionInfo() { return session() != null ? session().getSessionInfoInternal() : new Bundle(); }
    public String getTag() { return session() != null ? session().getTagInternal() : ""; }

    public static abstract class Callback {
        public Callback() {}
        public void onSessionDestroyed() {}
        public void onSessionEvent(String event, Bundle extras) {}
        public void onPlaybackStateChanged(PlaybackState state) {}
        public void onMetadataChanged(MediaMetadata metadata) {}
        public void onQueueChanged(List<MediaSession.QueueItem> queue) {}
        public void onQueueTitleChanged(CharSequence title) {}
        public void onExtrasChanged(Bundle extras) {}
        public void onAudioInfoChanged(PlaybackInfo info) {}
    }

    public final class TransportControls {
        TransportControls() {}
        private MediaSession.Callback cb() {
            MediaSession s = session();
            return s != null ? s.getCallbackInternal() : null;
        }
        public void prepare() { MediaSession.Callback c = cb(); if (c != null) c.onPrepare(); }
        public void prepareFromMediaId(String mediaId, Bundle extras) { MediaSession.Callback c = cb(); if (c != null) c.onPrepareFromMediaId(mediaId, extras); }
        public void prepareFromSearch(String query, Bundle extras) { MediaSession.Callback c = cb(); if (c != null) c.onPrepareFromSearch(query, extras); }
        public void prepareFromUri(Uri uri, Bundle extras) { MediaSession.Callback c = cb(); if (c != null) c.onPrepareFromUri(uri, extras); }
        public void play() { MediaSession.Callback c = cb(); if (c != null) c.onPlay(); }
        public void playFromMediaId(String mediaId, Bundle extras) { MediaSession.Callback c = cb(); if (c != null) c.onPlayFromMediaId(mediaId, extras); }
        public void playFromSearch(String query, Bundle extras) { MediaSession.Callback c = cb(); if (c != null) c.onPlayFromSearch(query, extras); }
        public void playFromUri(Uri uri, Bundle extras) { MediaSession.Callback c = cb(); if (c != null) c.onPlayFromUri(uri, extras); }
        public void skipToQueueItem(long id) { MediaSession.Callback c = cb(); if (c != null) c.onSkipToQueueItem(id); }
        public void pause() { MediaSession.Callback c = cb(); if (c != null) c.onPause(); }
        public void stop() { MediaSession.Callback c = cb(); if (c != null) c.onStop(); }
        public void seekTo(long pos) { MediaSession.Callback c = cb(); if (c != null) c.onSeekTo(pos); }
        public void fastForward() { MediaSession.Callback c = cb(); if (c != null) c.onFastForward(); }
        public void skipToNext() { MediaSession.Callback c = cb(); if (c != null) c.onSkipToNext(); }
        public void rewind() { MediaSession.Callback c = cb(); if (c != null) c.onRewind(); }
        public void skipToPrevious() { MediaSession.Callback c = cb(); if (c != null) c.onSkipToPrevious(); }
        public void setRating(Rating rating) { MediaSession.Callback c = cb(); if (c != null) c.onSetRating(rating); }
        public void setPlaybackSpeed(float speed) { MediaSession.Callback c = cb(); if (c != null) c.onSetPlaybackSpeed(speed); }
        public void sendCustomAction(PlaybackState.CustomAction customAction, Bundle args) {
            if (customAction != null) sendCustomAction(customAction.getAction(), args);
        }
        public void sendCustomAction(String action, Bundle args) {
            MediaSession.Callback c = cb(); if (c != null) c.onCustomAction(action, args);
        }
    }

    public static final class PlaybackInfo implements Parcelable {
        public static final int PLAYBACK_TYPE_LOCAL = 1;
        public static final int PLAYBACK_TYPE_REMOTE = 2;

        PlaybackInfo() {}
        public int getPlaybackType() { return PLAYBACK_TYPE_LOCAL; }
        public int getVolumeControl() { return 2; }
        public int getMaxVolume() { return 100; }
        public int getCurrentVolume() { return 100; }
        public AudioAttributes getAudioAttributes() { return null; }
        public String getVolumeControlId() { return null; }
        @Override public int describeContents() { return 0; }
        @Override public void writeToParcel(Parcel dest, int flags) {}
        @Override public String toString() { return "MediaController.PlaybackInfo{LOCAL}"; }

        public static final Creator<PlaybackInfo> CREATOR = new Creator<PlaybackInfo>() {
            @Override public PlaybackInfo createFromParcel(Parcel in) { return new PlaybackInfo(); }
            @Override public PlaybackInfo[] newArray(int size) { return new PlaybackInfo[size]; }
        };
    }
}
