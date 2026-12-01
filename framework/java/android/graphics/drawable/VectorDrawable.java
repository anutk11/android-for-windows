package android.graphics.drawable;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.util.TypedValue;
import com.afw.AfwAxml;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

/**
 * Pure-Java android.graphics.drawable.VectorDrawable overriding native Skia VectorDrawable
 * in Android 14 framework.jar. Parses binary AXML <vector> / <path> elements and rasterizes
 * SVG pathData commands (M/L/H/V/C/S/Q/T/A/Z) via Canvas.drawPath with tint/ColorFilter support.
 */
public class VectorDrawable extends Drawable {
    private static final class VecPath {
        final Path path;
        final int fillColor;
        final int strokeColor;
        final float strokeWidth;
        VecPath(Path p, int fc, int sc, float sw) {
            path = p; fillColor = fc; strokeColor = sc; strokeWidth = sw;
        }
    }

    private int mWidth = 24;
    private int mHeight = 24;
    private float mViewportW = 24f;
    private float mViewportH = 24f;
    private int mTintColor = 0;
    private boolean mHasTint = false;
    private int mFilterColor = 0;
    private boolean mHasFilterColor = false;
    private final List<VecPath> mPaths = new ArrayList<>();

    public VectorDrawable() {}

    public VectorDrawable(int width, int height, int tintColor) {
        mWidth = width > 0 ? width : 24;
        mHeight = height > 0 ? height : 24;
        mTintColor = tintColor;
        mHasTint = true;
    }

    public static VectorDrawable fromAxml(AfwAxml.Node root, Resources res) {
        VectorDrawable vd = new VectorDrawable();
        if (root == null) return vd;
        float vw = readFloatAttr(root, "viewportWidth", 24f);
        float vh = readFloatAttr(root, "viewportHeight", 24f);
        if (vw > 0f) vd.mViewportW = vw;
        if (vh > 0f) vd.mViewportH = vh;
        int w = readDimAttr(root, "width", res, Math.round(vd.mViewportW));
        int h = readDimAttr(root, "height", res, Math.round(vd.mViewportH));
        if (w > 0) vd.mWidth = w;
        if (h > 0) vd.mHeight = h;
        AfwAxml.Attr ta = root.attr("tint");
        if (ta != null) {
            int tc = resolveColorAttr(ta, res, 0);
            if (tc != 0) { vd.mTintColor = tc; vd.mHasTint = true; }
        }
        collectPaths(root, res, vd.mPaths);
        return vd;
    }

    private static void collectPaths(AfwAxml.Node node, Resources res, List<VecPath> out) {
        if (node == null) return;
        for (AfwAxml.Node ch : node.children) {
            if ("path".equals(ch.tag)) {
                AfwAxml.Attr pd = ch.attr("pathData");
                String data = (pd != null) ? pd.stringValue : null;
                if (data == null && pd != null && pd.valueType == AfwAxml.TYPE_REFERENCE && res != null) {
                    data = res.getString(pd.valueData);
                }
                if (data != null && !data.isEmpty()) {
                    Path p = parseSvgPath(data);
                    int fc = resolveColorAttr(ch.attr("fillColor"), res, 0);
                    int sc = resolveColorAttr(ch.attr("strokeColor"), res, 0);
                    float sw = readFloatAttr(ch, "strokeWidth", 0f);
                    if (fc == 0 && sc == 0) fc = 0xFF333333;
                    out.add(new VecPath(p, fc, sc, sw));
                }
            } else if ("group".equals(ch.tag)) {
                collectPaths(ch, res, out);
            }
        }
    }

    private static float readFloatAttr(AfwAxml.Node n, String name, float def) {
        AfwAxml.Attr a = n.attr(name);
        if (a == null) return def;
        if (a.valueType == AfwAxml.TYPE_FLOAT) return Float.intBitsToFloat(a.valueData);
        if (a.valueType == AfwAxml.TYPE_INT_DEC || a.valueType == AfwAxml.TYPE_INT_HEX) return (float) a.valueData;
        return def;
    }

    private static int readDimAttr(AfwAxml.Node n, String name, Resources res, int def) {
        AfwAxml.Attr a = n.attr(name);
        if (a == null) return def;
        if (a.valueType == AfwAxml.TYPE_DIMENSION && res != null) {
            return TypedValue.complexToDimensionPixelSize(a.valueData, res.getDisplayMetrics());
        }
        if (a.valueType == AfwAxml.TYPE_REFERENCE && res != null && a.valueData != 0) {
            int d = res.getDimensionPixelSize(a.valueData);
            if (d > 0) return d;
        }
        return def;
    }

    private static int resolveColorAttr(AfwAxml.Attr a, Resources res, int def) {
        if (a == null) return def;
        if (a.valueType >= 0x1c && a.valueType <= 0x1f) return a.valueData;
        if (a.valueType == AfwAxml.TYPE_REFERENCE && res != null && a.valueData != 0) {
            return res.getColor(a.valueData);
        }
        if (a.valueType == TypedValue.TYPE_ATTRIBUTE && res != null && a.valueData != 0) {
            TypedValue tv = new TypedValue();
            if (res.newTheme().resolveAttribute(a.valueData, tv, true) && tv.type >= 0x1c && tv.type <= 0x1f) {
                return tv.data;
            }
            return 0xFF333333;
        }
        return def;
    }

    private static Path parseSvgPath(String d) {
        Path path = new Path();
        int len = d.length();
        int i = 0;
        char cmd = 0;
        float cx = 0f, cy = 0f, sx = 0f, sy = 0f;
        float[] nums = new float[8];
        while (i < len) {
            while (i < len && (d.charAt(i) <= ' ' || d.charAt(i) == ',')) i++;
            if (i >= len) break;
            char ch = d.charAt(i);
            if ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z')) {
                cmd = ch;
                i++;
                if (cmd == 'Z' || cmd == 'z') {
                    path.close();
                    cx = sx; cy = sy;
                    continue;
                }
            } else if (cmd == 0) {
                i++;
                continue;
            }
            int need;
            switch (cmd) {
                case 'M': case 'm': case 'L': case 'l': case 'T': case 't': need = 2; break;
                case 'H': case 'h': case 'V': case 'v': need = 1; break;
                case 'C': case 'c': need = 6; break;
                case 'S': case 's': case 'Q': case 'q': need = 4; break;
                case 'A': case 'a': need = 7; break;
                default: i++; continue;
            }
            int got = 0;
            while (got < need && i < len) {
                while (i < len && (d.charAt(i) <= ' ' || d.charAt(i) == ',')) i++;
                if (i >= len) break;
                int start = i;
                if (d.charAt(i) == '-' || d.charAt(i) == '+') i++;
                boolean hasDot = false;
                while (i < len) {
                    char c = d.charAt(i);
                    if (c >= '0' && c <= '9') { i++; }
                    else if (c == '.' && !hasDot) { hasDot = true; i++; }
                    else if ((c == 'e' || c == 'E') && i > start) {
                        i++;
                        if (i < len && (d.charAt(i) == '+' || d.charAt(i) == '-')) i++;
                    } else break;
                }
                if (i == start) break;
                try { nums[got++] = Float.parseFloat(d.substring(start, i)); }
                catch (Throwable ignored) { break; }
            }
            if (got < need) break;
            switch (cmd) {
                case 'M': cx = sx = nums[0]; cy = sy = nums[1]; path.moveTo(cx, cy); cmd = 'L'; break;
                case 'm': cx += nums[0]; cy += nums[1]; sx = cx; sy = cy; path.moveTo(cx, cy); cmd = 'l'; break;
                case 'L': cx = nums[0]; cy = nums[1]; path.lineTo(cx, cy); break;
                case 'l': cx += nums[0]; cy += nums[1]; path.lineTo(cx, cy); break;
                case 'H': cx = nums[0]; path.lineTo(cx, cy); break;
                case 'h': cx += nums[0]; path.lineTo(cx, cy); break;
                case 'V': cy = nums[0]; path.lineTo(cx, cy); break;
                case 'v': cy += nums[0]; path.lineTo(cx, cy); break;
                case 'C':
                    path.lineTo((cx + nums[0] + nums[2]) / 3f, (cy + nums[1] + nums[3]) / 3f);
                    cx = nums[4]; cy = nums[5]; path.lineTo(cx, cy);
                    break;
                case 'c':
                    path.lineTo(cx + (nums[0] + nums[2]) * 0.5f, cy + (nums[1] + nums[3]) * 0.5f);
                    cx += nums[4]; cy += nums[5]; path.lineTo(cx, cy);
                    break;
                case 'S': case 'Q':
                    path.lineTo((cx + nums[0]) * 0.5f, (cy + nums[1]) * 0.5f);
                    cx = nums[2]; cy = nums[3]; path.lineTo(cx, cy);
                    break;
                case 's': case 'q':
                    path.lineTo(cx + nums[0] * 0.5f, cy + nums[1] * 0.5f);
                    cx += nums[2]; cy += nums[3]; path.lineTo(cx, cy);
                    break;
                case 'T': cx = nums[0]; cy = nums[1]; path.lineTo(cx, cy); break;
                case 't': cx += nums[0]; cy += nums[1]; path.lineTo(cx, cy); break;
                case 'A': cx = nums[5]; cy = nums[6]; path.lineTo(cx, cy); break;
                case 'a': cx += nums[5]; cy += nums[6]; path.lineTo(cx, cy); break;
            }
        }
        return path;
    }

    @Override
    public void draw(Canvas canvas) {
        if (canvas == null) return;
        Rect b = getBounds();
        if (b == null || b.isEmpty()) return;
        int overrideColor = mHasFilterColor ? mFilterColor : (mHasTint ? mTintColor : 0);
        boolean useOverride = mHasFilterColor || mHasTint;
        if (!mPaths.isEmpty() && mViewportW > 0f && mViewportH > 0f) {
            float sx = b.width() / mViewportW;
            float sy = b.height() / mViewportH;
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setScale(sx, sy);
            m.postTranslate(b.left, b.top);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            for (VecPath vp : mPaths) {
                Path scaled = new Path();
                scaled.addPath(vp.path, m);
                if (vp.fillColor != 0) {
                    p.setStyle(Paint.Style.FILL);
                    int c = useOverride ? overrideColor : vp.fillColor;
                    if (mAlpha < 255) c = (c & 0x00FFFFFF) | ((((c >>> 24) * mAlpha) / 255) << 24);
                    p.setColor(c);
                    canvas.drawPath(scaled, p);
                }
                if (vp.strokeColor != 0 && vp.strokeWidth > 0f) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Math.max(1f, vp.strokeWidth * Math.min(sx, sy)));
                    int c = useOverride ? overrideColor : vp.strokeColor;
                    if (mAlpha < 255) c = (c & 0x00FFFFFF) | ((((c >>> 24) * mAlpha) / 255) << 24);
                    p.setColor(c);
                    canvas.drawPath(scaled, p);
                }
            }
            return;
        }
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(useOverride ? overrideColor : 0xFF606060);
        p.setAlpha(Math.min(mAlpha, 180));
        float pad = Math.min(b.width(), b.height()) * 0.2f;
        canvas.drawRoundRect(b.left + pad, b.top + pad, b.right - pad, b.bottom - pad, 4f, 4f, p);
    }

    @Override public int getIntrinsicWidth() { return mWidth; }
    @Override public int getIntrinsicHeight() { return mHeight; }

    @Override
    public void setTint(int tintColor) {
        super.setTint(tintColor);
        mTintColor = tintColor;
        mHasTint = true;
    }

    @Override
    public void setTintList(ColorStateList tint) {
        super.setTintList(tint);
        if (tint != null) {
            mTintColor = tint.getDefaultColor();
            mHasTint = true;
        } else {
            mHasTint = false;
        }
    }

    @Override
    public void setColorFilter(int color, PorterDuff.Mode mode) {
        super.setColorFilter(color, mode);
        mFilterColor = color;
        mHasFilterColor = true;
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        super.setColorFilter(colorFilter);
        if (colorFilter == null) mHasFilterColor = false;
    }

    @Override
    public void inflate(Resources r, XmlPullParser parser, AttributeSet attrs, Resources.Theme theme)
            throws XmlPullParserException, IOException {
        super.inflate(r, parser, attrs, theme);
    }
}
