package com.rxdev.automate.blocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBlockerEngineTest {

    private fun baseConfig(
        enabled: Boolean = true,
        blocked: Set<String> = setOf("com.instagram.android"),
        pauseSeconds: Int = 8,
        progressive: Int = 0,
        relockMode: RelockMode = RelockMode.EVERY_EXIT,
        sessionMinutes: Int = 5,
    ) = AppBlockerConfig(
        enabled = enabled,
        blockedPackages = blocked,
        pauseSeconds = pauseSeconds,
        progressiveExtraSeconds = progressive,
        relockMode = relockMode,
        sessionMinutes = sessionMinutes,
    )

    @Test
    fun blocksEveryOpenAndRelocksAfterLeaving() {
        val engine = AppBlockerEngine()
        val cfg = baseConfig()

        // First open of Instagram -> BLOCK
        assertEquals(
            AppBlockerEngine.InterceptionAction.BLOCK,
            engine.onWindowStateChanged("com.instagram.android", "MainActivity", cfg, 1_000L),
        )
        // Duplicate transition within 450ms -> debounced
        assertEquals(
            AppBlockerEngine.InterceptionAction.NONE,
            engine.onWindowStateChanged("com.instagram.android", "MainActivity", cfg, 1_200L),
        )
        // Countdown completes -> unlocked for this session
        engine.onCountdownCompleted("com.instagram.android", 9_000L)
        assertEquals(
            AppBlockerEngine.InterceptionAction.NONE,
            engine.onWindowStateChanged("com.instagram.android", "FeedActivity", cfg, 10_000L),
        )
        // Keyboard / SystemUI stays unlocked
        assertEquals(
            AppBlockerEngine.InterceptionAction.NONE,
            engine.onWindowStateChanged("com.google.android.inputmethod.latin", "SoftInput", cfg, 12_000L),
        )
        assertEquals(
            AppBlockerEngine.InterceptionAction.NONE,
            engine.onWindowStateChanged("com.android.systemui", "StatusBar", cfg, 13_000L),
        )
        // Leaving to launcher relocks
        assertEquals(
            AppBlockerEngine.InterceptionAction.NONE,
            engine.onWindowStateChanged("com.miui.home", "Launcher", cfg, 15_000L),
        )
        // Re-opening Instagram -> BLOCK again!
        assertEquals(
            AppBlockerEngine.InterceptionAction.BLOCK,
            engine.onWindowStateChanged("com.instagram.android", "MainActivity", cfg, 16_000L),
        )
    }

    @Test
    fun screenOffAlwaysRelocks() {
        val engine = AppBlockerEngine()
        val cfg = baseConfig(relockMode = RelockMode.TIMED_SESSION, sessionMinutes = 10)
        engine.onCountdownCompleted("com.instagram.android", 1_000L)
        assertEquals(
            AppBlockerEngine.InterceptionAction.NONE,
            engine.onWindowStateChanged("com.instagram.android", null, cfg, 5_000L),
        )
        engine.onScreenOff()
        assertEquals(
            AppBlockerEngine.InterceptionAction.BLOCK,
            engine.onWindowStateChanged("com.instagram.android", null, cfg, 6_000L),
        )
    }

    @Test
    fun timedSessionExpiresAfterWindow() {
        val engine = AppBlockerEngine()
        val cfg = baseConfig(relockMode = RelockMode.TIMED_SESSION, sessionMinutes = 5)
        engine.onCountdownCompleted("com.instagram.android", 10_000L)
        // Still inside 5 minutes even after visiting launcher
        engine.onWindowStateChanged("com.miui.home", null, cfg, 20_000L)
        assertEquals(
            AppBlockerEngine.InterceptionAction.NONE,
            engine.onWindowStateChanged("com.instagram.android", null, cfg, 180_000L),
        )
        // Past 5 minutes -> BLOCK again
        assertEquals(
            AppBlockerEngine.InterceptionAction.BLOCK,
            engine.onWindowStateChanged("com.instagram.android", null, cfg, 320_000L),
        )
    }

    @Test
    fun progressiveDelayScalesWithOpens() {
        val cfg = AppBlockerConfig(
            enabled = true,
            blockedPackages = setOf("com.instagram.android"),
            pauseSeconds = 8,
            progressiveExtraSeconds = 2,
            opensToday = mapOf("com.instagram.android" to 3),
        )
        assertEquals(14, AppBlockerMath.effectivePauseSeconds(cfg, "com.instagram.android"))
        assertEquals(8, AppBlockerMath.effectivePauseSeconds(cfg, "com.tiktok.android"))
    }

    @Test
    fun breathTideIsSmoothSymmetricAndEndsAtBottom() {
        assertEquals(0f, AppBlockerMath.computeBreathTide(0f), 0.0001f)
        assertEquals(0f, AppBlockerMath.computeBreathTide(-0.1f), 0.0001f)
        assertEquals(1f, AppBlockerMath.computeBreathTide(0.44f), 0.0001f)
        assertEquals(1f, AppBlockerMath.computeBreathTide(0.50f), 0.0001f)
        assertEquals(1f, AppBlockerMath.computeBreathTide(0.56f), 0.0001f)
        assertEquals(0f, AppBlockerMath.computeBreathTide(1f), 0.0001f)
        assertEquals(0f, AppBlockerMath.computeBreathTide(1.2f), 0.0001f)

        // Symmetric rise and fall
        assertEquals(
            AppBlockerMath.computeBreathTide(0.22f),
            AppBlockerMath.computeBreathTide(0.78f),
            0.0001f,
        )
        // Very slow near the top crest compared to mid-rise
        val midSlope = AppBlockerMath.computeBreathTide(0.24f) - AppBlockerMath.computeBreathTide(0.20f)
        val crestSlope = AppBlockerMath.computeBreathTide(0.44f) - AppBlockerMath.computeBreathTide(0.40f)
        assertTrue("Expected crest slope ($crestSlope) < mid slope ($midSlope)", crestSlope < midSlope)
    }

    @Test
    fun formatsAttemptsAndTimeSpentLabels() {
        assertEquals("1 attempt to open Instagram today", AppBlockerMath.formatAttemptsLabel(1, "Instagram"))
        assertEquals("4 attempts to open Instagram today", AppBlockerMath.formatAttemptsLabel(4, "Instagram"))
        assertEquals("0 minutes spent on Instagram today", AppBlockerMath.formatTimeSpentLabel(0L, "Instagram"))
        assertEquals("Less than 1 minute spent on Instagram today", AppBlockerMath.formatTimeSpentLabel(25_000L, "Instagram"))
        assertEquals("1 minute spent on Instagram today", AppBlockerMath.formatTimeSpentLabel(60_000L, "Instagram"))
        assertEquals("18 minutes spent on Instagram today", AppBlockerMath.formatTimeSpentLabel(18 * 60_000L, "Instagram"))
        assertEquals("1 hour spent on Instagram today", AppBlockerMath.formatTimeSpentLabel(60 * 60_000L, "Instagram"))
        assertEquals("2 hours 5 minutes spent on Instagram today", AppBlockerMath.formatTimeSpentLabel((125) * 60_000L, "Instagram"))
    }

    @Test
    fun recordsElapsedForegroundSessionOnExitAndScreenOff() {
        val recorded = mutableListOf<Pair<String, Long>>()
        val engine = AppBlockerEngine(onUsageRecorded = { pkg, ms -> recorded.add(pkg to ms) })
        val cfg = baseConfig(relockMode = RelockMode.EVERY_EXIT)

        engine.onCountdownCompleted("com.instagram.android", 10_000L)
        engine.onWindowStateChanged("com.miui.home", "Launcher", cfg, 70_000L)
        assertEquals(listOf("com.instagram.android" to 60_000L), recorded)

        engine.onCountdownCompleted("com.instagram.android", 100_000L)
        engine.onScreenOff(145_000L)
        assertEquals(
            listOf("com.instagram.android" to 60_000L, "com.instagram.android" to 45_000L),
            recorded,
        )
    }
}
