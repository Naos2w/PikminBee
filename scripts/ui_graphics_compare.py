#!/usr/bin/env python3
"""Compare generic Android UI graphics samples, without touching the device.

Input: JSON object with "A" and "B" arrays. Each sample is an object with
"meminfo" and "gfxinfo" strings from the same process and UI state.
Only aggregate counters are emitted; raw dumps are never printed.
Use matching idle delays, device, app variant, scenario and sample counts.
Skia render-target cache and graphics PSS are different counters, not additive.
"""
import argparse
import json
import re
import statistics
from pathlib import Path


MEM_FIELDS = {
    "graphics_pss_kib": "Graphics:",
    "total_pss_kib": "TOTAL PSS:",
    "egl_mtrack_kib": "EGL mtrack",
    "gl_mtrack_kib": "GL mtrack",
}


def parse_sample(sample):
    result = {}
    for key, label in MEM_FIELDS.items():
        pattern = rf"^\s*{re.escape(label)}\s+(\d+)\b"
        matches = re.findall(pattern, sample["meminfo"], re.MULTILINE)
        # Missing vendor-specific counters are unknown, never zero.
        if len(matches) > 1:
            raise ValueError(f"Ambiguous {label} counter")
        result[key] = int(matches[0]) if matches else None
    for key in ("graphics_pss_kib", "total_pss_kib"):
        if result[key] is None:
            raise ValueError(f"Missing {key}")
    targets = re.findall(
        r"^\s*GrVkTextureRenderTarget:\s+(\d+(?:\.\d+)?)\s+MB\s+\(\d+ entries\)",
        sample["gfxinfo"], re.MULTILINE,
    )
    if len(targets) > 1:
        raise ValueError("Ambiguous Skia render-target counter")
    result["skia_render_target_reported_mb"] = float(targets[0]) if targets else None
    return result


def compare(data):
    a, b = (data[k] for k in ("A", "B"))
    if len(a) != len(b) or len(a) < 3:
        raise ValueError("Require at least three matched samples per group")
    series = [[parse_sample(sample) for sample in group] for group in (a, b)]
    output = {
        "samples_per_group": len(a), "metrics": {},
        "capture_provenance_verified": False, "acceptance_verified": False,
    }
    for key in series[0][0]:
        values = [[sample[key] for sample in group] for group in series]
        if any(v is None for group in values for v in group):
            output["metrics"][key] = {"status": "incomplete"}
            continue
        x, y = (statistics.median(group) for group in values)
        output["metrics"][key] = {
            "A_median": x, "B_median": y, "delta_B_minus_A": round(y-x, 4),
            "delta_percent": round((y-x)/x*100, 2) if x else None,
            "A_range": [min(values[0]), max(values[0])],
            "B_range": [min(values[1]), max(values[1])],
        }
    return output


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    args = parser.parse_args()
    try:
        output = compare(json.loads(args.input.read_text(encoding="utf-8")))
    except (ValueError, KeyError, TypeError, OSError) as exc:
        parser.error(str(exc))
    print(json.dumps(output, indent=2))


if __name__ == "__main__":
    main()
