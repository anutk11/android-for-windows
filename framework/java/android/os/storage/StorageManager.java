package android.os.storage;

import android.os.Environment;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public class StorageManager {
    public static final UUID UUID_DEFAULT = UUID.fromString("41217664-9172-527a-b3d5-edabb50a7d69");
    public static final String ACTION_MANAGE_STORAGE = "android.os.storage.action.MANAGE_STORAGE";

    public UUID getUuidForPath(File path) throws IOException {
        return UUID_DEFAULT;
    }

    public long getAllocatableBytes(UUID storageUuid) throws IOException {
        File ext = Environment.getExternalStorageDirectory();
        long free = ext != null ? ext.getUsableSpace() : 0L;
        return free > 0 ? free : 4L * 1024L * 1024L * 1024L;
    }

    public long getCacheQuotaBytes(UUID storageUuid) throws IOException {
        return 256L * 1024L * 1024L;
    }

    public long getCacheSizeBytes(UUID storageUuid) throws IOException {
        return 0L;
    }

    public void allocateBytes(UUID storageUuid, long bytes) throws IOException {}
    public boolean isAllocationSupported(java.io.FileDescriptor fd) { return false; }
    public boolean isEncrypted(File file) { return false; }
    public boolean isCheckpointSupported() { return false; }
    public List<StorageVolume> getStorageVolumes() { return Collections.emptyList(); }
    public StorageVolume getPrimaryStorageVolume() { return null; }
    public StorageVolume getStorageVolume(File file) { return null; }
}
