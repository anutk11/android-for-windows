package android.content.pm.verify.domain;

import android.content.pm.PackageManager;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Clean-room Android 12+ DomainVerificationManager system service. */
public final class DomainVerificationManager {
    public DomainVerificationUserState getDomainVerificationUserState(String packageName)
            throws PackageManager.NameNotFoundException {
        Map<String, Integer> map = new HashMap<>();
        com.afw.AfwAxml.ManifestInfo mi = com.afw.AfwLauncher.getManifest();
        if (mi != null && mi.hosts != null) {
            for (String host : mi.hosts) {
                if (host != null && !host.isEmpty()) {
                    map.put(host, DomainVerificationUserState.DOMAIN_STATE_VERIFIED);
                }
            }
        }
        return new DomainVerificationUserState(
            UUID.nameUUIDFromBytes((packageName != null ? packageName : "afw").getBytes()),
            packageName,
            true,
            map);
    }
}
