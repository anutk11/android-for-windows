package android.database;

import android.net.Uri;
import android.os.Handler;
import java.util.Collection;
import java.util.Collections;

/**
 * Pure-Java android.database.ContentObserver supporting synchronous and Handler-dispatched
 * change notifications without requiring Android Binder IContentObserver transport.
 */
public abstract class ContentObserver {
    private final Handler mHandler;

    public ContentObserver(Handler handler) {
        mHandler = handler;
    }

    public boolean deliverSelfNotifications() {
        return false;
    }

    public void onChange(boolean selfChange) {}

    public void onChange(boolean selfChange, Uri uri) {
        onChange(selfChange);
    }

    public void onChange(boolean selfChange, Uri uri, int flags) {
        onChange(selfChange, uri);
    }

    public void onChange(boolean selfChange, Collection<Uri> uris, int flags) {
        if (uris != null) {
            for (Uri u : uris) {
                onChange(selfChange, u, flags);
            }
        } else {
            onChange(selfChange, (Uri) null, flags);
        }
    }

    public final void dispatchChange(boolean selfChange) {
        dispatchChange(selfChange, (Uri) null);
    }

    public final void dispatchChange(boolean selfChange, Uri uri) {
        dispatchChange(selfChange, uri, 0);
    }

    public final void dispatchChange(final boolean selfChange, final Uri uri, final int flags) {
        if (mHandler == null) {
            onChange(selfChange, uri, flags);
        } else {
            mHandler.post(new Runnable() {
                @Override public void run() {
                    onChange(selfChange, uri, flags);
                }
            });
        }
    }

    public final void dispatchChange(final boolean selfChange, final Collection<Uri> uris, final int flags) {
        final Collection<Uri> copy = uris != null ? uris : Collections.<Uri>emptyList();
        if (mHandler == null) {
            onChange(selfChange, copy, flags);
        } else {
            mHandler.post(new Runnable() {
                @Override public void run() {
                    onChange(selfChange, copy, flags);
                }
            });
        }
    }
}
