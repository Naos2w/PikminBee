package com.naos.pikminbee.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualSheetPolicyTest {
    @Test fun nativeIsDefault() {
        assertFalse(VisualSheetPolicy.useSameWindow(false, true))
    }
    @Test fun debugOptInEnablesCandidate() {
        assertTrue(VisualSheetPolicy.canExperiment(true, false))
        assertTrue(VisualSheetPolicy.useSameWindow(true, true))
    }
    @Test fun nativeFallbackOverridesPreference() {
        assertFalse(VisualSheetPolicy.canExperiment(false, false))
        assertFalse(VisualSheetPolicy.canExperiment(true, true))
        assertFalse(VisualSheetPolicy.canExperiment(true, false, uat = true))
        assertFalse(VisualSheetPolicy.useSameWindow(true, false))
    }
}
