package android.location;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.afw.AfwHost;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Pure-Java android.location.LocationManager backed by AfwHost.getLocation()
 * (reads Windows AFW_GPS / %LOCALAPPDATA%\AndroidForWindows\gps.txt / default fix).
 */
public class LocationManager {
    public static final String GPS_PROVIDER = "gps";
    public static final String NETWORK_PROVIDER = "network";
    public static final String PASSIVE_PROVIDER = "passive";
    public static final String FUSED_PROVIDER = "fused";

    private final List<LocationListener> mListeners = new CopyOnWriteArrayList<>();

    public Location queryCurrentLocation(String provider) {
        double[] d = new double[6];
        Location loc = new Location(provider != null ? provider : GPS_PROVIDER);
        if (AfwHost.getLocation(d) == 0) {
            loc.setLatitude(d[0]);
            loc.setLongitude(d[1]);
            loc.setAccuracy((float) d[2]);
            loc.setAltitude(d[3]);
            loc.setBearing((float) d[4]);
            loc.setSpeed((float) d[5]);
        } else {
            loc.setLatitude(32.0853);
            loc.setLongitude(34.7818);
            loc.setAccuracy(10.0f);
        }
        loc.setTime(System.currentTimeMillis());
        loc.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        return loc;
    }

    public boolean isLocationEnabled() { return true; }
    public boolean isProviderEnabled(String provider) { return provider != null; }

    public List<String> getAllProviders() {
        return Arrays.asList(GPS_PROVIDER, NETWORK_PROVIDER, PASSIVE_PROVIDER, FUSED_PROVIDER);
    }

    public List<String> getProviders(boolean enabledOnly) { return getAllProviders(); }
    public List<String> getProviders(Criteria criteria, boolean enabledOnly) { return getAllProviders(); }
    public String getBestProvider(Criteria criteria, boolean enabledOnly) { return GPS_PROVIDER; }

    public Location getLastKnownLocation(String provider) {
        return queryCurrentLocation(provider);
    }

    public void requestLocationUpdates(String provider, long minTimeMs, float minDistanceM, LocationListener listener) {
        requestLocationUpdates(provider, minTimeMs, minDistanceM, listener, Looper.getMainLooper());
    }

    public void requestLocationUpdates(final String provider, long minTimeMs, float minDistanceM,
                                       final LocationListener listener, Looper looper) {
        if (listener == null) return;
        if (!mListeners.contains(listener)) mListeners.add(listener);
        Looper target = looper != null ? looper : Looper.getMainLooper();
        new Handler(target).post(new Runnable() {
            @Override public void run() {
                if (mListeners.contains(listener)) {
                    listener.onLocationChanged(queryCurrentLocation(provider));
                }
            }
        });
    }

    public void requestSingleUpdate(String provider, LocationListener listener, Looper looper) {
        requestLocationUpdates(provider, 0, 0f, listener, looper);
    }

    public void removeUpdates(LocationListener listener) {
        if (listener != null) mListeners.remove(listener);
    }
}
