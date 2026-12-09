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
    private final Network mActiveNetwork = new Network(100);
    private final NetworkCapabilities mActiveCaps = new NetworkCapabilities();

    public NetworkInfo getActiveNetworkInfo() { return mActive; }
    public NetworkInfo getNetworkInfo(int networkType) { return mActive; }
    public NetworkInfo[] getAllNetworkInfo() { return new NetworkInfo[] { mActive }; }
    public boolean isActiveNetworkMetered() { return false; }

    public Network getActiveNetwork() { return mActiveNetwork; }
    public Network[] getAllNetworks() { return new Network[] { mActiveNetwork }; }
    public NetworkCapabilities getNetworkCapabilities(Network network) { return mActiveCaps; }
    public LinkProperties getLinkProperties(Network network) { return null; }

    private void notifyOnline(final NetworkCallback cb, Handler handler) {
        if (cb == null) return;
        Runnable r = new Runnable() {
            @Override public void run() {
                try {
                    cb.onAvailable(mActiveNetwork);
                    cb.onCapabilitiesChanged(mActiveNetwork, mActiveCaps);
                } catch (Throwable ignored) {}
            }
        };
        if (handler != null) {
            handler.post(r);
        } else {
            r.run();
        }
    }

    public void registerDefaultNetworkCallback(NetworkCallback networkCallback) {
        notifyOnline(networkCallback, null);
    }
    public void registerDefaultNetworkCallback(NetworkCallback networkCallback, Handler handler) {
        notifyOnline(networkCallback, handler);
    }
    public void registerNetworkCallback(NetworkRequest request, NetworkCallback networkCallback) {
        notifyOnline(networkCallback, null);
    }
    public void registerNetworkCallback(NetworkRequest request, NetworkCallback networkCallback, Handler handler) {
        notifyOnline(networkCallback, handler);
    }
    public void requestNetwork(NetworkRequest request, NetworkCallback networkCallback) {
        notifyOnline(networkCallback, null);
    }
    public void requestNetwork(NetworkRequest request, NetworkCallback networkCallback, Handler handler) {
        notifyOnline(networkCallback, handler);
    }
    public void requestNetwork(NetworkRequest request, NetworkCallback networkCallback, int timeoutMs) {
        notifyOnline(networkCallback, null);
    }
    public void unregisterNetworkCallback(NetworkCallback networkCallback) {}
}
