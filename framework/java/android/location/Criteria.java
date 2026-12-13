package android.location;

import android.os.Parcel;
import android.os.Parcelable;

public class Criteria implements Parcelable {
    public static final int NO_REQUIREMENT = 0;
    public static final int POWER_LOW = 1;
    public static final int POWER_MEDIUM = 2;
    public static final int POWER_HIGH = 3;
    public static final int ACCURACY_FINE = 1;
    public static final int ACCURACY_COARSE = 2;
    public static final int ACCURACY_LOW = 1;
    public static final int ACCURACY_MEDIUM = 2;
    public static final int ACCURACY_HIGH = 3;

    private int mAccuracy = ACCURACY_FINE;
    private int mPower = POWER_LOW;
    private boolean mAltitudeRequired;
    private boolean mBearingRequired;
    private boolean mSpeedRequired;
    private boolean mCostAllowed = true;

    public Criteria() {}
    public void setAccuracy(int accuracy) { mAccuracy = accuracy; }
    public int getAccuracy() { return mAccuracy; }
    public void setHorizontalAccuracy(int accuracy) { mAccuracy = accuracy; }
    public int getHorizontalAccuracy() { return mAccuracy; }
    public void setPowerRequirement(int level) { mPower = level; }
    public int getPowerRequirement() { return mPower; }
    public void setAltitudeRequired(boolean altitudeRequired) { mAltitudeRequired = altitudeRequired; }
    public boolean isAltitudeRequired() { return mAltitudeRequired; }
    public void setBearingRequired(boolean bearingRequired) { mBearingRequired = bearingRequired; }
    public boolean isBearingRequired() { return mBearingRequired; }
    public void setSpeedRequired(boolean speedRequired) { mSpeedRequired = speedRequired; }
    public boolean isSpeedRequired() { return mSpeedRequired; }
    public void setCostAllowed(boolean costAllowed) { mCostAllowed = costAllowed; }
    public boolean isCostAllowed() { return mCostAllowed; }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel parcel, int flags) {}
    public static final Creator<Criteria> CREATOR = new Creator<Criteria>() {
        @Override public Criteria createFromParcel(Parcel in) { return new Criteria(); }
        @Override public Criteria[] newArray(int size) { return new Criteria[size]; }
    };
}
