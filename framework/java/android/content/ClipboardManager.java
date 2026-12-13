package android.content;

import com.afw.AfwHost;

/**
 * Android ClipboardManager backed by the real Windows Win32 Clipboard (CF_UNICODETEXT)
 * via AfwHost.clipboardSet() / AfwHost.clipboardGet().
 */
@SuppressWarnings("deprecation")
public class ClipboardManager extends android.text.ClipboardManager {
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

    @Override
    public CharSequence getText() {
        String s = AfwHost.clipboardGet();
        return s != null ? s : "";
    }

    @Override
    public void setText(CharSequence text) {
        AfwHost.clipboardSet(text != null ? text.toString() : "");
    }

    @Override
    public boolean hasText() {
        return hasPrimaryClip();
    }
}
