package android.app;

public class ActivityManager {
    public static class MemoryInfo {
        public long availMem = 4L * 1024L * 1024L * 1024L;
        public long totalMem = 8L * 1024L * 1024L * 1024L;
        public long threshold = 128L * 1024L * 1024L;
        public boolean lowMemory = false;
    }

    public int getMemoryClass() { return 256; }
    public int getLargeMemoryClass() { return 512; }
    public boolean isLowRamDevice() { return false; }
    public void getMemoryInfo(MemoryInfo outInfo) {
        if (outInfo != null) {
            outInfo.availMem = 4L * 1024L * 1024L * 1024L;
            outInfo.totalMem = 8L * 1024L * 1024L * 1024L;
            outInfo.lowMemory = false;
        }
    }
}
