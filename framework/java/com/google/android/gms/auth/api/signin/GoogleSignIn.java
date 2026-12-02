package com.google.android.gms.auth.api.signin;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;

public final class GoogleSignIn {
    private GoogleSignIn() {}

    public static GoogleSignInClient getClient(Context context, GoogleSignInOptions options) {
        return new GoogleSignInClient(options);
    }

    public static GoogleSignInClient getClient(Activity activity, GoogleSignInOptions options) {
        return new GoogleSignInClient(options);
    }

    public static GoogleSignInAccount getLastSignedInAccount(Context context) {
        return null;
    }

    public static Task<GoogleSignInAccount> getSignedInAccountFromIntent(Intent data) {
        return Tasks.forException(new Exception("Google Sign-In canceled"));
    }
}
