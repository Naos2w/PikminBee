#!/usr/bin/env python3
"""Read a verified AGP UAT metadata file and return its safe semantic version.

The APK itself stays byte-for-byte unchanged; release workflow renames a copy
*after* package identity and stable signer verification.
"""

import argparse
import json
import re
from pathlib import Path

from bump_version import Version, versions


def verified_uat_version(metadata: dict) -> str:
    if not isinstance(metadata, dict) or metadata.get("applicationId") != "com.naos.pikminbee.uat":
        raise ValueError("Refusing versioned UAT name for unexpected applicationId")
    elements = metadata.get("elements")
    if not isinstance(elements, list) or len(elements) != 1:
        raise ValueError("Expected exactly one Android APK output")
    if not isinstance(elements[0], dict):
        raise ValueError("Expected Android APK output metadata")
    raw = elements[0].get("versionName")
    if not isinstance(raw, str):
        raise ValueError("Missing Android versionName")
    version = Version.parse(raw)
    return str(version)


def parse_install_floor(text: str) -> int:
    """Validate the shared last-distributed install-code floor."""
    raw = text.strip()
    if not re.fullmatch(r"[1-9][0-9]{0,9}", raw) or int(raw) >= 2100000000:
        raise ValueError("Invalid UAT installation versionCode floor")
    return int(raw)


def install_floor() -> int:
    return parse_install_floor(Path(__file__).with_name("uat_install_floor.txt").read_text(encoding="utf-8"))


def verify_install_metadata(metadata: dict, properties: str, run_number: str) -> str:
    """Check the CI output before signing evidence and artifact upload."""
    actual = verified_uat_version(metadata)
    _, expected = versions(properties)
    if actual != str(expected):
        raise ValueError("Unexpected UAT versionName")
    if not isinstance(run_number, str) or not re.fullmatch(r"[1-9][0-9]*", run_number):
        raise ValueError("Expected a positive GitHub Actions run number")
    code = metadata["elements"][0].get("versionCode")
    floor = install_floor()
    if type(code) is not int or not floor < code <= 2100000000:
        raise ValueError(f"UAT versionCode must exceed shipped {floor} and fit Android limits")
    if code != 1000 + int(run_number):
        raise ValueError("UAT versionCode does not match the Actions run number")
    return actual


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("metadata", type=Path)
    parser.add_argument("--verify-properties", type=Path)
    parser.add_argument("--run-number")
    args = parser.parse_args()
    if (args.verify_properties is None) != (args.run_number is None):
        parser.error("--verify-properties and --run-number must be supplied together")
    data = json.loads(args.metadata.read_text(encoding="utf-8"))
    if args.verify_properties is not None:
        version = verify_install_metadata(data, args.verify_properties.read_text(encoding="utf-8"), args.run_number)
        print(f"Validated UAT metadata: {data['applicationId']} {version} {data['elements'][0]['versionCode']}")
    else:
        print(verified_uat_version(data))


if __name__ == "__main__":
    main()
