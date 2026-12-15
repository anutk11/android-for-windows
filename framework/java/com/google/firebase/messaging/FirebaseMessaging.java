package com.google.firebase.messaging;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;

public class FirebaseMessaging {
    private static final FirebaseMessaging sInstance = new FirebaseMessaging();

    public static FirebaseMessaging getInstance() { return sInstance; }
    public Task<String> getToken() { return Tasks.forResult("afw-local-fcm-token"); }
    public Task<Void> deleteToken() { return Tasks.forResult(null); }
    public Task<Void> subscribeToTopic(String topic) { return Tasks.forResult(null); }
    public Task<Void> unsubscribeFromTopic(String topic) { return Tasks.forResult(null); }
    public boolean isAutoInitEnabled() { return false; }
    public void setAutoInitEnabled(boolean enable) {}
}
