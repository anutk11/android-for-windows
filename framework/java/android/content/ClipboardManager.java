package android.content;

import com.afw.AfwHost;

/**
 * Android ClipboardManager backed by the real Windows Win32 Clipboard (CF_UNICODETEXT)
 * via AfwHost.clipboardSet() / AfwHost.clipboardGet().
 */
public class ClipboardManager {
    public void setPrimaryClip(ClipData clip) {
        if (clip != null && clip.getItemCount() > 0 && clip.getItemAt(0) != null) {
            CharSequence t = clip.getItemAt(0).getText();
            AfwHost.clipboardSet(t != null ? t.toString() : "");
        }
    }

    public ClipData getPrimaryClip() {
        String s = AfwHost.clipboardGet();
        if (s == null) s = "";
        return ClipData.newPlainText("win32", s);
    }

    public boolean hasPrimaryClip() {
        String s = AfwHost.clipboardGet();
        return s != null && !s.isEmpty();
    }

    public CharSequence getText() {
        String s = AfwHost.clipboardGet();
        return s != null ? s : "";
    }

    public void setText(CharSequence text) {
        AfwHost.clipboardSet(text != null ? text.toString() : "");
    }
}
