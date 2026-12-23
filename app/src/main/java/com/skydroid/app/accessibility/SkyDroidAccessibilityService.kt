package com.skydroid.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.skydroid.app.safety.BankingAppDetector
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * Core AccessibilityService for SkyDroid:
 * - Reads the active UI tree into a compact, numbered, redacted [ScreenSnapshot].
 * - Performs gesture & node actions (tap, long press, type, swipe, scroll, back, home).
 * - Takes compressed screenshots (API 30+) ONLY when explicitly requested for sparse screens with vision enabled.
 * - Detects user touch interactions (outside self-dispatched action windows) to trigger immediate STOP.
 */
class SkyDroidAccessibilityService : AccessibilityService() {

    private val screenshotExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var lastSelfActionTimestampMs: Long = 0L

    @Volatile
    private var currentForegroundPackage: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
        refreshSnapshot()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString().orEmpty()

        // Track foreground app (ignore our own overlay package when detecting target app)
        if (pkg.isNotEmpty() && pkg != packageName) {
            when (event.eventType) {
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                    if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                        currentForegroundPackage = pkg
                    } else if (currentForegroundPackage.isEmpty()) {
                        currentForegroundPackage = pkg
                    }
                }
            }
        }

        // Heuristic touch-to-stop detection when the user manually touches the screen
        if (event.eventType == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START) {
            val elapsed = SystemClock.elapsedRealtime() - lastSelfActionTimestampMs
            if (elapsed > SELF_ACTION_GRACE_MS && pkg != packageName) {
                _userTouchEvents.tryEmit(System.currentTimeMillis())
            }
        }
    }

    override fun onInterrupt() {
        _userTouchEvents.tryEmit(System.currentTimeMillis())
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        _isConnected.value = false
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _isConnected.value = false
        if (instance === this) instance = null
        screenshotExecutor.shutdownNow()
        super.onDestroy()
    }

    /** Captures a fresh, redacted, compact snapshot of the current screen. */
    fun captureSnapshot(): ScreenSnapshot {
        val (w, h) = getScreenDimensions()
        val rootInfo = resolveActiveRoot()
        val pkg = rootInfo?.packageName?.toString()?.takeIf { it.isNotBlank() }
            ?: currentForegroundPackage.ifBlank { "unknown" }
        val appName = resolveAppLabel(pkg)

        val rawRoot = rootInfo?.let { convertToRawNode(it, depth = 0) }
        val snapshot = UiTreeFormatter.buildSnapshot(
            root = rawRoot,
            packageName = pkg,
            appName = appName,
            screenWidth = w,
            screenHeight = h
        )
        _latestSnapshot.value = snapshot
        return snapshot
    }

    fun refreshSnapshot(): ScreenSnapshot = captureSnapshot()

    /** Marks that SkyDroid is about to dispatch an action so touch-to-stop won't cancel itself. */
    fun markSelfActionStart() {
        lastSelfActionTimestampMs = SystemClock.elapsedRealtime()
    }

    /** Performs a tap at element bounds center (preferring node click when safe, falling back to gesture). */
    suspend fun tapElement(element: ElementSnapshot): Boolean {
        markSelfActionStart()
        val node = findNodeByBoundsAndLabel(element)
        if (node != null && node.isClickable) {
            val clicked = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (clicked) return true
        }
        return dispatchTapGesture(element.bounds.centerX.toFloat(), element.bounds.centerY.toFloat(), 90L)
    }

    /** Performs a long press at element bounds center. */
    suspend fun longPressElement(element: ElementSnapshot): Boolean {
        markSelfActionStart()
        val node = findNodeByBoundsAndLabel(element)
        if (node != null && node.isLongClickable) {
            val pressed = node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
            if (pressed) return true
        }
        return dispatchTapGesture(element.bounds.centerX.toFloat(), element.bounds.centerY.toFloat(), 680L)
    }

    /** Types text into an editable node and optionally triggers IME search/enter action. */
    suspend fun typeText(element: ElementSnapshot, text: String, pressEnter: Boolean): Boolean {
        markSelfActionStart()
        // Focus by tapping first if needed
        val targetNode = findNodeByBoundsAndLabel(element)
        if (targetNode == null) {
            // Tap the coordinates to focus, then try focused node
            dispatchTapGesture(element.bounds.centerX.toFloat(), element.bounds.centerY.toFloat(), 80L)
            kotlinx.coroutines.delay(250)
        }
        val node = findNodeByBoundsAndLabel(element)
            ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return false

        // Safety belt: never type into password nodes
        if (node.isPassword) return false

        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val typed = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        if (typed && pressEnter && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            kotlinx.coroutines.delay(180)
            node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return typed
    }

    /** Scrolls an element or performs a cardinal swipe gesture across the screen. */
    suspend fun scroll(direction: String, element: ElementSnapshot?): Boolean {
        markSelfActionStart()
        val dir = direction.lowercase()
        if (element != null) {
            val node = findNodeByBoundsAndLabel(element)
            if (node != null && node.isScrollable) {
                val action = when (dir) {
                    "down", "right", "forward" -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    "up", "left", "backward" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    else -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                }
                if (node.performAction(action)) return true
            }
        }
        // Gesture fallback (note: scrolling "down" moves finger upward)
        val swipeDir = when (dir) {
            "down" -> "up"
            "up" -> "down"
            "right" -> "left"
            "left" -> "right"
            else -> "up"
        }
        return swipe(swipeDir, distanceRatio = 0.55f)
    }

    /** Dispatches a smooth swipe gesture across the screen. */
    suspend fun swipe(direction: String, distanceRatio: Float = 0.55f): Boolean {
        markSelfActionStart()
        val (w, h) = getScreenDimensions()
        val ratio = distanceRatio.coerceIn(0.15f, 0.85f)
        val cx = w / 2f
        val cy = h / 2f
        val dx = (w * ratio) / 2f
        val dy = (h * ratio) / 2f

        val (startX, startY, endX, endY) = when (direction.lowercase()) {
            "up" -> listOf(cx, cy + dy, cx, cy - dy)
            "down" -> listOf(cx, cy - dy, cx, cy + dy)
            "left" -> listOf(cx + dx, cy, cx - dx, cy)
            "right" -> listOf(cx - dx, cy, cx + dx, cy)
            else -> return false
        }
        return dispatchSwipeGesture(startX, startY, endX, endY, 320L)
    }

    suspend fun swipeCoordinates(startX: Float, startY: Float, endX: Float, endY: Float): Boolean {
        markSelfActionStart()
        return dispatchSwipeGesture(startX, startY, endX, endY, 320L)
    }

    fun performBack(): Boolean {
        markSelfActionStart()
        return performGlobalAction(GLOBAL_ACTION_BACK)
    }

    fun performHome(): Boolean {
        markSelfActionStart()
        return performGlobalAction(GLOBAL_ACTION_HOME)
    }

    /**
     * Captures a scaled JPEG screenshot (base64 data URI) on API 30+.
     * NEVER captures screenshots inside blocked banking/wallet/password-manager apps.
     */
    suspend fun captureScreenshotBase64(activePackage: String, appLabel: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        if (BankingAppDetector.isBlockedApp(activePackage, appLabel)) return null

        return withTimeoutOrNull(4_000L) {
            suspendCancellableCoroutine { cont: CancellableContinuation<String?> ->
                try {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        screenshotExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                var hwBitmap: Bitmap? = null
                                var softBitmap: Bitmap? = null
                                var scaled: Bitmap? = null
                                try {
                                    hwBitmap = Bitmap.wrapHardwareBuffer(
                                        screenshot.hardwareBuffer,
                                        screenshot.colorSpace
                                    )
                                    screenshot.hardwareBuffer.close()
                                    if (hwBitmap == null) {
                                        if (cont.isActive) cont.resume(null)
                                        return
                                    }
                                    softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                    val maxDim = 960
                                    val scale = minOf(
                                        1f,
                                        maxDim.toFloat() / maxOf(softBitmap.width, softBitmap.height)
                                    )
                                    scaled = if (scale < 1f) {
                                        Bitmap.createScaledBitmap(
                                            softBitmap,
                                            (softBitmap.width * scale).toInt().coerceAtLeast(1),
                                            (softBitmap.height * scale).toInt().coerceAtLeast(1),
                                            true
                                        )
                                    } else {
                                        softBitmap
                                    }
                                    val out = ByteArrayOutputStream()
                                    scaled.compress(Bitmap.CompressFormat.JPEG, 68, out)
                                    val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                                    if (cont.isActive) cont.resume("data:image/jpeg;base64,$b64")
                                } catch (_: Exception) {
                                    if (cont.isActive) cont.resume(null)
                                } finally {
                                    if (scaled != null && scaled !== softBitmap) scaled.recycle()
                                    softBitmap?.recycle()
                                    hwBitmap?.recycle()
                                }
                            }

                            override fun onFailure(errorCode: Int) {
                                if (cont.isActive) cont.resume(null)
                            }
                        }
                    )
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private suspend fun dispatchTapGesture(x: Float, y: Float, durationMs: Long): Boolean {
        val (w, h) = getScreenDimensions()
        val safeX = x.coerceIn(1f, (w - 1).coerceAtLeast(1).toFloat())
        val safeY = y.coerceIn(1f, (h - 1).coerceAtLeast(1).toFloat())
        val path = Path().apply { moveTo(safeX, safeY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    private suspend fun dispatchSwipeGesture(
        x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long
    ): Boolean {
        val (w, h) = getScreenDimensions()
        val path = Path().apply {
            moveTo(x1.coerceIn(1f, (w - 1).toFloat()), y1.coerceIn(1f, (h - 1).toFloat()))
            lineTo(x2.coerceIn(1f, (w - 1).toFloat()), y2.coerceIn(1f, (h - 1).toFloat()))
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription): Boolean {
        return withTimeoutOrNull(2_500L) {
            suspendCancellableCoroutine { cont ->
                val accepted = dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    null
                )
                if (!accepted && cont.isActive) {
                    cont.resume(false)
                }
            }
        } ?: false
    }

    private fun resolveActiveRoot(): AccessibilityNodeInfo? {
        // Prefer the active window that is NOT our own app overlay bubble
        val interactiveWindows = windows
        if (!interactiveWindows.isNullOrEmpty()) {
            val candidate = interactiveWindows
                .sortedByDescending { it.layer }
                .firstOrNull { win ->
                    val root = win.root
                    root != null && root.packageName?.toString() != packageName &&
                        win.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION
                }
            if (candidate?.root != null) return candidate.root
        }
        return rootInActiveWindow
    }

    private fun convertToRawNode(info: AccessibilityNodeInfo, depth: Int): RawUiNode {
        val rect = Rect()
        info.getBoundsInScreen(rect)
        val children = if (depth < MAX_TREE_DEPTH) {
            val list = mutableListOf<RawUiNode>()
            for (i in 0 until info.childCount) {
                val child = info.getChild(i) ?: continue
                list.add(convertToRawNode(child, depth + 1))
            }
            list
        } else {
            emptyList()
        }

        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            info.hintText?.toString()
        } else null

        return RawUiNode(
            className = info.className?.toString().orEmpty(),
            text = info.text?.toString(),
            contentDescription = info.contentDescription?.toString(),
            hintText = hint,
            viewIdResourceName = info.viewIdResourceName,
            bounds = ElementBounds(rect.left, rect.top, rect.right, rect.bottom),
            isVisibleToUser = info.isVisibleToUser,
            isEnabled = info.isEnabled,
            isClickable = info.isClickable,
            isLongClickable = info.isLongClickable,
            isEditable = info.isEditable,
            isScrollable = info.isScrollable,
            isCheckable = info.isCheckable,
            isChecked = info.isChecked,
            isPassword = info.isPassword,
            isFocused = info.isFocused,
            children = children
        )
    }

    private fun findNodeByBoundsAndLabel(target: ElementSnapshot): AccessibilityNodeInfo? {
        val root = resolveActiveRoot() ?: return null
        val rect = Rect()
        fun search(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
            if (depth > MAX_TREE_DEPTH) return null
            node.getBoundsInScreen(rect)
            val closeMatch = kotlin.math.abs(rect.left - target.bounds.left) <= 10 &&
                kotlin.math.abs(rect.top - target.bounds.top) <= 10 &&
                kotlin.math.abs(rect.right - target.bounds.right) <= 10 &&
                kotlin.math.abs(rect.bottom - target.bounds.bottom) <= 10
            if (closeMatch && node.isVisibleToUser && node.isEnabled) {
                return node
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                val found = search(child, depth + 1)
                if (found != null) return found
            }
            return null
        }
        return search(root, 0)
    }

    private fun getScreenDimensions(): Pair<Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            resources.displayMetrics.widthPixels to resources.displayMetrics.heightPixels
        }
    }

    private fun resolveAppLabel(pkg: String): String {
        if (pkg == "unknown") return "Unknown"
        return try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            pkg.substringAfterLast('.')
        }
    }

    companion object {
        private const val MAX_TREE_DEPTH = 32
        private const val SELF_ACTION_GRACE_MS = 950L

        @Volatile
        var instance: SkyDroidAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _latestSnapshot = MutableStateFlow<ScreenSnapshot?>(null)
        val latestSnapshot: StateFlow<ScreenSnapshot?> = _latestSnapshot.asStateFlow()

        private val _userTouchEvents = MutableSharedFlow<Long>(extraBufferCapacity = 8)
        val userTouchEvents: SharedFlow<Long> = _userTouchEvents.asSharedFlow()
    }
}
