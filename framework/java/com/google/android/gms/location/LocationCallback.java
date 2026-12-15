package com.google.android.gms.location;

public abstract class LocationCallback {
    public void onLocationResult(LocationResult locationResult) {}
    public void onLocationAvailability(LocationAvailability locationAvailability) {}
}
