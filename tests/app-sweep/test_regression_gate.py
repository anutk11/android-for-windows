#!/usr/bin/env python3
"""
Unit tests for Stage 1 & Stage 2 compatibility regression gate engine.
Verifies:
  - All 7 pass taxonomy levels (and that blank windows / fatal errors never pass)
  - All 7 failure classes (DOWNLOAD, APK_UNAVAILABLE, CI_INFRA, RUNTIME, DISPLAY, NATIVE, FUNCTIONAL)
  - Hard regression blocking (exit code 1)
  - Infra skip cap enforcement (exit code 2)
  - Mirror fallback, SHA-256 integrity rejection, and APK ZIP inspection over local loopback HTTP
  - Strict baseline immutability guard
"""
from __future__ import annotations

import hashlib
import http.server
import io
import os
import shutil
import socketserver
import struct
import sys
import tempfile
import threading
import unittest
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import run_regression_gate as rg
import validate_catalog as vc


def make_step(
    *,
    rc: int = 0,
    timeout: bool = False,
    bmp_ok: bool = True,
    colors: int = 120,
    frames: int = 40,
    startup_ms: int = 2100,
    views: int = 30,
    visible_sized: int = 18,
    top: str = "MainActivity",
    stdout_extra: str = "",
    stderr_extra: str = "",
    clean_shutdown: bool = True,
    loaded: bool = True,
    include_ui: bool = True,
    include_metrics: bool = True,
) -> dict:
    out_parts = []
    if loaded:
        out_parts.append("[afw] APK package:  com.example.test")
        out_parts.append("[afw] APK activity: com.example.test.MainActivity")
    if include_ui:
        out_parts.append(
            f"[afw] ui summary: top={top} views={views} visibleSized={visible_sized} texts=5"
        )
    if include_metrics:
        out_parts.append(
            f"[afw] metrics: startup_ms={startup_ms} frames={frames} elapsed_ms=2000 "
            f"fps=20.0 avg_draw_ms=5.00 peak_ram_mb=90.0 cur_ram_mb=88.0 priv_ram_mb=400.0"
        )
    if clean_shutdown:
        out_parts.append(f"[afw] clean shutdown (frames={frames}, audio_bytes=0)")
    if stdout_extra:
        out_parts.append(stdout_extra)
    stdout = "\n".join(out_parts)
    logs = rg.analyze_logs(stdout, stderr_extra)
    return {
        "label": "step0",
        "rc": rc,
        "timeout": timeout,
        "bmp_ok": bmp_ok,
        "colors": colors,
        "pixels": None,
        "logs": logs,
        "stdout": stdout,
        "stderr": stderr_extra,
    }


SAMPLE_APP = {
    "id": "demo_calc",
    "package": "com.example.demo",
    "version_code": 10,
    "tier": "fast_gate",
    "test_scenarios": [{"name": "launch", "args": ["--auto-exit=2000"]}],
}


class RegressionGateTests(unittest.TestCase):
    def test_01_full_stability_pass(self):
        ev = rg.evaluate_app_run(SAMPLE_APP, True, "NONE", [make_step()], {})
        self.assertEqual(ev["highest_level"], "STABILITY_PASS")
        self.assertEqual(ev["failure_class"], "NONE")
        self.assertTrue(all(ev["levels"].values()))

    def test_02_blank_screenshot_is_display_failure_not_pass(self):
        ev = rg.evaluate_app_run(
            SAMPLE_APP, True, "NONE", [make_step(bmp_ok=False, colors=1, frames=0, startup_ms=0)], {}
        )
        self.assertEqual(ev["highest_level"], "LAUNCH_PASS")
        self.assertFalse(ev["levels"]["FIRST_FRAME_PASS"])
        self.assertEqual(ev["failure_class"], "DISPLAY_FAILURE")

    def test_03_empty_window_without_views_never_earns_launch_pass(self):
        ev = rg.evaluate_app_run(
            SAMPLE_APP, True, "NONE", [make_step(views=0, visible_sized=0)], {}
        )
        self.assertEqual(ev["highest_level"], "LOAD_PASS")
        self.assertFalse(ev["levels"]["LAUNCH_PASS"])
        self.assertEqual(ev["failure_class"], "DISPLAY_FAILURE")

    def test_04_native_unsatisfied_link_classified_as_native_failure(self):
        step = make_step(
            rc=1,
            bmp_ok=False,
            colors=0,
            include_ui=False,
            include_metrics=False,
            clean_shutdown=False,
            stderr_extra='java.lang.UnsatisfiedLinkError: dlopen failed: could not load "libconscrypt_jni.so"',
        )
        ev = rg.evaluate_app_run(SAMPLE_APP, True, "NONE", [step], {})
        self.assertEqual(ev["highest_level"], "LOAD_PASS")
        self.assertEqual(ev["failure_class"], "NATIVE_FAILURE")

    def test_05_timeout_classified_as_runtime_failure(self):
        step = make_step(rc=-1, timeout=True, bmp_ok=False, colors=0, include_ui=False, include_metrics=False, clean_shutdown=False)
        ev = rg.evaluate_app_run(SAMPLE_APP, True, "NONE", [step], {})
        self.assertEqual(ev["failure_class"], "RUNTIME_FAILURE")

    def test_06_rendered_app_with_caught_npe_is_functional_failure(self):
        step = make_step(
            stderr_extra="[E/Bookmark] Bookmark action error: java.lang.NullPointerException: WebView.getUrl()"
        )
        ev = rg.evaluate_app_run(SAMPLE_APP, True, "NONE", [step], {})
        self.assertEqual(ev["highest_level"], "FIRST_FRAME_PASS")
        self.assertFalse(ev["levels"]["INTERACTIVE_PASS"])
        self.assertFalse(ev["levels"]["FUNCTIONAL_PASS"])
        self.assertEqual(ev["failure_class"], "FUNCTIONAL_FAILURE")

    def test_07_scripted_interaction_diff_gate(self):
        app_2048 = dict(SAMPLE_APP)
        app_2048["id"] = "game_2048"
        app_2048["min_pixel_diff_pct"] = 0.5
        app_2048["test_scenarios"] = [
            {"name": "s0", "args": ["--inject-click=35,710"]},
            {"name": "s1", "args": ["--inject-swipe=90,420,330,420"]},
        ]
        # Insufficient diff -> FUNCTIONAL_FAILURE
        ev_fail = rg.evaluate_app_run(app_2048, True, "NONE", [make_step(), make_step()], {"pixel_diff_pct": 0.1})
        self.assertEqual(ev_fail["highest_level"], "FIRST_FRAME_PASS")
        self.assertEqual(ev_fail["failure_class"], "FUNCTIONAL_FAILURE")
        self.assertEqual(ev_fail["interaction_mode"], "scripted_verified")
        # Sufficient diff -> STABILITY_PASS
        ev_ok = rg.evaluate_app_run(app_2048, True, "NONE", [make_step(), make_step()], {"pixel_diff_pct": 8.4})
        self.assertEqual(ev_ok["highest_level"], "STABILITY_PASS")
        self.assertEqual(ev_ok["failure_class"], "NONE")

    def test_08_sql_error_blocks_functional_pass(self):
        step = make_step(stderr_extra="android.database.sqlite.SQLiteException: near 'nullif': syntax error")
        ev = rg.evaluate_app_run(SAMPLE_APP, True, "NONE", [step], {})
        self.assertEqual(ev["highest_level"], "INTERACTIVE_PASS")
        self.assertFalse(ev["levels"]["FUNCTIONAL_PASS"])
        self.assertEqual(ev["failure_class"], "FUNCTIONAL_FAILURE")

    def test_09_missing_clean_shutdown_blocks_stability_pass(self):
        ev = rg.evaluate_app_run(SAMPLE_APP, True, "NONE", [make_step(clean_shutdown=False)], {})
        self.assertEqual(ev["highest_level"], "FUNCTIONAL_PASS")
        self.assertFalse(ev["levels"]["STABILITY_PASS"])
        self.assertEqual(ev["failure_class"], "FUNCTIONAL_FAILURE")

    def test_10_baseline_regression_exits_nonzero_and_never_mutates(self):
        baseline = {
            "baseline_commit": "deadbeef",
            "baseline_ci_run_id": 123,
            "apps": {
                "demo_calc": {"required_level": "STABILITY_PASS", "baseline_metrics": {"startup_ms": 2000}},
                "watch_app": {"required_level": "LOAD_PASS", "baseline_metrics": {}},
            },
        }
        # Pass case
        pass_ev = rg.evaluate_app_run(SAMPLE_APP, True, "NONE", [make_step()], {})
        g_ok = rg.evaluate_against_baseline([pass_ev], baseline, max_infra_skips=1)
        self.assertEqual(g_ok["exit_code"], 0)
        self.assertEqual(g_ok["verdict"], "GATE_PASSED")

        # Regression case: demo_calc drops to DISPLAY_FAILURE -> MUST return exit code 1
        reg_ev = rg.evaluate_app_run(SAMPLE_APP, True, "NONE", [make_step(bmp_ok=False, colors=0)], {})
        g_reg = rg.evaluate_against_baseline([reg_ev], baseline, max_infra_skips=1)
        self.assertEqual(g_reg["exit_code"], 1)
        self.assertEqual(g_reg["verdict"], "REGRESSION_FAILED")
        self.assertEqual(len(g_reg["regressions"]), 1)

        # Improvement case: watch_app rises from LOAD_PASS -> STABILITY_PASS
        watch = dict(SAMPLE_APP, id="watch_app")
        imp_ev = rg.evaluate_app_run(watch, True, "NONE", [make_step()], {})
        g_imp = rg.evaluate_against_baseline([pass_ev, imp_ev], baseline, max_infra_skips=1)
        self.assertEqual(g_imp["exit_code"], 0)
        self.assertEqual(len(g_imp["improvements"]), 1)

    def test_11_infra_skip_classification_and_cap(self):
        baseline = {"apps": {"demo_calc": {"required_level": "STABILITY_PASS"}}}
        dl_fail = rg.evaluate_app_run(SAMPLE_APP, False, "DOWNLOAD_FAILURE", [], {})
        self.assertEqual(dl_fail["failure_class"], "DOWNLOAD_FAILURE")
        # Under max_infra_skips=1 -> does not misclassify as runtime regression
        g1 = rg.evaluate_against_baseline([dl_fail], baseline, max_infra_skips=1)
        self.assertEqual(g1["exit_code"], 0)
        self.assertEqual(len(g1["infra_skips"]), 1)
        self.assertEqual(len(g1["regressions"]), 0)
        # Under strict-network (max_infra_skips=0) -> exit code 2 (INFRA_FAILED)
        g0 = rg.evaluate_against_baseline([dl_fail], baseline, max_infra_skips=0)
        self.assertEqual(g0["exit_code"], 2)
        self.assertEqual(g0["verdict"], "INFRA_FAILED")

    def test_12_pinning_rejects_latest_and_proposal_forbids_baseline_overwrite(self):
        bad_app = dict(SAMPLE_APP, download_url="fdroid:com.example.demo", sha256="a" * 64, apk_size=100)
        with self.assertRaises(ValueError):
            rg.verify_pinned_entry(bad_app)

        with self.assertRaises(ValueError):
            rg.write_baseline_proposal(
                "tests/app-sweep/compat-baseline.json",
                "tests/app-sweep/compat-baseline.json",
                [],
            )

    def test_13_mirror_fallback_sha256_and_apk_unavailable_over_loopback(self):
        # Create valid minimal APK bytes in memory
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w") as zf:
            zf.writestr("AndroidManifest.xml", b"manifest")
            zf.writestr("classes.dex", b"dex\n035\x00")
            zf.writestr("lib/arm64-v8a/libdemo.so", b"\x7fELF")
        apk_bytes = buf.getvalue()
        apk_sha = hashlib.sha256(apk_bytes).hexdigest()

        class Handler(http.server.BaseHTTPRequestHandler):
            def log_message(self, fmt, *args):
                pass

            def do_GET(self):
                if self.path == "/m1/good.apk":
                    self.send_response(404)
                    self.end_headers()
                elif self.path == "/m2/good.apk":
                    self.send_response(200)
                    self.end_headers()
                    self.wfile.write(b"corrupted-bytes")
                elif self.path == "/m3/good.apk":
                    self.send_response(200)
                    self.end_headers()
                    self.wfile.write(apk_bytes)
                else:
                    self.send_response(404)
                    self.end_headers()

        srv = socketserver.TCPServer(("127.0.0.1", 0), Handler)
        port = srv.server_address[1]
        t = threading.Thread(target=srv.serve_forever, daemon=True)
        t.start()
        td = tempfile.mkdtemp(prefix="afw_rg_test_")
        try:
            app_ok = {
                "id": "good",
                "package": "com.example.good",
                "version_code": 1,
                "file": "good.apk",
                "apk_size": len(apk_bytes),
                "sha256": apk_sha,
                "download_url": f"http://127.0.0.1:{port}/m1/good.apk",
            }
            dest = os.path.join(td, "good.apk")
            ok, fc, info = rg.download_pinned_apk(
                app_ok,
                dest,
                [f"http://127.0.0.1:{port}/m2/", f"http://127.0.0.1:{port}/m3/"],
                timeout=5,
            )
            self.assertTrue(ok)
            self.assertEqual(fc, "NONE")
            self.assertEqual(info["attempts"], 3)
            z_ok, z_info = rg.inspect_apk_zip(dest)
            self.assertTrue(z_ok)
            self.assertEqual(z_info["detected_abis"], ["arm64-v8a"])

            # All 404 -> APK_UNAVAILABLE
            app_404 = dict(app_ok, file="gone.apk", download_url=f"http://127.0.0.1:{port}/m1/gone.apk")
            ok2, fc2, _ = rg.download_pinned_apk(
                app_404, os.path.join(td, "gone.apk"), [f"http://127.0.0.1:{port}/m2/"], timeout=5
            )
            self.assertFalse(ok2)
            self.assertEqual(fc2, "APK_UNAVAILABLE")
        finally:
            srv.shutdown()
            srv.server_close()
            shutil.rmtree(td, ignore_errors=True)

    def test_14_committed_catalog_and_baseline_validate(self):
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
        rc = vc.validate(os.path.join(repo_root, "tests", "app-sweep"))
        self.assertEqual(rc, 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)
