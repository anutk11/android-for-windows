# Stage 8 — Windows AppContainer & Security Isolation

## Threat Model & Defense-in-Depth

Java-level Android permissions (`AfwPermissionManager`) are necessary for Android API compatibility, but cannot alone confine native x86_64/ARM64 libraries or malicious APKs at the Windows OS boundary. Stage 8 enforces OS-kernel confinement using official Microsoft Windows AppContainer APIs (`src/appcontainer.{h,c}`).

## Isolation Guarantees

1. **Unique Per-App Identity:**
   - Package names are strictly validated (rejecting `..`, slashes, whitespace, control characters, >128 chars).
   - Deterministic profile name `AFW.App.<prefix>.<sha256_16hex>` (<= 64 chars) derives a distinct AppContainer SID per Android package.
2. **Minimal Capabilities (Least Privilege):**
   - Default offline apps receive **0 capabilities** (`CapabilityCount = 0`).
   - `android.permission.INTERNET` -> `internetClient` (`WinCapabilityInternetClientSid`).
   - `android.permission.NEARBY_WIFI_DEVICES` -> `privateNetworkClientServer`.
   - `android.permission.CAMERA` / `RECORD_AUDIO` -> `webcam` / `microphone` via `DeriveCapabilitySidsFromName` only when granted by per-app policy.
3. **Filesystem ACL Scoping:**
   - Runtime directory (`runtime/`, `afw-framework.jar`, `afw-compat.jar`): `FILE_GENERIC_READ | FILE_GENERIC_EXECUTE` only.
   - Private app data directory: `FILE_ALL_ACCESS` granted strictly to THAT app's unique AppContainer SID.
   - Other apps' data directories and host user files (`Documents`, `Desktop`, `%APPDATA%`) are blocked by the Windows kernel (`ERROR_ACCESS_DENIED`).
4. **Strict Fail-Closed Enforcement:**
   - If profile creation, SID derivation, ACL scoping, capability setup, or `CreateProcessW(EXTENDED_STARTUPINFO_PRESENT)` fails, AFW aborts with a negative `afw_ac_status_t` and **never silently falls back to unisolated execution**.
5. **W^X, ASLR & Attestation Preserved:**
   - Security isolation complements — and never relaxes — W^X, ASLR, and ELF load-gate attestation checks.

## Verification (`tools/appcontainer_test.c`)
- Linux ASan+UBSan+LSan: input validation, unique profile derivation, capability minimization, fail-closed rejection.
- Windows CI: launches a real child process inside a Windows AppContainer (`TokenIsAppContainer == 1`), confirms RO runtime read & own RW write succeed, confirms RO runtime tamper, cross-app App B read, and unauthorized host file read are all **DENIED** by the Windows kernel, and prints `[afw] appcontainer_bench:` measured setup & spawn overhead.
