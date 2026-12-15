package com.afw;

/**
 * Native bridge to AFW's host real SQLite 3 engine (src/sqlite_host.c).
 * Registered via JNI RegisterNatives in test/afw_apk_launcher.cpp.
 */
public final class AfwSqlite {
    public static final int OPEN_READONLY = 0x00000001;
    public static final int OPEN_CREATE   = 0x10000000;
    public static final int OPEN_WAL      = 0x20000000;

    public static final int TYPE_NULL   = 0;
    public static final int TYPE_INT64  = 1;
    public static final int TYPE_DOUBLE = 2;
    public static final int TYPE_TEXT   = 3;
    public static final int TYPE_BLOB   = 4;

    private AfwSqlite() {}

    /** Opens a SQLite DB. Returns handle > 0 on success, or negative SQLite error code. */
    public static native int open(String path, int flags, String[] errOut);

    /** Closes handle. Returns 0 on success. */
    public static native int close(int handle);

    /**
     * Executes SQL with typed bind arguments.
     * bindObjs holds UTF-8 byte[] for TYPE_TEXT and raw byte[] for TYPE_BLOB.
     * outStats (optional, len >= 2): [0] = last_insert_rowid, [1] = changes.
     * Returns 0 on success, or negative SQLite error code.
     */
    public static native int exec(int handle, String sql,
                                  int[] bindTypes, long[] bindLongs, double[] bindDoubles, Object[] bindObjs,
                                  long[] outStats, String[] errOut);

    /**
     * Executes SELECT / returning PRAGMA with typed bind arguments.
     * Returns packed little-endian binary result set on success, or null on error.
     */
    public static native byte[] query(int handle, String sql,
                                      int[] bindTypes, long[] bindLongs, double[] bindDoubles, Object[] bindObjs,
                                      String[] errOut);

    /** Returns the last extended SQLite error code for handle. */
    public static native int errcode(int handle);
}
