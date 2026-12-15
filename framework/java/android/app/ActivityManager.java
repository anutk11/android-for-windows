package android.app;

import com.afw.AfwAxml;
import com.afw.AfwLauncher;
import java.util.Collections;
import java.util.List;

public class ActivityManager {
    public static class MemoryInfo {
        public long availMem = 4L * 1024L * 1024L * 1024L;
        public long totalMem = 8L * 1024L * 1024L * 1024L;
        public long threshold = 128L * 1024L * 1024L;
        public boolean lowMemory = false;
    }

    public static class RunningAppProcessInfo {
        public static final int IMPORTANCE_FOREGROUND = 100;
        public static final int IMPORTANCE_VISIBLE = 200;
        public static final int IMPORTANCE_SERVICE = 300;
        public static final int IMPORTANCE_CACHED = 400;

        public String processName;
        public int pid;
        public int uid;
        public String[] pkgList;
        public int importance = IMPORTANCE_FOREGROUND;

        public RunningAppProcessInfo() {}
        public RunningAppProcessInfo(String processName, int pid, String[] pkgList) {
            this.processName = processName;
            this.pid = pid;
            this.pkgList = pkgList;
        }
    }

    public int getMemoryClass() { return 256; }
    public int getLargeMemoryClass() { return 512; }
    public boolean isLowRamDevice() { return false; }
    public static boolean isLowRamDeviceStatic() { return false; }
    public void getMemoryInfo(MemoryInfo outInfo) {
        if (outInfo != null) {
            outInfo.availMem = 4L * 1024L * 1024L * 1024L;
            outInfo.totalMem = 8L * 1024L * 1024L * 1024L;
            outInfo.lowMemory = false;
        }
    }

    public List<RunningAppProcessInfo> getRunningAppProcesses() {
        AfwAxml.ManifestInfo mi = AfwLauncher.getManifest();
        String pkg = mi != null && mi.packageName != null ? mi.packageName : "com.afw.app";
        RunningAppProcessInfo info = new RunningAppProcessInfo(pkg, android.os.Process.myPid(), new String[] { pkg });
        info.uid = 10000;
        return Collections.singletonList(info);
    }

    public static class RecentTaskInfo {
        public int id;
        public int persistentId;
        public android.content.Intent baseIntent;
    }

    public static class AppTask {
        AppTask() {}
        public void finishAndRemoveTask() {}
        public void moveToFront() {}
        public void setExcludeFromRecents(boolean exclude) {}
        public void startActivity(android.content.Context context, android.content.Intent intent, android.os.Bundle options) {}
        public RecentTaskInfo getTaskInfo() { return null; }
    }

    public List<AppTask> getAppTasks() {
        return Collections.emptyList();
    }

    public static void getMyMemoryState(RunningAppProcessInfo outState) {
        if (outState != null) {
            outState.importance = RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
            outState.pid = android.os.Process.myPid();
        }
    }

    public List<ApplicationExitInfo> getHistoricalProcessExitReasons(String packageName, int pid, int maxNum) {
        return Collections.emptyList();
    }

    public boolean isBackgroundRestricted() { return false; }

    public android.content.pm.ConfigurationInfo getDeviceConfigurationInfo() {
        android.content.pm.ConfigurationInfo ci = new android.content.pm.ConfigurationInfo();
        ci.reqGlEsVersion = 0x00030000;
        ci.reqTouchScreen = android.content.res.Configuration.TOUCHSCREEN_FINGER;
        ci.reqKeyboardType = android.content.res.Configuration.KEYBOARD_QWERTY;
        ci.reqNavigation = android.content.res.Configuration.NAVIGATION_NONAV;
        ci.reqInputFeatures = 0;
        return ci;
    }
}
