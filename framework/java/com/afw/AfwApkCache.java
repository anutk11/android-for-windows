package com.afw;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

/**
 * Stage 4 Startup Optimization: Validated warm-start extraction stamp cache.
 *
 * Avoids redundant zlib decompression and disk writes of native libraries (.so)
 * and multi-DEX files (classes2..N.dex) on repeat/warm launches when the APK
 * file size, mtime, and header CRC32 are unchanged AND every extracted artifact
 * still exists on disk with its exact recorded byte length.
 */
public final class AfwApkCache {
    private static final String STAMP_FILE = ".afw_extract_stamp_v1";
    private static final String MAGIC = "AFW_STAMP_V1";

    private AfwApkCache() {}

    public static String computeApkFingerprint(String apkPath) {
        if (apkPath == null) return "";
        File f = new File(apkPath);
        if (!f.isFile()) return "";
        long len = f.length();
        long mtime = f.lastModified();
        CRC32 crc = new CRC32();
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[4096];
            int n = fis.read(buf);
            if (n > 0) crc.update(buf, 0, n);
        } catch (Throwable ignored) {
            return "";
        }
        return len + ":" + mtime + ":" + Long.toHexString(crc.getValue());
    }

    public static final class CacheResult {
        public final boolean hit;
        public final int nativeLibCount;
        public final List<String> extraDexPaths = new ArrayList<>();
        public final List<String> fontEntries = new ArrayList<>();
        CacheResult(boolean hit, int nativeLibCount) {
            this.hit = hit;
            this.nativeLibCount = nativeLibCount;
        }
    }

    public static CacheResult tryRestore(File dataDir, String apkFingerprint,
                                         Map<String, String> arm64LibsOut) {
        if (dataDir == null || apkFingerprint == null || apkFingerprint.isEmpty()) {
            return new CacheResult(false, 0);
        }
        File stamp = new File(dataDir, STAMP_FILE);
        if (!stamp.isFile()) return new CacheResult(false, 0);

        List<String> dexList = new ArrayList<>();
        List<String> fontList = new ArrayList<>();
        List<String[]> arm64Entries = new ArrayList<>();
        int libCount = 0;

        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(stamp), StandardCharsets.UTF_8))) {
            String header = br.readLine();
            if (!MAGIC.equals(header)) return new CacheResult(false, 0);
            String fp = br.readLine();
            if (!apkFingerprint.equals(fp)) return new CacheResult(false, 0);

            String line;
            while ((line = br.readLine()) != null) {
                if (line.isEmpty()) continue;
                int sep1 = line.indexOf('|');
                if (sep1 <= 0) return new CacheResult(false, 0);
                String kind = line.substring(0, sep1);
                String rest = line.substring(sep1 + 1);
                if ("FONT".equals(kind)) {
                    fontList.add(rest);
                    continue;
                }
                int sep2 = rest.lastIndexOf('|');
                if (sep2 <= 0) return new CacheResult(false, 0);
                String payload = rest.substring(0, sep2);
                long expectedSize = Long.parseLong(rest.substring(sep2 + 1));

                if ("X64".equals(kind)) {
                    File f = new File(payload);
                    if (!f.isFile() || f.length() != expectedSize) return new CacheResult(false, 0);
                    libCount++;
                } else if ("ARM64".equals(kind)) {
                    int eq = payload.indexOf('=');
                    if (eq <= 0) return new CacheResult(false, 0);
                    String base = payload.substring(0, eq);
                    String path = payload.substring(eq + 1);
                    File f = new File(path);
                    if (!f.isFile() || f.length() != expectedSize) return new CacheResult(false, 0);
                    arm64Entries.add(new String[]{base, path});
                    libCount++;
                } else if ("DEX".equals(kind)) {
                    File f = new File(payload);
                    if (!f.isFile() || f.length() != expectedSize) return new CacheResult(false, 0);
                    dexList.add(payload);
                } else {
                    return new CacheResult(false, 0);
                }
            }
        } catch (Throwable ignored) {
            return new CacheResult(false, 0);
        }

        if (arm64LibsOut != null) {
            for (String[] pair : arm64Entries) {
                arm64LibsOut.put(pair[0], pair[1]);
            }
        }
        CacheResult res = new CacheResult(true, libCount);
        res.extraDexPaths.addAll(dexList);
        res.fontEntries.addAll(fontList);
        return res;
    }

    public static void saveStamp(File dataDir, String apkFingerprint,
                                 List<String> x64Paths,
                                 Map<String, String> arm64Libs,
                                 List<String> extraDexPaths,
                                 List<String> fontEntries) {
        if (dataDir == null || apkFingerprint == null || apkFingerprint.isEmpty()) return;
        File tmp = new File(dataDir, STAMP_FILE + ".tmp");
        File dst = new File(dataDir, STAMP_FILE);
        try (BufferedWriter bw = new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8))) {
            bw.write(MAGIC); bw.newLine();
            bw.write(apkFingerprint); bw.newLine();
            if (x64Paths != null) {
                for (String p : x64Paths) {
                    File f = new File(p);
                    if (f.isFile()) {
                        bw.write("X64|" + p + "|" + f.length());
                        bw.newLine();
                    }
                }
            }
            if (arm64Libs != null) {
                for (Map.Entry<String, String> e : arm64Libs.entrySet()) {
                    File f = new File(e.getValue());
                    if (f.isFile()) {
                        bw.write("ARM64|" + e.getKey() + "=" + e.getValue() + "|" + f.length());
                        bw.newLine();
                    }
                }
            }
            if (extraDexPaths != null) {
                for (String p : extraDexPaths) {
                    File f = new File(p);
                    if (f.isFile()) {
                        bw.write("DEX|" + p + "|" + f.length());
                        bw.newLine();
                    }
                }
            }
            if (fontEntries != null) {
                for (String fn : fontEntries) {
                    bw.write("FONT|" + fn);
                    bw.newLine();
                }
            }
        } catch (Throwable ignored) {
            tmp.delete();
            return;
        }
        if (dst.exists()) dst.delete();
        tmp.renameTo(dst);
    }
}
