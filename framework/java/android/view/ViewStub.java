package android.view;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

public final class ViewStub extends View {
    private int mLayoutResource;
    private int mInflatedId = NO_ID;
    private LayoutInflater mInflater;

    public ViewStub(Context context) { super(context); setVisibility(GONE); }
    public ViewStub(Context context, int layoutResource) {
        super(context); mLayoutResource = layoutResource; setVisibility(GONE);
    }
    public ViewStub(Context context, AttributeSet attrs) {
        super(context, attrs);
        if (attrs != null) {
            mLayoutResource = attrs.getAttributeResourceValue(null, "layout", 0);
            mInflatedId = attrs.getAttributeResourceValue(null, "inflatedId", NO_ID);
        }
        setVisibility(GONE);
    }
    public ViewStub(Context context, AttributeSet attrs, int defStyleAttr) { this(context, attrs); }

    public int getInflatedId() { return mInflatedId; }
    public void setInflatedId(int inflatedId) { mInflatedId = inflatedId; }
    public int getLayoutResource() { return mLayoutResource; }
    public void setLayoutResource(int layoutResource) { mLayoutResource = layoutResource; }
    public void setLayoutInflater(LayoutInflater inflater) { mInflater = inflater; }
    public LayoutInflater getLayoutInflater() { return mInflater; }

    public View inflate() {
        LayoutInflater inf = mInflater != null ? mInflater : LayoutInflater.from(mContext);
        ViewParent vp = getParent();
        ViewGroup parent = (vp instanceof ViewGroup) ? (ViewGroup) vp : null;
        View v = (mLayoutResource != 0) ? inf.inflate(mLayoutResource, parent, false) : new FrameLayout(mContext);
        if (mInflatedId != NO_ID) v.setId(mInflatedId);
        if (parent != null) {
            int idx = parent.indexOfChild(this);
            parent.removeView(this);
            parent.addView(v, idx, getLayoutParams());
        }
        return v;
    }
}
