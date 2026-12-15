package android.net;

import android.os.Parcel;
import android.os.Parcelable;

public final class NetworkCapabilities implements Parcelable {
    public static final int TRANSPORT_CELLULAR = 0;
    public static final int TRANSPORT_WIFI = 1;
    public static final int TRANSPORT_BLUETOOTH = 2;
    public static final int TRANSPORT_ETHERNET = 3;
    public static final int TRANSPORT_VPN = 4;
    public static final int TRANSPORT_WIFI_AWARE = 5;
    public static final int TRANSPORT_LOWPAN = 6;
    public static final int TRANSPORT_USB = 8;

    public static final int NET_CAPABILITY_MMS = 0;
    public static final int NET_CAPABILITY_SUPL = 1;
    public static final int NET_CAPABILITY_DUN = 2;
    public static final int NET_CAPABILITY_FOTA = 3;
    public static final int NET_CAPABILITY_IMS = 4;
    public static final int NET_CAPABILITY_CBS = 5;
    public static final int NET_CAPABILITY_WIFI_P2P = 6;
    public static final int NET_CAPABILITY_IA = 7;
    public static final int NET_CAPABILITY_RCS = 8;
    public static final int NET_CAPABILITY_XCAP = 9;
    public static final int NET_CAPABILITY_EIMS = 10;
    public static final int NET_CAPABILITY_NOT_METERED = 11;
    public static final int NET_CAPABILITY_INTERNET = 12;
    public static final int NET_CAPABILITY_NOT_RESTRICTED = 13;
    public static final int NET_CAPABILITY_TRUSTED = 14;
    public static final int NET_CAPABILITY_NOT_VPN = 15;
    public static final int NET_CAPABILITY_VALIDATED = 16;
    public static final int NET_CAPABILITY_CAPTIVE_PORTAL = 17;
    public static final int NET_CAPABILITY_NOT_ROAMING = 18;
    public static final int NET_CAPABILITY_FOREGROUND = 19;
    public static final int NET_CAPABILITY_NOT_CONGESTED = 20;
    public static final int NET_CAPABILITY_NOT_SUSPENDED = 21;
    public static final int NET_CAPABILITY_TEMPORARILY_NOT_METERED = 25;

    public static final int SIGNAL_STRENGTH_UNSPECIFIED = Integer.MIN_VALUE;

    public NetworkCapabilities() {}
    public NetworkCapabilities(NetworkCapabilities nc) {}

    public boolean hasTransport(int transportType) {
        return transportType == TRANSPORT_WIFI || transportType == TRANSPORT_ETHERNET;
    }

    public boolean hasCapability(int capability) {
        switch (capability) {
            case NET_CAPABILITY_INTERNET:
            case NET_CAPABILITY_VALIDATED:
            case NET_CAPABILITY_NOT_METERED:
            case NET_CAPABILITY_NOT_RESTRICTED:
            case NET_CAPABILITY_TRUSTED:
            case NET_CAPABILITY_NOT_VPN:
            case NET_CAPABILITY_NOT_ROAMING:
            case NET_CAPABILITY_FOREGROUND:
            case NET_CAPABILITY_NOT_CONGESTED:
            case NET_CAPABILITY_NOT_SUSPENDED:
                return true;
            default:
                return false;
        }
    }

    public int[] getCapabilities() {
        return new int[] {
            NET_CAPABILITY_INTERNET, NET_CAPABILITY_VALIDATED,
            NET_CAPABILITY_NOT_METERED, NET_CAPABILITY_NOT_RESTRICTED,
            NET_CAPABILITY_TRUSTED, NET_CAPABILITY_NOT_VPN,
            NET_CAPABILITY_NOT_ROAMING, NET_CAPABILITY_FOREGROUND,
            NET_CAPABILITY_NOT_CONGESTED, NET_CAPABILITY_NOT_SUSPENDED
        };
    }

    public int[] getTransportTypes() {
        return new int[] { TRANSPORT_WIFI };
    }

    public int getLinkDownstreamBandwidthKbps() { return 100000; }
    public int getLinkUpstreamBandwidthKbps() { return 50000; }
    public int getSignalStrength() { return -45; }
    public TransportInfo getTransportInfo() { return null; }
    public NetworkSpecifier getNetworkSpecifier() { return null; }
    public int getOwnerUid() { return -1; }
    public int[] getEnterpriseIds() { return new int[0]; }
    public boolean hasEnterpriseId(int enterpriseId) { return false; }
    public java.util.Set<Integer> getSubscriptionIds() { return java.util.Collections.emptySet(); }

    @Override public boolean equals(Object o) { return o instanceof NetworkCapabilities; }
    @Override public int hashCode() { return 0x414657; }
    @Override public String toString() { return "[ Transports: WIFI Capabilities: INTERNET&NOT_METERED&VALIDATED ]"; }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel dest, int flags) {}

    public static final Creator<NetworkCapabilities> CREATOR = new Creator<NetworkCapabilities>() {
        @Override public NetworkCapabilities createFromParcel(Parcel in) { return new NetworkCapabilities(); }
        @Override public NetworkCapabilities[] newArray(int size) { return new NetworkCapabilities[size]; }
    };
}
