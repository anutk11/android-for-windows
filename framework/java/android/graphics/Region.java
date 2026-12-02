package android.graphics;

import android.os.Parcel;
import android.os.Parcelable;

/** Pure-Java android.graphics.Region overriding native Skia JNI in Android 14 framework.jar. */
public class Region implements Parcelable {
    public enum Op {
        DIFFERENCE, INTERSECT, UNION, XOR, REVERSE_DIFFERENCE, REPLACE
    }

    public static final Parcelable.Creator<Region> CREATOR = new Parcelable.Creator<Region>() {
        @Override public Region createFromParcel(Parcel p) {
            return new Region(p.readInt(), p.readInt(), p.readInt(), p.readInt());
        }
        @Override public Region[] newArray(int size) { return new Region[size]; }
    };

    private final Rect mBounds = new Rect();

    public Region() {}
    public Region(Region region) { if (region != null) mBounds.set(region.mBounds); }
    public Region(Rect r) { if (r != null) mBounds.set(r); }
    public Region(int left, int top, int right, int bottom) { mBounds.set(left, top, right, bottom); }

    public void setEmpty() { mBounds.setEmpty(); }
    public boolean set(Region region) {
        if (region == null) { mBounds.setEmpty(); return false; }
        mBounds.set(region.mBounds);
        return !mBounds.isEmpty();
    }
    public boolean set(Rect r) {
        if (r == null) { mBounds.setEmpty(); return false; }
        mBounds.set(r);
        return !mBounds.isEmpty();
    }
    public boolean set(int left, int top, int right, int bottom) {
        mBounds.set(left, top, right, bottom);
        return !mBounds.isEmpty();
    }
    public boolean setPath(Path path, Region clip) {
        if (path == null) { mBounds.setEmpty(); return false; }
        RectF rf = new RectF();
        path.computeBounds(rf, true);
        mBounds.set((int) Math.floor(rf.left), (int) Math.floor(rf.top),
                    (int) Math.ceil(rf.right), (int) Math.ceil(rf.bottom));
        if (clip != null && !clip.mBounds.isEmpty()) {
            if (!mBounds.intersect(clip.mBounds)) mBounds.setEmpty();
        }
        return !mBounds.isEmpty();
    }

    public boolean isEmpty() { return mBounds.isEmpty(); }
    public boolean isRect() { return !mBounds.isEmpty(); }
    public boolean isComplex() { return false; }
    public Rect getBounds() { return new Rect(mBounds); }
    public boolean getBounds(Rect r) {
        if (r != null) r.set(mBounds);
        return !mBounds.isEmpty();
    }
    public Path getBoundaryPath() {
        Path p = new Path();
        getBoundaryPath(p);
        return p;
    }
    public boolean getBoundaryPath(Path path) {
        if (path == null || mBounds.isEmpty()) return false;
        path.addRect(mBounds.left, mBounds.top, mBounds.right, mBounds.bottom, Path.Direction.CW);
        return true;
    }

    public boolean contains(int x, int y) { return mBounds.contains(x, y); }
    public boolean quickContains(Rect r) { return r != null && mBounds.contains(r); }
    public boolean quickContains(int left, int top, int right, int bottom) {
        return mBounds.contains(left, top, right, bottom);
    }
    public boolean quickReject(Rect r) { return r == null || !Rect.intersects(mBounds, r); }
    public boolean quickReject(int left, int top, int right, int bottom) {
        return !Rect.intersects(mBounds, new Rect(left, top, right, bottom));
    }
    public boolean quickReject(Region rgn) { return rgn == null || quickReject(rgn.mBounds); }

    public void translate(int dx, int dy) { mBounds.offset(dx, dy); }
    public void translate(int dx, int dy, Region dst) {
        if (dst != null) {
            dst.mBounds.set(mBounds);
            dst.mBounds.offset(dx, dy);
        }
    }

    public final boolean union(Rect r) { return op(r, Op.UNION); }

    public boolean op(Rect r, Op op) {
        if (r == null) return !mBounds.isEmpty();
        return op(r.left, r.top, r.right, r.bottom, op);
    }

    public boolean op(int left, int top, int right, int bottom, Op op) {
        if (op == Op.REPLACE) {
            mBounds.set(left, top, right, bottom);
        } else if (op == Op.UNION) {
            mBounds.union(left, top, right, bottom);
        } else if (op == Op.INTERSECT) {
            if (!mBounds.intersect(left, top, right, bottom)) mBounds.setEmpty();
        } else if (op == Op.DIFFERENCE) {
            if (left <= mBounds.left && top <= mBounds.top && right >= mBounds.right && bottom >= mBounds.bottom) {
                mBounds.setEmpty();
            }
        }
        return !mBounds.isEmpty();
    }

    public boolean op(Region region, Op op) {
        return op(this, region, op);
    }

    public boolean op(Rect rect, Region region, Op op) {
        if (region == null) return false;
        mBounds.set(rect != null ? rect : new Rect());
        return op(region.mBounds, op);
    }

    public boolean op(Region region1, Region region2, Op op) {
        if (region1 == null || region2 == null) { mBounds.setEmpty(); return false; }
        mBounds.set(region1.mBounds);
        return op(region2.mBounds, op);
    }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel p, int flags) {
        p.writeInt(mBounds.left);
        p.writeInt(mBounds.top);
        p.writeInt(mBounds.right);
        p.writeInt(mBounds.bottom);
    }
    @Override public String toString() { return "Region(" + mBounds + ")"; }
    @Override public boolean equals(Object obj) {
        return (obj instanceof Region) && mBounds.equals(((Region) obj).mBounds);
    }
}
