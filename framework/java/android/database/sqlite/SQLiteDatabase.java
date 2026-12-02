package android.database.sqlite;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.DatabaseErrorHandler;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.util.Pair;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Thread-safe, persistent in-process SQLiteDatabase implementation supporting
 * Jetpack Room, AndroidX SupportSQLite, ContentProviders, PRAGMAs (including
 * typed table_info), transactions with rollback, CRUD, WHERE/NOT IN/NOT LIKE/
 * ORDER BY/LIMIT ?, bind parameters, and atomic on-disk persistence.
 */
public final class SQLiteDatabase extends SQLiteClosable implements Closeable {
    public static final int CONFLICT_NONE = 0;
    public static final int CONFLICT_ROLLBACK = 1;
    public static final int CONFLICT_ABORT = 2;
    public static final int CONFLICT_FAIL = 3;
    public static final int CONFLICT_IGNORE = 4;
    public static final int CONFLICT_REPLACE = 5;

    public static final int OPEN_READWRITE = 0x00000000;
    public static final int OPEN_READONLY = 0x00000001;
    public static final int NO_LOCALIZED_COLLATORS = 0x00000010;
    public static final int CREATE_IF_NECESSARY = 0x10000000;
    public static final int ENABLE_WRITE_AHEAD_LOGGING = 0x20000000;
    public static final int MAX_SQL_CACHE_SIZE = 100;

    public static final String JOURNAL_MODE_DELETE = "DELETE";
    public static final String JOURNAL_MODE_TRUNCATE = "TRUNCATE";
    public static final String JOURNAL_MODE_PERSIST = "PERSIST";
    public static final String JOURNAL_MODE_MEMORY = "MEMORY";
    public static final String JOURNAL_MODE_WAL = "WAL";
    public static final String JOURNAL_MODE_OFF = "OFF";

    public interface CursorFactory {
        Cursor newCursor(SQLiteDatabase db, SQLiteCursorDriver masterQuery, String editTable, SQLiteQuery query);
    }

    public static final class OpenParams {
        private final int mOpenFlags;
        private final CursorFactory mCursorFactory;
        private final DatabaseErrorHandler mErrorHandler;

        private OpenParams(int openFlags, CursorFactory cursorFactory, DatabaseErrorHandler errorHandler) {
            mOpenFlags = openFlags;
            mCursorFactory = cursorFactory;
            mErrorHandler = errorHandler;
        }

        public int getOpenFlags() { return mOpenFlags; }
        public CursorFactory getCursorFactory() { return mCursorFactory; }
        public DatabaseErrorHandler getErrorHandler() { return mErrorHandler; }

        public static final class Builder {
            private int mOpenFlags;
            private CursorFactory mCursorFactory;
            private DatabaseErrorHandler mErrorHandler;

            public Builder() {}
            public Builder(OpenParams params) {
                if (params != null) {
                    mOpenFlags = params.mOpenFlags;
                    mCursorFactory = params.mCursorFactory;
                    mErrorHandler = params.mErrorHandler;
                }
            }
            public Builder setOpenFlags(int openFlags) { mOpenFlags = openFlags; return this; }
            public Builder addOpenFlags(int openFlags) { mOpenFlags |= openFlags; return this; }
            public Builder removeOpenFlags(int openFlags) { mOpenFlags &= ~openFlags; return this; }
            public Builder setCursorFactory(CursorFactory cursorFactory) { mCursorFactory = cursorFactory; return this; }
            public Builder setErrorHandler(DatabaseErrorHandler errorHandler) { mErrorHandler = errorHandler; return this; }
            public Builder setJournalMode(String journalMode) { return this; }
            public Builder setSynchronousMode(String syncMode) { return this; }
            public Builder setLookasideConfig(int slotSize, int slotCount) { return this; }
            public Builder setIdleConnectionTimeout(long idleConnectionTimeoutMs) { return this; }
            public OpenParams build() { return new OpenParams(mOpenFlags, mCursorFactory, mErrorHandler); }
        }
    }

    private static final class ColumnDef {
        final String name;
        final String type;
        final int notNull;
        final String dfltValue;
        int pk;

        ColumnDef(String name, String type, int notNull, String dfltValue, int pk) {
            this.name = name;
            this.type = type != null ? type : "";
            this.notNull = notNull;
            this.dfltValue = dfltValue;
            this.pk = pk;
        }
    }

    private static final int PERSIST_MAGIC = 0x41465753; // "AFWS"
    private static final int PERSIST_VERSION = 2;
    private static final int MAX_PERSIST_TABLES = 2048;
    private static final int MAX_PERSIST_COLS = 1024;
    private static final int MAX_PERSIST_ROWS = 1000000;
    private static final int MAX_PERSIST_STR_BYTES = 16 * 1024 * 1024;

    private static final Map<String, SQLiteDatabase> sOpenDbs = new LinkedHashMap<>();

    private final File mFile;
    private Map<String, List<Map<String, Object>>> mTables = new LinkedHashMap<>();
    private Map<String, List<ColumnDef>> mSchemas = new LinkedHashMap<>();
    private Map<String, String> mTablePrimaryKey = new LinkedHashMap<>();
    private Map<String, String> mOriginalTableName = new LinkedHashMap<>();
    private int mVersion = 0;

    // Transaction state (thread-owned with rollback snapshot)
    private int mTxDepth = 0;
    private Thread mTxOwner = null;
    private boolean mTxSuccess = false;
    private Map<String, List<Map<String, Object>>> mTxSnapshotTables = null;
    private int mTxSnapshotVersion = 0;

    private boolean mWalEnabled = false;
    private String mJournalMode = "delete";
    private boolean mForeignKeys = false;
    private boolean mOpen = true;
    private long mLastInsertRowId = 0L;
    private int mLastChanges = 0;

    public SQLiteDatabase(File file) {
        mFile = file;
        loadFromDisk();
    }

    public static SQLiteDatabase openDatabase(String path, CursorFactory factory, int flags) {
        return openDatabase(path, factory, flags, null);
    }

    public static SQLiteDatabase openDatabase(File path, OpenParams openParams) {
        int flags = openParams != null ? openParams.getOpenFlags() : CREATE_IF_NECESSARY;
        CursorFactory cf = openParams != null ? openParams.getCursorFactory() : null;
        DatabaseErrorHandler eh = openParams != null ? openParams.getErrorHandler() : null;
        return openDatabase(path != null ? path.getPath() : ":memory:", cf, flags, eh);
    }

    public static SQLiteDatabase openDatabase(String path, CursorFactory factory, int flags,
                                              DatabaseErrorHandler errorHandler) {
        if (path == null || ":memory:".equals(path)) {
            SQLiteDatabase mem = new SQLiteDatabase(null);
            if ((flags & ENABLE_WRITE_AHEAD_LOGGING) != 0) mem.enableWriteAheadLogging();
            return mem;
        }
        File f = new File(path);
        String key = f.getAbsolutePath();
        synchronized (sOpenDbs) {
            SQLiteDatabase existing = sOpenDbs.get(key);
            if (existing != null && existing.isOpen()) return existing;
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            SQLiteDatabase db = new SQLiteDatabase(f);
            if ((flags & ENABLE_WRITE_AHEAD_LOGGING) != 0) db.enableWriteAheadLogging();
            sOpenDbs.put(key, db);
            return db;
        }
    }

    public static SQLiteDatabase openOrCreateDatabase(File file, CursorFactory factory) {
        return openDatabase(file != null ? file.getPath() : ":memory:", factory, CREATE_IF_NECESSARY);
    }

    public static SQLiteDatabase openOrCreateDatabase(String path, CursorFactory factory) {
        return openDatabase(path, factory, CREATE_IF_NECESSARY);
    }

    public static SQLiteDatabase openOrCreateDatabase(String path, CursorFactory factory,
                                                      DatabaseErrorHandler errorHandler) {
        return openDatabase(path, factory, CREATE_IF_NECESSARY, errorHandler);
    }

    public static SQLiteDatabase create(CursorFactory factory) {
        return new SQLiteDatabase(null);
    }

    public static SQLiteDatabase createInMemory(OpenParams openParams) {
        return openDatabase((File) null, openParams);
    }

    public static boolean deleteDatabase(File file) {
        if (file == null) return false;
        synchronized (sOpenDbs) {
            sOpenDbs.remove(file.getAbsolutePath());
        }
        boolean deleted = file.delete();
        new File(file.getPath() + "-wal").delete();
        new File(file.getPath() + "-shm").delete();
        new File(file.getPath() + "-journal").delete();
        return deleted;
    }

    public static int releaseMemory() { return 0; }

    @Override
    protected void onAllReferencesReleased() {
        close();
    }

    public synchronized int getVersion() { return mVersion; }
    public synchronized void setVersion(int v) { mVersion = v; if (mTxDepth == 0) saveToDisk(); }
    public synchronized boolean needUpgrade(int newVersion) { return newVersion > mVersion; }
    public String getPath() { return mFile != null ? mFile.getAbsolutePath() : ":memory:"; }
    public synchronized boolean isOpen() { return mOpen; }
    public boolean isReadOnly() { return false; }
    public boolean isDatabaseIntegrityOk() { return true; }
    public synchronized boolean isDbLockedByCurrentThread() {
        return mTxDepth > 0 && mTxOwner == Thread.currentThread();
    }
    public synchronized boolean isDbLockedByOtherThreads() {
        return mTxDepth > 0 && mTxOwner != null && mTxOwner != Thread.currentThread();
    }
    public void setLockingEnabled(boolean lockingEnabled) {}

    @Override
    public void close() {
        boolean shouldRemove = false;
        synchronized (this) {
            if (mOpen) {
                saveToDisk();
                mOpen = false;
                shouldRemove = (mFile != null);
            }
        }
        if (shouldRemove) {
            synchronized (sOpenDbs) {
                if (sOpenDbs.get(mFile.getAbsolutePath()) == this) {
                    sOpenDbs.remove(mFile.getAbsolutePath());
                }
            }
        }
    }

    private void startTxLocked() {
        if (mTxDepth == 0) {
            mTxOwner = Thread.currentThread();
            mTxSuccess = false;
            mTxSnapshotTables = deepCopyTables(mTables);
            mTxSnapshotVersion = mVersion;
        }
        mTxDepth++;
    }

    public synchronized void beginTransaction() { startTxLocked(); }
    public synchronized void beginTransactionNonExclusive() { startTxLocked(); }
    public synchronized void beginTransactionWithListener(SQLiteTransactionListener listener) {
        startTxLocked();
        if (listener != null) listener.onBegin();
    }
    public synchronized void beginTransactionWithListenerNonExclusive(SQLiteTransactionListener listener) {
        beginTransactionWithListener(listener);
    }
    public synchronized void setTransactionSuccessful() {
        if (mTxDepth > 0) mTxSuccess = true;
    }
    public synchronized void endTransaction() {
        if (mTxDepth <= 0) return;
        mTxDepth--;
        if (mTxDepth == 0) {
            if (!mTxSuccess && mTxSnapshotTables != null) {
                mTables = mTxSnapshotTables;
                mVersion = mTxSnapshotVersion;
            } else {
                saveToDisk();
            }
            mTxSnapshotTables = null;
            mTxOwner = null;
            mTxSuccess = false;
        }
    }
    public synchronized boolean inTransaction() { return mTxDepth > 0; }
    public boolean yieldIfContended() { return false; }
    public boolean yieldIfContendedSafely() { return false; }
    public boolean yieldIfContendedSafely(long sleepAfterYieldDelay) { return false; }

    public synchronized boolean enableWriteAheadLogging() {
        mWalEnabled = true;
        mJournalMode = "wal";
        return true;
    }
    public synchronized void disableWriteAheadLogging() {
        mWalEnabled = false;
        mJournalMode = "delete";
    }
    public synchronized boolean isWriteAheadLoggingEnabled() { return mWalEnabled; }
    public synchronized void setForeignKeyConstraintsEnabled(boolean enable) { mForeignKeys = enable; }
    public void setLocale(Locale locale) {}
    public void setMaxSqlCacheSize(int cacheSize) {}
    public long getMaximumSize() { return 1024L * 1024L * 1024L; }
    public long setMaximumSize(long numBytes) { return numBytes; }
    public long getPageSize() { return 4096L; }
    public void setPageSize(long numBytes) {}
    public List<Pair<String, String>> getAttachedDbs() {
        return Collections.singletonList(new Pair<>("main", getPath()));
    }

    public synchronized void execSQL(String sql) {
        execSQL(sql, null);
    }

    public synchronized void execSQL(String sql, Object[] bindArgs) {
        if (sql == null) return;
        String s = stripLeadingComments(sql).trim();
        if (s.endsWith(";")) s = s.substring(0, s.length() - 1).trim();
        if (s.isEmpty()) return;
        String up = s.toUpperCase(Locale.ROOT);

        if (up.startsWith("PRAGMA ")) {
            handlePragma(s.substring(7).trim());
            return;
        }
        if (up.startsWith("BEGIN") || up.startsWith("COMMIT") || up.startsWith("END") || up.startsWith("ROLLBACK")
                || up.startsWith("SAVEPOINT") || up.startsWith("RELEASE")) {
            return;
        }
        if (up.startsWith("CREATE TABLE") || up.startsWith("CREATE TEMP TABLE") || up.startsWith("CREATE TEMPORARY TABLE")) {
            handleCreateTable(s);
            if (mTxDepth == 0) saveToDisk();
            return;
        }
        if (up.startsWith("ALTER TABLE")) {
            handleAlterTable(s);
            if (mTxDepth == 0) saveToDisk();
            return;
        }
        if (up.startsWith("DROP TABLE")) {
            String[] toks = s.split("\\s+");
            if (toks.length > 0) {
                String tn = unquoteIdent(toks[toks.length - 1]);
                String key = tn.toLowerCase(Locale.ROOT);
                mTables.remove(key);
                mSchemas.remove(key);
                mTablePrimaryKey.remove(key);
                mOriginalTableName.remove(key);
            }
            if (mTxDepth == 0) saveToDisk();
            return;
        }
        if (up.startsWith("CREATE INDEX") || up.startsWith("CREATE UNIQUE INDEX")
                || up.startsWith("DROP INDEX") || up.startsWith("CREATE TRIGGER")
                || up.startsWith("DROP TRIGGER") || up.startsWith("CREATE VIEW")
                || up.startsWith("DROP VIEW") || up.startsWith("VACUUM") || up.startsWith("ANALYZE")) {
            return;
        }
        if (up.startsWith("INSERT") || up.startsWith("REPLACE")) {
            executeInsertSql(s, bindArgs);
            return;
        }
        if (up.startsWith("UPDATE")) {
            executeUpdateSql(s, bindArgs);
            return;
        }
        if (up.startsWith("DELETE")) {
            executeDeleteSql(s, bindArgs);
        }
    }

    public synchronized void execPerConnectionSQL(String sql, Object[] bindArgs) {
        execSQL(sql, bindArgs);
    }

    public synchronized long insert(String table, String nullColumnHack, ContentValues values) {
        return insertWithOnConflict(table, nullColumnHack, values, CONFLICT_NONE);
    }

    public synchronized long insertOrThrow(String table, String nullColumnHack, ContentValues values) {
        return insertWithOnConflict(table, nullColumnHack, values, CONFLICT_NONE);
    }

    public synchronized long replace(String table, String nullColumnHack, ContentValues initialValues) {
        return insertWithOnConflict(table, nullColumnHack, initialValues, CONFLICT_REPLACE);
    }

    public synchronized long replaceOrThrow(String table, String nullColumnHack, ContentValues initialValues) {
        return insertWithOnConflict(table, nullColumnHack, initialValues, CONFLICT_REPLACE);
    }

    public synchronized long insertWithOnConflict(String table, String nullColumnHack,
                                                  ContentValues initialValues, int conflictAlgorithm) {
        if (table == null) return -1L;
        String orig = unquoteIdent(table);
        String key = orig.toLowerCase(Locale.ROOT);
        mOriginalTableName.putIfAbsent(key, orig);
        List<Map<String, Object>> rows = mTables.computeIfAbsent(key, k -> new ArrayList<>());
        List<ColumnDef> schema = mSchemas.computeIfAbsent(key, k -> new ArrayList<>());

        Map<String, Object> row = new LinkedHashMap<>();
        long id = rows.size() + 1L;
        if (initialValues != null) {
            for (String col : initialValues.keySet()) {
                Object val = initialValues.get(col);
                String normCol = findCanonicalColumn(schema, col);
                if (normCol == null) {
                    schema.add(new ColumnDef(col, inferType(val), 0, null, 0));
                    normCol = col;
                }
                row.put(normCol, val);
            }
        }
        String pk = mTablePrimaryKey.get(key);
        if (pk != null) {
            Object pkVal = row.get(pk);
            if (pkVal == null) {
                pkVal = nextRowId(rows, pk);
                row.put(pk, pkVal);
            }
            if (pkVal instanceof Number) id = ((Number) pkVal).longValue();
            int existingIdx = findRowByKey(rows, pk, pkVal);
            if (existingIdx >= 0) {
                if (conflictAlgorithm == CONFLICT_IGNORE) {
                    mLastChanges = 0;
                    return -1L;
                }
                if (conflictAlgorithm == CONFLICT_REPLACE) {
                    rows.set(existingIdx, row);
                    mLastInsertRowId = id;
                    mLastChanges = 1;
                    if (mTxDepth == 0) saveToDisk();
                    return id;
                }
            }
        } else if (!row.containsKey("_id") && !row.containsKey("id")) {
            row.put("_id", id);
        } else if (row.get("_id") instanceof Number) {
            id = ((Number) row.get("_id")).longValue();
        } else if (row.get("id") instanceof Number) {
            id = ((Number) row.get("id")).longValue();
        }

        rows.add(row);
        mLastInsertRowId = id;
        mLastChanges = 1;
        if (mTxDepth == 0) saveToDisk();
        return id;
    }

    public synchronized int update(String table, ContentValues values, String whereClause, String[] whereArgs) {
        return updateWithOnConflict(table, values, whereClause, whereArgs, CONFLICT_NONE);
    }

    public synchronized int updateWithOnConflict(String table, ContentValues values,
                                                 String whereClause, String[] whereArgs, int conflictAlgorithm) {
        if (table == null || values == null) return 0;
        String key = unquoteIdent(table).toLowerCase(Locale.ROOT);
        List<Map<String, Object>> rows = mTables.get(key);
        if (rows == null || rows.isEmpty()) {
            mLastChanges = 0;
            return 0;
        }
        List<ColumnDef> schema = mSchemas.computeIfAbsent(key, k -> new ArrayList<>());
        Object[] args = whereArgs != null ? whereArgs : new Object[0];
        int updated = 0;
        for (Map<String, Object> row : rows) {
            if (matchesWhere(row, whereClause, args, 0)) {
                for (String col : values.keySet()) {
                    Object val = values.get(col);
                    String norm = findCanonicalColumn(schema, col);
                    if (norm == null) {
                        schema.add(new ColumnDef(col, inferType(val), 0, null, 0));
                        norm = col;
                    }
                    row.put(norm, val);
                }
                updated++;
            }
        }
        mLastChanges = updated;
        if (updated > 0 && mTxDepth == 0) saveToDisk();
        return updated;
    }

    public synchronized int delete(String table, String whereClause, String[] whereArgs) {
        if (table == null) return 0;
        String key = unquoteIdent(table).toLowerCase(Locale.ROOT);
        List<Map<String, Object>> rows = mTables.get(key);
        if (rows == null || rows.isEmpty()) {
            mLastChanges = 0;
            return 0;
        }
        if (whereClause == null || whereClause.trim().isEmpty()) {
            int n = rows.size();
            rows.clear();
            mLastChanges = n;
            if (n > 0 && mTxDepth == 0) saveToDisk();
            return n;
        }
        Object[] args = whereArgs != null ? whereArgs : new Object[0];
        int removed = 0;
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (matchesWhere(rows.get(i), whereClause, args, 0)) {
                rows.remove(i);
                removed++;
            }
        }
        mLastChanges = removed;
        if (removed > 0 && mTxDepth == 0) saveToDisk();
        return removed;
    }

    public synchronized Cursor query(String table, String[] columns, String selection, String[] selectionArgs,
                                     String groupBy, String having, String orderBy) {
        return query(false, table, columns, selection, selectionArgs, groupBy, having, orderBy, null, null);
    }

    public synchronized Cursor query(String table, String[] columns, String selection, String[] selectionArgs,
                                     String groupBy, String having, String orderBy, String limit) {
        return query(false, table, columns, selection, selectionArgs, groupBy, having, orderBy, limit, null);
    }

    public synchronized Cursor query(boolean distinct, String table, String[] columns, String selection,
                                     String[] selectionArgs, String groupBy, String having,
                                     String orderBy, String limit) {
        return query(distinct, table, columns, selection, selectionArgs, groupBy, having, orderBy, limit, null);
    }

    public synchronized Cursor query(boolean distinct, String table, String[] columns, String selection,
                                     String[] selectionArgs, String groupBy, String having,
                                     String orderBy, String limit, CancellationSignal cancellationSignal) {
        if (table == null) return new MatrixCursor(new String[0]);
        String key = unquoteIdent(table).toLowerCase(Locale.ROOT);
        List<Map<String, Object>> rows = mTables.get(key);
        List<ColumnDef> schema = mSchemas.get(key);
        String[] cols;
        if (columns != null && columns.length > 0) {
            cols = columns;
        } else if (schema != null && !schema.isEmpty()) {
            cols = schemaNames(schema);
        } else if (rows != null && !rows.isEmpty()) {
            cols = rows.get(0).keySet().toArray(new String[0]);
        } else {
            cols = new String[0];
        }

        Object[] args = selectionArgs != null ? selectionArgs : new Object[0];
        int whereArgCount = countPlaceholders(selection);
        List<Map<String, Object>> matched = new ArrayList<>();
        if (rows != null) {
            for (Map<String, Object> r : rows) {
                if (matchesWhere(r, selection, args, 0)) matched.add(r);
            }
        }
        applyOrderBy(matched, orderBy);
        matched = applyLimit(matched, limit, args, whereArgCount);

        MatrixCursor c = new MatrixCursor(cols);
        for (Map<String, Object> r : matched) {
            Object[] vals = new Object[cols.length];
            for (int i = 0; i < cols.length; i++) vals[i] = getRowValue(r, cols[i]);
            c.addRow(vals);
        }
        return c;
    }

    public synchronized Cursor queryWithFactory(CursorFactory cursorFactory, boolean distinct, String table,
                                                String[] columns, String selection, String[] selectionArgs,
                                                String groupBy, String having, String orderBy, String limit) {
        return query(distinct, table, columns, selection, selectionArgs, groupBy, having, orderBy, limit, null);
    }

    public synchronized Cursor queryWithFactory(CursorFactory cursorFactory, boolean distinct, String table,
                                                String[] columns, String selection, String[] selectionArgs,
                                                String groupBy, String having, String orderBy, String limit,
                                                CancellationSignal cancellationSignal) {
        return query(distinct, table, columns, selection, selectionArgs, groupBy, having, orderBy, limit, cancellationSignal);
    }

    public synchronized Cursor rawQuery(String sql, String[] selectionArgs) {
        return rawQueryInternal(sql, selectionArgs != null ? (Object[]) selectionArgs : new Object[0]);
    }

    public synchronized Cursor rawQuery(String sql, String[] selectionArgs, CancellationSignal cancellationSignal) {
        return rawQuery(sql, selectionArgs);
    }

    public synchronized Cursor rawQueryWithFactory(CursorFactory cursorFactory, String sql,
                                                   String[] selectionArgs, String editTable) {
        return rawQuery(sql, selectionArgs);
    }

    public synchronized Cursor rawQueryWithFactory(CursorFactory cursorFactory, String sql,
                                                   String[] selectionArgs, String editTable,
                                                   CancellationSignal cancellationSignal) {
        return rawQuery(sql, selectionArgs);
    }

    public SQLiteStatement compileStatement(String sql) {
        return new SQLiteStatement(this, sql);
    }

    /* ---- Package-internal helpers used by SQLiteStatement ---- */

    synchronized long executeInsertSql(String sql, Object[] bindArgs) {
        String s = stripLeadingComments(sql).trim();
        if (s.endsWith(";")) s = s.substring(0, s.length() - 1).trim();
        String up = s.toUpperCase(Locale.ROOT);
        int conflict = CONFLICT_NONE;
        if (up.startsWith("REPLACE") || up.contains("OR REPLACE")) conflict = CONFLICT_REPLACE;
        else if (up.contains("OR IGNORE")) conflict = CONFLICT_IGNORE;

        int intoIdx = indexOfKeyword(up, "INTO", 0);
        if (intoIdx < 0) return -1L;
        int afterInto = intoIdx + 4;
        while (afterInto < s.length() && Character.isWhitespace(s.charAt(afterInto))) afterInto++;

        int valIdx = indexOfKeyword(up, "VALUES", afterInto);
        if (valIdx < 0) return -1L;

        String targetPart = s.substring(afterInto, valIdx).trim();
        String tableName;
        List<String> cols = new ArrayList<>();
        int lp = targetPart.indexOf('(');
        if (lp > 0) {
            tableName = unquoteIdent(targetPart.substring(0, lp).trim());
            int rp = targetPart.lastIndexOf(')');
            if (rp > lp) {
                for (String c : splitTopLevel(targetPart.substring(lp + 1, rp))) {
                    String cn = unquoteIdent(c.trim());
                    if (!cn.isEmpty()) cols.add(cn);
                }
            }
        } else {
            tableName = unquoteIdent(targetPart);
            List<ColumnDef> schema = mSchemas.get(tableName.toLowerCase(Locale.ROOT));
            if (schema != null) for (ColumnDef cd : schema) cols.add(cd.name);
        }

        String valuesPart = s.substring(valIdx + 6).trim();
        int vlp = valuesPart.indexOf('(');
        int vrp = valuesPart.lastIndexOf(')');
        if (vlp < 0 || vrp <= vlp) return -1L;

        List<String> valTokens = splitTopLevel(valuesPart.substring(vlp + 1, vrp));
        ContentValues cv = new ContentValues();
        int[] argPos = new int[]{0};
        for (int i = 0; i < valTokens.size(); i++) {
            String colName = (i < cols.size()) ? cols.get(i) : ("col" + i);
            Object v = resolveOperand(valTokens.get(i).trim(), bindArgs, argPos);
            putContentValue(cv, colName, v);
        }
        return insertWithOnConflict(tableName, null, cv, conflict);
    }

    synchronized int executeUpdateSql(String sql, Object[] bindArgs) {
        String s = stripLeadingComments(sql).trim();
        if (s.endsWith(";")) s = s.substring(0, s.length() - 1).trim();
        String up = s.toUpperCase(Locale.ROOT);
        int setIdx = indexOfKeyword(up, "SET", 6);
        if (setIdx < 0) return 0;

        // Strip optional "OR ABORT|REPLACE|IGNORE|ROLLBACK|FAIL" generated by Room @Update
        String target = s.substring(6, setIdx).trim();
        target = target.replaceFirst("(?i)^OR\\s+(ABORT|REPLACE|IGNORE|ROLLBACK|FAIL)\\s+", "").trim();
        String tableName = unquoteIdent(target);

        int whereIdx = indexOfKeyword(up, "WHERE", setIdx + 3);
        String setPart = (whereIdx >= 0 ? s.substring(setIdx + 3, whereIdx) : s.substring(setIdx + 3)).trim();
        String wherePart = (whereIdx >= 0 ? s.substring(whereIdx + 5).trim() : null);

        ContentValues cv = new ContentValues();
        int[] argPos = new int[]{0};
        for (String assign : splitTopLevel(setPart)) {
            int eq = findTopLevelOp(assign, "=");
            if (eq <= 0) continue;
            String col = unquoteIdent(assign.substring(0, eq).trim());
            String expr = assign.substring(eq + 1).trim();
            Object v = resolveOperand(expr, bindArgs, argPos);
            putContentValue(cv, col, v);
        }

        String key = tableName.toLowerCase(Locale.ROOT);
        List<Map<String, Object>> rows = mTables.get(key);
        if (rows == null || rows.isEmpty()) {
            mLastChanges = 0;
            return 0;
        }
        List<ColumnDef> schema = mSchemas.computeIfAbsent(key, k -> new ArrayList<>());
        Object[] args = bindArgs != null ? bindArgs : new Object[0];
        int updated = 0;
        for (Map<String, Object> row : rows) {
            if (matchesWhere(row, wherePart, args, argPos[0])) {
                for (String col : cv.keySet()) {
                    Object val = cv.get(col);
                    String norm = findCanonicalColumn(schema, col);
                    if (norm == null) {
                        schema.add(new ColumnDef(col, inferType(val), 0, null, 0));
                        norm = col;
                    }
                    row.put(norm, val);
                }
                updated++;
            }
        }
        mLastChanges = updated;
        if (updated > 0 && mTxDepth == 0) saveToDisk();
        return updated;
    }

    synchronized int executeDeleteSql(String sql, Object[] bindArgs) {
        String s = stripLeadingComments(sql).trim();
        if (s.endsWith(";")) s = s.substring(0, s.length() - 1).trim();
        String up = s.toUpperCase(Locale.ROOT);
        int fromIdx = indexOfKeyword(up, "FROM", 6);
        if (fromIdx < 0) return 0;
        int whereIdx = indexOfKeyword(up, "WHERE", fromIdx + 4);
        String tableName = unquoteIdent((whereIdx >= 0 ? s.substring(fromIdx + 4, whereIdx) : s.substring(fromIdx + 4)).trim());
        String wherePart = whereIdx >= 0 ? s.substring(whereIdx + 5).trim() : null;

        String key = tableName.toLowerCase(Locale.ROOT);
        List<Map<String, Object>> rows = mTables.get(key);
        if (rows == null || rows.isEmpty()) {
            mLastChanges = 0;
            return 0;
        }
        if (wherePart == null || wherePart.isEmpty()) {
            int n = rows.size();
            rows.clear();
            mLastChanges = n;
            if (n > 0 && mTxDepth == 0) saveToDisk();
            return n;
        }
        Object[] args = bindArgs != null ? bindArgs : new Object[0];
        int removed = 0;
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (matchesWhere(rows.get(i), wherePart, args, 0)) {
                rows.remove(i);
                removed++;
            }
        }
        mLastChanges = removed;
        if (removed > 0 && mTxDepth == 0) saveToDisk();
        return removed;
    }

    synchronized Cursor rawQueryInternal(String sql, Object[] bindArgs) {
        if (sql == null) return new MatrixCursor(new String[]{"value"});
        String s = stripLeadingComments(sql).trim();
        if (s.endsWith(";")) s = s.substring(0, s.length() - 1).trim();
        String up = s.toUpperCase(Locale.ROOT);

        if (up.startsWith("PRAGMA ")) {
            return handlePragma(s.substring(7).trim());
        }
        if (!up.startsWith("SELECT")) {
            execSQL(s, bindArgs);
            return new MatrixCursor(new String[]{"result"});
        }

        // Scalar queries without FROM
        int fromIdx = indexOfKeyword(up, "FROM", 6);
        if (fromIdx < 0) {
            if (up.contains("SQLITE_VERSION")) {
                MatrixCursor c = new MatrixCursor(new String[]{"sqlite_version()"});
                c.addRow(new Object[]{"3.42.0"});
                return c;
            }
            if (up.contains("LAST_INSERT_ROWID")) {
                MatrixCursor c = new MatrixCursor(new String[]{"last_insert_rowid()"});
                c.addRow(new Object[]{mLastInsertRowId});
                return c;
            }
            if (up.contains("CHANGES(")) {
                MatrixCursor c = new MatrixCursor(new String[]{"changes()"});
                c.addRow(new Object[]{mLastChanges});
                return c;
            }
            String expr = s.substring(6).trim();
            MatrixCursor c = new MatrixCursor(new String[]{expr.isEmpty() ? "col0" : expr});
            c.addRow(new Object[]{parseSqlLiteral(expr)});
            return c;
        }

        String selectPart = s.substring(6, fromIdx).trim();
        if (selectPart.toUpperCase(Locale.ROOT).startsWith("DISTINCT ")) {
            selectPart = selectPart.substring(9).trim();
        }
        String rest = s.substring(fromIdx + 4).trim();
        String restUp = rest.toUpperCase(Locale.ROOT);

        int whereIdx = indexOfKeyword(restUp, "WHERE", 0);
        int groupIdx = indexOfKeyword(restUp, "GROUP", 0);
        int orderIdx = indexOfKeyword(restUp, "ORDER", 0);
        int limitIdx = indexOfKeyword(restUp, "LIMIT", 0);

        int tableEnd = rest.length();
        if (whereIdx >= 0 && whereIdx < tableEnd) tableEnd = whereIdx;
        if (groupIdx >= 0 && groupIdx < tableEnd) tableEnd = groupIdx;
        if (orderIdx >= 0 && orderIdx < tableEnd) tableEnd = orderIdx;
        if (limitIdx >= 0 && limitIdx < tableEnd) tableEnd = limitIdx;

        String tableClause = rest.substring(0, tableEnd).trim();
        String tableName = unquoteIdent(tableClause.split("[\\s,(]+")[0]);
        String tableKey = tableName.toLowerCase(Locale.ROOT);

        String whereClause = null;
        if (whereIdx >= 0) {
            int we = rest.length();
            if (groupIdx > whereIdx && groupIdx < we) we = groupIdx;
            if (orderIdx > whereIdx && orderIdx < we) we = orderIdx;
            if (limitIdx > whereIdx && limitIdx < we) we = limitIdx;
            whereClause = rest.substring(whereIdx + 5, we).trim();
        }

        String orderBy = null;
        if (orderIdx >= 0) {
            int oe = rest.length();
            if (limitIdx > orderIdx && limitIdx < oe) oe = limitIdx;
            String ob = rest.substring(orderIdx + 5, oe).trim();
            if (ob.toUpperCase(Locale.ROOT).startsWith("BY ")) ob = ob.substring(3).trim();
            orderBy = ob;
        }

        String limitClause = null;
        if (limitIdx >= 0) {
            limitClause = rest.substring(limitIdx + 5).trim();
        }

        List<Map<String, Object>> sourceRows;
        List<ColumnDef> schema;
        if ("sqlite_master".equals(tableKey) || "sqlite_schema".equals(tableKey)) {
            sourceRows = buildSqliteMasterRows();
            schema = buildSqliteMasterSchema();
        } else {
            sourceRows = mTables.get(tableKey);
            schema = mSchemas.get(tableKey);
        }

        Object[] args = bindArgs != null ? bindArgs : new Object[0];
        int whereArgCount = countPlaceholders(whereClause);
        List<Map<String, Object>> matched = new ArrayList<>();
        if (sourceRows != null) {
            for (Map<String, Object> r : sourceRows) {
                if (matchesWhere(r, whereClause, args, 0)) matched.add(r);
            }
        }

        String selUp = selectPart.toUpperCase(Locale.ROOT);
        if (selUp.startsWith("COUNT(")) {
            MatrixCursor mc = new MatrixCursor(new String[]{extractAliasOrExpr(selectPart)});
            mc.addRow(new Object[]{(long) matched.size()});
            return mc;
        }

        applyOrderBy(matched, orderBy);
        matched = applyLimit(matched, limitClause, args, whereArgCount);

        List<String> projExprs = splitTopLevel(selectPart);
        List<String> outCols = new ArrayList<>();
        List<String> srcCols = new ArrayList<>();
        for (String pe : projExprs) {
            String trimmed = pe.trim();
            if ("*".equals(trimmed) || trimmed.endsWith(".*")) {
                if (schema != null && !schema.isEmpty()) {
                    for (ColumnDef sc : schema) { outCols.add(sc.name); srcCols.add(sc.name); }
                } else if (!matched.isEmpty()) {
                    for (String sc : matched.get(0).keySet()) { outCols.add(sc); srcCols.add(sc); }
                }
            } else {
                outCols.add(extractAliasOrExpr(trimmed));
                srcCols.add(extractColumnName(trimmed));
            }
        }
        if (outCols.isEmpty()) outCols.add("col0");

        MatrixCursor mc = new MatrixCursor(outCols.toArray(new String[0]));
        for (Map<String, Object> r : matched) {
            Object[] vals = new Object[outCols.size()];
            for (int i = 0; i < outCols.size(); i++) {
                String src = i < srcCols.size() ? srcCols.get(i) : outCols.get(i);
                if ("1".equals(src)) vals[i] = 1L;
                else if ("0".equals(src)) vals[i] = 0L;
                else vals[i] = getRowValue(r, src);
            }
            mc.addRow(vals);
        }
        return mc;
    }

    private List<Map<String, Object>> buildSqliteMasterRows() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (String tk : mOriginalTableName.keySet()) {
            String orig = mOriginalTableName.get(tk);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("type", "table");
            row.put("name", orig);
            row.put("tbl_name", orig);
            row.put("rootpage", 2L);
            row.put("sql", "CREATE TABLE " + orig + " ()");
            list.add(row);
        }
        return list;
    }

    private static List<ColumnDef> buildSqliteMasterSchema() {
        List<ColumnDef> defs = new ArrayList<>();
        defs.add(new ColumnDef("type", "TEXT", 0, null, 0));
        defs.add(new ColumnDef("name", "TEXT", 0, null, 0));
        defs.add(new ColumnDef("tbl_name", "TEXT", 0, null, 0));
        defs.add(new ColumnDef("rootpage", "INTEGER", 0, null, 0));
        defs.add(new ColumnDef("sql", "TEXT", 0, null, 0));
        return defs;
    }

    /* ---- PRAGMA & DDL helpers ---- */

    private Cursor handlePragma(String body) {
        String b = body.trim();
        int eq = b.indexOf('=');
        int lp = b.indexOf('(');
        String name;
        String arg = null;
        if (eq > 0 && (lp < 0 || eq < lp)) {
            name = b.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            arg = unquoteIdent(b.substring(eq + 1).trim());
        } else if (lp > 0 && b.endsWith(")")) {
            name = b.substring(0, lp).trim().toLowerCase(Locale.ROOT);
            arg = unquoteIdent(b.substring(lp + 1, b.length() - 1).trim());
        } else {
            name = b.toLowerCase(Locale.ROOT);
        }

        if ("user_version".equals(name)) {
            if (arg != null && !arg.isEmpty()) {
                try { mVersion = Integer.parseInt(arg); if (mTxDepth == 0) saveToDisk(); } catch (NumberFormatException ignored) {}
            }
            MatrixCursor c = new MatrixCursor(new String[]{"user_version"});
            c.addRow(new Object[]{(long) mVersion});
            return c;
        }
        if ("journal_mode".equals(name)) {
            if (arg != null && !arg.isEmpty()) {
                mJournalMode = arg.toLowerCase(Locale.ROOT);
                mWalEnabled = "wal".equals(mJournalMode);
            }
            MatrixCursor c = new MatrixCursor(new String[]{"journal_mode"});
            c.addRow(new Object[]{mJournalMode});
            return c;
        }
        if ("foreign_keys".equals(name)) {
            if (arg != null && !arg.isEmpty()) {
                mForeignKeys = "1".equals(arg) || "on".equalsIgnoreCase(arg) || "true".equalsIgnoreCase(arg);
            }
            MatrixCursor c = new MatrixCursor(new String[]{"foreign_keys"});
            c.addRow(new Object[]{mForeignKeys ? 1L : 0L});
            return c;
        }
        if ("table_info".equals(name) || "table_xinfo".equals(name)) {
            MatrixCursor c = new MatrixCursor(new String[]{"cid", "name", "type", "notnull", "dflt_value", "pk"});
            if (arg != null) {
                List<ColumnDef> cols = mSchemas.get(arg.toLowerCase(Locale.ROOT));
                if (cols != null) {
                    for (int i = 0; i < cols.size(); i++) {
                        ColumnDef cd = cols.get(i);
                        c.addRow(new Object[]{i, cd.name, cd.type, cd.notNull, cd.dfltValue, cd.pk});
                    }
                }
            }
            return c;
        }
        if ("quick_check".equals(name) || "integrity_check".equals(name)) {
            MatrixCursor c = new MatrixCursor(new String[]{name});
            c.addRow(new Object[]{"ok"});
            return c;
        }
        if ("page_size".equals(name)) {
            MatrixCursor c = new MatrixCursor(new String[]{"page_size"});
            c.addRow(new Object[]{4096L});
            return c;
        }
        if ("synchronous".equals(name)) {
            MatrixCursor c = new MatrixCursor(new String[]{"synchronous"});
            c.addRow(new Object[]{1L});
            return c;
        }
        MatrixCursor c = new MatrixCursor(new String[]{name.isEmpty() ? "pragma" : name});
        c.addRow(new Object[]{0L});
        return c;
    }

    private void handleCreateTable(String sql) {
        String[] toks = sql.split("[\\s(]+");
        String tableName = null;
        for (int i = 2; i < toks.length; i++) {
            String t = toks[i];
            if (t.equalsIgnoreCase("TEMP") || t.equalsIgnoreCase("TEMPORARY")
                    || t.equalsIgnoreCase("TABLE") || t.equalsIgnoreCase("IF")
                    || t.equalsIgnoreCase("NOT") || t.equalsIgnoreCase("EXISTS")) {
                continue;
            }
            tableName = unquoteIdent(t);
            break;
        }
        if (tableName == null || tableName.isEmpty()) return;
        String key = tableName.toLowerCase(Locale.ROOT);
        mOriginalTableName.putIfAbsent(key, tableName);
        mTables.putIfAbsent(key, new ArrayList<>());

        int lp = sql.indexOf('(');
        int rp = sql.lastIndexOf(')');
        if (lp > 0 && rp > lp) {
            String body = sql.substring(lp + 1, rp);
            List<ColumnDef> cols = new ArrayList<>();
            List<String> tablePkCols = new ArrayList<>();
            for (String part : splitTopLevel(body)) {
                String p = part.trim();
                if (p.isEmpty()) continue;
                String pUp = p.toUpperCase(Locale.ROOT);
                if (pUp.startsWith("PRIMARY ")) {
                    int plp = p.indexOf('('), prp = p.indexOf(')');
                    if (plp > 0 && prp > plp) {
                        for (String pkc : p.substring(plp + 1, prp).split(",")) {
                            String pk = unquoteIdent(pkc.trim().split("\\s+")[0]);
                            if (!pk.isEmpty()) tablePkCols.add(pk);
                        }
                    }
                    continue;
                }
                if (pUp.startsWith("FOREIGN ") || pUp.startsWith("UNIQUE")
                        || pUp.startsWith("CONSTRAINT ") || pUp.startsWith("CHECK")) {
                    continue;
                }
                ColumnDef cd = parseColumnDef(p);
                if (cd != null) {
                    cols.add(cd);
                    if (cd.pk > 0) mTablePrimaryKey.put(key, cd.name);
                }
            }
            if (!tablePkCols.isEmpty()) {
                mTablePrimaryKey.put(key, tablePkCols.get(0));
                int pkOrd = 1;
                for (String pkName : tablePkCols) {
                    for (ColumnDef cd : cols) {
                        if (cd.name.equalsIgnoreCase(pkName)) {
                            cd.pk = pkOrd++;
                            break;
                        }
                    }
                }
            }
            if (!cols.isEmpty()) mSchemas.put(key, cols);
        }
    }

    private static ColumnDef parseColumnDef(String spec) {
        String[] parts = spec.trim().split("\\s+");
        if (parts.length == 0) return null;
        String col = unquoteIdent(parts[0]);
        if (col.isEmpty()) return null;
        String type = "";
        if (parts.length > 1) {
            String t = parts[1].toUpperCase(Locale.ROOT);
            if (!t.equals("NOT") && !t.equals("NULL") && !t.equals("PRIMARY")
                    && !t.equals("DEFAULT") && !t.equals("UNIQUE") && !t.equals("COLLATE")) {
                type = t.replaceAll("\\(.*\\)", "");
            }
        }
        String up = spec.toUpperCase(Locale.ROOT);
        int notNull = up.contains("NOT NULL") ? 1 : 0;
        int pk = up.contains("PRIMARY KEY") ? 1 : 0;
        String dflt = null;
        int dIdx = indexOfKeyword(up, "DEFAULT", 0);
        if (dIdx > 0) {
            String rest = spec.substring(dIdx + 7).trim();
            if (rest.startsWith("'")) {
                int end = rest.indexOf('\'', 1);
                dflt = (end > 0) ? rest.substring(0, end + 1) : rest;
            } else {
                dflt = rest.split("\\s+")[0];
            }
        }
        return new ColumnDef(col, type, notNull, dflt, pk);
    }

    private void handleAlterTable(String sql) {
        String up = sql.toUpperCase(Locale.ROOT);
        int addIdx = indexOfKeyword(up, "ADD", 11);
        if (addIdx < 0) return;
        String tableName = unquoteIdent(sql.substring(11, addIdx).trim());
        String rest = sql.substring(addIdx + 3).trim();
        if (rest.toUpperCase(Locale.ROOT).startsWith("COLUMN ")) rest = rest.substring(7).trim();
        ColumnDef cd = parseColumnDef(rest);
        if (!tableName.isEmpty() && cd != null) {
            List<ColumnDef> cols = mSchemas.computeIfAbsent(tableName.toLowerCase(Locale.ROOT), k -> new ArrayList<>());
            if (findCanonicalColumn(cols, cd.name) == null) cols.add(cd);
        }
    }

    /* ---- WHERE / ORDER BY / LIMIT evaluation (parenthesis & bind-index safe) ---- */

    private static boolean matchesWhere(Map<String, Object> row, String whereClause, Object[] args, int argOffset) {
        if (whereClause == null || whereClause.trim().isEmpty()) return true;
        int[] argIdx = new int[]{argOffset};
        return evalOrExpr(row, whereClause.trim(), args, argIdx);
    }

    private static boolean evalOrExpr(Map<String, Object> row, String expr, Object[] args, int[] argIdx) {
        List<String> orParts = splitByLogicalOp(expr, "OR");
        if (orParts.size() > 1) {
            boolean result = false;
            for (String p : orParts) {
                if (!result) {
                    if (evalAndExpr(row, p.trim(), args, argIdx)) result = true;
                } else {
                    argIdx[0] += countPlaceholders(p);
                }
            }
            return result;
        }
        return evalAndExpr(row, expr, args, argIdx);
    }

    private static boolean evalAndExpr(Map<String, Object> row, String expr, Object[] args, int[] argIdx) {
        List<String> andParts = splitByLogicalOp(expr, "AND");
        boolean result = true;
        for (String p : andParts) {
            if (result) {
                if (!evalAtom(row, p.trim(), args, argIdx)) result = false;
            } else {
                argIdx[0] += countPlaceholders(p);
            }
        }
        return result;
    }

    private static boolean evalAtom(Map<String, Object> row, String atom, Object[] args, int[] argIdx) {
        String raw = atom.trim();
        String s = stripOuterParens(raw);
        if (!s.equals(raw)) {
            return evalOrExpr(row, s, args, argIdx);
        }
        if (s.isEmpty() || "1".equals(s) || "TRUE".equalsIgnoreCase(s)) return true;
        if ("0".equals(s) || "FALSE".equalsIgnoreCase(s)) return false;

        String up = s.toUpperCase(Locale.ROOT);
        if (up.endsWith(" IS NULL")) {
            String col = extractColumnName(s.substring(0, s.length() - 8).trim());
            return getRowValue(row, col) == null;
        }
        if (up.endsWith(" IS NOT NULL")) {
            String col = extractColumnName(s.substring(0, s.length() - 12).trim());
            return getRowValue(row, col) != null;
        }

        int notInIdx = indexOfPhrase(up, "NOT", "IN", 0);
        int inIdx = (notInIdx >= 0) ? -1 : indexOfKeyword(up, "IN", 0);
        if (notInIdx > 0 || inIdx > 0) {
            boolean negate = (notInIdx > 0);
            int kwStart = negate ? notInIdx : inIdx;
            int afterIn = negate ? indexOfKeyword(up, "IN", notInIdx + 3) + 2 : (inIdx + 2);
            String col = extractColumnName(s.substring(0, kwStart).trim());
            String rhs = s.substring(afterIn).trim();
            if (rhs.startsWith("(") && rhs.endsWith(")")) {
                Object lv = getRowValue(row, col);
                boolean matched = false;
                for (String tok : splitTopLevel(rhs.substring(1, rhs.length() - 1))) {
                    Object rv = resolveOperand(tok.trim(), args, argIdx);
                    if (lv != null && rv != null && compareValues(lv, rv) == 0) matched = true;
                }
                if (lv == null) return false;
                return negate ? !matched : matched;
            }
        }

        int notLikeIdx = indexOfPhrase(up, "NOT", "LIKE", 0);
        int likeIdx = (notLikeIdx >= 0) ? -1 : indexOfKeyword(up, "LIKE", 0);
        if (notLikeIdx > 0 || likeIdx > 0) {
            boolean negate = (notLikeIdx > 0);
            int kwStart = negate ? notLikeIdx : likeIdx;
            int afterLike = negate ? indexOfKeyword(up, "LIKE", notLikeIdx + 3) + 4 : (likeIdx + 4);
            String col = extractColumnName(s.substring(0, kwStart).trim());
            Object lv = getRowValue(row, col);
            Object rv = resolveOperand(s.substring(afterLike).trim(), args, argIdx);
            if (lv == null || rv == null) return false;
            boolean ok = sqlLikeMatches(String.valueOf(lv), String.valueOf(rv));
            return negate ? !ok : ok;
        }

        String[] ops = new String[]{"!=", "<>", ">=", "<=", "=", ">", "<"};
        for (String op : ops) {
            int oi = findTopLevelOp(s, op);
            if (oi > 0) {
                String col = extractColumnName(s.substring(0, oi).trim());
                String rhs = s.substring(oi + op.length()).trim();
                Object lv = getRowValue(row, col);
                Object rv = resolveOperand(rhs, args, argIdx);
                if (lv == null || rv == null) return false; // SQL NULL comparison semantics
                int cmp = compareValues(lv, rv);
                if ("=".equals(op)) return cmp == 0;
                if ("!=".equals(op) || "<>".equals(op)) return cmp != 0;
                if (">".equals(op)) return cmp > 0;
                if ("<".equals(op)) return cmp < 0;
                if (">=".equals(op)) return cmp >= 0;
                if ("<=".equals(op)) return cmp <= 0;
            }
        }
        argIdx[0] += countPlaceholders(s);
        return true;
    }

    private static Object resolveOperand(String tok, Object[] args, int[] argIdx) {
        if ("?".equals(tok)) {
            int i = argIdx[0]++;
            return (args != null && i < args.length) ? args[i] : null;
        }
        if (tok.startsWith("?") && tok.length() > 1) {
            try {
                int idx = Integer.parseInt(tok.substring(1)) - 1;
                argIdx[0]++;
                return (args != null && idx >= 0 && idx < args.length) ? args[idx] : null;
            } catch (NumberFormatException ignored) {}
        }
        return parseSqlLiteral(tok);
    }

    private static int countPlaceholders(String expr) {
        if (expr == null || expr.isEmpty()) return 0;
        int count = 0;
        boolean inStr = false;
        for (int i = 0; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (c == '\'') inStr = !inStr;
            else if (!inStr && c == '?') count++;
        }
        return count;
    }

    private static void applyOrderBy(List<Map<String, Object>> rows, String orderBy) {
        if (orderBy == null || orderBy.trim().isEmpty() || rows.size() <= 1) return;
        String first = splitTopLevel(orderBy).get(0).trim();
        String[] toks = first.split("\\s+");
        if (toks.length == 0) return;
        final String col = extractColumnName(toks[0]);
        final boolean desc = toks.length > 1 && "DESC".equalsIgnoreCase(toks[1]);
        Collections.sort(rows, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                int c = compareValues(getRowValue(a, col), getRowValue(b, col));
                return desc ? -c : c;
            }
        });
    }

    private static List<Map<String, Object>> applyLimit(List<Map<String, Object>> rows, String limit,
                                                        Object[] args, int argOffset) {
        if (limit == null || limit.trim().isEmpty()) return rows;
        try {
            int[] ai = new int[]{argOffset};
            String[] parts = limit.trim().split("(?i)\\s+OFFSET\\s+|\\s*,\\s*");
            int lim, off = 0;
            if (limit.contains(",")) {
                off = resolveInt(parts[0].trim(), args, ai);
                lim = resolveInt(parts[1].trim(), args, ai);
            } else {
                lim = resolveInt(parts[0].trim(), args, ai);
                if (parts.length > 1) off = resolveInt(parts[1].trim(), args, ai);
            }
            if (off < 0) off = 0;
            if (off >= rows.size() || lim <= 0) return new ArrayList<>();
            int end = Math.min(rows.size(), off + lim);
            return new ArrayList<>(rows.subList(off, end));
        } catch (Throwable ignored) {
            return rows;
        }
    }

    private static int resolveInt(String tok, Object[] args, int[] argIdx) {
        Object v = resolveOperand(tok, args, argIdx);
        if (v instanceof Number) return ((Number) v).intValue();
        return Integer.parseInt(String.valueOf(v).trim());
    }

    /* ---- Utility & SQL parsing helpers ---- */

    private static String[] schemaNames(List<ColumnDef> schema) {
        String[] names = new String[schema.size()];
        for (int i = 0; i < schema.size(); i++) names[i] = schema.get(i).name;
        return names;
    }

    private static String inferType(Object v) {
        if (v instanceof Long || v instanceof Integer || v instanceof Short || v instanceof Byte || v instanceof Boolean) return "INTEGER";
        if (v instanceof Double || v instanceof Float) return "REAL";
        if (v instanceof byte[]) return "BLOB";
        return "TEXT";
    }

    private static Map<String, List<Map<String, Object>>> deepCopyTables(Map<String, List<Map<String, Object>>> src) {
        Map<String, List<Map<String, Object>>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<Map<String, Object>>> e : src.entrySet()) {
            List<Map<String, Object>> rowsCopy = new ArrayList<>(e.getValue().size());
            for (Map<String, Object> r : e.getValue()) {
                rowsCopy.add(new LinkedHashMap<>(r));
            }
            copy.put(e.getKey(), rowsCopy);
        }
        return copy;
    }

    private static Object getRowValue(Map<String, Object> row, String col) {
        if (row == null || col == null) return null;
        if (row.containsKey(col)) return row.get(col);
        for (Map.Entry<String, Object> e : row.entrySet()) {
            if (e.getKey().equalsIgnoreCase(col)) return e.getValue();
        }
        return null;
    }

    private static String findCanonicalColumn(List<ColumnDef> schema, String col) {
        for (ColumnDef cd : schema) {
            if (cd.name.equalsIgnoreCase(col)) return cd.name;
        }
        return null;
    }

    private static long nextRowId(List<Map<String, Object>> rows, String pk) {
        long max = 0L;
        for (Map<String, Object> r : rows) {
            Object v = r.get(pk);
            if (v instanceof Number) {
                long n = ((Number) v).longValue();
                if (n > max) max = n;
            }
        }
        return max + 1L;
    }

    private static int findRowByKey(List<Map<String, Object>> rows, String pk, Object pkVal) {
        for (int i = 0; i < rows.size(); i++) {
            Object existing = rows.get(i).get(pk);
            if (existing != null && pkVal != null && compareValues(existing, pkVal) == 0) return i;
        }
        return -1;
    }

    private static int compareValues(Object a, Object b) {
        if (a == b) return 0;
        if (a == null) return -1;
        if (b == null) return 1;
        Long la = tryLong(a), lb = tryLong(b);
        if (la != null && lb != null) return Long.compare(la, lb);
        Double da = tryDouble(a), db = tryDouble(b);
        if (da != null && db != null) return Double.compare(da, db);
        return String.valueOf(a).compareTo(String.valueOf(b));
    }

    private static Long tryLong(Object o) {
        if (o instanceof Long || o instanceof Integer || o instanceof Short || o instanceof Byte) {
            return ((Number) o).longValue();
        }
        if (o instanceof String) {
            String s = ((String) o).trim();
            if (s.isEmpty()) return null;
            try { return Long.parseLong(s); } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    private static Double tryDouble(Object o) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        if (o instanceof String) {
            String s = ((String) o).trim();
            if (s.isEmpty()) return null;
            try { return Double.parseDouble(s); } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    private static boolean sqlLikeMatches(String text, String pattern) {
        StringBuilder regex = new StringBuilder("(?is)^");
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '%') regex.append(".*");
            else if (c == '_') regex.append('.');
            else {
                if ("\\[](){}.*+?^$|".indexOf(c) >= 0) regex.append('\\');
                regex.append(c);
            }
        }
        regex.append('$');
        return text.matches(regex.toString());
    }

    private static Object parseSqlLiteral(String tok) {
        if (tok == null) return null;
        String s = tok.trim();
        if (s.isEmpty() || "NULL".equalsIgnoreCase(s)) return null;
        if ((s.startsWith("'") && s.endsWith("'")) || (s.startsWith("\"") && s.endsWith("\""))) {
            return s.substring(1, s.length() - 1).replace("''", "'");
        }
        try { return Long.parseLong(s); } catch (NumberFormatException ignored) {}
        try { return Double.parseDouble(s); } catch (NumberFormatException ignored) {}
        return s;
    }

    private static void putContentValue(ContentValues cv, String col, Object v) {
        if (v == null) cv.putNull(col);
        else if (v instanceof Long) cv.put(col, (Long) v);
        else if (v instanceof Integer) cv.put(col, (Integer) v);
        else if (v instanceof Double) cv.put(col, (Double) v);
        else if (v instanceof Float) cv.put(col, (Float) v);
        else if (v instanceof Boolean) cv.put(col, (Boolean) v);
        else if (v instanceof byte[]) cv.put(col, (byte[]) v);
        else cv.put(col, String.valueOf(v));
    }

    private static String unquoteIdent(String s) {
        if (s == null) return "";
        String t = s.trim();
        while (t.length() >= 2) {
            char a = t.charAt(0), b = t.charAt(t.length() - 1);
            if ((a == '`' && b == '`') || (a == '"' && b == '"') || (a == '[' && b == ']') || (a == '\'' && b == '\'')) {
                t = t.substring(1, t.length() - 1).trim();
            } else {
                break;
            }
        }
        return t;
    }

    private static String extractAliasOrExpr(String expr) {
        String up = expr.toUpperCase(Locale.ROOT);
        int asIdx = indexOfKeyword(up, "AS", 0);
        if (asIdx > 0) return unquoteIdent(expr.substring(asIdx + 2).trim());
        return extractColumnName(expr);
    }

    private static String extractColumnName(String expr) {
        String up = expr.toUpperCase(Locale.ROOT);
        int asIdx = indexOfKeyword(up, "AS", 0);
        String base = (asIdx > 0 ? expr.substring(0, asIdx) : expr).trim();
        int dot = base.lastIndexOf('.');
        if (dot >= 0 && !base.startsWith("'")) base = base.substring(dot + 1);
        return unquoteIdent(base);
    }

    private static String stripLeadingComments(String sql) {
        String s = sql.trim();
        while (s.startsWith("--") || s.startsWith("/*")) {
            if (s.startsWith("--")) {
                int nl = s.indexOf('\n');
                s = nl >= 0 ? s.substring(nl + 1).trim() : "";
            } else {
                int end = s.indexOf("*/");
                s = end >= 0 ? s.substring(end + 2).trim() : "";
            }
        }
        return s;
    }

    private static String stripOuterParens(String s) {
        while (s.startsWith("(") && s.endsWith(")")) {
            int depth = 0;
            boolean wrapsAll = true;
            boolean inStr = false;
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\'') inStr = !inStr;
                if (inStr) continue;
                if (c == '(') depth++;
                else if (c == ')') {
                    depth--;
                    if (depth == 0 && i < s.length() - 1) { wrapsAll = false; break; }
                }
            }
            if (!wrapsAll) break;
            s = s.substring(1, s.length() - 1).trim();
        }
        return s;
    }

    private static int indexOfPhrase(String up, String kw1, String kw2, int from) {
        int i = indexOfKeyword(up, kw1, from);
        while (i >= 0) {
            int p = i + kw1.length();
            while (p < up.length() && Character.isWhitespace(up.charAt(p))) p++;
            if (p + kw2.length() <= up.length() && up.regionMatches(p, kw2, 0, kw2.length())) {
                boolean rightOk = (p + kw2.length() == up.length()
                        || (!Character.isLetterOrDigit(up.charAt(p + kw2.length())) && up.charAt(p + kw2.length()) != '_'));
                if (rightOk) return i;
            }
            i = indexOfKeyword(up, kw1, i + kw1.length());
        }
        return -1;
    }

    private static int indexOfKeyword(String up, String kw, int from) {
        int depth = 0;
        boolean inStr = false;
        int len = up.length(), klen = kw.length();
        for (int i = from; i <= len - klen; i++) {
            char c = up.charAt(i);
            if (c == '\'') { inStr = !inStr; continue; }
            if (inStr) continue;
            if (c == '(') { depth++; continue; }
            if (c == ')') { if (depth > 0) depth--; continue; }
            if (depth == 0 && up.regionMatches(i, kw, 0, klen)) {
                boolean leftOk = (i == 0 || (!Character.isLetterOrDigit(up.charAt(i - 1)) && up.charAt(i - 1) != '_'));
                boolean rightOk = (i + klen == len || (!Character.isLetterOrDigit(up.charAt(i + klen)) && up.charAt(i + klen) != '_'));
                if (leftOk && rightOk) return i;
            }
        }
        return -1;
    }

    private static int findTopLevelOp(String s, String op) {
        int depth = 0;
        boolean inStr = false;
        for (int i = 0; i <= s.length() - op.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'') { inStr = !inStr; continue; }
            if (inStr) continue;
            if (c == '(') { depth++; continue; }
            if (c == ')') { if (depth > 0) depth--; continue; }
            if (depth == 0 && s.regionMatches(i, op, 0, op.length())) return i;
        }
        return -1;
    }

    private static List<String> splitTopLevel(String s) {
        List<String> out = new ArrayList<>();
        int depth = 0, start = 0;
        boolean inStr = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'') inStr = !inStr;
            if (inStr) continue;
            if (c == '(') depth++;
            else if (c == ')') { if (depth > 0) depth--; }
            else if (c == ',' && depth == 0) {
                out.add(s.substring(start, i));
                start = i + 1;
            }
        }
        if (start <= s.length()) out.add(s.substring(start));
        return out;
    }

    private static List<String> splitByLogicalOp(String expr, String op) {
        List<String> out = new ArrayList<>();
        String up = expr.toUpperCase(Locale.ROOT);
        int start = 0;
        while (start < expr.length()) {
            int idx = indexOfKeyword(up, op, start);
            if (idx < 0) {
                out.add(expr.substring(start));
                break;
            }
            out.add(expr.substring(start, idx));
            start = idx + op.length();
        }
        return out;
    }

    /* ---- Safe Atomic Binary Disk Persistence (no 64KB UTF limit, bounded reads) ---- */

    private static void writeLongStr(DataOutputStream out, String s) throws IOException {
        byte[] b = (s != null ? s : "").getBytes(StandardCharsets.UTF_8);
        out.writeInt(b.length);
        out.write(b);
    }

    private static String readLongStr(DataInputStream in) throws IOException {
        int len = in.readInt();
        if (len < 0 || len > MAX_PERSIST_STR_BYTES) throw new IOException("string length out of bounds: " + len);
        byte[] b = new byte[len];
        in.readFully(b);
        return new String(b, StandardCharsets.UTF_8);
    }

    private void saveToDisk() {
        if (mFile == null) return;
        File tmp = new File(mFile.getPath() + ".afwtmp");
        try {
            File parent = mFile.getParentFile();
            if (parent != null) parent.mkdirs();
            try (DataOutputStream out = new DataOutputStream(new FileOutputStream(tmp))) {
                out.writeInt(PERSIST_MAGIC);
                out.writeInt(PERSIST_VERSION);
                out.writeInt(mVersion);
                out.writeInt(mTables.size());
                for (Map.Entry<String, List<Map<String, Object>>> te : mTables.entrySet()) {
                    String key = te.getKey();
                    writeLongStr(out, mOriginalTableName.getOrDefault(key, key));
                    String pk = mTablePrimaryKey.get(key);
                    writeLongStr(out, pk != null ? pk : "");
                    List<ColumnDef> schema = mSchemas.getOrDefault(key, Collections.emptyList());
                    out.writeInt(schema.size());
                    for (ColumnDef cd : schema) {
                        writeLongStr(out, cd.name);
                        writeLongStr(out, cd.type);
                        out.writeByte(cd.notNull);
                        out.writeByte(cd.pk);
                        writeLongStr(out, cd.dfltValue != null ? cd.dfltValue : "");
                    }
                    List<Map<String, Object>> rows = te.getValue();
                    out.writeInt(rows.size());
                    for (Map<String, Object> r : rows) {
                        out.writeInt(r.size());
                        for (Map.Entry<String, Object> ce : r.entrySet()) {
                            writeLongStr(out, ce.getKey());
                            Object v = ce.getValue();
                            if (v == null) {
                                out.writeByte(0);
                            } else if (v instanceof Long || v instanceof Integer || v instanceof Short || v instanceof Byte) {
                                out.writeByte(1);
                                out.writeLong(((Number) v).longValue());
                            } else if (v instanceof Double || v instanceof Float) {
                                out.writeByte(2);
                                out.writeDouble(((Number) v).doubleValue());
                            } else if (v instanceof byte[]) {
                                byte[] b = (byte[]) v;
                                out.writeByte(4);
                                out.writeInt(b.length);
                                out.write(b);
                            } else {
                                out.writeByte(3);
                                writeLongStr(out, String.valueOf(v));
                            }
                        }
                    }
                }
                out.flush();
            }
            try {
                Files.move(tmp.toPath(), mFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (Throwable moveErr) {
                if (!tmp.renameTo(mFile)) {
                    if (mFile.exists()) mFile.delete();
                    tmp.renameTo(mFile);
                }
            }
        } catch (Throwable ignored) {
            tmp.delete();
        }
    }

    private void loadFromDisk() {
        if (mFile == null || !mFile.isFile() || mFile.length() < 16) return;
        try (DataInputStream in = new DataInputStream(new FileInputStream(mFile))) {
            if (in.readInt() != PERSIST_MAGIC) return;
            int ver = in.readInt();
            if (ver != PERSIST_VERSION) return;
            int loadedVer = in.readInt();
            int nTables = in.readInt();
            if (nTables < 0 || nTables > MAX_PERSIST_TABLES) return;

            Map<String, List<Map<String, Object>>> newTables = new LinkedHashMap<>();
            Map<String, List<ColumnDef>> newSchemas = new LinkedHashMap<>();
            Map<String, String> newPks = new LinkedHashMap<>();
            Map<String, String> newOrigNames = new LinkedHashMap<>();

            for (int t = 0; t < nTables; t++) {
                String origName = readLongStr(in);
                String key = origName.toLowerCase(Locale.ROOT);
                newOrigNames.put(key, origName);
                String pk = readLongStr(in);
                if (!pk.isEmpty()) newPks.put(key, pk);
                int nCols = in.readInt();
                if (nCols < 0 || nCols > MAX_PERSIST_COLS) return;
                List<ColumnDef> schema = new ArrayList<>(nCols);
                for (int c = 0; c < nCols; c++) {
                    String cname = readLongStr(in);
                    String ctype = readLongStr(in);
                    int notNull = in.readByte();
                    int cpk = in.readByte();
                    String dflt = readLongStr(in);
                    schema.add(new ColumnDef(cname, ctype, notNull, dflt.isEmpty() ? null : dflt, cpk));
                }
                newSchemas.put(key, schema);

                int nRows = in.readInt();
                if (nRows < 0 || nRows > MAX_PERSIST_ROWS) return;
                List<Map<String, Object>> rows = new ArrayList<>(Math.min(nRows, 1024));
                for (int r = 0; r < nRows; r++) {
                    int nFields = in.readInt();
                    if (nFields < 0 || nFields > MAX_PERSIST_COLS) return;
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int f = 0; f < nFields; f++) {
                        String cname = readLongStr(in);
                        byte type = in.readByte();
                        Object v;
                        if (type == 0) v = null;
                        else if (type == 1) v = in.readLong();
                        else if (type == 2) v = in.readDouble();
                        else if (type == 3) v = readLongStr(in);
                        else if (type == 4) {
                            int blen = in.readInt();
                            if (blen < 0 || blen > MAX_PERSIST_STR_BYTES) return;
                            byte[] b = new byte[blen];
                            in.readFully(b);
                            v = b;
                        } else {
                            return; // unknown tag -> abort cleanly
                        }
                        row.put(cname, v);
                    }
                    rows.add(row);
                }
                newTables.put(key, rows);
            }
            // Atomic swap only after entire file parsed cleanly
            mVersion = loadedVer;
            mTables = newTables;
            mSchemas = newSchemas;
            mTablePrimaryKey = newPks;
            mOriginalTableName = newOrigNames;
        } catch (Throwable ignored) {
            // Corrupt/external file: leave initial clean empty state untouched
        }
    }
}
