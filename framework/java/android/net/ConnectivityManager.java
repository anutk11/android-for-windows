package android.net;

import android.os.Handler;

public class ConnectivityManager {
    public static final int TYPE_MOBILE = 0;
    public static final int TYPE_WIFI   = 1;

    public static class NetworkCallback {
        public NetworkCallback() {}
        public NetworkCallback(int flags) {}
        public void onAvailable(Network network) {}
        public void onLosing(Network network, int maxMsToLive) {}
        public void onLost(Network network) {}
        public void onUnavailable() {}
        public void onCapabilitiesChanged(Network network, NetworkCapabilities networkCapabilities) {}
        public void onLinkPropertiesChanged(Network network, LinkProperties linkProperties) {}
        public void onBlockedStatusChanged(Network network, boolean blocked) {}
    }

    private final NetworkInfo mActive = new NetworkInfo();

    public NetworkInfo getActiveNetworkInfo() { return mActive; }
    public NetworkInfo getNetworkInfo(int networkType) { return mActive; }
    public NetworkInfo[] getAllNetworkInfo() { return new NetworkInfo[] { mActive }; }
    public boolean isActiveNetworkMetered() { return false; }

    public Network getActiveNetwork() { return null; }
    public Network[] getAllNetworks() { return new Network[0]; }
    public NetworkCapabilities getNetworkCapabilities(Network network) { return null; }
    public LinkProperties getLinkProperties(Network network) { return null; }

    public void registerDefaultNetworkCallback(NetworkCallback networkCallback) {}
    public void registerDefaultNetworkCallback(NetworkCallback networkCallback, Handler handler) {}
    public void registerNetworkCallback(NetworkRequest request, NetworkCallback networkCallback) {}
    public void registerNetworkCallback(NetworkRequest request, NetworkCallback networkCallback, Handler handler) {}
    public void requestNetwork(NetworkRequest request, NetworkCallback networkCallback) {}
    public void requestNetwork(NetworkRequest request, NetworkCallback networkCallback, Handler handler) {}
    public void requestNetwork(NetworkRequest request, NetworkCallback networkCallback, int timeoutMs) {}
    public void unregisterNetworkCallback(NetworkCallback networkCallback) {}
}
