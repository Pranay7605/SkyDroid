package com.skydroid.app.safety

import com.skydroid.app.accessibility.ElementBounds
import com.skydroid.app.accessibility.ElementSnapshot
import com.skydroid.app.accessibility.ScreenSnapshot
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyGuardTest {

    private fun element(
        label: String,
        role: String = "button",
        isPassword: Boolean = false,
        isEditable: Boolean = false,
        resId: String? = null
    ) = ElementSnapshot(
        id = 1,
        role = role,
        className = "android.widget.Button",
        text = label,
        contentDescription = null,
        hint = null,
        resourceIdHint = resId,
        bounds = ElementBounds(100, 100, 400, 200),
        isClickable = true,
        isLongClickable = false,
        isEditable = isEditable,
        isScrollable = false,
        isCheckable = false,
        isChecked = false,
        isPassword = isPassword,
        isFocused = false,
        isRedacted = isPassword
    )

    private fun screen(pkg: String = "com.example.app", appName: String = "Example") = ScreenSnapshot(
        timestampMs = 0L,
        packageName = pkg,
        appName = appName,
        screenWidth = 1080,
        screenHeight = 2400,
        elements = emptyList(),
        compactText = "",
        screenHash = "abc",
        isSparseForVision = false
    )

    @Test
    fun `routine actions are allowed without confirmation`() {
        assertTrue(SafetyGuard.evaluateAction("open_app", null, null, screen(), "com.whatsapp") is SafetyGuard.SafetyDecision.Allow)
        assertTrue(SafetyGuard.evaluateAction("scroll", null, null, screen()) is SafetyGuard.SafetyDecision.Allow)
        assertTrue(SafetyGuard.evaluateAction("back", null, null, screen()) is SafetyGuard.SafetyDecision.Allow)
        assertTrue(SafetyGuard.evaluateAction("tap", element("Chats"), null, screen()) is SafetyGuard.SafetyDecision.Allow)
    }

    @Test
    fun `payment send delete install and security settings require confirmation`() {
        val pay = SafetyGuard.evaluateAction("tap", element("Pay Now ₹499"), null, screen())
        assertTrue(pay is SafetyGuard.SafetyDecision.RequireConfirmation && pay.category == SafetyGuard.RiskCategory.PAYMENT)

        val send = SafetyGuard.evaluateAction("tap", element("Send"), null, screen("com.whatsapp", "WhatsApp"))
        assertTrue(send is SafetyGuard.SafetyDecision.RequireConfirmation && send.category == SafetyGuard.RiskCategory.SEND)

        val delete = SafetyGuard.evaluateAction("tap", element("Delete forever"), null, screen())
        assertTrue(delete is SafetyGuard.SafetyDecision.RequireConfirmation && delete.category == SafetyGuard.RiskCategory.DELETE)

        val install = SafetyGuard.evaluateAction("tap", element("Install"), null, screen("com.android.packageinstaller", "Package Installer"))
        assertTrue(install is SafetyGuard.SafetyDecision.RequireConfirmation && install.category == SafetyGuard.RiskCategory.INSTALL)

        val sec = SafetyGuard.evaluateAction("tap", element("Disable Fingerprint"), null, screen("com.android.settings", "Settings"))
        assertTrue(sec is SafetyGuard.SafetyDecision.RequireConfirmation && sec.category == SafetyGuard.RiskCategory.SECURITY)
    }

    @Test
    fun `passwords OTPs and banking apps are strictly blocked`() {
        val pw = SafetyGuard.evaluateAction("type_text", element("Password", role = "input", isPassword = true, isEditable = true), "secret", screen())
        assertTrue(pw is SafetyGuard.SafetyDecision.Block)

        val otp = SafetyGuard.evaluateAction("type_text", element("Enter OTP", role = "input", isEditable = true), "123456", screen())
        assertTrue(otp is SafetyGuard.SafetyDecision.Block)

        val gpay = SafetyGuard.evaluateAction("open_app", null, null, screen(), "com.google.android.apps.nbu.paisa.user")
        assertTrue(gpay is SafetyGuard.SafetyDecision.Block)

        val sbi = SafetyGuard.evaluateAction("tap", element("Continue"), null, screen("com.sbi.lotusintouch", "YONO SBI"))
        assertTrue(sbi is SafetyGuard.SafetyDecision.Block)

        val bitwarden = SafetyGuard.evaluateAction("tap", element("Vault"), null, screen("com.x8bit.bitwarden", "Bitwarden"))
        assertTrue(bitwarden is SafetyGuard.SafetyDecision.Block)
    }
}
