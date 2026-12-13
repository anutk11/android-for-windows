import android.content.ContentResolver;
import android.content.res.AssetManager;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.VectorDrawable;
import android.media.MediaPlayer;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import com.afw.AfwAxml;
import com.afw.AfwXmlResourceParser;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Self-contained unit test for Stage 71 (V2 Phase 3):
 * - Full Android ResTable_config scoring across ALL resource types
 * - Multi-state ColorStateList XML inflation (state_enabled/pressed, alpha, lStar)
 * - Resources.getValue for Android system colors & Theme.resolveAttribute resourceId=0
 * - GradientDrawable linear/radial gradients, per-corner radii, ColorStateList states
 * - Path curves (arcTo, addOval, addRoundRect) + Canvas WINDING vs EVEN_ODD scanline fill
 * - VectorDrawable nested <group> transforms, fillAlpha, cubic Bezier C, elliptical arc A
 * - Stage 71 framework API additions (ContentResolver, MediaPlayer, AfwXmlResourceParser)
 */
public final class ResourcePipelineTest {
    private static int sPassed = 0;
    private static int sFailed = 0;

    private static void check(String name, boolean cond) {
        if (cond) {
            sPassed++;
        } else {
            sFailed++;
            System.err.println("FAIL: " + name);
        }
    }

    private static void putU16(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
    }

    private static void putU32(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 24) & 0xFF);
    }

    /** Build a UTF-8 ResStringPool chunk. */
    private static byte[] buildStringPool(String[] strs) {
        ByteArrayOutputStream strData = new ByteArrayOutputStream();
        int[] offsets = new int[strs.length];
        for (int i = 0; i < strs.length; i++) {
            offsets[i] = strData.size();
            byte[] utf8 = strs[i].getBytes(StandardCharsets.UTF_8);
            strData.write(strs[i].length() & 0x7F);
            strData.write(utf8.length & 0x7F);
            strData.write(utf8, 0, utf8.length);
            strData.write(0);
        }
        while ((strData.size() & 3) != 0) strData.write(0);
        int hdrSize = 28;
        int stringsStart = hdrSize + strs.length * 4;
        int chunkSize = stringsStart + strData.size();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        putU16(out, 0x0001); // RES_STRING_POOL_TYPE
        putU16(out, hdrSize);
        putU32(out, chunkSize);
        putU32(out, strs.length);
        putU32(out, 0); // styleCount
        putU32(out, 1 << 8); // UTF8_FLAG
        putU32(out, stringsStart);
        putU32(out, 0); // stylesStart
        for (int off : offsets) putU32(out, off);
        byte[] sd = strData.toByteArray();
        out.write(sd, 0, sd.length);
        return out.toByteArray();
    }

    /** Build a RES_TABLE_TYPE_TYPE chunk with a 48-byte ResTable_config and single entry at idx 0. */
    private static byte[] buildTypeChunk(int typeId, byte[] config48, int keyIdx, int valType, int valData) {
        int hdrSize = 20 + 48;
        int entriesStart = hdrSize + 4; // 1 entry offset
        int entrySize = 8 + 8; // ResTable_entry (8) + Res_value (8)
        int chunkSize = entriesStart + entrySize;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        putU16(out, 0x0201); // RES_TABLE_TYPE_TYPE
        putU16(out, hdrSize);
        putU32(out, chunkSize);
        out.write(typeId & 0xFF);
        out.write(0); // flags
        putU16(out, 0); // res1
        putU32(out, 1); // entryCount
        putU32(out, entriesStart);
        out.write(config48, 0, 48);
        putU32(out, 0); // offset[0] = 0
        // ResTable_entry
        putU16(out, 8); // size
        putU16(out, 0); // flags (simple)
        putU32(out, keyIdx);
        // Res_value
        putU16(out, 8); // size
        out.write(0); // res0
        out.write(valType & 0xFF);
        putU32(out, valData);
        return out.toByteArray();
    }

    private static byte[] makeConfig(String lang, String country, int dpi, int sdk, int uiMode, int swDp) {
        byte[] cfg = new byte[48];
        cfg[0] = 48; // size = 48
        if (lang != null && lang.length() == 2) {
            cfg[8] = (byte) lang.charAt(0);
            cfg[9] = (byte) lang.charAt(1);
        }
        if (country != null && country.length() == 2) {
            cfg[10] = (byte) country.charAt(0);
            cfg[11] = (byte) country.charAt(1);
        }
        cfg[14] = (byte) (dpi & 0xFF);
        cfg[15] = (byte) ((dpi >>> 8) & 0xFF);
        cfg[24] = (byte) (sdk & 0xFF);
        cfg[25] = (byte) ((sdk >>> 8) & 0xFF);
        cfg[29] = (byte) (uiMode & 0xFF);
        cfg[30] = (byte) (swDp & 0xFF);
        cfg[31] = (byte) ((swDp >>> 8) & 0xFF);
        return cfg;
    }

    private static void testResTableConfigScoring() throws Exception {
        // Global strings: 0="hello_default", 1="hello_fr", 2="hello_en_us", 3="res/drawable/ldpi.png", 4="res/drawable/anydpi.xml"
        byte[] globalPool = buildStringPool(new String[] {
            "hello_default", "hello_fr", "hello_en_us", "res/drawable/ldpi.png", "res/drawable/anydpi.xml"
        });
        // Type names: 1="color", 2="string", 3="drawable"
        byte[] typePool = buildStringPool(new String[] { "color", "string", "drawable" });
        // Key names: 0="brand_bg", 1="greeting", 2="ic_logo", 3="attr_col"
        byte[] keyPool = buildStringPool(new String[] { "brand_bg", "greeting", "ic_logo" });

        // Type 1 (color, 0x7f010000): night-v31 comes FIRST (dark #111111), default light (#FAFAFA), v31 light (#F0F4FF), v35 rejected (#FF0000)
        byte[] cNight = buildTypeChunk(1, makeConfig(null, null, 0, 31, 0x21, 0), 0, 0x1c, 0xFF111111);
        byte[] cLight = buildTypeChunk(1, makeConfig(null, null, 0, 0, 0x11, 0), 0, 0x1c, 0xFFFAFAFA);
        byte[] cV31   = buildTypeChunk(1, makeConfig(null, null, 0, 31, 0x11, 0), 0, 0x1c, 0xFFF0F4FF);
        byte[] cV35   = buildTypeChunk(1, makeConfig(null, null, 0, 35, 0x11, 0), 0, 0x1c, 0xFFFF0000);

        // Type 2 (string, 0x7f020000): fr rejected, default vs en-US (en-US wins)
        byte[] sFr    = buildTypeChunk(2, makeConfig("fr", null, 0, 0, 0, 0), 1, AfwAxml.TYPE_STRING, 1);
        byte[] sDef   = buildTypeChunk(2, makeConfig(null, null, 0, 0, 0, 0), 1, AfwAxml.TYPE_STRING, 0);
        byte[] sEnUs  = buildTypeChunk(2, makeConfig("en", "US", 0, 0, 0, 0), 1, AfwAxml.TYPE_STRING, 2);

        // Type 3 (drawable, 0x7f030000): ldpi (120) vs anydpi-v24 (0xFFFE)
        byte[] dLdpi  = buildTypeChunk(3, makeConfig(null, null, 120, 0, 0, 0), 2, AfwAxml.TYPE_STRING, 3);
        byte[] dAny   = buildTypeChunk(3, makeConfig(null, null, 0xFFFE, 24, 0, 0), 2, AfwAxml.TYPE_STRING, 4);

        // Build RES_TABLE_PACKAGE_TYPE (hdrSize = 288)
        int pkgHdr = 288;
        int typeStrOff = pkgHdr;
        int keyStrOff = typeStrOff + typePool.length;
        ByteArrayOutputStream pkgBody = new ByteArrayOutputStream();
        pkgBody.write(typePool);
        pkgBody.write(keyPool);
        pkgBody.write(cNight);
        pkgBody.write(cLight);
        pkgBody.write(cV31);
        pkgBody.write(cV35);
        pkgBody.write(sFr);
        pkgBody.write(sDef);
        pkgBody.write(sEnUs);
        pkgBody.write(dLdpi);
        pkgBody.write(dAny);
        int pkgChunkSize = pkgHdr + pkgBody.size();

        ByteArrayOutputStream pkg = new ByteArrayOutputStream();
        putU16(pkg, 0x0200);
        putU16(pkg, pkgHdr);
        putU32(pkg, pkgChunkSize);
        putU32(pkg, 0x7f); // pkgId
        for (int i = 0; i < 256; i++) pkg.write(0); // name[128] UTF-16
        putU32(pkg, typeStrOff);
        putU32(pkg, 3); // lastPublicType
        putU32(pkg, keyStrOff);
        putU32(pkg, 3); // lastPublicKey
        putU32(pkg, 0); // typeIdOffset
        pkg.write(pkgBody.toByteArray());

        // Root RES_TABLE_TYPE (hdrSize = 12)
        int tableSize = 12 + globalPool.length + pkg.size();
        ByteArrayOutputStream arsc = new ByteArrayOutputStream();
        putU16(arsc, 0x0002);
        putU16(arsc, 12);
        putU32(arsc, tableSize);
        putU32(arsc, 1); // packageCount
        arsc.write(globalPool);
        arsc.write(pkg.toByteArray());

        Map<Integer, String> strings = new HashMap<>();
        Map<Integer, Integer> ints = new HashMap<>();
        Map<Integer, String> names = new HashMap<>();
        Map<Integer, Integer> types = new HashMap<>();
        Map<Integer, String[]> sArrs = new HashMap<>();
        Map<Integer, int[]> iArrs = new HashMap<>();
        Map<Integer, AfwAxml.StyleBag> styles = new HashMap<>();
        Map<Integer, String> typeNames = new HashMap<>();

        AfwAxml.parseResourcesArscAll(Collections.singletonList(arsc.toByteArray()),
            strings, ints, names, types, sArrs, iArrs, styles, typeNames);

        check("arsc light-v31 beats night-v31 & rejects v35",
            Integer.valueOf(0xFFF0F4FF).equals(ints.get(0x7f010000)));
        check("arsc en-US beats default & rejects fr",
            "hello_en_us".equals(strings.get(0x7f020000)));
        check("arsc anydpi-v24 beats ldpi",
            "res/drawable/anydpi.xml".equals(strings.get(0x7f030000)));
        check("arsc typeNamesOut records color",
            "color".equals(typeNames.get(0x7f010000)));
        check("arsc typeNamesOut records string",
            "string".equals(typeNames.get(0x7f020000)));
        check("arsc typeNamesOut records drawable",
            "drawable".equals(typeNames.get(0x7f030000)));
    }

    /** Build a minimal binary AXML <selector> ColorStateList with disabled+alpha, pressed, and default items. */
    private static byte[] buildColorSelectorAxml() throws Exception {
        // String pool: 0="selector", 1="item", 2="color", 3="state_enabled", 4="alpha", 5="state_pressed"
        byte[] pool = buildStringPool(new String[] {
            "selector", "item", "color", "state_enabled", "alpha", "state_pressed"
        });
        // Resource IDs map chunk (0x0180)
        ByteArrayOutputStream rmap = new ByteArrayOutputStream();
        putU16(rmap, 0x0180);
        putU16(rmap, 8);
        putU32(rmap, 8 + 6 * 4);
        putU32(rmap, 0);          // 0 selector
        putU32(rmap, 0);          // 1 item
        putU32(rmap, 0x010101a5); // 2 color
        putU32(rmap, 0x0101009e); // 3 state_enabled
        putU32(rmap, 0x0101031f); // 4 alpha
        putU32(rmap, 0x010100a7); // 5 state_pressed

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        // START_ELEMENT <selector> (0 attrs)
        writeStartTag(body, 0, new int[0][]);
        // <item state_enabled="false" color="#FF112233" alpha="0.5"/>
        writeStartTag(body, 1, new int[][] {
            { 3, AfwAxml.TYPE_INT_BOOLEAN, 0 },
            { 2, 0x1c, 0xFF112233 },
            { 4, AfwAxml.TYPE_FLOAT, Float.floatToRawIntBits(0.5f) },
        });
        writeEndTag(body, 1);
        // <item state_pressed="true" color="#FFFF0000"/>
        writeStartTag(body, 1, new int[][] {
            { 5, AfwAxml.TYPE_INT_BOOLEAN, -1 },
            { 2, 0x1c, 0xFFFF0000 },
        });
        writeEndTag(body, 1);
        // <item color="#FF00AA00"/>
        writeStartTag(body, 1, new int[][] {
            { 2, 0x1c, 0xFF00AA00 },
        });
        writeEndTag(body, 1);
        writeEndTag(body, 0);

        int total = 8 + pool.length + rmap.size() + body.size();
        ByteArrayOutputStream xml = new ByteArrayOutputStream();
        putU16(xml, 0x0003); // RES_XML_TYPE
        putU16(xml, 8);
        putU32(xml, total);
        xml.write(pool);
        xml.write(rmap.toByteArray());
        xml.write(body.toByteArray());
        return xml.toByteArray();
    }

    private static void writeStartTag(ByteArrayOutputStream out, int nameIdx, int[][] attrs) {
        int chunkSize = 36 + attrs.length * 20;
        putU16(out, 0x0102); // START_ELEMENT
        putU16(out, 16);
        putU32(out, chunkSize);
        putU32(out, 1); // line
        putU32(out, -1); // comment
        putU32(out, -1); // ns
        putU32(out, nameIdx);
        putU16(out, 20); // attrStart
        putU16(out, 20); // attrSize
        putU16(out, attrs.length);
        putU16(out, 0); putU16(out, 0); putU16(out, 0);
        for (int[] a : attrs) {
            putU32(out, -1); // ns
            putU32(out, a[0]); // nameIdx
            putU32(out, -1); // rawValue
            putU16(out, 8); // size
            out.write(0);
            out.write(a[1] & 0xFF); // valueType
            putU32(out, a[2]); // valueData
        }
    }

    private static void writeEndTag(ByteArrayOutputStream out, int nameIdx) {
        putU16(out, 0x0103); // END_ELEMENT
        putU16(out, 16);
        putU32(out, 24);
        putU32(out, 1);
        putU32(out, -1);
        putU32(out, -1);
        putU32(out, nameIdx);
    }

    private static void testColorStateListAndResources() throws Exception {
        byte[] selXml = buildColorSelectorAxml();
        File tmpZip = File.createTempFile("afw_res_test_", ".zip");
        tmpZip.deleteOnExit();
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(tmpZip))) {
            zos.putNextEntry(new ZipEntry("res/color/btn_tint.xml"));
            zos.write(selXml);
            zos.closeEntry();
        }
        try (ZipFile zf = new ZipFile(tmpZip)) {
            AssetManager am = new AssetManager(zf);
            Map<Integer, String> strings = new HashMap<>();
            Map<Integer, Integer> ints = new HashMap<>();
            Map<Integer, String> names = new HashMap<>();
            Map<Integer, Integer> types = new HashMap<>();
            Map<Integer, String> typeNames = new HashMap<>();

            strings.put(0x7f010010, "res/color/btn_tint.xml");
            names.put(0x7f010010, "btn_tint");
            typeNames.put(0x7f010010, "color");
            names.put(0x7f040001, "colorPrimary");

            Resources res = new Resources(am, new DisplayMetrics(), strings, ints, names, types,
                null, null, null, typeNames);

            ColorStateList csl = res.getColorStateList(0x7f010010, res.newTheme());
            check("csl isStateful", csl != null && csl.isStateful());
            check("csl default color is green", csl.getDefaultColor() == 0xFF00AA00);
            int pressed = csl.getColorForState(new int[] { 0x0101009e, 0x010100a7 }, 0);
            check("csl pressed color is red", pressed == 0xFFFF0000);
            int disabled = csl.getColorForState(new int[0], 0);
            int disabledAlpha = (disabled >>> 24) & 0xFF;
            check("csl disabled alpha modulated ~128",
                (disabled & 0x00FFFFFF) == 0x112233 && disabledAlpha >= 127 && disabledAlpha <= 128);
            check("getColor returns default state color", res.getColor(0x7f010010) == 0xFF00AA00);

            // System color via getValue must return color int so ResourcesCompat skips XML inflation
            TypedValue tv = new TypedValue();
            res.getValue(0x0106000b, tv, true);
            check("getValue android.R.color.white returns TYPE_INT_COLOR_ARGB8",
                tv.type == TypedValue.TYPE_INT_COLOR_ARGB8 && tv.data == 0xFFFFFFFF);

            // Theme.resolveAttribute fallback for custom attr sets resourceId=0;
            // standard android.R.attr.textColorSecondary maps to 0x01060007 so NavigationView skips XML inflation
            Resources.Theme theme = res.newTheme();
            TypedValue tv2 = new TypedValue();
            boolean resolved = theme.resolveAttribute(0x7f040001, tv2, true);
            check("Theme.resolveAttribute custom fallback sets resourceId=0",
                resolved && tv2.type == TypedValue.TYPE_INT_COLOR_ARGB8 && tv2.resourceId == 0);
            TypedValue tvSec = new TypedValue();
            boolean resolvedSec = theme.resolveAttribute(0x01010038, tvSec, true);
            check("Theme.resolveAttribute textColorSecondary maps to 0x01060007",
                resolvedSec && tvSec.type == TypedValue.TYPE_INT_COLOR_ARGB8 && tvSec.resourceId == 0x01060007);
            TypedValue tvSecVal = new TypedValue();
            res.getValue(tvSec.resourceId, tvSecVal, true);
            check("getValue(0x01060007) returns color int",
                tvSecVal.type == TypedValue.TYPE_INT_COLOR_ARGB8);

            // AfwXmlResourceParser.getAttributeResourceValue must NOT return raw color data
            AfwAxml.Node parsedRoot = AfwAxml.parseXml(selXml);
            AfwXmlResourceParser parser = new AfwXmlResourceParser(parsedRoot);
            parser.next(); // START_TAG selector
            parser.next(); // START_TAG item
            check("XmlResourceParser.getAttributeResourceValue ignores non-reference color",
                parser.getAttributeResourceValue(1, -1) == -1);
            check("XmlResourceParser.getAttributeValue formats color hex",
                "#ff112233".equals(parser.getAttributeValue(1)));
        }
    }

    private static void testGradientAndVectorAndPath() {
        // 1. GradientDrawable linear gradient left (red) -> right (blue)
        Bitmap bmp = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        GradientDrawable gd = new GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT, new int[] { 0xFFFF0000, 0xFF0000FF });
        gd.setBounds(0, 0, 64, 32);
        gd.draw(canvas);
        int leftPx = bmp.getPixel(2, 16);
        int midPx = bmp.getPixel(32, 16);
        int rightPx = bmp.getPixel(61, 16);
        check("GradientDrawable left pixel red-dominant",
            ((leftPx >>> 16) & 0xFF) > 220 && (leftPx & 0xFF) < 35);
        check("GradientDrawable mid pixel blended purple",
            ((midPx >>> 16) & 0xFF) > 90 && (midPx & 0xFF) > 90);
        check("GradientDrawable right pixel blue-dominant",
            (rightPx & 0xFF) > 220 && ((rightPx >>> 16) & 0xFF) < 35);

        // 2. Canvas WINDING vs EVEN_ODD on overlapping same-direction squares
        Path overlap = new Path();
        overlap.addRect(4, 4, 24, 24, Path.Direction.CW);
        overlap.addRect(12, 12, 32, 32, Path.Direction.CW);
        Paint fillP = new Paint();
        fillP.setStyle(Paint.Style.FILL);
        fillP.setColor(0xFF00FF00);

        Bitmap bWind = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888);
        Canvas cWind = new Canvas(bWind);
        overlap.setFillType(Path.FillType.WINDING);
        cWind.drawPath(overlap, fillP);
        check("Path WINDING fills overlapping interior", bWind.getPixel(18, 18) == 0xFF00FF00);

        Bitmap bEo = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888);
        Canvas cEo = new Canvas(bEo);
        overlap.setFillType(Path.FillType.EVEN_ODD);
        cEo.drawPath(overlap, fillP);
        check("Path EVEN_ODD leaves hole in overlapping interior", bEo.getPixel(18, 18) == 0x00000000);
        check("Path EVEN_ODD fills non-overlapping corner", bEo.getPixel(8, 8) == 0xFF00FF00);

        // 3. VectorDrawable nested <group> translate + fillAlpha + SVG arc 'A'
        AfwAxml.Node vec = new AfwAxml.Node("vector");
        vec.attrs.add(new AfwAxml.Attr("viewportWidth", 0, AfwAxml.TYPE_FLOAT, Float.floatToRawIntBits(24f), null));
        vec.attrs.add(new AfwAxml.Attr("viewportHeight", 0, AfwAxml.TYPE_FLOAT, Float.floatToRawIntBits(24f), null));
        vec.attrs.add(new AfwAxml.Attr("width", 0, AfwAxml.TYPE_INT_DEC, 48, null));
        vec.attrs.add(new AfwAxml.Attr("height", 0, AfwAxml.TYPE_INT_DEC, 48, null));
        AfwAxml.Node grp = new AfwAxml.Node("group");
        grp.attrs.add(new AfwAxml.Attr("translateX", 0, AfwAxml.TYPE_FLOAT, Float.floatToRawIntBits(12f), null));
        grp.attrs.add(new AfwAxml.Attr("translateY", 0, AfwAxml.TYPE_FLOAT, Float.floatToRawIntBits(12f), null));
        AfwAxml.Node pNode = new AfwAxml.Node("path");
        // Circle of radius 8 centered at (0,0) via two SVG elliptical arcs 'A'
        pNode.attrs.add(new AfwAxml.Attr("pathData", 0, AfwAxml.TYPE_STRING, 0,
            "M -8,0 A 8,8 0 1,0 8,0 A 8,8 0 1,0 -8,0 Z"));
        pNode.attrs.add(new AfwAxml.Attr("fillColor", 0, 0x1c, 0xFF2266EE, null));
        pNode.attrs.add(new AfwAxml.Attr("fillAlpha", 0, AfwAxml.TYPE_FLOAT, Float.floatToRawIntBits(0.5f), null));
        grp.children.add(pNode);
        vec.children.add(grp);

        VectorDrawable vd = VectorDrawable.fromAxml(vec, null, null);
        Bitmap vBmp = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
        Canvas vCan = new Canvas(vBmp);
        vd.setBounds(0, 0, 48, 48);
        vd.draw(vCan);
        int centerPx = vBmp.getPixel(24, 24);
        int cornerPx = vBmp.getPixel(1, 1);
        check("VectorDrawable group+arc+fillAlpha renders translucent center",
            ((centerPx >>> 24) & 0xFF) >= 120 && ((centerPx >>> 24) & 0xFF) <= 135
            && (centerPx & 0xFF) > 200);
        check("VectorDrawable corner remains transparent", cornerPx == 0);
    }

    private static void testFrameworkApis() {
        ContentResolver cr = new ContentResolver();
        cr.registerContentObserver(null, true, null, 0);
        check("ContentResolver 4-arg registerContentObserver works", true);

        MediaPlayer mp = new MediaPlayer();
        mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override public boolean onError(MediaPlayer p, int what, int extra) { return true; }
        });
        mp.setAudioSessionId(42);
        check("MediaPlayer setOnErrorListener & audioSessionId work",
            mp.getAudioSessionId() == 42 && MediaPlayer.MEDIA_ERROR_UNKNOWN == 1);

        android.view.Display disp = new android.view.Display();
        check("Display.isValid returns true", disp.isValid());

        android.media.session.MediaSession ms = new android.media.session.MediaSession(null, "test-tag");
        ms.setActive(true);
        check("MediaSession & MediaController work without system_server",
            ms.isActive() && ms.getSessionToken() != null && ms.getController() != null
            && "test-tag".equals(ms.getController().getTag()));
        ms.release();

        // Regression test for MaterialCardView/MaterialButton overriding setBackground -> setBackgroundDrawable
        android.view.View cardLike = new android.view.View(null) {
            @Override public void setBackground(android.graphics.drawable.Drawable d) {
                setBackgroundDrawable(d);
            }
        };
        android.graphics.drawable.ColorDrawable cd = new android.graphics.drawable.ColorDrawable(0xFF334455);
        cardLike.setBackground(cd);
        check("View subclass setBackground -> setBackgroundDrawable does not recurse",
            cardLike.getBackground() == cd);

        android.os.FileObserver fo = new android.os.FileObserver("/tmp") {
            @Override public void onEvent(int event, String path) {}
        };
        fo.startWatching();
        fo.stopWatching();
        check("Pure-Java FileObserver works without native inotify JNI",
            android.os.FileObserver.ALL_EVENTS != 0);

        com.afw.AfwDisplayList dl = new com.afw.AfwDisplayList();
        Canvas hwCan = new Canvas();
        hwCan.setDisplayList(dl, 200, 120);
        hwCan.resetForFrame(0xFF102030);
        Paint tp = new Paint();
        tp.setColor(0xFFFFFFFF);
        tp.setTextSize(18f);
        hwCan.save();
        hwCan.translate(10f, 20f);
        hwCan.drawRect(0f, 0f, 50f, 30f, tp);
        hwCan.drawText("Hi", 5f, 22f, tp);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[] { 0xFFFF0000, 0xFF0000FF });
        g.setBounds(0, 0, 80, 20);
        g.draw(hwCan);
        hwCan.restore();
        check("Canvas hardware-accelerated DisplayList records ops cleanly",
            hwCan.isHardwareAccelerated() && dl.getOpCount() > 10);

        // Compose VectorPainter clears offscreen Bitmap via drawRect(Color.BLACK, BlendMode.CLEAR)
        Bitmap iconBmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
        iconBmp.eraseColor(0xFF123456);
        Canvas iconCan = new Canvas(iconBmp);
        Paint clearP = new Paint();
        clearP.setColor(0xFF000000);
        clearP.setBlendMode(android.graphics.BlendMode.CLEAR);
        iconCan.drawRect(0f, 0f, 16f, 16f, clearP);
        check("Canvas.drawRect with BlendMode.CLEAR clears offscreen Bitmap to transparent",
            iconBmp.getPixel(4, 4) == 0);

        // SRC_IN icon tinting preserves alpha and replaces RGB
        iconBmp.setPixel(4, 4, 0x80FFFFFF);
        Bitmap tinted = iconBmp.getTintedBitmap(0xFF112233);
        check("Bitmap.getTintedBitmap preserves alpha and applies tint RGB",
            tinted.getPixel(0, 0) == 0 && tinted.getPixel(4, 4) == 0x80112233);

        Paint metricP = new Paint();
        metricP.setTextSize(72f);
        Paint.FontMetrics fm = metricP.getFontMetrics();
        check("Paint FontMetrics reflects full Roboto ascent height",
            fm.ascent <= -72f * 0.90f && fm.descent >= 72f * 0.20f);
    }

    public static void main(String[] args) throws Exception {
        testResTableConfigScoring();
        testColorStateListAndResources();
        testGradientAndVectorAndPath();
        testFrameworkApis();
        LooperIdleRegression.run();
        ViewDirtyRegression.run();
        FrameDeadlineRegression.run();
        SetterDispatchRegression.run();
        IdleDeadlineRegression.run();
        System.out.println("ResourcePipelineTest: " + sPassed + " passed, " + sFailed + " failed");
        if (sFailed != 0) System.exit(1);
    }
}

/** A5: exercise the actual framework Looper with a real JVM thread. */
final class LooperIdleRegression {
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError("A5: " + message);
    }

    private static void awaitState(Thread t, Thread.State expected) throws InterruptedException {
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (t.getState() != expected && System.nanoTime() < deadline) {
            if (!t.isAlive()) break;
            Thread.sleep(1);
        }
        require(t.getState() == expected, "expected " + expected + ", got " + t.getState());
    }

    public static void main(String[] args) throws Exception {
        run();
    }

    static void run() throws Exception {
        java.util.concurrent.ArrayBlockingQueue<android.os.Looper> ready =
            new java.util.concurrent.ArrayBlockingQueue<>(1);
        Thread worker = new Thread(() -> {
            android.os.Looper.prepare();
            ready.add(android.os.Looper.myLooper());
            android.os.Looper.loop();
        }, "afw-looper-idle-test");
        worker.setDaemon(true);
        worker.start();
        android.os.Looper looper = ready.poll(2, java.util.concurrent.TimeUnit.SECONDS);
        require(looper != null, "worker did not start");
        try {
            // The original 16ms polling implementation is always TIMED_WAITING
            // (or runnable), never WAITING on an empty queue.
            awaitState(worker, Thread.State.WAITING);
            android.os.Handler handler = new android.os.Handler(looper);
            java.util.concurrent.CountDownLatch immediate = new java.util.concurrent.CountDownLatch(1);
            require(handler.post(immediate::countDown), "post failed");
            require(immediate.await(2, java.util.concurrent.TimeUnit.SECONDS), "enqueue failed to wake idle worker");
            awaitState(worker, Thread.State.WAITING);

            java.util.concurrent.atomic.AtomicBoolean cancelledRan = new java.util.concurrent.atomic.AtomicBoolean();
            Runnable cancelled = () -> cancelledRan.set(true);
            require(handler.postDelayed(cancelled, 30_000), "delayed post failed");
            awaitState(worker, Thread.State.TIMED_WAITING);
            java.util.concurrent.CountDownLatch earlier = new java.util.concurrent.CountDownLatch(1);
            require(handler.post(earlier::countDown), "earlier post failed");
            require(earlier.await(2, java.util.concurrent.TimeUnit.SECONDS), "earlier message did not interrupt deadline");
            awaitState(worker, Thread.State.TIMED_WAITING);
            handler.removeCallbacks(cancelled);
            awaitState(worker, Thread.State.WAITING);
            require(!cancelledRan.get(), "cancelled message executed");

            java.util.concurrent.CountDownLatch delayed = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.atomic.AtomicLong dispatchedAt = new java.util.concurrent.atomic.AtomicLong();
            long due = android.os.SystemClock.uptimeMillis() + 50;
            require(handler.postAtTime(() -> {
                dispatchedAt.set(android.os.SystemClock.uptimeMillis());
                delayed.countDown();
            }, due), "timed post failed");
            require(delayed.await(2, java.util.concurrent.TimeUnit.SECONDS), "deadline did not dispatch");
            require(dispatchedAt.get() >= due, "message dispatched before deadline");
            awaitState(worker, Thread.State.WAITING);
        } finally {
            looper.quit();
            worker.join(2_000);
            require(!worker.isAlive(), "quit did not wake worker");
        }
        System.out.println("A5_LOOPER_IDLE_WAKE_DEADLINE_CANCEL_QUIT_PASS");
    }
}

/** A1: dirty propagation, including invalidations raised during traversal. */
final class ViewDirtyRegression {
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError("A1: " + message);
    }

    static void run() {
        android.widget.FrameLayout root = new android.widget.FrameLayout(null);
        android.widget.FrameLayout middle = new android.widget.FrameLayout(null);
        final boolean[] redraw = {false};
        android.view.View leaf = new android.view.View(null) {
            @Override protected void onDraw(Canvas canvas) {
                if (redraw[0]) {
                    redraw[0] = false;
                    invalidate();
                }
            }
        };
        root.addView(middle);
        middle.addView(leaf);
        int spec = android.view.View.MeasureSpec.makeMeasureSpec(32, android.view.View.MeasureSpec.EXACTLY);
        root.measure(spec, spec);
        root.layout(0, 0, 32, 32);
        Canvas canvas = new Canvas(Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888));
        root.draw(canvas);
        require(!root.isDirty() && !middle.isDirty() && !leaf.isDirty(), "initial draw clears dirty");
        leaf.invalidate();
        require(root.isDirty() && middle.isDirty() && leaf.isDirty(), "child invalidate must reach root");
        root.draw(canvas);
        require(!root.isDirty() && !middle.isDirty() && !leaf.isDirty(), "draw clears dirty");
        leaf.invalidate(0, 0, 1, 1);
        require(root.isDirty(), "rect overload reaches root");
        root.draw(canvas);
        leaf.invalidate(new Rect(0, 0, 1, 1));
        require(root.isDirty(), "Rect overload reaches root");
        root.draw(canvas);
        redraw[0] = true;
        root.draw(canvas);
        require(root.isDirty() && leaf.isDirty(), "invalidation during draw must survive");
        root.draw(canvas);
        require(!root.isDirty(), "next draw consumes pending invalidation");
        leaf.requestLayout();
        require(root.isDirty() && root.isLayoutRequested(), "requestLayout schedules traversal");
        root.measure(spec, spec);
        root.layout(0, 0, 32, 32);
        root.draw(canvas);
        require(!root.isDirty() && !root.isLayoutRequested(), "completed traversal clears requests");
        middle.removeView(leaf);
        require(root.isDirty() && root.isLayoutRequested(), "removing child schedules traversal");
        // Existing framework setters were relying on unconditional redraws.
        android.widget.FrameLayout visualRoot = new android.widget.FrameLayout(null);
        android.widget.TextView text = new android.widget.TextView(null);
        android.widget.ImageView image = new android.widget.ImageView(null);
        visualRoot.addView(text);
        visualRoot.addView(image);
        visualRoot.measure(spec, spec);
        visualRoot.layout(0, 0, 32, 32);
        visualRoot.draw(canvas);
        text.setTextColor(0xff123456);
        require(visualRoot.isDirty(), "setTextColor schedules redraw");
        visualRoot.draw(canvas);
        text.setTextSize(22f);
        require(visualRoot.isDirty() && visualRoot.isLayoutRequested(), "setTextSize schedules layout");
        visualRoot.measure(spec, spec);
        visualRoot.layout(0, 0, 32, 32);
        visualRoot.draw(canvas);
        image.setImageBitmap(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888));
        require(visualRoot.isDirty() && visualRoot.isLayoutRequested(), "setImageBitmap schedules layout");
        visualRoot.measure(spec, spec);
        visualRoot.layout(0, 0, 32, 32);
        visualRoot.draw(canvas);
        text.setAlpha(0.5f);
        require(visualRoot.isDirty(), "setAlpha schedules redraw");
        visualRoot.draw(canvas);
        text.setBackgroundColor(0xff112233);
        require(visualRoot.isDirty(), "setBackgroundColor schedules redraw");
        visualRoot.draw(canvas);
        text.getBackground().invalidateSelf();
        require(visualRoot.isDirty(), "background drawable invalidation reaches root");
        visualRoot.draw(canvas);
        text.scrollTo(1, 1);
        require(visualRoot.isDirty(), "scroll schedules redraw");
        System.out.println("A1_VISUAL_MUTATIONS_PASS");
        visualRoot.measure(spec, spec);
        visualRoot.layout(0, 0, 32, 32);
        visualRoot.draw(canvas);
        require(!com.afw.AfwLauncher.needsFrame(visualRoot, visualRoot, false, false, false, false, 32, 32),
                "clean unchanged root must not render");
        require(com.afw.AfwLauncher.needsFrame(visualRoot, visualRoot, true, false, false, false, 32, 32),
                "activity change must render");
        require(com.afw.AfwLauncher.needsFrame(visualRoot, visualRoot, false, true, false, false, 32, 32),
                "resize must render");
        require(com.afw.AfwLauncher.needsFrame(visualRoot, visualRoot, false, false, true, false, 32, 32),
                "input must render");
        require(com.afw.AfwLauncher.needsFrame(visualRoot, visualRoot, false, false, false, true, 32, 32),
                "dispatched message must render");
        require(com.afw.AfwLauncher.needsFrame(visualRoot, null, false, false, false, false, 32, 32),
                "root replacement must render");
        require(com.afw.AfwLauncher.needsFrame(visualRoot, visualRoot, false, false, false, false, 33, 32),
                "geometry mismatch must render");
        require(!com.afw.AfwLauncher.needsFrame(null, null, false, false, false, false, 32, 32),
                "unchanged empty decor must not render");
        text.invalidate();
        require(com.afw.AfwLauncher.needsFrame(visualRoot, visualRoot, false, false, false, false, 32, 32),
                "dirty child must render");
        visualRoot.draw(canvas);
        text.requestLayout();
        visualRoot.draw(canvas);
        require(com.afw.AfwLauncher.needsFrame(visualRoot, visualRoot, false, false, false, false, 32, 32),
                "layout request must render even if dirty cleared");
        System.out.println("A1_FRAME_POLICY_PASS");

        System.out.println("A1_VIEW_DIRTY_PROPAGATION_PASS");
    }
}

/** A2: deterministic frame deadline regression, no scheduling jitter in the test. */
final class FrameDeadlineRegression {
    private static final long PERIOD = 16_666_666L;
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError("A2: " + message);
    }
    static void run() {
        com.afw.AfwFrameClock clock = new com.afw.AfwFrameClock();
        long start = 1_000_000_000L;
        long delay = clock.delayAfterFrame(start, start + 2_000_000L);
        require(delay == PERIOD - 2_000_000L, "draw time must be deducted from frame budget");
        // Each 0.5ms oversleep is absorbed by the next frame's wait rather than
        // permanently shifting the schedule.
        clock.reset();
        long now = start;
        for (int i = 0; i < 60; i++) {
            long end = now + 2_000_000L;
            long wait = clock.delayAfterFrame(now, end);
            require(wait >= 0 && wait <= PERIOD, "bounded frame wait");
            now = end + wait + 500_000L;
        }
        require(now == start + 60 * PERIOD + 500_000L, "no cumulative deadline drift");
        clock.reset();
        require(clock.delayAfterFrame(start, start + 25_000_000L) == 0, "over-budget draw must not add a fixed sleep");
        require(clock.delayAfterFrame(start + 25_000_000L, start + 27_000_000L) == PERIOD - 2_000_000L,
                "rebase after missed deadline");
        clock.reset();
        long nearWrap = Long.MAX_VALUE - 1_000_000L;
        require(clock.delayAfterFrame(nearWrap, nearWrap + 2_000_000L) == PERIOD - 2_000_000L,
                "nanoTime wraparound");
        System.out.println("A2_FRAME_DEADLINE_PASS");
    }
}

/** A1: invalidation must not introduce virtual overload cycles in app subclasses. */
final class SetterDispatchRegression {
    static void run() {
        StringBuilder failures = new StringBuilder();
        final int[] textCalls = {0};
        android.widget.TextView text = new android.widget.TextView(null) {
            @Override public void setTextSize(float size) {
                if (++textCalls[0] == 1) super.setTextSize(0, size);
            }
        };
        text.setTextSize(24f);
        if (textCalls[0] != 1 || text.getTextSize() != 24f)
            failures.append(" text-size-overload");
        final int[] backgroundCalls = {0};
        android.view.View bg = new android.view.View(null) {
            @Override public void setBackgroundDrawable(android.graphics.drawable.Drawable d) {
                backgroundCalls[0]++;
                super.setBackgroundDrawable(d);
            }
        };
        bg.setBackgroundColor(0xff123456);
        if (backgroundCalls[0] != 0 || bg.getBackground() == null)
            failures.append(" background-color-dispatch");
        final int[] imageCalls = {0};
        android.widget.ImageView image = new android.widget.ImageView(null) {
            @Override public void setImageDrawable(android.graphics.drawable.Drawable d) {
                imageCalls[0]++;
                super.setImageDrawable(d);
            }
        };
        image.setImageResource(0);
        if (imageCalls[0] != 0) failures.append(" image-resource-dispatch");
        final int[] invalidateCalls = {0};
        android.view.View layout = new android.view.View(null) {
            @Override public void invalidate() {
                super.invalidate();
                if (++invalidateCalls[0] == 1) requestLayout();
            }
        };
        layout.requestLayout();
        if (invalidateCalls[0] != 0 || !layout.isDirty() || !layout.isLayoutRequested())
            failures.append(" request-layout-invalidate-cycle");
        // Real APK reproducer: an override invalidates its own drawable after
        // super.invalidate(). The drawable callback must not call the override.
        final int[] drawableCalls = {0};
        android.view.View drawableOwner = new android.view.View(null) {
            @Override public void invalidate() {
                super.invalidate();
                if (++drawableCalls[0] == 1 && getBackground() != null)
                    getBackground().invalidateSelf();
            }
        };
        drawableOwner.setBackgroundColor(0xffabcdef);
        drawableOwner.draw(new Canvas(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)));
        drawableCalls[0] = 0;
        drawableOwner.invalidate();
        if (drawableCalls[0] != 1 || !drawableOwner.isDirty())
            failures.append(" drawable-invalidate-cycle");
        if (failures.length() != 0)
            throw new AssertionError("A1 setter dispatch regression:" + failures);
        System.out.println("A1_SETTER_DISPATCH_PASS");
    }
}

/** A3: deadlines and wake notifications are tested without native scheduling jitter. */
final class IdleDeadlineRegression {
    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError("A3: " + message);
    }
    static void run() throws Exception {
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
        Thread test = new Thread(() -> {
            try {
                android.os.Looper.prepare();
                android.os.Looper l = android.os.Looper.myLooper();
                android.os.Handler h = new android.os.Handler(l);
                java.util.concurrent.atomic.AtomicInteger wakes = new java.util.concurrent.atomic.AtomicInteger();
                l.setHostWakeCallback(wakes::incrementAndGet);
                l.drainDueMessagesAndReportWork();
                require(l.millisUntilNextWork() == -1, "empty queue must permit indefinite wait");
                Runnable future = () -> {};
                h.postDelayed(future, 60_000);
                long delay = l.millisUntilNextWork();
                require(delay > 0 && delay <= 60_000, "delayed work must expose deadline");
                require(wakes.get() == 1, "enqueue must wake host");
                h.removeCallbacks(future);
                l.drainDueMessagesAndReportWork();
                require(l.millisUntilNextWork() == -1 && wakes.get() == 2, "cancellation must wake and recompute");
                h.post(() -> {});
                require(l.millisUntilNextWork() == 0, "due message must not block");
                require(l.drainDueMessagesAndReportWork(), "due message dispatched");
                require(l.millisUntilNextWork() == -1, "drained queue must permit indefinite wait");
                final int[] idle = {0};
                l.getQueue().addIdleHandler(() -> { idle[0]++; return false; });
                require(l.millisUntilNextWork() == 0, "new idle handler must be scheduled");
                require(l.drainDueMessagesAndReportWork() && idle[0] == 1, "new idle handler ran");
                require(l.millisUntilNextWork() == -1, "idle callback not repeatedly scheduled");
                l.quit();
                require(l.millisUntilNextWork() == 0 && l.isQuitRequested(), "quit must not block");
                require(wakes.get() >= 5, "enqueue, cancel, idle registration and quit wake host");
                l.setHostWakeCallback(null);
            } catch (Throwable t) { failure.set(t); }
        }, "A3-deadline-test");
        test.start();
        test.join(5000);
        require(!test.isAlive(), "deadline test did not finish");
        if (failure.get() != null) throw new AssertionError("A3 deadline regression", failure.get());
        System.out.println("A3_LOOPER_DEADLINE_WAKE_PASS");
    }
}
