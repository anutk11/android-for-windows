package com.afw;

/**
 * Native bridge to the in-process ARM64 (arm64-v8a) ELF64 loader and ARMv8-A
 * CPU interpreter + JNIEnv vtable dispatcher (src/arm64_emu.c).
 */
public final class AfwArm64 {
    private AfwArm64() {}

    public static native int load(String path);
    public static native int unload(int handle);
    public static native int callInt2(int handle, String symbol, int a, int b);
    public static native String callString0(int handle, String symbol);

    /**
     * Explicit static JNI primitive call. The descriptor must exactly match
     * the native function. Pass raw Float.floatToRawIntBits / Double.doubleToRawLongBits
     * for F/D arguments; the result contains the declared primitive's low bits.
     * Void returns zero. Cast narrow signed values back to their declared type.
     * Reference arguments/results and automatic native binding are not supported.
     */
    public static native long callPrimitive(int handle, String symbol, String descriptor,
                                            Class<?> declaringClass, long[] argumentBits);

    /** Load an extracted APK ARM64 library by short name (e.g. "arm64_jni" -> libarm64_jni.so). */
    public static int loadLibrary(String libName) {
        String p = AfwLauncher.getArm64LibPath(libName);
        if (p == null) return -1;
        return load(p);
    }
}
