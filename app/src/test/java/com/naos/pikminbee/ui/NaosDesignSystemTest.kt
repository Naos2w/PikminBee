package com.naos.pikminbee.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NaosDesignSystemTest {
    @Test fun sixApprovedThemesHaveDistinctLightAndDarkPalettes() {
        assertEquals(6, NaosThemeFamily.entries.size)
        NaosThemeFamily.entries.forEach { theme ->
            val light = NaosDesignSystem.palette(theme, false)
            val dark = NaosDesignSystem.palette(theme, true)
            assertTrue("Day/night background must differ: $theme", light.bg != dark.bg)
            assertTrue("Accent must be visible on both modes: $theme",
                light.accent != light.bg && dark.accent != dark.bg)
        }
    }

    @Test fun sageColorsMatchApprovedNaosUniversalDesignTokens() {
        val light = NaosDesignSystem.palette(NaosThemeFamily.SAGE, false)
        val dark = NaosDesignSystem.palette(NaosThemeFamily.SAGE, true)
        assertEquals(0xFF5E735FL, light.accent.value.toLong() ushr 32)
        assertEquals(0xFFB1C5AEL, dark.accent.value.toLong() ushr 32)
        assertEquals(0xFF26332AL, light.ink.value.toLong() ushr 32)
        assertEquals(0xFFEDF3EDL, dark.ink.value.toLong() ushr 32)
    }

    @Test fun immutablePalettesReuseAllTwelveInstancesWithoutChangingTokens() {
        // Capture the prior approved palette definition, light then dark per family.
        val expected = listOf(
            "F4F6F1 FFFFFF 26332A 738073 5E735F FFFFFF DFE6DA E8EDE5 CFDCCC",
            "171D19 242E26 EDF3ED A7B6A7 B1C5AE 18261B 38463B 324133 405645",
            "F7F5F2 FFFFFF 2B2926 857B75 965E4F FFFFFF EAE5DF F2EAE4 DFC9BC",
            "211D1B 302824 F6F0EC B8A69D D9A594 321B16 4A3B35 46312B 72554B",
            "F3F5F4 FFFFFF 252F30 788486 536A6C FFFFFF DCE2E2 E7ECEB CFD8D7",
            "161B1D 242C2E EDF2F1 A7B5B5 B6CAC7 1A2A29 3D4B4C 324141 4A5E5D",
            "F6F4EE FFFEFB 332F27 898274 806B4D FFFFFF E7E1D5 F0EBDD D8CBB4",
            "201E1A 302D26 F8F3E9 B9AF9D D9C4A2 302715 4B4538 40392D 736148",
            "F1F5F6 FFFFFF 243338 778990 4D737E FFFFFF DBE4E7 E5EDF0 C3D4D8",
            "161D21 253238 EEF4F5 A7BAC0 B3CCD4 1B3037 3C5057 32464E 4C6872",
            "F7F4F6 FFFFFF 342E34 8C7F8A 81697B FFFFFF E7DFE5 EFE8ED DACAD5",
            "211D22 322A31 F5F0F4 B9AAB7 D1B8CB 322135 4C3F49 443441 735F70",
        )
        val variants = NaosThemeFamily.entries.flatMap { theme ->
            listOf(false, true).map { dark -> theme to dark }
        }
        val initial = variants.map { (theme, dark) -> NaosDesignSystem.palette(theme, dark) }
        assertEquals(12, initial.toSet().size)
        initial.forEachIndexed { index, p ->
            val colors = listOf(p.bg, p.surface, p.ink, p.muted, p.accent, p.onAccent, p.stroke, p.soft, p.tone)
            val tokenValues = colors.map { it.value.toLong() ushr 32 }
            val previousTokens = expected[index].split(' ').map { 0xFF000000L or it.toLong(16) }
            assertEquals(previousTokens, tokenValues)
        }
        repeat(1000) {
            variants.forEachIndexed { index, (theme, dark) ->
                org.junit.Assert.assertSame(initial[index], NaosDesignSystem.palette(theme, dark))
                org.junit.Assert.assertSame(initial[index], NaosVisualState(family = theme, dark = dark).palette)
            }
        }
    }

    @Test fun readableSecondaryTextPreservesCanonicalPaletteAndMeetsContrast() {
        fun luminance(c: androidx.compose.ui.graphics.Color): Double {
            fun linear(v: Float): Double =
                if (v <= 0.04045f) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
            return 0.2126 * linear(c.red) + 0.7152 * linear(c.green) + 0.0722 * linear(c.blue)
        }
        fun ratio(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color): Double {
            val x = luminance(a)
            val y = luminance(b)
            return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
        }
        val light = NaosDesignSystem.palette(NaosThemeFamily.MINERAL, false)
        val dark = NaosDesignSystem.palette(NaosThemeFamily.MINERAL, true)
        val readableLight = NaosDesignSystem.secondaryReadable(NaosThemeFamily.MINERAL, false)
        val readableDark = NaosDesignSystem.secondaryReadable(NaosThemeFamily.MINERAL, true)
        assertEquals(0xFF778990L, light.muted.value.toLong() ushr 32)
        assertEquals(0xFF586B73L, readableLight.value.toLong() ushr 32)
        assertEquals(dark.muted, readableDark)
        listOf(light to readableLight, dark to readableDark).forEach { (palette, readable) ->
            assertTrue(ratio(readable, palette.bg) >= 4.5)
            assertTrue(ratio(readable, palette.surface) >= 4.5)
        }
        NaosThemeFamily.entries.forEach { theme ->
            listOf(false, true).forEach { isDark ->
                val palette = NaosDesignSystem.palette(theme, isDark)
                val readable = NaosDesignSystem.secondaryReadable(theme, isDark)
                assertEquals(palette.readableSecondary, readable)
                if (isDark) assertEquals(palette.muted, readable)
                listOf(palette.bg, palette.surface, palette.soft).forEach { background ->
                    assertTrue("Readable secondary contrast: $theme dark=$isDark",
                        ratio(readable, background) >= 4.5)
                }
            }
        }
    }

    @Test fun materialDefaultsAndMotionMatchApprovedKit() {
        val visual = NaosVisualState()
        assertEquals(NaosThemeFamily.SAGE, visual.family)
        assertEquals(NaosGlassMaterial.REGULAR, visual.material)
        assertEquals(3, NaosGlassMaterial.entries.size)
        assertEquals(14f, NaosDesignSystem.GLASS_REFRACTION_PX)
        assertEquals(11f, NaosDesignSystem.GLASS_BLUR_PX)
        assertEquals(0.13f, NaosDesignSystem.GLASS_TINT)
        assertEquals(160, NaosDesignSystem.FAST_MS)
        assertEquals(280, NaosDesignSystem.NORMAL_MS)
        assertEquals(420, NaosDesignSystem.PANEL_MS)
    }
}
