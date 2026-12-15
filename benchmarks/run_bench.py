#!/usr/bin/env python3
"""
Android for Windows — Stage 3 Independent Competitor Benchmark Lab.

Benchmarks AFW (and optionally official installed releases of Gesher and Andruna
on the exact same Windows hardware, identical SHA-256-pinned APKs, identical resolution,
and identical cold/warm/concurrency scenarios).

Outputs standalone HTML, JSON, and CSV reports displaying functional compatibility
alongside every performance metric, and NEVER claiming a competitor win without
shared-hardware measurements.
"""
from __future__ import annotations

import argparse
import csv
import html
import json
import os
import shutil
import subprocess
import sys
import time
from typing import Any

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(REPO_ROOT, "tests", "app-sweep"))

import adapters as ad
import run_regression_gate as rg
import win_metrics as wm

STRATEGIC_GOALS = {
    "ram_advantage_goal": ">= 30% less RAM vs competitors in core scenarios [GOAL — NOT A CLAIM]",
    "startup_advantage_goal": ">= 30% faster cold startup vs competitors [GOAL — NOT A CLAIM]",
    "simple_app_ram_goal_mb": {"initial": 120, "stretch": 80},
    "medium_app_ram_goal_mb": {"initial": 200, "stretch": 150},
    "cold_startup_goal_ms": {"initial": 3000, "stretch": 1500},
    "reference_hardware": "Windows 11 x64 | Intel Core i5-1135G7 | Intel Integrated Graphics | 8GB RAM",
}


def evaluate_comparison_validity(runtime_runs: list[dict[str, Any]]) -> dict[str, Any]:
    """
    Enforce strict scientific fairness:
      - Never declare a competitor performance win when only 1 runtime was measured
        or when hardware fingerprints differ.
    """
    runtimes = sorted({r["runtime"] for r in runtime_runs})
    hw_sigs = {
        json.dumps(r.get("hardware_fingerprint") or {}, sort_keys=True)
        for r in runtime_runs
    }
    if len(runtimes) < 2:
        return {
            "status": "SINGLE_RUNTIME_BASELINE",
            "comparable": False,
            "runtimes": runtimes,
            "notice": (
                "Only one runtime was measured on this host. Competitor comparison is NOT valid; "
                "all values represent a single-runtime measured baseline only."
            ),
        }
    if len(hw_sigs) > 1:
        return {
            "status": "NON_COMPARABLE_HARDWARE",
            "comparable": False,
            "runtimes": runtimes,
            "notice": (
                "Hardware fingerprints differ across runs. Refusing to compute cross-runtime win/loss claims."
            ),
        }
    return {
        "status": "COMPARABLE_SHARED_HARDWARE",
        "comparable": True,
        "runtimes": runtimes,
        "notice": "All runtimes were measured on identical hardware, OS version, resolution, and SHA-256-pinned APKs.",
    }


def summarize_samples(samples: list[dict[str, Any]]) -> dict[str, Any]:
    def col(k: str) -> list[float]:
        return [float(s[k]) for s in samples if s.get(k) is not None]

    return {
        "repeats": len(samples),
        "startup_ms": wm.compute_percentiles(col("startup_ms")),
        "ttff_ms": wm.compute_percentiles(col("ttff_ms")),
        "tti_ms": wm.compute_percentiles(col("tti_ms")),
        "wall_ms": wm.compute_percentiles(col("wall_ms")),
        "private_bytes_mb": wm.compute_percentiles(col("private_bytes_mb")),
        "private_working_set_mb": wm.compute_percentiles(col("private_working_set_mb")),
        "dedup_working_set_mb": wm.compute_percentiles(col("dedup_working_set_mb")),
        "total_working_set_mb": wm.compute_percentiles(col("total_working_set_mb")),
        "shared_pages_mb": wm.compute_percentiles(col("shared_pages_mb")),
        "peak_ram_mb": wm.compute_percentiles(col("peak_ram_mb")),
        "gpu_memory_mb": wm.compute_percentiles(col("gpu_memory_mb")),
        "idle_cpu_one_core_pct": wm.compute_percentiles(col("idle_cpu_one_core_pct")),
        "idle_cpu_system_pct": wm.compute_percentiles(col("idle_cpu_system_pct")),
        "cpu_total_ms": wm.compute_percentiles(col("cpu_total_ms")),
        "threads_peak": wm.compute_percentiles(col("threads_peak")),
        "handles_peak": wm.compute_percentiles(col("handles_peak")),
        "io_read_bytes": wm.compute_percentiles(col("io_read_bytes")),
        "io_write_bytes": wm.compute_percentiles(col("io_write_bytes")),
        "fps": wm.compute_percentiles(col("fps")),
        "frame_p50_ms": wm.compute_percentiles(col("frame_p50_ms")),
        "frame_p95_ms": wm.compute_percentiles(col("frame_p95_ms")),
        "frame_p99_ms": wm.compute_percentiles(col("frame_p99_ms")),
        "input_latency_ms": wm.compute_percentiles(col("input_latency_ms")),
        "post_close_residual_mb": wm.compute_percentiles(col("post_close_residual_mb")),
        "functional_levels": sorted({s.get("functional_level", "UNKNOWN") for s in samples}),
    }


def run_concurrency_benchmark(
    adapter: ad.RuntimeAdapter,
    apk_path: str,
    work_root: str,
    counts: list[int],
    run_ms: int = 3500,
    resolution: str = "420x740",
) -> list[dict[str, Any]]:
    """Measure aggregate deduplicated RAM & marginal RAM per app for 1, 2, 5 concurrent apps."""
    out: list[dict[str, Any]] = []
    base_dedup_mb: float | None = None
    for n in counts:
        procs: list[subprocess.Popen] = []
        sub_dirs: list[str] = []
        try:
            for i in range(n):
                sd = os.path.join(work_root, f"conc_{n}_{i}")
                os.makedirs(sd, exist_ok=True)
                sub_dirs.append(sd)
                bmp = os.path.join(sd, f"shot_{i}.bmp")
                cmd = adapter.build_command(apk_path, sd, bmp, run_ms, resolution)
                procs.append(
                    subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                )

            peak_dedup = 0.0
            peak_priv_ws = 0.0
            peak_priv_bytes = 0.0
            peak_raw_ws = 0.0
            peak_shared = 0.0
            peak_threads = 0
            peak_handles = 0
            t0 = time.monotonic()
            while any(p.poll() is None for p in procs) and (time.monotonic() - t0) < 45:
                live = [p.pid for p in procs if p.poll() is None]
                if not live:
                    break
                s = wm.sample_process_tree(live, adapter.helper_process_names)
                if s["process_count"] > 0:
                    peak_dedup = max(peak_dedup, s["dedup_working_set_mb"])
                    peak_priv_ws = max(peak_priv_ws, s["private_working_set_mb"])
                    peak_priv_bytes = max(peak_priv_bytes, s["private_bytes_mb"])
                    peak_raw_ws = max(peak_raw_ws, s["total_working_set_raw_mb"])
                    peak_shared = max(peak_shared, s["shared_pages_max_mb"])
                    peak_threads = max(peak_threads, s["threads"])
                    peak_handles = max(peak_handles, s["handles"])
                time.sleep(0.2)

            for p in procs:
                if p.poll() is None:
                    p.kill()
                p.wait(timeout=5)
            time.sleep(0.2)
            post = wm.sample_process_tree([], adapter.helper_process_names)

            if n == 1:
                base_dedup_mb = peak_dedup
            marginal = (
                round((peak_dedup - base_dedup_mb) / (n - 1), 2)
                if (n > 1 and base_dedup_mb is not None)
                else None
            )
            out.append(
                {
                    "runtime": adapter.name,
                    "concurrent_apps": n,
                    "dedup_working_set_mb": round(peak_dedup, 2),
                    "private_working_set_mb": round(peak_priv_ws, 2),
                    "private_bytes_mb": round(peak_priv_bytes, 2),
                    "total_working_set_raw_mb": round(peak_raw_ws, 2),
                    "shared_pages_max_mb": round(peak_shared, 2),
                    "marginal_dedup_ram_per_app_mb": marginal,
                    "threads_peak": peak_threads,
                    "handles_peak": peak_handles,
                    "post_close_residual_mb": post["private_working_set_mb"],
                }
            )
        finally:
            for sd in sub_dirs:
                shutil.rmtree(sd, ignore_errors=True)
    return out


def write_csv_report(path: str, rows: list[dict[str, Any]]) -> None:
    fields = [
        "runtime",
        "app",
        "package",
        "apk_sha256",
        "scenario",
        "repeats",
        "functional_levels",
        "startup_p50_ms",
        "ttff_p50_ms",
        "tti_p50_ms",
        "private_ws_p50_mb",
        "dedup_ws_p50_mb",
        "total_ws_p50_mb",
        "shared_pages_p50_mb",
        "private_bytes_p50_mb",
        "peak_ram_p50_mb",
        "gpu_memory_p50_mb",
        "idle_cpu_1core_p50_pct",
        "cpu_total_p50_ms",
        "threads_p50",
        "handles_p50",
        "io_read_bytes_p50",
        "io_write_bytes_p50",
        "fps_p50",
        "frame_p50_ms",
        "frame_p95_ms",
        "frame_p99_ms",
        "input_latency_p50_ms",
        "post_close_residual_p50_mb",
    ]
    os.makedirs(os.path.dirname(path) or ".", exist_ok=True)
    with open(path, "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=fields)
        w.writeheader()
        for r in rows:
            s = r["summary"]
            w.writerow(
                {
                    "runtime": r["runtime"],
                    "app": r["app"],
                    "package": r["package"],
                    "apk_sha256": r["apk_sha256"][:16],
                    "scenario": r["scenario"],
                    "repeats": s["repeats"],
                    "functional_levels": ";".join(s["functional_levels"]),
                    "startup_p50_ms": s["startup_ms"]["p50"],
                    "ttff_p50_ms": s["ttff_ms"]["p50"],
                    "tti_p50_ms": s["tti_ms"]["p50"],
                    "private_ws_p50_mb": s["private_working_set_mb"]["p50"],
                    "dedup_ws_p50_mb": s["dedup_working_set_mb"]["p50"],
                    "total_ws_p50_mb": s["total_working_set_mb"]["p50"],
                    "shared_pages_p50_mb": s["shared_pages_mb"]["p50"],
                    "private_bytes_p50_mb": s["private_bytes_mb"]["p50"],
                    "peak_ram_p50_mb": s["peak_ram_mb"]["p50"],
                    "gpu_memory_p50_mb": s["gpu_memory_mb"]["p50"],
                    "idle_cpu_1core_p50_pct": s["idle_cpu_one_core_pct"]["p50"],
                    "cpu_total_p50_ms": s["cpu_total_ms"]["p50"],
                    "threads_p50": s["threads_peak"]["p50"],
                    "handles_p50": s["handles_peak"]["p50"],
                    "io_read_bytes_p50": s["io_read_bytes"]["p50"],
                    "io_write_bytes_p50": s["io_write_bytes"]["p50"],
                    "fps_p50": s["fps"]["p50"],
                    "frame_p50_ms": s["frame_p50_ms"]["p50"],
                    "frame_p95_ms": s["frame_p95_ms"]["p50"],
                    "frame_p99_ms": s["frame_p99_ms"]["p50"],
                    "input_latency_p50_ms": s["input_latency_ms"]["p50"],
                    "post_close_residual_p50_mb": s["post_close_residual_mb"]["p50"],
                }
            )


def _svg_bar_chart(title: str, items: list[tuple[str, float]], unit: str, color: str) -> str:
    if not items:
        return ""
    max_v = max((v for _, v in items), default=1.0) or 1.0
    h = 40 + len(items) * 34
    bars = []
    for idx, (label, val) in enumerate(items):
        y = 32 + idx * 34
        bw = max(4.0, (val / max_v) * 380.0)
        bars.append(
            f'<text x="8" y="{y+16}" fill="#cbd5e1" font-size="12" font-family="system-ui">{html.escape(label)}</text>'
            f'<rect x="190" y="{y+2}" width="{bw:.1f}" height="20" rx="4" fill="{color}"/>'
            f'<text x="{198+bw:.1f}" y="{y+16}" fill="#f8fafc" font-size="12" font-family="monospace">{val:.1f} {html.escape(unit)}</text>'
        )
    return (
        f'<svg viewBox="0 0 660 {h}" width="100%" style="max-width:660px;background:#0f172a;border-radius:10px;padding:8px">'
        f'<text x="8" y="20" fill="#94a3b8" font-size="13" font-weight="600" font-family="system-ui">{html.escape(title)}</text>'
        + "".join(bars)
        + "</svg>"
    )


def write_html_report(path: str, report: dict[str, Any]) -> None:
    comp = report["comparison_validity"]
    hw = report["hardware_fingerprint"]
    rows = report["benchmarks"]
    conc = report["concurrency"]

    ram_bars = [
        (f"{r['runtime']}:{r['app']} ({r['scenario']})", float(r["summary"]["dedup_working_set_mb"]["p50"] or 0.0))
        for r in rows
    ]
    st_bars = [
        (f"{r['runtime']}:{r['app']} ({r['scenario']})", float(r["summary"]["startup_ms"]["p50"] or r["summary"]["wall_ms"]["p50"] or 0.0))
        for r in rows
    ]

    def fmt(v: Any) -> str:
        return "-" if v is None else str(v)

    tr_rows = []
    for r in rows:
        s = r["summary"]
        tr_rows.append(
            "<tr>"
            f"<td><b>{html.escape(r['runtime'])}</b></td>"
            f"<td>{html.escape(r['app'])}</td>"
            f"<td>{html.escape(r['scenario'])}</td>"
            f"<td><code>{html.escape(', '.join(s['functional_levels']))}</code></td>"
            f"<td>{fmt(s['startup_ms']['p50'])}</td>"
            f"<td>{fmt(s['tti_ms']['p50'])}</td>"
            f"<td>{fmt(s['private_working_set_mb']['p50'])}</td>"
            f"<td>{fmt(s['dedup_working_set_mb']['p50'])}</td>"
            f"<td>{fmt(s['private_bytes_mb']['p50'])}</td>"
            f"<td>{fmt(s['shared_pages_mb']['p50'])}</td>"
            f"<td>{fmt(s['idle_cpu_one_core_pct']['p50'])}</td>"
            f"<td>{fmt(s['threads_peak']['p50'])} / {fmt(s['handles_peak']['p50'])}</td>"
            f"<td>{fmt(s['fps']['p50'])}</td>"
            f"<td>{fmt(s['post_close_residual_mb']['p50'])}</td>"
            "</tr>"
        )

    conc_rows = []
    for c in conc:
        conc_rows.append(
            "<tr>"
            f"<td><b>{html.escape(c['runtime'])}</b></td>"
            f"<td>{c['concurrent_apps']}</td>"
            f"<td>{c['dedup_working_set_mb']}</td>"
            f"<td>{c['private_working_set_mb']}</td>"
            f"<td>{c['shared_pages_max_mb']}</td>"
            f"<td>{fmt(c['marginal_dedup_ram_per_app_mb'])}</td>"
            f"<td>{c['threads_peak']} / {c['handles_peak']}</td>"
            f"<td>{c['post_close_residual_mb']}</td>"
            "</tr>"
        )

    badge_color = "#16a34a" if comp["comparable"] else "#d97706"
    doc = f"""<!doctype html>
<html lang="en"><head><meta charset="utf-8"><title>AFW Stage 3 Benchmark Lab Report</title>
<style>
body{{font-family:system-ui,-apple-system,sans-serif;background:#020617;color:#e2e8f0;margin:0;padding:24px}}
h1,h2{{color:#f8fafc}} .card{{background:#0f172a;border:1px solid #1e293b;border-radius:12px;padding:16px;margin-bottom:18px}}
.badge{{display:inline-block;padding:4px 10px;border-radius:999px;font-size:12px;font-weight:700;background:{badge_color};color:#fff}}
table{{width:100%;border-collapse:collapse;font-size:13px}} th,td{{border-bottom:1px solid #1e293b;padding:8px;text-align:left}}
th{{color:#94a3b8;font-weight:600}} .charts{{display:flex;gap:16px;flex-wrap:wrap}} code{{background:#1e293b;padding:2px 6px;border-radius:4px}}
</style></head><body>
<h1>Android for Windows — Performance &amp; Competitor Benchmark Lab</h1>
<div class="card">
  <span class="badge">{html.escape(comp['status'])}</span>
  <p>{html.escape(comp['notice'])}</p>
  <p><b>Host Hardware:</b> {html.escape(str(hw.get('os')))} {html.escape(str(hw.get('os_release')))} | CPU: {html.escape(str(hw.get('cpu_model')))} ({hw.get('cpu_count_logical')} cores) | RAM: {fmt(hw.get('total_ram_mb'))} MB | GPU: {html.escape(str(hw.get('gpu_name') or 'headless/unknown'))}</p>
  <p><b>Generated UTC:</b> {html.escape(report['generated_utc'])} | <b>Resolution:</b> {html.escape(report['resolution'])} | <b>Strategic Goals (NOT claims):</b> Simple app &le;120MB (stretch &le;80MB), Medium &le;200MB (stretch &le;150MB), Cold start &le;3.0s (stretch &le;1.5s), &ge;30% RAM/startup advantage vs competitors on shared hardware.</p>
</div>
<div class="charts">
  {_svg_bar_chart("Deduplicated Working Set p50 (MB, lower is better)", ram_bars, "MB", "#38bdf8")}
  {_svg_bar_chart("Startup Latency p50 (ms, lower is better)", st_bars, "ms", "#a78bfa")}
</div>
<div class="card"><h2>Per-App Cold &amp; Warm Measurements (with Functional Compatibility)</h2>
<table><thead><tr>
  <th>Runtime</th><th>App</th><th>Scenario</th><th>Compatibility</th>
  <th>Startup p50(ms)</th><th>TTI p50(ms)</th><th>PrivWS(MB)</th><th>DedupWS(MB)</th>
  <th>Commit(MB)</th><th>Shared(MB)</th><th>IdleCPU%(1c)</th><th>Threads/Handles</th>
  <th>FPS</th><th>PostClose(MB)</th>
</tr></thead><tbody>{''.join(tr_rows)}</tbody></table></div>
<div class="card"><h2>Concurrency Scaling (1 / 2 / 5 Apps — No Shared-Page Double Counting)</h2>
<table><thead><tr>
  <th>Runtime</th><th>Apps</th><th>DedupWS(MB)</th><th>PrivWS(MB)</th><th>SharedMax(MB)</th>
  <th>Marginal RAM/App(MB)</th><th>Threads/Handles</th><th>PostClose(MB)</th>
</tr></thead><tbody>{''.join(conc_rows) or '<tr><td colspan="8">Concurrency sweep not run in this invocation.</td></tr>'}</tbody></table></div>
</body></html>"""
    os.makedirs(os.path.dirname(path) or ".", exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(doc)


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="AFW Stage 3 Competitor Benchmark Lab")
    ap.add_argument("--app", action="append", default=None, help="Pinned catalog app id(s) to benchmark (default: opencalculator, vanilla_music)")
    ap.add_argument("--repeats", type=int, default=2)
    ap.add_argument("--run-ms", type=int, default=3000)
    ap.add_argument("--idle-window-s", type=float, default=1.2)
    ap.add_argument("--resolution", default="420x740")
    ap.add_argument("--concurrency", default="1,2", help="Comma-separated concurrent app counts (e.g. 1,2,5)")
    ap.add_argument("--afw-loader", default="out/afw-loader.exe")
    ap.add_argument("--afw-runtime-dir", default="out")
    ap.add_argument("--gesher-bin", default=None, help="Optional path to official Gesher release binary")
    ap.add_argument("--andruna-bin", default=None, help="Optional path to official Andruna release binary")
    ap.add_argument("--out-dir", default="out/benchmark_lab")
    args = ap.parse_args(argv)

    app_ids = args.app or ["opencalculator", "vanilla_music"]
    mirrors, all_apps = rg.load_catalogs(["tests/app-sweep/apps.toml", "tests/app-sweep/native-apps.toml"])
    by_id = {a["id"]: a for a in all_apps}
    selected = [by_id[aid] for aid in app_ids if aid in by_id]
    if not selected:
        print("[bench] ERROR: no matching catalog apps found", file=sys.stderr)
        return 2

    all_adapters: list[ad.RuntimeAdapter] = [
        ad.AfwAdapter(args.afw_loader, args.afw_runtime_dir),
        ad.make_gesher_adapter(args.gesher_bin),
        ad.make_andruna_adapter(args.andruna_bin),
    ]
    active_adapters = [a for a in all_adapters if a.is_available()]
    runtime_status = {a.name: {"available": a.is_available(), "version": a.version_info()} for a in all_adapters}
    if not active_adapters:
        print(f"[bench] ERROR: no runtimes available on this host: {runtime_status}", file=sys.stderr)
        return 2

    hw_fp = wm.capture_hardware_fingerprint()
    work_dir = os.path.join("out", "bench_work")
    shutil.rmtree(work_dir, ignore_errors=True)
    os.makedirs(work_dir, exist_ok=True)
    os.makedirs(args.out_dir, exist_ok=True)

    benchmarks: list[dict[str, Any]] = []
    concurrency_results: list[dict[str, Any]] = []
    conc_counts = [int(x) for x in args.concurrency.split(",") if x.strip().isdigit() and int(x) > 0]

    try:
        for app in selected:
            apk_path = os.path.join(work_dir, f"{app['id']}.apk")
            dl_ok, dl_fc, dl_info = rg.download_pinned_apk(app, apk_path, mirrors, timeout=60)
            if not dl_ok:
                print(f"[bench] skip {app['id']}: {dl_fc} {dl_info.get('errors', [])[:2]}", flush=True)
                continue

            for adapter in active_adapters:
                for scenario in ("cold", "warm"):
                    raw_samples = []
                    run_work = os.path.join(work_dir, f"{adapter.name}_{app['id']}_{scenario}")
                    if scenario == "warm":
                        # Pre-warm once to populate caches/data dir
                        shutil.rmtree(run_work, ignore_errors=True)
                        os.makedirs(run_work, exist_ok=True)
                        adapter.run_measured(
                            apk_path, run_work, os.path.join(run_work, "warm_prime.bmp"),
                            run_ms=min(2000, args.run_ms), idle_window_s=0.5, resolution=args.resolution,
                        )
                    for rep in range(max(1, args.repeats)):
                        if scenario == "cold":
                            shutil.rmtree(run_work, ignore_errors=True)
                            shutil.rmtree(os.path.join(work_dir, ".afw_data"), ignore_errors=True)
                        os.makedirs(run_work, exist_ok=True)
                        bmp = os.path.join(run_work, f"rep{rep}.bmp")
                        sample = adapter.run_measured(
                            apk_path, run_work, bmp,
                            run_ms=args.run_ms, idle_window_s=args.idle_window_s, resolution=args.resolution,
                        )
                        sample["repeat"] = rep
                        raw_samples.append(sample)
                        print(
                            f"[bench] {adapter.name} {app['id']} ({scenario} #{rep}): "
                            f"startup={sample['startup_ms']}ms dedup_ws={sample['dedup_working_set_mb']}MB "
                            f"priv_commit={sample['private_bytes_mb']}MB idle_cpu={sample['idle_cpu_one_core_pct']}% "
                            f"compat={sample['functional_level']}",
                            flush=True,
                        )
                    shutil.rmtree(run_work, ignore_errors=True)
                    shutil.rmtree(os.path.join(work_dir, ".afw_data"), ignore_errors=True)

                    benchmarks.append(
                        {
                            "runtime": adapter.name,
                            "app": app["id"],
                            "package": app["package"],
                            "version_code": app["version_code"],
                            "apk_sha256": app["sha256"],
                            "scenario": scenario,
                            "hardware_fingerprint": hw_fp,
                            "summary": summarize_samples(raw_samples),
                            "raw_samples": raw_samples,
                        }
                    )

            # Run concurrency scaling (1, 2, 5) on first benchmarked lightweight app
            if app["id"] == selected[0]["id"] and conc_counts:
                for adapter in active_adapters:
                    concurrency_results.extend(
                        run_concurrency_benchmark(
                            adapter, apk_path, work_dir, conc_counts, run_ms=args.run_ms, resolution=args.resolution
                        )
                    )

            try:
                os.remove(apk_path)
            except OSError:
                pass

        comp_val = evaluate_comparison_validity(benchmarks)
        report = {
            "schema_version": 1,
            "generated_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
            "resolution": args.resolution,
            "hardware_fingerprint": hw_fp,
            "runtimes": runtime_status,
            "strategic_goals_not_claims": STRATEGIC_GOALS,
            "comparison_validity": comp_val,
            "benchmarks": benchmarks,
            "concurrency": concurrency_results,
        }
        json_p = os.path.join(args.out_dir, "benchmark_report.json")
        csv_p = os.path.join(args.out_dir, "benchmark_report.csv")
        html_p = os.path.join(args.out_dir, "benchmark_report.html")
        with open(json_p, "w", encoding="utf-8") as jf:
            json.dump(report, jf, indent=2)
        write_csv_report(csv_p, benchmarks)
        write_html_report(html_p, report)
        print(f"[bench] wrote reports: {json_p}, {csv_p}, {html_p} (validity={comp_val['status']})", flush=True)
        return 0
    finally:
        shutil.rmtree(work_dir, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
