package android.database.sqlite;

import android.database.AbstractWindowedCursor;
import android.database.CharArrayBuffer;
import android.database.CursorIndexOutOfBoundsException;
import android.database.CursorWindow;
import android.database.MatrixCursor;

/**
 * Real SQLite-backed SQLiteCursor extending AbstractWindowedCursor so AndroidX Room /
 * FrameworkSQLiteDatabase and custom CursorFactory implementations work seamlessly
 * with bound SQLiteQuery parameters.
 */
public class SQLiteCursor extends AbstractWindowedCursor {
    private final SQLiteCursorDriver mDriver;
    private final String mEditTable;
    private final SQLiteQuery mQuery;
    private MatrixCursor mDelegate;

    public SQLiteCursor(SQLiteDatabase db, SQLiteCursorDriver driver, String editTable, SQLiteQuery query) {
        this(driver, editTable, query);
    }

    public SQLiteCursor(SQLiteCursorDriver driver, String editTable, SQLiteQuery query) {
        if (query == null) {
            throw new IllegalArgumentException("query object cannot be null");
        }
        mDriver = driver;
        mEditTable = editTable;
        mQuery = query;
    }

    public SQLiteDatabase getDatabase() {
        return mQuery != null ? mQuery.mDb : null;
    }

    private MatrixCursor ensureExecuted() {
        if (mDelegate == null) {
            if (mQuery != null && mQuery.mDb != null) {
                mDelegate = mQuery.mDb.rawQueryMatrix(mQuery.mSql, mQuery.toBindArray());
            } else {
                mDelegate = new MatrixCursor(new String[0], 0);
            }
        }
        return mDelegate;
    }

    private MatrixCursor synced() {
        checkPosition();
        MatrixCursor mc = ensureExecuted();
        if (mc.getPosition() != mPos) {
            mc.moveToPosition(mPos);
        }
        return mc;
    }

    @Override
    protected void checkPosition() {
        int count = getCount();
        if (mPos < 0 || mPos >= count) {
            throw new CursorIndexOutOfBoundsException(mPos, count);
        }
    }

    @Override
    public boolean onMove(int oldPosition, int newPosition) {
        return ensureExecuted().moveToPosition(newPosition);
    }

    @Override
    public int getCount() {
        return ensureExecuted().getCount();
    }

    @Override
    public String[] getColumnNames() {
        return ensureExecuted().getColumnNames();
    }

    @Override
    public int getColumnIndex(String columnName) {
        if (columnName == null) return -1;
        MatrixCursor mc = ensureExecuted();
        int idx = mc.getColumnIndex(columnName);
        if (idx >= 0) return idx;
        int period = columnName.lastIndexOf('.');
        if (period != -1) {
            idx = mc.getColumnIndex(columnName.substring(period + 1));
            if (idx >= 0) return idx;
        }
        return -1;
    }

    @Override
    public byte[] getBlob(int columnIndex) {
        return synced().getBlob(columnIndex);
    }

    @Override
    public String getString(int columnIndex) {
        return synced().getString(columnIndex);
    }

    @Override
    public void copyStringToBuffer(int columnIndex, CharArrayBuffer buffer) {
        synced().copyStringToBuffer(columnIndex, buffer);
    }

    @Override
    public short getShort(int columnIndex) {
        return synced().getShort(columnIndex);
    }

    @Override
    public int getInt(int columnIndex) {
        return synced().getInt(columnIndex);
    }

    @Override
    public long getLong(int columnIndex) {
        return synced().getLong(columnIndex);
    }

    @Override
    public float getFloat(int columnIndex) {
        return synced().getFloat(columnIndex);
    }

    @Override
    public double getDouble(int columnIndex) {
        return synced().getDouble(columnIndex);
    }

    @Override
    public boolean isNull(int columnIndex) {
        return synced().isNull(columnIndex);
    }

    @Override
    public int getType(int columnIndex) {
        return synced().getType(columnIndex);
    }

    @Override
    public boolean isBlob(int columnIndex) {
        return getType(columnIndex) == FIELD_TYPE_BLOB;
    }

    @Override
    public boolean isString(int columnIndex) {
        return getType(columnIndex) == FIELD_TYPE_STRING;
    }

    @Override
    public boolean isLong(int columnIndex) {
        return getType(columnIndex) == FIELD_TYPE_INTEGER;
    }

    @Override
    public boolean isFloat(int columnIndex) {
        return getType(columnIndex) == FIELD_TYPE_FLOAT;
    }

    @Override
    public void setWindow(CursorWindow window) {
        mWindow = window;
    }

    public void setSelectionArguments(String[] selectionArgs) {
        if (mQuery != null) {
            mQuery.clearBindings();
            mQuery.bindAllArgsAsStrings(selectionArgs);
        }
        if (mDriver != null) {
            mDriver.setBindArguments(selectionArgs);
        }
    }

    public void setFillWindowForwardOnly(boolean fillWindowForwardOnly) {
        // No-op: full result window is already materialized by real SQLite.
    }

    @Override
    public void deactivate() {
        super.deactivate();
        if (mDriver != null) mDriver.cursorDeactivated();
    }

    @Override
    public boolean requery() {
        if (isClosed()) return false;
        if (mDelegate != null) {
            mDelegate.close();
            mDelegate = null;
        }
        ensureExecuted();
        if (mDriver != null) mDriver.cursorRequeried(this);
        return super.requery();
    }

    @Override
    public void close() {
        super.close();
        if (mDelegate != null) {
            mDelegate.close();
            mDelegate = null;
        }
        if (mQuery != null) mQuery.close();
        if (mDriver != null) mDriver.cursorClosed();
    }
}
