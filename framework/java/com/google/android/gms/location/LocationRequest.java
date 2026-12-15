package com.google.android.gms.location;

public class LocationRequest {
    public static final int PRIORITY_HIGH_ACCURACY = 100;
    public static final int PRIORITY_BALANCED_POWER_ACCURACY = 102;
    public static final int PRIORITY_LOW_POWER = 104;
    public static final int PRIORITY_NO_POWER = 105;

    private int mPriority = PRIORITY_HIGH_ACCURACY;
    private long mInterval = 5000L;
    private long mFastestInterval = 1000L;

    public static LocationRequest create() { return new LocationRequest(); }
    public LocationRequest setPriority(int priority) { mPriority = priority; return this; }
    public int getPriority() { return mPriority; }
    public LocationRequest setInterval(long millis) { mInterval = millis; return this; }
    public long getInterval() { return mInterval; }
    public LocationRequest setFastestInterval(long millis) { mFastestInterval = millis; return this; }
    public long getFastestInterval() { return mFastestInterval; }
    public LocationRequest setSmallestDisplacement(float smallestDisplacementMeters) { return this; }

    public static final class Builder {
        private final LocationRequest mReq = new LocationRequest();
        public Builder(int priority, long intervalMillis) {
            mReq.setPriority(priority);
            mReq.setInterval(intervalMillis);
        }
        public Builder(long intervalMillis) { mReq.setInterval(intervalMillis); }
        public Builder setPriority(int priority) { mReq.setPriority(priority); return this; }
        public Builder setMinUpdateIntervalMillis(long millis) { mReq.setFastestInterval(millis); return this; }
        public LocationRequest build() { return mReq; }
    }
}
