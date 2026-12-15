package android.hardware.biometrics;

/**
 * Pure-Java android.hardware.biometrics.BiometricManager matching Android API 34.
 * Reports honest desktop capabilities: DEVICE_CREDENTIAL / BIOMETRIC_WEAK supported via host consent,
 * while BIOMETRIC_STRONG-only returns BIOMETRIC_ERROR_NO_HARDWARE (no Android Class 3 hardware sensor).
 */
public class BiometricManager {
    public static final int BIOMETRIC_SUCCESS = 0;
    public static final int BIOMETRIC_ERROR_HW_UNAVAILABLE = 1;
    public static final int BIOMETRIC_ERROR_NONE_ENROLLED = 11;
    public static final int BIOMETRIC_ERROR_NO_HARDWARE = 12;
    public static final int BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED = 15;

    public interface Authenticators {
        int BIOMETRIC_STRONG = 0x000F;
        int BIOMETRIC_WEAK = 0x00FF;
        int DEVICE_CREDENTIAL = 0x8000;
    }

    public static class Strings {
        private final CharSequence mButtonLabel;
        private final CharSequence mPromptMessage;
        private final CharSequence mSettingName;

        Strings(CharSequence buttonLabel, CharSequence promptMessage, CharSequence settingName) {
            mButtonLabel = buttonLabel;
            mPromptMessage = promptMessage;
            mSettingName = settingName;
        }

        public CharSequence getButtonLabel() { return mButtonLabel; }
        public CharSequence getPromptMessage() { return mPromptMessage; }
        public CharSequence getSettingName() { return mSettingName; }
    }

    private static volatile Boolean sHostWindowsHelloOverride = null;

    public BiometricManager() {}

    /** Test/host hook to simulate Windows Hello availability deterministically. */
    public static void setHostWindowsHelloAvailableForTesting(Boolean available) {
        sHostWindowsHelloOverride = available;
    }

    public static boolean isHostWindowsHelloAvailable() {
        Boolean ov = sHostWindowsHelloOverride;
        if (ov != null) return ov.booleanValue();
        String v = System.getenv("AFW_WINDOWS_HELLO_AVAILABLE");
        if ("1".equals(v) || "true".equalsIgnoreCase(v)) return true;
        String allow = System.getenv("AFW_BIOMETRIC_ALLOW");
        return "1".equals(allow) || "true".equalsIgnoreCase(allow);
    }

    @Deprecated
    public int canAuthenticate() {
        return canAuthenticate(Authenticators.BIOMETRIC_WEAK);
    }

    public int canAuthenticate(int authenticators) {
        // Never falsely claim biometric hardware when real Windows Hello is unavailable.
        if (!isHostWindowsHelloAvailable()) {
            return BIOMETRIC_ERROR_NO_HARDWARE;
        }
        if ((authenticators & Authenticators.DEVICE_CREDENTIAL) != 0) {
            return BIOMETRIC_SUCCESS;
        }
        if ((authenticators & Authenticators.BIOMETRIC_WEAK) == Authenticators.BIOMETRIC_WEAK) {
            return BIOMETRIC_SUCCESS;
        }
        return BIOMETRIC_ERROR_NO_HARDWARE;
    }

    public Strings getStrings(int authenticators) {
        return new Strings("Confirm identity", "Confirm using Windows security", "Windows Hello");
    }
}
