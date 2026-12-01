package android.webkit;

import java.util.HashMap;
import java.util.Map;

public class CookieManager {
    private static final CookieManager sInstance = new CookieManager();
    private final Map<String, String> mCookies = new HashMap<>();
    private boolean mAccept = true;

    public static CookieManager getInstance() { return sInstance; }
    public void setAcceptCookie(boolean accept) { mAccept = accept; }
    public boolean acceptCookie() { return mAccept; }
    public void setAcceptThirdPartyCookies(WebView webview, boolean accept) {}
    public boolean acceptThirdPartyCookies(WebView webview) { return mAccept; }
    public void setCookie(String url, String value) { if (url != null && value != null) mCookies.put(url, value); }
    public String getCookie(String url) { return url != null ? mCookies.get(url) : null; }
    public void removeAllCookie() { mCookies.clear(); }
    public void removeSessionCookie() { mCookies.clear(); }
    public void flush() {}
}
