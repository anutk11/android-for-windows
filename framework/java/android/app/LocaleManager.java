package android.app;

import android.os.LocaleList;

public class LocaleManager {
    private LocaleList mAppLocales = LocaleList.getEmptyLocaleList();

    public void setApplicationLocales(LocaleList locales) {
        mAppLocales = locales != null ? locales : LocaleList.getEmptyLocaleList();
    }

    public LocaleList getApplicationLocales() {
        return mAppLocales;
    }

    public LocaleList getApplicationLocales(String appPackageName) {
        return mAppLocales;
    }

    public LocaleList getSystemLocales() {
        return LocaleList.getDefault();
    }
}
