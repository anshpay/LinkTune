package dev.linktune.app.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.linktune.app.MainActivity
import dev.linktune.app.data.StatsTracker

class LinkTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val isRunning = StatsTracker.state.value.isRunning
        if (isRunning) {
            TunnelService.stop(this)
        } else {
            val prep = VpnService.prepare(this)
            if (prep == null) {
                TunnelService.start(this)
            } else {
                val intent = Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            }
        }
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val running = StatsTracker.state.value.isRunning
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "LinkTune"
        tile.updateTile()
    }

    companion object {
        fun requestTileSync(context: Context) {
            runCatching {
                requestListeningState(context, ComponentName(context, LinkTileService::class.java))
            }
        }
    }
}
