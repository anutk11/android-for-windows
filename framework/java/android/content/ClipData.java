package android.content;

public class ClipData {
    public static class Item {
        private final CharSequence mText;
        public Item(CharSequence text) { mText = text; }
        public CharSequence getText() { return mText; }
        public CharSequence coerceToText(Context context) { return mText != null ? mText : ""; }
    }

    private final CharSequence mLabel;
    private final Item mItem;

    public ClipData(CharSequence label, Item item) {
        mLabel = label;
        mItem = item;
    }

    public static ClipData newPlainText(CharSequence label, CharSequence text) {
        return new ClipData(label, new Item(text));
    }

    public int getItemCount() { return mItem != null ? 1 : 0; }
    public Item getItemAt(int index) { return index == 0 ? mItem : null; }
    public CharSequence getLabel() { return mLabel; }
}
