package com.google.android.gms.location;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import java.util.Collections;
import java.util.List;

/**
 * microG-compatible Google Play Services FusedLocationProviderClient backed directly
 * by AFW LocationManager -> Windows GPS/Location provider (for Waze, Maps, rideshare apps).
 */
public class FusedLocationProviderClient {
    private final LocationManager mLm;

    public FusedLocationProviderClient(Context ctx) {
        LocationManager lm = null;
        if (ctx != null) {
            Object svc = ctx.getSystemService(Context.LOCATION_SERVICE);
            if (svc instanceof LocationManager) lm = (LocationManager) svc;
        }
        mLm = lm != null ? lm : new LocationManager();
    }

    public Task<Location> getLastLocation() {
        return Tasks.forResult(mLm.getLastKnownLocation(LocationManager.FUSED_PROVIDER));
    }

    public Task<Location> getCurrentLocation(int priority, Object cancellationToken) {
        return getLastLocation();
    }

    public Task<Void> requestLocationUpdates(LocationRequest request, final LocationCallback callback, Looper looper) {
        if (callback != null) {
            Looper target = looper != null ? looper : Looper.getMainLooper();
            new Handler(target).post(new Runnable() {
                @Override public void run() {
                    Location loc = mLm.getLastKnownLocation(LocationManager.FUSED_PROVIDER);
                    callback.onLocationResult(LocationResult.create(Collections.singletonList(loc)));
                }
            });
        }
        return Tasks.forResult(null);
    }

    public Task<Void> removeLocationUpdates(LocationCallback callback) {
        return Tasks.forResult(null);
    }
}
