package android.app;

import android.os.Bundle;
import android.view.View;
import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java android.app.FragmentManager for Activity.getFragmentManager(),
 * enabling androidx.lifecycle.ReportFragment and legacy Fragment transactions.
 */
@SuppressWarnings("deprecation")
public final class AfwFragmentManager extends FragmentManager {
    private final Map<String, Fragment> mByTag = new HashMap<>();
    private final Map<Integer, Fragment> mById = new HashMap<>();
    private final List<Fragment> mFragments = new ArrayList<>();
    private final List<Runnable> mPending = new ArrayList<>();
    private boolean mDestroyed = false;

    @Override
    public FragmentTransaction beginTransaction() {
        return new AfwTx();
    }

    @Override
    public boolean executePendingTransactions() {
        if (mPending.isEmpty()) return false;
        List<Runnable> run = new ArrayList<>(mPending);
        mPending.clear();
        for (Runnable r : run) r.run();
        return true;
    }

    @Override public Fragment findFragmentById(int id) { return mById.get(id); }
    @Override public Fragment findFragmentByTag(String tag) { return tag != null ? mByTag.get(tag) : null; }
    @Override public void popBackStack() {}
    @Override public boolean popBackStackImmediate() { return false; }
    @Override public void popBackStack(String name, int flags) {}
    @Override public boolean popBackStackImmediate(String name, int flags) { return false; }
    @Override public void popBackStack(int id, int flags) {}
    @Override public boolean popBackStackImmediate(int id, int flags) { return false; }
    @Override public int getBackStackEntryCount() { return 0; }
    @Override public BackStackEntry getBackStackEntryAt(int index) { return null; }
    @Override public void addOnBackStackChangedListener(OnBackStackChangedListener listener) {}
    @Override public void removeOnBackStackChangedListener(OnBackStackChangedListener listener) {}
    @Override public void putFragment(Bundle bundle, String key, Fragment fragment) {}
    @Override public Fragment getFragment(Bundle bundle, String key) { return null; }
    @Override public List<Fragment> getFragments() { return new ArrayList<>(mFragments); }
    @Override public Fragment.SavedState saveFragmentInstanceState(Fragment f) { return null; }
    @Override public boolean isDestroyed() { return mDestroyed; }
    @Override public void registerFragmentLifecycleCallbacks(FragmentLifecycleCallbacks cb, boolean recursive) {}
    @Override public void unregisterFragmentLifecycleCallbacks(FragmentLifecycleCallbacks cb) {}
    @Override public Fragment getPrimaryNavigationFragment() { return null; }
    @Override public void dump(String prefix, FileDescriptor fd, PrintWriter writer, String[] args) {}
    @Override public boolean isStateSaved() { return false; }

    public void markDestroyed() { mDestroyed = true; }

    private final class AfwTx extends FragmentTransaction {
        private final List<Runnable> mOps = new ArrayList<>();

        @Override public FragmentTransaction add(Fragment fragment, String tag) {
            return add(0, fragment, tag);
        }
        @Override public FragmentTransaction add(int containerViewId, Fragment fragment) {
            return add(containerViewId, fragment, null);
        }
        @Override public FragmentTransaction add(final int containerViewId, final Fragment fragment, final String tag) {
            mOps.add(new Runnable() {
                @Override public void run() {
                    if (fragment == null) return;
                    if (!mFragments.contains(fragment)) mFragments.add(fragment);
                    if (tag != null) mByTag.put(tag, fragment);
                    if (containerViewId != 0) mById.put(containerViewId, fragment);
                }
            });
            return this;
        }
        @Override public FragmentTransaction replace(int containerViewId, Fragment fragment) {
            return add(containerViewId, fragment, null);
        }
        @Override public FragmentTransaction replace(int containerViewId, Fragment fragment, String tag) {
            return add(containerViewId, fragment, tag);
        }
        @Override public FragmentTransaction remove(final Fragment fragment) {
            mOps.add(new Runnable() {
                @Override public void run() { mFragments.remove(fragment); }
            });
            return this;
        }
        @Override public FragmentTransaction hide(Fragment fragment) { return this; }
        @Override public FragmentTransaction show(Fragment fragment) { return this; }
        @Override public FragmentTransaction detach(Fragment fragment) { return this; }
        @Override public FragmentTransaction attach(Fragment fragment) { return this; }
        @Override public FragmentTransaction setPrimaryNavigationFragment(Fragment fragment) { return this; }
        @Override public boolean isEmpty() { return mOps.isEmpty(); }
        @Override public FragmentTransaction setCustomAnimations(int enter, int exit) { return this; }
        @Override public FragmentTransaction setCustomAnimations(int enter, int exit, int popEnter, int popExit) { return this; }
        @Override public FragmentTransaction setTransition(int transit) { return this; }
        @Override public FragmentTransaction addSharedElement(View sharedElement, String name) { return this; }
        @Override public FragmentTransaction setTransitionStyle(int styleRes) { return this; }
        @Override public FragmentTransaction addToBackStack(String name) { return this; }
        @Override public boolean isAddToBackStackAllowed() { return true; }
        @Override public FragmentTransaction disallowAddToBackStack() { return this; }
        @Override public FragmentTransaction setBreadCrumbTitle(int res) { return this; }
        @Override public FragmentTransaction setBreadCrumbTitle(CharSequence text) { return this; }
        @Override public FragmentTransaction setBreadCrumbShortTitle(int res) { return this; }
        @Override public FragmentTransaction setBreadCrumbShortTitle(CharSequence text) { return this; }
        @Override public FragmentTransaction setReorderingAllowed(boolean reorderingAllowed) { return this; }
        @Override public FragmentTransaction runOnCommit(Runnable runnable) {
            if (runnable != null) mOps.add(runnable);
            return this;
        }
        @Override public int commit() {
            mPending.addAll(mOps);
            return 1;
        }
        @Override public int commitAllowingStateLoss() { return commit(); }
        @Override public void commitNow() {
            for (Runnable r : mOps) r.run();
        }
        @Override public void commitNowAllowingStateLoss() { commitNow(); }
    }
}
