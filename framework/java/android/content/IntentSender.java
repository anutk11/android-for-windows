package android.content;

import android.app.PendingIntent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.AndroidException;

/**
 * Pure-Java android.content.IntentSender bridging PendingIntent and PackageInstaller
 * status callbacks without requiring Android system_server Binder IPC.
 */
public class IntentSender implements Parcelable {
    public static class SendIntentException extends AndroidException {
        public SendIntentException() {}
        public SendIntentException(String name) { super(name); }
        public SendIntentException(Exception cause) { super(cause); }
    }

    public interface OnFinished {
        void onSendFinished(IntentSender intentSender, Intent intent, int resultCode,
                            String resultData, Bundle resultExtras);
    }

    private final PendingIntent mTarget;

    public IntentSender(PendingIntent target) {
        mTarget = target;
    }

    IntentSender() {
        mTarget = null;
    }

    public void sendIntent(Context context, int code, Intent intent,
                           OnFinished onFinished, Handler handler) throws SendIntentException {
        sendIntent(context, code, intent, onFinished, handler, null);
    }

    public void sendIntent(Context context, int code, Intent intent,
                           final OnFinished onFinished, Handler handler,
                           String requiredPermission) throws SendIntentException {
        if (mTarget == null) {
            if (onFinished != null) {
                Runnable r = new Runnable() {
                    @Override public void run() {
                        onFinished.onSendFinished(IntentSender.this, intent, code, null, null);
                    }
                };
                if (handler != null) handler.post(r);
                else r.run();
            }
            return;
        }
        try {
            PendingIntent.OnFinished bridge = (onFinished != null) ? new PendingIntent.OnFinished() {
                @Override
                public void onSendFinished(PendingIntent pi, Intent sent, int rc, String data, Bundle extras) {
                    onFinished.onSendFinished(IntentSender.this, sent, rc, data, extras);
                }
            } : null;
            mTarget.send(context, code, intent, bridge, handler, requiredPermission);
        } catch (PendingIntent.CanceledException e) {
            throw new SendIntentException(e);
        }
    }

    public String getTargetPackage() {
        return mTarget != null ? mTarget.getTargetPackage() : "com.afw.app";
    }

    public String getCreatorPackage() { return getTargetPackage(); }
    public int getCreatorUid() { return mTarget != null ? mTarget.getCreatorUid() : 10000; }

    @Override
    public boolean equals(Object otherObj) {
        if (this == otherObj) return true;
        if (!(otherObj instanceof IntentSender)) return false;
        IntentSender o = (IntentSender) otherObj;
        return mTarget == null ? o.mTarget == null : mTarget.equals(o.mTarget);
    }

    @Override
    public int hashCode() {
        return mTarget != null ? mTarget.hashCode() : 0;
    }

    @Override
    public String toString() {
        return "IntentSender{" + mTarget + "}";
    }

    @Override public int describeContents() { return 0; }

    @Override
    public void writeToParcel(Parcel out, int flags) {
        PendingIntent.writePendingIntentOrNullToParcel(mTarget, out);
    }

    public static void writeIntentSenderOrNullToParcel(IntentSender sender, Parcel out) {
        if (sender == null) {
            out.writeInt(0);
        } else {
            out.writeInt(1);
            sender.writeToParcel(out, 0);
        }
    }

    public static IntentSender readIntentSenderOrNullFromParcel(Parcel in) {
        if (in == null || in.readInt() == 0) return null;
        return CREATOR.createFromParcel(in);
    }

    public static final Creator<IntentSender> CREATOR = new Creator<IntentSender>() {
        @Override
        public IntentSender createFromParcel(Parcel in) {
            return new IntentSender(PendingIntent.readPendingIntentOrNullFromParcel(in));
        }
        @Override
        public IntentSender[] newArray(int size) { return new IntentSender[size]; }
    };
}
