import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.PowerManager;
import android.webkit.WebBackForwardList;
import android.webkit.WebSettings;
import android.webkit.WebView;
import java.io.File;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Automated AOSP API 34 System Services ABI & Behavior Verification Suite (Stage 76):
 *   1. ConnectivityManager.getNetworkInfo(Network) (AntennaPod NoSuchMethodError regression),
 *      process network binding, NetworkInfo.DetailedState, NetworkCapabilities.
 *   2. PowerManager thermal status listeners, wake-lock support & refcounting, idle/standby queries.
 *   3. ClipboardManager listener dispatch, clearPrimaryClip, getPrimaryClipDescription.
 *   4. DownloadManager real loopback HTTP file download, status/byte progress, Query filtering,
 *      addCompletedDownload & remove.
 *   5. AudioManager callbacks, Bluetooth SCO state, stream mute/volume dB, capture policy.
 *   6. WebView.copyBackForwardList() & WebSettings enums/font families.
 */
public final class AfwServicesTest {
    private static int sPass = 0, sFail = 0;

    private static void check(String what, boolean ok) {
        if (ok) sPass++;
        else {
            sFail++;
            System.err.println("FAIL: " + what);
        }
    }

    private static void testConnectivity() {
        ConnectivityManager cm = new ConnectivityManager();
        Network active = cm.getActiveNetwork();
        check("ConnectivityManager.getActiveNetwork() non-null", active != null);

        // Exact path AntennaPod NetworkUtils.isNetworkCellular() invokes:
        NetworkInfo niByNet = cm.getNetworkInfo(active);
        check("ConnectivityManager.getNetworkInfo(Network) returns connected WIFI",
            niByNet != null && niByNet.isConnected()
            && niByNet.getType() == ConnectivityManager.TYPE_WIFI
            && niByNet.getDetailedState() == NetworkInfo.DetailedState.CONNECTED
            && !niByNet.isRoaming());
        check("ConnectivityManager.getNetworkInfo((Network) null) returns null",
            cm.getNetworkInfo((Network) null) == null);

        NetworkInfo mobileNi = cm.getNetworkInfo(ConnectivityManager.TYPE_MOBILE);
        check("ConnectivityManager.getNetworkInfo(TYPE_MOBILE) reports disconnected",
            mobileNi != null && !mobileNi.isConnected()
            && mobileNi.getDetailedState() == NetworkInfo.DetailedState.DISCONNECTED);

        check("ConnectivityManager unmetered & unrestricted background",
            !cm.isActiveNetworkMetered()
            && cm.getRestrictBackgroundStatus() == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED
            && cm.isDefaultNetworkActive()
            && ConnectivityManager.isNetworkTypeValid(ConnectivityManager.TYPE_WIFI)
            && !ConnectivityManager.isNetworkTypeValid(-1));

        check("ConnectivityManager process binding round-trip",
            cm.bindProcessToNetwork(active) && active.equals(cm.getBoundNetworkForProcess())
            && cm.bindProcessToNetwork(null) && cm.getBoundNetworkForProcess() == null);

        NetworkCapabilities nc = cm.getNetworkCapabilities(active);
        check("NetworkCapabilities has WIFI + INTERNET + NOT_METERED + VALIDATED",
            nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            && !nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            && !nc.hasEnterpriseId(1));
    }

    private static void testPowerManager() {
        PowerManager pm = new PowerManager();
        final AtomicInteger thermalSeen = new AtomicInteger(-1);
        PowerManager.OnThermalStatusChangedListener l = new PowerManager.OnThermalStatusChangedListener() {
            @Override public void onThermalStatusChanged(int status) { thermalSeen.set(status); }
        };
        pm.addThermalStatusListener(l);
        check("PowerManager thermal listener notified with THERMAL_STATUS_NONE",
            thermalSeen.get() == PowerManager.THERMAL_STATUS_NONE
            && pm.getCurrentThermalStatus() == PowerManager.THERMAL_STATUS_NONE);
        pm.removeThermalStatusListener(l);

        PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "afw_test");
        wl.acquire();
        wl.acquire();
        wl.release();
        boolean stillHeld = wl.isHeld();
        wl.release();
        check("PowerManager WakeLock reference-counting works",
            stillHeld && !wl.isHeld()
            && pm.isWakeLockLevelSupported(PowerManager.PARTIAL_WAKE_LOCK)
            && pm.isInteractive() && !pm.isPowerSaveMode() && !pm.isDeviceIdleMode()
            && pm.isIgnoringBatteryOptimizations("com.example.test"));
    }

    private static void testClipboard() {
        ClipboardManager cb = new ClipboardManager();
        final AtomicInteger changes = new AtomicInteger(0);
        ClipboardManager.OnPrimaryClipChangedListener listener = new ClipboardManager.OnPrimaryClipChangedListener() {
            @Override public void onPrimaryClipChanged() { changes.incrementAndGet(); }
        };
        cb.addPrimaryClipChangedListener(listener);
        cb.setText("AFW-Phase76-Clip");
        check("ClipboardManager setText notifies listener and preserves text",
            changes.get() == 1 && "AFW-Phase76-Clip".equals(String.valueOf(cb.getText())) && cb.hasPrimaryClip());
        cb.clearPrimaryClip();
        check("ClipboardManager clearPrimaryClip notifies listener and clears clip",
            changes.get() == 2 && !cb.hasPrimaryClip());
        cb.removePrimaryClipChangedListener(listener);
        cb.setText("quiet");
        check("ClipboardManager removed listener is not called", changes.get() == 2);
    }

    private static void testDownloadManagerRealHttp() throws Exception {
        final byte[] payload = "AFW-DownloadManager-Real-HTTP-Payload-2026".getBytes(StandardCharsets.UTF_8);
        final ServerSocket ss = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        final int port = ss.getLocalPort();
        Thread srv = new Thread(new Runnable() {
            @Override public void run() {
                try (Socket s = ss.accept()) {
                    s.setSoTimeout(3000);
                    byte[] req = new byte[1024];
                    s.getInputStream().read(req);
                    String hdr = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: "
                            + payload.length + "\r\nConnection: close\r\n\r\n";
                    OutputStream out = s.getOutputStream();
                    out.write(hdr.getBytes(StandardCharsets.US_ASCII));
                    out.write(payload);
                    out.flush();
                } catch (Throwable ignored) {}
            }
        });
        srv.setDaemon(true);
        srv.start();

        File tmpDir = Files.createTempDirectory("afw_dl_test_").toFile();
        File dstFile = new File(tmpDir, "fetched.txt");
        try {
            DownloadManager dm = new DownloadManager();
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse("http://127.0.0.1:" + port + "/test.txt"));
            req.setTitle("Test Download");
            req.setDestinationUri(Uri.parse(dstFile.toURI().toString()));
            long dlId = dm.enqueue(req);

            int finalStatus = DownloadManager.STATUS_PENDING;
            long bytes = 0;
            for (int i = 0; i < 60; i++) {
                Cursor c = dm.query(new DownloadManager.Query().setFilterById(dlId));
                if (c != null && c.moveToFirst()) {
                    finalStatus = c.getInt(c.getColumnIndex(DownloadManager.COLUMN_STATUS));
                    bytes = c.getLong(c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                }
                if (c != null) c.close();
                if (finalStatus == DownloadManager.STATUS_SUCCESSFUL || finalStatus == DownloadManager.STATUS_FAILED) break;
                Thread.sleep(25);
            }
            String downloaded = dstFile.isFile() ? new String(Files.readAllBytes(dstFile.toPath()), StandardCharsets.UTF_8) : "";
            check("DownloadManager real HTTP download completes with exact bytes & MIME type",
                finalStatus == DownloadManager.STATUS_SUCCESSFUL
                && bytes == payload.length
                && "AFW-DownloadManager-Real-HTTP-Payload-2026".equals(downloaded)
                && "text/plain".equals(dm.getMimeTypeForDownloadedFile(dlId)));

            // Query status filter negative test: asking for STATUS_FAILED returns 0 rows
            Cursor failedQ = dm.query(new DownloadManager.Query().setFilterByStatus(DownloadManager.STATUS_FAILED));
            check("DownloadManager Query status filter excludes non-matching status",
                failedQ != null && failedQ.getCount() == 0);
            if (failedQ != null) failedQ.close();

            long completedId = dm.addCompletedDownload("Manual", "desc", false, "application/pdf",
                    dstFile.getAbsolutePath(), payload.length, false);
            check("DownloadManager addCompletedDownload & remove work",
                completedId > dlId && dm.remove(dlId, completedId) == 2);
        } finally {
            try { ss.close(); } catch (Throwable ignored) {}
            dstFile.delete();
            tmpDir.delete();
        }
    }

    private static void testAudioAndWebSettings() {
        AudioManager am = new AudioManager();
        am.setStreamMute(AudioManager.STREAM_MUSIC, true);
        boolean muted = am.isStreamMute(AudioManager.STREAM_MUSIC);
        am.setStreamMute(AudioManager.STREAM_MUSIC, false);
        am.startBluetoothSco();
        boolean scoOn = am.isBluetoothScoOn();
        am.stopBluetoothSco();
        am.setAllowedCapturePolicy(AudioManager.ALLOW_CAPTURE_BY_NONE);
        check("AudioManager mute, SCO, capture policy & volume dB work",
            muted && !am.isStreamMute(AudioManager.STREAM_MUSIC)
            && scoOn && !am.isBluetoothScoOn()
            && am.getAllowedCapturePolicy() == AudioManager.ALLOW_CAPTURE_BY_NONE
            && Float.isInfinite(am.getStreamVolumeDb(AudioManager.STREAM_MUSIC, 0, 0))
            && am.getActivePlaybackConfigurations().isEmpty());

        WebSettings ws = new WebSettings();
        ws.setPluginState(WebSettings.PluginState.ON_DEMAND);
        ws.setDefaultZoom(WebSettings.ZoomDensity.FAR);
        ws.setFixedFontFamily("Roboto Mono");
        ws.setAllowFileAccessFromFileURLs(true);
        check("WebSettings enums, font families & file access flags round-trip",
            ws.getPluginState() == WebSettings.PluginState.ON_DEMAND
            && ws.getDefaultZoom() == WebSettings.ZoomDensity.FAR
            && "Roboto Mono".equals(ws.getFixedFontFamily())
            && ws.getAllowFileAccessFromFileURLs());

        WebView wv = new WebView(null, null, 0, false);
        WebBackForwardList emptyHist = wv.copyBackForwardList();
        check("WebView copyBackForwardList returns valid empty snapshot",
            emptyHist != null && emptyHist.getSize() == 0 && emptyHist.getCurrentItem() == null
            && !wv.isPrivateBrowsingEnabled() && wv.getScale() == 1.0f);
    }

    private static void testStage77ServicesAndGraphics() throws Exception {
        // 1. ContentResolver openOutputStream / openInputStream round-trip + append mode
        File tmpDir = Files.createTempDirectory("afw_cr_test_").toFile();
        File target = new File(tmpDir, "sub/doc.txt");
        try {
            android.content.ContentResolver cr = new android.content.ContentResolver();
            Uri fileUri = Uri.parse(target.toURI().toString());
            try (OutputStream os = cr.openOutputStream(fileUri)) {
                os.write("Hello ".getBytes(StandardCharsets.UTF_8));
            }
            try (OutputStream os = cr.openOutputStream(fileUri, "wa")) {
                os.write("AFW77".getBytes(StandardCharsets.UTF_8));
            }
            byte[] readBack = new byte[32];
            int n;
            try (java.io.InputStream is = cr.openInputStream(fileUri)) {
                n = is.read(readBack);
            }
            String text = n > 0 ? new String(readBack, 0, n, StandardCharsets.UTF_8) : "";
            check("ContentResolver openOutputStream/append/openInputStream round-trip",
                "Hello AFW77".equals(text) && cr.getPersistedUriPermissions().isEmpty());
        } finally {
            target.delete();
            if (target.getParentFile() != null) target.getParentFile().delete();
            tmpDir.delete();
        }

        // 2. Color float argb/rgb, valueOf, pack/toArgb, named CSS colors
        int floatPurple = android.graphics.Color.argb(0.5f, 0.5f, 0.0f, 0.5f);
        android.graphics.Color cObj = android.graphics.Color.valueOf(0xFF112233);
        check("Color float argb, valueOf, pack & named colors",
            android.graphics.Color.alpha(floatPurple) == 128
            && android.graphics.Color.red(floatPurple) == 128
            && android.graphics.Color.parseColor("teal") == 0xFF008080
            && android.graphics.Color.parseColor("darkgray") == android.graphics.Color.DKGRAY
            && cObj.toArgb() == 0xFF112233
            && android.graphics.Color.isSrgb(cObj.pack()));

        // 3. BitmapDrawable paint, alpha, gravity, tile modes, mipmap
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.drawable.BitmapDrawable bd = new android.graphics.drawable.BitmapDrawable((android.content.res.Resources) null, bmp);
        bd.setAlpha(180);
        bd.setGravity(android.view.Gravity.CENTER);
        bd.setTileModeXY(android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.CLAMP);
        bd.setAntiAlias(true);
        check("BitmapDrawable alpha, gravity, tile modes & paint state",
            bd.getAlpha() == 180
            && bd.getPaint().getAlpha() == 180
            && bd.getGravity() == android.view.Gravity.CENTER
            && bd.getTileModeX() == android.graphics.Shader.TileMode.REPEAT
            && bd.getTileModeY() == android.graphics.Shader.TileMode.CLAMP
            && bd.hasAntiAlias()
            && bd.getIntrinsicWidth() == 16 && bd.getIntrinsicHeight() == 16);

        // 4. Display.Mode, refresh rate, VSync deadlines, HdrCapabilities
        android.view.Display disp = new android.view.Display();
        android.view.Display.Mode mode = disp.getMode();
        check("Display mode, refresh rate & metrics work cleanly",
            mode != null && mode.getPhysicalWidth() > 0 && mode.getPhysicalHeight() > 0
            && mode.getRefreshRate() == 60.0f
            && disp.getSupportedModes().length == 1
            && disp.getPresentationDeadlineNanos() > 0
            && !disp.isHdr() && disp.getHdrCapabilities() != null);
    }

    public static void main(String[] args) throws Exception {
        testConnectivity();
        testPowerManager();
        testClipboard();
        testDownloadManagerRealHttp();
        testAudioAndWebSettings();
        testStage77ServicesAndGraphics();
        System.out.println("AfwServicesTest: " + sPass + " passed, " + sFail + " failed");
        if (sFail != 0) System.exit(1);
    }
}
