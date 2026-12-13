package dev.linktune.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import dev.linktune.app.LinkTuneApp
import dev.linktune.app.MainActivity
import dev.linktune.app.R
import dev.linktune.app.data.StatsTracker
import dev.linktune.app.engine.BankingAppDetector
import dev.linktune.app.engine.DnsPacketCodec
import dev.linktune.app.engine.DnsResolver
import kotlinx.coroutines.*
import java.io.IOException
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

class TunnelService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var starting: Job? = null
    private var session: Session? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTunnel()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RESTART) stopTunnel()
        if (session == null && starting?.isActive != true) {
            startForegroundSilent()
            val app = application as LinkTuneApp
            starting = serviceScope.launch {
                try {
                    app.initialRules.await()
                    val builder = withContext(Dispatchers.IO) {
                        val vpn = Builder().setSession("LinkTune").setBlocking(true).setMtu(1500)
                            .addAddress(VPN_ADDR_V4, 32).addDnsServer(VPN_DNS_V4).addRoute(VPN_DNS_V4, 32)
                            .addAddress(VPN_ADDR_V6, 128).addDnsServer(VPN_DNS_V6).addRoute(VPN_DNS_V6, 128)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) vpn.setMetered(false)
                        vpn.addDisallowedApplication(packageName)
                        for (pkg in resolveExcludedPackages(app)) {
                            try { vpn.addDisallowedApplication(pkg) } catch (_: PackageManager.NameNotFoundException) {
                                // The user may have uninstalled a previously excluded app.
                            }
                        }
                        vpn
                    }
                    val resolver = DnsResolver(app.prefs, this@TunnelService)
                    val pfd = builder.establish() ?: throw IOException("VPN permission unavailable")
                    val active = Session(pfd, app, resolver)
                    session = active
                    active.reader.start()
                    StatsTracker.setRunning(true)
                    LinkTileService.requestTileSync(this@TunnelService)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    stopTunnel("Unable to start DNS filtering. Check VPN permission and try again.")
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        serviceScope.launch {
            stopTunnel("VPN permission revoked")
            stopSelf()
        }
    }

    override fun onDestroy() {
        if (session != null || starting?.isActive == true) stopTunnel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun stopTunnel(error: String? = null) {
        starting?.cancel()
        starting = null
        session?.close()
        session = null
        StatsTracker.flush()
        StatsTracker.setRunning(false, error)
        LinkTileService.requestTileSync(this)
    }

    // A restarted tunnel owns new streams. Late answers cannot reach the next session.
    private inner class Session(
        private val pfd: ParcelFileDescriptor,
        private val app: LinkTuneApp,
        private val resolver: DnsResolver
    ) {
        private val output = FileOutputStream(pfd.fileDescriptor)
        private val workers = ThreadPoolExecutor(8, 8, 30, TimeUnit.SECONDS, ArrayBlockingQueue(128))
            .apply { allowCoreThreadTimeOut(true) }
        val reader = Thread(::readPackets, "lt-tun-reader")

        fun close() {
            workers.shutdownNow()
            reader.interrupt()
            runCatching { pfd.close() }
            // TLS shutdown can write a close_notify. The service scope is cancelled in onDestroy.
            app.appScope.launch(Dispatchers.IO) { resolver.close() }
        }

        private fun readPackets() {
            try {
                val input = FileInputStream(pfd.fileDescriptor)
                val buffer = ByteArray(4096)
                while (!workers.isShutdown) {
                    val size = input.read(buffer)
                    if (size < 0) break
                    val query = DnsPacketCodec.parseIpUdpDns(buffer, size)
                    if (query == null) {
                        DnsPacketCodec.buildTcpRstIfSyn(buffer, size)?.let(::write)
                    } else if (app.ruleEngine.isDomainBlocked(query.queryDomain)) {
                        // Fail before an ad client can attempt a connection to a sink address.
                        reply(query, DnsPacketCodec.buildBlockedDnsResponse(query))
                        StatsTracker.recordDnsBlocked(query.queryDomain)
                    } else {
                        StatsTracker.recordDnsAllowed(query.queryDomain)
                        try {
                            workers.execute { reply(query, resolver.resolve(query)) }
                        } catch (_: RejectedExecutionException) {
                            reply(query, null)
                        }
                    }
                }
            } catch (_: IOException) {
                // Closing the descriptor wakes a blocking read.
            } finally {
                serviceScope.launch {
                    if (session === this@Session) {
                        stopTunnel("DNS filtering stopped. Tap to reconnect.")
                        stopSelf()
                    }
                }
            }
        }

        private fun reply(query: DnsPacketCodec.ParsedDnsPacket, response: ByteArray?) {
            val payload = response ?: DnsPacketCodec.buildFailureDnsResponse(query)
            write(DnsPacketCodec.wrapDnsResponsePacket(query, payload))
        }

        @Synchronized
        private fun write(packet: ByteArray) {
            if (workers.isShutdown) return
            try { output.write(packet) } catch (_: IOException) {
                runCatching { pfd.close() }
            }
        }
    }

    private fun resolveExcludedPackages(app: LinkTuneApp): Set<String> {
        val prefs = app.prefs
        val excluded = HashSet<String>(prefs.userExcludedPackages)
        val forceIncluded = prefs.userIncludedPackages

        if (prefs.autoExcludeBanking) {
            val pm = packageManager
            val installed = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstalledApplications(0)
                }
            }.getOrDefault(emptyList())

            for (info in installed) {
                if (info.packageName in forceIncluded) continue
                val label = runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault("")
                if (BankingAppDetector.isBankingOrSensitiveApp(info.packageName, label)) {
                    excluded.add(info.packageName)
                }
            }
        }
        excluded.removeAll(forceIncluded)
        excluded.remove(packageName)
        return excluded
    }

    private fun startForegroundSilent() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "LinkTune Status",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        nm.createNotificationChannel(channel)

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("LinkTune")
            .setContentText("Local DNS filtering")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val ACTION_START = "dev.linktune.app.START"
        const val ACTION_STOP = "dev.linktune.app.STOP"
        const val ACTION_RESTART = "dev.linktune.app.RESTART"

        private const val VPN_ADDR_V4 = "10.215.173.2"
        private const val VPN_DNS_V4 = "10.215.173.1"
        private const val VPN_ADDR_V6 = "fd00:215:173::2"
        private const val VPN_DNS_V6 = "fd00:215:173::1"

        private const val CHANNEL_ID = "lt_status"
        private const val NOTIFICATION_ID = 1042

        fun start(context: Context) {
            val intent = Intent(context, TunnelService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, TunnelService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun restartIfRunning(context: Context) {
            if (StatsTracker.state.value.isRunning) {
                val intent = Intent(context, TunnelService::class.java).setAction(ACTION_RESTART)
                context.startForegroundService(intent)
            }
        }
    }
}
