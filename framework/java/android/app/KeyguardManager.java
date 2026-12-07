package android.app;

public class KeyguardManager {
    public boolean isKeyguardLocked() { return false; }
    public boolean isKeyguardSecure() { return true; }
    public boolean isDeviceLocked() { return false; }
    public boolean isDeviceSecure() { return true; }
    public boolean inKeyguardRestrictedInputMode() { return false; }
    public void requestDismissKeyguard(Activity activity, KeyguardDismissCallback callback) {
        if (callback != null) callback.onDismissSucceeded();
    }

    public abstract static class KeyguardDismissCallback {
        public void onDismissError() {}
        public void onDismissSucceeded() {}
        public void onDismissCancelled() {}
    }
}
