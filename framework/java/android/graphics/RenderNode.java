package android.graphics;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Pure-Java Display-List RenderNode matching Android API 34 without native JNI dependencies.
 * Enables Jetpack Compose (RenderNodeApi29) and modern Android rendering on Windows.
 */
public final class RenderNode {
    private static final AtomicLong sNextUniqueId = new AtomicLong(1L);

    interface DrawOp {
        void replay(Canvas canvas, Matrix rootMatrix);
    }

    private final long mUniqueId = sNextUniqueId.getAndIncrement();
    private final String mName;

    private int mLeft;
    private int mTop;
    private int mRight;
    private int mBottom;

    private float mAlpha = 1.0f;
    private float mElevation = 0.0f;
    private float mTranslationX = 0.0f;
    private float mTranslationY = 0.0f;
    private float mTranslationZ = 0.0f;
    private float mRotationX = 0.0f;
    private float mRotationY = 0.0f;
    private float mRotationZ = 0.0f;
    private float mScaleX = 1.0f;
    private float mScaleY = 1.0f;
    private float mPivotX = 0.0f;
    private float mPivotY = 0.0f;
    private boolean mPivotExplicitlySet = false;
    private float mCameraDistance = 8.0f;

    private boolean mClipToBounds = true;
    private boolean mClipToOutline = false;
    private Rect mClipRect;
    private Outline mOutline;

    private boolean mUseCompositingLayer = false;
    private Paint mCompositingPaint;
    private boolean mHasOverlappingRendering = true;
    private boolean mForceDarkAllowed = true;
    private boolean mProjectBackwards = false;
    private boolean mProjectionReceiver = false;
    private int mAmbientShadowColor = Color.BLACK;
    private int mSpotShadowColor = Color.BLACK;
    private RenderEffect mRenderEffect;

    private boolean mHasDisplayList = false;
    private boolean mRecording = false;
    private RecordingCanvas mCurrentCanvas;
    private List<DrawOp> mPendingOps;
    private List<DrawOp> mDisplayList;

    public RenderNode(String name) {
        mName = name;
    }

    public RecordingCanvas beginRecording(int width, int height) {
        if (mRecording) {
            throw new IllegalStateException("Recording currently in progress - missing #endRecording() call?");
        }
        mRecording = true;
        mPendingOps = new ArrayList<>();
        int w = Math.max(0, width);
        int h = Math.max(0, height);
        mCurrentCanvas = new RecordingCanvas(this, w, h, mPendingOps);
        return mCurrentCanvas;
    }

    public RecordingCanvas beginRecording() {
        return beginRecording(getWidth(), getHeight());
    }

    public void endRecording() {
        if (!mRecording) {
            throw new IllegalStateException("No recording in progress, forgot to call #beginRecording()?");
        }
        mRecording = false;
        if (mCurrentCanvas != null) {
            mCurrentCanvas.finishRecording();
            mCurrentCanvas = null;
        }
        mDisplayList = mPendingOps;
        mPendingOps = null;
        mHasDisplayList = true;
    }

    public void discardDisplayList() {
        mHasDisplayList = false;
        mDisplayList = null;
    }

    public boolean hasDisplayList() {
        return mHasDisplayList;
    }

    public boolean hasIdentityMatrix() {
        return mTranslationX == 0f && mTranslationY == 0f
            && mRotationZ == 0f && mRotationX == 0f && mRotationY == 0f
            && mScaleX == 1f && mScaleY == 1f;
    }

    public void getMatrix(Matrix outMatrix) {
        if (outMatrix == null) return;
        if (hasIdentityMatrix()) {
            outMatrix.reset();
            return;
        }
        float px = getPivotX();
        float py = getPivotY();
        outMatrix.setTranslate(-px, -py);
        if (mScaleX != 1f || mScaleY != 1f) {
            outMatrix.postScale(mScaleX, mScaleY);
        }
        if (mRotationZ != 0f) {
            outMatrix.postRotate(mRotationZ);
        }
        outMatrix.postTranslate(px + mTranslationX, py + mTranslationY);
    }

    public void getInverseMatrix(Matrix outMatrix) {
        if (outMatrix == null) return;
        Matrix m = new Matrix();
        getMatrix(m);
        if (!m.invert(outMatrix)) {
            outMatrix.reset();
        }
    }

    public boolean setUseCompositingLayer(boolean forceToLayer, Paint paint) {
        boolean changed = (mUseCompositingLayer != forceToLayer);
        mUseCompositingLayer = forceToLayer;
        Paint next = paint != null ? new Paint(paint) : null;
        if (mCompositingPaint != null || next != null) changed = true;
        mCompositingPaint = next;
        return changed;
    }

    public boolean getUseCompositingLayer() {
        return mUseCompositingLayer;
    }

    public boolean setClipRect(Rect rect) {
        if (rect == null) {
            boolean changed = mClipRect != null;
            mClipRect = null;
            return changed;
        }
        if (mClipRect != null && mClipRect.equals(rect)) return false;
        mClipRect = new Rect(rect);
        return true;
    }

    public boolean setClipToBounds(boolean clipToBounds) {
        if (mClipToBounds == clipToBounds) return false;
        mClipToBounds = clipToBounds;
        return true;
    }

    public boolean getClipToBounds() {
        return mClipToBounds;
    }

    public boolean setProjectBackwards(boolean shouldProject) {
        if (mProjectBackwards == shouldProject) return false;
        mProjectBackwards = shouldProject;
        return true;
    }

    public boolean setProjectionReceiver(boolean shouldReceive) {
        if (mProjectionReceiver == shouldReceive) return false;
        mProjectionReceiver = shouldReceive;
        return true;
    }

    public boolean setOutline(Outline outline) {
        if (outline == null || outline.isEmpty()) {
            boolean changed = mOutline != null;
            mOutline = null;
            return changed;
        }
        mOutline = new Outline(outline);
        return true;
    }

    public boolean hasShadow() {
        return (mElevation + mTranslationZ) > 0f && mOutline != null && !mOutline.isEmpty() && mOutline.getAlpha() > 0f;
    }

    public boolean setSpotShadowColor(int color) {
        if (mSpotShadowColor == color) return false;
        mSpotShadowColor = color;
        return true;
    }

    public int getSpotShadowColor() {
        return mSpotShadowColor;
    }

    public boolean setAmbientShadowColor(int color) {
        if (mAmbientShadowColor == color) return false;
        mAmbientShadowColor = color;
        return true;
    }

    public int getAmbientShadowColor() {
        return mAmbientShadowColor;
    }

    public boolean setClipToOutline(boolean clipToOutline) {
        if (mClipToOutline == clipToOutline) return false;
        mClipToOutline = clipToOutline;
        return true;
    }

    public boolean getClipToOutline() {
        return mClipToOutline;
    }

    public boolean setAlpha(float alpha) {
        if (mAlpha == alpha) return false;
        mAlpha = alpha;
        return true;
    }

    public float getAlpha() {
        return mAlpha;
    }

    public boolean setRenderEffect(RenderEffect renderEffect) {
        if (mRenderEffect == renderEffect) return false;
        mRenderEffect = renderEffect;
        return true;
    }

    public boolean setHasOverlappingRendering(boolean hasOverlappingRendering) {
        if (mHasOverlappingRendering == hasOverlappingRendering) return false;
        mHasOverlappingRendering = hasOverlappingRendering;
        return true;
    }

    public boolean hasOverlappingRendering() {
        return mHasOverlappingRendering;
    }

    public boolean setElevation(float lift) {
        if (mElevation == lift) return false;
        mElevation = lift;
        return true;
    }

    public float getElevation() {
        return mElevation;
    }

    public boolean setTranslationX(float translationX) {
        if (mTranslationX == translationX) return false;
        mTranslationX = translationX;
        return true;
    }

    public float getTranslationX() {
        return mTranslationX;
    }

    public boolean setTranslationY(float translationY) {
        if (mTranslationY == translationY) return false;
        mTranslationY = translationY;
        return true;
    }

    public float getTranslationY() {
        return mTranslationY;
    }

    public boolean setTranslationZ(float translationZ) {
        if (mTranslationZ == translationZ) return false;
        mTranslationZ = translationZ;
        return true;
    }

    public float getTranslationZ() {
        return mTranslationZ;
    }

    public boolean setRotationZ(float rotation) {
        if (mRotationZ == rotation) return false;
        mRotationZ = rotation;
        return true;
    }

    public float getRotationZ() {
        return mRotationZ;
    }

    public boolean setRotationX(float rotationX) {
        if (mRotationX == rotationX) return false;
        mRotationX = rotationX;
        return true;
    }

    public float getRotationX() {
        return mRotationX;
    }

    public boolean setRotationY(float rotationY) {
        if (mRotationY == rotationY) return false;
        mRotationY = rotationY;
        return true;
    }

    public float getRotationY() {
        return mRotationY;
    }

    public boolean setScaleX(float scaleX) {
        if (mScaleX == scaleX) return false;
        mScaleX = scaleX;
        return true;
    }

    public float getScaleX() {
        return mScaleX;
    }

    public boolean setScaleY(float scaleY) {
        if (mScaleY == scaleY) return false;
        mScaleY = scaleY;
        return true;
    }

    public float getScaleY() {
        return mScaleY;
    }

    public boolean setPivotX(float pivotX) {
        boolean changed = !mPivotExplicitlySet || mPivotX != pivotX;
        mPivotX = pivotX;
        mPivotExplicitlySet = true;
        return changed;
    }

    public float getPivotX() {
        return mPivotExplicitlySet ? mPivotX : (getWidth() * 0.5f);
    }

    public boolean setPivotY(float pivotY) {
        boolean changed = !mPivotExplicitlySet || mPivotY != pivotY;
        mPivotY = pivotY;
        mPivotExplicitlySet = true;
        return changed;
    }

    public float getPivotY() {
        return mPivotExplicitlySet ? mPivotY : (getHeight() * 0.5f);
    }

    public boolean isPivotExplicitlySet() {
        return mPivotExplicitlySet;
    }

    public boolean resetPivot() {
        if (!mPivotExplicitlySet) return false;
        mPivotExplicitlySet = false;
        mPivotX = 0f;
        mPivotY = 0f;
        return true;
    }

    public boolean setCameraDistance(float distance) {
        if (!Float.isFinite(distance) || distance < 0.0f) {
            throw new IllegalArgumentException("distance must be finite & positive, given=" + distance);
        }
        if (mCameraDistance == distance) return false;
        mCameraDistance = distance;
        return true;
    }

    public float getCameraDistance() {
        return mCameraDistance;
    }

    public int getLeft() { return mLeft; }
    public int getTop() { return mTop; }
    public int getRight() { return mRight; }
    public int getBottom() { return mBottom; }
    public int getWidth() { return mRight - mLeft; }
    public int getHeight() { return mBottom - mTop; }

    public boolean setPosition(int left, int top, int right, int bottom) {
        if (mLeft == left && mTop == top && mRight == right && mBottom == bottom) return false;
        mLeft = left;
        mTop = top;
        mRight = right;
        mBottom = bottom;
        return true;
    }

    public boolean setPosition(Rect position) {
        if (position == null) return false;
        return setPosition(position.left, position.top, position.right, position.bottom);
    }

    public boolean offsetLeftAndRight(int offset) {
        if (offset == 0) return false;
        mLeft += offset;
        mRight += offset;
        return true;
    }

    public boolean offsetTopAndBottom(int offset) {
        if (offset == 0) return false;
        mTop += offset;
        mBottom += offset;
        return true;
    }

    public long computeApproximateMemoryUsage() {
        List<DrawOp> ops = mDisplayList;
        return 256L + (ops != null ? ops.size() * 64L : 0L);
    }

    public boolean setForceDarkAllowed(boolean allow) {
        if (mForceDarkAllowed == allow) return false;
        mForceDarkAllowed = allow;
        return true;
    }

    public boolean isForceDarkAllowed() {
        return mForceDarkAllowed;
    }

    public long getUniqueId() {
        return mUniqueId;
    }

    // --- Package-private helpers for Canvas.drawRenderNode ---

    Rect getClipRectInternal() { return mClipRect; }
    Outline getOutlineInternal() { return mOutline; }
    Paint getCompositingPaintInternal() { return mCompositingPaint; }

    void replayOps(Canvas target) {
        List<DrawOp> ops = mDisplayList;
        if (ops == null || ops.isEmpty()) return;
        Matrix rootMatrix = new Matrix();
        target.getMatrix(rootMatrix);
        int innerSc = target.save();
        try {
            for (int i = 0; i < ops.size(); i++) {
                ops.get(i).replay(target, rootMatrix);
            }
        } finally {
            target.restoreToCount(innerSc);
        }
    }
}
