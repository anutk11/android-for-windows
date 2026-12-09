package android.os;

import java.io.FileDescriptor;

public class Binder implements IBinder {
    private String mDescriptor = "";
    private IInterface mOwner;

    public Binder() {}
    public Binder(String descriptor) { mDescriptor = descriptor != null ? descriptor : ""; }

    public static int getCallingPid() { return Process.myPid(); }
    public static int getCallingUid() { return Process.myUid(); }
    public static long clearCallingIdentity() { return 0L; }
    public static void restoreCallingIdentity(long token) {}
    public static IBinder allowBlocking(IBinder binder) { return binder; }
    public static IBinder defaultBlocking(IBinder binder) { return binder; }
    public static void setWarnOnBlocking(boolean warnOnBlocking) {}
    public static boolean isProxy(IInterface iface) { return false; }
    public static void flushPendingCommands() {}
    public static void joinThreadPool() {}
    public static void setThreadStrictModePolicy(int policyMask) {}
    public static int getThreadStrictModePolicy() { return 0; }

    public void attachInterface(IInterface owner, String descriptor) {
        mOwner = owner;
        mDescriptor = descriptor != null ? descriptor : "";
    }

    public void attachInterface(Object owner, String descriptor) {
        if (owner instanceof IInterface) mOwner = (IInterface) owner;
        mDescriptor = descriptor != null ? descriptor : "";
    }

    @Override public String getInterfaceDescriptor() { return mDescriptor; }
    @Override public boolean pingBinder() { return true; }
    @Override public boolean isBinderAlive() { return true; }
    @Override public IInterface queryLocalInterface(String descriptor) {
        if (mDescriptor != null && mDescriptor.equals(descriptor)) return mOwner;
        return null;
    }
    @Override public void dump(FileDescriptor fd, String[] args) {}
    @Override public void dumpAsync(FileDescriptor fd, String[] args) {}
    @Override public void linkToDeath(DeathRecipient recipient, int flags) {}
    @Override public boolean unlinkToDeath(DeathRecipient recipient, int flags) { return true; }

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
