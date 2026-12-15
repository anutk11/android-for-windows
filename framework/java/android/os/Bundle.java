package android.os;

import android.util.SparseArray;
import java.io.Serializable;
import java.util.ArrayList;

public final class Bundle extends BaseBundle implements Parcelable, Cloneable {
    public static final Bundle EMPTY = new Bundle();

    public Bundle() { super(); }
    public Bundle(int capacity) { super(capacity); }
    public Bundle(ClassLoader loader) { super(loader); }
    public Bundle(Bundle other) { super(other); }
    public Bundle(PersistableBundle other) { super(); }

    public void setClassLoader(ClassLoader loader) { mClassLoader = loader; }
    public ClassLoader getClassLoader() { return mClassLoader; }
    public void putAll(Bundle b) { if (b != null) mMap.putAll(b.mMap); }

    public void putCharSequence(String k, CharSequence v) { mMap.put(k, v); }
    public CharSequence getCharSequence(String k) { return getCharSequence(k, null); }
    public CharSequence getCharSequence(String k, CharSequence def) {
        Object o = mMap.get(k);
        return (o instanceof CharSequence) ? (CharSequence) o : def;
    }

    public void putFloat(String k, float v) { mMap.put(k, v); }
    public float getFloat(String k) { return getFloat(k, 0f); }
    public float getFloat(String k, float def) {
        Object o = mMap.get(k);
        return (o instanceof Number) ? ((Number) o).floatValue() : def;
    }

    public void putByte(String k, byte v) { mMap.put(k, v); }
    public byte getByte(String k) { return getByte(k, (byte) 0); }
    public Byte getByte(String k, byte def) {
        Object o = mMap.get(k);
        return (o instanceof Number) ? ((Number) o).byteValue() : def;
    }

    public void putChar(String k, char v) { mMap.put(k, v); }
    public char getChar(String k) { return getChar(k, (char) 0); }
    public char getChar(String k, char def) {
        Object o = mMap.get(k);
        return (o instanceof Character) ? (Character) o : def;
    }

    public void putShort(String k, short v) { mMap.put(k, v); }
    public short getShort(String k) { return getShort(k, (short) 0); }
    public short getShort(String k, short def) {
        Object o = mMap.get(k);
        return (o instanceof Number) ? ((Number) o).shortValue() : def;
    }

    public void putByteArray(String k, byte[] v) { mMap.put(k, v); }
    public byte[] getByteArray(String k) {
        Object o = mMap.get(k);
        return (o instanceof byte[]) ? (byte[]) o : null;
    }

    public void putFloatArray(String k, float[] v) { mMap.put(k, v); }
    public float[] getFloatArray(String k) {
        Object o = mMap.get(k);
        return (o instanceof float[]) ? (float[]) o : null;
    }

    public void putCharSequenceArray(String k, CharSequence[] v) { mMap.put(k, v); }
    public CharSequence[] getCharSequenceArray(String k) {
        Object o = mMap.get(k);
        return (o instanceof CharSequence[]) ? (CharSequence[]) o : null;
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

    public void putCharSequenceArrayList(String k, ArrayList<CharSequence> v) { mMap.put(k, v); }
    @SuppressWarnings("unchecked")
    public ArrayList<CharSequence> getCharSequenceArrayList(String k) {
        Object o = mMap.get(k);
        return (o instanceof ArrayList) ? (ArrayList<CharSequence>) o : null;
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

    @Override public Object clone() { return new Bundle(this); }
    public Bundle deepCopy() { return new Bundle(this); }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel parcel, int flags) {}

    public static final Parcelable.Creator<Bundle> CREATOR = new Parcelable.Creator<Bundle>() {
        @Override public Bundle createFromParcel(Parcel in) { return new Bundle(); }
        @Override public Bundle[] newArray(int size) { return new Bundle[size]; }
    };
}
