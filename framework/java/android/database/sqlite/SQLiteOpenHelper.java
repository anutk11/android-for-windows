package android.database.sqlite;

import android.content.Context;
import java.io.File;

public abstract class SQLiteOpenHelper {
    private final Context mContext;
    private final String mName;
    private final int mVersion;
    private boolean mWriteAheadLoggingEnabled = false;
    private SQLiteDatabase mDb;

    public SQLiteOpenHelper(Context ctx, String name, SQLiteDatabase.CursorFactory factory, int version) {
        mContext = ctx; mName = name; mVersion = version;
    }

    public SQLiteOpenHelper(Context ctx, String name, SQLiteDatabase.CursorFactory factory, int version,
                            android.database.DatabaseErrorHandler errorHandler) {
        this(ctx, name, factory, version);
    }

    public SQLiteOpenHelper(Context ctx, String name, Object factory, int version) {
        mContext = ctx; mName = name; mVersion = version;
    }

    public String getDatabaseName() { return mName; }
    public void setWriteAheadLoggingEnabled(boolean enabled) { mWriteAheadLoggingEnabled = enabled; }
    public void onConfigure(SQLiteDatabase db) {}
    public void onOpen(SQLiteDatabase db) {}
    public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion) {}
    public abstract void onCreate(SQLiteDatabase db);
    public abstract void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion);

    public synchronized SQLiteDatabase getWritableDatabase() {
        if (mDb == null) {
            File dir = mContext != null ? mContext.getDatabasePath("afw_init").getParentFile() : new File(".");
            if (dir != null) dir.mkdirs();
            File dbFile = (mName != null) ? new File(dir, mName) : new File(dir, "app.db");
            mDb = new SQLiteDatabase(dbFile);
            onConfigure(mDb);
            int curVer = mDb.getVersion();
            if (curVer == 0) {
                onCreate(mDb);
                mDb.setVersion(mVersion);
            } else if (curVer < mVersion) {
                onUpgrade(mDb, curVer, mVersion);
                mDb.setVersion(mVersion);
            } else if (curVer > mVersion) {
                onDowngrade(mDb, curVer, mVersion);
                mDb.setVersion(mVersion);
            }
            onOpen(mDb);
        }
        return mDb;
    }

    public SQLiteDatabase getReadableDatabase() { return getWritableDatabase(); }
    public synchronized void close() { if (mDb != null) { mDb.close(); mDb = null; } }
}
