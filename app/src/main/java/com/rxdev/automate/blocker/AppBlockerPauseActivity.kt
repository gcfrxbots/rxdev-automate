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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

private sealed interface PauseExitAction {
    data class OpenQuest(val quest: BlockerQuestItem) : PauseExitAction
    data object ContinueToApp : PauseExitAction
    data object CloseApp : PauseExitAction
}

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
        val timeSpentMs = intent?.getLongExtra(EXTRA_TIME_SPENT_MS, 0L) ?: 0L
        val isPreview = intent?.getBooleanExtra(EXTRA_IS_PREVIEW, false) ?: false

        setContent {
            RxDevPirateTheme {
                PauseScreenContent(
                    targetLabel = targetLabel,
                    pauseSeconds = pauseSeconds,
                    opensToday = opensToday,
                    timeSpentMs = timeSpentMs,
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
        const val EXTRA_TIME_SPENT_MS = "time_spent_ms"
        const val EXTRA_IS_PREVIEW = "is_preview"
    }
}

@Composable
private fun PauseScreenContent(
    targetLabel: String,
    pauseSeconds: Int,
    opensToday: Int,
    timeSpentMs: Long,
    isPreview: Boolean,
    onLeaveApp: () -> Unit,
    onContinueToApp: () -> Unit,
    onOpenQuest: (String?) -> Unit,
) {
    var remainingSec by remember(pauseSeconds) { mutableIntStateOf(pauseSeconds) }
    val ringProgress = remember { Animatable(0f) }
    var snapshot by remember { mutableStateOf(BlockerQuestSnapshot(installed = true)) }
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var exitAction by remember { mutableStateOf<PauseExitAction?>(null) }
    val exitAnim = remember { Animatable(0f) }

    val triggerExit: (PauseExitAction, () -> Unit) -> Unit = { action, onDone ->
        if (exitAction == null) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            exitAction = action
            scope.launch {
                exitAnim.snapTo(0f)
                exitAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
                )
                onDone()
            }
        }
    }

    val triggerQuestLaunch: (BlockerQuestItem?) -> Unit = { quest ->
        if (quest == null) {
            if (exitAction == null) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onOpenQuest(null)
            }
        } else {
            triggerExit(PauseExitAction.OpenQuest(quest)) { onOpenQuest(quest.id) }
        }
    }

    // Pressing Back plays the cute anchor drop animation and returns Home rather than bypassing the blocker.
    BackHandler(enabled = exitAction == null) {
        triggerExit(PauseExitAction.CloseApp) { onLeaveApp() }
    }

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

    // Breathing tide driven directly by countdown timer progress:
    // rises smoothly, slows gently across the crest (0.44..0.56), and rests at the bottom at 0s.
    val tideHeight = AppBlockerMath.computeBreathTide(ringProgress.value)
    val breathCueText = when {
        ringProgress.value >= 1f -> "Tide settled • ready when you are"
        ringProgress.value < 0.44f -> "Tide rising • breathe in..."
        ringProgress.value <= 0.56f -> "Hold gently at the crest..."
        else -> "Tide drifting out • breathe out..."
    }
    // Calm horizontal ripple only (never drives vertical tide height).
    val waveTransition = rememberInfiniteTransition(label = "waveRipple")
    val wavePhase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wavePhase",
    )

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

            // Rising / falling tide base Y — rests cleanly near bottom at 0f and rises high at 1f
            val baseY = h * (0.90f - tideHeight * 0.76f)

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

            // Back swell — noticeably lighter turquoise/cerulean for crisp contrast against dark sky
            drawTideLayer(
                offsetY = -26f,
                phase = -wavePhase * 0.8f,
                amp = 15f,
                freq = 1.4f,
                fill = Brush.verticalGradient(listOf(Color(0xFF2D8FA8).copy(alpha = 0.72f), Color(0xFF154E6B).copy(alpha = 0.94f))),
                crest = Color(0xFF8BEAF2).copy(alpha = 0.60f),
                sw = 2.8f,
            )
            // Mid bright seafoam tide
            drawTideLayer(
                offsetY = -4f,
                phase = wavePhase,
                amp = 17f,
                freq = 1.9f,
                fill = Brush.verticalGradient(listOf(Color(0xFF45B9CE).copy(alpha = 0.66f), Color(0xFF185874).copy(alpha = 0.96f))),
                crest = WaveFoam.copy(alpha = 0.90f),
                sw = 3.6f,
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

            // Front lighter teal wave
            drawTideLayer(
                offsetY = 26f,
                phase = wavePhase * 1.25f + 1.2f,
                amp = 14f,
                freq = 2.2f,
                fill = Brush.verticalGradient(listOf(Color(0xFF2B8BA6).copy(alpha = 0.82f), Color(0xFF0F3B52))),
                crest = Color(0xFF8BEAF2).copy(alpha = 0.72f),
                sw = 2.8f,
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
                        text = breathCueText,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = WaveFoam,
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            // Prominent centered daily attempts & time-spent stats pill above the Quest Log scroll
            val attemptsText = AppBlockerMath.formatAttemptsLabel(opensToday, targetLabel)
            val attemptsFontSize = when {
                attemptsText.length <= 28 -> 16.sp
                attemptsText.length <= 36 -> 14.5.sp
                attemptsText.length <= 44 -> 13.sp
                else -> 12.sp
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .graphicsLayer {
                        val p = exitAnim.value
                        if (exitAction != null) {
                            alpha = (1f - p * 1.15f).coerceIn(0f, 1f)
                            scaleX = 1f - p * 0.08f
                            scaleY = 1f - p * 0.08f
                        }
                    }
                    .clip(RoundedCornerShape(16.dp))
                    .background(SeaAbyss.copy(alpha = 0.62f))
                    .border(1.dp, BrassGold.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = attemptsText,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = attemptsFontSize,
                    color = ParchmentText,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = AppBlockerMath.formatTimeSpentLabel(timeSpentMs, targetLabel),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = WaveFoam,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(14.dp))

            // Compact, centered Pirate Map Quest Scroll sized cleanly for up to 8 scrollable quests
            PirateQuestScroll(
                snapshot = snapshot,
                onTapQuest = triggerQuestLaunch,
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .wrapContentHeight()
                    .heightIn(max = 370.dp)
                    .graphicsLayer {
                        val p = exitAnim.value
                        if (exitAction != null) {
                            alpha = (1f - p * 1.15f).coerceIn(0f, 1f)
                            scaleX = 1f - p * 0.08f
                            scaleY = 1f - p * 0.08f
                        }
                    },
            )

            Spacer(Modifier.weight(1f))

            // Bottom buttons: Leave immediately vs Wait/Continue
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { triggerExit(PauseExitAction.CloseApp) { onLeaveApp() } },
                    enabled = exitAction == null,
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
                    onClick = { triggerExit(PauseExitAction.ContinueToApp) { onContinueToApp() } },
                    enabled = remainingSec == 0 && exitAction == null,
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

        // Cute 700ms exit overlays tailored to each action
        when (val activeExit = exitAction) {
            is PauseExitAction.OpenQuest -> QuestLaunchBurstOverlay(
                questTitle = activeExit.quest.title,
                progress = exitAnim.value,
            )
            PauseExitAction.ContinueToApp -> ContinueSailBurstOverlay(
                targetLabel = targetLabel,
                progress = exitAnim.value,
            )
            PauseExitAction.CloseApp -> CloseAnchorBurstOverlay(
                progress = exitAnim.value,
            )
            null -> Unit
        }
    }
}

@Composable
private fun ContinueSailBurstOverlay(
    targetLabel: String,
    progress: Float,
) {
    val bgAlpha = (progress * 1.65f).coerceIn(0f, 0.70f)
    val textAlpha = ((progress - 0.14f) * 2.2f).coerceIn(0f, 1f)
    val popScale = if (progress < 0.3f) {
        0.72f + (progress / 0.3f) * 0.36f
    } else {
        1.08f - ((progress - 0.3f) / 0.7f) * 0.08f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SeaAbyss.copy(alpha = bgAlpha)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = center.x
            val cy = center.y - 36f
            val fade = (1f - (progress - 0.75f).coerceAtLeast(0f) * 1.8f).coerceIn(0f, 1f)

            // Warm golden sea-breeze glow halo behind the sailing ship
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(BrassBright.copy(alpha = 0.28f * fade), SeafoamTeal.copy(alpha = 0.14f * fade), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = size.minDimension * 0.44f,
                ),
                radius = size.minDimension * 0.44f,
                center = Offset(cx, cy),
            )

            // 3 flowing curved seafoam/turquoise wind ribbons sweeping left-to-right
            for (r in 0 until 3) {
                val ry = cy - 72f + r * 38f
                val startX = cx - w * 0.42f + progress * w * 0.16f + r * 24f
                val span = w * 0.56f
                val ribbonAlpha = ((0.35f + 0.45f * sin(progress * PI.toFloat())) * fade).coerceIn(0f, 0.85f)
                val ribbon = Path().apply {
                    moveTo(startX, ry)
                    cubicTo(
                        startX + span * 0.33f, ry - 26f + r * 8f,
                        startX + span * 0.66f, ry + 26f - r * 6f,
                        startX + span, ry - 4f,
                    )
                }
                drawPath(
                    path = ribbon,
                    color = if (r == 1) WaveFoam.copy(alpha = ribbonAlpha) else SeafoamTeal.copy(alpha = ribbonAlpha * 0.85f),
                    style = Stroke(width = if (r == 1) 5.5f else 3.5f, cap = StrokeCap.Round),
                )
            }

            // Cute pirate sailboat gliding left-to-right with billowing puffed sail
            val shipX = cx - w * 0.18f + progress * w * 0.36f
            val bob = sin(progress * PI.toFloat() * 3f) * 9f
            val shipY = cy + 20f - progress * 22f + bob
            val tilt = cos(progress * PI.toFloat() * 3f) * 6f

            // Expanding wake ripples trailing behind the hull
            for (k in 0 until 3) {
                val wakeP = ((progress - k * 0.12f) / 0.72f).coerceIn(0f, 1f)
                val wx = shipX - 36f - k * 34f
                val wy = shipY + 26f + k * 4f
                val wr = 14f + wakeP * 44f
                val wa = ((1f - wakeP) * 0.65f * fade).coerceIn(0f, 1f)
                drawArc(
                    color = WaveFoam.copy(alpha = wa),
                    startAngle = 15f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(wx - wr, wy - wr * 0.32f),
                    size = Size(wr * 2f, wr * 0.64f),
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round),
                )
            }

            rotate(degrees = tilt, pivot = Offset(shipX, shipY)) {
                val s = popScale
                // Mast
                drawLine(
                    color = BrassGold,
                    start = Offset(shipX, shipY + 4f),
                    end = Offset(shipX, shipY - 88f * s),
                    strokeWidth = 6f,
                    cap = StrokeCap.Round,
                )
                // Billowing puffed cream main sail (swells fuller with progress)
                val puff = (28f + progress * 22f) * s
                val mainSail = Path().apply {
                    moveTo(shipX - 6f * s, shipY - 78f * s)
                    cubicTo(
                        shipX + puff * 1.45f, shipY - 58f * s,
                        shipX + puff * 1.4f, shipY - 18f * s,
                        shipX - 8f * s, shipY - 6f * s,
                    )
                    cubicTo(
                        shipX + puff * 0.38f, shipY - 26f * s,
                        shipX + puff * 0.38f, shipY - 56f * s,
                        shipX - 6f * s, shipY - 78f * s,
                    )
                    close()
                }
                drawPath(mainSail, color = ParchmentText)
                drawPath(mainSail, color = BrassGold, style = Stroke(width = 3f, join = StrokeJoin.Round))

                // Little front jib sail
                val jib = Path().apply {
                    moveTo(shipX + 8f * s, shipY - 64f * s)
                    cubicTo(
                        shipX + 46f * s, shipY - 38f * s,
                        shipX + 54f * s, shipY - 14f * s,
                        shipX + 52f * s, shipY + 2f * s,
                    )
                    lineTo(shipX + 20f * s, shipY - 2f * s)
                    close()
                }
                drawPath(jib, color = WaveFoam.copy(alpha = 0.92f))
                drawPath(jib, color = SeafoamTeal, style = Stroke(width = 2.4f, join = StrokeJoin.Round))

                // Waving crimson pennant flag
                val waveTip = sin(progress * PI.toFloat() * 6f) * 6f
                val flag = Path().apply {
                    moveTo(shipX, shipY - 88f * s)
                    lineTo(shipX - 34f * s, shipY - 78f * s + waveTip)
                    lineTo(shipX, shipY - 69f * s)
                    close()
                }
                drawPath(flag, color = WaxCrimson)

                // Wooden hull + brass trim
                val hull = Path().apply {
                    moveTo(shipX - 58f * s, shipY + 2f * s)
                    lineTo(shipX + 62f * s, shipY + 2f * s)
                    cubicTo(
                        shipX + 48f * s, shipY + 34f * s,
                        shipX + 26f * s, shipY + 36f * s,
                        shipX - 42f * s, shipY + 34f * s,
                    )
                    close()
                }
                drawPath(hull, color = Color(0xFF6B4226))
                drawPath(hull, color = BrassBright, style = Stroke(width = 3.5f, join = StrokeJoin.Round))
                // Cute brass portholes
                for (pIdx in -1..1) {
                    drawCircle(
                        color = BrassBright,
                        radius = 4.2f * s,
                        center = Offset(shipX + pIdx * 20f * s, shipY + 18f * s),
                    )
                }
            }

            // 8 trailing golden & seafoam spray sparkles
            for (i in 0 until 8) {
                val lag = i * 0.08f
                val sp = ((progress - lag * 0.5f) / 0.85f).coerceIn(0f, 1f)
                val sx = shipX - 30f - sp * (60f + (i % 3) * 34f)
                val sy = shipY + (i - 3.5f) * 14f - sin(sp * PI.toFloat()) * 18f
                val sr = (8.5f * (1f - sp * 0.55f)).coerceAtLeast(2.5f)
                val spark = Path().apply {
                    moveTo(sx, sy - sr)
                    lineTo(sx + sr * 0.72f, sy)
                    lineTo(sx, sy + sr)
                    lineTo(sx - sr * 0.72f, sy)
                    close()
                }
                val col = if (i % 2 == 0) BrassBright else WaveFoam
                drawPath(spark, color = col.copy(alpha = ((1f - sp * 0.75f) * fade).coerceIn(0f, 1f)))
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .padding(top = 185.dp, start = 32.dp, end = 32.dp),
        ) {
            Text(
                text = "SETTING SAIL...",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = BrassBright.copy(alpha = textAlpha),
                letterSpacing = 1.5.sp,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Opening $targetLabel",
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = ParchmentText.copy(alpha = textAlpha),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CloseAnchorBurstOverlay(
    progress: Float,
) {
    val bgAlpha = (progress * 1.75f).coerceIn(0f, 0.74f)
    val textAlpha = ((progress - 0.16f) * 2.2f).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SeaAbyss.copy(alpha = bgAlpha)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = center.x
            val cy = center.y - 34f
            val restY = cy
            val startY = cy - 190f

            // Drop smoothly with gravity into place at 0.42f, then cute damped bounce settle
            val anchorY = if (progress <= 0.42f) {
                val u = progress / 0.42f
                startY + (restY - startY) * (u * u)
            } else {
                val v = (progress - 0.42f) / 0.58f
                restY - sin(v * PI.toFloat() * 2.2f) * exp(-3.8f * v) * 28f
            }

            val impactP = ((progress - 0.36f) / 0.64f).coerceIn(0f, 1f)
            val splashAlpha = ((1f - impactP * 0.85f) * if (progress >= 0.36f) 1f else 0f).coerceIn(0f, 1f)

            // Warm subtle safe-harbor glow behind the anchor
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(SeafoamTeal.copy(alpha = 0.28f * progress), BrassGold.copy(alpha = 0.14f * progress), Color.Transparent),
                    center = Offset(cx, restY + 6f),
                    radius = size.minDimension * 0.38f,
                ),
                radius = size.minDimension * 0.38f,
                center = Offset(cx, restY + 6f),
            )

            // 2 concentric seafoam & brass splash rings expanding on landing
            if (progress >= 0.36f) {
                val r1 = 24f + impactP * (size.minDimension * 0.34f)
                drawCircle(
                    color = WaveFoam.copy(alpha = splashAlpha * 0.90f),
                    radius = r1,
                    center = Offset(cx, restY + 40f),
                    style = Stroke(width = (9f * (1f - impactP * 0.6f)).coerceAtLeast(2f)),
                )
                val r2 = 12f + impactP * (size.minDimension * 0.25f)
                drawCircle(
                    color = BrassBright.copy(alpha = splashAlpha * 0.72f),
                    radius = r2,
                    center = Offset(cx, restY + 40f),
                    style = Stroke(width = 4f),
                )
            }

            // Cute bold brass pirate anchor
            val s = 1.05f
            val sw = 10f * s
            // Top rope line briefly fading as anchor drops
            drawLine(
                color = ParchmentText.copy(alpha = 0.35f * (1f - progress * 0.55f)),
                start = Offset(cx, 0f),
                end = Offset(cx, anchorY - 56f * s),
                strokeWidth = 3.5f,
                cap = StrokeCap.Round,
            )
            // Shackle ring
            drawCircle(
                color = BrassBright,
                radius = 14f * s,
                center = Offset(cx, anchorY - 46f * s),
                style = Stroke(width = 6f * s),
            )
            // Vertical shank
            drawLine(
                color = BrassGold,
                start = Offset(cx, anchorY - 32f * s),
                end = Offset(cx, anchorY + 46f * s),
                strokeWidth = sw,
                cap = StrokeCap.Round,
            )
            // Horizontal crossbar + end balls
            drawLine(
                color = BrassBright,
                start = Offset(cx - 32f * s, anchorY - 12f * s),
                end = Offset(cx + 32f * s, anchorY - 12f * s),
                strokeWidth = 8.5f * s,
                cap = StrokeCap.Round,
            )
            drawCircle(BrassBright, radius = 6f * s, center = Offset(cx - 34f * s, anchorY - 12f * s))
            drawCircle(BrassBright, radius = 6f * s, center = Offset(cx + 34f * s, anchorY - 12f * s))
            // Curved anchor arms (smiling U shape)
            val arms = Path().apply {
                moveTo(cx - 46f * s, anchorY + 12f * s)
                cubicTo(
                    cx - 44f * s, anchorY + 56f * s,
                    cx + 44f * s, anchorY + 56f * s,
                    cx + 46f * s, anchorY + 12f * s,
                )
            }
            drawPath(
                path = arms,
                color = BrassGold,
                style = Stroke(width = sw, cap = StrokeCap.Round),
            )
            drawPath(
                path = arms,
                color = WaveFoam.copy(alpha = 0.35f),
                style = Stroke(width = 2.5f, cap = StrokeCap.Round),
            )
            // Left fluke arrow tip
            val leftFluke = Path().apply {
                moveTo(cx - 46f * s, anchorY - 4f * s)
                lineTo(cx - 60f * s, anchorY + 20f * s)
                lineTo(cx - 33f * s, anchorY + 18f * s)
                close()
            }
            drawPath(leftFluke, color = BrassBright)
            // Right fluke arrow tip
            val rightFluke = Path().apply {
                moveTo(cx + 46f * s, anchorY - 4f * s)
                lineTo(cx + 60f * s, anchorY + 20f * s)
                lineTo(cx + 33f * s, anchorY + 18f * s)
                close()
            }
            drawPath(rightFluke, color = BrassBright)

            // 10 arcing seafoam splash droplets & diamond sparkles radiating on impact
            if (progress >= 0.36f) {
                for (i in 0 until 10) {
                    val angle = (-PI * 0.92 + i * (PI * 0.84 / 9.0)).toFloat()
                    val speed = if (i % 2 == 0) 138f else 98f
                    val dx = cos(angle) * speed * impactP
                    val dy = sin(angle) * speed * impactP + impactP * impactP * 68f
                    val px = cx + dx
                    val py = restY + 34f + dy
                    val r = (9.5f * (1f - impactP * 0.55f)).coerceAtLeast(2.8f)
                    if (i % 2 == 0) {
                        val spark = Path().apply {
                            moveTo(px, py - r)
                            lineTo(px + r * 0.72f, py)
                            lineTo(px, py + r)
                            lineTo(px - r * 0.72f, py)
                            close()
                        }
                        drawPath(spark, color = (if (i % 4 == 0) BrassBright else WaveFoam).copy(alpha = splashAlpha))
                    } else {
                        drawCircle(color = SeafoamTeal.copy(alpha = splashAlpha), radius = r * 0.78f, center = Offset(px, py))
                    }
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .padding(top = 185.dp, start = 32.dp, end = 32.dp),
        ) {
            Text(
                text = "ANCHOR DROPPED!",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = SeafoamTeal.copy(alpha = textAlpha),
                letterSpacing = 1.5.sp,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Staying on course",
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = ParchmentText.copy(alpha = textAlpha),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun QuestLaunchBurstOverlay(
    questTitle: String,
    progress: Float,
) {
    val bgAlpha = (progress * 1.8f).coerceIn(0f, 0.72f)
    val diamondScale = if (progress < 0.45f) {
        0.3f + (progress / 0.45f) * 1.05f
    } else {
        1.35f - ((progress - 0.45f) / 0.55f) * 0.18f
    }
    val textAlpha = ((progress - 0.18f) * 2.2f).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SeaAbyss.copy(alpha = bgAlpha)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = center
            val maxR = size.minDimension * 0.42f

            // Expanding golden compass ring
            val ringR = 26f + maxR * progress
            val ringAlpha = (1f - progress * 0.85f).coerceIn(0f, 1f)
            drawCircle(
                color = BrassBright.copy(alpha = ringAlpha),
                radius = ringR,
                center = c,
                style = Stroke(width = (10f * (1f - progress * 0.6f)).coerceAtLeast(2f)),
            )
            // Secondary seafoam ripple
            val ring2R = 14f + maxR * 0.72f * progress
            drawCircle(
                color = WaveFoam.copy(alpha = ringAlpha * 0.65f),
                radius = ring2R,
                center = c,
                style = Stroke(width = 3.5f),
            )

            // 12 radiant burst diamond sparkles
            for (i in 0 until 12) {
                val angle = i * (2.0 * PI / 12.0) + progress * 0.35
                val dist = 36f + (maxR * 0.92f) * (0.15f + 0.85f * progress) * if (i % 2 == 0) 1f else 0.72f
                val px = c.x + (cos(angle) * dist).toFloat()
                val py = c.y + (sin(angle) * dist).toFloat()
                val r = (11f * (1f - progress * 0.55f)).coerceAtLeast(3f)
                val spark = Path().apply {
                    moveTo(px, py - r)
                    lineTo(px + r * 0.7f, py)
                    lineTo(px, py + r)
                    lineTo(px - r * 0.7f, py)
                    close()
                }
                val col = if (i % 3 == 0) WaxCrimson else if (i % 2 == 0) BrassBright else WaveFoam
                drawPath(spark, color = col.copy(alpha = ringAlpha))
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .padding(horizontal = 32.dp)
                .scale(diamondScale),
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .graphicsLayer { rotationZ = (1f - progress) * -180f },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val p = Path().apply {
                        moveTo(w / 2f, 2f)
                        lineTo(w - 2f, h / 2f)
                        lineTo(w / 2f, h - 2f)
                        lineTo(2f, h / 2f)
                        close()
                    }
                    drawPath(p, color = Color.White)
                    drawPath(p, color = WaxCrimson, style = Stroke(width = 7f))
                    drawPath(p, color = BrassBright, style = Stroke(width = 2.5f))
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Charting course...",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = BrassBright.copy(alpha = textAlpha),
                letterSpacing = 1.4.sp,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = questTitle,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = ParchmentText.copy(alpha = textAlpha),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PirateQuestScroll(
    snapshot: BlockerQuestSnapshot,
    onTapQuest: (BlockerQuestItem?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top wooden scroll roller with brass end caps
        ScrollRollerCap()

        // Parchment map body — sized tightly to content up to max height
        Box(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .wrapContentHeight()
                .shadow(10.dp, RoundedCornerShape(4.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(ScrollPaperLight, ScrollPaperMid, ScrollPaperLight, ScrollPaperDark.copy(alpha = 0.85f)),
                    ),
                )
                .border(1.5.dp, ScrollWood.copy(alpha = 0.55f)),
        ) {
            // Subtle compass rose watermark only (no dotted line)
            Canvas(modifier = Modifier.matchParentSize()) {
                val cx = size.width * 0.88f
                val cy = size.height * 0.17f
                val r = 24f
                drawCircle(ScrollInkMuted.copy(alpha = 0.12f), radius = r, center = Offset(cx, cy), style = Stroke(2f))
                drawLine(ScrollInkMuted.copy(alpha = 0.12f), Offset(cx, cy - r * 1.2f), Offset(cx, cy + r * 1.2f), strokeWidth = 2f)
                drawLine(ScrollInkMuted.copy(alpha = 0.12f), Offset(cx - r * 1.2f, cy), Offset(cx + r * 1.2f, cy), strokeWidth = 2f)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                // Header with wax seal dot — clean "Quest Log" title
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(WaxCrimson)
                            .border(1.4.dp, BrassGold, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        QuestDiamondMarker(isActive = true, sizeDp = 9f)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Quest Log",
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = ScrollInk,
                    )
                }

                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(ScrollInkMuted.copy(alpha = 0.28f)),
                )
                Spacer(Modifier.height(7.dp))

                if (!snapshot.available) {
                    Text(
                        text = snapshot.statusMessage ?: "Loading your quests...",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScrollInkMuted,
                        modifier = Modifier.padding(vertical = 8.dp),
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
                            letterSpacing = 0.9.sp,
                        )
                        Spacer(Modifier.height(3.dp))
                        ParchmentQuestRow(
                            quest = active,
                            isActive = true,
                            onClick = { onTapQuest(active) },
                        )
                        Spacer(Modifier.height(7.dp))
                    }

                    Text(
                        "UP NEXT",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = ScrollInkMuted,
                        letterSpacing = 0.9.sp,
                    )
                    Spacer(Modifier.height(3.dp))

                    if (snapshot.topQuests.isEmpty()) {
                        Text(
                            "No upcoming quests on your map right now.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScrollInkMuted,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    } else {
                        snapshot.topQuests.forEachIndexed { idx, quest ->
                            ParchmentQuestRow(
                                quest = quest,
                                isActive = false,
                                onClick = { onTapQuest(quest) },
                            )
                            if (idx < snapshot.topQuests.lastIndex) {
                                Spacer(Modifier.height(4.dp))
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
            .height(14.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Wooden bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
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
                .size(width = 14.dp, height = 14.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Brush.verticalGradient(listOf(BrassBright, BrassGold, BrassBorder)))
                .border(1.dp, ScrollWoodDark, RoundedCornerShape(4.dp)),
        )
        // Right brass cap
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(width = 14.dp, height = 14.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Brush.verticalGradient(listOf(BrassBright, BrassGold, BrassBorder)))
                .border(1.dp, ScrollWoodDark, RoundedCornerShape(4.dp)),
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
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (isActive) WaxCrimson.copy(alpha = 0.11f)
                else ScrollInkMuted.copy(alpha = 0.08f),
            )
            .border(
                width = if (isActive) 1.3.dp else 0.9.dp,
                color = if (isActive) WaxCrimson.copy(alpha = 0.65f) else ScrollInkMuted.copy(alpha = 0.25f),
                shape = RoundedCornerShape(9.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QuestDiamondMarker(isActive = isActive, sizeDp = 14f)
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = quest.title,
                fontFamily = FontFamily.Serif,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = if (isActive) 13.5.sp else 12.5.sp,
                lineHeight = 16.sp,
                color = ScrollInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildList {
                if (quest.dueLabel.isNotBlank()) add(quest.dueLabel)
                if (quest.locationLabel.isNotBlank()) add(quest.locationLabel)
            }.joinToString(" • ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    fontSize = 10.5.sp,
                    color = ScrollInkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = "›",
            fontSize = 18.sp,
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
