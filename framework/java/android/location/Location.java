package android.location;

import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;
import java.util.Locale;

/**
 * Pure-Java android.location.Location matching Android API 34 with WGS84 Haversine distance/bearing
 * math, speed/bearing/vertical/MSL accuracies, and elapsed realtime helpers.
 */
public class Location implements Parcelable {
    public static final int FORMAT_DEGREES = 0;
    public static final int FORMAT_MINUTES = 1;
    public static final int FORMAT_SECONDS = 2;

    private String mProvider;
    private long mTime = System.currentTimeMillis();
    private long mElapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos();
    private double mElapsedRealtimeUncertaintyNanos;
    private double mLatitude;
    private double mLongitude;
    private double mAltitude;
    private double mMslAltitude;
    private float mSpeed;
    private float mBearing;
    private float mAccuracy = 10.0f;
    private float mVerticalAccuracy;
    private float mSpeedAccuracy;
    private float mBearingAccuracy;
    private float mMslAltitudeAccuracy;
    private boolean mHasAltitude;
    private boolean mHasSpeed;
    private boolean mHasBearing;
    private boolean mHasAccuracy = true;
    private boolean mHasVerticalAccuracy;
    private boolean mHasSpeedAccuracy;
    private boolean mHasBearingAccuracy;
    private boolean mHasElapsedRealtimeUncertaintyNanos;
    private boolean mHasMslAltitude;
    private boolean mHasMslAltitudeAccuracy;
    private boolean mMock;
    private Bundle mExtras;

    public Location(String provider) {
        mProvider = provider;
    }

    public Location(Location l) {
        if (l != null) set(l);
    }

    public void set(Location l) {
        if (l == null || l == this) return;
        mProvider = l.mProvider;
        mTime = l.mTime;
        mElapsedRealtimeNanos = l.mElapsedRealtimeNanos;
        mElapsedRealtimeUncertaintyNanos = l.mElapsedRealtimeUncertaintyNanos;
        mLatitude = l.mLatitude;
        mLongitude = l.mLongitude;
        mAltitude = l.mAltitude;
        mMslAltitude = l.mMslAltitude;
        mSpeed = l.mSpeed;
        mBearing = l.mBearing;
        mAccuracy = l.mAccuracy;
        mVerticalAccuracy = l.mVerticalAccuracy;
        mSpeedAccuracy = l.mSpeedAccuracy;
        mBearingAccuracy = l.mBearingAccuracy;
        mMslAltitudeAccuracy = l.mMslAltitudeAccuracy;
        mHasAltitude = l.mHasAltitude;
        mHasSpeed = l.mHasSpeed;
        mHasBearing = l.mHasBearing;
        mHasAccuracy = l.mHasAccuracy;
        mHasVerticalAccuracy = l.mHasVerticalAccuracy;
        mHasSpeedAccuracy = l.mHasSpeedAccuracy;
        mHasBearingAccuracy = l.mHasBearingAccuracy;
        mHasElapsedRealtimeUncertaintyNanos = l.mHasElapsedRealtimeUncertaintyNanos;
        mHasMslAltitude = l.mHasMslAltitude;
        mHasMslAltitudeAccuracy = l.mHasMslAltitudeAccuracy;
        mMock = l.mMock;
        mExtras = l.mExtras != null ? new Bundle(l.mExtras) : null;
    }

    public void reset() {
        mProvider = null;
        mTime = 0L;
        mElapsedRealtimeNanos = 0L;
        mElapsedRealtimeUncertaintyNanos = 0.0;
        mLatitude = 0.0;
        mLongitude = 0.0;
        mAltitude = 0.0;
        mMslAltitude = 0.0;
        mSpeed = 0f;
        mBearing = 0f;
        mAccuracy = 0f;
        mVerticalAccuracy = 0f;
        mSpeedAccuracy = 0f;
        mBearingAccuracy = 0f;
        mMslAltitudeAccuracy = 0f;
        mHasAltitude = false;
        mHasSpeed = false;
        mHasBearing = false;
        mHasAccuracy = false;
        mHasVerticalAccuracy = false;
        mHasSpeedAccuracy = false;
        mHasBearingAccuracy = false;
        mHasElapsedRealtimeUncertaintyNanos = false;
        mHasMslAltitude = false;
        mHasMslAltitudeAccuracy = false;
        mMock = false;
        mExtras = null;
    }

    public String getProvider() { return mProvider; }
    public void setProvider(String provider) { mProvider = provider; }
    public long getTime() { return mTime; }
    public void setTime(long time) { mTime = time; }
    public long getElapsedRealtimeNanos() { return mElapsedRealtimeNanos; }
    public long getElapsedRealtimeMillis() { return mElapsedRealtimeNanos / 1_000_000L; }
    public long getElapsedRealtimeAgeMillis() {
        return getElapsedRealtimeAgeMillis(SystemClock.elapsedRealtime());
    }
    public long getElapsedRealtimeAgeMillis(long referenceRealtimeMs) {
        return Math.max(0L, referenceRealtimeMs - getElapsedRealtimeMillis());
    }
    public void setElapsedRealtimeNanos(long time) { mElapsedRealtimeNanos = time; }

    public double getElapsedRealtimeUncertaintyNanos() { return mElapsedRealtimeUncertaintyNanos; }
    public void setElapsedRealtimeUncertaintyNanos(double time) {
        mElapsedRealtimeUncertaintyNanos = time;
        mHasElapsedRealtimeUncertaintyNanos = true;
    }
    public boolean hasElapsedRealtimeUncertaintyNanos() { return mHasElapsedRealtimeUncertaintyNanos; }
    public void removeElapsedRealtimeUncertaintyNanos() {
        mElapsedRealtimeUncertaintyNanos = 0.0;
        mHasElapsedRealtimeUncertaintyNanos = false;
    }

    public double getLatitude() { return mLatitude; }
    public void setLatitude(double latitude) { mLatitude = latitude; }
    public double getLongitude() { return mLongitude; }
    public void setLongitude(double longitude) { mLongitude = longitude; }

    public boolean hasAltitude() { return mHasAltitude; }
    public double getAltitude() { return mAltitude; }
    public void setAltitude(double altitude) { mAltitude = altitude; mHasAltitude = true; }
    public void removeAltitude() { mAltitude = 0.0; mHasAltitude = false; }

    public boolean hasVerticalAccuracy() { return mHasVerticalAccuracy; }
    public float getVerticalAccuracyMeters() { return mVerticalAccuracy; }
    public void setVerticalAccuracyMeters(float accuracy) { mVerticalAccuracy = accuracy; mHasVerticalAccuracy = true; }
    public void removeVerticalAccuracy() { mVerticalAccuracy = 0f; mHasVerticalAccuracy = false; }

    public boolean hasSpeed() { return mHasSpeed; }
    public float getSpeed() { return mSpeed; }
    public void setSpeed(float speed) { mSpeed = speed; mHasSpeed = true; }
    public void removeSpeed() { mSpeed = 0f; mHasSpeed = false; }

    public boolean hasSpeedAccuracy() { return mHasSpeedAccuracy; }
    public float getSpeedAccuracyMetersPerSecond() { return mSpeedAccuracy; }
    public void setSpeedAccuracyMetersPerSecond(float speedAccuracy) { mSpeedAccuracy = speedAccuracy; mHasSpeedAccuracy = true; }
    public void removeSpeedAccuracy() { mSpeedAccuracy = 0f; mHasSpeedAccuracy = false; }

    public boolean hasBearing() { return mHasBearing; }
    public float getBearing() { return mBearing; }
    public void setBearing(float bearing) {
        while (bearing < 0f) bearing += 360f;
        while (bearing >= 360f) bearing -= 360f;
        mBearing = bearing;
        mHasBearing = true;
    }
    public void removeBearing() { mBearing = 0f; mHasBearing = false; }

    public boolean hasBearingAccuracy() { return mHasBearingAccuracy; }
    public float getBearingAccuracyDegrees() { return mBearingAccuracy; }
    public void setBearingAccuracyDegrees(float bearingAccuracy) { mBearingAccuracy = bearingAccuracy; mHasBearingAccuracy = true; }
    public void removeBearingAccuracy() { mBearingAccuracy = 0f; mHasBearingAccuracy = false; }

    public boolean hasAccuracy() { return mHasAccuracy; }
    public float getAccuracy() { return mAccuracy; }
    public void setAccuracy(float accuracy) { mAccuracy = accuracy; mHasAccuracy = true; }
    public void removeAccuracy() { mAccuracy = 0f; mHasAccuracy = false; }

    public boolean hasMslAltitude() { return mHasMslAltitude; }
    public double getMslAltitudeMeters() { return mMslAltitude; }
    public void setMslAltitudeMeters(double mslAltitudeMeters) { mMslAltitude = mslAltitudeMeters; mHasMslAltitude = true; }
    public void removeMslAltitude() { mMslAltitude = 0.0; mHasMslAltitude = false; }

    public boolean hasMslAltitudeAccuracy() { return mHasMslAltitudeAccuracy; }
    public float getMslAltitudeAccuracyMeters() { return mMslAltitudeAccuracy; }
    public void setMslAltitudeAccuracyMeters(float mslAltitudeAccuracyMeters) {
        mMslAltitudeAccuracy = mslAltitudeAccuracyMeters;
        mHasMslAltitudeAccuracy = true;
    }
    public void removeMslAltitudeAccuracy() { mMslAltitudeAccuracy = 0f; mHasMslAltitudeAccuracy = false; }

    public Bundle getExtras() { return mExtras; }
    public void setExtras(Bundle extras) { mExtras = extras != null ? new Bundle(extras) : null; }
    public boolean isFromMockProvider() { return mMock; }
    public boolean isMock() { return mMock; }
    public void setMock(boolean mock) { mMock = mock; }
    public boolean isComplete() { return mProvider != null && mTime != 0L && mElapsedRealtimeNanos != 0L; }

    public static String convert(double coordinate, int outputType) {
        if (coordinate < -180.0 || coordinate > 180.0 || Double.isNaN(coordinate)) {
            throw new IllegalArgumentException("coordinate=" + coordinate);
        }
        StringBuilder sb = new StringBuilder();
        if (coordinate < 0) {
            sb.append('-');
            coordinate = -coordinate;
        }
        if (outputType == FORMAT_MINUTES || outputType == FORMAT_SECONDS) {
            int degrees = (int) Math.floor(coordinate);
            sb.append(degrees).append(':');
            coordinate = (coordinate - degrees) * 60.0;
            if (outputType == FORMAT_SECONDS) {
                int minutes = (int) Math.floor(coordinate);
                sb.append(minutes).append(':');
                coordinate = (coordinate - minutes) * 60.0;
            }
        }
        sb.append(String.format(Locale.US, "%.5f", coordinate));
        return sb.toString();
    }

    public static double convert(String coordinate) {
        if (coordinate == null) throw new NullPointerException("coordinate");
        boolean negative = false;
        String s = coordinate.trim();
        if (s.startsWith("-")) {
            negative = true;
            s = s.substring(1);
        }
        String[] parts = s.split(":");
        double val = Double.parseDouble(parts[0]);
        if (parts.length > 1) val += Double.parseDouble(parts[1]) / 60.0;
        if (parts.length > 2) val += Double.parseDouble(parts[2]) / 3600.0;
        return negative ? -val : val;
    }

    public static void distanceBetween(double startLat, double startLon, double endLat, double endLon, float[] results) {
        if (results == null || results.length < 1) return;
        double r = 6371000.0;
        double lat1 = Math.toRadians(startLat), lat2 = Math.toRadians(endLat);
        double dLat = Math.toRadians(endLat - startLat);
        double dLon = Math.toRadians(endLon - startLon);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                 + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double dist = 2.0 * r * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
        results[0] = (float) dist;
        if (results.length >= 2) {
            double y = Math.sin(dLon) * Math.cos(lat2);
            double x = Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLon);
            float brng = (float) ((Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0);
            results[1] = brng;
            if (results.length >= 3) results[2] = brng;
        }
    }

    public float distanceTo(Location dest) {
        float[] res = new float[1];
        distanceBetween(mLatitude, mLongitude, dest.mLatitude, dest.mLongitude, res);
        return res[0];
    }

    public float bearingTo(Location dest) {
        float[] res = new float[2];
        distanceBetween(mLatitude, mLongitude, dest.mLatitude, dest.mLongitude, res);
        return res[1];
    }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel dest, int flags) {}
    public static final Creator<Location> CREATOR = new Creator<Location>() {
        @Override public Location createFromParcel(Parcel in) { return new Location("gps"); }
        @Override public Location[] newArray(int size) { return new Location[size]; }
    };
}
