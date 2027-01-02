package com.rxdev.automate.blocker

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.rxdev.automate.AutomateApplication
import com.rxdev.automate.darker.DarkerAccessibilityService
import com.rxdev.automate.ui.BrassBorder
import com.rxdev.automate.ui.BrassBright
import com.rxdev.automate.ui.BrassGold
import com.rxdev.automate.ui.ParchmentText
import com.rxdev.automate.ui.RxDevPirateTheme
import com.rxdev.automate.ui.SeaAbyss
import com.rxdev.automate.ui.SeaDeep
import com.rxdev.automate.ui.SeafoamTeal
import com.rxdev.automate.ui.WaveFoam
import com.rxdev.automate.ui.WaxCrimson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val ScrollPaperLight = Color(0xFFF3E4C2)
private val ScrollPaperMid = Color(0xFFE5CE9F)
private val ScrollPaperDark = Color(0xFFCFA970)
private val ScrollInk = Color(0xFF2B1D12)
private val ScrollInkMuted = Color(0xFF6B4E33)
private val ScrollWood = Color(0xFF5A371E)
private val ScrollWoodDark = Color(0xFF3A2110)

/**
 * Full-screen ScreenZen-style pause screen with an animated breathing ocean tide and a
 * playful pirate-map scroll displaying the active quest + top 5 chronological quests
 * from Clairvoyance. Tapping any quest opens it directly inside Clairvoyance.
 */
class AppBlockerPauseActivity : ComponentActivity() {
    private val app by lazy { application as AutomateApplication }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val targetPackage = intent?.getStringExtra(EXTRA_TARGET_PACKAGE).orEmpty()
        val targetLabel = intent?.getStringExtra(EXTRA_TARGET_LABEL)
            ?.takeIf { it.isNotBlank() }
            ?: if (targetPackage.isNotBlank()) app.appBlockerController.getAppLabel(targetPackage) else "this app"
        val pauseSeconds = (intent?.getIntExtra(EXTRA_PAUSE_SECONDS, AppBlockerMath.DEFAULT_PAUSE_SECONDS)
            ?: AppBlockerMath.DEFAULT_PAUSE_SECONDS).coerceIn(1, 120)
        val opensToday = intent?.getIntExtra(EXTRA_OPENS_TODAY, 1) ?: 1
        val isPreview = intent?.getBooleanExtra(EXTRA_IS_PREVIEW, false) ?: false

        setContent {
            RxDevPirateTheme {
                PauseScreenContent(
                    targetLabel = targetLabel,
                    pauseSeconds = pauseSeconds,
                    opensToday = opensToday,
                    isPreview = isPreview,
                    onLeaveApp = {
                        if (!isPreview) {
                            app.appBlockerController.recordResisted(targetPackage)
                            goHome()
                        }
                        finish()
                    },
                    onContinueToApp = {
                        if (!isPreview && targetPackage.isNotBlank()) {
                            app.appBlockerController.onCountdownCompleted(targetPackage)
                        }
                        finish()
                        @Suppress("DEPRECATION")
                        overridePendingTransition(0, 0)
                    },
                    onOpenQuest = { questId ->
                        if (!isPreview) {
                            app.appBlockerController.recordResisted(targetPackage)
                        }
                        ClairvoyanceQuestBridge.openQuestInClairvoyance(this, questId)
                        finish()
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        DarkerAccessibilityService.dismissBlockerShield()
    }

    private fun goHome() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { startActivity(homeIntent) }
    }

    companion object {
        const val EXTRA_TARGET_PACKAGE = "target_package"
        const val EXTRA_TARGET_LABEL = "target_label"
        const val EXTRA_PAUSE_SECONDS = "pause_seconds"
        const val EXTRA_OPENS_TODAY = "opens_today"
        const val EXTRA_IS_PREVIEW = "is_preview"
    }
}

@Composable
private fun PauseScreenContent(
    targetLabel: String,
    pauseSeconds: Int,
    opensToday: Int,
    isPreview: Boolean,
    onLeaveApp: () -> Unit,
    onContinueToApp: () -> Unit,
    onOpenQuest: (String?) -> Unit,
) {
    // Pressing Back always sends the user back Home rather than bypassing the blocker.
    BackHandler(enabled = true) { onLeaveApp() }

    var remainingSec by remember(pauseSeconds) { mutableIntStateOf(pauseSeconds) }
    val ringProgress = remember { Animatable(0f) }
    var snapshot by remember { mutableStateOf(BlockerQuestSnapshot(installed = true)) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(context) {
        snapshot = withContext(Dispatchers.IO) {
            ClairvoyanceQuestBridge.fetchSnapshot(context)
        }
    }

    LaunchedEffect(pauseSeconds) {
        ringProgress.snapTo(0f)
        ringProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = pauseSeconds * 1000, easing = LinearEasing),
        )
    }

    LaunchedEffect(pauseSeconds) {
        remainingSec = pauseSeconds
        while (remainingSec > 0) {
            delay(1000L)
            remainingSec = (remainingSec - 1).coerceAtLeast(0)
        }
    }

    // Breathing tide animation: 4s slow rise (inhale) + 4s gentle fall (exhale)
    val breathTransition = rememberInfiniteTransition(label = "breathingTide")
    val tideHeight by breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "tideLevel",
    )
    val breathClock by breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "breathClock",
    )
    val wavePhase by breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wavePhase",
    )
    val isInhaling = breathClock < 1f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(SeaAbyss, SeaDeep, Color(0xFF0E2940)),
                ),
            ),
    ) {
        // Full-screen animated rising & receding ocean tide
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Soft twinkling stars above the tide
            val stars = listOf(
                0.12f to 0.08f, 0.28f to 0.14f, 0.45f to 0.06f,
                0.68f to 0.11f, 0.84f to 0.07f, 0.91f to 0.18f,
                0.18f to 0.24f, 0.77f to 0.25f,
            )
            stars.forEachIndexed { idx, (xf, yf) ->
                val pulse = 0.28f + 0.52f * ((sin(wavePhase + idx * 1.3f) + 1f) * 0.5f)
                drawCircle(ParchmentText.copy(alpha = pulse * 0.65f), radius = 2.6f, center = Offset(w * xf, h * yf))
            }

            // Moon glow reacting subtly to breath
            val moonCenter = Offset(w * 0.82f, h * 0.13f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(BrassBright.copy(alpha = 0.18f + tideHeight * 0.14f), Color.Transparent),
                    center = moonCenter,
                    radius = w * 0.38f,
                ),
                radius = w * 0.38f,
                center = moonCenter,
            )
            drawCircle(ParchmentText.copy(alpha = 0.88f), radius = 26f, center = moonCenter)
            drawCircle(Color(0xFF0A1A2B), radius = 22f, center = Offset(moonCenter.x + 11f, moonCenter.y - 5f))

            // Rising / falling tide base Y (moves slowly between lower 22% and upper 58% of screen)
            val baseY = h * (0.78f - tideHeight * 0.36f)

            fun drawTideLayer(offsetY: Float, phase: Float, amp: Float, freq: Float, fill: Brush, crest: Color, sw: Float) {
                val path = Path().apply {
                    moveTo(0f, h)
                    var x = 0f
                    while (x <= w + 12f) {
                        val y = baseY + offsetY + sin((x / w) * freq * 2f * PI.toFloat() + phase) * amp
                        lineTo(x, y)
                        x += 12f
                    }
                    lineTo(w, h)
                    close()
                }
                drawPath(path, brush = fill)
                val crestPath = Path().apply {
                    var x = 0f
                    while (x <= w + 12f) {
                        val y = baseY + offsetY + sin((x / w) * freq * 2f * PI.toFloat() + phase) * amp
                        if (x == 0f) moveTo(x, y) else lineTo(x, y)
                        x += 12f
                    }
                }
                drawPath(crestPath, color = crest, style = Stroke(width = sw, cap = StrokeCap.Round))
            }

            // Back swell
            drawTideLayer(
                offsetY = -28f,
                phase = -wavePhase * 0.8f,
                amp = 16f,
                freq = 1.4f,
                fill = Brush.verticalGradient(listOf(Color(0xFF1A586E).copy(alpha = 0.55f), Color(0xFF0B2538).copy(alpha = 0.90f))),
                crest = BrassGold.copy(alpha = 0.30f),
                sw = 2.5f,
            )
            // Mid seafoam tide
            drawTideLayer(
                offsetY = -4f,
                phase = wavePhase,
                amp = 18f,
                freq = 1.9f,
                fill = Brush.verticalGradient(listOf(SeafoamTeal.copy(alpha = 0.42f), Color(0xFF0A2438).copy(alpha = 0.95f))),
                crest = WaveFoam.copy(alpha = 0.60f),
                sw = 3.2f,
            )

            // Cute tiny paper-pirate boat gently riding the crest
            val boatX = w * 0.19f
            val boatY = baseY - 10f + sin((boatX / w) * 1.9f * 2f * PI.toFloat() + wavePhase) * 18f
            val boatTilt = cos((boatX / w) * 1.9f * 2f * PI.toFloat() + wavePhase) * 9f
            rotate(degrees = boatTilt, pivot = Offset(boatX, boatY)) {
                val hull = Path().apply {
                    moveTo(boatX - 24f, boatY - 2f)
                    lineTo(boatX + 24f, boatY - 2f)
                    lineTo(boatX + 16f, boatY + 10f)
                    lineTo(boatX - 16f, boatY + 10f)
                    close()
                }
                drawPath(hull, color = Color(0xFF6B4226))
                drawPath(hull, color = BrassGold, style = Stroke(width = 2.4f, join = StrokeJoin.Round))
                drawLine(BrassGold, Offset(boatX, boatY - 2f), Offset(boatX, boatY - 32f), strokeWidth = 2.6f, cap = StrokeCap.Round)
                val sail = Path().apply {
                    moveTo(boatX, boatY - 28f)
                    cubicTo(boatX + 18f, boatY - 22f, boatX + 18f, boatY - 10f, boatX + 10f, boatY - 6f)
                    lineTo(boatX, boatY - 6f)
                    close()
                }
                drawPath(sail, color = ParchmentText.copy(alpha = 0.90f))
                val flag = Path().apply {
                    moveTo(boatX, boatY - 32f)
                    lineTo(boatX - 14f, boatY - 28f + sin(wavePhase * 2f) * 2.5f)
                    lineTo(boatX, boatY - 24f)
                    close()
                }
                drawPath(flag, color = WaxCrimson)
            }

            // Front calm deep wave
            drawTideLayer(
                offsetY = 26f,
                phase = wavePhase * 1.25f + 1.2f,
                amp = 14f,
                freq = 2.2f,
                fill = Brush.verticalGradient(listOf(Color(0xFF13485E).copy(alpha = 0.72f), SeaAbyss)),
                crest = SeafoamTeal.copy(alpha = 0.55f),
                sw = 2.6f,
            )

            // Sparkling seafoam dots
            for (i in 0 until 6) {
                val xf = 0.08f + i * 0.165f
                val x = w * xf
                val y = baseY - 4f + sin(xf * 1.9f * 2f * PI.toFloat() + wavePhase) * 18f
                val a = 0.25f + 0.55f * ((sin(wavePhase * 1.4f + i * 1.1f) + 1f) * 0.5f)
                drawCircle(WaveFoam.copy(alpha = a), radius = 3.2f, center = Offset(x, y))
            }
        }

        // Foreground content: Breathing header + Pirate Map Quest Scroll + Action buttons
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (isPreview) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(BrassGold.copy(alpha = 0.20f))
                        .border(1.dp, BrassGold.copy(alpha = 0.7f), RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 3.dp),
                ) {
                    Text(
                        "PREVIEW",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = BrassBright,
                        letterSpacing = 1.2.sp,
                    )
                }
                Spacer(Modifier.height(6.dp))
            }

            // Countdown ring + "Take a breath"
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(66.dp)) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val sw = 6.dp.toPx()
                        drawCircle(
                            color = ParchmentText.copy(alpha = 0.20f),
                            style = Stroke(width = sw),
                        )
                        drawArc(
                            color = if (remainingSec == 0) SeafoamTeal else BrassBright,
                            startAngle = -90f,
                            sweepAngle = 360f * ringProgress.value,
                            useCenter = false,
                            style = Stroke(width = sw, cap = StrokeCap.Round),
                        )
                    }
                    Text(
                        text = if (remainingSec > 0) "${remainingSec}s" else "OK",
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = if (remainingSec == 0) SeafoamTeal else ParchmentText,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(
                        text = "Take a breath",
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 27.sp,
                        color = ParchmentText,
                    )
                    Text(
                        text = if (isInhaling) "Tide rising • breathe in..." else "Tide drifting out • breathe out...",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = WaveFoam,
                    )
                    Text(
                        text = if (opensToday <= 1) "Paused before opening $targetLabel"
                        else "$targetLabel • attempt #$opensToday today",
                        style = MaterialTheme.typography.labelSmall,
                        color = ParchmentText.copy(alpha = 0.72f),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Playful Pirate Map / Scroll window showing Clairvoyance active quest + top 5 chronological quests
            PirateQuestScroll(
                snapshot = snapshot,
                onTapQuest = { qId -> onOpenQuest(qId) },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )

            Spacer(Modifier.height(14.dp))

            // Bottom buttons: Leave immediately vs Wait/Continue
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onLeaveApp,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BrassGold,
                        contentColor = SeaAbyss,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1.15f)
                        .height(50.dp),
                ) {
                    Text(
                        text = "Close $targetLabel",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = onContinueToApp,
                    enabled = remainingSec == 0,
                    border = BorderStroke(
                        1.2.dp,
                        if (remainingSec == 0) SeafoamTeal else ParchmentText.copy(alpha = 0.30f),
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp),
                ) {
                    Text(
                        text = if (remainingSec > 0) "Wait ${remainingSec}s..." else "Continue",
                        fontWeight = FontWeight.SemiBold,
                        color = if (remainingSec == 0) WaveFoam else ParchmentText.copy(alpha = 0.55f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun PirateQuestScroll(
    snapshot: BlockerQuestSnapshot,
    onTapQuest: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top wooden scroll roller with brass end caps
        ScrollRollerCap()

        // Parchment map body
        Box(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .weight(1f)
                .shadow(10.dp, RoundedCornerShape(4.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(ScrollPaperLight, ScrollPaperMid, ScrollPaperLight, ScrollPaperDark.copy(alpha = 0.85f)),
                    ),
                )
                .border(1.5.dp, ScrollWood.copy(alpha = 0.55f)),
        ) {
            // Subtle pirate map watermark: dotted route trail + tiny compass rose
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val route = Path().apply {
                    moveTo(w * 0.08f, h * 0.18f)
                    cubicTo(w * 0.42f, h * 0.25f, w * 0.15f, h * 0.62f, w * 0.78f, h * 0.78f)
                    cubicTo(w * 0.88f, h * 0.82f, w * 0.90f, h * 0.88f, w * 0.84f, h * 0.92f)
                }
                drawPath(
                    route,
                    color = ScrollInkMuted.copy(alpha = 0.18f),
                    style = Stroke(
                        width = 3f,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f)),
                    ),
                )
                // Compass rose watermark bottom-right
                val cx = w * 0.84f
                val cy = h * 0.16f
                val r = 28f
                drawCircle(ScrollInkMuted.copy(alpha = 0.14f), radius = r, center = Offset(cx, cy), style = Stroke(2f))
                drawLine(ScrollInkMuted.copy(alpha = 0.14f), Offset(cx, cy - r * 1.2f), Offset(cx, cy + r * 1.2f), strokeWidth = 2f)
                drawLine(ScrollInkMuted.copy(alpha = 0.14f), Offset(cx - r * 1.2f, cy), Offset(cx + r * 1.2f, cy), strokeWidth = 2f)
                // Tiny crimson X at end of dotted route
                val xx = w * 0.84f
                val xy = h * 0.92f
                drawLine(WaxCrimson.copy(alpha = 0.30f), Offset(xx - 8f, xy - 8f), Offset(xx + 8f, xy + 8f), strokeWidth = 3f, cap = StrokeCap.Round)
                drawLine(WaxCrimson.copy(alpha = 0.30f), Offset(xx + 8f, xy - 8f), Offset(xx - 8f, xy + 8f), strokeWidth = 3f, cap = StrokeCap.Round)
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                // Header with wax seal dot
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(WaxCrimson)
                                .border(1.5.dp, BrassGold, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            QuestDiamondMarker(isActive = true, sizeDp = 10f)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Clairvoyance Quest Log",
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = ScrollInk,
                        )
                    }
                    Text(
                        "Tap a quest",
                        style = MaterialTheme.typography.labelSmall,
                        color = ScrollInkMuted,
                        fontWeight = FontWeight.Medium,
                    )
                }

                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(ScrollInkMuted.copy(alpha = 0.30f)),
                )
                Spacer(Modifier.height(10.dp))

                if (!snapshot.available) {
                    Text(
                        text = snapshot.statusMessage ?: "Loading your quests...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScrollInkMuted,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                    if (snapshot.installed) {
                        OutlinedButton(
                            onClick = { onTapQuest(null) },
                            border = BorderStroke(1.dp, ScrollWood.copy(alpha = 0.6f)),
                        ) {
                            Text("Open Clairvoyance", color = ScrollInk, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    snapshot.activeQuest?.let { active ->
                        Text(
                            "ACTIVE QUEST",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = WaxCrimson,
                            letterSpacing = 1.sp,
                        )
                        Spacer(Modifier.height(4.dp))
                        ParchmentQuestRow(
                            quest = active,
                            isActive = true,
                            onClick = { onTapQuest(active.id) },
                        )
                        Spacer(Modifier.height(10.dp))
                    }

                    Text(
                        "UP NEXT",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = ScrollInkMuted,
                        letterSpacing = 1.sp,
                    )
                    Spacer(Modifier.height(4.dp))

                    if (snapshot.topQuests.isEmpty()) {
                        Text(
                            "No upcoming quests on your map right now.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScrollInkMuted,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                    } else {
                        snapshot.topQuests.forEachIndexed { idx, quest ->
                            ParchmentQuestRow(
                                quest = quest,
                                isActive = false,
                                onClick = { onTapQuest(quest.id) },
                            )
                            if (idx < snapshot.topQuests.lastIndex) {
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    }
                }
            }
        }

        // Bottom wooden scroll roller with brass end caps
        ScrollRollerCap()
    }
}

@Composable
private fun ScrollRollerCap() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Wooden bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(13.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF7D4E2B), ScrollWood, ScrollWoodDark),
                    ),
                )
                .border(1.dp, ScrollWoodDark, RoundedCornerShape(50)),
        )
        // Left brass cap
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(width = 16.dp, height = 18.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Brush.verticalGradient(listOf(BrassBright, BrassGold, BrassBorder)))
                .border(1.dp, ScrollWoodDark, RoundedCornerShape(5.dp)),
        )
        // Right brass cap
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(width = 16.dp, height = 18.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Brush.verticalGradient(listOf(BrassBright, BrassGold, BrassBorder)))
                .border(1.dp, ScrollWoodDark, RoundedCornerShape(5.dp)),
        )
    }
}

@Composable
private fun ParchmentQuestRow(
    quest: BlockerQuestItem,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isActive) WaxCrimson.copy(alpha = 0.11f)
                else ScrollInkMuted.copy(alpha = 0.08f),
            )
            .border(
                width = if (isActive) 1.3.dp else 0.9.dp,
                color = if (isActive) WaxCrimson.copy(alpha = 0.65f) else ScrollInkMuted.copy(alpha = 0.25f),
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QuestDiamondMarker(isActive = isActive, sizeDp = 16f)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = quest.title,
                fontFamily = FontFamily.Serif,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = if (isActive) 15.sp else 14.sp,
                color = ScrollInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildList {
                if (quest.dueLabel.isNotBlank()) add(quest.dueLabel)
                if (quest.locationLabel.isNotBlank()) add(quest.locationLabel)
            }.joinToString(" • ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = ScrollInkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = "›",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = if (isActive) WaxCrimson else ScrollInkMuted,
        )
    }
}

@Composable
private fun QuestDiamondMarker(
    isActive: Boolean,
    sizeDp: Float,
) {
    Canvas(modifier = Modifier.size(sizeDp.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w / 2f, 0f)
            lineTo(w, h / 2f)
            lineTo(w / 2f, h)
            lineTo(0f, h / 2f)
            close()
        }
        if (isActive) {
            drawPath(path, color = Color.White)
            drawPath(path, color = WaxCrimson, style = Stroke(width = w * 0.22f))
        } else {
            drawPath(path, color = ScrollPaperLight)
            drawPath(path, color = ScrollWood.copy(alpha = 0.75f), style = Stroke(width = w * 0.16f))
        }
    }
}
