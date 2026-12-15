package android.net;

import android.os.Parcel;
import android.os.Parcelable;

public class NetworkInfo implements Parcelable {
    public enum State { CONNECTING, CONNECTED, SUSPENDED, DISCONNECTING, DISCONNECTED, UNKNOWN }

    public enum DetailedState {
        IDLE,
        SCANNING,
        CONNECTING,
        AUTHENTICATING,
        OBTAINING_IPADDR,
        CONNECTED,
        SUSPENDED,
        DISCONNECTING,
        DISCONNECTED,
        FAILED,
        BLOCKED,
        VERIFYING_POOR_LINK,
        CAPTIVE_PORTAL_CHECK
    }

    private final int mNetworkType;
    private final int mSubtype;
    private final String mTypeName;
    private final String mSubtypeName;
    private State mState = State.CONNECTED;
    private DetailedState mDetailedState = DetailedState.CONNECTED;
    private String mReason;
    private String mExtraInfo;
    private boolean mIsAvailable = true;
    private boolean mIsFailover = false;
    private boolean mIsRoaming = false;

    public NetworkInfo() {
        this(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
    }

    public NetworkInfo(int type, int subtype, String typeName, String subtypeName) {
        mNetworkType = type;
        mSubtype = subtype;
        mTypeName = typeName != null ? typeName : "WIFI";
        mSubtypeName = subtypeName != null ? subtypeName : "";
    }

    public boolean isConnected() { return mState == State.CONNECTED; }
    public boolean isConnectedOrConnecting() { return mState == State.CONNECTED || mState == State.CONNECTING; }
    public boolean isAvailable() { return mIsAvailable; }
    public boolean isFailover() { return mIsFailover; }
    public boolean isRoaming() { return mIsRoaming; }
    public int getType() { return mNetworkType; }
    public int getSubtype() { return mSubtype; }
    public String getTypeName() { return mTypeName; }
    public String getSubtypeName() { return mSubtypeName; }
    public State getState() { return mState; }
    public DetailedState getDetailedState() { return mDetailedState; }
    public String getReason() { return mReason; }
    public String getExtraInfo() { return mExtraInfo; }

    public void setDetailedState(DetailedState detailedState, String reason, String extraInfo) {
        mDetailedState = detailedState != null ? detailedState : DetailedState.IDLE;
        mReason = reason;
        mExtraInfo = extraInfo;
        if (detailedState == DetailedState.CONNECTED) {
            mState = State.CONNECTED;
            mIsAvailable = true;
        } else if (detailedState == DetailedState.CONNECTING || detailedState == DetailedState.AUTHENTICATING
                || detailedState == DetailedState.OBTAINING_IPADDR || detailedState == DetailedState.SCANNING) {
            mState = State.CONNECTING;
        } else if (detailedState == DetailedState.SUSPENDED) {
            mState = State.SUSPENDED;
        } else if (detailedState == DetailedState.DISCONNECTING) {
            mState = State.DISCONNECTING;
        } else if (detailedState == DetailedState.DISCONNECTED || detailedState == DetailedState.FAILED
                || detailedState == DetailedState.BLOCKED || detailedState == DetailedState.IDLE) {
            mState = State.DISCONNECTED;
            mIsAvailable = false;
        } else {
            mState = State.UNKNOWN;
        }
    }

    @Override
    public String toString() {
        return "[type: " + mTypeName + "[" + mSubtypeName + "], state: " + mState + "/" + mDetailedState
                + ", available: " + mIsAvailable + ", roaming: " + mIsRoaming + "]";
    }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel dest, int flags) {
        if (dest != null) {
            dest.writeInt(mNetworkType);
            dest.writeInt(mSubtype);
            dest.writeString(mTypeName);
            dest.writeString(mSubtypeName);
        }
    }

    public static final Creator<NetworkInfo> CREATOR = new Creator<NetworkInfo>() {
        @Override public NetworkInfo createFromParcel(Parcel in) {
            if (in == null) return new NetworkInfo();
            return new NetworkInfo(in.readInt(), in.readInt(), in.readString(), in.readString());
        }
        @Override public NetworkInfo[] newArray(int size) { return new NetworkInfo[size]; }
    };
}
