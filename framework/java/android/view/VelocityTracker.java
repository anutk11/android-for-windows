package android.view;

/**
 * Pure-Java VelocityTracker for touch flings, DrawerLayout, ViewPager2,
 * RecyclerView, and ScrollView without requiring Android's native JNI bridge.
 */
public final class VelocityTracker {
    private static final int POOL_MAX = 4;
    private static final VelocityTracker[] sPool = new VelocityTracker[POOL_MAX];
    private static int sPoolSize = 0;

    private static final int MAX_POINTERS = 16;
    private static final int HISTORY_SIZE = 20;
    private static final long HORIZON_MS = 100L;

    private static final class PointerTrack {
        int id = -1;
        final float[] x = new float[HISTORY_SIZE];
        final float[] y = new float[HISTORY_SIZE];
        final long[] t = new long[HISTORY_SIZE];
        int head = 0;
        int count = 0;
        float vx = 0f;
        float vy = 0f;

        void reset() {
            id = -1;
            head = 0;
            count = 0;
            vx = 0f;
            vy = 0f;
        }

        void add(long timeMs, float px, float py) {
            if (count > 0) {
                int prev = (head - 1 + HISTORY_SIZE) % HISTORY_SIZE;
                if (timeMs < t[prev]) {
                    count = 0;
                    head = 0;
                } else if (timeMs == t[prev]) {
                    x[prev] = px;
                    y[prev] = py;
                    return;
                }
            }
            x[head] = px;
            y[head] = py;
            t[head] = timeMs;
            head = (head + 1) % HISTORY_SIZE;
            if (count < HISTORY_SIZE) count++;
        }

        void compute(int units, float maxVelocity) {
            vx = 0f;
            vy = 0f;
            if (count < 2 || units <= 0) return;

            int newestIdx = (head - 1 + HISTORY_SIZE) % HISTORY_SIZE;
            long newestT = t[newestIdx];
            float newestX = x[newestIdx];
            float newestY = y[newestIdx];

            // Find oldest sample within HORIZON_MS of the newest sample.
            int oldestIdx = newestIdx;
            for (int i = 1; i < count; i++) {
                int idx = (newestIdx - i + HISTORY_SIZE) % HISTORY_SIZE;
                long age = newestT - t[idx];
                if (age > HORIZON_MS) break;
                oldestIdx = idx;
            }
            if (oldestIdx == newestIdx) {
                // Fall back to the immediately preceding sample if time gap > HORIZON_MS.
                oldestIdx = (newestIdx - 1 + HISTORY_SIZE) % HISTORY_SIZE;
            }
            long dt = newestT - t[oldestIdx];
            if (dt <= 0) return;

            float scale = (float) units / (float) dt;
            float cx = (newestX - x[oldestIdx]) * scale;
            float cy = (newestY - y[oldestIdx]) * scale;
            vx = clamp(cx, maxVelocity);
            vy = clamp(cy, maxVelocity);
        }

        private static float clamp(float v, float maxV) {
            if (Float.isNaN(v) || Float.isInfinite(v)) return 0f;
            if (Float.isNaN(maxV) || maxV <= 0f) return 0f;
            if (v > maxV) return maxV;
            if (v < -maxV) return -maxV;
            return v;
        }
    }

    private final PointerTrack[] mTracks = new PointerTrack[MAX_POINTERS];
    private int mActivePointerId = -1;
    private boolean mRecycled = false;

    VelocityTracker() {
        for (int i = 0; i < MAX_POINTERS; i++) {
            mTracks[i] = new PointerTrack();
        }
    }

    public static VelocityTracker obtain() {
        synchronized (sPool) {
            if (sPoolSize > 0) {
                VelocityTracker vt = sPool[--sPoolSize];
                sPool[sPoolSize] = null;
                vt.mRecycled = false;
                vt.clear();
                return vt;
            }
        }
        return new VelocityTracker();
    }

    public void recycle() {
        synchronized (sPool) {
            if (mRecycled) return;
            mRecycled = true;
            clear();
            if (sPoolSize < POOL_MAX) {
                sPool[sPoolSize++] = this;
            }
        }
    }

    public boolean isAxisSupported(int axis) {
        return axis == MotionEvent.AXIS_X
            || axis == MotionEvent.AXIS_Y;
    }

    public void clear() {
        mActivePointerId = -1;
        for (int i = 0; i < MAX_POINTERS; i++) {
            mTracks[i].reset();
        }
    }

    private PointerTrack findTrack(int id) {
        for (int i = 0; i < MAX_POINTERS; i++) {
            if (mTracks[i].id == id) return mTracks[i];
        }
        return null;
    }

    private PointerTrack findOrCreateTrack(int id) {
        PointerTrack empty = null;
        for (int i = 0; i < MAX_POINTERS; i++) {
            if (mTracks[i].id == id) return mTracks[i];
            if (empty == null && mTracks[i].id == -1) empty = mTracks[i];
        }
        if (empty != null) {
            empty.reset();
            empty.id = id;
            return empty;
        }
        // Evict slot 0 if all slots are occupied.
        mTracks[0].reset();
        mTracks[0].id = id;
        return mTracks[0];
    }

    public void addMovement(MotionEvent event) {
        if (event == null) return;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            clear();
            return;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            clear();
        }
        int count = event.getPointerCount();
        long timeMs = event.getEventTime();
        for (int i = 0; i < count; i++) {
            int pid = event.getPointerId(i);
            if (pid < 0) continue;
            if (i == 0 && mActivePointerId == -1) {
                mActivePointerId = pid;
            }
            PointerTrack tr = findOrCreateTrack(pid);
            tr.add(timeMs, event.getX(i), event.getY(i));
        }
    }

    public void computeCurrentVelocity(int units) {
        computeCurrentVelocity(units, Float.MAX_VALUE);
    }

    public void computeCurrentVelocity(int units, float maxVelocity) {
        for (int i = 0; i < MAX_POINTERS; i++) {
            if (mTracks[i].id != -1) {
                mTracks[i].compute(units, maxVelocity);
            }
        }
    }

    public float getXVelocity() {
        return getXVelocity(mActivePointerId);
    }

    public float getYVelocity() {
        return getYVelocity(mActivePointerId);
    }

    public float getXVelocity(int id) {
        if (id < 0) return 0f;
        PointerTrack tr = findTrack(id);
        return tr != null ? tr.vx : 0f;
    }

    public float getYVelocity(int id) {
        if (id < 0) return 0f;
        PointerTrack tr = findTrack(id);
        return tr != null ? tr.vy : 0f;
    }

    public float getAxisVelocity(int axis) {
        return getAxisVelocity(axis, mActivePointerId);
    }

    public float getAxisVelocity(int axis, int id) {
        if (axis == MotionEvent.AXIS_X) return getXVelocity(id);
        if (axis == MotionEvent.AXIS_Y) return getYVelocity(id);
        return 0f;
    }
}
