package android.os;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class Parcel {
    private ByteArrayOutputStream mOut = new ByteArrayOutputStream();
    private DataOutputStream mDos = new DataOutputStream(mOut);
    private byte[] mReadBuf = null;
    private DataInputStream mDis = null;
    private int mReadPos = 0;
    private final List<IBinder> mBinders = new ArrayList<>();

    private Parcel() {}

    public static Parcel obtain() { return new Parcel(); }

    public void recycle() {
        mOut = new ByteArrayOutputStream();
        mDos = new DataOutputStream(mOut);
        mReadBuf = null;
        mDis = null;
        mReadPos = 0;
        mBinders.clear();
    }

    public int dataSize() { return mOut.size(); }
    public int dataAvail() { return Math.max(0, dataSize() - mReadPos); }
    public int dataPosition() { return mReadPos; }

    public void setDataPosition(int pos) {
        mReadBuf = mOut.toByteArray();
        int p = Math.max(0, Math.min(pos, mReadBuf.length));
        mReadPos = p;
        mDis = new DataInputStream(new ByteArrayInputStream(mReadBuf, p, mReadBuf.length - p));
    }

    public byte[] marshall() { return mOut.toByteArray(); }

    public void unmarshall(byte[] data, int offset, int length) {
        mOut = new ByteArrayOutputStream();
        if (data != null && length > 0) mOut.write(data, offset, length);
        mDos = new DataOutputStream(mOut);
        setDataPosition(0);
    }

    private DataInputStream reader() {
        if (mDis == null) setDataPosition(0);
        return mDis;
    }

    public void writeInt(int val) { try { mDos.writeInt(val); } catch (Exception ignored) {} }
    public int readInt() { try { int v = reader().readInt(); mReadPos += 4; return v; } catch (Exception e) { return 0; } }

    public void writeLong(long val) { try { mDos.writeLong(val); } catch (Exception ignored) {} }
    public long readLong() { try { long v = reader().readLong(); mReadPos += 8; return v; } catch (Exception e) { return 0L; } }

    public void writeFloat(float val) { try { mDos.writeFloat(val); } catch (Exception ignored) {} }
    public float readFloat() { try { float v = reader().readFloat(); mReadPos += 4; return v; } catch (Exception e) { return 0f; } }

    public void writeDouble(double val) { try { mDos.writeDouble(val); } catch (Exception ignored) {} }
    public double readDouble() { try { double v = reader().readDouble(); mReadPos += 8; return v; } catch (Exception e) { return 0.0; } }

    public void writeByte(byte val) { try { mDos.writeByte(val); } catch (Exception ignored) {} }
    public byte readByte() { try { byte v = reader().readByte(); mReadPos += 1; return v; } catch (Exception e) { return 0; } }

    public void writeBoolean(boolean val) { writeInt(val ? 1 : 0); }
    public boolean readBoolean() { return readInt() != 0; }

    public void writeString(String val) {
        try {
            if (val == null) { mDos.writeInt(-1); return; }
            byte[] b = val.getBytes(StandardCharsets.UTF_8);
            mDos.writeInt(b.length);
            mDos.write(b);
        } catch (Exception ignored) {}
    }

    public String readString() {
        try {
            int len = reader().readInt();
            mReadPos += 4;
            if (len < 0) return null;
            byte[] b = new byte[len];
            reader().readFully(b);
            mReadPos += len;
            return new String(b, StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }

    public void writeString8(String val) { writeString(val); }
    public String readString8() { return readString(); }
    public void writeString16(String val) { writeString(val); }
    public String readString16() { return readString(); }

    public void writeByteArray(byte[] b) {
        try {
            if (b == null) { mDos.writeInt(-1); return; }
            mDos.writeInt(b.length);
            mDos.write(b);
        } catch (Exception ignored) {}
    }

    public byte[] createByteArray() {
        try {
            int len = reader().readInt();
            mReadPos += 4;
            if (len < 0) return null;
            byte[] b = new byte[len];
            reader().readFully(b);
            mReadPos += len;
            return b;
        } catch (Exception e) { return null; }
    }

    public void writeIntArray(int[] val) {
        if (val == null) { writeInt(-1); return; }
        writeInt(val.length);
        for (int v : val) writeInt(v);
    }

    public int[] createIntArray() {
        int n = readInt();
        if (n < 0) return null;
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = readInt();
        return out;
    }

    public void writeStringArray(String[] val) {
        if (val == null) { writeInt(-1); return; }
        writeInt(val.length);
        for (String s : val) writeString(s);
    }

    public String[] createStringArray() {
        int n = readInt();
        if (n < 0) return null;
        String[] out = new String[n];
        for (int i = 0; i < n; i++) out[i] = readString();
        return out;
    }

    public void writeStrongBinder(IBinder val) {
        if (val == null) { writeInt(-1); return; }
        int idx = mBinders.size();
        mBinders.add(val);
        writeInt(idx);
    }

    public IBinder readStrongBinder() {
        int idx = readInt();
        if (idx < 0 || idx >= mBinders.size()) return null;
        return mBinders.get(idx);
    }

    public void writeBundle(Bundle val) {
        writeInt(val == null ? 0 : 1);
    }

    public Bundle readBundle() {
        return readInt() == 0 ? null : new Bundle();
    }

    public Bundle readBundle(ClassLoader loader) {
        Bundle b = readBundle();
        if (b != null) b.setClassLoader(loader);
        return b;
    }

    public void writeParcelable(Parcelable p, int parcelableFlags) {
        if (p == null) { writeString(null); return; }
        writeString(p.getClass().getName());
        p.writeToParcel(this, parcelableFlags);
    }

    public <T extends Parcelable> T readParcelable(ClassLoader loader) {
        readString();
        return null;
    }

    public <T> T readParcelable(ClassLoader loader, Class<T> clazz) {
        readString();
        return null;
    }

    public java.io.Serializable readSerializable() { return null; }
    public <T> T readSerializable(ClassLoader loader, Class<T> clazz) { return null; }

    public void writeValue(Object v) {
        if (v == null) writeInt(0);
        else if (v instanceof String) { writeInt(1); writeString((String) v); }
        else if (v instanceof Integer) { writeInt(2); writeInt((Integer) v); }
        else if (v instanceof Long) { writeInt(3); writeLong((Long) v); }
        else if (v instanceof Boolean) { writeInt(4); writeBoolean((Boolean) v); }
        else writeInt(0);
    }

    public Object readValue(ClassLoader loader) {
        int t = readInt();
        if (t == 1) return readString();
        if (t == 2) return readInt();
        if (t == 3) return readLong();
        if (t == 4) return readBoolean();
        return null;
    }

    public void writeInterfaceToken(String interfaceName) { writeString(interfaceName); }
    public void enforceInterface(String interfaceName) { readString(); }
    public void writeNoException() { writeInt(0); }
    public void readException() { readInt(); }
}
