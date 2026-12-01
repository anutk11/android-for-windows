package android.webkit;

public class WebSettings {
    private boolean mJsEnabled = true;
    private boolean mDomStorage = true;
    private String mUserAgent = "Mozilla/5.0 (Linux; Android 14; AFW) AppleWebKit/537.36 Chrome/120.0";

    public void setJavaScriptEnabled(boolean flag) { mJsEnabled = flag; }
    public boolean getJavaScriptEnabled() { return mJsEnabled; }
    public void setDomStorageEnabled(boolean flag) { mDomStorage = flag; }
    public boolean getDomStorageEnabled() { return mDomStorage; }
    public void setLoadWithOverviewMode(boolean overview) {}
    public void setUseWideViewPort(boolean use) {}
    public void setBuiltInZoomControls(boolean enabled) {}
    public void setUserAgentString(String ua) { if (ua != null) mUserAgent = ua; }
    public String getUserAgentString() { return mUserAgent; }
}
