package android.content;

public class ClipDescription {
    private final CharSequence mLabel;
    private final String[] mMimeTypes;

    public ClipDescription(CharSequence label, String[] mimeTypes) {
        mLabel = label;
        mMimeTypes = mimeTypes != null ? mimeTypes : new String[0];
    }

    public CharSequence getLabel() { return mLabel; }
    public int getMimeTypeCount() { return mMimeTypes.length; }
    public String getMimeType(int index) { return mMimeTypes[index]; }
}
