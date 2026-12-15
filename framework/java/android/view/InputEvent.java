package android.view;

import android.os.Parcelable;

/** Clean-room android.view.InputEvent base class for MotionEvent and KeyEvent. */
public abstract class InputEvent implements Parcelable {
    InputEvent() {}

    public abstract int getDeviceId();

    public final InputDevice getDevice() {
        return InputDevice.getDevice(getDeviceId());
    }

    public abstract int getSource();

    public boolean isFromSource(int source) {
        return (getSource() & source) == source;
    }

    public abstract long getEventTime();

    @Override
    public int describeContents() {
        return 0;
    }
}
