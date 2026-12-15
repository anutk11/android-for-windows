package com.google.android.gms.maps.model;

public final class MarkerOptions {
    private LatLng mPosition = new LatLng(0, 0);
    private String mTitle;
    private String mSnippet;
    private boolean mVisible = true;

    public MarkerOptions position(LatLng pos) { mPosition = pos; return this; }
    public MarkerOptions title(String title) { mTitle = title; return this; }
    public MarkerOptions snippet(String snippet) { mSnippet = snippet; return this; }
    public MarkerOptions visible(boolean v) { mVisible = v; return this; }

    public LatLng getPosition() { return mPosition; }
    public String getTitle() { return mTitle; }
    public String getSnippet() { return mSnippet; }
    public boolean isVisible() { return mVisible; }
}
