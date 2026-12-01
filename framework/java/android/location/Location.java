package android.location;

import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;

/**
 * Pure-Java android.location.Location with WGS84 Haversine distance/bearing math
 * for navigation and maps apps (Waze, OsmAnd, Organic Maps, etc.).
 */
public class Location implements Parcelable {
    private String mProvider;
    private long mTime = System.currentTimeMillis();
    private long mElapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos();
    private double mLatitude;
    private double mLongitude;
    private double mAltitude;
    private float mSpeed;
    private float mBearing;
    private float mAccuracy = 10.0f;
    private boolean mHasAltitude;
    private boolean mHasSpeed;
    private boolean mHasBearing;
    private boolean mHasAccuracy = true;
    private Bundle mExtras;

    public Location(String provider) {
        mProvider = provider;
    }

    public Location(Location l) {
        if (l != null) set(l);
    }

    public void set(Location l) {
        mProvider = l.mProvider;
        mTime = l.mTime;
        mElapsedRealtimeNanos = l.mElapsedRealtimeNanos;
        mLatitude = l.mLatitude;
        mLongitude = l.mLongitude;
        mAltitude = l.mAltitude;
        mSpeed = l.mSpeed;
        mBearing = l.mBearing;
        mAccuracy = l.mAccuracy;
        mHasAltitude = l.mHasAltitude;
        mHasSpeed = l.mHasSpeed;
        mHasBearing = l.mHasBearing;
        mHasAccuracy = l.mHasAccuracy;
        mExtras = l.mExtras != null ? new Bundle(l.mExtras) : null;
    }

    public String getProvider() { return mProvider; }
    public void setProvider(String provider) { mProvider = provider; }
    public long getTime() { return mTime; }
    public void setTime(long time) { mTime = time; }
    public long getElapsedRealtimeNanos() { return mElapsedRealtimeNanos; }
    public void setElapsedRealtimeNanos(long time) { mElapsedRealtimeNanos = time; }
    public double getLatitude() { return mLatitude; }
    public void setLatitude(double latitude) { mLatitude = latitude; }
    public double getLongitude() { return mLongitude; }
    public void setLongitude(double longitude) { mLongitude = longitude; }
    public boolean hasAltitude() { return mHasAltitude; }
    public double getAltitude() { return mAltitude; }
    public void setAltitude(double altitude) { mAltitude = altitude; mHasAltitude = true; }
    public boolean hasSpeed() { return mHasSpeed; }
    public float getSpeed() { return mSpeed; }
    public void setSpeed(float speed) { mSpeed = speed; mHasSpeed = true; }
    public boolean hasBearing() { return mHasBearing; }
    public float getBearing() { return mBearing; }
    public void setBearing(float bearing) { mBearing = bearing; mHasBearing = true; }
    public boolean hasAccuracy() { return mHasAccuracy; }
    public float getAccuracy() { return mAccuracy; }
    public void setAccuracy(float accuracy) { mAccuracy = accuracy; mHasAccuracy = true; }
    public Bundle getExtras() { return mExtras; }
    public void setExtras(Bundle extras) { mExtras = extras; }
    public boolean isFromMockProvider() { return false; }
    public boolean isMock() { return false; }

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
