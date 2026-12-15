package android.os;

import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java android.os.ServiceManager override placed ahead of Android 14
 * framework.jar on bootclasspath so framework classes probing system Binder
 * services (window, activity, input_method, etc.) receive null cleanly instead
 * of NPE on a null IServiceManager.
 */
public final class ServiceManager {
    private static final Map<String, IBinder> sCache = new HashMap<>();

    private ServiceManager() {}

    public static IBinder getService(String name) {
        return name != null ? sCache.get(name) : null;
    }

    public static IBinder getServiceOrThrow(String name) throws ServiceNotFoundException {
        IBinder b = getService(name);
        if (b != null) return b;
        throw new ServiceNotFoundException(name);
    }

    public static IBinder checkService(String name) {
        return getService(name);
    }

    public static IBinder waitForService(String name) {
        return getService(name);
    }

    public static IBinder waitForDeclaredService(String name) {
        return getService(name);
    }

    public static boolean isDeclared(String name) {
        return name != null && sCache.containsKey(name);
    }

    public static void addService(String name, IBinder service) {
        if (name != null && service != null) sCache.put(name, service);
    }

    public static void addService(String name, IBinder service, boolean allowIsolated) {
        addService(name, service);
    }

    public static void addService(String name, IBinder service, boolean allowIsolated, int dumpPriority) {
        addService(name, service);
    }

    public static String[] listServices() {
        return sCache.keySet().toArray(new String[0]);
    }

    public static void initServiceCache(Map<String, IBinder> cache) {
        if (cache != null) sCache.putAll(cache);
    }

    public static class ServiceNotFoundException extends Exception {
        public ServiceNotFoundException(String name) {
            super("No service published for: " + name);
        }
    }
}
