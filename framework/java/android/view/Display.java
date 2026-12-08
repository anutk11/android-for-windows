package android.view;

import android.graphics.Point;
import android.util.DisplayMetrics;
import com.afw.AfwHost;

public class Display {
    public static final int DEFAULT_DISPLAY = 0;
    public static final int STATE_UNKNOWN = 0;
    public static final int STATE_OFF = 1;
    public static final int STATE_ON = 2;

    public int getDisplayId() { return DEFAULT_DISPLAY; }
    public int getState() { return STATE_ON; }
    public boolean isValid() { return true; }
    public int getRotation() { return Surface.ROTATION_0; }
    public int getFlags() { return 0; }
    public float getRefreshRate() { return 60.0f; }
    public String getName() { return "AFW Primary Display"; }

    public void getMetrics(DisplayMetrics out) {
        if (out == null) return;
        out.widthPixels = AfwHost.getWidth();
        out.heightPixels = AfwHost.getHeight();
        out.density = 1.0f;
        out.scaledDensity = 1.0f;
        out.densityDpi = 160;
        out.xdpi = 160f;
        out.ydpi = 160f;
    }

    public void getRealMetrics(DisplayMetrics out) { getMetrics(out); }

    public void getSize(Point outSize) {
        if (outSize != null) outSize.set(AfwHost.getWidth(), AfwHost.getHeight());
    }

    public void getRectSize(android.graphics.Rect outSize) {
        if (outSize != null) outSize.set(0, 0, AfwHost.getWidth(), AfwHost.getHeight());
    }

    public void getRealSize(Point outSize) { getSize(outSize); }

    public void getCurrentSizeRange(Point outSmallestSize, Point outLargestSize) {
        int w = AfwHost.getWidth();
        int h = AfwHost.getHeight();
        int mn = Math.min(w, h);
        int mx = Math.max(w, h);
        if (outSmallestSize != null) outSmallestSize.set(mn, mn);
        if (outLargestSize != null) outLargestSize.set(mx, mx);
    }

    public int getWidth() { return AfwHost.getWidth(); }
    public int getHeight() { return AfwHost.getHeight(); }
}
