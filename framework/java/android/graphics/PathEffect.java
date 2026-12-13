package android.graphics;

/** Java-side base for effects consumed by AFW Canvas. No native handle is allocated. */
public class PathEffect {
    long native_instance;
    public PathEffect() {}
    public long getNativeInstance() { return native_instance; }
}
