package android.app;

import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.IBinder;

public abstract class Service extends ContextWrapper implements ComponentCallbacks2 {
    public static final int START_STICKY_COMPATIBILITY = 0;
    public static final int START_STICKY = 1;
    public static final int START_NOT_STICKY = 2;
    public static final int START_REDELIVER_INTENT = 3;
    public static final int START_FLAG_REDELIVERY = 0x0001;
    public static final int START_FLAG_RETRY = 0x0002;
    public static final int STOP_FOREGROUND_REMOVE = 1;
    public static final int STOP_FOREGROUND_DETACH = 2;

    private Application mApplication;

    public Service() { super(null); }

    public final void attachInternal(Context base, Application app) {
        attachBaseContext(base);
        mApplication = app;
    }

    public final Application getApplication() { return mApplication; }

    public void onCreate() {}
    public void onStart(Intent intent, int startId) {}
    public int onStartCommand(Intent intent, int flags, int startId) {
        onStart(intent, startId);
        return START_NOT_STICKY;
    }
    public void onDestroy() {}
    @Override public void onConfigurationChanged(Configuration newConfig) {}
    @Override public void onLowMemory() {}
    @Override public void onTrimMemory(int level) {}
    public void onTaskRemoved(Intent rootIntent) {}
    public IBinder onBind(Intent intent) { return null; }
    public boolean onUnbind(Intent intent) { return false; }
    public void onRebind(Intent intent) {}
    public final void startForeground(int id, Notification notification) {}
    public final void startForeground(int id, Notification notification, int foregroundServiceType) {}
    public final void stopForeground(boolean removeNotification) {}
    public final void stopForeground(int flags) {}
    public final void stopSelf() { com.afw.AfwLauncher.stopServiceInstance(this); }
    public final void stopSelf(int startId) { stopSelf(); }
    public final boolean stopSelfResult(int startId) { stopSelf(); return true; }
}
