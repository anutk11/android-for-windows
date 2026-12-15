# Compatibility Testing & Regression Gate Architecture (Stages 1–2)

## Overview

AFW separates compatibility verification into **three explicit tracks** so that regressions can never slip silently into a green CI build, while broad app discovery stays fast and non-flaky:

| Track | Workflow / Command | Policy | Scope |
|---|---|---|---|
| **1. Fast Blocking Regression Gate** | `.github/workflows/build.yml` (`windows` job) -> `python -I tests/app-sweep/run_regression_gate.py --mode gate --tier fast_gate` | **BLOCKING (no `continue-on-error`)** | 12 verified, SHA-256-pinned stable apps (`compat-baseline.json`) |
| **2. Broad Informational Probe** | `.github/workflows/build.yml` -> `tools/probe_real_apks.py` | Informational | Legacy 15-app diagnostic probe (preserved without conflict with PR #30/#31) |
| **3. Periodic Wide Compatibility Sweep & Latest Drift** | `.github/workflows/app-sweep-wide.yml` (weekly schedule + `workflow_dispatch`) | Informational / Scheduled | 127 pinned apps across `apps.toml` (60 pure bytecode) + `native-apps.toml` (67 native ABI), plus isolated `--mode track-latest` drift check |

## 7-Level Pass Taxonomy

An application is **never** declared working merely because a window opened or a non-blank bitmap was written:

1. `INSTALL_PASS` — Pinned APK downloaded via mirror chain, verified exact byte size & SHA-256, valid ZIP with `AndroidManifest.xml` and DEX.
2. `LOAD_PASS` — `afw-loader.exe` loaded the APK and reached package/activity boot without crashing.
3. `LAUNCH_PASS` — Process exited cleanly (`rc == 0`) with a non-empty visible UI tree (`views > 0`, `visibleSized > 0`).
4. `FIRST_FRAME_PASS` — Rendered frame(s) (`frames >= 1`, `startup_ms > 0`) and valid 32bpp screenshot (`>= 3` distinct colors).
5. `INTERACTIVE_PASS` — Zero fatal/uncaught errors plus either verified scripted input UI delta (`pixel_diff_pct >= threshold`, `scripted_verified`) or live multi-frame UI event loop (`frames >= 2`, `event_loop_verified`).
6. `FUNCTIONAL_PASS` — `INTERACTIVE_PASS` + zero SQL errors + all app-specific assertions (`required_stdout`, `forbidden_top_activity`, `min_colors`, `min_pixel_diff_pct`) passed.
7. `STABILITY_PASS` — `FUNCTIONAL_PASS` + `[afw] clean shutdown` on every step + zero timeouts/errors across all stability cycles.

## 7-Category Failure Classification

- `DOWNLOAD_FAILURE` — Network/HTTP 5xx/timeout/integrity mismatch across all configured mirrors.
- `APK_UNAVAILABLE` — HTTP 404/410 across all repo and archive mirrors.
- `CI_INFRA_FAILURE` — Missing loader binary, runtime directory, or host runner error.
- `RUNTIME_FAILURE` — Crash, non-zero exit, watchdog timeout, or unhandled framework/ART/SQL error before first frame.
- `DISPLAY_FAILURE` — Loaded cleanly without native/crash errors, but rendered 0 frames, 0 visible views, or blank bitmap.
- `NATIVE_FAILURE` — `UnsatisfiedLinkError`, `dlopen failed`, loader refusal on `.so`, or native access violation.
- `FUNCTIONAL_FAILURE` — Reached `FIRST_FRAME_PASS`, then failed interaction delta, caught runtime/SQL error, functional assertion, or clean shutdown.

## Baseline Governance (`tests/app-sweep/compat-baseline.json`)

- Committed baseline is anchored to verified commit `a7d5746cc25761fca71eaae37b56da0e67203e94` (CI `49411776049`).
- **Auto-updating the baseline is forbidden.** `run_regression_gate.py --write-baseline-proposal` refuses to overwrite `compat-baseline.json` directly and writes only to a separate proposal artifact for explicit human review.
- Any baseline app dropping below its committed `required_level` due to `RUNTIME_FAILURE`, `DISPLAY_FAILURE`, `NATIVE_FAILURE`, or `FUNCTIONAL_FAILURE` exits with code **1** (hard CI failure).
- Upstream mirror failures are tracked separately (`infra_skips`), and exceeding `--max-infra-skips` exits with code **2** so upstream outages can never silently zero out regression coverage.
- Regression catalogs (`apps.toml`, `native-apps.toml`) forbid `fdroid:` or `latest` URLs; upstream version drift is audited solely via `--mode track-latest`.
