#!/usr/bin/env python3
"""
Validate Stage 2 pinned app compatibility catalogs (apps.toml, native-apps.toml)
and Stage 1 baseline (compat-baseline.json) for schema integrity, zero floating
`latest` URLs, SHA-256 pinning, full 13-category coverage, and baseline alignment.
"""
from __future__ import annotations

import json
import os
import re
import sys
import tomllib
from collections import Counter

REQUIRED_CATEGORIES = {
    "Java",
    "Kotlin",
    "AndroidX",
    "Jetpack Compose",
    "SQLite",
    "WebView",
    "Media",
    "PDF",
    "OpenGL",
    "ARM64",
    "x86_64",
    "Filesystem",
    "Network",
}
VALID_TIERS = {"fast_gate", "baseline_watch", "wide_sweep"}
SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
MIN_TOTAL_APPS = 100


def validate(base_dir: str = "tests/app-sweep") -> int:
    errors: list[str] = []
    apps_path = os.path.join(base_dir, "apps.toml")
    native_path = os.path.join(base_dir, "native-apps.toml")
    baseline_path = os.path.join(base_dir, "compat-baseline.json")

    with open(apps_path, "rb") as f:
        pure_doc = tomllib.load(f)
    with open(native_path, "rb") as f:
        native_doc = tomllib.load(f)
    with open(baseline_path, "r", encoding="utf-8") as f:
        baseline = json.load(f)

    pure_apps = pure_doc.get("app", [])
    native_apps = native_doc.get("app", [])
    all_apps = [(a, False) for a in pure_apps] + [(a, True) for a in native_apps]

    if len(all_apps) < MIN_TOTAL_APPS:
        errors.append(f"Catalog has {len(all_apps)} apps, expected >= {MIN_TOTAL_APPS}")

    seen_ids: dict[str, dict] = {}
    seen_pkgs: set[str] = set()
    cat_counts: Counter[str] = Counter()
    tier_counts: Counter[str] = Counter()

    for app, expect_native in all_apps:
        aid = app.get("id", "<missing>")
        for field in (
            "id",
            "package",
            "name",
            "version",
            "version_code",
            "sha256",
            "apk_size",
            "file",
            "download_url",
            "source_url",
            "license",
            "min_sdk",
            "target_sdk",
            "native_abis",
            "categories",
            "tier",
            "known_limits",
            "test_scenarios",
        ):
            if field not in app:
                errors.append(f"{aid}: missing required field {field!r}")

        if aid in seen_ids:
            errors.append(f"Duplicate app id: {aid}")
        seen_ids[aid] = app

        pkg = app.get("package", "")
        if pkg in seen_pkgs:
            errors.append(f"Duplicate package: {pkg}")
        seen_pkgs.add(pkg)

        sha = str(app.get("sha256", ""))
        if not SHA256_RE.match(sha):
            errors.append(f"{aid}: invalid sha256 {sha!r}")

        if int(app.get("apk_size", 0)) <= 0:
            errors.append(f"{aid}: apk_size must be > 0")
        if int(app.get("version_code", 0)) <= 0:
            errors.append(f"{aid}: version_code must be > 0")

        url = str(app.get("download_url", ""))
        if url.startswith("fdroid:") or "latest" in url.lower() or not url.startswith("https://"):
            errors.append(f"{aid}: download_url must be a pinned https:// URL (got {url!r})")

        abis = app.get("native_abis", [])
        if expect_native and len(abis) == 0:
            errors.append(f"{aid}: listed in native-apps.toml but native_abis is empty")
        if not expect_native and len(abis) > 0:
            errors.append(f"{aid}: listed in apps.toml but has native_abis={abis}")

        tier = app.get("tier")
        if tier not in VALID_TIERS:
            errors.append(f"{aid}: invalid tier {tier!r}")
        else:
            tier_counts[tier] += 1

        cats = app.get("categories", [])
        if not cats:
            errors.append(f"{aid}: categories must be non-empty")
        for c in cats:
            if c not in REQUIRED_CATEGORIES:
                errors.append(f"{aid}: unknown category {c!r}")
            cat_counts[c] += 1

        if not app.get("test_scenarios"):
            errors.append(f"{aid}: must define at least one test_scenario")

    missing_cats = REQUIRED_CATEGORIES - set(cat_counts.keys())
    if missing_cats:
        errors.append(f"Missing required categories: {sorted(missing_cats)}")

    # Verify baseline alignment & immutability metadata
    pol = baseline.get("policy", {})
    if not pol.get("auto_update_forbidden"):
        errors.append("compat-baseline.json must set policy.auto_update_forbidden = true")
    if not pol.get("regression_blocks_ci"):
        errors.append("compat-baseline.json must set policy.regression_blocks_ci = true")

    base_apps = baseline.get("apps", {})
    if not base_apps:
        errors.append("compat-baseline.json has no apps")

    for bid, bentry in base_apps.items():
        if bid not in seen_ids:
            errors.append(f"Baseline app {bid!r} missing from catalog")
            continue
        cat_entry = seen_ids[bid]
        if cat_entry["package"] != bentry["package"]:
            errors.append(f"{bid}: package mismatch between catalog and baseline")
        if cat_entry["version_code"] != bentry["version_code"]:
            errors.append(f"{bid}: version_code mismatch between catalog and baseline")
        if cat_entry["sha256"] != bentry["sha256"]:
            errors.append(f"{bid}: sha256 mismatch between catalog and baseline")

    # Every fast_gate app MUST be covered in compat-baseline.json
    for aid, app in seen_ids.items():
        if app.get("tier") == "fast_gate" and aid not in base_apps:
            errors.append(f"fast_gate app {aid!r} is missing from compat-baseline.json")

    if errors:
        print(f"CATALOG VALIDATION FAILED ({len(errors)} error(s)):", file=sys.stderr)
        for e in errors[:30]:
            print(f"  - {e}", file=sys.stderr)
        return 1

    print(
        f"CATALOG VALIDATION PASSED: total={len(all_apps)} "
        f"(pure={len(pure_apps)}, native={len(native_apps)}), "
        f"tiers={dict(tier_counts)}, baseline_apps={len(base_apps)}"
    )
    print("Categories:", dict(sorted(cat_counts.items())))
    return 0


if __name__ == "__main__":
    sys.exit(validate())
