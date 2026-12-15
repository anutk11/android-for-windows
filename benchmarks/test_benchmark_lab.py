#!/usr/bin/env python3
"""
Unit tests for Stage 3 Competitor Benchmark Lab (win_metrics, adapters, run_bench).
"""
from __future__ import annotations

import json
import os
import shutil
import subprocess
import sys
import tempfile
import time
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import adapters as ad
import run_bench as rb
import win_metrics as wm


class BenchmarkLabTests(unittest.TestCase):
    def test_01_hardware_fingerprint_and_percentiles(self):
        fp = wm.capture_hardware_fingerprint()
        self.assertGreaterEqual(fp["cpu_count_logical"], 1)
        self.assertTrue(fp["os"])
        pcts = wm.compute_percentiles([10.0, 20.0, 30.0, 40.0, 100.0])
        self.assertEqual(pcts["min"], 10.0)
        self.assertEqual(pcts["p50"], 30.0)
        self.assertEqual(pcts["max"], 100.0)
        self.assertGreater(pcts["p99"], 90.0)

    def test_02_real_child_process_tree_and_shared_page_dedup(self):
        # Launch 2 lightweight child python sleepers to exercise real tree sampling
        p1 = subprocess.Popen([sys.executable, "-c", "import time; buf=bytearray(2*1024*1024); time.sleep(2.5)"])
        p2 = subprocess.Popen([sys.executable, "-c", "import time; buf=bytearray(2*1024*1024); time.sleep(2.5)"])
        try:
            time.sleep(0.3)
            s1 = wm.sample_process_tree([p1.pid])
            s2 = wm.sample_process_tree([p1.pid, p2.pid])
            self.assertGreaterEqual(s1["process_count"], 1)
            self.assertGreaterEqual(s2["process_count"], 2)
            # Deduplicated working set must never exceed raw summed working set
            self.assertLessEqual(s2["dedup_working_set_mb"], s2["total_working_set_raw_mb"] + 0.01)
            self.assertGreater(s2["private_working_set_mb"], 0.0)
            self.assertGreaterEqual(s2["threads"], 2)
        finally:
            p1.kill(); p2.kill()
            p1.wait(); p2.wait()

    def test_03_idle_cpu_computation(self):
        b = {"timestamp_s": 10.0, "cpu_total_ms": 100.0}
        a = {"timestamp_s": 12.0, "cpu_total_ms": 120.0}
        res = wm.compute_idle_cpu_pct(b, a, logical_cores=4)
        self.assertAlmostEqual(res["idle_cpu_one_core_pct"], 1.0, places=2)
        self.assertAlmostEqual(res["idle_cpu_system_pct"], 0.25, places=2)

    def test_04_comparison_validity_prevents_unfair_claims(self):
        hw_a = {"os": "Windows", "cpu_model": "i5-1135G7", "total_ram_mb": 8192}
        hw_b = {"os": "Windows", "cpu_model": "i9-14900K", "total_ram_mb": 65536}

        single = rb.evaluate_comparison_validity([{"runtime": "afw", "hardware_fingerprint": hw_a}])
        self.assertEqual(single["status"], "SINGLE_RUNTIME_BASELINE")
        self.assertFalse(single["comparable"])

        diff_hw = rb.evaluate_comparison_validity([
            {"runtime": "afw", "hardware_fingerprint": hw_a},
            {"runtime": "gesher", "hardware_fingerprint": hw_b},
        ])
        self.assertEqual(diff_hw["status"], "NON_COMPARABLE_HARDWARE")
        self.assertFalse(diff_hw["comparable"])

        same_hw = rb.evaluate_comparison_validity([
            {"runtime": "afw", "hardware_fingerprint": hw_a},
            {"runtime": "gesher", "hardware_fingerprint": hw_a},
            {"runtime": "andruna", "hardware_fingerprint": hw_a},
        ])
        self.assertEqual(same_hw["status"], "COMPARABLE_SHARED_HARDWARE")
        self.assertTrue(same_hw["comparable"])

    def test_05_afw_telemetry_parser_and_reports_generation(self):
        afw = ad.AfwAdapter()
        stdout = "\n".join([
            "[afw] APK package:  com.darkempire78.opencalculator",
            "[afw] ui summary: top=MainActivity views=69 visibleSized=40 texts=15",
            "[afw] metrics: startup_ms=1420 frames=60 elapsed_ms=2000 fps=30.0 avg_draw_ms=4.10 peak_ram_mb=78.5 cur_ram_mb=76.2 priv_ram_mb=180.0",
            "[afw] frame_times_ms: p50=3.90 p95=6.20 p99=8.10 input_latency_ms=14.50",
            "[afw] phase_summary: tti_ms=1455",
            "[afw] clean shutdown (frames=60, audio_bytes=0)",
        ])
        parsed = afw.parse_telemetry(stdout, "")
        self.assertEqual(parsed["startup_ms"], 1420)
        self.assertEqual(parsed["tti_ms"], 1455)
        self.assertEqual(parsed["frame_p95_ms"], 6.20)
        self.assertEqual(parsed["input_latency_ms"], 14.50)
        self.assertEqual(parsed["functional_level"], "STABILITY_PASS")

        td = tempfile.mkdtemp(prefix="afw_bench_test_")
        try:
            sample = {
                "runtime": "afw",
                "startup_ms": 1420,
                "ttff_ms": 1420,
                "tti_ms": 1455,
                "wall_ms": 3400,
                "private_bytes_mb": 180.0,
                "private_working_set_mb": 62.0,
                "dedup_working_set_mb": 74.0,
                "total_working_set_mb": 76.2,
                "shared_pages_mb": 12.0,
                "peak_ram_mb": 78.5,
                "gpu_memory_mb": None,
                "idle_cpu_one_core_pct": 0.15,
                "idle_cpu_system_pct": 0.04,
                "cpu_total_ms": 420.0,
                "threads_peak": 14,
                "handles_peak": 210,
                "io_read_bytes": 1024000,
                "io_write_bytes": 40960,
                "fps": 30.0,
                "frame_p50_ms": 3.9,
                "frame_p95_ms": 6.2,
                "frame_p99_ms": 8.1,
                "input_latency_ms": 14.5,
                "post_close_residual_mb": 0.0,
                "functional_level": "STABILITY_PASS",
            }
            bench_rows = [
                {
                    "runtime": "afw",
                    "app": "opencalculator",
                    "package": "com.darkempire78.opencalculator",
                    "apk_sha256": "26426138" * 8,
                    "scenario": "cold",
                    "hardware_fingerprint": wm.capture_hardware_fingerprint(),
                    "summary": rb.summarize_samples([sample]),
                    "raw_samples": [sample],
                }
            ]
            rep = {
                "schema_version": 1,
                "generated_utc": "2026-12-15T01:00:00Z",
                "resolution": "420x740",
                "hardware_fingerprint": wm.capture_hardware_fingerprint(),
                "runtimes": {"afw": {"available": True}},
                "strategic_goals_not_claims": rb.STRATEGIC_GOALS,
                "comparison_validity": rb.evaluate_comparison_validity(bench_rows),
                "benchmarks": bench_rows,
                "concurrency": [
                    {
                        "runtime": "afw",
                        "concurrent_apps": 1,
                        "dedup_working_set_mb": 74.0,
                        "private_working_set_mb": 62.0,
                        "shared_pages_max_mb": 12.0,
                        "marginal_dedup_ram_per_app_mb": None,
                        "threads_peak": 14,
                        "handles_peak": 210,
                        "post_close_residual_mb": 0.0,
                    }
                ],
            }
            csv_p = os.path.join(td, "report.csv")
            html_p = os.path.join(td, "report.html")
            rb.write_csv_report(csv_p, bench_rows)
            rb.write_html_report(html_p, rep)
            self.assertTrue(os.path.getsize(csv_p) > 100)
            with open(html_p, "r", encoding="utf-8") as hf:
                html_text = hf.read()
            self.assertIn("SINGLE_RUNTIME_BASELINE", html_text)
            self.assertIn("opencalculator", html_text)
            self.assertIn("<svg", html_text)
        finally:
            shutil.rmtree(td, ignore_errors=True)


if __name__ == "__main__":
    unittest.main(verbosity=2)
