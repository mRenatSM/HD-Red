package com.hybriddpi.app

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class HybridTileService : TileService() {

    private val listener: () -> Unit = { updateTile() }

    override fun onStartListening() {
        super.onStartListening()
        AppState.addListener(listener)
        updateTile()
    }

    override fun onStopListening() {
        AppState.removeListener(listener)
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        if (AppState.status == AppState.Status.RUNNING || AppState.status == AppState.Status.STARTING) {
            if (AppState.activeMode == Prefs.MODE_PROXY) {
                HybridProxyService.stop(this)
            } else {
                HybridVpnService.stop(this)
            }
            updateTile()
            return
        }

        if (Prefs.getRunMode(this) == Prefs.MODE_PROXY) {
            HybridProxyService.start(this)
            updateTile()
            return
        }

        val prepare = VpnService.prepare(this)
        if (prepare == null) {
            HybridVpnService.start(this)
            updateTile()
        } else {
            val openApp = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            if (Build.VERSION.SDK_INT >= 34) {
                val pi = PendingIntent.getActivity(
                    this, 0, openApp,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(openApp)
            }
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        tile.state = when (AppState.status) {
            AppState.Status.RUNNING -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = "HybridDPI"
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when (AppState.status) {
                AppState.Status.RUNNING -> "Активно"
                AppState.Status.STARTING -> "Запуск..."
                else -> "Выкл"
            }
        }
        tile.updateTile()
    }
}
