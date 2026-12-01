package android.os;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;

public final class Parcel {
    private ByteArrayOutputStream mOut = new ByteArrayOutputStream();
    private DataOutputStream mDos = new DataOutputStream(mOut);
    private byte[] mReadBuf = null;
    private DataInputStream mDis = null;

    private Parcel() {}

    public static Parcel obtain() { return new Parcel(); }

    public void recycle() {
        mOut = new ByteArrayOutputStream();
        mDos = new DataOutputStream(mOut);
        mReadBuf = null;
        mDis = null;
    }

    public void setDataPosition(int pos) {
        mReadBuf = mOut.toByteArray();
        int p = Math.max(0, Math.min(pos, mReadBuf.length));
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
    public int readInt() { try { return reader().readInt(); } catch (Exception e) { return 0; } }

    public void writeLong(long val) { try { mDos.writeLong(val); } catch (Exception ignored) {} }
    public long readLong() { try { return reader().readLong(); } catch (Exception e) { return 0L; } }

    public void writeFloat(float val) { try { mDos.writeFloat(val); } catch (Exception ignored) {} }
    public float readFloat() { try { return reader().readFloat(); } catch (Exception e) { return 0f; } }

    public void writeDouble(double val) { try { mDos.writeDouble(val); } catch (Exception ignored) {} }
    public double readDouble() { try { return reader().readDouble(); } catch (Exception e) { return 0.0; } }

    public void writeByte(byte val) { try { mDos.writeByte(val); } catch (Exception ignored) {} }
    public byte readByte() { try { return reader().readByte(); } catch (Exception e) { return 0; } }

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
            if (len < 0) return null;
            byte[] b = new byte[len];
            reader().readFully(b);
            return new String(b, StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }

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
            if (len < 0) return null;
            byte[] b = new byte[len];
            reader().readFully(b);
            return b;
        } catch (Exception e) { return null; }
    }

    public void writeInterfaceToken(String interfaceName) { writeString(interfaceName); }
    public void enforceInterface(String interfaceName) { readString(); }
    public void writeNoException() { writeInt(0); }
    public void readException() { readInt(); }
}
