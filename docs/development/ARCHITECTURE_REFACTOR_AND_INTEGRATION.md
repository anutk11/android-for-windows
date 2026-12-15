# Stage 9 — Architecture Modularization Plan & Experimental Integration Matrix

## 1. Map of Large Multi-Responsibility Files (`[אומת בקוד]`)

Measured on `g3-art-runtime` (`fbaf8e0`):

| File | Lines | Current Mixed Responsibilities | Owner | Active Conflict Risk | Safe Phased Split Plan |
|---|---:|---|---|---|---|
| `src/win_host.c` | 2,809 | Win32 windowing, input queue, DIB/BMP export, WASAPI/waveOut audio, mic recording, WIC PNG decode, Media Foundation streaming, WebView2 COM host, clipboard, notifications, GPS/picker, metrics | Shared (Agent 1 / Agent 3) | **HIGH** (PR #31 active) | **Defer until PR #31 merges.** Then split into `win_window.c`, `win_audio.c`, `win_media_mf.c`, `win_webview2.c`, `win_shell.c`. |
| `src/patch.c` | 2,624 | Zydis decoding, CFG/flow abstract interpretation, syscall rewriting, `fs:`/`gs:` trampoline emission, attestation checking | Agent 1 | Low | Split into `patch_flow.c` (bounds/reachability prover), `patch_rewrite.c` (trampoline emitter), `patch_audit.c` (gate/report). Requires Rule 6 review before `main`. |
| `test/afw_apk_launcher.cpp` | 2,577 | ART VM boot (`JNI_CreateJavaVM`), host JNI bridge (`AfwHost`), ARM64 JNI dispatch/thunks/leases, SQLite JNI bridge, GLES JNI bridge | Shared (Agent 1 / Agent 2 / Agent 3) | **HIGH** (PR #30 + PR #31 active) | **Defer until PR #30 & PR #31 merge.** Move operational code from `test/` into `src/launcher/` split into `art_boot.cpp`, `jni_host.cpp`, `jni_arm64_bridge.cpp`, `jni_gfx.cpp`, `jni_sqlite.cpp`. |
| `tools/afw_manager.py` | 2,451 | Tkinter bilingual GUI, APK v1/v2/v3 parser, F-Droid store client, DPAPI/JobObject launcher, backup/restore, CLI | Agent 1 | Low | Split into `tools/afw_manager/` package (`apk_verify.py`, `store_client.py`, `launcher_win.py`, `backup.py`, `gui.py`). |
| `src/arm64_emu.c` | 2,333 | ARM64 ELF loader, relocations, interpreter loop, NDK shims (`libc`/`libm`/`pthread`/FD/`zlib`) | Agent 2 | **HIGH** (PR #30 active) | Owned by Agent 2; split post-PR #30 into `arm64_elf.c`, `arm64_interp.c`, `arm64_ndk_shims.c`. |
| `src/platform.c` | 2,297 | Virtual memory allocators, Windows/POSIX path translation & virtual mounts, threading, synchronization, time, dynamic loader glue | Shared (Agent 1 / Agent 2 / Agent 3) | **HIGH** (PR #30 + PR #31 active) | **Defer until PR #30 & PR #31 merge.** Split into `platform_mem.c`, `platform_fs.c`, `platform_sync.c`. |
| `src/elf_loader.c` | 1,706 | ELF64 parser, segment mapping, relocation engines (`RELR`/`ANDROID_RELA`/`RELA`), BoringSSL FIPS hash update, TLS/IFUNC/constructor sequencing | Agent 1 | Low | Split into `elf_parse.c`, `elf_reloc.c`, `elf_boringssl.c`. |
| `src/gles_host.c` | 1,650 | Lazy ANGLE DLL loader (`libEGL`/`libGLESv2`), software GLES2 rasterizer fallback, EGL surface management | Shared (Agent 1 / Agent 3) | Medium | Split into `gles_angle.c` and `gles_sw_fallback.c`. |
| `framework/java/android/graphics/Canvas.java` | 1,576 | Software pixel rasterizer + Direct2D display-list recorder | Agent 3 | Medium | Owned by Agent 3; separate software rasterizer helper from `Canvas` API surface. |
| `src/gfx_d2d.cpp` | 1,518 | Direct2D device/render-target management, DirectWrite font loading, display-list replay, BMP export | Agent 3 | **HIGH** (PR #31 active) | Owned by Agent 3; defer until PR #31 settles. |
| `src/main.c` | 1,486 | CLI parsing, turnkey `--apk` launcher wiring, G1/G2/G3 diagnostic self-tests | Agent 1 | Low | Extract `--apk` driver to `src/apk_driver.c` and diagnostic CLI tests to `src/diag_cli.c`. |
| `src/vma.c` | 1,417 | Extent tree, OS reserve/commit/protect/write-watch, MADV_DONTNEED, VMA memory stats | Agent 1 | Low | Clean cohesive module; keep unified (no artificial splitting needed). |
| `framework/java/com/afw/AfwLauncher.java` | 1,019 | APK/bundle unpack & cache, resource/manifest boot, Activity stack & Service/Broadcast lifecycle, main render loop | Shared (Agent 1 / Agent 2 / Agent 3) | **HIGH** (PR #30 + PR #31 active) | **Defer until PR #30 & PR #31 merge.** Extract `AfwServiceManager.java`, `AfwBroadcastDispatcher.java`, `AfwActivityStack.java`, keeping render loop owned by Agent 3. |

**Strict Non-Disruption Rule:** No broad refactoring of any file marked **HIGH** conflict risk is performed while PR #30 and PR #31 remain open.

---

## 2. Experimental Integration Matrix (`integration/runtime-performance-v1`)

All five matrix configurations are constructed on isolated integration refs without merging to `main` and without rewriting Agent 2 (`review/checker2-stage6-arm64-native`) or Agent 3 (`review/author-pr28-a-display`) branches:

| Config | Description | Exact Git SHA / Parent Lineage | Status |
|---|---|---|---|
| **A** | Canonical Stage 0 Base only (`g3-art-runtime` pre-Stage 1) | `a7d5746cc25761fca71eaae37b56da0e67203e94` | `[נמדד]` CI `49411776049` 4/4 PASS (`launch=13/15`, `func=12/15`) |
| **B** | Base (`a7d5746`) + Agent 2 ARM64 (`pr/30` @ `117d3bd`) | Non-rewriting merge commit (0 conflicts) | Tested on `integration/runtime-performance-v1` matrix |
| **C** | Base (`a7d5746`) + Agent 3 Display (`pr/31` @ `91bdf01`) | `91bdf010a308ee6c67b66c1f70d1a85afc829400` (`pr/31` already synced to `a7d5746`) | `[נמדד]` CI `49433686079` 4/4 PASS |
| **D** | Base (`a7d5746`) + Agent 2 ARM64 (`117d3bd`) + Agent 3 Display (`91bdf01`) | Non-rewriting merge commit (only 1 hunk resolved in `.github/workflows/build.yml`; 0 source code conflicts) | Tested on `integration/runtime-performance-v1` matrix |
| **E** | Full Stack: Agent 1 Stages 1–8 (`g3-art-runtime`) + Agent 2 ARM64 (`117d3bd`) + Agent 3 Display (`91bdf01`) | Tip of `integration/runtime-performance-v1` | Full 4-job GitHub Actions CI + Stage 1 Gate + Stage 3 Benchmark Lab |
