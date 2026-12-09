package android.content.res;

import java.util.Locale;

public final class Configuration {
    public static final int ORIENTATION_PORTRAIT = 1;
    public static final int ORIENTATION_LANDSCAPE = 2;
    public static final int UI_MODE_TYPE_NORMAL = 0x01;
    public static final int UI_MODE_NIGHT_NO = 0x10;
    public static final int UI_MODE_NIGHT_YES = 0x20;
    public int orientation;
    public int densityDpi;
    public int screenWidthDp;
    public int screenHeightDp;
    public int smallestScreenWidthDp;
    public int uiMode;
    public Locale locale;
    public void setToDefaults() { orientation = ORIENTATION_PORTRAIT; densityDpi = 160; }
    public void setTo(Configuration o) {
        if (o == null) return;
        orientation = o.orientation; densityDpi = o.densityDpi;
        screenWidthDp = o.screenWidthDp; screenHeightDp = o.screenHeightDp;
        smallestScreenWidthDp = o.smallestScreenWidthDp; uiMode = o.uiMode;
        locale = o.locale;
    }
    public void setLocale(Locale loc) { locale = loc; }
}
