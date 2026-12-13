package dev.linktune.app.engine

import java.io.InputStream

class RuleEngine {
    data class RuleSnapshot(
        val blocked: Set<String> = emptySet(),
        val allowed: Set<String> = emptySet()
    )

    @Volatile private var lists = RuleSnapshot()
    @Volatile private var user = RuleSnapshot()

    val domainRuleCount: Int get() = lists.blocked.size + user.blocked.count { it !in lists.blocked }

    fun updateSnapshot(snapshot: RuleSnapshot) { lists = snapshot }
    fun updateUserRules(snapshot: RuleSnapshot) { user = snapshot }

    fun isDomainBlocked(rawHost: String): Boolean {
        var host = normalizeDomain(rawHost)
        val rules = lists
        val overrides = user
        var blocked = false
        var userBlock = false
        var allowed = false
        // Walk each suffix once. A parent allow rule also applies to subdomains.
        while (true) {
            if (host in overrides.allowed) return false
            if (host in overrides.blocked) userBlock = true
            if (host in rules.allowed) allowed = true
            if (!blocked && host in rules.blocked) blocked = true
            val dot = host.indexOf('.')
            if (dot < 0) break
            host = host.substring(dot + 1)
        }
        return userBlock || (blocked && !allowed)
    }

    class Builder {
        private val blocked = HashSet<String>()
        private val allowed = HashSet<String>()
        val size get() = blocked.size

        fun addAllowDomain(domain: String) {
            normalizeDomain(domain).takeIf(::isValidDomain)?.let(allowed::add)
        }

        fun addBlockDomain(domain: String) {
            normalizeDomain(domain).takeIf(::isValidDomain)?.let(blocked::add)
        }

        fun parseStream(input: InputStream) {
            input.reader().buffered(32768).useLines { lines -> lines.forEach(::parseLine) }
        }

        fun parseLine(rawLine: String) {
            val line = rawLine.trim()
            if (line.isEmpty() || line[0] in "!#[" || line.length > 1024) return
            // Path, wildcard and resource-specific filters must never become whole-domain rules.
            when {
                line.startsWith("@@||") -> addAllowDomain(line.substring(4).removeSuffix("^"))
                line.startsWith("||") -> addBlockDomain(line.substring(2).removeSuffix("^"))
                line.startsWith("*.") -> addBlockDomain(line.substring(2))
                line.startsWith("0.0.0.0") || line.startsWith("127.0.0.1") || line.startsWith("::") -> {
                    val fields = line.substringBefore('#').split(' ', '\t').filter(String::isNotBlank)
                    if (fields.firstOrNull() in HOST_ADDRESSES) {
                        for (domain in fields.drop(1)) if (domain != "localhost.localdomain") addBlockDomain(domain)
                    }
                }
                else -> addBlockDomain(line)
            }
        }

        fun build() = RuleSnapshot(blocked, allowed)

        private companion object {
            val HOST_ADDRESSES = setOf("0.0.0.0", "127.0.0.1", "::")
        }
    }

    companion object {
        fun normalizeDomain(raw: String) = raw.trim().trimEnd('.').lowercase()

        fun isValidDomain(domain: String): Boolean {
            if (domain.length !in 3..253 || '.' !in domain) return false
            var length = 0
            for (ch in domain) {
                if (ch == '.') {
                    if (length !in 1..63) return false
                    length = 0
                } else {
                    if (ch !in 'a'..'z' && ch !in '0'..'9' && ch != '-' && ch != '_') return false
                    length++
                }
            }
            return length in 1..63
        }
    }
}
