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

    private static native Object callReferenceRaw(int handle, String symbol, String descriptor,
            Class<?> declaringClass, long[] argumentBits, Object[] references, Class<?> resultType);

    private static String descriptor(Class<?> type) {
        if (!type.isPrimitive()) {
            String name = type.getName().replace('.', '/');
            return type.isArray() ? name : "L" + name + ";";
        }
        if (type == void.class) return "V";
        if (type == boolean.class) return "Z";
        if (type == byte.class) return "B";
        if (type == char.class) return "C";
        if (type == short.class) return "S";
        if (type == int.class) return "I";
        if (type == long.class) return "J";
        if (type == float.class) return "F";
        if (type == double.class) return "D";
        throw new IllegalArgumentException("Unknown primitive type");
    }

    /**
     * Explicit static JNI call returning a reference. Pass real Java objects
     * and exactly typed boxed primitives, never numeric reference handles.
     * The native symbol and signature must agree. Only references returned
     * by the supported JNI slots or passed into this call may escape it.
     * Intended for trusted native libraries; not an isolation boundary.
     */
    public static <T> T callReference(int handle, String symbol, Class<?> declaringClass,
            Class<T> resultType, Class<?>[] parameterTypes, Object[] arguments) {
        if (resultType == null || resultType.isPrimitive() || parameterTypes == null ||
                arguments == null || parameterTypes.length != arguments.length ||
                arguments.length > 255)
            throw new IllegalArgumentException("Invalid ARM64 reference call types");
        StringBuilder sig = new StringBuilder("(");
        long[] bits = new long[arguments.length];
        Object[] refs = new Object[arguments.length];
        for (int i = 0; i < arguments.length; ++i) {
            Class<?> t = parameterTypes[i];
            Object v = arguments[i];
            if (t == null || t == void.class)
                throw new IllegalArgumentException("Invalid parameter type");
            sig.append(descriptor(t));
            if (!t.isPrimitive()) {
                if (v != null && !t.isInstance(v))
                    throw new IllegalArgumentException("Wrong reference argument type");
                refs[i] = v;
            } else if (t == boolean.class && v instanceof Boolean) bits[i] = (Boolean) v ? 1 : 0;
            else if (t == byte.class && v instanceof Byte) bits[i] = (Byte) v;
            else if (t == char.class && v instanceof Character) bits[i] = (Character) v;
            else if (t == short.class && v instanceof Short) bits[i] = (Short) v;
            else if (t == int.class && v instanceof Integer) bits[i] = (Integer) v;
            else if (t == long.class && v instanceof Long) bits[i] = (Long) v;
            else if (t == float.class && v instanceof Float) bits[i] = Float.floatToRawIntBits((Float) v);
            else if (t == double.class && v instanceof Double) bits[i] = Double.doubleToRawLongBits((Double) v);
            else throw new IllegalArgumentException("Wrong boxed primitive argument type");
        }
        sig.append(')').append(descriptor(resultType));
        return resultType.cast(callReferenceRaw(handle, symbol, sig.toString(), declaringClass,
                bits, refs, resultType));
    }

    /** Load an extracted APK ARM64 library by short name (e.g. "arm64_jni" -> libarm64_jni.so). */
    public static int loadLibrary(String libName) {
        String p = AfwLauncher.getArm64LibPath(libName);
        if (p == null) return -1;
        return load(p);
    }
}
