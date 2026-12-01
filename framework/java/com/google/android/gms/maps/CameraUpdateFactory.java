package com.google.android.gms.maps;

import com.google.android.gms.maps.model.CameraPosition;
import com.google.android.gms.maps.model.LatLng;

public final class CameraUpdateFactory {
    private CameraUpdateFactory() {}

    public static CameraUpdate newLatLng(LatLng latLng) {
        return new CameraUpdate(latLng, -1f);
    }

    public static CameraUpdate newLatLngZoom(LatLng latLng, float zoom) {
        return new CameraUpdate(latLng, zoom);
    }

    public static CameraUpdate newCameraPosition(CameraPosition pos) {
        return CameraUpdate.fromCamera(pos);
    }

    public static CameraUpdate zoomTo(float zoom) {
        return new CameraUpdate(null, zoom);
    }
}
