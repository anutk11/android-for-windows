package android.net.wifi;

public class WifiManager {
    public static final int WIFI_STATE_DISABLED = 1;
    public static final int WIFI_STATE_ENABLED  = 3;

    public static class WifiInfo {
        public String getSSID() { return "\"Windows-Network\""; }
        public String getBSSID() { return "02:00:00:00:00:00"; }
        public int getIpAddress() { return 0x0100007F; }
        public int getLinkSpeed() { return 1000; }
        public int getRssi() { return -45; }
        public int getNetworkId() { return 1; }
    }

    public class WifiLock {
        private boolean mHeld;
        public void acquire() { mHeld = true; }
        public void release() { mHeld = false; }
        public boolean isHeld() { return mHeld; }
        public void setReferenceCounted(boolean refCounted) {}
    }

    private final WifiInfo mInfo = new WifiInfo();

    public boolean isWifiEnabled() { return true; }
    public int getWifiState() { return WIFI_STATE_ENABLED; }
    public WifiInfo getConnectionInfo() { return mInfo; }
    public WifiLock createWifiLock(int lockType, String tag) { return new WifiLock(); }
    public WifiLock createWifiLock(String tag) { return new WifiLock(); }
}
