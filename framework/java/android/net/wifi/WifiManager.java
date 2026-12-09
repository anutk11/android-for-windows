package android.net.wifi;

public class WifiManager {
    public static final int WIFI_STATE_DISABLED = 1;
    public static final int WIFI_STATE_ENABLED  = 3;

    public class WifiLock {
        private boolean mHeld;
        public void acquire() { mHeld = true; }
        public void release() { mHeld = false; }
        public boolean isHeld() { return mHeld; }
        public void setReferenceCounted(boolean refCounted) {}
    }

    private final WifiInfo mInfo = new WifiInfo();

    public boolean isWifiEnabled() { return true; }
    public boolean setWifiEnabled(boolean enabled) { return true; }
    public int getWifiState() { return WIFI_STATE_ENABLED; }
    public WifiInfo getConnectionInfo() { return mInfo; }
    public WifiLock createWifiLock(int lockType, String tag) { return new WifiLock(); }
    public WifiLock createWifiLock(String tag) { return new WifiLock(); }
}
