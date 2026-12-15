package com.afw.sample;

/**
 * Compiled into a separate secondary DEX file (classes2.dex) inside sample_music_app.apk
 * to verify real Multi-DEX loading via unified dalvik.system.PathClassLoader in ART.
 */
public final class MultiDexHelper {
    private MultiDexHelper() {}
    public static String badge() { return "DEX2-OK"; }
}
