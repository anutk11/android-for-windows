package android.database.sqlite;

/**
 * Represents a query that reads the resulting rows into a cursor.
 * Extends SQLiteProgram so AndroidX SupportSQLiteQuery.bindTo(FrameworkSQLiteProgram)
 * binds all typed parameters before execution.
 */
public final class SQLiteQuery extends SQLiteProgram {
    SQLiteQuery(SQLiteDatabase db, String sql) {
        super(db, sql);
    }

    @Override
    public String toString() {
        return "SQLiteQuery: " + mSql;
    }
}
