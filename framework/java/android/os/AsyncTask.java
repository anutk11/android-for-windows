package android.os;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public abstract class AsyncTask<Params, Progress, Result> {
    public static final Executor THREAD_POOL_EXECUTOR = Executors.newCachedThreadPool();
    public static final Executor SERIAL_EXECUTOR = Executors.newSingleThreadExecutor();

    private volatile boolean mCancelled = false;

    protected void onPreExecute() {}
    protected abstract Result doInBackground(Params... params);
    protected void onProgressUpdate(Progress... values) {}
    protected void onPostExecute(Result result) {}
    protected void onCancelled(Result result) { onCancelled(); }
    protected void onCancelled() {}

    public final boolean isCancelled() { return mCancelled; }
    public final boolean cancel(boolean mayInterrupt) { mCancelled = true; return true; }

    @SafeVarargs
    protected final void publishProgress(final Progress... values) {
        Looper ml = Looper.getMainLooper();
        if (ml != null) {
            new Handler(ml).post(new Runnable() {
                @Override public void run() { onProgressUpdate(values); }
            });
        }
    }

    @SafeVarargs
    public final AsyncTask<Params, Progress, Result> execute(Params... params) {
        return executeOnExecutor(SERIAL_EXECUTOR, params);
    }

    @SafeVarargs
    public final AsyncTask<Params, Progress, Result> executeOnExecutor(Executor exec, final Params... params) {
        onPreExecute();
        exec.execute(new Runnable() {
            @Override public void run() {
                final Result res = doInBackground(params);
                Looper ml = Looper.getMainLooper();
                Runnable finish = new Runnable() {
                    @Override public void run() {
                        if (mCancelled) onCancelled(res);
                        else onPostExecute(res);
                    }
                };
                if (ml != null) new Handler(ml).post(finish);
                else finish.run();
            }
        });
        return this;
    }
}
