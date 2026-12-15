# Stage 3 — Independent Performance & Competitor Benchmark Lab

## Purpose

Provide an apples-to-apples, reproducible Windows benchmark harness comparing:
- **Android for Windows (AFW)**
- **Gesher** (official release binary when installed via `--gesher-bin`)
- **Andruna** (official release binary when installed via `--andruna-bin`)

Reference target hardware: **Windows 11 x64 | Intel Core i5-1135G7 | Intel Integrated Graphics | 8GB RAM**.

## Anti-Cheating & Fairness Guarantees

1. **Identical inputs:** All runtimes execute the exact same SHA-256-pinned APK from `tests/app-sweep/`, identical window resolution, and identical cold/warm lifecycle.
2. **No hidden helper memory:** `benchmarks/win_metrics.py` walks the full Win32 process tree (`CreateToolhelp32Snapshot`) plus runtime helper daemons (`msedgewebview2.exe`, `sysd.exe`, `gesher-daemon.exe`).
3. **No shared-page double-counting:** Win32 `QueryWorkingSet` distinguishes Private Working Set (`Shared == 0`) from Shared Working Set (`Shared == 1`), computing deduplicated physical RAM (`sum(PrivateWS) + max(SharedWS)`) for 1 / 2 / 5 concurrent apps.
4. **No fabricated claims:** Unavailable counters (such as GPU memory on headless CI runners) remain `null`. Single-runtime runs are explicitly stamped `SINGLE_RUNTIME_BASELINE`; differing hardware is stamped `NON_COMPARABLE_HARDWARE`. Performance advantages over competitors are NEVER claimed without `COMPARABLE_SHARED_HARDWARE` measurements.
5. **Compatibility alongside performance:** Every row includes the verified compatibility level (`STABILITY_PASS`, `FIRST_FRAME_PASS`, etc.).

## Usage

```cmd
# Single-runtime AFW baseline (also runs in CI):
python -I benchmarks\run_bench.py --app opencalculator --app vanilla_music --repeats 3 --concurrency 1,2,5 --out-dir out\benchmark_lab

# Shared-hardware comparison against official installed releases:
python -I benchmarks\run_bench.py --app opencalculator --app vanilla_music --app game_2048 ^
  --repeats 5 --concurrency 1,2,5 ^
  --gesher-bin "C:\Bench\gesher\gesher.exe" ^
  --andruna-bin "C:\Bench\andruna\andruna.exe" ^
  --out-dir out\benchmark_comparison
```

Outputs: `benchmark_report.html` (standalone), `benchmark_report.json` (raw samples + percentiles), and `benchmark_report.csv`.
