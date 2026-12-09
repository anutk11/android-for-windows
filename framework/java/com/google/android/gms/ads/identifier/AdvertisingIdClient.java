package com.google.android.gms.ads.identifier;

import android.content.Context;

public class AdvertisingIdClient {
    public static final class Info {
        private final String mId;
        private final boolean mLimitAdTracking;

        public Info(String id, boolean limitAdTracking) {
            mId = id;
            mLimitAdTracking = limitAdTracking;
        }

        public String getId() { return mId; }
        public boolean isLimitAdTrackingEnabled() { return mLimitAdTracking; }
    }

    public static Info getAdvertisingIdInfo(Context context) {
        return new Info("00000000-0000-0000-0000-000000000000", true);
    }
}
