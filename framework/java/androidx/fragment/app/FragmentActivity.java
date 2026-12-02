package androidx.fragment.app;

import androidx.activity.ComponentActivity;

public class FragmentActivity extends ComponentActivity {
    private final FragmentManager mFm = new FragmentManager(this);

    public FragmentManager getSupportFragmentManager() { return mFm; }
}
