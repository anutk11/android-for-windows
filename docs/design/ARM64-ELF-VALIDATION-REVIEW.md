# ARM64 ELF validation (reviewer 2)

Base: 5e0d261f5bb86b687f9ce442bff6bf43f66506fc (Stage 72e). Scope deliberately excludes graphics, SQLite, Java framework and the main author's active branch.

Changes: reject malformed ELF64 header/segment metadata, require a file-backed PT_DYNAMIC mapping and DT_NULL, validate relocation table sizes and entries, refuse unsupported RELA relocation kinds and invalid destinations, and roll back newly allocated import entries on failure before publishing a library slot. Synthetic fixtures cover both accepted and rejected inputs. No Android image binaries or gate weakening.

Limits: this is structural validation, not a guest-memory sandbox or a full ELF linker. Dynamic symbol bounds still use the existing heuristic; packed Android relocations, dependency resolution, external ABS64 addends, constructor failure propagation, and unload/execution races remain separate tasks. A stricter load failure can expose unsupported relocation kinds in formerly silently accepted libraries; add proper semantics rather than bypass validation. The fixture tests do not prove real APK compatibility.

Verification: existing arm64_emu_test is invoked in Windows and Linux CI; the new fixtures run in that same executable. CI and independent review of exact HEAD are required before merge. No claim of green CI until observed.
