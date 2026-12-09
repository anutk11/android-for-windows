package android.content.pm.verify.domain;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Clean-room Android 12+ DomainVerificationUserState for App Links verification queries. */
public final class DomainVerificationUserState {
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
}
