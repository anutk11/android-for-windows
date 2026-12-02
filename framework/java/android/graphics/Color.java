package android.graphics;

public class Color {
    public static final int BLACK       = 0xFF000000;
    public static final int DKGRAY      = 0xFF444444;
    public static final int GRAY        = 0xFF888888;
    public static final int LTGRAY      = 0xFFCCCCCC;
    public static final int WHITE       = 0xFFFFFFFF;
    public static final int RED         = 0xFFFF0000;
    public static final int GREEN       = 0xFF00FF00;
    public static final int BLUE        = 0xFF0000FF;
    public static final int YELLOW      = 0xFFFFFF00;
    public static final int CYAN        = 0xFF00FFFF;
    public static final int MAGENTA     = 0xFFFF00FF;
    public static final int TRANSPARENT = 0x00000000;

    public static int alpha(int c) { return (c >>> 24) & 0xFF; }
    public static int red(int c)   { return (c >>> 16) & 0xFF; }
    public static int green(int c) { return (c >>> 8) & 0xFF; }
    public static int blue(int c)  { return c & 0xFF; }

    public static int rgb(int r, int g, int b) {
        return 0xFF000000 | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
    }

    public static int argb(int a, int r, int g, int b) {
        return ((a & 0xFF) << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
    }

    public static int parseColor(String s) {
        if (s == null || s.isEmpty()) throw new IllegalArgumentException("Empty color");
        if (s.charAt(0) == '#') {
            long v = Long.parseLong(s.substring(1), 16);
            if (s.length() == 7) v |= 0xFF000000L;
            else if (s.length() == 4) {
                int r = (int)((v >> 8) & 0xF) * 17;
                int g = (int)((v >> 4) & 0xF) * 17;
                int b = (int)(v & 0xF) * 17;
                return rgb(r, g, b);
            }
            return (int) v;
        }
        String l = s.toLowerCase();
        if ("black".equals(l)) return BLACK;
        if ("white".equals(l)) return WHITE;
        if ("red".equals(l)) return RED;
        if ("green".equals(l)) return GREEN;
        if ("blue".equals(l)) return BLUE;
        if ("gray".equals(l) || "grey".equals(l)) return GRAY;
        if ("transparent".equals(l)) return TRANSPARENT;
        throw new IllegalArgumentException("Unknown color: " + s);
    }

    public static void RGBToHSV(int red, int green, int blue, float[] hsv) {
        if (hsv == null || hsv.length < 3) {
            throw new RuntimeException("3 components required for hsv");
        }
        float r = Math.max(0, Math.min(255, red)) / 255.0f;
        float g = Math.max(0, Math.min(255, green)) / 255.0f;
        float b = Math.max(0, Math.min(255, blue)) / 255.0f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float delta = max - min;
        float h = 0f;
        if (delta > 0f) {
            if (max == r) {
                h = 60f * (((g - b) / delta) % 6f);
            } else if (max == g) {
                h = 60f * (((b - r) / delta) + 2f);
            } else {
                h = 60f * (((r - g) / delta) + 4f);
            }
            if (h < 0f) h += 360f;
        }
        float s = (max == 0f) ? 0f : (delta / max);
        hsv[0] = h;
        hsv[1] = s;
        hsv[2] = max;
    }

    public static void colorToHSV(int color, float[] hsv) {
        RGBToHSV((color >>> 16) & 0xFF, (color >>> 8) & 0xFF, color & 0xFF, hsv);
    }

    public static int HSVToColor(float[] hsv) {
        return HSVToColor(0xFF, hsv);
    }

    public static int HSVToColor(int alpha, float[] hsv) {
        if (hsv == null || hsv.length < 3) {
            throw new RuntimeException("3 components required for hsv");
        }
        float h = hsv[0];
        if (Float.isNaN(h) || Float.isInfinite(h)) h = 0f;
        h = ((h % 360f) + 360f) % 360f;
        float s = Float.isNaN(hsv[1]) ? 0f : Math.max(0f, Math.min(1f, hsv[1]));
        float v = Float.isNaN(hsv[2]) ? 0f : Math.max(0f, Math.min(1f, hsv[2]));
        float c = v * s;
        float x = c * (1f - Math.abs(((h / 60f) % 2f) - 1f));
        float m = v - c;
        float r, g, b;
        if (h < 60f) { r = c; g = x; b = 0f; }
        else if (h < 120f) { r = x; g = c; b = 0f; }
        else if (h < 180f) { r = 0f; g = c; b = x; }
        else if (h < 240f) { r = 0f; g = x; b = c; }
        else if (h < 300f) { r = x; g = 0f; b = c; }
        else { r = c; g = 0f; b = x; }
        int ir = Math.round((r + m) * 255f);
        int ig = Math.round((g + m) * 255f);
        int ib = Math.round((b + m) * 255f);
        return argb(Math.max(0, Math.min(255, alpha)),
                    Math.max(0, Math.min(255, ir)),
                    Math.max(0, Math.min(255, ig)),
                    Math.max(0, Math.min(255, ib)));
    }

    public static float luminance(int color) {
        double r = ((color >>> 16) & 0xFF) / 255.0;
        double g = ((color >>> 8) & 0xFF) / 255.0;
        double b = (color & 0xFF) / 255.0;
        r = r < 0.04045 ? r / 12.92 : Math.pow((r + 0.055) / 1.055, 2.4);
        g = g < 0.04045 ? g / 12.92 : Math.pow((g + 0.055) / 1.055, 2.4);
        b = b < 0.04045 ? b / 12.92 : Math.pow((b + 0.055) / 1.055, 2.4);
        return (float) (0.2126 * r + 0.7152 * g + 0.0722 * b);
    }

    public static long pack(int color) {
        return (color & 0xFFFFFFFFL) << 32;
    }

    public static long pack(float red, float green, float blue) {
        return pack(red, green, blue, 1.0f);
    }

    public static long pack(float red, float green, float blue, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255.0f)));
        int r = Math.max(0, Math.min(255, Math.round(red * 255.0f)));
        int g = Math.max(0, Math.min(255, Math.round(green * 255.0f)));
        int b = Math.max(0, Math.min(255, Math.round(blue * 255.0f)));
        return pack(argb(a, r, g, b));
    }

    private static float halfToFloat(int h) {
        int s = (h >>> 15) & 0x1;
        int e = (h >>> 10) & 0x1F;
        int m = h & 0x3FF;
        float val;
        if (e == 0) {
            val = (float) (m * Math.pow(2.0, -24));
        } else if (e == 31) {
            val = (m == 0) ? Float.POSITIVE_INFINITY : Float.NaN;
        } else {
            val = (float) ((1.0 + m / 1024.0) * Math.pow(2.0, e - 15));
        }
        return s != 0 ? -val : val;
    }

    private static float linearToSrgb(float c) {
        if (Float.isNaN(c) || c <= 0f) return 0f;
        if (c >= 1f) return 1f;
        return c <= 0.0031308f ? 12.92f * c : (float) (1.055 * Math.pow(c, 1.0 / 2.4) - 0.055);
    }

    public static int toArgb(long color) {
        int csId = (int) (color & 0x3FL);
        if (csId == 0) {
            return (int) (color >>> 32);
        }
        float r = halfToFloat((int) ((color >>> 48) & 0xFFFFL));
        float g = halfToFloat((int) ((color >>> 32) & 0xFFFFL));
        float b = halfToFloat((int) ((color >>> 16) & 0xFFFFL));
        if (csId == 1 || csId == 3) {
            r = linearToSrgb(r);
            g = linearToSrgb(g);
            b = linearToSrgb(b);
        }
        float a = ((color >>> 6) & 0x3FFL) / 1023.0f;
        int ia = Math.max(0, Math.min(255, Math.round(a * 255.0f)));
        int ir = Float.isNaN(r) ? 0 : Math.max(0, Math.min(255, Math.round(r * 255.0f)));
        int ig = Float.isNaN(g) ? 0 : Math.max(0, Math.min(255, Math.round(g * 255.0f)));
        int ib = Float.isNaN(b) ? 0 : Math.max(0, Math.min(255, Math.round(b * 255.0f)));
        return argb(ia, ir, ig, ib);
    }
}
