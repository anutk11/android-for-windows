package android.util;

import java.util.HashMap;
import java.util.Map;

public final class ArrayMap<K, V> extends HashMap<K, V> {
    public ArrayMap() { super(); }
    public ArrayMap(int capacity) { super(capacity); }
    public ArrayMap(ArrayMap<K, V> map) { super(map != null ? map : new HashMap<K, V>()); }
    public void putAll(ArrayMap<? extends K, ? extends V> array) { if (array != null) super.putAll(array); }
    public void ensureCapacity(int minimumCapacity) {}
    public int indexOfKey(Object key) {
        int i = 0;
        for (K k : keySet()) {
            if (key == null ? k == null : key.equals(k)) return i;
            i++;
        }
        return -1;
    }
    public K keyAt(int index) {
        int i = 0;
        for (K k : keySet()) { if (i == index) return k; i++; }
        throw new IndexOutOfBoundsException();
    }
    public V valueAt(int index) {
        int i = 0;
        for (Map.Entry<K, V> e : entrySet()) { if (i == index) return e.getValue(); i++; }
        throw new IndexOutOfBoundsException();
    }
}
