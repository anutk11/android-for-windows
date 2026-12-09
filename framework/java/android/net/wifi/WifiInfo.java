package android.net.wifi;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;

public class WifiInfo {
    public String getSSID() { return "\"Windows-Network\""; }
    public String getBSSID() { return "02:00:00:00:00:00"; }
    public String getMacAddress() { return "02:00:00:00:00:00"; }
    public int getLinkSpeed() { return 1000; }
    public int getFrequency() { return 5180; }
    public int getRssi() { return -45; }
    public int getNetworkId() { return 1; }
    public boolean getHiddenSSID() { return false; }

    public int getIpAddress() {
        try {
            Enumeration<NetworkInterface> nics = NetworkInterface.getNetworkInterfaces();
            while (nics != null && nics.hasMoreElements()) {
                NetworkInterface nic = nics.nextElement();
                if (!nic.isUp() || nic.isLoopback()) continue;
                Enumeration<InetAddress> addrs = nic.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        byte[] b = addr.getAddress();
                        return (b[0] & 0xFF)
                             | ((b[1] & 0xFF) << 8)
                             | ((b[2] & 0xFF) << 16)
                             | ((b[3] & 0xFF) << 24);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return 0x0100007F; // 127.0.0.1 fallback
    }
}
