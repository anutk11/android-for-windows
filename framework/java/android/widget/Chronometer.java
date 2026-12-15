package android.widget;

import android.content.Context;
import android.os.SystemClock;
import android.util.AttributeSet;

public class Chronometer extends TextView {
    private long mBase = SystemClock.elapsedRealtime();

    public Chronometer(Context context) { super(context); }
    public Chronometer(Context context, AttributeSet attrs) { super(context, attrs); }
    public Chronometer(Context context, AttributeSet attrs, int defStyleAttr) { super(context, attrs); }

    public void setBase(long base) { mBase = base; }
    public long getBase() { return mBase; }
    public void start() {}
    public void stop() {}
}
