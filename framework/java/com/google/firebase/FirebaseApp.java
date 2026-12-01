package com.google.firebase;

import android.content.Context;
import java.util.Collections;
import java.util.List;

public class FirebaseApp {
    public static final String DEFAULT_APP_NAME = "[DEFAULT]";
    private static FirebaseApp sInstance;
    private final Context mContext;

    private FirebaseApp(Context ctx) { mContext = ctx; }

    public static FirebaseApp initializeApp(Context context) {
        if (sInstance == null) sInstance = new FirebaseApp(context);
        return sInstance;
    }

    public static FirebaseApp getInstance() {
        if (sInstance == null) sInstance = new FirebaseApp(null);
        return sInstance;
    }

    public static FirebaseApp getInstance(String name) { return getInstance(); }
    public static List<FirebaseApp> getApps(Context context) {
        return sInstance != null ? Collections.singletonList(sInstance) : Collections.<FirebaseApp>emptyList();
    }
    public Context getApplicationContext() { return mContext; }
    public String getName() { return DEFAULT_APP_NAME; }
}
