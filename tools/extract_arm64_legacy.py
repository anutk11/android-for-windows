#!/usr/bin/env python3
"""Extract Android's legacy AArch64 libstdc++.so from a LOCAL official SDK image.

For local experiments only. Never package, commit, or upload emulator binaries.
The operator must obtain the system image from the official Android SDK.
The supplied SHA-256 pins the extracted library to a separately verified value.
"""
import argparse
import hashlib
from pathlib import Path
import struct
import tempfile

from ext4_get import Ext4
from extract_image import extract_partitions


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("system_image", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--sha256", help="expected SHA-256 from a trusted source")
    args = parser.parse_args()
    if args.output.name != "libstdc++.so":
        parser.error("output filename must be libstdc++.so")
    if args.output.exists():
        parser.error("refusing to overwrite an existing library")
    with tempfile.TemporaryDirectory(prefix="afw-arm64-system-") as work:
        extract_partitions(str(args.system_image.resolve(strict=True)), work)
        with Ext4(str(Path(work) / "system.img")) as fs:
            data = None
            for path in ("/system/lib64/libstdc++.so", "/lib64/libstdc++.so"):
                try:
                    data = fs.data(fs.lookup(path))
                    break
                except FileNotFoundError:
                    continue
    if data is None:
        raise SystemExit("legacy libstdc++.so not found in supplied system image")
    if (len(data) < 64 or data[:7] != b"\x7fELF\x02\x01\x01" or
            struct.unpack_from("<HH", data, 16) != (3, 183)):
        raise SystemExit("provider is not little-endian AArch64 ET_DYN")
    digest = hashlib.sha256(data).hexdigest()
    print("Extracted library SHA-256:", digest)
    if not args.sha256:
        raise SystemExit("no output written: rerun with an independently verified --sha256")
    if digest != args.sha256.lower():
        raise SystemExit("SHA-256 mismatch; no output written")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open("xb") as stream:
        stream.write(data)
    print("Set AFW_ARM64_LIBSTDCXX to:", args.output.resolve())
    print("Local use only; loader also verifies ELF and DT_SONAME.")


if __name__ == "__main__":
    main()
