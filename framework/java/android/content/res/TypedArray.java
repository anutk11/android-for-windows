package android.content.res;

import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;

public class TypedArray implements AutoCloseable {
    private final Resources mResources;
    private final int[] mAttrs;
    private boolean mRecycled = false;

    public TypedArray(Resources res, int[] attrs) {
        mResources = res;
        mAttrs = attrs != null ? attrs : new int[0];
    }

    public Resources getResources() { return mResources; }
    public int length() { return mAttrs.length; }
    public int getIndexCount() { return 0; }
    public int getIndex(int at) { return at; }
    public boolean hasValue(int index) { return index >= 0 && index < mAttrs.length; }
    public boolean hasValueOrEmpty(int index) { return hasValue(index); }
    public int getType(int index) { return TypedValue.TYPE_NULL; }

    public CharSequence getText(int index) { return null; }
    public String getString(int index) { return null; }
    public String getNonResourceString(int index) { return null; }
    public boolean getBoolean(int index, boolean defValue) {
        if (index >= 0 && index < mAttrs.length) {
            int attrId = mAttrs[index];
            if (attrId == 0x01010056) return true; // android.R.attr.windowNoTitle
            if (mResources != null && attrId != 0) {
                String name = mResources.getResourceEntryName(attrId);
                if ("windowNoTitle".equals(name)) return true;
                if ("windowActionBar".equals(name)) return false;
            }
        }
        return defValue;
    }
    public int getInt(int index, int defValue) { return defValue; }
    public int getInteger(int index, int defValue) { return defValue; }
    public float getFloat(int index, float defValue) { return defValue; }
    public int getColor(int index, int defValue) { return defValue; }
    public ColorStateList getColorStateList(int index) { return ColorStateList.valueOf(0xFF000000); }
    public float getDimension(int index, float defValue) { return defValue; }
    public int getDimensionPixelOffset(int index, int defValue) { return defValue; }
    public int getDimensionPixelSize(int index, int defValue) { return defValue; }
    public int getLayoutDimension(int index, int defValue) { return defValue; }
    public int getLayoutDimension(int index, String name) { return -2; }
    public float getFraction(int index, int base, int pbase, float defValue) { return defValue; }
    public int getResourceId(int index, int defValue) { return defValue; }
    public Drawable getDrawable(int index) { return null; }
    public CharSequence[] getTextArray(int index) { return new CharSequence[0]; }
    public boolean getValue(int index, TypedValue outValue) { return false; }
    public TypedValue peekValue(int index) { return null; }
    public int getChangingConfigurations() { return 0; }
    public String getPositionDescription() { return "<afw-typed-array>"; }
    public void recycle() { mRecycled = true; }
    @Override public void close() { recycle(); }
}
