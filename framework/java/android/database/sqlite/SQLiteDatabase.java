package android.database.sqlite;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.DatabaseErrorHandler;
import android.database.MatrixCursor;
import android.database.SQLException;
import android.os.CancellationSignal;
import android.util.Pair;
import com.afw.AfwSqlite;
import java.io.Closeable;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Real SQLite 3-backed Android SQLiteDatabase (via com.afw.AfwSqlite -> src/sqlite_host.c).
 *
 * Provides full SQLite 3 SQL, CTEs, triggers, indexes, views, FTS5, RTREE, Android
 * UNICODE/LOCALIZED collations, WAL mode, per-thread nested SAVEPOINT transactions,
 * Room/SupportSQLite CursorFactory parameter binding, exact SQLite*Exception mapping,
 * and automatic atomic migration of legacy AFW "AFWS" binary DB files.
 */
public final class SQLiteDatabase extends SQLiteClosable implements Closeable {
    public static final int CONFLICT_NONE = 0;
    public static final int CONFLICT_ROLLBACK = 1;
    public static final int CONFLICT_ABORT = 2;
    public static final int CONFLICT_FAIL = 3;
    public static final int CONFLICT_IGNORE = 4;
    public static final int CONFLICT_REPLACE = 5;

    private static final String[] CONFLICT_VALUES = new String[] {
        "", " OR ROLLBACK ", " OR ABORT ", " OR FAIL ", " OR IGNORE ", " OR REPLACE "
    };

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
        private final String mJournalMode;
        private final String mSyncMode;

        private OpenParams(int openFlags, CursorFactory cursorFactory, DatabaseErrorHandler errorHandler,
                           String journalMode, String syncMode) {
            mOpenFlags = openFlags;
            mCursorFactory = cursorFactory;
            mErrorHandler = errorHandler;
            mJournalMode = journalMode;
            mSyncMode = syncMode;
        }

        public int getOpenFlags() { return mOpenFlags; }
        public CursorFactory getCursorFactory() { return mCursorFactory; }
        public DatabaseErrorHandler getErrorHandler() { return mErrorHandler; }
        public String getJournalMode() { return mJournalMode; }
        public String getSynchronousMode() { return mSyncMode; }

        public static final class Builder {
            private int mOpenFlags;
            private CursorFactory mCursorFactory;
            private DatabaseErrorHandler mErrorHandler;
            private String mJournalMode;
            private String mSyncMode;

            public Builder() {}
            public Builder(OpenParams params) {
                if (params != null) {
                    mOpenFlags = params.mOpenFlags;
                    mCursorFactory = params.mCursorFactory;
                    mErrorHandler = params.mErrorHandler;
                    mJournalMode = params.mJournalMode;
                    mSyncMode = params.mSyncMode;
                }
            }
            public Builder setOpenFlags(int openFlags) { mOpenFlags = openFlags; return this; }
            public Builder addOpenFlags(int openFlags) { mOpenFlags |= openFlags; return this; }
            public Builder removeOpenFlags(int openFlags) { mOpenFlags &= ~openFlags; return this; }
            public Builder setCursorFactory(CursorFactory cursorFactory) { mCursorFactory = cursorFactory; return this; }
            public Builder setErrorHandler(DatabaseErrorHandler errorHandler) { mErrorHandler = errorHandler; return this; }
            public Builder setJournalMode(String journalMode) { mJournalMode = journalMode; return this; }
            public Builder setSynchronousMode(String syncMode) { mSyncMode = syncMode; return this; }
            public Builder setLookasideConfig(int slotSize, int slotCount) { return this; }
            public Builder setIdleConnectionTimeout(long idleConnectionTimeoutMs) { return this; }
            public OpenParams build() {
                return new OpenParams(mOpenFlags, mCursorFactory, mErrorHandler, mJournalMode, mSyncMode);
            }
        }
    }

    private static final class TxFrame {
        final SQLiteTransactionListener listener;
        final int savepointId;
        boolean markedSuccessful;
        boolean childFailed;

        TxFrame(SQLiteTransactionListener listener, int savepointId) {
            this.listener = listener;
            this.savepointId = savepointId;
        }
    }

    private static final class PackedBinds {
        final int[] types;
        final long[] longs;
        final double[] doubles;
        final Object[] objs;

        PackedBinds(int[] types, long[] longs, double[] doubles, Object[] objs) {
            this.types = types;
            this.longs = longs;
            this.doubles = doubles;
            this.objs = objs;
        }
    }

    private final String mPath;
    private final int mOpenFlags;
    private final CursorFactory mCursorFactory;
    private final DatabaseErrorHandler mErrorHandler;
    private final ReentrantLock mLock = new ReentrantLock(true);
    private final Deque<TxFrame> mTxStack = new ArrayDeque<>();
    private int mSavepointSeq = 0;
    private int mHandle = 0;
    private boolean mWalEnabled = false;

    public SQLiteDatabase(File file) {
        this(file != null ? file.getPath() : ":memory:", null, CREATE_IF_NECESSARY, null, null, null);
    }

    private SQLiteDatabase(String path, CursorFactory factory, int flags, DatabaseErrorHandler errorHandler,
                           String journalMode, String syncMode) {
        String resolved = (path == null || path.isEmpty() || ":memory:".equals(path))
                ? ":memory:" : new File(path).getAbsolutePath();
        mPath = resolved;
        mOpenFlags = flags;
        mCursorFactory = factory;
        mErrorHandler = errorHandler;

        if (!":memory:".equals(resolved) && (flags & OPEN_READONLY) == 0) {
            File parent = new File(resolved).getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
        }

        int nativeFlags = 0;
        if ((flags & OPEN_READONLY) != 0) nativeFlags |= AfwSqlite.OPEN_READONLY;
        if ((flags & CREATE_IF_NECESSARY) != 0) nativeFlags |= AfwSqlite.OPEN_CREATE;
        if ((flags & ENABLE_WRITE_AHEAD_LOGGING) != 0) nativeFlags |= AfwSqlite.OPEN_WAL;

        String[] errOut = new String[1];
        int h = AfwSqlite.open(resolved, nativeFlags, errOut);
        if (h <= 0) {
            int rc = -h;
            int primary = rc & 0xFF;
            if ((primary == 11 || primary == 26) && mErrorHandler != null) {
                try { mErrorHandler.onCorruption(this); } catch (Throwable ignored) {}
            }
            throw mapSqliteException(rc, errOut[0], "openDatabase(" + resolved + ")");
        }
        mHandle = h;
        mWalEnabled = (flags & ENABLE_WRITE_AHEAD_LOGGING) != 0
                && (flags & OPEN_READONLY) == 0 && !":memory:".equals(resolved);

        if ((flags & OPEN_READONLY) == 0 && !":memory:".equals(resolved)) {
            if (journalMode != null && !journalMode.isEmpty()) {
                try {
                    execSQL("PRAGMA journal_mode=" + sanitizeToken(journalMode) + ";");
                    mWalEnabled = "WAL".equalsIgnoreCase(journalMode);
                } catch (Throwable ignored) {}
            }
            if (syncMode != null && !syncMode.isEmpty()) {
                try {
                    execSQL("PRAGMA synchronous=" + sanitizeToken(syncMode) + ";");
                } catch (Throwable ignored) {}
            }
        }
    }

    private static String sanitizeToken(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public static SQLiteDatabase openDatabase(String path, CursorFactory factory, int flags) {
        return openDatabase(path, factory, flags, null);
    }

    public static SQLiteDatabase openDatabase(File path, OpenParams openParams) {
        int flags = openParams != null ? openParams.getOpenFlags() : CREATE_IF_NECESSARY;
        CursorFactory cf = openParams != null ? openParams.getCursorFactory() : null;
        DatabaseErrorHandler eh = openParams != null ? openParams.getErrorHandler() : null;
        String jm = openParams != null ? openParams.getJournalMode() : null;
        String sm = openParams != null ? openParams.getSynchronousMode() : null;
        return new SQLiteDatabase(path != null ? path.getPath() : ":memory:", cf, flags, eh, jm, sm);
    }

    public static SQLiteDatabase openDatabase(String path, CursorFactory factory, int flags,
                                              DatabaseErrorHandler errorHandler) {
        return new SQLiteDatabase(path, factory, flags, errorHandler, null, null);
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
        return new SQLiteDatabase(":memory:", factory, CREATE_IF_NECESSARY, null, null, null);
    }

    public static SQLiteDatabase createInMemory(OpenParams openParams) {
        return openDatabase((File) null, openParams);
    }

    public static boolean deleteDatabase(File file) {
        if (file == null) return false;
        boolean deleted = file.delete();
        deleted |= new File(file.getPath() + "-journal").delete();
        deleted |= new File(file.getPath() + "-shm").delete();
        deleted |= new File(file.getPath() + "-wal").delete();
        return deleted;
    }

    public static int releaseMemory() { return 0; }

    @Override
    protected void onAllReferencesReleased() {
        closeInternal();
    }

    @Override
    public void close() {
        closeInternal();
    }

    private void closeInternal() {
        mLock.lock();
        try {
            if (mHandle > 0) {
                int h = mHandle;
                mHandle = 0;
                mTxStack.clear();
                AfwSqlite.close(h);
            }
        } finally {
            mLock.unlock();
        }
    }

    @Override
    protected void finalize() throws Throwable {
        try {
            closeInternal();
        } finally {
            super.finalize();
        }
    }

    private void requireOpenLocked() {
        if (mHandle <= 0) {
            throw new IllegalStateException("attempt to re-open an already-closed object: " + mPath);
        }
    }

    public int getVersion() {
        return (int) querySingleLong("PRAGMA user_version;", 0L);
    }

    public void setVersion(int version) {
        execSQL("PRAGMA user_version = " + version + ";");
    }

    public boolean needUpgrade(int newVersion) {
        return newVersion > getVersion();
    }

    public String getPath() { return mPath; }

    public boolean isOpen() {
        return mHandle > 0;
    }

    public boolean isReadOnly() {
        return (mOpenFlags & OPEN_READONLY) != 0;
    }

    public boolean isDatabaseIntegrityOk() {
        Cursor c = null;
        try {
            c = rawQueryMatrix("PRAGMA integrity_check;", null);
            return c != null && c.moveToFirst() && "ok".equalsIgnoreCase(c.getString(0));
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (c != null) c.close();
        }
    }

    public boolean isDbLockedByCurrentThread() {
        return mLock.isHeldByCurrentThread();
    }

    public boolean isDbLockedByOtherThreads() {
        return mLock.isLocked() && !mLock.isHeldByCurrentThread();
    }

    public void setLockingEnabled(boolean lockingEnabled) {}

    /* ---- Transactions (per-thread, nested SAVEPOINTs, listener callbacks) ---- */

    public void beginTransaction() {
        beginTransactionInternal(null, true);
    }

    public void beginTransactionNonExclusive() {
        beginTransactionInternal(null, false);
    }

    public void beginTransactionWithListener(SQLiteTransactionListener listener) {
        beginTransactionInternal(listener, true);
    }

    public void beginTransactionWithListenerNonExclusive(SQLiteTransactionListener listener) {
        beginTransactionInternal(listener, false);
    }

    private void beginTransactionInternal(SQLiteTransactionListener listener, boolean exclusive) {
        mLock.lock();
        boolean started = false;
        try {
            requireOpenLocked();
            int spId = 0;
            if (mTxStack.isEmpty()) {
                execNativeLocked(exclusive ? "BEGIN IMMEDIATE;" : "BEGIN IMMEDIATE;", null, null);
            } else {
                spId = ++mSavepointSeq;
                execNativeLocked("SAVEPOINT afw_sp_" + spId + ";", null, null);
            }
            TxFrame frame = new TxFrame(listener, spId);
            mTxStack.push(frame);
            started = true;
            if (listener != null) {
                listener.onBegin();
            }
        } catch (RuntimeException ex) {
            if (started) {
                // onBegin() threw: roll back the frame we just pushed and release lock
                endTransaction();
            } else {
                mLock.unlock();
            }
            throw ex;
        }
    }

    public void setTransactionSuccessful() {
        if (!mLock.isHeldByCurrentThread() || mTxStack.isEmpty()) {
            throw new IllegalStateException("Cannot perform this operation because there is no current transaction.");
        }
        TxFrame top = mTxStack.peek();
        if (top.markedSuccessful) {
            throw new IllegalStateException("Cannot perform this operation because the transaction has already been marked successful.");
        }
        top.markedSuccessful = true;
    }

    public void endTransaction() {
        if (!mLock.isHeldByCurrentThread() || mTxStack.isEmpty()) {
            throw new IllegalStateException("Cannot perform this operation because there is no current transaction.");
        }
        try {
            TxFrame top = mTxStack.pop();
            boolean commit = top.markedSuccessful && !top.childFailed;
            RuntimeException listenerEx = null;
            if (top.listener != null) {
                try {
                    if (commit) top.listener.onCommit();
                    else top.listener.onRollback();
                } catch (RuntimeException ex) {
                    listenerEx = ex;
                    commit = false;
                }
            }
            if (!mTxStack.isEmpty()) {
                if (!commit) {
                    mTxStack.peek().childFailed = true;
                    execNativeLocked("ROLLBACK TO SAVEPOINT afw_sp_" + top.savepointId + ";", null, null);
                }
                execNativeLocked("RELEASE SAVEPOINT afw_sp_" + top.savepointId + ";", null, null);
            } else {
                execNativeLocked(commit ? "COMMIT;" : "ROLLBACK;", null, null);
            }
            if (listenerEx != null) throw listenerEx;
        } finally {
            mLock.unlock();
        }
    }

    public boolean inTransaction() {
        return mLock.isHeldByCurrentThread() && !mTxStack.isEmpty();
    }

    public boolean yieldIfContended() { return false; }
    public boolean yieldIfContendedSafely() { return false; }
    public boolean yieldIfContendedSafely(long sleepAfterYieldDelay) { return false; }

    /* ---- PRAGMAs & Configuration ---- */

    public boolean enableWriteAheadLogging() {
        if (isReadOnly() || ":memory:".equals(mPath)) return false;
        mLock.lock();
        try {
            requireOpenLocked();
            if (!mTxStack.isEmpty()) return mWalEnabled;
            Cursor c = rawQueryLocked("PRAGMA journal_mode=WAL;", null);
            try {
                if (c != null && c.moveToFirst() && "wal".equalsIgnoreCase(c.getString(0))) {
                    mWalEnabled = true;
                    execNativeLocked("PRAGMA synchronous=NORMAL;", null, null);
                    return true;
                }
            } finally {
                if (c != null) c.close();
            }
            return false;
        } finally {
            mLock.unlock();
        }
    }

    public void disableWriteAheadLogging() {
        if (isReadOnly() || ":memory:".equals(mPath)) return;
        mLock.lock();
        try {
            requireOpenLocked();
            if (!mTxStack.isEmpty()) return;
            execNativeLocked("PRAGMA journal_mode=DELETE;", null, null);
            mWalEnabled = false;
        } finally {
            mLock.unlock();
        }
    }

    public boolean isWriteAheadLoggingEnabled() {
        return mWalEnabled;
    }

    public void setForeignKeyConstraintsEnabled(boolean enable) {
        execSQL(enable ? "PRAGMA foreign_keys=ON;" : "PRAGMA foreign_keys=OFF;");
    }

    public void setLocale(Locale locale) {}
    public void setMaxSqlCacheSize(int cacheSize) {}

    public long getMaximumSize() {
        return querySingleLong("PRAGMA max_page_count;", 1073741823L) * getPageSize();
    }

    public long setMaximumSize(long numBytes) {
        long pageSize = getPageSize();
        long numPages = numBytes / pageSize;
        if ((numBytes % pageSize) != 0) numPages++;
        return querySingleLong("PRAGMA max_page_count = " + numPages + ";", numPages) * pageSize;
    }

    public long getPageSize() {
        return querySingleLong("PRAGMA page_size;", 4096L);
    }

    public void setPageSize(long numBytes) {
        execSQL("PRAGMA page_size = " + numBytes + ";");
    }

    public List<Pair<String, String>> getAttachedDbs() {
        List<Pair<String, String>> result = new ArrayList<>();
        Cursor c = null;
        try {
            c = rawQueryMatrix("PRAGMA database_list;", null);
            while (c != null && c.moveToNext()) {
                String name = c.getString(1);
                String file = c.getString(2);
                result.add(new Pair<>(name != null ? name : "main", file != null ? file : ""));
            }
        } catch (Throwable ignored) {
            result.add(new Pair<>("main", mPath));
        } finally {
            if (c != null) c.close();
        }
        return result.isEmpty() ? Collections.singletonList(new Pair<>("main", mPath)) : result;
    }

    /* ---- Direct SQL Execution ---- */

    public void execSQL(String sql) {
        execSQL(sql, null);
    }

    public void execSQL(String sql, Object[] bindArgs) {
        if (sql == null) throw new IllegalArgumentException("sql must not be null");
        mLock.lock();
        try {
            requireOpenLocked();
            execNativeLocked(sql, bindArgs, null);
        } finally {
            mLock.unlock();
        }
    }

    public void execPerConnectionSQL(String sql, Object[] bindArgs) {
        execSQL(sql, bindArgs);
    }

    int execSqlChanges(String sql, Object[] bindArgs) {
        long[] stats = new long[2];
        mLock.lock();
        try {
            requireOpenLocked();
            execNativeLocked(sql, bindArgs, stats);
            return (int) stats[1];
        } finally {
            mLock.unlock();
        }
    }

    long execSqlInsert(String sql, Object[] bindArgs) {
        long[] stats = new long[2];
        mLock.lock();
        try {
            requireOpenLocked();
            execNativeLocked(sql, bindArgs, stats);
            return stats[1] > 0 ? stats[0] : -1L;
        } finally {
            mLock.unlock();
        }
    }

    /* ---- CRUD Helpers ---- */

    public long insert(String table, String nullColumnHack, ContentValues values) {
        try {
            return insertWithOnConflict(table, nullColumnHack, values, CONFLICT_NONE);
        } catch (SQLException e) {
            return -1L;
        }
    }

    public long insertOrThrow(String table, String nullColumnHack, ContentValues values) {
        return insertWithOnConflict(table, nullColumnHack, values, CONFLICT_NONE);
    }

    public long replace(String table, String nullColumnHack, ContentValues initialValues) {
        try {
            return insertWithOnConflict(table, nullColumnHack, initialValues, CONFLICT_REPLACE);
        } catch (SQLException e) {
            return -1L;
        }
    }

    public long replaceOrThrow(String table, String nullColumnHack, ContentValues initialValues) {
        return insertWithOnConflict(table, nullColumnHack, initialValues, CONFLICT_REPLACE);
    }

    public long insertWithOnConflict(String table, String nullColumnHack,
                                     ContentValues initialValues, int conflictAlgorithm) {
        if (table == null || table.isEmpty()) {
            throw new IllegalArgumentException("table must not be null or empty");
        }
        int alg = (conflictAlgorithm >= 0 && conflictAlgorithm < CONFLICT_VALUES.length)
                ? conflictAlgorithm : CONFLICT_NONE;
        StringBuilder sql = new StringBuilder(128);
        sql.append("INSERT");
        sql.append(CONFLICT_VALUES[alg]);
        sql.append(" INTO ");
        sql.append(table);
        sql.append('(');

        Object[] bindArgs = null;
        int size = (initialValues != null) ? initialValues.size() : 0;
        if (size > 0) {
            bindArgs = new Object[size];
            int i = 0;
            for (Map.Entry<String, Object> entry : initialValues.valueSet()) {
                if (i > 0) sql.append(',');
                sql.append(entry.getKey());
                bindArgs[i++] = entry.getValue();
            }
            sql.append(") VALUES (");
            for (i = 0; i < size; i++) {
                sql.append(i > 0 ? ",?" : "?");
            }
        } else {
            sql.append(nullColumnHack != null ? nullColumnHack : "NULL");
            sql.append(") VALUES (NULL");
        }
        sql.append(')');

        return execSqlInsert(sql.toString(), bindArgs);
    }

    public int update(String table, ContentValues values, String whereClause, String[] whereArgs) {
        return updateWithOnConflict(table, values, whereClause, whereArgs, CONFLICT_NONE);
    }

    public int updateWithOnConflict(String table, ContentValues values,
                                    String whereClause, String[] whereArgs, int conflictAlgorithm) {
        if (values == null || values.size() == 0) {
            throw new IllegalArgumentException("Empty values");
        }
        int alg = (conflictAlgorithm >= 0 && conflictAlgorithm < CONFLICT_VALUES.length)
                ? conflictAlgorithm : CONFLICT_NONE;
        StringBuilder sql = new StringBuilder(128);
        sql.append("UPDATE");
        sql.append(CONFLICT_VALUES[alg]);
        sql.append(table);
        sql.append(" SET ");

        int setSize = values.size();
        int whereLen = (whereArgs != null) ? whereArgs.length : 0;
        Object[] bindArgs = new Object[setSize + whereLen];
        int i = 0;
        for (Map.Entry<String, Object> entry : values.valueSet()) {
            if (i > 0) sql.append(',');
            sql.append(entry.getKey());
            sql.append("=?");
            bindArgs[i++] = entry.getValue();
        }
        if (whereArgs != null) {
            for (int w = 0; w < whereLen; w++) {
                bindArgs[setSize + w] = whereArgs[w];
            }
        }
        if (whereClause != null && !whereClause.isEmpty()) {
            sql.append(" WHERE ");
            sql.append(whereClause);
        }
        return execSqlChanges(sql.toString(), bindArgs);
    }

    public int delete(String table, String whereClause, String[] whereArgs) {
        StringBuilder sql = new StringBuilder(64);
        sql.append("DELETE FROM ").append(table);
        if (whereClause != null && !whereClause.isEmpty()) {
            sql.append(" WHERE ").append(whereClause);
        }
        return execSqlChanges(sql.toString(), whereArgs);
    }

    /* ---- Queries ---- */

    public Cursor query(String table, String[] columns, String selection, String[] selectionArgs,
                        String groupBy, String having, String orderBy) {
        return query(false, table, columns, selection, selectionArgs, groupBy, having, orderBy, null, null);
    }

    public Cursor query(String table, String[] columns, String selection, String[] selectionArgs,
                        String groupBy, String having, String orderBy, String limit) {
        return query(false, table, columns, selection, selectionArgs, groupBy, having, orderBy, limit, null);
    }

    public Cursor query(boolean distinct, String table, String[] columns, String selection,
                        String[] selectionArgs, String groupBy, String having, String orderBy, String limit) {
        return query(distinct, table, columns, selection, selectionArgs, groupBy, having, orderBy, limit, null);
    }

    public Cursor query(boolean distinct, String table, String[] columns, String selection,
                        String[] selectionArgs, String groupBy, String having, String orderBy, String limit,
                        CancellationSignal cancellationSignal) {
        return queryWithFactory(null, distinct, table, columns, selection, selectionArgs,
                                groupBy, having, orderBy, limit, cancellationSignal);
    }

    public Cursor queryWithFactory(CursorFactory cursorFactory, boolean distinct, String table,
                                   String[] columns, String selection, String[] selectionArgs,
                                   String groupBy, String having, String orderBy, String limit) {
        return queryWithFactory(cursorFactory, distinct, table, columns, selection, selectionArgs,
                                groupBy, having, orderBy, limit, null);
    }

    public Cursor queryWithFactory(CursorFactory cursorFactory, boolean distinct, String table,
                                   String[] columns, String selection, String[] selectionArgs,
                                   String groupBy, String having, String orderBy, String limit,
                                   CancellationSignal cancellationSignal) {
        String sql = buildQuerySql(distinct, table, columns, selection, groupBy, having, orderBy, limit);
        return rawQueryWithFactory(cursorFactory, sql, selectionArgs, table, cancellationSignal);
    }

    private static String buildQuerySql(boolean distinct, String table, String[] columns, String where,
                                        String groupBy, String having, String orderBy, String limit) {
        StringBuilder sb = new StringBuilder(128);
        sb.append("SELECT ");
        if (distinct) sb.append("DISTINCT ");
        if (columns != null && columns.length > 0) {
            for (int i = 0; i < columns.length; i++) {
                if (i > 0) sb.append(", ");
                sb.append(columns[i]);
            }
        } else {
            sb.append('*');
        }
        sb.append(" FROM ").append(table);
        if (where != null && !where.isEmpty()) sb.append(" WHERE ").append(where);
        if (groupBy != null && !groupBy.isEmpty()) sb.append(" GROUP BY ").append(groupBy);
        if (having != null && !having.isEmpty()) sb.append(" HAVING ").append(having);
        if (orderBy != null && !orderBy.isEmpty()) sb.append(" ORDER BY ").append(orderBy);
        if (limit != null && !limit.isEmpty()) sb.append(" LIMIT ").append(limit);
        return sb.toString();
    }

    public Cursor rawQuery(String sql, String[] selectionArgs) {
        return rawQueryWithFactory(null, sql, selectionArgs, null, null);
    }

    public Cursor rawQuery(String sql, String[] selectionArgs, CancellationSignal cancellationSignal) {
        return rawQueryWithFactory(null, sql, selectionArgs, null, cancellationSignal);
    }

    public Cursor rawQueryWithFactory(CursorFactory cursorFactory, String sql,
                                      String[] selectionArgs, String editTable) {
        return rawQueryWithFactory(cursorFactory, sql, selectionArgs, editTable, null);
    }

    public Cursor rawQueryWithFactory(CursorFactory cursorFactory, String sql,
                                      String[] selectionArgs, String editTable,
                                      CancellationSignal cancellationSignal) {
        if (cancellationSignal != null) cancellationSignal.throwIfCanceled();
        CursorFactory cf = (cursorFactory != null) ? cursorFactory : mCursorFactory;
        if (cf != null) {
            final SQLiteQuery query = new SQLiteQuery(this, sql);
            if (selectionArgs != null && selectionArgs.length > 0) {
                query.bindAllArgsAsStrings(selectionArgs);
            }
            SQLiteCursorDriver driver = new SQLiteCursorDriver() {
                @Override
                public Cursor query(CursorFactory factory, String[] bindArgs) {
                    if (bindArgs != null) {
                        query.clearBindings();
                        query.bindAllArgsAsStrings(bindArgs);
                    }
                    return (factory != null) ? factory.newCursor(SQLiteDatabase.this, this, editTable, query)
                                             : new SQLiteCursor(this, editTable, query);
                }
                @Override public void cursorDeactivated() {}
                @Override public void cursorRequeried(Cursor cursor) {}
                @Override public void cursorClosed() {}
                @Override public void setBindArguments(String[] bindArgs) {
                    query.clearBindings();
                    query.bindAllArgsAsStrings(bindArgs);
                }
            };
            return cf.newCursor(this, driver, editTable, query);
        }
        return rawQueryMatrix(sql, selectionArgs);
    }

    public SQLiteStatement compileStatement(String sql) {
        return new SQLiteStatement(this, sql);
    }

    /* ---- Native Bridge Helpers ---- */

    MatrixCursor rawQueryMatrix(String sql, Object[] bindArgs) {
        mLock.lock();
        try {
            requireOpenLocked();
            return rawQueryLocked(sql, bindArgs);
        } finally {
            mLock.unlock();
        }
    }

    private MatrixCursor rawQueryLocked(String sql, Object[] bindArgs) {
        if (sql == null) return new MatrixCursor(new String[0], 0);
        PackedBinds pb = packBinds(bindArgs);
        String[] errOut = new String[1];
        byte[] blob = AfwSqlite.query(mHandle, sql, pb.types, pb.longs, pb.doubles, pb.objs, errOut);
        if (blob == null) {
            int ec = AfwSqlite.errcode(mHandle);
            throw mapSqliteException(ec, errOut[0], sql);
        }
        return decodeResultBlob(blob);
    }

    private void execNativeLocked(String sql, Object[] bindArgs, long[] outStats) {
        PackedBinds pb = packBinds(bindArgs);
        String[] errOut = new String[1];
        int rc = AfwSqlite.exec(mHandle, sql, pb.types, pb.longs, pb.doubles, pb.objs, outStats, errOut);
        if (rc != 0) {
            int ec = AfwSqlite.errcode(mHandle);
            throw mapSqliteException(ec != 0 ? ec : -rc, errOut[0], sql);
        }
    }

    private long querySingleLong(String sql, long fallback) {
        Cursor c = null;
        try {
            c = rawQueryMatrix(sql, null);
            if (c != null && c.moveToFirst() && c.getColumnCount() > 0 && !c.isNull(0)) {
                return c.getLong(0);
            }
            return fallback;
        } finally {
            if (c != null) c.close();
        }
    }

    private static PackedBinds packBinds(Object[] args) {
        if (args == null || args.length == 0) {
            return new PackedBinds(null, null, null, null);
        }
        int n = args.length;
        int[] types = new int[n];
        long[] longs = new long[n];
        double[] doubles = new double[n];
        Object[] objs = new Object[n];
        for (int i = 0; i < n; i++) {
            Object v = args[i];
            if (v == null) {
                types[i] = AfwSqlite.TYPE_NULL;
            } else if (v instanceof Boolean) {
                types[i] = AfwSqlite.TYPE_INT64;
                longs[i] = ((Boolean) v).booleanValue() ? 1L : 0L;
            } else if (v instanceof Byte || v instanceof Short || v instanceof Integer || v instanceof Long) {
                types[i] = AfwSqlite.TYPE_INT64;
                longs[i] = ((Number) v).longValue();
            } else if (v instanceof Float || v instanceof Double) {
                types[i] = AfwSqlite.TYPE_DOUBLE;
                doubles[i] = ((Number) v).doubleValue();
            } else if (v instanceof byte[]) {
                types[i] = AfwSqlite.TYPE_BLOB;
                objs[i] = v;
            } else {
                types[i] = AfwSqlite.TYPE_TEXT;
                objs[i] = v.toString().getBytes(StandardCharsets.UTF_8);
            }
        }
        return new PackedBinds(types, longs, doubles, objs);
    }

    private static int readLe32(byte[] b, int off) {
        return (b[off] & 0xFF)
             | ((b[off + 1] & 0xFF) << 8)
             | ((b[off + 2] & 0xFF) << 16)
             | ((b[off + 3] & 0xFF) << 24);
    }

    private static long readLe64(byte[] b, int off) {
        return ((long) (b[off] & 0xFF))
             | (((long) (b[off + 1] & 0xFF)) << 8)
             | (((long) (b[off + 2] & 0xFF)) << 16)
             | (((long) (b[off + 3] & 0xFF)) << 24)
             | (((long) (b[off + 4] & 0xFF)) << 32)
             | (((long) (b[off + 5] & 0xFF)) << 40)
             | (((long) (b[off + 6] & 0xFF)) << 48)
             | (((long) (b[off + 7] & 0xFF)) << 56);
    }

    private static MatrixCursor decodeResultBlob(byte[] blob) {
        int pos = 0;
        int len = blob.length;
        if (len < 8) return new MatrixCursor(new String[0], 0);
        int ncols = readLe32(blob, pos);
        pos += 4;
        if (ncols < 0 || ncols > 32768) return new MatrixCursor(new String[0], 0);
        String[] colNames = new String[ncols];
        for (int c = 0; c < ncols; c++) {
            if (pos + 4 > len) return new MatrixCursor(new String[0], 0);
            int nlen = readLe32(blob, pos);
            pos += 4;
            if (nlen < 0 || pos + nlen > len) return new MatrixCursor(new String[0], 0);
            colNames[c] = new String(blob, pos, nlen, StandardCharsets.UTF_8);
            pos += nlen;
        }
        if (pos + 4 > len) return new MatrixCursor(colNames, 0);
        int nrows = readLe32(blob, pos);
        pos += 4;
        if (nrows < 0) nrows = 0;

        MatrixCursor mc = new MatrixCursor(colNames, Math.min(nrows, 1024));
        Object[] row = new Object[ncols];
        for (int r = 0; r < nrows; r++) {
            for (int c = 0; c < ncols; c++) {
                if (pos >= len) return mc;
                int tag = blob[pos++] & 0xFF;
                if (tag == AfwSqlite.TYPE_NULL) {
                    row[c] = null;
                } else if (tag == AfwSqlite.TYPE_INT64) {
                    if (pos + 8 > len) return mc;
                    row[c] = Long.valueOf(readLe64(blob, pos));
                    pos += 8;
                } else if (tag == AfwSqlite.TYPE_DOUBLE) {
                    if (pos + 8 > len) return mc;
                    row[c] = Double.valueOf(Double.longBitsToDouble(readLe64(blob, pos)));
                    pos += 8;
                } else if (tag == AfwSqlite.TYPE_TEXT) {
                    if (pos + 4 > len) return mc;
                    int slen = readLe32(blob, pos);
                    pos += 4;
                    if (slen < 0 || pos + slen > len) return mc;
                    row[c] = new String(blob, pos, slen, StandardCharsets.UTF_8);
                    pos += slen;
                } else if (tag == AfwSqlite.TYPE_BLOB) {
                    if (pos + 4 > len) return mc;
                    int blen = readLe32(blob, pos);
                    pos += 4;
                    if (blen < 0 || pos + blen > len) return mc;
                    row[c] = Arrays.copyOfRange(blob, pos, pos + blen);
                    pos += blen;
                } else {
                    row[c] = null;
                }
            }
            mc.addRow(row);
        }
        return mc;
    }

    private static SQLiteException mapSqliteException(int errcode, String errmsg, String sql) {
        int code = Math.abs(errcode);
        int primary = code & 0xFF;
        String detail = (errmsg != null && !errmsg.isEmpty()) ? errmsg : ("SQLite error code " + code);
        if (sql != null && !sql.isEmpty()) {
            String snippet = sql.length() > 160 ? sql.substring(0, 160) + "..." : sql;
            detail = detail + " (code " + code + "): " + snippet;
        }
        switch (primary) {
            case 4:  return new SQLiteAbortException(detail);
            case 5:
            case 6:  return new SQLiteDatabaseLockedException(detail);
            case 8:  return new SQLiteReadOnlyDatabaseException(detail);
            case 10: return new SQLiteDiskIOException(detail);
            case 11:
            case 26: return new SQLiteDatabaseCorruptException(detail);
            case 13: return new SQLiteFullException(detail);
            case 14: return new SQLiteCantOpenDatabaseException(detail);
            case 19: return new SQLiteConstraintException(detail);
            case 21: return new SQLiteMisuseException(detail);
            case 101: return new SQLiteDoneException(detail);
            default: return new SQLiteException(detail);
        }
    }
}
