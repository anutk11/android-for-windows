package android.graphics;

import java.util.ArrayList;
import java.util.List;

public class Path {
    public enum FillType { WINDING, EVEN_ODD, INVERSE_WINDING, INVERSE_EVEN_ODD }
    public enum Direction { CW, CCW }
    public enum Op { DIFFERENCE, INTERSECT, UNION, XOR, REVERSE_DIFFERENCE }

    static final int CMD_MOVE = 0;
    static final int CMD_LINE = 1;
    static final int CMD_CLOSE = 2;

    public final long mNativePath = 0L;
    final List<int[]> mCmds = new ArrayList<>();
    final List<float[]> mPts = new ArrayList<>();
    private FillType mFillType = FillType.WINDING;
    private float mLastX = 0f;
    private float mLastY = 0f;
    private float mContourStartX = 0f;
    private float mContourStartY = 0f;

    public Path() {}
    public Path(Path src) { set(src); }

    public long readOnlyNI() { return mNativePath; }
    public long mutateNI() { return mNativePath; }

    public void reset() {
        mCmds.clear(); mPts.clear();
        mLastX = 0f; mLastY = 0f;
        mContourStartX = 0f; mContourStartY = 0f;
    }
    public void rewind() { reset(); }
    public void set(Path src) {
        if (src == this) return;
        reset();
        if (src != null) {
            mFillType = src.mFillType;
            for (int[] c : src.mCmds) mCmds.add(c.clone());
            for (float[] p : src.mPts) mPts.add(p.clone());
            mLastX = src.mLastX;
            mLastY = src.mLastY;
            mContourStartX = src.mContourStartX;
            mContourStartY = src.mContourStartY;
        }
    }

    public boolean isEmpty() { return mCmds.isEmpty(); }
    public boolean isRect(RectF rect) { return false; }
    public FillType getFillType() { return mFillType; }
    public void setFillType(FillType ft) { if (ft != null) mFillType = ft; }
    public boolean isInverseFillType() {
        return mFillType == FillType.INVERSE_WINDING || mFillType == FillType.INVERSE_EVEN_ODD;
    }
    public void toggleInverseFillType() {
        if (mFillType == FillType.WINDING) mFillType = FillType.INVERSE_WINDING;
        else if (mFillType == FillType.INVERSE_WINDING) mFillType = FillType.WINDING;
        else if (mFillType == FillType.EVEN_ODD) mFillType = FillType.INVERSE_EVEN_ODD;
        else mFillType = FillType.EVEN_ODD;
    }

    public void moveTo(float x, float y) {
        mCmds.add(new int[]{CMD_MOVE});
        mPts.add(new float[]{x, y});
        mLastX = x; mLastY = y;
        mContourStartX = x; mContourStartY = y;
    }
    public void rMoveTo(float dx, float dy) { moveTo(mLastX + dx, mLastY + dy); }

    public void lineTo(float x, float y) {
        if (mCmds.isEmpty()) moveTo(0f, 0f);
        mCmds.add(new int[]{CMD_LINE});
        mPts.add(new float[]{x, y});
        mLastX = x; mLastY = y;
    }
    public void rLineTo(float dx, float dy) { lineTo(mLastX + dx, mLastY + dy); }

    public void quadTo(float x1, float y1, float x2, float y2) {
        if (mCmds.isEmpty()) moveTo(0f, 0f);
        float x0 = mLastX, y0 = mLastY;
        final int segs = 8;
        for (int i = 1; i <= segs; i++) {
            float t = (float) i / segs;
            float u = 1f - t;
            lineTo(u * u * x0 + 2f * u * t * x1 + t * t * x2,
                   u * u * y0 + 2f * u * t * y1 + t * t * y2);
        }
    }
    public void rQuadTo(float dx1, float dy1, float dx2, float dy2) {
        quadTo(mLastX + dx1, mLastY + dy1, mLastX + dx2, mLastY + dy2);
    }
    public void cubicTo(float x1, float y1, float x2, float y2, float x3, float y3) {
        if (mCmds.isEmpty()) moveTo(0f, 0f);
        float x0 = mLastX, y0 = mLastY;
        final int segs = 8;
        for (int i = 1; i <= segs; i++) {
            float t = (float) i / segs;
            float u = 1f - t;
            lineTo(u * u * u * x0 + 3f * u * u * t * x1 + 3f * u * t * t * x2 + t * t * t * x3,
                   u * u * u * y0 + 3f * u * u * t * y1 + 3f * u * t * t * y2 + t * t * t * y3);
        }
    }
    public void rCubicTo(float x1, float y1, float x2, float y2, float x3, float y3) {
        cubicTo(mLastX + x1, mLastY + y1, mLastX + x2, mLastY + y2, mLastX + x3, mLastY + y3);
    }
    public void arcTo(RectF oval, float startAngle, float sweepAngle, boolean forceMoveTo) {
        if (oval == null) return;
        float cx = oval.centerX(), cy = oval.centerY();
        float rx = oval.width() * 0.5f, ry = oval.height() * 0.5f;
        double a0 = Math.toRadians(startAngle);
        double a1 = Math.toRadians(startAngle + sweepAngle);
        float sx = cx + (float) (rx * Math.cos(a0));
        float sy = cy + (float) (ry * Math.sin(a0));
        if (forceMoveTo || mCmds.isEmpty()) moveTo(sx, sy); else lineTo(sx, sy);
        lineTo(cx + (float) (rx * Math.cos(a1)), cy + (float) (ry * Math.sin(a1)));
    }
    public void arcTo(RectF oval, float startAngle, float sweepAngle) {
        arcTo(oval, startAngle, sweepAngle, false);
    }
    public void arcTo(float left, float top, float right, float bottom, float startAngle, float sweepAngle, boolean forceMoveTo) {
        arcTo(new RectF(left, top, right, bottom), startAngle, sweepAngle, forceMoveTo);
    }

    public void close() {
        mCmds.add(new int[]{CMD_CLOSE});
        mPts.add(new float[]{0f, 0f});
        mLastX = mContourStartX;
        mLastY = mContourStartY;
    }

    public void addRect(RectF rect, Direction dir) {
        if (rect != null) addRect(rect.left, rect.top, rect.right, rect.bottom, dir);
    }
    public void addRect(float left, float top, float right, float bottom, Direction dir) {
        moveTo(left, top); lineTo(right, top); lineTo(right, bottom); lineTo(left, bottom); close();
    }
    public void addOval(RectF oval, Direction dir) {
        if (oval != null) addRect(oval, dir);
    }
    public void addOval(float left, float top, float right, float bottom, Direction dir) {
        addRect(left, top, right, bottom, dir);
    }
    public void addCircle(float x, float y, float radius, Direction dir) {
        addRect(x - radius, y - radius, x + radius, y + radius, dir);
    }
    public void addArc(RectF oval, float startAngle, float sweepAngle) {
        arcTo(oval, startAngle, sweepAngle, true);
    }
    public void addArc(float left, float top, float right, float bottom, float startAngle, float sweepAngle) {
        arcTo(new RectF(left, top, right, bottom), startAngle, sweepAngle, true);
    }
    public void addRoundRect(RectF rect, float rx, float ry, Direction dir) { addRect(rect, dir); }
    public void addRoundRect(float left, float top, float right, float bottom, float rx, float ry, Direction dir) {
        addRect(left, top, right, bottom, dir);
    }
    public void addRoundRect(RectF rect, float[] radii, Direction dir) { addRect(rect, dir); }
    public void addRoundRect(float left, float top, float right, float bottom, float[] radii, Direction dir) {
        addRect(left, top, right, bottom, dir);
    }

    public void addPath(Path src, float dx, float dy) {
        if (src == null) return;
        for (int i = 0; i < src.mCmds.size(); i++) {
            int cmd = src.mCmds.get(i)[0];
            float[] p = src.mPts.get(i);
            if (cmd == CMD_MOVE) moveTo(p[0] + dx, p[1] + dy);
            else if (cmd == CMD_LINE) lineTo(p[0] + dx, p[1] + dy);
            else close();
        }
    }
    public void addPath(Path src) { addPath(src, 0f, 0f); }
    public void addPath(Path src, Matrix matrix) {
        if (src == null) return;
        if (matrix == null || matrix.isIdentity()) { addPath(src, 0f, 0f); return; }
        float[] pt = new float[2];
        for (int i = 0; i < src.mCmds.size(); i++) {
            int cmd = src.mCmds.get(i)[0];
            float[] p = src.mPts.get(i);
            if (cmd == CMD_CLOSE) {
                close();
            } else {
                pt[0] = p[0]; pt[1] = p[1];
                matrix.mapPoints(pt);
                if (cmd == CMD_MOVE) moveTo(pt[0], pt[1]);
                else lineTo(pt[0], pt[1]);
            }
        }
    }

    public void offset(float dx, float dy, Path dst) {
        Path target = dst != null ? dst : this;
        if (target != this) target.set(this);
        for (int i = 0; i < target.mCmds.size(); i++) {
            if (target.mCmds.get(i)[0] != CMD_CLOSE) {
                target.mPts.get(i)[0] += dx;
                target.mPts.get(i)[1] += dy;
            }
        }
    }
    public void offset(float dx, float dy) { offset(dx, dy, this); }

    public void transform(Matrix matrix, Path dst) {
        Path target = dst != null ? dst : this;
        if (target != this) target.set(this);
        if (matrix == null || matrix.isIdentity()) return;
        float[] pt = new float[2];
        for (int i = 0; i < target.mCmds.size(); i++) {
            if (target.mCmds.get(i)[0] != CMD_CLOSE) {
                float[] p = target.mPts.get(i);
                pt[0] = p[0]; pt[1] = p[1];
                matrix.mapPoints(pt);
                p[0] = pt[0]; p[1] = pt[1];
            }
        }
    }
    public void transform(Matrix matrix) { transform(matrix, this); }

    public void computeBounds(RectF bounds, boolean exact) {
        if (bounds == null) return;
        if (mCmds.isEmpty()) { bounds.setEmpty(); return; }
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        boolean any = false;
        for (int i = 0; i < mCmds.size(); i++) {
            if (mCmds.get(i)[0] != CMD_CLOSE) {
                float[] p = mPts.get(i);
                if (p[0] < minX) minX = p[0];
                if (p[1] < minY) minY = p[1];
                if (p[0] > maxX) maxX = p[0];
                if (p[1] > maxY) maxY = p[1];
                any = true;
            }
        }
        if (any) bounds.set(minX, minY, maxX, maxY); else bounds.setEmpty();
    }

    public boolean op(Path path, Op op) { return op(this, path, op); }
    public boolean op(Path path1, Path path2, Op op) {
        if (path1 != null && path1 != this) set(path1);
        if (op == Op.UNION && path2 != null) addPath(path2);
        return true;
    }

    public float[] approximate(float acceptableError) {
        if (mPts.isEmpty()) return new float[] { 0f, 0f, 0f, 1f, 0f, 0f };
        int count = 0;
        for (int i = 0; i < mCmds.size(); i++) {
            if (mCmds.get(i)[0] != CMD_CLOSE) count++;
        }
        if (count == 0) return new float[] { 0f, 0f, 0f, 1f, 0f, 0f };
        float[] out = new float[Math.max(2, count) * 3];
        int k = 0;
        for (int i = 0; i < mCmds.size(); i++) {
            if (mCmds.get(i)[0] != CMD_CLOSE) {
                float[] p = mPts.get(i);
                out[k * 3] = (count <= 1) ? 0f : ((float) k / (float) (count - 1));
                out[k * 3 + 1] = p[0];
                out[k * 3 + 2] = p[1];
                k++;
            }
        }
        if (count == 1) {
            out[3] = 1f; out[4] = out[1]; out[5] = out[2];
        }
        return out;
    }

    float computeApproximateLength() {
        float len = 0f, px = 0f, py = 0f;
        boolean hasPrev = false;
        for (int i = 0; i < mCmds.size(); i++) {
            int cmd = mCmds.get(i)[0];
            float[] p = mPts.get(i);
            if (cmd == CMD_MOVE) { px = p[0]; py = p[1]; hasPrev = true; }
            else if (cmd == CMD_LINE && hasPrev) {
                float dx = p[0] - px, dy = p[1] - py;
                len += (float) Math.hypot(dx, dy);
                px = p[0]; py = p[1];
            }
        }
        return len;
    }
}
