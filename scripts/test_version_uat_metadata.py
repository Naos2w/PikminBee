"""Synthetic release metadata regression; no APK build or signing required."""
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from uat_release_filename import verify_install_metadata, verified_uat_version, install_floor, parse_install_floor

PROPS = "pikminbeeUatVersion=0.35.1\npikminbeeDevVersion=0.35.2\n"


FLOOR = install_floor()
NEXT_CODE = FLOOR + 1
NEXT_RUN = str(NEXT_CODE - 1000)


def metadata(code=NEXT_CODE):
    return {"applicationId": "com.naos.pikminbee.uat", "elements": [{"versionName": "0.35.1", "versionCode": code}]}


class InstallMetadataTests(unittest.TestCase):
    def test_first_new_code(self):
        self.assertEqual(verify_install_metadata(metadata(), PROPS, NEXT_RUN), "0.35.1")

    def test_stale_codes(self):
        for code in (1051, 1321, 1333, 1364, 1370, FLOOR - 1, FLOOR):
            with self.subTest(code=code), self.assertRaises(ValueError):
                verify_install_metadata(metadata(code), PROPS, str(code - 1000))

    def test_floor_validation(self):
        self.assertGreaterEqual(FLOOR, 1370)
        self.assertEqual(parse_install_floor("1370\n"), 1370)
        for value in ("", "0", "01370", "-1", "1370.0", "１３７０", "2100000000", "99999999999", "13 70"):
            with self.subTest(value=value), self.assertRaises(ValueError):
                parse_install_floor(value)

    def test_upper_bound(self):
        self.assertEqual(verify_install_metadata(metadata(2100000000), PROPS, "2099999000"), "0.35.1")
        with self.assertRaises(ValueError):
            verify_install_metadata(metadata(2100000001), PROPS, "2099999001")

    def test_wrong_type(self):
        for code in (str(NEXT_CODE), float(NEXT_CODE), True, None):
            with self.subTest(code=code), self.assertRaises(ValueError):
                verify_install_metadata(metadata(code), PROPS, NEXT_RUN)

    def test_run_number_mismatch(self):
        with self.assertRaises(ValueError):
            verify_install_metadata(metadata(), PROPS, str(int(NEXT_RUN) + 1))

    def test_invalid_run_number(self):
        for number in ("0", "0334", " 334", "334.0", "-334", "", "３３４"):
            with self.subTest(number=number), self.assertRaises(ValueError):
                verify_install_metadata(metadata(), PROPS, number)

    def test_wrong_application_id(self):
        data = metadata()
        data["applicationId"] = "com.naos.pikminbee"
        with self.assertRaises(ValueError):
            verify_install_metadata(data, PROPS, NEXT_RUN)

    def test_wrong_version(self):
        data = metadata()
        data["elements"][0]["versionName"] = "0.34.1"
        with self.assertRaises(ValueError):
            verify_install_metadata(data, PROPS, NEXT_RUN)

    def test_invalid_output_count_or_shape(self):
        for elements in ([], [None], {}, metadata()["elements"] * 2):
            data = metadata()
            data["elements"] = elements
            with self.subTest(elements=elements), self.assertRaises(ValueError):
                verify_install_metadata(data, PROPS, NEXT_RUN)

    def test_invalid_properties(self):
        for props in ("", PROPS + PROPS, PROPS.replace("0.35.2", "0.35.1")):
            with self.subTest(props=props), self.assertRaises(ValueError):
                verify_install_metadata(metadata(), props, NEXT_RUN)

    def test_filename_mode_retains_existing_contract(self):
        self.assertEqual(verified_uat_version(metadata(1296)), "0.35.1")

    def test_cli_modes(self):
        script = Path(__file__).with_name("uat_release_filename.py")
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "output-metadata.json"
            props = Path(folder) / "gradle.properties"
            path.write_text(json.dumps(metadata()), encoding="utf-8")
            props.write_text(PROPS, encoding="utf-8")
            command = [sys.executable, str(script), str(path)]
            name = subprocess.run(command, capture_output=True, text=True, check=True)
            self.assertEqual(name.stdout.strip(), "0.35.1")
            verified = subprocess.run(command + ["--verify-properties", str(props), "--run-number", NEXT_RUN], capture_output=True, text=True, check=True)
            self.assertIn(str(NEXT_CODE), verified.stdout)
            bad = subprocess.run(command + ["--verify-properties", str(props), "--run-number", str(int(NEXT_RUN) + 1)], capture_output=True, text=True)
            self.assertNotEqual(bad.returncode, 0)
            partial = subprocess.run(command + ["--run-number", NEXT_RUN], capture_output=True, text=True)
            self.assertNotEqual(partial.returncode, 0)


if __name__ == "__main__":
    unittest.main()
