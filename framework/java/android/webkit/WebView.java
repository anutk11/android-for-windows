package android.webkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.AbsoluteLayout;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Interactive Android WebView extending AbsoluteLayout/ViewGroup:
 * - Real HTTP/HTTPS page loading with redirect following, custom headers, & disconnect cleanup
 * - Single-pass O(N) HTML tokenizer (<title>, <h1>..<h3>, <p>/<li>/<div>, clickable <a href>)
 *   with zero catastrophic regex backtracking (ReDoS-free)
 * - Word-wrapped Canvas rendering with loading progress bar, touch drag & wheel scroll
 * - Navigation history stack (canGoBack/goBack/canGoForward/goForward/reload)
 */
@SuppressWarnings("deprecation")
public class WebView extends AbsoluteLayout
        implements ViewTreeObserver.OnGlobalFocusChangeListener, ViewGroup.OnHierarchyChangeListener {
    public static final String SCHEME_TEL = "tel:";
    public static final String SCHEME_MAILTO = "mailto:";
    public static final String SCHEME_GEO = "geo:0,0?q=";

    public static final int RENDERER_PRIORITY_WAIVED = 0;
    public static final int RENDERER_PRIORITY_BOUND = 1;
    public static final int RENDERER_PRIORITY_IMPORTANT = 2;

    public interface FindListener {
        void onFindResultReceived(int activeMatchOrdinal, int numberOfMatches, boolean isDoneCounting);
    }

    public static class HitTestResult {
        public static final int UNKNOWN_TYPE = 0;
        public static final int PHONE_TYPE = 2;
        public static final int GEO_TYPE = 3;
        public static final int EMAIL_TYPE = 4;
        public static final int IMAGE_TYPE = 5;
        public static final int SRC_ANCHOR_TYPE = 7;
        public static final int SRC_IMAGE_ANCHOR_TYPE = 8;
        public static final int EDIT_TEXT_TYPE = 9;

        private int mType = UNKNOWN_TYPE;
        private String mExtra;

        public int getType() { return mType; }
        public String getExtra() { return mExtra; }
    }

    private int mRendererPriority = RENDERER_PRIORITY_IMPORTANT;
    private boolean mRendererPriorityWaivedWhenNotVisible = false;
    private FindListener mFindListener;

    private static final class RenderLine {
        final String text;
        final String href;
        final float fontSize;
        final boolean bold;
        final int color;
        float topY;
        float bottomY;

        RenderLine(String text, String href, float fontSize, boolean bold, int color) {
            this.text = text;
            this.href = href;
            this.fontSize = fontSize;
            this.bold = bold;
            this.color = color;
        }
    }

    private static final class ParsedDoc {
        final String title;
        final List<RenderLine> lines;
        ParsedDoc(String title, List<RenderLine> lines) {
            this.title = title;
            this.lines = lines;
        }
    }

    private final WebSettings mSettings = new WebSettings();
    private WebViewClient mClient = new WebViewClient();
    private WebChromeClient mChromeClient = new WebChromeClient();
    private DownloadListener mDownloadListener;

    private final List<String> mHistory = new ArrayList<>();
    private int mHistoryIdx = -1;
    private volatile String mUrl = "";
    private volatile String mOriginalUrl = "";
    private volatile String mTitle = "";
    private volatile int mProgress = 100;
    private final AtomicInteger mLoadSeq = new AtomicInteger(0);

    private final List<RenderLine> mLines = new ArrayList<>();
    private int mScrollOffset = 0;
    private int mContentHeight = 0;
    private float mLastTouchY = 0f;
    private float mDownX = 0f, mDownY = 0f;
    private boolean mDragged = false;

    private final Paint mBgPaint = new Paint();
    private final Paint mBarPaint = new Paint();
    private final Paint mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLinkLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public WebView(Context context) { this(context, null); }
    public WebView(Context context, AttributeSet attrs) { this(context, attrs, 0); }
    public WebView(Context context, AttributeSet attrs, int defStyleAttr) {
        this(context, attrs, defStyleAttr, 0);
    }
    @Deprecated
    public WebView(Context context, AttributeSet attrs, int defStyleAttr, boolean privateBrowsing) {
        this(context, attrs, defStyleAttr, 0);
    }
    public WebView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        mBgPaint.setStyle(Paint.Style.FILL);
        mBgPaint.setColor(0xFFFFFFFF);
        mBarPaint.setStyle(Paint.Style.FILL);
        mBarPaint.setColor(0xFF2563EB);
        mTextPaint.setColor(0xFF111827);
        mTextPaint.setTextSize(14f);
        mLinkLinePaint.setColor(0xFF1D4ED8);
        mLinkLinePaint.setStrokeWidth(1f);
    }

    public android.graphics.Bitmap getFavicon() { return null; }
    public android.net.http.SslCertificate getCertificate() { return null; }
    @Deprecated public float getScale() { return 1.0f; }
    @Deprecated public void freeMemory() {}
    public boolean isPrivateBrowsingEnabled() { return false; }

    public WebBackForwardList copyBackForwardList() {
        final List<String> snap = new ArrayList<>(mHistory);
        final int idx = mHistoryIdx;
        final String curTitle = mTitle != null ? mTitle : "";
        return new WebBackForwardList() {
            @Override public int getCurrentIndex() { return idx; }
            @Override public int getSize() { return snap.size(); }
            @Override public WebHistoryItem getCurrentItem() {
                return (idx >= 0 && idx < snap.size()) ? getItemAtIndex(idx) : null;
            }
            @Override public WebHistoryItem getItemAtIndex(final int index) {
                if (index < 0 || index >= snap.size()) return null;
                final String u = snap.get(index);
                final String t = (index == idx && !curTitle.isEmpty()) ? curTitle : u;
                return new WebHistoryItem() {
                    @Override public String getUrl() { return u; }
                    @Override public String getOriginalUrl() { return u; }
                    @Override public String getTitle() { return t; }
                    @Override public android.graphics.Bitmap getFavicon() { return null; }
                    @Override protected WebHistoryItem clone() { return this; }
                };
            }
            @Override protected WebBackForwardList clone() { return this; }
        };
    }

    public CharSequence getAccessibilityClassName() { return WebView.class.getName(); }

    @Override public void onGlobalFocusChanged(View oldFocus, View newFocus) {}
    @Override public void onChildViewAdded(View parent, View child) {}
    @Override public void onChildViewRemoved(View parent, View child) {}

    public static void setWebContentsDebuggingEnabled(boolean enabled) {}
    public static void enableSlowWholeDocumentDraw() {}
    public static void clearClientCertPreferences(Runnable onCleared) {
        if (onCleared != null) onCleared.run();
    }

    public WebSettings getSettings() { return mSettings; }
    public void setWebViewClient(WebViewClient client) { mClient = client != null ? client : new WebViewClient(); }
    public WebViewClient getWebViewClient() { return mClient; }
    public void setWebChromeClient(WebChromeClient client) { mChromeClient = client != null ? client : new WebChromeClient(); }
    public WebChromeClient getWebChromeClient() { return mChromeClient; }
    public void setDownloadListener(DownloadListener listener) { mDownloadListener = listener; }

    private int mNativeWebViewHandle = 0;
    private boolean mNativeWebViewTried = false;

    private int ensureNativeWebView() {
        if (mNativeWebViewHandle > 0) return mNativeWebViewHandle;
        if (mNativeWebViewTried) return 0;
        mNativeWebViewTried = true;
        try {
            int[] loc = new int[2];
            getLocationOnScreen(loc);
            int w = getWidth() > 0 ? getWidth() : 420;
            int h = getHeight() > 0 ? getHeight() : 740;
            int hnd = com.afw.AfwHost.webviewCreate(loc[0], loc[1], w, h);
            if (hnd > 0) {
                mNativeWebViewHandle = hnd;
            }
        } catch (Throwable ignored) {
            mNativeWebViewHandle = 0;
        }
        return mNativeWebViewHandle;
    }

    private void syncNativeWebViewBounds() {
        if (mNativeWebViewHandle <= 0) return;
        try {
            int[] loc = new int[2];
            getLocationOnScreen(loc);
            boolean vis = (getVisibility() == VISIBLE) && getWidth() > 0 && getHeight() > 0;
            com.afw.AfwHost.webviewSetBounds(mNativeWebViewHandle, loc[0], loc[1], getWidth(), getHeight(), vis);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        syncNativeWebViewBounds();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        syncNativeWebViewBounds();
    }

    @Override
    public void setVisibility(int visibility) {
        super.setVisibility(visibility);
        syncNativeWebViewBounds();
    }

    public void evaluateJavascript(final String script, final ValueCallback<String> resultCallback) {
        int hnd = ensureNativeWebView();
        if (hnd > 0 && script != null) {
            try {
                final int evalId = com.afw.AfwHost.webviewEvalJs(hnd, script);
                if (evalId > 0) {
                    if (resultCallback != null) {
                        pollNativeJsResult(evalId, resultCallback, 0);
                    }
                    return;
                }
            } catch (Throwable ignored) {}
        }
        if (resultCallback != null) {
            final String evaluated = evalFallbackJs(script);
            postUiAsync(new Runnable() {
                @Override public void run() {
                    resultCallback.onReceiveValue(evaluated);
                }
            });
        }
    }

    private void pollNativeJsResult(final int evalId, final ValueCallback<String> cb, final int attempt) {
        final String[] out = new String[1];
        int rc = -1;
        try {
            rc = com.afw.AfwHost.webviewPollJs(evalId, out);
        } catch (Throwable ignored) {}
        if (rc == 1) {
            final String val = out[0] != null ? out[0] : "null";
            postUiAsync(new Runnable() {
                @Override public void run() { cb.onReceiveValue(val); }
            });
        } else if (rc == 0 && attempt < 200) {
            Looper ml = Looper.getMainLooper();
            if (ml != null) {
                new Handler(ml).postDelayed(new Runnable() {
                    @Override public void run() {
                        pollNativeJsResult(evalId, cb, attempt + 1);
                    }
                }, 15L);
            } else {
                cb.onReceiveValue("null");
            }
        } else {
            postUiAsync(new Runnable() {
                @Override public void run() { cb.onReceiveValue("null"); }
            });
        }
    }

    private static String jsonQuote(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder(s.length() + 2);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else if (c == '\t') sb.append("\\t");
            else sb.append(c);
        }
        sb.append('"');
        return sb.toString();
    }

    private String evalFallbackJs(String script) {
        if (script == null) return "null";
        String s = script.trim();
        while (s.endsWith(";")) s = s.substring(0, s.length() - 1).trim();
        if (s.startsWith("(function(){return ") && s.endsWith("})()")) {
            s = s.substring(19, s.length() - 4).trim();
            while (s.endsWith(";")) s = s.substring(0, s.length() - 1).trim();
        }
        if (s.isEmpty() || "undefined".equals(s) || "null".equals(s)) return "null";
        if ("true".equals(s) || "false".equals(s)) return s;
        if ("document.title".equals(s)) return jsonQuote(mTitle != null ? mTitle : "");
        if ("window.location.href".equals(s) || "location.href".equals(s) || "document.URL".equals(s)) {
            return jsonQuote(mUrl != null ? mUrl : "about:blank");
        }
        if ("document.readyState".equals(s)) return "\"complete\"";
        if ((s.startsWith("'") && s.endsWith("'") && s.length() >= 2)
                || (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2)) {
            return jsonQuote(s.substring(1, s.length() - 1));
        }
        // Numeric literal or simple binary arithmetic (e.g., "2 + 3", "6 * 7")
        try {
            if (s.matches("-?\\d+")) return s;
            if (s.matches("-?\\d+\\.\\d+")) return s;
            for (int i = 1; i < s.length() - 1; i++) {
                char op = s.charAt(i);
                if (op == '+' || op == '-' || op == '*' || op == '/') {
                    String lhs = s.substring(0, i).trim();
                    String rhs = s.substring(i + 1).trim();
                    if (lhs.matches("-?\\d+") && rhs.matches("-?\\d+")) {
                        long a = Long.parseLong(lhs), b = Long.parseLong(rhs);
                        if (op == '+') return Long.toString(a + b);
                        if (op == '-') return Long.toString(a - b);
                        if (op == '*') return Long.toString(a * b);
                        if (op == '/' && b != 0) return Long.toString(a / b);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return "null";
    }

    public String getUrl() {
        if (mNativeWebViewHandle > 0) {
            try {
                String live = com.afw.AfwHost.webviewGetUrl(mNativeWebViewHandle);
                if (live != null && !live.isEmpty()) mUrl = live;
            } catch (Throwable ignored) {}
        }
        return mUrl;
    }
    public String getOriginalUrl() { return mOriginalUrl; }
    public String getTitle() { return mTitle; }
    public int getProgress() { return mProgress; }
    public int getContentHeight() { return mContentHeight; }

    public synchronized boolean canGoBack() { return mHistoryIdx > 0; }
    public synchronized boolean canGoForward() { return mHistoryIdx >= 0 && mHistoryIdx + 1 < mHistory.size(); }
    public synchronized boolean canGoBackOrForward(int steps) {
        int next = mHistoryIdx + steps;
        return next >= 0 && next < mHistory.size();
    }

    public void goBack() {
        if (mNativeWebViewHandle > 0) {
            try { com.afw.AfwHost.webviewGoBack(mNativeWebViewHandle); } catch (Throwable ignored) {}
        }
        String target = null;
        synchronized (this) {
            if (mHistoryIdx > 0) target = mHistory.get(--mHistoryIdx);
        }
        if (target != null && mNativeWebViewHandle <= 0) loadUrlInternal(target, null, false);
    }

    public void goForward() {
        if (mNativeWebViewHandle > 0) {
            try { com.afw.AfwHost.webviewGoForward(mNativeWebViewHandle); } catch (Throwable ignored) {}
        }
        String target = null;
        synchronized (this) {
            if (mHistoryIdx >= 0 && mHistoryIdx + 1 < mHistory.size()) target = mHistory.get(++mHistoryIdx);
        }
        if (target != null && mNativeWebViewHandle <= 0) loadUrlInternal(target, null, false);
    }

    public void goBackOrForward(int steps) {
        String target = null;
        synchronized (this) {
            int next = mHistoryIdx + steps;
            if (next >= 0 && next < mHistory.size()) {
                mHistoryIdx = next;
                target = mHistory.get(mHistoryIdx);
            }
        }
        if (target != null) loadUrlInternal(target, null, false);
    }

    public synchronized void clearHistory() {
        String cur = (mHistoryIdx >= 0 && mHistoryIdx < mHistory.size()) ? mHistory.get(mHistoryIdx) : null;
        mHistory.clear();
        if (cur != null) {
            mHistory.add(cur);
            mHistoryIdx = 0;
        } else {
            mHistoryIdx = -1;
        }
    }

    public void stopLoading() { mLoadSeq.incrementAndGet(); mProgress = 100; }
    public void reload() {
        if (mNativeWebViewHandle > 0) {
            try { com.afw.AfwHost.webviewReload(mNativeWebViewHandle); return; } catch (Throwable ignored) {}
        }
        if (mUrl != null && !mUrl.isEmpty()) loadUrlInternal(mUrl, null, false);
    }
    public void onPause() {}
    public void onResume() {}
    public void pauseTimers() {}
    public void resumeTimers() {}
    public void clearCache(boolean includeDiskFiles) {}
    public void clearFormData() {}
    public void clearSslPreferences() {}
    public void clearMatches() {}
    public void clearView() { synchronized (mLines) { mLines.clear(); } invalidate(); }
    public void destroy() {
        stopLoading();
        if (mNativeWebViewHandle > 0) {
            int h = mNativeWebViewHandle;
            mNativeWebViewHandle = 0;
            try { com.afw.AfwHost.webviewDestroy(h); } catch (Throwable ignored) {}
        }
    }
    public void setInitialScale(int scaleInPercent) {}
    public void setNetworkAvailable(boolean networkUp) {}
    public void addJavascriptInterface(Object obj, String name) {}
    public void removeJavascriptInterface(String name) {}
    public boolean canZoomIn() { return false; }
    public boolean canZoomOut() { return false; }
    public boolean zoomIn() { return false; }
    public boolean zoomOut() { return false; }
    public void zoomBy(float zoomFactor) {}
    public void invokeZoomPicker() {}
    public void flingScroll(int vx, int vy) {}
    public void setFindListener(FindListener listener) { mFindListener = listener; }
    public int findAll(String find) { return 0; }
    public void findAllAsync(String find) {
        if (mFindListener != null) mFindListener.onFindResultReceived(0, 0, true);
    }
    public void findNext(boolean forward) {}
    public HitTestResult getHitTestResult() { return new HitTestResult(); }
    public void setRendererPriorityPolicy(int rendererRequestedPriority, boolean waivedWhenNotVisible) {
        mRendererPriority = rendererRequestedPriority;
        mRendererPriorityWaivedWhenNotVisible = waivedWhenNotVisible;
    }
    public int getRendererRequestedPriority() { return mRendererPriority; }
    public boolean getRendererPriorityWaivedWhenNotVisible() { return mRendererPriorityWaivedWhenNotVisible; }
    @Override
    public void setScrollBarStyle(int style) { super.setScrollBarStyle(style); }
    public void setHorizontalScrollbarOverlay(boolean overlay) {}
    public void setVerticalScrollbarOverlay(boolean overlay) {}
    public boolean overlayHorizontalScrollbar() { return true; }
    public boolean overlayVerticalScrollbar() { return true; }
    public static void setDataDirectorySuffix(String suffix) {}
    public static void startSafeBrowsing(Context context, ValueCallback<Boolean> callback) {
        if (callback != null) callback.onReceiveValue(Boolean.TRUE);
    }
    public static void setSafeBrowsingWhitelist(List<String> hosts, ValueCallback<Boolean> callback) {
        if (callback != null) callback.onReceiveValue(Boolean.TRUE);
    }
    public static Uri getSafeBrowsingPrivacyPolicyUrl() {
        return Uri.parse("https://policies.google.com/privacy");
    }
    public static void disableWebView() {}
    public static String findAddress(String addr) { return null; }
    public static ClassLoader getWebViewClassLoader() { return WebView.class.getClassLoader(); }
    public static android.content.pm.PackageInfo getCurrentWebViewPackage() { return null; }
    public Looper getWebViewLooper() { return Looper.getMainLooper(); }
    public WebBackForwardList saveState(android.os.Bundle outState) { return null; }
    public WebBackForwardList restoreState(android.os.Bundle inState) { return null; }
    public void saveWebArchive(String filename) {}
    public void saveWebArchive(String basename, boolean autoname, ValueCallback<String> callback) {
        if (callback != null) callback.onReceiveValue(null);
    }

    public boolean pageUp(boolean top) {
        mScrollOffset = top ? 0 : Math.max(0, mScrollOffset - Math.max(120, getHeight() - 40));
        invalidate();
        return true;
    }

    public boolean pageDown(boolean bottom) {
        int maxScroll = Math.max(0, mContentHeight - getHeight());
        mScrollOffset = bottom ? maxScroll : Math.min(maxScroll, mScrollOffset + Math.max(120, getHeight() - 40));
        invalidate();
        return true;
    }

    public void loadData(String data, String mimeType, String encoding) {
        loadDataWithBaseURL("about:blank", data, mimeType, encoding, null);
    }

    public void loadDataWithBaseURL(String baseUrl, String data, String mimeType, String encoding, String historyUrl) {
        final String url = (baseUrl != null && !baseUrl.isEmpty()) ? baseUrl : "about:blank";
        final String html = data != null ? data : "";
        final int seq = mLoadSeq.incrementAndGet();
        final int nativeH = ensureNativeWebView();
        if (nativeH > 0) {
            try { com.afw.AfwHost.webviewLoadHtml(nativeH, html); } catch (Throwable ignored) {}
        }
        final ParsedDoc doc = parseHtmlLinear(url, html);
        mOriginalUrl = url;
        mUrl = url;
        mScrollOffset = 0;
        recordHistory(historyUrl != null ? historyUrl : url);
        postUiAsync(new Runnable() {
            @Override
            public void run() {
                if (seq != mLoadSeq.get()) return;
                mProgress = 30;
                mChromeClient.onProgressChanged(WebView.this, 30);
                mClient.onPageStarted(WebView.this, url, null);
                applyParsedDoc(doc);
                mProgress = 100;
                mChromeClient.onProgressChanged(WebView.this, 100);
                mChromeClient.onReceivedTitle(WebView.this, mTitle);
                mClient.onPageFinished(WebView.this, url);
                invalidate();
            }
        });
    }

    public void loadUrl(String url) {
        loadUrl(url, null);
    }

    public void loadUrl(String url, Map<String, String> additionalHttpHeaders) {
        loadUrlInternal(url, additionalHttpHeaders, true);
    }

    public void postUrl(String url, byte[] postData) {
        loadUrlInternal(url, null, true);
    }

    private synchronized void recordHistory(String url) {
        if (url == null || url.isEmpty()) return;
        if (mHistoryIdx >= 0 && mHistoryIdx < mHistory.size() && url.equals(mHistory.get(mHistoryIdx))) return;
        while (mHistory.size() > mHistoryIdx + 1) mHistory.remove(mHistory.size() - 1);
        mHistory.add(url);
        mHistoryIdx = mHistory.size() - 1;
    }

    private void applyParsedDoc(ParsedDoc doc) {
        mTitle = doc.title;
        synchronized (mLines) {
            mLines.clear();
            mLines.addAll(doc.lines);
        }
    }

    private void postUi(Runnable r) {
        Looper ml = Looper.getMainLooper();
        if (ml != null && Thread.currentThread() != ml.getThread()) {
            new Handler(ml).post(r);
        } else {
            r.run();
        }
    }

    /**
     * Always posts to the main Looper queue asynchronously (never re-entrant on the caller's
     * stack) so WebViewClient/WebChromeClient callbacks match real Android Chromium timing
     * and callers finish initializing references before callbacks inspect the WebView.
     */
    private void postUiAsync(Runnable r) {
        Looper ml = Looper.getMainLooper();
        if (ml != null) {
            new Handler(ml).post(r);
        } else {
            r.run();
        }
    }

    private static String decodeDataUrl(String url) {
        int comma = url.indexOf(',');
        if (comma < 0) return "";
        String meta = url.substring(5, comma).toLowerCase(Locale.ROOT);
        String payload = url.substring(comma + 1);
        try {
            if (meta.contains(";base64")) {
                return new String(Base64.getDecoder().decode(payload.replaceAll("\\s+", "")), StandardCharsets.UTF_8);
            }
            return URLDecoder.decode(payload, "UTF-8");
        } catch (Throwable ignored) {
            return payload;
        }
    }

    private void loadUrlInternal(final String url, final Map<String, String> headers, final boolean pushHistory) {
        if (url == null) return;
        final String low = url.trim().toLowerCase(Locale.ROOT);
        if (low.startsWith("javascript:")) {
            int hnd = ensureNativeWebView();
            if (hnd > 0) {
                try { com.afw.AfwHost.webviewEvalJs(hnd, url.trim().substring(11)); } catch (Throwable ignored) {}
            }
            return;
        }
        if (low.startsWith("data:")) {
            loadDataWithBaseURL(url, decodeDataUrl(url), "text/html", "UTF-8", url);
            return;
        }

        final int seq = mLoadSeq.incrementAndGet();
        mOriginalUrl = url;
        mUrl = url;
        mScrollOffset = 0;
        if (pushHistory) recordHistory(url);

        if ("about:blank".equals(low)) {
            int hnd = ensureNativeWebView();
            if (hnd > 0) {
                try { com.afw.AfwHost.webviewNavigate(hnd, "about:blank"); } catch (Throwable ignored) {}
            }
            applyParsedDoc(new ParsedDoc("", Collections.<RenderLine>emptyList()));
            mProgress = 100;
            postUiAsync(new Runnable() {
                @Override public void run() {
                    if (seq != mLoadSeq.get()) return;
                    mClient.onPageStarted(WebView.this, url, null);
                    mClient.onPageFinished(WebView.this, url);
                    invalidate();
                }
            });
            return;
        }

        mProgress = 15;
        postUiAsync(new Runnable() {
            @Override public void run() {
                if (seq != mLoadSeq.get()) return;
                mChromeClient.onProgressChanged(WebView.this, 15);
                mClient.onPageStarted(WebView.this, url, null);
            }
        });

        if (low.startsWith("http://") || low.startsWith("https://")) {
            int nativeH = ensureNativeWebView();
            if (nativeH > 0) {
                try {
                    if (com.afw.AfwHost.webviewNavigate(nativeH, url.trim()) == 0) {
                        syncNativeWebViewBounds();
                        postUiAsync(new Runnable() {
                            @Override public void run() {
                                if (seq != mLoadSeq.get()) return;
                                mProgress = 100;
                                mChromeClient.onProgressChanged(WebView.this, 100);
                                mClient.doUpdateVisitedHistory(WebView.this, url, !pushHistory);
                                mClient.onPageCommitVisible(WebView.this, url);
                                mClient.onPageFinished(WebView.this, url);
                            }
                        });
                        return;
                    }
                } catch (Throwable ignored) {}
            }
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    HttpURLConnection conn = null;
                    try {
                        conn = (HttpURLConnection) new URL(url).openConnection();
                        conn.setInstanceFollowRedirects(true);
                        conn.setConnectTimeout(6000);
                        conn.setReadTimeout(8000);
                        conn.setRequestProperty("User-Agent", mSettings.getUserAgentString());
                        conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*;q=0.8");
                        CookieManager cm = CookieManager.getInstance();
                        if (cm != null && cm.acceptCookie()) {
                            String reqCookies = cm.getCookie(url);
                            if (reqCookies != null && !reqCookies.isEmpty()) {
                                conn.setRequestProperty("Cookie", reqCookies);
                            }
                        }
                        if (headers != null) {
                            for (Map.Entry<String, String> e : headers.entrySet()) {
                                if (e.getKey() != null && e.getValue() != null) {
                                    conn.setRequestProperty(e.getKey(), e.getValue());
                                }
                            }
                        }
                        int code = conn.getResponseCode();
                        if (cm != null && cm.acceptCookie()) {
                            Map<String, List<String>> respHdrs = conn.getHeaderFields();
                            if (respHdrs != null) {
                                for (Map.Entry<String, List<String>> he : respHdrs.entrySet()) {
                                    if ("Set-Cookie".equalsIgnoreCase(he.getKey()) && he.getValue() != null) {
                                        for (String sc : he.getValue()) {
                                            cm.setCookie(url, sc);
                                        }
                                    }
                                }
                            }
                        }
                        InputStream is = (code >= 400) ? conn.getErrorStream() : conn.getInputStream();
                        StringBuilder sb = new StringBuilder();
                        if (is != null) {
                            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                                String line;
                                while ((line = br.readLine()) != null && sb.length() < 131072) {
                                    if (seq != mLoadSeq.get()) return;
                                    sb.append(line).append('\n');
                                }
                            }
                        }
                        if (seq != mLoadSeq.get()) return;
                        final String finalUrl = conn.getURL() != null ? conn.getURL().toString() : url;
                        final ParsedDoc doc = parseHtmlLinear(finalUrl, sb.toString());
                        postUi(new Runnable() {
                            @Override
                            public void run() {
                                if (seq != mLoadSeq.get()) return;
                                mUrl = finalUrl;
                                applyParsedDoc(doc);
                                mProgress = 100;
                                mChromeClient.onProgressChanged(WebView.this, 100);
                                mChromeClient.onReceivedTitle(WebView.this, mTitle);
                                mClient.doUpdateVisitedHistory(WebView.this, finalUrl, !pushHistory);
                                mClient.onPageCommitVisible(WebView.this, finalUrl);
                                mClient.onPageFinished(WebView.this, finalUrl);
                                invalidate();
                            }
                        });
                    } catch (final Throwable t) {
                        if (seq != mLoadSeq.get()) return;
                        final ParsedDoc errDoc = parseHtmlLinear(url,
                            "<h2>Unable to load page</h2><p>" + escapeHtml(url)
                            + "</p><p>" + escapeHtml(String.valueOf(t.getMessage())) + "</p>");
                        postUi(new Runnable() {
                            @Override
                            public void run() {
                                if (seq != mLoadSeq.get()) return;
                                applyParsedDoc(errDoc);
                                mProgress = 100;
                                mChromeClient.onProgressChanged(WebView.this, 100);
                                mClient.onReceivedError(WebView.this, WebViewClient.ERROR_CONNECT,
                                    String.valueOf(t.getMessage()), url);
                                mClient.onPageFinished(WebView.this, url);
                                invalidate();
                            }
                        });
                    } finally {
                        if (conn != null) {
                            try { conn.disconnect(); } catch (Throwable ignored) {}
                        }
                    }
                }
            }, "AFW-WebView");
            t.setDaemon(true);
            t.start();
        } else {
            final ParsedDoc doc = parseHtmlLinear(url, "<p>" + escapeHtml(url) + "</p>");
            postUiAsync(new Runnable() {
                @Override public void run() {
                    if (seq != mLoadSeq.get()) return;
                    applyParsedDoc(doc);
                    mProgress = 100;
                    mChromeClient.onProgressChanged(WebView.this, 100);
                    mClient.onPageFinished(WebView.this, url);
                    invalidate();
                }
            });
        }
    }

    /* ---- Single-pass O(N) HTML Tokenizer & Block Builder (zero ReDoS) ---- */

    private static ParsedDoc parseHtmlLinear(String baseUrl, String html) {
        List<RenderLine> out = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return new ParsedDoc(baseUrl != null ? baseUrl : "", out);
        }

        String title = "";
        int n = html.length();
        boolean inScript = false, inStyle = false, inTitle = false;
        int headingLevel = 0;
        boolean inLi = false;
        String activeHref = null;
        StringBuilder curText = new StringBuilder();
        StringBuilder titleBuf = new StringBuilder();

        int i = 0;
        while (i < n && out.size() < 500) {
            char c = html.charAt(i);
            if (c == '<') {
                // HTML comment <!-- ... -->
                if (html.regionMatches(i, "<!--", 0, 4)) {
                    int end = html.indexOf("-->", i + 4);
                    i = (end >= 0) ? (end + 3) : n;
                    continue;
                }
                int close = findTagClose(html, i + 1);
                if (close < 0) break;
                String rawTag = html.substring(i + 1, close).trim();
                i = close + 1;
                if (rawTag.isEmpty() || rawTag.startsWith("!") || rawTag.startsWith("?")) continue;

                boolean isEnd = rawTag.startsWith("/");
                String tagBody = isEnd ? rawTag.substring(1).trim() : rawTag;
                int sp = 0;
                while (sp < tagBody.length() && !Character.isWhitespace(tagBody.charAt(sp)) && tagBody.charAt(sp) != '/') sp++;
                String tagName = tagBody.substring(0, sp).toLowerCase(Locale.ROOT);

                if (inScript) {
                    if (isEnd && "script".equals(tagName)) inScript = false;
                    continue;
                }
                if (inStyle) {
                    if (isEnd && "style".equals(tagName)) inStyle = false;
                    continue;
                }
                if (inTitle) {
                    if (isEnd && "title".equals(tagName)) {
                        inTitle = false;
                        title = normalizeSpaces(decodeEntities(titleBuf.toString()));
                    }
                    continue;
                }

                if (!isEnd && "script".equals(tagName)) { inScript = true; continue; }
                if (!isEnd && "style".equals(tagName))  { inStyle = true; continue; }
                if (!isEnd && "title".equals(tagName))  { inTitle = true; titleBuf.setLength(0); continue; }

                if ("a".equals(tagName)) {
                    flushLine(out, curText, activeHref, headingLevel, inLi);
                    if (!isEnd) {
                        String href = extractAttr(tagBody, "href");
                        activeHref = resolveUrl(baseUrl, href);
                    } else {
                        activeHref = null;
                    }
                } else if ("h1".equals(tagName) || "h2".equals(tagName) || "h3".equals(tagName)) {
                    flushLine(out, curText, activeHref, headingLevel, inLi);
                    headingLevel = isEnd ? 0 : (tagName.charAt(1) - '0');
                } else if ("li".equals(tagName)) {
                    flushLine(out, curText, activeHref, headingLevel, inLi);
                    inLi = !isEnd;
                } else if ("p".equals(tagName) || "div".equals(tagName) || "br".equals(tagName)
                        || "tr".equals(tagName) || "section".equals(tagName) || "article".equals(tagName)
                        || "blockquote".equals(tagName) || "pre".equals(tagName) || "hr".equals(tagName)) {
                    flushLine(out, curText, activeHref, headingLevel, inLi);
                }
            } else {
                int nextLt = html.indexOf('<', i);
                int end = (nextLt >= 0) ? nextLt : n;
                if (!inScript && !inStyle) {
                    if (inTitle) titleBuf.append(html, i, end);
                    else curText.append(html, i, end);
                }
                i = end;
            }
        }
        flushLine(out, curText, activeHref, headingLevel, inLi);

        String finalTitle = !title.isEmpty() ? title : (baseUrl != null ? baseUrl : "");
        if (!title.isEmpty()) {
            out.add(0, new RenderLine(title, null, 18f, true, 0xFF0F172A));
        }
        return new ParsedDoc(finalTitle, out);
    }

    private static int findTagClose(String html, int from) {
        char quote = 0;
        for (int i = from; i < html.length(); i++) {
            char c = html.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else {
                if (c == '"' || c == '\'') quote = c;
                else if (c == '>') return i;
            }
        }
        return -1;
    }

    private static String extractAttr(String tagBody, String attrName) {
        String low = tagBody.toLowerCase(Locale.ROOT);
        int idx = low.indexOf(attrName);
        while (idx > 0) {
            char before = low.charAt(idx - 1);
            int p = idx + attrName.length();
            if (Character.isWhitespace(before)) {
                while (p < tagBody.length() && Character.isWhitespace(tagBody.charAt(p))) p++;
                if (p < tagBody.length() && tagBody.charAt(p) == '=') {
                    p++;
                    while (p < tagBody.length() && Character.isWhitespace(tagBody.charAt(p))) p++;
                    if (p >= tagBody.length()) return null;
                    char q = tagBody.charAt(p);
                    if (q == '"' || q == '\'') {
                        int end = tagBody.indexOf(q, p + 1);
                        return end > p ? tagBody.substring(p + 1, end).trim() : null;
                    }
                    int end = p;
                    while (end < tagBody.length() && !Character.isWhitespace(tagBody.charAt(end)) && tagBody.charAt(end) != '/') end++;
                    return tagBody.substring(p, end).trim();
                }
            }
            idx = low.indexOf(attrName, idx + attrName.length());
        }
        return null;
    }

    private static void flushLine(List<RenderLine> out, StringBuilder buf, String href, int headingLevel, boolean inLi) {
        if (buf.length() == 0) return;
        String text = normalizeSpaces(decodeEntities(buf.toString()));
        buf.setLength(0);
        if (text.isEmpty() || out.size() >= 500) return;
        if (href != null) {
            out.add(new RenderLine(text, href, 14f, false, 0xFF1D4ED8));
        } else if (headingLevel == 1) {
            out.add(new RenderLine(text, null, 20f, true, 0xFF0F172A));
        } else if (headingLevel == 2) {
            out.add(new RenderLine(text, null, 17f, true, 0xFF1E293B));
        } else if (headingLevel == 3) {
            out.add(new RenderLine(text, null, 15f, true, 0xFF334155));
        } else if (inLi) {
            out.add(new RenderLine("• " + text, null, 14f, false, 0xFF1F2937));
        } else {
            out.add(new RenderLine(text, null, 14f, false, 0xFF1F2937));
        }
    }

    private static String normalizeSpaces(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        boolean prevSpace = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                if (!prevSpace) { sb.append(' '); prevSpace = true; }
            } else {
                sb.append(c);
                prevSpace = false;
            }
        }
        int len = sb.length();
        if (len > 0 && sb.charAt(len - 1) == ' ') sb.setLength(len - 1);
        return sb.toString();
    }

    private static String resolveUrl(String baseUrl, String href) {
        if (href == null || href.isEmpty()) return null;
        String low = href.trim().toLowerCase(Locale.ROOT);
        if (low.startsWith("#") || low.startsWith("javascript:")) return null;
        try {
            if (baseUrl != null) {
                String blow = baseUrl.toLowerCase(Locale.ROOT);
                if (blow.startsWith("http://") || blow.startsWith("https://")) {
                    return new URL(new URL(baseUrl), href).toString();
                }
            }
            return href;
        } catch (Throwable ignored) {
            return href;
        }
    }

    private static String decodeEntities(String s) {
        if (s == null || s.indexOf('&') < 0) return s != null ? s : "";
        return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&apos;", "'");
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static WebResourceRequest makeNavRequest(final String targetUrl) {
        final Uri uri = Uri.parse(targetUrl);
        return new WebResourceRequest() {
            @Override public Uri getUrl() { return uri; }
            @Override public boolean isForMainFrame() { return true; }
            @Override public boolean isRedirect() { return false; }
            @Override public boolean hasGesture() { return true; }
            @Override public String getMethod() { return "GET"; }
            @Override public Map<String, String> getRequestHeaders() { return Collections.emptyMap(); }
        };
    }

    @Override
    public boolean dispatchMouseWheel(int x, int y, int dy) {
        int maxScroll = Math.max(0, mContentHeight - getHeight());
        mScrollOffset = Math.max(0, Math.min(maxScroll, mScrollOffset - dy * 48));
        invalidate();
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            mDownX = ev.getX();
            mDownY = ev.getY();
            mLastTouchY = mDownY;
            mDragged = false;
            return true;
        } else if (act == MotionEvent.ACTION_MOVE) {
            float dy = ev.getY() - mLastTouchY;
            if (Math.abs(ev.getY() - mDownY) > 8f) mDragged = true;
            mLastTouchY = ev.getY();
            int maxScroll = Math.max(0, mContentHeight - getHeight());
            mScrollOffset = Math.max(0, Math.min(maxScroll, mScrollOffset - (int) dy));
            invalidate();
            return true;
        } else if (act == MotionEvent.ACTION_UP && !mDragged) {
            float tapY = ev.getY() + mScrollOffset;
            String clickedHref = null;
            synchronized (mLines) {
                for (RenderLine rl : mLines) {
                    if (rl.href != null && rl.bottomY > rl.topY && tapY >= rl.topY && tapY <= rl.bottomY) {
                        clickedHref = rl.href;
                        break;
                    }
                }
            }
            if (clickedHref != null) {
                if (!mClient.shouldOverrideUrlLoading(this, makeNavRequest(clickedHref))) {
                    loadUrl(clickedHref);
                }
            }
            return true;
        }
        return super.onTouchEvent(ev);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        canvas.drawRect(0, 0, w, h, mBgPaint);

        if (mProgress > 0 && mProgress < 100) {
            float barW = (w * mProgress) / 100f;
            canvas.drawRect(0, 0, barW, 3f, mBarPaint);
        }

        int pad = 12;
        int availW = Math.max(60, w - pad * 2);
        float y = 16f;
        List<RenderLine> snapshot;
        synchronized (mLines) {
            snapshot = new ArrayList<>(mLines);
        }

        for (RenderLine rl : snapshot) {
            mTextPaint.setTextSize(rl.fontSize);
            mTextPaint.setColor(rl.color);
            mTextPaint.setTypeface(rl.bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            float lineH = rl.fontSize + 7f;
            int maxChars = Math.max(12, (int) (availW / Math.max(5.5f, rl.fontSize * 0.56f)));
            rl.topY = y;

            String rem = rl.text;
            while (rem.length() > 0) {
                String chunk;
                if (rem.length() <= maxChars) {
                    chunk = rem;
                    rem = "";
                } else {
                    int cut = rem.lastIndexOf(' ', maxChars);
                    if (cut <= 0) cut = maxChars;
                    chunk = rem.substring(0, cut).trim();
                    rem = rem.substring(cut).trim();
                }
                float drawY = y + rl.fontSize - mScrollOffset;
                if (drawY >= -lineH && drawY <= h + lineH) {
                    canvas.drawText(chunk, pad, drawY, mTextPaint);
                    if (rl.href != null) {
                        float lw = Math.min(availW, chunk.length() * rl.fontSize * 0.55f);
                        canvas.drawLine(pad, drawY + 2f, pad + lw, drawY + 2f, mLinkLinePaint);
                    }
                }
                y += lineH;
            }
            rl.bottomY = y;
            y += rl.bold ? 6f : 4f;
        }
        mContentHeight = (int) y + 24;
    }
}
