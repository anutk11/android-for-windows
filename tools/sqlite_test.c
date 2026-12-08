/*
 * sqlite_test.c - Host unit tests for src/sqlite_host.c (real SQLite 3 engine,
 * Android collations, nullif/CTE/trigger/index/view, nested SAVEPOINT rollback,
 * constraint error mapping, WAL multi-threaded safety, and atomic legacy AFWS
 * binary database migration).
 */
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "../src/sqlite_host.h"
#include "../src/platform.h"

static int g_pass = 0, g_fail = 0;

static void check(const char *name, int cond) {
    if (cond) {
        g_pass++;
    } else {
        g_fail++;
        fprintf(stderr, "FAIL: %s\n", name);
    }
}

static uint32_t rd_le32(const uint8_t *p) {
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) |
           ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}

static int64_t rd_le64(const uint8_t *p) {
    uint64_t v = 0;
    int i;
    for (i = 0; i < 8; i++) v |= ((uint64_t)p[i] << (i * 8));
    return (int64_t)v;
}

static void wr_be32(FILE *f, uint32_t v) {
    uint8_t b[4] = { (uint8_t)(v >> 24), (uint8_t)(v >> 16), (uint8_t)(v >> 8), (uint8_t)v };
    fwrite(b, 1, 4, f);
}

static void wr_be64(FILE *f, uint64_t v) {
    uint8_t b[8];
    int i;
    for (i = 0; i < 8; i++) b[i] = (uint8_t)(v >> (56 - i * 8));
    fwrite(b, 1, 8, f);
}

static void wr_be_str(FILE *f, const char *s) {
    uint32_t n = (uint32_t)strlen(s);
    wr_be32(f, n);
    if (n) fwrite(s, 1, n, f);
}

/* Write a synthetic legacy "AFWS" v1 binary DB file to test atomic migration */
static int write_legacy_afws(const char *path) {
    FILE *f = fopen(path, "wb");
    uint8_t z0 = 0, z1 = 1, z2 = 2, z3 = 3, z4 = 4;
    double pi = 3.14159;
    uint64_t pi_bits = 0;
    const uint8_t raw_blob[4] = { 0xDE, 0xAD, 0xBE, 0xEF };
    if (!f) return -1;
    memcpy(&pi_bits, &pi, 8);

    wr_be32(f, 0x41465753u); /* "AFWS" */
    wr_be32(f, 2u);          /* persist version (Stage 60-69 AFWS v2) */
    wr_be32(f, 7u);          /* PRAGMA user_version = 7 */
    wr_be32(f, 1u);          /* 1 table */

    wr_be_str(f, "notes");
    wr_be_str(f, "id");
    wr_be32(f, 5u);          /* 5 columns */
    wr_be_str(f, "id");    wr_be_str(f, "INTEGER"); fwrite(&z1, 1, 1, f); fwrite(&z1, 1, 1, f); wr_be_str(f, "");
    wr_be_str(f, "title"); wr_be_str(f, "TEXT");    fwrite(&z0, 1, 1, f); fwrite(&z0, 1, 1, f); wr_be_str(f, "");
    wr_be_str(f, "score"); wr_be_str(f, "REAL");    fwrite(&z0, 1, 1, f); fwrite(&z0, 1, 1, f); wr_be_str(f, "");
    wr_be_str(f, "raw");   wr_be_str(f, "BLOB");    fwrite(&z0, 1, 1, f); fwrite(&z0, 1, 1, f); wr_be_str(f, "");
    wr_be_str(f, "opt");   wr_be_str(f, "TEXT");    fwrite(&z0, 1, 1, f); fwrite(&z0, 1, 1, f); wr_be_str(f, "");

    wr_be32(f, 1u);          /* 1 row */
    wr_be32(f, 5u);          /* 5 fields */
    wr_be_str(f, "id");    fwrite(&z1, 1, 1, f); wr_be64(f, 42ULL);
    wr_be_str(f, "title"); fwrite(&z3, 1, 1, f); wr_be_str(f, "\xd7\xa9\xd7\x9c\xd7\x95\xd7\x9d"); /* שלום */
    wr_be_str(f, "score"); fwrite(&z2, 1, 1, f); wr_be64(f, pi_bits);
    wr_be_str(f, "raw");   fwrite(&z4, 1, 1, f); wr_be32(f, 4u); fwrite(raw_blob, 1, 4, f);
    wr_be_str(f, "opt");   fwrite(&z0, 1, 1, f);

    fclose(f);
    return 0;
}

typedef struct {
    int32_t db;
    int     id;
    int     ok;
} mt_arg;

static void mt_worker(void *p) {
    mt_arg *a = (mt_arg *)p;
    int i;
    char err[256];
    a->ok = 1;
    for (i = 0; i < 20; i++) {
        afw_sql_val b[2];
        char txt[32];
        int64_t rowid = 0;
        int32_t ch = 0;
        snprintf(txt, sizeof txt, "t%d_i%d", a->id, i);
        b[0].type = AFW_SQL_VAL_INT64; b[0].i64 = (int64_t)(a->id * 100 + i);
        b[1].type = AFW_SQL_VAL_TEXT;  b[1].ptr = txt; b[1].len = (int32_t)strlen(txt);
        if (afw_sqlite_exec(a->db, "INSERT INTO mt_items(k, v) VALUES(?, ?);",
                            b, 2, &rowid, &ch, err, sizeof err) != 0) {
            a->ok = 0;
            return;
        }
    }
}

int main(void) {
    char err[256];
    int32_t db;
    int64_t rowid = 0;
    int32_t changes = 0;
    uint8_t *blob = NULL;
    int32_t blen = 0;

    /* 1. Real SQLite features: nullif, CTE, triggers, indexes, views, collations */
    db = afw_sqlite_open(":memory:", AFW_SQL_OPEN_CREATE, err, sizeof err);
    check("open :memory: DB", db > 0);
    check("create table + index + trigger + view",
          afw_sqlite_exec(db,
              "CREATE TABLE tracks(id INTEGER PRIMARY KEY, artist TEXT COLLATE UNICODE, dur INTEGER);"
              "CREATE TABLE audit(cnt INTEGER);"
              "CREATE INDEX idx_artist ON tracks(artist);"
              "CREATE TRIGGER tr_ins AFTER INSERT ON tracks BEGIN INSERT INTO audit(cnt) VALUES(NEW.id); END;"
              "CREATE VIEW v_tracks AS SELECT id, artist, nullif(dur, 0) AS d FROM tracks;",
              NULL, 0, NULL, NULL, err, sizeof err) == 0);

    {
        afw_sql_val b[2];
        b[0].type = AFW_SQL_VAL_TEXT;  b[0].ptr = "Bach"; b[0].len = 4;
        b[1].type = AFW_SQL_VAL_INT64; b[1].i64 = 0;
        check("insert track with dur=0",
              afw_sqlite_exec(db, "INSERT INTO tracks(artist, dur) VALUES(?, ?);",
                              b, 2, &rowid, &changes, err, sizeof err) == 0 && rowid == 1 && changes == 1);
        b[0].ptr = "bach"; b[1].i64 = 180;
        check("insert second track with dur=180",
              afw_sqlite_exec(db, "INSERT INTO tracks(artist, dur) VALUES(?, ?);",
                              b, 2, &rowid, &changes, err, sizeof err) == 0 && rowid == 2);
    }

    /* Query nullif(?, 0) & COLLATE UNICODE & trigger audit count via CTE */
    {
        afw_sql_val b[1];
        b[0].type = AFW_SQL_VAL_INT64; b[0].i64 = 0;
        check("query nullif(?, 0) + CTE + trigger + UNICODE collation",
              afw_sqlite_query(db,
                  "WITH c AS (SELECT COUNT(*) AS n FROM audit) "
                  "SELECT nullif(?, 0), (SELECT COUNT(*) FROM tracks WHERE artist = 'BACH'), (SELECT n FROM c);",
                  b, 1, &blob, &blen, err, sizeof err) == 0 && blob != NULL && blen > 12);
        if (blob) {
            const uint8_t *p = blob;
            uint32_t ncols = rd_le32(p); p += 4;
            uint32_t c, nrows;
            for (c = 0; c < ncols; c++) { uint32_t nl = rd_le32(p); p += 4 + nl; }
            nrows = rd_le32(p); p += 4;
            check("query returned 3 cols, 1 row", ncols == 3 && nrows == 1);
            check("col0 nullif(0,0) is NULL", *p == AFW_SQL_VAL_NULL); p += 1;
            check("col1 UNICODE collation matched 2 rows", *p == AFW_SQL_VAL_INT64 && rd_le64(p + 1) == 2); p += 9;
            check("col2 trigger inserted 2 audit rows", *p == AFW_SQL_VAL_INT64 && rd_le64(p + 1) == 2);
            afw_sqlite_free(blob);
            blob = NULL;
        }
    }

    /* 2. Nested SAVEPOINT rollback + constraint violation error code */
    check("BEGIN + SAVEPOINT + ROLLBACK TO",
          afw_sqlite_exec(db,
              "BEGIN IMMEDIATE;"
              "INSERT INTO tracks(id, artist, dur) VALUES(10, 'Keep', 100);"
              "SAVEPOINT sp1;"
              "INSERT INTO tracks(id, artist, dur) VALUES(11, 'Drop', 200);"
              "ROLLBACK TO SAVEPOINT sp1;"
              "RELEASE SAVEPOINT sp1;"
              "COMMIT;",
              NULL, 0, NULL, NULL, err, sizeof err) == 0);
    {
        check("duplicate PK returns SQLITE_CONSTRAINT (19)",
              afw_sqlite_exec(db, "INSERT INTO tracks(id, artist, dur) VALUES(10, 'Dup', 1);",
                              NULL, 0, NULL, NULL, err, sizeof err) == -19 &&
              (afw_sqlite_errcode(db) & 0xFF) == 19 && err[0] != '\0');
    }
    check("close :memory: DB", afw_sqlite_close(db) == 0);

    /* 3. Legacy "AFWS" binary DB atomic migration -> real SQLite 3 */
    {
        const char *mpath = "afw_sqlite_migrate_test.db";
        const char *bak   = "afw_sqlite_migrate_test.db.afws.bak";
        FILE *hdrf;
        char hdr[16] = { 0 };
        remove(mpath); remove(bak);
        check("create synthetic legacy AFWS file", write_legacy_afws(mpath) == 0);

        db = afw_sqlite_open(mpath, AFW_SQL_OPEN_CREATE | AFW_SQL_OPEN_WAL, err, sizeof err);
        check("open triggers lossless AFWS -> SQLite 3 migration", db > 0);
        check("backup file .afws.bak created", afw_os_file_exists(bak));

        hdrf = fopen(mpath, "rb");
        if (hdrf) {
            if (fread(hdr, 1, 16, hdrf) != 16) memset(hdr, 0, sizeof hdr);
            fclose(hdrf);
        }
        check("migrated file has real 'SQLite format 3' header",
              memcmp(hdr, "SQLite format 3\0", 16) == 0);

        check("migrated PRAGMA user_version == 7",
              afw_sqlite_query(db, "PRAGMA user_version;", NULL, 0, &blob, &blen, err, sizeof err) == 0 && blob != NULL);
        if (blob) {
            const uint8_t *p = blob;
            uint32_t nc = rd_le32(p); p += 4;
            uint32_t nl = rd_le32(p); p += 4 + nl;
            uint32_t nr = rd_le32(p); p += 4;
            check("user_version value == 7", nc == 1 && nr == 1 && *p == AFW_SQL_VAL_INT64 && rd_le64(p + 1) == 7);
            afw_sqlite_free(blob); blob = NULL;
        }

        check("migrated row preserves INT/Hebrew/REAL/BLOB/NULL",
              afw_sqlite_query(db, "SELECT id, title, score, raw, opt FROM notes;", NULL, 0, &blob, &blen, err, sizeof err) == 0 && blob != NULL);
        if (blob) {
            const uint8_t *p = blob;
            uint32_t nc = rd_le32(p), c, nr; p += 4;
            for (c = 0; c < nc; c++) { uint32_t nl = rd_le32(p); p += 4 + nl; }
            nr = rd_le32(p); p += 4;
            check("migrated row count == 1", nc == 5 && nr == 1);
            check("migrated id == 42", *p == AFW_SQL_VAL_INT64 && rd_le64(p + 1) == 42); p += 9;
            {
                uint32_t sl = rd_le32(p + 1);
                check("migrated Hebrew UTF-8 title intact",
                      *p == AFW_SQL_VAL_TEXT && sl == 8 && memcmp(p + 5, "\xd7\xa9\xd7\x9c\xd7\x95\xd7\x9d", 8) == 0);
                p += 5 + sl;
            }
            {
                double got = 0.0;
                uint64_t bits = (uint64_t)rd_le64(p + 1);
                memcpy(&got, &bits, 8);
                check("migrated double == 3.14159", *p == AFW_SQL_VAL_DOUBLE && got > 3.14 && got < 3.15);
                p += 9;
            }
            {
                uint32_t bl = rd_le32(p + 1);
                check("migrated BLOB == DEADBEEF",
                      *p == AFW_SQL_VAL_BLOB && bl == 4 &&
                      p[5] == 0xDE && p[6] == 0xAD && p[7] == 0xBE && p[8] == 0xEF);
                p += 5 + bl;
            }
            check("migrated opt == NULL", *p == AFW_SQL_VAL_NULL);
            afw_sqlite_free(blob); blob = NULL;
        }

        /* 4. Multi-threaded WAL concurrent inserts */
        check("create mt_items table",
              afw_sqlite_exec(db, "CREATE TABLE mt_items(k INTEGER PRIMARY KEY, v TEXT);",
                              NULL, 0, NULL, NULL, err, sizeof err) == 0);
        {
            afw_os_thread th[2];
            mt_arg a0 = { db, 0, 0 }, a1 = { db, 1, 0 };
            check("spawn 2 SQLite writer threads",
                  afw_os_thread_start(mt_worker, &a0, &th[0]) == 0 &&
                  afw_os_thread_start(mt_worker, &a1, &th[1]) == 0);
            afw_os_thread_join(th[0]);
            afw_os_thread_join(th[1]);
            check("both SQLite writer threads succeeded", a0.ok && a1.ok);
            check("mt_items has all 40 rows",
                  afw_sqlite_query(db, "SELECT COUNT(*) FROM mt_items;", NULL, 0, &blob, &blen, err, sizeof err) == 0 && blob != NULL);
            if (blob) {
                const uint8_t *p = blob;
                uint32_t nl;
                p += 4; nl = rd_le32(p); p += 4 + nl + 4;
                check("mt_items COUNT(*) == 40", *p == AFW_SQL_VAL_INT64 && rd_le64(p + 1) == 40);
                afw_sqlite_free(blob); blob = NULL;
            }
        }

        check("close migrated DB", afw_sqlite_close(db) == 0);
        remove(mpath); remove(bak);
        remove("afw_sqlite_migrate_test.db-wal");
        remove("afw_sqlite_migrate_test.db-shm");
    }

    printf("sqlite_test: %d passed, %d failed\n", g_pass, g_fail);
    return g_fail ? 1 : 0;
}
