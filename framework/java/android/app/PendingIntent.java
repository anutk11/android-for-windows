package android.app;

import android.content.Context;
import android.content.Intent;

public final class PendingIntent {
    public static final int FLAG_ONE_SHOT = 1 << 30;
    public static final int FLAG_UPDATE_CURRENT = 1 << 27;
    public static final int FLAG_IMMUTABLE = 1 << 26;
    public static final int FLAG_MUTABLE = 1 << 25;

    private final Intent mIntent;
    private PendingIntent(Intent intent) { mIntent = intent; }

    public static PendingIntent getActivity(Context ctx, int reqCode, Intent intent, int flags) { return new PendingIntent(intent); }
    public static PendingIntent getService(Context ctx, int reqCode, Intent intent, int flags) { return new PendingIntent(intent); }
    public static PendingIntent getBroadcast(Context ctx, int reqCode, Intent intent, int flags) { return new PendingIntent(intent); }
    public Intent getIntent() { return mIntent; }
    public void cancel() {}
}
