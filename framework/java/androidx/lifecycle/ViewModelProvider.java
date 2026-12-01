package androidx.lifecycle;

import java.util.HashMap;
import java.util.Map;

public class ViewModelProvider {
    private static final Map<Class<?>, ViewModel> sStore = new HashMap<>();

    public ViewModelProvider(Object owner) {}

    @SuppressWarnings("unchecked")
    public <T extends ViewModel> T get(Class<T> modelClass) {
        ViewModel vm = sStore.get(modelClass);
        if (vm != null) return (T) vm;
        try {
            T created = modelClass.getDeclaredConstructor().newInstance();
            sStore.put(modelClass, created);
            return created;
        } catch (Exception e) {
            throw new RuntimeException("Cannot create ViewModel " + modelClass, e);
        }
    }
}
