package android.hardware.input;

import android.os.Handler;
import android.view.InputDevice;

/**
 * Android 14 InputManagerGlobal shim providing a non-null singleton so
 * VelocityTracker, DrawerLayout, RecyclerView, and ViewPager2 never NPE
 * when querying getVelocityTrackerStrategy() or input devices.
 */
public final class InputManagerGlobal {
    private static final InputManagerGlobal sInstance = new InputManagerGlobal();

    private InputManagerGlobal() {}

    public static InputManagerGlobal getInstance() {
        return sInstance;
    }

    public String getVelocityTrackerStrategy() {
        return "default";
    }

    public int[] getInputDeviceIds() {
        return new int[0];
    }

    public InputDevice getInputDevice(int id) {
        return null;
    }

    public void registerInputDeviceListener(InputManager.InputDeviceListener listener, Handler handler) {}

    public void unregisterInputDeviceListener(InputManager.InputDeviceListener listener) {}
}
