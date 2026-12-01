package android.os;

import android.util.SparseArray;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public final class Bundle implements Parcelable, Cloneable {
    public static final Bundle EMPTY = new Bundle();
    private final Map<String, Object> mMap = new HashMap<>();
    private ClassLoader mClassLoader;

    public Bundle() {}
    public Bundle(int capacity) {}
    public Bundle(ClassLoader loader) { mClassLoader = loader; }
    public Bundle(Bundle other) {
        if (other != null) {
            mMap.putAll(other.mMap);
            mClassLoader = other.mClassLoader;
        }
    }

    public void setClassLoader(ClassLoader loader) { mClassLoader = loader; }
    public ClassLoader getClassLoader() { return mClassLoader; }

    public boolean containsKey(String key) { return mMap.containsKey(key); }
    public boolean isEmpty() { return mMap.isEmpty(); }
    public int size() { return mMap.size(); }
    public void clear() { mMap.clear(); }
    public void remove(String key) { mMap.remove(key); }
    public Set<String> keySet() { return mMap.keySet(); }
    public void putAll(Bundle b) { if (b != null) mMap.putAll(b.mMap); }

    public void putString(String k, String v) { mMap.put(k, v); }
    public String getString(String k) { return getString(k, null); }
    public String getString(String k, String def) {
        Object o = mMap.get(k);
        return (o instanceof String) ? (String) o : def;
    }

    public void putCharSequence(String k, CharSequence v) { mMap.put(k, v); }
    public CharSequence getCharSequence(String k) { return getCharSequence(k, null); }
    public CharSequence getCharSequence(String k, CharSequence def) {
        Object o = mMap.get(k);
        return (o instanceof CharSequence) ? (CharSequence) o : def;
    }

    public void putInt(String k, int v) { mMap.put(k, v); }
    public int getInt(String k) { return getInt(k, 0); }
    public int getInt(String k, int def) {
        Object o = mMap.get(k);
        return (o instanceof Number) ? ((Number) o).intValue() : def;
    }

    public void putLong(String k, long v) { mMap.put(k, v); }
    public long getLong(String k) { return getLong(k, 0L); }
    public long getLong(String k, long def) {
        Object o = mMap.get(k);
        return (o instanceof Number) ? ((Number) o).longValue() : def;
    }

    public void putFloat(String k, float v) { mMap.put(k, v); }
    public float getFloat(String k) { return getFloat(k, 0f); }
    public float getFloat(String k, float def) {
        Object o = mMap.get(k);
        return (o instanceof Number) ? ((Number) o).floatValue() : def;
    }

    public void putDouble(String k, double v) { mMap.put(k, v); }
    public double getDouble(String k) { return getDouble(k, 0.0); }
    public double getDouble(String k, double def) {
        Object o = mMap.get(k);
        return (o instanceof Number) ? ((Number) o).doubleValue() : def;
    }

    public void putBoolean(String k, boolean v) { mMap.put(k, v); }
    public boolean getBoolean(String k) { return getBoolean(k, false); }
    public boolean getBoolean(String k, boolean def) {
        Object o = mMap.get(k);
        return (o instanceof Boolean) ? (Boolean) o : def;
    }

    public void putByteArray(String k, byte[] v) { mMap.put(k, v); }
    public byte[] getByteArray(String k) {
        Object o = mMap.get(k);
        return (o instanceof byte[]) ? (byte[]) o : null;
    }

    public void putIntArray(String k, int[] v) { mMap.put(k, v); }
    public int[] getIntArray(String k) {
        Object o = mMap.get(k);
        return (o instanceof int[]) ? (int[]) o : null;
    }

    public void putStringArray(String k, String[] v) { mMap.put(k, v); }
    public String[] getStringArray(String k) {
        Object o = mMap.get(k);
        return (o instanceof String[]) ? (String[]) o : null;
    }

    public void putStringArrayList(String k, ArrayList<String> v) { mMap.put(k, v); }
    @SuppressWarnings("unchecked")
    public ArrayList<String> getStringArrayList(String k) {
        Object o = mMap.get(k);
        return (o instanceof ArrayList) ? (ArrayList<String>) o : null;
    }

    public void putIntegerArrayList(String k, ArrayList<Integer> v) { mMap.put(k, v); }
    @SuppressWarnings("unchecked")
    public ArrayList<Integer> getIntegerArrayList(String k) {
        Object o = mMap.get(k);
        return (o instanceof ArrayList) ? (ArrayList<Integer>) o : null;
    }

    public void putBundle(String k, Bundle v) { mMap.put(k, v); }
    public Bundle getBundle(String k) {
        Object o = mMap.get(k);
        return (o instanceof Bundle) ? (Bundle) o : null;
    }

    public void putParcelable(String k, Parcelable v) { mMap.put(k, v); }
    @SuppressWarnings("unchecked")
    public <T extends Parcelable> T getParcelable(String k) {
        Object o = mMap.get(k);
        return (o instanceof Parcelable) ? (T) o : null;
    }
    public <T> T getParcelable(String k, Class<T> clazz) {
        Object o = mMap.get(k);
        return (clazz != null && clazz.isInstance(o)) ? clazz.cast(o) : null;
    }

    public void putParcelableArray(String k, Parcelable[] v) { mMap.put(k, v); }
    public Parcelable[] getParcelableArray(String k) {
        Object o = mMap.get(k);
        return (o instanceof Parcelable[]) ? (Parcelable[]) o : null;
    }
    @SuppressWarnings("unchecked")
    public <T> T[] getParcelableArray(String k, Class<T> clazz) {
        Object o = mMap.get(k);
        if (o instanceof Object[] && clazz != null) {
            Object[] arr = (Object[]) o;
            T[] out = (T[]) java.lang.reflect.Array.newInstance(clazz, arr.length);
            for (int i = 0; i < arr.length; i++) out[i] = clazz.isInstance(arr[i]) ? clazz.cast(arr[i]) : null;
            return out;
        }
        return null;
    }

    public void putParcelableArrayList(String k, ArrayList<? extends Parcelable> v) { mMap.put(k, v); }
    @SuppressWarnings("unchecked")
    public <T extends Parcelable> ArrayList<T> getParcelableArrayList(String k) {
        Object o = mMap.get(k);
        return (o instanceof ArrayList) ? (ArrayList<T>) o : null;
    }
    @SuppressWarnings("unchecked")
    public <T> ArrayList<T> getParcelableArrayList(String k, Class<? extends T> clazz) {
        Object o = mMap.get(k);
        return (o instanceof ArrayList) ? (ArrayList<T>) o : null;
    }

    public void putSparseParcelableArray(String k, SparseArray<? extends Parcelable> v) { mMap.put(k, v); }
    @SuppressWarnings("unchecked")
    public <T extends Parcelable> SparseArray<T> getSparseParcelableArray(String k) {
        Object o = mMap.get(k);
        return (o instanceof SparseArray) ? (SparseArray<T>) o : null;
    }
    @SuppressWarnings("unchecked")
    public <T> SparseArray<T> getSparseParcelableArray(String k, Class<? extends T> clazz) {
        Object o = mMap.get(k);
        return (o instanceof SparseArray) ? (SparseArray<T>) o : null;
    }

    public void putSerializable(String k, Serializable v) { mMap.put(k, v); }
    public Serializable getSerializable(String k) {
        Object o = mMap.get(k);
        return (o instanceof Serializable) ? (Serializable) o : null;
    }
    public <T extends Serializable> T getSerializable(String k, Class<T> clazz) {
        Object o = mMap.get(k);
        return (clazz != null && clazz.isInstance(o)) ? clazz.cast(o) : null;
    }

    public void putBinder(String k, IBinder v) { mMap.put(k, v); }
    public IBinder getBinder(String k) {
        Object o = mMap.get(k);
        return (o instanceof IBinder) ? (IBinder) o : null;
    }

    public Object get(String k) { return mMap.get(k); }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel parcel, int flags) {}

    public static final Parcelable.Creator<Bundle> CREATOR = new Parcelable.Creator<Bundle>() {
        @Override public Bundle createFromParcel(Parcel in) { return new Bundle(); }
        @Override public Bundle[] newArray(int size) { return new Bundle[size]; }
    };
}
