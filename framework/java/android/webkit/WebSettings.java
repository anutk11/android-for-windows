package android.webkit;

import android.content.Context;

public class WebSettings {
    public static final int LOAD_DEFAULT = -1;
    public static final int LOAD_CACHE_ELSE_NETWORK = 1;
    public static final int LOAD_NO_CACHE = 2;
    public static final int LOAD_CACHE_ONLY = 3;

    public static final int MIXED_CONTENT_ALWAYS_ALLOW = 0;
    public static final int MIXED_CONTENT_NEVER_ALLOW = 1;
    public static final int MIXED_CONTENT_COMPATIBILITY_MODE = 2;

    public static final int FORCE_DARK_OFF = 0;
    public static final int FORCE_DARK_AUTO = 1;
    public static final int FORCE_DARK_ON = 2;

    public enum LayoutAlgorithm {
        NORMAL, SINGLE_COLUMN, NARROW_COLUMNS, TEXT_AUTOSIZING
    }

    public static final String DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 14; AFW) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36";

    private boolean mJsEnabled = true;
    private boolean mDomStorage = true;
    private boolean mDatabase = true;
    private boolean mAllowFileAccess = true;
    private boolean mAllowContentAccess = true;
    private boolean mSupportZoom = true;
    private boolean mBuiltInZoom = false;
    private boolean mDisplayZoom = false;
    private boolean mWideViewPort = true;
    private boolean mLoadWithOverview = true;
    private boolean mLoadsImages = true;
    private boolean mBlockNetworkImage = false;
    private boolean mBlockNetworkLoads = false;
    private boolean mGeolocation = false;
    private boolean mMultipleWindows = false;
    private boolean mAutoOpenWindows = false;
    private boolean mMediaRequiresGesture = true;
    private boolean mSafeBrowsing = true;
    private int mCacheMode = LOAD_DEFAULT;
    private int mMixedContent = MIXED_CONTENT_COMPATIBILITY_MODE;
    private int mTextZoom = 100;
    private int mDefaultFontSize = 16;
    private int mMinimumFontSize = 8;
    private String mUserAgent = DEFAULT_UA;
    private LayoutAlgorithm mLayoutAlgorithm = LayoutAlgorithm.TEXT_AUTOSIZING;

    public static String getDefaultUserAgent(Context context) { return DEFAULT_UA; }

    public void setJavaScriptEnabled(boolean flag) { mJsEnabled = flag; }
    public boolean getJavaScriptEnabled() { return mJsEnabled; }
    public void setDomStorageEnabled(boolean flag) { mDomStorage = flag; }
    public boolean getDomStorageEnabled() { return mDomStorage; }
    public void setDatabaseEnabled(boolean flag) { mDatabase = flag; }
    public boolean getDatabaseEnabled() { return mDatabase; }
    public void setAllowFileAccess(boolean allow) { mAllowFileAccess = allow; }
    public boolean getAllowFileAccess() { return mAllowFileAccess; }
    public void setAllowContentAccess(boolean allow) { mAllowContentAccess = allow; }
    public boolean getAllowContentAccess() { return mAllowContentAccess; }
    public void setAllowFileAccessFromFileURLs(boolean flag) { mAllowFileFromFileUrls = flag; }
    public void setAllowUniversalAccessFromFileURLs(boolean flag) { mAllowUniversalFromFileUrls = flag; }
    public void setSupportZoom(boolean support) { mSupportZoom = support; }
    public boolean supportZoom() { return mSupportZoom; }
    public void setBuiltInZoomControls(boolean enabled) { mBuiltInZoom = enabled; }
    public boolean getBuiltInZoomControls() { return mBuiltInZoom; }
    public void setDisplayZoomControls(boolean enabled) { mDisplayZoom = enabled; }
    public boolean getDisplayZoomControls() { return mDisplayZoom; }
    public void setLoadWithOverviewMode(boolean overview) { mLoadWithOverview = overview; }
    public boolean getLoadWithOverviewMode() { return mLoadWithOverview; }
    public void setUseWideViewPort(boolean use) { mWideViewPort = use; }
    public boolean getUseWideViewPort() { return mWideViewPort; }
    public void setLoadsImagesAutomatically(boolean flag) { mLoadsImages = flag; }
    public boolean getLoadsImagesAutomatically() { return mLoadsImages; }
    public void setBlockNetworkImage(boolean flag) { mBlockNetworkImage = flag; }
    public boolean getBlockNetworkImage() { return mBlockNetworkImage; }
    public void setBlockNetworkLoads(boolean flag) { mBlockNetworkLoads = flag; }
    public boolean getBlockNetworkLoads() { return mBlockNetworkLoads; }
    public void setGeolocationEnabled(boolean flag) { mGeolocation = flag; }
    public void setSupportMultipleWindows(boolean support) { mMultipleWindows = support; }
    public boolean supportMultipleWindows() { return mMultipleWindows; }
    public void setJavaScriptCanOpenWindowsAutomatically(boolean flag) { mAutoOpenWindows = flag; }
    public boolean getJavaScriptCanOpenWindowsAutomatically() { return mAutoOpenWindows; }
    public void setMediaPlaybackRequiresUserGesture(boolean require) { mMediaRequiresGesture = require; }
    public boolean getMediaPlaybackRequiresUserGesture() { return mMediaRequiresGesture; }
    public void setSafeBrowsingEnabled(boolean enabled) { mSafeBrowsing = enabled; }
    public boolean getSafeBrowsingEnabled() { return mSafeBrowsing; }
    public void setCacheMode(int mode) { mCacheMode = mode; }
    public int getCacheMode() { return mCacheMode; }
    public void setMixedContentMode(int mode) { mMixedContent = mode; }
    public int getMixedContentMode() { return mMixedContent; }
    public void setTextZoom(int textZoom) { mTextZoom = textZoom > 0 ? textZoom : 100; }
    public int getTextZoom() { return mTextZoom; }
    public void setDefaultFontSize(int size) { mDefaultFontSize = size; }
    public int getDefaultFontSize() { return mDefaultFontSize; }
    public void setMinimumFontSize(int size) { mMinimumFontSize = size; }
    public int getMinimumFontSize() { return mMinimumFontSize; }
    public void setDefaultTextEncodingName(String encoding) {}
    public String getDefaultTextEncodingName() { return "UTF-8"; }
    public void setLayoutAlgorithm(LayoutAlgorithm l) { if (l != null) mLayoutAlgorithm = l; }
    public LayoutAlgorithm getLayoutAlgorithm() { return mLayoutAlgorithm; }
    public enum RenderPriority { NORMAL, HIGH, LOW }
    @Deprecated public enum ZoomDensity { FAR, MEDIUM, CLOSE }
    @Deprecated public enum PluginState { ON, ON_DEMAND, OFF }
    @Deprecated public enum TextSize { SMALLEST, SMALLER, NORMAL, LARGER, LARGEST }

    private int mForceDark = FORCE_DARK_AUTO;
    private boolean mAlgorithmicDarkening = false;
    private boolean mOffscreenPreRaster = false;
    private int mDisabledActionModeMenuItems = 0;
    private String mStandardFontFamily = "sans-serif";
    private String mFixedFontFamily = "monospace";
    private String mSansSerifFontFamily = "sans-serif";
    private String mSerifFontFamily = "serif";
    private String mCursiveFontFamily = "cursive";
    private String mFantasyFontFamily = "fantasy";
    private int mDefaultFixedFontSize = 13;
    private int mMinimumLogicalFontSize = 8;
    private boolean mAllowFileFromFileUrls = false;
    private boolean mAllowUniversalFromFileUrls = false;
    private boolean mSavePassword = false;
    private boolean mSmoothTransition = false;
    private boolean mLightTouch = false;
    private String mDatabasePath = "";
    private ZoomDensity mDefaultZoom = ZoomDensity.MEDIUM;
    private PluginState mPluginState = PluginState.OFF;
    private TextSize mTextSize = TextSize.NORMAL;

    public boolean getAllowFileAccessFromFileURLs() { return mAllowFileFromFileUrls; }
    public boolean getAllowUniversalAccessFromFileURLs() { return mAllowUniversalFromFileUrls; }
    public void setSaveFormData(boolean save) {}
    public boolean getSaveFormData() { return false; }
    @Deprecated public void setSavePassword(boolean save) { mSavePassword = save; }
    @Deprecated public boolean getSavePassword() { return mSavePassword; }
    public void setNeedInitialFocus(boolean flag) {}
    public void setForceDark(int forceDark) { mForceDark = forceDark; }
    public int getForceDark() { return mForceDark; }
    public void setAlgorithmicDarkeningAllowed(boolean allow) { mAlgorithmicDarkening = allow; }
    public boolean isAlgorithmicDarkeningAllowed() { return mAlgorithmicDarkening; }
    public void setOffscreenPreRaster(boolean enabled) { mOffscreenPreRaster = enabled; }
    public boolean getOffscreenPreRaster() { return mOffscreenPreRaster; }
    public void setDisabledActionModeMenuItems(int menuItems) { mDisabledActionModeMenuItems = menuItems; }
    public int getDisabledActionModeMenuItems() { return mDisabledActionModeMenuItems; }
    public void setStandardFontFamily(String font) { if (font != null) mStandardFontFamily = font; }
    public String getStandardFontFamily() { return mStandardFontFamily; }
    public void setFixedFontFamily(String font) { if (font != null) mFixedFontFamily = font; }
    public String getFixedFontFamily() { return mFixedFontFamily; }
    public void setSansSerifFontFamily(String font) { if (font != null) mSansSerifFontFamily = font; }
    public String getSansSerifFontFamily() { return mSansSerifFontFamily; }
    public void setSerifFontFamily(String font) { if (font != null) mSerifFontFamily = font; }
    public String getSerifFontFamily() { return mSerifFontFamily; }
    public void setCursiveFontFamily(String font) { if (font != null) mCursiveFontFamily = font; }
    public String getCursiveFontFamily() { return mCursiveFontFamily; }
    public void setFantasyFontFamily(String font) { if (font != null) mFantasyFontFamily = font; }
    public String getFantasyFontFamily() { return mFantasyFontFamily; }
    public void setDefaultFixedFontSize(int size) { mDefaultFixedFontSize = size; }
    public int getDefaultFixedFontSize() { return mDefaultFixedFontSize; }
    public void setMinimumLogicalFontSize(int size) { mMinimumLogicalFontSize = size; }
    public int getMinimumLogicalFontSize() { return mMinimumLogicalFontSize; }
    @Deprecated public void setDatabasePath(String databasePath) { mDatabasePath = databasePath != null ? databasePath : ""; }
    @Deprecated public String getDatabasePath() { return mDatabasePath; }
    @Deprecated public void setGeolocationDatabasePath(String databasePath) {}
    @Deprecated public void setDefaultZoom(ZoomDensity zoom) { if (zoom != null) mDefaultZoom = zoom; }
    @Deprecated public ZoomDensity getDefaultZoom() { return mDefaultZoom; }
    @Deprecated public void setPluginState(PluginState state) { if (state != null) mPluginState = state; }
    @Deprecated public PluginState getPluginState() { return mPluginState; }
    @Deprecated public void setTextSize(TextSize t) { if (t != null) mTextSize = t; }
    @Deprecated public TextSize getTextSize() { return mTextSize; }
    @Deprecated public void setEnableSmoothTransition(boolean enable) { mSmoothTransition = enable; }
    @Deprecated public boolean enableSmoothTransition() { return mSmoothTransition; }
    @Deprecated public void setLightTouchEnabled(boolean enabled) { mLightTouch = enabled; }
    @Deprecated public boolean getLightTouchEnabled() { return mLightTouch; }
    @Deprecated public void setRenderPriority(RenderPriority priority) {}
    public void setUserAgentString(String ua) { mUserAgent = (ua != null && !ua.isEmpty()) ? ua : DEFAULT_UA; }
    public String getUserAgentString() { return mUserAgent; }
}
