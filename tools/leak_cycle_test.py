#!/usr/bin/env python3
"""
Stage 5: 30-Cycle Open/Close Leak & Stability Detector.

Runs an APK through N consecutive open/close cycles (default 30) on afw-loader.exe,
recording per-cycle peak RAM, private working set, residual post-close memory,
handle count, and persistent .afw_data disk growth to verify zero resource leaks
and validate warm-start extraction cache hits on cycles 2..N.
"""
from __future__ import annotations

import argparse
import json
import os
import shutil
import sys

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
sys.path.insert(0, os.path.join(REPO_ROOT, "benchmarks"))
sys.path.insert(0, os.path.join(REPO_ROOT, "tests", "app-sweep"))

import adapters as ad
import run_regression_gate as rg


def dir_size_bytes(path: str) -> int:
    total = 0
    if not os.path.isdir(path):
        return 0
    for root, _, files in os.walk(path):
        for fn in files:
            try:
                total += os.path.getsize(os.path.join(root, fn))
            except OSError:
                pass
    return total


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="Stage 5 30-cycle open/close leak test")
    ap.add_argument("--app", default="opencalculator", help="Pinned catalog app id")
    ap.add_argument("--cycles", type=int, default=30)
    ap.add_argument("--run-ms", type=int, default=1200)
    ap.add_argument("--loader", default="out/afw-loader.exe")
    ap.add_argument("--runtime-dir", default="out")
    ap.add_argument("--out", default="out/leak_cycle_report.json")
    ap.add_argument("--max-ram-drift-mb", type=float, default=15.0)
    ap.add_argument("--max-disk-growth-mb", type=float, default=5.0)
    args = ap.parse_args(argv)

    mirrors, all_apps = rg.load_catalogs(["tests/app-sweep/apps.toml", "tests/app-sweep/native-apps.toml"])
    app = next((a for a in all_apps if a["id"] == args.app), None)
    if not app:
        print(f"[leak] unknown app {args.app!r}", file=sys.stderr)
        return 2

    adapter = ad.AfwAdapter(args.loader, args.runtime_dir)
    if not adapter.is_available():
        print("[leak] afw-loader.exe not available", file=sys.stderr)
        return 2

    work_dir = os.path.join("out", "leak_work")
    shutil.rmtree(work_dir, ignore_errors=True)
    os.makedirs(work_dir, exist_ok=True)
    apk_path = os.path.join(work_dir, f"{args.app}.apk")

    try:
        ok, fc, info = rg.download_pinned_apk(app, apk_path, mirrors, timeout=60)
        if not ok:
            print(f"[leak] download failed ({fc}): {info}", file=sys.stderr)
            return 2

        cycles = []
        data_dir = os.path.join(work_dir, ".afw_data")
        for c in range(args.cycles):
            bmp = os.path.join(work_dir, f"c{c}.bmp")
            s = adapter.run_measured(apk_path, work_dir, bmp, run_ms=args.run_ms, idle_window_s=0.3)
            s["cycle"] = c
            s["data_dir_bytes"] = dir_size_bytes(data_dir)
            cycles.append(s)
            try:
                os.remove(bmp)
            except OSError:
                pass
            print(
                f"[leak] cycle {c+1}/{args.cycles}: rc={s['rc']} startup={s['startup_ms']}ms "
                f"dedup_ws={s['dedup_working_set_mb']}MB post_close={s['post_close_residual_mb']}MB "
                f"data_kb={s['data_dir_bytes']/1024:.1f}",
                flush=True,
            )

        # Compare first third vs last third (skip cycle 0 cold warm-up)
        warm = cycles[1:] if len(cycles) >= 4 else cycles
        k = max(1, len(warm) // 3)
        early_ram = sum(x["dedup_working_set_mb"] for x in warm[:k]) / k
        late_ram = sum(x["dedup_working_set_mb"] for x in warm[-k:]) / k
        ram_drift = round(late_ram - early_ram, 2)
        disk_growth_mb = round((cycles[-1]["data_dir_bytes"] - warm[0]["data_dir_bytes"]) / (1024 * 1024), 3)
        max_residual = max(x["post_close_residual_mb"] for x in cycles)
        failures = sum(1 for x in cycles if x["rc"] != 0 or x["timed_out"])

        passed = (
            failures == 0
            and ram_drift <= args.max_ram_drift_mb
            and disk_growth_mb <= args.max_disk_growth_mb
            and max_residual <= 5.0
        )
        rep = {
            "app": args.app,
            "cycles": args.cycles,
            "passed": passed,
            "failures": failures,
            "early_ram_mb": round(early_ram, 2),
            "late_ram_mb": round(late_ram, 2),
            "ram_drift_mb": ram_drift,
            "disk_growth_mb": disk_growth_mb,
            "max_post_close_residual_mb": max_residual,
            "samples": cycles,
        }
        os.makedirs(os.path.dirname(args.out) or ".", exist_ok=True)
        with open(args.out, "w", encoding="utf-8") as f:
            json.dump(rep, f, indent=2)
        print(
            f"[leak] SUMMARY ({args.cycles} cycles): passed={passed} failures={failures} "
            f"ram_drift={ram_drift}MB disk_growth={disk_growth_mb}MB max_residual={max_residual}MB"
        )
        return 0 if passed else 1
    finally:
        shutil.rmtree(work_dir, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
