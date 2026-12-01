package com.google.android.gms.auth.api.signin;

public final class GoogleSignInOptions {
    public static final GoogleSignInOptions DEFAULT_SIGN_IN = new Builder().build();

    private final boolean mRequestEmail;
    private final String mServerClientId;

    private GoogleSignInOptions(boolean requestEmail, String serverClientId) {
        mRequestEmail = requestEmail;
        mServerClientId = serverClientId;
    }

    public boolean isRequestEmail() { return mRequestEmail; }
    public String getServerClientId() { return mServerClientId; }

    public static final class Builder {
        private boolean mEmail;
        private String mClientId;

        public Builder() {}
        public Builder(GoogleSignInOptions base) {
            if (base != null) {
                mEmail = base.mRequestEmail;
                mClientId = base.mServerClientId;
            }
        }
        public Builder requestEmail() { mEmail = true; return this; }
        public Builder requestId() { return this; }
        public Builder requestProfile() { return this; }
        public Builder requestIdToken(String serverClientId) { mClientId = serverClientId; return this; }
        public GoogleSignInOptions build() { return new GoogleSignInOptions(mEmail, mClientId); }
    }
}
