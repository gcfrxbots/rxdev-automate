package com.rxdev.automate.darker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DarkerDimmerMathTest {

    @Test
    fun clampPercentEnforces20To80Range() {
        assertEquals(20, DarkerMath.clampPercent(0))
        assertEquals(20, DarkerMath.clampPercent(19))
        assertEquals(20, DarkerMath.clampPercent(20))
        assertEquals(42, DarkerMath.clampPercent(42))
        assertEquals(80, DarkerMath.clampPercent(80))
        assertEquals(80, DarkerMath.clampPercent(95))
    }

    @Test
    fun percentToAlphaMatchesClampedFraction() {
        assertEquals(0.80f, DarkerMath.percentToAlpha(5), 0.0001f)
        assertEquals(0.80f, DarkerMath.percentToAlpha(20), 0.0001f)
        assertEquals(0.65f, DarkerMath.percentToAlpha(35), 0.0001f)
        assertEquals(0.40f, DarkerMath.percentToAlpha(60), 0.0001f)
        assertEquals(0.20f, DarkerMath.percentToAlpha(80), 0.0001f)
        assertEquals(0.20f, DarkerMath.percentToAlpha(95), 0.0001f)
    }

    @Test
    fun scheduleCheckHandlesOvernightAndDaytimeWindows() {
        // Overnight 22:00 -> 07:00
        assertTrue(DarkerMath.isWithinSchedule(22, 0, 22, 0, 7, 0))
        assertTrue(DarkerMath.isWithinSchedule(23, 45, 22, 0, 7, 0))
        assertTrue(DarkerMath.isWithinSchedule(2, 15, 22, 0, 7, 0))
        assertFalse(DarkerMath.isWithinSchedule(7, 0, 22, 0, 7, 0))
        assertFalse(DarkerMath.isWithinSchedule(14, 0, 22, 0, 7, 0))

        // Same-day 09:00 -> 17:00
        assertTrue(DarkerMath.isWithinSchedule(12, 0, 9, 0, 17, 0))
        assertFalse(DarkerMath.isWithinSchedule(8, 59, 9, 0, 17, 0))
        assertFalse(DarkerMath.isWithinSchedule(17, 0, 9, 0, 17, 0))

        // Identical start/end -> false
        assertFalse(DarkerMath.isWithinSchedule(22, 0, 22, 0, 22, 0))
    }

    @Test
    fun formatTime12hProducesExpectedLabels() {
        assertEquals("12:00 AM", DarkerMath.formatTime12h(0, 0))
        assertEquals("7:05 AM", DarkerMath.formatTime12h(7, 5))
        assertEquals("12:30 PM", DarkerMath.formatTime12h(12, 30))
        assertEquals("10:00 PM", DarkerMath.formatTime12h(22, 0))
    }

    @Test
    fun stepPercentMovesByTenAndClamps() {
        assertEquals(30, DarkerMath.stepPercent(20, 10))
        assertEquals(20, DarkerMath.stepPercent(25, -10))
        assertEquals(20, DarkerMath.stepPercent(20, -10))
        assertEquals(50, DarkerMath.stepPercent(40, 10))
        assertEquals(70, DarkerMath.stepPercent(60, 10))
        assertEquals(80, DarkerMath.stepPercent(75, 10))
        assertEquals(80, DarkerMath.stepPercent(80, 10))
    }

    @Test
    fun safeWindowAlphaStaysBelowSystemCap() {
        assertEquals(0.65f, DarkerMath.computeSafeWindowAlpha(0.80f), 0.0001f)
        assertEquals(0.65f, DarkerMath.computeSafeWindowAlpha(1.00f), 0.0001f)
        assertEquals(0.58f, DarkerMath.computeSafeWindowAlpha(0.60f), 0.0001f)
        assertEquals(0.20f, DarkerMath.computeSafeWindowAlpha(0.15f), 0.0001f)
    }

    @Test
    fun effectiveAlphaMapsCleanlyIntoViewAlpha() {
        assertEquals(0.0f, DarkerMath.effectiveAlphaToViewAlpha(0f, 0.65f), 0.0001f)
        assertEquals(0.61538f, DarkerMath.effectiveAlphaToViewAlpha(0.40f, 0.65f), 0.0005f)
        assertEquals(1.0f, DarkerMath.effectiveAlphaToViewAlpha(0.75f, 0.65f), 0.0001f)
        assertEquals(0.0f, DarkerMath.effectiveAlphaToViewAlpha(0.40f, 0.0f), 0.0001f)
    }

    @Test
    fun overlayGeometryDetectsStatusBarOffsetAndClipping() {
        assertFalse(DarkerOverlayGeometry.needsReattach(0, 0, 1200, 2670, 1200, 2670))
        assertTrue(DarkerOverlayGeometry.needsReattach(0, 96, 1200, 2574, 1200, 2670))
        assertTrue(DarkerOverlayGeometry.needsReattach(0, 0, 1200, 2500, 1200, 2670))
        assertTrue(DarkerOverlayGeometry.needsReattach(12, 0, 1188, 2670, 1200, 2670))
        assertFalse(DarkerOverlayGeometry.needsReattach(0, 0, 0, 0, 0, 0))
    }

    @Test
    fun accessibilityRebinderPreservesOtherServices() {
        val target = "com.rxdev.automate/com.rxdev.automate.darker.DarkerAccessibilityService"
        val other = "com.keepebble.core/com.keepebble.core.shutterbeam.RxShutterAccessibilityService"
        val both = "$other:$target"

        assertEquals(other, DarkerAccessibilityRebinder.removeServiceFromEnabledList(both, target))
        assertEquals(other, DarkerAccessibilityRebinder.removeServiceFromEnabledList("$target:$other", target))
        assertEquals("", DarkerAccessibilityRebinder.removeServiceFromEnabledList(target, target))

        assertEquals("$other:$target", DarkerAccessibilityRebinder.addServiceToEnabledList(other, target))
        assertEquals(target, DarkerAccessibilityRebinder.addServiceToEnabledList("", target))
        assertEquals(both, DarkerAccessibilityRebinder.addServiceToEnabledList(both, target))
    }
}
