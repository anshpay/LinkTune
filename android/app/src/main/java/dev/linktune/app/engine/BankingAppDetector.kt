package dev.linktune.app.engine

/**
 * Automatically identifies banking, UPI, payment, crypto wallet, and 2FA/security apps
 * so they bypass the local VPN completely by default.
 */
object BankingAppDetector {

    private val exactPackages = setOf(
        // India UPI & Payments
        "com.google.android.apps.nbu.paisa.user", // Google Pay (India)
        "com.google.android.apps.walletnfcrel",   // Google Wallet
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",                     // BHIM
        "com.dreamplug.androidapp",               // CRED
        "com.mobikwik_new",
        "com.freecharge.android",
        "com.bharatpe.app",
        // India Banks
        "com.snapwork.hdfc",
        "com.hdfcbank.payzapp",
        "com.csam.icici.bank.imobile",
        "com.sbi.lotusintouch",
        "com.sbi.SBIFreedomPlus",
        "com.axis.mobile",
        "com.msf.kbank.mobile",                   // Kotak
        "com.fss.idfc",
        "com.idfcfirstbank.optimus",
        "com.indusind.indusmobile",
        "com.rblbank.mobank",
        "com.infrasofttech.CentralBank",
        "com.canarabank.mobility",
        "com.bankofbaroda.mconnect",
        "com.pnb.mBanking",
        "com.yesbank.yesmobile",
        "com.aubank.aubank",
        "com.federalbank.fedmobile",
        "com.zerodha.kite3",
        "com.nextbillion.groww",
        "in.upstox.app",
        // Global / US / UK / EU Banks & Payments
        "com.chase.sig.android",
        "com.infonow.bofa",                       // Bank of America
        "com.wf.wellsfargomobile",
        "com.citi.citimobile",
        "com.konylabs.capitalone",
        "com.americanexpress.android.acctsvcs.us",
        "com.discoverfinancial.mobile",
        "com.usaa.mobile.android.usaa",
        "com.usbank.mobilebanking",
        "com.pnc.ecommerce.mobile",
        "com.td",
        "com.revolut.revolut",
        "co.uk.getmondo",                         // Monzo
        "com.transferwise.android",               // Wise
        "de.number26.android",                    // N26
        "com.starlingbank.android",
        "com.barclays.android.barclaysmobilebanking",
        "uk.co.hsbc.hsbcukmobilebanking",
        "com.grppl.android.shell.CMBlloydsTSB73",
        "uk.co.santander.santanderUK",
        "com.rbs.mobile.android.natwest",
        "com.paypal.android.p2pmobile",
        "com.venmo",
        "com.squareup.cash",                      // Cash App
        "com.zellepay.zelle",
        "com.chime.mobile",
        "com.sofi.mobile",
        "com.robinhood.android",
        "com.fidelity.android",
        "com.schwab.mobile",
        // Crypto Wallets
        "com.coinbase.android",
        "com.binance.dev",
        "io.metamask",
        "com.wallet.crypto.trustapp",
        "com.ledger.live",
        "com.kraken.invest.app",
        // 2FA / Password / Gov ID
        "com.google.android.apps.authenticator2",
        "com.azure.authenticator",
        "com.authy.authy",
        "com.duosecurity.duomobile",
        "com.onepassword.android",
        "com.x8bit.bitwarden",
        "com.digilocker.android",
        "in.gov.uidai.mAadhaarPlus"
    ).mapTo(HashSet()) { it.lowercase() }

    private val packageKeywords = listOf(
        ".bank",
        "banking",
        "mbanking",
        "netbanking",
        "mobilebank",
        "creditunion",
        "upiapp",
        "payzapp",
        "wallet",
        "authenticator",
        "passkey",
        "digilocker"
    )

    private val packagePrefixes = listOf(
        "com.hdfcbank.",
        "com.icicibank.",
        "com.sbi.",
        "com.axis.",
        "com.kotak.",
        "com.chase.",
        "com.citi.",
        "com.hsbc.",
        "com.barclays.",
        "com.revolut.",
        "com.paypal.",
        "com.bankofamerica.",
        "com.wellsfargo.",
        "com.americanexpress.",
        "com.santander.",
        "com.ing.",
        "com.rabobank.",
        "com.db.pwcc."
    )

    fun isBankingOrSensitiveApp(packageName: String, appLabel: String = ""): Boolean {
        val pkg = packageName.lowercase()
        if (pkg in exactPackages) return true
        if (packagePrefixes.any { pkg.startsWith(it) }) return true
        if (packageKeywords.any { pkg.contains(it) }) return true

        if (appLabel.isNotBlank()) {
            val label = appLabel.lowercase()
            if (label.contains(" bank") || label.endsWith("bank") || label.startsWith("bank ") ||
                label.contains("banking") || label.contains("authenticator")
            ) {
                return true
            }
        }
        return false
    }
}
