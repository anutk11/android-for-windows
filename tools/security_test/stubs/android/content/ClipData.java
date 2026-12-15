package android.content;

public class ClipData {
    public static class Item {
        private final CharSequence mText;
        public Item(CharSequence text) { mText = text; }
        public CharSequence getText() { return mText; }
    }

    private final ClipDescription mDesc;
    private final Item[] mItems;

    public ClipData(CharSequence label, String[] mimeTypes, Item item) {
        mDesc = new ClipDescription(label, mimeTypes);
        mItems = new Item[] { item };
    }

    public static ClipData newPlainText(CharSequence label, CharSequence text) {
        return new ClipData(label, new String[] { "text/plain" }, new Item(text));
    }

    public ClipDescription getDescription() { return mDesc; }
    public int getItemCount() { return mItems.length; }
    public Item getItemAt(int index) { return mItems[index]; }
}
