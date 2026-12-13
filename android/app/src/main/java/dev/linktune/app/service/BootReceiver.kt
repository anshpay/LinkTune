package dev.linktune.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import dev.linktune.app.data.PreferencesStore

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = PreferencesStore(context)
        if (prefs.autoStartOnBoot) {
            if (VpnService.prepare(context) == null) {
                runCatching { TunnelService.start(context) }
            }
        }
    }
}
