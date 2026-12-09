package com.google.android.gms.maps.model;

public final class CameraPosition {
    public final LatLng target;
    public final float zoom;
    public final float tilt;
    public final float bearing;

    public CameraPosition(LatLng target, float zoom, float tilt, float bearing) {
        this.target = target;
        this.zoom = zoom;
        this.tilt = tilt;
        this.bearing = bearing;
    }

    public static CameraPosition fromLatLngZoom(LatLng target, float zoom) {
        return new CameraPosition(target, zoom, 0f, 0f);
    }

    public static final class Builder {
        private LatLng target = new LatLng(0, 0);
        private float zoom = 12f;
        private float tilt = 0f;
        private float bearing = 0f;

        public Builder target(LatLng t) { this.target = t; return this; }
        public Builder zoom(float z) { this.zoom = z; return this; }
        public Builder tilt(float t) { this.tilt = t; return this; }
        public Builder bearing(float b) { this.bearing = b; return this; }
        public CameraPosition build() { return new CameraPosition(target, zoom, tilt, bearing); }
    }
}
