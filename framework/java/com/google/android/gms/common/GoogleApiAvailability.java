package com.google.android.gms.common;

import android.content.Context;

/**
 * Clean-room microG-style Google Play Services availability shim.
 * Allows apps that probe GoogleApiAvailability to run smoothly without proprietary GMS.
 */
public class GoogleApiAvailability {
    public static final int GOOGLE_PLAY_SERVICES_VERSION_CODE = 240000000;
    private static final GoogleApiAvailability sInstance = new GoogleApiAvailability();

    public static GoogleApiAvailability getInstance() { return sInstance; }
    public int isGooglePlayServicesAvailable(Context context) { return ConnectionResult.SUCCESS; }
    public int isGooglePlayServicesAvailable(Context context, int minApkVersion) { return ConnectionResult.SUCCESS; }
    public boolean isUserResolvableError(int errorCode) { return false; }
    public String getErrorString(int errorCode) { return errorCode == 0 ? "SUCCESS" : ("ERROR_" + errorCode); }
}
