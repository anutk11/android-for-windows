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
    private final Resources.Theme mTheme;
    private final int[] mAttrs;
    private final AfwAxml.Attr[] mResolved;
    private final int[] mResolvedResIds;
    private final boolean[] mExplicitNull;
    private final int[] mPresentIndices;
    private boolean mRecycled = false;

    public TypedArray(Resources res, int[] attrs) {
        this(res, null, null, attrs, 0, 0);
    }

    public TypedArray(Resources res, AttributeSet set, int[] attrs) {
        this(res, null, set, attrs, 0, 0);
    }

    TypedArray(Resources res, Resources.Theme theme, AttributeSet set, int[] attrs,
               int defStyleAttr, int defStyleRes) {
        mResources = res;
        mTheme = theme;
        mAttrs = attrs != null ? attrs : new int[0];
        mResolved = new AfwAxml.Attr[mAttrs.length];
        mResolvedResIds = new int[mAttrs.length];
        mExplicitNull = new boolean[mAttrs.length];
        AfwAxml.Node node = (set instanceof AfwNodeHolder) ? ((AfwNodeHolder) set).getAfwNode() : null;

        int xmlStyleRes = 0;
        if (node != null) {
            AfwAxml.Attr sa = node.attr("style");
            if (sa != null && sa.valueType == AfwAxml.TYPE_REFERENCE && sa.valueData != 0) {
                xmlStyleRes = sa.valueData;
            }
        }

        int defStyleFromAttr = 0;
        if (defStyleAttr != 0 && theme != null && res != null) {
            TypedValue dtv = new TypedValue();
            if (theme.resolveAttributeFromStyles(defStyleAttr, dtv, false, 0)) {
                int cand = (dtv.type == TypedValue.TYPE_REFERENCE) ? dtv.data : dtv.resourceId;
                if (cand != 0 && res.hasStyle(cand)) {
                    defStyleFromAttr = cand;
                }
            }
        }
        int effectiveDefStyleRes = (defStyleFromAttr != 0) ? 0 : defStyleRes;

        TypedValue tv = new TypedValue();
        List<Integer> present = new ArrayList<>();
        for (int i = 0; i < mAttrs.length; i++) {
            int attrId = mAttrs[i];
            if (attrId == 0) continue;

            // 1. Explicit XML attribute on the View element
            AfwAxml.Attr match = (node != null && !node.attrs.isEmpty()) ? findAttr(node, attrId) : null;
            if (match != null) {
                // @null (TYPE_REFERENCE, 0) or TYPE_NULL explicitly clears the attribute
                if (match.valueType == TypedValue.TYPE_NULL
                        || (match.valueType == AfwAxml.TYPE_REFERENCE && match.valueData == 0)) {
                    mExplicitNull[i] = true;
                    continue;
                }
                if (match.valueType == TypedValue.TYPE_ATTRIBUTE && theme != null && match.valueData != 0) {
                    tv.type = TypedValue.TYPE_NULL;
                    tv.data = 0;
                    tv.resourceId = 0;
                    tv.string = null;
                    if (theme.resolveAttribute(match.valueData, tv, false)
                            && tv.type != TypedValue.TYPE_NULL
                            && !(tv.type == TypedValue.TYPE_REFERENCE && tv.data == 0)) {
                        AfwAxml.Attr resolved = new AfwAxml.Attr(
                            match.name, attrId, tv.type, tv.data,
                            (tv.string != null) ? tv.string.toString() : null);
                        mResolved[i] = resolved;
                        mResolvedResIds[i] = (tv.resourceId != 0) ? tv.resourceId
                            : ((tv.type == AfwAxml.TYPE_REFERENCE) ? tv.data : 0);
                        present.add(i);
                        continue;
                    }
                    continue;
                }
                mResolved[i] = match;
                mResolvedResIds[i] = (match.valueType == AfwAxml.TYPE_REFERENCE) ? match.valueData : 0;
                present.add(i);
                continue;
            }

            // 2-5. Style & Theme resolution chain: xmlStyle -> defStyleAttr/defStyleRes -> Theme
            if (res == null) continue;
            boolean found = false;
            tv.type = TypedValue.TYPE_NULL;
            tv.data = 0;
            tv.resourceId = 0;
            tv.string = null;

            if (xmlStyleRes != 0) {
                found = res.findAttrInStyleChain(xmlStyleRes, attrId, tv);
            }
            if (!found && defStyleFromAttr != 0) {
                found = res.findAttrInStyleChain(defStyleFromAttr, attrId, tv);
            }
            if (!found && effectiveDefStyleRes != 0) {
                found = res.findAttrInStyleChain(effectiveDefStyleRes, attrId, tv);
            }
            if (found && tv.type == TypedValue.TYPE_ATTRIBUTE && theme != null) {
                res.dereferenceTypedValue(tv, theme, false, 0);
                found = (tv.type != TypedValue.TYPE_NULL);
            }
            if (!found && theme != null) {
                found = theme.resolveAttributeFromStyles(attrId, tv, false, 0);
            }

            if (found && tv.type != TypedValue.TYPE_NULL
                    && !(tv.type == TypedValue.TYPE_REFERENCE && tv.data == 0)) {
                AfwAxml.Attr resolved = new AfwAxml.Attr(
                    null, attrId, tv.type, tv.data,
                    (tv.string != null) ? tv.string.toString() : null);
                mResolved[i] = resolved;
                mResolvedResIds[i] = (tv.resourceId != 0) ? tv.resourceId
                    : ((tv.type == AfwAxml.TYPE_REFERENCE) ? tv.data : 0);
                present.add(i);
            }
        }
        mPresentIndices = new int[present.size()];
        for (int i = 0; i < present.size(); i++) mPresentIndices[i] = present.get(i);
    }

    private Resources.Theme activeTheme() {
        if (mTheme != null) return mTheme;
        return mResources != null ? mResources.newTheme() : null;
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

    private boolean isTextAppearanceAttr(int index) {
        if (index < 0 || index >= mAttrs.length || mExplicitNull[index]) return false;
        int attrId = mAttrs[index];
        if (attrId == 0x01010034) return true; // android.R.attr.textAppearance
        String name = attrName(index);
        return name != null && ("textAppearance".equals(name)
            || name.endsWith("TextAppearance") || name.startsWith("textAppearance"));
    }

    private boolean isThemeCheckAttr(int index) {
        if (index < 0 || index >= mAttrs.length || mExplicitNull[index]) return false;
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
            || "isMaterial3Theme".equals(name);
    }

    public Resources getResources() { return mResources; }
    public int length() { return mAttrs.length; }
    public int getIndexCount() { return mPresentIndices.length; }
    public int getIndex(int at) {
        return (at >= 0 && at < mPresentIndices.length) ? mPresentIndices[at] : 0;
    }

    public boolean hasValue(int index) {
        if (index < 0 || index >= mAttrs.length) return false;
        if (mExplicitNull[index]) return false;
        return mResolved[index] != null || isThemeCheckAttr(index) || isTextAppearanceAttr(index);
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
                if (a.valueType == AfwAxml.TYPE_REFERENCE) {
                    return (mResources != null && a.valueData != 0)
                        ? mResources.getBoolean(a.valueData) : defValue;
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
        if (a.valueType == AfwAxml.TYPE_REFERENCE) {
            return (mResources != null && a.valueData != 0)
                ? mResources.getInteger(a.valueData) : defValue;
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
        if (a.valueType == AfwAxml.TYPE_REFERENCE && mResources != null && a.valueData != 0) {
            return mResources.getFloat(a.valueData);
        }
        if (a.valueType == TypedValue.TYPE_ATTRIBUTE && mResources != null && a.valueData != 0) {
            TypedValue tv = new TypedValue();
            Resources.Theme t = activeTheme();
            if (t != null && t.resolveAttribute(a.valueData, tv, true)) {
                if (tv.type == TypedValue.TYPE_FLOAT) return Float.intBitsToFloat(tv.data);
                if (tv.type == TypedValue.TYPE_INT_DEC || tv.type == TypedValue.TYPE_INT_HEX) return (float) tv.data;
            }
        }
        return defValue;
    }

    public int getColor(int index, int defValue) {
        if (index < 0 || index >= mResolved.length) return defValue;
        AfwAxml.Attr a = mResolved[index];
        if (a != null) {
            if (a.valueType == AfwAxml.TYPE_REFERENCE) {
                return (mResources != null && a.valueData != 0)
                    ? mResources.getColor(a.valueData, mTheme) : defValue;
            }
            if (a.valueType == TypedValue.TYPE_ATTRIBUTE && mResources != null && a.valueData != 0) {
                TypedValue tv = new TypedValue();
                Resources.Theme t = activeTheme();
                if (t != null && t.resolveAttribute(a.valueData, tv, true)) {
                    if (tv.type >= 0x1c && tv.type <= 0x1f) return tv.data;
                    if (tv.resourceId != 0 && (tv.type == TypedValue.TYPE_STRING || tv.type == TypedValue.TYPE_REFERENCE)) {
                        return mResources.getColor(tv.resourceId, mTheme);
                    }
                }
            }
            if (a.valueType >= 0x1c && a.valueType <= 0x1f) return a.valueData;
        }
        return defValue;
    }

    public ColorStateList getColorStateList(int index) {
        if (index >= 0 && index < mResolved.length && mResolved[index] != null) {
            AfwAxml.Attr a = mResolved[index];
            if (a.valueType == AfwAxml.TYPE_REFERENCE) {
                if (mResources != null && a.valueData != 0) {
                    return mResources.getColorStateList(a.valueData, mTheme);
                }
                return null;
            }
            if (a.valueType == TypedValue.TYPE_ATTRIBUTE && mResources != null && a.valueData != 0) {
                TypedValue tv = new TypedValue();
                Resources.Theme t = activeTheme();
                if (t != null && t.resolveAttribute(a.valueData, tv, true)) {
                    if (tv.type >= 0x1c && tv.type <= 0x1f) return ColorStateList.valueOf(tv.data);
                    if (tv.resourceId != 0 && (tv.type == TypedValue.TYPE_STRING || tv.type == TypedValue.TYPE_REFERENCE)) {
                        return mResources.getColorStateList(tv.resourceId, mTheme);
                    }
                }
            }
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
        if (a.valueType == TypedValue.TYPE_ATTRIBUTE && mResources != null && a.valueData != 0) {
            TypedValue tv = new TypedValue();
            Resources.Theme t = activeTheme();
            if (t != null && t.resolveAttribute(a.valueData, tv, true) && tv.type == TypedValue.TYPE_DIMENSION) {
                return TypedValue.complexToDimension(tv.data, metrics());
            }
        }
        if (a.valueType == AfwAxml.TYPE_REFERENCE && mResources != null && a.valueData != 0) {
            return mResources.getDimension(a.valueData);
        }
        return defValue;
    }

    public int getDimensionPixelOffset(int index, int defValue) {
        if (index < 0 || index >= mResolved.length) return defValue;
        AfwAxml.Attr a = mResolved[index];
        if (a == null) return defValue;
        if (a.valueType == AfwAxml.TYPE_DIMENSION) return TypedValue.complexToDimensionPixelOffset(a.valueData, metrics());
        if (a.valueType == TypedValue.TYPE_ATTRIBUTE && mResources != null && a.valueData != 0) {
            TypedValue tv = new TypedValue();
            Resources.Theme t = activeTheme();
            if (t != null && t.resolveAttribute(a.valueData, tv, true) && tv.type == TypedValue.TYPE_DIMENSION) {
                return TypedValue.complexToDimensionPixelOffset(tv.data, metrics());
            }
        }
        if (a.valueType == AfwAxml.TYPE_REFERENCE && mResources != null && a.valueData != 0) {
            return mResources.getDimensionPixelOffset(a.valueData);
        }
        return defValue;
    }

    public int getDimensionPixelSize(int index, int defValue) {
        if (index < 0 || index >= mResolved.length) return defValue;
        AfwAxml.Attr a = mResolved[index];
        if (a == null) return defValue;
        if (a.valueType == AfwAxml.TYPE_DIMENSION) return TypedValue.complexToDimensionPixelSize(a.valueData, metrics());
        if (a.valueType == TypedValue.TYPE_ATTRIBUTE && mResources != null && a.valueData != 0) {
            TypedValue tv = new TypedValue();
            Resources.Theme t = activeTheme();
            if (t != null && t.resolveAttribute(a.valueData, tv, true) && tv.type == TypedValue.TYPE_DIMENSION) {
                return TypedValue.complexToDimensionPixelSize(tv.data, metrics());
            }
        }
        if (a.valueType == AfwAxml.TYPE_REFERENCE && mResources != null && a.valueData != 0) {
            return mResources.getDimensionPixelSize(a.valueData);
        }
        return defValue;
    }

    public int getLayoutDimension(int index, int defValue) {
        if (index < 0 || index >= mResolved.length) return defValue;
        AfwAxml.Attr a = mResolved[index];
        if (a == null) return defValue;
        if (a.valueType == AfwAxml.TYPE_DIMENSION) return TypedValue.complexToDimensionPixelSize(a.valueData, metrics());
        if (a.valueType == TypedValue.TYPE_ATTRIBUTE && mResources != null && a.valueData != 0) {
            TypedValue tv = new TypedValue();
            Resources.Theme t = activeTheme();
            if (t != null && t.resolveAttribute(a.valueData, tv, true) && tv.type == TypedValue.TYPE_DIMENSION) {
                return TypedValue.complexToDimensionPixelSize(tv.data, metrics());
            }
        }
        if (a.valueType == AfwAxml.TYPE_REFERENCE && mResources != null && a.valueData != 0) {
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
        if (mExplicitNull[index]) return defValue;
        if (mResolvedResIds[index] != 0) return mResolvedResIds[index];
        AfwAxml.Attr a = mResolved[index];
        if (a != null && a.valueType == AfwAxml.TYPE_REFERENCE && a.valueData != 0) {
            return a.valueData;
        }
        if (a == null && isTextAppearanceAttr(index)) {
            return 0x0103003e; // android.R.style.TextAppearance
        }
        return defValue;
    }

    public Drawable getDrawable(int index) {
        if (index < 0 || index >= mResolved.length || mExplicitNull[index]) return null;
        int resId = getResourceId(index, 0);
        if (resId != 0 && mResources != null) return mResources.getDrawable(resId, mTheme);
        AfwAxml.Attr a = mResolved[index];
        if (a != null) {
            if (a.valueType >= 0x1c && a.valueType <= 0x1f) {
                return new android.graphics.drawable.ColorDrawable(a.valueData);
            }
            if (a.valueType == TypedValue.TYPE_ATTRIBUTE && mResources != null && a.valueData != 0) {
                TypedValue tv = new TypedValue();
                Resources.Theme t = activeTheme();
                if (t != null && t.resolveAttribute(a.valueData, tv, true)) {
                    if (tv.type >= 0x1c && tv.type <= 0x1f) {
                        return new android.graphics.drawable.ColorDrawable(tv.data);
                    }
                    if (tv.resourceId != 0) {
                        return mResources.getDrawable(tv.resourceId, mTheme);
                    }
                }
            }
        }
        return null;
    }

    public CharSequence[] getTextArray(int index) {
        int resId = getResourceId(index, 0);
        if (resId != 0 && mResources != null) return mResources.getTextArray(resId);
        return null;
    }

    public boolean getValue(int index, TypedValue outValue) {
        if (outValue == null || index < 0 || index >= mAttrs.length) return false;
        if (mExplicitNull[index]) return false;
        AfwAxml.Attr a = mResolved[index];
        if (a != null) {
            outValue.type = a.valueType;
            outValue.data = a.valueData;
            outValue.string = a.stringValue;
            outValue.resourceId = (mResolvedResIds[index] != 0) ? mResolvedResIds[index]
                : ((a.valueType == AfwAxml.TYPE_REFERENCE) ? a.valueData : 0);
            if (mResources != null && outValue.type == TypedValue.TYPE_REFERENCE) {
                mResources.dereferenceTypedValue(outValue, mTheme, true, 0);
            }
            return true;
        }
        if (isTextAppearanceAttr(index)) {
            outValue.type = TypedValue.TYPE_REFERENCE;
            outValue.data = 0x0103003e;
            outValue.resourceId = 0x0103003e;
            outValue.string = null;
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
                outValue.data = 0xFF1A73E8;
            }
            outValue.resourceId = 0;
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
