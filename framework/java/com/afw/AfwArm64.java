package com.afw;

/**
 * Native bridge to the in-process ARM64 (arm64-v8a) ELF64 loader and ARMv8-A
 * CPU interpreter + JNIEnv vtable dispatcher (src/arm64_emu.c).
 */
public final class AfwArm64 {
    private AfwArm64() {}

    public static native int load(String path);
    private static native int loadInitialized(String path, Class<?> declaringClass);
    static native boolean installRuntimeHook();

    // Automatic libraries remain live for the application process. ART
    // does not own these ARM64 handles; don't expose them to explicit unload.
    private static final java.util.Map<String, Integer> autoLoaded = new java.util.HashMap<>();
    private static final java.util.Set<String> autoLoading = new java.util.HashSet<>();

    /** null: delegate to original ART; empty: success; otherwise error.
     * Only the launcher's extracted ARM64 paths and actual app loader
     * participate. Unrelated paths and x86-64 keep original ART handling. */
    private static synchronized String tryAutomaticLoad(String path, ClassLoader loader,
            Class<?> caller) {
        String armPath = AfwLauncher.matchArm64LibraryPath(path);
        if (armPath == null) return null;
        if (loader == null || loader != AfwLauncher.getAppClassLoader())
            return "AFW ARM64 load requires the application loader";
        if (caller != null && caller.getClassLoader() != loader)
            return "AFW ARM64 load caller/loader mismatch";
        // Android's ClassLoader-based loadLibrary overload deliberately
        // passes a null callerClass. FindClass only needs the actual loader.
        // Resolve a class from the current APK without running its initializer.
        if (caller == null) {
            try {
                caller = Class.forName(AfwLauncher.getManifest().mainActivity, false, loader);
                if (caller.getClassLoader() != loader)
                    return "AFW ARM64 load anchor/loader mismatch";
            } catch (ClassNotFoundException | LinkageError failure) {
                return "AFW ARM64 load cannot resolve application anchor: " + failure;
            }
        }
        if (autoLoaded.containsKey(armPath)) return "";
        if (!autoLoading.add(armPath)) return "Recursive ARM64 library load: " + armPath;
        try {
            int handle = loadInitialized(armPath, caller);
            if (handle <= 0) return "ARM64 load failed (" + handle + "): " + armPath;
            autoLoaded.put(armPath, handle);
            return "";
        } catch (LinkageError | RuntimeException failure) {
            return "ARM64 load failed: " + failure;
        } finally {
            autoLoading.remove(armPath);
        }
    }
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

    private static native Object callTypedRaw(int handle, String symbol, String descriptor,
            Class<?> declaringClass, long[] argumentBits, Object[] references, Class<?> resultType,
            long[] resultBits);

    /**
     * Resolve a JNI internal class name using the explicitly supplied native
     * declaring class's loader, rather than the framework bridge's loader.
     * Class.forName accepts array descriptors after slash-to-dot conversion.
     * Do not initialize the class merely to resolve its identity.
     */
    private static Class<?> resolveNativeClass(Class<?> declaringClass, String name) {
        try {
            return Class.forName(name.replace('/', '.'), false, declaringClass.getClassLoader());
        } catch (ClassNotFoundException missing) {
            NoClassDefFoundError error = new NoClassDefFoundError(name);
            error.initCause(missing);
            throw error;
        }
    }

    /** Resolve an actual declared native method, not a guessed reference
     * return type. Called before exposing a host thunk to ART. */
    private static Class<?> registeredNativeReturn(Class<?> owner, String name, String signature) {
        for (java.lang.reflect.Method method : owner.getDeclaredMethods()) {
            if (!method.getName().equals(name) ||
                    !java.lang.reflect.Modifier.isNative(method.getModifiers())) continue;
            StringBuilder sig = new StringBuilder("(");
            for (Class<?> arg : method.getParameterTypes()) sig.append(descriptor(arg));
            sig.append(')').append(descriptor(method.getReturnType()));
            if (signature.equals(sig.toString())) return method.getReturnType();
        }
        throw new NoSuchMethodError(name + signature);
    }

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
        if (resultType == null || resultType.isPrimitive())
            throw new IllegalArgumentException("Reference result type required");
        return resultType.cast(callTyped(handle, symbol, declaringClass, resultType,
                parameterTypes, arguments));
    }

    /**
     * Explicit static JNI call with mixed primitive/reference arguments and
     * any Java result type. Primitive results are boxed; void returns null.
     * Parameter types and boxed values must match exactly. As with the other
     * bridge entry points, the supplied symbol must have the declared signature.
     * This is for trusted native libraries, not a sandbox.
     */
    public static Object callTyped(int handle, String symbol, Class<?> declaringClass,
            Class<?> resultType, Class<?>[] parameterTypes, Object[] arguments) {
        if (resultType == null || parameterTypes == null || declaringClass == null ||
                symbol == null || arguments == null || parameterTypes.length != arguments.length ||
                arguments.length > 255)
            throw new IllegalArgumentException("Invalid ARM64 typed call types");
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
        long[] resultBits = new long[1];
        Object reference = callTypedRaw(handle, symbol, sig.toString(), declaringClass,
                bits, refs, resultType, resultBits);
        if (!resultType.isPrimitive()) return resultType.cast(reference);
        long raw = resultBits[0];
        if (resultType == void.class) return null;
        if (resultType == boolean.class) return raw != 0;
        if (resultType == byte.class) return (byte) raw;
        if (resultType == char.class) return (char) raw;
        if (resultType == short.class) return (short) raw;
        if (resultType == int.class) return (int) raw;
        if (resultType == long.class) return raw;
        if (resultType == float.class) return Float.intBitsToFloat((int) raw);
        if (resultType == double.class) return Double.longBitsToDouble(raw);
        throw new IllegalArgumentException("Unknown result type");
    }

    /** Explicit load with JNI_OnLoad and the application's class loader.
     * Native registration and automatic System.loadLibrary are separate work. */
    public static int loadLibrary(String libName, Class<?> declaringClass) {
        if (declaringClass == null) throw new IllegalArgumentException("Declaring class required");
        String path = AfwLauncher.getArm64LibPath(libName);
        return path == null ? -1 : loadInitialized(path, declaringClass);
    }

    /** Load an extracted APK ARM64 library by short name (e.g. "arm64_jni" -> libarm64_jni.so). */
    public static int loadLibrary(String libName) {
        String p = AfwLauncher.getArm64LibPath(libName);
        if (p == null) return -1;
        return load(p);
    }
}
