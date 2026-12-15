package android.opengl;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import com.afw.AfwGles;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Android GLSurfaceView backed by the native OpenGL ES 2.0 host renderer (AfwGles).
 * Renders each frame into an offscreen GLES2 surface and blits it onto the Activity Canvas.
 */
public class GLSurfaceView extends SurfaceView implements SurfaceHolder.Callback2 {
    public static final int RENDERMODE_WHEN_DIRTY = 0;
    public static final int RENDERMODE_CONTINUOUSLY = 1;

    public interface Renderer {
        void onSurfaceCreated(GL10 gl, EGLConfig config);
        void onSurfaceChanged(GL10 gl, int width, int height);
        void onDrawFrame(GL10 gl);
    }

    private static final class AfwGL10 implements GL10 {
        @Override public void glViewport(int x, int y, int w, int h) { GLES20.glViewport(x, y, w, h); }
        @Override public void glClearColor(float r, float g, float b, float a) { GLES20.glClearColor(r, g, b, a); }
        @Override public void glClear(int mask) { GLES20.glClear(mask); }
        @Override public String glGetString(int name) { return GLES20.glGetString(name); }
        @Override public void glGetIntegerv(int pname, int[] params, int offset) { GLES20.glGetIntegerv(pname, params, offset); }
    }

    private Renderer mRenderer;
    private int mGlCtx = -1;
    private int mSurfW = 0, mSurfH = 0;
    private boolean mCreated = false;
    private Bitmap mFrameBmp;
    private final GL10 mGl10 = new AfwGL10();
    private final EGLConfig mEglCfg = new EGLConfig() {};
    private int mRenderMode = RENDERMODE_CONTINUOUSLY;

    public GLSurfaceView(Context context) { super(context); }
    public GLSurfaceView(Context context, android.util.AttributeSet attrs) { super(context, attrs); }
    public void setEGLContextClientVersion(int version) {}
    public void setRenderer(Renderer renderer) { mRenderer = renderer; invalidate(); }
    public void setRenderMode(int renderMode) { mRenderMode = renderMode; invalidate(); }
    public int getRenderMode() { return mRenderMode; }
    public void requestRender() { invalidate(); }
    public void onPause() {}
    public void onResume() {}

    @Override public void surfaceCreated(SurfaceHolder holder) {}
    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}
    @Override public void surfaceDestroyed(SurfaceHolder holder) {}
    @Override public void surfaceRedrawNeeded(SurfaceHolder holder) { requestRender(); }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || mRenderer == null) return;
        if (mGlCtx <= 0) {
            mGlCtx = AfwGles.createSurface(w, h);
            if (mGlCtx <= 0) return;
            mSurfW = w; mSurfH = h;
            AfwGles.makeCurrent(mGlCtx);
            mRenderer.onSurfaceCreated(mGl10, mEglCfg);
            mRenderer.onSurfaceChanged(mGl10, w, h);
            mCreated = true;
        } else if (w != mSurfW || h != mSurfH) {
            AfwGles.resizeSurface(mGlCtx, w, h);
            mSurfW = w; mSurfH = h;
            AfwGles.makeCurrent(mGlCtx);
            mRenderer.onSurfaceChanged(mGl10, w, h);
        } else {
            AfwGles.makeCurrent(mGlCtx);
        }
        if (mCreated) {
            mRenderer.onDrawFrame(mGl10);
            if (mFrameBmp == null || mFrameBmp.getWidth() != w || mFrameBmp.getHeight() != h) {
                mFrameBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            }
            if (AfwGles.readArgb(mGlCtx, mFrameBmp.getPixelsArray()) > 0) {
                canvas.drawBitmap(mFrameBmp, 0f, 0f, null);
            }
            // The host no longer traverses a clean view tree every tick.
            if (mRenderMode == RENDERMODE_CONTINUOUSLY) invalidate();
        }
    }
}
