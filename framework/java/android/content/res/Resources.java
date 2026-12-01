package android.content.res;

import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

public class Resources {
    private static Resources sSystem;

    private final AssetManager mAssets;
    private final DisplayMetrics mMetrics;
    private final Configuration mConfig = new Configuration();
    private final Map<Integer, String> mStrings;
    private final Map<Integer, Integer> mInts;
    private final Map<Integer, String> mNames;
    private final Map<Integer, Integer> mTypes;

    public static class NotFoundException extends RuntimeException {
        public NotFoundException() {}
        public NotFoundException(String name) { super(name); }
        public NotFoundException(String name, Exception cause) { super(name, cause); }
    }

    public final class Theme {
        private int mStyleResId;

        public Theme() {}
        public Theme(Resources ignored) {}

        public void applyStyle(int resId, boolean force) {
            if (force || mStyleResId == 0) mStyleResId = resId;
        }

        public void setTo(Theme other) {
            if (other != null) mStyleResId = other.mStyleResId;
        }

        public TypedArray obtainStyledAttributes(int[] attrs) {
            return new TypedArray(Resources.this, null, attrs);
        }

        public TypedArray obtainStyledAttributes(int resid, int[] attrs) throws NotFoundException {
            return new TypedArray(Resources.this, null, attrs);
        }

        public TypedArray obtainStyledAttributes(AttributeSet set, int[] attrs, int defStyleAttr, int defStyleRes) {
            return new TypedArray(Resources.this, set, attrs);
        }

        public boolean resolveAttribute(int resid, TypedValue outValue, boolean resolveRefs) {
            if (outValue == null || resid == 0) return false;
            String name = mNames.get(resid);
            // Return false for motionEasing* / motionDuration* so Material 3 uses built-in defaults
            if (name != null && (name.startsWith("motionEasing") || name.startsWith("motionDuration"))) {
                outValue.type = TypedValue.TYPE_NULL;
                outValue.data = 0;
                outValue.resourceId = 0;
                outValue.string = null;
                return false;
            }
            if (resid == 0x01010056 || "windowNoTitle".equals(name)
                    || "isLightTheme".equals(name) || "isMaterialTheme".equals(name) || "isMaterial3Theme".equals(name)) {
                outValue.type = TypedValue.TYPE_INT_BOOLEAN;
                outValue.data = 1;
                outValue.resourceId = resid;
                outValue.string = null;
                return true;
            }
            if ("windowActionBar".equals(name)) {
                outValue.type = TypedValue.TYPE_INT_BOOLEAN;
                outValue.data = 0;
                outValue.resourceId = resid;
                outValue.string = null;
                return true;
            }
            if (resid == 0x010102eb || "actionBarSize".equals(name)) {
                outValue.type = TypedValue.TYPE_DIMENSION;
                outValue.data = (56 << TypedValue.COMPLEX_MANTISSA_SHIFT) | TypedValue.COMPLEX_UNIT_DIP;
                outValue.resourceId = resid;
                outValue.string = null;
                return true;
            }
            boolean isColorAttr = (resid == 0x01010030 || resid == 0x01010031 || resid == 0x01010036
                || resid == 0x01010038 || resid == 0x01010039 || resid == 0x01010054
                || resid == 0x01010429 || resid == 0x0101042a || resid == 0x0101042c
                || resid == 0x01010433 || resid == 0x01010434 || resid == 0x01010435)
                || (name != null && (name.startsWith("color") || name.startsWith("textColor")
                    || name.endsWith("Color") || name.endsWith("Background")));
            if (isColorAttr) {
                outValue.type = TypedValue.TYPE_INT_COLOR_ARGB8;
                outValue.data = (name != null && (name.contains("Surface") || name.contains("Background")))
                    ? 0xFF1E1E24 : 0xFF6200EE;
                outValue.resourceId = resid;
                outValue.string = null;
                return true;
            }
            outValue.type = TypedValue.TYPE_NULL;
            outValue.data = 0;
            outValue.resourceId = 0;
            outValue.string = null;
            return false;
        }

        public Resources getResources() { return Resources.this; }
        public void rebase() {}
        public Drawable getDrawable(int id) { return Resources.this.getDrawable(id, this); }
    }

    public Resources(AssetManager assets, DisplayMetrics metrics, Map<Integer, String> strings) {
        this(assets, metrics, strings, null, null, null);
    }

    public Resources(AssetManager assets, DisplayMetrics metrics, Map<Integer, String> strings, Map<Integer, Integer> ints) {
        this(assets, metrics, strings, ints, null, null);
    }

    public Resources(AssetManager assets, DisplayMetrics metrics, Map<Integer, String> strings,
                     Map<Integer, Integer> ints, Map<Integer, String> names) {
        this(assets, metrics, strings, ints, names, null);
    }

    public Resources(AssetManager assets, DisplayMetrics metrics, Map<Integer, String> strings,
                     Map<Integer, Integer> ints, Map<Integer, String> names, Map<Integer, Integer> types) {
        mAssets = assets;
        mMetrics = (metrics != null) ? metrics : new DisplayMetrics();
        mStrings = (strings != null) ? strings : new HashMap<>();
        mInts = (ints != null) ? ints : new HashMap<>();
        mNames = (names != null) ? names : new HashMap<>();
        mTypes = (types != null) ? types : new HashMap<>();
        mConfig.setToDefaults();
        mConfig.orientation = Configuration.ORIENTATION_PORTRAIT;
        mConfig.densityDpi = 160;
        mConfig.screenWidthDp = 420;
        mConfig.screenHeightDp = 740;
        mConfig.smallestScreenWidthDp = 420;
        mConfig.uiMode = Configuration.UI_MODE_TYPE_NORMAL | Configuration.UI_MODE_NIGHT_NO;
        mConfig.setLocale(java.util.Locale.US);
        if (sSystem == null) sSystem = this;
    }

    public Resources(AssetManager assets, DisplayMetrics metrics, Configuration config) {
        this(assets, metrics, null, null, null, null);
        if (config != null) mConfig.setTo(config);
    }

    public static Resources getSystem() {
        if (sSystem == null) {
            sSystem = new Resources(new AssetManager(null), new DisplayMetrics(), null, null, null, null);
        }
        return sSystem;
    }

    public final Theme newTheme() { return new Theme(); }

    public DisplayMetrics getDisplayMetrics() { return mMetrics; }
    public Configuration getConfiguration() { return mConfig; }
    public AssetManager getAssets() { return mAssets; }
    public void updateConfiguration(Configuration config, DisplayMetrics metrics) {
        if (config != null) mConfig.setTo(config);
    }

    public CharSequence getText(int id) { return getString(id); }
    public CharSequence getText(int id, CharSequence def) {
        String s = mStrings.get(id);
        return s != null ? s : def;
    }

    public String getString(int id) {
        String s = mStrings.get(id);
        return s != null ? s : ("@0x" + Integer.toHexString(id));
    }

    public String getString(int id, Object... formatArgs) {
        String s = getString(id);
        try { return String.format(s, formatArgs); } catch (Throwable t) { return s; }
    }

    public CharSequence getQuantityText(int id, int quantity) { return getString(id); }
    public String getQuantityString(int id, int quantity) { return getString(id); }
    public String getQuantityString(int id, int quantity, Object... formatArgs) { return getString(id, formatArgs); }
    public float getFraction(int id, int base, int pbase) { return 0f; }
    public TypedArray obtainAttributes(AttributeSet set, int[] attrs) { return new TypedArray(this, set, attrs); }
    public InputStream openRawResource(int id, TypedValue value) throws IOException { return openRawResource(id); }

    public XmlResourceParser getXml(int id) throws NotFoundException {
        try {
            String path = mStrings.get(id);
            if (path != null && mAssets != null) {
                try (InputStream in = mAssets.openRawPath(path);
                     java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    com.afw.AfwAxml.Node root = com.afw.AfwAxml.parseXml(out.toByteArray());
                    return new com.afw.AfwXmlResourceParser(root);
                }
            }
        } catch (Throwable ignored) {}
        return new com.afw.AfwXmlResourceParser(null);
    }

    public XmlResourceParser getLayout(int id) throws NotFoundException { return getXml(id); }
    public XmlResourceParser getAnimation(int id) throws NotFoundException { return getXml(id); }

    public String[] getStringArray(int id) { return new String[0]; }
    public CharSequence[] getTextArray(int id) { return new CharSequence[0]; }
    public int[] getIntArray(int id) { return new int[0]; }
    public TypedArray obtainTypedArray(int id) { return new TypedArray(this, null, new int[0]); }

    public String getResourceEntryPath(int id) {
        return mStrings.get(id);
    }

    public String getResourceName(int resid) {
        String n = mNames.get(resid);
        return n != null ? ("app:res/" + n) : ("res/0x" + Integer.toHexString(resid));
    }
    public String getResourcePackageName(int resid) {
        if ((resid >>> 24) == 0x01) return "android";
        android.app.Application app = com.afw.AfwLauncher.getApplication();
        return app != null ? app.getPackageName() : "com.afw.app";
    }
    public String getResourceTypeName(int resid) {
        String p = mStrings.get(resid);
        if (p != null) {
            if (p.endsWith(".png") || p.endsWith(".jpg") || p.endsWith(".webp") || p.endsWith(".gif")) return "drawable";
            if (p.contains("/raw/")) return "raw";
            if (p.contains("/layout/")) return "layout";
        }
        return "drawable";
    }
    public String getResourceEntryName(int resid) {
        String n = mNames.get(resid);
        return n != null ? n : ("id_" + Integer.toHexString(resid));
    }
    public int getIdentifier(String name, String defType, String defPackage) {
        if (name == null) return 0;
        for (Map.Entry<Integer, String> e : mNames.entrySet()) {
            if (name.equals(e.getValue())) return e.getKey();
        }
        return 0;
    }

    public InputStream openRawResource(int id) throws IOException {
        String p = mStrings.get(id);
        if (p == null) throw new IOException("Unknown raw resource 0x" + Integer.toHexString(id));
        return mAssets.openRawPath(p);
    }

    public int getColor(int id) {
        Integer v = mInts.get(id);
        if (v != null) return v;
        String path = mStrings.get(id);
        if (path != null && path.endsWith(".xml") && mAssets != null) {
            try (InputStream in = mAssets.openRawPath(path);
                 java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                byte[] buf = new byte[2048];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                com.afw.AfwAxml.Node root = com.afw.AfwAxml.parseXml(out.toByteArray());
                if (root != null && "selector".equals(root.tag)) {
                    int fallback = 0;
                    for (com.afw.AfwAxml.Node ch : root.children) {
                        if (!"item".equals(ch.tag)) continue;
                        com.afw.AfwAxml.Attr ca = ch.attr("color");
                        if (ca == null) continue;
                        int col = 0;
                        if (ca.valueType >= 0x1c && ca.valueType <= 0x1f) col = ca.valueData;
                        else if (ca.valueType == com.afw.AfwAxml.TYPE_REFERENCE && ca.valueData != 0 && ca.valueData != id) {
                            col = getColor(ca.valueData);
                        } else if (ca.valueType == TypedValue.TYPE_ATTRIBUTE && ca.valueData != 0) {
                            TypedValue tv = new TypedValue();
                            if (newTheme().resolveAttribute(ca.valueData, tv, true) && tv.type >= 0x1c && tv.type <= 0x1f) {
                                col = tv.data;
                            }
                        }
                        if (col != 0) {
                            fallback = col;
                            if (ch.attrs.size() == 1) return col; // default state item
                        }
                    }
                    if (fallback != 0) return fallback;
                }
            } catch (Throwable ignored) {}
        }
        return 0xFF333333;
    }

    public int getColor(int id, Theme theme) {
        return getColor(id);
    }

    public ColorStateList getColorStateList(int id) {
        return ColorStateList.valueOf(getColor(id));
    }

    public ColorStateList getColorStateList(int id, Theme theme) {
        return ColorStateList.valueOf(getColor(id));
    }

    private final Map<Integer, android.graphics.Bitmap> mBitmapCache = new HashMap<>();

    public Drawable getDrawable(int id) {
        if (id == 0) return null;
        String entryName = mNames.get(id);
        String path = mStrings.get(id);
        if (path != null && mAssets != null) {
            String low = path.toLowerCase(java.util.Locale.US);
            if (low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg")
                    || low.endsWith(".webp") || low.endsWith(".gif") || low.endsWith(".bmp")) {
                android.graphics.Bitmap cached = mBitmapCache.get(id);
                if (cached == null && !mBitmapCache.containsKey(id)) {
                    try (InputStream in = mAssets.openRawPath(path)) {
                        cached = android.graphics.BitmapFactory.decodeStream(in);
                    } catch (Throwable ignored) {}
                    mBitmapCache.put(id, cached);
                }
                if (cached != null) {
                    return new android.graphics.drawable.BitmapDrawable(this, cached);
                }
            } else if (low.endsWith(".xml")) {
                try (InputStream in = mAssets.openRawPath(path);
                     java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    com.afw.AfwAxml.Node root = com.afw.AfwAxml.parseXml(out.toByteArray());
                    if (root != null) {
                        if ("vector".equals(root.tag) || "animated-vector".equals(root.tag)) {
                            return android.graphics.drawable.VectorDrawable.fromAxml(root, this);
                        }
                        if ("layer-list".equals(root.tag)) {
                            android.graphics.drawable.LayerDrawable ld =
                                new android.graphics.drawable.LayerDrawable(new Drawable[0]);
                            for (com.afw.AfwAxml.Node ch : root.children) {
                                if (!"item".equals(ch.tag)) continue;
                                Drawable layerD = null;
                                com.afw.AfwAxml.Attr da = ch.attr("drawable");
                                if (da != null && da.valueType == com.afw.AfwAxml.TYPE_REFERENCE && da.valueData != 0) {
                                    layerD = getDrawable(da.valueData);
                                }
                                if (layerD == null) layerD = new android.graphics.drawable.GradientDrawable();
                                int idx = ld.addLayer(layerD);
                                com.afw.AfwAxml.Attr ida = ch.attr("id");
                                if (ida != null && ida.valueData != 0) ld.setId(idx, ida.valueData);
                            }
                            if (ld.getNumberOfLayers() == 0) ld.addLayer(new ColorDrawable(0));
                            return ld;
                        }
                        if ("shape".equals(root.tag)) {
                            android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
                            for (com.afw.AfwAxml.Node ch : root.children) {
                                if ("solid".equals(ch.tag)) {
                                    com.afw.AfwAxml.Attr ca = ch.attr("color");
                                    if (ca != null) {
                                        int c;
                                        if (ca.valueType == com.afw.AfwAxml.TYPE_REFERENCE) {
                                            c = getColor(ca.valueData);
                                        } else if (ca.valueType == TypedValue.TYPE_ATTRIBUTE) {
                                            TypedValue tv = new TypedValue();
                                            c = (newTheme().resolveAttribute(ca.valueData, tv, true)
                                                && tv.type >= 0x1c && tv.type <= 0x1f) ? tv.data : 0xFF6200EE;
                                        } else {
                                            c = ca.valueData;
                                        }
                                        gd.setColor(c);
                                    }
                                }
                            }
                            return gd;
                        }
                    }
                } catch (Throwable ignored) {}
            }
        }
        if (entryName != null && entryName.contains("vector")) {
            return new android.graphics.drawable.VectorDrawable();
        }
        Integer col = mInts.get(id);
        return new ColorDrawable(col != null ? col : 0x00000000);
    }

    public Drawable getDrawable(int id, Theme theme) {
        return getDrawable(id);
    }

    public Drawable getDrawableForDensity(int id, int density) {
        return getDrawable(id);
    }

    public Drawable getDrawableForDensity(int id, int density, Theme theme) {
        return getDrawable(id);
    }

    public int getInteger(int id) {
        Integer v = mInts.get(id);
        return v != null ? v : 0;
    }

    public float getFloat(int id) {
        Integer v = mInts.get(id);
        if (v == null) return 0f;
        Integer t = mTypes.get(id);
        if (t != null && t == TypedValue.TYPE_FLOAT) return Float.intBitsToFloat(v);
        if (t != null && t == TypedValue.TYPE_DIMENSION) return TypedValue.complexToDimension(v, mMetrics);
        return (float) v;
    }

    public boolean getBoolean(int id) {
        Integer v = mInts.get(id);
        return v != null && v != 0;
    }

    public float getDimension(int id) {
        Integer v = mInts.get(id);
        if (v == null) return 0f;
        Integer t = mTypes.get(id);
        if (t != null && t == TypedValue.TYPE_DIMENSION) {
            return TypedValue.complexToDimension(v, mMetrics);
        }
        if (t != null && t == TypedValue.TYPE_FLOAT) {
            return Float.intBitsToFloat(v);
        }
        return (float) v;
    }

    public int getDimensionPixelSize(int id) {
        Integer v = mInts.get(id);
        if (v == null) return 0;
        Integer t = mTypes.get(id);
        if (t != null && t == TypedValue.TYPE_DIMENSION) {
            return TypedValue.complexToDimensionPixelSize(v, mMetrics);
        }
        if (t != null && t == TypedValue.TYPE_FLOAT) {
            return Math.round(Float.intBitsToFloat(v));
        }
        return v;
    }

    public int getDimensionPixelOffset(int id) {
        Integer v = mInts.get(id);
        if (v == null) return 0;
        Integer t = mTypes.get(id);
        if (t != null && t == TypedValue.TYPE_DIMENSION) {
            return TypedValue.complexToDimensionPixelOffset(v, mMetrics);
        }
        if (t != null && t == TypedValue.TYPE_FLOAT) {
            return (int) Float.intBitsToFloat(v);
        }
        return v;
    }

    public void getValue(int id, TypedValue outValue, boolean resolveRefs) {
        if (outValue == null) return;
        String s = mStrings.get(id);
        if (s != null) {
            outValue.type = TypedValue.TYPE_STRING;
            outValue.string = s;
            outValue.resourceId = id;
            return;
        }
        Integer v = mInts.get(id);
        if (v != null) {
            Integer t = mTypes.get(id);
            outValue.type = (t != null) ? t : TypedValue.TYPE_INT_DEC;
            outValue.data = v;
            outValue.resourceId = id;
            outValue.string = null;
            return;
        }
        outValue.type = TypedValue.TYPE_NULL;
        outValue.data = 0;
        outValue.string = null;
    }

    public void getValueForDensity(int id, int density, TypedValue outValue, boolean resolveRefs) {
        getValue(id, outValue, resolveRefs);
    }
}
