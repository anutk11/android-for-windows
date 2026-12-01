package android.os;

public interface IBinder {
    int FIRST_CALL_TRANSACTION = 0x00000001;
    int LAST_CALL_TRANSACTION  = 0x00ffffff;
    int FLAG_ONEWAY            = 0x00000001;

    String getInterfaceDescriptor();
    boolean pingBinder();
    boolean isBinderAlive();
    boolean transact(int code, Parcel data, Parcel reply, int flags);
}
