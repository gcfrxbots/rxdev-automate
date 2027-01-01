package com.rxdev.automate.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rxdev.automate.darker.DarkerMath
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class StarDot(val xFrac: Float, val yFrac: Float, val radius: Float, val phase: Float)

private val SKY_STARS = listOf(
    StarDot(0.08f, 0.10f, 1.8f, 0.0f),
    StarDot(0.19f, 0.24f, 1.4f, 1.2f),
    StarDot(0.31f, 0.08f, 2.0f, 2.4f),
    StarDot(0.46f, 0.18f, 1.3f, 3.1f),
    StarDot(0.58f, 0.07f, 1.9f, 0.7f),
    StarDot(0.71f, 0.22f, 1.5f, 4.0f),
    StarDot(0.84f, 0.11f, 2.1f, 5.1f),
    StarDot(0.92f, 0.28f, 1.4f, 1.9f),
    StarDot(0.14f, 0.42f, 1.2f, 2.7f),
    StarDot(0.38f, 0.36f, 1.5f, 4.5f),
    StarDot(0.66f, 0.40f, 1.2f, 0.4f),
    StarDot(0.81f, 0.48f, 1.6f, 3.6f),
)

/**
 * Calm midnight-sea backdrop with softly twinkling stars and a gentle teal horizon glow.
 */
@Composable
fun StarryOceanBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "skyBackdrop")
    val twinkle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "twinklePhase",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(SeaAbyss, SeaDeep, SeaMid, SeaDeep),
                ),
            ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Subtle warm brass lantern vignette top-right
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(BrassGold.copy(alpha = 0.06f), Color.Transparent),
                    center = Offset(w * 0.85f, h * 0.06f),
                    radius = w * 0.65f,
                ),
                radius = w * 0.65f,
                center = Offset(w * 0.85f, h * 0.06f),
            )
            // Soft teal deep-water glow bottom-left
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(SeafoamTeal.copy(alpha = 0.07f), Color.Transparent),
                    center = Offset(w * 0.12f, h * 0.88f),
                    radius = w * 0.72f,
                ),
                radius = w * 0.72f,
                center = Offset(w * 0.12f, h * 0.88f),
            )
            // Distant twinkling stars
            SKY_STARS.forEach { star ->
                val pulse = 0.25f + 0.55f * ((sin(twinkle + star.phase) + 1f) * 0.5f)
                drawCircle(
                    color = ParchmentText.copy(alpha = pulse * 0.48f),
                    radius = star.radius * density * 0.55f,
                    center = Offset(w * star.xFrac, h * star.yFrac),
                )
            }
        }
        content()
    }
}

/**
 * Multi-layered rolling ocean waves with subtle seafoam glints.
 * When [crestOnly] is true, draws a slim flowing wave seam ideal for the bottom bar top edge.
 */
@Composable
fun FlowingOceanWaves(
    modifier: Modifier = Modifier,
    heightDp: Int = 24,
    crestOnly: Boolean = false,
) {
    val transition = rememberInfiniteTransition(label = "oceanWaves")
    val phase1 by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wavePhase1",
    )
    val phase2 by transition.animateFloat(
        initialValue = (2 * PI).toFloat(),
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wavePhase2",
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp),
    ) {
        val w = size.width
        val h = size.height

        fun waveY(x: Float, phase: Float, amp: Float, yBase: Float, freq: Float): Float =
            yBase + sin((x / w) * freq * 2f * PI.toFloat() + phase) * amp

        fun drawWave(phase: Float, amp: Float, yBase: Float, freq: Float, fill: Color, stroke: Color, sw: Float) {
            val path = Path().apply {
                moveTo(0f, h)
                var x = 0f
                while (x <= w + 10f) {
                    lineTo(x, waveY(x, phase, amp, yBase, freq))
                    x += 10f
                }
                lineTo(w, h)
                close()
            }
            drawPath(path, color = fill)
            val crest = Path().apply {
                var x = 0f
                while (x <= w + 10f) {
                    val y = waveY(x, phase, amp, yBase, freq)
                    if (x == 0f) moveTo(x, y) else lineTo(x, y)
                    x += 10f
                }
            }
            drawPath(crest, color = stroke, style = Stroke(width = sw, cap = StrokeCap.Round))
        }

        if (crestOnly) {
            drawWave(
                phase = phase1,
                amp = h * 0.25f,
                yBase = h * 0.55f,
                freq = 2.0f,
                fill = SeaAbyss,
                stroke = BrassGold.copy(alpha = 0.45f),
                sw = 2.2f,
            )
            return@Canvas
        }

        drawWave(
            phase = phase2,
            amp = h * 0.17f,
            yBase = h * 0.44f,
            freq = 1.6f,
            fill = SeafoamTeal.copy(alpha = 0.11f),
            stroke = BrassGold.copy(alpha = 0.28f),
            sw = 2.0f,
        )
        drawWave(
            phase = phase1,
            amp = h * 0.15f,
            yBase = h * 0.62f,
            freq = 2.15f,
            fill = SeafoamTeal.copy(alpha = 0.20f),
            stroke = SeafoamTeal.copy(alpha = 0.60f),
            sw = 2.6f,
        )
        // Tiny foaming sparkle dots riding the crest
        for (i in 0 until 5) {
            val xf = 0.12f + i * 0.19f
            val x = w * xf
            val y = waveY(x, phase1, h * 0.15f, h * 0.62f, 2.15f)
            val alpha = 0.25f + 0.45f * ((sin(phase2 + i * 1.4f) + 1f) * 0.5f)
            drawCircle(WaveFoam.copy(alpha = alpha), radius = 2.4f, center = Offset(x, y))
        }
    }
}

/**
 * Cute line-art pirate ship gently bobbing on ocean waves with a fluttering pennant.
 */
@Composable
fun BobbingPirateShip(
    modifier: Modifier = Modifier,
    hullColor: Color = BrassGold,
    sailColor: Color = ParchmentText,
    flagColor: Color = WaxCrimson,
) {
    val transition = rememberInfiniteTransition(label = "pirateShip")
    val tilt by transition.animateFloat(
        initialValue = -6f,
        targetValue = 6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "shipTilt",
    )
    val bob by transition.animateFloat(
        initialValue = -3.2f,
        targetValue = 3.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "shipBob",
    )
    val flagWave by transition.animateFloat(
        initialValue = -2.8f,
        targetValue = 2.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 820, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "flagWave",
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = size.minDimension * 0.048f
        val pivot = Offset(w * 0.5f, h * 0.68f + bob)

        rotate(degrees = tilt, pivot = pivot) {
            val yOff = bob
            drawLine(
                color = hullColor,
                start = Offset(w * 0.49f, h * 0.15f + yOff),
                end = Offset(w * 0.49f, h * 0.64f + yOff),
                strokeWidth = sw,
                cap = StrokeCap.Round,
            )
            // Main billowing sail
            val sail = Path().apply {
                moveTo(w * 0.49f, h * 0.23f + yOff)
                cubicTo(w * 0.74f, h * 0.29f + yOff, w * 0.76f, h * 0.46f + yOff, w * 0.63f, h * 0.54f + yOff)
                lineTo(w * 0.49f, h * 0.54f + yOff)
                close()
            }
            drawPath(sail, color = sailColor.copy(alpha = 0.20f))
            drawPath(sail, color = sailColor, style = Stroke(width = sw * 0.85f, join = StrokeJoin.Round))

            // Jib sail
            val jib = Path().apply {
                moveTo(w * 0.46f, h * 0.27f + yOff)
                lineTo(w * 0.25f, h * 0.52f + yOff)
                lineTo(w * 0.46f, h * 0.52f + yOff)
                close()
            }
            drawPath(jib, color = sailColor.copy(alpha = 0.12f))
            drawPath(jib, color = sailColor, style = Stroke(width = sw * 0.72f, join = StrokeJoin.Round))

            // Fluttering crimson pennant
            val flag = Path().apply {
                moveTo(w * 0.49f, h * 0.15f + yOff)
                lineTo(w * 0.28f, h * 0.19f + yOff + flagWave)
                lineTo(w * 0.49f, h * 0.23f + yOff)
                close()
            }
            drawPath(flag, color = flagColor)

            // Bowsprit
            drawLine(
                color = hullColor,
                start = Offset(w * 0.76f, h * 0.59f + yOff),
                end = Offset(w * 0.90f, h * 0.50f + yOff),
                strokeWidth = sw * 0.8f,
                cap = StrokeCap.Round,
            )

            // Hull
            val hull = Path().apply {
                moveTo(w * 0.15f, h * 0.58f + yOff)
                lineTo(w * 0.84f, h * 0.58f + yOff)
                lineTo(w * 0.74f, h * 0.74f + yOff)
                lineTo(w * 0.26f, h * 0.74f + yOff)
                close()
            }
            drawPath(hull, color = hullColor.copy(alpha = 0.22f))
            drawPath(hull, color = hullColor, style = Stroke(width = sw, join = StrokeJoin.Round))
            // Warm glowing portholes
            drawCircle(BrassBright, radius = sw * 0.65f, center = Offset(w * 0.38f, h * 0.655f + yOff))
            drawCircle(BrassBright, radius = sw * 0.65f, center = Offset(w * 0.51f, h * 0.655f + yOff))
            drawCircle(BrassBright, radius = sw * 0.65f, center = Offset(w * 0.64f, h * 0.655f + yOff))
        }

        // Gentle waves underneath hull
        val wave = Path().apply {
            moveTo(w * 0.08f, h * 0.83f)
            cubicTo(w * 0.28f, h * 0.75f, w * 0.42f, h * 0.90f, w * 0.60f, h * 0.82f)
            cubicTo(w * 0.72f, h * 0.77f, w * 0.82f, h * 0.86f, w * 0.92f, h * 0.80f)
        }
        drawPath(wave, color = SeafoamTeal, style = Stroke(width = sw * 0.8f, cap = StrokeCap.Round))
    }
}

/**
 * Interactive live Darker preview: twinkling night sky, shimmering moon reflection on rolling
 * waves, cozy swinging ship lantern with floating golden motes, and the exact dimming filter.
 */
@Composable
fun SwayingLanternPreview(
    dimPercent: Int,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "lanternPreview")
    val swing by transition.animateFloat(
        initialValue = -7.5f,
        targetValue = 7.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "lanternSwing",
    )
    val wavePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lanternWave",
    )
    val motePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lanternMotes",
    )
    val overlayAlpha by animateFloatAsState(
        targetValue = if (enabled) DarkerMath.percentToAlpha(dimPercent) else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "previewDimAlpha",
    )
    val glowBoost by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.7f,
        animationSpec = tween(durationMillis = 320),
        label = "lanternGlowBoost",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(132.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF173650), Color(0xFF0E2335), Color(0xFF091622)),
                ),
            )
            .border(1.3.dp, if (enabled) BrassGold.copy(alpha = 0.85f) else BrassBorder, RoundedCornerShape(18.dp)),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Twinkling stars
            val stars = listOf(
                0.10f to 0.18f, 0.44f to 0.14f, 0.54f to 0.28f,
                0.63f to 0.12f, 0.90f to 0.20f, 0.48f to 0.42f,
            )
            stars.forEachIndexed { idx, (xf, yf) ->
                val a = 0.30f + 0.55f * ((sin(motePhase + idx * 1.15f) + 1f) * 0.5f)
                drawCircle(ParchmentText.copy(alpha = a), radius = 2.6f, center = Offset(w * xf, h * yf))
            }

            // Moon + soft halo
            val moonCenter = Offset(w * 0.78f, h * 0.29f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(BrassBright.copy(alpha = 0.30f), Color.Transparent),
                    center = moonCenter,
                    radius = h * 0.52f,
                ),
                radius = h * 0.52f,
                center = moonCenter,
            )
            drawCircle(color = ParchmentText.copy(alpha = 0.92f), radius = h * 0.125f, center = moonCenter)
            drawCircle(color = Color(0xFF142E44), radius = h * 0.108f, center = Offset(moonCenter.x + h * 0.055f, moonCenter.y - h * 0.028f))

            // Shimmering moon reflection lines on the water
            for (r in 0..3) {
                val ry = h * (0.76f + r * 0.05f)
                val halfLen = (h * (0.14f - r * 0.022f)) + sin(wavePhase * 1.5f + r) * 6f
                drawLine(
                    color = BrassBright.copy(alpha = 0.28f - r * 0.05f),
                    start = Offset(moonCenter.x - halfLen, ry),
                    end = Offset(moonCenter.x + halfLen, ry),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round,
                )
            }

            // Swinging brass lantern
            val hangPivot = Offset(w * 0.27f, 0f)
            rotate(degrees = swing, pivot = hangPivot) {
                val cordLen = h * 0.26f
                val lanternTop = Offset(hangPivot.x, cordLen)
                drawLine(BrassGold, hangPivot, lanternTop, strokeWidth = 3.2f)
                val bulbCenter = Offset(hangPivot.x, cordLen + h * 0.17f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(BrassBright.copy(alpha = 0.52f * glowBoost), Color.Transparent),
                        center = bulbCenter,
                        radius = h * 0.48f,
                    ),
                    radius = h * 0.48f,
                    center = bulbCenter,
                )
                // Tiny floating golden motes around the lantern
                for (m in 0 until 4) {
                    val mx = bulbCenter.x + cos(motePhase + m * 1.6f) * (28f + m * 6f)
                    val my = bulbCenter.y + sin(motePhase * 1.2f + m * 1.8f) * (18f + m * 4f)
                    drawCircle(BrassBright.copy(alpha = 0.48f), radius = 2.1f, center = Offset(mx, my))
                }
                // Cap
                drawLine(BrassGold, Offset(hangPivot.x - 19f, cordLen + 4f), Offset(hangPivot.x + 19f, cordLen + 4f), strokeWidth = 4.2f, cap = StrokeCap.Round)
                // Glass
                drawRoundRect(
                    color = BrassBright.copy(alpha = 0.90f),
                    topLeft = Offset(hangPivot.x - 14f, cordLen + 8f),
                    size = Size(28f, 36f),
                    cornerRadius = CornerRadius(6f, 6f),
                )
                drawRoundRect(
                    color = BrassGold,
                    topLeft = Offset(hangPivot.x - 14f, cordLen + 8f),
                    size = Size(28f, 36f),
                    cornerRadius = CornerRadius(6f, 6f),
                    style = Stroke(width = 3f),
                )
                // Inner warm flame
                drawCircle(Color(0xFFFFF7D6), radius = 5.5f, center = Offset(hangPivot.x, cordLen + 26f))
                // Base
                drawLine(BrassGold, Offset(hangPivot.x - 19f, cordLen + 46f), Offset(hangPivot.x + 19f, cordLen + 46f), strokeWidth = 4.2f, cap = StrokeCap.Round)
            }

            // Rolling ocean waves
            val wave = Path().apply {
                moveTo(0f, h)
                var x = 0f
                while (x <= w + 12f) {
                    val y = h * 0.74f + sin((x / w) * 2.2f * 2f * PI.toFloat() + wavePhase) * 6.5f
                    lineTo(x, y)
                    x += 12f
                }
                lineTo(w, h)
                close()
            }
            drawPath(wave, color = SeafoamTeal.copy(alpha = 0.24f))
            val waveLine = Path().apply {
                var x = 0f
                while (x <= w + 12f) {
                    val y = h * 0.74f + sin((x / w) * 2.2f * 2f * PI.toFloat() + wavePhase) * 6.5f
                    if (x == 0f) moveTo(x, y) else lineTo(x, y)
                    x += 12f
                }
            }
            drawPath(waveLine, color = SeafoamTeal.copy(alpha = 0.55f), style = Stroke(width = 2.2f))
        }

        // Exact real-time black dimming layer matching the actual screen overlay!
        if (overlayAlpha > 0f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = overlayAlpha)),
            )
        }

        // Crisp live preview badge (rendered above filter so it stays legible)
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
                .clip(RoundedCornerShape(50))
                .background(SeaAbyss.copy(alpha = 0.78f))
                .border(1.dp, if (enabled) BrassGold.copy(alpha = 0.7f) else HullBorder, RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                text = if (enabled) "Live preview: $dimPercent% visible" else "Preview: off",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) BrassBright else MapInkMuted,
            )
        }
    }
}

/**
 * Handcrafted brass instrument tick gauge positioned beneath the Darker slider (20%–80%).
 */
@Composable
fun BrassTickGaugeBar(
    dimPercent: Int,
    modifier: Modifier = Modifier,
) {
    val fraction = ((dimPercent.coerceIn(20, 80) - 20f) / 60f).coerceIn(0f, 1f)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(14.dp),
    ) {
        val w = size.width
        val y = size.height * 0.45f
        val pad = 12f
        val span = w - pad * 2f

        // Base brass rule
        drawLine(BrassBorder.copy(alpha = 0.65f), Offset(pad, y), Offset(w - pad, y), strokeWidth = 2f)
        // Lit progress
        drawLine(
            BrassGold.copy(alpha = 0.90f),
            Offset(pad, y),
            Offset(pad + span * fraction, y),
            strokeWidth = 3f,
            cap = StrokeCap.Round,
        )
        // Major ticks at 20, 30, 40, 50, 60, 70, 80 and minor ticks halfway between
        for (i in 0..12) {
            val x = pad + span * (i / 12f)
            val isMajor = i % 2 == 0
            val tickH = if (isMajor) 12f else 6f
            val reached = (i / 12f) <= fraction + 0.001f
            drawLine(
                color = if (reached) BrassBright else BrassBorder,
                start = Offset(x, y - tickH / 2f),
                end = Offset(x, y + tickH / 2f),
                strokeWidth = if (isMajor) 2.6f else 1.6f,
                cap = StrokeCap.Round,
            )
        }
    }
}

/**
 * Tiny animated bobbing moon & waves icon badge for the active Darker automation card.
 */
@Composable
fun GlintingMoonWavesBadge(
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "moonBadge")
    val sway by transition.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "moonSway",
    )
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        if (active) {
            MoonWavesIcon(
                modifier = Modifier.fillMaxSize(),
                tint = BrassBright,
                waveTint = SeafoamTeal,
            )
            // Subtle drifting glint dot
            Canvas(modifier = Modifier.fillMaxSize()) {
                val c = Offset(size.width * 0.72f + sway * 0.6f, size.height * 0.24f)
                drawCircle(BrassBright.copy(alpha = 0.65f), radius = 2.4f, center = c)
            }
        } else {
            MoonWavesIcon(
                modifier = Modifier.fillMaxSize(),
                tint = MapInkMuted,
                waveTint = SeafoamTeal.copy(alpha = 0.65f),
            )
        }
    }
}

/**
 * Subtle rotating helm animation used in top bar & update checking.
 */
@Composable
fun AnimatedHelmIcon(
    modifier: Modifier = Modifier,
    spinningFast: Boolean = false,
    tint: Color = BrassGold,
) {
    val transition = rememberInfiniteTransition(label = "helmAnim")
    val angle by if (spinningFast) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "helmSpin",
        )
    } else {
        transition.animateFloat(
            initialValue = -10f,
            targetValue = 10f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "helmSway",
        )
    }
    ShipWheelIcon(modifier = modifier, tint = tint, rotationDeg = angle)
}

@Composable
fun AnimatedCompassRose(
    modifier: Modifier = Modifier,
    searching: Boolean = false,
) {
    val transition = rememberInfiniteTransition(label = "compassAnim")
    val needle by if (searching) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "compassSpin",
        )
    } else {
        transition.animateFloat(
            initialValue = -14f,
            targetValue = 14f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2700, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "compassSway",
        )
    }
    CompassRoseIcon(modifier = modifier, tint = BrassGold, needleRotationDeg = needle)
}

/**
 * Animated brass progress ribbon for APK downloads.
 */
@Composable
fun ShimmerBrassProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "brassShimmer")
    val shift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerShift",
    )
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(9.dp)
            .clip(RoundedCornerShape(50))
            .background(HullElevated)
            .border(0.8.dp, BrassBorder, RoundedCornerShape(50)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(clamped)
                .height(9.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0f to BrassGold,
                            shift.coerceIn(0.05f, 0.95f) to BrassBright,
                            1f to BrassGold,
                        ),
                    ),
                ),
        )
    }
}

/**
 * Gentle animated horizon with a tiny nautical dotted sea route line for the Settings footer.
 */
@Composable
fun SailingHorizonFooter(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "horizon")
    val drift by transition.animateFloat(
        initialValue = -10f,
        targetValue = 10f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "horizonDrift",
    )
    Box(modifier = modifier.fillMaxWidth().height(72.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxWidth().height(72.dp)) {
            val y = size.height * 0.78f
            drawLine(
                color = SeafoamTeal.copy(alpha = 0.32f),
                start = Offset(24f, y),
                end = Offset(size.width - 24f, y),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), phase = drift),
            )
        }
        BobbingPirateShip(
            modifier = Modifier
                .padding(bottom = 8.dp)
                .height(60.dp)
                .fillMaxWidth(0.22f),
        )
    }
}

@Composable
fun KnottedRopeDivider(modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp),
    ) {
        val midY = size.height / 2f
        val leftEnd = size.width * 0.43f
        val rightStart = size.width * 0.57f
        drawLine(BrassBorder.copy(alpha = 0.65f), Offset(0f, midY), Offset(leftEnd, midY), strokeWidth = 2f)
        drawLine(BrassBorder.copy(alpha = 0.65f), Offset(rightStart, midY), Offset(size.width, midY), strokeWidth = 2f)
        drawCircle(BrassGold, radius = 4.2f, center = Offset(size.width * 0.50f, midY), style = Stroke(width = 2f))
        drawCircle(BrassBright.copy(alpha = 0.75f), radius = 2.1f, center = Offset(size.width * 0.455f, midY))
        drawCircle(BrassBright.copy(alpha = 0.75f), radius = 2.1f, center = Offset(size.width * 0.545f, midY))
    }
}
