#!/usr/bin/env python3
"""
Download and test real-world open-source F-Droid APKs on afw-loader.exe.
Measures startup latency, render draw time, FPS, peak/private RAM, pixel diffs
across scripted interactions, uncaught/SQL/thread errors, and per-app functional
checks — writing out/probe_shots/baseline_report.json alongside PNG screenshots.
All downloaded APKs and temporary files are removed in finally (Rule 5).
"""
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import urllib.request
import zlib
import zipfile
import hashlib

APPS = [
    ("vanilla_music",      "https://f-droid.org/repo/ch.blinkenlights.android.vanilla_13200.apk"),
    ("game_2048",          "https://f-droid.org/repo/org.secuso.privacyfriendly2048_100.apk"),
    ("fossify_notes",      "https://f-droid.org/repo/org.fossify.notes_13.apk"),
    ("fossify_music",      "https://f-droid.org/repo/org.fossify.musicplayer_19.apk"),
    ("markor",             "https://f-droid.org/repo/net.gsantner.markor_164.apk"),
    ("opencalculator",     "https://f-droid.org/repo/com.darkempire78.opencalculator_53.apk"),
    ("fossify_clock",      "https://f-droid.org/repo/org.fossify.clock_10.apk"),
    ("fossify_filemanager","https://f-droid.org/repo/org.fossify.filemanager_17.apk"),
    ("mupdf_viewer",       "https://f-droid.org/repo/com.artifex.mupdf.viewer.app_270.apk"),
    ("antennapod",         "https://f-droid.org/repo/de.danoeh.antennapod_3130095.apk"),
    ("aurora_store",       "fdroid:com.aurora.store"),
    ("newpipe",            "fdroid:org.schabi.newpipe"),
    ("foss_browser",       "fdroid:de.baumann.browser"),
    ("k9_mail",            "fdroid:com.fsck.k9"),
    ("gpstest",            "fdroid:com.android.gpstest.osmdroid"),
]

METRICS_RE = re.compile(
    r"\[afw\] metrics:\s+startup_ms=(\d+)\s+frames=(\d+)\s+elapsed_ms=(\d+)\s+"
    r"fps=([0-9.]+)\s+avg_draw_ms=([0-9.]+)\s+peak_ram_mb=([0-9.]+)\s+"
    r"cur_ram_mb=([0-9.]+)\s+priv_ram_mb=([0-9.]+)"
)
UI_SUMMARY_RE = re.compile(
    r"\[afw\] ui summary:\s+top=(\S+)\s+views=(\d+)\s+visibleSized=(\d+)\s+texts=(\d+)"
)


def resolve_url(url: str) -> str:
    if not url.startswith("fdroid:"):
        return url
    pkg = url.split(":", 1)[1]
    api = f"https://f-droid.org/api/v1/packages/{pkg}"
    req = urllib.request.Request(api, headers={"User-Agent": "AndroidForWindows-CI/0.5"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        info = json.loads(resp.read().decode("utf-8"))
    ver = info.get("suggestedVersionCode")
    if not ver and info.get("packages"):
        ver = info["packages"][0].get("versionCode")
    try:
        ver_int = int(ver)
        if ver_int <= 0:
            raise ValueError("non-positive")
    except (TypeError, ValueError):
        raise RuntimeError(f"Invalid F-Droid versionCode for {pkg}: {ver!r}")
    return f"https://f-droid.org/repo/{pkg}_{ver_int}.apk"


def download_with_timeout(url: str, dest: str, timeout: int = 60) -> None:
    req = urllib.request.Request(url, headers={"User-Agent": "AndroidForWindows-CI/0.5"})
    with urllib.request.urlopen(req, timeout=timeout) as resp, open(dest, "wb") as out:
        shutil.copyfileobj(resp, out)


def bmp_to_png(bmp_path: str, png_path: str) -> None:
    """Pure-stdlib 32bpp BMP -> RGB PNG writer (zero external deps)."""
    with open(bmp_path, "rb") as f:
        b = f.read()
    if len(b) < 54 or b[:2] != b"BM":
        return
    w = struct.unpack_from("<i", b, 18)[0]
    h_raw = struct.unpack_from("<i", b, 22)[0]
    h = abs(h_raw)
    bpp = struct.unpack_from("<H", b, 28)[0]
    if bpp != 32 or w <= 0 or h <= 0 or len(b) < 54 + w * h * 4:
        return
    top_down = (h_raw < 0)
    raw = bytearray()
    stride = w * 4
    for y in range(h):
        src_y = y if top_down else (h - 1 - y)
        off = 54 + src_y * stride
        row = b[off:off + stride]
        raw.append(0)
        rgb = bytearray(w * 3)
        rgb[0::3] = row[2::4]
        rgb[1::3] = row[1::4]
        rgb[2::3] = row[0::4]
        raw.extend(rgb)

    def chunk(tag: bytes, payload: bytes) -> bytes:
        return struct.pack(">I", len(payload)) + tag + payload + struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF)

    ihdr = struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(bytes(raw), 6)) + chunk(b"IEND", b"")
    os.makedirs(os.path.dirname(png_path), exist_ok=True)
    with open(png_path, "wb") as out:
        out.write(png)


def read_bmp_pixels(bmp_path: str):
    if not os.path.exists(bmp_path):
        return None
    with open(bmp_path, "rb") as bf:
        bdata = bf.read()
    if len(bdata) < 54 or bdata[:2] != b"BM":
        return None
    bw = struct.unpack_from("<i", bdata, 18)[0]
    bh = abs(struct.unpack_from("<i", bdata, 22)[0])
    bpp = struct.unpack_from("<H", bdata, 28)[0]
    if bw < 64 or bh < 64 or bpp != 32 or len(bdata) < 54 + bw * bh * 4:
        return None
    return bw, bh, bdata[54:54 + bw * bh * 4]


def pixel_diff_pct(pix_a: bytes, pix_b: bytes) -> float:
    if not pix_a or not pix_b or len(pix_a) != len(pix_b):
        return -1.0
    n = len(pix_a) // 4
    if n == 0:
        return 0.0
    va = memoryview(pix_a).cast("I")
    vb = memoryview(pix_b).cast("I")
    diff = sum(1 for a, b in zip(va, vb) if a != b)
    return (diff * 100.0) / n


def analyze_errors(stdout: str, stderr: str) -> dict:
    combined = (stdout or "") + "\n" + (stderr or "")
    lines = [l for l in combined.splitlines() if "UNPROVEN-DETAIL" not in l and "[audit] UNPROVEN:" not in l]
    fatal = []
    sql_errs = []
    csl_errs = []
    for l in lines:
        if "SupportSQLiteLock" in l:
            continue
        if any(k in l for k in (
            "UNCAUGHT SUMMARY:",
            "Exception in thread",
            "NoSuchMethodError:",
            "NoClassDefFoundError:",
            "UnsatisfiedLinkError:",
            "ClassCastException:",
            "NullPointerException:",
        )):
            fatal.append(l.strip()[:180])
        if any(k in l for k in ("SQLiteException", "SQLException", "SQL error", "syntax error")):
            sql_errs.append(l.strip()[:180])
        if "Failed to inflate ColorStateList" in l:
            csl_errs.append(l.strip()[:180])
    return {
        "fatal_count": len(fatal),
        "sql_error_count": len(sql_errs),
        "csl_warn_count": len(csl_errs),
        "sample_fatal": fatal[:5],
        "sample_sql": sql_errs[:3],
    }


def write_document_fixture(path: str) -> None:
    """Deterministic single-page PDF with a real content stream and xref."""
    stream = b"BT /F1 24 Tf 48 300 Td (AFW document probe) Tj ET\n"
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 420 420] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        b"<< /Length %d >>\nstream\n" % len(stream) + stream + b"endstream",
    ]
    data = bytearray(b"%PDF-1.4\n")
    offsets = [0]
    for i, obj in enumerate(objects, 1):
        offsets.append(len(data))
        data.extend(b"%d 0 obj\n" % i + obj + b"\nendobj\n")
    xref = len(data)
    data.extend(b"xref\n0 %d\n0000000000 65535 f \n" % len(offsets))
    for offset in offsets[1:]:
        data.extend(b"%010d 00000 n \n" % offset)
    data.extend(b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(offsets), xref))
    with open(path, "wb") as f:
        f.write(data)


def native_inventory(apk: str) -> dict:
    """Read ABI inventory without changing or repacking the original APK."""
    result = {}
    with zipfile.ZipFile(apk) as archive:
        for info in archive.infolist():
            parts = info.filename.split("/")
            if len(parts) == 3 and parts[0] == "lib" and parts[2].endswith(".so"):
                result.setdefault(parts[1], []).append(parts[2])
    return {abi: sorted(set(names)) for abi, names in sorted(result.items())}


def arm64_dynamic_imports(apk: str) -> dict:
    """Informational section-based ELF64 audit, never execute the binaries."""
    result = {}
    with zipfile.ZipFile(apk) as archive:
        for info in archive.infolist():
            if not info.filename.startswith("lib/arm64-v8a/") or not info.filename.endswith(".so"):
                continue
            if info.file_size > 128 * 1024 * 1024:
                continue
            data = archive.read(info)
            if len(data) < 64 or data[:6] != b"\x7fELF\x02\x01":
                continue
            shoff = struct.unpack_from("<Q", data, 40)[0]
            entsize, count = struct.unpack_from("<HH", data, 58)
            if entsize < 64 or not count or shoff + count * entsize > len(data):
                continue
            sections = [struct.unpack_from("<IIQQQQIIQQ", data, shoff + i * entsize)
                        for i in range(count)]
            names = set()
            for sec in sections:
                if sec[1] != 11 or sec[6] >= count or sec[9] != 24:
                    continue
                strings = sections[sec[6]]
                off, size = sec[4], sec[5]
                so, ss = strings[4], strings[5]
                if off + size > len(data) or so + ss > len(data):
                    continue
                st = data[so:so + ss]
                for pos in range(off, off + size - 23, 24):
                    name, _, _, index, _, _ = struct.unpack_from("<IBBHQQ", data, pos)
                    if index or not name or name >= len(st):
                        continue
                    end = st.find(b"\0", name)
                    if end >= 0:
                        names.add(st[name:end].decode("utf-8", "replace"))
            result[info.filename] = sorted(names)
    return result


def arm64_version_requirements(apk: str) -> dict:
    """Read DT_NEEDED and GNU version requirements from file-backed sections.

    Version-provider evidence is distinct from unversioned symbol names.
    Missing/stripped metadata is explicitly reported, not treated as an
    empty dependency closure. This audit never enables a loader dependency.
    """
    result = {}
    with zipfile.ZipFile(apk) as archive:
        for info in archive.infolist():
            if not info.filename.startswith("lib/arm64-v8a/") or not info.filename.endswith(".so"):
                continue
            if info.file_size > 128 * 1024 * 1024:
                continue
            data = archive.read(info)
            item = {"needed": [], "version_providers": {}, "version_metadata_present": False}
            result[info.filename] = item
            if len(data) < 64 or data[:6] != b"\x7fELF\x02\x01":
                item["error"] = "not ELF64 little-endian"
                continue
            shoff = struct.unpack_from("<Q", data, 40)[0]
            entsize, count = struct.unpack_from("<HH", data, 58)
            if entsize < 64 or not count or shoff + count * entsize > len(data):
                item["error"] = "section table unavailable"
                continue
            sections = [struct.unpack_from("<IIQQQQIIQQ", data, shoff + i * entsize)
                        for i in range(count)]
            def payload(sec):
                off, size = sec[4], sec[5]
                if off > len(data) or size > len(data) - off:
                    raise ValueError("section outside file")
                return data[off:off + size]
            def string(st, off):
                end = st.find(b"\0", off)
                if off >= len(st) or end < 0:
                    raise ValueError("invalid dynamic string")
                return st[off:end].decode("utf-8", "replace")
            try:
                for sec in sections:
                    if sec[1] not in (6, 0x6ffffffe):  # DYNAMIC, GNU_verneed
                        continue
                    if sec[6] >= count or sections[sec[6]][1] != 3:
                        raise ValueError("invalid linked string table")
                    st = payload(sections[sec[6]])
                    body = payload(sec)
                    if sec[1] == 6:
                        if len(body) % 16 or sec[9] != 16:
                            raise ValueError("invalid dynamic entry size")
                        for pos in range(0, len(body), 16):
                            tag, val = struct.unpack_from("<qQ", body, pos)
                            if tag == 0:
                                break
                            if tag == 1:
                                item["needed"].append(string(st, val))
                    else:
                        item["version_metadata_present"] = True
                        pos = 0
                        for index in range(sec[7]):
                            if pos + 16 > len(body):
                                raise ValueError("truncated verneed")
                            version, cnt, fileoff, aux, nxt = struct.unpack_from("<HHIII", body, pos)
                            if version != 1 or (cnt and aux < 16):
                                raise ValueError("invalid verneed header")
                            provider = string(st, fileoff)
                            names = item["version_providers"].setdefault(provider, [])
                            cursor = pos + aux
                            for j in range(cnt):
                                if cursor + 16 > len(body):
                                    raise ValueError("truncated vernaux")
                                _, flags, other, name, step = struct.unpack_from("<IHHII", body, cursor)
                                names.append({"version": string(st, name),
                                              "index": other & 0x7fff, "flags": flags})
                                if j + 1 < cnt:
                                    if step < 16:
                                        raise ValueError("invalid vernaux link")
                                    cursor += step
                            if index + 1 < sec[7]:
                                if nxt < 16:
                                    raise ValueError("invalid verneed link")
                                pos += nxt
                item["needed"] = sorted(set(item["needed"]))
            except (ValueError, struct.error) as exc:
                item["error"] = str(exc)
    return result


def native_evidence(stdout: str, stderr: str) -> dict:
    lines = (stdout + "\n" + stderr).splitlines()
    return {
        "arm64_routes": [l.strip() for l in lines if "[afw] ARM64 auto load:" in l],
        "arm64_bindings": [l.strip() for l in lines if "[afw] ARM64 named exports:" in l],
        "arm64_calls": [l.strip() for l in lines if "[afw] ARM64 native first return:" in l],
        "arm64_call_trace_tail": [l.strip() for l in lines if any(k in l for k in
            ("[afw] ARM64 native enter:", "[afw] ARM64 native leave:"))][-40:],
        "arm64_faults": [l.strip() for l in lines if "[arm64]" in l and any(
            k in l.lower() for k in ("unsupported", "unresolved", "failed", "malformed", "fault"))][:40],
        "activity_lifecycle": [l.strip() for l in lines if any(k in l for k in ("[afw] activity create", "[afw] activity finish:", "[afw] implicit activity request:"))][:30],
        "abi_preference": [l.strip() for l in lines if "[afw] native ABI preference:" in l],
        "native_errors": [l.strip() for l in lines if
                          "UnsatisfiedLinkError" in l or "refusing to run" in l][:20],
    }


def run_probe_cmd(label: str, cmd: list, bmp: str, png_dest: str, timeout: int = 60, env=None) -> dict:
    try:
        os.remove(bmp)
    except OSError:
        pass
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout, env=env)
    print(f"[probe] {label} exit={r.returncode}", flush=True)
    if r.stdout:
        print("--- stdout ---\n" + r.stdout[-3500:], flush=True)
    if r.stderr:
        err_lines = [l for l in r.stderr.splitlines() if "UNPROVEN-DETAIL" not in l and "[audit] UNPROVEN:" not in l]
        print("--- stderr ---\n" + "\n".join(err_lines)[-4000:], flush=True)
        exc_hits = []
        for idx, l in enumerate(err_lines):
            if ("Exception in thread" in l or "NoSuchMethodError" in l or "NoClassDefFoundError" in l or "UnsatisfiedLinkError" in l or "ClassCastException" in l or "NullPointerException" in l) and "SupportSQLiteLock" not in l:
                exc_hits.extend(err_lines[idx:idx + 8])
        if exc_hits:
            print("--- exceptions ---\n" + "\n".join(exc_hits[:40]), flush=True)

    metrics = {}
    m = METRICS_RE.search(r.stdout or "")
    if m:
        metrics = {
            "startup_ms": int(m.group(1)),
            "frames": int(m.group(2)),
            "elapsed_ms": int(m.group(3)),
            "fps": float(m.group(4)),
            "avg_draw_ms": float(m.group(5)),
            "peak_ram_mb": float(m.group(6)),
            "cur_ram_mb": float(m.group(7)),
            "priv_ram_mb": float(m.group(8)),
        }
    ui = {}
    um = UI_SUMMARY_RE.search(r.stdout or "")
    if um:
        ui = {
            "top": um.group(1),
            "views": int(um.group(2)),
            "visible_sized": int(um.group(3)),
            "texts": int(um.group(4)),
        }

    bmp_ok = False
    total_colors = 0
    raw_pixels = None
    parsed = read_bmp_pixels(bmp)
    if parsed:
        bw, bh, raw_pixels = parsed
        pix = memoryview(raw_pixels).cast("I")
        total_colors = len(set(pix))
        print(f"[probe] bmp: {bmp} ({bw}x{bh} 32bpp, {total_colors} distinct colors across all pixels)", flush=True)
        bmp_ok = (total_colors >= 3)
        try:
            bmp_to_png(bmp, png_dest)
        except Exception as e:
            print(f"[probe] png export error: {e}", flush=True)
    elif os.path.exists(bmp):
        print(f"[probe] bmp: invalid format {bmp}", flush=True)

    errs = analyze_errors(r.stdout or "", r.stderr or "")
    if errs["sample_sql"]:
        print("--- sql_errors ---\n" + "\n".join(errs["sample_sql"]), flush=True)
    return {
        "rc": r.returncode,
        "bmp_ok": bmp_ok,
        "colors": total_colors,
        "pixels": raw_pixels,
        "metrics": metrics,
        "ui": ui,
        "errors": errs,
        "stdout": r.stdout or "",
        "stderr": r.stderr or "",
    }


def evaluate_functional(name: str, steps: list, extra: dict) -> tuple:
    """Strict functional PASS evaluation (separate from launch-only PASS)."""
    reasons = []
    if any(s["rc"] != 0 for s in steps):
        reasons.append(f"non-zero exit ({[s['rc'] for s in steps]})")
    if not all(s["bmp_ok"] for s in steps):
        reasons.append("blank/missing screenshot")
    fatal_total = sum(s["errors"]["fatal_count"] for s in steps)
    sql_total = sum(s["errors"]["sql_error_count"] for s in steps)
    if fatal_total > 0:
        reasons.append(f"{fatal_total} fatal/thread error(s)")
    if sql_total > 0:
        reasons.append(f"{sql_total} SQL error(s)")

    last = steps[-1]
    if name == "game_2048":
        diff = extra.get("swipe_diff_pct", -1.0)
        if diff < 0.5:
            reasons.append(f"swipe did not change board (diff={diff:.2f}%)")
    elif name == "aurora_store":
        if "OKHTTP [NETWORK]" not in last["stdout"]:
            reasons.append("no live HTTPS request from Anonymous login")
        d01 = extra.get("step0_1_diff_pct", -1.0)
        if d01 < 0.5:
            reasons.append(f"Welcome->Permissions click did not change UI (diff={d01:.2f}%)")
    elif name == "foss_browser":
        if "DNS hook:" not in last["stdout"]:
            reasons.append("DNS hook not active")
        if last["colors"] < 80:
            reasons.append(f"expected rendered webpage (colors={last['colors']})")
    elif name == "k9_mail":
        top = last["ui"].get("top", "")
        if "UpgradeDatabase" in top:
            reasons.append("stuck on UpgradeDatabaseActivity")
    else:
        if last["ui"].get("visible_sized", 0) <= 0:
            reasons.append("no visible sized views")

    return (len(reasons) == 0), reasons


def main():
    work = os.path.join("out", "real_apks")
    shots = os.path.join("out", "probe_shots")
    shutil.rmtree(work, ignore_errors=True)
    shutil.rmtree(shots, ignore_errors=True)
    os.makedirs(work, exist_ok=True)
    os.makedirs(shots, exist_ok=True)
    launch_passed = 0
    func_passed = 0
    report_apps = []

    try:
        for name, url in APPS:
            apk = os.path.join(work, f"{name}.apk")
            bmp = os.path.join(work, f"{name}.bmp")
            png = os.path.join(shots, f"{name}.png")
            print(f"\n================ REAL APK: {name} ================", flush=True)
            try:
                real_url = resolve_url(url)
                download_with_timeout(real_url, apk, timeout=60)
                print(f"[probe] downloaded {os.path.getsize(apk)} bytes from {real_url}", flush=True)
                inventory = native_inventory(apk)
                with open(apk, "rb") as stream:
                    digest = hashlib.sha256(stream.read()).hexdigest()
                print(f"[probe] original APK sha256={digest}, native ABI inventory={inventory}", flush=True)
                if name == "mupdf_viewer":
                    try:
                        imports = arm64_dynamic_imports(apk)
                        print(f"[probe] MuPDF ARM64 dynamic imports: {json.dumps(imports)}", flush=True)
                        print(f"[probe] MuPDF ARM64 version requirements: {json.dumps(arm64_version_requirements(apk))}", flush=True)
                    except (OSError, ValueError, struct.error, zipfile.BadZipFile) as exc:
                        print(f"[probe] MuPDF import audit unavailable: {exc}", flush=True)
            except Exception as e:
                print(f"[probe] download failed: {e}", flush=True)
                report_apps.append({"app": name, "launch_ok": False, "functional_ok": False, "reasons": [f"download failed: {e}"]})
                continue

            base_cmd = [
                os.path.join("out", "afw-loader.exe"),
                "--apk", apk,
                "--runtime-dir=out",
                "--headless",
                "--crash-veh",
                f"--screenshot={bmp}",
                "--watchdog=45",
            ]
            steps = []
            extra = {}
            try:
                if name == "game_2048":
                    cmd0 = base_cmd + ["--inject-click=35,710", "--inject-click=210,610", "--auto-exit=3000"]
                    s0 = run_probe_cmd("game_2048_board", cmd0, bmp, os.path.join(shots, "game_2048_before_swipe.png"))
                    shutil.rmtree(os.path.join(work, ".afw_data"), ignore_errors=True)
                    cmd1 = base_cmd + [
                        "--inject-click=35,710",
                        "--inject-click=210,610",
                        "--inject-swipe=90,420,330,420",
                        "--inject-swipe=210,280,210,560",
                        "--auto-exit=4500",
                    ]
                    s1 = run_probe_cmd("game_2048_after_swipe", cmd1, bmp, png)
                    extra["swipe_diff_pct"] = round(pixel_diff_pct(s0["pixels"], s1["pixels"]), 2)
                    print(f"[probe] game_2048 swipe pixel diff: {extra['swipe_diff_pct']:.2f}%", flush=True)
                    steps = [s0, s1]
                elif name == "aurora_store":
                    s0 = run_probe_cmd("aurora_step0_welcome", base_cmd + ["--auto-exit=1800"], bmp, os.path.join(shots, "aurora_step0_welcome.png"))
                    s1 = run_probe_cmd("aurora_step1_perms", base_cmd + ["--inject-click=380,710", "--auto-exit=2500"], bmp, os.path.join(shots, "aurora_step1_perms.png"))
                    s2 = run_probe_cmd("aurora_step2_login", base_cmd + ["--inject-click=380,710", "--inject-click=380,710", "--auto-exit=3500"], bmp, os.path.join(shots, "aurora_step2_login.png"))
                    s3 = run_probe_cmd("aurora_step3_anon", base_cmd + ["--inject-click=210,550", "--auto-exit=12000"], bmp, png)
                    extra["step0_1_diff_pct"] = round(pixel_diff_pct(s0["pixels"], s1["pixels"]), 2)
                    extra["step1_3_diff_pct"] = round(pixel_diff_pct(s1["pixels"], s3["pixels"]), 2)
                    print(f"[probe] aurora UI diffs: step0->1={extra['step0_1_diff_pct']:.2f}%, step1->3={extra['step1_3_diff_pct']:.2f}%", flush=True)
                    steps = [s0, s1, s2, s3]
                elif name == "k9_mail":
                    steps = [run_probe_cmd(name, base_cmd + ["--inject-click=210,565", "--auto-exit=4500"], bmp, png)]
                elif name == "foss_browser":
                    steps = [run_probe_cmd(name, base_cmd + ["--auto-exit=8000"], bmp, png)]
                elif name == "newpipe":
                    steps = [run_probe_cmd(name, base_cmd + ["--auto-exit=6000"], bmp, png)]
                else:
                    steps = [run_probe_cmd(name, base_cmd + ["--auto-exit=2000"], bmp, png)]

                launch_ok = all(s["rc"] == 0 and s["bmp_ok"] for s in steps)
                func_ok, reasons = evaluate_functional(name, steps, extra)
                if launch_ok:
                    launch_passed += 1
                    print(f"[probe] RESULT {name}: PASS (functional={'PASS' if func_ok else 'FAIL: ' + '; '.join(reasons)})", flush=True)
                else:
                    print(f"[probe] RESULT {name}: FAIL (rc={[s['rc'] for s in steps]}, reasons={'; '.join(reasons)})", flush=True)
                if func_ok:
                    func_passed += 1

                last = steps[-1]
                entry = {
                    "app": name,
                    "apk_sha256": digest,
                    "apk_url": real_url,
                    "native_inventory": inventory,
                    "native_evidence": [native_evidence(s["stdout"], s["stderr"]) for s in steps],
                    "launch_ok": launch_ok,
                    "functional_ok": func_ok,
                    "rc": last["rc"],
                    "colors": last["colors"],
                    "metrics": last["metrics"],
                    "ui": last["ui"],
                    "fatal_errors": sum(s["errors"]["fatal_count"] for s in steps),
                    "sql_errors": sum(s["errors"]["sql_error_count"] for s in steps),
                    "csl_warns": sum(s["errors"]["csl_warn_count"] for s in steps),
                    "sample_fatal": last["errors"]["sample_fatal"],
                    "sample_sql": last["errors"]["sample_sql"],
                    "extra": extra,
                    "reasons": reasons,
                }
                report_apps.append(entry)
                if name in ("mupdf_viewer", "antennapod"):
                    print(f"[probe] native evidence {name}: " + json.dumps(entry["native_evidence"]), flush=True)
                if name == "mupdf_viewer" and inventory.get("arm64-v8a"):
                    # A headless picker otherwise cancels the viewer's launch.
                    # Keep the original no-input baseline separate.
                    shutil.rmtree(os.path.join(work, ".afw_data"), ignore_errors=True)
                    fixture = os.path.join(work, "afw-probe.pdf")
                    write_document_fixture(fixture)
                    env = dict(os.environ, AFW_TEST_PICK_FILE="/__afw_apk__/afw-probe.pdf")
                    try:
                        diag = run_probe_cmd("mupdf_document", base_cmd + ["--auto-exit=6000"],
                                             bmp, os.path.join(shots, "mupdf_document.png"), env=env)
                        ok, why = evaluate_functional(name, [diag], {})
                        evidence = native_evidence(diag["stdout"], diag["stderr"])
                        selected = "[afw] document picker fixture: selected" in diag["stdout"]
                        load_ok = any("success handle=" in line for line in evidence["arm64_routes"])
                        native_return = bool(evidence["arm64_calls"])
                        document_top = "DocumentActivity" in diag["ui"].get("top", "")
                        checks = [(selected, "document fixture not selected"),
                                  (load_ok, "no confirmed ARM64 load"),
                                  (native_return, "no confirmed ARM64 native return"),
                                  (document_top, "document activity not visible")]
                        entry["document_diagnostic"] = {
                            "rc": diag["rc"], "ui_functional_ok": ok,
                            "functional_ok": ok and all(passed for passed, _ in checks),
                            "reasons": why + [msg for passed, msg in checks if not passed],
                            "native_evidence": evidence,
                        }
                    except subprocess.TimeoutExpired:
                        entry["document_diagnostic"] = {"functional_ok": False, "reasons": ["timeout 60s"]}
                    finally:
                        os.remove(fixture)
                    print("[probe] independent MuPDF document diagnostic: " +
                          json.dumps(entry["document_diagnostic"]), flush=True)
                if name == "antennapod" and inventory.get("arm64-v8a"):
                    # Independent process, original unmodified APK, separate
                    # results: never replace or inflate the default score.
                    shutil.rmtree(os.path.join(work, ".afw_data"), ignore_errors=True)
                    env = dict(os.environ, AFW_PREFER_ARM64="1", AFW_TRACE_ARM64_NATIVE="1")
                    try:
                        diag = run_probe_cmd("antennapod_arm64_first", base_cmd + ["--auto-exit=3000"],
                                             bmp, os.path.join(shots, "antennapod_arm64_first.png"), env=env)
                        ok, why = evaluate_functional(name, [diag], {})
                        evidence = native_evidence(diag["stdout"], diag["stderr"])
                        selected = any("arm64-v8a first" in line for line in evidence["abi_preference"])
                        native_return = bool(evidence["arm64_calls"])
                        load_ok = any("success handle=" in line for line in evidence["arm64_routes"])
                        evidence_reasons = ([] if selected else ["ARM64 preference not confirmed"])
                        if not load_ok:
                            evidence_reasons.append("no confirmed automatic ARM64 load")
                        if not native_return:
                            evidence_reasons.append("no confirmed ARM64 native return")
                        entry["arm64_diagnostic"] = {
                            "rc": diag["rc"], "ui_functional_ok": ok,
                            "functional_ok": ok and selected and load_ok and native_return,
                            "preference_confirmed": selected,
                            "native_load_confirmed": load_ok,
                            "native_return_confirmed": native_return,
                            "reasons": why + evidence_reasons,
                            "native_evidence": evidence,
                        }
                    except subprocess.TimeoutExpired:
                        entry["arm64_diagnostic"] = {"functional_ok": False, "reasons": ["timeout 60s"]}
                    print("[probe] independent AntennaPod ARM64 diagnostic: " +
                          json.dumps(entry["arm64_diagnostic"]), flush=True)
                    # Compare an independent interpreter-only run against
                    # the unchanged default/JIT result. Do not change scores.
                    shutil.rmtree(os.path.join(work, ".afw_data"), ignore_errors=True)
                    interpreter_env = dict(env, AFW_ARM64_INTERPRETER_ONLY="1")
                    try:
                        interp = run_probe_cmd("antennapod_arm64_interpreter",
                            base_cmd + ["--auto-exit=3000"], bmp,
                            os.path.join(shots, "antennapod_arm64_interpreter.png"),
                            env=interpreter_env)
                        ok, why = evaluate_functional(name, [interp], {})
                        entry["arm64_interpreter_diagnostic"] = {
                            "rc": interp["rc"], "ui_functional_ok": ok,
                            "reasons": why,
                            "native_evidence": native_evidence(interp["stdout"], interp["stderr"]),
                        }
                    except subprocess.TimeoutExpired:
                        entry["arm64_interpreter_diagnostic"] = {"ui_functional_ok": False,
                            "reasons": ["timeout 60s"]}
                    print("[probe] independent AntennaPod interpreter diagnostic: " +
                          json.dumps(entry["arm64_interpreter_diagnostic"]), flush=True)

            except subprocess.TimeoutExpired as te:
                print(f"[probe] {name} TIMEOUT (60s)", flush=True)
                if te.stdout:
                    out_s = te.stdout.decode("utf-8", "replace") if isinstance(te.stdout, bytes) else te.stdout
                    print("--- stdout ---\n" + out_s[-2500:], flush=True)
                if te.stderr:
                    err_s = te.stderr.decode("utf-8", "replace") if isinstance(te.stderr, bytes) else te.stderr
                    print("--- stderr ---\n" + err_s[-2500:], flush=True)
                report_apps.append({"app": name, "launch_ok": False, "functional_ok": False, "reasons": ["timeout 60s"]})

            shutil.rmtree(os.path.join(work, ".afw_data"), ignore_errors=True)
            try:
                os.remove(apk)
            except OSError:
                pass

        print(f"\n[probe] SUMMARY: launch={launch_passed}/{len(APPS)}, strict_functional={func_passed}/{len(APPS)}", flush=True)
        print("\n| App | Launch | Functional | Startup(ms) | Draw(ms) | FPS | PeakRAM(MB) | Colors | Errors | Notes |", flush=True)
        print("|---|---:|---:|---:|---:|---:|---:|---:|---:|---|", flush=True)
        for e in report_apps:
            m = e.get("metrics") or {}
            st = str(m.get("startup_ms", "-"))
            dr = f"{m['avg_draw_ms']:.2f}" if "avg_draw_ms" in m else "-"
            fps = f"{m['fps']:.1f}" if "fps" in m else "-"
            ram = f"{m['peak_ram_mb']:.1f}" if "peak_ram_mb" in m else "-"
            errs = f"F={e.get('fatal_errors',0)},S={e.get('sql_errors',0)}"
            notes = "; ".join(e.get("reasons") or ["ok"])
            print(
                f"| {e['app']} | {'PASS' if e['launch_ok'] else 'FAIL'} | "
                f"{'PASS' if e['functional_ok'] else 'FAIL'} | {st} | {dr} | {fps} | {ram} | "
                f"{e.get('colors', 0)} | {errs} | {notes} |",
                flush=True,
            )

        report_path = os.path.join(shots, "baseline_report.json")
        with open(report_path, "w", encoding="utf-8") as rf:
            json.dump({
                "launch_passed": launch_passed,
                "functional_passed": func_passed,
                "total_apps": len(APPS),
                "apps": report_apps,
            }, rf, indent=2)
        print(f"[probe] wrote baseline report: {report_path}", flush=True)
    finally:
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    main()
