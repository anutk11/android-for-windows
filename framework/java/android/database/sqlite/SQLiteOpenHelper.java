package android.database.sqlite;

import android.content.Context;
import android.database.DatabaseErrorHandler;
import java.io.File;

/**
 * Android SQLiteOpenHelper backed by real SQLite 3 (via SQLiteDatabase).
 * Properly honors Context.getDatabasePath(mName) (including absolute paths
 * from AndroidX WorkManager), in-memory databases (mName == null), atomic
 * transactional onCreate/onUpgrade/onDowngrade, and WAL configuration.
 */
public abstract class SQLiteOpenHelper implements AutoCloseable {
    private final Context mContext;
    private final String mName;
    private final SQLiteDatabase.CursorFactory mFactory;
    private final int mVersion;
    private final DatabaseErrorHandler mErrorHandler;
    private boolean mWriteAheadLoggingEnabled = false;
    private SQLiteDatabase mDb;

    public SQLiteOpenHelper(Context ctx, String name, SQLiteDatabase.CursorFactory factory, int version) {
        this(ctx, name, factory, version, null);
    }

    public SQLiteOpenHelper(Context ctx, String name, SQLiteDatabase.CursorFactory factory, int version,
                            DatabaseErrorHandler errorHandler) {
        if (version < 1) throw new IllegalArgumentException("Version must be >= 1, was " + version);
        mContext = ctx;
        mName = name;
        mFactory = factory;
        mVersion = version;
        mErrorHandler = errorHandler;
    }

    public SQLiteOpenHelper(Context ctx, String name, int version, SQLiteDatabase.OpenParams openParams) {
        this(ctx, name,
             openParams != null ? openParams.getCursorFactory() : null,
             version,
             openParams != null ? openParams.getErrorHandler() : null);
        if (openParams != null && (openParams.getOpenFlags() & SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING) != 0) {
            mWriteAheadLoggingEnabled = true;
        }
    }

    public SQLiteOpenHelper(Context ctx, String name, Object factory, int version) {
        this(ctx, name, (factory instanceof SQLiteDatabase.CursorFactory)
                ? (SQLiteDatabase.CursorFactory) factory : null, version, null);
    }

    public String getDatabaseName() {
        if (mName != null && (mName.startsWith("/__afw_apk__/") || mName.startsWith("/__afw_drv__/"))) {
            String base = new File(mName).getName();
            if (!base.isEmpty()) return base;
        }
        return mName;
    }

    public synchronized void setWriteAheadLoggingEnabled(boolean enabled) {
        if (mWriteAheadLoggingEnabled != enabled) {
            if (mDb != null && mDb.isOpen() && !mDb.isReadOnly()) {
                if (enabled) mDb.enableWriteAheadLogging();
                else mDb.disableWriteAheadLogging();
            }
            mWriteAheadLoggingEnabled = enabled;
        }
    }

    public void onConfigure(SQLiteDatabase db) {}
    public void onOpen(SQLiteDatabase db) {}
    public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new SQLiteException("Can't downgrade database from version " + oldVersion + " to " + newVersion);
    }
    public abstract void onCreate(SQLiteDatabase db);
    public abstract void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion);

    public synchronized SQLiteDatabase getWritableDatabase() {
        return getDatabaseLocked(true);
    }

    public synchronized SQLiteDatabase getReadableDatabase() {
        return getDatabaseLocked(false);
    }

    private SQLiteDatabase getDatabaseLocked(boolean writable) {
        if (mDb != null && mDb.isOpen()) {
            return mDb;
        }
        SQLiteDatabase db;
        if (mName == null || mName.isEmpty() || ":memory:".equals(mName)) {
            db = SQLiteDatabase.create(mFactory);
        } else {
            File dbFile = (mContext != null) ? mContext.getDatabasePath(mName) : new File(mName);
            File parent = dbFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            int flags = SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.CREATE_IF_NECESSARY;
            if (mWriteAheadLoggingEnabled) flags |= SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING;
            db = SQLiteDatabase.openDatabase(dbFile.getPath(), mFactory, flags, mErrorHandler);
        }
        try {
            onConfigure(db);
            int curVer = db.getVersion();
            if (curVer != mVersion) {
                db.beginTransaction();
                try {
                    if (curVer == 0) {
                        onCreate(db);
                    } else if (curVer > mVersion) {
                        onDowngrade(db, curVer, mVersion);
                    } else {
                        onUpgrade(db, curVer, mVersion);
                    }
                    db.setVersion(mVersion);
                    db.setTransactionSuccessful();
                } finally {
                    db.endTransaction();
                }
            }
            onOpen(db);
            mDb = db;
            return db;
        } catch (RuntimeException ex) {
            if (db != mDb) {
                try { db.close(); } catch (Throwable ignored) {}
            }
            throw ex;
        }
    }

    @Override
    public synchronized void close() {
        if (mDb != null && mDb.isOpen()) {
            mDb.close();
            mDb = null;
        }
    }
}
