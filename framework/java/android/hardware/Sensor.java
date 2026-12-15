package android.hardware;

public class Sensor {
    public static final int TYPE_ACCELEROMETER = 1;
    public static final int TYPE_MAGNETIC_FIELD = 2;
    public static final int TYPE_ORIENTATION = 3;
    public static final int TYPE_GYROSCOPE = 4;
    public static final int TYPE_LIGHT = 5;
    public static final int TYPE_PRESSURE = 6;
    public static final int TYPE_PROXIMITY = 8;
    public static final int TYPE_GRAVITY = 9;
    public static final int TYPE_LINEAR_ACCELERATION = 10;
    public static final int TYPE_ROTATION_VECTOR = 11;
    public static final int TYPE_GAME_ROTATION_VECTOR = 15;

    private final int mType;
    private final String mName;

    public Sensor(int type, String name) {
        mType = type;
        mName = name;
    }

    public int getType() { return mType; }
    public String getName() { return mName; }
    public String getVendor() { return "Android for Windows"; }
    public int getVersion() { return 1; }
    public float getMaximumRange() { return 100f; }
    public float getResolution() { return 0.01f; }
    public float getPower() { return 0.1f; }
    public int getMinDelay() { return 20000; }
    public int getMaxDelay() { return 200000; }
    public int getReportingMode() { return 0; }
    public boolean isWakeUpSensor() { return false; }
}
