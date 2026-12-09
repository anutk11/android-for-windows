package android.graphics.drawable;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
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
 * in Android 14 framework.jar. Supports nested <group> transforms (pivot/rotation/scale/translate),
 * fillAlpha/strokeAlpha/vector alpha, fillType (nonZero/evenOdd), real cubic/quadratic Bezier
 * curves and SVG elliptical arcs (M/L/H/V/C/S/Q/T/A/Z), and multi-state ColorStateList tinting.
 */
public class VectorDrawable extends Drawable {
    private static final class VecPath {
        final Path path;
        final int fillColor;
        final float fillAlpha;
        final int strokeColor;
        final float strokeAlpha;
        final float strokeWidth;

        VecPath(Path p, int fc, float fa, int sc, float sa, float sw) {
            path = p;
            fillColor = fc;
            fillAlpha = fa;
            strokeColor = sc;
            strokeAlpha = sa;
            strokeWidth = sw;
        }
    }

    private int mWidth = 24;
    private int mHeight = 24;
    private float mViewportW = 24f;
    private float mViewportH = 24f;
    private float mRootAlpha = 1f;
    private int mTintColor = 0;
    private ColorStateList mTintList;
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
        return fromAxml(root, res, null);
    }

    public static VectorDrawable fromAxml(AfwAxml.Node root, Resources res, Resources.Theme theme) {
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
        vd.mRootAlpha = clamp01(readFloatAttr(root, "alpha", 1f));
        AfwAxml.Attr ta = root.attr("tint");
        if (ta != null) {
            int tc = resolveColorAttr(ta, res, theme, 0);
            if (tc != 0) {
                vd.mTintColor = tc;
                vd.mHasTint = true;
            }
        }
        Matrix identity = new Matrix();
        collectPaths(root, res, theme, identity, vd.mPaths);
        return vd;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static void collectPaths(AfwAxml.Node node, Resources res, Resources.Theme theme,
                                     Matrix parentMatrix, List<VecPath> out) {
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
                    AfwAxml.Attr ft = ch.attr("fillType");
                    if (ft != null && (ft.valueData == 1 || "evenOdd".equalsIgnoreCase(ft.stringValue))) {
                        p.setFillType(Path.FillType.EVEN_ODD);
                    } else {
                        p.setFillType(Path.FillType.WINDING);
                    }
                    if (parentMatrix != null && !parentMatrix.isIdentity()) {
                        p.transform(parentMatrix);
                    }
                    AfwAxml.Attr fca = ch.attr("fillColor");
                    AfwAxml.Attr sca = ch.attr("strokeColor");
                    int fc = resolveColorAttr(fca, res, theme, 0);
                    int sc = resolveColorAttr(sca, res, theme, 0);
                    float fa = clamp01(readFloatAttr(ch, "fillAlpha", 1f));
                    float sa = clamp01(readFloatAttr(ch, "strokeAlpha", 1f));
                    float sw = readFloatAttr(ch, "strokeWidth", 0f);
                    out.add(new VecPath(p, fc, fa, sc, sa, sw));
                }
            } else if ("group".equals(ch.tag)) {
                float pivotX = readFloatAttr(ch, "pivotX", 0f);
                float pivotY = readFloatAttr(ch, "pivotY", 0f);
                float scaleX = readFloatAttr(ch, "scaleX", 1f);
                float scaleY = readFloatAttr(ch, "scaleY", 1f);
                float rot = readFloatAttr(ch, "rotation", 0f);
                float tx = readFloatAttr(ch, "translateX", 0f);
                float ty = readFloatAttr(ch, "translateY", 0f);
                // Android VectorDrawable group matrix order:
                // M_local = T(pivotX+tx, pivotY+ty) * R(rot) * S(scaleX, scaleY) * T(-pivotX, -pivotY)
                Matrix local = new Matrix();
                local.postTranslate(-pivotX, -pivotY);
                if (scaleX != 1f || scaleY != 1f) local.postScale(scaleX, scaleY);
                if (rot != 0f) local.postRotate(rot);
                local.postTranslate(pivotX + tx, pivotY + ty);

                Matrix combined = new Matrix(parentMatrix);
                combined.preConcat(local);
                collectPaths(ch, res, theme, combined, out);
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

    private static int resolveColorAttr(AfwAxml.Attr a, Resources res, Resources.Theme theme, int def) {
        if (a == null) return def;
        if (a.valueType >= 0x1c && a.valueType <= 0x1f) return a.valueData;
        if (a.valueType == AfwAxml.TYPE_REFERENCE && res != null && a.valueData != 0) {
            return res.getColor(a.valueData, theme);
        }
        if (a.valueType == TypedValue.TYPE_ATTRIBUTE && res != null && a.valueData != 0) {
            TypedValue tv = new TypedValue();
            Resources.Theme t = (theme != null) ? theme : res.newTheme();
            if (t.resolveAttribute(a.valueData, tv, true)) {
                if (tv.type >= 0x1c && tv.type <= 0x1f) return tv.data;
                if (tv.resourceId != 0) return res.getColor(tv.resourceId, theme);
            }
        }
        return def;
    }

    /** W3C SVG 1.1 F.6.5 elliptical arc endpoint-to-center parameterization. */
    private static void addSvgArc(Path path, float x0, float y0, float x1, float y1,
                                  float rxIn, float ryIn, float phiDeg,
                                  boolean largeArc, boolean sweep) {
        if (x0 == x1 && y0 == y1) return;
        double rx = Math.abs(rxIn), ry = Math.abs(ryIn);
        if (rx < 1e-6 || ry < 1e-6) {
            path.lineTo(x1, y1);
            return;
        }
        double phi = Math.toRadians(phiDeg);
        double cosPhi = Math.cos(phi), sinPhi = Math.sin(phi);
        double dx2 = (x0 - x1) * 0.5, dy2 = (y0 - y1) * 0.5;
        double x1p = cosPhi * dx2 + sinPhi * dy2;
        double y1p = -sinPhi * dx2 + cosPhi * dy2;

        double rxSq = rx * rx, rySq = ry * ry;
        double x1pSq = x1p * x1p, y1pSq = y1p * y1p;
        double lambda = x1pSq / rxSq + y1pSq / rySq;
        if (lambda > 1.0) {
            double s = Math.sqrt(lambda);
            rx *= s; ry *= s;
            rxSq = rx * rx; rySq = ry * ry;
        }
        double num = Math.max(0.0, rxSq * rySq - rxSq * y1pSq - rySq * x1pSq);
        double den = rxSq * y1pSq + rySq * x1pSq;
        double coef = (den > 1e-12) ? Math.sqrt(num / den) : 0.0;
        if (largeArc == sweep) coef = -coef;
        double cxp = coef * (rx * y1p / ry);
        double cyp = coef * (-ry * x1p / rx);
        double cx = cosPhi * cxp - sinPhi * cyp + (x0 + x1) * 0.5;
        double cy = sinPhi * cxp + cosPhi * cyp + (y0 + y1) * 0.5;

        double ux = (x1p - cxp) / rx, uy = (y1p - cyp) / ry;
        double vx = (-x1p - cxp) / rx, vy = (-y1p - cyp) / ry;
        double theta1 = Math.atan2(uy, ux);
        double dTheta = Math.atan2(ux * vy - uy * vx, ux * vx + uy * vy);
        if (!sweep && dTheta > 0) dTheta -= 2.0 * Math.PI;
        else if (sweep && dTheta < 0) dTheta += 2.0 * Math.PI;

        int segs = Math.max(4, Math.min(48, (int) Math.ceil(Math.abs(Math.toDegrees(dTheta)) / 10.0)));
        for (int i = 1; i <= segs; i++) {
            double t = theta1 + dTheta * i / segs;
            double ct = Math.cos(t), st = Math.sin(t);
            float px = (float) (cx + cosPhi * rx * ct - sinPhi * ry * st);
            float py = (float) (cy + sinPhi * rx * ct + cosPhi * ry * st);
            path.lineTo(px, py);
        }
    }

    private static Path parseSvgPath(String d) {
        Path path = new Path();
        int len = d.length();
        int i = 0;
        char cmd = 0, prevCmd = 0;
        float cx = 0f, cy = 0f, sx = 0f, sy = 0f;
        float ctrlX = 0f, ctrlY = 0f;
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
                    prevCmd = cmd;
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
                // SVG arc flags (indices 3 and 4 of A/a) can be packed single digits "01" without spaces
                if ((cmd == 'A' || cmd == 'a') && (got == 3 || got == 4)) {
                    char fc = d.charAt(i);
                    if (fc == '0' || fc == '1') {
                        nums[got++] = (fc == '1') ? 1f : 0f;
                        i++;
                        continue;
                    }
                }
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
                case 'M': cx = sx = nums[0]; cy = sy = nums[1]; path.moveTo(cx, cy); prevCmd = cmd; cmd = 'L'; break;
                case 'm': cx += nums[0]; cy += nums[1]; sx = cx; sy = cy; path.moveTo(cx, cy); prevCmd = cmd; cmd = 'l'; break;
                case 'L': cx = nums[0]; cy = nums[1]; path.lineTo(cx, cy); prevCmd = cmd; break;
                case 'l': cx += nums[0]; cy += nums[1]; path.lineTo(cx, cy); prevCmd = cmd; break;
                case 'H': cx = nums[0]; path.lineTo(cx, cy); prevCmd = cmd; break;
                case 'h': cx += nums[0]; path.lineTo(cx, cy); prevCmd = cmd; break;
                case 'V': cy = nums[0]; path.lineTo(cx, cy); prevCmd = cmd; break;
                case 'v': cy += nums[0]; path.lineTo(cx, cy); prevCmd = cmd; break;
                case 'C':
                    path.cubicTo(nums[0], nums[1], nums[2], nums[3], nums[4], nums[5]);
                    ctrlX = nums[2]; ctrlY = nums[3]; cx = nums[4]; cy = nums[5];
                    prevCmd = cmd;
                    break;
                case 'c':
                    path.cubicTo(cx + nums[0], cy + nums[1], cx + nums[2], cy + nums[3], cx + nums[4], cy + nums[5]);
                    ctrlX = cx + nums[2]; ctrlY = cy + nums[3]; cx += nums[4]; cy += nums[5];
                    prevCmd = cmd;
                    break;
                case 'S': {
                    float rx = (prevCmd == 'C' || prevCmd == 'c' || prevCmd == 'S' || prevCmd == 's') ? (2f * cx - ctrlX) : cx;
                    float ry = (prevCmd == 'C' || prevCmd == 'c' || prevCmd == 'S' || prevCmd == 's') ? (2f * cy - ctrlY) : cy;
                    path.cubicTo(rx, ry, nums[0], nums[1], nums[2], nums[3]);
                    ctrlX = nums[0]; ctrlY = nums[1]; cx = nums[2]; cy = nums[3];
                    prevCmd = cmd;
                    break;
                }
                case 's': {
                    float rx = (prevCmd == 'C' || prevCmd == 'c' || prevCmd == 'S' || prevCmd == 's') ? (2f * cx - ctrlX) : cx;
                    float ry = (prevCmd == 'C' || prevCmd == 'c' || prevCmd == 'S' || prevCmd == 's') ? (2f * cy - ctrlY) : cy;
                    path.cubicTo(rx, ry, cx + nums[0], cy + nums[1], cx + nums[2], cy + nums[3]);
                    ctrlX = cx + nums[0]; ctrlY = cy + nums[1]; cx += nums[2]; cy += nums[3];
                    prevCmd = cmd;
                    break;
                }
                case 'Q':
                    path.quadTo(nums[0], nums[1], nums[2], nums[3]);
                    ctrlX = nums[0]; ctrlY = nums[1]; cx = nums[2]; cy = nums[3];
                    prevCmd = cmd;
                    break;
                case 'q':
                    path.quadTo(cx + nums[0], cy + nums[1], cx + nums[2], cy + nums[3]);
                    ctrlX = cx + nums[0]; ctrlY = cy + nums[1]; cx += nums[2]; cy += nums[3];
                    prevCmd = cmd;
                    break;
                case 'T': {
                    float rx = (prevCmd == 'Q' || prevCmd == 'q' || prevCmd == 'T' || prevCmd == 't') ? (2f * cx - ctrlX) : cx;
                    float ry = (prevCmd == 'Q' || prevCmd == 'q' || prevCmd == 'T' || prevCmd == 't') ? (2f * cy - ctrlY) : cy;
                    path.quadTo(rx, ry, nums[0], nums[1]);
                    ctrlX = rx; ctrlY = ry; cx = nums[0]; cy = nums[1];
                    prevCmd = cmd;
                    break;
                }
                case 't': {
                    float rx = (prevCmd == 'Q' || prevCmd == 'q' || prevCmd == 'T' || prevCmd == 't') ? (2f * cx - ctrlX) : cx;
                    float ry = (prevCmd == 'Q' || prevCmd == 'q' || prevCmd == 'T' || prevCmd == 't') ? (2f * cy - ctrlY) : cy;
                    path.quadTo(rx, ry, cx + nums[0], cy + nums[1]);
                    ctrlX = rx; ctrlY = ry; cx += nums[0]; cy += nums[1];
                    prevCmd = cmd;
                    break;
                }
                case 'A':
                    addSvgArc(path, cx, cy, nums[5], nums[6], nums[0], nums[1], nums[2], nums[3] != 0f, nums[4] != 0f);
                    cx = nums[5]; cy = nums[6]; prevCmd = cmd;
                    break;
                case 'a':
                    addSvgArc(path, cx, cy, cx + nums[5], cy + nums[6], nums[0], nums[1], nums[2], nums[3] != 0f, nums[4] != 0f);
                    cx += nums[5]; cy += nums[6]; prevCmd = cmd;
                    break;
            }
        }
        return path;
    }

    private int modulateColor(int argb, float extraAlpha) {
        float mul = (mAlpha / 255f) * mRootAlpha * extraAlpha;
        if (mul >= 0.999f) return argb;
        int a = Math.max(0, Math.min(255, Math.round(((argb >>> 24) & 0xFF) * mul)));
        return (a << 24) | (argb & 0x00FFFFFF);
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
            Matrix m = new Matrix();
            m.setScale(sx, sy);
            m.postTranslate(b.left, b.top);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            for (VecPath vp : mPaths) {
                Path scaled = new Path();
                scaled.setFillType(vp.path.getFillType());
                scaled.addPath(vp.path, m);
                if (vp.fillColor != 0 && vp.fillAlpha > 0f) {
                    p.setStyle(Paint.Style.FILL);
                    int base = useOverride
                        ? ((vp.fillColor & 0xFF000000) == 0 ? 0 : overrideColor)
                        : vp.fillColor;
                    if (base != 0) {
                        p.setColor(modulateColor(base, vp.fillAlpha));
                        canvas.drawPath(scaled, p);
                    }
                }
                if (vp.strokeColor != 0 && vp.strokeWidth > 0f && vp.strokeAlpha > 0f) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Math.max(1f, vp.strokeWidth * Math.min(sx, sy)));
                    int base = useOverride ? overrideColor : vp.strokeColor;
                    p.setColor(modulateColor(base, vp.strokeAlpha));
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
    public boolean isStateful() {
        return super.isStateful() || (mTintList != null && mTintList.isStateful());
    }

    @Override
    protected boolean onStateChange(int[] stateSet) {
        if (mTintList != null) {
            int nc = mTintList.getColorForState(stateSet, mTintColor);
            if (nc != mTintColor) {
                mTintColor = nc;
                mHasTint = true;
                return true;
            }
        }
        return false;
    }

    @Override
    public void setTint(int tintColor) {
        super.setTint(tintColor);
        mTintColor = tintColor;
        mTintList = ColorStateList.valueOf(tintColor);
        mHasTint = true;
    }

    @Override
    public void setTintList(ColorStateList tint) {
        super.setTintList(tint);
        mTintList = tint;
        if (tint != null) {
            mTintColor = tint.getColorForState(getState(), tint.getDefaultColor());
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
