package android.graphics;

import java.util.Arrays;

/**
 * Pure-Java 3x3 affine Matrix replacing native libandroid_runtime Matrix.nCreate.
 */
public class Matrix {
    public static final int MSCALE_X = 0;
    public static final int MSKEW_X  = 1;
    public static final int MTRANS_X = 2;
    public static final int MSKEW_Y  = 3;
    public static final int MSCALE_Y = 4;
    public static final int MTRANS_Y = 5;
    public static final int MPERSP_0 = 6;
    public static final int MPERSP_1 = 7;
    public static final int MPERSP_2 = 8;

    public static final Matrix IDENTITY_MATRIX = new Matrix();

    public enum ScaleToFit {
        FILL(0), START(1), CENTER(2), END(3);
        final int nativeInt;
        ScaleToFit(int ni) { nativeInt = ni; }
    }

    private final float[] m = new float[9];

    public Matrix() { reset(); }

    public Matrix(Matrix src) {
        if (src != null) System.arraycopy(src.m, 0, m, 0, 9);
        else reset();
    }

    public boolean isIdentity() {
        return m[0] == 1f && m[1] == 0f && m[2] == 0f
            && m[3] == 0f && m[4] == 1f && m[5] == 0f
            && m[6] == 0f && m[7] == 0f && m[8] == 1f;
    }

    public boolean isAffine() { return m[6] == 0f && m[7] == 0f && m[8] == 1f; }
    public boolean rectStaysRect() { return m[1] == 0f && m[3] == 0f; }

    public void set(Matrix src) {
        if (src == null) reset();
        else System.arraycopy(src.m, 0, m, 0, 9);
    }

    public void reset() {
        Arrays.fill(m, 0f);
        m[0] = 1f; m[4] = 1f; m[8] = 1f;
    }

    public void getValues(float[] values) {
        if (values != null && values.length >= 9) System.arraycopy(m, 0, values, 0, 9);
    }

    public void setValues(float[] values) {
        if (values != null && values.length >= 9) System.arraycopy(values, 0, m, 0, 9);
    }

    private static void mul(float[] out, float[] a, float[] b) {
        float[] r = new float[9];
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                r[row * 3 + col] = a[row * 3] * b[col]
                                 + a[row * 3 + 1] * b[3 + col]
                                 + a[row * 3 + 2] * b[6 + col];
            }
        }
        System.arraycopy(r, 0, out, 0, 9);
    }

    public void setTranslate(float dx, float dy) {
        reset(); m[MTRANS_X] = dx; m[MTRANS_Y] = dy;
    }

    public void setScale(float sx, float sy, float px, float py) {
        reset();
        m[MSCALE_X] = sx; m[MSCALE_Y] = sy;
        m[MTRANS_X] = px - sx * px; m[MTRANS_Y] = py - sy * py;
    }

    public void setScale(float sx, float sy) {
        reset(); m[MSCALE_X] = sx; m[MSCALE_Y] = sy;
    }

    public void setRotate(float degrees, float px, float py) {
        double rad = Math.toRadians(degrees);
        float s = (float) Math.sin(rad), c = (float) Math.cos(rad);
        reset();
        m[MSCALE_X] = c; m[MSKEW_X] = -s; m[MTRANS_X] = px - c * px + s * py;
        m[MSKEW_Y] = s;  m[MSCALE_Y] = c; m[MTRANS_Y] = py - s * px - c * py;
    }

    public void setRotate(float degrees) { setRotate(degrees, 0f, 0f); }

    public void setSinCos(float sinValue, float cosValue, float px, float py) {
        reset();
        m[MSCALE_X] = cosValue; m[MSKEW_X] = -sinValue; m[MTRANS_X] = px - cosValue * px + sinValue * py;
        m[MSKEW_Y] = sinValue;  m[MSCALE_Y] = cosValue; m[MTRANS_Y] = py - sinValue * px - cosValue * py;
    }

    public void setSinCos(float sinValue, float cosValue) { setSinCos(sinValue, cosValue, 0f, 0f); }

    public void setSkew(float kx, float ky, float px, float py) {
        reset();
        m[MSKEW_X] = kx; m[MSKEW_Y] = ky;
        m[MTRANS_X] = -kx * py; m[MTRANS_Y] = -ky * px;
    }

    public void setSkew(float kx, float ky) { setSkew(kx, ky, 0f, 0f); }

    public boolean setConcat(Matrix a, Matrix b) {
        if (a == null || b == null) return false;
        mul(m, a.m, b.m);
        return true;
    }

    public boolean preTranslate(float dx, float dy) {
        Matrix t = new Matrix(); t.setTranslate(dx, dy);
        mul(m, m, t.m); return true;
    }

    public boolean preScale(float sx, float sy, float px, float py) {
        Matrix t = new Matrix(); t.setScale(sx, sy, px, py);
        mul(m, m, t.m); return true;
    }

    public boolean preScale(float sx, float sy) { return preScale(sx, sy, 0f, 0f); }

    public boolean preRotate(float degrees, float px, float py) {
        Matrix t = new Matrix(); t.setRotate(degrees, px, py);
        mul(m, m, t.m); return true;
    }

    public boolean preRotate(float degrees) { return preRotate(degrees, 0f, 0f); }
    public boolean preSkew(float kx, float ky, float px, float py) {
        Matrix t = new Matrix(); t.setSkew(kx, ky, px, py);
        mul(m, m, t.m); return true;
    }
    public boolean preSkew(float kx, float ky) { return preSkew(kx, ky, 0f, 0f); }
    public boolean preConcat(Matrix other) { if (other != null) mul(m, m, other.m); return true; }

    public boolean postTranslate(float dx, float dy) {
        Matrix t = new Matrix(); t.setTranslate(dx, dy);
        mul(m, t.m, m); return true;
    }

    public boolean postScale(float sx, float sy, float px, float py) {
        Matrix t = new Matrix(); t.setScale(sx, sy, px, py);
        mul(m, t.m, m); return true;
    }

    public boolean postScale(float sx, float sy) { return postScale(sx, sy, 0f, 0f); }

    public boolean postRotate(float degrees, float px, float py) {
        Matrix t = new Matrix(); t.setRotate(degrees, px, py);
        mul(m, t.m, m); return true;
    }

    public boolean postRotate(float degrees) { return postRotate(degrees, 0f, 0f); }
    public boolean postSkew(float kx, float ky, float px, float py) {
        Matrix t = new Matrix(); t.setSkew(kx, ky, px, py);
        mul(m, t.m, m); return true;
    }
    public boolean postSkew(float kx, float ky) { return postSkew(kx, ky, 0f, 0f); }
    public boolean postConcat(Matrix other) { if (other != null) mul(m, other.m, m); return true; }

    public boolean setRectToRect(RectF src, RectF dst, ScaleToFit stf) {
        if (src == null || dst == null || src.isEmpty()) { reset(); return false; }
        float sx = dst.width() / src.width();
        float sy = dst.height() / src.height();
        if (stf != ScaleToFit.FILL) {
            float s = Math.min(sx, sy);
            sx = s; sy = s;
        }
        setTranslate(-src.left, -src.top);
        postScale(sx, sy);
        postTranslate(dst.left, dst.top);
        return true;
    }

    public boolean invert(Matrix inverse) {
        float det = m[0] * (m[4] * m[8] - m[5] * m[7])
                  - m[1] * (m[3] * m[8] - m[5] * m[6])
                  + m[2] * (m[3] * m[7] - m[4] * m[6]);
        if (Math.abs(det) < 1e-12f) return false;
        if (inverse == null) return true;
        float invDet = 1.0f / det;
        float[] r = new float[9];
        r[0] =  (m[4] * m[8] - m[5] * m[7]) * invDet;
        r[1] = -(m[1] * m[8] - m[2] * m[7]) * invDet;
        r[2] =  (m[1] * m[5] - m[2] * m[4]) * invDet;
        r[3] = -(m[3] * m[8] - m[5] * m[6]) * invDet;
        r[4] =  (m[0] * m[8] - m[2] * m[6]) * invDet;
        r[5] = -(m[0] * m[5] - m[2] * m[3]) * invDet;
        r[6] =  (m[3] * m[7] - m[4] * m[6]) * invDet;
        r[7] = -(m[0] * m[7] - m[1] * m[6]) * invDet;
        r[8] =  (m[0] * m[4] - m[1] * m[3]) * invDet;
        System.arraycopy(r, 0, inverse.m, 0, 9);
        return true;
    }

    public void mapPoints(float[] dst, int dstIndex, float[] src, int srcIndex, int pointCount) {
        if (dst == null || src == null) return;
        for (int i = 0; i < pointCount; i++) {
            float x = src[srcIndex + i * 2];
            float y = src[srcIndex + i * 2 + 1];
            float w = m[6] * x + m[7] * y + m[8];
            if (w == 0f) w = 1f;
            dst[dstIndex + i * 2]     = (m[0] * x + m[1] * y + m[2]) / w;
            dst[dstIndex + i * 2 + 1] = (m[3] * x + m[4] * y + m[5]) / w;
        }
    }

    public void mapPoints(float[] dst, float[] src) { mapPoints(dst, 0, src, 0, src.length / 2); }
    public void mapPoints(float[] pts) { mapPoints(pts, 0, pts, 0, pts.length / 2); }

    public boolean mapRect(RectF dst, RectF src) {
        if (dst == null || src == null) return false;
        float[] pts = { src.left, src.top, src.right, src.top, src.right, src.bottom, src.left, src.bottom };
        mapPoints(pts);
        float l = Math.min(Math.min(pts[0], pts[2]), Math.min(pts[4], pts[6]));
        float r = Math.max(Math.max(pts[0], pts[2]), Math.max(pts[4], pts[6]));
        float t = Math.min(Math.min(pts[1], pts[3]), Math.min(pts[5], pts[7]));
        float b = Math.max(Math.max(pts[1], pts[3]), Math.max(pts[5], pts[7]));
        dst.set(l, t, r, b);
        return rectStaysRect();
    }

    public boolean mapRect(RectF rect) { return mapRect(rect, rect); }
    public float mapRadius(float radius) { return radius * (float) Math.sqrt(Math.abs(m[0] * m[4] - m[1] * m[3])); }

    @Override
    public boolean equals(Object obj) {
        return (obj instanceof Matrix) && Arrays.equals(m, ((Matrix) obj).m);
    }

    @Override
    public int hashCode() { return Arrays.hashCode(m); }
}
