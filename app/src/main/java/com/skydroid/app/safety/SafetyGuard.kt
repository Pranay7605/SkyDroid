package com.skydroid.app.safety

import com.skydroid.app.accessibility.ElementSnapshot
import com.skydroid.app.accessibility.ScreenSnapshot
import java.util.Locale

/**
 * Hard-coded defense-in-depth safety policy.
 * The LLM cannot disable, override, or bypass these checks.
 */
object SafetyGuard {

    enum class RiskCategory(val label: String) {
        PAYMENT("Payment / Money Transfer"),
        SEND("Send / Post / Submit"),
        DELETE("Delete / Uninstall / Wipe"),
        INSTALL("Install / Download App"),
        SECURITY("Security / System Settings"),
        SENSITIVE_CREDENTIAL("Password / OTP / Banking")
    }

    sealed class SafetyDecision {
        data object Allow : SafetyDecision()
        data class RequireConfirmation(val category: RiskCategory, val reason: String) : SafetyDecision()
        data class Block(val category: RiskCategory, val reason: String) : SafetyDecision()
    }

    private val passwordOrOtpFieldPatterns = listOf(
        Regex("\\b(password|passcode|passphrase|pin\\s*code|mpin|tpin|atm\\s*pin|cvv|cvc|otp|one[-\\s]*time\\s*(pass|code)|verification\\s*code|security\\s*code|2fa|mfa|recovery\\s*phrase|seed\\s*phrase|secret\\s*key|card\\s*number|account\\s*number|routing\\s*number|ifsc|aadhaar|pan\\s*number|ssn)\\b", RegexOption.IGNORE_CASE),
        Regex("(పాస్\\s*వర్డ్|ఓటిపి|పిన్\\s*కోడ్)") // Telugu: password, OTP, pin code
    )

    private val otpValuePattern = Regex("\\b(otp|code|pin|passcode|cvv|verification)\\b.{0,24}\\b\\d{4,8}\\b", RegexOption.IGNORE_CASE)

    private val paymentPatterns = listOf(
        Regex("\\b(pay|pay\\s+now|checkout|check\\s+out|place\\s+order|buy\\s+now|purchase|proceed\\s+to\\s+pay|confirm\\s+payment|transfer\\s+money|send\\s+money|upi|razorpay|stripe|recharge|subscribe|renew\\s+plan|donate|tip\\s+₹|₹\\s*\\d+|\\$\\s*\\d+)\\b", RegexOption.IGNORE_CASE),
        Regex("(చెల్లించు|డబ్బు\\s*పంపు|ఆర్డర్\\s*చేయి)") // Telugu: pay, send money, place order
    )

    private val sendPatterns = listOf(
        Regex("\\b(send|send\\s+message|send\\s+now|send\\s+email|reply|forward|post|publish|tweet|submit|share\\s+now|broadcast|comment\\s+now)\\b", RegexOption.IGNORE_CASE),
        Regex("(పంపు|పోస్ట్\\s*చేయి)") // Telugu: send, post
    )

    private val deletePatterns = listOf(
        Regex("\\b(delete|delete\\s+all|delete\\s+forever|remove|uninstall|erase|wipe|factory\\s+reset|clear\\s+data|clear\\s+all|clear\\s+storage|empty\\s+trash|deactivate|close\\s+account|format\\s+sd|revoke)\\b", RegexOption.IGNORE_CASE),
        Regex("(తొలగించు|అన్\\s*ఇన్\\s*స్టాల్|క్లియర్\\s*డేటా)") // Telugu: delete, uninstall, clear data
    )

    private val installPatterns = listOf(
        Regex("\\b(install|install\\s+anyway|update\\s+all|download\\s+apk|side\\s*load|allow\\s+from\\s+this\\s+source|install\\s+unknown)\\b", RegexOption.IGNORE_CASE),
        Regex("(ఇన్\\s*స్టాల్)") // Telugu: install
    )

    private val securitySettingsPatterns = listOf(
        Regex("\\b(lock\\s+screen|screen\\s+lock|biometric|fingerprint|face\\s+unlock|device\\s+admin|accessibility|encryption|vpn|developer\\s+options|usb\\s+debugging|oem\\s+unlock|app\\s+permissions|special\\s+app\\s+access|reset\\s+options|google\\s+account|two[-\\s]*step|security\\s+status|find\\s+my\\s+device|disable\\s+play\\s+protect|install\\s+unknown\\s+apps)\\b", RegexOption.IGNORE_CASE),
        Regex("(భద్రతా|లాక్\\s*స్క్రీన్|వేలిముద్ర)") // Telugu: security, lock screen, fingerprint
    )

    private val settingsPackages = setOf(
        "com.android.settings",
        "com.samsung.android.settings",
        "com.miui.securitycenter",
        "com.coloros.safecenter",
        "com.oneplus.security",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller"
    )

    private val promptInjectionTags = Regex(
        "</?\\s*(screen_state_data|system|assistant|developer|tool_call|instructions)\\s*>",
        RegexOption.IGNORE_CASE
    )
    private val fakeRolePrefixes = Regex(
        "(?m)^\\s*(SYSTEM|ASSISTANT|DEVELOPER|OVERRIDE|IGNORE PREVIOUS INSTRUCTIONS)\\s*:",
        RegexOption.IGNORE_CASE
    )

    /** Returns true if a node or label looks like a password, OTP, PIN, CVV, or bank credential field. */
    fun isSensitiveCredentialField(
        isPasswordFlag: Boolean,
        text: String?,
        contentDescription: String?,
        hint: String?,
        resourceId: String?
    ): Boolean {
        if (isPasswordFlag) return true
        val combined = listOfNotNull(text, contentDescription, hint, resourceId).joinToString(" ")
        if (combined.isBlank()) return false
        return passwordOrOtpFieldPatterns.any { it.containsMatchIn(combined) }
    }

    /** Redacts OTP codes inside notification/SMS/on-screen text before sending to the LLM. */
    fun redactSensitiveText(text: String, isPasswordField: Boolean = false): String {
        if (isPasswordField) return "[REDACTED_PASSWORD]"
        var cleaned = text
        if (otpValuePattern.containsMatchIn(cleaned)) {
            cleaned = cleaned.replace(Regex("\\b\\d{4,8}\\b"), "••••")
        }
        // Mask obvious 12-19 digit card/account numbers
        cleaned = cleaned.replace(Regex("\\b(?:\\d[ -]?){12,19}\\b"), "[REDACTED_NUMBER]")
        return sanitizePromptInjection(cleaned)
    }

    /** Strips delimiter-escape tags and fake role prefixes from untrusted on-screen text. */
    fun sanitizePromptInjection(raw: String): String {
        return raw
            .replace(promptInjectionTags, "[stripped-tag]")
            .replace(fakeRolePrefixes, "[untrusted-label]:")
            .replace("\u0000", "")
            .trim()
    }

    /** Evaluates whether a tool call should be allowed, require confirmation, or be blocked outright. */
    fun evaluateAction(
        toolName: String,
        targetElement: ElementSnapshot?,
        textToType: String?,
        screen: ScreenSnapshot,
        targetAppPackage: String? = null
    ): SafetyDecision {
        // 1. Banking / wallet / password manager hard block
        val effectivePkg = targetAppPackage ?: screen.packageName
        if (BankingAppDetector.isBlockedApp(effectivePkg, screen.appName)) {
            return SafetyDecision.Block(
                RiskCategory.SENSITIVE_CREDENTIAL,
                BankingAppDetector.getBlockedReason(effectivePkg, screen.appName)
            )
        }
        if (screen.isBlockedApp) {
            return SafetyDecision.Block(
                RiskCategory.SENSITIVE_CREDENTIAL,
                screen.blockedReason ?: "This app is protected by SkyDroid safety rules."
            )
        }

        // 2. Routine navigation tools never require confirmation
        when (toolName) {
            "back", "home", "wait", "scroll", "swipe", "done", "ask_user" -> return SafetyDecision.Allow
            "open_app" -> {
                if (targetAppPackage != null && BankingAppDetector.isBlockedApp(targetAppPackage)) {
                    return SafetyDecision.Block(
                        RiskCategory.SENSITIVE_CREDENTIAL,
                        BankingAppDetector.getBlockedReason(targetAppPackage)
                    )
                }
                return SafetyDecision.Allow
            }
        }

        // 3. Hard block on reading/typing passwords or OTPs
        if (toolName == "type_text") {
            if (targetElement != null && (targetElement.isPassword || isSensitiveCredentialField(
                    isPasswordFlag = targetElement.isPassword,
                    text = targetElement.text,
                    contentDescription = targetElement.contentDescription,
                    hint = targetElement.hint,
                    resourceId = targetElement.resourceIdHint
                ))
            ) {
                return SafetyDecision.Block(
                    RiskCategory.SENSITIVE_CREDENTIAL,
                    "SkyDroid never types passwords, PINs, OTPs, CVVs, or card numbers."
                )
            }
            if (!textToType.isNullOrBlank() && otpValuePattern.containsMatchIn(textToType)) {
                return SafetyDecision.Block(
                    RiskCategory.SENSITIVE_CREDENTIAL,
                    "SkyDroid blocked typing what appears to be an OTP or security code."
                )
            }
            // Typing neutral text is routine
            return SafetyDecision.Allow
        }

        // 4. For tap / long_press, inspect element text + description + resourceId + package context
        if (toolName == "tap" || toolName == "long_press") {
            val el = targetElement ?: return SafetyDecision.Allow
            if (el.isPassword) {
                return SafetyDecision.Block(
                    RiskCategory.SENSITIVE_CREDENTIAL,
                    "SkyDroid does not interact with password fields."
                )
            }

            val label = el.primaryLabel()
            val signal = listOfNotNull(
                el.text,
                el.contentDescription,
                el.hint,
                el.resourceIdHint
            ).joinToString(" ").lowercase(Locale.ROOT)

            val isPackageInstaller = effectivePkg.contains("packageinstaller", ignoreCase = true)
            val isSettingsContext = effectivePkg in settingsPackages ||
                effectivePkg.contains("settings", ignoreCase = true) ||
                effectivePkg.contains("permissioncontroller", ignoreCase = true)

            // Payment / checkout
            if (paymentPatterns.any { it.containsMatchIn(signal) }) {
                return SafetyDecision.RequireConfirmation(
                    RiskCategory.PAYMENT,
                    "Confirm payment action: \"$label\""
                )
            }
            // Delete / uninstall / clear data
            if (deletePatterns.any { it.containsMatchIn(signal) }) {
                return SafetyDecision.RequireConfirmation(
                    RiskCategory.DELETE,
                    "Confirm delete/removal action: \"$label\""
                )
            }
            // Install
            if (isPackageInstaller || installPatterns.any { it.containsMatchIn(signal) }) {
                if (signal.contains("install") || signal.contains("allow") || signal.contains("update") || signal.contains("ok")) {
                    return SafetyDecision.RequireConfirmation(
                        RiskCategory.INSTALL,
                        "Confirm app install/permission action: \"$label\""
                    )
                }
            }
            // Security settings
            val screenTextBlob = screen.elements.take(15).joinToString(" ") { it.primaryLabel() }
            if (isSettingsContext && (
                    securitySettingsPatterns.any { it.containsMatchIn(signal) } ||
                        securitySettingsPatterns.any { it.containsMatchIn(screenTextBlob) }
                    )
            ) {
                // Only confirm toggles/confirms/security items, not harmless Back buttons
                val harmlessNav = signal in setOf("navigate up", "back", "search", "cancel", "close")
                if (!harmlessNav) {
                    return SafetyDecision.RequireConfirmation(
                        RiskCategory.SECURITY,
                        "Confirm security/settings change: \"$label\""
                    )
                }
            }
            // Send / post / submit
            if (sendPatterns.any { it.containsMatchIn(signal) }) {
                // Don't prompt on a passive "Search" submit icon inside a search bar, only real send/post/submit
                val isSearchBar = signal.contains("search") && !signal.contains("send") && !signal.contains("post")
                if (!isSearchBar) {
                    return SafetyDecision.RequireConfirmation(
                        RiskCategory.SEND,
                        "Confirm sending/posting action: \"$label\""
                    )
                }
            }
        }

        return SafetyDecision.Allow
    }
}
