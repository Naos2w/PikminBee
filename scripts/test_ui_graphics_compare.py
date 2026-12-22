import unittest

from ui_graphics_compare import compare, parse_sample


def sample(graphics=192261, total=392060, skia="67.74", egl=91909):
    egl_line = f" EGL mtrack {egl} 0 0\n" if egl is not None else ""
    return {
        "meminfo": (
            egl_line + " GL mtrack 100352 0 0\n"
            f" Graphics: {graphics} 0\n TOTAL PSS: {total} TOTAL RSS: 0\n"
        ),
        "gfxinfo": (
            f" GrVkTextureRenderTarget: {skia} MB (9 entries)\n"
            " GrVkTextureRenderTarget: 14192640 {1280x2772} 2\n"
        ) if skia is not None else "",
    }


class GraphicsCompareTest(unittest.TestCase):
    def test_reproduces_recorded_ui_counter_medians(self):
        a = [sample(184787, 383122, "40.67", 84839),
             sample(), sample(192329, 392360)]
        b = [sample(216656, 417981, "135.42", 115476),
             sample(216792, 418677, "135.42", 115476),
             sample(216792, 418527, "135.42", 115476)]
        report = compare({"A": a, "B": b})
        self.assertFalse(report["acceptance_verified"])
        self.assertFalse(report["capture_provenance_verified"])
        metrics = report["metrics"]
        self.assertEqual(24531, metrics["graphics_pss_kib"]["delta_B_minus_A"])
        self.assertEqual(26467, metrics["total_pss_kib"]["delta_B_minus_A"])
        self.assertEqual(67.68, metrics["skia_render_target_reported_mb"]["delta_B_minus_A"])

    def test_vendor_fields_optional_and_separate(self):
        result = parse_sample(sample(egl=None, skia=None))
        self.assertIsNone(result["egl_mtrack_kib"])
        self.assertIsNone(result["skia_render_target_reported_mb"])
        self.assertEqual(100352, result["gl_mtrack_kib"])
        metrics = compare({"A": [sample()] * 3,
                           "B": [sample(egl=None)] * 3})["metrics"]
        self.assertEqual({"status": "incomplete"}, metrics["egl_mtrack_kib"])

    def test_missing_required_counter_rejected(self):
        with self.assertRaises(ValueError):
            parse_sample({"meminfo": "Graphics: 100", "gfxinfo": ""})

    def test_mismatched_and_short_groups_rejected(self):
        for a, b in (([sample()] * 2, [sample()] * 2),
                     ([sample()] * 3, [sample()] * 4)):
            with self.assertRaises(ValueError):
                compare({"A": a, "B": b})

    def test_duplicate_counter_rejected(self):
        s = sample()
        s["meminfo"] += "\n Graphics: 50\n"
        with self.assertRaises(ValueError):
            parse_sample(s)

    def test_zero_baseline_has_no_percent(self):
        metrics = compare({"A": [sample(graphics=0)] * 3,
                           "B": [sample(graphics=100)] * 3})["metrics"]
        self.assertIsNone(metrics["graphics_pss_kib"]["delta_percent"])


if __name__ == "__main__":
    unittest.main()
