package android.content.pm;

import android.content.Intent;
import android.content.IntentSender;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Pure-Java ShortcutManager avoiding IShortcutService Binder IPC on Windows. */
public class ShortcutManager {
    public static final int FLAG_MATCH_MANIFEST = 1 << 0;
    public static final int FLAG_MATCH_DYNAMIC  = 1 << 1;
    public static final int FLAG_MATCH_PINNED   = 1 << 2;
    public static final int FLAG_MATCH_CACHED   = 1 << 3;

    private final List<ShortcutInfo> mDynamic = new ArrayList<>();

    public ShortcutManager() {}

    public boolean setDynamicShortcuts(List<ShortcutInfo> shortcutInfoList) {
        mDynamic.clear();
        if (shortcutInfoList != null) mDynamic.addAll(shortcutInfoList);
        return true;
    }
    public List<ShortcutInfo> getDynamicShortcuts() { return new ArrayList<>(mDynamic); }
    public List<ShortcutInfo> getManifestShortcuts() { return Collections.emptyList(); }
    public List<ShortcutInfo> getShortcuts(int matchFlags) { return getDynamicShortcuts(); }
    public boolean addDynamicShortcuts(List<ShortcutInfo> shortcutInfoList) {
        if (shortcutInfoList != null) mDynamic.addAll(shortcutInfoList);
        return true;
    }
    public void removeDynamicShortcuts(List<String> shortcutIds) {}
    public void removeAllDynamicShortcuts() { mDynamic.clear(); }
    public void removeLongLivedShortcuts(List<String> shortcutIds) {}
    public List<ShortcutInfo> getPinnedShortcuts() { return Collections.emptyList(); }
    public boolean updateShortcuts(List<ShortcutInfo> shortcutInfoList) { return true; }
    public void disableShortcuts(List<String> shortcutIds) {}
    public void disableShortcuts(List<String> shortcutIds, CharSequence disabledMessage) {}
    public void enableShortcuts(List<String> shortcutIds) {}
    public int getMaxShortcutCountPerActivity() { return 5; }
    public boolean isRateLimitingActive() { return false; }
    public int getIconMaxWidth() { return 96; }
    public int getIconMaxHeight() { return 96; }
    public void reportShortcutUsed(String shortcutId) {}
    public boolean isRequestPinShortcutSupported() { return false; }
    public boolean requestPinShortcut(ShortcutInfo shortcut, IntentSender resultIntent) { return false; }
    public Intent createShortcutResultIntent(ShortcutInfo shortcut) { return new Intent(); }
    public void pushDynamicShortcut(ShortcutInfo shortcut) {
        if (shortcut != null) mDynamic.add(shortcut);
    }
}
