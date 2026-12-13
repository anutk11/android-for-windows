package android.os;

public final class Message implements Parcelable {
    public int what;
    public int arg1;
    public int arg2;
    public Object obj;
    public Bundle data;
    Handler target;
    Runnable callback;
    long when;
    private boolean mAsynchronous;

    public static Message obtain() { return new Message(); }
    public static Message obtain(Handler h) { Message m = new Message(); m.target = h; return m; }
    public static Message obtain(Handler h, int what) {
        Message m = new Message(); m.target = h; m.what = what; return m;
    }
    public static Message obtain(Handler h, int what, Object obj) {
        Message m = new Message(); m.target = h; m.what = what; m.obj = obj; return m;
    }
    public static Message obtain(Handler h, Runnable cb) {
        Message m = new Message(); m.target = h; m.callback = cb; return m;
    }
    public Bundle getData() {
        if (data == null) data = new Bundle();
        return data;
    }
    public void setData(Bundle b) { data = b; }
    public boolean isAsynchronous() { return mAsynchronous; }
    public void setAsynchronous(boolean async) { mAsynchronous = async; }
    public void sendToTarget() { if (target != null) target.sendMessage(this); }
    public void recycle() {}

    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel dest, int flags) {
        dest.writeInt(what);
        dest.writeInt(arg1);
        dest.writeInt(arg2);
        dest.writeBundle(data);
    }

    public static final Creator<Message> CREATOR = new Creator<Message>() {
        @Override public Message createFromParcel(Parcel in) {
            Message m = obtain();
            m.what = in.readInt();
            m.arg1 = in.readInt();
            m.arg2 = in.readInt();
            m.data = in.readBundle();
            return m;
        }
        @Override public Message[] newArray(int size) { return new Message[size]; }
    };
}
