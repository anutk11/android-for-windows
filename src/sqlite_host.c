/*
 * sqlite_host.c - Real SQLite 3 host engine bridge for Android SQLiteDatabase.
 *
 * Uses official SQLite 3 (sqlite3.c amalgamation on Windows, libsqlite3 on Linux).
 * Zero Win32 calls live here (Rule 8): locks, path translation, UTF-8 fopen, and
 * atomic replace-rename go through src/platform.h.
 */
#include "sqlite_host.h"
#include "platform.h"

#include <ctype.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "sqlite3.h"

#define AFW_SQLITE_MAX_DBS 256
#define AFW_PERSIST_MAGIC   0x41465753u /* "AFWS" */
#define AFW_PERSIST_VER_MIN 1u
#define AFW_PERSIST_VER_MAX 2u
#define AFW_MAX_TABLES      2048u
#define AFW_MAX_COLS        1024u
#define AFW_MAX_ROWS        1000000u
#define AFW_MAX_STR_BYTES   (16u * 1024u * 1024u)

typedef struct {
    int      in_use;
    sqlite3 *db;
    int32_t  last_errcode;
} afw_sql_slot;

static afw_sql_slot g_dbs[AFW_SQLITE_MAX_DBS];

static void set_err(char *buf, int32_t cap, const char *msg) {
    if (!buf || cap <= 0) return;
    if (!msg) { buf[0] = '\0'; return; }
    snprintf(buf, (size_t)cap, "%s", msg);
}

/* Android UNICODE / LOCALIZED collation: ASCII case-folding + UTF-8 byte order. */
static int afw_unicode_collation(void *udp, int n1, const void *v1, int n2, const void *v2) {
    const unsigned char *a = (const unsigned char *)v1;
    const unsigned char *b = (const unsigned char *)v2;
    int n = n1 < n2 ? n1 : n2;
    int i;
    (void)udp;
    for (i = 0; i < n; i++) {
        unsigned char ca = a[i], cb = b[i];
        if (ca >= 'A' && ca <= 'Z') ca = (unsigned char)(ca + ('a' - 'A'));
        if (cb >= 'A' && cb <= 'Z') cb = (unsigned char)(cb + ('a' - 'A'));
        if (ca != cb) return (int)ca - (int)cb;
    }
    return n1 - n2;
}

static void register_android_collations(sqlite3 *db) {
    sqlite3_create_collation(db, "UNICODE", SQLITE_UTF8, NULL, afw_unicode_collation);
    sqlite3_create_collation(db, "LOCALIZED", SQLITE_UTF8, NULL, afw_unicode_collation);
}

/* ---- Growable byte buffer with overflow checks (Rule 8) ---- */
typedef struct {
    uint8_t *data;
    size_t   len;
    size_t   cap;
} byte_buf;

static int bb_reserve(byte_buf *b, size_t add) {
    size_t need, ncap;
    uint8_t *nd;
    if (add > SIZE_MAX - b->len) return -1;
    need = b->len + add;
    if (need <= b->cap) return 0;
    ncap = b->cap ? b->cap : 1024u;
    while (ncap < need) {
        if (ncap > SIZE_MAX / 2u) { ncap = need; break; }
        ncap *= 2u;
    }
    nd = (uint8_t *)realloc(b->data, ncap);
    if (!nd) return -1;
    b->data = nd;
    b->cap = ncap;
    return 0;
}

static int bb_put_u8(byte_buf *b, uint8_t v) {
    if (bb_reserve(b, 1u) != 0) return -1;
    b->data[b->len++] = v;
    return 0;
}

static int bb_put_u32(byte_buf *b, uint32_t v) {
    uint8_t t[4];
    t[0] = (uint8_t)(v & 0xFFu);
    t[1] = (uint8_t)((v >> 8) & 0xFFu);
    t[2] = (uint8_t)((v >> 16) & 0xFFu);
    t[3] = (uint8_t)((v >> 24) & 0xFFu);
    if (bb_reserve(b, 4u) != 0) return -1;
    memcpy(b->data + b->len, t, 4u);
    b->len += 4u;
    return 0;
}

static int bb_put_i64(byte_buf *b, int64_t v) {
    uint64_t u = (uint64_t)v;
    uint8_t t[8];
    int i;
    for (i = 0; i < 8; i++) t[i] = (uint8_t)((u >> (i * 8)) & 0xFFu);
    if (bb_reserve(b, 8u) != 0) return -1;
    memcpy(b->data + b->len, t, 8u);
    b->len += 8u;
    return 0;
}

static int bb_put_f64(byte_buf *b, double v) {
    uint64_t u = 0;
    memcpy(&u, &v, 8u);
    return bb_put_i64(b, (int64_t)u);
}

static int bb_put_bytes(byte_buf *b, const void *p, size_t n) {
    if (n == 0) return 0;
    if (bb_reserve(b, n) != 0) return -1;
    memcpy(b->data + b->len, p, n);
    b->len += n;
    return 0;
}

/* ---- Legacy "AFWS" binary DB reader & atomic SQLite 3 migrator ---- */
static int read_be32(FILE *f, uint32_t *out) {
    uint8_t b[4];
    if (fread(b, 1u, 4u, f) != 4u) return -1;
    *out = ((uint32_t)b[0] << 24) | ((uint32_t)b[1] << 16) |
           ((uint32_t)b[2] << 8)  |  (uint32_t)b[3];
    return 0;
}

static int read_be64(FILE *f, uint64_t *out) {
    uint8_t b[8];
    uint64_t v = 0;
    int i;
    if (fread(b, 1u, 8u, f) != 8u) return -1;
    for (i = 0; i < 8; i++) v = (v << 8) | (uint64_t)b[i];
    *out = v;
    return 0;
}

static int read_u8(FILE *f, uint8_t *out) {
    return fread(out, 1u, 1u, f) == 1u ? 0 : -1;
}

static char *read_be_str(FILE *f) {
    uint32_t len = 0;
    char *s;
    if (read_be32(f, &len) != 0 || len > AFW_MAX_STR_BYTES) return NULL;
    s = (char *)malloc((size_t)len + 1u);
    if (!s) return NULL;
    if (len > 0 && fread(s, 1u, (size_t)len, f) != (size_t)len) {
        free(s);
        return NULL;
    }
    s[len] = '\0';
    return s;
}

static int append_quoted_ident(byte_buf *sql, const char *ident) {
    const char *p;
    if (bb_put_u8(sql, '"') != 0) return -1;
    for (p = ident ? ident : ""; *p; p++) {
        if (*p == '"') {
            if (bb_put_u8(sql, '"') != 0) return -1;
        }
        if (bb_put_u8(sql, (uint8_t)*p) != 0) return -1;
    }
    return bb_put_u8(sql, '"');
}

static int append_cstr(byte_buf *b, const char *s) {
    return bb_put_bytes(b, s, strlen(s));
}

static int copy_file_utf8(const char *src_path, const char *dst_path) {
    FILE *in = (FILE *)afw_os_fopen_utf8(src_path, "rb");
    FILE *out = NULL;
    uint8_t buf[8192];
    size_t n;
    if (!in) return -1;
    out = (FILE *)afw_os_fopen_utf8(dst_path, "wb");
    if (!out) { fclose(in); return -1; }
    while ((n = fread(buf, 1u, sizeof buf, in)) > 0) {
        if (fwrite(buf, 1u, n, out) != n) {
            fclose(in);
            fclose(out);
            return -1;
        }
    }
    if (ferror(in) || fflush(out) != 0) {
        fclose(in);
        fclose(out);
        return -1;
    }
    fclose(in);
    fclose(out);
    return 0;
}

typedef struct {
    char   *name;
    uint8_t tag;
    int64_t i64;
    double  f64;
    char   *str;
    uint8_t *blob;
    uint32_t blen;
} afws_field;

static void free_afws_fields(afws_field *fields, uint32_t n) {
    uint32_t i;
    if (!fields) return;
    for (i = 0; i < n; i++) {
        free(fields[i].name);
        free(fields[i].str);
        free(fields[i].blob);
    }
    free(fields);
}

/* Detects legacy "AFWS" binary DB files and atomically migrates them to real SQLite 3
 * while preserving a backup copy at <host_path>.afws.bak. Returns 0 if not AFWS or
 * migration succeeded, -1 on migration error (leaving original file untouched). */
static int migrate_legacy_afws_if_needed(const char *host_path, char *err_buf, int32_t err_cap) {
    FILE *in = NULL;
    uint32_t magic = 0, pver = 0, user_ver = 0, ntables = 0, t;
    char bak_path[1200], tmp_path[1200];
    sqlite3 *dst = NULL;
    int ok = 0;

    if (!host_path || !host_path[0] || strcmp(host_path, ":memory:") == 0) return 0;
    in = (FILE *)afw_os_fopen_utf8(host_path, "rb");
    if (!in) return 0; /* file does not exist yet */
    if (read_be32(in, &magic) != 0 || magic != AFW_PERSIST_MAGIC) {
        fclose(in);
        return 0; /* already SQLite or empty */
    }
    if (read_be32(in, &pver) != 0 || pver < AFW_PERSIST_VER_MIN || pver > AFW_PERSIST_VER_MAX ||
        read_be32(in, &user_ver) != 0 || read_be32(in, &ntables) != 0 ||
        ntables > AFW_MAX_TABLES) {
        fclose(in);
        set_err(err_buf, err_cap, "corrupt legacy AFWS header");
        return -1;
    }

    if (snprintf(bak_path, sizeof bak_path, "%s.afws.bak", host_path) >= (int)sizeof bak_path ||
        snprintf(tmp_path, sizeof tmp_path, "%s.migrating.db", host_path) >= (int)sizeof tmp_path) {
        fclose(in);
        set_err(err_buf, err_cap, "migration path too long");
        return -1;
    }
    if (copy_file_utf8(host_path, bak_path) != 0) {
        fclose(in);
        set_err(err_buf, err_cap, "failed to create .afws.bak backup before migration");
        return -1;
    }
    (void)afw_os_unlink(tmp_path, 0);

    if (sqlite3_open_v2(tmp_path, &dst, SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE, NULL) != SQLITE_OK) {
        set_err(err_buf, err_cap, dst ? sqlite3_errmsg(dst) : "sqlite3_open_v2 failed during migration");
        goto cleanup;
    }
    register_android_collations(dst);
    if (sqlite3_exec(dst, "BEGIN IMMEDIATE;", NULL, NULL, NULL) != SQLITE_OK) {
        set_err(err_buf, err_cap, sqlite3_errmsg(dst));
        goto cleanup;
    }

    for (t = 0; t < ntables; t++) {
        char *tname = read_be_str(in);
        char *tpk = read_be_str(in);
        uint32_t ncols = 0, nrows = 0, c, r;
        byte_buf ddl = { NULL, 0, 0 };
        int pk_in_cols = 0;

        if (!tname || !tpk || read_be32(in, &ncols) != 0 || ncols > AFW_MAX_COLS) {
            free(tname); free(tpk);
            set_err(err_buf, err_cap, "corrupt AFWS table metadata");
            goto cleanup;
        }
        if (ncols > 0) {
            if (append_cstr(&ddl, "CREATE TABLE IF NOT EXISTS ") != 0 ||
                append_quoted_ident(&ddl, tname) != 0 ||
                append_cstr(&ddl, " (") != 0) {
                free(ddl.data); free(tname); free(tpk);
                goto cleanup;
            }
            for (c = 0; c < ncols; c++) {
                char *cname = read_be_str(in);
                char *ctype = read_be_str(in);
                uint8_t notnull = 0, cpk = 0;
                char *dflt = NULL;
                int fail = (!cname || !ctype || read_u8(in, &notnull) != 0 ||
                            read_u8(in, &cpk) != 0 || (dflt = read_be_str(in)) == NULL);
                if (!fail) {
                    if (c > 0 && append_cstr(&ddl, ", ") != 0) fail = 1;
                    if (!fail && append_quoted_ident(&ddl, cname) != 0) fail = 1;
                    if (!fail && ctype[0]) {
                        if (append_cstr(&ddl, " ") != 0 || append_cstr(&ddl, ctype) != 0) fail = 1;
                    }
                    if (!fail && notnull && append_cstr(&ddl, " NOT NULL") != 0) fail = 1;
                    if (!fail && cpk) {
                        pk_in_cols++;
                        if (pk_in_cols == 1 && append_cstr(&ddl, " PRIMARY KEY") != 0) fail = 1;
                    }
                }
                free(cname); free(ctype); free(dflt);
                if (fail) { free(ddl.data); free(tname); free(tpk); goto cleanup; }
            }
            if (append_cstr(&ddl, ");") != 0 || bb_put_u8(&ddl, 0) != 0) {
                free(ddl.data); free(tname); free(tpk);
                goto cleanup;
            }
            if (sqlite3_exec(dst, (const char *)ddl.data, NULL, NULL, NULL) != SQLITE_OK) {
                set_err(err_buf, err_cap, sqlite3_errmsg(dst));
                free(ddl.data); free(tname); free(tpk);
                goto cleanup;
            }
            free(ddl.data);
        }

        if (read_be32(in, &nrows) != 0 || nrows > AFW_MAX_ROWS) {
            free(tname); free(tpk);
            set_err(err_buf, err_cap, "corrupt AFWS row count");
            goto cleanup;
        }
        for (r = 0; r < nrows; r++) {
            uint32_t nf = 0, f;
            afws_field *fields = NULL;
            byte_buf ins = { NULL, 0, 0 };
            sqlite3_stmt *st = NULL;
            if (read_be32(in, &nf) != 0 || nf > AFW_MAX_COLS) {
                free(tname); free(tpk);
                goto cleanup;
            }
            if (nf == 0) continue;
            fields = (afws_field *)calloc((size_t)nf, sizeof(afws_field));
            if (!fields) { free(tname); free(tpk); goto cleanup; }
            for (f = 0; f < nf; f++) {
                fields[f].name = read_be_str(in);
                if (!fields[f].name || read_u8(in, &fields[f].tag) != 0) {
                    free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup;
                }
                if (fields[f].tag == 0) {
                    /* NULL */
                } else if (fields[f].tag == 1) {
                    uint64_t u = 0;
                    if (read_be64(in, &u) != 0) { free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup; }
                    fields[f].i64 = (int64_t)u;
                } else if (fields[f].tag == 2) {
                    uint64_t u = 0;
                    if (read_be64(in, &u) != 0) { free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup; }
                    memcpy(&fields[f].f64, &u, 8u);
                } else if (fields[f].tag == 3) {
                    fields[f].str = read_be_str(in);
                    if (!fields[f].str) { free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup; }
                } else if (fields[f].tag == 4) {
                    if (read_be32(in, &fields[f].blen) != 0 || fields[f].blen > AFW_MAX_STR_BYTES) {
                        free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup;
                    }
                    fields[f].blob = (uint8_t *)malloc(fields[f].blen ? (size_t)fields[f].blen : 1u);
                    if (!fields[f].blob || (fields[f].blen > 0 && fread(fields[f].blob, 1u, (size_t)fields[f].blen, in) != (size_t)fields[f].blen)) {
                        free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup;
                    }
                } else {
                    free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup;
                }
            }

            if (ncols == 0 && r == 0) {
                /* Table had rows without explicit schema: infer columns dynamically */
                byte_buf iddl = { NULL, 0, 0 };
                int dfail = (append_cstr(&iddl, "CREATE TABLE IF NOT EXISTS ") != 0 ||
                             append_quoted_ident(&iddl, tname) != 0 ||
                             append_cstr(&iddl, " (") != 0);
                for (f = 0; !dfail && f < nf; f++) {
                    if (f > 0 && append_cstr(&iddl, ", ") != 0) dfail = 1;
                    if (!dfail && append_quoted_ident(&iddl, fields[f].name) != 0) dfail = 1;
                }
                if (!dfail && (append_cstr(&iddl, ");") != 0 || bb_put_u8(&iddl, 0) != 0)) dfail = 1;
                if (dfail || sqlite3_exec(dst, (const char *)iddl.data, NULL, NULL, NULL) != SQLITE_OK) {
                    free(iddl.data); free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup;
                }
                free(iddl.data);
            }

            if (append_cstr(&ins, "INSERT INTO ") != 0 ||
                append_quoted_ident(&ins, tname) != 0 ||
                append_cstr(&ins, " (") != 0) {
                free(ins.data); free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup;
            }
            for (f = 0; f < nf; f++) {
                if ((f > 0 && append_cstr(&ins, ", ") != 0) ||
                    append_quoted_ident(&ins, fields[f].name) != 0) {
                    free(ins.data); free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup;
                }
            }
            if (append_cstr(&ins, ") VALUES (") != 0) {
                free(ins.data); free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup;
            }
            for (f = 0; f < nf; f++) {
                if (append_cstr(&ins, f > 0 ? ", ?" : "?") != 0) {
                    free(ins.data); free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup;
                }
            }
            if (append_cstr(&ins, ");") != 0 || bb_put_u8(&ins, 0) != 0) {
                free(ins.data); free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup;
            }

            if (sqlite3_prepare_v2(dst, (const char *)ins.data, -1, &st, NULL) != SQLITE_OK) {
                set_err(err_buf, err_cap, sqlite3_errmsg(dst));
                free(ins.data); free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup;
            }
            free(ins.data);
            for (f = 0; f < nf; f++) {
                int idx = (int)f + 1;
                if (fields[f].tag == 0) sqlite3_bind_null(st, idx);
                else if (fields[f].tag == 1) sqlite3_bind_int64(st, idx, fields[f].i64);
                else if (fields[f].tag == 2) sqlite3_bind_double(st, idx, fields[f].f64);
                else if (fields[f].tag == 3) sqlite3_bind_text(st, idx, fields[f].str, -1, SQLITE_TRANSIENT);
                else if (fields[f].tag == 4) sqlite3_bind_blob(st, idx, fields[f].blob, (int)fields[f].blen, SQLITE_TRANSIENT);
            }
            if (sqlite3_step(st) != SQLITE_DONE) {
                set_err(err_buf, err_cap, sqlite3_errmsg(dst));
                sqlite3_finalize(st);
                free_afws_fields(fields, nf); free(tname); free(tpk); goto cleanup;
            }
            sqlite3_finalize(st);
            free_afws_fields(fields, nf);
        }
        free(tname);
        free(tpk);
    }

    {
        char vpragma[64];
        snprintf(vpragma, sizeof vpragma, "PRAGMA user_version = %u;", user_ver);
        if (sqlite3_exec(dst, vpragma, NULL, NULL, NULL) != SQLITE_OK ||
            sqlite3_exec(dst, "COMMIT;", NULL, NULL, NULL) != SQLITE_OK) {
            set_err(err_buf, err_cap, sqlite3_errmsg(dst));
            goto cleanup;
        }
    }
    /* Verify integrity_check == "ok" before swapping */
    {
        sqlite3_stmt *chk = NULL;
        int chk_ok = 0;
        if (sqlite3_prepare_v2(dst, "PRAGMA integrity_check;", -1, &chk, NULL) == SQLITE_OK) {
            if (sqlite3_step(chk) == SQLITE_ROW) {
                const unsigned char *txt = sqlite3_column_text(chk, 0);
                if (txt && strcmp((const char *)txt, "ok") == 0) chk_ok = 1;
            }
            sqlite3_finalize(chk);
        }
        if (!chk_ok) {
            set_err(err_buf, err_cap, "migrated SQLite DB failed integrity_check");
            goto cleanup;
        }
    }
    sqlite3_close(dst);
    dst = NULL;
    fclose(in);
    in = NULL;

    if (afw_os_rename_replace(tmp_path, host_path) != 0) {
        set_err(err_buf, err_cap, "failed to atomically replace legacy DB with migrated SQLite DB");
        goto cleanup;
    }
    ok = 1;

cleanup:
    if (dst) sqlite3_close(dst);
    if (in) fclose(in);
    if (!ok) (void)afw_os_unlink(tmp_path, 0);
    return ok ? 0 : -1;
}

static int bind_all(sqlite3_stmt *st, const afw_sql_val *binds, int32_t nbinds) {
    int32_t i;
    int rc = SQLITE_OK;
    if (!binds || nbinds <= 0) return SQLITE_OK;
    for (i = 0; i < nbinds; i++) {
        int idx = (int)i + 1;
        const afw_sql_val *v = &binds[i];
        switch (v->type) {
        case AFW_SQL_VAL_NULL:
            rc = sqlite3_bind_null(st, idx);
            break;
        case AFW_SQL_VAL_INT64:
            rc = sqlite3_bind_int64(st, idx, v->i64);
            break;
        case AFW_SQL_VAL_DOUBLE:
            rc = sqlite3_bind_double(st, idx, v->f64);
            break;
        case AFW_SQL_VAL_TEXT:
            rc = sqlite3_bind_text(st, idx, v->ptr ? (const char *)v->ptr : "",
                                   v->len >= 0 ? (int)v->len : -1, SQLITE_TRANSIENT);
            break;
        case AFW_SQL_VAL_BLOB:
            rc = sqlite3_bind_blob(st, idx, v->ptr ? v->ptr : "",
                                   v->len >= 0 ? (int)v->len : 0, SQLITE_TRANSIENT);
            break;
        default:
            rc = SQLITE_MISUSE;
            break;
        }
        if (rc != SQLITE_OK) return rc;
    }
    return SQLITE_OK;
}

SYSV int32_t afw_sqlite_open(const char *guest_path, int32_t flags,
                             char *err_buf, int32_t err_cap) {
    char host_path[1024];
    int sflags = SQLITE_OPEN_FULLMUTEX;
    sqlite3 *db = NULL;
    int rc, i, slot = -1;

    set_err(err_buf, err_cap, "");
    if (!guest_path || !guest_path[0] || strcmp(guest_path, ":memory:") == 0) {
        snprintf(host_path, sizeof host_path, ":memory:");
    } else if (afw_os_resolve_guest_path(guest_path, host_path, sizeof host_path) != 0) {
        set_err(err_buf, err_cap, "failed to resolve database path");
        return -SQLITE_CANTOPEN;
    }

    if (flags & AFW_SQL_OPEN_READONLY) {
        sflags |= SQLITE_OPEN_READONLY;
    } else {
        sflags |= SQLITE_OPEN_READWRITE;
        if (flags & AFW_SQL_OPEN_CREATE) sflags |= SQLITE_OPEN_CREATE;
    }

    if (!(flags & AFW_SQL_OPEN_READONLY)) {
        if (migrate_legacy_afws_if_needed(host_path, err_buf, err_cap) != 0) {
            return -SQLITE_CORRUPT;
        }
    }

    rc = sqlite3_open_v2(host_path, &db, sflags, NULL);
    if (rc != SQLITE_OK || !db) {
        set_err(err_buf, err_cap, db ? sqlite3_errmsg(db) : "sqlite3_open_v2 failed");
        if (db) sqlite3_close(db);
        return -(rc ? rc : SQLITE_CANTOPEN);
    }

    sqlite3_busy_timeout(db, 5000);
    register_android_collations(db);
    if ((flags & AFW_SQL_OPEN_WAL) && !(flags & AFW_SQL_OPEN_READONLY) &&
        strcmp(host_path, ":memory:") != 0) {
        (void)sqlite3_exec(db, "PRAGMA journal_mode=WAL; PRAGMA synchronous=NORMAL;", NULL, NULL, NULL);
    }

    afw_sqlite_lock();
    for (i = 0; i < AFW_SQLITE_MAX_DBS; i++) {
        if (!g_dbs[i].in_use) {
            g_dbs[i].in_use = 1;
            g_dbs[i].db = db;
            g_dbs[i].last_errcode = SQLITE_OK;
            slot = i + 1;
            break;
        }
    }
    afw_sqlite_unlock();

    if (slot < 0) {
        sqlite3_close(db);
        set_err(err_buf, err_cap, "too many open SQLite databases");
        return -SQLITE_NOMEM;
    }
    return slot;
}

static sqlite3 *get_db_locked(int32_t handle) {
    if (handle < 1 || handle > AFW_SQLITE_MAX_DBS) return NULL;
    if (!g_dbs[handle - 1].in_use) return NULL;
    return g_dbs[handle - 1].db;
}

SYSV int32_t afw_sqlite_close(int32_t handle) {
    sqlite3 *db = NULL;
    int rc;
    afw_sqlite_lock();
    if (handle >= 1 && handle <= AFW_SQLITE_MAX_DBS && g_dbs[handle - 1].in_use) {
        db = g_dbs[handle - 1].db;
        g_dbs[handle - 1].in_use = 0;
        g_dbs[handle - 1].db = NULL;
        g_dbs[handle - 1].last_errcode = SQLITE_OK;
    }
    afw_sqlite_unlock();
    if (!db) return -SQLITE_MISUSE;
    rc = sqlite3_close_v2(db);
    return rc == SQLITE_OK ? 0 : -rc;
}

SYSV int32_t afw_sqlite_errcode(int32_t handle) {
    int32_t ec = SQLITE_MISUSE;
    afw_sqlite_lock();
    if (handle >= 1 && handle <= AFW_SQLITE_MAX_DBS && g_dbs[handle - 1].in_use) {
        ec = g_dbs[handle - 1].last_errcode;
    }
    afw_sqlite_unlock();
    return ec;
}

SYSV int32_t afw_sqlite_exec(int32_t handle, const char *sql,
                             const afw_sql_val *binds, int32_t nbinds,
                             int64_t *out_last_rowid, int32_t *out_changes,
                             char *err_buf, int32_t err_cap) {
    sqlite3 *db;
    const char *cur;
    int rc = SQLITE_OK;
    int first = 1;

    set_err(err_buf, err_cap, "");
    if (!sql) return -SQLITE_MISUSE;

    afw_sqlite_lock();
    db = get_db_locked(handle);
    if (!db) {
        afw_sqlite_unlock();
        set_err(err_buf, err_cap, "database is closed");
        return -SQLITE_MISUSE;
    }

    cur = sql;
    while (cur && *cur) {
        sqlite3_stmt *st = NULL;
        const char *tail = NULL;
        rc = sqlite3_prepare_v2(db, cur, -1, &st, &tail);
        if (rc != SQLITE_OK) {
            g_dbs[handle - 1].last_errcode = sqlite3_extended_errcode(db);
            set_err(err_buf, err_cap, sqlite3_errmsg(db));
            afw_sqlite_unlock();
            return -rc;
        }
        if (st) {
            if (first && binds && nbinds > 0) {
                rc = bind_all(st, binds, nbinds);
                if (rc != SQLITE_OK) {
                    g_dbs[handle - 1].last_errcode = sqlite3_extended_errcode(db);
                    set_err(err_buf, err_cap, sqlite3_errmsg(db));
                    sqlite3_finalize(st);
                    afw_sqlite_unlock();
                    return -rc;
                }
            }
            first = 0;
            do {
                rc = sqlite3_step(st);
            } while (rc == SQLITE_ROW);
            if (rc != SQLITE_DONE) {
                g_dbs[handle - 1].last_errcode = sqlite3_extended_errcode(db);
                set_err(err_buf, err_cap, sqlite3_errmsg(db));
                sqlite3_finalize(st);
                afw_sqlite_unlock();
                return -rc;
            }
            sqlite3_finalize(st);
        }
        if (!tail || tail == cur) break;
        cur = tail;
    }

    if (out_last_rowid) *out_last_rowid = (int64_t)sqlite3_last_insert_rowid(db);
    if (out_changes)    *out_changes    = (int32_t)sqlite3_changes(db);
    g_dbs[handle - 1].last_errcode = SQLITE_OK;
    afw_sqlite_unlock();
    return 0;
}

SYSV int32_t afw_sqlite_query(int32_t handle, const char *sql,
                              const afw_sql_val *binds, int32_t nbinds,
                              uint8_t **out_blob, int32_t *out_len,
                              char *err_buf, int32_t err_cap) {
    sqlite3 *db;
    sqlite3_stmt *st = NULL;
    byte_buf bb = { NULL, 0, 0 };
    int rc, ncols, c;
    size_t nrows_pos;
    uint32_t nrows = 0;

    set_err(err_buf, err_cap, "");
    if (out_blob) *out_blob = NULL;
    if (out_len)  *out_len  = 0;
    if (!sql || !out_blob || !out_len) return -SQLITE_MISUSE;

    afw_sqlite_lock();
    db = get_db_locked(handle);
    if (!db) {
        afw_sqlite_unlock();
        set_err(err_buf, err_cap, "database is closed");
        return -SQLITE_MISUSE;
    }

    rc = sqlite3_prepare_v2(db, sql, -1, &st, NULL);
    if (rc != SQLITE_OK) {
        g_dbs[handle - 1].last_errcode = sqlite3_extended_errcode(db);
        set_err(err_buf, err_cap, sqlite3_errmsg(db));
        afw_sqlite_unlock();
        return -rc;
    }
    if (!st) {
        /* Empty / comment-only SQL */
        if (bb_put_u32(&bb, 0u) != 0 || bb_put_u32(&bb, 0u) != 0) {
            free(bb.data);
            afw_sqlite_unlock();
            return -SQLITE_NOMEM;
        }
        *out_blob = bb.data;
        *out_len = (int32_t)bb.len;
        g_dbs[handle - 1].last_errcode = SQLITE_OK;
        afw_sqlite_unlock();
        return 0;
    }

    if (binds && nbinds > 0) {
        rc = bind_all(st, binds, nbinds);
        if (rc != SQLITE_OK) {
            g_dbs[handle - 1].last_errcode = sqlite3_extended_errcode(db);
            set_err(err_buf, err_cap, sqlite3_errmsg(db));
            sqlite3_finalize(st);
            afw_sqlite_unlock();
            return -rc;
        }
    }

    ncols = sqlite3_column_count(st);
    if (ncols < 0) ncols = 0;
    if (bb_put_u32(&bb, (uint32_t)ncols) != 0) goto oom;
    for (c = 0; c < ncols; c++) {
        const char *cn = sqlite3_column_name(st, c);
        size_t nlen = cn ? strlen(cn) : 0u;
        if (bb_put_u32(&bb, (uint32_t)nlen) != 0 ||
            bb_put_bytes(&bb, cn ? cn : "", nlen) != 0) goto oom;
    }
    nrows_pos = bb.len;
    if (bb_put_u32(&bb, 0u) != 0) goto oom; /* placeholder for nrows */

    while ((rc = sqlite3_step(st)) == SQLITE_ROW) {
        nrows++;
        for (c = 0; c < ncols; c++) {
            int ct = sqlite3_column_type(st, c);
            if (ct == SQLITE_NULL) {
                if (bb_put_u8(&bb, AFW_SQL_VAL_NULL) != 0) goto oom;
            } else if (ct == SQLITE_INTEGER) {
                if (bb_put_u8(&bb, AFW_SQL_VAL_INT64) != 0 ||
                    bb_put_i64(&bb, (int64_t)sqlite3_column_int64(st, c)) != 0) goto oom;
            } else if (ct == SQLITE_FLOAT) {
                if (bb_put_u8(&bb, AFW_SQL_VAL_DOUBLE) != 0 ||
                    bb_put_f64(&bb, sqlite3_column_double(st, c)) != 0) goto oom;
            } else if (ct == SQLITE_BLOB) {
                int blen = sqlite3_column_bytes(st, c);
                const void *bp = sqlite3_column_blob(st, c);
                if (blen < 0) blen = 0;
                if (bb_put_u8(&bb, AFW_SQL_VAL_BLOB) != 0 ||
                    bb_put_u32(&bb, (uint32_t)blen) != 0 ||
                    bb_put_bytes(&bb, bp, (size_t)blen) != 0) goto oom;
            } else {
                int slen = sqlite3_column_bytes(st, c);
                const unsigned char *sp = sqlite3_column_text(st, c);
                if (slen < 0) slen = 0;
                if (bb_put_u8(&bb, AFW_SQL_VAL_TEXT) != 0 ||
                    bb_put_u32(&bb, (uint32_t)slen) != 0 ||
                    bb_put_bytes(&bb, sp, (size_t)slen) != 0) goto oom;
            }
        }
    }

    if (rc != SQLITE_DONE) {
        g_dbs[handle - 1].last_errcode = sqlite3_extended_errcode(db);
        set_err(err_buf, err_cap, sqlite3_errmsg(db));
        sqlite3_finalize(st);
        free(bb.data);
        afw_sqlite_unlock();
        return -rc;
    }

    sqlite3_finalize(st);
    if (bb.len > (size_t)INT32_MAX) {
        free(bb.data);
        afw_sqlite_unlock();
        return -SQLITE_NOMEM;
    }
    bb.data[nrows_pos + 0] = (uint8_t)(nrows & 0xFFu);
    bb.data[nrows_pos + 1] = (uint8_t)((nrows >> 8) & 0xFFu);
    bb.data[nrows_pos + 2] = (uint8_t)((nrows >> 16) & 0xFFu);
    bb.data[nrows_pos + 3] = (uint8_t)((nrows >> 24) & 0xFFu);
    *out_blob = bb.data;
    *out_len = (int32_t)bb.len;
    g_dbs[handle - 1].last_errcode = SQLITE_OK;
    afw_sqlite_unlock();
    return 0;

oom:
    sqlite3_finalize(st);
    free(bb.data);
    g_dbs[handle - 1].last_errcode = SQLITE_NOMEM;
    set_err(err_buf, err_cap, "out of memory serializing SQLite query");
    afw_sqlite_unlock();
    return -SQLITE_NOMEM;
}

SYSV void afw_sqlite_free(void *ptr) {
    free(ptr);
}
