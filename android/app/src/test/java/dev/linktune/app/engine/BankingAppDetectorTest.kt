package dev.linktune.app.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BankingAppDetectorTest {

    @Test
    fun detectsBankingPaymentAndAuthApps() {
        assertTrue(BankingAppDetector.isBankingOrSensitiveApp("com.google.android.apps.nbu.paisa.user", "GPay"))
        assertTrue(BankingAppDetector.isBankingOrSensitiveApp("com.phonepe.app", "PhonePe"))
        assertTrue(BankingAppDetector.isBankingOrSensitiveApp("com.chase.sig.android", "Chase"))
        assertTrue(BankingAppDetector.isBankingOrSensitiveApp("com.revolut.revolut", "Revolut"))
        assertTrue(BankingAppDetector.isBankingOrSensitiveApp("com.unknown.mybank.app", "My Local Bank"))
        assertTrue(BankingAppDetector.isBankingOrSensitiveApp("com.google.android.apps.authenticator2", "Authenticator"))

        assertFalse(BankingAppDetector.isBankingOrSensitiveApp("com.android.chrome", "Chrome"))
        assertFalse(BankingAppDetector.isBankingOrSensitiveApp("com.reddit.frontpage", "Reddit"))
        assertFalse(BankingAppDetector.isBankingOrSensitiveApp("com.supercell.clashroyale", "Clash Royale"))
    }
}
