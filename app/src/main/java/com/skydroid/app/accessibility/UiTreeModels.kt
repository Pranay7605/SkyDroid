package com.skydroid.app.accessibility

/** Bounds in screen pixels for a visible UI node. */
data class ElementBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2
    val isEmpty: Boolean get() = width <= 0 || height <= 0
}

/** Platform-agnostic representation of a raw UI node so tree formatting can be unit-tested on JVM. */
data class RawUiNode(
    val className: String,
    val text: String?,
    val contentDescription: String?,
    val hintText: String?,
    val viewIdResourceName: String?,
    val bounds: ElementBounds,
    val isVisibleToUser: Boolean,
    val isEnabled: Boolean,
    val isClickable: Boolean,
    val isLongClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val isCheckable: Boolean,
    val isChecked: Boolean,
    val isPassword: Boolean,
    val isFocused: Boolean,
    val children: List<RawUiNode> = emptyList()
)

/** Compact, numbered, safety-redacted UI element presented to the LLM and Inspector UI. */
data class ElementSnapshot(
    val id: Int,
    val role: String,
    val className: String,
    val text: String?,
    val contentDescription: String?,
    val hint: String?,
    val resourceIdHint: String?,
    val bounds: ElementBounds,
    val isClickable: Boolean,
    val isLongClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val isCheckable: Boolean,
    val isChecked: Boolean,
    val isPassword: Boolean,
    val isFocused: Boolean,
    val isRedacted: Boolean
) {
    fun primaryLabel(): String {
        return when {
            isRedacted -> "[REDACTED_SENSITIVE]"
            !text.isNullOrBlank() -> text
            !contentDescription.isNullOrBlank() -> contentDescription
            !hint.isNullOrBlank() -> hint
            !resourceIdHint.isNullOrBlank() -> resourceIdHint
            else -> role
        }
    }

    fun capabilityTags(): List<String> = buildList {
        if (isEditable) add("edit")
        if (isClickable) add("click")
        if (isLongClickable) add("long")
        if (isScrollable) add("scroll")
        if (isCheckable) add(if (isChecked) "checked" else "unchecked")
        if (isFocused) add("focused")
    }
}

/** Complete snapshot of the active screen at a single observation step. */
data class ScreenSnapshot(
    val timestampMs: Long,
    val packageName: String,
    val appName: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val elements: List<ElementSnapshot>,
    val compactText: String,
    val screenHash: String,
    val isSparseForVision: Boolean,
    val isBlockedApp: Boolean = false,
    val blockedReason: String? = null,
    val redactedCount: Int = 0
) {
    fun findElement(id: Int): ElementSnapshot? = elements.firstOrNull { it.id == id }
}

/** Result returned by ActionExecutor after executing a tool call on the device. */
data class ActionExecutionResult(
    val success: Boolean,
    val message: String,
    val screenChanged: Boolean? = null,
    val beforeHash: String? = null,
    val afterHash: String? = null
)
