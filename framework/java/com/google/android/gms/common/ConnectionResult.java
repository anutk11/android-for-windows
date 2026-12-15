package com.google.android.gms.common;

public final class ConnectionResult {
    public static final int SUCCESS = 0;
    public static final int SERVICE_MISSING = 1;
    public static final int SERVICE_VERSION_UPDATE_REQUIRED = 2;
    public static final int SERVICE_DISABLED = 3;

    private final int mCode;
    public ConnectionResult(int statusCode) { mCode = statusCode; }
    public int getErrorCode() { return mCode; }
    public boolean isSuccess() { return mCode == SUCCESS; }
}
