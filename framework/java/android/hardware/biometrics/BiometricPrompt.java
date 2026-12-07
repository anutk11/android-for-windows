package android.hardware.biometrics;

import android.content.Context;
import android.content.DialogInterface;
import android.os.CancellationSignal;
import android.security.identity.IdentityCredential;
import android.security.identity.PresentationSession;
import java.security.Signature;
import java.util.concurrent.Executor;
import javax.crypto.Cipher;
import javax.crypto.Mac;

/**
 * Pure-Java android.hardware.biometrics.BiometricPrompt matching Android API 34.
 * Never silently auto-approves without explicit user/host confirmation (AFW_BIOMETRIC_ALLOW=1 for tests).
 */
public class BiometricPrompt {
    public static final int AUTHENTICATION_RESULT_TYPE_DEVICE_CREDENTIAL = 1;
    public static final int AUTHENTICATION_RESULT_TYPE_BIOMETRIC = 2;

    public static final int BIOMETRIC_ACQUIRED_GOOD = 0;
    public static final int BIOMETRIC_ACQUIRED_PARTIAL = 1;
    public static final int BIOMETRIC_ACQUIRED_INSUFFICIENT = 2;
    public static final int BIOMETRIC_ACQUIRED_IMAGER_DIRTY = 3;
    public static final int BIOMETRIC_ACQUIRED_TOO_SLOW = 4;
    public static final int BIOMETRIC_ACQUIRED_TOO_FAST = 5;

    public static final int BIOMETRIC_ERROR_HW_UNAVAILABLE = 1;
    public static final int BIOMETRIC_ERROR_UNABLE_TO_PROCESS = 2;
    public static final int BIOMETRIC_ERROR_TIMEOUT = 3;
    public static final int BIOMETRIC_ERROR_NO_SPACE = 4;
    public static final int BIOMETRIC_ERROR_CANCELED = 5;
    public static final int BIOMETRIC_ERROR_LOCKOUT = 7;
    public static final int BIOMETRIC_ERROR_VENDOR = 8;
    public static final int BIOMETRIC_ERROR_LOCKOUT_PERMANENT = 9;
    public static final int BIOMETRIC_ERROR_USER_CANCELED = 10;
    public static final int BIOMETRIC_ERROR_NO_BIOMETRICS = 11;
    public static final int BIOMETRIC_ERROR_HW_NOT_PRESENT = 12;
    public static final int BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL = 14;
    public static final int BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED = 15;

    public static final class CryptoObject {
        private final Signature mSignature;
        private final Cipher mCipher;
        private final Mac mMac;
        private final IdentityCredential mIdentityCredential;
        private final PresentationSession mPresentationSession;

        public CryptoObject(Signature signature) {
            mSignature = signature; mCipher = null; mMac = null;
            mIdentityCredential = null; mPresentationSession = null;
        }
        public CryptoObject(Cipher cipher) {
            mSignature = null; mCipher = cipher; mMac = null;
            mIdentityCredential = null; mPresentationSession = null;
        }
        public CryptoObject(Mac mac) {
            mSignature = null; mCipher = null; mMac = mac;
            mIdentityCredential = null; mPresentationSession = null;
        }
        public CryptoObject(IdentityCredential credential) {
            mSignature = null; mCipher = null; mMac = null;
            mIdentityCredential = credential; mPresentationSession = null;
        }
        public CryptoObject(PresentationSession session) {
            mSignature = null; mCipher = null; mMac = null;
            mIdentityCredential = null; mPresentationSession = session;
        }

        public Signature getSignature() { return mSignature; }
        public Cipher getCipher() { return mCipher; }
        public Mac getMac() { return mMac; }
        public IdentityCredential getIdentityCredential() { return mIdentityCredential; }
        public PresentationSession getPresentationSession() { return mPresentationSession; }
    }

    public static class AuthenticationResult {
        private final CryptoObject mCryptoObject;
        private final int mAuthenticationType;

        AuthenticationResult(CryptoObject crypto, int authType) {
            mCryptoObject = crypto;
            mAuthenticationType = authType;
        }

        public CryptoObject getCryptoObject() { return mCryptoObject; }
        public int getAuthenticationType() { return mAuthenticationType; }
    }

    public abstract static class AuthenticationCallback {
        public void onAuthenticationError(int errorCode, CharSequence errString) {}
        public void onAuthenticationHelp(int helpCode, CharSequence helpString) {}
        public void onAuthenticationSucceeded(AuthenticationResult result) {}
        public void onAuthenticationFailed() {}
    }

    public static class Builder {
        private final Context mContext;
        private CharSequence mTitle;
        private CharSequence mSubtitle;
        private CharSequence mDescription;
        private CharSequence mNegativeButtonText;
        private boolean mConfirmationRequired = true;
        private int mAllowedAuthenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK;

        public Builder(Context context) {
            mContext = context;
        }

        public Builder setTitle(CharSequence title) { mTitle = title; return this; }
        public Builder setSubtitle(CharSequence subtitle) { mSubtitle = subtitle; return this; }
        public Builder setDescription(CharSequence description) { mDescription = description; return this; }
        public Builder setNegativeButton(CharSequence text, Executor executor, DialogInterface.OnClickListener listener) {
            mNegativeButtonText = text;
            return this;
        }
        public Builder setConfirmationRequired(boolean requireConfirmation) {
            mConfirmationRequired = requireConfirmation;
            return this;
        }
        @Deprecated
        public Builder setDeviceCredentialAllowed(boolean allowed) {
            if (allowed) mAllowedAuthenticators |= BiometricManager.Authenticators.DEVICE_CREDENTIAL;
            return this;
        }
        public Builder setAllowedAuthenticators(int authenticators) {
            mAllowedAuthenticators = authenticators;
            return this;
        }

        public BiometricPrompt build() {
            if (mTitle == null || mTitle.length() == 0) {
                throw new IllegalArgumentException("Title must be set and non-empty");
            }
            return new BiometricPrompt(mTitle, mSubtitle, mDescription, mNegativeButtonText,
                    mConfirmationRequired, mAllowedAuthenticators);
        }
    }

    private final CharSequence mTitle;
    private final CharSequence mSubtitle;
    private final CharSequence mDescription;
    private final CharSequence mNegativeButtonText;
    private final boolean mConfirmationRequired;
    private final int mAllowedAuthenticators;

    private BiometricPrompt(CharSequence title, CharSequence subtitle, CharSequence description,
                            CharSequence negativeButtonText, boolean confirmationRequired,
                            int allowedAuthenticators) {
        mTitle = title;
        mSubtitle = subtitle;
        mDescription = description;
        mNegativeButtonText = negativeButtonText;
        mConfirmationRequired = confirmationRequired;
        mAllowedAuthenticators = allowedAuthenticators;
    }

    public CharSequence getTitle() { return mTitle; }
    public CharSequence getSubtitle() { return mSubtitle; }
    public CharSequence getDescription() { return mDescription; }
    public CharSequence getNegativeButtonText() { return mNegativeButtonText; }
    public boolean isConfirmationRequired() { return mConfirmationRequired; }
    public int getAllowedAuthenticators() { return mAllowedAuthenticators; }

    public void authenticate(CancellationSignal cancel, Executor executor, AuthenticationCallback callback) {
        authenticate(null, cancel, executor, callback);
    }

    public void authenticate(final CryptoObject crypto, final CancellationSignal cancel,
                             Executor executor, final AuthenticationCallback callback) {
        if (executor == null) throw new IllegalArgumentException("Must supply an executor");
        if (callback == null) throw new IllegalArgumentException("Must supply a callback");
        if (cancel != null && cancel.isCanceled()) {
            executor.execute(new Runnable() {
                @Override public void run() {
                    callback.onAuthenticationError(BIOMETRIC_ERROR_CANCELED, "Canceled");
                }
            });
            return;
        }
        final String titleStr = mTitle != null ? mTitle.toString() : "Confirm identity";
        final String subStr = mSubtitle != null ? mSubtitle.toString()
                : (mDescription != null ? mDescription.toString() : "Allow this app to continue?");
        boolean verified = false;
        try {
            verified = (com.afw.AfwHost.verifyUser(titleStr, subStr) == 1);
        } catch (UnsatisfiedLinkError e) {
            verified = "1".equals(System.getenv("AFW_BIOMETRIC_ALLOW"));
        }
        final boolean allow = verified;
        final int authType = ((mAllowedAuthenticators & BiometricManager.Authenticators.DEVICE_CREDENTIAL) != 0)
                ? AUTHENTICATION_RESULT_TYPE_DEVICE_CREDENTIAL
                : AUTHENTICATION_RESULT_TYPE_BIOMETRIC;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                if (cancel != null && cancel.isCanceled()) {
                    callback.onAuthenticationError(BIOMETRIC_ERROR_CANCELED, "Canceled");
                } else if (allow) {
                    callback.onAuthenticationSucceeded(new AuthenticationResult(crypto, authType));
                } else {
                    callback.onAuthenticationError(BIOMETRIC_ERROR_USER_CANCELED,
                            "User confirmation required (Windows dialog / AFW_BIOMETRIC_ALLOW)");
                }
            }
        });
    }
}
