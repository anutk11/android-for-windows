package com.afw;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * APK runtime host inside real Android 14 libart.so.
 *
 * Opens the APK via java.util.zip.ZipFile, extracts native lib/x86_64/*.so,
 * parses AndroidManifest.xml + resources.arsc, boots Application & main Activity,
 * and drives the Win32 60 FPS render + input + Looper event loop.
 */
public final class AfwLauncher {
    private static ZipFile sApkZip;
    private static String sApkPath;
    private static File sDataDir;
    private static AfwAxml.ManifestInfo sManifest;
    private static Map<Integer, String> sResStrings = new HashMap<>();
    private static Map<Integer, Integer> sResInts = new HashMap<>();
    private static Map<Integer, String> sResNames = new HashMap<>();
    private static Map<Integer, Integer> sResTypes = new HashMap<>();
    private static Map<Integer, String[]> sResStringArrays = new HashMap<>();
    private static Map<Integer, int[]> sResIntArrays = new HashMap<>();
    private static Map<Integer, AfwAxml.StyleBag> sResStyles = new HashMap<>();
    private static Map<Integer, String> sResTypeNames = new HashMap<>();
    private static final Map<String, String> sArm64Libs = new HashMap<>();
    private static Application sApplication;
    private static final java.util.List<android.content.ContentProvider> sContentProviders = new java.util.ArrayList<>();
    private static final Deque<Activity> sActivityStack = new ArrayDeque<>();
    private static boolean sRunning = true;
    private static long sTouchDownTime = 0;

    private static ClassLoader sAppClassLoader;

    private AfwLauncher() {}

    /** Internal host frame policy. A clean, unchanged tree needs no traversal. */
    public static boolean needsFrame(View root, View previousRoot, boolean activityChanged,
            boolean resized, boolean inputHandled, boolean messagesHandled, int width, int height) {
        return activityChanged || resized || inputHandled || messagesHandled || root != previousRoot
            || (root != null && (root.isDirty() || root.isLayoutRequested()
                || root.getWidth() != width || root.getHeight() != height));
    }

    public static ZipFile getApkZip() { return sApkZip; }
    public static String getApkPath() { return sApkPath; }
    public static File getDataDir() { return sDataDir; }
    public static AfwAxml.ManifestInfo getManifest() { return sManifest; }
    public static Application getApplication() { return sApplication; }
    public static Map<Integer, String> getResourceStrings() { return sResStrings; }
    public static String getArm64LibPath(String libName) {
        if (libName == null) return null;
        String key = libName.endsWith(".so") ? libName : ("lib" + libName + ".so");
        return sArm64Libs.get(key);
    }
    public static ClassLoader getAppClassLoader() {
        return sAppClassLoader != null ? sAppClassLoader : ClassLoader.getSystemClassLoader();
    }

    public static void requestFinish(final Activity act) {
        if (Thread.currentThread() != Looper.getMainLooper().getThread()) {
            new android.os.Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override public void run() { requestFinish(act); }
            });
            return;
        }
        boolean wasTop = (!sActivityStack.isEmpty() && sActivityStack.peek() == act);
        sActivityStack.remove(act);
        act.dispatchPause();
        act.dispatchStop();
        act.dispatchDestroy();
        if (wasTop && !sActivityStack.isEmpty()) {
            Activity top = sActivityStack.peek();
            if (top != null) top.dispatchResume();
        }
    }

    public static void startActivity(final Activity from, final Intent intent) {
        if (intent == null) return;
        if (intent.getClassName() == null) {
            if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
                String uri = intent.getData().toString();
                if (uri.startsWith("http://") || uri.startsWith("https://")) {
                    AfwHost.openUrl(uri);
                }
            }
            return;
        }
        if (Thread.currentThread() != Looper.getMainLooper().getThread()) {
            new android.os.Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override public void run() { startActivity(from, intent); }
            });
            return;
        }
        try {
            Activity prev = sActivityStack.peek();
            if (prev != null) prev.dispatchPause();
            Class<?> cls = Class.forName(intent.getClassName(), true, getAppClassLoader());
            Activity next = (Activity) cls.getDeclaredConstructor().newInstance();
            next.attachAfw(sApplication, intent);
            sActivityStack.push(next);
            next.dispatchCreate(null);
            if (!next.isFinishing()) {
                next.dispatchStart();
                next.dispatchResume();
            }
        } catch (Throwable t) {
            System.err.println("[afw] startActivity failed: " + t);
            t.printStackTrace();
        }
    }

    private static final java.util.Map<String, android.app.Service> sRunningServices = new java.util.HashMap<>();
    private static int sServiceStartId = 0;

    public static android.content.ComponentName startService(final android.content.Context from, final Intent intent) {
        if (intent == null) return null;
        String clsName = intent.getClassName();
        if (clsName == null && intent.getComponent() != null) clsName = intent.getComponent().getClassName();
        if (clsName == null || clsName.isEmpty()) return null;
        final String targetCls = clsName;
        final String pkg = (sManifest != null && sManifest.packageName != null) ? sManifest.packageName : "com.afw.app";
        Runnable runStart = new Runnable() {
            @Override public void run() {
                try {
                    android.app.Service svc;
                    boolean created = false;
                    synchronized (sRunningServices) {
                        svc = sRunningServices.get(targetCls);
                        if (svc == null) {
                            Class<?> cls = Class.forName(targetCls, true, getAppClassLoader());
                            svc = (android.app.Service) cls.getDeclaredConstructor().newInstance();
                            svc.attachInternal(sApplication != null ? sApplication : from, sApplication);
                            sRunningServices.put(targetCls, svc);
                            created = true;
                        }
                    }
                    if (created) svc.onCreate();
                    svc.onStartCommand(intent, 0, ++sServiceStartId);
                } catch (Throwable t) {
                    System.err.println("[afw] startService(" + targetCls + ") error: " + t);
                    t.printStackTrace(System.err);
                }
            }
        };
        if (Thread.currentThread() == Looper.getMainLooper().getThread()) {
            runStart.run();
        } else {
            new android.os.Handler(Looper.getMainLooper()).post(runStart);
        }
        return new android.content.ComponentName(pkg, targetCls);
    }

    public static boolean stopService(Intent intent) {
        if (intent == null) return false;
        String clsName = intent.getClassName();
        if (clsName == null && intent.getComponent() != null) clsName = intent.getComponent().getClassName();
        if (clsName == null) return false;
        android.app.Service svc;
        synchronized (sRunningServices) {
            svc = sRunningServices.remove(clsName);
        }
        if (svc != null) {
            try { svc.onDestroy(); } catch (Throwable ignored) {}
            return true;
        }
        return false;
    }

    public static void stopServiceInstance(android.app.Service svc) {
        if (svc == null) return;
        boolean removed = false;
        synchronized (sRunningServices) {
            java.util.Iterator<java.util.Map.Entry<String, android.app.Service>> it = sRunningServices.entrySet().iterator();
            while (it.hasNext()) {
                if (it.next().getValue() == svc) {
                    it.remove();
                    removed = true;
                }
            }
        }
        if (removed) {
            try { svc.onDestroy(); } catch (Throwable ignored) {}
        }
    }

    private static final class ServiceBinding {
        final String className;
        final android.content.ComponentName component;
        final Intent intent;
        final android.app.Service service;
        ServiceBinding(String cls, android.content.ComponentName comp, Intent i, android.app.Service s) {
            className = cls; component = comp; intent = i; service = s;
        }
    }

    private static final java.util.Map<android.content.ServiceConnection, ServiceBinding> sServiceBindings =
            new java.util.IdentityHashMap<>();

    public static boolean bindService(final android.content.Context from, final Intent intent,
                                      final android.content.ServiceConnection conn, final int flags) {
        if (intent == null || conn == null) return false;
        String clsName = intent.getClassName();
        if (clsName == null && intent.getComponent() != null) clsName = intent.getComponent().getClassName();
        if (clsName == null || clsName.isEmpty()) return false;
        final String targetCls = clsName;
        final String pkg = (sManifest != null && sManifest.packageName != null) ? sManifest.packageName : "com.afw.app";
        final android.content.ComponentName comp = new android.content.ComponentName(pkg, targetCls);

        Runnable doBind = new Runnable() {
            @Override public void run() {
                try {
                    android.app.Service svc;
                    boolean created = false;
                    synchronized (sRunningServices) {
                        svc = sRunningServices.get(targetCls);
                        if (svc == null && (flags & android.content.Context.BIND_AUTO_CREATE) != 0) {
                            ClassLoader cl = getAppClassLoader();
                            Class<?> cls = (cl != null)
                                    ? Class.forName(targetCls, true, cl)
                                    : Class.forName(targetCls);
                            svc = (android.app.Service) cls.getDeclaredConstructor().newInstance();
                            svc.attachInternal(sApplication != null ? sApplication : from, sApplication);
                            sRunningServices.put(targetCls, svc);
                            created = true;
                        }
                    }
                    if (svc == null) return;
                    if (created) svc.onCreate();
                    android.os.IBinder binder = svc.onBind(intent);
                    synchronized (sServiceBindings) {
                        sServiceBindings.put(conn, new ServiceBinding(targetCls, comp, intent, svc));
                    }
                    conn.onServiceConnected(comp, binder);
                } catch (Throwable t) {
                    System.err.println("[afw] bindService(" + targetCls + ") error: " + t);
                }
            }
        };
        Looper ml = Looper.getMainLooper();
        if (ml != null) {
            new android.os.Handler(ml).post(doBind);
        } else {
            doBind.run();
        }
        return true;
    }

    public static void unbindService(final android.content.ServiceConnection conn) {
        if (conn == null) return;
        final ServiceBinding b;
        synchronized (sServiceBindings) {
            b = sServiceBindings.remove(conn);
        }
        if (b != null) {
            try { b.service.onUnbind(b.intent); } catch (Throwable ignored) {}
            try { conn.onServiceDisconnected(b.component); } catch (Throwable ignored) {}
        }
    }

    private static final class ReceiverEntry {
        final android.content.BroadcastReceiver receiver;
        final android.content.IntentFilter filter;
        final android.os.Handler scheduler;
        ReceiverEntry(android.content.BroadcastReceiver r, android.content.IntentFilter f, android.os.Handler s) {
            receiver = r; filter = f; scheduler = s;
        }
    }

    private static final java.util.List<ReceiverEntry> sReceivers = new java.util.ArrayList<>();

    public static Intent registerReceiver(android.content.BroadcastReceiver receiver,
                                          android.content.IntentFilter filter,
                                          android.os.Handler scheduler) {
        if (receiver == null) return null;
        synchronized (sReceivers) {
            sReceivers.add(new ReceiverEntry(receiver, filter, scheduler));
        }
        return null;
    }

    public static void unregisterReceiver(android.content.BroadcastReceiver receiver) {
        if (receiver == null) return;
        synchronized (sReceivers) {
            java.util.Iterator<ReceiverEntry> it = sReceivers.iterator();
            while (it.hasNext()) {
                if (it.next().receiver == receiver) it.remove();
            }
        }
    }

    public static void sendBroadcast(final android.content.Context ctx, final Intent intent) {
        if (intent == null) return;
        final String action = intent.getAction();
        java.util.List<ReceiverEntry> snapshot;
        synchronized (sReceivers) {
            if (sReceivers.isEmpty()) return;
            snapshot = new java.util.ArrayList<>(sReceivers);
        }
        for (int i = 0; i < snapshot.size(); i++) {
            final ReceiverEntry e = snapshot.get(i);
            boolean match = (e.filter == null || e.filter.countActions() == 0);
            if (!match && action != null) match = e.filter.hasAction(action);
            if (!match) continue;
            Runnable r = new Runnable() {
                @Override public void run() {
                    try {
                        e.receiver.onReceive(ctx != null ? ctx : sApplication, intent);
                    } catch (Throwable t) {
                        System.err.println("[afw] BroadcastReceiver.onReceive error: " + t);
                    }
                }
            };
            Looper ml = Looper.getMainLooper();
            if (e.scheduler != null) {
                e.scheduler.post(r);
            } else if (ml == null || !ml.getThread().isAlive() || Thread.currentThread() == ml.getThread()) {
                r.run();
            } else {
                new android.os.Handler(ml).post(r);
            }
        }
    }

    private static byte[] readZipEntry(ZipFile zip, String name) {
        try {
            ZipEntry e = zip.getEntry(name);
            if (e == null) return null;
            long sz = e.getSize();
            int initCap = (sz > 0 && sz <= 16L * 1024L * 1024L) ? (int) sz : 8192;
            try (InputStream in = zip.getInputStream(e);
                 ByteArrayOutputStream out = new ByteArrayOutputStream(initCap)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toByteArray();
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private static int extractNativeAndMultiDex(ZipFile zip, int apkIndex, File libDir, File arm64Dir,
                                                File dexDir, java.util.List<String> extraDexOut) {
        int count = 0;
        int arm64Count = 0;
        if (!libDir.exists()) libDir.mkdirs();
        if (!arm64Dir.exists()) arm64Dir.mkdirs();
        if (!dexDir.exists()) dexDir.mkdirs();
        java.util.TreeMap<Integer, ZipEntry> multiDex = new java.util.TreeMap<>();

        Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            String name = e.getName();
            if (e.isDirectory()) continue;

            // Detect Multi-DEX entries: classes2.dex, classes3.dex, ...
            if (name.startsWith("classes") && name.endsWith(".dex") && name.indexOf('/') < 0 && !"classes.dex".equals(name)) {
                String num = name.substring("classes".length(), name.length() - ".dex".length());
                try {
                    int idx = Integer.parseInt(num);
                    if (idx >= 2) multiDex.put(idx, e);
                } catch (NumberFormatException ignored) {}
                continue;
            }

            if (!name.endsWith(".so")) continue;
            boolean isArm64 = name.startsWith("lib/arm64-v8a/");
            boolean isX64   = name.startsWith("lib/x86_64/");
            if (!isArm64 && !isX64) continue;
            String base = name.substring(isArm64 ? "lib/arm64-v8a/".length() : "lib/x86_64/".length());
            if (base.indexOf('/') >= 0) continue;
            File out = new File(isArm64 ? arm64Dir : libDir, base);
            try (InputStream in = zip.getInputStream(e);
                 FileOutputStream fos = new FileOutputStream(out)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                if (isArm64) {
                    arm64Count++;
                    sArm64Libs.put(base, out.getPath());
                    System.out.println("[afw] extracted arm64-v8a lib: " + out.getPath());
                } else {
                    count++;
                    System.out.println("[afw] extracted x86_64 lib: " + out.getPath());
                }
            } catch (Throwable t) {
                System.err.println("[afw] warning: failed extracting " + name + ": " + t);
            }
        }

        for (Map.Entry<Integer, ZipEntry> de : multiDex.entrySet()) {
            File dexOut = new File(dexDir, "apk" + apkIndex + "_classes" + de.getKey() + ".dex");
            try (InputStream in = zip.getInputStream(de.getValue());
                 FileOutputStream fos = new FileOutputStream(dexOut)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                extraDexOut.add(dexOut.getPath());
                System.out.println("[afw] extracted multi-dex: " + de.getValue().getName() + " -> " + dexOut.getPath());
            } catch (Throwable t) {
                System.err.println("[afw] warning: failed extracting " + de.getValue().getName() + ": " + t);
            }
        }
        return count + arm64Count;
    }

    private static java.util.List<String> resolveApkBundle(String inputPath, File splitsDir) throws Exception {
        java.util.List<String> apks = new java.util.ArrayList<>();
        String lower = inputPath.toLowerCase();
        if (lower.endsWith(".apks") || lower.endsWith(".xapk")) {
            if (!splitsDir.exists()) splitsDir.mkdirs();
            String baseApk = null;
            java.util.List<String> others = new java.util.ArrayList<>();
            try (ZipFile bundle = new ZipFile(inputPath)) {
                Enumeration<? extends ZipEntry> en = bundle.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    String name = e.getName();
                    if (e.isDirectory() || !name.toLowerCase().endsWith(".apk")) continue;
                    String safe = name.substring(name.lastIndexOf('/') + 1);
                    File out = new File(splitsDir, safe);
                    try (InputStream in = bundle.getInputStream(e);
                         FileOutputStream fos = new FileOutputStream(out)) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                    }
                    if ("base.apk".equalsIgnoreCase(safe)) baseApk = out.getPath();
                    else others.add(out.getPath());
                }
            }
            if (baseApk != null) apks.add(baseApk);
            apks.addAll(others);
            System.out.println("[afw] unpacked split bundle: " + apks.size() + " APKs");
        } else {
            apks.add(inputPath);
        }
        return apks;
    }

    private static ClassLoader createUnifiedAppClassLoader(java.util.List<String> dexPaths, File libDir) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < dexPaths.size(); i++) {
            if (i > 0) sb.append(':');
            sb.append(dexPaths.get(i));
        }
        String joined = sb.toString();
        try {
            Class<?> pcl = Class.forName("dalvik.system.PathClassLoader");
            return (ClassLoader) pcl.getConstructor(String.class, String.class, ClassLoader.class)
                .newInstance(joined, libDir.getPath(), ClassLoader.getSystemClassLoader());
        } catch (Throwable t) {
            System.err.println("[afw] PathClassLoader init fallback: " + t);
            return ClassLoader.getSystemClassLoader();
        }
    }

    public static String toUnixAbsPath(String p) {
        if (p == null || p.isEmpty()) return "/";
        String norm = p.replace('\\', '/');
        if (norm.startsWith("/")) return norm;
        if (norm.length() >= 2 && norm.charAt(1) == ':') {
            char drv = norm.charAt(0);
            if ((drv >= 'A' && drv <= 'Z') || (drv >= 'a' && drv <= 'z')) {
                String rest = norm.substring(2);
                if (rest.isEmpty()) rest = "/";
                else if (!rest.startsWith("/")) rest = "/" + rest;
                return "/__afw_drv__/" + drv + rest;
            }
        }
        return "/" + norm;
    }

    private static void installContentProviders() {
        sContentProviders.clear();
        if (sManifest == null || sManifest.providers.isEmpty() || sApplication == null) return;
        java.util.List<AfwAxml.ProviderEntry> ordered = new java.util.ArrayList<>();
        for (AfwAxml.ProviderEntry pe : sManifest.providers) {
            if (pe.enabled) ordered.add(pe);
        }
        if (ordered.isEmpty()) return;
        // Android initializes providers in descending initOrder (higher first; ties preserve manifest order).
        java.util.Collections.sort(ordered, new java.util.Comparator<AfwAxml.ProviderEntry>() {
            @Override public int compare(AfwAxml.ProviderEntry a, AfwAxml.ProviderEntry b) {
                return Integer.compare(b.initOrder, a.initOrder);
            }
        });
        android.content.pm.PackageManager pm = sApplication.getPackageManager();
        for (AfwAxml.ProviderEntry pe : ordered) {
            try {
                Class<?> cls = Class.forName(pe.name, true, sAppClassLoader);
                if (!android.content.ContentProvider.class.isAssignableFrom(cls)) continue;
                java.lang.reflect.Constructor<?> ctor = cls.getDeclaredConstructor();
                ctor.setAccessible(true);
                android.content.ContentProvider cp = (android.content.ContentProvider) ctor.newInstance();
                android.content.pm.ProviderInfo pi = pm.getProviderInfo(
                    new android.content.ComponentName(sManifest.packageName, pe.name),
                    android.content.pm.PackageManager.GET_META_DATA);
                cp.attachInfo(sApplication, pi);
                sContentProviders.add(cp);
                System.out.println("[afw] provider ready: " + pe.name);
            } catch (Throwable t) {
                System.err.println("[afw] provider init warning (" + pe.name + "): " + t);
            }
        }
    }

    private static int registerApkFonts(ZipFile zip) {
        if (zip == null) return 0;
        int count = 0;
        try {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.isDirectory()) continue;
                String name = e.getName();
                String lower = name.toLowerCase(java.util.Locale.ROOT);
                if (!lower.endsWith(".ttf") && !lower.endsWith(".otf")) continue;
                if (!lower.startsWith("res/font/") && !lower.startsWith("assets/")) continue;
                byte[] bytes = readZipEntry(zip, name);
                if (bytes == null || bytes.length < 12) continue;
                try {
                    if (AfwHost.gfxRegisterFont(name, bytes) == 0) count++;
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return count;
    }

    public static int launch(String apkPath, String dataDirPath) {
        return launch(apkPath, dataDirPath, null);
    }

    public static int launch(String apkPath, String dataDirPath, String compatJarPath) {
        java.util.List<ZipFile> splitZips = new java.util.ArrayList<>();
        AfwStartupProfiler prof = new AfwStartupProfiler();
        try {
            // Ensure sun.nio.fs.UnixFileSystem always sees a Unix-absolute user.dir.
            String curUserDir = System.getProperty("user.dir");
            if (curUserDir == null || !curUserDir.startsWith("/")) {
                String fallback = (curUserDir != null && !curUserDir.isEmpty()) ? curUserDir : dataDirPath;
                System.setProperty("user.dir", toUnixAbsPath(fallback));
            }

            sApkPath = apkPath;
            sDataDir = new File(dataDirPath);
            if (!sDataDir.exists()) sDataDir.mkdirs();
            File filesDir  = new File(sDataDir, "files");
            File cacheDir  = new File(sDataDir, "cache");
            File prefsDir  = new File(sDataDir, "shared_prefs");
            File libDir    = new File(sDataDir, "lib64");
            File arm64Dir  = new File(sDataDir, "lib_arm64");
            File dexDir    = new File(sDataDir, "dex");
            File splitsDir = new File(sDataDir, "splits");
            filesDir.mkdirs(); cacheDir.mkdirs(); prefsDir.mkdirs();
            libDir.mkdirs(); arm64Dir.mkdirs(); dexDir.mkdirs();
            AfwKeyStoreProvider.install(sDataDir);

            long tInspect0 = AfwStartupProfiler.nowNs();
            java.util.List<String> apkList = resolveApkBundle(apkPath, splitsDir);
            if (apkList.isEmpty()) {
                System.err.println("[afw] FAIL: no APK found in " + apkPath);
                return 1;
            }

            java.util.List<String> dexClassPaths = new java.util.ArrayList<>();
            java.util.List<byte[]> arscTables = new java.util.ArrayList<>();
            int nLibs = 0;
            int nExtraDex = 0;
            sApkZip = new ZipFile(apkList.get(0));
            prof.setApkInspectMs(AfwStartupProfiler.elapsedMs(tInspect0));

            long tExtract0 = AfwStartupProfiler.nowNs();
            boolean extractCacheHit = false;
            java.util.List<String> cachedFontEntries = null;
            if (apkList.size() == 1) {
                String fp = AfwApkCache.computeApkFingerprint(apkList.get(0));
                AfwApkCache.CacheResult cr = AfwApkCache.tryRestore(sDataDir, fp, sArm64Libs);
                if (cr.hit) {
                    extractCacheHit = true;
                    if (sApkZip.getEntry("classes.dex") != null) dexClassPaths.add(apkList.get(0));
                    nLibs = cr.nativeLibCount;
                    nExtraDex = cr.extraDexPaths.size();
                    dexClassPaths.addAll(cr.extraDexPaths);
                    cachedFontEntries = cr.fontEntries;
                    byte[] arsc = readZipEntry(sApkZip, "resources.arsc");
                    if (arsc != null) arscTables.add(arsc);
                } else {
                    if (sApkZip.getEntry("classes.dex") != null) dexClassPaths.add(apkList.get(0));
                    java.util.List<String> extras = new java.util.ArrayList<>();
                    nLibs += extractNativeAndMultiDex(sApkZip, 0, libDir, arm64Dir, dexDir, extras);
                    nExtraDex += extras.size();
                    dexClassPaths.addAll(extras);
                    byte[] arsc = readZipEntry(sApkZip, "resources.arsc");
                    if (arsc != null) arscTables.add(arsc);
                    java.util.List<String> x64List = new java.util.ArrayList<>();
                    File[] x64Files = libDir.listFiles();
                    if (x64Files != null) {
                        for (File xf : x64Files) if (xf.isFile()) x64List.add(xf.getPath());
                    }
                    java.util.List<String> fontNames = new java.util.ArrayList<>();
                    Enumeration<? extends ZipEntry> fen = sApkZip.entries();
                    while (fen.hasMoreElements()) {
                        ZipEntry fe = fen.nextElement();
                        if (fe.isDirectory()) continue;
                        String fl = fe.getName().toLowerCase(java.util.Locale.ROOT);
                        if ((fl.endsWith(".ttf") || fl.endsWith(".otf"))
                                && (fl.startsWith("res/font/") || fl.startsWith("assets/"))) {
                            fontNames.add(fe.getName());
                        }
                    }
                    cachedFontEntries = fontNames;
                    AfwApkCache.saveStamp(sDataDir, fp, x64List, sArm64Libs, extras, fontNames);
                }
            } else {
                for (int i = 0; i < apkList.size(); i++) {
                    ZipFile zf = (i == 0) ? sApkZip : new ZipFile(apkList.get(i));
                    if (i > 0) splitZips.add(zf);
                    if (zf.getEntry("classes.dex") != null) dexClassPaths.add(apkList.get(i));
                    java.util.List<String> extras = new java.util.ArrayList<>();
                    nLibs += extractNativeAndMultiDex(zf, i, libDir, arm64Dir, dexDir, extras);
                    nExtraDex += extras.size();
                    dexClassPaths.addAll(extras);
                    byte[] arsc = readZipEntry(zf, "resources.arsc");
                    if (arsc != null) arscTables.add(arsc);
                }
            }
            prof.setZipExtractMs(AfwStartupProfiler.elapsedMs(tExtract0), extractCacheHit);

            long tRes0 = AfwStartupProfiler.nowNs();
            if (!arscTables.isEmpty()) {
                AfwAxml.parseResourcesArscAll(arscTables, sResStrings, sResInts, sResNames, sResTypes,
                    sResStringArrays, sResIntArrays, sResStyles, sResTypeNames);
            }
            // Append afw-compat.jar LAST so real APKs always resolve their own bundled
            // androidx.* / com.google.android.material.* first, while minimal APKs still work.
            if (compatJarPath != null && !compatJarPath.isEmpty() && new File(compatJarPath).isFile()) {
                dexClassPaths.add(compatJarPath);
            }

            byte[] manifestBytes = readZipEntry(sApkZip, "AndroidManifest.xml");
            sManifest = AfwAxml.parseManifest(manifestBytes, sResStrings, sResInts, sResTypes);
            prof.setResourceLoadMs(AfwStartupProfiler.elapsedMs(tRes0));
            System.out.println("[afw] APK package:  " + sManifest.packageName);
            System.out.println("[afw] APK label:    " + sManifest.appLabel);
            System.out.println("[afw] APK activity: " + sManifest.mainActivity);
            System.out.println("[afw] Native libs:  " + nLibs + " (arm64=" + sArm64Libs.size() +
                ", dex=" + (1 + nExtraDex) + ", providers=" + sManifest.providers.size() +
                ", styles=" + sResStyles.size() + ", cache=" + (extractCacheHit ? "hit" : "cold") + ")");

            if (sManifest.mainActivity == null) {
                System.err.println("[afw] FAIL: no launchable Activity found in AndroidManifest.xml");
                return 1;
            }

            Looper.prepareMainLooper();

            int winRc = AfwHost.windowCreate(sManifest.appLabel, 420, 740);
            if (winRc != 0) {
                System.err.println("[afw] FAIL: windowCreate returned " + winRc);
                return 1;
            }
            int width = AfwHost.getWidth();
            int height = AfwHost.getHeight();
            int gfxRc = 0;
            try { gfxRc = AfwHost.gfxInit(width, height); } catch (Throwable ignored) {}
            boolean gpuActive = (gfxRc > 0);
            if (gpuActive) AfwModuleRegistry.markReady(AfwModuleRegistry.Module.GPU_D2D);
            int nApkFonts = 0;
            if (cachedFontEntries != null) {
                for (String fname : cachedFontEntries) {
                    byte[] fbytes = readZipEntry(sApkZip, fname);
                    if (fbytes != null && fbytes.length >= 12) {
                        try {
                            if (AfwHost.gfxRegisterFont(fname, fbytes) == 0) nApkFonts++;
                        } catch (Throwable ignored) {}
                    }
                }
            } else {
                nApkFonts = registerApkFonts(sApkZip);
                for (ZipFile sz : splitZips) nApkFonts += registerApkFonts(sz);
            }
            if (nApkFonts > 0) AfwModuleRegistry.markReady(AfwModuleRegistry.Module.FONT_CACHES);
            String gfxName = "software";
            try {
                String n = AfwHost.gfxGetBackendName();
                if (n != null && !n.isEmpty()) gfxName = n;
            } catch (Throwable ignored) {}
            System.out.println("[afw] Graphics backend: " + gfxName +
                " (gpu=" + gpuActive + ", apk_fonts=" + nApkFonts + ")");

            DisplayMetrics dm = new DisplayMetrics();
            dm.widthPixels = width;
            dm.heightPixels = height;
            dm.density = 1.0f;
            dm.scaledDensity = 1.0f;
            dm.densityDpi = 160;
            dm.xdpi = 160f;
            dm.ydpi = 160f;

            AssetManager am = new AssetManager(sApkZip, splitZips);
            Resources res = new Resources(am, dm, sResStrings, sResInts, sResNames, sResTypes,
                sResStringArrays, sResIntArrays, sResStyles, sResTypeNames);

            sAppClassLoader = createUnifiedAppClassLoader(dexClassPaths, libDir);
            Thread.currentThread().setContextClassLoader(sAppClassLoader);

            if (sManifest.applicationClass != null) {
                Class<?> appCls = Class.forName(sManifest.applicationClass, true, sAppClassLoader);
                sApplication = (Application) appCls.getDeclaredConstructor().newInstance();
            } else {
                sApplication = new Application();
            }
            sApplication.initAfw(sManifest.packageName, sDataDir, res, am);
            if (sManifest.appThemeResId != 0) {
                sApplication.setTheme(sManifest.appThemeResId);
            }
            sApplication.attachBaseAfw();
            installContentProviders();
            sApplication.onCreate();

            Class<?> actCls = Class.forName(sManifest.mainActivity, true, sAppClassLoader);
            Activity mainAct = (Activity) actCls.getDeclaredConstructor().newInstance();
            String launchUri = System.getenv("AFW_LAUNCH_URI");
            Intent launchIntent;
            if (launchUri != null && !launchUri.trim().isEmpty()) {
                launchIntent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(launchUri.trim()));
            } else {
                launchIntent = new Intent(Intent.ACTION_MAIN);
            }
            launchIntent.setClassName(sManifest.packageName, sManifest.mainActivity);
            mainAct.attachAfw(sApplication, launchIntent);
            sActivityStack.push(mainAct);

            mainAct.dispatchCreate(null);
            if (!mainAct.isFinishing()) {
                mainAct.dispatchStart();
                mainAct.dispatchResume();
            }

            Bitmap fb = gpuActive ? null : Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            AfwDisplayList dl = gpuActive ? new AfwDisplayList() : null;
            Canvas canvas = gpuActive ? new Canvas() : new Canvas(fb);
            if (gpuActive) canvas.setDisplayList(dl, width, height);
            int[] ev = new int[4];
            sRunning = true;
            Activity lastFocusedActivity = null;
            Activity lastPresentedActivity = null;
            View lastPresentedRoot = null;
            long frameDrawNsSum = 0L;
            int frameDrawCount = 0;
            AfwFrameProfile profile = "1".equals(System.getenv("AFW_FRAME_PROFILE"))
                ? new AfwFrameProfile() : null;
            AfwFrameClock frameClock = new AfwFrameClock();
            boolean timerFallbackReported = false;
            long idleStartNs = 0, idleStartCpu = -1, idleWallNs = 0, idleCpuNs = 0;
            boolean inIdle = false;
            boolean idleMetricValid = true;
            Looper mainLooper = Looper.getMainLooper();
            mainLooper.setHostWakeCallback(() -> {
                if (AfwHost.wakeEvents() < 0) throw new IllegalStateException("host wake failed");
            });

            while (sRunning && !sActivityStack.isEmpty() && !mainLooper.isQuitRequested()) {
                Activity cur = sActivityStack.peek();

                // 1. Pump all pending Win32 input / resize / quit events
                boolean resized = false;
                boolean inputHandled = false;
                while (AfwHost.pollEvent(ev) != 0) {
                    inputHandled = true;
                    int type = ev[0];
                    if (profile != null && type != AfwHost.EV_QUIT && type != AfwHost.EV_RESIZE)
                        profile.input(System.nanoTime());
                    if (type == AfwHost.EV_QUIT) {
                        sRunning = false;
                        break;
                    } else if (type == AfwHost.EV_RESIZE) {
                        int nw = Math.max(64, ev[1]);
                        int nh = Math.max(64, ev[2]);
                        if (nw > 1600 || nh > 1600) {
                            float sc = 1600.0f / (float) Math.max(nw, nh);
                            nw = Math.max(64, Math.round(nw * sc));
                            nh = Math.max(64, Math.round(nh * sc));
                        }
                        if (nw != width || nh != height) {
                            width = nw; height = nh;
                            resized = true;
                        }
                    } else if (type == AfwHost.EV_TOUCH_DOWN || type == AfwHost.EV_TOUCH_MOVE || type == AfwHost.EV_TOUCH_UP) {
                        long now = SystemClock.uptimeMillis();
                        int action;
                        if (type == AfwHost.EV_TOUCH_DOWN) {
                            sTouchDownTime = now;
                            action = MotionEvent.ACTION_DOWN;
                        } else if (type == AfwHost.EV_TOUCH_MOVE) {
                            action = MotionEvent.ACTION_MOVE;
                        } else {
                            action = MotionEvent.ACTION_UP;
                        }
                        MotionEvent me = MotionEvent.obtain(sTouchDownTime, now, action, (float) ev[1], (float) ev[2], 0);
                        try {
                            cur.dispatchTouchEvent(me);
                        } catch (Throwable t) {
                            System.err.println("[afw] dispatchTouchEvent error: " + t);
                            t.printStackTrace(System.err);
                        }
                    } else if (type == AfwHost.EV_KEY_DOWN || type == AfwHost.EV_KEY_UP) {
                        int action = (type == AfwHost.EV_KEY_DOWN) ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP;
                        long now = SystemClock.uptimeMillis();
                        KeyEvent ke = new KeyEvent(now, now, action, ev[1], 0, ev[3]);
                        try {
                            if (action == KeyEvent.ACTION_DOWN && ev[1] == KeyEvent.KEYCODE_BACK) {
                                cur.onBackPressed();
                            } else {
                                cur.dispatchKeyEvent(ke);
                            }
                        } catch (Throwable t) {
                            System.err.println("[afw] dispatchKeyEvent error: " + t);
                            t.printStackTrace(System.err);
                        }
                    } else if (type == AfwHost.EV_CHAR) {
                        try {
                            cur.dispatchCharInput((char) ev[1]);
                        } catch (Throwable t) {
                            System.err.println("[afw] dispatchCharInput error: " + t);
                        }
                    } else if (type == AfwHost.EV_SCROLL) {
                        try {
                            cur.dispatchMouseWheel(ev[1], ev[2], ev[3]);
                        } catch (Throwable t) {
                            System.err.println("[afw] dispatchMouseWheel error: " + t);
                        }
                    }
                }
                if (resized) {
                    dm.widthPixels = width; dm.heightPixels = height;
                    android.content.res.Configuration cfg = sApplication.getResources().getConfiguration();
                    if (cfg != null) {
                        cfg.screenWidthDp = width;
                        cfg.screenHeightDp = height;
                        cfg.smallestScreenWidthDp = Math.min(width, height);
                        cfg.orientation = (width > height)
                            ? android.content.res.Configuration.ORIENTATION_LANDSCAPE
                            : android.content.res.Configuration.ORIENTATION_PORTRAIT;
                    }
                    if (gpuActive) {
                        AfwHost.gfxResize(width, height);
                        canvas.setDisplayList(dl, width, height);
                    } else {
                        fb = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                        canvas = new Canvas(fb);
                    }
                }
                if (!sRunning) break;

                // 2. Drain Android main Looper / Handler messages & posted Runnables
                boolean messagesHandled = mainLooper.drainDueMessagesAndReportWork();
                if (!sRunning || sActivityStack.isEmpty() || mainLooper.isQuitRequested()) break;
                cur = sActivityStack.peek();

                // 3. Measure, layout, and draw the Activity's root View hierarchy
                View root = cur.getWindow().getDecorView();
                if (!needsFrame(root, lastPresentedRoot, cur != lastPresentedActivity,
                        resized, inputHandled, messagesHandled, width, height)) {
                    frameClock.reset();
                    if (!inIdle) {
                        idleStartNs = System.nanoTime();
                        idleStartCpu = AfwHost.processCpuNanos();
                        inIdle = true;
                    }
                    // Pending signals are retained in the native auto-reset event.
                    // Queue deadline and dirty state can change between check and wait.
                    long deadline = mainLooper.millisUntilNextWork();
                    if (deadline != 0 && (root == null || (!root.isDirty() && !root.isLayoutRequested()))) {
                        long waitCpu = profile == null ? -1 : AfwHost.processCpuNanos();
                        long waitStart = profile == null ? 0 : System.nanoTime();
                        int waitResult = AfwHost.waitEvents(deadline);
                        if (profile != null) {
                            long waited = System.nanoTime() - waitStart;
                            long cpu = AfwHost.processCpuNanos();
                            profile.waited(waited, waitCpu < 0 || cpu < waitCpu ? -1 : cpu - waitCpu);
                        }
                        if (waitResult < 0) throw new IllegalStateException("host idle wait failed");
                    }
                    continue;
                }
                if (inIdle) {
                    long endNs = System.nanoTime(), endCpu = AfwHost.processCpuNanos();
                    long wall = endNs - idleStartNs;
                    if (wall >= 0 && idleStartCpu >= 0 && endCpu >= idleStartCpu &&
                            idleWallNs <= Long.MAX_VALUE - wall && idleCpuNs <= Long.MAX_VALUE - (endCpu - idleStartCpu)) {
                        idleWallNs += wall;
                        idleCpuNs += endCpu - idleStartCpu;
                    } else idleMetricValid = false;
                    inIdle = false;
                }
                long frameT0 = System.nanoTime();
                if (profile != null) profile.begin(frameT0, AfwHost.processCpuNanos());
                if (root != null) {
                    boolean sizeChanged = (root.getWidth() != width || root.getHeight() != height);
                    boolean newlyFocused = (cur != lastFocusedActivity);
                    int wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
                    int hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
                    if (profile != null) profile.mark(System.nanoTime());
                    root.measure(wSpec, hSpec);
                    if (profile != null) profile.measured(System.nanoTime());
                    root.layout(0, 0, width, height);
                    if (profile != null) profile.laidOut(System.nanoTime());
                    android.view.ViewTreeObserver vto = root.getViewTreeObserver();
                    if (sizeChanged && vto != null) {
                        try { vto.dispatchOnGlobalLayout(); } catch (Throwable t) {
                            System.err.println("[afw] onGlobalLayout ignored: " + t);
                        }
                    }
                    if (newlyFocused) {
                        if (lastFocusedActivity != null) {
                            try {
                                lastFocusedActivity.onWindowFocusChanged(false);
                                View oldRoot = lastFocusedActivity.getWindow() != null
                                    ? lastFocusedActivity.getWindow().getDecorView() : null;
                                if (oldRoot != null) oldRoot.dispatchWindowFocusChanged(false);
                            } catch (Throwable ignored) {}
                        }
                        lastFocusedActivity = cur;
                        try {
                            cur.onWindowFocusChanged(true);
                            root.dispatchWindowFocusChanged(true);
                            if (vto != null) vto.dispatchOnWindowFocusChange(true);
                        } catch (Throwable t) {
                            System.err.println("[afw] onWindowFocusChanged ignored: " + t);
                        }
                    }
                    if (sizeChanged || newlyFocused) {
                        // Re-measure/layout once in case onGlobalLayout/onWindowFocusChanged added views (e.g. 2048 board)
                        if (profile != null) profile.mark(System.nanoTime());
                        root.measure(wSpec, hSpec);
                        if (profile != null) profile.measured(System.nanoTime());
                        root.layout(0, 0, width, height);
                        if (profile != null) profile.laidOut(System.nanoTime());
                    }
                    if (vto != null) {
                        try { vto.dispatchOnPreDraw(); } catch (Throwable ignored) {}
                    }
                    int bg = 0xFF121218;
                    android.content.res.Resources.Theme th = cur.getTheme();
                    if (th != null) {
                        android.util.TypedValue tv = new android.util.TypedValue();
                        if ((th.resolveAttribute(0x01010054 /* windowBackground */, tv, true)
                                || th.resolveAttribute(0x01010031 /* colorBackground */, tv, true))
                                && tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT
                                && tv.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) {
                            bg = tv.data | 0xFF000000;
                        }
                    }
                    canvas.resetForFrame(bg);
                    if (profile != null) profile.mark(System.nanoTime());
                    root.draw(canvas);
                    if (profile != null) profile.drawn(System.nanoTime());
                }

                // 4. Present via Direct2D GPU DisplayList (zero readback) or software framebuffer
                if (profile != null) profile.mark(System.nanoTime());
                int presentResult = gpuActive
                    ? dl.submit(width, height)
                    : AfwHost.present(fb.getPixelsArray(), width, height);
                if (profile != null) profile.finish(System.nanoTime(), AfwHost.processCpuNanos(), presentResult == 0);
                if (presentResult == 0) {
                    lastPresentedActivity = cur;
                    lastPresentedRoot = root;
                } else if (root != null) {
                    root.invalidate(); // failed presentation must not consume pending redraw
                } else {
                    lastPresentedActivity = null;
                }
                frameDrawNsSum += (System.nanoTime() - frameT0);
                frameDrawCount++;
                long remainingNs = frameClock.delayAfterFrame(frameT0, System.nanoTime());
                if (remainingNs > 0) {
                    int waitResult = AfwHost.waitNanos(remainingNs);
                    if (waitResult < 0) throw new IllegalStateException("host frame wait failed");
                    if (waitResult > 0 && !timerFallbackReported) {
                        System.err.println("[afw] high-resolution timer unavailable; standard waitable timer");
                        timerFallbackReported = true;
                    }
                }
            }

            if (inIdle) {
                long endNs = System.nanoTime(), endCpu = AfwHost.processCpuNanos();
                long wall = endNs - idleStartNs;
                if (wall >= 0 && idleStartCpu >= 0 && endCpu >= idleStartCpu &&
                        idleWallNs <= Long.MAX_VALUE - wall && idleCpuNs <= Long.MAX_VALUE - (endCpu - idleStartCpu)) {
                    idleWallNs += wall;
                    idleCpuNs += endCpu - idleStartCpu;
                } else idleMetricValid = false;
            }
            mainLooper.setHostWakeCallback(null);
            if (profile != null) System.out.println(profile.report());
            if (idleMetricValid && idleWallNs > 0) {
                System.out.printf(java.util.Locale.US,
                    "[afw] idle metrics: idle_wall_ms=%.3f idle_cpu_pct=%.3f%n",
                    idleWallNs / 1_000_000.0, 100.0 * idleCpuNs / idleWallNs);
            } else System.out.println("[afw] idle metrics: unavailable");

            Activity topEnd = sActivityStack.isEmpty() ? null : sActivityStack.peek();
            if (topEnd != null && topEnd.getWindow() != null && topEnd.getWindow().getDecorView() != null) {
                int[] stats = new int[3]; // [total, visibleNonZero, textViewsWithText]
                StringBuilder sample = new StringBuilder();
                countViews(topEnd.getWindow().getDecorView(), stats, sample, 0, 0, 0);
                System.out.println("[afw] ui summary: top=" + topEnd.getClass().getSimpleName() +
                    " views=" + stats[0] + " visibleSized=" + stats[1] + " texts=" + stats[2]);
                if (sample.length() > 0) System.out.println("[afw] ui tree: " + sample);
            }
            while (!sActivityStack.isEmpty()) {
                Activity a = sActivityStack.pop();
                a.dispatchPause();
                a.dispatchStop();
                a.dispatchDestroy();
            }
            prof.printSummary(sResStrings.size(), sResStyles.size(), sContentProviders.size(), sRunningServices.size());
            System.out.println(AfwModuleRegistry.formatReport());
            AfwModuleRegistry.shutdownAll();
            sApplication.onTerminate();
            long[] hm = new long[6];
            if (AfwHost.getMetrics(hm) == 0) {
                double avgDrawMs = frameDrawCount > 0 ? (frameDrawNsSum / (double) frameDrawCount) / 1_000_000.0 : 0.0;
                double fps = hm[1] > 0 ? (hm[2] * 1000.0) / (double) hm[1] : 0.0;
                System.out.printf(java.util.Locale.US,
                    "[afw] metrics: startup_ms=%d frames=%d elapsed_ms=%d fps=%.1f avg_draw_ms=%.2f peak_ram_mb=%.1f cur_ram_mb=%.1f priv_ram_mb=%.1f%n",
                    hm[0], hm[2], hm[1], fps, avgDrawMs,
                    hm[3] / 1024.0, hm[4] / 1024.0, hm[5] / 1024.0);
            }
            if (AfwHost.finishScreenshot() != 0)
                System.err.println("[afw] requested final screenshot unavailable");
            System.out.println("[afw] clean shutdown (frames=" + AfwHost.getFrames() +
                               ", audio_bytes=" + AfwHost.getAudioBytes() + ")");
            return 0;
        } catch (Throwable t) {
            System.err.println("[afw] UNCAUGHT EXCEPTION in AfwLauncher:");
            t.printStackTrace();
            System.err.println("[afw] UNCAUGHT SUMMARY: " + t);
            StackTraceElement[] st = t.getStackTrace();
            for (int i = 0; i < Math.min(st.length, 6); i++) {
                System.err.println("[afw]   top[" + i + "]: " + st[i]);
            }
            if (t.getCause() != null) {
                System.err.println("[afw] UNCAUGHT CAUSE: " + t.getCause());
            }
            return 1;
        } finally {
            Looper hostLooper = Looper.getMainLooper();
            if (hostLooper != null) hostLooper.setHostWakeCallback(null);
            for (ZipFile sz : splitZips) {
                try { sz.close(); } catch (Throwable ignored) {}
            }
            try { if (sApkZip != null) sApkZip.close(); } catch (Throwable ignored) {}
        }
    }

    private static void countViews(View v, int[] stats, StringBuilder sample, int ox, int oy, int depth) {
        if (v == null) return;
        stats[0]++;
        int ax = ox + v.getLeft();
        int ay = oy + v.getTop();
        boolean visSized = (v.getVisibility() == View.VISIBLE && v.getWidth() > 0 && v.getHeight() > 0);
        if (visSized) {
            stats[1]++;
            if (v instanceof android.widget.TextView) {
                CharSequence t = ((android.widget.TextView) v).getText();
                if (t != null && t.length() > 0) stats[2]++;
            }
        }
        if (sample.length() < 700 && depth <= 8 && (depth <= 5 || visSized)) {
            if (sample.length() > 0) sample.append(" | ");
            sample.append(v.getClass().getSimpleName())
                  .append('[').append(v.getWidth()).append('x').append(v.getHeight())
                  .append('@').append(ax).append(',').append(ay);
            if (v.getVisibility() != View.VISIBLE) sample.append(v.getVisibility() == View.GONE ? ":G" : ":I");
            if (v.getBackground() != null) {
                android.graphics.drawable.Drawable bg = v.getBackground();
                if (bg instanceof android.graphics.drawable.ColorDrawable) {
                    sample.append(":bg#").append(Integer.toHexString(((android.graphics.drawable.ColorDrawable) bg).getColor()));
                } else {
                    sample.append(":bg(").append(bg.getClass().getSimpleName()).append(')');
                }
            }
            if (v instanceof android.widget.TextView) {
                android.widget.TextView tv = (android.widget.TextView) v;
                CharSequence t = tv.getText();
                if (t != null && t.length() > 0) {
                    String ts = t.toString().replace('\n', ' ');
                    if (ts.length() > 14) ts = ts.substring(0, 14);
                    sample.append("=\"").append(ts).append("\"(#").append(Integer.toHexString(tv.getCurrentTextColor())).append(')');
                }
            }
            sample.append(']');
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup vg = (android.view.ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                countViews(vg.getChildAt(i), stats, sample, ax, ay, depth + 1);
            }
        }
    }
}
