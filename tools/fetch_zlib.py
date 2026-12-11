#!/usr/bin/env python3
"""Fetch pinned upstream zlib source for the future ARM64 host bridge.

No code from the archive is executed. Extract only the required regular files,
verify the release SHA-256 first, and publish the marker last.
"""
import hashlib
import io
import pathlib
import sys
import tarfile
import urllib.request

VERSION = "1.4"
SHA256 = "02dd159783677a749c04adbdd02b55b8a2bcc7e054f51b76b549199a916ad584"
URLS = (
    f"https://zlib.net/fossils/zlib-{VERSION}.tar.gz",
    "https://zlib.net/current/zlib.tar.gz",
)
FILES = (
    "adler32.c", "compress.c", "crc32.c", "crc32.h", "deflate.c",
    "deflate.h", "inffast.c", "inffast.h", "inffixed.h", "inflate.c",
    "inflate.h", "inftrees.c", "inftrees.h", "trees.c", "trees.h",
    "uncompr.c", "zutil.c", "zutil.h", "zlib.h", "zconf.h",
    "gzguts.h", "gzclose.c", "gzlib.c", "gzread.c", "gzwrite.c", "infback.c",
    "LICENSE",
)
MAX_ARCHIVE = 8 * 1024 * 1024
MAX_FILE = 8 * 1024 * 1024


def fetch(out):
    out = pathlib.Path(out)
    data = None
    for url in URLS:
        try:
            with urllib.request.urlopen(url, timeout=60) as response:
                candidate = response.read(MAX_ARCHIVE + 1)
            if len(candidate) > MAX_ARCHIVE:
                raise ValueError("archive exceeds size limit")
            if hashlib.sha256(candidate).hexdigest() != SHA256:
                raise ValueError("SHA-256 mismatch")
            data = candidate
            break
        except (OSError, ValueError) as error:
            print(f"[zlib] {url}: {error}", file=sys.stderr)
    if data is None:
        return 1
    extracted = {}
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz") as archive:
        for member in archive:
            parts = pathlib.PurePosixPath(member.name).parts
            if len(parts) != 2 or parts[0] != f"zlib-{VERSION}" or parts[1] not in FILES:
                continue
            if not member.isfile() or member.size > MAX_FILE or parts[1] in extracted:
                raise ValueError(f"invalid archive member: {member.name}")
            with archive.extractfile(member) as stream:
                extracted[parts[1]] = stream.read(MAX_FILE + 1)
    missing = set(FILES) - extracted.keys()
    if missing:
        raise ValueError(f"missing files: {sorted(missing)}")
    out.mkdir(parents=True, exist_ok=True)
    marker = out / ".version"
    if marker.exists():
        marker.unlink()
    for name, content in extracted.items():
        (out / name).write_bytes(content)
    marker.write_text(SHA256 + "\n", encoding="ascii")
    print(f"[zlib] verified zlib {VERSION} -> {out}")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(fetch(sys.argv[1] if len(sys.argv) > 1 else "out/zlib-src"))
    except (OSError, ValueError, tarfile.TarError) as error:
        print(f"[zlib] {error}", file=sys.stderr)
        sys.exit(1)
