package android.content;

public final class ComponentName {
    private final String mPackage;
    private final String mClass;

    public ComponentName(String pkg, String cls) {
        mPackage = pkg != null ? pkg : "";
        mClass = cls != null ? cls : "";
    }

    public String getPackageName() { return mPackage; }
    public String getClassName() { return mClass; }
    public String flattenToShortString() { return mPackage + "/" + mClass; }

    @Override public boolean equals(Object o) {
        if (!(o instanceof ComponentName)) return false;
        ComponentName c = (ComponentName) o;
        return mPackage.equals(c.mPackage) && mClass.equals(c.mClass);
    }

    @Override public int hashCode() { return mPackage.hashCode() * 31 + mClass.hashCode(); }
    @Override public String toString() { return "ComponentInfo{" + mPackage + "/" + mClass + "}"; }
}
