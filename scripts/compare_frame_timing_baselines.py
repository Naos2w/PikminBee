#!/usr/bin/env python3
"""Compare two independently collected HWUI windows offline (#160)."""
import argparse
import json
from pathlib import Path
import re
import sys

from frame_timing_baseline import summarise


def read_capture(path):
    if not path.is_file():
        raise ValueError("expected a regular capture file")
    return path.read_text(encoding="utf-8-sig")


def compare(before, after, *, package, baseline_apk_sha256,
            optimized_apk_sha256, abi, environment, scenario,
            source_sha=None, baseline_source_sha=None, optimized_source_sha=None,
            baseline_section=None, optimized_section=None):
    if not re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+", package):
        raise ValueError("invalid package")
    if source_sha is not None:
        if baseline_source_sha is not None or optimized_source_sha is not None:
            raise ValueError("use a shared source SHA or two variant SHAs, not both")
        baseline_source_sha = optimized_source_sha = source_sha
    for sha in (baseline_source_sha, optimized_source_sha):
        if not isinstance(sha, str) or not re.fullmatch(r"[0-9a-fA-F]{40}", sha):
            raise ValueError("both variant source SHAs must be valid full source SHAs")
    baseline_source_sha = baseline_source_sha.lower()
    optimized_source_sha = optimized_source_sha.lower()
    for digest in (baseline_apk_sha256, optimized_apk_sha256):
        if not re.fullmatch(r"[0-9a-fA-F]{64}", digest):
            raise ValueError("invalid APK SHA-256")
    if baseline_apk_sha256.lower() == optimized_apk_sha256.lower():
        raise ValueError("identical APK hashes")
    if abi not in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64"):
        raise ValueError("invalid ABI")
    if environment not in ("device", "emulator", "synthetic"):
        raise ValueError("invalid environment")
    if scenario not in ("scroll", "zoom", "ui"):
        raise ValueError("invalid scenario")
    if before == after:
        raise ValueError("identical capture content")
    first = summarise(before, package, baseline_section)
    second = summarise(after, package, optimized_section)
    if bool(first["deadline_samples"]) != bool(second["deadline_samples"]):
        raise ValueError("incompatible deadline coverage")
    comparisons = {}
    for key in ("median_ms", "p95_ms", "min_ms", "max_ms"):
        b, a = first[key], second[key]
        comparisons[key] = {
            "baseline": b, "optimized": a, "delta_ms": a - b,
            "delta_percent": round(100 * (a - b) / b, 3),
        }
    deadline = None
    if first["deadline_samples"]:
        b, a = (report["completion_after_deadline_pct"] for report in (first, second))
        deadline = {
            "baseline_count": first["completion_after_deadline_count"],
            "optimized_count": second["completion_after_deadline_count"],
            "baseline_pct": b, "optimized_pct": a,
            "delta_percentage_points": a - b,
        }
    return {
        "metric": first["metric"], "package": package,
        "source_sha": baseline_source_sha if baseline_source_sha == optimized_source_sha else None,
        "baseline_source_sha": baseline_source_sha,
        "optimized_source_sha": optimized_source_sha,
        "abi": abi, "environment": environment,
        "scenario": scenario, "baseline_apk_sha256": baseline_apk_sha256.lower(),
        "optimized_apk_sha256": optimized_apk_sha256.lower(),
        "baseline_frames": first["frames"], "optimized_frames": second["frames"],
        "baseline_excluded_flagged_frames": first["excluded_flagged_frames"],
        "optimized_excluded_flagged_frames": second["excluded_flagged_frames"],
        "baseline_section_index": first["section_index"],
        "optimized_section_index": second["section_index"],
        "comparison": comparisons, "completion_after_deadline_proxy": deadline,
        "interpretation": "descriptive_only",
        "device_conditions_verified": False, "apk_provenance_verified": False,
        "map_surface_rendering_verified": False, "acceptance_verified": False,
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("baseline", type=Path)
    parser.add_argument("optimized", type=Path)
    parser.add_argument("--package", required=True)
    parser.add_argument("--source-sha", help="shared SHA for builds from identical source")
    parser.add_argument("--baseline-source-sha", help="full baseline source SHA")
    parser.add_argument("--optimized-source-sha", help="full optimized source SHA")
    parser.add_argument("--baseline-apk-sha256", required=True)
    parser.add_argument("--optimized-apk-sha256", required=True)
    parser.add_argument("--abi", required=True, choices=["arm64-v8a", "armeabi-v7a", "x86", "x86_64"])
    parser.add_argument("--environment", required=True, choices=["device", "emulator", "synthetic"])
    parser.add_argument("--scenario", required=True, choices=["scroll", "zoom", "ui"])
    parser.add_argument("--baseline-section", type=int)
    parser.add_argument("--optimized-section", type=int)
    args = parser.parse_args(argv)
    kwargs = vars(args).copy()
    baseline = kwargs.pop("baseline")
    optimized = kwargs.pop("optimized")
    try:
        if not baseline.is_file() or not optimized.is_file():
            raise ValueError("expected two regular capture files")
        if baseline.samefile(optimized):
            raise ValueError("same capture file")
        result = compare(read_capture(baseline), read_capture(optimized), **kwargs)
    except (OSError, UnicodeError):
        print("Cannot read capture files", file=sys.stderr)
        return 1
    except ValueError as exc:
        print(f"Cannot compare captures: {exc}", file=sys.stderr)
        return 1
    print(json.dumps(result, indent=2, allow_nan=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
