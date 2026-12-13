package dev.linktune.app.data

import android.content.Context
import android.content.SharedPreferences

enum class UpstreamDnsPreset(
    val id: String,
    val label: String,
    val dohUrl: String?,
    val udpPrimary: String,
    val udpSecondary: String
) {
    CLOUDFLARE("cloudflare", "Cloudflare DoH (1.1.1.1)", "https://1.1.1.1/dns-query", "1.1.1.1", "1.0.0.1"),
    QUAD9("quad9", "Quad9 DoH (9.9.9.9)", "https://9.9.9.9/dns-query", "9.9.9.9", "149.112.112.112"),
    ADGUARD("adguard", "AdGuard DoH", "https://dns.adguard-dns.com/dns-query", "94.140.14.14", "94.140.15.15"),
    FAST_UDP("udp_fast", "Direct UDP (1.1.1.1)", null, "1.1.1.1", "8.8.8.8"),
    CUSTOM("custom", "Custom DoH", null, "1.1.1.1", "9.9.9.9");

    companion object {
        fun fromId(id: String?): UpstreamDnsPreset =
            entries.firstOrNull { it.id == id } ?: CLOUDFLARE
    }
}

class PreferencesStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("lt_prefs", Context.MODE_PRIVATE)

    var autoExcludeBanking: Boolean
        get() = prefs.getBoolean("auto_exclude_banking", true)
        set(value) = prefs.edit().putBoolean("auto_exclude_banking", value).apply()

    var autoStartOnBoot: Boolean
        get() = prefs.getBoolean("auto_start_boot", false)
        set(value) = prefs.edit().putBoolean("auto_start_boot", value).apply()

    var upstreamDnsPreset: UpstreamDnsPreset
        get() = UpstreamDnsPreset.fromId(prefs.getString("upstream_dns", UpstreamDnsPreset.CLOUDFLARE.id))
        set(value) = prefs.edit().putString("upstream_dns", value.id).apply()

    var customDohUrl: String
        get() = prefs.getString("custom_doh_url", "") ?: ""
        set(value) = prefs.edit().putString("custom_doh_url", value.trim()).apply()

    var enabledFilterIds: Set<String>
        get() = prefs.getStringSet("enabled_filters", DEFAULT_FILTERS)?.toSet() ?: DEFAULT_FILTERS
        set(value) = prefs.edit().putStringSet("enabled_filters", value).apply()

    var userExcludedPackages: Set<String>
        get() = prefs.getStringSet("user_excluded_pkgs", emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet("user_excluded_pkgs", value).apply()

    var userIncludedPackages: Set<String>
        get() = prefs.getStringSet("user_included_pkgs", emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet("user_included_pkgs", value).apply()

    var userAllowlistDomains: Set<String>
        get() = prefs.getStringSet("user_allowlist", emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet("user_allowlist", value).apply()

    var userBlocklistDomains: Set<String>
        get() = prefs.getStringSet("user_blocklist", emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet("user_blocklist", value).apply()

    val totalBlocked: Long
        get() = prefs.getLong("total_blocked", 0L)

    val todayBlocked: Long
        get() = prefs.getLong("today_blocked", 0L)

    val todayDayKey: Long
        get() = prefs.getLong("today_day_key", 0L)

    var lastFilterUpdateMs: Long
        get() = prefs.getLong("last_filter_update_ms", 0L)
        set(value) = prefs.edit().putLong("last_filter_update_ms", value).apply()

    fun saveCounts(day: Long, today: Long, total: Long) {
        prefs.edit().putLong("today_day_key", day).putLong("today_blocked", today)
            .putLong("total_blocked", total).apply()
    }

    companion object {
        val DEFAULT_FILTERS = setOf("oisd_small")
    }
}
