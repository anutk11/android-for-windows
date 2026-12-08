package android.content.pm.verify.domain;

import android.content.pm.PackageManager;
import java.util.Collections;
import java.util.UUID;

/** Clean-room Android 12+ DomainVerificationManager system service. */
public final class DomainVerificationManager {
    public DomainVerificationUserState getDomainVerificationUserState(String packageName)
            throws PackageManager.NameNotFoundException {
        return new DomainVerificationUserState(
            UUID.nameUUIDFromBytes((packageName != null ? packageName : "afw").getBytes()),
            packageName,
            true,
            Collections.emptyMap());
    }
}
