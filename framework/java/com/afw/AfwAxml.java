package com.afw;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java binary Android AXML (AndroidManifest.xml / res/layout/*.xml) and
 * resources.arsc parser. Supports both UTF-8 and UTF-16 string pools.
 */
public final class AfwAxml {
    public static final int TYPE_NULL        = 0x00;
    public static final int TYPE_REFERENCE   = 0x01;
    public static final int TYPE_STRING      = 0x03;
    public static final int TYPE_FLOAT       = 0x04;
    public static final int TYPE_DIMENSION   = 0x05;
    public static final int TYPE_INT_DEC     = 0x10;
    public static final int TYPE_INT_HEX     = 0x11;
    public static final int TYPE_INT_BOOLEAN = 0x12;

    public static final class Attr {
        public final String name;
        public final int resourceId;
        public final int valueType;
        public final int valueData;
        public final String stringValue;

        public Attr(String name, int resourceId, int valueType, int valueData, String stringValue) {
            this.name = name;
            this.resourceId = resourceId;
            this.valueType = valueType;
            this.valueData = valueData;
            this.stringValue = stringValue;
        }
    }

    public static final class Node {
        public final String tag;
        public final List<Attr> attrs = new ArrayList<>();
        public final List<Node> children = new ArrayList<>();

        public Node(String tag) { this.tag = tag; }

        public String attrString(String name) {
            for (Attr a : attrs) {
                if (name.equals(a.name)) return a.stringValue;
            }
            return null;
        }

        public int attrInt(String name, int def) {
            for (Attr a : attrs) {
                if (name.equals(a.name)) return a.valueData;
            }
            return def;
        }

        public Attr attr(String name) {
            for (Attr a : attrs) {
                if (name.equals(a.name)) return a;
            }
            return null;
        }
    }

    public static final class ServiceEntry {
        public final String name;
        public final List<String> actions = new ArrayList<>();
        public final Map<String, Object> metaData = new HashMap<>();
        public ServiceEntry(String name) { this.name = name; }
    }

    public static final class ProviderEntry {
        public final String name;
        public final String authorities;
        public final int initOrder;
        public final boolean enabled;
        public final boolean exported;
        public final boolean grantUriPermissions;
        public final Map<String, Object> metaData = new HashMap<>();

        public ProviderEntry(String name, String authorities, int initOrder,
                             boolean enabled, boolean exported, boolean grantUriPermissions) {
            this.name = name;
            this.authorities = authorities;
            this.initOrder = initOrder;
            this.enabled = enabled;
            this.exported = exported;
            this.grantUriPermissions = grantUriPermissions;
        }
    }

    public static final class StyleBag {
        public final int parent;
        public final int[] attrIds;
        public final int[] types;
        public final int[] data;
        public final String[] strings;

        public StyleBag(int parent, int[] attrIds, int[] types, int[] data, String[] strings) {
            this.parent = parent;
            this.attrIds = attrIds;
            this.types = types;
            this.data = data;
            this.strings = strings;
        }
    }

    public static final class ManifestInfo {
        public String packageName = "com.afw.app";
        public String appLabel = "Android App";
        public int appLabelResId = 0;
        public int appThemeResId = 0;
        public String applicationClass = null;
        public String mainActivity = null;
        public int versionCode = 1;
        public String versionName = "1.0";
        public final List<ServiceEntry> services = new ArrayList<>();
        public final List<ProviderEntry> providers = new ArrayList<>();
        public final Map<String, Object> appMetaData = new HashMap<>();
        public final Map<String, Integer> activityThemes = new HashMap<>();
        public final List<String> hosts = new ArrayList<>();
    }

    private static int u16(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    private static int u32(byte[] b, int off) {
        return (b[off] & 0xFF)
             | ((b[off + 1] & 0xFF) << 8)
             | ((b[off + 2] & 0xFF) << 16)
             | ((b[off + 3] & 0xFF) << 24);
    }

    public static String[] parseStringPool(byte[] data, int chunkStart) {
        int headerSize = u16(data, chunkStart + 2);
        int stringCount = u32(data, chunkStart + 8);
        int flags = u32(data, chunkStart + 16);
        int stringsStart = u32(data, chunkStart + 20);
        boolean isUtf8 = (flags & (1 << 8)) != 0;
        String[] out = new String[Math.max(0, stringCount)];
        int offsetsBase = chunkStart + headerSize;
        int poolBase = chunkStart + stringsStart;
        for (int i = 0; i < stringCount; i++) {
            int rel = u32(data, offsetsBase + i * 4);
            int p = poolBase + rel;
            if (p < 0 || p >= data.length) { out[i] = ""; continue; }
            if (isUtf8) {
                // UTF-16 char len (1 or 2 bytes)
                int u16len = data[p++] & 0xFF;
                if ((u16len & 0x80) != 0 && p < data.length) p++;
                // UTF-8 byte len (1 or 2 bytes)
                int byteLen = data[p++] & 0xFF;
                if ((byteLen & 0x80) != 0 && p < data.length) {
                    byteLen = ((byteLen & 0x7F) << 8) | (data[p++] & 0xFF);
                }
                if (p + byteLen > data.length) byteLen = Math.max(0, data.length - p);
                out[i] = new String(data, p, byteLen, StandardCharsets.UTF_8);
            } else {
                int len = u16(data, p);
                p += 2;
                if ((len & 0x8000) != 0 && p + 2 <= data.length) {
                    len = ((len & 0x7FFF) << 16) | u16(data, p);
                    p += 2;
                }
                int bytes = len * 2;
                if (p + bytes > data.length) bytes = Math.max(0, data.length - p);
                out[i] = new String(data, p, bytes, StandardCharsets.UTF_16LE);
            }
        }
        return out;
    }

    public static Node parseXml(byte[] data) {
        if (data == null || data.length < 8) return null;
        int rootType = u16(data, 0);
        if (rootType != 0x0003) return null; // RES_XML_TYPE
        int pos = u16(data, 2);
        String[] strings = new String[0];
        int[] resIds = new int[0];
        List<Node> stack = new ArrayList<>();
        Node root = null;

        while (pos + 8 <= data.length) {
            int type = u16(data, pos);
            int hdrSize = u16(data, pos + 2);
            int chunkSize = u32(data, pos + 4);
            if (chunkSize < 8 || pos + chunkSize > data.length) break;

            if (type == 0x0001) { // RES_STRING_POOL_TYPE
                strings = parseStringPool(data, pos);
            } else if (type == 0x0180) { // RES_XML_RESOURCE_MAP_TYPE
                int count = (chunkSize - hdrSize) / 4;
                resIds = new int[Math.max(0, count)];
                for (int i = 0; i < count; i++) resIds[i] = u32(data, pos + hdrSize + i * 4);
            } else if (type == 0x0102) { // RES_XML_START_ELEMENT_TYPE
                int ext = pos + hdrSize;
                int nameIdx = u32(data, ext + 4);
                int attrStart = u16(data, ext + 8);
                int attrSize = u16(data, ext + 10);
                int attrCount = u16(data, ext + 12);
                String tag = (nameIdx >= 0 && nameIdx < strings.length) ? strings[nameIdx] : "";
                Node node = new Node(tag);
                int aOff = ext + attrStart;
                for (int i = 0; i < attrCount; i++) {
                    int p = aOff + i * attrSize;
                    if (p + 20 > pos + chunkSize) break;
                    int aNameIdx = u32(data, p + 4);
                    int aRawIdx = u32(data, p + 8);
                    int vType = data[p + 15] & 0xFF;
                    int vData = u32(data, p + 16);
                    String aName = (aNameIdx >= 0 && aNameIdx < strings.length) ? strings[aNameIdx] : "";
                    int resId = (aNameIdx >= 0 && aNameIdx < resIds.length) ? resIds[aNameIdx] : 0;
                    String sVal = null;
                    if (aRawIdx >= 0 && aRawIdx < strings.length) sVal = strings[aRawIdx];
                    else if (vType == TYPE_STRING && vData >= 0 && vData < strings.length) sVal = strings[vData];
                    node.attrs.add(new Attr(aName, resId, vType, vData, sVal));
                }
                if (!stack.isEmpty()) stack.get(stack.size() - 1).children.add(node);
                else root = node;
                stack.add(node);
            } else if (type == 0x0103) { // RES_XML_END_ELEMENT_TYPE
                if (!stack.isEmpty()) stack.remove(stack.size() - 1);
            }
            pos += chunkSize;
        }
        return root;
    }

    /** Parse resources.arsc into a map of resourceId -> string value (for @string/*, layouts, etc.). */
    public static Map<Integer, String> parseResourcesArsc(byte[] data) {
        Map<Integer, String> map = new HashMap<>();
        parseResourcesArscAll(data, map, null);
        return map;
    }

    /** Parse resources.arsc into both string values and raw int/color/boolean/dimen values. */
    public static void parseResourcesArscAll(byte[] data, Map<Integer, String> stringsOut, Map<Integer, Integer> intsOut) {
        parseResourcesArscAll(data, stringsOut, intsOut, null);
    }

    /** Parse resources.arsc into string values, raw ints, and resource entry names (keyStrings). */
    public static void parseResourcesArscAll(byte[] data, Map<Integer, String> stringsOut,
                                             Map<Integer, Integer> intsOut, Map<Integer, String> namesOut) {
        parseResourcesArscAll(data, stringsOut, intsOut, namesOut, null);
    }

    private static final class RawArrayBag {
        final int[] types;
        final int[] data;
        final String[] directStrings;

        RawArrayBag(int n) {
            types = new int[n];
            data = new int[n];
            directStrings = new String[n];
        }
    }

    /** Parse resources.arsc into strings, raw ints/dimensions/floats/colors, entry names, and Res_value types. */
    public static void parseResourcesArscAll(byte[] data, Map<Integer, String> stringsOut,
                                             Map<Integer, Integer> intsOut, Map<Integer, String> namesOut,
                                             Map<Integer, Integer> typesOut) {
        parseResourcesArscAll(data, stringsOut, intsOut, namesOut, typesOut, null, null);
    }

    /** Parse resources.arsc including complex string-array and integer-array bags. */
    public static void parseResourcesArscAll(byte[] data, Map<Integer, String> stringsOut,
                                             Map<Integer, Integer> intsOut, Map<Integer, String> namesOut,
                                             Map<Integer, Integer> typesOut,
                                             Map<Integer, String[]> stringArraysOut,
                                             Map<Integer, int[]> intArraysOut) {
        parseResourcesArscAll(data, stringsOut, intsOut, namesOut, typesOut, stringArraysOut, intArraysOut, null);
    }

    public static void parseResourcesArscAll(byte[] data, Map<Integer, String> stringsOut,
                                             Map<Integer, Integer> intsOut, Map<Integer, String> namesOut,
                                             Map<Integer, Integer> typesOut,
                                             Map<Integer, String[]> stringArraysOut,
                                             Map<Integer, int[]> intArraysOut,
                                             Map<Integer, StyleBag> stylesOut) {
        if (data == null) return;
        List<byte[]> single = new ArrayList<>(1);
        single.add(data);
        parseResourcesArscAll(single, stringsOut, intsOut, namesOut, typesOut,
            stringArraysOut, intArraysOut, stylesOut, null);
    }

    public static void parseResourcesArscAll(List<byte[]> arscList, Map<Integer, String> stringsOut,
                                             Map<Integer, Integer> intsOut, Map<Integer, String> namesOut,
                                             Map<Integer, Integer> typesOut,
                                             Map<Integer, String[]> stringArraysOut,
                                             Map<Integer, int[]> intArraysOut) {
        parseResourcesArscAll(arscList, stringsOut, intsOut, namesOut, typesOut,
            stringArraysOut, intArraysOut, null, null);
    }

    public static void parseResourcesArscAll(List<byte[]> arscList, Map<Integer, String> stringsOut,
                                             Map<Integer, Integer> intsOut, Map<Integer, String> namesOut,
                                             Map<Integer, Integer> typesOut,
                                             Map<Integer, String[]> stringArraysOut,
                                             Map<Integer, int[]> intArraysOut,
                                             Map<Integer, StyleBag> stylesOut) {
        parseResourcesArscAll(arscList, stringsOut, intsOut, namesOut, typesOut,
            stringArraysOut, intArraysOut, stylesOut, null);
    }

    /**
     * Full Android ResTable_config scorer (higher wins; <0 = incompatible with current device config:
     * API 34, portrait 420x740dp, mdpi/xhdpi-capable, Light mode, LTR, en-US).
     */
    private static int scoreResConfig(byte[] data, int cfgOff, int hdrEnd, String typeName) {
        if (cfgOff + 4 > hdrEnd) return 110400;
        int cfgSize = u32(data, cfgOff);
        if (cfgSize < 4 || (long) cfgOff + (long) cfgSize > (long) hdrEnd) return 110400;

        int sdk = 0;
        if (cfgSize >= 28 && cfgOff + 26 <= hdrEnd) {
            sdk = u16(data, cfgOff + 24);
            if (sdk > 34) return -1;
        }
        int uiMode = 0;
        if (cfgSize >= 32 && cfgOff + 30 <= hdrEnd) {
            uiMode = data[cfgOff + 29] & 0xFF;
            int uiType = uiMode & 0x0F;
            // Reject watch(6), television(4), car(3), appliance(5), vrheadset(7), desk(2)
            if (uiType != 0 && uiType != 1) return -1;
        }
        int swDp = 0;
        if (cfgSize >= 32 && cfgOff + 32 <= hdrEnd) {
            int screenLayout = data[cfgOff + 28] & 0xFF;
            int layoutDir = screenLayout & 0xC0;
            if (layoutDir == 0x80) return -1; // LAYOUTDIR_RTL in LTR mode
            int screenSize = screenLayout & 0x0F;
            if (screenSize > 2) return -1; // SCREENSIZE_LARGE(3) / XLARGE(4)
            swDp = u16(data, cfgOff + 30);
            if (swDp > 420) return -1;
        }
        if (cfgSize >= 36 && cfgOff + 36 <= hdrEnd) {
            int wDp = u16(data, cfgOff + 32);
            int hDp = u16(data, cfgOff + 34);
            if (wDp > 420 || hDp > 740) return -1;
        }

        // Locale scoring (en-US active)
        int localeBonus = 400;
        if (cfgSize >= 12 && cfgOff + 12 <= hdrEnd) {
            int l0 = data[cfgOff + 8] & 0xFF;
            int l1 = data[cfgOff + 9] & 0xFF;
            int c0 = data[cfgOff + 10] & 0xFF;
            int c1 = data[cfgOff + 11] & 0xFF;
            if (l0 != 0) {
                if (l0 == 'e' && l1 == 'n') {
                    if (c0 == 0 || (c0 == 'U' && c1 == 'S')) localeBonus = 500;
                    else localeBonus = 300;
                } else {
                    return -1; // non-English locale
                }
            }
        }

        int night = uiMode & 0x30;
        if (night == 0x20) {
            // UI_MODE_NIGHT_YES: fallback only if no default/light config exists
            return Math.min(99, sdk);
        }

        int orient = 0;
        if (cfgSize >= 16 && cfgOff + 13 <= hdrEnd) {
            orient = data[cfgOff + 12] & 0xFF;
        }
        if (orient == 2) {
            // Landscape: fallback only if no default/portrait config exists
            return 100 + Math.min(99, sdk);
        }

        int score = 100000;
        if (night == 0x10) score += 1000; // explicit notnight
        if (orient == 1) score += 1000;   // explicit port
        score += localeBonus;

        // Density scoring for drawables/mipmaps (prefer vector anydpi > nodpi > xhdpi/xxhdpi/hdpi/mdpi > ldpi)
        if (("drawable".equals(typeName) || "mipmap".equals(typeName)) && cfgSize >= 16 && cfgOff + 16 <= hdrEnd) {
            int dpi = u16(data, cfgOff + 14);
            if (dpi == 0xFFFE) score += 800;      // DENSITY_ANY (vector XMLs)
            else if (dpi == 0xFFFF) score += 600; // DENSITY_NONE (nodpi)
            else if (dpi == 320) score += 500;    // xhdpi
            else if (dpi == 480) score += 480;    // xxhdpi
            else if (dpi == 240) score += 450;    // hdpi
            else if (dpi == 160) score += 400;    // mdpi
            else if (dpi == 640) score += 350;    // xxxhdpi
            else if (dpi == 0) score += 300;      // default
            else if (dpi == 120) score += 100;    // ldpi
            else score += 250;
        }

        // Prefer closest compatible swDp (<= 420) and highest compatible SDK (<= 34)
        score += (swDp / 10) * 40;
        score += sdk;
        return score;
    }

    /** Parse one or more resources.arsc tables (base + split APKs) with full ResTable_config scoring. */
    public static void parseResourcesArscAll(List<byte[]> arscList, Map<Integer, String> stringsOut,
                                             Map<Integer, Integer> intsOut, Map<Integer, String> namesOut,
                                             Map<Integer, Integer> typesOut,
                                             Map<Integer, String[]> stringArraysOut,
                                             Map<Integer, int[]> intArraysOut,
                                             Map<Integer, StyleBag> stylesOut,
                                             Map<Integer, String> typeNamesOut) {
        if (arscList == null || arscList.isEmpty()) return;
        Map<Integer, Integer> refs = new HashMap<>();
        Map<Integer, RawArrayBag> rawArrays = (stringArraysOut != null || intArraysOut != null)
            ? new HashMap<Integer, RawArrayBag>() : null;
        Map<Integer, Integer> entryScores = new HashMap<>();
        Map<Integer, Integer> styleAliases = (stylesOut != null) ? new HashMap<Integer, Integer>() : null;

        for (byte[] data : arscList) {
            if (data == null || data.length < 12) continue;
            if (u16(data, 0) != 0x0002) continue; // RES_TABLE_TYPE
            int pos = u16(data, 2);
            String[] globalStrings = new String[0];

            while (pos >= 0 && pos + 8 <= data.length) {
                int type = u16(data, pos);
                int hdrSize = u16(data, pos + 2);
                int chunkSize = u32(data, pos + 4);
                if (chunkSize < 8 || (long) pos + (long) chunkSize > (long) data.length) break;

                if (type == 0x0001) { // global string pool
                    if (chunkSize >= 28) globalStrings = parseStringPool(data, pos);
                } else if (type == 0x0200) { // RES_TABLE_PACKAGE_TYPE
                    if (hdrSize < 12 || hdrSize > chunkSize) { pos += chunkSize; continue; }
                    int pkgId = u32(data, pos + 8);
                    int typeStringsOff = (hdrSize >= 272) ? u32(data, pos + 268) : 0;
                    int keyStringsOff = (hdrSize >= 280) ? u32(data, pos + 276) : 0;
                    String[] typeStrings = new String[0];
                    if (typeStringsOff > 0 && (long) typeStringsOff + 28L <= (long) chunkSize
                            && u16(data, pos + typeStringsOff) == 0x0001) {
                        typeStrings = parseStringPool(data, pos + typeStringsOff);
                    }
                    String[] keyStrings = new String[0];
                    if (keyStringsOff > 0 && (long) keyStringsOff + 28L <= (long) chunkSize
                            && u16(data, pos + keyStringsOff) == 0x0001) {
                        keyStrings = parseStringPool(data, pos + keyStringsOff);
                    }
                    int sub = pos + hdrSize;
                    int pkgEnd = pos + chunkSize;
                    while (sub >= pos && sub + 8 <= pkgEnd) {
                        int st = u16(data, sub);
                        int sh = u16(data, sub + 2);
                        int ss = u32(data, sub + 4);
                        if (ss < 8 || (long) sub + (long) ss > (long) pkgEnd) break;
                        if (st == 0x0201 && ss >= 20 && sh >= 20 && sh <= ss) { // RES_TABLE_TYPE_TYPE
                            int typeId = data[sub + 8] & 0xFF;
                            int typeFlags = data[sub + 9] & 0xFF;
                            boolean isSparse = (typeFlags & 1) != 0;
                            boolean isOffset16 = (typeFlags & 2) != 0;
                            String typeName = (typeId >= 1 && typeId <= typeStrings.length)
                                ? typeStrings[typeId - 1] : null;
                            boolean isArrayType = "array".equals(typeName);
                            boolean isStyleType = "style".equals(typeName);
                            int cfgScore = scoreResConfig(data, sub + 20, sub + sh, typeName);
                            int entryCount = u32(data, sub + 12);
                            int entriesStart = u32(data, sub + 16);
                            if (entryCount < 0 || entriesStart < sh || entriesStart > ss) {
                                sub += ss;
                                continue;
                            }
                            int offsetsBase = sub + sh;
                            int entriesBase = sub + entriesStart;
                            int subEnd = sub + ss;
                            for (int i = 0; i < entryCount; i++) {
                                int entryIdx = i;
                                int off;
                                if (isSparse) {
                                    if ((long) offsetsBase + (long) i * 4L + 4L > (long) subEnd) break;
                                    entryIdx = u16(data, offsetsBase + i * 4);
                                    off = u16(data, offsetsBase + i * 4 + 2) * 4;
                                } else if (isOffset16) {
                                    if ((long) offsetsBase + (long) i * 2L + 2L > (long) subEnd) break;
                                    int raw16 = u16(data, offsetsBase + i * 2);
                                    if (raw16 == 0xFFFF) continue;
                                    off = raw16 * 4;
                                } else {
                                    if ((long) offsetsBase + (long) i * 4L + 4L > (long) subEnd) break;
                                    off = u32(data, offsetsBase + i * 4);
                                    if (off < 0) continue;
                                }
                                long epL = (long) entriesBase + (long) off;
                                if (epL < (long) entriesBase || epL + 8L > (long) subEnd) continue;
                                int ep = (int) epL;
                                int eSize = u16(data, ep);
                                int eFlags = u16(data, ep + 2);
                                int resId = (pkgId << 24) | (typeId << 16) | (entryIdx & 0xFFFF);
                                int keyIdx;
                                int valType = -1;
                                int valData = 0;
                                boolean isCompact = (eFlags & 0x0008) != 0;
                                if (isCompact) {
                                    keyIdx = eSize;
                                    valType = (eFlags >>> 8) & 0xFF;
                                    valData = u32(data, ep + 4);
                                } else {
                                    keyIdx = u32(data, ep + 4);
                                    if ((eFlags & 1) == 0 && (long) ep + (long) eSize + 8L <= (long) subEnd) {
                                        valType = data[ep + eSize + 3] & 0xFF;
                                        valData = u32(data, ep + eSize + 4);
                                    }
                                }
                                // Always record entry name & resource type name regardless of config score
                                if (namesOut != null && keyIdx >= 0 && keyIdx < keyStrings.length) {
                                    namesOut.putIfAbsent(resId, keyStrings[keyIdx]);
                                }
                                if (typeNamesOut != null && typeName != null) {
                                    typeNamesOut.putIfAbsent(resId, typeName);
                                }
                                if (cfgScore < 0) continue;
                                Integer prevScore = entryScores.get(resId);
                                if (prevScore != null && cfgScore <= prevScore.intValue()) continue;

                                if (!isCompact && (eFlags & 1) != 0) {
                                    if (isArrayType && rawArrays != null
                                            && eSize >= 16 && (long) ep + 16L <= (long) subEnd) {
                                        int mCount = u32(data, ep + 12);
                                        if (mCount > 0 && mCount <= 4096
                                                && (long) ep + (long) eSize + (long) mCount * 12L <= (long) subEnd) {
                                            RawArrayBag bag = new RawArrayBag(mCount);
                                            for (int j = 0; j < mCount; j++) {
                                                int mp = ep + eSize + j * 12;
                                                int it = data[mp + 7] & 0xFF;
                                                int id = u32(data, mp + 8);
                                                bag.types[j] = it;
                                                bag.data[j] = id;
                                                if (it == TYPE_STRING && id >= 0 && id < globalStrings.length) {
                                                    bag.directStrings[j] = globalStrings[id];
                                                }
                                            }
                                            rawArrays.put(resId, bag);
                                            refs.remove(resId);
                                            entryScores.put(resId, Integer.valueOf(cfgScore));
                                        }
                                    } else if (isStyleType && stylesOut != null
                                            && eSize >= 16 && (long) ep + 16L <= (long) subEnd) {
                                        int parent = u32(data, ep + 8);
                                        int mCount = u32(data, ep + 12);
                                        if (mCount >= 0 && mCount <= 4096
                                                && (long) ep + (long) eSize + (long) mCount * 12L <= (long) subEnd) {
                                            int[] attrIds = new int[mCount];
                                            int[] mTypes = new int[mCount];
                                            int[] mData = new int[mCount];
                                            String[] mStrs = new String[mCount];
                                            for (int j = 0; j < mCount; j++) {
                                                int mp = ep + eSize + j * 12;
                                                attrIds[j] = u32(data, mp);
                                                int it = data[mp + 7] & 0xFF;
                                                int id = u32(data, mp + 8);
                                                mTypes[j] = it;
                                                mData[j] = id;
                                                if (it == TYPE_STRING && id >= 0 && id < globalStrings.length) {
                                                    mStrs[j] = globalStrings[id];
                                                }
                                            }
                                            stylesOut.put(resId, new StyleBag(parent, attrIds, mTypes, mData, mStrs));
                                            if (styleAliases != null) styleAliases.remove(resId);
                                            refs.remove(resId);
                                            entryScores.put(resId, Integer.valueOf(cfgScore));
                                        }
                                    }
                                    continue;
                                }

                                if (valType == TYPE_STRING && valData >= 0 && valData < globalStrings.length) {
                                    if (stringsOut != null) stringsOut.put(resId, globalStrings[valData]);
                                    if (intsOut != null) intsOut.remove(resId);
                                    if (typesOut != null) typesOut.put(resId, valType);
                                    refs.remove(resId);
                                    entryScores.put(resId, Integer.valueOf(cfgScore));
                                } else if (valType == TYPE_REFERENCE && valData != 0) {
                                    if (isStyleType && styleAliases != null) {
                                        styleAliases.put(resId, Integer.valueOf(valData));
                                        stylesOut.remove(resId);
                                    }
                                    if (stringsOut != null) stringsOut.remove(resId);
                                    if (intsOut != null) intsOut.remove(resId);
                                    if (typesOut != null) typesOut.remove(resId);
                                    refs.put(resId, valData);
                                    entryScores.put(resId, Integer.valueOf(cfgScore));
                                } else if (valType == 0x02 && valData != 0) {
                                    if (intsOut != null) intsOut.put(resId, valData);
                                    if (stringsOut != null) stringsOut.remove(resId);
                                    if (typesOut != null) typesOut.put(resId, valType);
                                    refs.remove(resId);
                                    entryScores.put(resId, Integer.valueOf(cfgScore));
                                } else if (valType == TYPE_FLOAT || valType == TYPE_DIMENSION || valType == 0x06
                                        || (valType >= 0x10 && valType <= 0x1f)) {
                                    if (intsOut != null) intsOut.put(resId, valData);
                                    if (stringsOut != null) stringsOut.remove(resId);
                                    if (typesOut != null) typesOut.put(resId, valType);
                                    refs.remove(resId);
                                    entryScores.put(resId, Integer.valueOf(cfgScore));
                                }
                            }
                        }
                        sub += ss;
                    }
                }
                pos += chunkSize;
            }
        }

        // Resolve transitive TYPE_REFERENCE aliases across all loaded ARSC tables.
        for (Map.Entry<Integer, Integer> e : refs.entrySet()) {
            int resId = e.getKey();
            int target = e.getValue();
            for (int depth = 0; depth < 8 && refs.containsKey(target); depth++) {
                int next = refs.get(target);
                if (next == target || next == resId) break;
                target = next;
            }
            if (stringsOut != null && !stringsOut.containsKey(resId) && stringsOut.containsKey(target)) {
                stringsOut.put(resId, stringsOut.get(target));
            }
            if (intsOut != null && !intsOut.containsKey(resId) && intsOut.containsKey(target)) {
                intsOut.put(resId, intsOut.get(target));
            }
            if (typesOut != null && !typesOut.containsKey(resId) && typesOut.containsKey(target)) {
                typesOut.put(resId, typesOut.get(target));
            }
            if ((target >>> 16) == 0x0106) {
                boolean hasAny = (stringsOut != null && stringsOut.containsKey(resId))
                    || (intsOut != null && intsOut.containsKey(resId))
                    || (typesOut != null && typesOut.containsKey(resId));
                if (!hasAny) {
                    int sysCol = android.content.res.Resources.resolveAndroidSystemColor(target);
                    if (sysCol == Integer.MIN_VALUE) sysCol = 0xFF256CEB;
                    if (intsOut != null) intsOut.put(resId, sysCol);
                    if (typesOut != null) typesOut.put(resId, 0x1c); // TYPE_INT_COLOR_ARGB8
                }
            }
        }

        // Materialize resolved string-array and integer-array bags.
        if (rawArrays != null) {
            for (Map.Entry<Integer, RawArrayBag> e : rawArrays.entrySet()) {
                int resId = e.getKey();
                RawArrayBag bag = e.getValue();
                int n = bag.types.length;
                if (stringArraysOut != null && !stringArraysOut.containsKey(resId)) {
                    String[] sa = new String[n];
                    for (int j = 0; j < n; j++) {
                        int it = bag.types[j];
                        int id = bag.data[j];
                        if (bag.directStrings[j] != null) {
                            sa[j] = bag.directStrings[j];
                        } else if (it == TYPE_REFERENCE && stringsOut != null && stringsOut.containsKey(id)) {
                            sa[j] = stringsOut.get(id);
                        } else if (it == TYPE_REFERENCE && intsOut != null && intsOut.containsKey(id)) {
                            int iv = intsOut.get(id);
                            Integer rt = typesOut != null ? typesOut.get(id) : null;
                            sa[j] = (rt != null && rt == TYPE_INT_BOOLEAN)
                                ? (iv != 0 ? "true" : "false")
                                : String.valueOf(iv);
                        } else if (it == TYPE_INT_BOOLEAN) {
                            sa[j] = (id != 0) ? "true" : "false";
                        } else if (it >= 0x10 && it <= 0x1f) {
                            sa[j] = String.valueOf(id);
                        } else {
                            sa[j] = "";
                        }
                    }
                    stringArraysOut.put(resId, sa);
                }
                if (intArraysOut != null && !intArraysOut.containsKey(resId)) {
                    int[] ia = new int[n];
                    for (int j = 0; j < n; j++) {
                        int it = bag.types[j];
                        int id = bag.data[j];
                        if (it == TYPE_REFERENCE && intsOut != null && intsOut.containsKey(id)) {
                            ia[j] = intsOut.get(id);
                        } else if (it == TYPE_REFERENCE && (id >>> 16) == 0x0106) {
                            int sysCol = android.content.res.Resources.resolveAndroidSystemColor(id);
                            ia[j] = (sysCol != Integer.MIN_VALUE) ? sysCol : 0xFF256CEB;
                        } else if (it >= 0x10 && it <= 0x1f) {
                            ia[j] = id;
                        } else if (bag.directStrings[j] != null) {
                            try { ia[j] = Integer.parseInt(bag.directStrings[j].trim()); } catch (NumberFormatException ignored) {}
                        }
                    }
                    intArraysOut.put(resId, ia);
                }
            }

            // Propagate @array/alias -> @array/target references.
            for (Map.Entry<Integer, Integer> e : refs.entrySet()) {
                int resId = e.getKey();
                int target = e.getValue();
                for (int depth = 0; depth < 8 && refs.containsKey(target); depth++) {
                    int next = refs.get(target);
                    if (next == target || next == resId) break;
                    target = next;
                }
                if (stringArraysOut != null && !stringArraysOut.containsKey(resId) && stringArraysOut.containsKey(target)) {
                    stringArraysOut.put(resId, stringArraysOut.get(target));
                }
                if (intArraysOut != null && !intArraysOut.containsKey(resId) && intArraysOut.containsKey(target)) {
                    intArraysOut.put(resId, intArraysOut.get(target));
                }
            }
        }

        // Propagate @style/alias -> @style/target references (using config-scored aliases).
        if (stylesOut != null && !stylesOut.isEmpty() && styleAliases != null && !styleAliases.isEmpty()) {
            for (Map.Entry<Integer, Integer> e : styleAliases.entrySet()) {
                int resId = e.getKey();
                if (stylesOut.containsKey(resId)) continue;
                int target = e.getValue();
                for (int depth = 0; depth < 8 && styleAliases.containsKey(target); depth++) {
                    int next = styleAliases.get(target);
                    if (next == target || next == resId) break;
                    target = next;
                }
                if (stylesOut.containsKey(target)) {
                    stylesOut.put(resId, stylesOut.get(target));
                }
            }
        }
    }

    private static String resolveClassName(String pkg, String cls) {
        if (cls == null || cls.isEmpty()) return null;
        if (cls.startsWith(".")) return pkg + cls;
        if (cls.indexOf('.') < 0) return pkg + "." + cls;
        return cls;
    }

    private static String resolveAttrString(Attr a, Map<Integer, String> resStrings) {
        if (a == null) return null;
        if (a.valueType == TYPE_REFERENCE && resStrings != null && resStrings.containsKey(a.valueData)) {
            return resStrings.get(a.valueData);
        }
        return a.stringValue;
    }

    private static int resolveAttrInt(Attr a, Map<Integer, Integer> resInts, int def) {
        if (a == null) return def;
        if (a.valueType == TYPE_INT_DEC || a.valueType == TYPE_INT_HEX) {
            return a.valueData;
        }
        if (a.valueType == TYPE_REFERENCE && resInts != null && resInts.containsKey(a.valueData)) {
            return resInts.get(a.valueData);
        }
        if (a.stringValue != null && !a.stringValue.isEmpty()) {
            try { return Integer.parseInt(a.stringValue.trim()); } catch (NumberFormatException ignored) {}
        }
        return def;
    }

    private static boolean resolveAttrBoolean(Attr a, Map<Integer, Integer> resInts, boolean def) {
        if (a == null) return def;
        if (a.valueType == TYPE_INT_BOOLEAN || a.valueType == TYPE_INT_DEC || a.valueType == TYPE_INT_HEX) {
            return a.valueData != 0;
        }
        if (a.valueType == TYPE_REFERENCE && resInts != null && resInts.containsKey(a.valueData)) {
            return resInts.get(a.valueData) != 0;
        }
        if (a.stringValue != null) {
            if ("true".equalsIgnoreCase(a.stringValue)) return true;
            if ("false".equalsIgnoreCase(a.stringValue)) return false;
        }
        return def;
    }

    private static void parseMetaData(Node parent, Map<Integer, String> resStrings,
                                      Map<Integer, Integer> resInts, Map<Integer, Integer> resTypes,
                                      Map<String, Object> out) {
        for (Node c : parent.children) {
            if (!"meta-data".equals(c.tag)) continue;
            String key = resolveAttrString(c.attr("name"), resStrings);
            if (key == null || key.isEmpty()) continue;
            Attr resAttr = c.attr("resource");
            if (resAttr != null && resAttr.valueType == TYPE_REFERENCE && resAttr.valueData != 0) {
                out.put(key, Integer.valueOf(resAttr.valueData));
                continue;
            }
            Attr val = c.attr("value");
            if (val == null) continue;
            if (val.valueType == TYPE_STRING) {
                out.put(key, val.stringValue != null ? val.stringValue : "");
            } else if (val.valueType == TYPE_REFERENCE) {
                if (resStrings != null && resStrings.containsKey(val.valueData)) {
                    out.put(key, resStrings.get(val.valueData));
                } else if (resInts != null && resInts.containsKey(val.valueData)) {
                    int raw = resInts.get(val.valueData);
                    Integer rt = resTypes != null ? resTypes.get(val.valueData) : null;
                    if (rt != null && rt == TYPE_INT_BOOLEAN) {
                        out.put(key, Boolean.valueOf(raw != 0));
                    } else if (rt != null && rt == TYPE_FLOAT) {
                        out.put(key, Float.valueOf(Float.intBitsToFloat(raw)));
                    } else {
                        out.put(key, Integer.valueOf(raw));
                    }
                } else {
                    out.put(key, Integer.valueOf(val.valueData));
                }
            } else if (val.valueType == TYPE_INT_BOOLEAN) {
                out.put(key, Boolean.valueOf(val.valueData != 0));
            } else if (val.valueType == TYPE_FLOAT) {
                out.put(key, Float.valueOf(Float.intBitsToFloat(val.valueData)));
            } else if (val.valueType >= 0x10 && val.valueType <= 0x1f) {
                out.put(key, Integer.valueOf(val.valueData));
            } else if (val.stringValue != null) {
                out.put(key, val.stringValue);
            }
        }
    }

    public static ManifestInfo parseManifest(byte[] axmlBytes, Map<Integer, String> resStrings) {
        return parseManifest(axmlBytes, resStrings, null, null);
    }

    public static ManifestInfo parseManifest(byte[] axmlBytes, Map<Integer, String> resStrings,
                                             Map<Integer, Integer> resInts) {
        return parseManifest(axmlBytes, resStrings, resInts, null);
    }

    public static ManifestInfo parseManifest(byte[] axmlBytes, Map<Integer, String> resStrings,
                                             Map<Integer, Integer> resInts, Map<Integer, Integer> resTypes) {
        ManifestInfo info = new ManifestInfo();
        Node root = parseXml(axmlBytes);
        if (root == null) return info;
        String pkg = root.attrString("package");
        if (pkg != null && !pkg.isEmpty()) info.packageName = pkg;
        info.versionCode = root.attrInt("versionCode", 1);
        String vn = root.attrString("versionName");
        if (vn != null && !vn.isEmpty()) info.versionName = vn;

        String firstActivity = null;
        for (Node child : root.children) {
            if (!"application".equals(child.tag)) continue;
            Attr lbl = child.attr("label");
            if (lbl != null) {
                if (lbl.stringValue != null && !lbl.stringValue.isEmpty()) {
                    info.appLabel = lbl.stringValue;
                } else if (lbl.valueType == TYPE_REFERENCE) {
                    info.appLabelResId = lbl.valueData;
                    if (resStrings != null && resStrings.containsKey(lbl.valueData)) {
                        info.appLabel = resStrings.get(lbl.valueData);
                    }
                }
            }
            String appCls = child.attrString("name");
            if (appCls != null && !appCls.isEmpty()) {
                info.applicationClass = resolveClassName(info.packageName, appCls);
            }
            Attr appTheme = child.attr("theme");
            if (appTheme != null && appTheme.valueType == TYPE_REFERENCE && appTheme.valueData != 0) {
                info.appThemeResId = appTheme.valueData;
            }
            parseMetaData(child, resStrings, resInts, resTypes, info.appMetaData);
            for (Node comp : child.children) {
                if ("provider".equals(comp.tag)) {
                    String pname = resolveClassName(info.packageName, comp.attrString("name"));
                    if (pname != null) {
                        String auth = resolveAttrString(comp.attr("authorities"), resStrings);
                        int initOrder = resolveAttrInt(comp.attr("initOrder"), resInts, 0);
                        boolean enabled = resolveAttrBoolean(comp.attr("enabled"), resInts, true);
                        boolean exported = resolveAttrBoolean(comp.attr("exported"), resInts, false);
                        boolean grantUriPermissions = resolveAttrBoolean(comp.attr("grantUriPermissions"), resInts, false);
                        ProviderEntry pe = new ProviderEntry(pname, auth, initOrder, enabled, exported, grantUriPermissions);
                        parseMetaData(comp, resStrings, resInts, resTypes, pe.metaData);
                        info.providers.add(pe);
                    }
                    continue;
                }
                if ("service".equals(comp.tag)) {
                    String sname = resolveClassName(info.packageName, comp.attrString("name"));
                    if (sname != null) {
                        ServiceEntry se = new ServiceEntry(sname);
                        parseMetaData(comp, resStrings, resInts, resTypes, se.metaData);
                        for (Node f : comp.children) {
                            if (!"intent-filter".equals(f.tag)) continue;
                            for (Node item : f.children) {
                                String n = item.attrString("name");
                                if ("action".equals(item.tag) && n != null && !n.isEmpty()) {
                                    se.actions.add(n);
                                }
                            }
                        }
                        info.services.add(se);
                    }
                    continue;
                }
                if (!"activity".equals(comp.tag) && !"activity-alias".equals(comp.tag)) continue;
                String name = comp.attrString("activity-alias".equals(comp.tag) ? "targetActivity" : "name");
                String full = resolveClassName(info.packageName, name);
                if (firstActivity == null && full != null) firstActivity = full;
                if (full != null) {
                    Attr actTheme = comp.attr("theme");
                    if (actTheme != null && actTheme.valueType == TYPE_REFERENCE && actTheme.valueData != 0) {
                        info.activityThemes.put(full, Integer.valueOf(actTheme.valueData));
                    }
                }
                boolean hasMain = false, hasLauncher = false;
                for (Node f : comp.children) {
                    if (!"intent-filter".equals(f.tag)) continue;
                    for (Node item : f.children) {
                        String n = item.attrString("name");
                        if ("action".equals(item.tag) && "android.intent.action.MAIN".equals(n)) hasMain = true;
                        if ("category".equals(item.tag) && "android.intent.category.LAUNCHER".equals(n)) hasLauncher = true;
                        if ("data".equals(item.tag)) {
                            String host = resolveAttrString(item.attr("host"), resStrings);
                            if (host != null && !host.isEmpty() && !info.hosts.contains(host)) {
                                info.hosts.add(host);
                            }
                        }
                    }
                }
                if (info.mainActivity == null && hasMain && hasLauncher && full != null) {
                    info.mainActivity = full;
                }
            }
        }
        if (info.mainActivity == null) info.mainActivity = firstActivity;
        return info;
    }
}
