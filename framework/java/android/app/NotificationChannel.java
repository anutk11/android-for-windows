package android.app;

public final class NotificationChannel {
    private final String mId;
    private CharSequence mName;
    private int mImportance;
    private String mDescription;

    public NotificationChannel(String id, CharSequence name, int importance) {
        mId = id; mName = name; mImportance = importance;
    }
    public String getId() { return mId; }
    public CharSequence getName() { return mName; }
    public int getImportance() { return mImportance; }
    public void setDescription(String description) { mDescription = description; }
    public String getDescription() { return mDescription; }
    public void setShowBadge(boolean showBadge) {}
    public void enableLights(boolean lights) {}
    public void enableVibration(boolean vibration) {}
}
