package com.rxdev.automate.blocker

import org.junit.Assert.assertEquals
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
}
