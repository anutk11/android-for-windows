package android.database.sqlite;

import android.database.Cursor;

/** Room/SupportSQLite-compatible compiled SQLite statement backed by real SQLite 3. */
public final class SQLiteStatement extends SQLiteProgram {
    public SQLiteStatement(SQLiteDatabase db, String sql) {
        super(db, sql);
    }

    public void execute() {
        if (mDb != null && mSql != null) {
            mDb.execSQL(mSql, toBindArray());
        }
    }

    public int executeUpdateDelete() {
        if (mDb == null || mSql == null) return 0;
        return mDb.execSqlChanges(mSql, toBindArray());
    }

    public long executeInsert() {
        if (mDb == null || mSql == null) return -1L;
        return mDb.execSqlInsert(mSql, toBindArray());
    }

    public long simpleQueryForLong() {
        if (mDb == null || mSql == null) throw new SQLiteDoneException();
        Cursor c = mDb.rawQueryMatrix(mSql, toBindArray());
        try {
            if (c != null && c.moveToFirst() && c.getColumnCount() > 0) {
                return c.getLong(0);
            }
            throw new SQLiteDoneException();
        } finally {
            if (c != null) c.close();
        }
    }

    public String simpleQueryForString() {
        if (mDb == null || mSql == null) throw new SQLiteDoneException();
        Cursor c = mDb.rawQueryMatrix(mSql, toBindArray());
        try {
            if (c != null && c.moveToFirst() && c.getColumnCount() > 0) {
                return c.getString(0);
            }
            throw new SQLiteDoneException();
        } finally {
            if (c != null) c.close();
        }
    }
}
