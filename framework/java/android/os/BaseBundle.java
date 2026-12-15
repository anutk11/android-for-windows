package android.os;

import android.util.ArrayMap;
import java.util.Set;

/**
 * Pure-Java android.os.BaseBundle matching Android's BaseBundle -> Bundle / PersistableBundle
 * inheritance hierarchy and field layout (ArrayMap mMap, int mFlags) so framework.jar subclasses
 * like PersistableBundle and ShortcutInfo work cleanly.
 */
public class BaseBundle {
    protected ArrayMap<String, Object> mMap = new ArrayMap<>();
    protected ClassLoader mClassLoader;
    protected int mFlags;

    public BaseBundle() {}
    public BaseBundle(int capacity) { mMap = new ArrayMap<>(Math.max(0, capacity)); }
    public BaseBundle(ClassLoader loader) { mClassLoader = loader; }
    public BaseBundle(BaseBundle b) {
        if (b != null) {
            if (b.mMap != null) mMap.putAll(b.mMap);
            mClassLoader = b.mClassLoader;
            mFlags = b.mFlags;
        }
    }
    public BaseBundle(BaseBundle b, boolean deep) {
        this(b);
    }

    public int size() { return mMap.size(); }
    public boolean isEmpty() { return mMap.isEmpty(); }
    public void clear() { mMap.clear(); }
    public ArrayMap<String, Object> getItemwiseMap() { return mMap; }
    public ArrayMap<String, Object> getMap() { return mMap; }
    public boolean containsKey(String key) { return mMap.containsKey(key); }
    public Object get(String key) { return mMap.get(key); }
    public void remove(String key) { mMap.remove(key); }
    public void putAll(PersistableBundle bundle) {
        if (bundle != null && bundle.mMap != null) mMap.putAll(bundle.mMap);
    }
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void putAll(ArrayMap map) {
        if (map != null) mMap.putAll(map);
    }
    public Set<String> keySet() { return mMap.keySet(); }

    public void putBoolean(String key, boolean value) { mMap.put(key, value); }
    public boolean getBoolean(String key) { return getBoolean(key, false); }
    public boolean getBoolean(String key, boolean defaultValue) {
        Object o = mMap.get(key);
        return (o instanceof Boolean) ? (Boolean) o : defaultValue;
    }

    public void putInt(String key, int value) { mMap.put(key, value); }
    public int getInt(String key) { return getInt(key, 0); }
    public int getInt(String key, int defaultValue) {
        Object o = mMap.get(key);
        return (o instanceof Number) ? ((Number) o).intValue() : defaultValue;
    }

    public void putLong(String key, long value) { mMap.put(key, value); }
    public long getLong(String key) { return getLong(key, 0L); }
    public long getLong(String key, long defaultValue) {
        Object o = mMap.get(key);
        return (o instanceof Number) ? ((Number) o).longValue() : defaultValue;
    }

    public void putDouble(String key, double value) { mMap.put(key, value); }
    public double getDouble(String key) { return getDouble(key, 0.0); }
    public double getDouble(String key, double defaultValue) {
        Object o = mMap.get(key);
        return (o instanceof Number) ? ((Number) o).doubleValue() : defaultValue;
    }

    public void putString(String key, String value) { mMap.put(key, value); }
    public String getString(String key) { return getString(key, null); }
    public String getString(String key, String defaultValue) {
        Object o = mMap.get(key);
        return (o instanceof String) ? (String) o : defaultValue;
    }

    public void putBooleanArray(String key, boolean[] value) { mMap.put(key, value); }
    public boolean[] getBooleanArray(String key) {
        Object o = mMap.get(key);
        return (o instanceof boolean[]) ? (boolean[]) o : null;
    }

    public void putIntArray(String key, int[] value) { mMap.put(key, value); }
    public int[] getIntArray(String key) {
        Object o = mMap.get(key);
        return (o instanceof int[]) ? (int[]) o : null;
    }

    public void putLongArray(String key, long[] value) { mMap.put(key, value); }
    public long[] getLongArray(String key) {
        Object o = mMap.get(key);
        return (o instanceof long[]) ? (long[]) o : null;
    }

    public void putDoubleArray(String key, double[] value) { mMap.put(key, value); }
    public double[] getDoubleArray(String key) {
        Object o = mMap.get(key);
        return (o instanceof double[]) ? (double[]) o : null;
    }

    public void putStringArray(String key, String[] value) { mMap.put(key, value); }
    public String[] getStringArray(String key) {
        Object o = mMap.get(key);
        return (o instanceof String[]) ? (String[]) o : null;
    }
}
