package android.os;

import java.util.Collections;
import java.util.List;

public class UserManager {
    public static final String DISALLOW_INSTALL_APPS = "no_install_apps";
    public static final String DISALLOW_INSTALL_UNKNOWN_SOURCES = "no_install_unknown_sources";
    public static final String DISALLOW_UNINSTALL_APPS = "no_uninstall_apps";
    public static final String DISALLOW_CONFIG_LOCATION = "no_config_location";
    public static final String DISALLOW_MODIFY_ACCOUNTS = "no_modify_accounts";
    public static final String DISALLOW_SHARE_LOCATION = "no_share_location";

    public boolean isUserUnlocked() { return true; }
    public boolean isUserUnlocked(UserHandle user) { return true; }
    public boolean isUserRunning(UserHandle user) { return true; }
    public boolean isUserRunningOrStopping(UserHandle user) { return true; }
    public boolean isSystemUser() { return true; }
    public boolean isManagedProfile() { return false; }
    public boolean isProfile() { return false; }
    public boolean isDemoUser() { return false; }
    public boolean isAdminUser() { return true; }
    public String getUserName() { return "AFW User"; }
    public int getUserCount() { return 1; }
    public Bundle getUserRestrictions() { return new Bundle(); }
    public Bundle getUserRestrictions(UserHandle userHandle) { return new Bundle(); }
    public boolean hasUserRestriction(String restrictionKey) { return false; }
    public boolean hasUserRestriction(String restrictionKey, UserHandle userHandle) { return false; }
    public Bundle getApplicationRestrictions(String packageName) { return new Bundle(); }
    public long getSerialNumberForUser(UserHandle user) { return 0L; }
    public UserHandle getUserForSerialNumber(long serialNumber) { return Process.myUserHandle(); }
    public List<UserHandle> getUserProfiles() {
        UserHandle h = Process.myUserHandle();
        return h != null ? Collections.singletonList(h) : Collections.emptyList();
    }
    public static boolean isHeadlessSystemUserMode() { return false; }
    public static boolean supportsMultipleUsers() { return false; }
}
