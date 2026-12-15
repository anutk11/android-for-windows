package com.afw;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Stage 6 Unified Lazy-Loading Module Registry (Java side).
 *
 * Enforces a thread-safe 5-state lifecycle:
 *   UNINITIALIZED -> INITIALIZING -> READY | FAILED
 *   READY         -> SHUTDOWN
 *   SHUTDOWN      -> INITIALIZING (safe re-init)
 *
 * Ensures lightweight apps (e.g. calculator) never pay eager initialization cost
 * for WebView2, OpenGL/ANGLE, Media Foundation, ARM64 translator, Audio, Camera,
 * Bluetooth, Location, Sensors, or Google Services.
 */
public final class AfwModuleRegistry {
    public enum State {
        UNINITIALIZED,
        INITIALIZING,
        READY,
        FAILED,
        SHUTDOWN
    }

    public enum Module {
        ARM64_TRANSLATOR("arm64_translator"),
        WEBVIEW2("webview2"),
        OPENGL_ANGLE("opengl_angle"),
        MEDIA_FOUNDATION("media_foundation"),
        AUDIO("audio"),
        CAMERA("camera"),
        BLUETOOTH("bluetooth"),
        LOCATION("location"),
        SENSORS("sensors"),
        GOOGLE_SERVICES("google_services"),
        SQLITE_DB("sqlite_db"),
        FONT_CACHES("font_caches"),
        NETWORK("network"),
        GPU_D2D("gpu_d2d");

        public final String key;
        Module(String key) { this.key = key; }
    }

    public interface Initializer {
        boolean init() throws Exception;
    }

    public interface ShutdownHook {
        void shutdown();
    }

    private static final class Entry {
        State state = State.UNINITIALIZED;
        Initializer initFn;
        ShutdownHook shutdownFn;
        int initCount;
        long initOrder;
        long initUs;
    }

    private static final Object LOCK = new Object();
    private static final Map<Module, Entry> ENTRIES = new EnumMap<>(Module.class);
    private static long sOrderSeq = 0L;

    static {
        for (Module m : Module.values()) {
            ENTRIES.put(m, new Entry());
        }
    }

    private AfwModuleRegistry() {}

    public static void resetForTest() {
        synchronized (LOCK) {
            for (Module m : Module.values()) {
                ENTRIES.put(m, new Entry());
            }
            sOrderSeq = 0L;
            LOCK.notifyAll();
        }
    }

    public static void register(Module mod, Initializer initFn, ShutdownHook shutdownFn) {
        synchronized (LOCK) {
            Entry e = ENTRIES.get(mod);
            if (e.state != State.INITIALIZING) {
                e.initFn = initFn;
                e.shutdownFn = shutdownFn;
            }
        }
    }

    public static boolean acquire(Module mod) {
        return acquire(mod, false);
    }

    public static boolean acquire(Module mod, boolean retryFailed) {
        Initializer fn;
        synchronized (LOCK) {
            Entry e = ENTRIES.get(mod);
            while (e.state == State.INITIALIZING) {
                try {
                    LOCK.wait();
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            if (e.state == State.READY) return true;
            if (e.state == State.FAILED && !retryFailed) return false;
            e.state = State.INITIALIZING;
            fn = e.initFn;
        }

        long t0 = System.nanoTime();
        boolean ok = true;
        if (fn != null) {
            try {
                ok = fn.init();
            } catch (Throwable ignored) {
                ok = false;
            }
        }
        long us = Math.max(0L, (System.nanoTime() - t0) / 1_000L);

        synchronized (LOCK) {
            Entry e = ENTRIES.get(mod);
            e.initCount++;
            e.initUs = us;
            if (ok) {
                e.state = State.READY;
                e.initOrder = ++sOrderSeq;
            } else {
                e.state = State.FAILED;
            }
            LOCK.notifyAll();
        }
        return ok;
    }

    public static void markReady(Module mod) {
        synchronized (LOCK) {
            Entry e = ENTRIES.get(mod);
            if (e.state != State.READY) {
                e.state = State.READY;
                e.initCount++;
                e.initOrder = ++sOrderSeq;
                LOCK.notifyAll();
            }
        }
    }

    public static void shutdown(Module mod) {
        ShutdownHook hook = null;
        synchronized (LOCK) {
            Entry e = ENTRIES.get(mod);
            while (e.state == State.INITIALIZING) {
                try { LOCK.wait(); } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            if (e.state != State.READY) return;
            e.state = State.SHUTDOWN;
            hook = e.shutdownFn;
            LOCK.notifyAll();
        }
        if (hook != null) {
            try { hook.shutdown(); } catch (Throwable ignored) {}
        }
    }

    public static void shutdownAll() {
        List<Module> active = new ArrayList<>();
        synchronized (LOCK) {
            for (Module m : Module.values()) {
                if (ENTRIES.get(m).state == State.READY) active.add(m);
            }
            active.sort((a, b) -> Long.compare(ENTRIES.get(b).initOrder, ENTRIES.get(a).initOrder));
        }
        for (Module m : active) {
            shutdown(m);
        }
    }

    public static State getState(Module mod) {
        synchronized (LOCK) {
            return ENTRIES.get(mod).state;
        }
    }

    public static int getInitCount(Module mod) {
        synchronized (LOCK) {
            return ENTRIES.get(mod).initCount;
        }
    }

    public static String formatReport() {
        StringBuilder ready = new StringBuilder();
        StringBuilder uninit = new StringBuilder();
        synchronized (LOCK) {
            for (Module m : Module.values()) {
                Entry e = ENTRIES.get(m);
                if (e.state == State.READY) {
                    if (ready.length() > 0) ready.append(',');
                    ready.append(m.key);
                } else if (e.state == State.UNINITIALIZED) {
                    if (uninit.length() > 0) uninit.append(',');
                    uninit.append(m.key);
                }
            }
        }
        return "[afw] java_lazy_modules: ready=[" + ready + "] uninitialized=[" + uninit + "]";
    }
}
