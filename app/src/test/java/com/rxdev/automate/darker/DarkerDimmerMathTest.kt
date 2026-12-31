package com.rxdev.automate.darker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DarkerDimmerMathTest {

    @Test
    fun clampPercentEnforces20To60Range() {
        assertEquals(20, DarkerMath.clampPercent(0))
        assertEquals(20, DarkerMath.clampPercent(19))
        assertEquals(20, DarkerMath.clampPercent(20))
        assertEquals(42, DarkerMath.clampPercent(42))
        assertEquals(60, DarkerMath.clampPercent(60))
        assertEquals(60, DarkerMath.clampPercent(95))
    }

    @Test
    fun percentToAlphaMatchesClampedFraction() {
        assertEquals(0.20f, DarkerMath.percentToAlpha(5), 0.0001f)
        assertEquals(0.35f, DarkerMath.percentToAlpha(35), 0.0001f)
        assertEquals(0.60f, DarkerMath.percentToAlpha(80), 0.0001f)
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
}
