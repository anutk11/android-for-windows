#!/usr/bin/env python3
"""
Android for Windows — Stage 1 & Stage 2 Compatibility Regression Gate & App Sweep Engine.

Key design guarantees:
  1. Multi-level pass taxonomy (never equates "window opened" or "non-blank bitmap"
     with a working app):
       INSTALL_PASS -> LOAD_PASS -> LAUNCH_PASS -> FIRST_FRAME_PASS ->
       INTERACTIVE_PASS -> FUNCTIONAL_PASS -> STABILITY_PASS
  2. Strict failure classification separating upstream/CI issues from real bugs:
       NONE, DOWNLOAD_FAILURE, APK_UNAVAILABLE, CI_INFRA_FAILURE,
       RUNTIME_FAILURE, DISPLAY_FAILURE, NATIVE_FAILURE, FUNCTIONAL_FAILURE
  3. Pinned reproducible catalogs (apps.toml + native-apps.toml):
       Regression/sweep modes enforce exact version_code, apk_size, and SHA-256.
       Upstream version discovery is isolated under --mode track-latest.
  4. Hard regression gate:
       Any baseline-passing app that drops below its committed required_level
       fails the process with exit code 1. Never auto-updates compat-baseline.json.
  5. Rule 5 compliance:
       All downloaded APKs and per-app runtime data are deleted in finally blocks.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import time
import tomllib
import urllib.error
import urllib.request
import zipfile
import zlib
from pathlib import Path
from typing import Any

LEVELS_ORDER = [
    "INSTALL_PASS",
    "LOAD_PASS",
    "LAUNCH_PASS",
    "FIRST_FRAME_PASS",
    "INTERACTIVE_PASS",
    "FUNCTIONAL_PASS",
    "STABILITY_PASS",
]
LEVEL_RANK = {lvl: i + 1 for i, lvl in enumerate(LEVELS_ORDER)}
LEVEL_RANK["NONE"] = 0

FAILURE_CLASSES = (
    "NONE",
    "DOWNLOAD_FAILURE",
    "APK_UNAVAILABLE",
    "CI_INFRA_FAILURE",
    "RUNTIME_FAILURE",
    "DISPLAY_FAILURE",
    "NATIVE_FAILURE",
    "FUNCTIONAL_FAILURE",
)

SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
METRICS_RE = re.compile(
    r"\[afw\] metrics:\s+startup_ms=(\d+)\s+frames=(\d+)\s+elapsed_ms=(\d+)\s+"
    r"fps=([0-9.]+)\s+avg_draw_ms=([0-9.]+)\s+peak_ram_mb=([0-9.]+)\s+"
    r"cur_ram_mb=([0-9.]+)\s+priv_ram_mb=([0-9.]+)"
)
UI_SUMMARY_RE = re.compile(
    r"\[afw\] ui summary:\s+top=(\S+)\s+views=(\d+)\s+visibleSized=(\d+)\s+texts=(\d+)"
)

DEFAULT_MIRRORS = [
    "https://f-droid.org/repo/",
    "https://ftp.lysator.liu.se/pub/fdroid/repo/",
    "https://mirrors.dotsrc.org/fdroid/repo/",
    "https://ftp.fau.de/fdroid/repo/",
    "https://f-droid.org/archive/",
    "https://ftp.lysator.liu.se/pub/fdroid/archive/",
    "https://mirrors.dotsrc.org/fdroid/archive/",
    "https://ftp.fau.de/fdroid/archive/",
]

NATIVE_ERROR_MARKERS = (
    "UnsatisfiedLinkError",
    "dlopen failed",
    "refusing to run",
    "exception 0xc0000005",
    "ACCESS_VIOLATION",
    "could not load",
    "arm64_emu: fatal",
)

FATAL_ERROR_MARKERS = (
    "UNCAUGHT SUMMARY:",
    "Exception in thread",
    "NoSuchMethodError:",
    "NoClassDefFoundError:",
    "UnsatisfiedLinkError:",
    "ClassCastException:",
    "NullPointerException:",
)

SQL_ERROR_MARKERS = (
    "SQLiteException",
    "SQLException",
    "SQL error",
    "syntax error",
)


def load_catalogs(paths: list[str]) -> tuple[list[str], list[dict[str, Any]]]:
    mirrors: list[str] = []
    apps: list[dict[str, Any]] = []
    seen_ids: set[str] = set()
    for p in paths:
        with open(p, "rb") as f:
            doc = tomllib.load(f)
        for m in doc.get("mirrors", []):
            if m not in mirrors:
                mirrors.append(m)
        for app in doc.get("app", []):
            app_id = app["id"]
            if app_id in seen_ids:
                raise ValueError(f"Duplicate app id in catalog: {app_id}")
            seen_ids.add(app_id)
            entry = dict(app)
            entry["_catalog"] = os.path.basename(p)
            apps.append(entry)
    if not mirrors:
        mirrors = list(DEFAULT_MIRRORS)
    return mirrors, apps


def verify_pinned_entry(app: dict[str, Any]) -> None:
    """Enforce strict version/hash pinning for regression and sweep modes."""
    url = str(app.get("download_url", ""))
    if not url or url.startswith("fdroid:") or "latest" in url.lower():
        raise ValueError(f"App {app.get('id')} uses non-pinned download_url: {url!r}")
    sha = str(app.get("sha256", "")).lower()
    if not SHA256_RE.match(sha):
        raise ValueError(f"App {app.get('id')} has invalid sha256: {sha!r}")
    if int(app.get("apk_size", 0)) <= 0:
        raise ValueError(f"App {app.get('id')} has invalid apk_size")
    if int(app.get("version_code", 0)) <= 0:
        raise ValueError(f"App {app.get('id')} has invalid version_code")


def download_pinned_apk(
    app: dict[str, Any],
    dest: str,
    mirrors: list[str],
    timeout: int = 60,
) -> tuple[bool, str, dict[str, Any]]:
    """
    Download an APK across pinned URL + mirrors, verifying exact size and SHA-256.
    Returns (ok, failure_class, detail_dict).
    """
    verify_pinned_entry(app)
    expected_sha = app["sha256"].lower()
    expected_size = int(app["apk_size"])
    fname = app["file"].lstrip("/")

    candidate_urls: list[str] = []
    primary = app.get("download_url")
    if primary:
        candidate_urls.append(primary)
    for m in mirrors:
        u = m.rstrip("/") + "/" + fname
        if u not in candidate_urls:
            candidate_urls.append(u)

    statuses: list[str] = []
    saw_not_found = 0
    saw_transient = 0

    for idx, url in enumerate(candidate_urls):
        tmp = f"{dest}.part"
        try:
            req = urllib.request.Request(
                url, headers={"User-Agent": "AndroidForWindows-RegressionGate/1.0"}
            )
            with urllib.request.urlopen(req, timeout=timeout) as resp, open(tmp, "wb") as out:
                h = hashlib.sha256()
                total = 0
                while True:
                    chunk = resp.read(131072)
                    if not chunk:
                        break
                    out.write(chunk)
                    h.update(chunk)
                    total += len(chunk)
            actual_sha = h.hexdigest().lower()
            if total != expected_size or actual_sha != expected_sha:
                statuses.append(
                    f"{url}: integrity mismatch (size={total}/{expected_size}, sha={actual_sha[:12]}/{expected_sha[:12]})"
                )
                saw_transient += 1
                try:
                    os.remove(tmp)
                except OSError:
                    pass
                continue
            os.replace(tmp, dest)
            return True, "NONE", {
                "url": url,
                "size": total,
                "sha256": actual_sha,
                "attempts": idx + 1,
            }
        except urllib.error.HTTPError as he:
            statuses.append(f"{url}: HTTP {he.code}")
            if he.code in (404, 410):
                saw_not_found += 1
            else:
                saw_transient += 1
        except Exception as exc:
            statuses.append(f"{url}: {type(exc).__name__}: {exc}")
            saw_transient += 1
        finally:
            if os.path.exists(tmp):
                try:
                    os.remove(tmp)
                except OSError:
                    pass

    if saw_not_found > 0 and saw_transient == 0:
        return False, "APK_UNAVAILABLE", {"errors": statuses}
    return False, "DOWNLOAD_FAILURE", {"errors": statuses}


def inspect_apk_zip(apk_path: str) -> tuple[bool, dict[str, Any]]:
    """Verify valid APK ZIP archive and inventory DEX + native ABIs."""
    try:
        with zipfile.ZipFile(apk_path, "r") as zf:
            names = zf.namelist()
            has_manifest = "AndroidManifest.xml" in names
            dex_files = sorted(n for n in names if re.match(r"^classes\d*\.dex$", n))
            abis = sorted(
                {
                    n.split("/")[1]
                    for n in names
                    if n.startswith("lib/") and n.endswith(".so") and len(n.split("/")) == 3
                }
            )
            ok = has_manifest and len(dex_files) >= 1
            return ok, {
                "has_manifest": has_manifest,
                "dex_count": len(dex_files),
                "detected_abis": abis,
            }
    except Exception as exc:
        return False, {"zip_error": str(exc)}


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
    return bw, bh, bdata[54 : 54 + bw * bh * 4]


def bmp_to_png(bmp_path: str, png_path: str) -> None:
    parsed = read_bmp_pixels(bmp_path)
    if not parsed:
        return
    with open(bmp_path, "rb") as f:
        b = f.read()
    w = struct.unpack_from("<i", b, 18)[0]
    h_raw = struct.unpack_from("<i", b, 22)[0]
    h = abs(h_raw)
    top_down = h_raw < 0
    raw = bytearray()
    stride = w * 4
    for y in range(h):
        src_y = y if top_down else (h - 1 - y)
        off = 54 + src_y * stride
        row = b[off : off + stride]
        raw.append(0)
        rgb = bytearray(w * 3)
        rgb[0::3] = row[2::4]
        rgb[1::3] = row[1::4]
        rgb[2::3] = row[0::4]
        raw.extend(rgb)

    def chunk(tag: bytes, payload: bytes) -> bytes:
        return (
            struct.pack(">I", len(payload))
            + tag
            + payload
            + struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF)
        )

    ihdr = struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)
    png = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", ihdr)
        + chunk(b"IDAT", zlib.compress(bytes(raw), 6))
        + chunk(b"IEND", b"")
    )
    os.makedirs(os.path.dirname(png_path), exist_ok=True)
    with open(png_path, "wb") as out:
        out.write(png)


def pixel_diff_pct(pix_a: bytes | None, pix_b: bytes | None) -> float:
    if not pix_a or not pix_b or len(pix_a) != len(pix_b):
        return -1.0
    n = len(pix_a) // 4
    if n == 0:
        return 0.0
    va = memoryview(pix_a).cast("I")
    vb = memoryview(pix_b).cast("I")
    diff = sum(1 for a, b in zip(va, vb) if a != b)
    return round((diff * 100.0) / n, 2)


def analyze_logs(stdout: str, stderr: str) -> dict[str, Any]:
    combined = (stdout or "") + "\n" + (stderr or "")
    lines = [
        l
        for l in combined.splitlines()
        if "UNPROVEN-DETAIL" not in l and "[audit] UNPROVEN:" not in l
    ]
    fatal: list[str] = []
    sql_errs: list[str] = []
    native_errs: list[str] = []
    csl_warns = 0
    for l in lines:
        if "SupportSQLiteLock" in l:
            continue
        if any(k in l for k in FATAL_ERROR_MARKERS):
            fatal.append(l.strip()[:200])
        if any(k in l for k in SQL_ERROR_MARKERS):
            sql_errs.append(l.strip()[:200])
        if any(k in l for k in NATIVE_ERROR_MARKERS):
            native_errs.append(l.strip()[:200])
        if "Failed to inflate ColorStateList" in l:
            csl_warns += 1

    metrics: dict[str, Any] = {}
    m = METRICS_RE.search(stdout or "")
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

    ui: dict[str, Any] = {}
    um = UI_SUMMARY_RE.search(stdout or "")
    if um:
        ui = {
            "top": um.group(1),
            "views": int(um.group(2)),
            "visible_sized": int(um.group(3)),
            "texts": int(um.group(4)),
        }

    loaded_apk = ("[afw] APK package:" in (stdout or "")) or (
        "[afw] APK activity:" in (stdout or "")
    )
    clean_shutdown = "[afw] clean shutdown" in (stdout or "")

    return {
        "loaded_apk": loaded_apk,
        "clean_shutdown": clean_shutdown,
        "metrics": metrics,
        "ui": ui,
        "fatal_count": len(fatal),
        "sql_error_count": len(sql_errs),
        "native_error_count": len(native_errs),
        "csl_warn_count": csl_warns,
        "sample_fatal": fatal[:5],
        "sample_sql": sql_errs[:3],
        "sample_native": native_errs[:3],
    }


def evaluate_app_run(
    app: dict[str, Any],
    install_ok: bool,
    install_failure_class: str,
    steps: list[dict[str, Any]],
    extra: dict[str, Any],
) -> dict[str, Any]:
    """
    Compute the 7-level pass taxonomy and strict failure classification for an app run.
    Pure function — fully unit-testable without invoking external processes.
    """
    levels = {lvl: False for lvl in LEVELS_ORDER}
    reasons: list[str] = []

    if not install_ok:
        fc = install_failure_class if install_failure_class in FAILURE_CLASSES else "DOWNLOAD_FAILURE"
        return {
            "app": app["id"],
            "package": app["package"],
            "version_code": app["version_code"],
            "tier": app.get("tier", "wide_sweep"),
            "levels": levels,
            "highest_level": "NONE",
            "failure_class": fc,
            "interaction_mode": "none",
            "reasons": extra.get("install_reasons") or [f"install failed ({fc})"],
            "metrics": {},
            "ui": {},
            "colors": 0,
            "fatal_errors": 0,
            "sql_errors": 0,
            "native_errors": 0,
            "extra": extra,
        }

    levels["INSTALL_PASS"] = True

    if not steps:
        return {
            "app": app["id"],
            "package": app["package"],
            "version_code": app["version_code"],
            "tier": app.get("tier", "wide_sweep"),
            "levels": levels,
            "highest_level": "INSTALL_PASS",
            "failure_class": "CI_INFRA_FAILURE",
            "interaction_mode": "none",
            "reasons": ["no execution steps recorded"],
            "metrics": {},
            "ui": {},
            "colors": 0,
            "fatal_errors": 0,
            "sql_errors": 0,
            "native_errors": 0,
            "extra": extra,
        }

    any_timeout = any(s.get("timeout", False) for s in steps)
    any_nonzero = any(s.get("rc", -1) != 0 for s in steps)
    fatal_total = sum(s["logs"]["fatal_count"] for s in steps)
    sql_total = sum(s["logs"]["sql_error_count"] for s in steps)
    native_total = sum(s["logs"]["native_error_count"] for s in steps)
    all_loaded = all(s["logs"]["loaded_apk"] for s in steps)
    all_clean_shutdown = all(s["logs"]["clean_shutdown"] for s in steps)

    # 2. LOAD_PASS: APK package/activity parsed & runtime entered
    if all_loaded:
        levels["LOAD_PASS"] = True
    else:
        reasons.append("runtime did not reach APK load/activity entry")

    # 3. LAUNCH_PASS: clean exit + non-empty visible view tree on final step and every non-transition step
    def _has_ui(s: dict[str, Any]) -> bool:
        return s["logs"]["ui"].get("views", 0) > 0 and s["logs"]["ui"].get("visible_sized", 0) > 0

    all_ui_present = _has_ui(steps[-1]) and all(
        _has_ui(s) for s in steps if not s.get("allow_activity_finish", False)
    )
    if levels["LOAD_PASS"] and not any_timeout and not any_nonzero and all_ui_present:
        levels["LAUNCH_PASS"] = True
    else:
        if any_timeout:
            reasons.append("step timed out")
        if any_nonzero:
            reasons.append(f"non-zero exit ({[s.get('rc') for s in steps]})")
        if not all_ui_present:
            reasons.append("no visible sized views")

    # 4. FIRST_FRAME_PASS: real rendered frame(s) + valid non-blank screenshot (>=3 distinct colors)
    def _has_metrics_frame(s: dict[str, Any]) -> bool:
        return s["logs"]["metrics"].get("frames", 0) >= 1 and s["logs"]["metrics"].get("startup_ms", 0) > 0

    all_frames_rendered = (
        all(s.get("bmp_ok", False) and s.get("colors", 0) >= 3 for s in steps)
        and _has_metrics_frame(steps[-1])
        and all(_has_metrics_frame(s) for s in steps if not s.get("allow_activity_finish", False))
    )
    if levels["LAUNCH_PASS"] and all_frames_rendered:
        levels["FIRST_FRAME_PASS"] = True
    elif levels["LAUNCH_PASS"]:
        reasons.append("blank/missing screenshot or zero rendered frames")

    # 5. INTERACTIVE_PASS: real interactive delta (when scripted) or live multi-frame UI loop, zero fatal errors
    last = steps[-1]
    min_diff = app.get("min_pixel_diff_pct")
    has_scripted_input = any(
        any(a.startswith("--inject-click=") or a.startswith("--inject-swipe=") for a in st.get("args", []))
        for st in app.get("test_scenarios", [])
    )
    interaction_mode = "none"
    interactive_reasons: list[str] = []

    if levels["FIRST_FRAME_PASS"]:
        if fatal_total > 0:
            interactive_reasons.append(f"{fatal_total} fatal/thread error(s)")
        if min_diff is not None:
            interaction_mode = "scripted_verified"
            measured_diff = float(extra.get("pixel_diff_pct", -1.0))
            if measured_diff < float(min_diff):
                interactive_reasons.append(
                    f"scripted UI interaction diff {measured_diff:.2f}% < {float(min_diff):.2f}%"
                )
        elif has_scripted_input:
            interaction_mode = "scripted_verified"
            if last["logs"]["metrics"].get("frames", 0) < 2:
                interactive_reasons.append("fewer than 2 frames after scripted input")
        else:
            interaction_mode = "event_loop_verified"
            if last["logs"]["metrics"].get("frames", 0) < 2:
                interactive_reasons.append("event loop rendered fewer than 2 frames")
            if last["logs"]["ui"].get("visible_sized", 0) < 1:
                interactive_reasons.append("no visible interactive views")

        if not interactive_reasons:
            levels["INTERACTIVE_PASS"] = True
        else:
            reasons.extend(interactive_reasons)

    # 6. FUNCTIONAL_PASS: INTERACTIVE_PASS + zero fatal/SQL errors + all app-specific assertions
    func_reasons: list[str] = []
    if levels["INTERACTIVE_PASS"]:
        if sql_total > 0:
            func_reasons.append(f"{sql_total} SQL error(s)")
        for req_s in app.get("required_stdout", []):
            if not any(req_s in (s.get("stdout") or "") for s in steps):
                func_reasons.append(f"missing required stdout marker {req_s!r}")
        top_act = last["logs"]["ui"].get("top", "")
        for forb in app.get("forbidden_top_activity", []):
            if forb in top_act:
                func_reasons.append(f"stuck on forbidden activity {top_act!r}")
        min_colors = app.get("min_colors")
        if min_colors is not None and last.get("colors", 0) < int(min_colors):
            func_reasons.append(f"colors {last.get('colors', 0)} < required {int(min_colors)}")
        if not func_reasons:
            levels["FUNCTIONAL_PASS"] = True
        else:
            reasons.extend(func_reasons)

    # 7. STABILITY_PASS: FUNCTIONAL_PASS + clean shutdown across final & non-transition steps + zero errors/timeouts
    all_clean_non_trans = last["logs"]["clean_shutdown"] and all(
        s["logs"]["clean_shutdown"] for s in steps if not s.get("allow_activity_finish", False)
    )
    if levels["FUNCTIONAL_PASS"] and all_clean_non_trans and not any_timeout and fatal_total == 0 and sql_total == 0:
        levels["STABILITY_PASS"] = True
    elif levels["FUNCTIONAL_PASS"] and not all_clean_non_trans:
        reasons.append("missing [afw] clean shutdown marker")

    highest = "NONE"
    for lvl in LEVELS_ORDER:
        if levels[lvl]:
            highest = lvl
        else:
            break

    # Strict failure classification
    if levels["STABILITY_PASS"]:
        failure_class = "NONE"
    elif native_total > 0:
        failure_class = "NATIVE_FAILURE"
    elif not levels["FIRST_FRAME_PASS"]:
        if any_timeout or any_nonzero or fatal_total > 0 or sql_total > 0 or not levels["LOAD_PASS"]:
            failure_class = "RUNTIME_FAILURE"
        else:
            failure_class = "DISPLAY_FAILURE"
    else:
        # App reached FIRST_FRAME_PASS (launched & rendered) but failed interactive/functional/stability
        failure_class = "FUNCTIONAL_FAILURE"

    return {
        "app": app["id"],
        "package": app["package"],
        "version_code": app["version_code"],
        "tier": app.get("tier", "wide_sweep"),
        "levels": levels,
        "highest_level": highest,
        "failure_class": failure_class,
        "interaction_mode": interaction_mode,
        "reasons": reasons,
        "metrics": last["logs"]["metrics"],
        "ui": last["logs"]["ui"],
        "colors": last.get("colors", 0),
        "fatal_errors": fatal_total,
        "sql_errors": sql_total,
        "native_errors": native_total,
        "sample_fatal": last["logs"]["sample_fatal"],
        "sample_sql": last["logs"]["sample_sql"],
        "sample_native": last["logs"]["sample_native"],
        "extra": extra,
    }


def evaluate_against_baseline(
    results: list[dict[str, Any]],
    baseline: dict[str, Any],
    max_infra_skips: int = 1,
) -> dict[str, Any]:
    """
    Compare run results against committed immutable compat-baseline.json.
    Returns structured summary with exit_code:
      0 = PASS (zero regressions, infra skips within allowed bound)
      1 = REGRESSION (one or more baseline apps dropped below required_level)
      2 = CI_INFRA_FAILURE (host infra error or infra_skips > max_infra_skips)
    """
    base_apps = baseline.get("apps", {})
    regressions: list[dict[str, Any]] = []
    improvements: list[dict[str, Any]] = []
    infra_skips: list[dict[str, Any]] = []
    ci_infra_failures: list[dict[str, Any]] = []
    perf_deltas: list[dict[str, Any]] = []

    for r in results:
        app_id = r["app"]
        fc = r["failure_class"]
        if fc == "CI_INFRA_FAILURE":
            ci_infra_failures.append({"app": app_id, "reasons": r["reasons"]})
            continue
        if fc in ("DOWNLOAD_FAILURE", "APK_UNAVAILABLE"):
            infra_skips.append({"app": app_id, "failure_class": fc, "reasons": r["reasons"]})
            continue
        if app_id not in base_apps:
            continue

        b = base_apps[app_id]
        req_lvl = b["required_level"]
        req_rank = LEVEL_RANK[req_lvl]
        got_lvl = r["highest_level"]
        got_rank = LEVEL_RANK[got_lvl]

        if got_rank < req_rank:
            regressions.append(
                {
                    "app": app_id,
                    "required_level": req_lvl,
                    "achieved_level": got_lvl,
                    "failure_class": fc,
                    "reasons": r["reasons"],
                }
            )
        elif got_rank > req_rank:
            improvements.append(
                {
                    "app": app_id,
                    "previous_level": req_lvl,
                    "achieved_level": got_lvl,
                }
            )

        bm = b.get("baseline_metrics") or {}
        rm = r.get("metrics") or {}
        if bm.get("startup_ms", 0) > 0 and rm.get("startup_ms", 0) > 0:
            perf_deltas.append(
                {
                    "app": app_id,
                    "startup_ms_delta": rm["startup_ms"] - bm["startup_ms"],
                    "peak_ram_mb_delta": round(
                        rm.get("peak_ram_mb", 0.0) - bm.get("peak_ram_mb", 0.0), 1
                    ),
                    "priv_ram_mb_delta": round(
                        rm.get("priv_ram_mb", 0.0) - bm.get("priv_ram_mb", 0.0), 1
                    ),
                }
            )

    if regressions:
        exit_code = 1
        verdict = "REGRESSION_FAILED"
    elif ci_infra_failures or len(infra_skips) > max_infra_skips:
        exit_code = 2
        verdict = "INFRA_FAILED"
    else:
        exit_code = 0
        verdict = "GATE_PASSED"

    return {
        "verdict": verdict,
        "exit_code": exit_code,
        "baseline_commit": baseline.get("baseline_commit"),
        "baseline_ci_run_id": baseline.get("baseline_ci_run_id"),
        "regressions": regressions,
        "improvements": improvements,
        "infra_skips": infra_skips,
        "ci_infra_failures": ci_infra_failures,
        "max_infra_skips": max_infra_skips,
        "perf_deltas": perf_deltas,
    }


def run_loader_step(
    label: str,
    cmd: list[str],
    bmp_path: str,
    png_dest: str | None,
    timeout_s: int = 60,
) -> dict[str, Any]:
    try:
        os.remove(bmp_path)
    except OSError:
        pass
    try:
        r = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout_s)
        stdout, stderr, rc, timed_out = r.stdout or "", r.stderr or "", r.returncode, False
    except subprocess.TimeoutExpired as te:
        stdout = te.stdout.decode("utf-8", "replace") if isinstance(te.stdout, bytes) else (te.stdout or "")
        stderr = te.stderr.decode("utf-8", "replace") if isinstance(te.stderr, bytes) else (te.stderr or "")
        rc, timed_out = -1, True

    logs = analyze_logs(stdout, stderr)
    bmp_ok = False
    colors = 0
    pixels = None
    parsed = read_bmp_pixels(bmp_path)
    if parsed:
        _, _, pixels = parsed
        colors = len(set(memoryview(pixels).cast("I")))
        bmp_ok = colors >= 3
        if png_dest:
            try:
                bmp_to_png(bmp_path, png_dest)
            except Exception:
                pass

    return {
        "label": label,
        "rc": rc,
        "timeout": timed_out,
        "bmp_ok": bmp_ok,
        "colors": colors,
        "pixels": pixels,
        "logs": logs,
        "stdout": stdout,
        "stderr": stderr,
    }


def run_track_latest(apps: list[dict[str, Any]], out_path: str) -> int:
    """Query F-Droid API for newer upstream versions (isolated from regression gate)."""
    drift: list[dict[str, Any]] = []
    errors = 0
    for app in apps:
        pkg = app["package"]
        url = f"https://f-droid.org/api/v1/packages/{pkg}"
        try:
            req = urllib.request.Request(
                url, headers={"User-Agent": "AndroidForWindows-LatestTracker/1.0"}
            )
            with urllib.request.urlopen(req, timeout=20) as resp:
                info = json.loads(resp.read().decode("utf-8"))
            latest_vc = int(info.get("suggestedVersionCode") or 0)
            pinned_vc = int(app["version_code"])
            drift.append(
                {
                    "app": app["id"],
                    "package": pkg,
                    "pinned_version_code": pinned_vc,
                    "latest_version_code": latest_vc,
                    "up_to_date": latest_vc == pinned_vc,
                }
            )
        except Exception as exc:
            errors += 1
            drift.append(
                {
                    "app": app["id"],
                    "package": pkg,
                    "pinned_version_code": int(app["version_code"]),
                    "error": str(exc),
                }
            )
    os.makedirs(os.path.dirname(out_path) or ".", exist_ok=True)
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(
            {
                "mode": "track-latest",
                "checked": len(apps),
                "outdated": sum(1 for d in drift if d.get("up_to_date") is False),
                "errors": errors,
                "apps": drift,
            },
            f,
            indent=2,
        )
    print(f"[track-latest] checked={len(apps)} outdated={sum(1 for d in drift if d.get('up_to_date') is False)} errors={errors} -> {out_path}")
    return 0


def render_markdown_summary(results: list[dict[str, Any]], gate: dict[str, Any] | None) -> str:
    lines = [
        "# Android for Windows — Compatibility Regression Report",
        "",
    ]
    if gate:
        lines.append(f"- **Verdict:** `{gate['verdict']}` (exit code `{gate['exit_code']}`)")
        lines.append(f"- **Baseline commit:** `{gate.get('baseline_commit')}` (CI `{gate.get('baseline_ci_run_id')}`)")
        lines.append(f"- **Regressions:** {len(gate['regressions'])} | **Improvements:** {len(gate['improvements'])} | **Infra skips:** {len(gate['infra_skips'])}/{gate['max_infra_skips']}")
        lines.append("")

    level_counts = {lvl: sum(1 for r in results if r["levels"].get(lvl)) for lvl in LEVELS_ORDER}
    lines.append("## Level Summary")
    lines.append(" | ".join(f"`{k}`: **{v}/{len(results)}**" for k, v in level_counts.items()))
    lines.append("")
    lines.append("| App | Tier | Highest Level | Failure Class | Interaction | Startup(ms) | PeakRAM(MB) | PrivCommit(MB) | Colors | Notes |")
    lines.append("|---|---|---|---|---|---:|---:|---:|---:|---|")
    for r in results:
        m = r.get("metrics") or {}
        st = str(m.get("startup_ms", "-"))
        ram = f"{m['peak_ram_mb']:.1f}" if "peak_ram_mb" in m else "-"
        priv = f"{m['priv_ram_mb']:.1f}" if "priv_ram_mb" in m else "-"
        notes = "; ".join(r.get("reasons") or ["ok"])
        lines.append(
            f"| `{r['app']}` | {r['tier']} | **{r['highest_level']}** | `{r['failure_class']}` | "
            f"{r['interaction_mode']} | {st} | {ram} | {priv} | {r.get('colors', 0)} | {notes} |"
        )
    if gate and gate["regressions"]:
        lines.append("")
        lines.append("## Blocking Regressions")
        for reg in gate["regressions"]:
            lines.append(
                f"- **`{reg['app']}`**: required `{reg['required_level']}`, got `{reg['achieved_level']}` "
                f"(`{reg['failure_class']}`): {'; '.join(reg['reasons'])}"
            )
    return "\n".join(lines) + "\n"


def write_baseline_proposal(
    proposal_path: str, baseline_path: str, results: list[dict[str, Any]]
) -> None:
    """Write a non-destructive proposal file; NEVER overwrite compat-baseline.json."""
    if os.path.abspath(proposal_path) == os.path.abspath(baseline_path):
        raise ValueError(
            "Refusing to overwrite committed compat-baseline.json directly; "
            "write to a separate proposal path for explicit human review."
        )
    proposal = {
        "schema_version": 1,
        "generated_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "proposal_only": True,
        "apps": {
            r["app"]: {
                "package": r["package"],
                "version_code": r["version_code"],
                "tier": r["tier"],
                "proposed_level": r["highest_level"],
                "failure_class": r["failure_class"],
                "metrics": r["metrics"],
            }
            for r in results
        },
    }
    os.makedirs(os.path.dirname(proposal_path) or ".", exist_ok=True)
    with open(proposal_path, "w", encoding="utf-8") as f:
        json.dump(proposal, f, indent=2)


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="AFW Stage 1 & 2 Compatibility Regression Gate")
    ap.add_argument(
        "--catalog",
        action="append",
        default=None,
        help="Path(s) to TOML app catalog(s). Defaults to apps.toml + native-apps.toml.",
    )
    ap.add_argument(
        "--baseline",
        default="tests/app-sweep/compat-baseline.json",
        help="Path to committed immutable baseline JSON.",
    )
    ap.add_argument(
        "--mode",
        choices=("gate", "sweep", "track-latest"),
        default="gate",
        help="gate = blocking baseline regression check; sweep = broad informational sweep; track-latest = upstream drift audit.",
    )
    ap.add_argument(
        "--tier",
        choices=("fast_gate", "baseline_watch", "wide_sweep", "all"),
        default="fast_gate",
        help="Subset of catalog apps to run.",
    )
    ap.add_argument("--app", action="append", default=None, help="Run specific app id(s) only.")
    ap.add_argument("--limit", type=int, default=0, help="Optional cap on number of apps run.")
    ap.add_argument("--loader", default=os.path.join("out", "afw-loader.exe"))
    ap.add_argument("--runtime-dir", default="out")
    ap.add_argument("--out-dir", default=os.path.join("out", "regression_gate"))
    ap.add_argument("--timeout", type=int, default=60)
    ap.add_argument("--stability-cycles", type=int, default=1)
    ap.add_argument("--max-infra-skips", type=int, default=1)
    ap.add_argument("--strict-network", action="store_true", help="Equivalent to --max-infra-skips=0.")
    ap.add_argument("--write-baseline-proposal", default=None)
    args = ap.parse_args(argv)

    catalogs = args.catalog or [
        "tests/app-sweep/apps.toml",
        "tests/app-sweep/native-apps.toml",
    ]
    mirrors, all_apps = load_catalogs(catalogs)

    if args.app:
        wanted = set(args.app)
        selected = [a for a in all_apps if a["id"] in wanted]
    elif args.tier == "all":
        selected = list(all_apps)
    else:
        selected = [a for a in all_apps if a.get("tier") == args.tier]

    if args.limit > 0:
        selected = selected[: args.limit]

    if not selected:
        print("[gate] ERROR: no apps matched selection", file=sys.stderr)
        return 2

    if args.mode == "track-latest":
        return run_track_latest(selected, os.path.join(args.out_dir, "latest_drift.json"))

    # Verify host CI runtime infrastructure exists before blaming apps
    if not os.path.isfile(args.loader) or not os.path.isdir(args.runtime_dir):
        print(
            f"[gate] CI_INFRA_FAILURE: loader={args.loader!r} (exists={os.path.isfile(args.loader)}), "
            f"runtime_dir={args.runtime_dir!r} (exists={os.path.isdir(args.runtime_dir)})",
            file=sys.stderr,
        )
        return 2

    work_dir = os.path.join("out", "regression_work")
    shots_dir = os.path.join(args.out_dir, "shots")
    shutil.rmtree(work_dir, ignore_errors=True)
    os.makedirs(work_dir, exist_ok=True)
    os.makedirs(shots_dir, exist_ok=True)

    results: list[dict[str, Any]] = []
    try:
        for app in selected:
            app_id = app["id"]
            apk_path = os.path.join(work_dir, f"{app_id}.apk")
            bmp_path = os.path.join(work_dir, f"{app_id}.bmp")
            png_path = os.path.join(shots_dir, f"{app_id}.png")
            print(
                f"\n================ GATE APP: {app_id} ({app['package']} v{app['version_code']}) ================",
                flush=True,
            )

            dl_ok, dl_fc, dl_info = download_pinned_apk(app, apk_path, mirrors, timeout=args.timeout)
            if not dl_ok:
                print(f"[gate] {app_id}: {dl_fc}: {dl_info.get('errors', [])[:2]}", flush=True)
                results.append(
                    evaluate_app_run(
                        app,
                        install_ok=False,
                        install_failure_class=dl_fc,
                        steps=[],
                        extra={"install_reasons": dl_info.get("errors", [])[:3]},
                    )
                )
                continue

            zip_ok, zip_info = inspect_apk_zip(apk_path)
            if not zip_ok:
                print(f"[gate] {app_id}: invalid APK ZIP: {zip_info}", flush=True)
                results.append(
                    evaluate_app_run(
                        app,
                        install_ok=False,
                        install_failure_class="DOWNLOAD_FAILURE",
                        steps=[],
                        extra={"install_reasons": [f"invalid APK structure: {zip_info}"]},
                    )
                )
                try:
                    os.remove(apk_path)
                except OSError:
                    pass
                continue

            print(
                f"[gate] verified {app_id}: {dl_info['size']} bytes sha256={dl_info['sha256'][:12]}... "
                f"dex={zip_info['dex_count']} abis={zip_info['detected_abis']}",
                flush=True,
            )

            base_cmd = [
                args.loader,
                "--apk",
                apk_path,
                f"--runtime-dir={args.runtime_dir}",
                "--headless",
                "--crash-veh",
                f"--screenshot={bmp_path}",
                "--watchdog=45",
            ]

            scenarios = app.get("test_scenarios") or [{"name": "launch", "args": ["--auto-exit=2000"]}]
            steps: list[dict[str, Any]] = []
            extra: dict[str, Any] = {"apk_info": zip_info, "download_url": dl_info["url"]}

            cycles = max(1, int(args.stability_cycles))
            for cyc in range(cycles):
                for s_idx, st in enumerate(scenarios):
                    is_last = (cyc == cycles - 1) and (s_idx == len(scenarios) - 1)
                    step_png = png_path if is_last else os.path.join(shots_dir, f"{app_id}_{st['name']}.png")
                    res = run_loader_step(
                        f"{app_id}_{st['name']}_c{cyc}",
                        base_cmd + list(st.get("args", [])),
                        bmp_path,
                        step_png,
                        timeout_s=args.timeout,
                    )
                    res["allow_activity_finish"] = bool(st.get("allow_activity_finish", False))
                    steps.append(res)
                    if st.get("clean_data_after"):
                        shutil.rmtree(os.path.join(work_dir, ".afw_data"), ignore_errors=True)
                shutil.rmtree(os.path.join(work_dir, ".afw_data"), ignore_errors=True)

            diff_pair = app.get("diff_pair")
            if diff_pair and len(diff_pair) == 2 and max(diff_pair) < len(steps):
                a_i, b_i = int(diff_pair[0]), int(diff_pair[1])
                extra["pixel_diff_pct"] = pixel_diff_pct(steps[a_i]["pixels"], steps[b_i]["pixels"])

            # Free large pixel buffers immediately after diff calculation
            for s in steps:
                s["pixels"] = None

            ev = evaluate_app_run(
                app,
                install_ok=True,
                install_failure_class="NONE",
                steps=steps,
                extra=extra,
            )
            print(
                f"[gate] RESULT {app_id}: level={ev['highest_level']} failure_class={ev['failure_class']} "
                f"interaction={ev['interaction_mode']} colors={ev['colors']} reasons={ev['reasons']}",
                flush=True,
            )
            results.append(ev)

            try:
                os.remove(apk_path)
            except OSError:
                pass
            shutil.rmtree(os.path.join(work_dir, ".afw_data"), ignore_errors=True)

        gate_summary: dict[str, Any] | None = None
        if args.mode == "gate":
            with open(args.baseline, "r", encoding="utf-8") as bf:
                baseline = json.load(bf)
            max_skips = 0 if args.strict_network else args.max_infra_skips
            gate_summary = evaluate_against_baseline(results, baseline, max_infra_skips=max_skips)

        md = render_markdown_summary(results, gate_summary)
        print("\n" + md, flush=True)

        os.makedirs(args.out_dir, exist_ok=True)
        with open(os.path.join(args.out_dir, "regression_report.json"), "w", encoding="utf-8") as rf:
            json.dump(
                {
                    "mode": args.mode,
                    "tier": args.tier,
                    "total_apps": len(results),
                    "gate": gate_summary,
                    "apps": results,
                },
                rf,
                indent=2,
            )
        with open(os.path.join(args.out_dir, "regression_summary.md"), "w", encoding="utf-8") as mf:
            mf.write(md)

        if args.write_baseline_proposal:
            write_baseline_proposal(args.write_baseline_proposal, args.baseline, results)
            print(f"[gate] wrote baseline proposal: {args.write_baseline_proposal}", flush=True)

        if gate_summary:
            return int(gate_summary["exit_code"])
        return 0
    finally:
        # Rule 5: never leave downloaded APKs or extracted app data behind
        shutil.rmtree(work_dir, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
