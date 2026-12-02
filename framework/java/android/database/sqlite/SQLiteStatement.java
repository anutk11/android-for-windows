package android.database.sqlite;

import android.database.Cursor;
import java.util.Locale;

/** Room/SupportSQLite-compatible compiled SQLite statement extending SQLiteProgram. */
public final class SQLiteStatement extends SQLiteProgram {
    public SQLiteStatement(SQLiteDatabase db, String sql) {
        super(db, sql);
    }

    public void execute() {
        if (mDb != null && mSql != null) mDb.execSQL(mSql, toBindArray());
    }

    public int executeUpdateDelete() {
        if (mDb == null || mSql == null) return 0;
        String up = mSql.trim().toUpperCase(Locale.ROOT);
        if (up.startsWith("UPDATE")) return mDb.executeUpdateSql(mSql, toBindArray());
        if (up.startsWith("DELETE")) return mDb.executeDeleteSql(mSql, toBindArray());
        mDb.execSQL(mSql, toBindArray());
        return 0;
    }

    public long executeInsert() {
        if (mDb == null || mSql == null) return -1L;
        return mDb.executeInsertSql(mSql, toBindArray());
    }

    public long simpleQueryForLong() {
        if (mDb == null || mSql == null) return 0L;
        Cursor c = mDb.rawQueryInternal(mSql, toBindArray());
        try {
            if (c != null && c.moveToFirst() && c.getColumnCount() > 0) {
                return c.getLong(0);
            }
        } finally {
            if (c != null) c.close();
        }
        return 0L;
    }

    public String simpleQueryForString() {
        if (mDb == null || mSql == null) return "";
        Cursor c = mDb.rawQueryInternal(mSql, toBindArray());
        try {
            if (c != null && c.moveToFirst() && c.getColumnCount() > 0) {
                String v = c.getString(0);
                return v != null ? v : "";
            }
        } finally {
            if (c != null) c.close();
        }
        return "";
    }
}
