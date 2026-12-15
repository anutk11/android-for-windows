package com.google.android.gms.location;

import android.location.Location;
import java.util.Collections;
import java.util.List;

public class LocationResult {
    private final List<Location> mLocations;

    private LocationResult(List<Location> locations) {
        mLocations = locations != null ? locations : Collections.<Location>emptyList();
    }

    public static LocationResult create(List<Location> locations) {
        return new LocationResult(locations);
    }

    public List<Location> getLocations() { return mLocations; }
    public Location getLastLocation() { return mLocations.isEmpty() ? null : mLocations.get(mLocations.size() - 1); }
}
