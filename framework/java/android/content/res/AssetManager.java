package android.content.res;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class AssetManager implements AutoCloseable {
    private final List<ZipFile> mZips = new ArrayList<>();

    public AssetManager(ZipFile zip) {
        if (zip != null) mZips.add(zip);
    }

    public AssetManager(ZipFile base, List<ZipFile> splits) {
        if (base != null) mZips.add(base);
        if (splits != null) {
            for (ZipFile z : splits) {
                if (z != null) mZips.add(z);
            }
        }
    }

    public InputStream open(String fileName) throws IOException {
        if (mZips.isEmpty() || fileName == null) throw new FileNotFoundException(String.valueOf(fileName));
        String key = "assets/" + (fileName.startsWith("/") ? fileName.substring(1) : fileName);
        for (ZipFile z : mZips) {
            ZipEntry e = z.getEntry(key);
            if (e != null) return z.getInputStream(e);
        }
        throw new FileNotFoundException(key);
    }

    public InputStream openRawPath(String zipEntryPath) throws IOException {
        if (mZips.isEmpty() || zipEntryPath == null) throw new FileNotFoundException(String.valueOf(zipEntryPath));
        for (ZipFile z : mZips) {
            ZipEntry e = z.getEntry(zipEntryPath);
            if (e != null) return z.getInputStream(e);
        }
        throw new FileNotFoundException(zipEntryPath);
    }

    public String[] list(String path) throws IOException {
        if (mZips.isEmpty()) return new String[0];
        String prefix = "assets/";
        if (path != null && !path.isEmpty()) {
            prefix += path.endsWith("/") ? path : (path + "/");
        }
        List<String> out = new ArrayList<>();
        for (ZipFile z : mZips) {
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                if (n.startsWith(prefix) && n.length() > prefix.length()) {
                    String rest = n.substring(prefix.length());
                    int sl = rest.indexOf('/');
                    String item = sl >= 0 ? rest.substring(0, sl) : rest;
                    if (!out.contains(item)) out.add(item);
                }
            }
        }
        return out.toArray(new String[0]);
    }

    public InputStream open(String fileName, int accessMode) throws IOException {
        return open(fileName);
    }

    public AssetFileDescriptor openFd(String fileName) throws IOException {
        throw new FileNotFoundException(String.valueOf(fileName));
    }

    public AssetFileDescriptor openNonAssetFd(String fileName) throws IOException {
        throw new FileNotFoundException(String.valueOf(fileName));
    }

    public AssetFileDescriptor openNonAssetFd(int cookie, String fileName) throws IOException {
        throw new FileNotFoundException(String.valueOf(fileName));
    }

    public String[] getLocales() {
        return new String[] { "en-US", "he-IL" };
    }

    public void close() {}
}
