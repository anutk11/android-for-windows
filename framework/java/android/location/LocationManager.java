package android.location;

import android.app.PendingIntent;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.afw.AfwHost;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Pure-Java android.location.LocationManager matching Android API 34, backed by AfwHost.getLocation()
 * (reads Windows AFW_GPS / %LOCALAPPDATA%\AndroidForWindows\gps.txt / default fix).
 */
public class LocationManager {
    public static final String GPS_PROVIDER = "gps";
    public static final String NETWORK_PROVIDER = "network";
    public static final String PASSIVE_PROVIDER = "passive";
    public static final String FUSED_PROVIDER = "fused";

    public static final String PROVIDERS_CHANGED_ACTION = "android.location.PROVIDERS_CHANGED";
    public static final String EXTRA_PROVIDER_NAME = "android.location.extra.PROVIDER_NAME";
    public static final String EXTRA_PROVIDER_ENABLED = "android.location.extra.PROVIDER_ENABLED";
    public static final String ACTION_GNSS_CAPABILITIES_CHANGED = "android.location.action.GNSS_CAPABILITIES_CHANGED";
    public static final String EXTRA_GNSS_CAPABILITIES = "android.location.extra.GNSS_CAPABILITIES";
    public static final String KEY_PROVIDER_ENABLED = "providerEnabled";

    private final CopyOnWriteArrayList<LocationListener> mListeners = new CopyOnWriteArrayList<>();

    public Location queryCurrentLocation(String provider) {
        double[] d = new double[6];
        Location loc = new Location(provider != null ? provider : GPS_PROVIDER);
        if (AfwHost.getLocation(d) == 0) {
            loc.setLatitude(d[0]);
            loc.setLongitude(d[1]);
            loc.setAccuracy((float) d[2]);
            loc.setAltitude(d[3]);
            if (Double.isFinite(d[4])) loc.setBearing((float) d[4]);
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
    public boolean isProviderEnabled(String provider) { return hasProvider(provider); }
    public boolean hasProvider(String provider) {
        return GPS_PROVIDER.equals(provider) || NETWORK_PROVIDER.equals(provider)
            || PASSIVE_PROVIDER.equals(provider) || FUSED_PROVIDER.equals(provider);
    }

    public List<String> getAllProviders() {
        return Arrays.asList(GPS_PROVIDER, NETWORK_PROVIDER, PASSIVE_PROVIDER, FUSED_PROVIDER);
    }

    public List<String> getProviders(boolean enabledOnly) { return getAllProviders(); }
    public List<String> getProviders(Criteria criteria, boolean enabledOnly) { return getAllProviders(); }
    public String getBestProvider(Criteria criteria, boolean enabledOnly) { return GPS_PROVIDER; }

    public android.location.provider.ProviderProperties getProviderProperties(String provider) {
        if (!hasProvider(provider)) return null;
        return new android.location.provider.ProviderProperties.Builder()
            .setHasSatelliteRequirement(GPS_PROVIDER.equals(provider))
            .setHasNetworkRequirement(NETWORK_PROVIDER.equals(provider))
            .setHasAltitudeSupport(true)
            .setHasSpeedSupport(true)
            .setHasBearingSupport(true)
            .setPowerUsage(android.location.provider.ProviderProperties.POWER_USAGE_LOW)
            .setAccuracy(android.location.provider.ProviderProperties.ACCURACY_FINE)
            .build();
    }

    @Deprecated
    public LocationProvider getProvider(String name) {
        if (!hasProvider(name)) return null;
        return new LocationProvider(name, getProviderProperties(name));
    }

    @Deprecated public boolean addGpsStatusListener(GpsStatus.Listener listener) { return true; }
    @Deprecated public void removeGpsStatusListener(GpsStatus.Listener listener) {}
    @Deprecated public GpsStatus getGpsStatus(GpsStatus status) {
        return status != null ? status : GpsStatus.create(new GnssStatus.Builder().build(), 0);
    }

    public Location getLastKnownLocation(String provider) {
        return queryCurrentLocation(provider);
    }

    public void getCurrentLocation(final String provider, CancellationSignal cancellationSignal,
                                   Executor executor, final Consumer<Location> consumer) {
        if (consumer == null || executor == null) return;
        if (cancellationSignal != null && cancellationSignal.isCanceled()) return;
        executor.execute(new Runnable() {
            @Override public void run() {
                if (cancellationSignal == null || !cancellationSignal.isCanceled()) {
                    consumer.accept(queryCurrentLocation(provider));
                }
            }
        });
    }

    public void getCurrentLocation(String provider, LocationRequest locationRequest,
                                   CancellationSignal cancellationSignal, Executor executor,
                                   Consumer<Location> consumer) {
        getCurrentLocation(provider, cancellationSignal, executor, consumer);
    }

    public void requestLocationUpdates(String provider, long minTimeMs, float minDistanceM, LocationListener listener) {
        requestLocationUpdates(provider, minTimeMs, minDistanceM, listener, Looper.getMainLooper());
    }

    public void requestLocationUpdates(final String provider, long minTimeMs, float minDistanceM,
                                       final LocationListener listener, Looper looper) {
        if (listener == null) return;
        mListeners.addIfAbsent(listener);
        Looper target = looper != null ? looper : Looper.getMainLooper();
        new Handler(target).post(new Runnable() {
            @Override public void run() {
                if (mListeners.contains(listener)) {
                    listener.onLocationChanged(queryCurrentLocation(provider));
                }
            }
        });
    }

    public void requestLocationUpdates(final String provider, long minTimeMs, float minDistanceM,
                                       Executor executor, final LocationListener listener) {
        if (listener == null || executor == null) return;
        mListeners.addIfAbsent(listener);
        executor.execute(new Runnable() {
            @Override public void run() {
                if (mListeners.contains(listener)) {
                    listener.onLocationChanged(queryCurrentLocation(provider));
                }
            }
        });
    }

    public void requestLocationUpdates(long minTimeMs, float minDistanceM, Criteria criteria,
                                       LocationListener listener, Looper looper) {
        requestLocationUpdates(GPS_PROVIDER, minTimeMs, minDistanceM, listener, looper);
    }

    public void requestLocationUpdates(long minTimeMs, float minDistanceM, Criteria criteria,
                                       Executor executor, LocationListener listener) {
        requestLocationUpdates(GPS_PROVIDER, minTimeMs, minDistanceM, executor, listener);
    }

    public void requestLocationUpdates(String provider, LocationRequest locationRequest,
                                       Executor executor, LocationListener listener) {
        requestLocationUpdates(provider, 0L, 0f, executor, listener);
    }

    public void requestLocationUpdates(String provider, long minTimeMs, float minDistanceM, PendingIntent pendingIntent) {}
    public void requestLocationUpdates(long minTimeMs, float minDistanceM, Criteria criteria, PendingIntent pendingIntent) {}
    public void requestLocationUpdates(String provider, LocationRequest locationRequest, PendingIntent pendingIntent) {}

    public void requestSingleUpdate(String provider, LocationListener listener, Looper looper) {
        requestLocationUpdates(provider, 0, 0f, listener, looper);
    }

    public void removeUpdates(LocationListener listener) {
        if (listener != null) mListeners.remove(listener);
    }

    public void removeUpdates(PendingIntent pendingIntent) {}

    public boolean sendExtraCommand(String provider, String command, Bundle extras) {
        return true;
    }

    // --- API 24-34 GNSS / NMEA / Antenna APIs ---

    public GnssCapabilities getGnssCapabilities() {
        return new GnssCapabilities.Builder().build();
    }

    public int getGnssYearOfHardware() { return 2024; }
    public String getGnssHardwareModelName() { return "AFW Virtual GNSS"; }
    public List<GnssAntennaInfo> getGnssAntennaInfos() { return Collections.emptyList(); }

    public boolean registerGnssStatusCallback(GnssStatus.Callback callback) { return true; }
    public boolean registerGnssStatusCallback(GnssStatus.Callback callback, Handler handler) { return true; }
    public boolean registerGnssStatusCallback(Executor executor, GnssStatus.Callback callback) { return true; }
    public void unregisterGnssStatusCallback(GnssStatus.Callback callback) {}

    @Deprecated public boolean addNmeaListener(GpsStatus.NmeaListener listener) { return true; }
    @Deprecated public void removeNmeaListener(GpsStatus.NmeaListener listener) {}
    public boolean addNmeaListener(OnNmeaMessageListener listener) { return true; }
    public boolean addNmeaListener(OnNmeaMessageListener listener, Handler handler) { return true; }
    public boolean addNmeaListener(Executor executor, OnNmeaMessageListener listener) { return true; }
    public void removeNmeaListener(OnNmeaMessageListener listener) {}

    public boolean registerGnssMeasurementsCallback(GnssMeasurementsEvent.Callback callback) { return true; }
    public boolean registerGnssMeasurementsCallback(GnssMeasurementsEvent.Callback callback, Handler handler) { return true; }
    public boolean registerGnssMeasurementsCallback(Executor executor, GnssMeasurementsEvent.Callback callback) { return true; }
    public boolean registerGnssMeasurementsCallback(GnssMeasurementRequest request, Executor executor, GnssMeasurementsEvent.Callback callback) { return true; }
    public void unregisterGnssMeasurementsCallback(GnssMeasurementsEvent.Callback callback) {}

    public boolean registerGnssNavigationMessageCallback(GnssNavigationMessage.Callback callback) { return true; }
    public boolean registerGnssNavigationMessageCallback(GnssNavigationMessage.Callback callback, Handler handler) { return true; }
    public boolean registerGnssNavigationMessageCallback(Executor executor, GnssNavigationMessage.Callback callback) { return true; }
    public void unregisterGnssNavigationMessageCallback(GnssNavigationMessage.Callback callback) {}

    public boolean registerAntennaInfoListener(Executor executor, GnssAntennaInfo.Listener listener) { return true; }
    public void unregisterAntennaInfoListener(GnssAntennaInfo.Listener listener) {}
}
