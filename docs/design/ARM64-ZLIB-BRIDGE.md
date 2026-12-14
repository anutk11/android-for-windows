# ARM64 libz bridge: MuPDF blocker

Observed in Windows run 48448865298: the independent MuPDF document
diagnostic reaches automatic ARM64 loading of libmupdf_java.so, but its
DT_NEEDED libz.so cannot be resolved. The APK has no bundled libz.so.

Do not mark libz.so as a platform dependency yet. The permissive fallback
for unimplemented host imports can return zero (which zlib interprets as
Z_OK); this would misreport initialization success.

## Implementation contract

- Build verified upstream zlib as host code on both Windows and Linux.
  tools/fetch_zlib.py pins the official 1.4 tarball hash. Its integration
  and archive layout are not yet validated in CI.
- Marshal the 112-byte Android LP64 z_stream explicitly. Host unsigned long
  is 32 bits on Windows; never cast the guest stream to host z_stream.
- Keep a stable host stream for each active guest stream; use checked
  ownership and lifecycle, preserve input/output cursors and 64-bit totals.
- Guest allocator callbacks are AArch64 addresses, not host function
  pointers. Support them through a bounded callback bridge or reject
  explicitly until implemented. MuPDF may use custom allocators.
- Route inflate/deflate init, step, reset, end and dictionary operations
  and required checksum/version functions. Audit actual imported symbols.
- Add round-trip, fragmented streaming, invalid state, truncation and
  cleanup tests under Linux sanitizers and Windows. Only after the real
  bridge is tested, allow libz.so in DT_NEEDED resolution.
- Re-run the unmodified MuPDF document-opening diagnostic; successful
  loading is not enough without confirmed rendering/native returns.

This is preparation, not working libz compatibility. Existing gates remain
unchanged and the missing dependency continues to fail closed.

## Standalone bridge implemented

The stable host stream adapter and Linux ASan/UBSan gate now cover
fragmented streaming, compression, truncation, ownership, custom allocator
rejection and 64-bit counters. This is deliberately not routed through
ARM64 import dispatch yet. The Windows host build and callback lifecycle
integration remain outstanding. Linux uses the installed zlib development
package for this isolated gate; the pinned source fetch remains unverified.

## Windows build integration

build.bat now fetches the pinned zlib source, builds a static host library,
and links the standalone adapter. The Windows LLP64 test is a required CI
step and checks the same fixtures as Linux. No ARM64 import routing or
DT_NEEDED allowlist changes yet. Windows source extraction and compilation
are pending CI verification.

## Import dispatch (pending verification)

The supported streaming entry points and checksums now route through the real
ARM64 import sentinel table. A bounded 128-slot registry uses generation
tokens and stable host streams; mapped-image teardown reclaims abandoned
streams. Direct raw import calls without an owning ELF image require explicit
End. The bridge follows the existing trusted in-process pointer contract,
not a guest memory sandbox. Unsupported inflate/deflate operations return
Z_STREAM_ERROR. libz.so is deliberately still absent from the DT_NEEDED
allowlist until the actual MuPDF imports and guest allocator callbacks are
covered. Relocated import tests are required on both hosts.

## Allocator adapter

The host zlib bridge accepts an injected guest execution callback and
uses host-ABI zalloc/zfree wrappers, a bounded allocation ledger (64
allocations, 64 MiB per stream), and opaque guest context forwarding.
Standalone tests cover successful callback allocations, mutation of the
opaque context, partial initialization failure and paired cleanup.
The emulator does not inject this adapter yet: its stream registry lock
must be released during guest execution and image lifetime must be checked.
No dependency allowlist change has been made.

## Actual guest allocator execution (pending CI)

Callback targets are checked against mapped file-backed executable ranges.
The registry reserves busy slots before releasing its lock around host zlib
calls; nested ARM64 callbacks can invoke libc without that lock. Recursion
is limited to eight levels. Custom streams block unload of their owner and
callback images until explicit End; this also means a library with an
abandoned custom stream cannot currently be unloaded, including via an
unload hook. No attempt is made to execute callbacks after unmapping or to
retry a failed free. The new ELF fixture runs actual ARM64 allocator/free
instructions via relocated calloc/free targets and tests unload refusal.
Guest pointer access remains trusted, not isolated. libz.so dependency
routing is still deferred pending these gates and symbol coverage.

## Platform dependency enabled (pending CI)

Runs 48453909444, 48454253993 and 48454689892 passed both hosts. The
loader now recognizes libz.so as a host-bridged platform dependency.
Single-shot compress/uncompress APIs marshal LP64 lengths, reject sizes
above UINT32_MAX and have relocated DT_NEEDED regression fixtures.
Unsupported zlib-family operations outside the streaming int-return API
abort translation rather than fabricating a result. The probe prints
MuPDF's original ELF dynamic imports when section headers are available.
Actual MuPDF symbol coverage and document rendering are still unverified;
this does not represent full zlib or general guest-memory isolation.

## Real Android NDK integration (pending CI)

The sample ARM64 JNI library links the Android NDK's libz stub, so its
ELF DT_NEEDED includes libz.so. An ordinary named native method invoked
after System.loadLibrary exercises compression, decompression, CRC32,
LP64 stream layout, and guest calloc/free callbacks during inflate.
The Windows APK gate requires the explicit success marker. This is
separate from the informational external MuPDF document diagnostic.

## Dictionary counter correctness (pending CI)

Direct comparison against native zlib uncovered two counter differences:
deflateSetDictionary can increase total_in without consuming next_in, and
inflate returning Z_NEED_DICT can advance next_in without increasing total_in.
The adapter now extends the host uLong counter deltas to LP64, including
LLP64 wrap, rather than inferring totals from avail_in/out changes.
A differential dictionary-compression/NEED_DICT/decompression fixture is
required by both host gates. This is independent of MuPDF's pending result.

## First external and NDK results

Run 48456099423 passed 522 ARM64 unit checks and progressed past libz.so
in MuPDF; the next missing DT_NEEDED is Android's legacy libstdc++.so.
The original ELF import audit identifies deflateBound as an additional
zlib API still missing. Do not claim full MuPDF or C++ runtime support.
Run 48456503840's required APK gate instead failed on 0x2e205800,
verified by LLVM disassembly as MVN v0.8b,v0.8b. The emulator now
implements both legal SIMD byte vector widths with alias-safe output
and upper-half clearing. Regression tests cover both execution modes.

## deflateBound (pending CI)

MuPDF's audited zlib imports now include a real implementation of its
last identified missing zlib entry point, deflateBound. The bound uses
the actual host stream configuration, not compressBound's default
settings. Lengths above INT32_MAX and invalid or stale streams fail
translation rather than returning a wrapped unsigned allocation size.
Tests compare native zlib for raw, gzip, and zlib wrappers, nondefault
window/memory settings, and boundary sizes, plus relocated import tests.
The remaining legacy libstdc++.so dependency has not been enabled.

## UMAXV (pending CI)

Run 48458053400 passed Linux ASan/UBSan, Windows LLP64 zlib tests and all
539 ARM64 unit checks. The required APK gate progressed past MVN but
stopped at 0x2e30a800 (UMAXV b0,v0.8b, verified with LLVM disassembly).
Implement unsigned across-lane maximum for all five legal arrangements,
with alias-safe scalar writeback and reserved encodings rejected. Tests
cover every possible winning lane, unsigned ordering, inactive lanes,
scalar clearing and both execution modes. The full APK gate and legacy
libstdc++.so remain unverified.

## MuPDF math import closure (pending CI)

The original MuPDF import inventory in run 48456099423 contains seven
previously missing libm functions: log2, ldexp, acosf, ldexpf, hypotf,
sincos and sincosf. Use native host libm and independent AAPCS64 integer
and SIMD argument registers, with scalar result zeroing. sincos variants
write the two outputs only after basic pointer checks. These checks do
not make guest memory isolated, and guest errno/fenv fidelity is not
claimed. Relocated import tests exercise both execution modes. This
is independent of the still-unverified UMAXV APK gate; legacy
libstdc++.so remains blocked rather than treated as a fake success.

## Verified NDK gate and remaining dependency diagnostics

Run 48459070743 passed all required Windows and Linux gates, including the
actual Android NDK zlib/callback APK test. MuPDF remains blocked by legacy
libstdc++.so. The probe now emits DT_NEEDED and GNU version-provider
requirements from the original APK; a plain undefined-name list alone
cannot determine the provider of each symbol. No legacy C++ dependency
is allowlisted on that basis.

The external AntennaPod ARM64 diagnostic additionally failed when
RAND_bytes attempted to write through the missing __errno result (zero).
MuPDF also imports __errno. Supply a stable, writable guest int per host
thread, independently of UCRT errno numbering. Relocated import tests
check cross-invocation persistence and isolation on a second host thread.
This is storage only: translation of host errno values for every bridged
libc operation is not implemented, nor is it a full guest pthread/TLS model.
Both changes await CI.

## OS entropy imports (pending CI)

Run 48460492698 passed 663 ARM64 checks and the mandatory NDK APK gate.
AntennaPod's former access violation disappeared after __errno, but its
RAND_bytes still does not return normally: __read_chk and other imports
remain missing. MuPDF's version requirements list libc.so and libm.so
only; the unversioned libstdc++.so dependency is still unresolved.

Implement arc4random_buf (an audited MuPDF import), getentropy and a
limited getrandom using the existing platform OS CSPRNG. Invalid pointers,
unsupported flags and oversized getentropy requests are rejected with
guest errno; failure of the void arc4random_buf aborts translation.
No weak PRNG or fabricated success. The getrandom adapter supports only
flags 0/GRND_NONBLOCK; no GRND_RANDOM, kernel short-read or signal semantics
are claimed. Host RNG failure may leave a partial buffer, which is never
reported as successful. Guest pointers remain trusted, not isolated.
Relocated import tests cover buffer boundaries, distinct output, zero
length and errors in both modes. These tests are not a randomness proof.
The real AntennaPod and MuPDF diagnoses remain unresolved.

## ARM64 shared FD imports (pending CI)

Route open/open64/openat, close, read/write, checked read/write and
lseek/lseek64 through the existing runtime FD table. Linux negative
errno becomes libc -1 and guest errno. Open accepts only the shared
flag subset; architecture-specific flags and stat structure marshalling
are not implemented. The shared table now provides a read-only virtual
/dev/urandom using the OS CSPRNG, never a fake zero-byte success or a
predictable generator. This is deliberately not a complete Linux device
emulation. Tests use real relocations, checked read failure, shared FD
ownership, error translation and both execution modes. Host paths and
pointers remain trusted under the existing runtime model. AntennaPod
still needs additional imports and real APK verification; libstdc++.so
remains unresolved.

## ARM64 pthread_once (pending CI)

The guest pthread_once bridge now executes a mapped PF_X initializer and
publishes completion atomically only on success. The 32-bit control
states match Android bionic (0 uninitialized, 1 underway, 2 complete;
reference: https://android.googlesource.com/platform/bionic/+/refs/heads/android13-frc-conscrypt-release/libc/bionic/pthread_once.cpp).
Waiters use a host wait-on-address primitive without holding a registry
lock. Recursive same-control use, invalid controls, invalid targets and
failed callbacks abort translation; waiting has a bounded retry count.
Failure resets the control, but cannot undo partial initializer side effects.
Tests exercise actual mapped AArch64 instructions, both execution modes,
and a shared control on two host threads. Cancellation, fork, cross-ABI
exceptions, arbitrary JNI reentry and full pthread mutex/rwlock support
remain outside this implementation. The real APKs still need verification.

## Imported private NORMAL pthread mutexes (pending CI)

Replace the five former mutex success stubs with atomic acquire/release,
owner checks, trylock, destruction and bounded wait-on-address. Bionic
LP64 uses a 40-byte four-byte-aligned mutex; layout reference:
https://android.googlesource.com/platform/bionic/+/c9a659c/libc/bionic/pthread_mutex.cpp.
This bridge uses the owner word even for NORMAL mutexes and accepts only
private default normal mutexes through its own import dispatch; do not
mix with a native/inlined Bionic implementation. Other attributes fail
explicitly. Recursive self-lock and a bounded wait return EDEADLK and
ETIMEDOUT rather than indefinitely blocking the host; these are deliberate
compatibility deviations from POSIX normal mutex semantics. No robust,
process-shared, recursive, priority inheritance, condition variable or
rwlock support is claimed. Guest pointers are still trusted in-process.
Tests cover layout canaries, lifecycle, busy/non-owner errors and concurrent
critical sections. The new code is not yet verified by CI.

## Mutex CI fixture correction

Run 48583487642 verified pthread_once (739 checks and required APK gate).
Run 48584180501 failed on both hosts before the mutex body was exercised:
load_checked_import rejected names longer than 19 bytes, including
pthread_mutex_trylock and pthread_mutex_destroy. This was a fixture limit,
not evidence that the mutex implementation itself passed or failed.
The new fixture uses a 1024-byte image with independent dynamic string
and SysV hash regions, and exercises two distinct 95-byte imports.
The existing mutex assertions are unchanged and remain mandatory.
AntennaPod still stops in RAND_bytes, with syscall, sysconf, rwlock and
pthread_once failure reported in the real-app diagnostic. Do not mark
that application or MuPDF functional yet.

## Private default ARM64 rwlock (pending CI)

Run 48586582456 passed 777 ARM64 checks, including all mutex assertions,
and the mandatory Android NDK APK gate. Implement seven imported rwlock
operations with atomic reader counts, exclusive writers, per-host-thread
reader ownership, bounded wait-on-address, error handling, and lifecycle.
Bionic LP64 pthread_rwlock_t reserves 56 bytes aligned to four and its
attribute type is a 64-bit long (see libc/include/bits/pthread_types.h).
The state encoding is bridge-private: no mixing with native/inlined
Bionic, shared processes, nondefault attributes, timed APIs, or fairness
claim. Reader bookkeeping is limited to 64 distinct held locks per thread;
contention waits are bounded, and thread exit while holding a lock is not
recovered. Tests cover parallel readers, writer exclusion, non-owner
unlock, serialized writers, both execution modes and object boundaries.
AntennaPod RAND_bytes and MuPDF remain unresolved until real APK evidence.

## Limited Bionic system queries and AArch64 syscall (pending CI)

Run 48596437214 passed all 827 ARM64 checks and the real NDK APK gate;
AntennaPod no longer logs missing rwlock imports but RAND_bytes remains
incomplete. Add Bionic sysconf selectors for page size and the existing
four-CPU virtual topology, getpagesize, getauxval (page size and deliberately
zero HWCAP masks), gettid, and perror (numeric guest errno). Implement the
libc syscall wrapper for AArch64 278 getrandom and 178 gettid only, returning
ENOSYS for other numbers, never dispatching raw host syscalls. The entropy
path reuses the existing OS CSPRNG with shifted arguments. ABI references:
https://android.googlesource.com/platform/bionic/+/refs/heads/main/libc/include/bits/sysconf.h
and Linux asm-generic unistd syscall numbers. No full auxv, dynamic loading,
SVC instruction or general syscall emulation is claimed. HWCAP masks are
conservative compatibility values, not a complete feature inventory.
Unknown selectors and syscall numbers are logged. Tests cover ABI widths,
errno, real randomness, nonforwarding of x86-64 syscall 318, both modes.

## Advanced SIMD TBL/TBX (pending CI)

Run 48598535433 passed 869 ARM64 checks and the mandatory NDK APK gate.
Conscrypt RAND_bytes advanced past its former syscall/once failures to
0x4e010282 (TBL v2.16b, {v20.16b}, v1.16b; independently decoded with
clang AArch64 assembler and llvm-objdump). Implement TBL and TBX for
both widths, all four table lengths, wrapping register lists, unsigned
indices and alias-safe destination updates. Q=0 clears upper 64 bits.
The exact opcode and all 96 combinations of width/extension/table length/
destination are tested in both execution modes (98 checks total).
No change to HWCAP advertisement or required CI gates. Remaining real
app blockers include mmap/madvise/munmap and pthread-specific data;
MuPDF still lacks libstdc++.so. Functional success is not yet established.

## Scoped ARM64 anonymous memory mapping imports (pending CI)

Run 48762919765 passed 1113 checks and the real NDK gate after EXT.
AntennaPod RAND_bytes now returns repeatedly in both modes, but unsupported
mmap/madvise/munmap and pthread-specific data remain, and DashPathEffect
nativeCreate is absent. This is not evidence of correct cryptography or
full application functionality. MuPDF remains blocked by libstdc++.so.

Add mmap/mmap64, munmap, mprotect and madvise for private anonymous
whole mappings using host platform memory primitives and an ARM64-only
registry. Limit 128 mappings and 256 MiB total. No arbitrary host or x86
ART VMA releases, executable mappings, MAP_FIXED, file backing, partial
unmap/protect or write-only protection. Only MADV_NORMAL is accepted;
security-sensitive advice (including WIPEONFORK) is not falsely reported
as successful. Guest addresses remain trusted in-process, and allocation
lifetime is process-wide until explicit release. This is deliberately a
subset of Linux mmap, not full VMA semantics. Regression tests cover zero
initialization, page rounding, permission transitions, preservation,
invalid requests, resource bounds and whole-range ownership in both modes.

## ARM64 pthread thread-specific data (pending CI)

Run 49031557972 passed 1155 checks and required NDK gate; real AntennaPod
no longer reports missing mmap/madvise/munmap imports, but still reports
missing TSD and dlopen, and DashPathEffect.nativeCreate. MuPDF still fails
on libstdc++.so. Add Bionic 32-bit pthread_key_create/delete/get/set with
128 generation-tagged process-wide keys and independent per-host-thread
values. A dedicated host FLS/pthread key invokes mapped guest destructors
on normal thread exit, clearing values first and repeating up to four
passes. Live destructor keys pin their executable image; deletion during
a running destructor returns EBUSY. No arbitrary host callback execution.
No guarantee for abnormal shutdown, fiber switching, cross-ABI key sharing,
or destructors requiring JNI context. Keys must be deleted explicitly;
guest memory is not sandboxed. Tests cover key width, invalid targets,
thread isolation, actual translated cleanup, generation reuse and unload
protection in both modes. CI and real APK verification remain required.

## Java DashPathEffect compatibility (pending CI)

Run 49142422984 passed 1185 ARM64 checks and the required NDK gate. A second
run at the same SHA failed in Windows build (49142418340); no deterministic
cause established. AntennaPod no longer reports missing pthread TSD imports;
it returns from RAND_bytes but still fails during CircularProgressBar
inflation because DashPathEffect.nativeCreate has no implementation.
Add Java PathEffect/DashPathEffect and lower dash geometry into existing
Canvas paths before recording or rasterization. Positive finite intervals,
normalized phase, contour resets, continuity across flattened line segments,
and a bounded work budget. Both bitmap and display-list routes receive
actual dashed geometry, not a native success stub. Tests cover geometry,
phase, copies, contour boundaries, malformed input and resource bounds.
This is not Skia pixel parity: joins, caps, closure seams, flattened curve
accuracy and other effects remain limited; rect CLEAR/SRC retains its
existing specialized route. No claim of complete AntennaPod functionality
until the real APK gate is inspected. MuPDF libstdc++.so still unresolved.

## Local Android ARM64 legacy C++ provider (pending CI)

Android's system libstdc++ is the small Bionic legacy runtime, not GNU
libstdc++ or libc++ (AOSP Android 14 libc/Android.bp). Do not treat the
missing DT_NEEDED as a platform success stub. Only when opening the APK's
libstdc++.so sibling fails before loading, the graph may load the local
operator-configured AFW_ARM64_LIBSTDCXX file through the ordinary ARM64
loader. It must be AArch64 ET_DYN with a file-backed exact DT_SONAME of
libstdc++.so; invalid siblings, dependencies, relocation/constructor
failures and other missing SONAMEs are not bypassed. Tests exercise actual
relocation, architecture/SONAME rejection, precedence and graph unload.

For a local Android SDK ARM64 system image, tools/extract_arm64_legacy.py
extracts the legacy library without redistributing it. Supply the expected
SHA-256 from a trusted source; the first invocation without a digest only
prints the candidate hash and does not write a library. Set the environment
variable in the host launcher process. No binary is bundled, no image is
automatically downloaded by CI, and CI's synthetic provider is not the
real Android binary. Real MuPDF loading/rendering still needs a verified
provider and subsequent APK evidence. This is opt-in; default behaviour
remains a hard dependency failure. The runtime is not a sandbox.
