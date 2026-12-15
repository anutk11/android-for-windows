package com.google.android.gms.tasks;

public final class Tasks {
    private Tasks() {}
    public static <TResult> Task<TResult> forResult(TResult result) { return new Task<>(result, null); }
    public static <TResult> Task<TResult> forException(Exception e) { return new Task<>(null, e); }
}
