package android.telephony;

public class TelephonyManager {
    public static final int NETWORK_TYPE_UNKNOWN = 0;
    public static final int NETWORK_TYPE_LTE = 13;
    public static final int NETWORK_TYPE_NR = 20;
    public static final int PHONE_TYPE_NONE = 0;
    public static final int PHONE_TYPE_GSM = 1;
    public static final int SIM_STATE_ABSENT = 1;
    public static final int SIM_STATE_READY = 5;
    public static final int CALL_STATE_IDLE = 0;

    public int getPhoneType() { return PHONE_TYPE_NONE; }
    public int getSimState() { return SIM_STATE_ABSENT; }
    public int getCallState() { return CALL_STATE_IDLE; }
    public int getNetworkType() { return NETWORK_TYPE_LTE; }
    public int getDataNetworkType() { return NETWORK_TYPE_LTE; }
    public String getNetworkOperatorName() { return "Windows"; }
    public String getNetworkCountryIso() { return "il"; }
    public String getSimCountryIso() { return "il"; }
    public String getNetworkOperator() { return "42501"; }
    public String getSimOperator() { return ""; }
    public boolean isNetworkRoaming() { return false; }
    public boolean isDataEnabled() { return true; }
}
