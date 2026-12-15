package android.hardware.camera2;

import android.hardware.camera2.params.SessionConfiguration;
import android.os.Handler;
import android.os.Looper;
import com.afw.AfwCameraSource;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * Pure-Java android.hardware.camera2.CameraManager matching Android API 34.
 * Exposes a back-facing virtual camera ("0") backed by AfwCameraSource (user-selected PC check/document image).
 */
public final class CameraManager {
    private static final String VIRTUAL_CAMERA_ID = "0";
    private final CopyOnWriteArrayList<AvailabilityCallback> mAvailCallbacks = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<TorchCallback> mTorchCallbacks = new CopyOnWriteArrayList<>();

    public CameraManager() {}

    public String[] getCameraIdList() throws CameraAccessException {
        return new String[] { VIRTUAL_CAMERA_ID };
    }

    public Set<Set<String>> getConcurrentCameraIds() throws CameraAccessException {
        return Collections.emptySet();
    }

    public boolean isConcurrentSessionConfigurationSupported(Map<String, SessionConfiguration> cameraIdAndSessionConfig)
            throws CameraAccessException {
        return false;
    }

    public void registerAvailabilityCallback(final AvailabilityCallback callback, Handler handler) {
        if (callback == null) throw new IllegalArgumentException("callback must not be null");
        mAvailCallbacks.addIfAbsent(callback);
        Runnable notify = new Runnable() {
            @Override public void run() { callback.onCameraAvailable(VIRTUAL_CAMERA_ID); }
        };
        if (handler != null) handler.post(notify);
        else if (Looper.getMainLooper() != null) new Handler(Looper.getMainLooper()).post(notify);
        else notify.run();
    }

    public void registerAvailabilityCallback(Executor executor, final AvailabilityCallback callback) {
        if (executor == null) throw new IllegalArgumentException("executor must not be null");
        if (callback == null) throw new IllegalArgumentException("callback must not be null");
        mAvailCallbacks.addIfAbsent(callback);
        executor.execute(new Runnable() {
            @Override public void run() { callback.onCameraAvailable(VIRTUAL_CAMERA_ID); }
        });
    }

    public void unregisterAvailabilityCallback(AvailabilityCallback callback) {
        if (callback != null) mAvailCallbacks.remove(callback);
    }

    public void registerTorchCallback(final TorchCallback callback, Handler handler) {
        if (callback == null) throw new IllegalArgumentException("callback must not be null");
        mTorchCallbacks.addIfAbsent(callback);
        Runnable notify = new Runnable() {
            @Override public void run() { callback.onTorchModeUnavailable(VIRTUAL_CAMERA_ID); }
        };
        if (handler != null) handler.post(notify);
        else if (Looper.getMainLooper() != null) new Handler(Looper.getMainLooper()).post(notify);
        else notify.run();
    }

    public void registerTorchCallback(Executor executor, final TorchCallback callback) {
        if (executor == null) throw new IllegalArgumentException("executor must not be null");
        if (callback == null) throw new IllegalArgumentException("callback must not be null");
        mTorchCallbacks.addIfAbsent(callback);
        executor.execute(new Runnable() {
            @Override public void run() { callback.onTorchModeUnavailable(VIRTUAL_CAMERA_ID); }
        });
    }

    public void unregisterTorchCallback(TorchCallback callback) {
        if (callback != null) mTorchCallbacks.remove(callback);
    }

    public CameraCharacteristics getCameraCharacteristics(String cameraId) throws CameraAccessException {
        if (!VIRTUAL_CAMERA_ID.equals(cameraId)) {
            throw new IllegalArgumentException("Unknown camera ID " + cameraId);
        }
        throw new CameraAccessException(CameraAccessException.CAMERA_DISCONNECTED,
                "Camera2 characteristics require host Camera2 broker; use legacy Camera API or AFW_CAMERA_IMAGE");
    }

    public CameraExtensionCharacteristics getCameraExtensionCharacteristics(String cameraId)
            throws CameraAccessException {
        throw new CameraAccessException(CameraAccessException.CAMERA_DISCONNECTED,
                "Camera extensions not available");
    }

    public void openCamera(String cameraId, final CameraDevice.StateCallback callback, Handler handler)
            throws CameraAccessException {
        if (!VIRTUAL_CAMERA_ID.equals(cameraId)) {
            throw new IllegalArgumentException("Unknown camera ID " + cameraId);
        }
        if (callback == null) throw new IllegalArgumentException("callback must not be null");
        AfwCameraSource src = AfwCameraSource.openFromUserOrEnv();
        if (src == null) {
            throw new CameraAccessException(CameraAccessException.CAMERA_DISCONNECTED,
                    "Camera open canceled or no image selected");
        }
        throw new CameraAccessException(CameraAccessException.CAMERA_ERROR,
                "Camera2 session broker not yet active; legacy Camera API supports check image streaming");
    }

    public void openCamera(String cameraId, Executor executor, CameraDevice.StateCallback callback)
            throws CameraAccessException {
        if (executor == null) throw new IllegalArgumentException("executor must not be null");
        openCamera(cameraId, callback, (Handler) null);
    }

    public void setTorchMode(String cameraId, boolean enabled) throws CameraAccessException {
        throw new CameraAccessException(CameraAccessException.CAMERA_ERROR, "Flash unit not available");
    }

    public void turnOnTorchWithStrengthLevel(String cameraId, int torchStrength) throws CameraAccessException {
        throw new CameraAccessException(CameraAccessException.CAMERA_ERROR, "Flash unit not available");
    }

    public int getTorchStrengthLevel(String cameraId) throws CameraAccessException {
        return 0;
    }

    public abstract static class AvailabilityCallback {
        public void onCameraAvailable(String cameraId) {}
        public void onCameraUnavailable(String cameraId) {}
        public void onCameraAccessPrioritiesChanged() {}
        public void onPhysicalCameraAvailable(String cameraId, String physicalCameraId) {}
        public void onPhysicalCameraUnavailable(String cameraId, String physicalCameraId) {}
    }

    public abstract static class TorchCallback {
        public void onTorchModeUnavailable(String cameraId) {}
        public void onTorchModeChanged(String cameraId, boolean enabled) {}
        public void onTorchStrengthLevelChanged(String cameraId, int newStrengthLevel) {}
    }
}
