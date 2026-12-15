package android.media.session;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.Rating;
import android.media.VolumeProvider;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.ResultReceiver;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Pure-Java android.media.session.MediaSession overriding Android 14 framework.jar's
 * Binder-backed MediaSession so media players work cleanly without system_server.
 */
public final class MediaSession {
    public static final int FLAG_HANDLES_MEDIA_BUTTONS = 1 << 0;
    public static final int FLAG_HANDLES_TRANSPORT_CONTROLS = 1 << 1;

    private static final AtomicInteger sNextTokenId = new AtomicInteger(1);

    private final Context mContext;
    private final String mTag;
    private final Bundle mSessionInfo;
    private final Token mToken;
    private final MediaController mController;
    private Callback mCallback;
    private PendingIntent mSessionActivity;
    private PendingIntent mMediaButtonReceiver;
    private int mFlags;
    private boolean mActive;
    private PlaybackState mPlaybackState;
    private MediaMetadata mMetadata;
    private List<QueueItem> mQueue;
    private CharSequence mQueueTitle;
    private int mRatingType;
    private Bundle mExtras;

    public MediaSession(Context context, String tag) {
        this(context, tag, null);
    }

    public MediaSession(Context context, String tag, Bundle sessionInfo) {
        mContext = context;
        mTag = tag != null ? tag : "afw-media-session";
        mSessionInfo = sessionInfo != null ? new Bundle(sessionInfo) : null;
        mToken = new Token(sNextTokenId.getAndIncrement(), this);
        mController = new MediaController(context, mToken);
    }

    public void setCallback(Callback callback) { setCallback(callback, null); }
    public void setCallback(Callback callback, Handler handler) { mCallback = callback; }
    Callback getCallbackInternal() { return mCallback; }
    String getPackageNameInternal() { return mContext != null ? mContext.getPackageName() : "com.afw.app"; }
    String getTagInternal() { return mTag; }
    Bundle getSessionInfoInternal() { return mSessionInfo != null ? new Bundle(mSessionInfo) : new Bundle(); }

    public void setSessionActivity(PendingIntent pi) { mSessionActivity = pi; }
    PendingIntent getSessionActivityInternal() { return mSessionActivity; }
    public void setMediaButtonReceiver(PendingIntent mbr) { mMediaButtonReceiver = mbr; }
    public void setMediaButtonBroadcastReceiver(ComponentName broadcastReceiver) {}
    public void setFlags(int flags) { mFlags = flags; }
    long getFlagsInternal() { return mFlags; }
    public void setPlaybackToLocal(AudioAttributes attributes) {}
    public void setPlaybackToRemote(VolumeProvider volumeProvider) {}
    public void setActive(boolean active) { mActive = active; }
    public boolean isActive() { return mActive; }
    public void sendSessionEvent(String event, Bundle extras) {}
    public void release() { mActive = false; mCallback = null; }
    public Token getSessionToken() { return mToken; }
    public MediaController getController() { return mController; }

    public void setPlaybackState(PlaybackState state) { mPlaybackState = state; }
    PlaybackState getPlaybackStateInternal() { return mPlaybackState; }

    public void setMetadata(MediaMetadata metadata) { mMetadata = metadata; }
    MediaMetadata getMetadataInternal() { return mMetadata; }

    public void setQueue(List<QueueItem> queue) {
        mQueue = queue != null ? Collections.unmodifiableList(queue) : null;
    }
    List<QueueItem> getQueueInternal() { return mQueue; }

    public void setQueueTitle(CharSequence title) { mQueueTitle = title; }
    CharSequence getQueueTitleInternal() { return mQueueTitle; }

    public void setRatingType(int type) { mRatingType = type; }
    int getRatingTypeInternal() { return mRatingType; }

    public void setExtras(Bundle extras) { mExtras = extras != null ? new Bundle(extras) : null; }
    Bundle getExtrasInternal() { return mExtras != null ? new Bundle(mExtras) : null; }

    public MediaSessionManager.RemoteUserInfo getCurrentControllerInfo() {
        return new MediaSessionManager.RemoteUserInfo(getPackageNameInternal(), 1, 1000);
    }

    public static final class Token implements Parcelable {
        final int mId;
        final MediaSession mSession;

        Token() {
            mId = sNextTokenId.getAndIncrement();
            mSession = null;
        }

        Token(int id, MediaSession session) {
            mId = id;
            mSession = session;
        }

        @Override public int describeContents() { return 0; }
        @Override public void writeToParcel(Parcel dest, int flags) { dest.writeInt(mId); }
        @Override public int hashCode() { return mId; }
        @Override public boolean equals(Object o) {
            return (o instanceof Token) && ((Token) o).mId == mId;
        }

        public static final Creator<Token> CREATOR = new Creator<Token>() {
            @Override public Token createFromParcel(Parcel in) {
                return new Token(in.readInt(), null);
            }
            @Override public Token[] newArray(int size) { return new Token[size]; }
        };
    }

    public static abstract class Callback {
        public Callback() {}
        public void onCommand(String command, Bundle args, ResultReceiver cb) {}
        public boolean onMediaButtonEvent(Intent mediaButtonIntent) { return false; }
        public void onPrepare() {}
        public void onPrepareFromMediaId(String mediaId, Bundle extras) {}
        public void onPrepareFromSearch(String query, Bundle extras) {}
        public void onPrepareFromUri(Uri uri, Bundle extras) {}
        public void onPlay() {}
        public void onPlayFromSearch(String query, Bundle extras) {}
        public void onPlayFromMediaId(String mediaId, Bundle extras) {}
        public void onPlayFromUri(Uri uri, Bundle extras) {}
        public void onSkipToQueueItem(long id) {}
        public void onPause() {}
        public void onSkipToNext() {}
        public void onSkipToPrevious() {}
        public void onFastForward() {}
        public void onRewind() {}
        public void onStop() {}
        public void onSeekTo(long pos) {}
        public void onSetRating(Rating rating) {}
        public void onSetPlaybackSpeed(float speed) {}
        public void onCustomAction(String action, Bundle extras) {}
    }

    public static final class QueueItem implements Parcelable {
        public static final int UNKNOWN_ID = -1;
        private final MediaDescription mDescription;
        private final long mId;

        public QueueItem(MediaDescription description, long id) {
            if (description == null) throw new IllegalArgumentException("Description cannot be null.");
            if (id == UNKNOWN_ID) throw new IllegalArgumentException("Id cannot be QueueItem.UNKNOWN_ID");
            mDescription = description;
            mId = id;
        }

        public MediaDescription getDescription() { return mDescription; }
        public long getQueueId() { return mId; }
        @Override public int describeContents() { return 0; }
        @Override public void writeToParcel(Parcel dest, int flags) {
            dest.writeLong(mId);
        }
        @Override public String toString() {
            return "MediaSession.QueueItem {Description=" + mDescription + ", Id=" + mId + "}";
        }
        @Override public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof QueueItem)) return false;
            QueueItem q = (QueueItem) o;
            return mId == q.mId && mDescription.equals(q.mDescription);
        }

        public static final Creator<QueueItem> CREATOR = new Creator<QueueItem>() {
            @Override public QueueItem createFromParcel(Parcel in) { return null; }
            @Override public QueueItem[] newArray(int size) { return new QueueItem[size]; }
        };
    }
}
