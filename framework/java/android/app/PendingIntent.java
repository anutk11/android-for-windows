package android.app;

import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Bundle;
import android.os.Handler;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.AndroidException;
import com.afw.AfwLauncher;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java android.app.PendingIntent supporting real Activity, Broadcast, and Service
 * dispatch via AfwLauncher, standard flags (ONE_SHOT, NO_CREATE, CANCEL_CURRENT,
 * UPDATE_CURRENT, IMMUTABLE, MUTABLE), IntentSender bridging, and Parcelable ABI.
 */
public final class PendingIntent implements Parcelable {
    public static final int FLAG_ONE_SHOT = 1 << 30;
    public static final int FLAG_NO_CREATE = 1 << 29;
    public static final int FLAG_CANCEL_CURRENT = 1 << 28;
    public static final int FLAG_UPDATE_CURRENT = 1 << 27;
    public static final int FLAG_IMMUTABLE = 1 << 26;
    public static final int FLAG_MUTABLE = 1 << 25;
    public static final int FLAG_ALLOW_UNSAFE_IMPLICIT_INTENT = 1 << 24;

    private static final int KIND_ACTIVITY = 1;
    private static final int KIND_BROADCAST = 2;
    private static final int KIND_SERVICE = 3;
    private static final int KIND_FOREGROUND_SERVICE = 4;

    public static class CanceledException extends AndroidException {
        public CanceledException() {}
        public CanceledException(String name) { super(name); }
        public CanceledException(Exception cause) { super(cause); }
    }

    public interface OnFinished {
        void onSendFinished(PendingIntent pendingIntent, Intent intent, int resultCode,
                            String resultData, Bundle resultExtras);
    }

    private static final Map<String, PendingIntent> sRegistry = new HashMap<>();

    private final int mKind;
    private final Context mContext;
    private final int mRequestCode;
    private final String mKey;
    private Intent mIntent;
    private int mFlags;
    private boolean mCanceled;
    private boolean mSent;

    private PendingIntent(int kind, Context ctx, int reqCode, Intent intent, int flags, String key) {
        mKind = kind;
        mContext = ctx;
        mRequestCode = reqCode;
        mIntent = intent != null ? new Intent(intent) : new Intent();
        mFlags = flags;
        mKey = key;
    }

    private static String makeKey(int kind, int reqCode, Intent intent) {
        String action = (intent != null && intent.getAction() != null) ? intent.getAction() : "";
        String comp = (intent != null && intent.getComponent() != null) ? intent.getComponent().flattenToShortString() : "";
        String cls = (intent != null && intent.getClassName() != null) ? intent.getClassName() : "";
        String data = (intent != null && intent.getDataString() != null) ? intent.getDataString() : "";
        return kind + "|" + reqCode + "|" + action + "|" + comp + "|" + cls + "|" + data;
    }

    private static PendingIntent obtain(int kind, Context ctx, int reqCode, Intent intent, int flags) {
        String key = makeKey(kind, reqCode, intent);
        synchronized (sRegistry) {
            PendingIntent existing = sRegistry.get(key);
            if (existing != null && existing.mCanceled) {
                sRegistry.remove(key);
                existing = null;
            }
            if ((flags & FLAG_NO_CREATE) != 0) {
                return existing;
            }
            if (existing != null) {
                if ((flags & FLAG_CANCEL_CURRENT) != 0) {
                    existing.mCanceled = true;
                    sRegistry.remove(key);
                } else {
                    if ((flags & FLAG_UPDATE_CURRENT) != 0 && intent != null) {
                        existing.mIntent = new Intent(intent);
                        existing.mFlags = flags;
                    }
                    return existing;
                }
            }
            PendingIntent pi = new PendingIntent(kind, ctx, reqCode, intent, flags, key);
            sRegistry.put(key, pi);
            return pi;
        }
    }

    public static PendingIntent getActivity(Context ctx, int reqCode, Intent intent, int flags) {
        return obtain(KIND_ACTIVITY, ctx, reqCode, intent, flags);
    }

    public static PendingIntent getActivity(Context ctx, int reqCode, Intent intent, int flags, Bundle options) {
        return obtain(KIND_ACTIVITY, ctx, reqCode, intent, flags);
    }

    public static PendingIntent getActivities(Context ctx, int reqCode, Intent[] intents, int flags) {
        Intent top = (intents != null && intents.length > 0) ? intents[intents.length - 1] : new Intent();
        return obtain(KIND_ACTIVITY, ctx, reqCode, top, flags);
    }

    public static PendingIntent getActivities(Context ctx, int reqCode, Intent[] intents, int flags, Bundle options) {
        return getActivities(ctx, reqCode, intents, flags);
    }

    public static PendingIntent getService(Context ctx, int reqCode, Intent intent, int flags) {
        return obtain(KIND_SERVICE, ctx, reqCode, intent, flags);
    }

    public static PendingIntent getForegroundService(Context ctx, int reqCode, Intent intent, int flags) {
        return obtain(KIND_FOREGROUND_SERVICE, ctx, reqCode, intent, flags);
    }

    public static PendingIntent getBroadcast(Context ctx, int reqCode, Intent intent, int flags) {
        return obtain(KIND_BROADCAST, ctx, reqCode, intent, flags);
    }

    public Intent getIntent() { return mIntent; }

    public IntentSender getIntentSender() {
        return new IntentSender(this);
    }

    public void cancel() {
        synchronized (sRegistry) {
            mCanceled = true;
            if (sRegistry.get(mKey) == this) {
                sRegistry.remove(mKey);
            }
        }
    }

    public void send() throws CanceledException {
        send(mContext, 0, null, null, null, null, null);
    }

    public void send(int code) throws CanceledException {
        send(mContext, code, null, null, null, null, null);
    }

    public void send(Context context, int code, Intent intent) throws CanceledException {
        send(context, code, intent, null, null, null, null);
    }

    public void send(Bundle options) throws CanceledException {
        send(mContext, 0, null, null, null, null, options);
    }

    public void send(int code, OnFinished onFinished, Handler handler) throws CanceledException {
        send(mContext, code, null, onFinished, handler, null, null);
    }

    public void send(Context context, int code, Intent intent, OnFinished onFinished,
                     Handler handler) throws CanceledException {
        send(context, code, intent, onFinished, handler, null, null);
    }

    public void send(Context context, int code, Intent intent, OnFinished onFinished,
                     Handler handler, String requiredPermission) throws CanceledException {
        send(context, code, intent, onFinished, handler, requiredPermission, null);
    }

    public void send(Context context, int code, Intent fillIn, final OnFinished onFinished,
                     Handler handler, String requiredPermission, Bundle options) throws CanceledException {
        final Intent dispatchIntent;
        synchronized (sRegistry) {
            if (mCanceled) throw new CanceledException("PendingIntent has been canceled");
            if ((mFlags & FLAG_ONE_SHOT) != 0) {
                if (mSent) throw new CanceledException("One-shot PendingIntent already sent");
                mSent = true;
                mCanceled = true;
                if (sRegistry.get(mKey) == this) sRegistry.remove(mKey);
            }
            dispatchIntent = new Intent(mIntent);
            if (fillIn != null && (mFlags & FLAG_IMMUTABLE) == 0) {
                if (dispatchIntent.getAction() == null && fillIn.getAction() != null) {
                    dispatchIntent.setAction(fillIn.getAction());
                }
                if (dispatchIntent.getData() == null && fillIn.getData() != null) {
                    dispatchIntent.setData(fillIn.getData());
                }
                Bundle fillExtras = fillIn.getExtras();
                if (fillExtras != null) {
                    dispatchIntent.putExtras(fillExtras);
                }
            }
        }
        Context effectiveCtx = (context != null) ? context : mContext;
        if (mKind == KIND_BROADCAST) {
            AfwLauncher.sendBroadcast(effectiveCtx, dispatchIntent);
        } else if (mKind == KIND_SERVICE || mKind == KIND_FOREGROUND_SERVICE) {
            AfwLauncher.startService(effectiveCtx, dispatchIntent);
        } else {
            Activity act = (effectiveCtx instanceof Activity) ? (Activity) effectiveCtx : null;
            AfwLauncher.startActivity(act, dispatchIntent);
        }
        if (onFinished != null) {
            final int rc = code;
            Runnable finish = new Runnable() {
                @Override public void run() {
                    onFinished.onSendFinished(PendingIntent.this, dispatchIntent, rc, null, null);
                }
            };
            if (handler != null) handler.post(finish);
            else finish.run();
        }
    }

    public String getTargetPackage() {
        return mContext != null ? mContext.getPackageName() : "com.afw.app";
    }
    public String getCreatorPackage() { return getTargetPackage(); }
    public int getCreatorUid() { return 10000; }
    public boolean isImmutable() { return (mFlags & FLAG_IMMUTABLE) != 0; }
    public boolean isActivity() { return mKind == KIND_ACTIVITY; }
    public boolean isBroadcast() { return mKind == KIND_BROADCAST; }
    public boolean isService() { return mKind == KIND_SERVICE; }
    public boolean isForegroundService() { return mKind == KIND_FOREGROUND_SERVICE; }

    @Override
    public boolean equals(Object otherObj) {
        if (this == otherObj) return true;
        if (!(otherObj instanceof PendingIntent)) return false;
        PendingIntent o = (PendingIntent) otherObj;
        return mKind == o.mKind && mRequestCode == o.mRequestCode && mKey.equals(o.mKey);
    }

    @Override
    public int hashCode() {
        return mKey.hashCode();
    }

    @Override
    public String toString() {
        return "PendingIntent{" + mKey + "}";
    }

    @Override public int describeContents() { return 0; }

    @Override
    public void writeToParcel(Parcel out, int flags) {
        out.writeInt(mKind);
        out.writeInt(mRequestCode);
        out.writeInt(mFlags);
        out.writeString(mKey);
    }

    public static void writePendingIntentOrNullToParcel(PendingIntent sender, Parcel out) {
        if (sender == null) {
            out.writeInt(0);
        } else {
            out.writeInt(1);
            sender.writeToParcel(out, 0);
        }
    }

    public static PendingIntent readPendingIntentOrNullFromParcel(Parcel in) {
        if (in == null || in.readInt() == 0) return null;
        return CREATOR.createFromParcel(in);
    }

    public static final Creator<PendingIntent> CREATOR = new Creator<PendingIntent>() {
        @Override
        public PendingIntent createFromParcel(Parcel in) {
            int kind = in.readInt();
            int req = in.readInt();
            int flg = in.readInt();
            String key = in.readString();
            synchronized (sRegistry) {
                PendingIntent existing = key != null ? sRegistry.get(key) : null;
                if (existing != null) return existing;
            }
            return new PendingIntent(kind, null, req, new Intent(), flg, key != null ? key : "");
        }
        @Override
        public PendingIntent[] newArray(int size) { return new PendingIntent[size]; }
    };
}
