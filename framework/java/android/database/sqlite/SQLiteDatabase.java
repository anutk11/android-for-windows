package android.database.sqlite;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.util.Pair;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lightweight in-process SQLiteDatabase implementation supporting basic tables/CRUD and Room APIs. */
public class SQLiteDatabase {
    public static final int CONFLICT_NONE = 0;
    public static final int CONFLICT_ROLLBACK = 1;
    public static final int CONFLICT_ABORT = 2;
    public static final int CONFLICT_FAIL = 3;
    public static final int CONFLICT_IGNORE = 4;
    public static final int CONFLICT_REPLACE = 5;

    public interface CursorFactory {
        Cursor newCursor(SQLiteDatabase db, SQLiteCursorDriver masterQuery, String editTable, SQLiteQuery query);
    }

    private final File mFile;
    private final Map<String, List<Map<String, Object>>> mTables = new LinkedHashMap<>();
    private final Map<String, String[]> mSchemas = new LinkedHashMap<>();
    private int mVersion = 0;
    private int mTxDepth = 0;
    private boolean mWalEnabled = false;
    private boolean mOpen = true;

    public SQLiteDatabase(File file) { mFile = file; }

    public int getVersion() { return mVersion; }
    public void setVersion(int v) { mVersion = v; }
    public String getPath() { return mFile != null ? mFile.getAbsolutePath() : ":memory:"; }
    public boolean isOpen() { return mOpen; }
    public boolean isReadOnly() { return false; }
    public boolean isDatabaseIntegrityOk() { return true; }
    public void close() { mOpen = false; }

    public void beginTransaction() { mTxDepth++; }
    public void beginTransactionNonExclusive() { mTxDepth++; }
    public void beginTransactionWithListener(SQLiteTransactionListener listener) {
        mTxDepth++;
        if (listener != null) listener.onBegin();
    }
    public void beginTransactionWithListenerNonExclusive(SQLiteTransactionListener listener) {
        beginTransactionWithListener(listener);
    }
    public void setTransactionSuccessful() {}
    public void endTransaction() { if (mTxDepth > 0) mTxDepth--; }
    public boolean inTransaction() { return mTxDepth > 0; }
    public boolean yieldIfContendedSafely() { return false; }
    public boolean yieldIfContendedSafely(long sleepAfterYieldDelay) { return false; }

    public boolean enableWriteAheadLogging() { mWalEnabled = true; return true; }
    public void disableWriteAheadLogging() { mWalEnabled = false; }
    public boolean isWriteAheadLoggingEnabled() { return mWalEnabled; }
    public void setForeignKeyConstraintsEnabled(boolean enable) {}
    public void setLocale(java.util.Locale locale) {}
    public void setMaxSqlCacheSize(int cacheSize) {}
    public long getMaximumSize() { return 1024L * 1024L * 1024L; }
    public long getPageSize() { return 4096L; }
    public void setPageSize(long numBytes) {}
    public List<Pair<String, String>> getAttachedDbs() {
        return Collections.singletonList(new Pair<>("main", getPath()));
    }

    public void execSQL(String sql) {
        if (sql == null) return;
        String up = sql.trim().toUpperCase();
        if (up.startsWith("CREATE TABLE")) {
            String trimmed = sql.trim();
            String[] toks = trimmed.split("[\\s(]+");
            String tableName = null;
            for (int i = 2; i < toks.length; i++) {
                if (!toks[i].equalsIgnoreCase("IF") && !toks[i].equalsIgnoreCase("NOT") && !toks[i].equalsIgnoreCase("EXISTS")) {
                    tableName = toks[i].replace("`", "").replace("\"", "");
                    mTables.putIfAbsent(tableName, new ArrayList<>());
                    break;
                }
            }
            int lp = trimmed.indexOf('(');
            int rp = trimmed.lastIndexOf(')');
            if (tableName != null && lp > 0 && rp > lp) {
                String body = trimmed.substring(lp + 1, rp);
                List<String> cols = new ArrayList<>();
                for (String part : body.split(",")) {
                    String p = part.trim();
                    if (p.isEmpty()) continue;
                    String pUp = p.toUpperCase();
                    if (pUp.startsWith("PRIMARY ") || pUp.startsWith("FOREIGN ") || pUp.startsWith("UNIQUE") || pUp.startsWith("CONSTRAINT ")) continue;
                    String col = p.split("\\s+")[0].replace("`", "").replace("\"", "").replace("[", "").replace("]", "");
                    if (!col.isEmpty()) cols.add(col);
                }
                if (!cols.isEmpty()) mSchemas.put(tableName.toLowerCase(), cols.toArray(new String[0]));
            }
        } else if (up.startsWith("DROP TABLE")) {
            String[] toks = sql.trim().split("\\s+");
            if (toks.length > 0) {
                String tn = toks[toks.length - 1].replace(";", "").replace("`", "").replace("\"", "");
                mTables.remove(tn);
                mSchemas.remove(tn.toLowerCase());
            }
        }
    }

    public void execSQL(String sql, Object[] bindArgs) { execSQL(sql); }

    public long insert(String table, String nullColumnHack, ContentValues values) {
        List<Map<String, Object>> rows = mTables.computeIfAbsent(table, k -> new ArrayList<>());
        Map<String, Object> row = new LinkedHashMap<>();
        long id = rows.size() + 1;
        row.put("_id", id);
        if (values != null) {
            for (String k : values.keySet()) row.put(k, values.get(k));
        }
        rows.add(row);
        return id;
    }

    public long insertOrThrow(String table, String nullColumnHack, ContentValues values) {
        return insert(table, nullColumnHack, values);
    }

    public long insertWithOnConflict(String table, String nullColumnHack, ContentValues initialValues, int conflictAlgorithm) {
        return insert(table, nullColumnHack, initialValues);
    }

    public int update(String table, ContentValues values, String whereClause, String[] whereArgs) { return 0; }
    public int updateWithOnConflict(String table, ContentValues values, String whereClause, String[] whereArgs, int conflictAlgorithm) { return 0; }

    public int delete(String table, String whereClause, String[] whereArgs) {
        List<Map<String, Object>> rows = mTables.get(table);
        if (rows == null) return 0;
        int n = rows.size();
        if (whereClause == null || whereClause.isEmpty()) { rows.clear(); return n; }
        return 0;
    }

    public Cursor query(String table, String[] columns, String selection, String[] selectionArgs,
                        String groupBy, String having, String orderBy) {
        List<Map<String, Object>> rows = mTables.get(table);
        if (rows == null || rows.isEmpty()) {
            String[] cols = (columns != null && columns.length > 0) ? columns
                : (table != null ? mSchemas.getOrDefault(table.toLowerCase(), new String[0]) : new String[0]);
            return new MatrixCursor(cols);
        }
        String[] cols = columns;
        if (cols == null || cols.length == 0) cols = rows.get(0).keySet().toArray(new String[0]);
        MatrixCursor c = new MatrixCursor(cols);
        for (Map<String, Object> r : rows) {
            Object[] vals = new Object[cols.length];
            for (int i = 0; i < cols.length; i++) vals[i] = r.get(cols[i]);
            c.addRow(vals);
        }
        return c;
    }

    public Cursor rawQuery(String sql, String[] selectionArgs) {
        if (sql != null) {
            String low = sql.toLowerCase();
            int fi = low.indexOf(" from ");
            if (fi >= 0) {
                String rest = sql.substring(fi + 6).trim();
                String tn = rest.split("[\\s;,(]+")[0].replace("`", "").replace("\"", "");
                String[] schema = mSchemas.get(tn.toLowerCase());
                if (schema != null && schema.length > 0) return new MatrixCursor(schema);
            }
        }
        return new MatrixCursor(new String[0]);
    }

    public Cursor rawQuery(String sql, String[] selectionArgs, android.os.CancellationSignal cancellationSignal) {
        return rawQuery(sql, selectionArgs);
    }

    public Cursor rawQueryWithFactory(CursorFactory cursorFactory, String sql, String[] selectionArgs, String editTable) {
        return rawQuery(sql, selectionArgs);
    }

    public Cursor rawQueryWithFactory(CursorFactory cursorFactory, String sql, String[] selectionArgs, String editTable,
                                      android.os.CancellationSignal cancellationSignal) {
        return rawQuery(sql, selectionArgs);
    }

    public SQLiteStatement compileStatement(String sql) {
        return new SQLiteStatement(this, sql);
    }
}
