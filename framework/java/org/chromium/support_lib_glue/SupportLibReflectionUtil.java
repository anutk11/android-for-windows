package org.chromium.support_lib_glue;

import android.webkit.WebSettings;
import android.webkit.WebView;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java androidx.webkit boundary InvocationHandler bridge.
 * Allows APKs using androidx.webkit (WebSettingsCompat, WebViewCompat, WebViewFeature)
 * to delegate cleanly to AFW's WebView/WebSettings without throwing UnsupportedOperationException.
 */
public final class SupportLibReflectionUtil {
    private static final String[] SUPPORTED_FEATURES = new String[] {
        "ALGORITHMIC_DARKENING",
        "FORCE_DARK",
        "FORCE_DARK_BEHAVIOR",
        "SAFE_BROWSING_ENABLE",
        "DISABLED_ACTION_MODE_MENU_ITEMS",
        "OFF_SCREEN_PRERASTER",
        "GET_WEB_VIEW_CLIENT",
        "GET_WEB_CHROME_CLIENT",
        "GET_WEB_VIEW_RENDERER",
        "WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE",
        "REQUESTED_WITH_HEADER_ALLOW_LIST",
        "ENTERPRISE_AUTHENTICATION_APP_LINK_POLICY",
        "USER_AGENT_METADATA",
        "MULTI_PROFILE",
        "WEB_MESSAGE_LISTENER",
        "DOCUMENT_START_SCRIPT:1",
        "PROXY_OVERRIDE:3",
        "PROXY_OVERRIDE_REVERSE_BYPASS",
        "GET_VARIATIONS_HEADER",
        "MUTE_AUDIO"
    };

    private static final InvocationHandler NOOP_HANDLER = new InvocationHandler() {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            return defaultReturn(proxy, method, args);
        }
    };

    private SupportLibReflectionUtil() {}

    public static InvocationHandler createWebViewProviderFactory() {
        return new FactoryHandler();
    }

    private static Object defaultReturn(Object proxy, Method method, Object[] args) {
        String name = method.getName();
        if ("toString".equals(name) && (args == null || args.length == 0)) {
            return "AfwWebViewSupportProxy";
        }
        if ("hashCode".equals(name) && (args == null || args.length == 0)) {
            return System.identityHashCode(proxy);
        }
        if ("equals".equals(name) && args != null && args.length == 1) {
            return proxy == args[0];
        }
        Class<?> rt = method.getReturnType();
        if (rt == void.class || rt == Void.class) return null;
        if (rt == boolean.class || rt == Boolean.class) return Boolean.FALSE;
        if (rt == int.class || rt == Integer.class) return 0;
        if (rt == long.class || rt == Long.class) return 0L;
        if (rt == float.class || rt == Float.class) return 0f;
        if (rt == double.class || rt == Double.class) return 0d;
        if (rt == short.class || rt == Short.class) return (short) 0;
        if (rt == byte.class || rt == Byte.class) return (byte) 0;
        if (rt == char.class || rt == Character.class) return '\0';
        if (rt == String.class) return "";
        if (rt == String[].class) return new String[0];
        if (rt == Set.class) return Collections.emptySet();
        if (rt == List.class) return Collections.emptyList();
        if (rt == Map.class) return Collections.emptyMap();
        if (rt == InvocationHandler.class) return NOOP_HANDLER;
        return null;
    }

    private static final class FactoryHandler implements InvocationHandler {
        private final InvocationHandler mConverter = new ConverterHandler();

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            if ("getSupportedFeatures".equals(name)) {
                return SUPPORTED_FEATURES.clone();
            }
            if ("getWebkitToCompatConverter".equals(name)) {
                return mConverter;
            }
            if ("createWebView".equals(name) && args != null && args.length == 1 && args[0] instanceof WebView) {
                return new WebViewProviderHandler((WebView) args[0]);
            }
            return defaultReturn(proxy, method, args);
        }
    }

    private static final class ConverterHandler implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            if ("convertSettings".equals(name) && args != null && args.length == 1 && args[0] instanceof WebSettings) {
                return new SettingsHandler((WebSettings) args[0]);
            }
            return defaultReturn(proxy, method, args);
        }
    }

    private static final class WebViewProviderHandler implements InvocationHandler {
        private final WebView mWebView;

        WebViewProviderHandler(WebView webView) {
            mWebView = webView;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            if ("getWebViewClient".equals(name)) return mWebView.getWebViewClient();
            if ("getWebChromeClient".equals(name)) return mWebView.getWebChromeClient();
            return defaultReturn(proxy, method, args);
        }
    }

    private static final class SettingsHandler implements InvocationHandler {
        private final WebSettings mSettings;
        private int mForceDarkBehavior = 2; // PREFER_MEDIA_QUERY_OVER_FORCE_DARK
        private Set<String> mRequestedWithAllowList = Collections.emptySet();
        private boolean mEnterpriseAuth = true;

        SettingsHandler(WebSettings settings) {
            mSettings = settings;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            if ("setAlgorithmicDarkeningAllowed".equals(name) && args != null && args.length == 1) {
                mSettings.setAlgorithmicDarkeningAllowed(Boolean.TRUE.equals(args[0]));
                return null;
            }
            if ("isAlgorithmicDarkeningAllowed".equals(name)) {
                return mSettings.isAlgorithmicDarkeningAllowed();
            }
            if ("setForceDark".equals(name) && args != null && args.length == 1 && args[0] instanceof Number) {
                mSettings.setForceDark(((Number) args[0]).intValue());
                return null;
            }
            if ("getForceDark".equals(name)) {
                return mSettings.getForceDark();
            }
            if ("setForceDarkBehavior".equals(name) && args != null && args.length == 1 && args[0] instanceof Number) {
                mForceDarkBehavior = ((Number) args[0]).intValue();
                return null;
            }
            if ("getForceDarkBehavior".equals(name)) {
                return mForceDarkBehavior;
            }
            if ("setOffscreenPreRaster".equals(name) && args != null && args.length == 1) {
                mSettings.setOffscreenPreRaster(Boolean.TRUE.equals(args[0]));
                return null;
            }
            if ("getOffscreenPreRaster".equals(name)) {
                return mSettings.getOffscreenPreRaster();
            }
            if ("setDisabledActionModeMenuItems".equals(name) && args != null && args.length == 1 && args[0] instanceof Number) {
                mSettings.setDisabledActionModeMenuItems(((Number) args[0]).intValue());
                return null;
            }
            if ("getDisabledActionModeMenuItems".equals(name)) {
                return mSettings.getDisabledActionModeMenuItems();
            }
            if ("setSafeBrowsingEnabled".equals(name) && args != null && args.length == 1) {
                mSettings.setSafeBrowsingEnabled(Boolean.TRUE.equals(args[0]));
                return null;
            }
            if ("getSafeBrowsingEnabled".equals(name)) {
                return mSettings.getSafeBrowsingEnabled();
            }
            if ("setRequestedWithHeaderOriginAllowList".equals(name) && args != null && args.length == 1 && args[0] instanceof Set) {
                @SuppressWarnings("unchecked")
                Set<String> s = (Set<String>) args[0];
                mRequestedWithAllowList = new HashSet<>(s);
                return null;
            }
            if ("getRequestedWithHeaderOriginAllowList".equals(name)) {
                return new HashSet<>(mRequestedWithAllowList);
            }
            if ("setEnterpriseAuthenticationAppLinkPolicyEnabled".equals(name) && args != null && args.length == 1) {
                mEnterpriseAuth = Boolean.TRUE.equals(args[0]);
                return null;
            }
            if ("getEnterpriseAuthenticationAppLinkPolicyEnabled".equals(name)) {
                return mEnterpriseAuth;
            }
            return defaultReturn(proxy, method, args);
        }
    }
}
