package android.content;

import com.afw.AfwHost;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * AOSP API 34-conformant Android ClipboardManager backed by the real Windows Win32 Clipboard
 * (CF_UNICODETEXT) via AfwHost.clipboardSet() / AfwHost.clipboardGet(), with listener notifications.
 */
@SuppressWarnings("deprecation")
public class ClipboardManager extends android.text.ClipboardManager {
    public interface OnPrimaryClipChangedListener {
        void onPrimaryClipChanged();
    }

    private final List<OnPrimaryClipChangedListener> mListeners = new CopyOnWriteArrayList<>();
    private volatile ClipData mCachedClip = null;
    private volatile String mFallbackText = "";

    private void writeHostText(String text) {
        String val = text != null ? text : "";
        mFallbackText = val;
        try {
            AfwHost.clipboardSet(val);
        } catch (UnsatisfiedLinkError ignored) {}
    }

    private String readHostText() {
        try {
            String s = AfwHost.clipboardGet();
            if (s != null) return s;
        } catch (UnsatisfiedLinkError ignored) {}
        return mFallbackText;
    }

    private void notifyListeners() {
        for (OnPrimaryClipChangedListener l : mListeners) {
            try { l.onPrimaryClipChanged(); } catch (Throwable ignored) {}
        }
    }

    public void addPrimaryClipChangedListener(OnPrimaryClipChangedListener what) {
        if (what != null && !mListeners.contains(what)) {
            mListeners.add(what);
        }
    }

    public void removePrimaryClipChangedListener(OnPrimaryClipChangedListener what) {
        if (what != null) mListeners.remove(what);
    }

    public void setPrimaryClip(ClipData clip) {
        mCachedClip = clip;
        if (clip != null && clip.getItemCount() > 0 && clip.getItemAt(0) != null) {
            CharSequence t = clip.getItemAt(0).getText();
            writeHostText(t != null ? t.toString() : "");
        } else {
            writeHostText("");
        }
        notifyListeners();
    }

    public void clearPrimaryClip() {
        mCachedClip = null;
        writeHostText("");
        notifyListeners();
    }

    public ClipData getPrimaryClip() {
        String s = readHostText();
        if (s == null || s.isEmpty()) {
            return mCachedClip;
        }
        return ClipData.newPlainText("win32", s);
    }

    public ClipDescription getPrimaryClipDescription() {
        ClipData clip = getPrimaryClip();
        return clip != null ? clip.getDescription() : null;
    }

    public boolean hasPrimaryClip() {
        String s = readHostText();
        return (s != null && !s.isEmpty()) || mCachedClip != null;
    }

    @Override
    public CharSequence getText() {
        String s = readHostText();
        return s != null ? s : "";
    }

    @Override
    public void setText(CharSequence text) {
        String val = text != null ? text.toString() : "";
        mCachedClip = val.isEmpty() ? null : ClipData.newPlainText("win32", val);
        writeHostText(val);
        notifyListeners();
    }

    @Override
    public boolean hasText() {
        return hasPrimaryClip();
    }
}
