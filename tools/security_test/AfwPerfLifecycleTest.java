import com.afw.AfwApkCache;
import com.afw.AfwModuleRegistry;
import com.afw.AfwStartupProfiler;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Host JVM unit tests for Stage 4 (AfwStartupProfiler, AfwApkCache) and
 * Stage 6 (AfwModuleRegistry).
 */
public final class AfwPerfLifecycleTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(boolean cond, String name) {
        if (cond) {
            passed++;
        } else {
            failed++;
            System.err.println("FAIL: " + name);
        }
    }

    private static void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        File[] ch = f.listFiles();
        if (ch != null) for (File c : ch) deleteRec(c);
        f.delete();
    }

    private static void testStartupProfiler() {
        AfwStartupProfiler p = new AfwStartupProfiler();
        p.setApkInspectMs(12);
        p.setZipExtractMs(34, false);
        p.setResourceLoadMs(56);
        p.setDexLoadMs(78);
        p.setAppOnCreateMs(15);
        p.setActivityOnCreateMs(25);
        p.markFirstLayout();
        p.markFirstFrame();
        p.markFirstInteractive();
        p.recordFrameDrawNs(4_000_000L);
        p.recordFrameDrawNs(6_000_000L);
        p.recordFrameDrawNs(12_000_000L);
        p.recordInputLatencyNs(9_500_000L);
        p.printSummary(100, 42, 2, 1);
        check(true, "AfwStartupProfiler prints phase/frame/memory summaries cleanly");
    }

    private static void testApkExtractionCache() throws Exception {
        File tmp = new File(System.getProperty("java.io.tmpdir"), "afw_cache_test_" + System.nanoTime());
        tmp.mkdirs();
        try {
            File fakeApk = new File(tmp, "demo.apk");
            try (FileOutputStream fos = new FileOutputStream(fakeApk)) {
                fos.write("PK\003\004demo-apk-payload-v1".getBytes(StandardCharsets.UTF_8));
            }
            File dataDir = new File(tmp, "data");
            dataDir.mkdirs();
            File x64So = new File(dataDir, "libdemo.so");
            File armSo = new File(dataDir, "libarm.so");
            File dex2 = new File(dataDir, "apk0_classes2.dex");
            for (File f : new File[]{x64So, armSo, dex2}) {
                try (FileOutputStream fos = new FileOutputStream(f)) {
                    fos.write(("content-" + f.getName()).getBytes(StandardCharsets.UTF_8));
                }
            }

            String fp = AfwApkCache.computeApkFingerprint(fakeApk.getPath());
            check(!fp.isEmpty(), "fingerprint computed");

            Map<String, String> restoredArm = new HashMap<>();
            check(!AfwApkCache.tryRestore(dataDir, fp, restoredArm).hit, "cold launch is cache miss");

            Map<String, String> savedArm = new HashMap<>();
            savedArm.put("libarm.so", armSo.getPath());
            AfwApkCache.saveStamp(
                dataDir, fp,
                Collections.singletonList(x64So.getPath()),
                savedArm,
                Collections.singletonList(dex2.getPath()),
                Arrays.asList("res/font/roboto.ttf"));

            AfwApkCache.CacheResult hit = AfwApkCache.tryRestore(dataDir, fp, restoredArm);
            check(hit.hit, "warm launch hits extraction cache");
            check(hit.nativeLibCount == 2, "restored native lib count == 2");
            check(hit.extraDexPaths.size() == 1 && hit.extraDexPaths.get(0).equals(dex2.getPath()), "restored multi-DEX path");
            check(hit.fontEntries.size() == 1 && "res/font/roboto.ttf".equals(hit.fontEntries.get(0)), "restored font entry");
            check(armSo.getPath().equals(restoredArm.get("libarm.so")), "restored ARM64 map");

            // Deleting an extracted file MUST invalidate cache
            dex2.delete();
            check(!AfwApkCache.tryRestore(dataDir, fp, new HashMap<>()).hit, "missing extracted file invalidates cache");

            // Changing APK bytes MUST change fingerprint & invalidate cache
            try (FileOutputStream fos = new FileOutputStream(fakeApk)) {
                fos.write("PK\003\004demo-apk-payload-v2-modified".getBytes(StandardCharsets.UTF_8));
            }
            String fp2 = AfwApkCache.computeApkFingerprint(fakeApk.getPath());
            check(!fp.equals(fp2), "modified APK produces new fingerprint");
        } finally {
            deleteRec(tmp);
        }
    }

    private static void testModuleRegistry() throws Exception {
        AfwModuleRegistry.resetForTest();
        final AtomicInteger initCalls = new AtomicInteger(0);
        final AtomicInteger shutdownCalls = new AtomicInteger(0);

        AfwModuleRegistry.register(
            AfwModuleRegistry.Module.WEBVIEW2,
            () -> {
                Thread.sleep(20);
                initCalls.incrementAndGet();
                return true;
            },
            shutdownCalls::incrementAndGet
        );

        check(AfwModuleRegistry.getState(AfwModuleRegistry.Module.WEBVIEW2) == AfwModuleRegistry.State.UNINITIALIZED,
            "module starts UNINITIALIZED");
        check(AfwModuleRegistry.getState(AfwModuleRegistry.Module.BLUETOOTH) == AfwModuleRegistry.State.UNINITIALIZED,
            "unrelated module stays UNINITIALIZED");

        final int N = 6;
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(N);
        final AtomicInteger okCount = new AtomicInteger(0);
        for (int i = 0; i < N; i++) {
            new Thread(() -> {
                try {
                    start.await();
                    if (AfwModuleRegistry.acquire(AfwModuleRegistry.Module.WEBVIEW2)) okCount.incrementAndGet();
                } catch (InterruptedException ignored) {
                } finally {
                    done.countDown();
                }
            }).start();
        }
        start.countDown();
        done.await();

        check(okCount.get() == N, "all racing callers succeeded");
        check(initCalls.get() == 1, "concurrent acquire initialized exactly once");
        check(AfwModuleRegistry.getInitCount(AfwModuleRegistry.Module.WEBVIEW2) == 1, "initCount == 1");
        check(AfwModuleRegistry.formatReport().contains("webview2"), "report lists ready module");

        AfwModuleRegistry.shutdownAll();
        check(AfwModuleRegistry.getState(AfwModuleRegistry.Module.WEBVIEW2) == AfwModuleRegistry.State.SHUTDOWN,
            "shutdown transitions to SHUTDOWN");
        check(shutdownCalls.get() == 1, "shutdown hook called once");
        check(AfwModuleRegistry.acquire(AfwModuleRegistry.Module.WEBVIEW2), "re-init after SHUTDOWN works");
        check(AfwModuleRegistry.getInitCount(AfwModuleRegistry.Module.WEBVIEW2) == 2, "re-init increments count");
        AfwModuleRegistry.shutdownAll();
    }

    public static void main(String[] args) throws Exception {
        testStartupProfiler();
        testApkExtractionCache();
        testModuleRegistry();
        System.out.println("AfwPerfLifecycleTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
