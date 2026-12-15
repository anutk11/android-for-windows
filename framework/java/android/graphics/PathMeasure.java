package android.graphics;

/** Pure-Java android.graphics.PathMeasure overriding native Skia JNI in Android 14 framework.jar. */
public class PathMeasure {
    public static final int POSITION_MATRIX_FLAG = 0x01;
    public static final int TANGENT_MATRIX_FLAG = 0x02;

    private Path mPath;
    private boolean mClosed;
    private float mLength;

    public PathMeasure() {}

    public PathMeasure(Path path, boolean forceClosed) {
        setPath(path, forceClosed);
    }

    public void setPath(Path path, boolean forceClosed) {
        mPath = path;
        mClosed = forceClosed;
        mLength = (path != null) ? path.computeApproximateLength() : 0f;
    }

    public float getLength() { return mLength; }

    public boolean getPosTan(float distance, float[] pos, float[] tan) {
        if (mPath == null || mPath.isEmpty()) return false;
        if (pos != null && pos.length >= 2) { pos[0] = distance; pos[1] = 0f; }
        if (tan != null && tan.length >= 2) { tan[0] = 1f; tan[1] = 0f; }
        return true;
    }

    public boolean getMatrix(float distance, Matrix matrix, int flags) {
        if (matrix != null) matrix.reset();
        return mPath != null && !mPath.isEmpty();
    }

    public boolean getSegment(float startD, float stopD, Path dst, boolean startWithMoveTo) {
        if (dst == null || mPath == null || stopD <= startD) return false;
        if (startWithMoveTo) dst.moveTo(startD, 0f);
        dst.lineTo(stopD, 0f);
        return true;
    }

    public boolean isClosed() { return mClosed; }
    public boolean nextContour() { return false; }
}
