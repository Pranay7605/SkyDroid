package com.skydroid.app.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.skydroid.app.MainActivity
import com.skydroid.app.R
import com.skydroid.app.SkyDroidApplication
import com.skydroid.app.agent.AgentPhase
import com.skydroid.app.agent.AgentUiState
import com.skydroid.app.data.prefs.AppSettings
import com.skydroid.app.voice.VoiceCommandEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Floating bubble foreground service offering instant voice (EN/TE) & text control,
 * live step status, safety confirmation banner, big STOP button, and outside-touch STOP.
 */
class OverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private lateinit var voiceEngine: VoiceCommandEngine

    private var rootContainer: FrameLayout? = null
    private var collapsedBubble: FrameLayout? = null
    private var bubbleStatusDot: View? = null
    private var expandedCard: LinearLayout? = null
    private var statusBadge: TextView? = null
    private var statusDetail: TextView? = null
    private var thoughtText: TextView? = null
    private var confirmBanner: LinearLayout? = null
    private var confirmMessage: TextView? = null
    private var commandInput: EditText? = null
    private var micBtn: Button? = null
    private var langBtn: Button? = null
    private var stopBtn: Button? = null
    private var sendBtn: Button? = null

    private var layoutParams: WindowManager.LayoutParams? = null
    private var isExpanded = false
    private var activeLocale = AppSettings.DEFAULT_VOICE_LOCALE

    private val app get() = application as SkyDroidApplication

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
        voiceEngine = VoiceCommandEngine(this)

        createNotificationChannel()
        startForegroundSafely()

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        buildOverlayView()
        _isOverlayActive.value = true

        // Sync preferred voice language
        scope.launch {
            app.settingsRepository.settingsFlow.collectLatest { s ->
                activeLocale = s.voiceLocale
                langBtn?.text = if (activeLocale.startsWith("te")) "TE" else "EN"
            }
        }

        // Render live agent state
        scope.launch {
            app.agentController.state.collectLatest { state ->
                renderAgentState(state)
                updateNotification(state)
            }
        }

        // Render live voice transcript & listening indicator
        scope.launch {
            voiceEngine.state.collectLatest { vs ->
                if (vs.isListening) {
                    micBtn?.text = "●"
                    micBtn?.background = pillDrawable(COLOR_CORAL, 14f)
                    if (vs.partialText.isNotBlank()) {
                        commandInput?.setText(vs.partialText)
                        commandInput?.setSelection(vs.partialText.length)
                    }
                    statusBadge?.text = if (vs.locale.startsWith("te")) "LISTENING (తెలుగు)…" else "LISTENING (EN)…"
                } else {
                    micBtn?.text = "MIC"
                    micBtn?.background = pillDrawable(COLOR_INDIGO, 14f)
                    vs.errorMessage?.let { err ->
                        statusDetail?.text = err
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_TASK -> {
                voiceEngine.stopListening()
                app.agentController.stop("Stopped from notification")
            }
            ACTION_DISMISS_OVERLAY -> {
                stopSelf()
            }
            ACTION_EXPAND -> {
                setExpanded(true)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        _isOverlayActive.value = false
        voiceEngine.release()
        rootContainer?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        rootContainer = null
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundSafely() {
        val notification = buildNotification("Ready for voice or text command", running = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildOverlayView() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Non-focusable when collapsed; FLAG_WATCH_OUTSIDE_TOUCH allows touch-to-stop where Android permits
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18)
            y = dp(180)
        }
        layoutParams = params

        val root = object : FrameLayout(this) {
            override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
                // Stop immediately when user touches anywhere outside the bubble during active automation
                if (ev?.action == MotionEvent.ACTION_OUTSIDE) {
                    if (app.agentController.state.value.isRunning) {
                        app.agentController.onExternalTouchDetected()
                    }
                }
                return super.dispatchTouchEvent(ev)
            }
        }

        // --- Collapsed Draggable Floating Bubble ---
        val bubbleSize = dp(58)
        val bubble = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(bubbleSize, bubbleSize)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                colors = intArrayOf(Color.parseColor("#0F172A"), Color.parseColor("#1E293B"))
                setStroke(dp(2), COLOR_CYAN)
            }
            elevation = dp(10).toFloat()
        }

        val bubbleIcon = TextView(this).apply {
            text = "SD"
            setTextColor(COLOR_CYAN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val dotSize = dp(12)
        val statusDot = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(dotSize, dotSize, Gravity.TOP or Gravity.END).apply {
                topMargin = dp(4)
                marginEnd = dp(4)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_EMERALD)
                setStroke(dp(2), COLOR_BG)
            }
        }
        bubble.addView(bubbleIcon)
        bubble.addView(statusDot)
        attachDragAndTapListener(bubble)

        // --- Expanded Control Card ---
        val cardWidth = (resources.displayMetrics.widthPixels - dp(28)).coerceAtMost(dp(340))
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(cardWidth, FrameLayout.LayoutParams.WRAP_CONTENT)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(COLOR_CARD)
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            elevation = dp(14).toFloat()
        }

        // Header row: Brand + Status Badge + Collapse + Close
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val badge = TextView(this).apply {
            text = "SKYDROID • READY"
            setTextColor(COLOR_CYAN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val minBtn = TextView(this).apply {
            text = " — "
            setTextColor(COLOR_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setOnClickListener { setExpanded(false) }
        }
        val closeBtn = TextView(this).apply {
            text = " ✕ "
            setTextColor(COLOR_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(8), dp(2), dp(4), dp(2))
            setOnClickListener { stopSelf() }
        }
        headerRow.addView(badge)
        headerRow.addView(minBtn)
        headerRow.addView(closeBtn)
        card.addView(headerRow)

        // Live step status
        val detail = TextView(this).apply {
            text = "Ready for voice or text command"
            setTextColor(COLOR_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(6), 0, dp(2))
        }
        card.addView(detail)

        // Streaming thought snippet
        val thought = TextView(this).apply {
            visibility = View.GONE
            setTextColor(COLOR_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.START
            setPadding(0, dp(2), 0, dp(6))
        }
        card.addView(thought)

        // Safety Confirmation Banner (hidden unless sensitive action pending)
        val confirmBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#2A1D08"))
                setStroke(dp(1), COLOR_AMBER)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
                bottomMargin = dp(6)
            }
        }
        val confirmMsg = TextView(this).apply {
            setTextColor(Color.parseColor("#FDE68A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val confirmActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        val approveBtn = Button(this).apply {
            text = "ALLOW"
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            background = pillDrawable(COLOR_EMERALD, 10f)
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6) }
            setOnClickListener { app.agentController.resolveConfirmation(true) }
        }
        val denyBtn = Button(this).apply {
            text = "DENY"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            background = pillDrawable(COLOR_CORAL, 10f)
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            setOnClickListener { app.agentController.resolveConfirmation(false) }
        }
        confirmActions.addView(approveBtn)
        confirmActions.addView(denyBtn)
        confirmBox.addView(confirmMsg)
        confirmBox.addView(confirmActions)
        card.addView(confirmBox)

        // Input row: Language Toggle + Text Box + Mic + Send
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        val localeToggle = Button(this).apply {
            text = if (activeLocale.startsWith("te")) "TE" else "EN"
            setTextColor(COLOR_CYAN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, 0)
            background = pillDrawable(Color.parseColor("#1E293B"), 10f)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(6) }
            setOnClickListener {
                val next = if (activeLocale.startsWith("te")) {
                    AppSettings.LOCALE_ENGLISH_IN
                } else {
                    AppSettings.LOCALE_TELUGU
                }
                activeLocale = next
                text = if (next.startsWith("te")) "TE" else "EN"
                scope.launch { app.settingsRepository.setVoiceLocale(next) }
            }
        }

        val input = EditText(this).apply {
            hint = "Ask SkyDroid…"
            setHintTextColor(COLOR_MUTED)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            inputType = InputType.TYPE_CLASS_TEXT
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#172033"))
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(6) }
            setOnEditorActionListener { _, _, _ ->
                submitInput()
                true
            }
        }

        val mic = Button(this).apply {
            text = "MIC"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, 0)
            background = pillDrawable(COLOR_INDIGO, 12f)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(40)).apply { marginEnd = dp(6) }
            setOnClickListener { toggleVoice() }
        }

        val send = Button(this).apply {
            text = "GO"
            setTextColor(Color.parseColor("#04121F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, 0)
            background = pillDrawable(COLOR_CYAN, 12f)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(40))
            setOnClickListener { submitInput() }
        }

        inputRow.addView(localeToggle)
        inputRow.addView(input)
        inputRow.addView(mic)
        inputRow.addView(send)
        card.addView(inputRow)

        // BIG STOP Button
        val stop = Button(this).apply {
            text = "■  STOP"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            background = pillDrawable(COLOR_CORAL, 14f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply { topMargin = dp(10) }
            setOnClickListener {
                voiceEngine.stopListening()
                app.agentController.stop("Stopped by user")
            }
        }
        card.addView(stop)

        root.addView(bubble)
        root.addView(card)

        rootContainer = root
        collapsedBubble = bubble
        bubbleStatusDot = statusDot
        expandedCard = card
        statusBadge = badge
        statusDetail = detail
        thoughtText = thought
        confirmBanner = confirmBox
        confirmMessage = confirmMsg
        commandInput = input
        micBtn = mic
        langBtn = localeToggle
        stopBtn = stop
        sendBtn = send

        windowManager.addView(root, params)
    }

    private fun attachDragAndTapListener(view: View) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        view.setOnTouchListener { _, event ->
            val params = layoutParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    try {
                        windowManager.updateViewLayout(rootContainer, params)
                    } catch (_: Exception) {
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        setExpanded(true)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun setExpanded(expand: Boolean) {
        isExpanded = expand
        collapsedBubble?.visibility = if (expand) View.GONE else View.VISIBLE
        expandedCard?.visibility = if (expand) View.VISIBLE else View.GONE

        val params = layoutParams ?: return
        params.flags = if (expand) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        }
        try {
            windowManager.updateViewLayout(rootContainer, params)
        } catch (_: Exception) {
        }
    }

    private fun toggleVoice() {
        if (voiceEngine.state.value.isListening) {
            voiceEngine.stopListening()
        } else {
            voiceEngine.startListening(activeLocale) { transcript, locale ->
                commandInput?.setText(transcript)
                app.agentController.startCommand(transcript, source = "VOICE", language = locale)
            }
        }
    }

    private fun submitInput() {
        val text = commandInput?.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        val current = app.agentController.state.value
        if (current.phase == AgentPhase.WAITING_USER_INPUT) {
            app.agentController.submitUserAnswer(text)
        } else {
            app.agentController.startCommand(text, source = "TEXT", language = activeLocale)
        }
        commandInput?.setText("")
    }

    private fun renderAgentState(state: AgentUiState) {
        val dotColor = when (state.phase) {
            AgentPhase.IDLE -> COLOR_EMERALD
            AgentPhase.WAITING_CONFIRMATION, AgentPhase.WAITING_USER_INPUT -> COLOR_AMBER
            AgentPhase.FAILED, AgentPhase.STOPPED -> COLOR_CORAL
            AgentPhase.COMPLETED -> COLOR_EMERALD
            else -> COLOR_CYAN
        }
        bubbleStatusDot?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(dotColor)
            setStroke(dp(2), COLOR_BG)
        }

        val visionSuffix = if (state.usingVision) " • VISION" else ""
        statusBadge?.text = when (state.phase) {
            AgentPhase.IDLE -> "SKYDROID • READY"
            AgentPhase.OBSERVING -> "STEP ${state.stepCount}/${state.maxSteps} • OBSERVING$visionSuffix"
            AgentPhase.THINKING -> "STEP ${state.stepCount}/${state.maxSteps} • THINKING"
            AgentPhase.ACTING -> "STEP ${state.stepCount}/${state.maxSteps} • ACTING"
            AgentPhase.VERIFYING -> "STEP ${state.stepCount}/${state.maxSteps} • VERIFYING"
            AgentPhase.WAITING_CONFIRMATION -> "SAFETY CHECK REQUIRED"
            AgentPhase.WAITING_USER_INPUT -> "NEEDS YOUR INPUT"
            AgentPhase.COMPLETED -> "COMPLETED"
            AgentPhase.STOPPED -> "STOPPED"
            AgentPhase.FAILED -> "ATTENTION"
        }
        statusBadge?.setTextColor(dotColor)
        statusDetail?.text = state.statusMessage

        if (state.streamingThought.isNotBlank() && state.phase == AgentPhase.THINKING) {
            thoughtText?.visibility = View.VISIBLE
            thoughtText?.text = state.streamingThought
        } else {
            thoughtText?.visibility = View.GONE
        }

        // Confirmation banner
        val pending = state.pendingConfirmation
        if (pending != null) {
            confirmBanner?.visibility = View.VISIBLE
            confirmMessage?.text = "${pending.category.label}: ${pending.reason}"
            if (!isExpanded) setExpanded(true)
        } else {
            confirmBanner?.visibility = View.GONE
        }

        // Change input hint when ask_user is active
        commandInput?.hint = if (state.phase == AgentPhase.WAITING_USER_INPUT) {
            "Type your answer…"
        } else {
            "Ask SkyDroid…"
        }
        stopBtn?.visibility = if (state.isRunning) View.VISIBLE else View.GONE
    }

    private fun updateNotification(state: AgentUiState) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(
            NOTIFICATION_ID,
            buildNotification(state.statusMessage, running = state.isRunning)
        )
    }

    private fun buildNotification(text: String, running: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val dismissIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, OverlayService::class.java).setAction(ACTION_DISMISS_OVERLAY),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(if (running) getString(R.string.overlay_notification_running) else getString(R.string.overlay_notification_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .apply {
                if (running) {
                    addAction(0, getString(R.string.action_stop), stopIntent)
                }
                addAction(0, "Hide Bubble", dismissIntent)
            }
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.overlay_notification_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent status and instant STOP control for SkyDroid"
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun pillDrawable(color: Int, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dp(radiusDp.toInt()).toFloat()
            setColor(color)
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    companion object {
        const val CHANNEL_ID = "skydroid_overlay_channel"
        const val NOTIFICATION_ID = 7001
        const val ACTION_STOP_TASK = "com.skydroid.app.ACTION_STOP_TASK"
        const val ACTION_DISMISS_OVERLAY = "com.skydroid.app.ACTION_DISMISS_OVERLAY"
        const val ACTION_EXPAND = "com.skydroid.app.ACTION_EXPAND"

        private val _isOverlayActive = MutableStateFlow(false)
        val isOverlayActive: StateFlow<Boolean> = _isOverlayActive.asStateFlow()

        fun start(context: Context, expand: Boolean = false) {
            val intent = Intent(context, OverlayService::class.java).apply {
                if (expand) action = ACTION_EXPAND
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OverlayService::class.java))
        }
    }
}

private val COLOR_BG = Color.parseColor("#080B12")
private val COLOR_CARD = Color.parseColor("#EE0E1525")
private val COLOR_CYAN = Color.parseColor("#38BDF8")
private val COLOR_INDIGO = Color.parseColor("#818CF8")
private val COLOR_EMERALD = Color.parseColor("#34D399")
private val COLOR_AMBER = Color.parseColor("#FBBF24")
private val COLOR_CORAL = Color.parseColor("#F43F5E")
private val COLOR_TEXT = Color.parseColor("#F1F5F9")
private val COLOR_MUTED = Color.parseColor("#94A3B8")
