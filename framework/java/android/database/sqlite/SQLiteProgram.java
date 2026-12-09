package android.database.sqlite;

import java.util.TreeMap;

/**
 * Pure-Java SQLiteProgram base class matching Android 14's SQLiteProgram -> SQLiteClosable
 * hierarchy so AndroidX FrameworkSQLiteProgram / Room pass ART verification cleanly.
 */
public abstract class SQLiteProgram extends SQLiteClosable {
    protected final SQLiteDatabase mDb;
    protected final String mSql;
    protected final TreeMap<Integer, Object> mBindings = new TreeMap<>();

    protected SQLiteProgram(SQLiteDatabase db, String sql) {
        mDb = db;
        mSql = sql;
    }

    public final int getUniqueId() { return 0; }

    public void bindNull(int index) {
        if (index < 1) throw new IllegalArgumentException("bind index must be >= 1: " + index);
        mBindings.put(index, null);
    }

    public void bindLong(int index, long value) {
        if (index < 1) throw new IllegalArgumentException("bind index must be >= 1: " + index);
        mBindings.put(index, value);
    }

    public void bindDouble(int index, double value) {
        if (index < 1) throw new IllegalArgumentException("bind index must be >= 1: " + index);
        mBindings.put(index, value);
    }

    public void bindString(int index, String value) {
        if (index < 1) throw new IllegalArgumentException("bind index must be >= 1: " + index);
        if (value == null) throw new IllegalArgumentException("the bind value at index " + index + " is null");
        mBindings.put(index, value);
    }

    public void bindBlob(int index, byte[] value) {
        if (index < 1) throw new IllegalArgumentException("bind index must be >= 1: " + index);
        if (value == null) throw new IllegalArgumentException("the bind value at index " + index + " is null");
        mBindings.put(index, value);
    }

    public void bindAllArgsAsStrings(String[] bindArgs) {
        if (bindArgs == null) return;
        for (int i = 0; i < bindArgs.length; i++) {
            if (bindArgs[i] == null) bindNull(i + 1);
            else bindString(i + 1, bindArgs[i]);
        }
    }

    public void clearBindings() {
        mBindings.clear();
    }

    protected Object[] toBindArray() {
        if (mBindings.isEmpty()) return new Object[0];
        int maxIdx = mBindings.lastKey();
        if (maxIdx <= 0) return new Object[0];
        Object[] arr = new Object[maxIdx];
        for (int i = 1; i <= maxIdx; i++) {
            arr[i - 1] = mBindings.get(i);
        }
        return arr;
    }

    @Override
    protected void onAllReferencesReleased() {
        clearBindings();
    }
}
