package dev.linktune.app.engine

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleEngineTest {

    @Test
    fun parsesMultipleBlocklistFormatsAndMatchesSubdomains() {
        val builder = RuleEngine.Builder()
        builder.parseLine("||doubleclick.net^")
        builder.parseLine("0.0.0.0 ads.example.com")
        builder.parseLine("*.tracker.io")
        builder.parseLine("telemetry.plain.org")
        builder.parseLine("@@||safe.doubleclick.net^")
        builder.parseLine("##.ad-banner")
        builder.parseLine("news.example.com##.paywall-nag")
        builder.parseLine("||/pagead/js/adsbygoogle.js")

        val engine = RuleEngine()
        engine.updateSnapshot(builder.build())

        assertTrue(engine.isDomainBlocked("doubleclick.net"))
        assertTrue(engine.isDomainBlocked("ad.g.doubleclick.net"))
        assertFalse(engine.isDomainBlocked("safe.doubleclick.net"))
        assertFalse(engine.isDomainBlocked("sub.safe.doubleclick.net"))

        assertTrue(engine.isDomainBlocked("ads.example.com"))
        assertTrue(engine.isDomainBlocked("sub.tracker.io"))
        assertTrue(engine.isDomainBlocked("telemetry.plain.org"))
        assertFalse(engine.isDomainBlocked("github.com"))

        assertFalse(engine.isDomainBlocked("news.example.com"))
    }

    @Test
    fun defaultsBlockGoogleAdBootstrapWithoutBreakingListings() {
        val engine = RuleEngine()
        val rules = RuleEngine.Builder()
        rules.parseStream(File("src/main/assets/default_domains.txt").inputStream())
        engine.updateSnapshot(rules.build())
        for (host in listOf("imasdk.googleapis.com", "googleads.g.doubleclick.net",
                "PAGEAD2.GOOGLESYNDICATION.COM.", "ads.admob.com")) {
            assertTrue(host, engine.isDomainBlocked(host))
        }
        for (host in listOf("www.olx.in", "api.olx.in", "apollo.olx.in", "www.googleapis.com",
                "notdoubleclick.net", "play.googleapis.com", "images.olx.com.pk")) {
            assertFalse(host, engine.isDomainBlocked(host))
        }
    }

    @Test
    fun userOverridesSurviveRuleRefreshAndPathRulesStayScoped() {
        val engine = RuleEngine()
        engine.updateUserRules(RuleEngine.RuleSnapshot(setOf("ads.example.com"), setOf("safe.ads.example.com")))
        val rules = RuleEngine.Builder()
        rules.parseLine("@@||ads.example.com^")
        rules.parseLine("||example.com/ads/")
        rules.parseLine("||example.com^\$third-party")
        rules.parseLine("||*.example.com^")
        engine.updateSnapshot(rules.build())
        assertTrue(engine.isDomainBlocked("ads.example.com"))
        assertFalse(engine.isDomainBlocked("m.safe.ads.example.com"))
        assertFalse(engine.isDomainBlocked("example.com"))
        assertFalse(RuleEngine.isValidDomain("x..com"))
    }
}
