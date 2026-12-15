package android.view.autofill;

import android.os.Parcel;
import android.os.Parcelable;
import android.view.View;

public final class AutofillId implements Parcelable {
    private final int mViewId;
    private final boolean mVirtual;
    private final int mVirtualId;

    AutofillId() {
        this(0, false, 0);
    }

    public AutofillId(int id) {
        this(id, false, 0);
    }

    public AutofillId(AutofillId hostId, int virtualChildId) {
        this(hostId != null ? hostId.mViewId : 0, true, virtualChildId);
    }

    private AutofillId(int viewId, boolean virtual, int virtualId) {
        mViewId = viewId;
        mVirtual = virtual;
        mVirtualId = virtualId;
    }

    public static AutofillId create(View host, int virtualId) {
        if (host == null) throw new NullPointerException("host cannot be null");
        return new AutofillId(host.getAutofillId(), virtualId);
    }

    public int getViewId() { return mViewId; }
    public boolean isVirtualInt() { return mVirtual; }
    public int getVirtualChildIntId() { return mVirtualId; }

    @Override
    public int hashCode() {
        int r = 31 + mViewId;
        r = 31 * r + (mVirtual ? 1 : 0);
        r = 31 * r + mVirtualId;
        return r;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof AutofillId)) return false;
        AutofillId other = (AutofillId) obj;
        return mViewId == other.mViewId && mVirtual == other.mVirtual && mVirtualId == other.mVirtualId;
    }

    @Override
    public String toString() {
        return mVirtual ? (mViewId + "@" + mVirtualId) : String.valueOf(mViewId);
    }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel parcel, int flags) {
        parcel.writeInt(mViewId);
        parcel.writeInt(mVirtual ? 1 : 0);
        parcel.writeInt(mVirtualId);
    }

    public static final Parcelable.Creator<AutofillId> CREATOR = new Parcelable.Creator<AutofillId>() {
        @Override public AutofillId createFromParcel(Parcel in) {
            return new AutofillId(in.readInt(), in.readInt() != 0, in.readInt());
        }
        @Override public AutofillId[] newArray(int size) { return new AutofillId[size]; }
    };
}
