package android.graphics;

/** Dash effect over AFW's flattened path contours, in local coordinates. */
public class DashPathEffect extends PathEffect {
    private static final int MAX_STEPS = 32768;
    private final float[] intervals;
    private final double period, phase;

    public DashPathEffect(float[] intervals, float phase) {
        if (intervals == null || intervals.length < 2 || (intervals.length & 1) != 0 ||
                intervals.length > MAX_STEPS || !Float.isFinite(phase))
            throw new IllegalArgumentException("invalid dash pattern");
        this.intervals = intervals.clone();
        double sum = 0;
        for (float v : this.intervals) {
            if (!Float.isFinite(v) || v <= 0) throw new IllegalArgumentException("invalid dash interval");
            sum += v;
        }
        period = sum;
        double offset = phase % period;
        this.phase = offset < 0 ? offset + period : offset;
    }

    // Package-private: Canvas lowers the effect before recording or rasterization.
    // null signals an invalid/over-budget path; never silently draw a solid stroke.
    Path apply(Path source) {
        Path out = new Path();
        double x = 0, y = 0, sx = 0, sy = 0;
        int index = 0, budget = MAX_STEPS;
        double remaining = 0;
        boolean has = false, continuing = false;
        if (source.mCmds.size() > MAX_STEPS) return null;
        for (int k = 0; k < source.mCmds.size(); k++) {
            int cmd = source.mCmds.get(k)[0];
            float[] pt = source.mPts.get(k);
            if (cmd == Path.CMD_MOVE) {
                if (!Float.isFinite(pt[0]) || !Float.isFinite(pt[1])) return null;
                x = sx = pt[0]; y = sy = pt[1];
                has = true; continuing = false;
                index = 0; double offset = phase;
                while (offset >= intervals[index]) {
                    if (--budget < 0) return null;
                    offset -= intervals[index];
                    index = (index + 1) % intervals.length;
                }
                remaining = intervals[index] - offset;
                continue;
            }
            if (!has) continue;
            double ex = cmd == Path.CMD_CLOSE ? sx : pt[0];
            double ey = cmd == Path.CMD_CLOSE ? sy : pt[1];
            double dx = ex - x, dy = ey - y, length = Math.hypot(dx, dy);
            if (!Double.isFinite(length)) return null;
            double at = 0;
            while (at < length) {
                if (--budget < 0) return null;
                double step = Math.min(remaining, length - at);
                double next = at + step;
                if (!(next > at)) return null;
                if ((index & 1) == 0) {
                    if (!continuing) out.moveTo((float)(x + dx * (at / length)),
                                                (float)(y + dy * (at / length)));
                    out.lineTo((float)(x + dx * (next / length)),
                               (float)(y + dy * (next / length)));
                    continuing = true;
                }
                at = next;
                remaining -= step;
                if (remaining <= 0) {
                    index = (index + 1) % intervals.length;
                    remaining = intervals[index];
                    continuing = false;
                }
            }
            x = ex; y = ey;
        }
        return out;
    }
}
