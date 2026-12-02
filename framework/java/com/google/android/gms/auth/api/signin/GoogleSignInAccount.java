package com.google.android.gms.auth.api.signin;

public class GoogleSignInAccount {
    private final String mId;
    private final String mEmail;
    private final String mDisplayName;

    public GoogleSignInAccount(String id, String email, String displayName) {
        mId = id;
        mEmail = email;
        mDisplayName = displayName;
    }

    public String getId() { return mId; }
    public String getEmail() { return mEmail; }
    public String getDisplayName() { return mDisplayName; }
    public String getIdToken() { return null; }
}
