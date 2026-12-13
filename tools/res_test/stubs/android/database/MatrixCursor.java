package android.database;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.List;

public class MatrixCursor implements Cursor {
    private final String[] mCols;
    private final List<Object[]> mRows = new ArrayList<>();
    private int mPos = -1;
    private boolean mClosed;

    public MatrixCursor(String[] columnNames) {
        mCols = columnNames != null ? columnNames : new String[0];
    }

    public void addRow(Object[] columnValues) {
        mRows.add(columnValues != null ? columnValues : new Object[mCols.length]);
    }

    @Override public int getCount() { return mRows.size(); }
    @Override public int getPosition() { return mPos; }
    @Override public boolean move(int offset) { return moveToPosition(mPos + offset); }
    @Override public boolean moveToPosition(int position) {
        if (position < 0 || position >= mRows.size()) { mPos = position < 0 ? -1 : mRows.size(); return false; }
        mPos = position;
        return true;
    }
    @Override public boolean moveToFirst() { return moveToPosition(0); }
    @Override public boolean moveToLast() { return moveToPosition(mRows.size() - 1); }
    @Override public boolean moveToNext() { return moveToPosition(mPos + 1); }
    @Override public boolean moveToPrevious() { return moveToPosition(mPos - 1); }
    @Override public boolean isFirst() { return mPos == 0 && !mRows.isEmpty(); }
    @Override public boolean isLast() { return mPos == mRows.size() - 1 && !mRows.isEmpty(); }
    @Override public boolean isBeforeFirst() { return mPos < 0; }
    @Override public boolean isAfterLast() { return mPos >= mRows.size(); }
    @Override public int getColumnIndex(String columnName) {
        for (int i = 0; i < mCols.length; i++) if (mCols[i].equals(columnName)) return i;
        return -1;
    }
    @Override public int getColumnIndexOrThrow(String columnName) {
        int idx = getColumnIndex(columnName);
        if (idx < 0) throw new IllegalArgumentException(columnName);
        return idx;
    }
    @Override public String getColumnName(int columnIndex) { return mCols[columnIndex]; }
    @Override public String[] getColumnNames() { return mCols; }
    @Override public int getColumnCount() { return mCols.length; }
    private Object val(int c) { return mRows.get(mPos)[c]; }
    @Override public byte[] getBlob(int c) { return (byte[]) val(c); }
    @Override public String getString(int c) { Object v = val(c); return v != null ? v.toString() : null; }
    @Override public void copyStringToBuffer(int c, CharArrayBuffer b) {}
    @Override public short getShort(int c) { return ((Number) val(c)).shortValue(); }
    @Override public int getInt(int c) { return ((Number) val(c)).intValue(); }
    @Override public long getLong(int c) { return ((Number) val(c)).longValue(); }
    @Override public float getFloat(int c) { return ((Number) val(c)).floatValue(); }
    @Override public double getDouble(int c) { return ((Number) val(c)).doubleValue(); }
    @Override public int getType(int c) { return FIELD_TYPE_INTEGER; }
    @Override public boolean isNull(int c) { return val(c) == null; }
    @Override public void deactivate() {}
    @Override public boolean requery() { return true; }
    @Override public void close() { mClosed = true; }
    @Override public boolean isClosed() { return mClosed; }
    @Override public void registerContentObserver(ContentObserver o) {}
    @Override public void unregisterContentObserver(ContentObserver o) {}
    @Override public void registerDataSetObserver(DataSetObserver o) {}
    @Override public void unregisterDataSetObserver(DataSetObserver o) {}
    @Override public void setNotificationUri(ContentResolver cr, Uri uri) {}
    @Override public Uri getNotificationUri() { return null; }
    @Override public boolean getWantsAllOnMoveCalls() { return false; }
    @Override public void setExtras(Bundle extras) {}
    @Override public Bundle getExtras() { return new Bundle(); }
    @Override public Bundle respond(Bundle extras) { return new Bundle(); }
}
