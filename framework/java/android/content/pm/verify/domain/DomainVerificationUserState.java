package android.content.pm.verify.domain;

import android.os.Parcel;
import android.os.Parcelable;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Clean-room Android 12+ DomainVerificationUserState for App Links verification queries. */
public final class DomainVerificationUserState implements Parcelable {
    public static final int DOMAIN_STATE_NONE = 0;
    public static final int DOMAIN_STATE_SELECTED = 1;
    public static final int DOMAIN_STATE_VERIFIED = 2;

    private final UUID mIdentifier;
    private final String mPackageName;
    private final boolean mLinkHandlingAllowed;
    private final Map<String, Integer> mHostToStateMap;

    public DomainVerificationUserState(UUID identifier, String packageName,
                                       boolean linkHandlingAllowed,
                                       Map<String, Integer> hostToStateMap) {
        mIdentifier = identifier != null ? identifier : UUID.randomUUID();
        mPackageName = packageName != null ? packageName : "";
        mLinkHandlingAllowed = linkHandlingAllowed;
        mHostToStateMap = hostToStateMap != null
            ? Collections.unmodifiableMap(new HashMap<>(hostToStateMap))
            : Collections.emptyMap();
    }

    public UUID getIdentifier() { return mIdentifier; }
    public String getPackageName() { return mPackageName; }
    public boolean isLinkHandlingAllowed() { return mLinkHandlingAllowed; }
    public Map<String, Integer> getHostToStateMap() { return mHostToStateMap; }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel dest, int flags) {}
    public static final Creator<DomainVerificationUserState> CREATOR = new Creator<DomainVerificationUserState>() {
        @Override public DomainVerificationUserState createFromParcel(Parcel in) {
            return new DomainVerificationUserState(UUID.randomUUID(), "", true, null);
        }
        @Override public DomainVerificationUserState[] newArray(int size) {
            return new DomainVerificationUserState[size];
        }
    };
}
