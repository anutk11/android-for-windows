# Stage 7 — Hybrid Binder & System Services Architecture

## Architecture

AFW uses a **three-tier hybrid dispatch model** to preserve native-Windows speed without spawning a heavy background daemon per app:

1. **Direct In-Process Fast Path (`AFW_IPC_TRANSPORT_DIRECT`):**
   - Used for same-process trusted services (`Binder.transact`, `queryLocalInterface`, on-demand `Application.getSystemService` singletons).
   - Zero copies, sub-microsecond latency.
   - All 36 system managers in `Application.java` are now instantiated lazily on first request instead of eagerly on every launch.
2. **Authenticated Control Channel (`AFW_IPC_TRANSPORT_PIPE`):**
   - Win32 Named Pipes (`\\.\pipe\afw_ipc_<pid>_<service>`, `PIPE_REJECT_REMOTE_CLIENTS`) on Windows, POSIX `AF_UNIX` (`0600`) on Linux host builds.
   - Used when isolation boundaries require cross-process calls or AppContainer broker mediation.
3. **Shared Memory Bulk Transfer (`AFW_IPC_TRANSPORT_SHM`):**
   - Payloads `>= 4 KB` (bitmaps, CursorWindows, large Parcel blobs) automatically promote to shared memory (`CreateFileMappingW` / `MapViewOfFile` on Windows; `shm_open` / `mmap` on POSIX), passing only a compact control descriptor over the pipe.

## Honest Error Contract
- Missing or unimplemented services ALWAYS return `AFW_IPC_ERR_NOT_FOUND` (C) or `null` / `ServiceNotFoundException` (Java).
- AFW never returns fake success for unavailable system services.

## Verification
- `tools/ipc_hybrid_test.c` verifies direct calls, Named Pipe/AF_UNIX control channel, 256 KB shared-memory promotion, oversized rejection, missing-service error propagation, and emits `[afw] ipc_bench:` latency & throughput numbers under Linux ASan+UBSan+LSan and Windows CI.
