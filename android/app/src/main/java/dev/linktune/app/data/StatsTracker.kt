package dev.linktune.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDate

data class QueryLogEntry(val domain: String, val blocked: Boolean, val count: Int = 1)

data class TunnelStats(
    val isRunning: Boolean = false,
    val error: String? = null,
    val privateDnsBypassWarning: Boolean = false,
    val blockedToday: Long = 0L,
    val blockedTotal: Long = 0L,
    val activeDomainRules: Int = 0,
    val lastFilterUpdateMs: Long = 0L,
    val isUpdatingFilters: Boolean = false,
    val syncFailed: Boolean = false
)

internal class QueryLog(private val capacity: Int) {
    private val entries = LinkedHashMap<String, QueryLogEntry>()

    @Synchronized
    fun record(domain: String, blocked: Boolean) {
        val previous = entries.remove(domain)
        entries[domain] = QueryLogEntry(domain, blocked, (previous?.count ?: 0) + 1)
        if (entries.size > capacity) entries.remove(entries.keys.first())
    }

    @Synchronized
    fun recent() = entries.values.reversed()

    @Synchronized
    fun clear() = entries.clear()
}

object StatsTracker {
    private val _state = MutableStateFlow(TunnelStats())
    val state = _state.asStateFlow()
    internal val log = QueryLog(300)
    private var prefs: PreferencesStore? = null
    private var day = LocalDate.now().toEpochDay()

    fun init(store: PreferencesStore) {
        prefs = store
        _state.update {
            it.copy(
                blockedToday = if (store.todayDayKey == day) store.todayBlocked else 0,
                blockedTotal = store.totalBlocked,
                lastFilterUpdateMs = store.lastFilterUpdateMs
            )
        }
    }

    fun setRunning(running: Boolean, error: String? = null) {
        _state.update { it.copy(isRunning = running, error = error) }
        if (!running) log.clear()
    }

    fun setPrivateDnsBypassWarning(active: Boolean) {
        _state.update { it.copy(privateDnsBypassWarning = active) }
    }

    fun setRuleCounts(domainRules: Int, lastUpdateMs: Long) {
        _state.update { it.copy(activeDomainRules = domainRules, lastFilterUpdateMs = lastUpdateMs) }
    }

    fun setUpdatingFilters(updating: Boolean, failed: Boolean = false) {
        _state.update { it.copy(isUpdatingFilters = updating, syncFailed = failed) }
    }

    fun recordDnsAllowed(domain: String) = log.record(domain, false)

    @Synchronized
    fun rollDay(today: Long = LocalDate.now().toEpochDay()) {
        if (today != day) {
            day = today
            _state.update { it.copy(blockedToday = 0) }
        }
    }

    @Synchronized
    fun recordDnsBlocked(domain: String) {
        log.record(domain, true)
        rollDay()
        _state.update { it.copy(blockedToday = it.blockedToday + 1, blockedTotal = it.blockedTotal + 1) }
        if (_state.value.blockedTotal % 32L == 0L) flush()
    }

    @Synchronized
    fun flush() {
        val s = state.value
        prefs?.saveCounts(day, s.blockedToday, s.blockedTotal)
    }
}
