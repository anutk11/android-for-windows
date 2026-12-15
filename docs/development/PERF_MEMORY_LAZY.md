# Stages 4–6: Startup Optimization, Memory Footprint Profiling & Lazy Loading

## Stage 4 — Granular Startup Instrumentation & Warm-Start Optimization

### Native Phases (`src/startup_prof.h`, `src/startup_prof.c`)
- Tracks monotonic microsecond durations across:
  - `process_init`, `elf_map`, `elf_reloc`, `elf_patch`, `tls_init`, `art_launch`
  - Top-5 slowest ELF libraries (`[afw] native_top_libs: ...`)
- Wired into `src/elf_loader.c` and emitted automatically at APK exit via `afw_syscall_set_exit_cb`.

### Java Phases & Frame-Time Percentiles (`AfwStartupProfiler.java`)
- Measures `apk_inspect_ms`, `zip_extract_ms` (+ `zip_cache_hit`), `res_load_ms`, `dex_load_ms`, `app_oncreate_ms`, `act_oncreate_ms`, `first_layout_ms`, `ttff_ms`, and `tti_ms`.
- Tracks per-frame draw times and emits `[afw] frame_times_ms: p50=... p95=... p99=...` (consumed directly by Stage 3 Benchmark Lab).
- Never defers essential UI/activity work behind a blank window.

### Warm-Start Extraction Stamp Cache (`AfwApkCache.java`)
- Computes `(apk_size, apk_mtime, header_4kb_crc32)` fingerprint persisted in `.afw_data/.afw_extract_stamp_v1`.
- On repeat/warm launches of an unchanged APK (verified every extracted `.so` and `classes2..N.dex` still exists with exact byte length), skips redundant zlib decompression, disk writes, and duplicate ZIP font scans.

## Stage 5 — Per-Component Memory Profiler & 30-Cycle Leak Detector

### VMA Memory Breakdown (`src/vma.h`, `src/vma.c`)
- `afw_vma_collect_mem_stats` / `afw_vma_print_mem_profile` decomposes tracked mappings into:
  - `anon_commit_mb` vs `anon_rsv_mb` (separating Windows commit charge from zero-cost `PROT_NONE` reservations)
  - `anon_rw_mb` vs `anon_exec_mb` (JIT / executable code buffers)
  - `filemap_mb` (read-only file-backed DEX/APK mappings)
  - `elf_mb` (adopted ELF image segments)
  - `top_anon_mb=[...]` (top-8 largest committed anonymous allocations to target commit reductions accurately without violating SysV Red Zone / `KiUserExceptionDispatcher` invariants).
- `AfwStartupProfiler` also emits `[afw] java_mem_profile` (ART heap used/total/max, resource strings/styles, active providers/services).

### 30-Cycle Leak Detector (`tools/leak_cycle_test.py`)
- Executes 30 consecutive open/close cycles on any pinned catalog APK, validating zero failures, bounded RAM drift slope, bounded `.afw_data` disk growth, and post-close helper cleanup.

## Stage 6 — Unified Thread-Safe Lazy Loading Lifecycle

### 5-State Lifecycle FSM (`src/module_lifecycle.{h,c}`, `AfwModuleRegistry.java`)
- States: `Uninitialized` -> `Initializing` -> `Ready` | `Failed` -> `Shutdown`.
- Thread-safe with condition-variable wait (zero double-init under concurrent races), init callback execution outside lock (zero deadlock on nested module dependencies), explicit `retry_failed` recovery, LIFO reverse-order `shutdown_all()`, and safe re-init after `Shutdown`.
- Tracks all 14 subsystems: `arm64_translator`, `webview2`, `opengl_angle`, `media_foundation`, `audio`, `camera`, `bluetooth`, `location`, `sensors`, `google_services`, `sqlite_db`, `font_caches`, `network_winsock`, `gpu_d2d`.
- Winsock2 (`afw_net_init`) is now lazily initialized via `AFW_MOD_NETWORK` on first network syscall instead of eagerly at startup.

### Cross-Agent Coordination Hooks
- **Agent 2 (ARM64):** call `afw_module_acquire(AFW_MOD_ARM64)` or `afw_module_mark_external_ready(AFW_MOD_ARM64)` on first ARM64 `.so` load.
- **Agent 3 (Display/GPU/Fonts):** call `afw_module_mark_external_ready(AFW_MOD_GPU_D2D)` / `AFW_MOD_OPENGL_ANGLE` / `AFW_MOD_FONT_CACHES` on demand.
