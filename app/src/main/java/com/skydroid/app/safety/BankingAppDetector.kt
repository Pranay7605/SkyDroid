package com.skydroid.app.safety

import java.util.Locale

/**
 * Hard-coded detector for banking, UPI, wallet, crypto, and password-manager apps.
 * SkyDroid refuses to inspect UI text, take screenshots, or inject input inside these apps.
 */
object BankingAppDetector {

    private val blockedPackages = setOf(
        // India UPI & Payments
        "com.phonepe.app",
        "com.google.android.apps.nbu.paisa.user", // Google Pay India
        "net.one97.paytm",
        "in.org.npci.upiapp",                     // BHIM
        "com.dreamplug.androidapp",               // CRED
        "com.mobikwik_new",
        "com.freecharge.android",
        "com.amazon.mShop.android.shopping",      // Wait: handled selectively via keywords, keep shopping usable!
        "com.whatsapp.w4b",                       // Not banking — payments guarded by SafetyGuard!
        // Indian Banks
        "com.sbi.lotusintouch",                   // YONO SBI
        "com.sbi.SBIFreedomPlus",
        "com.snapwork.hdfc",                      // HDFC MobileBanking
        "com.hdfcbank.payzapp",
        "com.csam.icici.bank.imobile",            // ICICI iMobile
        "com.axis.mobile",                        // Axis Mobile
        "com.msf.kbank.mobile",                   // Kotak 811
        "com.fedmobile",
        "com.bankofbaroda.mconnect",
        "com.canarabank.mobility",
        "com.pnb.mBanking",
        "com.unionbank.ecommerce.mobile.android",
        "com.indusind.indie",
        "com.idfcfirstbank.optimus",
        // Global Banks & Fintech
        "com.google.android.apps.walletnfcrel",   // Google Wallet
        "com.paypal.android.p2pmobile",
        "com.venmo",
        "com.squareup.cash",
        "com.revolut.revolut",
        "com.wise.android",
        "com.chase.sig.android",
        "com.infonow.bofa",
        "com.wf.wellsfargomobile",
        "com.citi.citimobile",
        "com.robinhood.android",
        "com.coinbase.android",
        "com.binance.dev",
        "com.zerodha.kite3",
        "com.nextbillion.groww",
        "com.upstox.app",
        // Password Managers & Authenticators
        "com.x8bit.bitwarden",
        "com.agilebits.onepassword",
        "com.lastpass.lpandroid",
        "com.dashlane",
        "keepass2android.keepass2android",
        "com.google.android.apps.authenticator2",
        "com.authy.authy",
        "com.azure.authenticator",
        "com.duosecurity.duomobile"
    ) - setOf(
        "com.amazon.mShop.android.shopping",
        "com.whatsapp.w4b"
    )

    private val blockedPackageTokens = listOf(
        "netbanking", "mobilebanking", "mbanking", "imobile", "yono",
        "upiapp", "bankof", "citibank", "hdfcbank", "icicibank", "axisbank",
        "kotak", "sbi.", "canarabank", "unionbank", "idfcfirst", "indusind",
        "bank.", ".bank", "authenticator", "bitwarden", "onepassword", "keepass",
        "1password", "lastpass", "dashlane", "payzapp", "walletnfc", "metamask",
        "trustwallet", "phantom"
    )

    private val blockedAppLabelPatterns = listOf(
        Regex("\\b(net\\s*banking|mobile\\s*banking|bank\\s+app|authenticator|password\\s*manager|keychain|upi\\s+lite|bhim)\\b", RegexOption.IGNORE_CASE)
    )

    fun isBlockedApp(packageName: String?, appLabel: String? = null): Boolean {
        val pkg = packageName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pkg.isEmpty()) return false
        if (pkg in blockedPackages) return true
        if (blockedPackageTokens.any { pkg.contains(it) }) return true

        val label = appLabel?.trim().orEmpty()
        if (label.isNotEmpty() && blockedAppLabelPatterns.any { it.containsMatchIn(label) }) {
            return true
        }
        return false
    }

    fun getBlockedReason(packageName: String?, appLabel: String? = null): String {
        val name = appLabel?.takeIf { it.isNotBlank() } ?: packageName ?: "this app"
        return "Blocked for safety: SkyDroid never reads, screenshots, or types inside banking, payment, or password-manager apps ($name)."
    }
}
