package com.google.android.gms.auth.api.signin;

import android.content.Intent;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;

public class GoogleSignInClient {
    private final GoogleSignInOptions mOptions;

    GoogleSignInClient(GoogleSignInOptions opts) {
        mOptions = opts;
    }

    public Intent getSignInIntent() {
        return new Intent("com.google.android.gms.auth.GOOGLE_SIGN_IN");
    }

    public Task<Void> signOut() {
        return Tasks.forResult(null);
    }

    public Task<Void> revokeAccess() {
        return Tasks.forResult(null);
    }

    public Task<GoogleSignInAccount> silentSignIn() {
        return Tasks.forException(new Exception("No signed-in Google account on AFW"));
    }
}
