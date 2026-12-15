package android.webkit;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Host-scoped, per-app isolated android.webkit.CookieManager with Set-Cookie parsing,
 * Cookie header formatting, async ValueCallback overloads, and persistent disk flush
 * inside the app's isolated webview2 profile directory.
 */
public class CookieManager {
    private static final CookieManager sInstance = new CookieManager();
    private static volatile boolean sAllowFileSchemeCookies = false;

    private final Map<String, Map<String, String>> mHostCookies = new LinkedHashMap<>();
    private boolean mAccept = true;
    private boolean mLoadedFromDisk = false;

    public static CookieManager getInstance() {
        return sInstance;
    }

    public static boolean allowFileSchemeCookies() { return sAllowFileSchemeCookies; }
    public static void setAcceptFileSchemeCookies(boolean accept) { sAllowFileSchemeCookies = accept; }

    public void setAcceptCookie(boolean accept) { mAccept = accept; }
    public boolean acceptCookie() { return mAccept; }
    public void setAcceptThirdPartyCookies(WebView webview, boolean accept) {}
    public boolean acceptThirdPartyCookies(WebView webview) { return mAccept; }

    private static String extractHost(String url) {
        if (url == null || url.trim().isEmpty()) return "";
        String u = url.trim();
        try {
            URI uri = new URI(u.contains("://") ? u : ("https://" + u));
            String host = uri.getHost();
            if (host != null && !host.isEmpty()) {
                return host.toLowerCase(Locale.ROOT);
            }
        } catch (Throwable ignored) {}
        int scheme = u.indexOf("://");
        int start = scheme >= 0 ? scheme + 3 : 0;
        int slash = u.indexOf('/', start);
        String host = slash >= 0 ? u.substring(start, slash) : u.substring(start);
        int colon = host.indexOf(':');
        if (colon >= 0) host = host.substring(0, colon);
        return host.toLowerCase(Locale.ROOT);
    }

    private File getStoreFile() {
        try {
            android.app.Application app = com.afw.AfwLauncher.getApplication();
            if (app != null && app.getDataDir() != null) {
                File dir = new File(app.getDataDir(), "webview2");
                dir.mkdirs();
                return new File(dir, "cookies.properties");
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private synchronized void ensureLoadedLocked() {
        if (mLoadedFromDisk) return;
        mLoadedFromDisk = true;
        File f = getStoreFile();
        if (f == null || !f.isFile()) return;
        Properties props = new Properties();
        try (FileInputStream fis = new FileInputStream(f)) {
            props.load(fis);
            for (String key : props.stringPropertyNames()) {
                int sep = key.indexOf('|');
                if (sep <= 0) continue;
                String host = key.substring(0, sep);
                String name = key.substring(sep + 1);
                String val = props.getProperty(key);
                Map<String, String> jar = mHostCookies.get(host);
                if (jar == null) {
                    jar = new LinkedHashMap<>();
                    mHostCookies.put(host, jar);
                }
                jar.put(name, val);
            }
        } catch (Throwable ignored) {}
    }

    public synchronized void setCookie(String url, String value) {
        if (!mAccept || url == null || value == null) return;
        ensureLoadedLocked();
        String host = extractHost(url);
        if (host.isEmpty()) return;

        // Parse Set-Cookie header: "name=value; Path=/; Domain=.example.com; Max-Age=..."
        String[] parts = value.split(";");
        if (parts.length == 0) return;
        String pair = parts[0].trim();
        int eq = pair.indexOf('=');
        if (eq <= 0) return;
        String name = pair.substring(0, eq).trim();
        String val = pair.substring(eq + 1).trim();
        if (name.isEmpty()) return;

        boolean expired = false;
        String targetHost = host;
        for (int i = 1; i < parts.length; i++) {
            String attr = parts[i].trim();
            int aeq = attr.indexOf('=');
            if (aeq > 0) {
                String ak = attr.substring(0, aeq).trim().toLowerCase(Locale.ROOT);
                String av = attr.substring(aeq + 1).trim();
                if ("domain".equals(ak) && !av.isEmpty()) {
                    String dom = av.startsWith(".") ? av.substring(1) : av;
                    dom = dom.toLowerCase(Locale.ROOT);
                    if (host.equals(dom) || host.endsWith("." + dom)) {
                        targetHost = dom;
                    }
                } else if ("max-age".equals(ak)) {
                    try {
                        if (Long.parseLong(av) <= 0L) expired = true;
                    } catch (NumberFormatException ignored) {}
                }
            }
        }

        Map<String, String> jar = mHostCookies.get(targetHost);
        if (expired) {
            if (jar != null) {
                jar.remove(name);
                if (jar.isEmpty()) mHostCookies.remove(targetHost);
            }
            return;
        }
        if (jar == null) {
            jar = new LinkedHashMap<>();
            mHostCookies.put(targetHost, jar);
        }
        jar.put(name, val);
    }

    public void setCookie(String url, String value, ValueCallback<Boolean> callback) {
        setCookie(url, value);
        if (callback != null) callback.onReceiveValue(Boolean.valueOf(mAccept));
    }

    public synchronized String getCookie(String url) {
        if (url == null) return null;
        ensureLoadedLocked();
        String host = extractHost(url);
        if (host.isEmpty()) return null;

        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Map<String, String>> entry : mHostCookies.entrySet()) {
            String dom = entry.getKey();
            if (host.equals(dom) || host.endsWith("." + dom)) {
                for (Map.Entry<String, String> kv : entry.getValue().entrySet()) {
                    if (sb.length() > 0) sb.append("; ");
                    sb.append(kv.getKey()).append('=').append(kv.getValue());
                }
            }
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    public synchronized boolean hasCookies() {
        ensureLoadedLocked();
        for (Map<String, String> jar : mHostCookies.values()) {
            if (!jar.isEmpty()) return true;
        }
        return false;
    }

    public synchronized void removeAllCookie() {
        mHostCookies.clear();
        mLoadedFromDisk = true;
    }

    public void removeAllCookies(ValueCallback<Boolean> callback) {
        boolean had = hasCookies();
        removeAllCookie();
        if (callback != null) callback.onReceiveValue(Boolean.valueOf(had));
    }

    public void removeSessionCookie() {
        removeAllCookie();
    }

    public void removeSessionCookies(ValueCallback<Boolean> callback) {
        removeAllCookies(callback);
    }

    public void removeExpiredCookie() {}

    public synchronized void flush() {
        File f = getStoreFile();
        if (f == null) return;
        Properties props = new Properties();
        for (Map.Entry<String, Map<String, String>> entry : mHostCookies.entrySet()) {
            String host = entry.getKey();
            for (Map.Entry<String, String> kv : entry.getValue().entrySet()) {
                props.setProperty(host + "|" + kv.getKey(), kv.getValue());
            }
        }
        try (FileOutputStream fos = new FileOutputStream(f)) {
            props.store(fos, "AFW isolated app WebView cookies");
        } catch (Throwable ignored) {}
    }
}
