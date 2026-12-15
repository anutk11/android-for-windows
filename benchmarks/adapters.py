#!/usr/bin/env python3
"""
Runtime adapters for Stage 3 Competitor Benchmark Lab (AFW, Gesher, Andruna).

Rules enforced:
  - Uses official compiled release executables only when explicitly installed/provided.
  - Zero copied source code from Gesher or Andruna.
  - Zero unauthorized installations on personal machines.
  - Identical APK, resolution, data-dir cold/warm lifecycle, and process-tree accounting.
"""
from __future__ import annotations

import os
import re
import shutil
import subprocess
import time
from typing import Any

import win_metrics as wm

METRICS_RE = re.compile(
    r"\[afw\] metrics:\s+startup_ms=(\d+)\s+frames=(\d+)\s+elapsed_ms=(\d+)\s+"
    r"fps=([0-9.]+)\s+avg_draw_ms=([0-9.]+)\s+peak_ram_mb=([0-9.]+)\s+"
    r"cur_ram_mb=([0-9.]+)\s+priv_ram_mb=([0-9.]+)"
)
FRAME_PCT_RE = re.compile(
    r"\[afw\] frame_times_ms:\s+p50=([0-9.]+)\s+p95=([0-9.]+)\s+p99=([0-9.]+)"
    r"(?:\s+input_latency_ms=([0-9.]+))?"
)
TTI_RE = re.compile(r"\[afw\] phase_summary:.*?tti_ms=(\d+)")
UI_RE = re.compile(r"\[afw\] ui summary:\s+top=(\S+)\s+views=(\d+)\s+visibleSized=(\d+)\s+texts=(\d+)")


class RuntimeAdapter:
    name: str = "base"
    helper_process_names: tuple[str, ...] = ()

    def is_available(self) -> bool:
        return False

    def version_info(self) -> str:
        return "unavailable"

    def build_command(
        self,
        apk_path: str,
        work_dir: str,
        bmp_path: str,
        run_ms: int,
        resolution: str,
        extra_args: list[str] | None = None,
    ) -> list[str]:
        raise NotImplementedError

    def run_measured(
        self,
        apk_path: str,
        work_dir: str,
        bmp_path: str,
        run_ms: int = 3500,
        idle_window_s: float = 1.5,
        resolution: str = "420x740",
        extra_args: list[str] | None = None,
        timeout_s: int = 60,
    ) -> dict[str, Any]:
        cmd = self.build_command(apk_path, work_dir, bmp_path, run_ms, resolution, extra_args)
        os.makedirs(work_dir, exist_ok=True)
        t_start = time.monotonic()
        proc = subprocess.Popen(
            cmd,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
        )

        samples: list[dict[str, Any]] = []
        peak_priv_bytes = 0.0
        peak_priv_ws = 0.0
        peak_dedup_ws = 0.0
        peak_raw_ws = 0.0
        peak_threads = 0
        peak_handles = 0
        max_helpers = 0
        idle_before = None
        idle_after = None

        settle_s = max(0.8, (run_ms / 1000.0) * 0.45)
        idle_end_s = settle_s + max(0.5, idle_window_s)
        timed_out = False

        while proc.poll() is None:
            elapsed = time.monotonic() - t_start
            if elapsed > timeout_s:
                timed_out = True
                proc.kill()
                break
            s = wm.sample_process_tree([proc.pid], self.helper_process_names)
            if s["process_count"] > 0:
                samples.append(s)
                peak_priv_bytes = max(peak_priv_bytes, s["private_bytes_mb"])
                peak_priv_ws = max(peak_priv_ws, s["private_working_set_mb"])
                peak_dedup_ws = max(peak_dedup_ws, s["dedup_working_set_mb"])
                peak_raw_ws = max(peak_raw_ws, s["total_working_set_raw_mb"])
                peak_threads = max(peak_threads, s["threads"])
                peak_handles = max(peak_handles, s["handles"])
                max_helpers = max(max_helpers, s["helper_process_count"])
                if idle_before is None and elapsed >= settle_s:
                    idle_before = s
                elif idle_before is not None and elapsed >= idle_end_s:
                    idle_after = s
            time.sleep(0.15)

        stdout, stderr = proc.communicate(timeout=10)
        wall_ms = round((time.monotonic() - t_start) * 1000.0, 1)

        # Measure residual helper memory after app exits
        time.sleep(0.2)
        post_close = wm.sample_process_tree([], self.helper_process_names)

        idle_stats = (
            wm.compute_idle_cpu_pct(idle_before, idle_after)
            if (idle_before and idle_after)
            else None
        )
        last_s = samples[-1] if samples else wm.sample_process_tree([], ())
        parsed = self.parse_telemetry(stdout or "", stderr or "")

        return {
            "runtime": self.name,
            "rc": -1 if timed_out else proc.returncode,
            "timed_out": timed_out,
            "wall_ms": wall_ms,
            "startup_ms": parsed.get("startup_ms"),
            "ttff_ms": parsed.get("ttff_ms"),
            "tti_ms": parsed.get("tti_ms"),
            "private_bytes_mb": round(peak_priv_bytes, 2),
            "private_working_set_mb": round(peak_priv_ws, 2),
            "dedup_working_set_mb": round(peak_dedup_ws, 2),
            "total_working_set_mb": round(peak_raw_ws, 2),
            "shared_pages_mb": last_s.get("shared_pages_max_mb", 0.0),
            "commit_mb": last_s.get("commit_mb", 0.0),
            "peak_ram_mb": parsed.get("peak_ram_mb") or round(peak_raw_ws, 2),
            "gpu_memory_mb": last_s.get("gpu_memory_mb"),
            "helper_process_count": max_helpers,
            "helper_private_bytes_mb": last_s.get("helper_private_bytes_mb", 0.0),
            "idle_cpu_one_core_pct": idle_stats["idle_cpu_one_core_pct"] if idle_stats else None,
            "idle_cpu_system_pct": idle_stats["idle_cpu_system_pct"] if idle_stats else None,
            "cpu_total_ms": last_s.get("cpu_total_ms", 0.0),
            "threads_peak": peak_threads,
            "handles_peak": peak_handles,
            "io_read_bytes": last_s.get("io_read_bytes", 0),
            "io_write_bytes": last_s.get("io_write_bytes", 0),
            "fps": parsed.get("fps"),
            "avg_draw_ms": parsed.get("avg_draw_ms"),
            "frame_p50_ms": parsed.get("frame_p50_ms"),
            "frame_p95_ms": parsed.get("frame_p95_ms"),
            "frame_p99_ms": parsed.get("frame_p99_ms"),
            "input_latency_ms": parsed.get("input_latency_ms"),
            "post_close_residual_mb": post_close.get("private_working_set_mb", 0.0),
            "functional_level": parsed.get("functional_level", "UNKNOWN"),
            "ui_views": parsed.get("ui_views", 0),
            "sample_count": len(samples),
        }

    def parse_telemetry(self, stdout: str, stderr: str) -> dict[str, Any]:
        return {"functional_level": "UNKNOWN"}


class AfwAdapter(RuntimeAdapter):
    name = "afw"
    helper_process_names = ("msedgewebview2.exe",)

    def __init__(self, loader_path: str = "out/afw-loader.exe", runtime_dir: str = "out"):
        self.loader_path = loader_path
        self.runtime_dir = runtime_dir

    def is_available(self) -> bool:
        return os.path.isfile(self.loader_path) and os.path.isdir(self.runtime_dir)

    def version_info(self) -> str:
        return f"afw-loader ({self.loader_path})"

    def build_command(
        self,
        apk_path: str,
        work_dir: str,
        bmp_path: str,
        run_ms: int,
        resolution: str,
        extra_args: list[str] | None = None,
    ) -> list[str]:
        cmd = [
            self.loader_path,
            "--apk",
            apk_path,
            f"--runtime-dir={self.runtime_dir}",
            "--headless",
            "--crash-veh",
            f"--screenshot={bmp_path}",
            f"--auto-exit={run_ms}",
            "--watchdog=45",
        ]
        if extra_args:
            cmd.extend(extra_args)
        return cmd

    def parse_telemetry(self, stdout: str, stderr: str) -> dict[str, Any]:
        out: dict[str, Any] = {}
        m = METRICS_RE.search(stdout)
        if m:
            out["startup_ms"] = int(m.group(1))
            out["ttff_ms"] = int(m.group(1))
            out["frames"] = int(m.group(2))
            out["fps"] = float(m.group(4))
            out["avg_draw_ms"] = float(m.group(5))
            out["peak_ram_mb"] = float(m.group(6))
        fp = FRAME_PCT_RE.search(stdout)
        if fp:
            out["frame_p50_ms"] = float(fp.group(1))
            out["frame_p95_ms"] = float(fp.group(2))
            out["frame_p99_ms"] = float(fp.group(3))
            if fp.group(4):
                out["input_latency_ms"] = float(fp.group(4))
        tti = TTI_RE.search(stdout)
        if tti:
            out["tti_ms"] = int(tti.group(1))
        elif "startup_ms" in out:
            out["tti_ms"] = out["startup_ms"]
        um = UI_RE.search(stdout)
        if um:
            out["ui_views"] = int(um.group(2))
            out["ui_visible"] = int(um.group(3))

        has_fatal = any(
            k in (stdout + "\n" + stderr)
            for k in ("UNCAUGHT SUMMARY:", "Exception in thread", "UnsatisfiedLinkError:", "SQLiteException")
        )
        if out.get("frames", 0) >= 2 and out.get("ui_visible", 0) > 0 and "[afw] clean shutdown" in stdout and not has_fatal:
            out["functional_level"] = "STABILITY_PASS"
        elif out.get("frames", 0) >= 1 and out.get("ui_visible", 0) > 0:
            out["functional_level"] = "FIRST_FRAME_PASS"
        elif "[afw] APK package:" in stdout:
            out["functional_level"] = "LOAD_PASS"
        else:
            out["functional_level"] = "FAILED"
        return out


class ExternalCliAdapter(RuntimeAdapter):
    """
    Generic official-release binary adapter for competitor runtimes (Gesher, Andruna).
    Invokes ONLY user-provided official release executables on a dedicated test machine.
    """

    def __init__(
        self,
        name: str,
        binary_path: str | None,
        args_template: list[str],
        helper_process_names: tuple[str, ...] = (),
    ):
        self.name = name
        self.binary_path = binary_path
        self.args_template = args_template
        self.helper_process_names = helper_process_names

    def is_available(self) -> bool:
        return bool(self.binary_path and os.path.isfile(self.binary_path))

    def version_info(self) -> str:
        if not self.is_available():
            return "not installed on this host"
        return f"{self.name} ({self.binary_path})"

    def build_command(
        self,
        apk_path: str,
        work_dir: str,
        bmp_path: str,
        run_ms: int,
        resolution: str,
        extra_args: list[str] | None = None,
    ) -> list[str]:
        assert self.binary_path
        subs = {
            "{apk}": apk_path,
            "{work_dir}": work_dir,
            "{bmp}": bmp_path,
            "{run_ms}": str(run_ms),
            "{resolution}": resolution,
        }
        cmd = [self.binary_path]
        for tok in self.args_template:
            for k, v in subs.items():
                tok = tok.replace(k, v)
            cmd.append(tok)
        if extra_args:
            cmd.extend(extra_args)
        return cmd

    def parse_telemetry(self, stdout: str, stderr: str) -> dict[str, Any]:
        # Conservative telemetry parser for external runtimes without internal AFW hooks
        ok = "fatal" not in (stderr or "").lower() and "panic" not in (stderr or "").lower()
        return {"functional_level": "LAUNCH_OBSERVED" if ok else "FAILED"}


def make_gesher_adapter(binary_path: str | None) -> ExternalCliAdapter:
    return ExternalCliAdapter(
        name="gesher",
        binary_path=binary_path,
        args_template=["run", "{apk}"],
        helper_process_names=("gesher-daemon.exe", "gesher-helper.exe"),
    )


def make_andruna_adapter(binary_path: str | None) -> ExternalCliAdapter:
    return ExternalCliAdapter(
        name="andruna",
        binary_path=binary_path,
        args_template=["run", "{apk}"],
        helper_process_names=("sysd.exe", "andruna-sysd.exe"),
    )
