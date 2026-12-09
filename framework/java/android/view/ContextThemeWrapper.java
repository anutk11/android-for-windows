package android.view;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;

public class ContextThemeWrapper extends ContextWrapper {
    private int mThemeResource;
    private Resources.Theme mTheme;
    private LayoutInflater mInflater;
    private Configuration mOverrideConfiguration;
    private Resources mResources;

    public ContextThemeWrapper() {
        super(null);
    }

    public ContextThemeWrapper(Context base, int themeResId) {
        super(base);
        mThemeResource = themeResId;
    }

    public ContextThemeWrapper(Context base, Resources.Theme theme) {
        super(base);
        mTheme = theme;
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(newBase);
    }

    public void applyOverrideConfiguration(Configuration overrideConfiguration) {
        if (overrideConfiguration != null) {
            mOverrideConfiguration = new Configuration(overrideConfiguration);
        }
    }

    public Configuration getOverrideConfiguration() {
        return mOverrideConfiguration;
    }

    @Override
    public AssetManager getAssets() {
        return getResources().getAssets();
    }

    @Override
    public Resources getResources() {
        if (mResources == null) {
            mResources = super.getResources();
        }
        return mResources;
    }

    @Override
    public void setTheme(int resid) {
        if (mThemeResource != resid) {
            mThemeResource = resid;
            initializeTheme();
        }
    }

    public int getThemeResId() {
        return mThemeResource;
    }

    @Override
    public Resources.Theme getTheme() {
        if (mTheme != null) return mTheme;
        initializeTheme();
        return mTheme;
    }

    @Override
    public Object getSystemService(String name) {
        if (LAYOUT_INFLATER_SERVICE.equals(name)) {
            if (mInflater == null) {
                mInflater = new LayoutInflater(this);
            }
            return mInflater;
        }
        return super.getSystemService(name);
    }

    protected void onApplyThemeResource(Resources.Theme theme, int resId, boolean first) {
        if (theme != null && resId != 0) {
            theme.applyStyle(resId, true);
        }
    }

    private void initializeTheme() {
        boolean first = (mTheme == null);
        if (first) {
            Resources res = getResources();
            mTheme = (res != null ? res : Resources.getSystem()).newTheme();
            Context base = getBaseContext();
            if (base != null && !(base instanceof android.app.Application && mThemeResource != 0)) {
                Resources.Theme baseTheme = base.getTheme();
                if (baseTheme != null) {
                    mTheme.setTo(baseTheme);
                }
            }
        }
        onApplyThemeResource(mTheme, mThemeResource, first);
    }
}
