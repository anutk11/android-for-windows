package android.util;

import java.util.TreeMap;

public class SparseBooleanArray implements Cloneable {
    private final TreeMap<Integer, Boolean> mMap = new TreeMap<>();

    public SparseBooleanArray() {}
    public SparseBooleanArray(int initialCapacity) {}

    public boolean get(int key) { return get(key, false); }
    public boolean get(int key, boolean valueIfKeyNotFound) {
        Boolean v = mMap.get(key);
        return v != null ? v : valueIfKeyNotFound;
    }
    public void put(int key, boolean value) { mMap.put(key, value); }
    public void delete(int key) { mMap.remove(key); }
    public void clear() { mMap.clear(); }
    public int size() { return mMap.size(); }
    public int keyAt(int index) {
        int i = 0;
        for (Integer k : mMap.keySet()) {
            if (i++ == index) return k;
        }
        throw new IndexOutOfBoundsException();
    }
    public boolean valueAt(int index) {
        int i = 0;
        for (Boolean v : mMap.values()) {
            if (i++ == index) return v;
        }
        throw new IndexOutOfBoundsException();
    }
}
