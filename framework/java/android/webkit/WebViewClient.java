package android.webkit;

import android.graphics.Bitmap;
import android.net.http.SslError;

public class WebViewClient {
    public static final int ERROR_UNKNOWN = -1;
    public static final int ERROR_HOST_LOOKUP = -2;
    public static final int ERROR_CONNECT = -6;
    public static final int ERROR_TIMEOUT = -8;

    public boolean shouldOverrideUrlLoading(WebView view, String url) { return false; }
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        return request != null && request.getUrl() != null && shouldOverrideUrlLoading(view, request.getUrl().toString());
    }
    public void onPageStarted(WebView view, String url, Bitmap favicon) {}
    public void onPageFinished(WebView view, String url) {}
    public void onPageCommitVisible(WebView view, String url) {}
    public void onLoadResource(WebView view, String url) {}
    public WebResourceResponse shouldInterceptRequest(WebView view, String url) { return null; }
    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        return (request != null && request.getUrl() != null) ? shouldInterceptRequest(view, request.getUrl().toString()) : null;
    }
    public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {}
    public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {}
    public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse errorResponse) {}
    public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
        if (handler != null) handler.cancel();
    }
    public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {}
    public void onScaleChanged(WebView view, float oldScale, float newScale) {}
}
