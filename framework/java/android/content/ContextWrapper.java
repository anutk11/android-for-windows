package android.content;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.Looper;
import java.io.File;

public class ContextWrapper extends Context {
    protected Context mBase;

    public ContextWrapper(Context base) { mBase = base; }
    protected void attachBaseContext(Context base) { mBase = base; }
    public Context getBaseContext() { return mBase; }

    @Override public Context getApplicationContext() { return mBase != null ? mBase.getApplicationContext() : this; }
    @Override public String getPackageName() { return mBase != null ? mBase.getPackageName() : "com.afw.app"; }
    @Override public Resources getResources() { return mBase != null ? mBase.getResources() : Resources.getSystem(); }
    @Override public AssetManager getAssets() { return mBase != null ? mBase.getAssets() : getResources().getAssets(); }
    @Override public PackageManager getPackageManager() { return mBase != null ? mBase.getPackageManager() : new PackageManager(); }
    @Override public ApplicationInfo getApplicationInfo() { return mBase != null ? mBase.getApplicationInfo() : new ApplicationInfo(); }
    @Override public ContentResolver getContentResolver() { return mBase != null ? mBase.getContentResolver() : new ContentResolver(); }
    @Override public File getFilesDir() { return mBase != null ? mBase.getFilesDir() : new File("."); }
    @Override public File getCacheDir() { return mBase != null ? mBase.getCacheDir() : new File("."); }
    @Override public File getExternalFilesDir(String type) { return mBase != null ? mBase.getExternalFilesDir(type) : getFilesDir(); }
    @Override public SharedPreferences getSharedPreferences(String name, int mode) {
        return mBase != null ? mBase.getSharedPreferences(name, mode) : null;
    }
    @Override public Object getSystemService(String name) { return mBase != null ? mBase.getSystemService(name) : null; }
    @Override public Looper getMainLooper() { return Looper.getMainLooper(); }
    @Override public ClassLoader getClassLoader() {
        return mBase != null ? mBase.getClassLoader() : com.afw.AfwLauncher.getAppClassLoader();
    }
    @Override public Resources.Theme getTheme() {
        return mBase != null ? mBase.getTheme() : super.getTheme();
    }
    @Override public void setTheme(int resid) {
        if (mBase != null) mBase.setTheme(resid);
    }
    @Override public void startActivity(Intent intent) { if (mBase != null) mBase.startActivity(intent); }
    @Override public void startActivity(Intent intent, Bundle options) {
        if (mBase != null) mBase.startActivity(intent, options);
    }
    @Override public void startActivities(Intent[] intents) {
        if (mBase != null) mBase.startActivities(intents);
    }
    @Override public void startActivities(Intent[] intents, Bundle options) {
        if (mBase != null) mBase.startActivities(intents, options);
    }
    @Override public Context createConfigurationContext(Configuration overrideConfiguration) {
        return mBase != null ? mBase.createConfigurationContext(overrideConfiguration) : this;
    }
    @Override public File getDatabasePath(String name) {
        return mBase != null ? mBase.getDatabasePath(name) : super.getDatabasePath(name);
    }
    @Override public android.database.sqlite.SQLiteDatabase openOrCreateDatabase(
            String name, int mode, android.database.sqlite.SQLiteDatabase.CursorFactory factory) {
        return mBase != null ? mBase.openOrCreateDatabase(name, mode, factory)
                             : super.openOrCreateDatabase(name, mode, factory);
    }
    @Override public android.database.sqlite.SQLiteDatabase openOrCreateDatabase(
            String name, int mode, android.database.sqlite.SQLiteDatabase.CursorFactory factory,
            android.database.DatabaseErrorHandler errorHandler) {
        return mBase != null ? mBase.openOrCreateDatabase(name, mode, factory, errorHandler)
                             : super.openOrCreateDatabase(name, mode, factory, errorHandler);
    }
    @Override public boolean deleteDatabase(String name) {
        return mBase != null ? mBase.deleteDatabase(name) : super.deleteDatabase(name);
    }
    @Override public String[] databaseList() {
        return mBase != null ? mBase.databaseList() : super.databaseList();
    }
    @Override public int getDeviceId() {
        return mBase != null ? mBase.getDeviceId() : super.getDeviceId();
    }
    @Override public Context createDeviceContext(int deviceId) {
        return mBase != null ? mBase.createDeviceContext(deviceId) : this;
    }
    @Override public Context createAttributionContext(String attributionTag) {
        return mBase != null ? mBase.createAttributionContext(attributionTag) : this;
    }
}
