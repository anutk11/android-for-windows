package androidx.lifecycle;

import java.util.ArrayList;
import java.util.List;

public class LifecycleRegistry extends Lifecycle {
    private State mState = State.RESUMED;
    private final List<LifecycleObserver> mObservers = new ArrayList<>();

    public LifecycleRegistry(LifecycleOwner provider) {}

    public void setCurrentState(State state) { if (state != null) mState = state; }
    public void handleLifecycleEvent(Event event) {
        if (event == Event.ON_CREATE) mState = State.CREATED;
        else if (event == Event.ON_START) mState = State.STARTED;
        else if (event == Event.ON_RESUME) mState = State.RESUMED;
        else if (event == Event.ON_PAUSE) mState = State.STARTED;
        else if (event == Event.ON_STOP) mState = State.CREATED;
        else if (event == Event.ON_DESTROY) mState = State.DESTROYED;
    }

    @Override public void addObserver(LifecycleObserver o) { if (o != null && !mObservers.contains(o)) mObservers.add(o); }
    @Override public void removeObserver(LifecycleObserver o) { mObservers.remove(o); }
    @Override public State getCurrentState() { return mState; }
}
