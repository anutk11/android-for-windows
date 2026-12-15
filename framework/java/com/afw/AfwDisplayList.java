package com.afw;

import android.graphics.Bitmap;
import android.graphics.Path;
import java.util.Arrays;
import java.util.HashMap;

/**
 * Packed GPU DisplayList recorded by hardware-accelerated android.graphics.Canvas
 * and submitted in a single JNI call (AfwHost.gfxSubmitFrame) to the native
 * Direct2D + DirectWrite backend (src/gfx_d2d.cpp).
 *
 * All buffers are reused across frames to minimize GC allocation overhead.
 */
public final class AfwDisplayList {
    public static final int OP_CLEAR               = 1;
    public static final int OP_SAVE                = 2;
    public static final int OP_SAVE_LAYER          = 3;
    public static final int OP_RESTORE             = 4;
    public static final int OP_SET_MATRIX          = 5;
    public static final int OP_CLIP_RECT           = 6;
    public static final int OP_DRAW_RECT           = 7;
    public static final int OP_DRAW_RRECT          = 8;
    public static final int OP_DRAW_OVAL           = 9;
    public static final int OP_DRAW_LINE           = 10;
    public static final int OP_DRAW_PATH           = 11;
    public static final int OP_DRAW_GRADIENT_RRECT = 12;
    public static final int OP_DRAW_BITMAP         = 13;
    public static final int OP_DRAW_TEXT           = 14;
    public static final int OP_CLIP_PATH           = 15;

    public static final int STYLE_FILL            = 0;
    public static final int STYLE_STROKE          = 1;
    public static final int STYLE_FILL_AND_STROKE = 2;

    public static final int PATH_MOVE  = 0;
    public static final int PATH_LINE  = 1;
    public static final int PATH_CLOSE = 2;

    public static final int FILL_WINDING  = 0;
    public static final int FILL_EVEN_ODD = 1;

    public static final int GRAD_LINEAR = 0;
    public static final int GRAD_RADIAL = 1;

    public static final int TEXT_ITALIC       = 1 << 0;
    public static final int TEXT_ALIGN_LEFT   = 0 << 1;
    public static final int TEXT_ALIGN_CENTER = 1 << 1;
    public static final int TEXT_ALIGN_RIGHT  = 2 << 1;
    public static final int TEXT_UNDERLINE    = 1 << 3;
    public static final int TEXT_STRIKETHRU   = 1 << 4;

    private int[] mOps = new int[2048];
    private int mOpLen = 0;
    private float[] mFloats = new float[4096];
    private int mFloatLen = 0;
    private String[] mStrings = new String[256];
    private int mStrLen = 0;
    private final HashMap<String, Integer> mStrDedup = new HashMap<>();
    private final HashMap<Integer, Integer> mUploadedGen = new HashMap<>();

    public void reset() {
        mOpLen = 0;
        mFloatLen = 0;
        for (int i = 0; i < mStrLen; i++) mStrings[i] = null;
        mStrLen = 0;
        mStrDedup.clear();
    }

    private void ensureOps(int need) {
        if (mOpLen + need > mOps.length) {
            int ncap = Math.max(mOps.length * 2, mOpLen + need + 512);
            mOps = Arrays.copyOf(mOps, ncap);
        }
    }

    private void ensureFloats(int need) {
        if (mFloatLen + need > mFloats.length) {
            int ncap = Math.max(mFloats.length * 2, mFloatLen + need + 1024);
            mFloats = Arrays.copyOf(mFloats, ncap);
        }
    }

    private int internString(String s) {
        if (s == null) return -1;
        Integer prev = mStrDedup.get(s);
        if (prev != null) return prev.intValue();
        if (mStrLen >= mStrings.length) {
            mStrings = Arrays.copyOf(mStrings, mStrings.length * 2);
        }
        int idx = mStrLen++;
        mStrings[idx] = s;
        mStrDedup.put(s, idx);
        return idx;
    }

    public void opClear(int argb) {
        ensureOps(2);
        mOps[mOpLen++] = OP_CLEAR;
        mOps[mOpLen++] = argb;
    }

    public void opSave() {
        ensureOps(1);
        mOps[mOpLen++] = OP_SAVE;
    }

    public void opSaveLayer(int alpha, float l, float t, float r, float b) {
        ensureOps(2);
        ensureFloats(4);
        mOps[mOpLen++] = OP_SAVE_LAYER;
        mOps[mOpLen++] = alpha;
        mFloats[mFloatLen++] = l;
        mFloats[mFloatLen++] = t;
        mFloats[mFloatLen++] = r;
        mFloats[mFloatLen++] = b;
    }

    public void opRestore() {
        ensureOps(1);
        mOps[mOpLen++] = OP_RESTORE;
    }

    public void opSetMatrix(float m00, float m01, float m02, float m10, float m11, float m12) {
        ensureOps(1);
        ensureFloats(6);
        mOps[mOpLen++] = OP_SET_MATRIX;
        mFloats[mFloatLen++] = m00;
        mFloats[mFloatLen++] = m01;
        mFloats[mFloatLen++] = m02;
        mFloats[mFloatLen++] = m10;
        mFloats[mFloatLen++] = m11;
        mFloats[mFloatLen++] = m12;
    }

    public void opClipRect(float l, float t, float r, float b) {
        ensureOps(1);
        ensureFloats(4);
        mOps[mOpLen++] = OP_CLIP_RECT;
        mFloats[mFloatLen++] = l;
        mFloats[mFloatLen++] = t;
        mFloats[mFloatLen++] = r;
        mFloats[mFloatLen++] = b;
    }

    public void opDrawRect(int argb, int style, float l, float t, float r, float b, float strokeW) {
        ensureOps(3);
        ensureFloats(5);
        mOps[mOpLen++] = OP_DRAW_RECT;
        mOps[mOpLen++] = argb;
        mOps[mOpLen++] = style;
        mFloats[mFloatLen++] = l;
        mFloats[mFloatLen++] = t;
        mFloats[mFloatLen++] = r;
        mFloats[mFloatLen++] = b;
        mFloats[mFloatLen++] = strokeW;
    }

    public void opDrawRoundRect(int argb, int style, float l, float t, float r, float b,
                                float rx, float ry, float strokeW) {
        ensureOps(3);
        ensureFloats(7);
        mOps[mOpLen++] = OP_DRAW_RRECT;
        mOps[mOpLen++] = argb;
        mOps[mOpLen++] = style;
        mFloats[mFloatLen++] = l;
        mFloats[mFloatLen++] = t;
        mFloats[mFloatLen++] = r;
        mFloats[mFloatLen++] = b;
        mFloats[mFloatLen++] = rx;
        mFloats[mFloatLen++] = ry;
        mFloats[mFloatLen++] = strokeW;
    }

    public void opDrawOval(int argb, int style, float l, float t, float r, float b, float strokeW) {
        ensureOps(3);
        ensureFloats(5);
        mOps[mOpLen++] = OP_DRAW_OVAL;
        mOps[mOpLen++] = argb;
        mOps[mOpLen++] = style;
        mFloats[mFloatLen++] = l;
        mFloats[mFloatLen++] = t;
        mFloats[mFloatLen++] = r;
        mFloats[mFloatLen++] = b;
        mFloats[mFloatLen++] = strokeW;
    }

    public void opDrawLine(int argb, float x0, float y0, float x1, float y1, float strokeW) {
        ensureOps(2);
        ensureFloats(5);
        mOps[mOpLen++] = OP_DRAW_LINE;
        mOps[mOpLen++] = argb;
        mFloats[mFloatLen++] = x0;
        mFloats[mFloatLen++] = y0;
        mFloats[mFloatLen++] = x1;
        mFloats[mFloatLen++] = y1;
        mFloats[mFloatLen++] = strokeW;
    }

    public void opDrawPath(int argb, int style, int fillMode, float strokeW,
                           int[] verbs, float[] pts, int ncmds) {
        if (ncmds <= 0 || ncmds > 65536) return;
        ensureOps(5 + ncmds);
        ensureFloats(1 + ncmds * 2);
        mOps[mOpLen++] = OP_DRAW_PATH;
        mOps[mOpLen++] = argb;
        mOps[mOpLen++] = style;
        mOps[mOpLen++] = fillMode;
        mOps[mOpLen++] = ncmds;
        mFloats[mFloatLen++] = strokeW;
        int pi = 0;
        for (int i = 0; i < ncmds; i++) {
            int v = verbs[i];
            mOps[mOpLen++] = v;
            if (v == PATH_MOVE || v == PATH_LINE) {
                mFloats[mFloatLen++] = pts[pi++];
                mFloats[mFloatLen++] = pts[pi++];
            }
        }
    }

    public void opClipPath(int fillMode, int[] verbs, float[] pts, int ncmds) {
        if (ncmds <= 0 || ncmds > 65536) return;
        ensureOps(3 + ncmds);
        ensureFloats(ncmds * 2);
        mOps[mOpLen++] = OP_CLIP_PATH;
        mOps[mOpLen++] = fillMode;
        mOps[mOpLen++] = ncmds;
        int pi = 0;
        for (int i = 0; i < ncmds; i++) {
            int v = verbs[i];
            mOps[mOpLen++] = v;
            if (v == PATH_MOVE || v == PATH_LINE) {
                mFloats[mFloatLen++] = pts[pi++];
                mFloats[mFloatLen++] = pts[pi++];
            }
        }
    }

    public void opDrawGradientRoundRect(int gradType, int[] stopColors, float[] stopPos,
                                        float l, float t, float r, float b, float rx, float ry,
                                        float gx0, float gy0, float gx1, float gy1) {
        if (stopColors == null || stopColors.length < 2) return;
        int n = Math.min(stopColors.length, 16);
        ensureOps(3 + n);
        ensureFloats(10 + n);
        mOps[mOpLen++] = OP_DRAW_GRADIENT_RRECT;
        mOps[mOpLen++] = gradType;
        mOps[mOpLen++] = n;
        for (int i = 0; i < n; i++) mOps[mOpLen++] = stopColors[i];
        mFloats[mFloatLen++] = l;
        mFloats[mFloatLen++] = t;
        mFloats[mFloatLen++] = r;
        mFloats[mFloatLen++] = b;
        mFloats[mFloatLen++] = rx;
        mFloats[mFloatLen++] = ry;
        mFloats[mFloatLen++] = gx0;
        mFloats[mFloatLen++] = gy0;
        mFloats[mFloatLen++] = gx1;
        mFloats[mFloatLen++] = gy1;
        for (int i = 0; i < n; i++) {
            float p = (stopPos != null && i < stopPos.length) ? stopPos[i] : ((float) i / (float) (n - 1));
            mFloats[mFloatLen++] = p;
        }
    }

    public void opDrawBitmap(Bitmap bmp, int alpha,
                             float sl, float st, float sr, float sb,
                             float dl, float dt, float dr, float db) {
        if (bmp == null || bmp.isRecycled() || alpha <= 0) return;
        int id = bmp.getBitmapId();
        int gen = bmp.getGenerationId();
        Integer uploaded = mUploadedGen.get(id);
        if (uploaded == null || uploaded.intValue() != gen) {
            if (AfwHost.gfxUploadTexture(id, gen, bmp.getWidth(), bmp.getHeight(), bmp.getPixelsArray()) == 0) {
                mUploadedGen.put(id, gen);
            } else {
                return;
            }
        }
        ensureOps(3);
        ensureFloats(8);
        mOps[mOpLen++] = OP_DRAW_BITMAP;
        mOps[mOpLen++] = id;
        mOps[mOpLen++] = alpha;
        mFloats[mFloatLen++] = sl;
        mFloats[mFloatLen++] = st;
        mFloats[mFloatLen++] = sr;
        mFloats[mFloatLen++] = sb;
        mFloats[mFloatLen++] = dl;
        mFloats[mFloatLen++] = dt;
        mFloats[mFloatLen++] = dr;
        mFloats[mFloatLen++] = db;
    }

    public void opDrawText(String text, String family, int argb, int weight, int flags,
                           float x, float baselineY, float pxSize) {
        if (text == null || text.isEmpty()) return;
        int tidx = internString(text);
        int fidx = (family != null && !family.isEmpty()) ? internString(family) : -1;
        ensureOps(6);
        ensureFloats(3);
        mOps[mOpLen++] = OP_DRAW_TEXT;
        mOps[mOpLen++] = tidx;
        mOps[mOpLen++] = fidx;
        mOps[mOpLen++] = argb;
        mOps[mOpLen++] = weight;
        mOps[mOpLen++] = flags;
        mFloats[mFloatLen++] = x;
        mFloats[mFloatLen++] = baselineY;
        mFloats[mFloatLen++] = pxSize;
    }

    public int submit(int width, int height) {
        return AfwHost.gfxSubmitFrame(mOps, mOpLen, mFloats, mFloatLen, mStrings, mStrLen, width, height);
    }

    public int getOpCount() { return mOpLen; }
}
