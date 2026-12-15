package android.content.pm;

import android.content.ComponentName;
import android.content.Intent;
import android.content.res.Resources;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import com.afw.AfwAxml;
import com.afw.AfwLauncher;
import java.io.File;
import java.util.Collections;
import java.util.List;

public class PackageManager {
    public static final int PERMISSION_GRANTED = 0;
    public static final int PERMISSION_DENIED = -1;
    public static final int GET_ACTIVITIES = 0x00000001;
    public static final int GET_RECEIVERS = 0x00000002;
    public static final int GET_SERVICES = 0x00000004;
    public static final int GET_PROVIDERS = 0x00000008;
    public static final int GET_META_DATA = 0x00000080;
    public static final int MATCH_DISABLED_COMPONENTS = 0x00000200;
    public static final int MATCH_DEFAULT_ONLY = 0x00010000;
    public static final int MATCH_DIRECT_BOOT_AWARE = 0x00080000;
    public static final int MATCH_DIRECT_BOOT_UNAWARE = 0x00040000;
    public static final int COMPONENT_ENABLED_STATE_DEFAULT = 0;
    public static final int COMPONENT_ENABLED_STATE_ENABLED = 1;
    public static final int COMPONENT_ENABLED_STATE_DISABLED = 2;
    public static final int DONT_KILL_APP = 1;

    public static class NameNotFoundException extends Exception {
        public NameNotFoundException() { super(); }
        public NameNotFoundException(String msg) { super(msg); }
    }

    private static void populateMetaData(Bundle b, java.util.Map<String, Object> src) {
        if (b == null || src == null || src.isEmpty()) return;
        for (java.util.Map.Entry<String, Object> e : src.entrySet()) {
            String k = e.getKey();
            Object v = e.getValue();
            if (k == null || v == null) continue;
            if (v instanceof String) b.putString(k, (String) v);
            else if (v instanceof Boolean) b.putBoolean(k, (Boolean) v);
            else if (v instanceof Integer) b.putInt(k, (Integer) v);
            else if (v instanceof Float) b.putFloat(k, (Float) v);
            else b.putString(k, String.valueOf(v));
        }
    }

    private ProviderInfo buildProviderInfo(AfwAxml.ManifestInfo mi, AfwAxml.ProviderEntry pe) {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = mi.packageName;
        pi.name = pe.name;
        pi.authority = pe.authorities;
        pi.initOrder = pe.initOrder;
        pi.enabled = pe.enabled;
        pi.exported = pe.exported;
        pi.grantUriPermissions = pe.grantUriPermissions;
        pi.processName = mi.packageName;
        pi.applicationInfo = getApplicationInfo(mi.packageName, 0);
        pi.metaData = new Bundle();
        populateMetaData(pi.metaData, pe.metaData);
        return pi;
    }

    public PackageInfo getPackageInfo(String pkg, int flags) throws NameNotFoundException {
        AfwAxml.ManifestInfo mi = AfwLauncher.getManifest();
        PackageInfo pi = new PackageInfo();
        pi.packageName = (pkg != null) ? pkg : (mi != null ? mi.packageName : "com.afw.app");
        if (mi != null) {
            pi.versionCode = mi.versionCode;
            pi.versionName = mi.versionName;
            if ((flags & GET_PROVIDERS) != 0 && mi.packageName.equals(pi.packageName) && !mi.providers.isEmpty()) {
                java.util.List<ProviderInfo> list = new java.util.ArrayList<>();
                for (AfwAxml.ProviderEntry pe : mi.providers) {
                    if (pe.enabled || (flags & MATCH_DISABLED_COMPONENTS) != 0) {
                        list.add(buildProviderInfo(mi, pe));
                    }
                }
                pi.providers = list.toArray(new ProviderInfo[0]);
            }
        }
        pi.applicationInfo = getApplicationInfo(pi.packageName, flags);
        return pi;
    }

    public ApplicationInfo getApplicationInfo(String pkg, int flags) {
        AfwAxml.ManifestInfo mi = AfwLauncher.getManifest();
        ApplicationInfo ai = new ApplicationInfo();
        ai.packageName = pkg != null ? pkg : "com.afw.app";
        ai.processName = ai.packageName;
        ai.enabled = true;
        ai.uid = android.os.Process.myUid();
        ai.sourceDir = AfwLauncher.getApkPath();
        ai.publicSourceDir = ai.sourceDir;
        File d = AfwLauncher.getDataDir();
        ai.dataDir = d != null ? d.getPath() : ".";
        ai.nativeLibraryDir = new File(ai.dataDir, "lib64").getPath();
        ai.targetSdkVersion = 34;
        ai.metaData = new Bundle();
        if (mi != null && mi.packageName.equals(ai.packageName)) {
            populateMetaData(ai.metaData, mi.appMetaData);
        }
        return ai;
    }

    public ActivityInfo getActivityInfo(ComponentName component, int flags) throws NameNotFoundException {
        if (component == null) throw new NameNotFoundException("null component");
        ActivityInfo ai = new ActivityInfo();
        ai.packageName = component.getPackageName();
        ai.name = component.getClassName();
        ai.applicationInfo = getApplicationInfo(ai.packageName, 0);
        ai.metaData = new Bundle();
        return ai;
    }

    public ServiceInfo getServiceInfo(ComponentName component, int flags) throws NameNotFoundException {
        AfwAxml.ManifestInfo mi = AfwLauncher.getManifest();
        if (component != null && mi != null) {
            for (AfwAxml.ServiceEntry se : mi.services) {
                if (se.name.equals(component.getClassName())) {
                    ServiceInfo si = new ServiceInfo();
                    si.packageName = mi.packageName;
                    si.name = se.name;
                    si.applicationInfo = getApplicationInfo(mi.packageName, 0);
                    si.metaData = new Bundle();
                    populateMetaData(si.metaData, se.metaData);
                    return si;
                }
            }
        }
        throw new NameNotFoundException(component != null ? component.flattenToShortString() : "null");
    }

    public ProviderInfo getProviderInfo(ComponentName component, int flags) throws NameNotFoundException {
        AfwAxml.ManifestInfo mi = AfwLauncher.getManifest();
        if (component != null && mi != null) {
            String pkg = component.getPackageName();
            if (pkg == null || pkg.isEmpty() || mi.packageName.equals(pkg)) {
                String want = component.getClassName();
                for (AfwAxml.ProviderEntry pe : mi.providers) {
                    if (pe.name.equals(want) && (pe.enabled || (flags & MATCH_DISABLED_COMPONENTS) != 0)) {
                        return buildProviderInfo(mi, pe);
                    }
                }
            }
        }
        throw new NameNotFoundException(component != null ? component.flattenToShortString() : "null");
    }

    public ActivityInfo getReceiverInfo(ComponentName component, int flags) throws NameNotFoundException {
        throw new NameNotFoundException(component != null ? component.flattenToShortString() : "null");
    }

    public ResolveInfo resolveActivity(Intent intent, int flags) { return null; }

    public ProviderInfo resolveContentProvider(String authority, int flags) {
        AfwAxml.ManifestInfo mi = AfwLauncher.getManifest();
        if (authority == null || authority.isEmpty() || mi == null) return null;
        for (AfwAxml.ProviderEntry pe : mi.providers) {
            if ((!pe.enabled && (flags & MATCH_DISABLED_COMPONENTS) == 0) || pe.authorities == null) continue;
            for (String part : pe.authorities.split(";")) {
                if (authority.equals(part.trim())) {
                    return buildProviderInfo(mi, pe);
                }
            }
        }
        return null;
    }
    public List<ResolveInfo> queryIntentActivities(Intent intent, int flags) { return Collections.emptyList(); }
    public List<ResolveInfo> queryIntentActivityOptions(ComponentName caller, Intent[] specifics, Intent intent, int flags) { return Collections.emptyList(); }
    public List<ResolveInfo> queryBroadcastReceivers(Intent intent, int flags) { return Collections.emptyList(); }

    public List<ResolveInfo> queryIntentServices(Intent intent, int flags) {
        AfwAxml.ManifestInfo mi = AfwLauncher.getManifest();
        if (intent == null || mi == null || mi.services.isEmpty()) return Collections.emptyList();
        String wantAction = intent.getAction();
        ComponentName wantComp = intent.getComponent();
        String wantCls = wantComp != null ? wantComp.getClassName() : intent.getClassName();
        java.util.List<ResolveInfo> out = new java.util.ArrayList<>();
        for (AfwAxml.ServiceEntry se : mi.services) {
            boolean match = false;
            if (wantCls != null && wantCls.equals(se.name)) {
                match = (wantAction == null || se.actions.contains(wantAction));
            } else if (wantCls == null && wantAction != null && se.actions.contains(wantAction)) {
                match = true;
            }
            if (match) {
                ResolveInfo ri = new ResolveInfo();
                ServiceInfo si = new ServiceInfo();
                si.packageName = mi.packageName;
                si.name = se.name;
                si.applicationInfo = getApplicationInfo(mi.packageName, 0);
                si.metaData = new Bundle();
                ri.serviceInfo = si;
                out.add(ri);
            }
        }
        return out;
    }

    public List<ResolveInfo> queryIntentContentProviders(Intent intent, int flags) { return Collections.emptyList(); }

    public Intent getLaunchIntentForPackage(String packageName) {
        AfwAxml.ManifestInfo mi = AfwLauncher.getManifest();
        if (mi != null && mi.packageName.equals(packageName) && mi.mainActivity != null) {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.setClassName(mi.packageName, mi.mainActivity);
            return i;
        }
        return null;
    }

    public Resources getResourcesForApplication(String appPackageName) throws NameNotFoundException {
        if (AfwLauncher.getApplication() != null) return AfwLauncher.getApplication().getResources();
        return Resources.getSystem();
    }

    public String[] getPackagesForUid(int uid) {
        AfwAxml.ManifestInfo mi = AfwLauncher.getManifest();
        return new String[] { mi != null ? mi.packageName : "com.afw.app" };
    }

    public Drawable getDefaultActivityIcon() { return new ColorDrawable(0xFF4488FF); }
    public Drawable getDrawable(String packageName, int resid, ApplicationInfo appInfo) { return getDefaultActivityIcon(); }
    public CharSequence getText(String packageName, int resid, ApplicationInfo appInfo) {
        if (resid == 0) return null;
        if (packageName == null && appInfo == null) return null;
        try {
            AfwAxml.ManifestInfo mi = AfwLauncher.getManifest();
            if (packageName != null && !"android".equals(packageName)
                    && mi != null && !mi.packageName.equals(packageName)) {
                return null;
            }
            Resources r = getResourcesForApplication(packageName);
            return r != null ? r.getText(resid, null) : null;
        } catch (Throwable t) {
            return null;
        }
    }
    public android.content.res.XmlResourceParser getXml(String packageName, int resid, ApplicationInfo appInfo) {
        if (resid == 0) return null;
        if (packageName == null && appInfo == null) return null;
        try {
            AfwAxml.ManifestInfo mi = AfwLauncher.getManifest();
            if (packageName != null && !"android".equals(packageName)
                    && mi != null && !mi.packageName.equals(packageName)) {
                return null;
            }
            Resources r = getResourcesForApplication(packageName);
            if (r == null || r.getResourceEntryPath(resid) == null) return null;
            return r.getXml(resid);
        } catch (Throwable t) {
            return null;
        }
    }
    public CharSequence getApplicationLabel(ApplicationInfo info) {
        AfwAxml.ManifestInfo mi = AfwLauncher.getManifest();
        return mi != null ? mi.appLabel : "Android App";
    }
    public int checkPermission(String permName, String pkgName) {
        return com.afw.AfwPermissionManager.checkPermission(null, permName);
    }
    public int getComponentEnabledSetting(ComponentName componentName) { return COMPONENT_ENABLED_STATE_DEFAULT; }
    public void setComponentEnabledSetting(ComponentName componentName, int newState, int flags) {}
    public static final String FEATURE_CAMERA = "android.hardware.camera";
    public static final String FEATURE_CAMERA_ANY = "android.hardware.camera.any";
    public static final String FEATURE_CAMERA_AUTOFOCUS = "android.hardware.camera.autofocus";
    public static final String FEATURE_LOCATION = "android.hardware.location";
    public static final String FEATURE_LOCATION_GPS = "android.hardware.location.gps";
    public static final String FEATURE_LOCATION_NETWORK = "android.hardware.location.network";
    public static final String FEATURE_MICROPHONE = "android.hardware.microphone";
    public static final String FEATURE_TOUCHSCREEN = "android.hardware.touchscreen";
    public static final String FEATURE_SCREEN_PORTRAIT = "android.hardware.screen.portrait";
    public static final String FEATURE_SCREEN_LANDSCAPE = "android.hardware.screen.landscape";
    public static final String FEATURE_WEBVIEW = "android.software.webview";

    private static final String[] AFW_SYSTEM_FEATURES = new String[] {
        FEATURE_CAMERA,
        FEATURE_CAMERA_ANY,
        FEATURE_CAMERA_AUTOFOCUS,
        FEATURE_LOCATION,
        FEATURE_LOCATION_GPS,
        FEATURE_LOCATION_NETWORK,
        FEATURE_MICROPHONE,
        FEATURE_TOUCHSCREEN,
        "android.hardware.touchscreen.multitouch",
        "android.hardware.touchscreen.multitouch.distinct",
        "android.hardware.faketouch",
        FEATURE_SCREEN_PORTRAIT,
        FEATURE_SCREEN_LANDSCAPE,
        "android.hardware.wifi",
        "android.hardware.bluetooth",
        "android.hardware.audio.output",
        "android.hardware.ram.normal",
        "android.hardware.sensor.accelerometer",
        "android.hardware.sensor.compass",
        "android.hardware.sensor.gyroscope",
        FEATURE_WEBVIEW,
        "android.software.app_widgets",
        "android.software.home_screen",
        "android.software.input_methods",
        "android.software.print",
        "android.software.verified_boot"
    };

    public boolean hasSystemFeature(String name) {
        if (name == null) return false;
        for (int i = 0; i < AFW_SYSTEM_FEATURES.length; i++) {
            if (AFW_SYSTEM_FEATURES[i].equals(name)) return true;
        }
        return false;
    }

    public boolean hasSystemFeature(String name, int version) {
        return hasSystemFeature(name);
    }

    public FeatureInfo[] getSystemAvailableFeatures() {
        FeatureInfo[] out = new FeatureInfo[AFW_SYSTEM_FEATURES.length + 1];
        for (int i = 0; i < AFW_SYSTEM_FEATURES.length; i++) {
            FeatureInfo fi = new FeatureInfo();
            fi.name = AFW_SYSTEM_FEATURES[i];
            out[i] = fi;
        }
        FeatureInfo gl = new FeatureInfo();
        gl.reqGlEsVersion = 0x00030000;
        out[AFW_SYSTEM_FEATURES.length] = gl;
        return out;
    }

    public String[] getSystemSharedLibraryNames() {
        return new String[] {
            "android.test.runner",
            "org.apache.http.legacy",
            "android.ext.shared"
        };
    }

    @Deprecated
    public String getInstallerPackageName(String packageName) {
        String env = System.getenv("AFW_INSTALLER_PKG");
        return (env != null && !env.trim().isEmpty()) ? env.trim() : null;
    }

    public static final class PackageInfoFlags {
        private final long mValue;
        private PackageInfoFlags(long v) { mValue = v; }
        public static PackageInfoFlags of(long value) { return new PackageInfoFlags(value); }
        public long getValue() { return mValue; }
    }
    public static final class ApplicationInfoFlags {
        private final long mValue;
        private ApplicationInfoFlags(long v) { mValue = v; }
        public static ApplicationInfoFlags of(long value) { return new ApplicationInfoFlags(value); }
        public long getValue() { return mValue; }
    }
    public static final class ComponentInfoFlags {
        private final long mValue;
        private ComponentInfoFlags(long v) { mValue = v; }
        public static ComponentInfoFlags of(long value) { return new ComponentInfoFlags(value); }
        public long getValue() { return mValue; }
    }
    public static final class ResolveInfoFlags {
        private final long mValue;
        private ResolveInfoFlags(long v) { mValue = v; }
        public static ResolveInfoFlags of(long value) { return new ResolveInfoFlags(value); }
        public long getValue() { return mValue; }
    }

    public PackageInfo getPackageInfo(String pkg, PackageInfoFlags flags) throws NameNotFoundException {
        return getPackageInfo(pkg, (int) flags.getValue());
    }
    public ApplicationInfo getApplicationInfo(String pkg, ApplicationInfoFlags flags) {
        return getApplicationInfo(pkg, (int) flags.getValue());
    }
    public ActivityInfo getActivityInfo(ComponentName c, ComponentInfoFlags flags) throws NameNotFoundException {
        return getActivityInfo(c, (int) flags.getValue());
    }
    public ServiceInfo getServiceInfo(ComponentName c, ComponentInfoFlags flags) throws NameNotFoundException {
        return getServiceInfo(c, (int) flags.getValue());
    }
    public ProviderInfo getProviderInfo(ComponentName c, ComponentInfoFlags flags) throws NameNotFoundException {
        return getProviderInfo(c, (int) flags.getValue());
    }
    public ProviderInfo resolveContentProvider(String authority, ComponentInfoFlags flags) {
        return resolveContentProvider(authority, (int) flags.getValue());
    }
    public ResolveInfo resolveActivity(Intent intent, ResolveInfoFlags flags) {
        return resolveActivity(intent, (int) flags.getValue());
    }
    public List<ResolveInfo> queryIntentActivities(Intent intent, ResolveInfoFlags flags) {
        return queryIntentActivities(intent, (int) flags.getValue());
    }
    public List<ResolveInfo> queryIntentServices(Intent intent, ResolveInfoFlags flags) {
        return queryIntentServices(intent, (int) flags.getValue());
    }

    private final PackageInstaller mPackageInstaller = new PackageInstaller();
    public PackageInstaller getPackageInstaller() { return mPackageInstaller; }
    public boolean canRequestPackageInstalls() { return true; }
}
