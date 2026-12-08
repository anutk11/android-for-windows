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
    private final Map<Integer, String[]> mStringArrays;
    private final Map<Integer, int[]> mIntArrays;
    private final Map<Integer, com.afw.AfwAxml.StyleBag> mStyles;

    public static class NotFoundException extends RuntimeException {
        public NotFoundException() {}
        public NotFoundException(String name) { super(name); }
        public NotFoundException(String name, Exception cause) { super(name, cause); }
    }

    boolean hasStyle(int styleResId) {
        return styleResId != 0 && mStyles.containsKey(styleResId);
    }

    /** Look up attrId in styleResId and its StyleBag.parent chain (cycle-safe, max depth 32). */
    boolean findAttrInStyleChain(int styleResId, int attrId, TypedValue outValue) {
        if (styleResId == 0 || attrId == 0 || outValue == null || mStyles.isEmpty()) return false;
        int cur = styleResId;
        int[] visited = new int[32];
        int nVisited = 0;
        for (int depth = 0; depth < 32 && cur != 0; depth++) {
            for (int v = 0; v < nVisited; v++) {
                if (visited[v] == cur) return false;
            }
            visited[nVisited++] = cur;
            com.afw.AfwAxml.StyleBag bag = mStyles.get(cur);
            if (bag == null) return false;
            for (int i = 0; i < bag.attrIds.length; i++) {
                if (bag.attrIds[i] == attrId) {
                    int t = bag.types[i];
                    int d = bag.data[i];
                    if (t == TypedValue.TYPE_NULL) {
                        // DATA_NULL_EMPTY (1) explicitly blocks inheritance; DATA_NULL_UNDEFINED (0) continues
                        if (d == 1) return false;
                        break;
                    }
                    if (t == TypedValue.TYPE_REFERENCE && d == 0) {
                        // @null explicitly clears the attribute and stops parent inheritance
                        return false;
                    }
                    outValue.type = t;
                    outValue.data = d;
                    outValue.string = bag.strings[i];
                    outValue.resourceId = (t == TypedValue.TYPE_REFERENCE) ? d : 0;
                    return true;
                }
            }
            cur = bag.parent;
        }
        return false;
    }

    /** Dereference TYPE_REFERENCE / TYPE_ATTRIBUTE in outValue while preserving outValue.resourceId. */
    void dereferenceTypedValue(TypedValue outValue, Theme theme, boolean resolveRefs, int depth) {
        if (outValue == null || depth >= 16) return;
        if (outValue.type == TypedValue.TYPE_ATTRIBUTE && theme != null && outValue.data != 0) {
            int attrRef = outValue.data;
            if (!theme.resolveAttributeInternal(attrRef, outValue, resolveRefs, depth + 1)) {
                outValue.type = TypedValue.TYPE_NULL;
                outValue.data = 0;
                outValue.resourceId = 0;
                outValue.string = null;
            }
            return;
        }
        if (resolveRefs && outValue.type == TypedValue.TYPE_REFERENCE && outValue.data != 0) {
            int refId = outValue.data;
            outValue.resourceId = refId;
            if (mStyles.containsKey(refId)) {
                // Keep style reference intact so callers reading outValue.resourceId get the style ID.
                return;
            }
            Integer rt = mTypes.get(refId);
            if (rt != null) {
                int rtype = rt.intValue();
                if (rtype == TypedValue.TYPE_STRING) {
                    String s = mStrings.get(refId);
                    if (s != null) {
                        outValue.type = TypedValue.TYPE_STRING;
                        outValue.string = s;
                    }
                } else if (mInts.containsKey(refId)) {
                    outValue.type = rtype;
                    outValue.data = mInts.get(refId).intValue();
                    outValue.string = null;
                }
            } else if ((refId >>> 16) == 0x0106) {
                int sys = resolveAndroidSystemColor(refId);
                if (sys != Integer.MIN_VALUE) {
                    outValue.type = TypedValue.TYPE_INT_COLOR_ARGB8;
                    outValue.data = sys;
                    outValue.string = null;
                }
            }
        }
    }

    public final class Theme {
        private final java.util.List<Integer> mStyleIds = new java.util.ArrayList<>();
        private final java.util.List<Boolean> mStyleForces = new java.util.ArrayList<>();

        public Theme() {}
        public Theme(Resources ignored) {}

        public synchronized void applyStyle(int resId, boolean force) {
            if (resId == 0) return;
            mStyleIds.add(Integer.valueOf(resId));
            mStyleForces.add(Boolean.valueOf(force));
        }

        public void setTo(Theme other) {
            if (other == this) return;
            java.util.List<Integer> copyIds = null;
            java.util.List<Boolean> copyForces = null;
            if (other != null) {
                synchronized (other) {
                    copyIds = new java.util.ArrayList<>(other.mStyleIds);
                    copyForces = new java.util.ArrayList<>(other.mStyleForces);
                }
            }
            synchronized (this) {
                mStyleIds.clear();
                mStyleForces.clear();
                if (copyIds != null) {
                    mStyleIds.addAll(copyIds);
                    mStyleForces.addAll(copyForces);
                }
            }
        }

        public TypedArray obtainStyledAttributes(int[] attrs) {
            return new TypedArray(Resources.this, this, null, attrs, 0, 0);
        }

        public TypedArray obtainStyledAttributes(int resid, int[] attrs) throws NotFoundException {
            return new TypedArray(Resources.this, this, null, attrs, 0, resid);
        }

        public TypedArray obtainStyledAttributes(AttributeSet set, int[] attrs, int defStyleAttr, int defStyleRes) {
            return new TypedArray(Resources.this, this, set, attrs, defStyleAttr, defStyleRes);
        }

        boolean resolveAttributeFromStyles(int resid, TypedValue outValue, boolean resolveRefs, int depth) {
            if (outValue == null || resid == 0 || depth >= 16) return false;
            int[] ids;
            boolean[] forces;
            synchronized (this) {
                int n = mStyleIds.size();
                if (n == 0) return false;
                ids = new int[n];
                forces = new boolean[n];
                for (int i = 0; i < n; i++) {
                    ids[i] = mStyleIds.get(i).intValue();
                    forces[i] = mStyleForces.get(i).booleanValue();
                }
            }
            boolean found = false;
            TypedValue tmp = new TypedValue();
            for (int i = 0; i < ids.length; i++) {
                if (found && !forces[i]) continue;
                if (findAttrInStyleChain(ids[i], resid, tmp)) {
                    outValue.type = tmp.type;
                    outValue.data = tmp.data;
                    outValue.string = tmp.string;
                    outValue.resourceId = tmp.resourceId;
                    found = true;
                }
            }
            if (!found) return false;
            dereferenceTypedValue(outValue, this, resolveRefs, depth);
            return outValue.type != TypedValue.TYPE_NULL;
        }

        boolean resolveAttributeInternal(int resid, TypedValue outValue, boolean resolveRefs, int depth) {
            if (outValue == null || resid == 0 || depth >= 16) return false;
            if (resolveAttributeFromStyles(resid, outValue, resolveRefs, depth)) {
                return true;
            }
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
                || resid == 0x01010038 || resid == 0x01010039 || resid == 0x0101003a || resid == 0x01010054
                || resid == 0x01010429 || resid == 0x0101042a || resid == 0x0101042c
                || resid == 0x01010433 || resid == 0x01010434 || resid == 0x01010435)
                || (name != null && (name.startsWith("color") || name.startsWith("textColor")
                    || name.endsWith("Color") || name.endsWith("Background")));
            if (isColorAttr) {
                outValue.type = TypedValue.TYPE_INT_COLOR_ARGB8;
                boolean isInverseText = (resid == 0x01010039 || resid == 0x0101003a
                    || (name != null && (name.contains("Inverse")
                        || name.contains("OnPrimary") || name.contains("OnSecondary")
                        || name.contains("OnTertiary") || name.contains("OnError"))));
                boolean isText = (resid == 0x01010036 || resid == 0x01010038
                    || (name != null && (name.startsWith("textColor") || name.contains("OnSurface")
                        || name.contains("OnBackground") || name.contains("TextColor"))));
                boolean isSecondaryText = (resid == 0x01010038
                    || (name != null && (name.contains("Secondary") || name.contains("Tertiary")
                        || name.contains("Hint") || name.contains("Variant"))));
                boolean isBg = !isText && !isInverseText && (resid == 0x01010031 || resid == 0x01010054
                    || (name != null && (name.contains("Background") || name.contains("Surface"))));
                if (isInverseText) {
                    outValue.data = 0xFFFFFFFF;
                } else if (isBg) {
                    outValue.data = 0xFFFAFAFA;
                } else if (isSecondaryText && isText) {
                    outValue.data = 0xFF616161;
                } else if (isText) {
                    outValue.data = 0xFF212121;
                } else {
                    outValue.data = 0xFF1A73E8;
                }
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

        public boolean resolveAttribute(int resid, TypedValue outValue, boolean resolveRefs) {
            return resolveAttributeInternal(resid, outValue, resolveRefs, 0);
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
        this(assets, metrics, strings, ints, names, types, null, null, null);
    }

    public Resources(AssetManager assets, DisplayMetrics metrics, Map<Integer, String> strings,
                     Map<Integer, Integer> ints, Map<Integer, String> names, Map<Integer, Integer> types,
                     Map<Integer, String[]> stringArrays, Map<Integer, int[]> intArrays) {
        this(assets, metrics, strings, ints, names, types, stringArrays, intArrays, null);
    }

    public Resources(AssetManager assets, DisplayMetrics metrics, Map<Integer, String> strings,
                     Map<Integer, Integer> ints, Map<Integer, String> names, Map<Integer, Integer> types,
                     Map<Integer, String[]> stringArrays, Map<Integer, int[]> intArrays,
                     Map<Integer, com.afw.AfwAxml.StyleBag> styles) {
        mAssets = assets;
        mMetrics = (metrics != null) ? metrics : new DisplayMetrics();
        mStrings = (strings != null) ? strings : new HashMap<>();
        mInts = (ints != null) ? ints : new HashMap<>();
        mNames = (names != null) ? names : new HashMap<>();
        mTypes = (types != null) ? types : new HashMap<>();
        mStringArrays = (stringArrays != null) ? stringArrays : new HashMap<>();
        mIntArrays = (intArrays != null) ? intArrays : new HashMap<>();
        mStyles = (styles != null) ? styles : new HashMap<>();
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

    public String[] getStringArray(int id) {
        String[] arr = mStringArrays.get(id);
        return arr != null ? arr.clone() : new String[0];
    }
    public CharSequence[] getTextArray(int id) {
        String[] arr = mStringArrays.get(id);
        if (arr == null) return new CharSequence[0];
        CharSequence[] out = new CharSequence[arr.length];
        System.arraycopy(arr, 0, out, 0, arr.length);
        return out;
    }
    public int[] getIntArray(int id) {
        int[] arr = mIntArrays.get(id);
        return arr != null ? arr.clone() : new int[0];
    }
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

    public static int resolveAndroidSystemColor(int id) {
        switch (id) {
            case 0x01060000: return 0xFFAAAAAA; // darker_gray
            case 0x01060001: case 0x01060002: return 0xFFFFFFFF; // primary_text_dark*
            case 0x01060003: case 0x01060004: return 0xFF1B1B1F; // primary_text_light*
            case 0x01060005: case 0x01060006: return 0xFFBEBEBE; // secondary_text_dark*
            case 0x01060007: case 0x01060008: return 0xFF5F6368; // secondary_text_light*
            case 0x0106000b: return 0xFFFFFFFF; // white
            case 0x0106000c: return 0xFF000000; // black
            case 0x0106000d: return 0x00000000; // transparent
            case 0x0106000e: return 0xFF121212; // background_dark
            case 0x0106000f: return 0xFFFFFFFF; // background_light
            case 0x01060012: return 0xFF33B5E5; // holo_blue_light
            case 0x01060013: return 0xFF0099CC; // holo_blue_dark
            case 0x01060014: return 0xFF99CC00; // holo_green_light
            case 0x01060015: return 0xFF669900; // holo_green_dark
            case 0x01060016: return 0xFFFF4444; // holo_red_light
            case 0x01060017: return 0xFFCC0000; // holo_red_dark
            case 0x01060018: return 0xFFFFBB33; // holo_orange_light
            case 0x01060019: return 0xFFFF8800; // holo_orange_dark
            case 0x0106001a: return 0xFFAA66CC; // holo_purple
            case 0x0106001b: return 0xFF00DDFF; // holo_blue_bright
            // Android 12-14 Material You system_neutral1_0..1000
            case 0x0106001d: return 0xFFFFFFFF; // neutral1_0
            case 0x0106001e: return 0xFFFCFCFF; // neutral1_10
            case 0x0106001f: return 0xFFF1F0F4; // neutral1_50
            case 0x01060020: return 0xFFE3E2E6; // neutral1_100
            case 0x01060021: return 0xFFC7C6CA; // neutral1_200
            case 0x01060022: return 0xFFABABAE; // neutral1_300
            case 0x01060023: return 0xFF909094; // neutral1_400
            case 0x01060024: return 0xFF75777A; // neutral1_500
            case 0x01060025: return 0xFF5D5E61; // neutral1_600
            case 0x01060026: return 0xFF45464A; // neutral1_700
            case 0x01060027: return 0xFF2F3033; // neutral1_800
            case 0x01060028: return 0xFF1B1B1F; // neutral1_900
            case 0x01060029: return 0xFF000000; // neutral1_1000
            // system_neutral2_0..1000
            case 0x0106002a: return 0xFFFFFFFF; // neutral2_0
            case 0x0106002b: return 0xFFFAF9FD; // neutral2_10
            case 0x0106002c: return 0xFFEEEDF4; // neutral2_50
            case 0x0106002d: return 0xFFE0E2EC; // neutral2_100
            case 0x0106002e: return 0xFFC4C6D0; // neutral2_200
            case 0x0106002f: return 0xFFA8ABB4; // neutral2_300
            case 0x01060030: return 0xFF8E9099; // neutral2_400
            case 0x01060031: return 0xFF74777F; // neutral2_500
            case 0x01060032: return 0xFF5B5E66; // neutral2_600
            case 0x01060033: return 0xFF44474E; // neutral2_700
            case 0x01060034: return 0xFF2D3038; // neutral2_800
            case 0x01060035: return 0xFF181C23; // neutral2_900
            case 0x01060036: return 0xFF000000; // neutral2_1000
            // system_accent1_0..1000 (Google Blue Material You palette)
            case 0x01060037: return 0xFFFFFFFF; // accent1_0
            case 0x01060038: return 0xFFFAF9FF; // accent1_10
            case 0x01060039: return 0xFFEEF2FF; // accent1_50
            case 0x0106003a: return 0xFFD8E2FF; // accent1_100
            case 0x0106003b: return 0xFFADC6FF; // accent1_200
            case 0x0106003c: return 0xFF7CA7FF; // accent1_300
            case 0x0106003d: return 0xFF4B89FF; // accent1_400
            case 0x0106003e: return 0xFF256CEB; // accent1_500
            case 0x0106003f: return 0xFF1A56C4; // accent1_600
            case 0x01060040: return 0xFF00419E; // accent1_700
            case 0x01060041: return 0xFF002D72; // accent1_800
            case 0x01060042: return 0xFF001A43; // accent1_900
            case 0x01060043: return 0xFF000000; // accent1_1000
            // system_accent2_0..1000
            case 0x01060044: return 0xFFFFFFFF;
            case 0x01060045: return 0xFFFAF9FF;
            case 0x01060046: return 0xFFEEF0FA;
            case 0x01060047: return 0xFFDBE2F9;
            case 0x01060048: return 0xFFBFC6DC;
            case 0x01060049: return 0xFFA4ABC0;
            case 0x0106004a: return 0xFF8990A5;
            case 0x0106004b: return 0xFF6F778B;
            case 0x0106004c: return 0xFF575E71;
            case 0x0106004d: return 0xFF3F4759;
            case 0x0106004e: return 0xFF293041;
            case 0x0106004f: return 0xFF141B2C;
            case 0x01060050: return 0xFF000000;
            // system_accent3_0..1000
            case 0x01060051: return 0xFFFFFFFF;
            case 0x01060052: return 0xFFFFF7FE;
            case 0x01060053: return 0xFFFCEBFA;
            case 0x01060054: return 0xFFFBD7FC;
            case 0x01060055: return 0xFFDFBBDF;
            case 0x01060056: return 0xFFC3A0C3;
            case 0x01060057: return 0xFFA785A8;
            case 0x01060058: return 0xFF8C6C8D;
            case 0x01060059: return 0xFF725474;
            case 0x0106005a: return 0xFF593D5B;
            case 0x0106005b: return 0xFF412743;
            case 0x0106005c: return 0xFF2A122D;
            case 0x0106005d: return 0xFF000000;
            case 0x0106006a: return 0xFFFCFCFF; // system_background_light
            case 0x0106006b: return 0xFF1B1B1F; // system_on_background_light
            case 0x01060095: return 0xFF1B1B1F; // system_background_dark
            case 0x01060096: return 0xFFE3E2E6; // system_on_background_dark
            default: {
                Integer dyn = getAndroid14SystemColors().get(id);
                return dyn != null ? dyn : Integer.MIN_VALUE;
            }
        }
    }

    private static volatile Map<Integer, Integer> sAndroid14SystemColors;

    private static Map<Integer, Integer> getAndroid14SystemColors() {
        Map<Integer, Integer> m = sAndroid14SystemColors;
        if (m != null) return m;
        Map<Integer, Integer> map = new HashMap<>();
        try {
            Map<String, Integer> byName = new HashMap<>();
            // Material 3 Light (Google Blue)
            byName.put("system_primary_light", 0xFF1A56C4);
            byName.put("system_on_primary_light", 0xFFFFFFFF);
            byName.put("system_primary_container_light", 0xFFD8E2FF);
            byName.put("system_on_primary_container_light", 0xFF001A43);
            byName.put("system_secondary_light", 0xFF575E71);
            byName.put("system_on_secondary_light", 0xFFFFFFFF);
            byName.put("system_secondary_container_light", 0xFFDBE2F9);
            byName.put("system_on_secondary_container_light", 0xFF141B2C);
            byName.put("system_tertiary_light", 0xFF725474);
            byName.put("system_on_tertiary_light", 0xFFFFFFFF);
            byName.put("system_tertiary_container_light", 0xFFFBD7FC);
            byName.put("system_on_tertiary_container_light", 0xFF2A122D);
            byName.put("system_error_light", 0xFFBA1A1A);
            byName.put("system_on_error_light", 0xFFFFFFFF);
            byName.put("system_error_container_light", 0xFFFFDAD6);
            byName.put("system_on_error_container_light", 0xFF410002);
            byName.put("system_background_light", 0xFFFAF9FF);
            byName.put("system_on_background_light", 0xFF1B1B1F);
            byName.put("system_surface_light", 0xFFFAF9FF);
            byName.put("system_on_surface_light", 0xFF1B1B1F);
            byName.put("system_surface_variant_light", 0xFFE1E2EC);
            byName.put("system_on_surface_variant_light", 0xFF44474F);
            byName.put("system_surface_bright_light", 0xFFFAF9FF);
            byName.put("system_surface_dim_light", 0xFFDAD9E0);
            byName.put("system_surface_container_lowest_light", 0xFFFFFFFF);
            byName.put("system_surface_container_low_light", 0xFFF4F3FA);
            byName.put("system_surface_container_light", 0xFFEEEDF4);
            byName.put("system_surface_container_high_light", 0xFFE8E7EF);
            byName.put("system_surface_container_highest_light", 0xFFE2E2E9);
            byName.put("system_outline_light", 0xFF74777F);
            byName.put("system_outline_variant_light", 0xFFC4C6D0);
            byName.put("system_surface_inverse_light", 0xFF2F3036);
            byName.put("system_on_surface_inverse_light", 0xFFF1F0F7);
            byName.put("system_primary_inverse_light", 0xFFADC6FF);
            // Fixed roles
            byName.put("system_primary_fixed", 0xFFD8E2FF);
            byName.put("system_primary_fixed_dim", 0xFFADC6FF);
            byName.put("system_on_primary_fixed", 0xFF001A43);
            byName.put("system_on_primary_fixed_variant", 0xFF00419E);
            byName.put("system_secondary_fixed", 0xFFDBE2F9);
            byName.put("system_secondary_fixed_dim", 0xFFBFC6DC);
            byName.put("system_on_secondary_fixed", 0xFF141B2C);
            byName.put("system_on_secondary_fixed_variant", 0xFF3F4759);
            byName.put("system_tertiary_fixed", 0xFFFBD7FC);
            byName.put("system_tertiary_fixed_dim", 0xFFDFBBDF);
            byName.put("system_on_tertiary_fixed", 0xFF2A122D);
            byName.put("system_on_tertiary_fixed_variant", 0xFF593D5B);
            // Material 3 Dark (Google Blue)
            byName.put("system_primary_dark", 0xFFADC6FF);
            byName.put("system_on_primary_dark", 0xFF002D72);
            byName.put("system_primary_container_dark", 0xFF00419E);
            byName.put("system_on_primary_container_dark", 0xFFD8E2FF);
            byName.put("system_secondary_dark", 0xFFBFC6DC);
            byName.put("system_on_secondary_dark", 0xFF293041);
            byName.put("system_secondary_container_dark", 0xFF3F4759);
            byName.put("system_on_secondary_container_dark", 0xFFDBE2F9);
            byName.put("system_tertiary_dark", 0xFFDFBBDF);
            byName.put("system_on_tertiary_dark", 0xFF412743);
            byName.put("system_tertiary_container_dark", 0xFF593D5B);
            byName.put("system_on_tertiary_container_dark", 0xFFFBD7FC);
            byName.put("system_error_dark", 0xFFFFB4AB);
            byName.put("system_on_error_dark", 0xFF690005);
            byName.put("system_error_container_dark", 0xFF93000A);
            byName.put("system_on_error_container_dark", 0xFFFFDAD6);
            byName.put("system_background_dark", 0xFF121318);
            byName.put("system_on_background_dark", 0xFFE2E2E9);
            byName.put("system_surface_dark", 0xFF121318);
            byName.put("system_on_surface_dark", 0xFFE2E2E9);
            byName.put("system_surface_variant_dark", 0xFF44474F);
            byName.put("system_on_surface_variant_dark", 0xFFC4C6D0);
            byName.put("system_surface_bright_dark", 0xFF38393F);
            byName.put("system_surface_dim_dark", 0xFF121318);
            byName.put("system_surface_container_lowest_dark", 0xFF0D0E13);
            byName.put("system_surface_container_low_dark", 0xFF1A1B20);
            byName.put("system_surface_container_dark", 0xFF1E1F25);
            byName.put("system_surface_container_high_dark", 0xFF282A2F);
            byName.put("system_surface_container_highest_dark", 0xFF33353A);
            byName.put("system_outline_dark", 0xFF8E9099);
            byName.put("system_outline_variant_dark", 0xFF44474F);
            byName.put("system_surface_inverse_dark", 0xFFE2E2E9);
            byName.put("system_on_surface_inverse_dark", 0xFF2F3036);
            byName.put("system_primary_inverse_dark", 0xFF1A56C4);

            Class<?> rColor = Class.forName("android.R$color");
            for (java.lang.reflect.Field f : rColor.getFields()) {
                Integer col = byName.get(f.getName());
                if (col != null) {
                    map.put(f.getInt(null), col);
                }
            }
        } catch (Throwable ignored) {}
        sAndroid14SystemColors = map;
        return map;
    }

    public int getColor(int id) {
        return getColor(id, null);
    }

    public int getColor(int id, Theme theme) {
        Integer v = mInts.get(id);
        if (v != null) return v;
        if ((id >>> 16) == 0x0106) {
            int sys = resolveAndroidSystemColor(id);
            if (sys != Integer.MIN_VALUE) return sys;
        }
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
                            col = getColor(ca.valueData, theme);
                        } else if (ca.valueType == TypedValue.TYPE_ATTRIBUTE && ca.valueData != 0) {
                            TypedValue tv = new TypedValue();
                            Theme t = (theme != null) ? theme : newTheme();
                            if (t.resolveAttribute(ca.valueData, tv, true) && tv.type >= 0x1c && tv.type <= 0x1f) {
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
        return 0xFFE0E0E0;
    }

    public ColorStateList getColorStateList(int id) {
        return getColorStateList(id, null);
    }

    public ColorStateList getColorStateList(int id, Theme theme) {
        return ColorStateList.valueOf(getColor(id, theme));
    }

    private final Map<Integer, android.graphics.Bitmap> mBitmapCache = new HashMap<>();

    public Drawable getDrawable(int id) {
        return getDrawable(id, null);
    }

    public Drawable getDrawable(int id, Theme theme) {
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
                        Drawable parsed = parseDrawableNode(root, theme, 0);
                        if (parsed != null) return parsed;
                    }
                } catch (Throwable ignored) {}
            }
        }
        if (entryName != null && entryName.contains("vector")) {
            return new android.graphics.drawable.VectorDrawable();
        }
        Integer col = mInts.get(id);
        if (col != null) return new ColorDrawable(col);
        if ((id >>> 16) == 0x0106) {
            int sys = resolveAndroidSystemColor(id);
            if (sys != Integer.MIN_VALUE) return new ColorDrawable(sys);
        }
        return new ColorDrawable(0x00000000);
    }

    private int resolveAttrColor(com.afw.AfwAxml.Attr ca, Theme theme, int fallback) {
        if (ca == null) return fallback;
        if (ca.valueType >= 0x1c && ca.valueType <= 0x1f) return ca.valueData;
        if (ca.valueType == com.afw.AfwAxml.TYPE_REFERENCE && ca.valueData != 0) {
            return getColor(ca.valueData, theme);
        }
        if (ca.valueType == TypedValue.TYPE_ATTRIBUTE && ca.valueData != 0) {
            TypedValue tv = new TypedValue();
            Theme t = (theme != null) ? theme : newTheme();
            if (t.resolveAttribute(ca.valueData, tv, true)) {
                if (tv.type >= 0x1c && tv.type <= 0x1f) return tv.data;
                if (tv.resourceId != 0) return getColor(tv.resourceId, theme);
            }
        }
        return fallback;
    }

    private float resolveAttrDimenPx(com.afw.AfwAxml.Attr da, float fallback) {
        if (da == null) return fallback;
        if (da.valueType == com.afw.AfwAxml.TYPE_DIMENSION) {
            return TypedValue.complexToDimension(da.valueData, mMetrics);
        }
        if (da.valueType == com.afw.AfwAxml.TYPE_REFERENCE && da.valueData != 0) {
            return getDimension(da.valueData);
        }
        if (da.valueType == com.afw.AfwAxml.TYPE_INT_DEC || da.valueType == com.afw.AfwAxml.TYPE_INT_HEX) {
            return (float) da.valueData;
        }
        return fallback;
    }

    private Drawable parseDrawableNode(com.afw.AfwAxml.Node node, Theme theme, int depth) {
        if (node == null || depth > 8) return null;
        String tag = node.tag;
        if ("vector".equals(tag) || "animated-vector".equals(tag)) {
            return android.graphics.drawable.VectorDrawable.fromAxml(node, this);
        }
        if ("shape".equals(tag)) {
            android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
            com.afw.AfwAxml.Attr sa = node.attr("shape");
            if (sa != null && sa.valueData == 1) {
                gd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            }
            for (com.afw.AfwAxml.Node ch : node.children) {
                if ("solid".equals(ch.tag)) {
                    int c = resolveAttrColor(ch.attr("color"), theme, 0);
                    if (c != 0) gd.setColor(c);
                } else if ("gradient".equals(ch.tag)) {
                    int c = resolveAttrColor(ch.attr("startColor"), theme, 0);
                    if (c == 0) c = resolveAttrColor(ch.attr("centerColor"), theme, 0);
                    if (c == 0) c = resolveAttrColor(ch.attr("endColor"), theme, 0);
                    if (c != 0) gd.setColor(c);
                } else if ("corners".equals(ch.tag)) {
                    float rad = resolveAttrDimenPx(ch.attr("radius"), -1f);
                    if (rad < 0f) rad = resolveAttrDimenPx(ch.attr("topLeftRadius"), 0f);
                    if (rad > 0f) gd.setCornerRadius(rad);
                } else if ("stroke".equals(ch.tag)) {
                    int sw = Math.max(1, Math.round(resolveAttrDimenPx(ch.attr("width"), 0f)));
                    int sc = resolveAttrColor(ch.attr("color"), theme, 0);
                    if (sc != 0) gd.setStroke(sw, sc);
                }
            }
            return gd;
        }
        if ("layer-list".equals(tag)) {
            android.graphics.drawable.LayerDrawable ld =
                new android.graphics.drawable.LayerDrawable(new Drawable[0]);
            for (com.afw.AfwAxml.Node ch : node.children) {
                if (!"item".equals(ch.tag)) continue;
                Drawable layerD = resolveItemDrawable(ch, theme, depth + 1);
                if (layerD == null) layerD = new android.graphics.drawable.GradientDrawable();
                int idx = ld.addLayer(layerD);
                com.afw.AfwAxml.Attr ida = ch.attr("id");
                if (ida != null && ida.valueData != 0) ld.setId(idx, ida.valueData);
            }
            if (ld.getNumberOfLayers() == 0) ld.addLayer(new ColorDrawable(0));
            return ld;
        }
        if ("selector".equals(tag)) {
            Drawable fallback = null;
            for (com.afw.AfwAxml.Node ch : node.children) {
                if (!"item".equals(ch.tag)) continue;
                boolean isPressedOrDisabled = false;
                boolean hasStateAttr = false;
                for (com.afw.AfwAxml.Attr a : ch.attrs) {
                    if (a.name != null && a.name.startsWith("state_")) {
                        hasStateAttr = true;
                        if (("state_pressed".equals(a.name) || "state_focused".equals(a.name)
                                || "state_selected".equals(a.name)) && a.valueData != 0) {
                            isPressedOrDisabled = true;
                        }
                        if ("state_enabled".equals(a.name) && a.valueData == 0) {
                            isPressedOrDisabled = true;
                        }
                    }
                }
                Drawable d = resolveItemDrawable(ch, theme, depth + 1);
                if (d != null) {
                    if (!hasStateAttr) return d; // default state item
                    if (fallback == null && !isPressedOrDisabled) fallback = d;
                    if (fallback == null) fallback = d;
                }
            }
            return fallback;
        }
        if ("ripple".equals(tag)) {
            int rippleColor = resolveAttrColor(node.attr("color"), theme, 0x33FFFFFF);
            Drawable content = null;
            Drawable mask = null;
            for (com.afw.AfwAxml.Node ch : node.children) {
                if (!"item".equals(ch.tag)) continue;
                com.afw.AfwAxml.Attr ida = ch.attr("id");
                Drawable d = resolveItemDrawable(ch, theme, depth + 1);
                if (ida != null && ida.valueData == 0x0102002e /* android.R.id.mask */) {
                    if (mask == null) mask = d;
                } else if (content == null && d != null) {
                    content = d;
                }
            }
            return new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(rippleColor), content, mask);
        }
        if ("inset".equals(tag) || "clip".equals(tag) || "scale".equals(tag)
                || "rotate".equals(tag) || "adaptive-icon".equals(tag)) {
            Drawable d = resolveItemDrawable(node, theme, depth + 1);
            if (d != null) return d;
        }
        return null;
    }

    private Drawable resolveItemDrawable(com.afw.AfwAxml.Node item, Theme theme, int depth) {
        if (item == null || depth > 8) return null;
        com.afw.AfwAxml.Attr da = item.attr("drawable");
        if (da != null) {
            if (da.valueType >= 0x1c && da.valueType <= 0x1f) {
                return new ColorDrawable(da.valueData);
            }
            if (da.valueType == com.afw.AfwAxml.TYPE_REFERENCE && da.valueData != 0) {
                return getDrawable(da.valueData, theme);
            }
            if (da.valueType == TypedValue.TYPE_ATTRIBUTE && da.valueData != 0) {
                TypedValue tv = new TypedValue();
                Theme t = (theme != null) ? theme : newTheme();
                if (t.resolveAttribute(da.valueData, tv, true)) {
                    if (tv.type >= 0x1c && tv.type <= 0x1f) return new ColorDrawable(tv.data);
                    if (tv.resourceId != 0) return getDrawable(tv.resourceId, theme);
                }
            }
        }
        for (com.afw.AfwAxml.Node ch : item.children) {
            Drawable d = parseDrawableNode(ch, theme, depth + 1);
            if (d != null) return d;
        }
        return null;
    }

    public Drawable getDrawableForDensity(int id, int density) {
        return getDrawable(id, null);
    }

    public Drawable getDrawableForDensity(int id, int density, Theme theme) {
        return getDrawable(id, theme);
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
