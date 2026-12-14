package android.graphics;

import com.afw.AfwFont;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

/** Software ARGB_8888 Canvas rasterizer writing directly to Bitmap's int[] pixel buffer. */
public class Canvas {
    public static final int ALL_SAVE_FLAG = 0x1F;

    public enum VertexMode {
        TRIANGLES(0),
        TRIANGLE_STRIP(1),
        TRIANGLE_FAN(2);
        final int nativeInt;
        VertexMode(int nativeInt) { this.nativeInt = nativeInt; }
    }

    private static final class State {
        final float m00, m01, m02, m10, m11, m12;
        final int cl, ct, cr, cb;
        State(float m00, float m01, float m02, float m10, float m11, float m12,
              int cl, int ct, int cr, int cb) {
            this.m00 = m00; this.m01 = m01; this.m02 = m02;
            this.m10 = m10; this.m11 = m11; this.m12 = m12;
            this.cl = cl; this.ct = ct; this.cr = cr; this.cb = cb;
        }
    }

    private Bitmap mBitmap;
    private int[] mPixels;
    private int mW, mH;
    private int mDensity = Bitmap.DENSITY_NONE;
    private int mRenderNodeDepth = 0;
    private com.afw.AfwDisplayList mDisplayList;
    private boolean mMatrixDirty = false;
    // 2D affine current transform matrix:
    //   x' = m00*x + m01*y + m02
    //   y' = m10*x + m11*y + m12
    private float m00 = 1f, m01 = 0f, m02 = 0f;
    private float m10 = 0f, m11 = 1f, m12 = 0f;
    private int mClipL, mClipT, mClipR, mClipB;
    private final Deque<State> mStack = new ArrayDeque<>();

    public Canvas() {}
    public Canvas(Bitmap bitmap) { setBitmap(bitmap); }

    void initVirtualBounds(int w, int h) {
        mDisplayList = null;
        mBitmap = null;
        mPixels = null;
        mW = Math.max(0, w);
        mH = Math.max(0, h);
        resetForFrame(0);
    }

    public void setDisplayList(com.afw.AfwDisplayList dl, int width, int height) {
        mDisplayList = dl;
        mBitmap = null;
        mPixels = null;
        mW = Math.max(0, width);
        mH = Math.max(0, height);
        resetForFrame(0);
    }

    public void setBitmap(Bitmap bitmap) {
        mDisplayList = null;
        mBitmap = bitmap;
        if (bitmap != null) {
            mPixels = bitmap.getPixelsArray();
            mW = bitmap.getWidth();
            mH = bitmap.getHeight();
        } else {
            mPixels = null; mW = 0; mH = 0;
        }
        resetForFrame(0);
    }

    private void syncMatrix() {
        if (mDisplayList != null && mMatrixDirty) {
            mDisplayList.opSetMatrix(m00, m01, m02, m10, m11, m12);
            mMatrixDirty = false;
        }
    }

    private void bumpTarget() {
        if (mBitmap != null) mBitmap.bumpGeneration();
    }

    private static int styleOf(Paint p) {
        Paint.Style s = p.getStyle();
        if (s == Paint.Style.STROKE) return com.afw.AfwDisplayList.STYLE_STROKE;
        if (s == Paint.Style.FILL_AND_STROKE) return com.afw.AfwDisplayList.STYLE_FILL_AND_STROKE;
        return com.afw.AfwDisplayList.STYLE_FILL;
    }

    public void resetForFrame(int clearColor) {
        mStack.clear();
        m00 = 1f; m01 = 0f; m02 = 0f;
        m10 = 0f; m11 = 1f; m12 = 0f;
        mClipL = 0; mClipT = 0; mClipR = mW; mClipB = mH;
        mMatrixDirty = false;
        if (mDisplayList != null) {
            mDisplayList.reset();
            if (clearColor != 0) mDisplayList.opClear(clearColor);
        } else if (mPixels != null && clearColor != 0) {
            Arrays.fill(mPixels, clearColor);
            bumpTarget();
        }
    }

    public int getWidth() { return mW; }
    public int getHeight() { return mH; }
    public int getDensity() { return mDensity; }
    public void setDensity(int density) { mDensity = density; }
    public boolean isHardwareAccelerated() { return mDisplayList != null; }
    public int getMaximumBitmapWidth() { return 4096; }
    public int getMaximumBitmapHeight() { return 4096; }
    public boolean isOpaque() { return false; }
    public void enableZ() {}
    public void disableZ() {}

    private boolean isTranslateOnly() {
        return m00 == 1f && m01 == 0f && m10 == 0f && m11 == 1f;
    }

    private float mapX(float x, float y) { return m00 * x + m01 * y + m02; }
    private float mapY(float x, float y) { return m10 * x + m11 * y + m12; }

    private float linearScale() {
        if (isTranslateOnly()) return 1f;
        float det = Math.abs(m00 * m11 - m01 * m10);
        return det > 0f ? (float) Math.sqrt(det) : 1f;
    }

    public int getSaveCount() {
        return mStack.size() + 1;
    }

    public int save() {
        int prevCount = mStack.size() + 1;
        mStack.push(new State(m00, m01, m02, m10, m11, m12, mClipL, mClipT, mClipR, mClipB));
        if (mDisplayList != null) {
            syncMatrix();
            mDisplayList.opSave();
        }
        return prevCount;
    }

    @Deprecated
    public int save(int saveFlags) {
        return save();
    }

    private int saveLayerInternal(float l, float t, float r, float b, boolean hasBounds, int alpha) {
        int prevCount = mStack.size() + 1;
        mStack.push(new State(m00, m01, m02, m10, m11, m12, mClipL, mClipT, mClipR, mClipB));
        if (mDisplayList != null) {
            syncMatrix();
            if (hasBounds) {
                mDisplayList.opSaveLayer(alpha, l, t, r, b);
                updateLocalClipRect(l, t, r, b);
            } else {
                mDisplayList.opSaveLayer(alpha, 0f, 0f, 0f, 0f);
            }
        } else if (hasBounds) {
            updateLocalClipRect(l, t, r, b);
        }
        return prevCount;
    }

    public int saveLayer(RectF bounds, Paint paint) {
        int a = (paint != null) ? paint.getAlpha() : 255;
        if (bounds != null) return saveLayerInternal(bounds.left, bounds.top, bounds.right, bounds.bottom, true, a);
        return saveLayerInternal(0f, 0f, 0f, 0f, false, a);
    }

    public int saveLayer(RectF bounds, Paint paint, int saveFlags) {
        return saveLayer(bounds, paint);
    }

    public int saveLayer(float left, float top, float right, float bottom, Paint paint) {
        int a = (paint != null) ? paint.getAlpha() : 255;
        return saveLayerInternal(left, top, right, bottom, true, a);
    }

    public int saveLayer(float left, float top, float right, float bottom, Paint paint, int saveFlags) {
        return saveLayer(left, top, right, bottom, paint);
    }

    public int saveLayerAlpha(RectF bounds, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        if (bounds != null) return saveLayerInternal(bounds.left, bounds.top, bounds.right, bounds.bottom, true, a);
        return saveLayerInternal(0f, 0f, 0f, 0f, false, a);
    }

    public int saveLayerAlpha(RectF bounds, int alpha, int saveFlags) {
        return saveLayerAlpha(bounds, alpha);
    }

    public int saveLayerAlpha(float left, float top, float right, float bottom, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return saveLayerInternal(left, top, right, bottom, true, a);
    }

    public int saveLayerAlpha(float left, float top, float right, float bottom, int alpha, int saveFlags) {
        return saveLayerAlpha(left, top, right, bottom, alpha);
    }

    public void restore() {
        if (!mStack.isEmpty()) {
            State s = mStack.pop();
            m00 = s.m00; m01 = s.m01; m02 = s.m02;
            m10 = s.m10; m11 = s.m11; m12 = s.m12;
            mClipL = s.cl; mClipT = s.ct; mClipR = s.cr; mClipB = s.cb;
            mMatrixDirty = false;
            if (mDisplayList != null) mDisplayList.opRestore();
        }
    }

    public void restoreToCount(int saveCount) {
        if (saveCount < 1) saveCount = 1;
        while (mStack.size() + 1 > saveCount && !mStack.isEmpty()) restore();
    }

    public void translate(float dx, float dy) {
        m02 += m00 * dx + m01 * dy;
        m12 += m10 * dx + m11 * dy;
        mMatrixDirty = true;
    }

    public void scale(float sx, float sy) {
        m00 *= sx; m01 *= sy;
        m10 *= sx; m11 *= sy;
        mMatrixDirty = true;
    }

    public final void scale(float sx, float sy, float px, float py) {
        if (sx == 1f && sy == 1f) return;
        translate(px, py);
        scale(sx, sy);
        translate(-px, -py);
    }

    public void rotate(float degrees) {
        if (degrees == 0f) return;
        double rad = Math.toRadians(degrees);
        float c = (float) Math.cos(rad);
        float s = (float) Math.sin(rad);
        float n00 = m00 * c + m01 * s;
        float n01 = -m00 * s + m01 * c;
        float n10 = m10 * c + m11 * s;
        float n11 = -m10 * s + m11 * c;
        m00 = n00; m01 = n01;
        m10 = n10; m11 = n11;
        mMatrixDirty = true;
    }

    public final void rotate(float degrees, float px, float py) {
        if (degrees == 0f) return;
        translate(px, py);
        rotate(degrees);
        translate(-px, -py);
    }

    public void skew(float sx, float sy) {
        if (sx == 0f && sy == 0f) return;
        float n00 = m00 + m01 * sy;
        float n01 = m00 * sx + m01;
        float n10 = m10 + m11 * sy;
        float n11 = m10 * sx + m11;
        m00 = n00; m01 = n01;
        m10 = n10; m11 = n11;
        mMatrixDirty = true;
    }

    public void concat(Matrix matrix) {
        if (matrix == null || matrix.isIdentity()) return;
        float[] v = new float[9];
        matrix.getValues(v);
        float n00 = m00 * v[0] + m01 * v[3];
        float n01 = m00 * v[1] + m01 * v[4];
        float n02 = m00 * v[2] + m01 * v[5] + m02;
        float n10 = m10 * v[0] + m11 * v[3];
        float n11 = m10 * v[1] + m11 * v[4];
        float n12 = m10 * v[2] + m11 * v[5] + m12;
        m00 = n00; m01 = n01; m02 = n02;
        m10 = n10; m11 = n11; m12 = n12;
        mMatrixDirty = true;
    }

    public void setMatrix(Matrix matrix) {
        if (matrix == null) {
            m00 = 1f; m01 = 0f; m02 = 0f;
            m10 = 0f; m11 = 1f; m12 = 0f;
            mMatrixDirty = true;
            return;
        }
        float[] v = new float[9];
        matrix.getValues(v);
        m00 = v[0]; m01 = v[1]; m02 = v[2];
        m10 = v[3]; m11 = v[4]; m12 = v[5];
        mMatrixDirty = true;
    }

    public void getMatrix(Matrix ctm) {
        if (ctm == null) return;
        ctm.setValues(new float[] { m00, m01, m02, m10, m11, m12, 0f, 0f, 1f });
    }

    @Deprecated
    public final Matrix getMatrix() {
        Matrix m = new Matrix();
        getMatrix(m);
        return m;
    }

    private boolean updateLocalClipRect(float l, float t, float r, float b) {
        if (!Float.isFinite(l) || !Float.isFinite(t) || !Float.isFinite(r) || !Float.isFinite(b)
                || l >= r || t >= b) {
            mClipR = mClipL;
            mClipB = mClipT;
            return false;
        }
        int il, it, ir, ib;
        if (isTranslateOnly()) {
            il = Math.round(l + m02);
            it = Math.round(t + m12);
            ir = Math.round(r + m02);
            ib = Math.round(b + m12);
        } else {
            float x0 = mapX(l, t), y0 = mapY(l, t);
            float x1 = mapX(r, t), y1 = mapY(r, t);
            float x2 = mapX(r, b), y2 = mapY(r, b);
            float x3 = mapX(l, b), y3 = mapY(l, b);
            il = (int) Math.floor(Math.min(Math.min(x0, x1), Math.min(x2, x3)));
            it = (int) Math.floor(Math.min(Math.min(y0, y1), Math.min(y2, y3)));
            ir = (int) Math.ceil(Math.max(Math.max(x0, x1), Math.max(x2, x3)));
            ib = (int) Math.ceil(Math.max(Math.max(y0, y1), Math.max(y2, y3)));
        }
        mClipL = Math.max(mClipL, il);
        mClipT = Math.max(mClipT, it);
        mClipR = Math.min(mClipR, ir);
        mClipB = Math.min(mClipB, ib);
        return mClipL < mClipR && mClipT < mClipB;
    }

    public boolean clipRect(float l, float t, float r, float b) {
        boolean nonEmpty = updateLocalClipRect(l, t, r, b);
        if (mDisplayList != null) {
            syncMatrix();
            if (!Float.isFinite(l) || !Float.isFinite(t) || !Float.isFinite(r) || !Float.isFinite(b)
                    || l >= r || t >= b) {
                mDisplayList.opClipRect(0f, 0f, 0f, 0f);
            } else {
                mDisplayList.opClipRect(l, t, r, b);
            }
        }
        return nonEmpty;
    }

    public boolean clipRect(int l, int t, int r, int b) {
        return clipRect((float) l, (float) t, (float) r, (float) b);
    }

    public boolean clipRect(Rect r) {
        return r != null && clipRect(r.left, r.top, r.right, r.bottom);
    }

    public boolean clipRect(RectF r) {
        return r != null && clipRect(r.left, r.top, r.right, r.bottom);
    }

    public boolean clipRect(float l, float t, float r, float b, Region.Op op) {
        if (op == Region.Op.DIFFERENCE) return clipOutRect(l, t, r, b);
        return clipRect(l, t, r, b);
    }

    public boolean clipRect(Rect r, Region.Op op) {
        return r != null && clipRect(r.left, r.top, r.right, r.bottom, op);
    }

    public boolean clipRect(RectF r, Region.Op op) {
        return r != null && clipRect(r.left, r.top, r.right, r.bottom, op);
    }

    public boolean clipOutRect(float l, float t, float r, float b) {
        return mClipL < mClipR && mClipT < mClipB;
    }

    public boolean clipOutRect(int l, int t, int r, int b) {
        return clipOutRect((float) l, (float) t, (float) r, (float) b);
    }

    public boolean clipOutRect(Rect r) {
        return r != null && clipOutRect(r.left, r.top, r.right, r.bottom);
    }

    public boolean clipOutRect(RectF r) {
        return r != null && clipOutRect(r.left, r.top, r.right, r.bottom);
    }

    public boolean clipPath(Path path) {
        if (path == null) return false;
        RectF b = new RectF();
        path.computeBounds(b, true);
        if (b.isEmpty()) {
            mClipR = mClipL;
            mClipB = mClipT;
            if (mDisplayList != null) {
                syncMatrix();
                mDisplayList.opClipRect(0f, 0f, 0f, 0f);
            }
            return false;
        }
        if (mDisplayList != null && !path.mCmds.isEmpty()) {
            boolean nonEmpty = updateLocalClipRect(b.left, b.top, b.right, b.bottom);
            emitClipPathDl(path);
            return nonEmpty;
        }
        return clipRect(b);
    }

    private void emitClipPathDl(Path path) {
        int n = path.mCmds.size();
        if (n <= 0 || n > 65536) return;
        int[] verbs = new int[n];
        float[] pts = new float[n * 2];
        int pi = 0;
        for (int i = 0; i < n; i++) {
            int c = path.mCmds.get(i)[0];
            float[] pt = path.mPts.get(i);
            if (c == Path.CMD_MOVE) {
                verbs[i] = com.afw.AfwDisplayList.PATH_MOVE;
                pts[pi++] = pt[0]; pts[pi++] = pt[1];
            } else if (c == Path.CMD_LINE) {
                verbs[i] = com.afw.AfwDisplayList.PATH_LINE;
                pts[pi++] = pt[0]; pts[pi++] = pt[1];
            } else {
                verbs[i] = com.afw.AfwDisplayList.PATH_CLOSE;
            }
        }
        int fm = (path.getFillType() == Path.FillType.EVEN_ODD || path.getFillType() == Path.FillType.INVERSE_EVEN_ODD)
            ? com.afw.AfwDisplayList.FILL_EVEN_ODD : com.afw.AfwDisplayList.FILL_WINDING;
        syncMatrix();
        mDisplayList.opClipPath(fm, verbs, pts, n);
    }

    public boolean clipPath(Path path, Region.Op op) {
        if (op == Region.Op.DIFFERENCE) return clipOutPath(path);
        return clipPath(path);
    }

    public boolean clipOutPath(Path path) {
        return mClipL < mClipR && mClipT < mClipB;
    }

    public boolean quickReject(float l, float t, float r, float b) {
        if (!Float.isFinite(l) || !Float.isFinite(t) || !Float.isFinite(r) || !Float.isFinite(b)
                || l >= r || t >= b) {
            return true;
        }
        float x0 = mapX(l, t), y0 = mapY(l, t);
        float x1 = mapX(r, t), y1 = mapY(r, t);
        float x2 = mapX(r, b), y2 = mapY(r, b);
        float x3 = mapX(l, b), y3 = mapY(l, b);
        float minX = Math.min(Math.min(x0, x1), Math.min(x2, x3));
        float maxX = Math.max(Math.max(x0, x1), Math.max(x2, x3));
        float minY = Math.min(Math.min(y0, y1), Math.min(y2, y3));
        float maxY = Math.max(Math.max(y0, y1), Math.max(y2, y3));
        return maxX <= mClipL || minX >= mClipR || maxY <= mClipT || minY >= mClipB;
    }

    public boolean quickReject(RectF rect) {
        return rect == null || quickReject(rect.left, rect.top, rect.right, rect.bottom);
    }

    public boolean quickReject(Path path) {
        if (path == null) return true;
        RectF b = new RectF();
        path.computeBounds(b, true);
        return quickReject(b);
    }

    public boolean getClipBounds(Rect bounds) {
        int cl = Math.max(0, mClipL);
        int ct = Math.max(0, mClipT);
        int cr = Math.min(mW, mClipR);
        int cb = Math.min(mH, mClipB);
        if (cl >= cr || ct >= cb) {
            if (bounds != null) bounds.setEmpty();
            return false;
        }
        int l, t, r, b;
        if (isTranslateOnly()) {
            l = Math.round(cl - m02);
            t = Math.round(ct - m12);
            r = Math.round(cr - m02);
            b = Math.round(cb - m12);
        } else {
            float det = m00 * m11 - m01 * m10;
            if (Math.abs(det) < 1e-12f) {
                if (bounds != null) bounds.setEmpty();
                return false;
            }
            float inv = 1f / det;
            float[] cx = { cl, cr, cr, cl };
            float[] cy = { ct, ct, cb, cb };
            float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < 4; i++) {
                float dx = cx[i] - m02, dy = cy[i] - m12;
                float lx = ( m11 * dx - m01 * dy) * inv;
                float ly = (-m10 * dx + m00 * dy) * inv;
                minX = Math.min(minX, lx); maxX = Math.max(maxX, lx);
                minY = Math.min(minY, ly); maxY = Math.max(maxY, ly);
            }
            l = (int) Math.floor(minX);
            t = (int) Math.floor(minY);
            r = (int) Math.ceil(maxX);
            b = (int) Math.ceil(maxY);
        }
        if (bounds != null) bounds.set(l, t, r, b);
        return l < r && t < b;
    }

    public final Rect getClipBounds() {
        Rect r = new Rect();
        getClipBounds(r);
        return r;
    }

    private void plot(int x, int y, int argb) {
        if (mPixels == null || x < mClipL || x >= mClipR || y < mClipT || y >= mClipB) return;
        if (x < 0 || x >= mW || y < 0 || y >= mH) return;
        mPixels[y * mW + x] = AfwFont.blend(mPixels[y * mW + x], argb);
    }

    public void drawColor(int color) {
        if (mDisplayList != null) {
            if (((color >>> 24) & 0xFF) == 0) return;
            mDisplayList.opSave();
            mDisplayList.opSetMatrix(1f, 0f, 0f, 0f, 1f, 0f);
            mDisplayList.opDrawRect(color, com.afw.AfwDisplayList.STYLE_FILL,
                Math.max(0, mClipL), Math.max(0, mClipT), Math.min(mW, mClipR), Math.min(mH, mClipB), 0f);
            mDisplayList.opRestore();
            return;
        }
        if (mPixels == null) return;
        int x0 = Math.max(0, mClipL), y0 = Math.max(0, mClipT);
        int x1 = Math.min(mW, mClipR), y1 = Math.min(mH, mClipB);
        if (x0 >= x1 || y0 >= y1) return;
        int a = (color >>> 24) & 0xFF;
        if (a == 0) return;
        for (int y = y0; y < y1; y++) {
            int row = y * mW;
            if (a == 255) {
                Arrays.fill(mPixels, row + x0, row + x1, color);
            } else {
                for (int x = x0; x < x1; x++) mPixels[row + x] = AfwFont.blend(mPixels[row + x], color);
            }
        }
        bumpTarget();
    }

    public void drawColor(int color, PorterDuff.Mode mode) {
        if (mDisplayList != null) {
            if (mode == PorterDuff.Mode.CLEAR) {
                mDisplayList.opClear(0);
            } else {
                drawColor(color);
            }
            return;
        }
        if (mode == PorterDuff.Mode.CLEAR) {
            if (mPixels == null) return;
            int x0 = Math.max(0, mClipL), y0 = Math.max(0, mClipT);
            int x1 = Math.min(mW, mClipR), y1 = Math.min(mH, mClipB);
            if (x0 >= x1 || y0 >= y1) return;
            for (int y = y0; y < y1; y++) Arrays.fill(mPixels, y * mW + x0, y * mW + x1, 0);
            bumpTarget();
            return;
        }
        if (mode == PorterDuff.Mode.SRC) {
            if (mPixels == null) return;
            int x0 = Math.max(0, mClipL), y0 = Math.max(0, mClipT);
            int x1 = Math.min(mW, mClipR), y1 = Math.min(mH, mClipB);
            if (x0 >= x1 || y0 >= y1) return;
            for (int y = y0; y < y1; y++) Arrays.fill(mPixels, y * mW + x0, y * mW + x1, color);
            bumpTarget();
            return;
        }
        drawColor(color);
    }

    public void drawColor(long color) {
        drawColor(Color.toArgb(color));
    }

    public void drawColor(int color, BlendMode mode) {
        if (mode == BlendMode.CLEAR) {
            drawColor(color, PorterDuff.Mode.CLEAR);
        } else if (mode == BlendMode.SRC) {
            drawColor(color, PorterDuff.Mode.SRC);
        } else {
            drawColor(color);
        }
    }

    public void drawColor(long color, BlendMode mode) {
        drawColor(Color.toArgb(color), mode);
    }

    public void drawARGB(int a, int r, int g, int b) {
        drawColor(((a & 0xFF) << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF));
    }

    public void drawRGB(int r, int g, int b) {
        drawARGB(255, r, g, b);
    }

    public void drawPaint(Paint paint) {
        if (paint != null) drawColor(paint.getColor());
    }

    /** Internal GPU gradient helper used by GradientDrawable when hardware-accelerated. */
    public void drawGradientRoundRect(int gradType, int[] stopColors, float[] stopPos,
                                      float l, float t, float r, float b, float rx, float ry,
                                      float gx0, float gy0, float gx1, float gy1) {
        if (mDisplayList == null || stopColors == null || stopColors.length < 2) return;
        syncMatrix();
        mDisplayList.opDrawGradientRoundRect(gradType, stopColors, stopPos, l, t, r, b, rx, ry, gx0, gy0, gx1, gy1);
    }

    public void drawRect(Rect r, Paint p) {
        if (r != null) drawRect(r.left, r.top, r.right, r.bottom, p);
    }

    public void drawRect(RectF r, Paint p) {
        if (r != null) drawRect(r.left, r.top, r.right, r.bottom, p);
    }

    public void drawRect(float l, float t, float r, float b, Paint p) {
        if (p == null) return;
        if (p.getPathEffect() instanceof DashPathEffect && p.getStyle() != Paint.Style.FILL &&
                p.getBlendMode() != BlendMode.CLEAR && p.getBlendMode() != BlendMode.SRC) {
            Path path = new Path();
            path.addRect(l, t, r, b, Path.Direction.CW);
            drawPath(path, p);
            return;
        }
        BlendMode bm = p.getBlendMode();
        boolean isClear = (bm == BlendMode.CLEAR);
        if (mDisplayList != null) {
            if (isClear) return;
            int color = p.getColor();
            if (((color >>> 24) & 0xFF) == 0) return;
            syncMatrix();
            mDisplayList.opDrawRect(color, styleOf(p), l, t, r, b, p.getStrokeWidth());
            return;
        }
        if (mPixels == null) return;
        if (isClear || bm == BlendMode.SRC) {
            int x0 = Math.round(Math.min(mapX(l, t), mapX(r, b)));
            int y0 = Math.round(Math.min(mapY(l, t), mapY(r, b)));
            int x1 = Math.round(Math.max(mapX(l, t), mapX(r, b)));
            int y1 = Math.round(Math.max(mapY(l, t), mapY(r, b)));
            x0 = Math.max(Math.max(0, mClipL), x0);
            y0 = Math.max(Math.max(0, mClipT), y0);
            x1 = Math.min(Math.min(mW, mClipR), x1);
            y1 = Math.min(Math.min(mH, mClipB), y1);
            if (x0 < x1 && y0 < y1) {
                int fill = isClear ? 0 : p.getColor();
                for (int y = y0; y < y1; y++) Arrays.fill(mPixels, y * mW + x0, y * mW + x1, fill);
                bumpTarget();
            }
            return;
        }
        if (!isTranslateOnly()) {
            Path rectPath = new Path();
            rectPath.moveTo(l, t);
            rectPath.lineTo(r, t);
            rectPath.lineTo(r, b);
            rectPath.lineTo(l, b);
            rectPath.close();
            drawPath(rectPath, p);
            return;
        }
        int color = p.getColor();
        int x0 = Math.round(l + m02), y0 = Math.round(t + m12);
        int x1 = Math.round(r + m02), y1 = Math.round(b + m12);
        if (x0 > x1) { int tmp = x0; x0 = x1; x1 = tmp; }
        if (y0 > y1) { int tmp = y0; y0 = y1; y1 = tmp; }
        if (p.getStyle() == Paint.Style.STROKE) {
            int sw = Math.max(1, Math.round(p.getStrokeWidth()));
            fillRaw(x0, y0, x1, y0 + sw, color);
            fillRaw(x0, y1 - sw, x1, y1, color);
            fillRaw(x0, y0, x0 + sw, y1, color);
            fillRaw(x1 - sw, y0, x1, y1, color);
        } else {
            fillRaw(x0, y0, x1, y1, color);
        }
    }

    private void fillRaw(int x0, int y0, int x1, int y1, int color) {
        int a = (color >>> 24) & 0xFF;
        if (a == 0) return;
        x0 = Math.max(Math.max(0, mClipL), x0);
        y0 = Math.max(Math.max(0, mClipT), y0);
        x1 = Math.min(Math.min(mW, mClipR), x1);
        y1 = Math.min(Math.min(mH, mClipB), y1);
        if (x0 >= x1 || y0 >= y1) return;
        for (int y = y0; y < y1; y++) {
            int row = y * mW;
            if (a == 255) Arrays.fill(mPixels, row + x0, row + x1, color);
            else for (int x = x0; x < x1; x++) mPixels[row + x] = AfwFont.blend(mPixels[row + x], color);
        }
        bumpTarget();
    }

    public void drawRoundRect(RectF r, float rx, float ry, Paint p) {
        if (r != null) drawRoundRect(r.left, r.top, r.right, r.bottom, rx, ry, p);
    }

    public void drawRoundRect(float l, float t, float r, float b, float rx, float ry, Paint p) {
        if (p == null) return;
        if (p.getPathEffect() instanceof DashPathEffect && p.getStyle() != Paint.Style.FILL) {
            Path path = new Path();
            path.addRoundRect(l, t, r, b, rx, ry, Path.Direction.CW);
            drawPath(path, p);
            return;
        }
        if (mDisplayList != null) {
            int color = p.getColor();
            if (((color >>> 24) & 0xFF) == 0) return;
            syncMatrix();
            float crx = Math.max(0f, Math.min(rx, Math.abs(r - l) * 0.5f));
            float cry = Math.max(0f, Math.min(ry, Math.abs(b - t) * 0.5f));
            mDisplayList.opDrawRoundRect(color, styleOf(p), l, t, r, b, crx, cry, p.getStrokeWidth());
            return;
        }
        if (mPixels == null) return;
        if (!isTranslateOnly()) {
            drawRect(l, t, r, b, p);
            return;
        }
        float rad = Math.max(0f, Math.min(Math.min(rx, ry), Math.min((r - l) * 0.5f, (b - t) * 0.5f)));
        if (rad < 1.5f) { drawRect(l, t, r, b, p); return; }
        int color = p.getColor();
        int x0 = Math.round(l + m02), y0 = Math.round(t + m12);
        int x1 = Math.round(r + m02), y1 = Math.round(b + m12);
        int ir = Math.round(rad);
        int r2 = ir * ir;
        int cx0 = Math.max(Math.max(0, mClipL), x0);
        int cy0 = Math.max(Math.max(0, mClipT), y0);
        int cx1 = Math.min(Math.min(mW, mClipR), x1);
        int cy1 = Math.min(Math.min(mH, mClipB), y1);
        boolean stroke = p.getStyle() == Paint.Style.STROKE;
        int sw = Math.max(1, Math.round(p.getStrokeWidth()));
        int innerR2 = Math.max(0, (ir - sw) * (ir - sw));
        for (int y = cy0; y < cy1; y++) {
            int dy = 0;
            if (y < y0 + ir) dy = (y0 + ir) - y;
            else if (y >= y1 - ir) dy = y - (y1 - ir - 1);
            int row = y * mW;
            for (int x = cx0; x < cx1; x++) {
                int dx = 0;
                if (x < x0 + ir) dx = (x0 + ir) - x;
                else if (x >= x1 - ir) dx = x - (x1 - ir - 1);
                if (dx > 0 && dy > 0) {
                    int d2 = dx * dx + dy * dy;
                    if (d2 > r2) continue;
                    if (stroke && d2 < innerR2) continue;
                } else if (stroke) {
                    if (x >= x0 + sw && x < x1 - sw && y >= y0 + sw && y < y1 - sw) continue;
                }
                mPixels[row + x] = AfwFont.blend(mPixels[row + x], color);
            }
        }
        bumpTarget();
    }

    public void drawCircle(float cx, float cy, float radius, Paint p) {
        if (p == null || radius <= 0f) return;
        if (p.getPathEffect() instanceof DashPathEffect && p.getStyle() != Paint.Style.FILL) {
            Path path = new Path();
            path.addCircle(cx, cy, radius, Path.Direction.CW);
            drawPath(path, p);
            return;
        }
        if (mDisplayList != null) {
            int color = p.getColor();
            if (((color >>> 24) & 0xFF) == 0) return;
            syncMatrix();
            mDisplayList.opDrawOval(color, styleOf(p), cx - radius, cy - radius, cx + radius, cy + radius, p.getStrokeWidth());
            return;
        }
        if (mPixels == null) return;
        int color = p.getColor();
        float fx = mapX(cx, cy), fy = mapY(cx, cy);
        float s = linearScale();
        float sr = radius * s;
        if (sr <= 0f) return;
        int x0 = Math.max(Math.max(0, mClipL), (int) Math.floor(fx - sr));
        int y0 = Math.max(Math.max(0, mClipT), (int) Math.floor(fy - sr));
        int x1 = Math.min(Math.min(mW, mClipR), (int) Math.ceil(fx + sr) + 1);
        int y1 = Math.min(Math.min(mH, mClipB), (int) Math.ceil(fy + sr) + 1);
        float r2 = sr * sr;
        float strokeW = Math.max(1f, p.getStrokeWidth() * s);
        float ir = Math.max(0f, sr - strokeW);
        float ir2 = ir * ir;
        boolean stroke = p.getStyle() == Paint.Style.STROKE;
        for (int y = y0; y < y1; y++) {
            float dy = y - fy;
            int row = y * mW;
            for (int x = x0; x < x1; x++) {
                float dx = x - fx;
                float d2 = dx * dx + dy * dy;
                if (d2 <= r2 && (!stroke || d2 >= ir2)) {
                    mPixels[row + x] = AfwFont.blend(mPixels[row + x], color);
                }
            }
        }
        bumpTarget();
    }

    public void drawOval(RectF oval, Paint paint) {
        if (oval != null) drawOval(oval.left, oval.top, oval.right, oval.bottom, paint);
    }

    public void drawOval(float left, float top, float right, float bottom, Paint paint) {
        if (paint == null) return;
        if (paint.getPathEffect() instanceof DashPathEffect && paint.getStyle() != Paint.Style.FILL) {
            Path path = new Path();
            path.addOval(left, top, right, bottom, Path.Direction.CW);
            drawPath(path, paint);
            return;
        }
        if (mDisplayList != null) {
            int color = paint.getColor();
            if (((color >>> 24) & 0xFF) == 0) return;
            syncMatrix();
            mDisplayList.opDrawOval(color, styleOf(paint), left, top, right, bottom, paint.getStrokeWidth());
            return;
        }
        if (mPixels == null) return;
        float rx = Math.abs(right - left) * 0.5f;
        float ry = Math.abs(bottom - top) * 0.5f;
        if (rx <= 0f || ry <= 0f) return;
        float cx = (left + right) * 0.5f;
        float cy = (top + bottom) * 0.5f;
        if (Math.abs(rx - ry) < 0.5f) {
            drawCircle(cx, cy, rx, paint);
            return;
        }
        Path p = new Path();
        int segs = 32;
        for (int i = 0; i < segs; i++) {
            double ang = (2.0 * Math.PI * i) / segs;
            float px = cx + (float) Math.cos(ang) * rx;
            float py = cy + (float) Math.sin(ang) * ry;
            if (i == 0) p.moveTo(px, py); else p.lineTo(px, py);
        }
        p.close();
        drawPath(p, paint);
    }

    public void drawArc(RectF oval, float startAngle, float sweepAngle, boolean useCenter, Paint paint) {
        if (oval != null) drawArc(oval.left, oval.top, oval.right, oval.bottom, startAngle, sweepAngle, useCenter, paint);
    }

    public void drawArc(float left, float top, float right, float bottom,
                        float startAngle, float sweepAngle, boolean useCenter, Paint paint) {
        if ((mPixels == null && mDisplayList == null) || paint == null || sweepAngle == 0f) return;
        if (Math.abs(sweepAngle) >= 360f) {
            drawOval(left, top, right, bottom, paint);
            return;
        }
        float rx = Math.abs(right - left) * 0.5f;
        float ry = Math.abs(bottom - top) * 0.5f;
        if (rx <= 0f || ry <= 0f) return;
        float cx = (left + right) * 0.5f;
        float cy = (top + bottom) * 0.5f;
        int steps = Math.max(8, (int) Math.ceil(Math.abs(sweepAngle) / 10f));
        Path p = new Path();
        if (useCenter) p.moveTo(cx, cy);
        for (int i = 0; i <= steps; i++) {
            double ang = Math.toRadians(startAngle + sweepAngle * i / steps);
            float px = cx + (float) Math.cos(ang) * rx;
            float py = cy + (float) Math.sin(ang) * ry;
            if (i == 0 && !useCenter) p.moveTo(px, py); else p.lineTo(px, py);
        }
        if (useCenter) p.close();
        drawPath(p, paint);
    }

    public void drawPoint(float x, float y, Paint p) {
        if (p == null) return;
        if (mDisplayList != null) {
            int color = p.getColor();
            if (((color >>> 24) & 0xFF) == 0) return;
            float half = Math.max(0.5f, p.getStrokeWidth() * 0.5f);
            syncMatrix();
            mDisplayList.opDrawRect(color, com.afw.AfwDisplayList.STYLE_FILL,
                x - half, y - half, x + half, y + half, 0f);
            return;
        }
        if (mPixels == null) return;
        int color = p.getColor();
        int sw = Math.max(1, Math.round(p.getStrokeWidth() * linearScale()));
        int half = sw / 2;
        int px = Math.round(mapX(x, y));
        int py = Math.round(mapY(x, y));
        if (sw == 1) {
            plot(px, py, color);
        } else {
            for (int oy = -half; oy <= half; oy++)
                for (int ox = -half; ox <= half; ox++)
                    plot(px + ox, py + oy, color);
        }
        bumpTarget();
    }

    public void drawPoints(float[] pts, int offset, int count, Paint paint) {
        if (pts == null || paint == null || offset < 0 || count < 2) return;
        int end = Math.min(pts.length, offset + count);
        for (int i = offset; i + 1 < end; i += 2) {
            drawPoint(pts[i], pts[i + 1], paint);
        }
    }

    public void drawPoints(float[] pts, Paint paint) {
        if (pts != null) drawPoints(pts, 0, pts.length, paint);
    }

    public void drawLine(float x0, float y0, float x1, float y1, Paint p) {
        if (p == null) return;
        if (p.getPathEffect() instanceof DashPathEffect) {
            Path path = new Path();
            path.moveTo(x0, y0); path.lineTo(x1, y1);
            Paint stroke = new Paint(p);
            stroke.setStyle(Paint.Style.STROKE);
            drawPath(path, stroke);
            return;
        }
        if (mDisplayList != null) {
            int color = p.getColor();
            if (((color >>> 24) & 0xFF) == 0) return;
            if (!Float.isFinite(x0) || !Float.isFinite(y0) || !Float.isFinite(x1) || !Float.isFinite(y1)) return;
            syncMatrix();
            mDisplayList.opDrawLine(color, x0, y0, x1, y1, Math.max(1f, p.getStrokeWidth()));
            return;
        }
        if (mPixels == null) return;
        int cl = Math.max(0, mClipL), ct = Math.max(0, mClipT);
        int cr = Math.min(mW, mClipR), cb = Math.min(mH, mClipB);
        if (cl >= cr || ct >= cb) return;
        float sx = mapX(x0, y0), sy = mapY(x0, y0);
        float ex = mapX(x1, y1), ey = mapY(x1, y1);
        if (!Float.isFinite(sx) || !Float.isFinite(sy) || !Float.isFinite(ex) || !Float.isFinite(ey)) return;
        int color = p.getColor();
        int sw = Math.max(1, Math.min(256, Math.round(p.getStrokeWidth() * linearScale())));
        int half = sw / 2;
        // Liang-Barsky clip in double precision so huge/offscreen coordinates clip accurately without hang.
        double minX = cl - half - 1.0, maxX = cr + half + 1.0;
        double minY = ct - half - 1.0, maxY = cb + half + 1.0;
        double ddx = (double) ex - (double) sx, ddy = (double) ey - (double) sy;
        double t0 = 0.0, t1 = 1.0;
        double[] pp = { -ddx, ddx, -ddy, ddy };
        double[] qq = { (double) sx - minX, maxX - (double) sx, (double) sy - minY, maxY - (double) sy };
        for (int k = 0; k < 4; k++) {
            if (pp[k] == 0.0) {
                if (qq[k] < 0.0) return;
            } else {
                double r = qq[k] / pp[k];
                if (pp[k] < 0.0) {
                    if (r > t1) return;
                    if (r > t0) t0 = r;
                } else {
                    if (r < t0) return;
                    if (r < t1) t1 = r;
                }
            }
        }
        double csx = (double) sx + t0 * ddx, csy = (double) sy + t0 * ddy;
        double cex = (double) sx + t1 * ddx, cey = (double) sy + t1 * ddy;
        double cdx = cex - csx, cdy = cey - csy;
        int maxSteps = Math.max(mW, mH) * 2 + sw * 4 + 16;
        int steps = Math.max(1, Math.min(maxSteps, (int) Math.ceil(Math.max(Math.abs(cdx), Math.abs(cdy)))));
        for (int i = 0; i <= steps; i++) {
            int px = (int) Math.round(csx + cdx * i / steps);
            int py = (int) Math.round(csy + cdy * i / steps);
            if (sw == 1) {
                plot(px, py, color);
            } else {
                for (int oy = -half; oy <= half; oy++)
                    for (int ox = -half; ox <= half; ox++)
                        plot(px + ox, py + oy, color);
            }
        }
        bumpTarget();
    }

    public void drawLines(float[] pts, int offset, int count, Paint paint) {
        if (pts == null || paint == null || offset < 0 || count < 4) return;
        int end = Math.min(pts.length, offset + count);
        for (int i = offset; i + 3 < end; i += 4) {
            drawLine(pts[i], pts[i + 1], pts[i + 2], pts[i + 3], paint);
        }
    }

    public void drawLines(float[] pts, Paint paint) {
        if (pts != null) drawLines(pts, 0, pts.length, paint);
    }

    public void drawPath(Path path, Paint p) {
        if (path == null || p == null || path.mCmds.isEmpty()) return;
        if (p.getPathEffect() instanceof DashPathEffect && p.getStyle() != Paint.Style.FILL) {
            Paint plain = new Paint(p);
            plain.setPathEffect(null);
            if (p.getStyle() == Paint.Style.FILL_AND_STROKE) {
                plain.setStyle(Paint.Style.FILL);
                drawPath(path, plain);
            }
            plain.setStyle(Paint.Style.STROKE);
            Path dashed = ((DashPathEffect)p.getPathEffect()).apply(path);
            if (dashed != null) drawPath(dashed, plain);
            return;
        }
        // The software stroke path calls drawLine below. A fill-only effect
        // must not accidentally recurse into the dashed line implementation.
        int color = p.getColor();
        if (((color >>> 24) & 0xFF) == 0) return;
        if (mDisplayList != null) {
            int n = path.mCmds.size();
            if (n <= 0 || n > 65536) return;
            int[] verbs = new int[n];
            float[] pts = new float[n * 2];
            int pi = 0;
            for (int i = 0; i < n; i++) {
                int c = path.mCmds.get(i)[0];
                float[] pt = path.mPts.get(i);
                if (c == Path.CMD_MOVE) {
                    verbs[i] = com.afw.AfwDisplayList.PATH_MOVE;
                    pts[pi++] = pt[0]; pts[pi++] = pt[1];
                } else if (c == Path.CMD_LINE) {
                    verbs[i] = com.afw.AfwDisplayList.PATH_LINE;
                    pts[pi++] = pt[0]; pts[pi++] = pt[1];
                } else {
                    verbs[i] = com.afw.AfwDisplayList.PATH_CLOSE;
                }
            }
            int fm = (path.getFillType() == Path.FillType.EVEN_ODD || path.getFillType() == Path.FillType.INVERSE_EVEN_ODD)
                ? com.afw.AfwDisplayList.FILL_EVEN_ODD : com.afw.AfwDisplayList.FILL_WINDING;
            syncMatrix();
            mDisplayList.opDrawPath(color, styleOf(p), fm, p.getStrokeWidth(), verbs, pts, n);
            return;
        }
        if (mPixels == null) return;

        Paint.Style style = p.getStyle();
        if (style != Paint.Style.STROKE) {
            // Collect polygon edges in screen space across all subpaths and scanline-fill (even-odd)
            int maxEdges = path.mCmds.size() + 4;
            float[] ex0 = new float[maxEdges];
            float[] ey0 = new float[maxEdges];
            float[] ex1 = new float[maxEdges];
            float[] ey1 = new float[maxEdges];
            int nEdges = 0;
            float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
            float cx = 0f, cy = 0f, sx = 0f, sy = 0f;
            boolean has = false;
            for (int i = 0; i < path.mCmds.size(); i++) {
                int cmd = path.mCmds.get(i)[0];
                float[] pt = path.mPts.get(i);
                if (cmd == Path.CMD_MOVE) {
                    if (has && (cx != sx || cy != sy) && nEdges < maxEdges) {
                        ex0[nEdges] = mapX(cx, cy); ey0[nEdges] = mapY(cx, cy);
                        ex1[nEdges] = mapX(sx, sy); ey1[nEdges] = mapY(sx, sy);
                        minY = Math.min(minY, Math.min(ey0[nEdges], ey1[nEdges]));
                        maxY = Math.max(maxY, Math.max(ey0[nEdges], ey1[nEdges]));
                        nEdges++;
                    }
                    cx = sx = pt[0]; cy = sy = pt[1]; has = true;
                } else if (cmd == Path.CMD_LINE && has) {
                    if ((cx != pt[0] || cy != pt[1]) && nEdges < maxEdges) {
                        ex0[nEdges] = mapX(cx, cy); ey0[nEdges] = mapY(cx, cy);
                        ex1[nEdges] = mapX(pt[0], pt[1]); ey1[nEdges] = mapY(pt[0], pt[1]);
                        minY = Math.min(minY, Math.min(ey0[nEdges], ey1[nEdges]));
                        maxY = Math.max(maxY, Math.max(ey0[nEdges], ey1[nEdges]));
                        nEdges++;
                    }
                    cx = pt[0]; cy = pt[1];
                } else if (cmd == Path.CMD_CLOSE && has) {
                    if ((cx != sx || cy != sy) && nEdges < maxEdges) {
                        ex0[nEdges] = mapX(cx, cy); ey0[nEdges] = mapY(cx, cy);
                        ex1[nEdges] = mapX(sx, sy); ey1[nEdges] = mapY(sx, sy);
                        minY = Math.min(minY, Math.min(ey0[nEdges], ey1[nEdges]));
                        maxY = Math.max(maxY, Math.max(ey0[nEdges], ey1[nEdges]));
                        nEdges++;
                    }
                    cx = sx; cy = sy;
                }
            }
            if (has && (cx != sx || cy != sy) && nEdges < maxEdges) {
                ex0[nEdges] = mapX(cx, cy); ey0[nEdges] = mapY(cx, cy);
                ex1[nEdges] = mapX(sx, sy); ey1[nEdges] = mapY(sx, sy);
                minY = Math.min(minY, Math.min(ey0[nEdges], ey1[nEdges]));
                maxY = Math.max(maxY, Math.max(ey0[nEdges], ey1[nEdges]));
                nEdges++;
            }
            if (nEdges >= 3 && minY < maxY) {
                int yStart = Math.max(Math.max(0, mClipT), (int) Math.floor(minY));
                int yEnd = Math.min(Math.min(mH, mClipB), (int) Math.ceil(maxY));
                int xClipL = Math.max(0, mClipL);
                int xClipR = Math.min(mW, mClipR);
                float[] xs = new float[nEdges];
                int[] dirs = new int[nEdges];
                boolean evenOdd = (path.getFillType() == Path.FillType.EVEN_ODD
                        || path.getFillType() == Path.FillType.INVERSE_EVEN_ODD);
                int a = (color >>> 24) & 0xFF;
                for (int y = yStart; y < yEnd; y++) {
                    float fy = y + 0.5f;
                    int nx = 0;
                    for (int e = 0; e < nEdges; e++) {
                        float y0 = ey0[e], y1 = ey1[e];
                        if ((y0 <= fy && y1 > fy) || (y1 <= fy && y0 > fy)) {
                            xs[nx] = ex0[e] + (fy - y0) * (ex1[e] - ex0[e]) / (y1 - y0);
                            dirs[nx] = (y1 > y0) ? 1 : -1;
                            nx++;
                        }
                    }
                    if (nx < 2) continue;
                    // Insertion sort small intersection array keeping winding direction paired
                    for (int k = 1; k < nx; k++) {
                        float v = xs[k];
                        int dv = dirs[k];
                        int j = k - 1;
                        while (j >= 0 && xs[j] > v) {
                            xs[j + 1] = xs[j];
                            dirs[j + 1] = dirs[j];
                            j--;
                        }
                        xs[j + 1] = v;
                        dirs[j + 1] = dv;
                    }
                    int row = y * mW;
                    if (evenOdd) {
                        for (int k = 0; k + 1 < nx; k += 2) {
                            int x0 = Math.max(xClipL, (int) Math.ceil(xs[k] - 0.5f));
                            int x1 = Math.min(xClipR, (int) Math.floor(xs[k + 1] + 0.5f));
                            if (x0 >= x1) continue;
                            if (a == 255) Arrays.fill(mPixels, row + x0, row + x1, color);
                            else for (int x = x0; x < x1; x++) mPixels[row + x] = AfwFont.blend(mPixels[row + x], color);
                        }
                    } else {
                        int winding = 0;
                        for (int k = 0; k + 1 < nx; k++) {
                            winding += dirs[k];
                            if (winding == 0) continue;
                            int x0 = Math.max(xClipL, (int) Math.ceil(xs[k] - 0.5f));
                            int x1 = Math.min(xClipR, (int) Math.floor(xs[k + 1] + 0.5f));
                            if (x0 >= x1) continue;
                            if (a == 255) Arrays.fill(mPixels, row + x0, row + x1, color);
                            else for (int x = x0; x < x1; x++) mPixels[row + x] = AfwFont.blend(mPixels[row + x], color);
                        }
                    }
                }
                bumpTarget();
            }
        }

        if (style == Paint.Style.STROKE || style == Paint.Style.FILL_AND_STROKE) {
            float cx = 0f, cy = 0f, sx = 0f, sy = 0f;
            boolean has = false;
            for (int i = 0; i < path.mCmds.size(); i++) {
                int cmd = path.mCmds.get(i)[0];
                float[] pt = path.mPts.get(i);
                if (cmd == Path.CMD_MOVE) {
                    cx = sx = pt[0]; cy = sy = pt[1]; has = true;
                } else if (cmd == Path.CMD_LINE && has) {
                    drawLine(cx, cy, pt[0], pt[1], p);
                    cx = pt[0]; cy = pt[1];
                } else if (cmd == Path.CMD_CLOSE && has) {
                    drawLine(cx, cy, sx, sy, p);
                    cx = sx; cy = sy;
                }
            }
        }
    }

    public void drawText(String text, float x, float y, Paint p) {
        if (text == null || text.isEmpty() || p == null) return;
        if (mDisplayList != null) {
            int col = p.getColor();
            if (((col >>> 24) & 0xFF) == 0) return;
            Typeface tf = p.getTypeface();
            String fam = (tf != null) ? tf.getSystemFontFamilyName() : "sans-serif";
            int weight = (tf != null) ? tf.getWeight() : 400;
            if (p.isFakeBoldText() && weight < 700) weight = 700;
            int flags = 0;
            if (tf != null && tf.isItalic()) flags |= com.afw.AfwDisplayList.TEXT_ITALIC;
            Paint.Align al = p.getTextAlign();
            if (al == Paint.Align.CENTER) flags |= com.afw.AfwDisplayList.TEXT_ALIGN_CENTER;
            else if (al == Paint.Align.RIGHT) flags |= com.afw.AfwDisplayList.TEXT_ALIGN_RIGHT;
            if (p.isUnderlineText()) flags |= com.afw.AfwDisplayList.TEXT_UNDERLINE;
            if (p.isStrikeThruText()) flags |= com.afw.AfwDisplayList.TEXT_STRIKETHRU;
            syncMatrix();
            mDisplayList.opDrawText(text, fam, col, weight, flags, x, y, Math.max(1f, p.getTextSize()));
            return;
        }
        if (mPixels == null) return;
        float dx = mapX(x, y);
        float dy = mapY(x, y);
        float sz = Math.max(1f, p.getTextSize() * linearScale());
        if (p.getTextAlign() == Paint.Align.CENTER) dx -= p.measureText(text) * linearScale() * 0.5f;
        else if (p.getTextAlign() == Paint.Align.RIGHT) dx -= p.measureText(text) * linearScale();
        boolean bold = p.getTypeface() != null && p.getTypeface().isBold();
        try {
            if (com.afw.AfwHost.drawTextTtf(mPixels, mW, mH, mClipL, mClipT, mClipR, mClipB,
                                            text, dx, dy, sz, p.getColor(), bold) == 0) {
                bumpTarget();
                return;
            }
        } catch (Throwable ignored) {}
        AfwFont.drawText(mPixels, mW, mH, mClipL, mClipT, mClipR, mClipB,
                         text, dx, dy, sz, p.getColor(), bold);
        bumpTarget();
    }

    public void drawText(String text, int start, int end, float x, float y, Paint p) {
        if (text == null || start < 0 || end > text.length() || start >= end) return;
        drawText(text.substring(start, end), x, y, p);
    }

    public void drawText(CharSequence text, int start, int end, float x, float y, Paint p) {
        if (text == null || start < 0 || end > text.length() || start >= end) return;
        drawText(text.subSequence(start, end).toString(), x, y, p);
    }

    public void drawText(char[] text, int index, int count, float x, float y, Paint p) {
        if (text == null || index < 0 || count <= 0 || index + count > text.length) return;
        drawText(new String(text, index, count), x, y, p);
    }

    private static int modulateAlpha(int argb, int paintAlpha) {
        if (paintAlpha >= 255) return argb;
        if (paintAlpha <= 0) return 0;
        int a = (((argb >>> 24) & 0xFF) * paintAlpha + 127) / 255;
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private static Bitmap applyColorFilter(Bitmap bmp, Paint p) {
        if (bmp == null || p == null) return bmp;
        ColorFilter cf = p.getColorFilter();
        if (cf instanceof BlendModeColorFilter) {
            BlendModeColorFilter bcf = (BlendModeColorFilter) cf;
            BlendMode bm = bcf.getMode();
            if (bm == BlendMode.SRC_IN || bm == BlendMode.SRC_ATOP || bm == BlendMode.SRC) {
                return bmp.getTintedBitmap(bcf.getColor());
            }
        }
        return bmp;
    }

    public void drawBitmap(Bitmap bmp, float left, float top, Paint p) {
        if (bmp == null) return;
        bmp = applyColorFilter(bmp, p);
        int paintAlpha = p != null ? p.getAlpha() : 255;
        if (paintAlpha <= 0) return;
        if (mDisplayList != null) {
            int bw = bmp.getWidth(), bh = bmp.getHeight();
            if (bw <= 0 || bh <= 0) return;
            syncMatrix();
            mDisplayList.opDrawBitmap(bmp, paintAlpha, 0f, 0f, bw, bh, left, top, left + bw, top + bh);
            return;
        }
        if (mPixels == null) return;
        if (!isTranslateOnly()) {
            Matrix m = new Matrix();
            m.setTranslate(left, top);
            drawBitmap(bmp, m, p);
            return;
        }
        int[] src = bmp.getPixelsArray();
        int bw = bmp.getWidth(), bh = bmp.getHeight();
        int ox = Math.round(left + m02), oy = Math.round(top + m12);
        for (int y = 0; y < bh; y++) {
            int dy = oy + y;
            if (dy < mClipT || dy >= mClipB || dy < 0 || dy >= mH) continue;
            int drow = dy * mW, srow = y * bw;
            for (int x = 0; x < bw; x++) {
                int dx = ox + x;
                if (dx < mClipL || dx >= mClipR || dx < 0 || dx >= mW) continue;
                int sp = src[srow + x];
                if (paintAlpha < 255) sp = modulateAlpha(sp, paintAlpha);
                mPixels[drow + dx] = AfwFont.blend(mPixels[drow + dx], sp);
            }
        }
        bumpTarget();
    }

    public void drawBitmap(Bitmap bmp, Matrix matrix, Paint p) {
        if (bmp == null) return;
        bmp = applyColorFilter(bmp, p);
        int paintAlpha = p != null ? p.getAlpha() : 255;
        if (paintAlpha <= 0) return;
        int bw = bmp.getWidth(), bh = bmp.getHeight();
        if (bw <= 0 || bh <= 0) return;
        if (mDisplayList != null) {
            save();
            if (matrix != null) concat(matrix);
            syncMatrix();
            mDisplayList.opDrawBitmap(bmp, paintAlpha, 0f, 0f, bw, bh, 0f, 0f, bw, bh);
            restore();
            return;
        }
        if (mPixels == null) return;
        save();
        if (matrix != null) concat(matrix);
        float x0 = mapX(0, 0), y0 = mapY(0, 0);
        float x1 = mapX(bw, 0), y1 = mapY(bw, 0);
        float x2 = mapX(bw, bh), y2 = mapY(bw, bh);
        float x3 = mapX(0, bh), y3 = mapY(0, bh);
        int dstL = Math.max(Math.max(0, mClipL), (int) Math.floor(Math.min(Math.min(x0, x1), Math.min(x2, x3))));
        int dstT = Math.max(Math.max(0, mClipT), (int) Math.floor(Math.min(Math.min(y0, y1), Math.min(y2, y3))));
        int dstR = Math.min(Math.min(mW, mClipR), (int) Math.ceil(Math.max(Math.max(x0, x1), Math.max(x2, x3))));
        int dstB = Math.min(Math.min(mH, mClipB), (int) Math.ceil(Math.max(Math.max(y0, y1), Math.max(y2, y3))));
        float det = m00 * m11 - m01 * m10;
        if (dstL < dstR && dstT < dstB && Math.abs(det) >= 1e-12f) {
            float inv = 1f / det;
            int[] src = bmp.getPixelsArray();
            for (int y = dstT; y < dstB; y++) {
                float dy = (y + 0.5f) - m12;
                int drow = y * mW;
                for (int x = dstL; x < dstR; x++) {
                    float dx = (x + 0.5f) - m02;
                    int sx = (int) Math.floor(( m11 * dx - m01 * dy) * inv);
                    int sy = (int) Math.floor((-m10 * dx + m00 * dy) * inv);
                    if (sx >= 0 && sx < bw && sy >= 0 && sy < bh) {
                        int sp = src[sy * bw + sx];
                        if (paintAlpha < 255) sp = modulateAlpha(sp, paintAlpha);
                        mPixels[drow + x] = AfwFont.blend(mPixels[drow + x], sp);
                    }
                }
            }
            bumpTarget();
        }
        restore();
    }

    public void drawBitmap(Bitmap bmp, Rect srcRect, Rect dstRect, Paint p) {
        if (bmp == null || dstRect == null || dstRect.isEmpty()) return;
        bmp = applyColorFilter(bmp, p);
        int paintAlpha = p != null ? p.getAlpha() : 255;
        if (paintAlpha <= 0) return;
        int bw = bmp.getWidth(), bh = bmp.getHeight();
        int sx0 = (srcRect != null) ? Math.max(0, srcRect.left) : 0;
        int sy0 = (srcRect != null) ? Math.max(0, srcRect.top) : 0;
        int sx1 = (srcRect != null) ? Math.min(bw, srcRect.right) : bw;
        int sy1 = (srcRect != null) ? Math.min(bh, srcRect.bottom) : bh;
        int sw = sx1 - sx0, sh = sy1 - sy0;
        if (sw <= 0 || sh <= 0) return;

        if (mDisplayList != null) {
            syncMatrix();
            mDisplayList.opDrawBitmap(bmp, paintAlpha, sx0, sy0, sx1, sy1,
                dstRect.left, dstRect.top, dstRect.right, dstRect.bottom);
            return;
        }
        if (mPixels == null) return;
        int[] src = bmp.getPixelsArray();

        if (m01 != 0f || m10 != 0f || m00 < 0f || m11 < 0f) {
            float x0 = mapX(dstRect.left, dstRect.top), y0 = mapY(dstRect.left, dstRect.top);
            float x1 = mapX(dstRect.right, dstRect.top), y1 = mapY(dstRect.right, dstRect.top);
            float x2 = mapX(dstRect.right, dstRect.bottom), y2 = mapY(dstRect.right, dstRect.bottom);
            float x3 = mapX(dstRect.left, dstRect.bottom), y3 = mapY(dstRect.left, dstRect.bottom);
            int dstL = Math.max(Math.max(0, mClipL), (int) Math.floor(Math.min(Math.min(x0, x1), Math.min(x2, x3))));
            int dstT = Math.max(Math.max(0, mClipT), (int) Math.floor(Math.min(Math.min(y0, y1), Math.min(y2, y3))));
            int dstR = Math.min(Math.min(mW, mClipR), (int) Math.ceil(Math.max(Math.max(x0, x1), Math.max(x2, x3))));
            int dstB = Math.min(Math.min(mH, mClipB), (int) Math.ceil(Math.max(Math.max(y0, y1), Math.max(y2, y3))));
            float det = m00 * m11 - m01 * m10;
            float dwf = dstRect.width(), dhf = dstRect.height();
            if (dstL < dstR && dstT < dstB && Math.abs(det) >= 1e-12f && dwf > 0f && dhf > 0f) {
                float inv = 1f / det;
                float uScale = sw / dwf, vScale = sh / dhf;
                for (int y = dstT; y < dstB; y++) {
                    float dy = (y + 0.5f) - m12;
                    int drow = y * mW;
                    for (int x = dstL; x < dstR; x++) {
                        float dx = (x + 0.5f) - m02;
                        float lx = ( m11 * dx - m01 * dy) * inv;
                        float ly = (-m10 * dx + m00 * dy) * inv;
                        if (lx >= dstRect.left && lx < dstRect.right && ly >= dstRect.top && ly < dstRect.bottom) {
                            int sx = sx0 + (int) ((lx - dstRect.left) * uScale);
                            int sy = sy0 + (int) ((ly - dstRect.top) * vScale);
                            if (sx >= sx0 && sx < sx1 && sy >= sy0 && sy < sy1) {
                                int sp = src[sy * bw + sx];
                                if (paintAlpha < 255) sp = modulateAlpha(sp, paintAlpha);
                                mPixels[drow + x] = AfwFont.blend(mPixels[drow + x], sp);
                            }
                        }
                    }
                }
                bumpTarget();
            }
            return;
        }

        int dx0 = Math.round(mapX(dstRect.left, dstRect.top));
        int dy0 = Math.round(mapY(dstRect.left, dstRect.top));
        int dx1 = Math.round(mapX(dstRect.right, dstRect.bottom));
        int dy1 = Math.round(mapY(dstRect.right, dstRect.bottom));
        int dw = dx1 - dx0, dh = dy1 - dy0;
        if (dw <= 0 || dh <= 0) return;
        int yStart = Math.max(0, Math.max(mClipT, 0) - dy0);
        int yEnd = Math.min(dh, Math.min(mClipB, mH) - dy0);
        int xStart = Math.max(0, Math.max(mClipL, 0) - dx0);
        int xEnd = Math.min(dw, Math.min(mClipR, mW) - dx0);
        for (int y = yStart; y < yEnd; y++) {
            int sy = sy0 + (int) ((long) y * sh / dh);
            int drow = (dy0 + y) * mW;
            int srow = sy * bw;
            for (int x = xStart; x < xEnd; x++) {
                int sx = sx0 + (int) ((long) x * sw / dw);
                int sp = src[srow + sx];
                if (paintAlpha < 255) sp = modulateAlpha(sp, paintAlpha);
                mPixels[drow + dx0 + x] = AfwFont.blend(mPixels[drow + dx0 + x], sp);
            }
        }
        bumpTarget();
    }

    public void drawBitmap(Bitmap bmp, Rect srcRect, RectF dstRect, Paint p) {
        if (bmp == null || dstRect == null || dstRect.isEmpty()) return;
        if (mDisplayList != null) {
            bmp = applyColorFilter(bmp, p);
            int paintAlpha = p != null ? p.getAlpha() : 255;
            if (paintAlpha <= 0) return;
            int bw = bmp.getWidth(), bh = bmp.getHeight();
            int sx0 = (srcRect != null) ? Math.max(0, srcRect.left) : 0;
            int sy0 = (srcRect != null) ? Math.max(0, srcRect.top) : 0;
            int sx1 = (srcRect != null) ? Math.min(bw, srcRect.right) : bw;
            int sy1 = (srcRect != null) ? Math.min(bh, srcRect.bottom) : bh;
            if (sx1 > sx0 && sy1 > sy0) {
                syncMatrix();
                mDisplayList.opDrawBitmap(bmp, paintAlpha, sx0, sy0, sx1, sy1,
                    dstRect.left, dstRect.top, dstRect.right, dstRect.bottom);
            }
            return;
        }
        drawBitmap(bmp, srcRect, new Rect(Math.round(dstRect.left), Math.round(dstRect.top),
                Math.round(dstRect.right), Math.round(dstRect.bottom)), p);
    }

    @Deprecated
    public void drawBitmap(int[] colors, int offset, int stride, float x, float y,
                           int width, int height, boolean hasAlpha, Paint paint) {
        if (colors == null || width <= 0 || height <= 0) return;
        Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        int[] dst = bmp.getPixelsArray();
        for (int r = 0; r < height; r++) {
            int rowBase = offset + r * stride;
            for (int c = 0; c < width; c++) {
                int idx = rowBase + c;
                if (idx >= 0 && idx < colors.length) {
                    int px = colors[idx];
                    dst[r * width + c] = hasAlpha ? px : (0xFF000000 | px);
                }
            }
        }
        drawBitmap(bmp, x, y, paint);
    }

    @Deprecated
    public void drawBitmap(int[] colors, int offset, int stride, int x, int y,
                           int width, int height, boolean hasAlpha, Paint paint) {
        drawBitmap(colors, offset, stride, (float) x, (float) y, width, height, hasAlpha, paint);
    }

    public void drawDoubleRoundRect(RectF outer, float rx, float ry,
                                    RectF inner, float irx, float iry, Paint paint) {
        if (outer != null) drawRoundRect(outer, rx, ry, paint);
    }

    public void drawDoubleRoundRect(RectF outer, float[] outerRadii,
                                    RectF inner, float[] innerRadii, Paint paint) {
        if (outer == null) return;
        float rx = (outerRadii != null && outerRadii.length >= 2) ? outerRadii[0] : 0f;
        float ry = (outerRadii != null && outerRadii.length >= 2) ? outerRadii[1] : 0f;
        drawRoundRect(outer, rx, ry, paint);
    }

    public void drawTextRun(char[] text, int index, int count, int contextIndex, int contextCount,
                            float x, float y, boolean isRtl, Paint paint) {
        drawText(text, index, count, x, y, paint);
    }

    public void drawTextRun(CharSequence text, int start, int end, int contextStart, int contextEnd,
                            float x, float y, boolean isRtl, Paint paint) {
        drawText(text, start, end, x, y, paint);
    }

    public void drawTextRun(android.graphics.text.MeasuredText text, int start, int end,
                            int contextStart, int contextEnd, float x, float y, boolean isRtl, Paint paint) {
        if (text == null || paint == null) return;
        char[] chars = text.getChars();
        if (chars == null || start < 0 || end <= start || end > chars.length) return;
        drawText(chars, start, end - start, x, y, paint);
    }

    public void drawTextOnPath(String text, Path path, float hOffset, float vOffset, Paint paint) {
        if (text == null || path == null) return;
        RectF b = new RectF();
        path.computeBounds(b, true);
        drawText(text, b.left + hOffset, b.top + vOffset, paint);
    }

    public void drawTextOnPath(char[] text, int index, int count, Path path,
                               float hOffset, float vOffset, Paint paint) {
        if (text == null || index < 0 || count <= 0 || index + count > text.length) return;
        drawTextOnPath(new String(text, index, count), path, hOffset, vOffset, paint);
    }

    @Deprecated
    public void drawPosText(String text, float[] pos, Paint paint) {
        if (text == null || pos == null || paint == null) return;
        int n = Math.min(text.length(), pos.length / 2);
        for (int i = 0; i < n; i++) {
            drawText(text, i, i + 1, pos[i * 2], pos[i * 2 + 1], paint);
        }
    }

    @Deprecated
    public void drawPosText(char[] text, int index, int count, float[] pos, Paint paint) {
        if (text == null || index < 0 || count <= 0 || index + count > text.length) return;
        drawPosText(new String(text, index, count), pos, paint);
    }

    public void drawBitmapMesh(Bitmap bitmap, int meshWidth, int meshHeight, float[] verts,
                               int vertOffset, int[] colors, int colorOffset, Paint paint) {
        if (bitmap != null) drawBitmap(bitmap, 0f, 0f, paint);
    }

    public void drawVertices(VertexMode mode, int vertexCount, float[] verts, int vertOffset,
                             float[] texs, int texOffset, int[] colors, int colorOffset,
                             short[] indices, int indexOffset, int indexCount, Paint paint) {}

    public void drawPicture(Picture picture) {}
    public void drawPicture(Picture picture, Rect dst) {}
    public void drawPicture(Picture picture, RectF dst) {}
    public void drawPatch(NinePatch patch, Rect dst, Paint paint) {}
    public void drawPatch(NinePatch patch, RectF dst, Paint paint) {}
    public void drawGlyphs(int[] glyphIds, int glyphIdOffset, float[] positions, int positionOffset,
                           int glyphCount, android.graphics.fonts.Font font, Paint paint) {}
    public void drawMesh(Mesh mesh, BlendMode blendMode, Paint paint) {}

    public void drawRenderNode(RenderNode renderNode) {
        if ((mPixels == null && mDisplayList == null) || renderNode == null || !renderNode.hasDisplayList()) return;
        if (mRenderNodeDepth >= 64) return;
        float nodeAlpha = renderNode.getAlpha();
        if (!Float.isFinite(nodeAlpha) || nodeAlpha <= 0f) return;
        Paint compPaint = renderNode.getCompositingPaintInternal();
        float effectiveAlpha = Math.max(0f, Math.min(1f, nodeAlpha));
        if (compPaint != null) {
            effectiveAlpha *= (compPaint.getAlpha() / 255f);
        }
        if (effectiveAlpha <= 0f) return;

        int nw = renderNode.getWidth();
        int nh = renderNode.getHeight();
        if (renderNode.getClipToBounds() && (nw <= 0 || nh <= 0)) return;

        int sc = save();
        mRenderNodeDepth++;
        try {
            translate(renderNode.getLeft(), renderNode.getTop());
            if (!renderNode.hasIdentityMatrix()) {
                Matrix m = new Matrix();
                renderNode.getMatrix(m);
                concat(m);
            }
            if (renderNode.getClipToBounds() && nw > 0 && nh > 0) {
                if (!clipRect(0, 0, nw, nh)) return;
            }
            Rect cr = renderNode.getClipRectInternal();
            if (cr != null) {
                if (!clipRect(cr)) return;
            }
            Outline outline = renderNode.getOutlineInternal();
            if (renderNode.getClipToOutline() && outline != null && !outline.isEmpty()) {
                if (outline.mMode == Outline.MODE_ROUND_RECT) {
                    if (!clipRect(outline.mRect)) return;
                } else if (outline.mMode == Outline.MODE_PATH && outline.mPath != null) {
                    if (!clipPath(outline.mPath)) return;
                }
            }

            if (effectiveAlpha < 0.996f && nw > 0 && nh > 0 && nw <= 2048 && nh <= 2048) {
                if (mDisplayList != null) {
                    int lsc = saveLayerAlpha(0f, 0f, nw, nh, Math.round(effectiveAlpha * 255f));
                    renderNode.replayOps(this);
                    restoreToCount(lsc);
                } else {
                    Bitmap layer = Bitmap.createBitmap(nw, nh, Bitmap.Config.ARGB_8888);
                    Canvas layerCanvas = new Canvas(layer);
                    layerCanvas.mRenderNodeDepth = this.mRenderNodeDepth;
                    renderNode.replayOps(layerCanvas);
                    Paint blitPaint = new Paint();
                    blitPaint.setAlpha(Math.round(effectiveAlpha * 255f));
                    drawBitmap(layer, 0f, 0f, blitPaint);
                }
            } else {
                renderNode.replayOps(this);
            }
        } finally {
            mRenderNodeDepth--;
            restoreToCount(sc);
        }
    }
}
