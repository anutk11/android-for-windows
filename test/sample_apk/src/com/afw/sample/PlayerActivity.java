package com.afw.sample;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.provider.MediaStore;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;
import com.afw.AfwArm64;
import com.google.android.gms.common.GoogleApiAvailability;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Interactive Music Synthesizer, 3D GLES2 & ARM64 Demo APK (AppCompatActivity).
 * Exercises the complete native Android-for-Windows stack inside real Android 14 libart.so:
 *   - Binary AXML AndroidManifest.xml launch & AndroidX AppCompatActivity + LiveData
 *   - Native x86_64 JNI library (lib/x86_64/libsample_jni.so) via System.loadLibrary()
 *   - Native ARM64 JNI library (lib/arm64-v8a/libarm64_jni.so) via in-process ARM64 interpreter + JNIEnv bridge
 *   - OpenGL ES 2.0 GLSurfaceView 3D shaded triangle rendering
 *   - Real Winsock2 TCP/HTTP networking inside Java (ServerSocket + Socket)
 *   - Windows Imaging Component (WIC) PNG decoding & Media Foundation audio decoding
 *   - Win32 TrueType Unicode & Hebrew font rendering + Win32 ClipboardManager
 *   - Binder/Parcel IPC, SQLiteDatabase, ContentResolver/MediaStore, microG/GMS shims
 *   - Real-time AudioTrack PCM audio streaming to Windows WinMM waveOut
 */
public class PlayerActivity extends AppCompatActivity {
    public static double arm64VariadicTarget(int a, int b, int c, int d, int e, int f,
            double g, double h, double i, double j, double k, double l, double m,
            double n, double o, float p, String q) {
        return a + 2*b + 3*c + 4*d + 5*e + 6*f +
                g + 2*h + 3*i + 4*j + 5*k + 6*l + 7*m + 8*n + 9*o +
                8*p + q.length();
    }

    public static class Arm64ManyExports {
        public static native int probe0();
        public static native int probe1();
        public static native int probe2();
        public static native int probe3();
        public static native int probe4();
        public static native int probe5();
        public static native int probe6();
        public static native int probe7();
        public static native int probe8();
        public static native int probe9();
        public static native int probe10();
        public static native int probe11();
        public static native int probe12();
        public static native int probe13();
        public static native int probe14();
        public static native int probe15();
        public static native int probe16();
        public static native int probe17();
        public static native int probe18();
        public static native int probe19();
    }

    public static class Arm64Exports {
        public static native int add_one(int n);
        public static native int overloaded(int n);
        public static native long overloaded(long n);
        public native int arrayLength(int[] array);
        public static native int criticalInt(int[] input);
        public static native int stringLeases(String input, String empty, String surrogate);
        public static native java.nio.ByteBuffer directView(java.nio.ByteBuffer owner);
        public static native int wrongStringRelease(String input, String other);
        public static native int zlibRoundtrip();
    }

    // Real-world-sized registration fixture: one 288-entry JNI batch.
    public static class Arm64LargeRegistered {
        public static native int probe000(int value);
        public static native int probe001(int value);
        public static native int probe002(int value);
        public static native int probe003(int value);
        public static native int probe004(int value);
        public static native int probe005(int value);
        public static native int probe006(int value);
        public static native int probe007(int value);
        public static native int probe008(int value);
        public static native int probe009(int value);
        public static native int probe010(int value);
        public static native int probe011(int value);
        public static native int probe012(int value);
        public static native int probe013(int value);
        public static native int probe014(int value);
        public static native int probe015(int value);
        public static native int probe016(int value);
        public static native int probe017(int value);
        public static native int probe018(int value);
        public static native int probe019(int value);
        public static native int probe020(int value);
        public static native int probe021(int value);
        public static native int probe022(int value);
        public static native int probe023(int value);
        public static native int probe024(int value);
        public static native int probe025(int value);
        public static native int probe026(int value);
        public static native int probe027(int value);
        public static native int probe028(int value);
        public static native int probe029(int value);
        public static native int probe030(int value);
        public static native int probe031(int value);
        public static native int probe032(int value);
        public static native int probe033(int value);
        public static native int probe034(int value);
        public static native int probe035(int value);
        public static native int probe036(int value);
        public static native int probe037(int value);
        public static native int probe038(int value);
        public static native int probe039(int value);
        public static native int probe040(int value);
        public static native int probe041(int value);
        public static native int probe042(int value);
        public static native int probe043(int value);
        public static native int probe044(int value);
        public static native int probe045(int value);
        public static native int probe046(int value);
        public static native int probe047(int value);
        public static native int probe048(int value);
        public static native int probe049(int value);
        public static native int probe050(int value);
        public static native int probe051(int value);
        public static native int probe052(int value);
        public static native int probe053(int value);
        public static native int probe054(int value);
        public static native int probe055(int value);
        public static native int probe056(int value);
        public static native int probe057(int value);
        public static native int probe058(int value);
        public static native int probe059(int value);
        public static native int probe060(int value);
        public static native int probe061(int value);
        public static native int probe062(int value);
        public static native int probe063(int value);
        public static native int probe064(int value);
        public static native int probe065(int value);
        public static native int probe066(int value);
        public static native int probe067(int value);
        public static native int probe068(int value);
        public static native int probe069(int value);
        public static native int probe070(int value);
        public static native int probe071(int value);
        public static native int probe072(int value);
        public static native int probe073(int value);
        public static native int probe074(int value);
        public static native int probe075(int value);
        public static native int probe076(int value);
        public static native int probe077(int value);
        public static native int probe078(int value);
        public static native int probe079(int value);
        public static native int probe080(int value);
        public static native int probe081(int value);
        public static native int probe082(int value);
        public static native int probe083(int value);
        public static native int probe084(int value);
        public static native int probe085(int value);
        public static native int probe086(int value);
        public static native int probe087(int value);
        public static native int probe088(int value);
        public static native int probe089(int value);
        public static native int probe090(int value);
        public static native int probe091(int value);
        public static native int probe092(int value);
        public static native int probe093(int value);
        public static native int probe094(int value);
        public static native int probe095(int value);
        public static native int probe096(int value);
        public static native int probe097(int value);
        public static native int probe098(int value);
        public static native int probe099(int value);
        public static native int probe100(int value);
        public static native int probe101(int value);
        public static native int probe102(int value);
        public static native int probe103(int value);
        public static native int probe104(int value);
        public static native int probe105(int value);
        public static native int probe106(int value);
        public static native int probe107(int value);
        public static native int probe108(int value);
        public static native int probe109(int value);
        public static native int probe110(int value);
        public static native int probe111(int value);
        public static native int probe112(int value);
        public static native int probe113(int value);
        public static native int probe114(int value);
        public static native int probe115(int value);
        public static native int probe116(int value);
        public static native int probe117(int value);
        public static native int probe118(int value);
        public static native int probe119(int value);
        public static native int probe120(int value);
        public static native int probe121(int value);
        public static native int probe122(int value);
        public static native int probe123(int value);
        public static native int probe124(int value);
        public static native int probe125(int value);
        public static native int probe126(int value);
        public static native int probe127(int value);
        public static native int probe128(int value);
        public static native int probe129(int value);
        public static native int probe130(int value);
        public static native int probe131(int value);
        public static native int probe132(int value);
        public static native int probe133(int value);
        public static native int probe134(int value);
        public static native int probe135(int value);
        public static native int probe136(int value);
        public static native int probe137(int value);
        public static native int probe138(int value);
        public static native int probe139(int value);
        public static native int probe140(int value);
        public static native int probe141(int value);
        public static native int probe142(int value);
        public static native int probe143(int value);
        public static native int probe144(int value);
        public static native int probe145(int value);
        public static native int probe146(int value);
        public static native int probe147(int value);
        public static native int probe148(int value);
        public static native int probe149(int value);
        public static native int probe150(int value);
        public static native int probe151(int value);
        public static native int probe152(int value);
        public static native int probe153(int value);
        public static native int probe154(int value);
        public static native int probe155(int value);
        public static native int probe156(int value);
        public static native int probe157(int value);
        public static native int probe158(int value);
        public static native int probe159(int value);
        public static native int probe160(int value);
        public static native int probe161(int value);
        public static native int probe162(int value);
        public static native int probe163(int value);
        public static native int probe164(int value);
        public static native int probe165(int value);
        public static native int probe166(int value);
        public static native int probe167(int value);
        public static native int probe168(int value);
        public static native int probe169(int value);
        public static native int probe170(int value);
        public static native int probe171(int value);
        public static native int probe172(int value);
        public static native int probe173(int value);
        public static native int probe174(int value);
        public static native int probe175(int value);
        public static native int probe176(int value);
        public static native int probe177(int value);
        public static native int probe178(int value);
        public static native int probe179(int value);
        public static native int probe180(int value);
        public static native int probe181(int value);
        public static native int probe182(int value);
        public static native int probe183(int value);
        public static native int probe184(int value);
        public static native int probe185(int value);
        public static native int probe186(int value);
        public static native int probe187(int value);
        public static native int probe188(int value);
        public static native int probe189(int value);
        public static native int probe190(int value);
        public static native int probe191(int value);
        public static native int probe192(int value);
        public static native int probe193(int value);
        public static native int probe194(int value);
        public static native int probe195(int value);
        public static native int probe196(int value);
        public static native int probe197(int value);
        public static native int probe198(int value);
        public static native int probe199(int value);
        public static native int probe200(int value);
        public static native int probe201(int value);
        public static native int probe202(int value);
        public static native int probe203(int value);
        public static native int probe204(int value);
        public static native int probe205(int value);
        public static native int probe206(int value);
        public static native int probe207(int value);
        public static native int probe208(int value);
        public static native int probe209(int value);
        public static native int probe210(int value);
        public static native int probe211(int value);
        public static native int probe212(int value);
        public static native int probe213(int value);
        public static native int probe214(int value);
        public static native int probe215(int value);
        public static native int probe216(int value);
        public static native int probe217(int value);
        public static native int probe218(int value);
        public static native int probe219(int value);
        public static native int probe220(int value);
        public static native int probe221(int value);
        public static native int probe222(int value);
        public static native int probe223(int value);
        public static native int probe224(int value);
        public static native int probe225(int value);
        public static native int probe226(int value);
        public static native int probe227(int value);
        public static native int probe228(int value);
        public static native int probe229(int value);
        public static native int probe230(int value);
        public static native int probe231(int value);
        public static native int probe232(int value);
        public static native int probe233(int value);
        public static native int probe234(int value);
        public static native int probe235(int value);
        public static native int probe236(int value);
        public static native int probe237(int value);
        public static native int probe238(int value);
        public static native int probe239(int value);
        public static native int probe240(int value);
        public static native int probe241(int value);
        public static native int probe242(int value);
        public static native int probe243(int value);
        public static native int probe244(int value);
        public static native int probe245(int value);
        public static native int probe246(int value);
        public static native int probe247(int value);
        public static native int probe248(int value);
        public static native int probe249(int value);
        public static native int probe250(int value);
        public static native int probe251(int value);
        public static native int probe252(int value);
        public static native int probe253(int value);
        public static native int probe254(int value);
        public static native int probe255(int value);
        public static native int probe256(int value);
        public static native int probe257(int value);
        public static native int probe258(int value);
        public static native int probe259(int value);
        public static native int probe260(int value);
        public static native int probe261(int value);
        public static native int probe262(int value);
        public static native int probe263(int value);
        public static native int probe264(int value);
        public static native int probe265(int value);
        public static native int probe266(int value);
        public static native int probe267(int value);
        public static native int probe268(int value);
        public static native int probe269(int value);
        public static native int probe270(int value);
        public static native int probe271(int value);
        public static native int probe272(int value);
        public static native int probe273(int value);
        public static native int probe274(int value);
        public static native int probe275(int value);
        public static native int probe276(int value);
        public static native int probe277(int value);
        public static native int probe278(int value);
        public static native int probe279(int value);
        public static native int probe280(int value);
        public static native int probe281(int value);
        public static native int probe282(int value);
        public static native int probe283(int value);
        public static native int probe284(int value);
        public static native int probe285(int value);
        public static native int probe286(int value);
        public static native int probe287(int value);
    }

    public static class Arm64SecondRegistered {
        public static native int secondA();
        public static native int secondB(int value);
    }

    public static class Arm64Registered {
        public int value = 40;
        public static int flag;
        public static int unloadCount;
        public static native int zero();
        public native int plus(int n);
        public static native double mixed(int n, double d);
        public static native String identity(String s);
        public static native void setFlag();
        public static native double spills(int a, double p, int b, double q,
                int c, double r, int d, double s, int e, double t, int f, double u,
                int g, double v, int h, double w, int i, double x, float y, Object obj);
        public static native float floatBits(float value);
        public static native long longBits(long value);
        public static native byte byteBits(byte value);
        public static native boolean boolBits(boolean value);
        public static native int[] arrayIdentity(int[] value);
        public static native int[] wrongReturn(Object value);
        public static native int retire();
        public static native int namedOnly(int n);
    }

    public static class Arm64Fields {
        public boolean vBoolean; public static boolean sBoolean;
        public byte vByte; public static byte sByte;
        public char vChar; public static char sChar;
        public short vShort; public static short sShort;
        public int vInt; public static int sInt;
        public long vLong; public static long sLong;
        public float vFloat; public static float sFloat;
        public double vDouble; public static double sDouble;
        public String vObject; public static String sObject;
    }

    public static class Arm64Base {
        public int value(int input) { return input + 10; }
    }
    public static class Arm64Derived extends Arm64Base {
        @Override public int value(int input) { return input + 20; }
    }

    private static final String TAG = "SampleMusicApp";
    private static final String[] NOTE_NAMES = { "C4", "E4", "G4", "A4", "C5" };
    private static final double[] NOTE_FREQS = { 261.63, 329.63, 392.00, 440.00, 523.25 };

    static {
        System.loadLibrary("sample_jni");
    }

    private static native String nativeDspVersion();
    private static native double nativeSynthWave(short[] outBuf, double freqHz, double phase, int sampleRate);

    private volatile boolean mPlaying = true;
    private volatile boolean mAlive = true;
    private volatile int mNoteIdx = 0;
    private volatile float mVolume = 0.8f;
    private volatile short[] mLastWave = new short[256];
    private volatile long mPcmSamplesWritten = 0;

    private int mTapCount = 0;
    private String mDspVersion = "unknown";
    private String mAssetInfo = "none";
    private Bitmap mCoverBmp;
    private String mNetStatus = "pending";
    private int mMfDurationMs = 0;
    private int mDbRows = 0;
    private int mMediaStoreCount = 0;
    private String mArm64Status = "none";
    private String mClipStatus = "none";
    private String mParcelStatus = "none";
    private String mLiveStatus = "none";
    private int mGmsStatus = -1;
    private volatile int mGlFrames = 0;

    private TextView mStatusText;
    private Button mNextNoteBtn;
    private Button mPlayPauseBtn;
    private AudioTrack mTrack;
    private Thread mAudioThread;
    private Handler mMainHandler;

    private static final class SynthDb extends SQLiteOpenHelper {
        SynthDb(Context ctx) { super(ctx, "synth.db", null, 1); }
        @Override public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE tracks (_id INTEGER PRIMARY KEY, name TEXT)");
        }
        @Override public void onUpgrade(SQLiteDatabase db, int o, int n) {}
    }

    private final class TriangleRenderer implements GLSurfaceView.Renderer {
        private int mProgram;
        private int mPosLoc, mColLoc, mMvpLoc;
        private FloatBuffer mPosBuf, mColBuf;
        private final float[] mMvp = new float[16];
        private float mAngle = 0f;

        @Override
        public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            int vs = GLES20.glCreateShader(GLES20.GL_VERTEX_SHADER);
            GLES20.glShaderSource(vs, "attribute vec3 aPos; attribute vec4 aColor; uniform mat4 uMVP; void main(){ gl_Position = uMVP * vec4(aPos,1.0); }");
            GLES20.glCompileShader(vs);
            int fs = GLES20.glCreateShader(GLES20.GL_FRAGMENT_SHADER);
            GLES20.glShaderSource(fs, "precision mediump float; void main(){ gl_FragColor = vec4(1.0); }");
            GLES20.glCompileShader(fs);
            mProgram = GLES20.glCreateProgram();
            GLES20.glAttachShader(mProgram, vs);
            GLES20.glAttachShader(mProgram, fs);
            GLES20.glLinkProgram(mProgram);
            mPosLoc = GLES20.glGetAttribLocation(mProgram, "aPos");
            mColLoc = GLES20.glGetAttribLocation(mProgram, "aColor");
            mMvpLoc = GLES20.glGetUniformLocation(mProgram, "uMVP");

            float[] verts = { 0.0f, 0.78f, 0.0f,  -0.78f, -0.68f, 0.0f,  0.78f, -0.68f, 0.0f };
            float[] cols  = { 1f, 0.25f, 0.45f, 1f,  0.2f, 0.85f, 1f, 1f,  0.35f, 1f, 0.55f, 1f };
            mPosBuf = ByteBuffer.allocateDirect(verts.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            mPosBuf.put(verts).position(0);
            mColBuf = ByteBuffer.allocateDirect(cols.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            mColBuf.put(cols).position(0);
        }

        @Override
        public void onSurfaceChanged(GL10 gl, int width, int height) {
            GLES20.glViewport(0, 0, width, height);
        }

        @Override
        public void onDrawFrame(GL10 gl) {
            GLES20.glClearColor(0.08f, 0.11f, 0.19f, 1.0f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            GLES20.glUseProgram(mProgram);
            Matrix.setRotateM(mMvp, 0, mAngle, 0f, 0f, 1f);
            mAngle = (mAngle + 3f) % 360f;
            GLES20.glUniformMatrix4fv(mMvpLoc, 1, false, mMvp, 0);
            GLES20.glEnableVertexAttribArray(mPosLoc);
            GLES20.glEnableVertexAttribArray(mColLoc);
            GLES20.glVertexAttribPointer(mPosLoc, 3, GLES20.GL_FLOAT, false, 0, mPosBuf);
            GLES20.glVertexAttribPointer(mColLoc, 4, GLES20.GL_FLOAT, false, 0, mColBuf);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3);
            mGlFrames++;
        }
    }

    private static final class WaveformView extends View {
        private final PlayerActivity mHost;
        private final Paint mBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mWavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mBarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        WaveformView(Context ctx, PlayerActivity host) {
            super(ctx);
            mHost = host;
            setMinimumHeight(140);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            mBgPaint.setStyle(Paint.Style.FILL);
            mBgPaint.setColor(0xFF1A1E2E);
            canvas.drawRoundRect(0, 0, w, h, 14f, 14f, mBgPaint);

            mGridPaint.setColor(0xFF283046);
            mGridPaint.setStrokeWidth(1f);
            float midY = h * 0.5f;
            canvas.drawLine(12, midY, w - 12, midY, mGridPaint);
            canvas.drawLine(12, h * 0.25f, w - 12, h * 0.25f, mGridPaint);
            canvas.drawLine(12, h * 0.75f, w - 12, h * 0.75f, mGridPaint);

            short[] samples = mHost.mLastWave;
            int bars = 24;
            float barW = (w - 32f) / bars;
            mBarPaint.setStyle(Paint.Style.FILL);
            for (int b = 0; b < bars; b++) {
                int sIdx = (b * samples.length) / bars;
                float amp = Math.abs(samples[sIdx]) / 24000f;
                float bh = Math.max(6f, Math.min(h * 0.42f, amp * h * 0.45f));
                float bx = 16f + b * barW;
                mBarPaint.setColor(mHost.mPlaying ? 0x5538BDF8 : 0x4464748B);
                canvas.drawRoundRect(bx + 2, midY - bh, bx + barW - 2, midY + bh, 3f, 3f, mBarPaint);
            }

            mWavePaint.setColor(mHost.mPlaying ? 0xFF38BDF8 : 0xFF94A3B8);
            mWavePaint.setStrokeWidth(3f);
            int pts = Math.min(128, samples.length);
            float prevX = 16f;
            float prevY = midY - (samples[0] / 32768f) * (h * 0.36f);
            for (int i = 1; i < pts; i++) {
                float x = 16f + (w - 32f) * i / (pts - 1f);
                float y = midY - (samples[i] / 32768f) * (h * 0.36f);
                canvas.drawLine(prevX, prevY, x, y, mWavePaint);
                prevX = x; prevY = y;
            }

            if (mHost.mCoverBmp != null) {
                canvas.drawBitmap(mHost.mCoverBmp, w - 44f, 10f, null);
            }

            mLabelPaint.setColor(0xFF94A3B8);
            mLabelPaint.setTextSize(13f);
            canvas.drawText(mHost.mPlaying ? "LIVE PCM SYNTH (44.1 kHz)" : "PAUSED", 16f, 22f, mLabelPaint);
        }
    }

    private String runLoopbackHttpSelfTest() {
        try (final ServerSocket ss = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))) {
            final int port = ss.getLocalPort();
            Thread srv = new Thread(new Runnable() {
                @Override public void run() {
                    try (Socket cli = ss.accept();
                         BufferedReader in = new BufferedReader(new InputStreamReader(cli.getInputStream()));
                         OutputStream out = cli.getOutputStream()) {
                        String req = in.readLine();
                        String body = (req != null && req.contains("/ping")) ? "AFW-HTTP-OK" : "BAD";
                        String resp = "HTTP/1.1 200 OK\r\nContent-Length: " + body.length() + "\r\n\r\n" + body;
                        out.write(resp.getBytes("UTF-8"));
                        out.flush();
                    } catch (Throwable ignored) {}
                }
            }, "AFW-HttpTestSrv");
            srv.start();
            try (Socket s = new Socket("127.0.0.1", port)) {
                OutputStream out = s.getOutputStream();
                out.write("GET /ping HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes("UTF-8"));
                out.flush();
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));
                String line, last = "";
                while ((line = in.readLine()) != null) {
                    if (!line.isEmpty()) last = line;
                }
                srv.join(1000);
                return last;
            }
        } catch (Throwable t) {
            Log.e(TAG, "Loopback HTTP test failed", t);
            return "ERR:" + t.getClass().getSimpleName();
        }
    }

    private int testMediaFoundationDecode() {
        try {
            File tmp = new File(getCacheDir(), "chime.wav");
            try (InputStream in = getAssets().open("chime.wav");
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            }
            MediaPlayer mp = new MediaPlayer();
            mp.setDataSource(tmp.getPath());
            mp.prepare();
            int dur = mp.getDuration();
            mp.release();
            return dur;
        } catch (Throwable t) {
            Log.e(TAG, "MediaPlayer decode failed", t);
            return -1;
        }
    }

    private String testArm64NativeLib() {
        try {
            boolean initRejected = false;
            try {
                int bad = AfwArm64.loadLibrary("arm64_jni", String.class);
                if (bad > 0) AfwArm64.unload(bad);
            } catch (NoClassDefFoundError expected) {
                initRejected = true;
            }
            if (!initRejected) return "RAW_ONLOAD_LOADER_ERR";
            int h = AfwArm64.loadLibrary("arm64_jni", PlayerActivity.class);
            if (h <= 0) return "LOAD_ERR:" + h;
            try {
                Object loadedVM = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64LoadedVM",
                        PlayerActivity.class, boolean.class, new Class<?>[0], new Object[0]);
                if (!Boolean.TRUE.equals(loadedVM)) return "RAW_ONLOAD_VM_ERR";
                Log.i(TAG, "ARM64 JNI OnLoad: wrong-loader rejection, app class and stable VM PASS");
                Arm64Registered registered = new Arm64Registered();
                String identity = new String("registered");
                Arm64Registered.setFlag();
                if (Arm64Registered.zero() != 314 || registered.plus(2) != 42 ||
                        Arm64Registered.mixed(7, 0.25) != 7.25 ||
                        Arm64Registered.identity(identity) != identity ||
                        Arm64Registered.identity(null) != null || Arm64Registered.flag != 99 ||
                        AfwArm64.unload(h) >= 0 || Arm64Registered.unloadCount != 0 || registered.plus(3) != 43)
                    return "RAW_REGISTERED_NATIVE_ERR";
                Log.i(TAG, "ARM64 JNI RegisterNatives: actual Java calls, mixed ABI and unload guard PASS");
                int[] registeredArray = {1, 2, 3};
                double spilled = Arm64Registered.spills(1, 1.25, 2, 2.25, 3, 3.25,
                        4, 4.25, 5, 5.25, 6, 6.25, 7, 7.25, 8, 8.25, 9, 9.25,
                        0.5f, registeredArray);
                boolean badRegisteredReturn = false;
                try {
                    Arm64Registered.wrongReturn(identity);
                } catch (ClassCastException expected) {
                    badRegisteredReturn = true;
                }
                if (spilled != 683.25 ||
                        Float.floatToRawIntBits(Arm64Registered.floatBits(-0.0f)) != 0x80000000 ||
                        Arm64Registered.longBits(0x123456789abcdefL) != 0x123456789abcdefL ||
                        Arm64Registered.byteBits((byte)-77) != -77 ||
                        !Arm64Registered.boolBits(true) || Arm64Registered.boolBits(false) ||
                        Arm64Registered.arrayIdentity(registeredArray) != registeredArray ||
                        Arm64Registered.arrayIdentity(null) != null || !badRegisteredReturn)
                    return "RAW_REGISTERED_GENERAL_ABI_ERR:" + spilled;
                Log.i(TAG, "ARM64 JNI RegisterNatives: general scalar ABI, stack spills and typed arrays PASS");
                int sum = AfwArm64.callInt2(h, "Java_com_afw_sample_PlayerActivity_nativeArm64Checksum", 10, 32);
                String tag = AfwArm64.callString0(h, "Java_com_afw_sample_PlayerActivity_nativeArm64Tag");
                long mixed = AfwArm64.callPrimitive(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64Mixed", "(IFDJIIIII)D",
                        PlayerActivity.class, new long[] {1, Float.floatToRawIntBits(1.5f),
                            Double.doubleToRawLongBits(2.25), 2, 3, 4, 5, 6, 7});
                long f = AfwArm64.callPrimitive(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64Float", "(F)F",
                        PlayerActivity.class, new long[] {0x80000000L});
                if (mixed != Double.doubleToRawLongBits(10.75) || f != 0x80000000L)
                    return "RAW_ABI_ERR";
                boolean invalidRejected = false;
                try {
                    AfwArm64.callPrimitive(h, "Java_com_afw_sample_PlayerActivity_nativeArm64Float",
                            "(Ljava/lang/Object;)F", PlayerActivity.class, new long[] {0});
                } catch (IllegalArgumentException expected) {
                    invalidRejected = true;
                }
                if (!invalidRejected) return "RAW_SIGNATURE_ERR";
                Log.i(TAG, "ARM64 primitive ABI: mixed stack/FP and raw float PASS");
                int[] array = {10, 20};
                String original = new String("input");
                String returned = AfwArm64.callReference(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64Reference",
                        PlayerActivity.class, String.class,
                        new Class<?>[] {int[].class, String.class, int.class},
                        new Object[] {array, original, 42});
                String created = AfwArm64.callReference(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64NewReference",
                        PlayerActivity.class, String.class, new Class<?>[0], new Object[0]);
                if (returned != original || array[0] != 10 || array[1] != 42 ||
                        !"ARM64-REFERENCE-OK".equals(created)) {
                    Log.e(TAG, "ARM64 reference mismatch: identity=" + (returned == original)
                            + " returnedNull=" + (returned == null)
                            + " array0=" + array[0] + " array1=" + array[1]
                            + " created=" + created);
                    return "RAW_REFERENCE_ERR";
                }
                boolean badReferenceRejected = false;
                try {
                    AfwArm64.callReference(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64BadReference",
                            PlayerActivity.class, Object.class, new Class<?>[0], new Object[0]);
                } catch (IllegalStateException expected) {
                    badReferenceRejected = true;
                }
                if (!badReferenceRejected) return "RAW_BAD_REFERENCE_ERR";
                Log.i(TAG, "ARM64 reference ABI: identity, array mutation, new string, invalid handle PASS");
                Object length = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64ArrayLength",
                        PlayerActivity.class, int.class,
                        new Class<?>[] {int[].class, int.class}, new Object[] {array, -5});
                Object fractional = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64StringDouble",
                        PlayerActivity.class, double.class,
                        new Class<?>[] {String.class, double.class}, new Object[] {original, 0.25});
                Object nothing = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64SetInt",
                        PlayerActivity.class, void.class,
                        new Class<?>[] {int[].class, int.class}, new Object[] {array, -17});
                String absent = AfwArm64.callReference(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64Nullable",
                        PlayerActivity.class, String.class,
                        new Class<?>[] {String.class}, new Object[] {null});
                if (!Integer.valueOf(-3).equals(length) || !Double.valueOf(5.25).equals(fractional) ||
                        nothing != null || array[0] != -17 || array[1] != 42 || absent != null) {
                    Log.e(TAG, "ARM64 typed ABI mismatch: length=" + length + " double=" + fractional
                            + " void=" + nothing + " array0=" + array[0] + " array1=" + array[1]
                            + " null=" + (absent == null));
                    return "RAW_TYPED_ERR";
                }
                boolean wrongTypeRejected = false;
                try {
                    AfwArm64.callTyped(h, "Java_com_afw_sample_PlayerActivity_nativeArm64ArrayLength",
                            PlayerActivity.class, int.class,
                            new Class<?>[] {int[].class, int.class}, new Object[] {"wrong", 1});
                } catch (IllegalArgumentException expected) {
                    wrongTypeRejected = true;
                }
                if (!wrongTypeRejected) return "RAW_TYPED_ARG_ERR";
                Log.i(TAG, "ARM64 typed ABI: mixed reference/scalar returns, void and null PASS");
                String[] objects = AfwArm64.callReference(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64ObjectArray",
                        PlayerActivity.class, String[].class,
                        new Class<?>[] {Object[].class, Object.class},
                        new Object[] {new String[] {original}, original});
                byte[] bytes = AfwArm64.callReference(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64Bytes",
                        PlayerActivity.class, byte[].class,
                        new Class<?>[] {byte[].class}, new Object[] {new byte[] {1, 2, -3}});
                String utf16 = AfwArm64.callReference(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64Utf16",
                        PlayerActivity.class, String.class,
                        new Class<?>[] {String.class}, new Object[] {"ab"});
                if (objects == null || objects.length != 2 || objects[0] != original ||
                        objects[1] != null || bytes == null || bytes.length != 3 ||
                        bytes[0] != 1 || bytes[1] != -7 || bytes[2] != -3 ||
                        utf16 == null || utf16.length() != 3 || utf16.charAt(0) != 0x05d0 ||
                        utf16.charAt(1) != 0x05d1 || utf16.charAt(2) != 0) {
                    Log.e(TAG, "ARM64 expanded JNI slot result mismatch");
                    return "RAW_SLOT_ERR";
                }
                boolean wrongArrayRejected = false;
                try {
                    AfwArm64.callTyped(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64WrongArray",
                            PlayerActivity.class, int.class,
                            new Class<?>[] {Object.class}, new Object[] {original});
                } catch (IllegalStateException expected) {
                    wrongArrayRejected = true;
                }
                if (!wrongArrayRejected) return "RAW_SLOT_TYPE_ERR";
                Log.i(TAG, "ARM64 JNI slots: class, identity, object arrays, bytes, UTF16, wrong type PASS");
                byte[] leaseInput = {1, 2};
                Object leaseResult = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64ByteLeases",
                        PlayerActivity.class, int.class,
                        new Class<?>[] {byte[].class, byte[].class},
                        new Object[] {leaseInput, new byte[0]});
                if (!Integer.valueOf(42).equals(leaseResult) ||
                        leaseInput[0] != 11 || leaseInput[1] != -9)
                    return "RAW_BYTE_LEASE_ERR:" + leaseResult;
                byte[] wrongLeaseInput = {3}, otherLeaseInput = {4};
                boolean wrongLeaseRejected = false;
                try {
                    AfwArm64.callTyped(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64WrongByteLease",
                            PlayerActivity.class, int.class,
                            new Class<?>[] {byte[].class, byte[].class},
                            new Object[] {wrongLeaseInput, otherLeaseInput});
                } catch (IllegalStateException expected) {
                    wrongLeaseRejected = true;
                }
                if (!wrongLeaseRejected || wrongLeaseInput[0] != 3 || otherLeaseInput[0] != 4)
                    return "RAW_BYTE_LEASE_WRONG_OWNER_ERR";
                Log.i(TAG, "ARM64 JNI byte lease lifecycle PASS");
                String[] primitiveKinds = {"Boolean", "Char", "Short", "Int", "Long", "Float", "Double"};
                for (String kind : primitiveKinds) {
                    Object result = AfwArm64.callTyped(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64" + kind + "Leases",
                            PlayerActivity.class, int.class, new Class<?>[0], new Object[0]);
                    if (!Integer.valueOf(42).equals(result))
                        return "RAW_PRIMITIVE_LEASE_ERR:" + kind + ":" + result;
                }
                Log.i(TAG, "ARM64 JNI all primitive array leases PASS");
                String[] criticalKinds = {"Boolean", "Byte", "Char", "Short", "Int", "Long", "Float", "Double"};
                Object[] criticalArrays = {new boolean[] {true}, new byte[] {-17}, new char[] {0x1234},
                        new short[] {-1234}, new int[] {1234567}, new long[] {0x123456789abcdefL},
                        new float[] {1.25f}, new double[] {-1.25}};
                String criticalSymbol = "Java_com_afw_sample_PlayerActivity_nativeArm64Critical";
                for (int ci = 0; ci < criticalKinds.length; ci++) {
                    Object arr = criticalArrays[ci];
                    Object originalValue = java.lang.reflect.Array.get(arr, 0);
                    Object criticalResult = AfwArm64.callTyped(h, criticalSymbol + criticalKinds[ci],
                            PlayerActivity.class, int.class, new Class<?>[] {arr.getClass()}, new Object[] {arr});
                    if (!Integer.valueOf(42).equals(criticalResult) ||
                            !originalValue.equals(java.lang.reflect.Array.get(arr, 0)))
                        return "RAW_CRITICAL_ERR:" + criticalKinds[ci] + ":" + criticalResult;
                }
                int[] nestedCritical = {7};
                Object nestedResult = AfwArm64.callTyped(h, criticalSymbol + "Nested",
                        PlayerActivity.class, int.class, new Class<?>[] {int[].class, byte[].class},
                        new Object[] {nestedCritical, new byte[0]});
                if (!Integer.valueOf(42).equals(nestedResult) || nestedCritical[0] != 7)
                    return "RAW_CRITICAL_NESTED_ERR";
                boolean wrongCriticalFamily = false, wrongCriticalType = false;
                try {
                    AfwArm64.callTyped(h, criticalSymbol + "WrongFamily", PlayerActivity.class,
                            int.class, new Class<?>[] {int[].class}, new Object[] {nestedCritical});
                } catch (IllegalStateException expected) { wrongCriticalFamily = true; }
                try {
                    AfwArm64.callTyped(h, criticalSymbol + "WrongType", PlayerActivity.class,
                            int.class, new Class<?>[] {Object.class}, new Object[] {new Object[1]});
                } catch (IllegalStateException expected) { wrongCriticalType = true; }
                if (!wrongCriticalFamily || !wrongCriticalType || nestedCritical[0] != 7)
                    return "RAW_CRITICAL_REJECTION_ERR";
                Log.i(TAG, "ARM64 JNI primitive critical leases PASS");
                String stringSymbol = "Java_com_afw_sample_PlayerActivity_nativeArm64String";
                String stringInput = new String(new char[] {'A', 0, 0x05d0});
                String surrogateInput = new String(new char[] {0xd83d, 0xde00});
                Object stringResult = AfwArm64.callTyped(h, stringSymbol + "Leases",
                        PlayerActivity.class, int.class,
                        new Class<?>[] {String.class, String.class, String.class},
                        new Object[] {stringInput, "", surrogateInput});
                if (!Integer.valueOf(42).equals(stringResult))
                    return "RAW_STRING_LEASE_ERR:" + stringResult;
                for (int sm = 0; sm < 2; ++sm) {
                    boolean rejected = false;
                    try {
                        AfwArm64.callTyped(h, stringSymbol + "WrongRelease", PlayerActivity.class,
                                int.class, new Class<?>[] {String.class, String.class, int.class},
                                new Object[] {stringInput, new String(stringInput), sm});
                    } catch (IllegalStateException expected) { rejected = true; }
                    if (!rejected) return "RAW_STRING_RELEASE_ERR:" + sm;
                }
                boolean stringBounds = false;
                try {
                    AfwArm64.callTyped(h, stringSymbol + "Bounds", PlayerActivity.class,
                            int.class, new Class<?>[] {String.class}, new Object[] {stringInput});
                } catch (StringIndexOutOfBoundsException expected) { stringBounds = true; }
                if (!stringBounds) return "RAW_STRING_BOUNDS_ERR";
                Log.i(TAG, "ARM64 JNI string lease lifecycle PASS");
                java.nio.ByteBuffer direct = java.nio.ByteBuffer.allocateDirect(16)
                        .order(java.nio.ByteOrder.nativeOrder());
                direct.put(0, (byte)11);
                direct.put(4, (byte)22);
                java.nio.IntBuffer typed = direct.asIntBuffer();
                direct.position(4);
                direct.limit(12);
                java.nio.ByteBuffer directSlice = direct.slice();
                java.nio.ByteBuffer heap = java.nio.ByteBuffer.allocate(16);
                String directSymbol = "Java_com_afw_sample_PlayerActivity_nativeArm64Direct";
                Object directResult = AfwArm64.callTyped(h, directSymbol + "Buffers",
                        PlayerActivity.class, int.class,
                        new Class<?>[] {java.nio.ByteBuffer.class, java.nio.ByteBuffer.class,
                                java.nio.ByteBuffer.class, java.nio.IntBuffer.class},
                        new Object[] {direct, directSlice, heap, typed});
                direct.clear();
                if (!Integer.valueOf(42).equals(directResult) || direct.get(5) != 77 ||
                        direct.get(15) != 99 || typed.get(2) != 0x12345678)
                    return "RAW_DIRECT_BUFFER_ERR:" + directResult;
                Object directWrong = AfwArm64.callTyped(h, directSymbol + "WrongType",
                        PlayerActivity.class, int.class, new Class<?>[] {Object.class},
                        new Object[] {"not a buffer"});
                if (!Integer.valueOf(42).equals(directWrong)) return "RAW_DIRECT_WRONG_TYPE_ERR";
                Log.i(TAG, "ARM64 JNI direct buffer access PASS");
                java.nio.ByteBuffer directView = AfwArm64.callReference(h, directSymbol + "View",
                        PlayerActivity.class, java.nio.ByteBuffer.class,
                        new Class<?>[] {java.nio.ByteBuffer.class}, new Object[] {direct});
                if (directView == null || !directView.isDirect() || directView.capacity() != 5 ||
                        directView.get(0) != 81 || directView.order() != java.nio.ByteOrder.BIG_ENDIAN)
                    return "RAW_DIRECT_VIEW_ERR";
                directView.put(1, (byte)66);
                if (direct.get(4) != 66) return "RAW_DIRECT_VIEW_ALIAS_ERR";
                direct.put(7, (byte)55);
                if (directView.get(4) != 55) return "RAW_DIRECT_VIEW_COPY_ERR";
                Log.i(TAG, "ARM64 JNI bounded direct buffer view PASS");
                Bitmap nativeBitmap = Bitmap.createBitmap(2, 1, Bitmap.Config.ARGB_8888);
                nativeBitmap.setPixel(0, 0, 0x80402010);
                int nativeBitmapGen = nativeBitmap.getGenerationId();
                String bitmapSymbol = "Java_com_afw_sample_PlayerActivity_nativeArm64Bitmap";
                Object abandoned = AfwArm64.callTyped(h, bitmapSymbol + "Abandon",
                        PlayerActivity.class, int.class, new Class<?>[] {Bitmap.class},
                        new Object[] {nativeBitmap});
                if (!Integer.valueOf(42).equals(abandoned) ||
                        nativeBitmap.getPixel(0, 0) != 0x80402010 ||
                        nativeBitmap.getGenerationId() != nativeBitmapGen)
                    return "RAW_BITMAP_ABANDON_ERR:" + abandoned;
                Object pixelResult = AfwArm64.callTyped(h, bitmapSymbol + "Pixels",
                        PlayerActivity.class, int.class, new Class<?>[] {Bitmap.class},
                        new Object[] {nativeBitmap});
                if (!Integer.valueOf(42).equals(pixelResult) ||
                        nativeBitmap.getPixel(0, 0) != 0xff112233 ||
                        nativeBitmap.getPixel(1, 0) != 0x80ff0000 ||
                        nativeBitmap.getGenerationId() == nativeBitmapGen)
                    return "RAW_BITMAP_PIXELS_ERR:" + pixelResult;
                Bitmap opaqueBitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
                opaqueBitmap.setPixel(0, 0, 0x80402010);
                opaqueBitmap.setHasAlpha(false);
                Object opaqueResult = AfwArm64.callTyped(h, bitmapSymbol + "Opaque",
                        PlayerActivity.class, int.class, new Class<?>[] {Bitmap.class},
                        new Object[] {opaqueBitmap});
                if (!Integer.valueOf(42).equals(opaqueResult) ||
                        opaqueBitmap.getPixel(0, 0) != 0xff112233)
                    return "RAW_BITMAP_OPAQUE_ERR:" + opaqueResult;
                Bitmap immutableBitmap = nativeBitmap.copy(Bitmap.Config.ARGB_8888, false);
                Bitmap unsupportedBitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.RGB_565);
                Bitmap recycledBitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
                recycledBitmap.recycle();
                Bitmap[] rejectedBitmaps = {immutableBitmap, unsupportedBitmap, recycledBitmap};
                for (int bi = 0; bi < rejectedBitmaps.length; bi++) {
                    Object rejected = AfwArm64.callTyped(h, bitmapSymbol + "Reject",
                            PlayerActivity.class, int.class,
                            new Class<?>[] {Bitmap.class, int.class},
                            new Object[] {rejectedBitmaps[bi], bi == 0 ? 1 : 0});
                    if (!Integer.valueOf(42).equals(rejected))
                        return "RAW_BITMAP_REJECT_ERR:" + bi + ":" + rejected;
                }
                Log.i(TAG, "ARM64 JNI bitmap pixel lifecycle PASS");
                String slice = AfwArm64.callReference(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64MethodA",
                        PlayerActivity.class, String.class,
                        new Class<?>[] {String.class}, new Object[] {original});
                Object fpMethod = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64MethodDouble",
                        PlayerActivity.class, double.class,
                        new Class<?>[] {Object.class}, new Object[] {Double.valueOf(-2.75)});
                StringBuilder builder = new StringBuilder("abcdef");
                Object voidMethod = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64MethodVoid",
                        PlayerActivity.class, void.class,
                        new Class<?>[] {Object.class}, new Object[] {builder});
                if (!"npu".equals(slice) || !Double.valueOf(-2.75).equals(fpMethod) ||
                        voidMethod != null || !"ab".contentEquals(builder))
                    return "RAW_METHOD_ERR";
                boolean badMethodRejected = false;
                try {
                    AfwArm64.callTyped(h, "Java_com_afw_sample_PlayerActivity_nativeArm64MethodWrong",
                            PlayerActivity.class, int.class,
                            new Class<?>[] {String.class}, new Object[] {original});
                } catch (IllegalStateException expected) {
                    badMethodRejected = true;
                }
                boolean methodExceptionPropagated = false;
                try {
                    AfwArm64.callTyped(h, "Java_com_afw_sample_PlayerActivity_nativeArm64MethodThrows",
                            PlayerActivity.class, char.class,
                            new Class<?>[] {String.class}, new Object[] {original});
                } catch (IndexOutOfBoundsException expected) {
                    methodExceptionPropagated = true;
                }
                if (!badMethodRejected || !methodExceptionPropagated) return "RAW_METHOD_ERROR_ERR";
                Log.i(TAG, "ARM64 JNI MethodA: object, int, double, void, bad ABI and Java exception PASS");
                Object parsed = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64StaticParse",
                        PlayerActivity.class, int.class,
                        new Class<?>[] {Class.class, String.class}, new Object[] {Integer.class, "-123"});
                String concatenated = AfwArm64.callReference(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64Concat",
                        PlayerActivity.class, String.class,
                        new Class<?>[] {String.class, Object.class}, new Object[] {original, "-suffix"});
                String staticString = AfwArm64.callReference(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64StaticString",
                        PlayerActivity.class, String.class,
                        new Class<?>[] {Class.class, int.class}, new Object[] {String.class, 42});
                Object equalsNull = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64EqualsNull",
                        PlayerActivity.class, boolean.class,
                        new Class<?>[] {String.class}, new Object[] {original});
                if (!Integer.valueOf(-123).equals(parsed) || !"input-suffix".equals(concatenated) ||
                        !"42".equals(staticString) || !Boolean.FALSE.equals(equalsNull))
                    return "RAW_STATIC_METHOD_ERR";
                boolean badArgumentRejected = false;
                try {
                    AfwArm64.callReference(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64Concat",
                            PlayerActivity.class, String.class,
                            new Class<?>[] {String.class, Object.class},
                            new Object[] {original, Integer.valueOf(1)});
                } catch (IllegalStateException expected) {
                    badArgumentRejected = true;
                }
                boolean wrongStaticRejected = false;
                try {
                    AfwArm64.callTyped(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64WrongStatic",
                            PlayerActivity.class, int.class,
                            new Class<?>[] {Class.class, String.class},
                            new Object[] {Integer.class, "7"});
                } catch (IllegalStateException expected) {
                    wrongStaticRejected = true;
                }
                if (!badArgumentRejected || !wrongStaticRejected) return "RAW_STATIC_ABI_ERR";
                Log.i(TAG, "ARM64 JNI MethodA: static, reference arguments, null and type rejection PASS");
                StringBuilder constructed = (StringBuilder) AfwArm64.callReference(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64Construct",
                        PlayerActivity.class, StringBuilder.class,
                        new Class<?>[] {Class.class, Object.class},
                        new Object[] {StringBuilder.class, "constructed"});
                if (constructed == null || !"constructed".equals(constructed.toString()))
                    return "RAW_CONSTRUCTOR_ERR";
                boolean wrongCtorArgRejected = false;
                try {
                    AfwArm64.callReference(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64Construct",
                            PlayerActivity.class, StringBuilder.class,
                            new Class<?>[] {Class.class, Object.class},
                            new Object[] {StringBuilder.class, Integer.valueOf(7)});
                } catch (IllegalStateException expected) {
                    wrongCtorArgRejected = true;
                }
                boolean wrongCtorAbiRejected = false;
                try {
                    AfwArm64.callTyped(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64WrongConstructor",
                            PlayerActivity.class, void.class,
                            new Class<?>[] {Class.class, Object.class, String.class},
                            new Object[] {StringBuilder.class, constructed, "wrong"});
                } catch (IllegalStateException expected) {
                    wrongCtorAbiRejected = true;
                }
                if (!wrongCtorArgRejected || !wrongCtorAbiRejected ||
                        !"constructed".equals(constructed.toString()))
                    return "RAW_CONSTRUCTOR_ABI_ERR";
                Log.i(TAG, "ARM64 JNI NewObjectA: constructor, reference type and ABI rejection PASS");
                Arm64Derived derived = new Arm64Derived();
                Object nonvirtual = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64Nonvirtual",
                        PlayerActivity.class, int.class,
                        new Class<?>[] {Class.class, Object.class, int.class},
                        new Object[] {Arm64Base.class, derived, 3});
                if (!Integer.valueOf(2313).equals(nonvirtual))
                    return "RAW_NONVIRTUAL_ERR";
                boolean wrongNonvirtualRejected = false;
                try {
                    AfwArm64.callTyped(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64WrongNonvirtual",
                            PlayerActivity.class, int.class,
                            new Class<?>[] {Class.class, Class.class, Object.class},
                            new Object[] {Arm64Base.class, Arm64Derived.class, derived});
                } catch (IllegalStateException expected) {
                    wrongNonvirtualRejected = true;
                }
                if (!wrongNonvirtualRejected) return "RAW_NONVIRTUAL_ABI_ERR";
                Log.i(TAG, "ARM64 JNI NonvirtualA: override bypass and wrong-class rejection PASS");
                Object variadic = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64Variadic",
                        PlayerActivity.class, double.class,
                        new Class<?>[] {String.class}, new Object[] {"input"});
                if (!Double.valueOf(385.0).equals(variadic))
                    return "RAW_VARIADIC_ERR";
                Log.i(TAG, "ARM64 JNI variadic/V: mixed registers, promotions and stack spills PASS");
                Object localRefs = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64LocalRefs",
                        PlayerActivity.class, int.class,
                        new Class<?>[] {Object.class}, new Object[] {original});
                if (!Integer.valueOf(600).equals(localRefs))
                    return "RAW_LOCAL_REF_ERR";
                boolean staleRejected = false;
                try {
                    AfwArm64.callTyped(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64DeletedRef",
                            PlayerActivity.class, boolean.class,
                            new Class<?>[] {Object.class}, new Object[] {original});
                } catch (IllegalStateException expected) {
                    staleRejected = true;
                }
                if (!staleRejected) return "RAW_STALE_REF_ERR";
                Log.i(TAG, "ARM64 JNI local refs: 600 create/delete cycles and stale rejection PASS");
                Object foundClasses = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64FindClass",
                        PlayerActivity.class, boolean.class,
                        new Class<?>[] {Class.class}, new Object[] {PlayerActivity[].class});
                if (!Boolean.TRUE.equals(foundClasses))
                    return "RAW_FIND_CLASS_ERR";
                boolean missingClassRejected = false;
                try {
                    AfwArm64.callReference(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64MissingClass",
                            PlayerActivity.class, Class.class,
                            new Class<?>[0], new Object[0]);
                } catch (NoClassDefFoundError expected) {
                    missingClassRejected = true;
                }
                if (!missingClassRejected) return "RAW_MISSING_CLASS_ERR";
                Log.i(TAG, "ARM64 JNI FindClass: app, array, bootstrap and missing class PASS");
                Object recovered = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64ExceptionRecovery",
                        PlayerActivity.class, int.class,
                        new Class<?>[] {String.class}, new Object[] {"input"});
                if (!Integer.valueOf(5).equals(recovered))
                    return "RAW_EXCEPTION_RECOVERY_ERR";
                boolean throwNewPropagated = false;
                try {
                    AfwArm64.callTyped(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64ThrowNew",
                            PlayerActivity.class, void.class,
                            new Class<?>[0], new Object[0]);
                } catch (IllegalArgumentException expected) {
                    throwNewPropagated = "native propagation".equals(expected.getMessage());
                }
                if (!throwNewPropagated) return "RAW_THROW_NEW_ERR";
                Log.i(TAG, "ARM64 JNI exceptions: inspect, clear, rethrow, recover and propagate PASS");
                Object[] arrayKinds = {new Object[1], new boolean[2], new byte[3],
                        new char[4], new short[5], new int[6], new long[7],
                        new float[8], new double[9]};
                Object arrayChecks = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64ArrayTypes",
                        PlayerActivity.class, int.class,
                        new Class<?>[] {Object[].class}, new Object[] {arrayKinds});
                if (!Integer.valueOf(144).equals(arrayChecks))
                    return "RAW_ARRAY_TYPES_ERR";
                Log.i(TAG, "ARM64 JNI bootstrap array types: 144 checks PASS");
                Object globalSaved = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64GlobalSave",
                        PlayerActivity.class, boolean.class,
                        new Class<?>[] {Object.class}, new Object[] {original});
                if (!Boolean.TRUE.equals(globalSaved)) return "RAW_GLOBAL_SAVE_ERR";
                Object globalValue = AfwArm64.callReference(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64GlobalGet",
                        PlayerActivity.class, Object.class,
                        new Class<?>[] {Object.class}, new Object[] {original});
                if (globalValue != original) return "RAW_GLOBAL_GET_ERR";
                AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64GlobalDelete",
                        PlayerActivity.class, void.class, new Class<?>[0], new Object[0]);
                boolean staleGlobalRejected = false;
                try {
                    AfwArm64.callTyped(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64GlobalStale",
                            PlayerActivity.class, boolean.class,
                            new Class<?>[] {Object.class}, new Object[] {original});
                } catch (IllegalStateException expected) {
                    staleGlobalRejected = true;
                }
                if (!staleGlobalRejected) return "RAW_GLOBAL_STALE_ERR";
                Log.i(TAG, "ARM64 JNI GlobalRef: cross-call identity, argument, return and deletion PASS");
                Arm64Fields fieldProbe = new Arm64Fields();
                Object fieldChecks = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64Fields",
                        PlayerActivity.class, int.class,
                        new Class<?>[] {Object.class, String.class},
                        new Object[] {fieldProbe, original});
                if (!Integer.valueOf(18).equals(fieldChecks) ||
                        fieldProbe.vInt != -987654 || Arm64Fields.sInt != -987654 ||
                        fieldProbe.vObject != original || Arm64Fields.sObject != original ||
                        fieldProbe.vFloat != -1.25f || Arm64Fields.sDouble != 3.125)
                    return "RAW_FIELD_ERR";
                boolean wrongFieldRejected = false;
                try {
                    AfwArm64.callTyped(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64WrongField",
                            PlayerActivity.class, void.class,
                            new Class<?>[] {Object.class}, new Object[] {fieldProbe});
                } catch (IllegalStateException expected) {
                    wrongFieldRejected = true;
                }
                boolean wrongFieldObjectRejected = false;
                try {
                    AfwArm64.callTyped(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64WrongFieldObject",
                            PlayerActivity.class, void.class,
                            new Class<?>[] {Object.class, Object.class},
                            new Object[] {fieldProbe, Integer.valueOf(9)});
                } catch (IllegalStateException expected) {
                    wrongFieldObjectRejected = true;
                }
                if (!wrongFieldRejected || !wrongFieldObjectRejected ||
                        fieldProbe.vInt != -987654 || fieldProbe.vObject != original)
                    return "RAW_FIELD_ABI_ERR";
                Log.i(TAG, "ARM64 JNI fields: 18 static/instance types, wrong ABI and reference rejection PASS");
                Object savedMembers = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64SaveMembers",
                        PlayerActivity.class, boolean.class,
                        new Class<?>[] {String.class, Object.class},
                        new Object[] {original, fieldProbe});
                if (!Boolean.TRUE.equals(savedMembers)) return "RAW_MEMBER_SAVE_ERR";
                String suffix = new String("-cached");
                String memberResult = AfwArm64.callReference(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64UseMembers",
                        PlayerActivity.class, String.class,
                        new Class<?>[] {String.class, String.class, Object.class},
                        new Object[] {original, suffix, fieldProbe});
                if (!(original + suffix).equals(memberResult) || fieldProbe.vInt != 2468 ||
                        Arm64Fields.sInt != 1357 || fieldProbe.vObject != suffix)
                    return "RAW_MEMBER_USE_ERR";
                boolean wrongMemberRejected = false, forgedMemberRejected = false;
                try {
                    AfwArm64.callTyped(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64MisuseMember",
                            PlayerActivity.class, int.class,
                            new Class<?>[] {Object.class}, new Object[] {original});
                } catch (IllegalStateException expected) {
                    wrongMemberRejected = true;
                }
                try {
                    AfwArm64.callTyped(h,
                            "Java_com_afw_sample_PlayerActivity_nativeArm64ForgedMember",
                            PlayerActivity.class, int.class,
                            new Class<?>[] {Object.class}, new Object[] {fieldProbe});
                } catch (IllegalStateException expected) {
                    forgedMemberRejected = true;
                }
                if (!wrongMemberRejected || !forgedMemberRejected)
                    return "RAW_MEMBER_VALIDATION_ERR";
                Log.i(TAG, "ARM64 JNI persistent IDs: cross-call method, fields, duplicate lookup and rejection PASS");
                Object wrongOwner = AfwArm64.callTyped(h,
                        "Java_com_afw_sample_PlayerActivity_nativeArm64WrongUnregister",
                        PlayerActivity.class, int.class, new Class<?>[0], new Object[0]);
                if (!Integer.valueOf(-1).equals(wrongOwner) || Arm64Registered.zero() != 314)
                    return "RAW_UNREGISTER_OWNER_ERR";
                if (Arm64SecondRegistered.secondA() != 765 ||
                        Arm64SecondRegistered.secondB(10) != 442)
                    return "RAW_MULTI_REGISTER_ERR";
                for (int index = 0; index < 288; ++index) {
                    String name = "probe" + (index < 100 ? "0" : "") +
                            (index < 10 ? "0" : "") + index;
                    Object result = Arm64LargeRegistered.class.getDeclaredMethod(name, int.class)
                            .invoke(null, index);
                    if (!Integer.valueOf(index + 288).equals(result))
                        return "RAW_LARGE_REGISTER_ERR";
                }
                Log.i(TAG, "ARM64 JNI RegisterNatives: 288-entry batch all calls PASS");
                Log.i(TAG, "ARM64 JNI RegisterNatives: multiple batches across three classes PASS");
                if (Arm64Registered.retire() != 1234) return "RAW_UNREGISTER_ACTIVE_ERR";
                boolean retiredRejected = false;
                try {
                    Arm64Registered.zero();
                } catch (UnsatisfiedLinkError expected) {
                    retiredRejected = true;
                }
                boolean secondRetired = false;
                try {
                    Arm64SecondRegistered.secondA();
                } catch (UnsatisfiedLinkError expected) {
                    secondRetired = true;
                }
                boolean largeRetired = false;
                try {
                    Arm64LargeRegistered.probe287(0);
                } catch (UnsatisfiedLinkError expected) {
                    largeRetired = true;
                }
                if (!largeRetired || !secondRetired || !retiredRejected || AfwArm64.unload(h) != 0 || Arm64Registered.unloadCount != 1)
                    return "RAW_UNREGISTER_UNLOAD_ERR";
                h = -1;
                int again = AfwArm64.loadLibrary("arm64_jni", PlayerActivity.class);
                if (again <= 0) return "RAW_UNREGISTER_RELOAD_ERR";
                h = again;
                if (Arm64Registered.zero() != 314 || Arm64Registered.retire() != 1234 ||
                        AfwArm64.unload(h) != 0 || Arm64Registered.unloadCount != 2)
                    return "RAW_UNREGISTER_REBIND_ERR";
                h = -1;
                Log.i(TAG, "ARM64 JNI UnregisterNatives: ownership, active retirement, unload and rebind PASS");
                Log.i(TAG, "ARM64 JNI OnUnload: busy refusal, persistent state cleanup and exactly once per load PASS");
                // Use ordinary Android APIs and direct native declarations.
                // No explicit AfwArm64 load or call is involved in this slice.
                System.loadLibrary("arm64_jni");
                if (Arm64Registered.zero() != 314 || registered.plus(2) != 42 ||
                        Arm64Registered.unloadCount != 2)
                    return "RAW_AUTOMATIC_NATIVE_ERR";
                Arm64Registered.flag = 0;
                Arm64Registered.setFlag();
                System.loadLibrary("arm64_jni");
                if (Arm64Registered.flag != 99 || Arm64Registered.zero() != 314)
                    return "RAW_AUTOMATIC_DUPLICATE_ERR";
                boolean missingRejected = false;
                try {
                    System.loadLibrary("afw_missing_library_probe");
                } catch (UnsatisfiedLinkError expected) {
                    missingRejected = true;
                }
                if (!missingRejected) return "RAW_AUTOMATIC_MISSING_ERR";
                Log.i(TAG, "ARM64 System.loadLibrary: direct registered calls, duplicate load and missing rejection PASS");
                if (Arm64Registered.zero() != 314 || Arm64Registered.namedOnly(5) != 82)
                    return "RAW_MIXED_EXPORT_ERR";
                Log.i(TAG, "ARM64 named JNI exports: mixed explicit and named class binding PASS");
                if (Arm64Exports.add_one(41) != 42 ||
                        Arm64Exports.overloaded(42) != 142 ||
                        Arm64Exports.overloaded(0x100000000L) != 0x1000000c8L ||
                        new Arm64Exports().arrayLength(new int[7]) != 7)
                    return "RAW_AUTOMATIC_EXPORT_ERR";
                Log.i(TAG, "ARM64 named JNI exports: nested class, underscore, overloads and array descriptor PASS");
                if (Arm64ManyExports.probe0() != 1000 ||
                        Arm64ManyExports.probe1() != 1001 ||
                        Arm64ManyExports.probe2() != 1002 ||
                        Arm64ManyExports.probe3() != 1003 ||
                        Arm64ManyExports.probe4() != 1004 ||
                        Arm64ManyExports.probe5() != 1005 ||
                        Arm64ManyExports.probe6() != 1006 ||
                        Arm64ManyExports.probe7() != 1007 ||
                        Arm64ManyExports.probe8() != 1008 ||
                        Arm64ManyExports.probe9() != 1009 ||
                        Arm64ManyExports.probe10() != 1010 ||
                        Arm64ManyExports.probe11() != 1011 ||
                        Arm64ManyExports.probe12() != 1012 ||
                        Arm64ManyExports.probe13() != 1013 ||
                        Arm64ManyExports.probe14() != 1014 ||
                        Arm64ManyExports.probe15() != 1015 ||
                        Arm64ManyExports.probe16() != 1016 ||
                        Arm64ManyExports.probe17() != 1017 ||
                        Arm64ManyExports.probe18() != 1018 ||
                        Arm64ManyExports.probe19() != 1019)
                    return "RAW_AUTOMATIC_MANY_EXPORTS_ERR";
                Log.i(TAG, "ARM64 named JNI exports: 20-method class PASS");
                // Also exercise absolute System.load and idempotence of the
                // same library already loaded via System.loadLibrary.
                String automaticPath = com.afw.AfwLauncher.getArm64LibPath("arm64_jni");
                if (automaticPath == null) return "RAW_AUTO_ABSOLUTE_PATH_ERR";
                System.load(automaticPath);
                if (Arm64Registered.flag != 99 || Arm64Registered.unloadCount != 2 ||
                        Arm64Registered.zero() != 314)
                    return "RAW_AUTO_ABSOLUTE_DUPLICATE_ERR";
                int[] autoArray = {1234567};
                if (Arm64Exports.criticalInt(autoArray) != 42 || autoArray[0] != 1234567 ||
                        Arm64Exports.stringLeases(stringInput, "", surrogateInput) != 42)
                    return "RAW_AUTO_JNI_LEASE_ERR";
                java.nio.ByteBuffer autoOwner = java.nio.ByteBuffer.allocateDirect(16);
                java.nio.ByteBuffer autoView = Arm64Exports.directView(autoOwner);
                if (autoView == null || autoView.capacity() != 5 || autoView.get(0) != 81)
                    return "RAW_AUTO_DIRECT_VIEW_ERR";
                autoView.put(1, (byte)54);
                if (autoOwner.get(4) != 54) return "RAW_AUTO_DIRECT_ALIAS_ERR";
                boolean autoBadLease = false;
                try {
                    Arm64Exports.wrongStringRelease(stringInput, new String(stringInput));
                } catch (IllegalStateException expected) { autoBadLease = true; }
                if (!autoBadLease || Arm64Registered.zero() != 314)
                    return "RAW_AUTO_JNI_RECOVERY_ERR";
                Log.i(TAG, "ARM64 automatic JNI leases and absolute load PASS");
                int zlibResult = Arm64Exports.zlibRoundtrip();
                if (zlibResult != 42) return "RAW_NDK_ZLIB_ERR:" + zlibResult;
                Log.i(TAG, "ARM64 real NDK zlib dependency and callbacks PASS");
                return (tag != null ? tag : "NULL") + ":" + sum;
            } finally {
                if (h > 0) AfwArm64.unload(h);
            }
        } catch (Throwable t) {
            Log.e(TAG, "ARM64 test failed", t);
            return "ERR:" + t.getClass().getSimpleName();
        }
    }

    private String testBinderParcel() {
        Binder echo = new Binder("com.afw.IEcho") {
            @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                if (code == IBinder.FIRST_CALL_TRANSACTION) {
                    String s = data.readString();
                    int n = data.readInt();
                    reply.writeString(s + ":" + (n * 2));
                    return true;
                }
                return false;
            }
        };
        Parcel req = Parcel.obtain();
        Parcel rep = Parcel.obtain();
        req.writeString("IPC");
        req.writeInt(21);
        boolean ok = echo.transact(IBinder.FIRST_CALL_TRANSACTION, req, rep, 0);
        String out = rep.readString();
        req.recycle();
        rep.recycle();
        return (ok && "IPC:42".equals(out)) ? "OK" : ("FAIL:" + out);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mMainHandler = new Handler(Looper.getMainLooper());
        mDspVersion = nativeDspVersion();

        // 1. AssetManager text + WIC PNG decode
        try (InputStream in = getAssets().open("info.txt");
             BufferedReader br = new BufferedReader(new InputStreamReader(in))) {
            String line = br.readLine();
            if (line != null && !line.isEmpty()) mAssetInfo = line.trim();
        } catch (Throwable t) {
            Log.e(TAG, "Failed reading assets/info.txt", t);
        }
        try (InputStream in = getAssets().open("cover.png")) {
            mCoverBmp = BitmapFactory.decodeStream(in);
        } catch (Throwable t) {
            Log.e(TAG, "Failed decoding assets/cover.png", t);
        }

        // 2. Real Winsock2 TCP/HTTP loopback inside ART
        mNetStatus = runLoopbackHttpSelfTest();

        // 3. Real Media Foundation audio decode via MediaPlayer
        mMfDurationMs = testMediaFoundationDecode();

        // 4. Genuine ARM64 (arm64-v8a) JNI library executed in-process
        mArm64Status = testArm64NativeLib();

        // 5. Win32 ClipboardManager, Binder/Parcel, LiveData, microG/GMS
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("test", "AFW-CLIP-OK"));
            ClipData cd = cm.getPrimaryClip();
            mClipStatus = (cd != null && cd.getItemCount() > 0) ? String.valueOf(cd.getItemAt(0).getText()) : "EMPTY";
        }
        mParcelStatus = testBinderParcel();
        mGmsStatus = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this);
        MutableLiveData<String> live = new MutableLiveData<>();
        live.observe(this, new Observer<String>() {
            @Override public void onChanged(String v) { mLiveStatus = v; }
        });
        live.setValue("OK");

        // 6. SQLiteDatabase + ContentResolver/MediaStore
        SynthDb helper = new SynthDb(this);
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("name", "AFW Demo Track");
        db.insert("tracks", null, cv);
        try (Cursor c = db.query("tracks", null, null, null, null, null, null)) {
            mDbRows = c.getCount();
        }
        try (Cursor mc = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, null, null, null, null)) {
            mMediaStoreCount = mc != null ? mc.getCount() : 0;
        }

        SharedPreferences prefs = getSharedPreferences("synth_prefs", Context.MODE_PRIVATE);
        mNoteIdx = prefs.getInt("note_idx", 0) % NOTE_NAMES.length;
        int prevLaunches = prefs.getInt("launch_count", 0);
        prefs.edit().putInt("launch_count", prevLaunches + 1).apply();

        String multiDexBadge = MultiDexHelper.badge();
        android.net.ConnectivityManager connMgr = (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        boolean wifiUp = (connMgr != null && connMgr.getActiveNetworkInfo() != null && connMgr.getActiveNetworkInfo().isConnected());

        int pngW = mCoverBmp != null ? mCoverBmp.getWidth() : 0;
        int pngH = mCoverBmp != null ? mCoverBmp.getHeight() : 0;
        Log.i(TAG, "[SAMPLE_APK] BOOT dsp=" + mDspVersion +
                   " asset=\"" + mAssetInfo + "\"" +
                   " png=" + pngW + "x" + pngH +
                   " http=" + mNetStatus +
                   " mf_ms=" + mMfDurationMs +
                   " arm64=" + mArm64Status +
                   " clip=" + mClipStatus +
                   " parcel=" + mParcelStatus +
                   " live=" + mLiveStatus +
                   " gms=" + mGmsStatus +
                   " multidex=" + multiDexBadge +
                   " wifi=" + wifiUp +
                   " db_rows=" + mDbRows +
                   " music_files=" + mMediaStoreCount +
                   " launches=" + (prevLaunches + 1));

        // Build modern dark-themed Android View hierarchy (TrueType Hebrew+English + Waveform + GLES2 3D)
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0F172A);
        root.setPadding(20, 18, 20, 18);

        TextView title = new TextView(this);
        title.setText("AFW Music Synth | \u05E0\u05D2\u05DF \u05DE\u05D5\u05D6\u05D9\u05E7\u05D4");
        title.setTextSize(22f);
        title.setTextColor(0xFFF8FAFC);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(title, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView sub = new TextView(this);
        sub.setText("ARM64:" + mArm64Status + " | HTTP:" + mNetStatus + " | PNG:" + pngW + "x" + pngH);
        sub.setTextSize(12f);
        sub.setTextColor(0xFF94A3B8);
        sub.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.setMargins(0, 4, 0, 12);
        root.addView(sub, subLp);

        WaveformView wave = new WaveformView(this, this);
        LinearLayout.LayoutParams waveLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 145);
        waveLp.setMargins(0, 0, 0, 10);
        root.addView(wave, waveLp);

        GLSurfaceView glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        glView.setRenderer(new TriangleRenderer());
        LinearLayout.LayoutParams glLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 110);
        glLp.setMargins(0, 0, 0, 12);
        root.addView(glView, glLp);

        mStatusText = new TextView(this);
        mStatusText.setTextSize(16f);
        mStatusText.setTextColor(0xFF38BDF8);
        mStatusText.setTypeface(Typeface.DEFAULT_BOLD);
        mStatusText.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.setMargins(0, 0, 0, 12);
        root.addView(mStatusText, stLp);

        mNextNoteBtn = new Button(this);
        mNextNoteBtn.setId(1001);
        mNextNoteBtn.setText("Next Note (C4 -> E4)");
        mNextNoteBtn.setBackgroundColor(0xFF3B82F6);
        mNextNoteBtn.setTextSize(16f);
        mNextNoteBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                mTapCount++;
                mNoteIdx = (mNoteIdx + 1) % NOTE_NAMES.length;
                getSharedPreferences("synth_prefs", Context.MODE_PRIVATE)
                    .edit().putInt("note_idx", mNoteIdx).putInt("taps", mTapCount).apply();
                updateLabels();
                Log.i(TAG, "[SAMPLE_APK] BUTTON_CLICKED taps=" + mTapCount +
                           " note=" + NOTE_NAMES[mNoteIdx]);
            }
        });
        LinearLayout.LayoutParams btn1Lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 54);
        btn1Lp.setMargins(0, 0, 0, 10);
        root.addView(mNextNoteBtn, btn1Lp);

        mPlayPauseBtn = new Button(this);
        mPlayPauseBtn.setId(1002);
        mPlayPauseBtn.setText("Pause Audio");
        mPlayPauseBtn.setBackgroundColor(0xFF10B981);
        mPlayPauseBtn.setTextSize(16f);
        mPlayPauseBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                mPlaying = !mPlaying;
                updateLabels();
            }
        });
        LinearLayout.LayoutParams btn2Lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 50);
        btn2Lp.setMargins(0, 0, 0, 14);
        root.addView(mPlayPauseBtn, btn2Lp);

        TextView volLbl = new TextView(this);
        volLbl.setText("Volume");
        volLbl.setTextSize(14f);
        volLbl.setTextColor(0xFFCBD5E1);
        root.addView(volLbl, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        SeekBar volBar = new SeekBar(this);
        volBar.setMax(100);
        volBar.setProgress(80);
        volBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                mVolume = p / 100f;
                if (mTrack != null) mTrack.setVolume(mVolume);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 38);
        sbLp.setMargins(0, 4, 0, 10);
        root.addView(volBar, sbLp);

        TextView footer = new TextView(this);
        footer.setText("Android 14 ART | GLES2 | ARM64 | Winsock2 | Zero VM");
        footer.setTextSize(12f);
        footer.setTextColor(0xFF64748B);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(footer, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        updateLabels();
        setContentView(root);
        startAudioEngine();
    }

    private void updateLabels() {
        int nextIdx = (mNoteIdx + 1) % NOTE_NAMES.length;
        mStatusText.setText("Note: " + NOTE_NAMES[mNoteIdx] + " (" + NOTE_FREQS[mNoteIdx] +
                            " Hz) | Taps: " + mTapCount);
        mNextNoteBtn.setText("Next Note (" + NOTE_NAMES[mNoteIdx] + " -> " + NOTE_NAMES[nextIdx] + ")");
        mPlayPauseBtn.setText(mPlaying ? "Pause Audio" : "Play Audio");
        mPlayPauseBtn.setBackgroundColor(mPlaying ? 0xFF10B981 : 0xFFF59E0B);
    }

    private void startAudioEngine() {
        final int rate = 44100;
        int minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        mTrack = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO,
                                AudioFormat.ENCODING_PCM_16BIT, minBuf, AudioTrack.MODE_STREAM);
        mTrack.setVolume(mVolume);
        mTrack.play();

        mAudioThread = new Thread(new Runnable() {
            @Override public void run() {
                short[] chunk = new short[1024];
                double phase = 0.0;
                while (mAlive) {
                    if (mPlaying) {
                        phase = nativeSynthWave(chunk, NOTE_FREQS[mNoteIdx], phase, rate);
                        short[] vis = new short[256];
                        System.arraycopy(chunk, 0, vis, 0, vis.length);
                        mLastWave = vis;
                        int w = mTrack.write(chunk, 0, chunk.length);
                        if (w > 0) mPcmSamplesWritten += w;
                    }
                    try { Thread.sleep(20); } catch (InterruptedException ignored) {}
                }
            }
        }, "AFW-SynthAudio");
        mAudioThread.start();
    }

    @Override
    protected void onDestroy() {
        mAlive = false;
        if (mAudioThread != null) {
            try { mAudioThread.join(500); } catch (InterruptedException ignored) {}
        }
        if (mTrack != null) {
            mTrack.stop();
            mTrack.release();
            mTrack = null;
        }
        SharedPreferences prefs = getSharedPreferences("synth_prefs", Context.MODE_PRIVATE);
        int savedTaps = prefs.getInt("taps", -1);
        Log.i(TAG, "[SAMPLE_APK] SUMMARY dsp=" + mDspVersion +
                   " asset=" + mAssetInfo +
                   " taps=" + mTapCount +
                   " saved_taps=" + savedTaps +
                   " http=" + mNetStatus +
                   " mf_ms=" + mMfDurationMs +
                   " arm64=" + mArm64Status +
                   " gles=" + (mGlFrames > 0 ? "OK" : "NONE") +
                   " gl_frames=" + mGlFrames +
                   " clip=" + mClipStatus +
                   " parcel=" + mParcelStatus +
                   " live=" + mLiveStatus +
                   " gms=" + mGmsStatus +
                   " db_rows=" + mDbRows +
                   " pcm_samples=" + mPcmSamplesWritten);
        super.onDestroy();
    }
}
