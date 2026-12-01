package androidx.fragment.app;

import android.app.Activity;
import androidx.lifecycle.LifecycleOwner;

public class FragmentActivity extends Activity implements LifecycleOwner {
    private final FragmentManager mFm = new FragmentManager(this);

    public FragmentManager getSupportFragmentManager() { return mFm; }
}
