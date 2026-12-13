package dev.linktune.app.engine

import android.net.VpnService
import dev.linktune.app.data.PreferencesStore
import dev.linktune.app.data.UpstreamDnsPreset
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import okio.ByteString.Companion.toByteString
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

class DnsResolver(
    private val prefs: PreferencesStore,
    private val vpnService: VpnService
) {
    private val cache = DnsCache()

    private val protectedSocketFactory = object : SocketFactory() {
        private val delegate = getDefault()
        override fun createSocket(): Socket = delegate.createSocket().also { vpnService.protect(it) }
        override fun createSocket(host: String?, port: Int): Socket =
            delegate.createSocket(host, port).also { vpnService.protect(it) }
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
            delegate.createSocket(host, port, localHost, localPort).also { vpnService.protect(it) }
        override fun createSocket(host: InetAddress?, port: Int): Socket =
            delegate.createSocket(host, port).also { vpnService.protect(it) }
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
            delegate.createSocket(address, port, localAddress, localPort).also { vpnService.protect(it) }
    }

    private val dohClient = OkHttpClient.Builder()
        .socketFactory(protectedSocketFactory)
        .connectionPool(ConnectionPool(4, 5, TimeUnit.MINUTES))
        .callTimeout(4, TimeUnit.SECONDS)
        .followRedirects(false)
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .writeTimeout(3, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun resolve(query: DnsPacketCodec.ParsedDnsPacket): ByteArray? {
        val preset = prefs.upstreamDnsPreset
        val url = if (preset == UpstreamDnsPreset.CUSTOM) prefs.customDohUrl else preset.dohUrl
        val bytes = query.dnsPayload
        val key = DnsCache.Key(url ?: preset.id, bytes.toByteString(2, bytes.size - 2))
        cache.get(key)?.let { return it }

        // Never silently switch an encrypted resolver to plaintext or another provider.
        val answer = if (url != null) {
            if (!url.startsWith("https://")) return null
            resolveDoH(url, bytes)
        } else {
            resolveUdp(preset.udpPrimary, bytes) ?: resolveUdp(preset.udpSecondary, bytes)
        } ?: return null
        if (!DnsCache.matches(query, answer)) return null
        cache.put(key, query.questionEndOffset, answer)
        return answer
    }

    private fun resolveDoH(dohUrl: String, queryBytes: ByteArray): ByteArray? {
        return runCatching {
            val req = Request.Builder()
                .url(dohUrl)
                .header("Accept", DNS_MEDIA_TYPE_STR)
                .post(queryBytes.toRequestBody(DNS_MEDIA_TYPE))
                .build()
            dohClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body ?: return@use null
                if (body.contentType()?.subtype != "dns-message") return@use null
                resp.peekBody(4097).bytes()
            }
        }.getOrNull()
    }

    private fun resolveUdp(serverIp: String, queryBytes: ByteArray): ByteArray? {
        return runCatching {
            DatagramSocket().use { socket ->
                vpnService.protect(socket)
                socket.soTimeout = 1500
                val addr = InetAddress.getByName(serverIp)
                socket.connect(addr, 53)
                val outPkt = DatagramPacket(queryBytes, queryBytes.size, addr, 53)
                socket.send(outPkt)
                val buf = ByteArray(4096)
                val inPkt = DatagramPacket(buf, buf.size)
                socket.receive(inPkt)
                buf.copyOf(inPkt.length)
            }
        }.getOrNull()
    }

    fun close() {
        dohClient.dispatcher.cancelAll()
        dohClient.connectionPool.evictAll()
    }

    companion object {
        private const val DNS_MEDIA_TYPE_STR = "application/dns-message"
        private val DNS_MEDIA_TYPE = DNS_MEDIA_TYPE_STR.toMediaType()
    }
}
