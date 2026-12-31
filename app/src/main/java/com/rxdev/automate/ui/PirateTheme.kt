package com.rxdev.automate.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Pirate nautical palette: deep midnight ocean, weathered ship hull, burnished brass, seafoam teal, wax-seal crimson, parchment ivory
val SeaDeep = Color(0xFF0A141D)
val SeaMid = Color(0xFF0E1D2B)
val SeaAbyss = Color(0xFF070F17)

val HullCard = Color(0xFF132433)
val HullCardTop = Color(0xFF192E42)
val HullCardBottom = Color(0xFF10202E)
val HullElevated = Color(0xFF1C3347)
val HullBorder = Color(0xFF2E495E)

val BrassBorder = Color(0xFF836432)
val BrassRivet = Color(0xFFC29540)
val BrassGold = Color(0xFFE6B34B)
val BrassBright = Color(0xFFFFD87D)
val BrassContainer = Color(0xFF332612)

val SeafoamTeal = Color(0xFF42C2BB)
val WaveFoam = Color(0xFFBDF5F0)
val SeafoamBg = Color(0xFF123338)

val WaxCrimson = Color(0xFFC44545)
val WaxCrimsonBg = Color(0xFF38191C)

val ParchmentText = Color(0xFFF6EEDB)
val MapInkMuted = Color(0xFFA0B4C0)

private val PirateDarkScheme = darkColorScheme(
    primary = BrassGold,
    onPrimary = Color(0xFF1A1205),
    primaryContainer = BrassContainer,
    onPrimaryContainer = BrassBright,
    secondary = SeafoamTeal,
    onSecondary = Color(0xFF071B1D),
    secondaryContainer = SeafoamBg,
    onSecondaryContainer = Color(0xFFA7F0EC),
    background = SeaDeep,
    onBackground = ParchmentText,
    surface = HullCard,
    onSurface = ParchmentText,
    surfaceVariant = HullElevated,
    onSurfaceVariant = MapInkMuted,
    outline = HullBorder,
    error = WaxCrimson,
    onError = ParchmentText,
)

@Composable
fun RxDevPirateTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PirateDarkScheme,
        content = content,
    )
}
