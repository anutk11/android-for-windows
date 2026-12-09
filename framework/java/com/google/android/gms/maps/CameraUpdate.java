package com.google.android.gms.maps;

import com.google.android.gms.maps.model.CameraPosition;
import com.google.android.gms.maps.model.LatLng;

public final class CameraUpdate {
    final LatLng target;
    final float zoom;

    CameraUpdate(LatLng target, float zoom) {
        this.target = target;
        this.zoom = zoom;
    }

    static CameraUpdate fromCamera(CameraPosition pos) {
        return new CameraUpdate(pos != null ? pos.target : new LatLng(0, 0), pos != null ? pos.zoom : 12f);
    }
}
