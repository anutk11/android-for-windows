package android.webkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Lightweight Android WebView rendering HTML/plain text onto Canvas with HTTP fetch support.
 */
public class WebView extends View {
    private final WebSettings mSettings = new WebSettings();
    private WebViewClient mClient = new WebViewClient();
    private String mUrl = "";
    private String mRenderedText = "";
    private final Paint mBgPaint = new Paint();
    private final Paint mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public WebView(Context context) { this(context, null); }
    public WebView(Context context, android.util.AttributeSet attrs) {
        super(context, attrs);
        mBgPaint.setStyle(Paint.Style.FILL);
        mBgPaint.setColor(0xFFFFFFFF);
        mTextPaint.setColor(0xFF111827);
        mTextPaint.setTextSize(14f);
    }

    public WebSettings getSettings() { return mSettings; }
    public void setWebViewClient(WebViewClient client) { mClient = client != null ? client : new WebViewClient(); }
    public void setWebChromeClient(WebChromeClient client) {}
    public void evaluateJavascript(String script, android.webkit.ValueCallback<String> resultCallback) {
        if (resultCallback != null) resultCallback.onReceiveValue("null");
    }
    public String getUrl() { return mUrl; }
    public boolean canGoBack() { return false; }
    public void goBack() {}
    public void reload() { if (!mUrl.isEmpty()) loadUrl(mUrl); }
    public void destroy() {}
    public void addJavascriptInterface(Object obj, String name) {}

    private static String stripHtml(String html) {
        if (html == null) return "";
        String s = html.replaceAll("(?is)<script.*?</script>", " ")
                       .replaceAll("(?is)<style.*?</style>", " ")
                       .replaceAll("(?i)<br\\s*/?>", "\n")
                       .replaceAll("(?i)</p>|</div>|</li>|</h[1-6]>", "\n")
                       .replaceAll("<[^>]+>", " ")
                       .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                       .replace("&nbsp;", " ").replace("&quot;", "\"");
        return s.trim();
    }

    public void loadData(String data, String mimeType, String encoding) {
        mUrl = "about:blank";
        mRenderedText = stripHtml(data);
        mClient.onPageStarted(this, mUrl, null);
        mClient.onPageFinished(this, mUrl);
        invalidate();
    }

    public void loadDataWithBaseURL(String baseUrl, String data, String mimeType, String encoding, String historyUrl) {
        mUrl = baseUrl != null ? baseUrl : "about:blank";
        mRenderedText = stripHtml(data);
        mClient.onPageStarted(this, mUrl, null);
        mClient.onPageFinished(this, mUrl);
        invalidate();
    }

    public void loadUrl(final String url) {
        if (url == null) return;
        mUrl = url;
        mClient.onPageStarted(this, url, null);
        if (url.startsWith("http://") || url.startsWith("https://")) {
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                        conn.setConnectTimeout(4000);
                        conn.setReadTimeout(4000);
                        StringBuilder sb = new StringBuilder();
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                            String line;
                            while ((line = br.readLine()) != null && sb.length() < 32768) sb.append(line).append('\n');
                        }
                        mRenderedText = stripHtml(sb.toString());
                        mClient.onPageFinished(WebView.this, url);
                        invalidate();
                    } catch (Throwable t) {
                        mRenderedText = "WebView (" + url + "): " + t.getMessage();
                        mClient.onReceivedError(WebView.this, -1, String.valueOf(t.getMessage()), url);
                    }
                }
            }, "AFW-WebView").start();
        } else {
            mRenderedText = url;
            mClient.onPageFinished(this, url);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        canvas.drawRect(0, 0, w, h, mBgPaint);
        String[] lines = mRenderedText.split("\n");
        float y = 20f;
        for (String ln : lines) {
            String trimmed = ln.trim();
            if (trimmed.isEmpty()) continue;
            canvas.drawText(trimmed, 10f, y, mTextPaint);
            y += 20f;
            if (y > h - 6) break;
        }
    }
}
