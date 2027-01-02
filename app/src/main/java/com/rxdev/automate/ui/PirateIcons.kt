package com.rxdev.automate.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Custom pirate-themed line-art icons rendered cleanly via Canvas so every line,
 * bevel, and curve matches the nautical theme at any density.
 */

@Composable
fun ShipWheelIcon(
    modifier: Modifier = Modifier,
    tint: Color = BrassGold,
    rotationDeg: Float = 0f,
) {
    Canvas(modifier = modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension * 0.30f
        val spokeOuter = size.minDimension * 0.45f
        val hubR = size.minDimension * 0.11f
        val stroke = size.minDimension * 0.08f

        rotate(degrees = rotationDeg, pivot = c) {
            drawCircle(color = tint, radius = r, center = c, style = Stroke(width = stroke))
            drawCircle(color = tint, radius = hubR, center = c, style = Stroke(width = stroke * 0.85f))
            for (i in 0 until 8) {
                val angle = i * (PI / 4.0)
                val cosA = cos(angle).toFloat()
                val sinA = sin(angle).toFloat()
                drawLine(
                    color = tint,
                    start = Offset(c.x + cosA * hubR, c.y + sinA * hubR),
                    end = Offset(c.x + cosA * spokeOuter, c.y + sinA * spokeOuter),
                    strokeWidth = stroke * 0.85f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
fun TreasureScrollIcon(
    modifier: Modifier = Modifier,
    tint: Color = BrassGold,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = size.minDimension * 0.08f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Main parchment body
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.22f, h * 0.20f),
            size = Size(w * 0.56f, h * 0.60f),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
            style = stroke,
        )
        // Top & bottom rolled caps
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.14f, h * 0.14f),
            size = Size(w * 0.72f, h * 0.14f),
            cornerRadius = CornerRadius(w * 0.07f, w * 0.07f),
            style = stroke,
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.14f, h * 0.72f),
            size = Size(w * 0.72f, h * 0.14f),
            cornerRadius = CornerRadius(w * 0.07f, w * 0.07f),
            style = stroke,
        )
        // Map lines & tiny X
        drawLine(tint, Offset(w * 0.34f, h * 0.42f), Offset(w * 0.66f, h * 0.42f), strokeWidth = sw * 0.8f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.34f, h * 0.56f), Offset(w * 0.56f, h * 0.56f), strokeWidth = sw * 0.8f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.60f, h * 0.53f), Offset(w * 0.68f, h * 0.61f), strokeWidth = sw * 0.8f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.68f, h * 0.53f), Offset(w * 0.60f, h * 0.61f), strokeWidth = sw * 0.8f, cap = StrokeCap.Round)
    }
}

@Composable
fun MoonWavesIcon(
    modifier: Modifier = Modifier,
    tint: Color = BrassBright,
    waveTint: Color = SeafoamTeal,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = size.minDimension * 0.08f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Crescent moon
        val moon = Path().apply {
            moveTo(w * 0.64f, h * 0.55f)
            cubicTo(w * 0.42f, h * 0.55f, w * 0.30f, h * 0.36f, w * 0.44f, h * 0.18f)
            cubicTo(w * 0.24f, h * 0.20f, w * 0.18f, h * 0.42f, w * 0.28f, h * 0.58f)
            cubicTo(w * 0.38f, h * 0.72f, w * 0.58f, h * 0.70f, w * 0.64f, h * 0.55f)
            close()
        }
        drawPath(moon, color = tint, style = stroke)

        // Tiny four-point star
        val sx = w * 0.69f
        val sy = h * 0.29f
        drawLine(tint, Offset(sx, sy - h * 0.08f), Offset(sx, sy + h * 0.08f), strokeWidth = sw * 0.7f, cap = StrokeCap.Round)
        drawLine(tint, Offset(sx - w * 0.08f, sy), Offset(sx + w * 0.08f, sy), strokeWidth = sw * 0.7f, cap = StrokeCap.Round)

        // Wave under moon
        val wave = Path().apply {
            moveTo(w * 0.14f, h * 0.80f)
            cubicTo(w * 0.28f, h * 0.71f, w * 0.40f, h * 0.89f, w * 0.54f, h * 0.80f)
            cubicTo(w * 0.66f, h * 0.72f, w * 0.76f, h * 0.84f, w * 0.86f, h * 0.78f)
        }
        drawPath(wave, color = waveTint, style = stroke)
    }
}

@Composable
fun AnchorIcon(
    modifier: Modifier = Modifier,
    tint: Color = SeafoamTeal,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = size.minDimension * 0.085f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        drawCircle(tint, radius = w * 0.10f, center = Offset(w * 0.50f, h * 0.20f), style = stroke)
        drawLine(tint, Offset(w * 0.50f, h * 0.30f), Offset(w * 0.50f, h * 0.82f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.32f, h * 0.42f), Offset(w * 0.68f, h * 0.42f), strokeWidth = sw, cap = StrokeCap.Round)

        val fluke = Path().apply {
            moveTo(w * 0.20f, h * 0.64f)
            cubicTo(w * 0.22f, h * 0.84f, w * 0.42f, h * 0.86f, w * 0.50f, h * 0.82f)
            cubicTo(w * 0.58f, h * 0.86f, w * 0.78f, h * 0.84f, w * 0.80f, h * 0.64f)
        }
        drawPath(fluke, color = tint, style = stroke)
        drawLine(tint, Offset(w * 0.20f, h * 0.64f), Offset(w * 0.14f, h * 0.71f), strokeWidth = sw * 0.9f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.80f, h * 0.64f), Offset(w * 0.86f, h * 0.71f), strokeWidth = sw * 0.9f, cap = StrokeCap.Round)
    }
}

@Composable
fun CompassRoseIcon(
    modifier: Modifier = Modifier,
    tint: Color = BrassGold,
    needleRotationDeg: Float = 0f,
) {
    Canvas(modifier = modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension * 0.41f
        val sw = size.minDimension * 0.075f
        drawCircle(color = tint, radius = r, center = c, style = Stroke(width = sw))
        // Cardinal ticks
        for (i in 0 until 4) {
            val a = i * (PI / 2.0)
            drawLine(
                color = tint,
                start = Offset(c.x + cos(a).toFloat() * (r * 0.78f), c.y + sin(a).toFloat() * (r * 0.78f)),
                end = Offset(c.x + cos(a).toFloat() * r, c.y + sin(a).toFloat() * r),
                strokeWidth = sw * 0.8f,
                cap = StrokeCap.Round,
            )
        }
        rotate(degrees = needleRotationDeg, pivot = c) {
            val north = Path().apply {
                moveTo(c.x, c.y - r * 0.68f)
                lineTo(c.x + r * 0.20f, c.y)
                lineTo(c.x - r * 0.20f, c.y)
                close()
            }
            val south = Path().apply {
                moveTo(c.x, c.y + r * 0.68f)
                lineTo(c.x + r * 0.20f, c.y)
                lineTo(c.x - r * 0.20f, c.y)
                close()
            }
            drawPath(north, color = WaxCrimson)
            drawPath(south, color = tint, style = Stroke(width = sw * 0.75f, join = StrokeJoin.Round))
            drawCircle(color = ParchmentText, radius = sw * 0.65f, center = c)
        }
    }
}

@Composable
fun TreasureChestIcon(
    modifier: Modifier = Modifier,
    tint: Color = MapInkMuted,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = size.minDimension * 0.08f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Base box
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.16f, h * 0.44f),
            size = Size(w * 0.68f, h * 0.36f),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
            style = stroke,
        )
        // Curved lid
        val lid = Path().apply {
            moveTo(w * 0.16f, h * 0.44f)
            cubicTo(w * 0.18f, h * 0.22f, w * 0.82f, h * 0.22f, w * 0.84f, h * 0.44f)
        }
        drawPath(lid, color = tint, style = stroke)
        // Brass clasp
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.43f, h * 0.41f),
            size = Size(w * 0.14f, h * 0.15f),
            cornerRadius = CornerRadius(w * 0.03f, w * 0.03f),
            style = stroke,
        )
        drawLine(tint, Offset(w * 0.32f, h * 0.29f), Offset(w * 0.32f, h * 0.80f), strokeWidth = sw * 0.7f)
        drawLine(tint, Offset(w * 0.68f, h * 0.29f), Offset(w * 0.68f, h * 0.80f), strokeWidth = sw * 0.7f)
    }
}

@Composable
fun ShieldCrestIcon(
    modifier: Modifier = Modifier,
    tint: Color = SeafoamTeal,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = size.minDimension * 0.08f
        val shield = Path().apply {
            moveTo(w * 0.50f, h * 0.12f)
            lineTo(w * 0.82f, h * 0.24f)
            cubicTo(w * 0.82f, h * 0.58f, w * 0.68f, h * 0.76f, w * 0.50f, h * 0.88f)
            cubicTo(w * 0.32f, h * 0.76f, w * 0.18f, h * 0.58f, w * 0.18f, h * 0.24f)
            close()
        }
        drawPath(shield, color = tint, style = Stroke(width = sw, join = StrokeJoin.Round))
        drawLine(tint, Offset(w * 0.36f, h * 0.50f), Offset(w * 0.46f, h * 0.60f), strokeWidth = sw * 0.9f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.46f, h * 0.60f), Offset(w * 0.65f, h * 0.39f), strokeWidth = sw * 0.9f, cap = StrokeCap.Round)
    }
}

@Composable
fun HourglassWavesIcon(
    modifier: Modifier = Modifier,
    tint: Color = BrassBright,
    waveTint: Color = SeafoamTeal,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = size.minDimension * 0.08f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Top & bottom brass caps
        drawLine(tint, Offset(w * 0.24f, h * 0.16f), Offset(w * 0.76f, h * 0.16f), strokeWidth = sw * 1.1f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.24f, h * 0.84f), Offset(w * 0.76f, h * 0.84f), strokeWidth = sw * 1.1f, cap = StrokeCap.Round)

        // Hourglass bulbs
        val glass = Path().apply {
            moveTo(w * 0.28f, h * 0.16f)
            lineTo(w * 0.72f, h * 0.16f)
            cubicTo(w * 0.72f, h * 0.40f, w * 0.56f, h * 0.46f, w * 0.50f, h * 0.50f)
            cubicTo(w * 0.56f, h * 0.54f, w * 0.72f, h * 0.60f, w * 0.72f, h * 0.84f)
            lineTo(w * 0.28f, h * 0.84f)
            cubicTo(w * 0.28f, h * 0.60f, w * 0.44f, h * 0.54f, w * 0.50f, h * 0.50f)
            cubicTo(w * 0.44f, h * 0.46f, w * 0.28f, h * 0.40f, w * 0.28f, h * 0.16f)
            close()
        }
        drawPath(glass, color = tint, style = stroke)

        // Gentle seafoam tide inside bottom bulb
        val sand = Path().apply {
            moveTo(w * 0.35f, h * 0.78f)
            cubicTo(w * 0.44f, h * 0.69f, w * 0.56f, h * 0.76f, w * 0.65f, h * 0.70f)
            lineTo(w * 0.67f, h * 0.80f)
            lineTo(w * 0.33f, h * 0.80f)
            close()
        }
        drawPath(sand, color = waveTint.copy(alpha = 0.75f))
    }
}
