package com.rxdev.automate.darker

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.rxdev.automate.AutomateApplication

/**
 * "Darker" Quick Settings Tile — single tap toggles the screen dimmer ON/OFF,
 * long-press opens the Darker detail menu in RxDev Automate.
 */
class DarkerTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileVisual()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? AutomateApplication ?: return
        app.darkerController.toggle()
        syncTileVisual()
    }

    private fun syncTileVisual() {
        val tile = qsTile ?: return
        val cfg = DarkerPreferences(this).load()
        tile.label = "Darker"
        tile.state = if (cfg.enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (cfg.enabled) "${cfg.dimPercent}%" else "Off"
        }
        tile.updateTile()
    }
}
