package android.view;

import android.graphics.Canvas;

public interface SurfaceHolder {
    interface Callback {
        void surfaceCreated(SurfaceHolder holder);
        void surfaceChanged(SurfaceHolder holder, int format, int width, int height);
        void surfaceDestroyed(SurfaceHolder holder);
    }

    interface Callback2 extends Callback {
        void surfaceRedrawNeeded(SurfaceHolder holder);
        default void surfaceRedrawNeededAsync(SurfaceHolder holder, Runnable drawingFinished) {
            surfaceRedrawNeeded(holder);
            if (drawingFinished != null) drawingFinished.run();
        }
    }

    void addCallback(Callback cb);
    void removeCallback(Callback cb);
    Canvas lockCanvas();
    void unlockCanvasAndPost(Canvas canvas);
}
