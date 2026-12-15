package android.net;

import android.app.PendingIntent;
import android.os.Handler;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * AOSP API 34-conformant android.net.ConnectivityManager for AFW.
 * Reports an active, unmetered, validated Wi-Fi/host network backed by Winsock2.
 */
public class ConnectivityManager {
    public static final String CONNECTIVITY_ACTION = "android.net.conn.CONNECTIVITY_CHANGE";
    public static final String ACTION_BACKGROUND_DATA_SETTING_CHANGED = "android.net.conn.BACKGROUND_DATA_SETTING_CHANGED";
    public static final String ACTION_CAPTIVE_PORTAL_SIGN_IN = "android.net.conn.CAPTIVE_PORTAL";
    public static final String ACTION_RESTRICT_BACKGROUND_CHANGED = "android.net.conn.RESTRICT_BACKGROUND_CHANGED";

    public static final String EXTRA_CAPTIVE_PORTAL = "android.net.extra.CAPTIVE_PORTAL";
    public static final String EXTRA_CAPTIVE_PORTAL_URL = "android.net.extra.CAPTIVE_PORTAL_URL";
    public static final String EXTRA_EXTRA_INFO = "extraInfo";
    public static final String EXTRA_IS_FAILOVER = "isFailover";
    public static final String EXTRA_NETWORK = "android.net.extra.NETWORK";
    public static final String EXTRA_NETWORK_INFO = "networkInfo";
    public static final String EXTRA_NETWORK_REQUEST = "android.net.extra.NETWORK_REQUEST";
    public static final String EXTRA_NETWORK_TYPE = "networkType";
    public static final String EXTRA_NO_CONNECTIVITY = "noConnectivity";
    public static final String EXTRA_OTHER_NETWORK_INFO = "otherNetwork";
    public static final String EXTRA_REASON = "reason";

    public static final int DEFAULT_NETWORK_PREFERENCE = 1;
    public static final int TYPE_MOBILE = 0;
    public static final int TYPE_WIFI = 1;
    public static final int TYPE_MOBILE_MMS = 2;
    public static final int TYPE_MOBILE_SUPL = 3;
    public static final int TYPE_MOBILE_DUN = 4;
    public static final int TYPE_MOBILE_HIPRI = 5;
    public static final int TYPE_WIMAX = 6;
    public static final int TYPE_BLUETOOTH = 7;
    public static final int TYPE_DUMMY = 8;
    public static final int TYPE_ETHERNET = 9;
    public static final int TYPE_VPN = 17;

    public static final int RESTRICT_BACKGROUND_STATUS_DISABLED = 1;
    public static final int RESTRICT_BACKGROUND_STATUS_WHITELISTED = 2;
    public static final int RESTRICT_BACKGROUND_STATUS_ENABLED = 3;

    public static final int MULTIPATH_PREFERENCE_HANDOVER = 1;
    public static final int MULTIPATH_PREFERENCE_RELIABILITY = 2;
    public static final int MULTIPATH_PREFERENCE_PERFORMANCE = 4;

    public interface OnNetworkActiveListener {
        void onNetworkActive();
    }

    public static class NetworkCallback {
        public static final int FLAG_INCLUDE_LOCATION_INFO = 1;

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

    private static volatile Network sProcessBoundNetwork = null;

    private final NetworkInfo mActive = new NetworkInfo(TYPE_WIFI, 0, "WIFI", "");
    private final Network mActiveNetwork = new Network(100);
    private final NetworkCapabilities mActiveCaps = new NetworkCapabilities();
    private final List<OnNetworkActiveListener> mActiveListeners = new CopyOnWriteArrayList<>();
    private int mNetworkPreference = DEFAULT_NETWORK_PREFERENCE;

    public NetworkInfo getActiveNetworkInfo() { return mActive; }

    public NetworkInfo getNetworkInfo(int networkType) {
        if (networkType == TYPE_WIFI || networkType == TYPE_ETHERNET) return mActive;
        NetworkInfo other = new NetworkInfo(networkType, 0, typeName(networkType), "");
        other.setDetailedState(NetworkInfo.DetailedState.DISCONNECTED, null, null);
        return other;
    }

    public NetworkInfo getNetworkInfo(Network network) {
        if (network == null) return null;
        return mActive;
    }

    private static String typeName(int type) {
        switch (type) {
            case TYPE_MOBILE: return "MOBILE";
            case TYPE_WIFI: return "WIFI";
            case TYPE_ETHERNET: return "ETHERNET";
            case TYPE_BLUETOOTH: return "BLUETOOTH";
            case TYPE_VPN: return "VPN";
            default: return "UNKNOWN";
        }
    }

    public NetworkInfo[] getAllNetworkInfo() { return new NetworkInfo[] { mActive }; }
    public boolean isActiveNetworkMetered() { return false; }
    public int getRestrictBackgroundStatus() { return RESTRICT_BACKGROUND_STATUS_DISABLED; }
    public boolean getBackgroundDataSetting() { return true; }
    public boolean isDefaultNetworkActive() { return true; }
    public int getNetworkPreference() { return mNetworkPreference; }
    public void setNetworkPreference(int preference) { mNetworkPreference = preference; }
    public int getMultipathPreference(Network network) { return 0; }
    public byte[] getNetworkWatchlistConfigHash() { return null; }
    public ProxyInfo getDefaultProxy() { return null; }

    public int getConnectionOwnerUid(int protocol, InetSocketAddress local, InetSocketAddress remote) {
        return -1;
    }

    public static boolean isNetworkTypeValid(int networkType) {
        return networkType >= 0 && networkType <= TYPE_VPN;
    }

    public boolean bindProcessToNetwork(Network network) {
        sProcessBoundNetwork = network;
        return true;
    }

    public Network getBoundNetworkForProcess() {
        return sProcessBoundNetwork;
    }

    public static boolean setProcessDefaultNetwork(Network network) {
        sProcessBoundNetwork = network;
        return true;
    }

    public static Network getProcessDefaultNetwork() {
        return sProcessBoundNetwork;
    }

    public Network getActiveNetwork() { return mActiveNetwork; }
    public Network[] getAllNetworks() { return new Network[] { mActiveNetwork }; }
    public NetworkCapabilities getNetworkCapabilities(Network network) {
        return network != null ? mActiveCaps : null;
    }
    public LinkProperties getLinkProperties(Network network) { return null; }

    public void addDefaultNetworkActiveListener(OnNetworkActiveListener l) {
        if (l != null && !mActiveListeners.contains(l)) {
            mActiveListeners.add(l);
        }
    }

    public void removeDefaultNetworkActiveListener(OnNetworkActiveListener l) {
        if (l != null) mActiveListeners.remove(l);
    }

    public void reportBadNetwork(Network network) {}
    public void reportNetworkConnectivity(Network network, boolean hasConnectivity) {}
    public boolean requestBandwidthUpdate(Network network) { return true; }

    public SocketKeepalive createSocketKeepalive(Network network, IpSecManager.UdpEncapsulationSocket socket,
            InetAddress source, InetAddress destination, Executor executor, SocketKeepalive.Callback callback) {
        return null;
    }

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
    public void registerNetworkCallback(NetworkRequest request, PendingIntent operation) {}
    public void registerBestMatchingNetworkCallback(NetworkRequest request, NetworkCallback networkCallback, Handler handler) {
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
    public void requestNetwork(NetworkRequest request, NetworkCallback networkCallback, Handler handler, int timeoutMs) {
        notifyOnline(networkCallback, handler);
    }
    public void requestNetwork(NetworkRequest request, PendingIntent operation) {}
    public void reserveNetwork(NetworkRequest request, Handler handler, NetworkCallback networkCallback) {
        notifyOnline(networkCallback, handler);
    }
    public void releaseNetworkRequest(PendingIntent operation) {}
    public void unregisterNetworkCallback(NetworkCallback networkCallback) {}
    public void unregisterNetworkCallback(PendingIntent operation) {}
}
