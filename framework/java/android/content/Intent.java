package android.content;

import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import java.io.Serializable;
import java.util.HashSet;
import java.util.Set;

public class Intent implements Parcelable, Cloneable {
    public static final String ACTION_MAIN = "android.intent.action.MAIN";
    public static final String ACTION_VIEW = "android.intent.action.VIEW";
    public static final String ACTION_SEND = "android.intent.action.SEND";
    public static final String ACTION_EDIT = "android.intent.action.EDIT";
    public static final String ACTION_PICK = "android.intent.action.PICK";
    public static final String ACTION_SEARCH = "android.intent.action.SEARCH";
    public static final String ACTION_MEDIA_BUTTON = "android.intent.action.MEDIA_BUTTON";
    public static final String ACTION_HEADSET_PLUG = "android.intent.action.HEADSET_PLUG";
    public static final String CATEGORY_DEFAULT = "android.intent.category.DEFAULT";
    public static final String CATEGORY_LAUNCHER = "android.intent.category.LAUNCHER";
    public static final String EXTRA_TEXT = "android.intent.extra.TEXT";
    public static final String EXTRA_SUBJECT = "android.intent.extra.SUBJECT";
    public static final String EXTRA_STREAM = "android.intent.extra.STREAM";
    public static final String EXTRA_TITLE = "android.intent.extra.TITLE";

    public static final int FLAG_ACTIVITY_NO_HISTORY = 0x40000000;
    public static final int FLAG_ACTIVITY_SINGLE_TOP = 0x20000000;
    public static final int FLAG_ACTIVITY_NEW_TASK = 0x10000000;
    public static final int FLAG_ACTIVITY_CLEAR_TOP = 0x04000000;
    public static final int FLAG_ACTIVITY_CLEAR_TASK = 0x00008000;
    public static final int FLAG_ACTIVITY_NO_ANIMATION = 0x00010000;
    public static final int FLAG_GRANT_READ_URI_PERMISSION = 0x00000001;
    public static final int FLAG_GRANT_WRITE_URI_PERMISSION = 0x00000002;

    private String mAction;
    private String mPackage;
    private String mClassName;
    private ComponentName mComponent;
    private Uri mData;
    private String mType;
    private int mFlags;
    private final Set<String> mCategories = new HashSet<>();
    private final Bundle mExtras = new Bundle();

    public Intent() {}
    public Intent(Intent o) {
        if (o != null) {
            mAction = o.mAction;
            mPackage = o.mPackage;
            mClassName = o.mClassName;
            mComponent = o.mComponent;
            mData = o.mData;
            mType = o.mType;
            mFlags = o.mFlags;
            mCategories.addAll(o.mCategories);
            mExtras.putAll(o.mExtras);
        }
    }
    public Intent(String action) { mAction = action; }
    public Intent(String action, Uri uri) { mAction = action; mData = uri; }
    public Intent(Context packageContext, Class<?> cls) {
        if (packageContext != null) mPackage = packageContext.getPackageName();
        if (cls != null) mClassName = cls.getName();
        if (mPackage != null && mClassName != null) mComponent = new ComponentName(mPackage, mClassName);
    }
    public Intent(String action, Uri uri, Context packageContext, Class<?> cls) {
        this(packageContext, cls);
        mAction = action;
        mData = uri;
    }

    public static Intent createChooser(Intent target, CharSequence title) { return target; }

    public String getAction() { return mAction; }
    public Intent setAction(String action) { mAction = action; return this; }
    public Uri getData() { return mData; }
    public String getDataString() { return mData != null ? mData.toString() : null; }
    public String getScheme() { return mData != null ? mData.getScheme() : null; }
    public Intent setData(Uri data) { mData = data; mType = null; return this; }
    public String getType() { return mType; }
    public String resolveType(Context context) {
        return resolveType(context != null ? context.getContentResolver() : null);
    }
    public String resolveType(ContentResolver resolver) {
        return mType;
    }
    public String resolveTypeIfNeeded(ContentResolver resolver) {
        return mType;
    }
    public Intent setType(String type) { mData = null; mType = type; return this; }
    public Intent setDataAndType(Uri data, String type) { mData = data; mType = type; return this; }
    public Intent setPackage(String packageName) { mPackage = packageName; return this; }
    public String getPackage() { return mPackage; }
    public Intent setClass(Context packageContext, Class<?> cls) {
        if (packageContext != null) mPackage = packageContext.getPackageName();
        if (cls != null) mClassName = cls.getName();
        if (mPackage != null && mClassName != null) mComponent = new ComponentName(mPackage, mClassName);
        return this;
    }
    public Intent setClassName(String pkg, String cls) {
        mPackage = pkg; mClassName = cls;
        if (pkg != null && cls != null) mComponent = new ComponentName(pkg, cls);
        return this;
    }
    public Intent setClassName(Context pkgCtx, String cls) {
        return setClassName(pkgCtx != null ? pkgCtx.getPackageName() : null, cls);
    }
    public Intent setComponent(ComponentName cn) {
        mComponent = cn;
        if (cn != null) { mPackage = cn.getPackageName(); mClassName = cn.getClassName(); }
        return this;
    }
    public ComponentName getComponent() { return mComponent; }
    public ComponentName resolveActivity(PackageManager pm) { return mComponent; }
    public String getClassName() { return mClassName != null ? mClassName : (mComponent != null ? mComponent.getClassName() : null); }
    public int getFlags() { return mFlags; }
    public Intent setFlags(int flags) { mFlags = flags; return this; }
    public Intent addFlags(int flags) { mFlags |= flags; return this; }
    public Intent addCategory(String category) { if (category != null) mCategories.add(category); return this; }
    public boolean hasCategory(String category) { return mCategories.contains(category); }
    public Set<String> getCategories() { return mCategories; }

    public boolean hasExtra(String name) { return mExtras.containsKey(name); }
    public void removeExtra(String name) { mExtras.remove(name); }
    public void setExtrasClassLoader(ClassLoader loader) { mExtras.setClassLoader(loader); }
    public Intent putExtra(String k, String v) { mExtras.putString(k, v); return this; }
    public Intent putExtra(String k, CharSequence v) { mExtras.putCharSequence(k, v); return this; }
    public Intent putExtra(String k, byte v) { mExtras.putByte(k, v); return this; }
    public Intent putExtra(String k, char v) { mExtras.putChar(k, v); return this; }
    public Intent putExtra(String k, short v) { mExtras.putShort(k, v); return this; }
    public Intent putExtra(String k, int v) { mExtras.putInt(k, v); return this; }
    public Intent putExtra(String k, long v) { mExtras.putLong(k, v); return this; }
    public Intent putExtra(String k, float v) { mExtras.putFloat(k, v); return this; }
    public Intent putExtra(String k, double v) { mExtras.putDouble(k, v); return this; }
    public Intent putExtra(String k, boolean v) { mExtras.putBoolean(k, v); return this; }
    public Intent putExtra(String k, byte[] v) { mExtras.putByteArray(k, v); return this; }
    public Intent putExtra(String k, int[] v) { mExtras.putIntArray(k, v); return this; }
    public Intent putExtra(String k, long[] v) { mExtras.putLongArray(k, v); return this; }
    public Intent putExtra(String k, float[] v) { mExtras.putFloatArray(k, v); return this; }
    public Intent putExtra(String k, String[] v) { mExtras.putStringArray(k, v); return this; }
    public Intent putExtra(String k, CharSequence[] v) { mExtras.putCharSequenceArray(k, v); return this; }
    public Intent putExtra(String k, Parcelable[] v) { mExtras.putParcelableArray(k, v); return this; }
    public Intent putExtra(String k, Bundle v) { mExtras.putBundle(k, v); return this; }
    public Intent putExtra(String k, Parcelable v) { mExtras.putParcelable(k, v); return this; }
    public Intent putExtra(String k, Serializable v) { mExtras.putSerializable(k, v); return this; }
    public Intent putParcelableArrayListExtra(String k, java.util.ArrayList<? extends Parcelable> v) {
        mExtras.putParcelableArrayList(k, v);
        return this;
    }
    public Intent putStringArrayListExtra(String k, java.util.ArrayList<String> v) {
        mExtras.putStringArrayList(k, v);
        return this;
    }
    public Intent putIntegerArrayListExtra(String k, java.util.ArrayList<Integer> v) {
        mExtras.putIntegerArrayList(k, v);
        return this;
    }
    public Intent putCharSequenceArrayListExtra(String k, java.util.ArrayList<CharSequence> v) {
        mExtras.putCharSequenceArrayList(k, v);
        return this;
    }
    public Intent putExtras(Bundle b) { mExtras.putAll(b); return this; }
    public Intent putExtras(Intent src) { if (src != null) mExtras.putAll(src.mExtras); return this; }
    public Intent replaceExtras(Bundle extras) {
        mExtras.clear();
        if (extras != null) mExtras.putAll(extras);
        return this;
    }
    public Intent replaceExtras(Intent src) {
        return replaceExtras(src != null ? src.mExtras : null);
    }
    @Override public Object clone() { return new Intent(this); }
    public Intent cloneFilter() {
        Intent i = new Intent();
        i.mAction = mAction; i.mData = mData; i.mType = mType;
        i.mPackage = mPackage; i.mComponent = mComponent; i.mClassName = mClassName;
        i.mCategories.addAll(mCategories);
        return i;
    }

    public String getStringExtra(String k) { return mExtras.getString(k); }
    public CharSequence getCharSequenceExtra(String k) { return mExtras.getCharSequence(k); }
    public int getIntExtra(String k, int def) { return mExtras.getInt(k, def); }
    public long getLongExtra(String k, long def) { return mExtras.getLong(k, def); }
    public float getFloatExtra(String k, float def) { return mExtras.getFloat(k, def); }
    public double getDoubleExtra(String k, double def) { return mExtras.getDouble(k, def); }
    public boolean getBooleanExtra(String k, boolean def) { return mExtras.getBoolean(k, def); }
    public int[] getIntArrayExtra(String k) { return mExtras.getIntArray(k); }
    public String[] getStringArrayExtra(String k) { return mExtras.getStringArray(k); }
    public CharSequence[] getCharSequenceArrayExtra(String k) { return mExtras.getCharSequenceArray(k); }
    public Parcelable[] getParcelableArrayExtra(String k) { return mExtras.getParcelableArray(k); }
    public Bundle getBundleExtra(String k) { return mExtras.getBundle(k); }
    public <T extends Parcelable> T getParcelableExtra(String k) { return mExtras.getParcelable(k); }
    public <T> T getParcelableExtra(String k, Class<T> clazz) { return mExtras.getParcelable(k, clazz); }
    public <T> T[] getParcelableArrayExtra(String k, Class<T> clazz) { return mExtras.getParcelableArray(k, clazz); }
    public <T extends Parcelable> java.util.ArrayList<T> getParcelableArrayListExtra(String k) {
        return mExtras.getParcelableArrayList(k);
    }
    public <T> java.util.ArrayList<T> getParcelableArrayListExtra(String k, Class<? extends T> clazz) {
        return mExtras.getParcelableArrayList(k, clazz);
    }
    public java.util.ArrayList<String> getStringArrayListExtra(String k) { return mExtras.getStringArrayList(k); }
    public java.util.ArrayList<Integer> getIntegerArrayListExtra(String k) { return mExtras.getIntegerArrayList(k); }
    public java.util.ArrayList<CharSequence> getCharSequenceArrayListExtra(String k) {
        return mExtras.getCharSequenceArrayList(k);
    }
    public Serializable getSerializableExtra(String k) { return mExtras.getSerializable(k); }
    public <T extends Serializable> T getSerializableExtra(String k, Class<T> clazz) {
        return mExtras.getSerializable(k, clazz);
    }
    public Bundle getExtras() { return mExtras; }

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel out, int flags) {
        if (out != null) {
            out.writeString(mAction);
            out.writeString(mPackage);
            out.writeString(mClassName);
            out.writeInt(mFlags);
        }
    }

    public static final Parcelable.Creator<Intent> CREATOR = new Parcelable.Creator<Intent>() {
        @Override public Intent createFromParcel(Parcel in) {
            Intent i = new Intent();
            i.mAction = in.readString();
            i.mPackage = in.readString();
            i.mClassName = in.readString();
            i.mFlags = in.readInt();
            return i;
        }
        @Override public Intent[] newArray(int size) { return new Intent[size]; }
    };
}
