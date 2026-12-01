package android.content.res;

import java.util.Locale;

public class Configuration {
    public static final int ORIENTATION_UNDEFINED = 0;
    public static final int ORIENTATION_PORTRAIT = 1;
    public static final int ORIENTATION_LANDSCAPE = 2;

    public static final int UI_MODE_TYPE_MASK = 0x0f;
    public static final int UI_MODE_TYPE_UNDEFINED = 0x00;
    public static final int UI_MODE_TYPE_NORMAL = 0x01;
    public static final int UI_MODE_NIGHT_MASK = 0x30;
    public static final int UI_MODE_NIGHT_UNDEFINED = 0x00;
    public static final int UI_MODE_NIGHT_NO = 0x10;
    public static final int UI_MODE_NIGHT_YES = 0x20;

    public static final int SCREENLAYOUT_SIZE_MASK = 0x0f;
    public static final int SCREENLAYOUT_SIZE_NORMAL = 0x02;
    public static final int SCREENLAYOUT_LAYOUTDIR_LTR = 0x40;

    public int orientation = ORIENTATION_PORTRAIT;
    public float fontScale = 1.0f;
    public int densityDpi = 160;
    public int uiMode = UI_MODE_TYPE_NORMAL | UI_MODE_NIGHT_NO;
    public int screenLayout = SCREENLAYOUT_SIZE_NORMAL | SCREENLAYOUT_LAYOUTDIR_LTR;
    public int screenWidthDp = 420;
    public int screenHeightDp = 740;
    public int smallestScreenWidthDp = 420;
    public int mcc = 0;
    public int mnc = 0;
    public Locale locale = Locale.getDefault();

    public Configuration() {}

    public Configuration(Configuration o) {
        if (o != null) setTo(o);
    }

    public void setTo(Configuration o) {
        if (o == null) return;
        this.orientation = o.orientation;
        this.fontScale = o.fontScale;
        this.densityDpi = o.densityDpi;
        this.uiMode = o.uiMode;
        this.screenLayout = o.screenLayout;
        this.screenWidthDp = o.screenWidthDp;
        this.screenHeightDp = o.screenHeightDp;
        this.smallestScreenWidthDp = o.smallestScreenWidthDp;
        this.mcc = o.mcc;
        this.mnc = o.mnc;
        this.locale = o.locale;
    }

    public void setToDefaults() {
        orientation = ORIENTATION_PORTRAIT;
        fontScale = 1.0f;
        densityDpi = 160;
        uiMode = UI_MODE_TYPE_NORMAL | UI_MODE_NIGHT_NO;
        screenLayout = SCREENLAYOUT_SIZE_NORMAL | SCREENLAYOUT_LAYOUTDIR_LTR;
        locale = Locale.getDefault();
    }

    public int getLayoutDirection() {
        return 0; // View.LAYOUT_DIRECTION_LTR
    }

    public void setLocale(Locale loc) {
        this.locale = loc != null ? loc : Locale.getDefault();
    }
}
