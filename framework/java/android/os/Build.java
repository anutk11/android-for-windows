package android.os;

public class Build {
    public static final String UNKNOWN = "unknown";
    public static final String ID = "UE1A.230829.036.A1";
    public static final String DISPLAY = "AFW-14";
    public static final String MODEL = "AFW-Windows-x86_64";
    public static final String MANUFACTURER = "AndroidForWindows";
    public static final String BRAND = "AFW";
    public static final String DEVICE = "afw_x86_64";
    public static final String PRODUCT = "afw";
    public static final String HARDWARE = "windows_x86_64";
    public static final String BOARD = "windows";
    public static final String BOOTLOADER = UNKNOWN;
    public static final String HOST = "windows";
    public static final String USER = "antigravity";
    public static final String CPU_ABI = "x86_64";
    public static final String CPU_ABI2 = "";
    public static final String[] SUPPORTED_ABIS = new String[] { "x86_64", "arm64-v8a" };
    public static final String[] SUPPORTED_64_BIT_ABIS = new String[] { "x86_64", "arm64-v8a" };
    public static final String[] SUPPORTED_32_BIT_ABIS = new String[0];
    public static final String FINGERPRINT = "AFW/afw/afw_x86_64:14/AFW/1:userdebug/test-keys";
    public static final String TAGS = "test-keys";
    public static final String TYPE = "userdebug";
    public static final String SERIAL = UNKNOWN;
    public static final String SOC_MANUFACTURER = UNKNOWN;
    public static final String SOC_MODEL = UNKNOWN;
    public static final String ODM_SKU = UNKNOWN;
    public static final String SKU = UNKNOWN;
    public static final long TIME = 1700000000000L;

    public static final boolean IS_DEBUGGABLE = true;
    public static final boolean IS_ENG = false;
    public static final boolean IS_USERDEBUG = true;
    public static final boolean IS_USER = false;
    public static final boolean IS_EMULATOR = false;
    public static final boolean IS_TREBLE_ENABLED = true;
    public static final boolean IS_ARC = false;
    public static final boolean PERMISSIONS_REVIEW_REQUIRED = true;

    public static boolean isDebuggable() { return IS_DEBUGGABLE; }
    public static String getSerial() { return SERIAL; }
    public static String getRadioVersion() { return "AFW-1.0"; }

    public static class VERSION {
        public static final String RELEASE = "14";
        public static final String RELEASE_OR_CODENAME = "14";
        public static final String RELEASE_OR_PREVIEW_DISPLAY = "14";
        public static final int SDK_INT = 34;
        public static final int RESOURCES_SDK_INT = 34;
        public static final int FIRST_SDK_INT = 34;
        public static final int DEVICE_INITIAL_SDK_INT = 34;
        public static final int MIN_SUPPORTED_TARGET_SDK_INT = 23;
        public static final int MEDIA_PERFORMANCE_CLASS = 0;
        public static final String SDK = "34";
        public static final int PREVIEW_SDK_INT = 0;
        public static final String CODENAME = "REL";
        public static final String[] ACTIVE_CODENAMES = new String[0];
        public static final String[] ALL_CODENAMES = new String[0];
        public static final String INCREMENTAL = "1";
        public static final String BASE_OS = "";
        public static final String SECURITY_PATCH = "2024-01-01";
    }

    public static class VERSION_CODES {
        public static final int CUR_DEVELOPMENT = 10000;
        public static final int BASE = 1;
        public static final int BASE_1_1 = 2;
        public static final int CUPCAKE = 3;
        public static final int DONUT = 4;
        public static final int ECLAIR = 5;
        public static final int ECLAIR_0_1 = 6;
        public static final int ECLAIR_MR1 = 7;
        public static final int FROYO = 8;
        public static final int GINGERBREAD = 9;
        public static final int GINGERBREAD_MR1 = 10;
        public static final int HONEYCOMB = 11;
        public static final int HONEYCOMB_MR1 = 12;
        public static final int HONEYCOMB_MR2 = 13;
        public static final int ICE_CREAM_SANDWICH = 14;
        public static final int ICE_CREAM_SANDWICH_MR1 = 15;
        public static final int JELLY_BEAN = 16;
        public static final int JELLY_BEAN_MR1 = 17;
        public static final int JELLY_BEAN_MR2 = 18;
        public static final int KITKAT = 19;
        public static final int KITKAT_WATCH = 20;
        public static final int LOLLIPOP = 21;
        public static final int LOLLIPOP_MR1 = 22;
        public static final int M = 23;
        public static final int N = 24;
        public static final int N_MR1 = 25;
        public static final int O = 26;
        public static final int O_MR1 = 27;
        public static final int P = 28;
        public static final int Q = 29;
        public static final int R = 30;
        public static final int S = 31;
        public static final int S_V2 = 32;
        public static final int TIRAMISU = 33;
        public static final int UPSIDE_DOWN_CAKE = 34;
    }
}
