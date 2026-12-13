package android.net;

import android.os.Parcel;
import android.os.Parcelable;

public class NetworkInfo implements Parcelable {
    public enum State { CONNECTING, CONNECTED, SUSPENDED, DISCONNECTING, DISCONNECTED, UNKNOWN }
    public boolean isConnected() { return true; }
    public boolean isConnectedOrConnecting() { return true; }
    public boolean isAvailable() { return true; }
    public int getType() { return ConnectivityManager.TYPE_WIFI; }
    public String getTypeName() { return "WIFI"; }
    public State getState() { return State.CONNECTED; }
    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel dest, int flags) {}
    public static final Creator<NetworkInfo> CREATOR = new Creator<NetworkInfo>() {
        @Override public NetworkInfo createFromParcel(Parcel in) { return new NetworkInfo(); }
        @Override public NetworkInfo[] newArray(int size) { return new NetworkInfo[size]; }
    };
}
