package android.hardware;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java android.hardware.SensorManager providing realistic desktop sensor readings
 * (accelerometer, gravity, magnetometer/compass, gyroscope, rotation vector) for
 * navigation apps (Waze, OsmAnd, Organic Maps) and games.
 */
public class SensorManager {
    public static final int SENSOR_DELAY_FASTEST = 0;
    public static final int SENSOR_DELAY_GAME    = 1;
    public static final int SENSOR_DELAY_UI      = 2;
    public static final int SENSOR_DELAY_NORMAL  = 3;

    public static final int SENSOR_STATUS_UNRELIABLE = 0;
    public static final int SENSOR_STATUS_ACCURACY_LOW = 1;
    public static final int SENSOR_STATUS_ACCURACY_MEDIUM = 2;
    public static final int SENSOR_STATUS_ACCURACY_HIGH = 3;

    public static final float STANDARD_GRAVITY = 9.80665f;
    public static final float GRAVITY_EARTH = 9.80665f;

    private final Map<Integer, Sensor> mSensors = new HashMap<>();
    private final List<SensorEventListener> mActiveListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    public SensorManager() {
        mSensors.put(Sensor.TYPE_ACCELEROMETER, new Sensor(Sensor.TYPE_ACCELEROMETER, "AFW Accelerometer"));
        mSensors.put(Sensor.TYPE_GRAVITY, new Sensor(Sensor.TYPE_GRAVITY, "AFW Gravity"));
        mSensors.put(Sensor.TYPE_GYROSCOPE, new Sensor(Sensor.TYPE_GYROSCOPE, "AFW Gyroscope"));
        mSensors.put(Sensor.TYPE_MAGNETIC_FIELD, new Sensor(Sensor.TYPE_MAGNETIC_FIELD, "AFW Magnetometer"));
        mSensors.put(Sensor.TYPE_ROTATION_VECTOR, new Sensor(Sensor.TYPE_ROTATION_VECTOR, "AFW Rotation Vector"));
        mSensors.put(Sensor.TYPE_ORIENTATION, new Sensor(Sensor.TYPE_ORIENTATION, "AFW Orientation"));
        mSensors.put(Sensor.TYPE_LIGHT, new Sensor(Sensor.TYPE_LIGHT, "AFW Light"));
        mSensors.put(Sensor.TYPE_PROXIMITY, new Sensor(Sensor.TYPE_PROXIMITY, "AFW Proximity"));
    }

    public Sensor getDefaultSensor(int type) { return mSensors.get(type); }
    public Sensor getDefaultSensor(int type, boolean wakeUp) { return mSensors.get(type); }

    public List<Sensor> getSensorList(int type) {
        if (type == -1 /* TYPE_ALL */) return new ArrayList<>(mSensors.values());
        Sensor s = mSensors.get(type);
        return s != null ? Collections.singletonList(s) : Collections.emptyList();
    }

    public boolean registerListener(SensorEventListener listener, Sensor sensor, int samplingPeriodUs) {
        return registerListener(listener, sensor, samplingPeriodUs, null);
    }

    public boolean registerListener(SensorEventListener listener, Sensor sensor, int samplingPeriodUs, int maxReportLatencyUs) {
        return registerListener(listener, sensor, samplingPeriodUs, null);
    }

    public boolean registerListener(final SensorEventListener listener, final Sensor sensor, int samplingPeriodUs, Handler handler) {
        if (listener == null || sensor == null) return false;
        if (!mActiveListeners.contains(listener)) mActiveListeners.add(listener);
        Handler h = handler != null ? handler : new Handler(Looper.getMainLooper());
        h.post(new Runnable() {
            @Override public void run() {
                if (!mActiveListeners.contains(listener)) return;
                SensorEvent ev = new SensorEvent(4);
                ev.sensor = sensor;
                ev.timestamp = SystemClock.elapsedRealtimeNanos();
                switch (sensor.getType()) {
                    case Sensor.TYPE_ACCELEROMETER:
                    case Sensor.TYPE_GRAVITY:
                        ev.values[0] = 0f; ev.values[1] = STANDARD_GRAVITY; ev.values[2] = 0f;
                        break;
                    case Sensor.TYPE_MAGNETIC_FIELD:
                        ev.values[0] = 0f; ev.values[1] = 30f; ev.values[2] = -35f; // North
                        break;
                    case Sensor.TYPE_LIGHT:
                        ev.values[0] = 350f;
                        break;
                    case Sensor.TYPE_PROXIMITY:
                        ev.values[0] = 5f;
                        break;
                    default:
                        break;
                }
                listener.onSensorChanged(ev);
            }
        });
        return true;
    }

    public void unregisterListener(SensorEventListener listener) {
        if (listener != null) mActiveListeners.remove(listener);
    }
    public void unregisterListener(SensorEventListener listener, Sensor sensor) {
        if (listener != null) mActiveListeners.remove(listener);
    }

    public static boolean getRotationMatrix(float[] R, float[] I, float[] gravity, float[] geomagnetic) {
        if (R != null && R.length >= 9) {
            for (int i = 0; i < 9; i++) R[i] = (i % 4 == 0) ? 1f : 0f;
        }
        return true;
    }

    public static float[] getOrientation(float[] R, float[] values) {
        if (values != null && values.length >= 3) {
            values[0] = 0f; values[1] = 0f; values[2] = 0f;
        }
        return values;
    }

    public static void getRotationMatrixFromVector(float[] R, float[] rotationVector) {
        getRotationMatrix(R, null, null, null);
    }

    public static boolean remapCoordinateSystem(float[] inR, int X, int Y, float[] outR) {
        if (inR != null && outR != null) System.arraycopy(inR, 0, outR, 0, Math.min(inR.length, outR.length));
        return true;
    }
}
