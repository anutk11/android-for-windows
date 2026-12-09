package android.graphics;

import android.content.res.AssetManager;
import java.io.File;
import java.io.FileDescriptor;

/**
 * Pure-Java Typeface matching the Android API 34 surface (weight/italic/family, Builder,
 * CustomFallbackBuilder). Glyph rendering is done by the host TTF rasterizer; this class only
 * carries the style information (weight >= 600 renders bold).
 */
public class Typeface {
    public static final int NORMAL = 0;
    public static final int BOLD = 1;
    public static final int ITALIC = 2;
    public static final int BOLD_ITALIC = 3;

    private static final int WEIGHT_NORMAL = 400;
    private static final int WEIGHT_BOLD = 700;

    public static final Typeface DEFAULT = new Typeface("sans-serif", WEIGHT_NORMAL, false);
    public static final Typeface DEFAULT_BOLD = new Typeface("sans-serif", WEIGHT_BOLD, false);
    public static final Typeface SANS_SERIF = new Typeface("sans-serif", WEIGHT_NORMAL, false);
    public static final Typeface SERIF = new Typeface("serif", WEIGHT_NORMAL, false);
    public static final Typeface MONOSPACE = new Typeface("monospace", WEIGHT_NORMAL, false);

    private final String mFamilyName;
    private final int mWeight;
    private final boolean mItalic;

    private Typeface(String familyName, int weight, boolean italic) {
        mFamilyName = familyName;
        mWeight = clampWeight(weight);
        mItalic = italic;
    }

    private static int clampWeight(int weight) {
        return Math.max(1, Math.min(1000, weight));
    }

    private static int weightForStyle(int style) {
        return (style & BOLD) != 0 ? WEIGHT_BOLD : WEIGHT_NORMAL;
    }

    public int getWeight() { return mWeight; }

    public int getStyle() {
        int style = NORMAL;
        if (mWeight >= 600) style |= BOLD;
        if (mItalic) style |= ITALIC;
        return style;
    }

    public final boolean isBold() { return mWeight >= 600; }
    public final boolean isItalic() { return mItalic; }
    public final String getSystemFontFamilyName() { return mFamilyName; }

    /** Maps AOSP family aliases like "sans-serif-medium" / "sans-serif-light" to a weight. */
    private static int weightForFamilyAlias(String familyName, int fallback) {
        if (familyName == null) return fallback;
        String f = familyName.toLowerCase(java.util.Locale.ROOT);
        if (f.endsWith("-thin")) return 100;
        if (f.endsWith("-light")) return 300;
        if (f.endsWith("-medium")) return 500;
        if (f.endsWith("-black")) return 900;
        if (f.endsWith("-condensed-medium")) return 500;
        return fallback;
    }

    public static Typeface create(String familyName, int style) {
        int weight = weightForFamilyAlias(familyName, WEIGHT_NORMAL);
        if ((style & BOLD) != 0) weight = Math.max(weight, WEIGHT_BOLD);
        return new Typeface(familyName != null ? familyName : "sans-serif", weight, (style & ITALIC) != 0);
    }

    public static Typeface create(Typeface family, int style) {
        if (family == null) family = DEFAULT;
        if ((style & ~BOLD_ITALIC) != 0) style = NORMAL;
        // AOSP: BOLD keeps a heavier base weight and adds +300 only for the synthetic bold case.
        int weight = (style & BOLD) != 0 ? Math.max(family.mWeight, WEIGHT_BOLD)
                                          : (family.isBold() && family.mWeight == WEIGHT_BOLD ? WEIGHT_NORMAL : family.mWeight);
        return new Typeface(family.mFamilyName, weight, (style & ITALIC) != 0);
    }

    public static Typeface create(Typeface family, int weight, boolean italic) {
        if (weight < 1 || weight > 1000) {
            throw new IllegalArgumentException("weight must be within [1, 1000], given=" + weight);
        }
        if (family == null) family = DEFAULT;
        return new Typeface(family.mFamilyName, weight, italic);
    }

    public static Typeface defaultFromStyle(int style) {
        switch (style & BOLD_ITALIC) {
            case BOLD: return DEFAULT_BOLD;
            case ITALIC: return new Typeface("sans-serif", WEIGHT_NORMAL, true);
            case BOLD_ITALIC: return new Typeface("sans-serif", WEIGHT_BOLD, true);
            default: return DEFAULT;
        }
    }

    private static byte[] readAllBytes(java.io.InputStream in) {
        if (in == null) return null;
        try (java.io.InputStream src = in;
             java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = src.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void tryRegisterAssetFont(AssetManager mgr, String path) {
        if (mgr == null || path == null || path.isEmpty()) return;
        try {
            byte[] data = readAllBytes(mgr.open(path));
            if (data != null && data.length >= 12) {
                com.afw.AfwHost.gfxRegisterFont(path, data);
            }
        } catch (Throwable ignored) {}
    }

    private static void tryRegisterFileFont(File file) {
        if (file == null || !file.isFile()) return;
        try {
            byte[] data = readAllBytes(new java.io.FileInputStream(file));
            if (data != null && data.length >= 12) {
                com.afw.AfwHost.gfxRegisterFont(file.getName(), data);
                com.afw.AfwHost.gfxRegisterFont(file.getPath(), data);
            }
        } catch (Throwable ignored) {}
    }

    public static Typeface createFromAsset(AssetManager mgr, String path) {
        if (path == null) throw new NullPointerException("path");
        tryRegisterAssetFont(mgr, path);
        return new Typeface(path, WEIGHT_NORMAL, false);
    }

    public static Typeface createFromFile(File file) {
        if (file == null) throw new NullPointerException("file");
        tryRegisterFileFont(file);
        return new Typeface(file.getName(), WEIGHT_NORMAL, false);
    }

    public static Typeface createFromFile(String path) {
        if (path == null) throw new NullPointerException("path");
        return createFromFile(new File(path));
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Typeface)) return false;
        Typeface t = (Typeface) o;
        return mWeight == t.mWeight && mItalic == t.mItalic
            && (mFamilyName == null ? t.mFamilyName == null : mFamilyName.equals(t.mFamilyName));
    }

    @Override
    public int hashCode() {
        int h = mFamilyName != null ? mFamilyName.hashCode() : 0;
        h = 31 * h + mWeight;
        h = 31 * h + (mItalic ? 1 : 0);
        return h;
    }

    public static final class Builder {
        private final String mName;
        private int mWeight = -1;
        private int mItalic = -1;
        private String mFallback;

        public Builder(File path) {
            mName = path != null ? path.getName() : null;
            if (path != null) tryRegisterFileFont(path);
        }
        public Builder(FileDescriptor fd) { mName = "fd"; }
        public Builder(String path) {
            mName = path;
            if (path != null) tryRegisterFileFont(new File(path));
        }
        public Builder(AssetManager assetManager, String path) {
            mName = path;
            if (assetManager != null && path != null) tryRegisterAssetFont(assetManager, path);
        }

        public Builder setWeight(int weight) { mWeight = weight; return this; }
        public Builder setItalic(boolean italic) { mItalic = italic ? 1 : 0; return this; }
        public Builder setTtcIndex(int ttcIndex) { return this; }
        public Builder setFontVariationSettings(String variationSettings) { return this; }
        public Builder setFontVariationSettings(android.graphics.fonts.FontVariationAxis[] axes) { return this; }
        public Builder setFallback(String familyName) { mFallback = familyName; return this; }

        public Typeface build() {
            if (mName == null) {
                return mFallback != null ? create(mFallback, NORMAL) : null;
            }
            int w = mWeight > 0 ? mWeight : WEIGHT_NORMAL;
            return new Typeface(mName, w, mItalic == 1);
        }
    }

    public static final class CustomFallbackBuilder {
        private int mWeight = WEIGHT_NORMAL;
        private boolean mItalic = false;
        private String mSystemFallback = "sans-serif";

        public CustomFallbackBuilder(android.graphics.fonts.FontFamily family) {
            if (family == null) throw new NullPointerException("family");
        }

        public static int getMaxCustomFallbackCount() { return 64; }

        public CustomFallbackBuilder setSystemFallback(String familyName) {
            if (familyName == null) throw new NullPointerException("familyName");
            mSystemFallback = familyName;
            return this;
        }

        public CustomFallbackBuilder setStyle(android.graphics.fonts.FontStyle style) {
            if (style != null) {
                mWeight = style.getWeight();
                mItalic = style.getSlant() == android.graphics.fonts.FontStyle.FONT_SLANT_ITALIC;
            }
            return this;
        }

        public CustomFallbackBuilder addCustomFallback(android.graphics.fonts.FontFamily family) {
            if (family == null) throw new NullPointerException("family");
            return this;
        }

        public Typeface build() {
            return new Typeface(mSystemFallback, mWeight, mItalic);
        }
    }
}
