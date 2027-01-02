package com.rxdev.automate.ui

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rxdev.automate.blocker.AppBlockerController
import com.rxdev.automate.blocker.AppBlockerMath
import com.rxdev.automate.blocker.AppBlockerPauseActivity
import com.rxdev.automate.blocker.AppBlockerUiState
import com.rxdev.automate.blocker.InstalledAppInfo
import com.rxdev.automate.blocker.RelockMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppBlockerDetailScreen(
    state: AppBlockerUiState,
    controller: AppBlockerController,
    isHyperOs: Boolean,
    onOpenAccessibility: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onOpenHyperOsPopups: () -> Unit,
    onOpenHyperOsAutostart: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenHyperOsBattery: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val cfg = state.config

    var searchQuery by remember { mutableStateOf("") }
    var installedApps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
    var loadingApps by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        installedApps = withContext(Dispatchers.IO) {
            controller.loadInstalledLaunchableApps()
        }
        loadingApps = false
    }

    val filteredApps = remember(installedApps, searchQuery, cfg.blockedPackages) {
        val q = searchQuery.trim().lowercase()
        val base = if (q.isEmpty()) installedApps
        else installedApps.filter {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
        base.sortedWith(
            compareByDescending<InstalledAppInfo> { it.packageName in cfg.blockedPackages }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label },
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(6.dp)) }

        // Master Toggle + Today's Stats
        item {
            PirateCard(
                borderColor = if (cfg.enabled) BrassGold else HullBorder,
                showRivets = true,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        HourglassWavesIcon(
                            modifier = Modifier.size(30.dp),
                            tint = if (cfg.enabled) BrassBright else MapInkMuted,
                            waveTint = if (cfg.enabled) SeafoamTeal else MapInkMuted,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                "App Blocker",
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = ParchmentText,
                            )
                            Text(
                                if (!state.accessibilityConnected) {
                                    "Enable Accessibility Service below to activate"
                                } else if (cfg.enabled) {
                                    "Guarding ${cfg.blockedPackages.size} app(s) • event-driven (low battery)"
                                } else {
                                    "ScreenZen-style breath pause + Clairvoyance scroll"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MapInkMuted,
                            )
                        }
                    }
                    Switch(
                        checked = cfg.enabled,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            controller.setEnabled(it)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SeaDeep,
                            checkedTrackColor = BrassGold,
                            uncheckedTrackColor = HullElevated,
                        ),
                    )
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatBox(
                        label = "Paused today",
                        value = cfg.totalBlockedToday.toString(),
                        accent = BrassBright,
                        modifier = Modifier.weight(1f),
                    )
                    StatBox(
                        label = "Closed early",
                        value = cfg.resistedToday.toString(),
                        accent = SeafoamTeal,
                        modifier = Modifier.weight(1f),
                    )
                    StatBox(
                        label = "Selected apps",
                        value = cfg.blockedPackages.size.toString(),
                        accent = ParchmentText,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Countdown & Session Rules
        item {
            PirateCard(showRivets = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Breath Pause Timer", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, color = ParchmentText)
                    PiratePill(
                        label = "${cfg.pauseSeconds}s",
                        textColor = BrassBright,
                        bgColor = BrassContainer,
                    )
                }
                Slider(
                    value = cfg.pauseSeconds.toFloat(),
                    onValueChange = { controller.setPauseSeconds(it.roundToInt()) },
                    valueRange = AppBlockerMath.MIN_PAUSE_SECONDS.toFloat()..AppBlockerMath.MAX_PAUSE_SECONDS.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = BrassBright,
                        activeTrackColor = BrassGold,
                        inactiveTrackColor = HullElevated,
                    ),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 8, 12, 15, 30).forEach { sec ->
                        FilterChip(
                            selected = cfg.pauseSeconds == sec,
                            onClick = { controller.setPauseSeconds(sec) },
                            label = { Text("${sec}s") },
                            colors = pirateChipColors(),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Progressive Extra Delay", fontWeight = FontWeight.SemiBold, color = ParchmentText)
                Text(
                    "Adds extra seconds on each repeat open today (like ScreenZen).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MapInkMuted,
                )
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "Off", 2 to "+2s", 5 to "+5s").forEach { (extra, label) ->
                        FilterChip(
                            selected = cfg.progressiveExtraSeconds == extra,
                            onClick = { controller.setProgressiveExtraSeconds(extra) },
                            label = { Text(label) },
                            colors = pirateChipColors(),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Re-Lock Rule", fontWeight = FontWeight.SemiBold, color = ParchmentText)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = cfg.relockMode == RelockMode.EVERY_EXIT,
                        onClick = { controller.setRelockMode(RelockMode.EVERY_EXIT) },
                        label = { Text("Every open") },
                        colors = pirateChipColors(),
                    )
                    FilterChip(
                        selected = cfg.relockMode == RelockMode.TIMED_SESSION && cfg.sessionMinutes == 5,
                        onClick = { controller.setRelockMode(RelockMode.TIMED_SESSION, 5) },
                        label = { Text("5 min window") },
                        colors = pirateChipColors(),
                    )
                    FilterChip(
                        selected = cfg.relockMode == RelockMode.TIMED_SESSION && cfg.sessionMinutes == 10,
                        onClick = { controller.setRelockMode(RelockMode.TIMED_SESSION, 10) },
                        label = { Text("10 min window") },
                        colors = pirateChipColors(),
                    )
                }
            }
        }

        // Clairvoyance Integration + Preview button
        item {
            PirateCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Clairvoyance Quest Scroll",
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = ParchmentText,
                        )
                        Text(
                            when {
                                !state.clairvoyanceInstalled -> "Clairvoyance is not installed."
                                !state.clairvoyanceStatusMessage.isNullOrBlank() -> state.clairvoyanceStatusMessage
                                else -> "Synced • ${if (state.clairvoyanceHasActive) "Active quest + " else ""}${state.clairvoyanceQuestCount} quest(s) ready"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MapInkMuted,
                        )
                    }
                    PiratePill(
                        label = if (state.clairvoyanceStatusMessage == null && state.clairvoyanceInstalled) "Linked" else "Info",
                        textColor = if (state.clairvoyanceStatusMessage == null && state.clairvoyanceInstalled) SeafoamTeal else BrassBright,
                        bgColor = if (state.clairvoyanceStatusMessage == null && state.clairvoyanceInstalled) SeafoamBg else BrassContainer,
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        val previewIntent = Intent(context, AppBlockerPauseActivity::class.java).apply {
                            putExtra(AppBlockerPauseActivity.EXTRA_TARGET_LABEL, "Instagram")
                            putExtra(AppBlockerPauseActivity.EXTRA_PAUSE_SECONDS, cfg.pauseSeconds)
                            putExtra(AppBlockerPauseActivity.EXTRA_OPENS_TODAY, 2)
                            putExtra(AppBlockerPauseActivity.EXTRA_TIME_SPENT_MS, 18 * 60_000L)
                            putExtra(AppBlockerPauseActivity.EXTRA_IS_PREVIEW, true)
                        }
                        context.startActivity(previewIntent)
                    },
                    border = BorderStroke(1.dp, BrassBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Preview Pause Popup", color = BrassBright, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Permissions & HyperOS Reliability
        item {
            PirateCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ShieldCrestIcon(modifier = Modifier.size(22.dp), tint = SeafoamTeal)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Permissions & HyperOS Reliability",
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        color = ParchmentText,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Uses zero background polling — only wakes when an app window changes, keeping battery usage minimal.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MapInkMuted,
                )
                Spacer(Modifier.height(8.dp))
                SettingActionRow(
                    title = "Accessibility Service",
                    subtitle = "Detects when blocked apps open and shows the frame-0 shield",
                    badge = if (state.accessibilityConnected) "Connected" else "Enable",
                    ok = state.accessibilityConnected,
                    onClick = onOpenAccessibility,
                )
                SettingActionRow(
                    title = "Usage Access (Full Daily Time)",
                    subtitle = "Optional — adds system daily screen time alongside local session tracking",
                    badge = if (state.hasUsageAccess) "Granted" else "Optional",
                    ok = state.hasUsageAccess,
                    onClick = onOpenUsageAccess,
                )
                if (isHyperOs) {
                    SettingActionRow(
                        title = "Display Pop-Up Windows in Background",
                        subtitle = "Required on HyperOS so the pause popup launches instantaneously",
                        badge = "Check",
                        ok = true,
                        onClick = onOpenHyperOsPopups,
                    )
                    SettingActionRow(
                        title = "HyperOS Autostart",
                        subtitle = "Prevents HyperOS from dropping the blocker after inactivity",
                        badge = "Check",
                        ok = true,
                        onClick = onOpenHyperOsAutostart,
                    )
                }
                SettingActionRow(
                    title = if (isHyperOs) "HyperOS Battery → No Restrictions" else "Battery Optimization → Unrestricted",
                    subtitle = "Keeps Accessibility bound through sleep",
                    badge = if (state.batteryUnrestricted) "OK" else "Set Now",
                    ok = state.batteryUnrestricted,
                    onClick = if (isHyperOs) onOpenHyperOsBattery else onOpenBattery,
                )
            }
        }

        // Blocked Apps Picker
        item {
            Column {
                SectionTitle("CHOOSE APPS TO BLOCK")
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search apps (e.g. Instagram)...", color = MapInkMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BrassGold,
                        unfocusedBorderColor = HullBorder,
                        focusedTextColor = ParchmentText,
                        unfocusedTextColor = ParchmentText,
                        focusedContainerColor = HullCard,
                        unfocusedContainerColor = HullCard,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (loadingApps) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = BrassGold)
                }
            }
        } else {
            items(filteredApps, key = { it.packageName }) { appInfo ->
                val isBlocked = appInfo.packageName in cfg.blockedPackages
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isBlocked) BrassContainer.copy(alpha = 0.55f) else HullCard)
                        .border(
                            1.dp,
                            if (isBlocked) BrassGold.copy(alpha = 0.7f) else HullBorder,
                            RoundedCornerShape(14.dp),
                        )
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            controller.togglePackageBlocked(appInfo.packageName)
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (appInfo.icon != null) {
                        Image(
                            bitmap = appInfo.icon.asImageBitmap(),
                            contentDescription = appInfo.label,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(9.dp)),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(HullElevated),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                appInfo.label.take(1).uppercase(),
                                color = BrassBright,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            appInfo.label,
                            color = ParchmentText,
                            fontWeight = if (isBlocked) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            appInfo.packageName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MapInkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Switch(
                        checked = isBlocked,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            controller.togglePackageBlocked(appInfo.packageName)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SeaDeep,
                            checkedTrackColor = BrassGold,
                            uncheckedTrackColor = HullElevated,
                        ),
                    )
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun StatBox(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(SeaAbyss.copy(alpha = 0.55f))
            .border(1.dp, HullBorder, RoundedCornerShape(12.dp))
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            value,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            color = accent,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MapInkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
