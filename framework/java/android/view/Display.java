package android.view;

import android.graphics.ColorSpace;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.DisplayMetrics;
import com.afw.AfwHost;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * AOSP API 34-conformant android.view.Display for AFW.
 */
public final class Display {
    public static final int DEFAULT_DISPLAY = 0;
    public static final int INVALID_DISPLAY = -1;
    public static final int STATE_UNKNOWN = 0;
    public static final int STATE_OFF = 1;
    public static final int STATE_ON = 2;
    public static final int STATE_DOZE = 3;
    public static final int STATE_DOZE_SUSPEND = 4;
    public static final int STATE_VR = 5;
    public static final int STATE_ON_SUSPEND = 6;

    public static final int FLAG_SUPPORTS_PROTECTED_BUFFERS = 1 << 0;
    public static final int FLAG_SECURE = 1 << 1;
    public static final int FLAG_PRIVATE = 1 << 2;
    public static final int FLAG_PRESENTATION = 1 << 3;
    public static final int FLAG_ROUND = 1 << 4;

    public static final class Mode implements Parcelable {
        private final int mModeId;
        private final int mWidth;
        private final int mHeight;
        private final float mRefreshRate;

        Mode(int modeId, int width, int height, float refreshRate) {
            mModeId = modeId;
            mWidth = width;
            mHeight = height;
            mRefreshRate = refreshRate;
        }

        public int getModeId() { return mModeId; }
        public int getPhysicalWidth() { return mWidth; }
        public int getPhysicalHeight() { return mHeight; }
        public float getRefreshRate() { return mRefreshRate; }
        public float[] getAlternativeRefreshRates() { return new float[0]; }
        public int[] getSupportedHdrTypes() { return new int[0]; }

        @Override public boolean equals(Object o) {
            if (!(o instanceof Mode)) return false;
            Mode m = (Mode) o;
            return mModeId == m.mModeId && mWidth == m.mWidth && mHeight == m.mHeight
                    && Float.compare(mRefreshRate, m.mRefreshRate) == 0;
        }
        @Override public int hashCode() { return mModeId * 31 + mWidth * 17 + mHeight; }
        @Override public String toString() {
            return "{id=" + mModeId + ", width=" + mWidth + ", height=" + mHeight + ", fps=" + mRefreshRate + "}";
        }
        @Override public int describeContents() { return 0; }
        @Override public void writeToParcel(Parcel out, int flags) {
            if (out != null) {
                out.writeInt(mModeId);
                out.writeInt(mWidth);
                out.writeInt(mHeight);
                out.writeFloat(mRefreshRate);
            }
        }

        public static final Creator<Mode> CREATOR = new Creator<Mode>() {
            @Override public Mode createFromParcel(Parcel in) {
                if (in == null) return new Mode(1, 420, 740, 60f);
                return new Mode(in.readInt(), in.readInt(), in.readInt(), in.readFloat());
            }
            @Override public Mode[] newArray(int size) { return new Mode[size]; }
        };
    }

    public static final class HdrCapabilities implements Parcelable {
        public static final float INVALID_LUMINANCE = -1.0f;
        public static final int HDR_TYPE_DOLBY_VISION = 1;
        public static final int HDR_TYPE_HDR10 = 2;
        public static final int HDR_TYPE_HLG = 3;
        public static final int HDR_TYPE_HDR10_PLUS = 4;

        @Deprecated public int[] getSupportedHdrTypes() { return new int[0]; }
        public float getDesiredMaxLuminance() { return INVALID_LUMINANCE; }
        public float getDesiredMaxAverageLuminance() { return INVALID_LUMINANCE; }
        public float getDesiredMinLuminance() { return INVALID_LUMINANCE; }
        @Override public int describeContents() { return 0; }
        @Override public void writeToParcel(Parcel dest, int flags) {}
        public static final Creator<HdrCapabilities> CREATOR = new Creator<HdrCapabilities>() {
            @Override public HdrCapabilities createFromParcel(Parcel in) { return new HdrCapabilities(); }
            @Override public HdrCapabilities[] newArray(int size) { return new HdrCapabilities[size]; }
        };
    }

    private int safeWidth() {
        try { int w = AfwHost.getWidth(); return w > 0 ? w : 420; }
        catch (UnsatisfiedLinkError e) { return 420; }
    }

    private int safeHeight() {
        try { int h = AfwHost.getHeight(); return h > 0 ? h : 740; }
        catch (UnsatisfiedLinkError e) { return 740; }
    }

    public int getDisplayId() { return DEFAULT_DISPLAY; }
    public int getState() { return STATE_ON; }
    public boolean isValid() { return true; }
    public int getRotation() { return Surface.ROTATION_0; }
    @Deprecated public int getOrientation() { return Surface.ROTATION_0; }
    @Deprecated public int getPixelFormat() { return PixelFormat.RGBA_8888; }
    public int getFlags() { return 0; }
    public float getRefreshRate() { return 60.0f; }
    @Deprecated public float[] getSupportedRefreshRates() { return new float[] { 60.0f }; }
    public Mode getMode() { return new Mode(1, safeWidth(), safeHeight(), 60.0f); }
    public Mode[] getSupportedModes() { return new Mode[] { getMode() }; }
    public long getAppVsyncOffsetNanos() { return 0L; }
    public long getPresentationDeadlineNanos() { return 16_666_667L; }
    public boolean isHdr() { return false; }
    public boolean isWideColorGamut() { return false; }
    public boolean isHdrSdrRatioAvailable() { return false; }
    public float getHdrSdrRatio() { return 1.0f; }
    public float getHighestHdrSdrRatio() { return 1.0f; }
    public HdrCapabilities getHdrCapabilities() { return new HdrCapabilities(); }
    public ColorSpace getPreferredWideGamutColorSpace() { return null; }
    public DisplayCutout getCutout() { return null; }
    public RoundedCorner getRoundedCorner(int position) { return null; }
    public android.hardware.display.DeviceProductInfo getDeviceProductInfo() { return null; }
    public boolean isMinimalPostProcessingSupported() { return false; }
    public void registerHdrSdrRatioChangedListener(Executor executor, Consumer<Display> listener) {}
    public void unregisterHdrSdrRatioChangedListener(Consumer<Display> listener) {}
    public String getName() { return "AFW Primary Display"; }

    public void getMetrics(DisplayMetrics out) {
        if (out == null) return;
        out.widthPixels = safeWidth();
        out.heightPixels = safeHeight();
        out.density = 1.0f;
        out.scaledDensity = 1.0f;
        out.densityDpi = 160;
        out.xdpi = 160f;
        out.ydpi = 160f;
    }

    public void getRealMetrics(DisplayMetrics out) { getMetrics(out); }

    public void getSize(Point outSize) {
        if (outSize != null) outSize.set(safeWidth(), safeHeight());
    }

    public void getRectSize(android.graphics.Rect outSize) {
        if (outSize != null) outSize.set(0, 0, safeWidth(), safeHeight());
    }

    public void getRealSize(Point outSize) { getSize(outSize); }

    public void getCurrentSizeRange(Point outSmallestSize, Point outLargestSize) {
        int w = safeWidth();
        int h = safeHeight();
        int mn = Math.min(w, h);
        int mx = Math.max(w, h);
        if (outSmallestSize != null) outSmallestSize.set(mn, mn);
        if (outLargestSize != null) outLargestSize.set(mx, mx);
    }

    public int getWidth() { return safeWidth(); }
    public int getHeight() { return safeHeight(); }

    @Override public String toString() {
        return "Display id=" + DEFAULT_DISPLAY + " (" + safeWidth() + "x" + safeHeight() + " @ 60Hz)";
    }
}
