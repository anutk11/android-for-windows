# ARM64 ELF validation (reviewer 2)

Base: 5e0d261f5bb86b687f9ce442bff6bf43f66506fc (Stage 72e). Scope deliberately excludes graphics, SQLite, Java framework and the main author's active branch.

Changes: reject malformed ELF64 header/segment metadata, require a file-backed PT_DYNAMIC mapping and DT_NULL, validate relocation table sizes and entries, refuse unsupported RELA relocation kinds and invalid destinations, and roll back newly allocated import entries on failure before publishing a library slot. Synthetic fixtures cover both accepted and rejected inputs. No Android image binaries or gate weakening.

Limits: this is structural validation, not a guest-memory sandbox or a full ELF linker. Hashless dynamic symbol bounds still use the existing heuristic; dependency resolution, external ABS64 addends, constructor failure propagation, and unload/execution races remain separate tasks. A stricter load failure can expose unsupported relocation kinds in formerly silently accepted libraries; add proper semantics rather than bypass validation. The fixture tests do not prove real APK compatibility.

Verification: existing arm64_emu_test is invoked in Windows and Linux CI; the new fixtures run in that same executable. CI and independent review of exact HEAD are required before merge. No claim of green CI until observed.

## Follow-up: hash-bounded symbols

At parent 5d0fc5eb, Windows and Linux ASan each passed 60/60 ARM64 checks (run 48177597230, all four required jobs green). This follow-up derives the symbol count from DT_HASH or DT_GNU_HASH when supplied, validates table lengths and indices, requires consistent symbol/string metadata, and tests fabricated padding symbols plus malformed hashes. The GNU count follows the final bucket chain with a bounded walk. This is not full hash-table integrity validation or verification of PT_LOAD permissions. Hashless fallback remains intentionally bounded but heuristic. Existing tests remain intact; new CI is required for this commit.

## Follow-up: Android packed RELA (APS2)

Support DT_ANDROID_RELA/DT_ANDROID_RELASZ with bounded signed LEB128 decoding, checked offset and addend deltas, group size/flag validation, a stable stream copy and existing RELA application/rollback. Reference format: https://android.googlesource.com/platform/bionic/+/master/linker/linker_reloc_iterators.h (blob c6a8cf620ab2f7d3ea1c7e921f12e06743265fa2). The test fixtures exercise actual relocated values, grouping and reset semantics as well as malformed input. The count is conservatively bounded to the image's number of 8-byte slots. This does not add new relocation types, Android packed REL (32-bit), dependency resolution, or full segment permission checks. CI for this commit has not yet been observed.

## Follow-up: cross-library relocation lifetime

A resolved cross-library relocation now preserves its signed addend, and the consumer records the provider slot in a 32-bit dependency mask. Unload refuses while a live consumer contains direct references. Unresolved synthetic host-call imports reject nonzero addends and names that would previously have been truncated. Fixtures verify positive and negative addends, two independent consumers, and unload ordering. This is not a DT_NEEDED resolver, a dependency-cycle collector, or a solution to the existing exec/unload entry race; it only protects references resolved by the current loader. Linux ASan at 0bc1f4fb reported 74/74 (run 48179988850), Windows was still running at the time of this change; new HEAD CI remains required.

## Follow-up: FORTIFY and failed guest dispatch

The ARM64 import bridge now checks declared Bionic FORTIFY object bounds for checked memory operations and checked strlen/strcpy/strcat, and returns an execution error on violations rather than silently writing or returning success. Guest abort/stack-check failure and invalid import/JNI sentinel dispatch also return errors. Tests obtain import addresses through real synthetic ELF relocation and verify both successful exact-bound operations and unchanged output on rejection. This checks the caller-supplied object contract only; it is NOT arbitrary guest-pointer validation, OS process isolation, a complete Bionic FORTIFY implementation, or a fix for unknown named imports which still have legacy behavior. Linux ASan at 4c648fa6 reported 87/87 (run 48180632234). Latest HEAD CI remains required.

## Follow-up: fused floating-point rounding

Scalar FMADD/FMSUB/FNMADD/FNMSUB and vector FMLA/FMLS use a single-rounded fma/fmaf rather than separate multiplication and addition. The translated Q=1 vector path calls a native SysV C helper, preserving the block counter and loop budget, stack alignment and cached integer state. This keeps the existing zero-interpreter-fallback assertion intact without requiring AVX/FMA3 on all hosts. Sixteen exact cancellation assertions run with JIT on and off; the expected nonzero residual is derived mathematically, not by comparing two implementations sharing the same error. Full ARM FPCR/FPSR, NaN payloads, exception semantics and hardware differential testing are not claimed. Native helper throughput is unmeasured; a feature-detected hardware FMA fast path is a future optimization. Parent CI 48181258785 (8f2c38ec) passed all four required jobs; later HEAD requires its own validation.

## Follow-up: exclusive load/store semantics

LDXR/LDAXR record a local address, access width and observed value. STXR/STLXR consume that reservation, use host atomic compare-and-exchange, and return failure when the reservation is absent, cleared, mismatched or the observed value changed. CLREX is handled in the interpreter (the JIT stops before it); LDAR/STLR remain ordered non-exclusive operations. Misaligned single-register exclusives return execution errors. Twenty-four assertions cover both modes, including repeated stores, address/width mismatch, value change, ordered loads/stores and explicit clear. Instruction words cross-assembled and disassembled using local clang/llvm-objdump. This is a CAS-based approximation: same-value writes, ABA, reservation granules, cross-core monitor invalidation, and full ARM memory ordering remain unimplemented; no claim of complete LL/SC emulation or guest-pointer safety. Latest CI required.

## Follow-up: JIT source identity

Measured at 50698c9a: Windows and Linux ASan each report 169/169 (run 48183773553, all four required jobs green); Windows G3 ART gate passes, real APK probe still 10/15 strict functional. New change stores the exact translated instruction bytes in the existing bounded 2 MiB RX slab. Cache lookups and each chained successor compare source bytes before executing; stale entries are discarded before recompilation. Eight regression checks exercise same-address mutation, unchanged-cache reuse, later instruction mutation and a changed chained successor. Source copies consume part of the existing slab rather than growing it. This handles synchronized modifications between block executions, not concurrent self-modifying code, arbitrary invalid guest pointers, or full ARM instruction-cache maintenance semantics. Cache comparison cost and reduced effective code capacity are not benchmarked; latest CI required.

## Follow-up: raw AAPCS64 call frames

At cd73c1a3 all four CI jobs passed (48189759195), Linux ASan reported 177/177. New afw_arm64_exec_raw transports eight integer registers, eight full 128-bit vector registers and a bounded caller-packed stack argument area. The optional raw JNI callback sees exact register bits and an engine-stack bounded view and returns integer/vector result registers or an explicit error; existing afw_arm64_exec retains its ABI. Sixteen checks in both modes cover bit-preserving transport, stack order, raw callback input/output and failure/argument validation. This is a C-level foundation only: no JNI descriptor classification, Java launcher wiring, RegisterNatives, JavaVM, object validation or arbitrary pointer safety yet. The caller must pack AAPCS64 arguments; callback stack capacity is not a count of arguments. CI for new HEAD is required.

## Follow-up: descriptor-driven ordinary JNI argument packing

At 44391773 all four CI jobs passed (48191425440), Linux ASan 193/193. New afw_arm64_pack_jni_args parses JVM method descriptors and classifies raw scalar/reference argument bits into the AAPCS64 integer and FP register banks, reserving X0/X1 for JNIEnv and receiver/class. Overflow arguments use ordered eight-byte stack slots; F/D retain IEEE bits. Malformed descriptors, inconsistent counts, excessive JVM slots/array dimensions and insufficient storage fail without modifying caller outputs. Tests cover primitive/reference/array kinds, independent bank exhaustion and real guest stack reads in both modes. Ordinary JNI only, not CriticalNative, varargs, reference validation or Java launcher integration. New HEAD CI required.
