package com.google.android.gms.maps;

import com.google.android.gms.maps.model.CameraPosition;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import java.util.ArrayList;
import java.util.List;

public class GoogleMap {
    public static final int MAP_TYPE_NONE = 0;
    public static final int MAP_TYPE_NORMAL = 1;
    public static final int MAP_TYPE_SATELLITE = 2;
    public static final int MAP_TYPE_TERRAIN = 3;
    public static final int MAP_TYPE_HYBRID = 4;

    private CameraPosition mCamera = new CameraPosition(new LatLng(32.0853, 34.7818), 12f, 0f, 0f);
    private int mMapType = MAP_TYPE_NORMAL;
    private boolean mMyLocationEnabled = false;
    private final List<Marker> mMarkers = new ArrayList<>();
    private int mNextId = 1;

    public CameraPosition getCameraPosition() { return mCamera; }

    public void moveCamera(CameraUpdate update) {
        if (update == null) return;
        LatLng t = update.target != null ? update.target : mCamera.target;
        float z = update.zoom >= 0f ? update.zoom : mCamera.zoom;
        mCamera = new CameraPosition(t, z, mCamera.tilt, mCamera.bearing);
    }

    public void animateCamera(CameraUpdate update) { moveCamera(update); }

    public Marker addMarker(MarkerOptions opts) {
        Marker m = new Marker("m" + (mNextId++), opts);
        mMarkers.add(m);
        return m;
    }

    public List<Marker> getMarkers() { return mMarkers; }

    public void clear() { mMarkers.clear(); }

    public int getMapType() { return mMapType; }
    public void setMapType(int type) { mMapType = type; }

    public boolean isMyLocationEnabled() { return mMyLocationEnabled; }
    public void setMyLocationEnabled(boolean enabled) { mMyLocationEnabled = enabled; }
}
