/*
 * sqlite_host.h - Real SQLite 3 host engine bridge for Android SQLiteDatabase.
 *
 * Exposes a thread-safe SYSV-ABI interface (__afw_sqlite_*) backed by official
 * SQLite 3 (sqlite3.c on Windows, libsqlite3 on Linux) with:
 * - Android custom collations (UNICODE, LOCALIZED, NOCASE)
 * - WAL mode, busy timeout, FULLMUTEX thread safety, SAVEPOINT nesting
 * - Packed binary result sets (preserving NULL/INT64/DOUBLE/UTF8/BLOB types)
 * - Extended SQLite error codes & messages for exact Android exception mapping
 * - Atomic zero-data-loss migration of legacy AFW "AFWS" binary DB files
 */
#ifndef AFW_SQLITE_HOST_H
#define AFW_SQLITE_HOST_H

#include <stdint.h>
#include "platform.h"

/* Open flags matching Android SQLiteDatabase constants */
#define AFW_SQL_OPEN_READONLY   0x00000001
#define AFW_SQL_OPEN_CREATE     0x10000000
#define AFW_SQL_OPEN_WAL        0x20000000

/* Typed bind parameter value */
#define AFW_SQL_VAL_NULL   0
#define AFW_SQL_VAL_INT64  1
#define AFW_SQL_VAL_DOUBLE 2
#define AFW_SQL_VAL_TEXT   3
#define AFW_SQL_VAL_BLOB   4

typedef struct {
    int32_t     type;
    int32_t     len;      /* byte length for TEXT or BLOB */
    int64_t     i64;      /* INT64 value */
    double      f64;      /* DOUBLE value */
    const void *ptr;      /* UTF-8 bytes or raw BLOB bytes */
} afw_sql_val;

SYSV int32_t afw_sqlite_open(const char *guest_path, int32_t flags,
                             char *err_buf, int32_t err_cap);
SYSV int32_t afw_sqlite_close(int32_t handle);
SYSV int32_t afw_sqlite_exec(int32_t handle, const char *sql,
                             const afw_sql_val *binds, int32_t nbinds,
                             int64_t *out_last_rowid, int32_t *out_changes,
                             char *err_buf, int32_t err_cap);
/* Executes SELECT / returning PRAGMA and returns a packed binary result buffer
 * (caller must release with afw_sqlite_free).
 * Format (little-endian):
 *   u32 ncols
 *   ncols * (u32 name_len + name_utf8_bytes)
 *   u32 nrows
 *   nrows * ncols * cell:
 *     u8 tag (0=NULL, 1=INT64[8B], 2=DOUBLE[8B], 3=TEXT[u32 len + bytes], 4=BLOB[u32 len + bytes])
 */
SYSV int32_t afw_sqlite_query(int32_t handle, const char *sql,
                              const afw_sql_val *binds, int32_t nbinds,
                              uint8_t **out_blob, int32_t *out_len,
                              char *err_buf, int32_t err_cap);
SYSV int32_t afw_sqlite_errcode(int32_t handle);
SYSV void    afw_sqlite_free(void *ptr);

#endif
