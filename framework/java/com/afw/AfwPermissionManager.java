package com.afw;

import android.content.Context;
import android.content.pm.PackageManager;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * V2 Phase 8 Per-App Runtime Permission Policy Manager.
 *
 * Replaces blanket PERMISSION_GRANTED returns with a real persisted per-package
 * policy store (<appDataDir>/permissions.json or AFW_PERMISSIONS_FILE).
 *
 * Semantics:
 *   - Explicit "denied" decision ALWAYS returns PackageManager.PERMISSION_DENIED (-1).
 *   - Explicit "granted" decision returns PackageManager.PERMISSION_GRANTED (0).
 *   - In strict mode (AFW_STRICT_PERMISSIONS=1 or "default_deny_dangerous": true
 *     in permissions.json), dangerous Android permissions default to PERMISSION_DENIED
 *     until explicitly granted by the user.
 */
public final class AfwPermissionManager {
    private static final String ENV_PERMS_FILE = "AFW_PERMISSIONS_FILE";
    private static final String ENV_STRICT_PERMS = "AFW_STRICT_PERMISSIONS";

    private static final Set<String> DANGEROUS_PERMISSIONS = Collections.unmodifiableSet(
        new HashSet<>(Arrays.asList(
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.READ_CONTACTS",
            "android.permission.WRITE_CONTACTS",
            "android.permission.GET_ACCOUNTS",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_AUDIO",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.CALL_PHONE",
            "android.permission.READ_PHONE_STATE",
            "android.permission.READ_CALL_LOG",
            "android.permission.WRITE_CALL_LOG",
            "android.permission.READ_SMS",
            "android.permission.SEND_SMS",
            "android.permission.RECEIVE_SMS",
            "android.permission.BLUETOOTH_SCAN",
            "android.permission.BLUETOOTH_CONNECT",
            "android.permission.BLUETOOTH_ADVERTISE",
            "android.permission.BODY_SENSORS",
            "android.permission.ACTIVITY_RECOGNITION"
        ))
    );

    private static final Pattern ENTRY_PAT = Pattern.compile(
            "\"([A-Za-z0-9_.-]+)\"\\s*:\\s*\"(granted|denied)\"");
    private static final Pattern STRICT_PAT = Pattern.compile(
            "\"default_deny_dangerous\"\\s*:\\s*(true|false)");

    private static final Object sLock = new Object();
    private static File sPolicyFile;
    private static long sLoadedMtime = Long.MIN_VALUE;
    private static boolean sDefaultDenyDangerous = false;
    private static final Map<String, Boolean> sDecisions = new LinkedHashMap<>();

    private AfwPermissionManager() {}

    public static boolean isDangerousPermission(String permission) {
        return permission != null && DANGEROUS_PERMISSIONS.contains(permission);
    }

    public static void configureForTesting(File policyFile, boolean defaultDenyDangerous) {
        synchronized (sLock) {
            sPolicyFile = policyFile;
            sLoadedMtime = Long.MIN_VALUE;
            sDecisions.clear();
            sDefaultDenyDangerous = defaultDenyDangerous;
            if (policyFile != null && policyFile.isFile()) {
                loadFromDiskLocked(policyFile);
            }
        }
    }

    public static void resetForTesting() {
        synchronized (sLock) {
            sPolicyFile = null;
            sLoadedMtime = Long.MIN_VALUE;
            sDecisions.clear();
            sDefaultDenyDangerous = false;
        }
    }

    private static File resolvePolicyFileLocked(Context ctx) {
        if (sPolicyFile != null) return sPolicyFile;
        String envPath = System.getenv(ENV_PERMS_FILE);
        if (envPath != null && !envPath.trim().isEmpty()) {
            sPolicyFile = new File(envPath.trim());
            return sPolicyFile;
        }
        if (ctx != null) {
            try {
                File dataDir = ctx.getDataDir();
                if (dataDir != null) {
                    sPolicyFile = new File(dataDir, "permissions.json");
                    return sPolicyFile;
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static boolean isStrictEnv() {
        String v = System.getenv(ENV_STRICT_PERMS);
        return "1".equals(v) || "true".equalsIgnoreCase(v);
    }

    private static void syncFromDiskLocked(Context ctx) {
        File f = resolvePolicyFileLocked(ctx);
        if (f == null || !f.isFile()) return;
        long mtime = f.lastModified();
        if (mtime == sLoadedMtime) return;
        loadFromDiskLocked(f);
    }

    private static void loadFromDiskLocked(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            long len = f.length();
            if (len <= 0 || len > 1024 * 1024) {
                sLoadedMtime = f.lastModified();
                return;
            }
            byte[] buf = new byte[(int) len];
            int off = 0;
            while (off < buf.length) {
                int r = in.read(buf, off, buf.length - off);
                if (r <= 0) break;
                off += r;
            }
            String text = new String(buf, 0, off, StandardCharsets.UTF_8);
            sDecisions.clear();
            Matcher sm = STRICT_PAT.matcher(text);
            if (sm.find()) {
                sDefaultDenyDangerous = "true".equals(sm.group(1));
            }
            Matcher em = ENTRY_PAT.matcher(text);
            while (em.find()) {
                String perm = em.group(1);
                boolean granted = "granted".equals(em.group(2));
                sDecisions.put(perm, granted);
            }
            sLoadedMtime = f.lastModified();
        } catch (Throwable ignored) {}
    }

    private static void persistToDiskLocked() {
        File f = sPolicyFile;
        if (f == null) return;
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"default_deny_dangerous\": ").append(sDefaultDenyDangerous ? "true" : "false").append(",\n");
        sb.append("  \"permissions\": {\n");
        int i = 0;
        int total = sDecisions.size();
        for (Map.Entry<String, Boolean> e : sDecisions.entrySet()) {
            sb.append("    \"").append(e.getKey()).append("\": \"")
              .append(Boolean.TRUE.equals(e.getValue()) ? "granted" : "denied").append("\"");
            if (++i < total) sb.append(",");
            sb.append("\n");
        }
        sb.append("  }\n}\n");
        File tmp = new File(parent != null ? parent : new File("."), f.getName() + ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                out.flush();
                try { out.getFD().sync(); } catch (Throwable ignored) {}
            }
            try {
                java.nio.file.Files.move(tmp.toPath(), f.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (Throwable ignored) {
                if (!tmp.renameTo(f)) tmp.delete();
            }
            sLoadedMtime = f.lastModified();
        } catch (Throwable ignored) {
            tmp.delete();
        }
    }

    public static void grantPermission(String permission) {
        if (permission == null || permission.isEmpty()) return;
        synchronized (sLock) {
            sDecisions.put(permission, Boolean.TRUE);
            persistToDiskLocked();
        }
    }

    public static void revokePermission(String permission) {
        if (permission == null || permission.isEmpty()) return;
        synchronized (sLock) {
            sDecisions.put(permission, Boolean.FALSE);
            persistToDiskLocked();
        }
    }

    public static void setDefaultDenyDangerous(boolean denyByDefault) {
        synchronized (sLock) {
            sDefaultDenyDangerous = denyByDefault;
            persistToDiskLocked();
        }
    }

    public static Map<String, Boolean> getPermissionStates() {
        synchronized (sLock) {
            return Collections.unmodifiableMap(new LinkedHashMap<>(sDecisions));
        }
    }

    public static int checkPermission(Context ctx, String permission) {
        if (permission == null || permission.trim().isEmpty()) {
            return PackageManager.PERMISSION_DENIED;
        }
        synchronized (sLock) {
            syncFromDiskLocked(ctx);
            Boolean explicit = sDecisions.get(permission);
            if (explicit != null) {
                return explicit.booleanValue()
                        ? PackageManager.PERMISSION_GRANTED
                        : PackageManager.PERMISSION_DENIED;
            }
            if ((sDefaultDenyDangerous || isStrictEnv()) && isDangerousPermission(permission)) {
                return PackageManager.PERMISSION_DENIED;
            }
            return PackageManager.PERMISSION_GRANTED;
        }
    }
}
