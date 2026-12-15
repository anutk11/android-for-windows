# Android for Windows (AFW) — Multi-Agent Coordination Contract

> **Stage 0 Deliverable** — Author: Agent 1 (Lead Architect & Runtime Maintainer, `g3-art-runtime` / PR #28)  
> **Strategic Mandate:** Achieve measurable, defensible advantages over competing Windows Android runtimes (Gesher, Andruna) in **RAM footprint, cold/warm startup time, idle CPU, and weak-hardware responsiveness** without sacrificing compatibility, rendering fidelity, security, or stability.  
> **Reference Hardware Target:** Windows 11 x64 · Intel Core i5-1135G7 · Intel Integrated Graphics · 8 GB RAM.  
> **Audit Note `[אומת בקוד]`:** `AGENTS.md` does not currently exist in the repository root; `docs/COLLABORATION.md` and `docs/design/v2_architecture.md` remain in force alongside this contract.

---

## 1. Shared Stable Baseline SHA (`[נמדד]`)

- **Canonical Shared Code Baseline SHA:** `a7d5746cc25761fca71eaae37b56da0e67203e94` (`g3-art-runtime`, PR #28)
- **Verified CI Run for Baseline:** `49411776049` (push) & `49411783952` (PR) — **4/4 PASS** (`bionic-probe`, `android-lib`, `windows`, `linux-asan`; `release` skipped).

### Live Branch & PR Snapshot (Measured 2026-12-15 UTC)

| Branch / PR | Owner | Current HEAD SHA | Merge-Base vs `g3-art-runtime` | Behind / Ahead vs `a7d5746` | Latest CI Run | `git merge-tree` vs `a7d5746` | Real-APK Probe (`launch` / `strict_functional`) |
|---|---|---|---|---|---|---|---|
| `main` | Protected | `59b11fe1cfbfa294019126ecadd8e5a8a0cdf7c7` | `59b11fe1cfbf` | `185 behind / 0 ahead` | — | — | — |
| `g3-art-runtime` (PR #28) | **Agent 1** | `a7d5746cc25761fca71eaae37b56da0e67203e94` | `a7d5746cc257` | `0 / 0` | `49411776049` (**4/4 PASS**) | Base | **`13/15` / `12/15`** |
| `review/checker2-stage6-arm64-native` (PR #30, Draft) | **Agent 2** | `117d3bd7b08f30a2df5d5c0cbf99fd0d44db83d9` | `3e377af9b655` | **`8 behind / 189 ahead`** | `49144575217` (**4/4 PASS**) | **CLEAN (0 conflicts)** | `12/15` / `11/15` |
| `review/author-pr28-a-display` (PR #31, Draft) | **Agent 3** | `a0284826e5fabe9be50957e766d18d309ccd0a95` | `be5571973377` | **`2 behind / 10 ahead`** | `49409947055` (**4/4 PASS**) | **CLEAN (0 conflicts)** | **`13/15` / `12/15`** |

- **`g3-art-runtime` (`3e377af..a7d5746`) vs PR #30 overlapping files (4 files, auto-merge clean):**
  `.github/workflows/build.yml`, `framework/java/com/afw/AfwLauncher.java`, `src/bionic_shim.c`, `test/afw_apk_launcher.cpp`.
- **`g3-art-runtime` (`be55719..a7d5746`) vs PR #31 overlapping files:** **0 files**.
- **PR #30 vs PR #31 mutual overlapping files (7 files):**
  `.github/workflows/build.yml`, `framework/java/com/afw/AfwLauncher.java`, `src/bionic_shim.c`, `src/platform.c`, `src/platform.h`, `test/afw_apk_launcher.cpp`, `tools/probe_real_apks.py`.

---

## 2. File Ownership Matrix

Each agent owns changes inside its domain and **MUST NOT** modify files owned by another agent without explicit written coordination.

### Agent 1 — Architecture, Core Runtime, Integration, Performance Lab, Security & CI (`g3-art-runtime` / PR #28)
- **Core Loader, ELF, Bionic, TLS, Memory & Syscalls:** `src/main.c`, `src/elf_loader.*`, `src/patch.*`, `src/attest.*`, `src/sha256.*`, `src/funcs.*`, `src/vma.*`, `src/filemap.*`, `src/tls_*`, `src/thread.*`, `src/callback_bridge.*`, `src/loader_api.*`, `src/exec.*`, `src/syscall.*`, `src/fd.*`, `src/net.*`, `src/sqlite_host.*`
- **Core Services, Security, IPC & Binder:** `framework/java/com/afw/AfwKeyStoreProvider.java`, `framework/java/com/afw/AfwPermissionManager.java`, `framework/java/com/afw/AfwJobScheduler.java`, `framework/java/android/app/` (services: `DownloadManager`, `NotificationManager`, `AlarmManager`, `ActivityManager`, `Application`), `framework/java/android/content/` (`Context`, `ContentResolver`, `ClipboardManager`, `PackageManager`, `Intent*`), `framework/java/android/net/`, `framework/java/android/os/` (excluding `Looper`/`MessageQueue` while PR #31 is active), `framework/java/android/hardware/biometrics/`, `framework/java/android/webkit/`
- **App Manager, Security, AppContainer, Benchmarks & Compat Harness:** `tools/afw_manager.py`, `tools/install_afw.bat`, `tools/uninstall_afw.bat`, `tools/security_test/`, `tests/app-sweep/`, `benchmarks/`, `docs/development/`, `docs/design/v2_architecture.md`

### Agent 2 — ARM64 Binary Translation, JIT/Dynarmic, Native JNI, MuPDF & Conscrypt (`PR #30` / future `arm64/*`)
- **ARM64 Engine & Bridges:** `src/arm64_emu.*`, `src/arm64_jit.*`, `src/arm64_zlib_*`, `src/arm64_bitmap_pixels.h`, any future Dynarmic / ARM64 backend modules (`src/arm64_*`)
- **ARM64 Java/JNI Surface:** `framework/java/com/afw/AfwArm64.java`
- **ARM64 Tooling, Tests & Docs:** `tools/arm64_emu_test.c`, `tools/arm64_zlib_test.c`, `tools/fetch_zlib.py`, `tools/build_zlib_windows.bat`, `tools/extract_arm64_legacy.py`, `test/sample_apk/jni/arm64_jni.cpp`, `docs/design/ARM64-*`
- **Binding NDK Bridge Policy (`docs/design/v2_architecture.md` §7):** Host C/ABI bridges are allowed **only** for Android's fixed public NDK system libraries (`libc`, `libm`, `libz`, `libdl`, `liblog`, `libandroid`, `libjnigraphics`, `libEGL`/`libGLESv2`/`libGLESv3`, `libOpenSLES`/`libaaudio`/`libmediandk`). App-bundled `.so` libraries (`libconscrypt_jni.so`, `libmupdf_java.so`, etc.) must execute as unmodified ARM64 ELF binaries.

### Agent 3 — Display Pipeline, Canvas, GPU (Direct2D/D3D/Skia/ANGLE), Fonts, Windowing & Idle CPU (`PR #31` / future `display/*`)
- **Display & Graphics Host:** `src/win_host.*`, `src/gfx_backend.*`, `src/gfx_d2d.*`, `src/gfx_sw.*`, `src/gles_host.*` (coordinate Lazy ANGLE / GPU init hooks with Agent 1)
- **UI/Rendering Framework Surface:** `framework/java/com/afw/AfwFrameClock.java`, `framework/java/com/afw/AfwHost.java`, `framework/java/android/view/` (`View`, `ViewGroup`, `LayoutInflater`), `framework/java/android/widget/` (rendering/dirty-tracking widgets), `framework/java/android/graphics/` (`Canvas`, `Paint`, `Path`, `Typeface`, `Shader`, `ColorFilter`, `PathEffect`), `framework/java/android/opengl/GLSurfaceView.java`, `framework/java/android/os/Looper.java`, `framework/java/android/os/MessageQueue.java`
- **Display Tests:** `tools/win_host_test.c`, `tools/gfx_test.c`, `tools/gles_test.c`, `tools/res_test/check_a1_negative.sh`

---

## 3. Shared Files & Strict Coordination Protocol

The following **7 files** sit at cross-agent boundaries and **MUST NOT** receive uncoordinated structural rewrites while parallel PRs are open:

1. `.github/workflows/build.yml` — Agent 1 owns workflow structure and gates; Agents 2 & 3 may append self-contained test steps only (never weaken existing gates, never leave personal branch names in `on.push.branches` at merge time).
2. `build.bat` & `tools/build_linux.sh` — Additive `.c`/`.cpp` compilation entries only; no flag removal.
3. `src/platform.h` & `src/platform.c` — Agent 1 owns OS abstraction; additive helper functions only (`afw_*`), never change existing signatures.
4. `src/bionic_shim.c` — Additive shim table exports only; keep ARM64 (`__afw_arm64_*`), graphics (`__afw_gfx_*` / `__afw_host_*`), and core shims in separate sections.
5. `test/afw_apk_launcher.cpp` — Freeze refactoring until Stage 9; Agent 2 adds ARM64 JNI functions in the ARM64 section, Agent 3 adds display/frame hooks in the display section, Agent 1 owns ART bootstrap & startup timing instrumentation. (Planned post-merge extraction of ARM64 JNI bridge to `src/arm64_jni_bridge.cpp`.)
6. `framework/java/com/afw/AfwLauncher.java` — Additive hooks only; do not change bootstrap order or existing static method signatures without notifying all 3 agents.
7. `tools/probe_real_apks.py` — Agent 1 owns the regression harness and schema; Agents 2 & 3 may add opt-in diagnostic flags without changing default output fields or weakening `strict_functional` rules.

---

## 4. Frozen Interfaces (Do Not Break Without 3-Agent Sync)

1. **`afw_gfx_backend_t` vtable (`src/gfx_backend.h`):** Preserve existing function pointer signatures; new GPU/Skia/D3D operations must be appended at the end with `NULL`-safe fallback handling.
2. **Lazy ANGLE API (`src/gles_host.h`):** `afw_gles_create_surface()` MUST remain the earliest point where `libEGL.dll` / `libGLESv2.dll` are dynamically loaded (zero link-time dependency, zero 2D startup cost).
3. **ARM64 Loader & JNI Bridge (`src/arm64_emu.h`, `AfwArm64.java`):** Preserve existing `SYSV` ABI, fail-closed ELF validation, and lazy initialization (do not initialize ARM64 JIT/emulator arenas for pure Java/x86_64 APKs).
4. **Module Lifecycle Contract (Stage 6 Lazy Loading):** Optional subsystems (ARM64, WebView2, OpenGL/ANGLE, Media Foundation, Audio, Camera, Location, Sensors, SQLite) will standardize on explicit `Uninitialized -> Initializing -> Ready | Failed -> Shutdown` states with thread-safe one-time init.
5. **ART Runtime Flags:** `"-Xusejit:false", "-Xint"` remain default until an isolated experimental JIT gate passes TLS/`%gs`/W^X/GC/JNI checks (`docs/design/v2_architecture.md` §6).
6. **Security & Attestation Gates (`docs/COLLABORATION.md` Rule 6):** No `--allow-unproven` in CI, no weakening of `src/attest.c` / `src/patch.c`, no binary Android image files or APKs committed to git (Rule 5).

---

## 5. Sync Guidelines for Agents 2 & 3

- **Do NOT merge into `main`.** Do NOT rewrite or force-push another agent's branch.
- **Recommended Sync onto `a7d5746cc25761fca71eaae37b56da0e67203e94`:**
  - **Agent 2 (PR #30):**
    1. Sync onto `a7d5746` (`git fetch origin g3-art-runtime && git merge --no-ff a7d5746` or clean rebase on your own review branch — `git merge-tree` confirmed **0 conflicts**).
    2. Note that `a7d5746` already fixes `ConnectivityManager.getNetworkInfo(Network)` (the exact `NoSuchMethodError` observed in AntennaPod on PR #30!). Re-verify AntennaPod after syncing.
    3. Before moving PR #30 out of Draft: remove `review/checker2-stage6-arm64-native` from `.github/workflows/build.yml` line 5 and refresh the PR description.
  - **Agent 3 (PR #31):**
    1. Sync onto `a7d5746` (only 2 commits behind `be55719`, **0 overlapping files**, confirmed **0 conflicts**).
    2. Confirm A4 diagnostic trace commits (`8662b42`, `79eb5dd`) are finalized/cleaned and confirm idle CPU + deferred screenshot metrics on top of `a7d5746`.
- **Integration Testing Branch (Stage 9):** Agent 1 will create a separate non-destructive integration branch `integration/runtime-performance-v1` to benchmark combinations **A** (base), **B** (base+ARM64), **C** (base+display), **D** (base+ARM64+display), and **E** (all new optimizations) without mutating PR #30 or PR #31.

---

## 6. Mandatory Baseline Invariants (`[נמדד]` on `a7d5746`, CI `49411776049`)

Every PR and integration milestone MUST preserve **4/4 CI GREEN** and zero regressions against:

| Gate / Suite | Baseline Result (`a7d5746`) | Environment |
|---|---|---|
| `bionic-probe` (libc/linker64/ART scan & 9 UNPROVEN invariant) | **PASS** | Ubuntu (`android-ndk`) |
| `android-lib` (`ResourcePipelineTest` + framework/compat/sample APK) | **80 passed, 0 failed** | Ubuntu (`javac --release 8`, `d8`) |
| `linux-asan` (ASan + UBSan + attestation + `gles_test` 26/0 + `arm64_emu_test` 240/0 + `sqlite_test` 31/0 + `gfx_test` 27/0) | **PASS** | Ubuntu (ASan+UBSan) |
| `windows` (G1/G2a/G2b/G3/G4-G6 gates + `win_host_test` 66/0 + `gles_test` 26/0 + `arm64_emu_test` 240/0 + `sqlite_test` 31/0 + `gfx_test` 51/0 + `afw_manager --self-test` PASS) | **PASS** | Windows x64 (`clang-cl`) |
| `sample_music_app.apk` Turnkey Gate | **PASS** (`dsp=AFW-Native-DSP-1.0`, `http=AFW-HTTP-OK`, `mf_ms=100`, `arm64=AFW-ARM64-OK:42`, `gles=OK`) | Windows x64 |
| 15 Real F-Droid APKs Baseline | **`launch=13/15`, `strict_functional=12/15`** (12 stable `PASS/PASS`: `vanilla_music`, `game_2048`, `fossify_notes`, `fossify_music`, `markor`, `opencalculator`, `fossify_clock`, `fossify_filemanager`, `aurora_store`, `newpipe`, `k9_mail`, `gpstest`) | Windows x64 |
| Host Security & Services Suites (local `--release 8`, Stage 1 CI wiring pending) | `AfwSecurityTest`: **13/0**, `AfwServicesTest`: **22/0** | JVM (`--release 8`) |
