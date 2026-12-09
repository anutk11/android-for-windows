package android.os;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java android.os.FileObserver matching API 34 constants and constructors
 * (avoids UnsatisfiedLinkError from framework.jar's native inotify ObserverThread).
 */
public abstract class FileObserver {
    public static final int ACCESS        = 0x00000001;
    public static final int MODIFY        = 0x00000002;
    public static final int ATTRIB        = 0x00000004;
    public static final int CLOSE_WRITE   = 0x00000008;
    public static final int CLOSE_NOWRITE = 0x00000010;
    public static final int OPEN          = 0x00000020;
    public static final int MOVED_FROM    = 0x00000040;
    public static final int MOVED_TO      = 0x00000080;
    public static final int CREATE        = 0x00000100;
    public static final int DELETE        = 0x00000200;
    public static final int DELETE_SELF   = 0x00000400;
    public static final int MOVE_SELF     = 0x00000800;

    public static final int ALL_EVENTS = ACCESS | MODIFY | ATTRIB | CLOSE_WRITE
            | CLOSE_NOWRITE | OPEN | MOVED_FROM | MOVED_TO | CREATE | DELETE
            | DELETE_SELF | MOVE_SELF;

    private final List<File> mFiles;
    private final int mMask;
    private boolean mWatching = false;

    @Deprecated
    public FileObserver(String path) {
        this(path, ALL_EVENTS);
    }

    public FileObserver(File file) {
        this(file, ALL_EVENTS);
    }

    public FileObserver(List<File> files) {
        this(files, ALL_EVENTS);
    }

    @Deprecated
    public FileObserver(String path, int mask) {
        this(path != null ? new File(path) : null, mask);
    }

    public FileObserver(File file, int mask) {
        this(file != null ? Collections.singletonList(file) : Collections.<File>emptyList(), mask);
    }

    public FileObserver(List<File> files, int mask) {
        mFiles = files != null ? new ArrayList<>(files) : new ArrayList<File>();
        mMask = mask;
    }

    public void startWatching() {
        mWatching = true;
    }

    public void stopWatching() {
        mWatching = false;
    }

    public abstract void onEvent(int event, String path);
}
