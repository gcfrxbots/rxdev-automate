package com.rxdev.automate.darker

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.rxdev.automate.AutomateApplication
import com.rxdev.automate.system.HyperOsHelper
import com.rxdev.automate.ui.MainActivity

/**
 * "Darker" Quick Settings Tile — single tap toggles (or resumes if paused),
 * long-press opens the Darker detail menu in RxDev Automate.
 */
class DarkerTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileVisual()
    }

    override fun onClick() {
        super.onClick()
        val hasEngine = DarkerAccessibilityService.isConnected.value || HyperOsHelper.canDrawOverlays(this)
        if (!hasEngine) {
            val intent = Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_AUTOMATION, MainActivity.AUTOMATION_DARKER)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    7210,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }
        val app = application as? AutomateApplication ?: return
        app.darkerController.toggle()
        syncTileVisual()
    }

    private fun syncTileVisual() {
        val tile = qsTile ?: return
        val cfg = DarkerPreferences(this).load()
        tile.label = "Darker"
        tile.state = if (cfg.enabled && !cfg.paused) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                cfg.enabled && cfg.paused -> "Paused"
                cfg.enabled -> "${cfg.dimPercent}%"
                else -> "Off"
            }
        }
        tile.updateTile()
    }
}
