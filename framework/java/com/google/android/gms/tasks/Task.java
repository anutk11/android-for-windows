package com.google.android.gms.tasks;

public class Task<TResult> {
    private final TResult mResult;
    private final Exception mException;

    Task(TResult result, Exception exception) {
        mResult = result;
        mException = exception;
    }

    public boolean isComplete() { return true; }
    public boolean isSuccessful() { return mException == null; }
    public boolean isCanceled() { return false; }
    public TResult getResult() { return mResult; }
    public Exception getException() { return mException; }

    public Task<TResult> addOnSuccessListener(OnSuccessListener<? super TResult> l) {
        if (l != null && isSuccessful()) l.onSuccess(mResult);
        return this;
    }

    public Task<TResult> addOnFailureListener(OnFailureListener l) {
        if (l != null && !isSuccessful()) l.onFailure(mException);
        return this;
    }

    public Task<TResult> addOnCompleteListener(OnCompleteListener<TResult> l) {
        if (l != null) l.onComplete(this);
        return this;
    }
}
