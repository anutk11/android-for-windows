package android.location;

import android.location.provider.ProviderProperties;

/**
 * Pure-Java android.location.LocationProvider matching Android API 34.
 */
public class LocationProvider {
    public static final int OUT_OF_SERVICE = 0;
    public static final int TEMPORARILY_UNAVAILABLE = 1;
    public static final int AVAILABLE = 2;

    private final String mName;
    private final ProviderProperties mProperties;

    LocationProvider(String name, ProviderProperties properties) {
        mName = name;
        mProperties = properties;
    }

    public String getName() { return mName; }
    public boolean meetsCriteria(Criteria criteria) { return true; }
    public boolean requiresNetwork() { return mProperties != null && mProperties.hasNetworkRequirement(); }
    public boolean requiresSatellite() { return mProperties != null && mProperties.hasSatelliteRequirement(); }
    public boolean requiresCell() { return mProperties != null && mProperties.hasCellRequirement(); }
    public boolean hasMonetaryCost() { return mProperties != null && mProperties.hasMonetaryCost(); }
    public boolean supportsAltitude() { return mProperties == null || mProperties.hasAltitudeSupport(); }
    public boolean supportsSpeed() { return mProperties == null || mProperties.hasSpeedSupport(); }
    public boolean supportsBearing() { return mProperties == null || mProperties.hasBearingSupport(); }
    public int getPowerRequirement() {
        return mProperties != null ? mProperties.getPowerUsage() : Criteria.POWER_LOW;
    }
    public int getAccuracy() {
        return mProperties != null ? mProperties.getAccuracy() : Criteria.ACCURACY_FINE;
    }
}
