#!/usr/bin/env bash
# Build afw-loader for a Linux host (tests and measurement mode).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ZA="$ROOT/out/zydis-amalg"
if [ ! -f "$ZA/Zydis.c" ]; then
  (cd "$ROOT/third_party/zydis" && python3 assets/amalgamate.py >/dev/null)
  mkdir -p "$ZA" && mv "$ROOT/third_party/zydis/amalgamated-dist/"Zydis.[ch] "$ZA/"
  rmdir "$ROOT/third_party/zydis/amalgamated-dist"
fi
OUTBIN="${OUTBIN:-$ROOT/out/afw-loader}"
if [ -f /usr/include/sqlite3.h ]; then
  cc -O2 -Wall -Wno-unused-function -pthread ${EXTRA_CFLAGS:-} -I"$ZA" -o "$OUTBIN" "$ROOT"/src/*.c "$ZA/Zydis.c" -lsqlite3 -lz -lm
else
  SA="$ROOT/out/sqlite-amalg"
  if [ ! -f "$SA/sqlite3.c" ]; then
    python3 "$ROOT/tools/fetch_sqlite.py" "$SA"
  fi
  if [ ! -f "$ROOT/out/sqlite3_linux.o" ]; then
    cc -O2 -w -DSQLITE_THREADSAFE=1 -DSQLITE_ENABLE_FTS5 -DSQLITE_ENABLE_RTREE -DSQLITE_DQS=0 -c "$SA/sqlite3.c" -o "$ROOT/out/sqlite3_linux.o"
  fi
  cc -O2 -Wall -Wno-unused-function -pthread ${EXTRA_CFLAGS:-} -I"$ZA" -I"$SA" -o "$OUTBIN" "$ROOT"/src/*.c "$ZA/Zydis.c" "$ROOT/out/sqlite3_linux.o" -lz -lm -ldl
fi
echo "built $OUTBIN"
