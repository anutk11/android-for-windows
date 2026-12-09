package android.hardware;

import android.graphics.Canvas;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceHolder;
import com.afw.AfwCameraSource;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java android.hardware.Camera matching Android API 34, backed by AfwCameraSource.
 * Streams a user-chosen PC image (e.g. a scanned check or document) as live NV21 preview frames
 * and high-resolution still captures for banking and scanner apps.
 */
@Deprecated
public class Camera {
    public static final int CAMERA_ERROR_UNKNOWN = 1;
    public static final int CAMERA_ERROR_EVICTED = 2;
    public static final int CAMERA_ERROR_SERVER_DIED = 100;

    public static class CameraInfo {
        public static final int CAMERA_FACING_BACK = 0;
        public static final int CAMERA_FACING_FRONT = 1;
        public int facing = CAMERA_FACING_BACK;
        public int orientation = 0;
        public boolean canDisableShutterSound = true;
    }

    public class Size {
        public int width;
        public int height;

        public Size(int w, int h) {
            width = w;
            height = h;
        }

        @Override
        public boolean equals(Object obj) {
            if (!(obj instanceof Size)) return false;
            Size s = (Size) obj;
            return width == s.width && height == s.height;
        }

        @Override
        public int hashCode() {
            return width * 32713 + height;
        }
    }

    public interface PreviewCallback {
        void onPreviewFrame(byte[] data, Camera camera);
    }

    public interface AutoFocusCallback {
        void onAutoFocus(boolean success, Camera camera);
    }

    public interface ShutterCallback {
        void onShutter();
    }

    public interface PictureCallback {
        void onPictureTaken(byte[] data, Camera camera);
    }

    public interface ErrorCallback {
        void onError(int error, Camera camera);
    }

    public class Parameters {
        public static final String FLASH_MODE_OFF = "off";
        public static final String FLASH_MODE_AUTO = "auto";
        public static final String FLASH_MODE_ON = "on";
        public static final String FLASH_MODE_TORCH = "torch";
        public static final String FOCUS_MODE_AUTO = "auto";
        public static final String FOCUS_MODE_FIXED = "fixed";
        public static final String FOCUS_MODE_CONTINUOUS_PICTURE = "continuous-picture";
        public static final String FOCUS_MODE_CONTINUOUS_VIDEO = "continuous-video";
        public static final String SCENE_MODE_AUTO = "auto";
        public static final String WHITE_BALANCE_AUTO = "auto";

        private int mPreviewW = 1280;
        private int mPreviewH = 720;
        private int mPictureW = 1920;
        private int mPictureH = 1080;
        private int mPreviewFormat = ImageFormat.NV21;
        private int mPictureFormat = ImageFormat.JPEG;
        private int mJpegQuality = 90;
        private int mRotation = 0;
        private int mZoom = 0;
        private String mFocusMode = FOCUS_MODE_CONTINUOUS_PICTURE;
        private String mFlashMode = FLASH_MODE_OFF;
        private final Map<String, String> mExtra = new HashMap<>();

        public void setPreviewSize(int width, int height) {
            if (width > 0 && height > 0) { mPreviewW = width; mPreviewH = height; }
        }
        public Size getPreviewSize() { return new Size(mPreviewW, mPreviewH); }
        public List<Size> getSupportedPreviewSizes() {
            return Arrays.asList(
                new Size(1920, 1080),
                new Size(1280, 960),
                new Size(1280, 720),
                new Size(640, 480)
            );
        }

        public void setPictureSize(int width, int height) {
            if (width > 0 && height > 0) { mPictureW = width; mPictureH = height; }
        }
        public Size getPictureSize() { return new Size(mPictureW, mPictureH); }
        public List<Size> getSupportedPictureSizes() {
            return Arrays.asList(
                new Size(2592, 1944),
                new Size(1920, 1080),
                new Size(1280, 960),
                new Size(1280, 720)
            );
        }

        public void setPreviewFormat(int pixelFormat) { mPreviewFormat = pixelFormat; }
        public int getPreviewFormat() { return mPreviewFormat; }
        public List<Integer> getSupportedPreviewFormats() {
            return Arrays.asList(ImageFormat.NV21, ImageFormat.YV12);
        }
        public void setPictureFormat(int pixelFormat) { mPictureFormat = pixelFormat; }
        public int getPictureFormat() { return mPictureFormat; }
        public List<Integer> getSupportedPictureFormats() {
            return Arrays.asList(ImageFormat.JPEG);
        }

        public void setJpegQuality(int quality) { mJpegQuality = Math.max(1, Math.min(100, quality)); }
        public int getJpegQuality() { return mJpegQuality; }
        public void setRotation(int rotation) { mRotation = rotation; }
        public void setFocusMode(String value) { if (value != null) mFocusMode = value; }
        public String getFocusMode() { return mFocusMode; }
        public List<String> getSupportedFocusModes() {
            return Arrays.asList(FOCUS_MODE_CONTINUOUS_PICTURE, FOCUS_MODE_AUTO, FOCUS_MODE_FIXED);
        }
        public void setFlashMode(String value) { if (value != null) mFlashMode = value; }
        public String getFlashMode() { return mFlashMode; }
        public List<String> getSupportedFlashModes() {
            return Arrays.asList(FLASH_MODE_OFF);
        }
        public boolean isZoomSupported() { return false; }
        public int getMaxZoom() { return 0; }
        public int getZoom() { return mZoom; }
        public void setZoom(int value) { mZoom = 0; }
        public List<int[]> getSupportedPreviewFpsRange() {
            List<int[]> list = new ArrayList<>();
            list.add(new int[] { 15000, 30000 });
            return list;
        }
        public void setPreviewFpsRange(int min, int max) {}
        public void getPreviewFpsRange(int[] range) {
            if (range != null && range.length >= 2) { range[0] = 15000; range[1] = 30000; }
        }
        public void set(String key, String value) { if (key != null) mExtra.put(key, value); }
        public void set(String key, int value) { if (key != null) mExtra.put(key, String.valueOf(value)); }
        public String get(String key) { return mExtra.get(key); }
        public int getInt(String key) {
            String v = mExtra.get(key);
            return v != null ? Integer.parseInt(v) : 0;
        }
        public float getHorizontalViewAngle() { return 60f; }
        public float getVerticalViewAngle() { return 45f; }
        public float getFocalLength() { return 4.0f; }
    }

    private final AfwCameraSource mSource;
    private final Parameters mParams = new Parameters();
    private final ArrayDeque<byte[]> mCallbackBuffers = new ArrayDeque<>();
    private volatile SurfaceHolder mHolder;
    private PreviewCallback mPreviewCallback;
    private boolean mOneShot = false;
    private boolean mUseBuffers = false;
    private volatile boolean mPreviewing = false;
    private volatile boolean mReleased = false;
    private volatile int mPreviewGen = 0;
    private Thread mPreviewThread;
    private int mDisplayOrientation = 0;
    private ErrorCallback mErrorCallback;

    private Camera(AfwCameraSource source) {
        mSource = source;
    }

    public static int getNumberOfCameras() {
        return 1;
    }

    public static void getCameraInfo(int cameraId, CameraInfo cameraInfo) {
        if (cameraInfo == null) return;
        cameraInfo.facing = CameraInfo.CAMERA_FACING_BACK;
        cameraInfo.orientation = 0;
        cameraInfo.canDisableShutterSound = true;
    }

    public static Camera open() {
        return open(0);
    }

    public static Camera open(int cameraId) {
        if (cameraId < 0 || cameraId >= getNumberOfCameras()) {
            throw new RuntimeException("Invalid cameraId: " + cameraId);
        }
        AfwCameraSource src = AfwCameraSource.openFromUserOrEnv();
        if (src == null) {
            throw new RuntimeException("Fail to connect to camera service (no image selected)");
        }
        return new Camera(src);
    }

    public Parameters getParameters() { return mParams; }
    public void setParameters(Parameters params) {}
    public void setDisplayOrientation(int degrees) { mDisplayOrientation = degrees; }
    public void setErrorCallback(ErrorCallback cb) { mErrorCallback = cb; }
    public boolean enableShutterSound(boolean enabled) { return true; }

    public void setPreviewDisplay(SurfaceHolder holder) throws IOException {
        mHolder = holder;
    }

    public void setPreviewTexture(SurfaceTexture surfaceTexture) throws IOException {
        // Accepted cleanly for TextureView-based scanner previews
    }

    public synchronized void setPreviewCallback(PreviewCallback cb) {
        mPreviewCallback = cb;
        mOneShot = false;
        mUseBuffers = false;
    }

    public synchronized void setOneShotPreviewCallback(PreviewCallback cb) {
        mPreviewCallback = cb;
        mOneShot = true;
        mUseBuffers = false;
    }

    public synchronized void setPreviewCallbackWithBuffer(PreviewCallback cb) {
        mPreviewCallback = cb;
        mOneShot = false;
        mUseBuffers = true;
    }

    public synchronized void addCallbackBuffer(byte[] callbackBuffer) {
        if (callbackBuffer != null) mCallbackBuffers.addLast(callbackBuffer);
    }

    public synchronized void startPreview() {
        if (mReleased || mPreviewing) return;
        mPreviewing = true;
        final int gen = ++mPreviewGen;
        final Handler mainHandler = Looper.getMainLooper() != null ? new Handler(Looper.getMainLooper()) : null;
        mPreviewThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (mPreviewing && !mReleased && mPreviewGen == gen) {
                    Size sz = mParams.getPreviewSize();
                    final byte[] nv21 = mSource.renderNv21(sz.width, sz.height);
                    final SurfaceHolder holder = mHolder;
                    if (holder != null && mPreviewGen == gen) {
                        try {
                            Canvas c = holder.lockCanvas();
                            if (c != null) {
                                try {
                                    mSource.drawPreviewToCanvas(c, c.getWidth(), c.getHeight());
                                } finally {
                                    holder.unlockCanvasAndPost(c);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                    final PreviewCallback cb;
                    final byte[] frameBuf;
                    synchronized (Camera.this) {
                        if (mPreviewGen != gen || !mPreviewing || mReleased) break;
                        cb = mPreviewCallback;
                        if (cb == null) {
                            frameBuf = null;
                        } else if (mUseBuffers) {
                            byte[] b = mCallbackBuffers.pollFirst();
                            if (b != null) {
                                System.arraycopy(nv21, 0, b, 0, Math.min(nv21.length, b.length));
                                frameBuf = b;
                            } else {
                                frameBuf = null;
                            }
                        } else {
                            frameBuf = nv21;
                            if (mOneShot) mPreviewCallback = null;
                        }
                    }
                    if (cb != null && frameBuf != null) {
                        if (mainHandler != null) {
                            mainHandler.post(new Runnable() {
                                @Override public void run() {
                                    if (!mReleased && mPreviewGen == gen) cb.onPreviewFrame(frameBuf, Camera.this);
                                }
                            });
                        } else if (!mReleased && mPreviewGen == gen) {
                            cb.onPreviewFrame(frameBuf, Camera.this);
                        }
                    }
                    try { Thread.sleep(66); } catch (InterruptedException e) { break; }
                }
            }
        }, "AFW-CameraPreview");
        mPreviewThread.setDaemon(true);
        mPreviewThread.start();
    }

    public void stopPreview() {
        Thread prev;
        synchronized (this) {
            mPreviewing = false;
            mPreviewGen++;
            prev = mPreviewThread;
            mPreviewThread = null;
        }
        if (prev != null && prev != Thread.currentThread()) {
            prev.interrupt();
            try { prev.join(200); } catch (InterruptedException ignored) {}
        }
    }

    public void autoFocus(final AutoFocusCallback cb) {
        if (cb == null || mReleased) return;
        Looper ml = Looper.getMainLooper();
        if (ml != null) {
            new Handler(ml).post(new Runnable() {
                @Override public void run() { if (!mReleased) cb.onAutoFocus(true, Camera.this); }
            });
        } else {
            cb.onAutoFocus(true, this);
        }
    }

    public void cancelAutoFocus() {}

    public void takePicture(final ShutterCallback shutter, final PictureCallback raw,
                            final PictureCallback jpeg) {
        takePicture(shutter, raw, null, jpeg);
    }

    public void takePicture(final ShutterCallback shutter, final PictureCallback raw,
                            final PictureCallback postview, final PictureCallback jpeg) {
        if (mReleased) return;
        stopPreview();
        Size picSz = mParams.getPictureSize();
        final byte[] stillBytes = mSource.getStillImageBytes(picSz.width, picSz.height);
        Runnable deliver = new Runnable() {
            @Override
            public void run() {
                if (mReleased) return;
                if (shutter != null) shutter.onShutter();
                if (raw != null) raw.onPictureTaken(null, Camera.this);
                if (postview != null) postview.onPictureTaken(null, Camera.this);
                if (jpeg != null) jpeg.onPictureTaken(stillBytes, Camera.this);
            }
        };
        Looper ml = Looper.getMainLooper();
        if (ml != null) new Handler(ml).post(deliver);
        else deliver.run();
    }

    public synchronized void release() {
        mReleased = true;
        stopPreview();
        mPreviewCallback = null;
        mCallbackBuffers.clear();
        mHolder = null;
    }
}
