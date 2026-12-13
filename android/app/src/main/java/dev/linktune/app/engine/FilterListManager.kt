package dev.linktune.app.engine

import android.content.Context
import dev.linktune.app.data.PreferencesStore
import dev.linktune.app.data.StatsTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.concurrent.TimeUnit

data class FilterListSpec(val id: String, val name: String, val description: String, val url: String)

internal fun replaceFilter(target: File, input: InputStream) {
    val tmp = File.createTempFile("filter", ".tmp", target.parentFile)
    try {
        tmp.outputStream().buffered().use { output ->
            val buffer = ByteArray(32768)
            var size = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                size += count
                if (size > 12 * 1024 * 1024) throw IOException("Filter too large")
                output.write(buffer, 0, count)
            }
        }
        // Reject error pages, blank responses and implausibly short lists.
        val sample = RuleEngine.Builder()
        tmp.bufferedReader().useLines { lines -> lines.take(2048).forEach(sample::parseLine) }
        if (sample.size < 100 || tmp.length() < 100_000) throw IOException("Invalid filter")
        Files.move(tmp.toPath(), target.toPath(), ATOMIC_MOVE)
    } finally {
        tmp.delete()
    }
}

class FilterListManager(
    private val context: Context,
    private val prefs: PreferencesStore,
    private val ruleEngine: RuleEngine
) {
    private val filterDir by lazy { File(context.filesDir, "filters").apply { mkdirs() } }
    private val sync = Mutex()
    private val reload = Mutex()
    private val client by lazy {
        OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS).followSslRedirects(false).build()
    }

    fun applyUserRules() {
        ruleEngine.updateUserRules(RuleEngine.RuleSnapshot(prefs.userBlocklistDomains, prefs.userAllowlistDomains))
        StatsTracker.setRuleCounts(ruleEngine.domainRuleCount, prefs.lastFilterUpdateMs)
    }

    suspend fun loadCachedAndBundled() = withContext(Dispatchers.IO) {
        reload.withLock {
            val builder = RuleEngine.Builder()
            builder.parseStream(context.assets.open("default_domains.txt"))
            val enabled = prefs.enabledFilterIds
            for (spec in ALL_LISTS) {
                if (spec.id !in enabled) continue
                val file = fileFor(spec.id)
                if (file.isFile) {
                    try {
                        builder.parseStream(file.inputStream())
                    } catch (_: IOException) {
                        // Bundled rules remain available while the next sync repairs this file.
                    }
                }
            }
            ruleEngine.updateSnapshot(builder.build())
            StatsTracker.setRuleCounts(ruleEngine.domainRuleCount, prefs.lastFilterUpdateMs)
        }
    }

    suspend fun updateAllEnabled(): Result<Int> = withContext(Dispatchers.IO) {
        sync.withLock {
            val enabled = prefs.enabledFilterIds
            val lists = ALL_LISTS.filter { it.id in enabled }
            if (lists.isEmpty()) return@withLock Result.success(0)
            StatsTracker.setUpdatingFilters(true)
            var failed = true
            try {
                val updated = lists.map { async { download(it) } }.awaitAll().count { it }
                if (updated == lists.size) prefs.lastFilterUpdateMs = System.currentTimeMillis()
                if (updated > 0) loadCachedAndBundled()
                failed = updated != lists.size
                if (failed) Result.failure(IOException("Filter sync incomplete")) else Result.success(updated)
            } catch (e: IOException) {
                Result.failure(e)
            } finally {
                StatsTracker.setUpdatingFilters(false, failed)
            }
        }
    }

    private fun download(spec: FilterListSpec): Boolean = try {
        val request = Request.Builder().url(spec.url).build()
        client.newCall(request).execute().use { response ->
            val body = response.body
            if (response.code != 200 || body == null) return@use false
            replaceFilter(fileFor(spec.id), body.byteStream())
            true
        }
    } catch (_: IOException) {
        false
    }

    private fun fileFor(id: String) = File(filterDir, "$id.txt")

    companion object {
        val ALL_LISTS = listOf(
            FilterListSpec("oisd_small", "OISD Small", "Everyday ad blocking",
                "https://small.oisd.nl/domainswild2"),
            FilterListSpec("adguard_dns", "AdGuard DNS Filter", "Additional ad and tracker domains",
                "https://adguardteam.github.io/AdGuardSDNSFilter/Filters/filter.txt")
        )
    }
}
