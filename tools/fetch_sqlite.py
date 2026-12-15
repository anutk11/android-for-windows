#!/usr/bin/env python3
"""
Fetch and cryptographically verify the official Public Domain SQLite 3
amalgamation (sqlite3.c + sqlite3.h) into out/sqlite-amalg/.
"""
import hashlib
import os
import sys
import urllib.request
import zipfile

SQLITE_VERSION = "3.55.0"
ZIP_NAME = "sqlite-amalgamation-3550000.zip"
URLS = (
    f"https://www.sqlite.org/2026/{ZIP_NAME}",
    f"https://www2.sqlite.org/2026/{ZIP_NAME}",
    f"https://www3.sqlite.org/2026/{ZIP_NAME}",
)
EXPECTED_SHA3_256 = "d1ae05ff834bde94ce8d795034d3727ea12fae09711b96703539ba580b824214"


def fetch_sqlite(out_dir: str = os.path.join("out", "sqlite-amalg")) -> int:
    c_path = os.path.join(out_dir, "sqlite3.c")
    h_path = os.path.join(out_dir, "sqlite3.h")
    ver_path = os.path.join(out_dir, ".version")
    if (os.path.isfile(c_path) and os.path.isfile(h_path) and os.path.isfile(ver_path)):
        try:
            if open(ver_path, "r", encoding="ascii").read().strip() == EXPECTED_SHA3_256:
                print(f"[sqlite] cached SQLite {SQLITE_VERSION} amalgamation in {out_dir}")
                return 0
        except OSError:
            pass

    os.makedirs(out_dir, exist_ok=True)
    zip_path = os.path.join(out_dir, ZIP_NAME)
    last_err = None
    data = None
    for url in URLS:
        try:
            print(f"[sqlite] downloading {url} ...")
            req = urllib.request.Request(url, headers={"User-Agent": "AndroidForWindows-Build/0.5"})
            with urllib.request.urlopen(req, timeout=60) as resp:
                data = resp.read()
            break
        except Exception as e:
            last_err = e
            print(f"[sqlite] mirror failed ({url}): {e}", file=sys.stderr)
    if data is None:
        print(f"[sqlite] ERROR: failed to download SQLite amalgamation: {last_err}", file=sys.stderr)
        return 1

    got_hash = hashlib.sha3_256(data).hexdigest()
    if got_hash != EXPECTED_SHA3_256:
        print(
            f"[sqlite] ERROR: SHA3-256 mismatch!\n"
            f"  expected: {EXPECTED_SHA3_256}\n"
            f"  got:      {got_hash}",
            file=sys.stderr,
        )
        return 1

    with open(zip_path, "wb") as zf:
        zf.write(data)
    try:
        with zipfile.ZipFile(zip_path, "r") as z:
            found_c = found_h = False
            for info in z.infolist():
                base = os.path.basename(info.filename)
                if base == "sqlite3.c":
                    with z.open(info) as src, open(c_path, "wb") as dst:
                        dst.write(src.read())
                    found_c = True
                elif base == "sqlite3.h":
                    with z.open(info) as src, open(h_path, "wb") as dst:
                        dst.write(src.read())
                    found_h = True
            if not (found_c and found_h):
                print("[sqlite] ERROR: sqlite3.c/sqlite3.h missing from archive", file=sys.stderr)
                return 1
    finally:
        try:
            os.remove(zip_path)
        except OSError:
            pass

    with open(ver_path, "w", encoding="ascii") as vf:
        vf.write(EXPECTED_SHA3_256 + "\n")
    print(f"[sqlite] extracted verified SQLite {SQLITE_VERSION} -> {out_dir}")
    return 0


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.join("out", "sqlite-amalg")
    sys.exit(fetch_sqlite(out))
