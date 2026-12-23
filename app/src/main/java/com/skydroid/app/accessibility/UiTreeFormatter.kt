package com.skydroid.app.accessibility

import com.skydroid.app.safety.BankingAppDetector
import com.skydroid.app.safety.SafetyGuard
import java.security.MessageDigest

/**
 * Converts a raw Accessibility UI tree into a compact, numbered list of visible,
 * actionable elements with password/OTP redaction and banking-app blocking.
 *
 * Output is designed to be token-efficient (never raw XML) and safe against prompt injection.
 */
object UiTreeFormatter {

    const val MAX_ELEMENTS = 85
    const val MAX_LABEL_CHARS = 80
    private const val SPARSE_INTERACTIVE_THRESHOLD = 3

    fun buildSnapshot(
        root: RawUiNode?,
        packageName: String,
        appName: String,
        screenWidth: Int,
        screenHeight: Int,
        timestampMs: Long = System.currentTimeMillis()
    ): ScreenSnapshot {
        // Hard block on banking / wallet / password-manager apps
        if (BankingAppDetector.isBlockedApp(packageName, appName)) {
            val reason = BankingAppDetector.getBlockedReason(packageName, appName)
            return ScreenSnapshot(
                timestampMs = timestampMs,
                packageName = packageName,
                appName = appName,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                elements = emptyList(),
                compactText = "App: $appName ($packageName)\n[BLOCKED: $reason]",
                screenHash = sha256("blocked:$packageName"),
                isSparseForVision = false, // NEVER screenshot blocked apps!
                isBlockedApp = true,
                blockedReason = reason
            )
        }

        val collected = mutableListOf<ElementSnapshot>()
        val seenKeys = HashSet<String>()
        var redactedCount = 0

        if (root != null) {
            traverse(
                node = root,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                collected = collected,
                seenKeys = seenKeys,
                onRedacted = { redactedCount++ }
            )
        }

        // Re-index cleanly 1..N
        val numbered = collected.take(MAX_ELEMENTS).mapIndexed { index, el ->
            el.copy(id = index + 1)
        }

        val compactText = formatCompactList(
            appName = appName,
            packageName = packageName,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            elements = numbered,
            truncatedCount = (collected.size - numbered.size).coerceAtLeast(0),
            redactedCount = redactedCount
        )

        val hashInput = buildString {
            append(packageName)
            append('|')
            numbered.forEach { el ->
                append(el.role).append(':')
                append(el.primaryLabel()).append(':')
                append(el.bounds.left / 20).append(',').append(el.bounds.top / 20).append(';')
            }
        }

        val interactiveCount = numbered.count { it.isClickable || it.isEditable || it.isScrollable || it.isCheckable }
        val isSparse = root == null || (interactiveCount < SPARSE_INTERACTIVE_THRESHOLD && numbered.size < 5)

        return ScreenSnapshot(
            timestampMs = timestampMs,
            packageName = packageName,
            appName = appName,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            elements = numbered,
            compactText = compactText,
            screenHash = sha256(hashInput),
            isSparseForVision = isSparse,
            isBlockedApp = false,
            redactedCount = redactedCount
        )
    }

    /** Formats a screen snapshot safely inside data delimiters for the LLM user message. */
    fun wrapForLlm(snapshot: ScreenSnapshot): String {
        return buildString {
            appendLine("<screen_state_data>")
            appendLine(snapshot.compactText)
            appendLine("</screen_state_data>")
        }
    }

    private fun traverse(
        node: RawUiNode,
        screenWidth: Int,
        screenHeight: Int,
        collected: MutableList<ElementSnapshot>,
        seenKeys: MutableSet<String>,
        onRedacted: () -> Unit
    ) {
        if (collected.size >= MAX_ELEMENTS + 15) return
        if (!node.isVisibleToUser || !node.isEnabled) return

        val onScreen = !node.bounds.isEmpty &&
            node.bounds.right > 0 &&
            node.bounds.bottom > 0 &&
            (screenWidth <= 0 || node.bounds.left < screenWidth) &&
            (screenHeight <= 0 || node.bounds.top < screenHeight)

        val hasAction = node.isClickable || node.isLongClickable || node.isEditable ||
            node.isScrollable || node.isCheckable
        val hasText = !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank() ||
            !node.hintText.isNullOrBlank()

        if (onScreen && (hasAction || hasText)) {
            // Skip gigantic empty full-screen scroll/container wrappers when they have no label and have children
            val isFullScreenContainer = screenWidth > 0 && screenHeight > 0 &&
                node.bounds.width >= (screenWidth * 0.92).toInt() &&
                node.bounds.height >= (screenHeight * 0.92).toInt() &&
                !hasText && !node.isEditable && !node.isCheckable && node.children.isNotEmpty()

            if (!isFullScreenContainer) {
                val resHint = extractShortResourceId(node.viewIdResourceName)
                val sensitive = SafetyGuard.isSensitiveCredentialField(
                    isPasswordFlag = node.isPassword,
                    text = node.text,
                    contentDescription = node.contentDescription,
                    hint = node.hintText,
                    resourceId = resHint
                )

                val safeText: String?
                val safeDesc: String?
                val safeHint: String?
                if (sensitive && node.isEditable) {
                    safeText = "[REDACTED_CREDENTIAL]"
                    safeDesc = node.contentDescription?.let { truncate(SafetyGuard.sanitizePromptInjection(it)) }
                    safeHint = node.hintText?.let { truncate(SafetyGuard.sanitizePromptInjection(it)) }
                    onRedacted()
                } else if (node.isPassword) {
                    safeText = "[REDACTED_PASSWORD]"
                    safeDesc = null
                    safeHint = null
                    onRedacted()
                } else {
                    safeText = node.text?.takeIf { it.isNotBlank() }
                        ?.let { truncate(SafetyGuard.redactSensitiveText(it)) }
                    safeDesc = node.contentDescription?.takeIf { it.isNotBlank() }
                        ?.let { truncate(SafetyGuard.redactSensitiveText(it)) }
                    safeHint = node.hintText?.takeIf { it.isNotBlank() }
                        ?.let { truncate(SafetyGuard.redactSensitiveText(it)) }
                }

                // Skip duplicate unlabeled text nodes nested directly inside the same bounds
                val role = mapClassToRole(node.className, node.isEditable, node.isCheckable, node.isClickable)
                val dedupeKey = "${node.bounds.left / 8},${node.bounds.top / 8},${node.bounds.right / 8},${node.bounds.bottom / 8}|$safeText|$safeDesc|$hasAction"

                // Prefer actionable nodes or nodes with unique visible labels
                val meaningful = hasAction || !safeText.isNullOrBlank() || !safeDesc.isNullOrBlank()
                if (meaningful && seenKeys.add(dedupeKey)) {
                    collected.add(
                        ElementSnapshot(
                            id = 0,
                            role = role,
                            className = node.className,
                            text = safeText,
                            contentDescription = safeDesc,
                            hint = safeHint,
                            resourceIdHint = resHint,
                            bounds = node.bounds,
                            isClickable = node.isClickable,
                            isLongClickable = node.isLongClickable,
                            isEditable = node.isEditable,
                            isScrollable = node.isScrollable,
                            isCheckable = node.isCheckable,
                            isChecked = node.isChecked,
                            isPassword = node.isPassword || (sensitive && node.isEditable),
                            isFocused = node.isFocused,
                            isRedacted = node.isPassword || (sensitive && node.isEditable)
                        )
                    )
                }
            }
        }

        for (child in node.children) {
            traverse(child, screenWidth, screenHeight, collected, seenKeys, onRedacted)
        }
    }

    private fun formatCompactList(
        appName: String,
        packageName: String,
        screenWidth: Int,
        screenHeight: Int,
        elements: List<ElementSnapshot>,
        truncatedCount: Int,
        redactedCount: Int
    ): String = buildString {
        append("App: ").append(appName).append(" (").append(packageName).append(')')
        append(" | Screen: ").append(screenWidth).append('x').append(screenHeight)
        if (redactedCount > 0) {
            append(" | Redacted: ").append(redactedCount)
        }
        appendLine()

        if (elements.isEmpty()) {
            appendLine("(No visible actionable elements detected)")
            return@buildString
        }

        for (el in elements) {
            append('[').append(el.id).append("] ")
            append(el.role)

            val label = buildDisplayLabel(el)
            if (label.isNotEmpty()) {
                append(" \"").append(label).append('"')
            }

            val tags = el.capabilityTags()
            if (tags.isNotEmpty()) {
                append(" [").append(tags.joinToString(",")).append(']')
            }

            append(" (").append(el.bounds.centerX).append(',').append(el.bounds.centerY).append(')')
            appendLine()
        }

        if (truncatedCount > 0) {
            append("... (").append(truncatedCount).appendLine(" more elements omitted; scroll to reveal)")
        }
    }.trimEnd()

    private fun buildDisplayLabel(el: ElementSnapshot): String {
        if (el.isRedacted) {
            val hint = el.hint?.let { " hint=$it" }.orEmpty()
            return "[REDACTED_SENSITIVE]$hint"
        }
        val main = el.text?.takeIf { it.isNotBlank() }
            ?: el.contentDescription?.takeIf { it.isNotBlank() }
            ?: el.hint?.takeIf { it.isNotBlank() }
            ?: ""
        val extraDesc = if (!el.text.isNullOrBlank() &&
            !el.contentDescription.isNullOrBlank() &&
            !el.contentDescription.equals(el.text, ignoreCase = true)
        ) {
            " / ${el.contentDescription}"
        } else {
            ""
        }
        return truncate((main + extraDesc).replace("\n", " ").replace("\"", "'"))
    }

    private fun mapClassToRole(
        className: String,
        isEditable: Boolean,
        isCheckable: Boolean,
        isClickable: Boolean
    ): String {
        val simple = className.substringAfterLast('.').lowercase()
        return when {
            isEditable || simple.contains("edittext") || simple.contains("autocomplete") -> "input"
            simple.contains("switch") -> "switch"
            simple.contains("checkbox") -> "checkbox"
            simple.contains("radiobutton") -> "radio"
            simple.contains("seekbar") || simple.contains("slider") -> "slider"
            simple.contains("imagebutton") -> "icon_btn"
            simple.contains("button") -> "button"
            simple.contains("tab") -> "tab"
            simple.contains("recyclerview") || simple.contains("scrollview") || simple.contains("listview") -> "list"
            simple.contains("imageview") -> if (isClickable) "image_btn" else "image"
            isCheckable -> "toggle"
            isClickable && simple.contains("textview") -> "link"
            simple.contains("textview") -> "text"
            isClickable -> "btn"
            else -> "view"
        }
    }

    private fun extractShortResourceId(viewId: String?): String? {
        if (viewId.isNullOrBlank()) return null
        val short = viewId.substringAfter(":id/", missingDelimiterValue = "")
        return short.takeIf { it.isNotBlank() && it.length <= 40 }
    }

    private fun truncate(value: String): String {
        return if (value.length > MAX_LABEL_CHARS) value.take(MAX_LABEL_CHARS - 1) + "…" else value
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }
}
