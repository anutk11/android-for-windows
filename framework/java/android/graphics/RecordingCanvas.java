package android.graphics;

import java.util.Arrays;
import java.util.List;

/**
 * Pure-Java Display-List RecordingCanvas extending Canvas.
 * Records immutable snapshots of all state and draw commands into its owning RenderNode
 * while tracking live matrix/clip/save state on the base Canvas for queries during recording.
 */
public final class RecordingCanvas extends Canvas {
    private final RenderNode mNode;
    private final int mRecordWidth;
    private final int mRecordHeight;
    private List<RenderNode.DrawOp> mOps;
    private boolean mFinished = false;
    private boolean mSuppressRecord = false;

    RecordingCanvas(RenderNode node, int width, int height, List<RenderNode.DrawOp> ops) {
        super();
        mNode = node;
        mRecordWidth = width;
        mRecordHeight = height;
        mOps = ops;
        initVirtualBounds(width, height);
    }

    void finishRecording() {
        mFinished = true;
        mOps = null;
    }

    private void record(RenderNode.DrawOp op) {
        if (!mFinished && mOps != null) {
            mOps.add(op);
        }
    }

    private static Paint copyPaint(Paint p) {
        return p != null ? new Paint(p) : null;
    }

    private static Path copyPath(Path p) {
        return p != null ? new Path(p) : null;
    }

    private static Matrix copyMatrix(Matrix m) {
        return m != null ? new Matrix(m) : null;
    }

    private static Rect copyRect(Rect r) {
        return r != null ? new Rect(r) : null;
    }

    private static RectF copyRectF(RectF r) {
        return r != null ? new RectF(r) : null;
    }

    @Override
    public void setDensity(int density) {
        // RecordingCanvas ignores setDensity per Android API contract
    }

    @Override
    public boolean isHardwareAccelerated() {
        return true;
    }

    @Override
    public void setBitmap(Bitmap bitmap) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean isOpaque() {
        return false;
    }

    @Override
    public int getWidth() {
        return mRecordWidth;
    }

    @Override
    public int getHeight() {
        return mRecordHeight;
    }

    @Override
    public int getMaximumBitmapWidth() {
        return 4096;
    }

    @Override
    public int getMaximumBitmapHeight() {
        return 4096;
    }

    @Override
    public void enableZ() {
        record((c, root) -> c.enableZ());
    }

    @Override
    public void disableZ() {
        record((c, root) -> c.disableZ());
    }

    // --- State operations ---

    @Override
    public int save() {
        int sc = super.save();
        record((c, root) -> c.save());
        return sc;
    }

    @Override
    public int saveLayer(RectF bounds, Paint paint) {
        int sc = super.save();
        if (bounds != null) super.clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom);
        final RectF b = copyRectF(bounds);
        final Paint p = copyPaint(paint);
        record((c, root) -> c.saveLayer(b, p));
        return sc;
    }

    @Override
    public int saveLayer(RectF bounds, Paint paint, int saveFlags) {
        return saveLayer(bounds, paint);
    }

    @Override
    public int saveLayer(float left, float top, float right, float bottom, Paint paint) {
        int sc = super.save();
        super.clipRect(left, top, right, bottom);
        final Paint p = copyPaint(paint);
        record((c, root) -> c.saveLayer(left, top, right, bottom, p));
        return sc;
    }

    @Override
    public int saveLayer(float left, float top, float right, float bottom, Paint paint, int saveFlags) {
        return saveLayer(left, top, right, bottom, paint);
    }

    @Override
    public int saveLayerAlpha(RectF bounds, int alpha) {
        int sc = super.save();
        if (bounds != null) super.clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom);
        final RectF b = copyRectF(bounds);
        record((c, root) -> c.saveLayerAlpha(b, alpha));
        return sc;
    }

    @Override
    public int saveLayerAlpha(RectF bounds, int alpha, int saveFlags) {
        return saveLayerAlpha(bounds, alpha);
    }

    @Override
    public int saveLayerAlpha(float left, float top, float right, float bottom, int alpha) {
        int sc = super.save();
        super.clipRect(left, top, right, bottom);
        record((c, root) -> c.saveLayerAlpha(left, top, right, bottom, alpha));
        return sc;
    }

    @Override
    public int saveLayerAlpha(float left, float top, float right, float bottom, int alpha, int saveFlags) {
        return saveLayerAlpha(left, top, right, bottom, alpha);
    }

    @Override
    public void restore() {
        if (getSaveCount() <= 1) return;
        super.restore();
        record((c, root) -> c.restore());
    }

    @Override
    public void restoreToCount(int saveCount) {
        int target = Math.max(1, saveCount);
        while (getSaveCount() > target) {
            restore();
        }
    }

    @Override
    public void translate(float dx, float dy) {
        super.translate(dx, dy);
        record((c, root) -> c.translate(dx, dy));
    }

    @Override
    public void scale(float sx, float sy) {
        super.scale(sx, sy);
        record((c, root) -> c.scale(sx, sy));
    }

    @Override
    public void rotate(float degrees) {
        super.rotate(degrees);
        record((c, root) -> c.rotate(degrees));
    }

    @Override
    public void skew(float sx, float sy) {
        super.skew(sx, sy);
        record((c, root) -> c.skew(sx, sy));
    }

    @Override
    public void concat(Matrix matrix) {
        if (matrix == null || matrix.isIdentity()) return;
        super.concat(matrix);
        final Matrix m = copyMatrix(matrix);
        record((c, root) -> c.concat(m));
    }

    @Override
    public void setMatrix(Matrix matrix) {
        super.setMatrix(matrix);
        final Matrix m = copyMatrix(matrix);
        record((c, root) -> {
            c.setMatrix(root);
            if (m != null) c.concat(m);
        });
    }

    @Override
    public boolean clipRect(float l, float t, float r, float b) {
        boolean res = super.clipRect(l, t, r, b);
        if (!mSuppressRecord) record((c, root) -> c.clipRect(l, t, r, b));
        return res;
    }

    @Override
    public boolean clipOutRect(float l, float t, float r, float b) {
        boolean res = super.clipOutRect(l, t, r, b);
        if (!mSuppressRecord) record((c, root) -> c.clipOutRect(l, t, r, b));
        return res;
    }

    @Override
    public boolean clipPath(Path path) {
        boolean res;
        mSuppressRecord = true;
        try {
            res = super.clipPath(path);
        } finally {
            mSuppressRecord = false;
        }
        final Path p = copyPath(path);
        record((c, root) -> c.clipPath(p));
        return res;
    }

    @Override
    public boolean clipOutPath(Path path) {
        boolean res;
        mSuppressRecord = true;
        try {
            res = super.clipOutPath(path);
        } finally {
            mSuppressRecord = false;
        }
        final Path p = copyPath(path);
        record((c, root) -> c.clipOutPath(p));
        return res;
    }

    // --- Draw operations (only leaf/primitive methods record, avoiding any double-recording) ---

    @Override
    public void drawRenderNode(RenderNode renderNode) {
        if (renderNode == null || renderNode == mNode) return;
        record((c, root) -> c.drawRenderNode(renderNode));
    }

    @Override
    public void drawColor(int color) {
        record((c, root) -> c.drawColor(color));
    }

    @Override
    public void drawColor(long color) {
        record((c, root) -> c.drawColor(color));
    }

    @Override
    public void drawColor(int color, PorterDuff.Mode mode) {
        record((c, root) -> c.drawColor(color, mode));
    }

    @Override
    public void drawColor(int color, BlendMode mode) {
        record((c, root) -> c.drawColor(color, mode));
    }

    @Override
    public void drawColor(long color, BlendMode mode) {
        record((c, root) -> c.drawColor(color, mode));
    }

    @Override
    public void drawPaint(Paint paint) {
        final Paint p = copyPaint(paint);
        if (p != null) record((c, root) -> c.drawPaint(p));
    }

    @Override
    public void drawRect(float l, float t, float r, float b, Paint paint) {
        final Paint p = copyPaint(paint);
        if (p != null) record((c, root) -> c.drawRect(l, t, r, b, p));
    }

    @Override
    public void drawRoundRect(float l, float t, float r, float b, float rx, float ry, Paint paint) {
        final Paint p = copyPaint(paint);
        if (p != null) record((c, root) -> c.drawRoundRect(l, t, r, b, rx, ry, p));
    }

    @Override
    public void drawDoubleRoundRect(RectF outer, float rx, float ry,
                                    RectF inner, float irx, float iry, Paint paint) {
        final RectF o = copyRectF(outer);
        final RectF in = copyRectF(inner);
        final Paint p = copyPaint(paint);
        if (o != null && p != null) record((c, root) -> c.drawDoubleRoundRect(o, rx, ry, in, irx, iry, p));
    }

    @Override
    public void drawDoubleRoundRect(RectF outer, float[] outerRadii,
                                    RectF inner, float[] innerRadii, Paint paint) {
        final RectF o = copyRectF(outer);
        final RectF in = copyRectF(inner);
        final float[] or = outerRadii != null ? Arrays.copyOf(outerRadii, outerRadii.length) : null;
        final float[] ir = innerRadii != null ? Arrays.copyOf(innerRadii, innerRadii.length) : null;
        final Paint p = copyPaint(paint);
        if (o != null && p != null) record((c, root) -> c.drawDoubleRoundRect(o, or, in, ir, p));
    }

    @Override
    public void drawCircle(float cx, float cy, float radius, Paint paint) {
        final Paint p = copyPaint(paint);
        if (p != null) record((c, root) -> c.drawCircle(cx, cy, radius, p));
    }

    @Override
    public void drawOval(float left, float top, float right, float bottom, Paint paint) {
        final Paint p = copyPaint(paint);
        if (p != null) record((c, root) -> c.drawOval(left, top, right, bottom, p));
    }

    @Override
    public void drawArc(float left, float top, float right, float bottom,
                        float startAngle, float sweepAngle, boolean useCenter, Paint paint) {
        final Paint p = copyPaint(paint);
        if (p != null) record((c, root) -> c.drawArc(left, top, right, bottom, startAngle, sweepAngle, useCenter, p));
    }

    @Override
    public void drawPoint(float x, float y, Paint paint) {
        final Paint p = copyPaint(paint);
        if (p != null) record((c, root) -> c.drawPoint(x, y, p));
    }

    @Override
    public void drawPoints(float[] pts, int offset, int count, Paint paint) {
        if (pts == null || paint == null || offset < 0 || count < 2 || offset >= pts.length) return;
        int end = Math.min(pts.length, offset + count);
        final float[] copy = Arrays.copyOfRange(pts, offset, end);
        final Paint p = copyPaint(paint);
        record((c, root) -> c.drawPoints(copy, 0, copy.length, p));
    }

    @Override
    public void drawLine(float x0, float y0, float x1, float y1, Paint paint) {
        final Paint p = copyPaint(paint);
        if (p != null) record((c, root) -> c.drawLine(x0, y0, x1, y1, p));
    }

    @Override
    public void drawLines(float[] pts, int offset, int count, Paint paint) {
        if (pts == null || paint == null || offset < 0 || count < 4 || offset >= pts.length) return;
        int end = Math.min(pts.length, offset + count);
        final float[] copy = Arrays.copyOfRange(pts, offset, end);
        final Paint p = copyPaint(paint);
        record((c, root) -> c.drawLines(copy, 0, copy.length, p));
    }

    @Override
    public void drawPath(Path path, Paint paint) {
        if (path == null || paint == null) return;
        final Path pathCopy = copyPath(path);
        final Paint p = copyPaint(paint);
        record((c, root) -> c.drawPath(pathCopy, p));
    }

    @Override
    public void drawText(String text, float x, float y, Paint paint) {
        if (text == null || text.isEmpty() || paint == null) return;
        final Paint p = copyPaint(paint);
        record((c, root) -> c.drawText(text, x, y, p));
    }

    @Override
    public void drawBitmap(Bitmap bmp, float left, float top, Paint paint) {
        if (bmp == null) return;
        final Paint p = copyPaint(paint);
        record((c, root) -> c.drawBitmap(bmp, left, top, p));
    }

    @Override
    public void drawBitmap(Bitmap bmp, Matrix matrix, Paint paint) {
        if (bmp == null) return;
        final Matrix m = copyMatrix(matrix);
        final Paint p = copyPaint(paint);
        record((c, root) -> c.drawBitmap(bmp, m, p));
    }

    @Override
    public void drawBitmap(Bitmap bmp, Rect srcRect, Rect dstRect, Paint paint) {
        if (bmp == null || dstRect == null) return;
        final Rect s = copyRect(srcRect);
        final Rect d = copyRect(dstRect);
        final Paint p = copyPaint(paint);
        record((c, root) -> c.drawBitmap(bmp, s, d, p));
    }
}
