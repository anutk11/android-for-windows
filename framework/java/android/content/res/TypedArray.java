package android.content.res;

import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import com.afw.AfwAxml;
import com.afw.AfwNodeHolder;
import java.util.ArrayList;
import java.util.List;

public class TypedArray implements AutoCloseable {
    private final Resources mResources;
    private final int[] mAttrs;
    private final AfwAxml.Attr[] mResolved;
    private final int[] mPresentIndices;
    private boolean mRecycled = false;

    public TypedArray(Resources res, int[] attrs) {
        this(res, null, attrs);
    }

    public TypedArray(Resources res, AttributeSet set, int[] attrs) {
        mResources = res;
        mAttrs = attrs != null ? attrs : new int[0];
        mResolved = new AfwAxml.Attr[mAttrs.length];
        AfwAxml.Node node = (set instanceof AfwNodeHolder) ? ((AfwNodeHolder) set).getAfwNode() : null;
        List<Integer> present = new ArrayList<>();
        if (node != null && !node.attrs.isEmpty()) {
            for (int i = 0; i < mAttrs.length; i++) {
                int attrId = mAttrs[i];
                AfwAxml.Attr match = findAttr(node, attrId);
                if (match != null) {
                    mResolved[i] = match;
                    present.add(i);
                }
            }
        }
        mPresentIndices = new int[present.size()];
        for (int i = 0; i < present.size(); i++) mPresentIndices[i] = present.get(i);
    }

    private AfwAxml.Attr findAttr(AfwAxml.Node node, int attrId) {
        if (attrId == 0) return null;
        for (AfwAxml.Attr a : node.attrs) {
            if (a.resourceId == attrId) return a;
        }
        if (mResources != null) {
            String name = mResources.getResourceEntryName(attrId);
            if (name != null && !name.startsWith("id_")) {
                for (AfwAxml.Attr a : node.attrs) {
                    if (name.equals(a.name)) return a;
                }
            }
        }
        return null;
    }

    private String attrName(int index) {
        if (mResources == null || index < 0 || index >= mAttrs.length || mAttrs[index] == 0) return null;
        return mResources.getResourceEntryName(mAttrs[index]);
    }

    private boolean isThemeCheckAttr(int index) {
        if (index < 0 || index >= mAttrs.length) return false;
        int attrId = mAttrs[index];
        if (attrId == 0x01010056) return true; // android.R.attr.windowNoTitle
        String name = attrName(index);
        if (name == null) return false;
        return "windowActionBar".equals(name)
            || "windowNoTitle".equals(name)
            || "colorPrimary".equals(name)
            || "colorOnPrimary".equals(name)
            || "colorSecondary".equals(name)
            || "colorSurface".equals(name)
            || "isMaterialTheme".equals(name)
            || "isMaterial3Theme".equals(name)
            || "textAppearance".equals(name);
    }

    public Resources getResources() { return mResources; }
    public int length() { return mAttrs.length; }
    public int getIndexCount() { return mPresentIndices.length; }
    public int getIndex(int at) {
        return (at >= 0 && at < mPresentIndices.length) ? mPresentIndices[at] : 0;
    }

    public boolean hasValue(int index) {
        if (index < 0 || index >= mAttrs.length) return false;
        return mResolved[index] != null || isThemeCheckAttr(index);
    }

    public boolean hasValueOrEmpty(int index) { return hasValue(index); }

    public int getType(int index) {
        TypedValue tv = peekValue(index);
        return tv != null ? tv.type : TypedValue.TYPE_NULL;
    }

    public CharSequence getText(int index) { return getString(index); }

    public String getString(int index) {
        if (index < 0 || index >= mResolved.length) return null;
        AfwAxml.Attr a = mResolved[index];
        if (a == null) return null;
        if (a.valueType == AfwAxml.TYPE_REFERENCE && mResources != null && a.valueData != 0) {
            return mResources.getString(a.valueData);
        }
        return a.stringValue;
    }

    public String getNonResourceString(int index) {
        if (index < 0 || index >= mResolved.length) return null;
        AfwAxml.Attr a = mResolved[index];
        return (a != null && a.valueType == AfwAxml.TYPE_STRING) ? a.stringValue : null;
    }

    public boolean getBoolean(int index, boolean defValue) {
        if (index >= 0 && index < mAttrs.length) {
            AfwAxml.Attr a = mResolved[index];
            if (a != null) {
                if (a.valueType == AfwAxml.TYPE_REFERENCE && mResources != null) {
                    return mResources.getBoolean(a.valueData);
                }
                return a.valueData != 0;
            }
            int attrId = mAttrs[index];
            if (attrId == 0x01010056) return true; // android.R.attr.windowNoTitle
            String name = attrName(index);
            if ("windowNoTitle".equals(name)) return true;
            if ("windowActionBar".equals(name)) return false;
            if ("isMaterialTheme".equals(name) || "isMaterial3Theme".equals(name)) return true;
        }
        return defValue;
    }

    public int getInt(int index, int defValue) {
        if (index < 0 || index >= mResolved.length) return defValue;
        AfwAxml.Attr a = mResolved[index];
        if (a == null) return defValue;
        if (a.valueType == AfwAxml.TYPE_REFERENCE && mResources != null) {
            return mResources.getInteger(a.valueData);
        }
        return a.valueData;
    }

    public int getInteger(int index, int defValue) { return getInt(index, defValue); }

    public float getFloat(int index, float defValue) {
        if (index < 0 || index >= mResolved.length) return defValue;
        AfwAxml.Attr a = mResolved[index];
        if (a == null) return defValue;
        if (a.valueType == AfwAxml.TYPE_FLOAT) return Float.intBitsToFloat(a.valueData);
        if (a.valueType == AfwAxml.TYPE_INT_DEC || a.valueType == AfwAxml.TYPE_INT_HEX) return (float) a.valueData;
        return defValue;
    }

    public int getColor(int index, int defValue) {
        if (index < 0 || index >= mResolved.length) return defValue;
        AfwAxml.Attr a = mResolved[index];
        if (a != null) {
            if (a.valueType == AfwAxml.TYPE_REFERENCE && mResources != null) {
                return mResources.getColor(a.valueData);
            }
            if (a.valueType == TypedValue.TYPE_ATTRIBUTE && mResources != null) {
                TypedValue tv = new TypedValue();
                if (mResources.newTheme().resolveAttribute(a.valueData, tv, true)
                        && tv.type >= 0x1c && tv.type <= 0x1f) return tv.data;
            }
            if (a.valueType >= 0x1c && a.valueType <= 0x1f) return a.valueData;
        }
        return defValue;
    }

    public ColorStateList getColorStateList(int index) {
        if (index >= 0 && index < mResolved.length && mResolved[index] != null) {
            return ColorStateList.valueOf(getColor(index, 0xFF000000));
        }
        return null;
    }

    private DisplayMetrics metrics() {
        return mResources != null ? mResources.getDisplayMetrics() : new DisplayMetrics();
    }

    public float getDimension(int index, float defValue) {
        if (index < 0 || index >= mResolved.length) return defValue;
        AfwAxml.Attr a = mResolved[index];
        if (a == null) return defValue;
        if (a.valueType == AfwAxml.TYPE_DIMENSION) return TypedValue.complexToDimension(a.valueData, metrics());
        if (a.valueType == TypedValue.TYPE_ATTRIBUTE && mResources != null) {
            TypedValue tv = new TypedValue();
            if (mResources.newTheme().resolveAttribute(a.valueData, tv, true) && tv.type == TypedValue.TYPE_DIMENSION) {
                return TypedValue.complexToDimension(tv.data, metrics());
            }
        }
        if (a.valueType == AfwAxml.TYPE_REFERENCE && mResources != null) return mResources.getDimension(a.valueData);
        return defValue;
    }

    public int getDimensionPixelOffset(int index, int defValue) {
        if (index < 0 || index >= mResolved.length) return defValue;
        AfwAxml.Attr a = mResolved[index];
        if (a == null) return defValue;
        if (a.valueType == AfwAxml.TYPE_DIMENSION) return TypedValue.complexToDimensionPixelOffset(a.valueData, metrics());
        if (a.valueType == TypedValue.TYPE_ATTRIBUTE && mResources != null) {
            TypedValue tv = new TypedValue();
            if (mResources.newTheme().resolveAttribute(a.valueData, tv, true) && tv.type == TypedValue.TYPE_DIMENSION) {
                return TypedValue.complexToDimensionPixelOffset(tv.data, metrics());
            }
        }
        if (a.valueType == AfwAxml.TYPE_REFERENCE && mResources != null) return mResources.getDimensionPixelOffset(a.valueData);
        return defValue;
    }

    public int getDimensionPixelSize(int index, int defValue) {
        if (index < 0 || index >= mResolved.length) return defValue;
        AfwAxml.Attr a = mResolved[index];
        if (a == null) return defValue;
        if (a.valueType == AfwAxml.TYPE_DIMENSION) return TypedValue.complexToDimensionPixelSize(a.valueData, metrics());
        if (a.valueType == TypedValue.TYPE_ATTRIBUTE && mResources != null) {
            TypedValue tv = new TypedValue();
            if (mResources.newTheme().resolveAttribute(a.valueData, tv, true) && tv.type == TypedValue.TYPE_DIMENSION) {
                return TypedValue.complexToDimensionPixelSize(tv.data, metrics());
            }
        }
        if (a.valueType == AfwAxml.TYPE_REFERENCE && mResources != null) return mResources.getDimensionPixelSize(a.valueData);
        return defValue;
    }

    public int getLayoutDimension(int index, int defValue) {
        if (index < 0 || index >= mResolved.length) return defValue;
        AfwAxml.Attr a = mResolved[index];
        if (a == null) return defValue;
        if (a.valueType == AfwAxml.TYPE_DIMENSION) return TypedValue.complexToDimensionPixelSize(a.valueData, metrics());
        if (a.valueType == TypedValue.TYPE_ATTRIBUTE && mResources != null) {
            TypedValue tv = new TypedValue();
            if (mResources.newTheme().resolveAttribute(a.valueData, tv, true) && tv.type == TypedValue.TYPE_DIMENSION) {
                return TypedValue.complexToDimensionPixelSize(tv.data, metrics());
            }
        }
        if (a.valueType == AfwAxml.TYPE_REFERENCE && mResources != null) {
            return mResources.getDimensionPixelSize(a.valueData);
        }
        if (a.valueType == AfwAxml.TYPE_INT_DEC || a.valueType == AfwAxml.TYPE_INT_HEX) return a.valueData;
        return defValue;
    }

    public int getLayoutDimension(int index, String name) {
        return getLayoutDimension(index, -2);
    }

    public float getFraction(int index, int base, int pbase, float defValue) { return defValue; }

    public int getResourceId(int index, int defValue) {
        if (index < 0 || index >= mResolved.length) return defValue;
        AfwAxml.Attr a = mResolved[index];
        if (a != null && a.valueType == AfwAxml.TYPE_REFERENCE && a.valueData != 0) {
            return a.valueData;
        }
        return defValue;
    }

    public Drawable getDrawable(int index) {
        int resId = getResourceId(index, 0);
        if (resId != 0 && mResources != null) return mResources.getDrawable(resId);
        return null;
    }

    public CharSequence[] getTextArray(int index) { return new CharSequence[0]; }

    public boolean getValue(int index, TypedValue outValue) {
        if (outValue == null || index < 0 || index >= mAttrs.length) return false;
        AfwAxml.Attr a = mResolved[index];
        if (a != null) {
            outValue.type = a.valueType;
            outValue.data = a.valueData;
            outValue.string = a.stringValue;
            outValue.resourceId = (a.valueType == AfwAxml.TYPE_REFERENCE) ? a.valueData : 0;
            return true;
        }
        if (isThemeCheckAttr(index)) {
            String name = attrName(index);
            if ("windowActionBar".equals(name)) {
                outValue.type = TypedValue.TYPE_INT_BOOLEAN;
                outValue.data = 0;
            } else if ("windowNoTitle".equals(name) || mAttrs[index] == 0x01010056
                    || "isMaterialTheme".equals(name) || "isMaterial3Theme".equals(name)) {
                outValue.type = TypedValue.TYPE_INT_BOOLEAN;
                outValue.data = 1;
            } else {
                outValue.type = TypedValue.TYPE_INT_COLOR_ARGB8;
                outValue.data = 0xFF6200EE;
            }
            outValue.resourceId = mAttrs[index];
            outValue.string = null;
            return true;
        }
        return false;
    }

    public TypedValue peekValue(int index) {
        TypedValue tv = new TypedValue();
        return getValue(index, tv) ? tv : null;
    }

    public int getChangingConfigurations() { return 0; }
    public String getPositionDescription() { return "<afw-typed-array>"; }
    public void recycle() { mRecycled = true; }
    @Override public void close() { recycle(); }
}
