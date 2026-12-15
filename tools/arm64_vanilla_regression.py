"""Check one Windows real-APK job log on stdin, including ARM64 lazy startup."""
import re
import sys

APK = "0150f08387032ed3d5a5952dbe13646bff2878f01c2c9267e6dc32ecb8747003"


def check(log):
    sections = re.split(r"={4,} REAL APK: ", log)
    vanilla = [s for s in sections[1:] if s.startswith("vanilla_music ")]
    if len(vanilla) != 1:
        raise SystemExit("Expected one Vanilla Music probe")
    block = vanilla[0]
    for evidence in (
        f"[probe] original APK sha256={APK}, native ABI inventory={{}}",
        "[afw] Native libs:  0 (arm64=0,",
        "[probe] vanilla_music exit=0",
        "[probe] RESULT vanilla_music: PASS (functional=PASS)",
    ):
        if not any(line.endswith(evidence) if evidence.startswith("[probe]") else evidence in line
                   for line in block.splitlines()):
            raise SystemExit("Missing evidence: " + evidence)
    if re.search(r"ARM64 (bootstrap cache|auto load)|exception 0xc0000005|\[arm64\]", block, re.I):
        raise SystemExit("Unexpected ARM64 activity or access violation in Vanilla Music")


if __name__ == "__main__":
    check(sys.stdin.read())
    print("Vanilla Music 13200 passed without logged ARM64 activity")
