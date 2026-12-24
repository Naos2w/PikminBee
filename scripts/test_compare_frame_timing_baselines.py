import contextlib
import io
import json
from pathlib import Path
import tempfile
import unittest

from compare_frame_timing_baselines import compare, main
from test_frame_timing_baseline import capture, PKG

BASE = capture(["0,1000000,11000000,11000000,", "0,20000000,40000000,30000000,", "1,0,0,0,"])
OPT = capture(["0,1000000,6000000,11000000,", "0,20000000,30000000,30000000,"])
META = dict(package=PKG, source_sha="A"*40, baseline_apk_sha256="B"*64,
            optimized_apk_sha256="C"*64, abi="arm64-v8a",
            environment="synthetic", scenario="scroll")


class FrameComparisonTests(unittest.TestCase):
    def test_descriptive_deltas_and_deadline_proxy(self):
        r = compare(BASE, OPT, **META)
        self.assertEqual(r["comparison"]["median_ms"], dict(baseline=15, optimized=7.5, delta_ms=-7.5, delta_percent=-50))
        self.assertEqual(r["comparison"]["p95_ms"]["delta_ms"], -10)
        self.assertEqual(r["completion_after_deadline_proxy"]["delta_percentage_points"], -50)
        self.assertEqual(r["baseline_excluded_flagged_frames"], 1)
        self.assertEqual(r["baseline_frames"], 2)
        for flag in ("device_conditions_verified", "apk_provenance_verified",
                     "map_surface_rendering_verified", "acceptance_verified"):
            self.assertIs(r[flag], False)
        self.assertEqual(r["source_sha"], "a"*40)
        self.assertEqual(r["baseline_source_sha"], "a"*40)
        self.assertEqual(r["optimized_source_sha"], "a"*40)

    def test_distinct_source_shas_are_preserved(self):
        meta = dict(META)
        del meta["source_sha"]
        r = compare(BASE, OPT, baseline_source_sha="D"*40,
                    optimized_source_sha="E"*40, **meta)
        self.assertIsNone(r["source_sha"])
        self.assertEqual(r["baseline_source_sha"], "d"*40)
        self.assertEqual(r["optimized_source_sha"], "e"*40)
        self.assertFalse(r["apk_provenance_verified"])

    def test_source_sha_pairs_fail_closed(self):
        meta = dict(META)
        del meta["source_sha"]
        for values in ({}, {"baseline_source_sha": "D"*40},
                       {"optimized_source_sha": "E"*40},
                       {"baseline_source_sha": "D"*40, "optimized_source_sha": "?"},
                       {"source_sha": "A"*40, "baseline_source_sha": "D"*40,
                        "optimized_source_sha": "E"*40}):
            with self.subTest(values=values), self.assertRaises(ValueError):
                compare(BASE, OPT, **meta, **values)

    def test_cli_distinct_source_shas(self):
        with tempfile.TemporaryDirectory() as tmp:
            b, a = Path(tmp)/"before.txt", Path(tmp)/"after.txt"
            b.write_text(BASE, encoding="utf-8")
            a.write_text(OPT, encoding="utf-8")
            meta = dict(META)
            del meta["source_sha"]
            meta.update(baseline_source_sha="D"*40, optimized_source_sha="E"*40)
            flags = [item for k, v in meta.items() for item in ("--"+k.replace("_", "-"), v)]
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                self.assertEqual(main([str(b), str(a), *flags]), 0)
            result = json.loads(out.getvalue())
            self.assertEqual(result["baseline_source_sha"], "d"*40)
            self.assertEqual(result["optimized_source_sha"], "e"*40)
            self.assertIsNone(result["source_sha"])

    def test_legacy_without_deadlines(self):
        header = "Flags,IntendedVsync,FrameCompleted,"
        r = compare(capture(["0,1,10000001,"], header), capture(["0,2,5000002,"], header), **META)
        self.assertIsNone(r["completion_after_deadline_proxy"])

    def test_incompatible_deadline_coverage(self):
        with self.assertRaisesRegex(ValueError, "deadline coverage"):
            compare(BASE, capture(["0,1,2,"], "Flags,IntendedVsync,FrameCompleted,"), **META)

    def test_identical_captures_or_apk_hash_rejected(self):
        with self.assertRaisesRegex(ValueError, "identical capture"):
            compare(BASE, BASE, **META)
        with self.assertRaisesRegex(ValueError, "identical APK"):
            compare(BASE, OPT, **(META | {"optimized_apk_sha256": "b"*64}))

    def test_bad_metadata_rejected(self):
        for key in ("package", "source_sha", "baseline_apk_sha256", "optimized_apk_sha256",
                    "abi", "environment", "scenario"):
            with self.subTest(key=key), self.assertRaises(ValueError):
                compare(BASE, OPT, **(META | {key: "?"}))

    def test_wrong_process_and_malformed_capture_rejected(self):
        with self.assertRaisesRegex(ValueError, "process"):
            compare(BASE, capture(["0,1,2,3,"], package="other.app"), **META)
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            compare(BASE, capture(["0,1,2,3,", "0,1,3,4,"]), **META)

    def test_explicit_multiwindow_selection(self):
        raw = capture(["0,1,2,3,"], sections=2)
        with self.assertRaisesRegex(ValueError, "Multiple windows"):
            compare(raw, OPT, **META)
        r = compare(raw, OPT, baseline_section=1, **META)
        self.assertEqual(r["baseline_section_index"], 1)

    def test_cli_success_privacy_and_same_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            b, a = Path(tmp)/"private-before.txt", Path(tmp)/"private-after.txt"
            b.write_text(BASE, encoding="utf-8")
            a.write_text(OPT, encoding="utf-8")
            flags = [item for k, v in META.items() for item in ("--"+k.replace("_", "-"), v)]
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                self.assertEqual(main([str(b), str(a), *flags]), 0)
            self.assertEqual(json.loads(out.getvalue())["environment"], "synthetic")
            for private in (str(b), str(a), "pid 123", "IntendedVsync,FrameCompleted"):
                self.assertNotIn(private, out.getvalue())
            err = io.StringIO()
            with contextlib.redirect_stderr(err):
                self.assertEqual(main([str(b), str(b), *flags]), 1)
            self.assertIn("same capture file", err.getvalue())
            self.assertNotIn(str(b), err.getvalue())


if __name__ == "__main__":
    unittest.main()
