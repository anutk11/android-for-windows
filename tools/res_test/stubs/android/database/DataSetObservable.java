package android.database;

import java.util.ArrayList;
import java.util.List;

public class DataSetObservable {
    protected final List<DataSetObserver> mObservers = new ArrayList<>();

    public void registerObserver(DataSetObserver observer) {
        if (observer != null && !mObservers.contains(observer)) mObservers.add(observer);
    }

    public void unregisterObserver(DataSetObserver observer) {
        mObservers.remove(observer);
    }

    public void notifyChanged() {
        for (DataSetObserver o : new ArrayList<>(mObservers)) o.onChanged();
    }

    public void notifyInvalidated() {
        for (DataSetObserver o : new ArrayList<>(mObservers)) o.onInvalidated();
    }
}
