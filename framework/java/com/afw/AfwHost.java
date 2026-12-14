package com.afw;

/**
 * Native bridge to Android-for-Windows Win32 host (src/win_host.c via afw_apk_launcher).
 * All native methods are bound via JNI RegisterNatives before AfwLauncher.launch() runs.
 */
public final class AfwHost {
    public static final int EV_NONE       = 0;
    public static final int EV_TOUCH_DOWN = 1;
    public static final int EV_TOUCH_MOVE = 2;
    public static final int EV_TOUCH_UP   = 3;
    public static final int EV_KEY_DOWN   = 4;
    public static final int EV_KEY_UP     = 5;
    public static final int EV_CHAR       = 6;
    public static final int EV_RESIZE     = 7;
    public static final int EV_QUIT       = 8;
    public static final int EV_SCROLL     = 9;

    private AfwHost() {}

    public static native int windowCreate(String title, int width, int height);
    public static native int present(int[] argbPixels, int width, int height);
    public static native int pollEvent(int[] out4);
    public static native int getWidth();
    public static native int getHeight();
    public static native int audioOpen(int sampleRate, int channels, int bits);
    public static native int audioWrite(int handle, byte[] pcm, int offset, int length);
    public static native int audioClose(int handle);
    public static native int audioRecOpen(int sampleRate, int channels, int bits);
    public static native int audioRecRead(int handle, byte[] pcmOut, int offset, int length);
    public static native int audioRecClose(int handle);
    public static native void sleepMs(int ms);
    /** 0: high-resolution wait, 1: standard waitable timer fallback, negative: error. */
    public static native int waitNanos(long ns);
    public static native int waitEvents(long timeoutMs);
    public static native int finishScreenshot();
    public static native int wakeEvents();
    public static native long processCpuNanos();
    public static native int getFrames();
    public static native long getAudioBytes();
    public static native int getMetrics(long[] out6);
    public static native int[] decodeImage(byte[] encodedBytes, int[] outWH);
    public static native short[] decodeMedia(String filePath, int[] outRateChannels);
    public static native int mediaOpen(String filePath, int[] outMeta4);
    public static native int mediaRead(int handle, short[] pcmOut, int offset, int maxSamples);
    public static native int mediaSeek(int handle, long posMs);
    public static native int mediaClose(int handle);
    public static native int drawTextTtf(int[] fb, int fbW, int fbH,
                                         int cl, int ct, int cr, int cb,
                                         String text, float x, float baselineY,
                                         float pxSize, int argb, boolean bold);
    public static native float measureTextTtf(String text, float pxSize, boolean bold);
    public static native String getUserDir(String kind);
    public static native int clipboardSet(String text);
    public static native String clipboardGet();
    public static native String pickFile(String mimeFilter);
    public static native int getLocation(double[] out6);
    public static native int openUrl(String url);
    public static native int verifyUser(String title, String subtitle);
    public static native int notifyShow(int id, String title, String text);
    public static native int notifyCancel(int id);
    public static native int webviewCreate(int x, int y, int width, int height);
    public static native int webviewNavigate(int handle, String url);
    public static native int webviewLoadHtml(int handle, String html);
    public static native int webviewEvalJs(int handle, String script);
    public static native int webviewPollJs(int evalId, String[] out1);
    public static native String webviewGetUrl(int handle);
    public static native String webviewGetUserDataDir();
    public static native int webviewSetBounds(int handle, int x, int y, int width, int height, boolean visible);
    public static native int webviewGoBack(int handle);
    public static native int webviewGoForward(int handle);
    public static native int webviewReload(int handle);
    public static native int webviewDestroy(int handle);

    /* V2 Phase 4: Modular 2D Graphics & Typography Backend (Direct2D+DirectWrite / Software) */
    public static native int gfxInit(int width, int height);
    public static native int gfxResize(int width, int height);
    public static native String gfxGetBackendName();
    public static native int gfxRegisterFont(String alias, byte[] fontBytes);
    public static native int gfxUploadTexture(int texId, int generation, int width, int height, int[] argbPixels);
    public static native void gfxDestroyTexture(int texId);
    public static native float gfxMeasureText(String text, String family, float pxSize,
                                              int weight, boolean italic, float[] outMetrics4);
    public static native int gfxSubmitFrame(int[] ops, int nops, float[] floats, int nfloats,
                                            String[] strings, int nstrings, int width, int height);
}
