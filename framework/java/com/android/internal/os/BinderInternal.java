package com.android.internal.os;

import android.os.IBinder;

/**
 * Pure-Java BinderInternal override placed ahead of Android 14 framework.jar on
 * bootclasspath so ServiceManager/WindowManagerGlobal/ViewConfiguration gracefully
 * observe "no system Binder service" instead of throwing UnsatisfiedLinkError.
 */
public class BinderInternal {
    public static final IBinder getContextObject() { return null; }
    public static final void joinThreadPool() {}
    public static final void disableBackgroundScheduling(boolean disable) {}
    public static final void setMaxThreads(int numThreads) {}
    public static final void handleGc() {}
    public static void forceGc(String reason) {}
    public static void forceBinderGc() {}
    public static long getLastGcTime() { return 0L; }
    public static void addGcWatcher(Runnable watcher) {}
    public static void nSetBinderProxyCountEnabled(boolean enabled) {}
    public static void nSetBinderProxyCountWatermarks(int high, int low) {}
}
