# AFW V2 Architecture Blueprint — Modular Graphics, Real SQLite, Full Resources & Security

> **Status:** Design blueprint approved before implementation (Stage 69, Phase 1).
> **Rule 7 Discipline:** All future performance/memory claims in this document are marked **[השערה]** until measured in CI and logged in `baseline_report.json` as **[נמדד]**.
> **Rule 6 & 8 Discipline:** No existing security or patching gate may be weakened; all Win32/DirectX/Winsock calls stay strictly inside `src/platform.c`, `src/win_host.c`, `src/net.c`, and dedicated host modules (`src/sqlite_host.c`, `src/gfx_d2d.c`).

---

## 1. Execution Roadmap (8 Phases)

| Phase | Scope | Exit Gate |
|---|---|---|
| **1 (Stage 69)** | Real runtime metrics (`startup_ms`, `avg_draw_ms`, `fps`, `peak_ram_mb`, `priv_ram_mb`), strict functional probe harness, `baseline_report.json` | 4/4 CI green; real baseline recorded before refactoring |
| **2** | Real SQLite (`sqlite3` amalgamation) + Android semantics (`CursorWindow`, thread-scoped transactions, collations, error mapping, atomic `"AFWS"` migration) + Android-compatible FS path/filename layer | `sqlite_test` passes under Linux ASan+UBSan and Windows MSVC; legacy `"AFWS"` migration test passes; zero SQLite errors across real APKs |
| **3** | Full Android Resource System (`ResTable_config` scoring for `night`/`land`/`he`/`ldrtl`/`sw<N>dp`/`v34`/`dpi`), multi-state `ColorStateList`, gradient Drawables, `VectorDrawable` group transforms/clip/trimPath, removal of arbitrary fallback colors | Unit tests + visual diff regression across real APKs; 15/15 real APKs launch & pass strict functional checks |
| **4** | Modular Graphics Backend (`afw_gfx_backend_t`): Direct2D + DirectWrite GPU backend on Windows with original Android/APK fonts (`Roboto` + bundled TTF/OTF) + zero-copy DXGI swapchain; software renderer kept as deterministic headless/CI fallback | Pixel-parity & frame-time benchmarks (`avg_draw_ms`, `peak_ram_mb`) measured against Phase 1 baseline |
| **5** | Streaming Media Foundation audio/video (removing 32 MiB whole-file PCM cap), multi-instance WebView2 with real JS return values & per-app cookies, Android system services (`AlarmManager`, `PackageInstaller`, `WorkManager`, notifications, IPC) | Unit + interactive tests pass |
| **6** | General ARM64 JNI marshaling & relocation/TLS completeness + **Experimental** ART JIT verification path (kept **disabled** by default!) | Separate experimental CI job proves TLS, `%gs`, W^X, GC, exceptions, JNI, and multi-thread stability before JIT can ever become default |
| **7** | Lazy-loaded ANGLE (`libEGL.dll` + `libGLESv2.dll`) for real OpenGL ES 2.0/3.0 shader execution | Loaded only when an app invokes GLES; verified on real GLES apps/games |
| **8** | Security & Isolation enforcement (designed below up front!) + polished Windows desktop installer/updater | Negative isolation tests pass; clean-PC Windows installation verified |

---

## 2. Modular Graphics Backend (`afw_gfx_backend_t`)

Instead of hardwiring `Canvas.java` to either CPU pixel arrays or a single GPU API, AFW separates Java Canvas recording from native rendering behind a C vtable:

```c
typedef struct afw_gfx_backend {
    const char *name; /* "d2d" or "software" */
    int  (*init)(void *hwnd, int w, int h);
    int  (*resize)(int w, int h);
    void (*begin_frame)(uint32_t clear_argb);
    void (*end_frame_present)(const char *optional_bmp_path);
    void (*save)(void);
    void (*save_layer)(float l, float t, float r, float b, uint8_t alpha);
    void (*restore)(void);
    void (*concat_matrix)(const float m9[9]);
    void (*clip_rect)(float l, float t, float r, float b, int diff_op);
    void (*clip_path)(const afw_path_cmd *cmds, int ncmds, int fill_rule, int diff_op);
    void (*draw_rect)(float l, float t, float r, float b, const afw_paint *p);
    void (*draw_rrect)(float l, float t, float r, float b, float rx, float ry, const afw_paint *p);
    void (*draw_path)(const afw_path_cmd *cmds, int ncmds, const afw_paint *p);
    void (*draw_bitmap)(uint32_t tex_id, float sl, float st, float sr, float sb,
                        float dl, float dt, float dr, float db, const afw_paint *p);
    void (*draw_text_run)(const char *utf8, int len, float x, float baseline_y,
                          int font_id, float px_size, int rtl, const afw_paint *p);
    void (*destroy)(void);
} afw_gfx_backend_t;
```

Key design invariants:
1. **Zero per-frame GPU->Java readback** in interactive mode: Direct2D renders directly into a DXGI swapchain target bound to the Win32 `HWND`. Only headless `--screenshot=` reads back the final frame.
2. **Original Android / APK Fonts:** DirectWrite uses `IDWriteFactory5::CreateFontSetBuilder` + `IDWriteInMemoryFontFileLoader` to register Android's `Roboto` family (from `runtime/` or APK) and every APK-bundled `res/font/*.ttf` / `assets/**/*.ttf` so metrics, widths, and line heights match Android rather than falling back to Segoe UI.
3. **Deterministic Fallback:** The existing CPU software renderer stays intact as `"software"` backend for headless CI, unsupported GPUs, and differential testing.
4. **Future Extensibility:** If Skia is ever needed for exotic RenderEffect/SkSL shaders, it plugs into the exact same `afw_gfx_backend_t` vtable without changing `framework/java/`.

---

## 3. Real SQLite Engine & Safe Legacy Migration

- **Engine:** Official Public Domain SQLite 3 amalgamation compiled into `afw-loader.exe` (`src/sqlite_host.c`, exposed via `__afw_sqlite_*` shims) so it runs natively on Windows/Linux with native OS locking and is tested under both Linux ASan+UBSan and Windows MSVC.
- **Android Semantics:**
  - Per-connection `sqlite3*` pool with WAL support (`SQLITE_OPEN_FULLMUTEX` + reader concurrency).
  - Thread-local transaction stack (`BEGIN IMMEDIATE` / `SAVEPOINT` / `RELEASE` / `ROLLBACK TO`).
  - `CursorWindow` row-chunk transfer over JNI (avoiding per-cell JNI round-trips).
  - Android custom collations: `UNICODE` (UTF-8 case-folded), `LOCALIZED`, and `NOCASE`.
  - Exact Android exception mapping: `SQLITE_CONSTRAINT` -> `SQLiteConstraintException`, `SQLITE_CORRUPT` -> `SQLiteDatabaseCorruptException`, `SQLITE_FULL` -> `SQLiteFullException`, `SQLITE_READONLY` -> `SQLiteReadOnlyDatabaseException`, `SQLITE_LOCKED`/`SQLITE_BUSY` -> `SQLiteDatabaseLockedException`.
- **Zero-Data-Loss Migration from Legacy `"AFWS"` Files:**
  1. Before calling `sqlite3_open_v2(path, ...)`, inspect the first 4 bytes of `path`.
  2. If the file starts with `"AFWS"` (`0x41 0x46 0x57 0x53`), copy it to `<path>.afws.bak` (fsynced).
  3. Open a fresh SQLite database at `<path>.migrating.db`, replay every table schema, primary key, row value (preserving NULL/INTEGER/REAL/TEXT/BLOB types), and `PRAGMA user_version = <ver>` inside a single transaction, run `PRAGMA integrity_check`, close, and atomically rename `<path>.migrating.db` -> `<path>`.
  4. On any error, leave the original `<path>` untouched and fail loudly.

---

## 4. Android-Compatible Filesystem Translation

- **Reversible Filename Escaping:** Windows forbids `: * ? " < > |` and trailing dots/spaces in filenames (causing real failures like NewPipe ACRA's `2026-12-08T17:00:33.559+00:00.stacktrace`). The VFS translation layer maps forbidden filename characters inside virtual app directories (`/__afw_apk__/.afw_data/...`) to a reversible escape sequence on NTFS and unescapes them in `getdents64`, so Linux-valid Android filenames work transparently.
- **Path Normalization:** Prevent double-prefixing (e.g. `cache/__afw_apk__/.afw_data/files/...`) by ensuring `Context.getDatabasePath` / `SQLiteOpenHelper.getDatabaseName()` returns the bare database name while keeping the resolved file inside `<dataDir>/databases/<name>`.
- **Symlinks & Locks:** Support `readlinkat`/`symlinkat` metadata and advisory `flock`/`fcntl` locks cleanly across threads.

---

## 5. Up-Front Security & Isolation Architecture

Designing isolation up front prevents rewrites in later phases:

1. **Per-App Storage Partitioning:** Every installed APK receives an isolated root `%LOCALAPPDATA%\AndroidForWindows\apps\<sanitized_pkg>\` containing `files/`, `cache/`, `databases/`, `shared_prefs/`, and its own isolated WebView2 user-data folder (`webview2/`). Apps cannot traverse outside their virtual root (`/__afw_apk__/.afw_data/`) except via user-approved Storage Access Framework (`OPEN_DOCUMENT` / `pickFile`).
2. **Process Isolation (Windows AppContainer / Job Object):**
   - `afw-manager.exe` acts as the trusted broker; each running APK executes in a dedicated child `afw-loader.exe` process attached to a Windows **Job Object** (memory/process limits + `JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE`).
   - Planned AppContainer token creation grants read-only access to `runtime/` + the APK file, read-write access strictly to the app's own `apps\<pkg>\` folder, and `internetClient` capability only when the APK declares `android.permission.INTERNET` and the user permits it.
3. **Real Runtime Permission Store:**
   - Replace blanket `PERMISSION_GRANTED` in `Context.checkPermission()` with a per-package JSON policy file (`apps\<pkg>\permissions.json`) evaluated by `PermissionManager`.
   - Normal install-time permissions declared in `AndroidManifest.xml` are granted per manifest; dangerous permissions (`CAMERA`, `RECORD_AUDIO`, `ACCESS_FINE_LOCATION`, `READ_EXTERNAL_STORAGE`) prompt the user via a native Win32 dialog on first request and persist Allow / Deny.
4. **Secure Keystore & Biometrics:**
   - Replace the hardcoded keystore password with per-user Windows **DPAPI** (`CryptProtectData` / `CryptUnprotectData`) wrapping a random 256-bit master key stored in `%LOCALAPPDATA%\AndroidForWindows\keystore.key.dpapi`.
   - Replace the `MessageBox` OK stub in `afw_host_verify_user` with Windows Hello (`Windows.Security.Credentials.UI.UserConsentVerifier`) when available, or honestly return `BIOMETRIC_ERROR_NO_HARDWARE` when unavailable.
5. **APK Signature Verification:** Verify APK v1/v2/v3 signing blocks in `afw_manager.py` on install and reject upgrades whose signing certificate does not match the installed package's certificate.

---

## 6. Experimental ART JIT Policy

- Default runtime flags **MUST remain** `"-Xusejit:false", "-Xint"` in `test/afw_apk_launcher.cpp` until an explicit opt-in `--experimental-jit` path passes a dedicated CI gate covering:
  1. Runtime-generated code TLS (`fs:`/`gs:`) & thread pointer compatibility on Windows x64.
  2. `W^X` / `VirtualProtect` page transition safety and crash-handler stack unwinding.
  3. GC safepoints, JNI transitions, and multi-threaded stress without corruption.
  4. Zero weakening of existing static patching / attestation gates (Rule 6).

---

## 7. ARM64 Native & NDK System Library Bridge Boundary Policy

To avoid unbounded per-app C-library bridging while scaling to arbitrary unmodified APKs:

1. **Host-Bridged Set (Strictly Bounded):** Host C/ABI bridges (such as LP64 ↔ LLP64 shims) are permitted **ONLY** for Android's fixed public NDK system libraries:
   - `libc.so` (Bionic ABI / pthreads / FDs / syscalls)
   - `libm.so` (C99/POSIX math)
   - `libz.so` (`zlib` NDK system library)
   - `libdl.so` (dynamic loader)
   - `liblog.so`, `libandroid.so`, `libjnigraphics.so` (Android NDK framework shims)
   - `libEGL.so`, `libGLESv2.so`, `libGLESv3.so` (routed to Lazy ANGLE / GLES host)
   - `libOpenSLES.so`, `libaaudio.so`, `libmediandk.so` (routed to host audio/Media Foundation)
2. **Unmodified ARM64 Execution for Everything Else:** All third-party and app-bundled native libraries (`libconscrypt_jni.so`, `libmupdf_java.so`, OpenSSL, Skia, libpng, SQLCipher, game engines, etc.) **MUST** execute directly as unmodified `aarch64` ELF binaries through the ARM64 engine and generic JNI bridge rather than adding app-specific C shims.
3. **Production Module Placement:** Once Stage 6 ARM64 JNI integration lands on `g3-art-runtime`, operational JNI bridge code currently hosted in `test/afw_apk_launcher.cpp` will be extracted into dedicated `src/` modules prior to merging `g3-art-runtime` into `main`.

