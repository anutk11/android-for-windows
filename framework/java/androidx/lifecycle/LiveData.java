package androidx.lifecycle;

import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;

public abstract class LiveData<T> {
    private T mData;
    private boolean mHasValue = false;
    private final List<Observer<? super T>> mObservers = new ArrayList<>();

    public LiveData() {}
    public LiveData(T value) { mData = value; mHasValue = true; }

    public T getValue() { return mData; }

    public void observe(LifecycleOwner owner, Observer<? super T> observer) {
        observeForever(observer);
    }

    public void observeForever(Observer<? super T> observer) {
        if (observer == null) return;
        if (!mObservers.contains(observer)) mObservers.add(observer);
        if (mHasValue) observer.onChanged(mData);
    }

    public void removeObserver(Observer<? super T> observer) {
        mObservers.remove(observer);
    }

    protected void setValue(T value) {
        mData = value;
        mHasValue = true;
        for (Observer<? super T> o : new ArrayList<>(mObservers)) {
            o.onChanged(value);
        }
    }

    protected void postValue(final T value) {
        Looper ml = Looper.getMainLooper();
        if (ml != null) {
            new Handler(ml).post(new Runnable() {
                @Override public void run() { setValue(value); }
            });
        } else {
            setValue(value);
        }
    }
}
