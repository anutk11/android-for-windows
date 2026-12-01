package com.google.android.gms.maps.model;

public final class Marker {
    private final String mId;
    private LatLng mPosition;
    private String mTitle;
    private String mSnippet;
    private boolean mVisible = true;
    private Object mTag;

    public Marker(String id, MarkerOptions opts) {
        mId = id;
        mPosition = opts != null ? opts.getPosition() : new LatLng(0, 0);
        mTitle = opts != null ? opts.getTitle() : null;
        mSnippet = opts != null ? opts.getSnippet() : null;
        mVisible = opts == null || opts.isVisible();
    }

    public String getId() { return mId; }
    public LatLng getPosition() { return mPosition; }
    public void setPosition(LatLng p) { mPosition = p; }
    public String getTitle() { return mTitle; }
    public void setTitle(String t) { mTitle = t; }
    public String getSnippet() { return mSnippet; }
    public void setSnippet(String s) { mSnippet = s; }
    public boolean isVisible() { return mVisible; }
    public void setVisible(boolean v) { mVisible = v; }
    public Object getTag() { return mTag; }
    public void setTag(Object t) { mTag = t; }
    public void remove() { mVisible = false; }
}
