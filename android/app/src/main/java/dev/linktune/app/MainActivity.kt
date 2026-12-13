package dev.linktune.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import dev.linktune.app.data.StatsTracker
import dev.linktune.app.service.TunnelService
import dev.linktune.app.ui.LinkTuneTheme
import dev.linktune.app.ui.MainScreen

class MainActivity : ComponentActivity() {

    private val vpnPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                TunnelService.start(this)
            }
        }

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* optional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as LinkTuneApp

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            LinkTuneTheme {
                MainScreen(
                    app = app,
                    onToggleTunnel = { toggleTunnel() },
                    onOpenNetworkSettings = { openPrivateDnsSettings() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        StatsTracker.rollDay()
        checkPrivateDnsBypass()
    }

    private fun checkPrivateDnsBypass() {
        val mode = runCatching {
            Settings.Global.getString(contentResolver, "private_dns_mode")
        }.getOrNull()
        StatsTracker.setPrivateDnsBypassWarning(mode.equals("hostname", ignoreCase = true))
    }

    private fun openPrivateDnsSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }

    private fun toggleTunnel() {
        if (StatsTracker.state.value.isRunning) {
            TunnelService.stop(this)
        } else {
            val prepIntent = VpnService.prepare(this)
            if (prepIntent != null) {
                vpnPermissionLauncher.launch(prepIntent)
            } else {
                TunnelService.start(this)
            }
        }
    }
}
