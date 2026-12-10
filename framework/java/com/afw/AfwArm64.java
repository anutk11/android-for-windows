package com.afw;

/**
 * Native bridge to the in-process ARM64 (arm64-v8a) ELF64 loader and ARMv8-A
 * CPU interpreter + JNIEnv vtable dispatcher (src/arm64_emu.c).
 */
public final class AfwArm64 {
    private AfwArm64() {}

    // Keep the original direct storage attached to the returned view.
    // Never turn an arbitrary translated pointer into an escaping Java object.
    private static java.nio.ByteBuffer directBufferView(java.nio.ByteBuffer owner,
            int offset, int length) {
        if (owner == null || !owner.isDirect() || owner.isReadOnly() ||
                offset < 0 || length < 0 || offset > owner.capacity() ||
                length > owner.capacity() - offset) return null;
        java.nio.ByteBuffer view = owner.duplicate();
        view.clear();
        view.limit(offset + length);
        view.position(offset);
        return view.slice().order(java.nio.ByteOrder.BIG_ENDIAN);
    }

    public static native int load(String path);
    private static native int loadInitialized(String path, Class<?> declaringClass);
    static native boolean installRuntimeHook();
    private static native String[] exportedJniSymbols(int handle);
    private static native boolean bindExportedClass(int handle, Class<?> owner, String[] triples);

    // Automatic libraries remain live for the application process. ART
    // does not own these ARM64 handles; don't expose them to explicit unload.
    private static final java.util.Map<String, Integer> autoLoaded = new java.util.HashMap<>();
    private static final java.util.Set<String> autoLoading = new java.util.HashSet<>();
    private static final java.util.Map<String, String> autoFailures = new java.util.HashMap<>();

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
        if (autoFailures.containsKey(armPath)) return autoFailures.get(armPath);
        if (!autoLoading.add(armPath)) return "Recursive ARM64 library load: " + armPath;
        try {
            System.out.println("[afw] ARM64 auto load: begin " + armPath);
            int handle = loadInitialized(armPath, caller);
            if (handle <= 0) {
                System.out.println("[afw] ARM64 auto load: failed rc=" + handle + " " + armPath);
                return "ARM64 load failed (" + handle + "): " + armPath;
            }
            try {
                bindNamedExports(handle, loader);
            } catch (LinkageError | RuntimeException failure) {
                // OnLoad or a previous class batch might already be bound.
                // Retain the mapping and do not retry a partial publication.
                String error = "ARM64 export binding failed: " + failure;
                autoFailures.put(armPath, error);
                System.out.println("[afw] ARM64 auto load: " + error);
                return error;
            }
            autoLoaded.put(armPath, handle);
            System.out.println("[afw] ARM64 auto load: success handle=" + handle + " " + armPath);
            return "";
        } catch (LinkageError | RuntimeException failure) {
            System.out.println("[afw] ARM64 auto load: failed " + failure);
            return "ARM64 load failed: " + failure;
        } finally {
            autoLoading.remove(armPath);
        }
    }
    // JNI encodes UTF-16 code units, not UTF-8 bytes. The unescaped
    // underscore separates path components and class/method names.
    private static String jniMangle(String value) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); ++i) {
            char c = value.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
                    (c >= '0' && c <= '9')) out.append(c);
            else if (c == '/') out.append('_');
            else if (c == '_') out.append("_1");
            else if (c == ';') out.append("_2");
            else if (c == '[') out.append("_3");
            else {
                out.append("_0");
                String hex = Integer.toHexString(c);
                for (int p = hex.length(); p < 4; ++p) out.append('0');
                out.append(hex);
            }
        }
        return out.toString();
    }

    private static String jniExportClass(String symbol) {
        if (!symbol.startsWith("Java_")) return null;
        StringBuilder decoded = new StringBuilder();
        int last = -1;
        for (int i = 5; i < symbol.length(); ++i) {
            char c = symbol.charAt(i);
            if (c != '_') { decoded.append(c); continue; }
            if (i + 1 == symbol.length()) return null;
            char next = symbol.charAt(i + 1);
            if (next == '_') break; // long-form signature separator
            if (next == '1' || next == '2' || next == '3') {
                decoded.append(next == '1' ? '_' : next == '2' ? ';' : '[');
                ++i;
            } else if (next == '0') {
                if (i + 5 >= symbol.length()) return null;
                try { decoded.append((char) Integer.parseInt(symbol.substring(i + 2, i + 6), 16)); }
                catch (NumberFormatException malformed) { return null; }
                i += 5;
            } else {
                last = decoded.length();
                decoded.append('.');
            }
        }
        return last > 0 ? decoded.substring(0, last) : null;
    }

    private static void bindNamedExports(int handle, ClassLoader loader) {
        String[] exports = exportedJniSymbols(handle);
        if (exports == null) throw new UnsatisfiedLinkError("Cannot enumerate ARM64 JNI exports");
        java.util.Set<String> names = new java.util.HashSet<>(java.util.Arrays.asList(exports));
        java.util.Set<String> classes = new java.util.TreeSet<>();
        for (String symbol : exports) {
            String cls = jniExportClass(symbol);
            if (cls != null) classes.add(cls);
        }
        for (String name : classes) {
            Class<?> owner;
            try { owner = Class.forName(name, false, loader); }
            catch (ClassNotFoundException absent) { continue; }
            if (owner.getClassLoader() != loader) continue;
            java.util.ArrayList<String> triples = new java.util.ArrayList<>();
            for (java.lang.reflect.Method method : owner.getDeclaredMethods()) {
                if (!java.lang.reflect.Modifier.isNative(method.getModifiers())) continue;
                StringBuilder sig = new StringBuilder("(");
                for (Class<?> arg : method.getParameterTypes()) sig.append(descriptor(arg));
                sig.append(')').append(descriptor(method.getReturnType()));
                String shortName = "Java_" + jniMangle(name.replace('.', '/')) +
                        "_" + jniMangle(method.getName());
                String longName = shortName + "__" +
                        jniMangle(sig.substring(1, sig.indexOf(")")));
                // JNI specifies short-name lookup before long-name lookup.
                String symbol = names.contains(shortName) ? shortName :
                        names.contains(longName) ? longName : null;
                if (symbol == null) continue;
                triples.add(method.getName());
                triples.add(sig.toString());
                triples.add(symbol);
            }
            if (!triples.isEmpty()) {
                if (!bindExportedClass(handle, owner, triples.toArray(new String[0])))
                    throw new UnsatisfiedLinkError("Cannot bind ARM64 JNI exports for " + name);
                System.out.println("[afw] ARM64 named exports: handle=" + handle + " class=" + name + " candidates=" + triples.size() / 3);
            }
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
