package com.google.android.gms.maps;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.util.AttributeSet;
import android.widget.FrameLayout;
import com.google.android.gms.maps.model.CameraPosition;
import com.google.android.gms.maps.model.Marker;

public class MapView extends FrameLayout {
    private final GoogleMap mMap = new GoogleMap();

    public MapView(Context context) { super(context); }
    public MapView(Context context, AttributeSet attrs) { super(context, attrs); }
    public MapView(Context context, AttributeSet attrs, int defStyle) { super(context, attrs, defStyle); }

    public void onCreate(Bundle savedInstanceState) {}
    public void onStart() {}
    public void onResume() {}
    public void onPause() {}
    public void onStop() {}
    public void onDestroy() {}
    public void onLowMemory() {}
    public void onSaveInstanceState(Bundle outState) {}

    public void getMapAsync(OnMapReadyCallback callback) {
        if (callback != null) callback.onMapReady(mMap);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        Paint bg = new Paint();
        bg.setColor(0xFFE8EFE6);
        canvas.drawRect(0, 0, w, h, bg);

        Paint grid = new Paint();
        grid.setColor(0xFFD0DCD0);
        grid.setStrokeWidth(1f);
        for (int x = 0; x < w; x += 40) canvas.drawLine(x, 0, x, h, grid);
        for (int y = 0; y < h; y += 40) canvas.drawLine(0, y, w, y, grid);

        Paint pin = new Paint();
        pin.setColor(0xFF1A73E8);
        canvas.drawCircle(w / 2f, h / 2f, 8f, pin);

        CameraPosition cam = mMap.getCameraPosition();
        Paint txt = new Paint();
        txt.setColor(0xFF202124);
        txt.setTextSize(14f);
        String label = String.format("Map: %.4f, %.4f (z=%.1f)",
            cam.target.latitude, cam.target.longitude, cam.zoom);
        canvas.drawText(label, 12f, 24f, txt);

        Paint mpaint = new Paint();
        mpaint.setColor(0xFFD93025);
        int idx = 0;
        for (Marker m : mMap.getMarkers()) {
            if (!m.isVisible()) continue;
            float mx = w / 2f + (float)((m.getPosition().longitude - cam.target.longitude) * 2000.0);
            float my = h / 2f - (float)((m.getPosition().latitude - cam.target.latitude) * 2000.0);
            canvas.drawCircle(mx, my, 6f, mpaint);
            if (m.getTitle() != null) canvas.drawText(m.getTitle(), mx + 8f, my + 4f, txt);
            if (++idx > 32) break;
        }
    }
}
