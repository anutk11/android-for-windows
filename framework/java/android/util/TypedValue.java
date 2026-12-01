package android.util;

public class TypedValue {
    public static final int TYPE_NULL = 0x00;
    public static final int TYPE_REFERENCE = 0x01;
    public static final int TYPE_ATTRIBUTE = 0x02;
    public static final int TYPE_STRING = 0x03;
    public static final int TYPE_FLOAT = 0x04;
    public static final int TYPE_DIMENSION = 0x05;
    public static final int TYPE_FRACTION = 0x06;
    public static final int TYPE_FIRST_INT = 0x10;
    public static final int TYPE_INT_DEC = 0x10;
    public static final int TYPE_INT_HEX = 0x11;
    public static final int TYPE_INT_BOOLEAN = 0x12;
    public static final int TYPE_FIRST_COLOR_INT = 0x1c;
    public static final int TYPE_INT_COLOR_ARGB8 = 0x1c;
    public static final int TYPE_INT_COLOR_RGB8 = 0x1d;
    public static final int TYPE_INT_COLOR_ARGB4 = 0x1e;
    public static final int TYPE_INT_COLOR_RGB4 = 0x1f;
    public static final int TYPE_LAST_COLOR_INT = 0x1f;
    public static final int TYPE_LAST_INT = 0x1f;

    public static final int COMPLEX_UNIT_PX = 0;
    public static final int COMPLEX_UNIT_DIP = 1;
    public static final int COMPLEX_UNIT_SP = 2;
    public static final int COMPLEX_UNIT_PT = 3;
    public static final int COMPLEX_UNIT_IN = 4;
    public static final int COMPLEX_UNIT_MM = 5;

    public static final int DENSITY_DEFAULT = 0;
    public static final int DENSITY_NONE = 0xffff;

    public int type;
    public int data;
    public CharSequence string;
    public int resourceId;
    public int assetCookie;
    public int changingConfigurations = -1;
    public int density;

    public final float getFloat() { return Float.intBitsToFloat(data); }

    public CharSequence coerceToString() {
        if (type == TYPE_STRING) return string;
        if (type == TYPE_NULL) return null;
        return Integer.toString(data);
    }

    public static float applyDimension(int unit, float value, DisplayMetrics metrics) {
        if (metrics == null) return value;
        switch (unit) {
            case COMPLEX_UNIT_PX:  return value;
            case COMPLEX_UNIT_DIP: return value * metrics.density;
            case COMPLEX_UNIT_SP:  return value * metrics.scaledDensity;
            case COMPLEX_UNIT_PT:  return value * metrics.xdpi * (1.0f / 72f);
            case COMPLEX_UNIT_IN:  return value * metrics.xdpi;
            case COMPLEX_UNIT_MM:  return value * metrics.xdpi * (1.0f / 25.4f);
            default: return value;
        }
    }

    public static float complexToDimension(int data, DisplayMetrics metrics) {
        return applyDimension(data & 0xf, (float) (data >> 8), metrics);
    }

    public static int complexToDimensionPixelSize(int data, DisplayMetrics metrics) {
        float v = complexToDimension(data, metrics);
        int r = (int) (v >= 0 ? v + 0.5f : v - 0.5f);
        if (r != 0) return r;
        if (v == 0) return 0;
        return v > 0 ? 1 : -1;
    }
}
