package com.rxdev.automate.ui

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rxdev.automate.AutomateApplication
import com.rxdev.automate.darker.DarkerDimmerController
import com.rxdev.automate.darker.DarkerMath
import com.rxdev.automate.darker.DarkerStatus
import com.rxdev.automate.blocker.AppBlockerController
import com.rxdev.automate.blocker.AppBlockerUiState
import com.rxdev.automate.darker.DarkerUiState
import com.rxdev.automate.system.HyperOsHelper
import com.rxdev.automate.update.AutomateUpdateUiState
import com.rxdev.automate.update.UpdateManager
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

private enum class MainTab { AUTOMATIONS, SETTINGS }
private enum class AutomationDetail { NONE, DARKER, APP_BLOCKER }

class MainActivity : ComponentActivity() {
    private var openDarkerTrigger by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as AutomateApplication
        val openDarker = shouldOpenDarker(intent)

        setContent {
            RxDevPirateTheme {
                RxDevAutomateApp(
                    initialOpenDarker = openDarker,
                    externalOpenDarker = openDarkerTrigger,
                    onConsumeExternalOpenDarker = { openDarkerTrigger = false },
                    darkerController = app.darkerController,
                    appBlockerController = app.appBlockerController,
                    updateManager = app.updateManager,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (shouldOpenDarker(intent)) {
            openDarkerTrigger = true
        }
    }

    private fun shouldOpenDarker(intent: Intent?): Boolean {
        if (intent == null) return false
        return intent.getStringExtra(EXTRA_OPEN_AUTOMATION) == AUTOMATION_DARKER ||
            intent.action == "android.service.quicksettings.action.QS_TILE_PREFERENCES"
    }

    companion object {
        const val EXTRA_OPEN_AUTOMATION = "open_automation"
        const val AUTOMATION_DARKER = "darker"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RxDevAutomateApp(
    initialOpenDarker: Boolean,
    externalOpenDarker: Boolean,
    onConsumeExternalOpenDarker: () -> Unit,
    darkerController: DarkerDimmerController,
    appBlockerController: AppBlockerController,
    updateManager: UpdateManager,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val darkerState by darkerController.uiState.collectAsStateWithLifecycle()
    val blockerState by appBlockerController.uiState.collectAsStateWithLifecycle()
    val updateState by updateManager.uiState.collectAsStateWithLifecycle()

    var activeTab by remember { mutableStateOf(MainTab.AUTOMATIONS) }
    var activeDetail by remember {
        mutableStateOf(if (initialOpenDarker) AutomationDetail.DARKER else AutomationDetail.NONE)
    }
    var tileNote by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(externalOpenDarker) {
        if (externalOpenDarker) {
            activeTab = MainTab.AUTOMATIONS
            activeDetail = AutomationDetail.DARKER
            onConsumeExternalOpenDarker()
        }
    }

    LaunchedEffect(Unit) {
        updateManager.checkIfStale()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                darkerController.refreshState()
                appBlockerController.refreshState()
                updateManager.refreshPermissionState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { darkerController.refreshState() }

    BackHandler(enabled = activeDetail != AutomationDetail.NONE) {
        activeDetail = AutomationDetail.NONE
    }

    val isHyperOs = remember(context) { HyperOsHelper.isXiaomiHyperOs(context) }

    Scaffold(
        containerColor = SeaDeep,
        topBar = {
            Column(modifier = Modifier.background(SeaAbyss)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = SeaAbyss,
                        titleContentColor = ParchmentText,
                        navigationIconContentColor = BrassGold,
                    ),
                    navigationIcon = {
                        if (activeDetail != AutomationDetail.NONE) {
                            IconButton(onClick = { activeDetail = AutomationDetail.NONE }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        } else {
                            Box(modifier = Modifier.padding(start = 12.dp, end = 4.dp)) {
                                AnimatedHelmIcon(
                                    modifier = Modifier.size(30.dp),
                                    spinningFast = updateState.checking,
                                    tint = BrassGold,
                                )
                            }
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = when (activeDetail) {
                                    AutomationDetail.DARKER -> "Darker"
                                    AutomationDetail.APP_BLOCKER -> "App Blocker"
                                    AutomationDetail.NONE -> if (activeTab == MainTab.AUTOMATIONS) "RxDev Automate" else "Settings"
                                },
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                color = ParchmentText,
                                fontSize = 21.sp,
                                letterSpacing = 0.3.sp,
                            )
                            Text(
                                text = when (activeDetail) {
                                    AutomationDetail.DARKER -> "Screen dimmer & Quick Settings tile"
                                    AutomationDetail.APP_BLOCKER -> "Breath pause & Clairvoyance quest scroll"
                                    AutomationDetail.NONE -> if (activeTab == MainTab.AUTOMATIONS) "Personal automations" else "System, HyperOS & updates"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = SeafoamTeal,
                            )
                        }
                    },
                    actions = {
                        if (activeDetail == AutomationDetail.NONE) {
                            BobbingPirateShip(
                                modifier = Modifier
                                    .padding(end = 12.dp)
                                    .size(46.dp),
                            )
                        }
                    },
                )
                FlowingOceanWaves(heightDp = 22)
            }
        },
        bottomBar = {
            if (activeDetail == AutomationDetail.NONE) {
                val autoScale by animateFloatAsState(
                    targetValue = if (activeTab == MainTab.AUTOMATIONS) 1.12f else 0.94f,
                    animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow),
                    label = "autoTabScale",
                )
                val settingsScale by animateFloatAsState(
                    targetValue = if (activeTab == MainTab.SETTINGS) 1.12f else 0.94f,
                    animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow),
                    label = "settingsTabScale",
                )
                Column(modifier = Modifier.background(SeaDeep)) {
                    FlowingOceanWaves(heightDp = 12, crestOnly = true)
                    NavigationBar(
                        containerColor = SeaAbyss,
                        tonalElevation = 0.dp,
                    ) {
                        NavigationBarItem(
                            selected = activeTab == MainTab.AUTOMATIONS,
                            onClick = { activeTab = MainTab.AUTOMATIONS },
                            icon = {
                                TreasureScrollIcon(
                                    modifier = Modifier.size(24.dp).scale(autoScale),
                                    tint = if (activeTab == MainTab.AUTOMATIONS) BrassBright else MapInkMuted,
                                )
                            },
                            label = { Text("Automations", fontWeight = FontWeight.Medium) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedTextColor = BrassBright,
                                unselectedTextColor = MapInkMuted,
                                indicatorColor = BrassContainer,
                            ),
                        )
                        NavigationBarItem(
                            selected = activeTab == MainTab.SETTINGS,
                            onClick = { activeTab = MainTab.SETTINGS },
                            icon = {
                                Box(modifier = Modifier.scale(settingsScale)) {
                                    ShipWheelIcon(
                                        modifier = Modifier.size(24.dp),
                                        tint = if (activeTab == MainTab.SETTINGS) BrassBright else MapInkMuted,
                                    )
                                    if (updateState.updateAvailable) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(WaxCrimson)
                                                .border(1.dp, SeaAbyss, CircleShape)
                                                .align(Alignment.TopEnd),
                                        )
                                    }
                                }
                            },
                            label = { Text("Settings", fontWeight = FontWeight.Medium) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedTextColor = BrassBright,
                                unselectedTextColor = MapInkMuted,
                                indicatorColor = BrassContainer,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        StarryOceanBackdrop(modifier = Modifier.padding(padding)) {
            AnimatedContent(
                targetState = activeTab to activeDetail,
                transitionSpec = {
                    if (targetState.second != AutomationDetail.NONE) {
                        (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
                    } else if (initialState.second != AutomationDetail.NONE) {
                        (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { it / 3 } + fadeOut())
                    } else {
                        fadeIn() togetherWith fadeOut()
                    }
                },
                modifier = Modifier.fillMaxSize(),
                label = "screenSwitch",
            ) { (tab, detail) ->
                when {
                    detail == AutomationDetail.DARKER -> {
                        DarkerDetailScreen(
                            state = darkerState,
                            isHyperOs = isHyperOs,
                            tileNote = tileNote,
                            onToggleEnabled = { enabled ->
                                if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS,
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                darkerController.setEnabled(enabled)
                            },
                            onChangePercent = { pct, animate ->
                                darkerController.setDimPercent(pct, animate = animate)
                            },
                            onAdjustPercent = { delta ->
                                darkerController.adjustDimPercent(delta)
                            },
                            onTogglePause = { darkerController.togglePause() },
                            onToggleSchedule = { enabled -> darkerController.updateSchedule(enabled = enabled) },
                            onPickStartTime = {
                                TimePickerDialog(
                                    context,
                                    { _, h, m -> darkerController.updateSchedule(startHour = h, startMinute = m) },
                                    darkerState.config.startHour,
                                    darkerState.config.startMinute,
                                    false,
                                ).show()
                            },
                            onPickEndTime = {
                                TimePickerDialog(
                                    context,
                                    { _, h, m -> darkerController.updateSchedule(endHour = h, endMinute = m) },
                                    darkerState.config.endHour,
                                    darkerState.config.endMinute,
                                    false,
                                ).show()
                            },
                            onAddTile = {
                                HyperOsHelper.requestAddDarkerTile(context) { msg -> tileNote = msg }
                            },
                            onOpenAccessibility = { HyperOsHelper.openAccessibilitySettings(context) },
                            onOpenOverlay = { HyperOsHelper.openOverlaySettings(context) },
                            onRequestNotifications = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !HyperOsHelper.hasNotificationPermission(context)
                                ) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    HyperOsHelper.openNotificationSettings(context)
                                }
                            },
                            onOpenBattery = { HyperOsHelper.requestIgnoreBatteryOptimizations(context) },
                            onOpenHyperOsBattery = { HyperOsHelper.openXiaomiBatterySettings(context) },
                        )
                    }

                    detail == AutomationDetail.APP_BLOCKER -> {
                        AppBlockerDetailScreen(
                            state = blockerState,
                            controller = appBlockerController,
                            isHyperOs = isHyperOs,
                            onOpenAccessibility = { HyperOsHelper.openAccessibilitySettings(context) },
                            onOpenUsageAccess = { HyperOsHelper.openUsageAccessSettings(context) },
                            onOpenHyperOsPopups = { HyperOsHelper.openXiaomiOtherPermissions(context) },
                            onOpenHyperOsAutostart = { HyperOsHelper.openXiaomiAutostartSettings(context) },
                            onOpenBattery = { HyperOsHelper.requestIgnoreBatteryOptimizations(context) },
                            onOpenHyperOsBattery = { HyperOsHelper.openXiaomiBatterySettings(context) },
                        )
                    }

                    tab == MainTab.AUTOMATIONS -> {
                        AutomationsTab(
                            darkerState = darkerState,
                            blockerState = blockerState,
                            onOpenDarker = { activeDetail = AutomationDetail.DARKER },
                            onOpenAppBlocker = { activeDetail = AutomationDetail.APP_BLOCKER },
                        )
                    }

                    else -> {
                        SettingsTab(
                            darkerState = darkerState,
                            updateState = updateState,
                            isHyperOs = isHyperOs,
                            tileNote = tileNote,
                            onAddDarkerTile = {
                                HyperOsHelper.requestAddDarkerTile(context) { msg -> tileNote = msg }
                            },
                            onRequestBattery = { HyperOsHelper.requestIgnoreBatteryOptimizations(context) },
                            onOpenHyperOsBattery = { HyperOsHelper.openXiaomiBatterySettings(context) },
                            onOpenHyperOsAutostart = { HyperOsHelper.openXiaomiAutostartSettings(context) },
                            onOpenHyperOsPopups = { HyperOsHelper.openXiaomiOtherPermissions(context) },
                            onOpenOverlay = { HyperOsHelper.openOverlaySettings(context) },
                            onOpenAccessibility = { HyperOsHelper.openAccessibilitySettings(context) },
                            onOpenAppInfo = { HyperOsHelper.openAppDetails(context) },
                            onToggleAutoCheck = { updateManager.setAutoCheckEnabled(it) },
                            onSelectBranch = { branch -> scope.launch { updateManager.setBranch(branch) } },
                            onCheckUpdates = { scope.launch { updateManager.checkForUpdates(silent = false) } },
                            onInstallUpdate = { scope.launch { updateManager.downloadAndInstall(context) } },
                            onOpenUnknownSources = { updateManager.openUnknownSourcesSettings(context) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AutomationsTab(
    darkerState: DarkerUiState,
    blockerState: AppBlockerUiState,
    onOpenDarker: () -> Unit,
    onOpenAppBlocker: () -> Unit,
) {
    val activeCount = (if (darkerState.config.enabled) 1 else 0) +
        (if (blockerState.config.enabled) 1 else 0)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(6.dp)) }

        // Compact status banner matching nautical instrument style
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SectionTitle("AUTOMATIONS")
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (activeCount > 0) SeafoamBg else HullCard.copy(alpha = 0.85f))
                        .border(
                            1.dp,
                            if (activeCount > 0) SeafoamTeal.copy(alpha = 0.55f) else HullBorder,
                            RoundedCornerShape(50),
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    AnimatedCompassRose(modifier = Modifier.size(16.dp), searching = false)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (activeCount > 0) "$activeCount active" else "All idle",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (activeCount > 0) SeafoamTeal else MapInkMuted,
                    )
                }
            }
        }

        // Darker Automation Card — opens detail menu just like RxDev Core Pebble apps
        item {
            PirateCard(
                borderColor = if (darkerState.config.enabled) BrassGold else HullBorder,
                showRivets = true,
                onClick = onOpenDarker,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.verticalGradient(
                                    if (darkerState.config.enabled) listOf(Color(0xFF433116), BrassContainer)
                                    else listOf(HullElevated, HullCardBottom),
                                ),
                            )
                            .border(
                                1.dp,
                                if (darkerState.config.enabled) BrassGold.copy(alpha = 0.7f) else HullBorder,
                                RoundedCornerShape(14.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        GlintingMoonWavesBadge(
                            active = darkerState.config.enabled,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Darker",
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = ParchmentText,
                        )
                        Text(
                            "Full-screen dimmer • lock screen, bars & 3s fade",
                            style = MaterialTheme.typography.bodySmall,
                            color = MapInkMuted,
                        )
                        if (darkerState.config.scheduleEnabled) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "Scheduled ${DarkerMath.formatTime12h(darkerState.config.startHour, darkerState.config.startMinute)}–${DarkerMath.formatTime12h(darkerState.config.endHour, darkerState.config.endMinute)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SeafoamTeal,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    PiratePill(
                        label = when {
                            darkerState.config.enabled && darkerState.config.paused -> "Paused"
                            darkerState.config.enabled -> "${darkerState.config.dimPercent}% ON"
                            else -> "Off"
                        },
                        textColor = when {
                            darkerState.config.enabled && darkerState.config.paused -> SeafoamTeal
                            darkerState.config.enabled -> BrassBright
                            else -> MapInkMuted
                        },
                        bgColor = when {
                            darkerState.config.enabled && darkerState.config.paused -> SeafoamBg
                            darkerState.config.enabled -> BrassContainer
                            else -> HullElevated
                        },
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = BrassGold,
                    )
                }
            }
        }

        // App Blocker Automation Card
        item {
            PirateCard(
                borderColor = if (blockerState.config.enabled) BrassGold else HullBorder,
                showRivets = true,
                onClick = onOpenAppBlocker,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.verticalGradient(
                                    if (blockerState.config.enabled) listOf(Color(0xFF173D4A), Color(0xFF0E2630))
                                    else listOf(HullElevated, HullCardBottom),
                                ),
                            )
                            .border(
                                1.dp,
                                if (blockerState.config.enabled) SeafoamTeal.copy(alpha = 0.7f) else HullBorder,
                                RoundedCornerShape(14.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        HourglassWavesIcon(
                            modifier = Modifier.size(32.dp),
                            tint = if (blockerState.config.enabled) BrassBright else MapInkMuted,
                            waveTint = if (blockerState.config.enabled) SeafoamTeal else MapInkMuted.copy(alpha = 0.6f),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "App Blocker",
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = ParchmentText,
                        )
                        Text(
                            "Breath pause • ${blockerState.config.pauseSeconds}s • Clairvoyance scroll",
                            style = MaterialTheme.typography.bodySmall,
                            color = MapInkMuted,
                        )
                        if (blockerState.config.blockedPackages.isNotEmpty()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "${blockerState.config.blockedPackages.size} app(s) selected",
                                style = MaterialTheme.typography.labelSmall,
                                color = SeafoamTeal,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    PiratePill(
                        label = if (blockerState.config.enabled) "ON" else "Off",
                        textColor = if (blockerState.config.enabled) BrassBright else MapInkMuted,
                        bgColor = if (blockerState.config.enabled) BrassContainer else HullElevated,
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = BrassGold,
                    )
                }
            }
        }

        item { KnottedRopeDivider(modifier = Modifier.padding(vertical = 4.dp)) }

        item {
            PirateCard(borderColor = HullBorder.copy(alpha = 0.65f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TreasureChestIcon(modifier = Modifier.size(32.dp), tint = MapInkMuted)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "Ready for more automations",
                            fontWeight = FontWeight.SemiBold,
                            color = ParchmentText.copy(alpha = 0.85f),
                        )
                        Text(
                            "New scripts will appear here as cards you can open and configure.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MapInkMuted,
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DarkerDetailScreen(
    state: DarkerUiState,
    isHyperOs: Boolean,
    tileNote: String?,
    onToggleEnabled: (Boolean) -> Unit,
    onChangePercent: (Int, Boolean) -> Unit,
    onAdjustPercent: (Int) -> Unit,
    onTogglePause: () -> Unit,
    onToggleSchedule: (Boolean) -> Unit,
    onPickStartTime: () -> Unit,
    onPickEndTime: () -> Unit,
    onAddTile: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenHyperOsBattery: () -> Unit,
) {
    val cfg = state.config
    val haptics = LocalHapticFeedback.current
    var lastHapticPreset by remember { mutableIntStateOf(cfg.dimPercent / 10) }

    val statusText = when (state.status) {
        DarkerStatus.ACTIVE_FULL_SCREEN -> "Full screen active • ${cfg.dimPercent}% visible (incl. lock screen & bars)"
        DarkerStatus.ACTIVE_STANDARD_OVERLAY -> "Standard overlay • ${cfg.dimPercent}% visible (enable Accessibility for bars)"
        DarkerStatus.PAUSED -> "Paused • tap Resume or use notification"
        DarkerStatus.NEEDS_PERMISSION -> "Enable Accessibility or Display Over Other Apps below"
        DarkerStatus.OFF -> if (state.accessibilityServiceConnected) {
            "Ready • full-screen mode (3s fade to darker)"
        } else {
            "Ready • enable Accessibility for lock screen & bars"
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(6.dp)) }

        // Live lantern dimmer preview
        item {
            SwayingLanternPreview(
                dimPercent = cfg.dimPercent,
                enabled = cfg.enabled && !cfg.paused,
            )
        }

        // Main toggle + Brass-gauged Darkness Slider (20–80%)
        item {
            PirateCard(
                borderColor = if (cfg.enabled && !cfg.paused) BrassGold else HullBorder,
                showRivets = true,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        AnchorIcon(
                            modifier = Modifier.size(26.dp),
                            tint = if (cfg.enabled && !cfg.paused) SeafoamTeal else MapInkMuted,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                "Screen Dimmer",
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = ParchmentText,
                            )
                            Text(statusText, style = MaterialTheme.typography.bodySmall, color = MapInkMuted)
                        }
                    }
                    Switch(
                        checked = cfg.enabled,
                        onCheckedChange = { enabled ->
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleEnabled(enabled)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SeaDeep,
                            checkedTrackColor = BrassGold,
                            uncheckedTrackColor = HullElevated,
                        ),
                    )
                }

                if (cfg.enabled) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onAdjustPercent(-DarkerMath.STEP_DIM_PERCENT)
                            },
                            enabled = cfg.dimPercent > DarkerMath.MIN_DIM_PERCENT,
                            border = BorderStroke(1.dp, BrassBorder),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Darker -10%", color = BrassBright, fontSize = 11.sp, maxLines = 1)
                        }
                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onTogglePause()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (cfg.paused) BrassGold else HullElevated,
                                contentColor = if (cfg.paused) SeaDeep else ParchmentText,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                if (cfg.paused) "Resume" else "Pause",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onAdjustPercent(DarkerMath.STEP_DIM_PERCENT)
                            },
                            enabled = cfg.dimPercent < DarkerMath.MAX_DIM_PERCENT,
                            border = BorderStroke(1.dp, BrassBorder),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Brighter +10%", color = BrassBright, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("Screen Brightness", fontWeight = FontWeight.SemiBold, color = ParchmentText)
                        Text(
                            "20% = darkest (20% visible) • 80% = brightest (80% visible)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MapInkMuted,
                        )
                    }
                    PiratePill(
                        label = "${cfg.dimPercent}% visible",
                        textColor = BrassBright,
                        bgColor = BrassContainer,
                    )
                }
                Slider(
                    value = cfg.dimPercent.toFloat(),
                    onValueChange = { v ->
                        val next = v.roundToInt()
                        val bucket = next / 10
                        if (bucket != lastHapticPreset) {
                            lastHapticPreset = bucket
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onChangePercent(next, false)
                    },
                    valueRange = DarkerMath.MIN_DIM_PERCENT.toFloat()..DarkerMath.MAX_DIM_PERCENT.toFloat(),
                    steps = 59,
                    colors = SliderDefaults.colors(
                        thumbColor = BrassBright,
                        activeTrackColor = BrassGold,
                        inactiveTrackColor = HullElevated,
                    ),
                )
                BrassTickGaugeBar(dimPercent = cfg.dimPercent)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(20, 30, 40, 50, 60, 70, 80).forEach { pct ->
                        FilterChip(
                            selected = cfg.dimPercent == pct,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onChangePercent(pct, true)
                            },
                            label = { Text("$pct%") },
                            colors = pirateChipColors(),
                        )
                    }
                }
                if (!state.statusNote.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        state.statusNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.status == DarkerStatus.NEEDS_PERMISSION) WaxCrimson else BrassBright,
                    )
                }
                if (cfg.reattachCount > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Re-attached ${cfg.reattachCount} time(s) after screen wake/unlock.",
                        style = MaterialTheme.typography.labelSmall,
                        color = SeafoamTeal,
                    )
                }
            }
        }

        // Schedule
        item {
            PirateCard(showRivets = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Nightly Schedule",
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = ParchmentText,
                        )
                        Text(
                            "Automatically enable Darker at bedtime and turn it off in the morning.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MapInkMuted,
                        )
                    }
                    Switch(
                        checked = cfg.scheduleEnabled,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleSchedule(it)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SeaDeep,
                            checkedTrackColor = BrassGold,
                        ),
                    )
                }
                if (cfg.scheduleEnabled) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onPickStartTime,
                            border = BorderStroke(1.dp, BrassBorder),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                "On: ${DarkerMath.formatTime12h(cfg.startHour, cfg.startMinute)}",
                                color = BrassBright,
                            )
                        }
                        OutlinedButton(
                            onClick = onPickEndTime,
                            border = BorderStroke(1.dp, BrassBorder),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                "Off: ${DarkerMath.formatTime12h(cfg.endHour, cfg.endMinute)}",
                                color = ParchmentText,
                            )
                        }
                    }
                }
            }
        }

        // Quick Settings Tile
        item {
            PirateCard {
                Text(
                    "Quick Settings Tile",
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    color = ParchmentText,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Add the Darker tile to your Control Center to toggle it with one tap. Long-press the tile to open this screen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MapInkMuted,
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onAddTile,
                    colors = ButtonDefaults.buttonColors(containerColor = BrassGold, contentColor = SeaDeep),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Add Darker Tile", fontWeight = FontWeight.Bold)
                }
                if (!tileNote.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(tileNote, style = MaterialTheme.typography.labelSmall, color = SeafoamTeal)
                }
            }
        }

        // Permissions & Reliability
        item {
            PirateCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ShieldCrestIcon(modifier = Modifier.size(24.dp), tint = SeafoamTeal)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Permissions & Reliability",
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        color = ParchmentText,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Accessibility Overlay covers the lock screen, status bar, nav bar, and notification shade edge-to-edge with a slow 3-second fade to darker. Overlay permission provides instant fallback if HyperOS ever pauses Accessibility.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MapInkMuted,
                )
                Spacer(Modifier.height(10.dp))
                if (state.status == DarkerStatus.ACTIVE_STANDARD_OVERLAY || state.accessibilityNeedsRebind) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(WaxCrimson.copy(alpha = 0.16f))
                            .border(1.dp, WaxCrimson.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                            .padding(10.dp),
                    ) {
                        Text(
                            if (state.accessibilityNeedsRebind) {
                                "HyperOS paused Accessibility — status bar isn't covered"
                            } else {
                                "Running in standard overlay — status bar isn't covered"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = ParchmentText,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Tap below to reconnect Accessibility, then lock RxDev Automate in Recents and keep Autostart ON so HyperOS doesn't drop it after an hour.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MapInkMuted,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = onOpenAccessibility,
                            colors = ButtonDefaults.buttonColors(containerColor = BrassGold, contentColor = SeaDeep),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Reconnect Accessibility", fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                SettingActionRow(
                    title = "Accessibility Service (Full Screen)",
                    subtitle = "Dims lock screen, status bar, nav bar, and notification shade",
                    badge = when {
                        state.accessibilityServiceConnected -> "Connected"
                        state.accessibilityNeedsRebind -> "Reconnect"
                        else -> "Enable"
                    },
                    ok = state.accessibilityServiceConnected,
                    onClick = onOpenAccessibility,
                )
                SettingActionRow(
                    title = "Display Over Other Apps (Instant Fallback)",
                    subtitle = "Keeps dimming working even if HyperOS pauses Accessibility",
                    badge = if (state.canDrawOverlays) "OK" else "Enable",
                    ok = state.canDrawOverlays,
                    onClick = onOpenOverlay,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    SettingActionRow(
                        title = "Notification Controls",
                        subtitle = "Shows large ↓ (darker), ↑ (brighter), and Pause controls",
                        badge = if (state.hasNotificationPermission) "OK" else "Allow",
                        ok = state.hasNotificationPermission,
                        onClick = onRequestNotifications,
                    )
                }
                SettingActionRow(
                    title = if (isHyperOs) "HyperOS Battery → No Restrictions" else "Battery Optimization → Unrestricted",
                    subtitle = "Prevents overnight sleep from killing the dimmer",
                    badge = if (state.batteryUnrestricted) "OK" else "Set Now",
                    ok = state.batteryUnrestricted,
                    onClick = if (isHyperOs) onOpenHyperOsBattery else onOpenBattery,
                )
                SettingActionRow(
                    title = "HyperOS Auto-Heal (Optional ADB)",
                    subtitle = if (state.hasAutoRebindPermission) {
                        "Armed — auto-rebinds Accessibility if HyperOS pauses it"
                    } else {
                        "adb shell pm grant com.rxdev.automate android.permission.WRITE_SECURE_SETTINGS"
                    },
                    badge = if (state.hasAutoRebindPermission) "Armed" else "Optional",
                    ok = state.hasAutoRebindPermission,
                    onClick = onOpenAccessibility,
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SettingsTab(
    darkerState: DarkerUiState,
    updateState: AutomateUpdateUiState,
    isHyperOs: Boolean,
    tileNote: String?,
    onAddDarkerTile: () -> Unit,
    onRequestBattery: () -> Unit,
    onOpenHyperOsBattery: () -> Unit,
    onOpenHyperOsAutostart: () -> Unit,
    onOpenHyperOsPopups: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onToggleAutoCheck: (Boolean) -> Unit,
    onSelectBranch: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenUnknownSources: () -> Unit,
) {
    val dateFmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(6.dp)) }

        item { SectionTitle("QUICK SETTINGS") }
        item {
            PirateCard {
                Text(
                    "Darker Control Center Tile",
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    color = ParchmentText,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "One-tap toggle right in your notification shade.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MapInkMuted,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onAddDarkerTile,
                    border = BorderStroke(1.dp, BrassBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Add Darker Tile", color = BrassBright)
                }
                if (!tileNote.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(tileNote, style = MaterialTheme.typography.labelSmall, color = SeafoamTeal)
                }
            }
        }

        item { SectionTitle(if (isHyperOs) "HYPEROS 4 / XIAOMI 17 RELIABILITY" else "BACKGROUND RELIABILITY") }
        item {
            PirateCard(showRivets = true) {
                SettingActionRow(
                    title = "Battery → Unrestricted",
                    badge = if (darkerState.batteryUnrestricted) "OK" else "Set Now",
                    ok = darkerState.batteryUnrestricted,
                    onClick = onRequestBattery,
                )
                if (isHyperOs) {
                    SettingActionRow(
                        title = "HyperOS Powerkeeper → No Restrictions",
                        badge = "Open",
                        ok = null,
                        onClick = onOpenHyperOsBattery,
                    )
                    SettingActionRow(
                        title = "HyperOS Background Autostart",
                        badge = "Open",
                        ok = null,
                        onClick = onOpenHyperOsAutostart,
                    )
                    SettingActionRow(
                        title = "HyperOS Other Permissions",
                        subtitle = "Allow background pop-up windows",
                        badge = "Open",
                        ok = null,
                        onClick = onOpenHyperOsPopups,
                    )
                }
                SettingActionRow(
                    title = "Accessibility Service (Darker)",
                    subtitle = "Dims lock screen, status bar, nav bar, and shade",
                    badge = when {
                        darkerState.accessibilityServiceConnected -> "Connected"
                        darkerState.accessibilityNeedsRebind -> "Reconnect"
                        else -> "Enable"
                    },
                    ok = darkerState.accessibilityServiceConnected,
                    onClick = onOpenAccessibility,
                )
                SettingActionRow(
                    title = "Display Over Other Apps (Fallback)",
                    badge = if (darkerState.canDrawOverlays) "OK" else "Optional",
                    ok = darkerState.canDrawOverlays,
                    onClick = onOpenOverlay,
                )
                SettingActionRow(
                    title = "App Info",
                    subtitle = "Turn OFF 'Pause app activity if unused'",
                    badge = "Open",
                    ok = null,
                    onClick = onOpenAppInfo,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Tip: Lock RxDev Automate in HyperOS Recents so 'Clear All' never stops your automations.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MapInkMuted,
                )
            }
        }

        item { SectionTitle("SOFTWARE UPDATES") }
        item {
            PirateCard(
                borderColor = if (updateState.updateAvailable) BrassGold else HullBorder,
                showRivets = true,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedCompassRose(
                        modifier = Modifier.size(36.dp),
                        searching = updateState.checking,
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "GitHub Auto-Updater",
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = ParchmentText,
                        )
                        Text(
                            "Installed: v${updateState.installedVersionName} (${updateState.installedVersionCode})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MapInkMuted,
                        )
                    }
                    PiratePill(
                        label = if (updateState.updateAvailable) "Update!" else "Current",
                        textColor = if (updateState.updateAvailable) BrassBright else SeafoamTeal,
                        bgColor = if (updateState.updateAvailable) BrassContainer else SeafoamBg,
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("main" to "Main", "dev" to "Dev").forEach { (br, label) ->
                        FilterChip(
                            selected = updateState.branch == br,
                            onClick = { onSelectBranch(br) },
                            label = { Text(label) },
                            colors = pirateChipColors(),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Auto-check on launch", color = ParchmentText, style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = updateState.autoCheckEnabled,
                        onCheckedChange = onToggleAutoCheck,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SeaDeep,
                            checkedTrackColor = BrassGold,
                        ),
                    )
                }

                updateState.lastCheckedMs?.let { ts ->
                    Text(
                        "Last checked: ${dateFmt.format(Date(ts))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MapInkMuted,
                    )
                }

                updateState.downloadProgress?.let { prog ->
                    Spacer(Modifier.height(10.dp))
                    val pct = if (prog.totalBytes > 0L) (prog.downloadedBytes.toFloat() / prog.totalBytes).coerceIn(0f, 1f) else 0.15f
                    ShimmerBrassProgressBar(progress = pct)
                }

                if (!updateState.statusMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(updateState.statusMessage, style = MaterialTheme.typography.labelSmall, color = SeafoamTeal)
                }
                if (!updateState.lastError.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(updateState.lastError, style = MaterialTheme.typography.labelSmall, color = WaxCrimson)
                }

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !updateState.checking && updateState.downloadProgress == null,
                        onClick = onCheckUpdates,
                        border = BorderStroke(1.dp, BrassBorder),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (updateState.checking) "Checking..." else "Check Now", color = BrassBright)
                    }
                    if (updateState.updateAvailable && updateState.manifest != null) {
                        Button(
                            enabled = updateState.downloadProgress == null,
                            onClick = onInstallUpdate,
                            colors = ButtonDefaults.buttonColors(containerColor = BrassGold, contentColor = SeaDeep),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Install v${updateState.manifest.versionName}", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (updateState.needsUnknownSourcesPermission) {
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = onOpenUnknownSources) {
                        Text("Allow 'Install unknown apps'", color = BrassBright)
                    }
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SailingHorizonFooter()
                Text(
                    "RxDev Automate • Personal Build",
                    style = MaterialTheme.typography.labelSmall,
                    color = MapInkMuted,
                )
            }
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.5.sp,
        color = BrassGold,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@Composable
internal fun PirateCard(
    borderColor: Color = HullBorder,
    showRivets: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (onClick != null && pressed) 0.975f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "cardPressScale",
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            ),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(HullCardTop, HullCardBottom))),
        ) {
            if (showRivets) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val inset = 9.dp.toPx()
                    val r = 2.0.dp.toPx()
                    val rivetColor = BrassRivet.copy(alpha = 0.55f)
                    drawCircle(rivetColor, r, Offset(inset, inset))
                    drawCircle(rivetColor, r, Offset(size.width - inset, inset))
                    drawCircle(rivetColor, r, Offset(inset, size.height - inset))
                    drawCircle(rivetColor, r, Offset(size.width - inset, size.height - inset))
                }
            }
            Column(modifier = Modifier.padding(16.dp), content = content)
        }
    }
}

@Composable
internal fun PiratePill(label: String, textColor: Color, bgColor: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bgColor)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = textColor)
    }
}

@Composable
internal fun SettingActionRow(
    title: String,
    subtitle: String? = null,
    badge: String,
    ok: Boolean?,
    onClick: () -> Unit,
) {
    val (tc, bg) = when (ok) {
        true -> SeafoamTeal to SeafoamBg
        false -> BrassBright to BrassContainer
        null -> MapInkMuted to HullElevated
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = ParchmentText)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MapInkMuted)
            }
        }
        TextButton(onClick = onClick) {
            PiratePill(label = badge, textColor = tc, bgColor = bg)
        }
    }
}

@Composable
internal fun pirateChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = BrassGold,
    selectedLabelColor = SeaDeep,
    containerColor = HullElevated,
    labelColor = MapInkMuted,
)
