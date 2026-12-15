package android.net;

import android.os.Parcel;
import android.os.Parcelable;
import java.io.FileDescriptor;
import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URL;
import java.net.URLConnection;
import java.net.UnknownHostException;
import javax.net.SocketFactory;

public class Network implements Parcelable {
    private final int mNetId;

    public Network(int netId) {
        mNetId = netId;
    }

    public Network(Network that) {
        mNetId = (that != null) ? that.mNetId : 100;
    }

    public int getNetId() { return mNetId; }
    public long getNetworkHandle() { return (((long) mNetId) << 32) | 0xFACEL; }

    public static Network fromNetworkHandle(long networkHandle) {
        return new Network((int) (networkHandle >> 32));
    }

    public InetAddress[] getAllByName(String host) throws UnknownHostException {
        return InetAddress.getAllByName(host);
    }

    public InetAddress getByName(String host) throws UnknownHostException {
        return InetAddress.getByName(host);
    }

    public SocketFactory getSocketFactory() {
        return SocketFactory.getDefault();
    }

    public URLConnection openConnection(URL url) throws IOException {
        return url.openConnection();
    }

    public URLConnection openConnection(URL url, Proxy proxy) throws IOException {
        return url.openConnection(proxy);
    }

    public void bindSocket(DatagramSocket socket) throws IOException {}
    public void bindSocket(Socket socket) throws IOException {}
    public void bindSocket(FileDescriptor fd) throws IOException {}

    @Override public boolean equals(Object o) {
        return (o instanceof Network) && ((Network) o).mNetId == mNetId;
    }
    @Override public int hashCode() { return mNetId * 11; }
    @Override public String toString() { return Integer.toString(mNetId); }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel dest, int flags) {
        if (dest != null) dest.writeInt(mNetId);
    }

    public static final Creator<Network> CREATOR = new Creator<Network>() {
        @Override public Network createFromParcel(Parcel in) {
            return new Network(in != null ? in.readInt() : 100);
        }
        @Override public Network[] newArray(int size) { return new Network[size]; }
    };
}
