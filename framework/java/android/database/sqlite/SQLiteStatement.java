package android.database.sqlite;

import java.io.Closeable;

public class SQLiteStatement implements Closeable {
    private final SQLiteDatabase mDb;
    private final String mSql;

    public SQLiteStatement(SQLiteDatabase db, String sql) {
        mDb = db;
        mSql = sql;
    }

    public void bindNull(int index) {}
    public void bindLong(int index, long value) {}
    public void bindDouble(int index, double value) {}
    public void bindString(int index, String value) {}
    public void bindBlob(int index, byte[] value) {}
    public void clearBindings() {}
    public void execute() { if (mDb != null && mSql != null) mDb.execSQL(mSql); }
    public int executeUpdateDelete() { return 0; }
    public long executeInsert() { return 1L; }
    public long simpleQueryForLong() { return 0L; }
    public String simpleQueryForString() { return ""; }
    @Override public void close() {}
}
