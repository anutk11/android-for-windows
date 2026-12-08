package android.appwidget;

import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import java.util.Collections;
import java.util.List;

/** Clean-room AppWidgetManager stub for desktop Windows environment. */
public class AppWidgetManager {
    public static final String ACTION_APPWIDGET_UPDATE = "android.appwidget.action.APPWIDGET_UPDATE";
    public static final String EXTRA_APPWIDGET_ID = "appWidgetId";
    public static final String EXTRA_APPWIDGET_IDS = "appWidgetIds";
    public static final int INVALID_APPWIDGET_ID = 0;

    private static final AppWidgetManager sInstance = new AppWidgetManager();

    public static AppWidgetManager getInstance(Context context) { return sInstance; }

    public int[] getAppWidgetIds(ComponentName provider) { return new int[0]; }
    public void updateAppWidget(int[] appWidgetIds, Object views) {}
    public void updateAppWidget(int appWidgetId, Object views) {}
    public void updateAppWidget(ComponentName provider, Object views) {}
    public void notifyAppWidgetViewDataChanged(int[] appWidgetIds, int viewId) {}
    public void notifyAppWidgetViewDataChanged(int appWidgetId, int viewId) {}
    public Bundle getAppWidgetOptions(int appWidgetId) { return new Bundle(); }
    public boolean isRequestPinAppWidgetSupported() { return false; }
    public List<Object> getInstalledProviders() { return Collections.emptyList(); }
}
