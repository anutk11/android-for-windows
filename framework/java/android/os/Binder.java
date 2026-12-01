package android.os;

public class Binder implements IBinder {
    private String mDescriptor = "";

    public Binder() {}
    public Binder(String descriptor) { mDescriptor = descriptor != null ? descriptor : ""; }

    public static int getCallingPid() { return Process.myPid(); }
    public static int getCallingUid() { return Process.myUid(); }
    public static long clearCallingIdentity() { return 0L; }
    public static void restoreCallingIdentity(long token) {}

    public void attachInterface(Object owner, String descriptor) {
        mDescriptor = descriptor != null ? descriptor : "";
    }

    @Override public String getInterfaceDescriptor() { return mDescriptor; }
    @Override public boolean pingBinder() { return true; }
    @Override public boolean isBinderAlive() { return true; }

    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
        return false;
    }

    @Override
    public final boolean transact(int code, Parcel data, Parcel reply, int flags) {
        if (data != null) data.setDataPosition(0);
        boolean r = onTransact(code, data, reply, flags);
        if (reply != null) reply.setDataPosition(0);
        return r;
    }
}
