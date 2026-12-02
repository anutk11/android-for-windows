package android.net;

public class ConnectivityManager {
    public static final int TYPE_MOBILE = 0;
    public static final int TYPE_WIFI   = 1;

    private final NetworkInfo mActive = new NetworkInfo();

    public NetworkInfo getActiveNetworkInfo() { return mActive; }
    public NetworkInfo getNetworkInfo(int networkType) { return mActive; }
    public boolean isActiveNetworkMetered() { return false; }
}
