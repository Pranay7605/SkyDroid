package com.skydroid.app.agent

import com.skydroid.app.accessibility.AppLauncher
import com.skydroid.app.accessibility.ScreenSnapshot
import com.skydroid.app.accessibility.SkyDroidAccessibilityService
import com.skydroid.app.accessibility.UiTreeFormatter
import com.skydroid.app.data.db.TaskEntity
import com.skydroid.app.data.db.TaskHistoryDao
import com.skydroid.app.data.db.TaskStepEntity
import com.skydroid.app.data.prefs.SettingsRepository
import com.skydroid.app.llm.ChatMessage
import com.skydroid.app.llm.LlmToolCall
import com.skydroid.app.llm.OpenAiCompatibleClient
import com.skydroid.app.llm.ToolRegistry
import com.skydroid.app.safety.BankingAppDetector
import com.skydroid.app.safety.SafetyGuard
import com.skydroid.app.security.EndpointPolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Orchestrates the complete SkyDroid agent loop:
 * - Local fast-path execution without calling the LLM
 * - Observe -> Think (streaming SSE tool calling) -> SafetyGuard -> Act -> Verify screen change
 * - Screenshot fallback ONLY when vision is enabled AND the UI tree is sparse (never on banking apps)
 * - Stops at 25 steps, 3 repeated action+screen signatures, STOP button, or user touch interrupt
 * - Persists every run and redacted step to Room task history
 */
class AgentController(
    private val appLauncher: AppLauncher,
    private val settingsRepository: SettingsRepository,
    private val llmClient: OpenAiCompatibleClient,
    private val historyDao: TaskHistoryDao,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val _state = MutableStateFlow(AgentUiState())
    val state: StateFlow<AgentUiState> = _state.asStateFlow()

    private var activeJob: Job? = null
    private var currentTaskId: Long? = null
    private val stopRequested = AtomicBoolean(false)

    private var confirmationDeferred: CompletableDeferred<Boolean>? = null
    private var userAnswerDeferred: CompletableDeferred<String>? = null

    init {
        // React immediately when AccessibilityService detects a manual user touch
        scope.launch {
            SkyDroidAccessibilityService.userTouchEvents.collect {
                if (_state.value.isRunning &&
                    _state.value.phase != AgentPhase.WAITING_CONFIRMATION &&
                    _state.value.phase != AgentPhase.WAITING_USER_INPUT
                ) {
                    val touchStopEnabled = settingsRepository.getCurrentSettings().touchToStopEnabled
                    if (touchStopEnabled) {
                        stop("Stopped — screen touch detected")
                    }
                }
            }
        }
    }

    fun startCommand(
        rawCommand: String,
        source: String = "TEXT",
        language: String = "en-IN"
    ) {
        val command = rawCommand.trim()
        if (command.isEmpty()) return

        stop("Replacing with new command")
        stopRequested.set(false)

        activeJob = scope.launch {
            runCommandPipeline(command, source, language)
        }
    }

    fun stop(reason: String = "Stopped by user") {
        stopRequested.set(true)
        confirmationDeferred?.complete(false)
        confirmationDeferred = null
        userAnswerDeferred?.cancel()
        userAnswerDeferred = null

        activeJob?.cancel()
        activeJob = null

        val current = _state.value
        if (current.isRunning) {
            _state.update {
                it.copy(
                    phase = AgentPhase.STOPPED,
                    statusMessage = reason,
                    pendingConfirmation = null,
                    pendingQuestion = null,
                    lastResultSummary = reason
                )
            }
            val taskId = currentTaskId
            if (taskId != null) {
                scope.launch(Dispatchers.IO) {
                    historyDao.completeTask(
                        taskId = taskId,
                        status = "STOPPED",
                        summary = reason,
                        stepsCount = current.stepCount
                    )
                }
            }
        }
    }

    /** Called by the Overlay/App UI when the user touches outside the floating bubble during a run. */
    fun onExternalTouchDetected() {
        if (!_state.value.isRunning) return
        if (_state.value.phase == AgentPhase.WAITING_CONFIRMATION ||
            _state.value.phase == AgentPhase.WAITING_USER_INPUT
        ) {
            return
        }
        scope.launch {
            val enabled = settingsRepository.getCurrentSettings().touchToStopEnabled
            if (enabled && _state.value.isRunning) {
                stop("Stopped — you touched the screen")
            }
        }
    }

    fun resolveConfirmation(approved: Boolean) {
        confirmationDeferred?.complete(approved)
        confirmationDeferred = null
    }

    fun submitUserAnswer(answer: String) {
        val trimmed = answer.trim()
        if (trimmed.isNotEmpty()) {
            userAnswerDeferred?.complete(trimmed)
            userAnswerDeferred = null
        }
    }

    fun dismissBanner() {
        if (!_state.value.isRunning) {
            _state.update { AgentUiState() }
        }
    }

    private suspend fun runCommandPipeline(command: String, source: String, language: String) {
        val startMs = System.currentTimeMillis()
        val localCmd = LocalCommandRouter.parse(command)

        val taskId = historyDao.insertTask(
            TaskEntity(
                command = command,
                source = source,
                language = language,
                mode = if (localCmd != null) "LOCAL" else "LLM",
                status = "RUNNING",
                summary = "",
                stepsCount = 0,
                startedAtMs = startMs
            )
        )
        currentTaskId = taskId

        _state.value = AgentUiState(
            phase = AgentPhase.OBSERVING,
            activeCommand = command,
            stepCount = 0,
            maxSteps = MAX_STEPS,
            statusMessage = if (localCmd != null) "Running quick local command…" else "Observing screen…"
        )

        // 1. Local fast-path (no LLM call!)
        if (localCmd != null) {
            val localHandled = executeLocalCommand(taskId, localCmd)
            if (localHandled) return
        }

        // 2. Require AccessibilityService for full UI automation loop
        val service = SkyDroidAccessibilityService.instance
        if (service == null) {
            finishTask(
                taskId,
                AgentPhase.FAILED,
                "FAILED",
                "Accessibility service is disabled. Enable SkyDroid in Settings → Accessibility.",
                0
            )
            return
        }

        // 3. Validate LLM configuration
        val settings = settingsRepository.getCurrentSettings()
        val apiKey = settingsRepository.readDecryptedApiKey()
        val endpointCheck = EndpointPolicy.validateAndNormalizeBaseUrl(settings.baseUrl)
        if (endpointCheck is EndpointPolicy.ValidationResult.Invalid) {
            finishTask(taskId, AgentPhase.FAILED, "FAILED", endpointCheck.reason, 0)
            return
        }
        val isLocal = (endpointCheck as EndpointPolicy.ValidationResult.Valid).isLocalHttp
        if (!isLocal && apiKey.isBlank()) {
            finishTask(
                taskId,
                AgentPhase.FAILED,
                "FAILED",
                "No API key saved. Add your API key in Settings (encrypted with Android Keystore).",
                0
            )
            return
        }

        // 4. Multi-step LLM Observe → Act → Verify loop
        val conversation = mutableListOf<ChatMessage>(
            ChatMessage.System(ToolRegistry.SYSTEM_PROMPT)
        )

        val repeatCounter = mutableMapOf<String, Int>()
        var lastActionFeedback: String? = null
        var step = 0

        while (step < MAX_STEPS && !stopRequested.get()) {
            step++

            // OBSERVE
            _state.update {
                it.copy(
                    phase = AgentPhase.OBSERVING,
                    stepCount = step,
                    statusMessage = "Step $step/$MAX_STEPS: Reading screen…",
                    streamingThought = "",
                    usingVision = false
                )
            }
            val beforeSnapshot = service.captureSnapshot()
            _state.update { it.copy(activeAppName = beforeSnapshot.appName) }

            if (beforeSnapshot.isBlockedApp) {
                val msg = beforeSnapshot.blockedReason
                    ?: "Blocked for safety inside ${beforeSnapshot.appName}."
                recordStep(taskId, step, "observe", msg, "BLOCKED", null)
                finishTask(taskId, AgentPhase.FAILED, "BLOCKED", msg, step)
                return
            }

            // Capture screenshot ONLY when vision is enabled AND UI tree is sparse
            val shouldAttachScreenshot = settings.visionEnabled &&
                beforeSnapshot.isSparseForVision &&
                !beforeSnapshot.isBlockedApp
            val screenshotUri = if (shouldAttachScreenshot) {
                _state.update { it.copy(usingVision = true, statusMessage = "Step $step/$MAX_STEPS: Capturing visual fallback…") }
                service.captureScreenshotBase64(beforeSnapshot.packageName, beforeSnapshot.appName)
            } else null

            // Build prompt text (strictly keep on-screen text inside <screen_state_data> delimiters)
            val obsPrompt = buildString {
                if (step == 1) {
                    appendLine("User command: $command")
                    appendLine("Voice/input language: $language")
                }
                if (lastActionFeedback != null) {
                    appendLine("Previous action result: $lastActionFeedback")
                }
                appendLine(UiTreeFormatter.wrapForLlm(beforeSnapshot))
                if (screenshotUri != null) {
                    appendLine("Note: The UI tree looked sparse, so a screenshot is attached.")
                }
                append("Choose the single best next tool call.")
            }

            // Trim older observations to stay token-efficient while preserving system + recent history
            trimConversationWindow(conversation)
            conversation.add(
                if (screenshotUri != null) {
                    ChatMessage.UserWithImage(obsPrompt, screenshotUri)
                } else {
                    ChatMessage.UserText(obsPrompt)
                }
            )

            // THINK (streaming SSE)
            _state.update {
                it.copy(
                    phase = AgentPhase.THINKING,
                    statusMessage = "Step $step/$MAX_STEPS: Thinking…",
                    streamingThought = ""
                )
            }

            val turn = try {
                llmClient.streamChatCompletion(
                    baseUrl = settings.baseUrl,
                    apiKey = apiKey,
                    model = settings.modelName,
                    messages = conversation,
                    includeTools = true,
                    onTextDelta = { delta ->
                        _state.update { current ->
                            current.copy(
                                streamingThought = (current.streamingThought + delta).takeLast(180)
                            )
                        }
                    }
                )
            } catch (e: Exception) {
                val err = e.message ?: "LLM call failed"
                recordStep(taskId, step, "llm", err, "FAILED", null)
                finishTask(taskId, AgentPhase.FAILED, "FAILED", err, step)
                return
            }

            if (stopRequested.get()) return

            val toolCall = turn.toolCalls.firstOrNull()
            if (toolCall == null) {
                val summary = turn.content.trim().ifBlank { "Task finished." }
                recordStep(taskId, step, "done", summary, "OK", null)
                finishTask(taskId, AgentPhase.COMPLETED, "COMPLETED", summary, step)
                return
            }

            conversation.add(ChatMessage.Assistant(turn.content, listOf(toolCall)))

            // Repeat loop detection (3 identical action+screen signatures -> stop)
            val signature = "${beforeSnapshot.screenHash}|${toolCall.name}|${toolCall.argumentsJson}"
            val repeatCount = (repeatCounter[signature] ?: 0) + 1
            repeatCounter[signature] = repeatCount
            if (repeatCount >= MAX_REPEATS) {
                val msg = "Stopped after repeating the same action $MAX_REPEATS times (${toolCall.name}) without progress."
                recordStep(taskId, step, toolCall.name, msg, "FAILED", false)
                finishTask(taskId, AgentPhase.FAILED, "FAILED", msg, step)
                return
            }

            // ACT + VERIFY
            val outcome = executeToolCall(taskId, step, service, beforeSnapshot, toolCall)
            when (outcome) {
                is ToolStepOutcome.Finish -> {
                    finishTask(taskId, outcome.phase, outcome.dbStatus, outcome.summary, step)
                    return
                }
                is ToolStepOutcome.Continue -> {
                    lastActionFeedback = outcome.feedback
                    conversation.add(
                        ChatMessage.ToolResult(
                            toolCallId = toolCall.id,
                            toolName = toolCall.name,
                            content = outcome.feedback
                        )
                    )
                }
            }
        }

        if (!stopRequested.get()) {
            finishTask(
                taskId,
                AgentPhase.FAILED,
                "MAX_STEPS",
                "Reached maximum limit of $MAX_STEPS steps before completing the command.",
                step
            )
        }
    }

    private suspend fun executeLocalCommand(
        taskId: Long,
        cmd: LocalCommandRouter.LocalCommand
    ): Boolean {
        return when (cmd) {
            is LocalCommandRouter.LocalCommand.OpenApp -> {
                val app = appLauncher.findApp(cmd.appQuery)
                if (app == null) {
                    // Fall back to LLM if app isn't matched locally
                    return false
                }
                if (BankingAppDetector.isBlockedApp(app.packageName, app.label)) {
                    val reason = BankingAppDetector.getBlockedReason(app.packageName, app.label)
                    recordStep(taskId, 1, "open_app", reason, "BLOCKED", null)
                    finishTask(taskId, AgentPhase.FAILED, "BLOCKED", reason, 1)
                    return true
                }
                _state.update {
                    it.copy(phase = AgentPhase.ACTING, stepCount = 1, statusMessage = "Opening ${app.label}…")
                }
                val launched = appLauncher.launch(app)
                val msg = if (launched) "Opened ${app.label}" else "Could not open ${app.label}"
                recordStep(taskId, 1, "open_app", msg, if (launched) "OK" else "FAILED", launched)
                finishTask(
                    taskId,
                    if (launched) AgentPhase.COMPLETED else AgentPhase.FAILED,
                    if (launched) "COMPLETED" else "FAILED",
                    msg,
                    1
                )
                true
            }
            LocalCommandRouter.LocalCommand.GoHome -> {
                val service = SkyDroidAccessibilityService.instance ?: return false
                val ok = service.performHome()
                val msg = if (ok) "Went to Home screen" else "Failed to press Home"
                recordStep(taskId, 1, "home", msg, if (ok) "OK" else "FAILED", ok)
                finishTask(taskId, if (ok) AgentPhase.COMPLETED else AgentPhase.FAILED, if (ok) "COMPLETED" else "FAILED", msg, 1)
                true
            }
            LocalCommandRouter.LocalCommand.GoBack -> {
                val service = SkyDroidAccessibilityService.instance ?: return false
                val ok = service.performBack()
                val msg = if (ok) "Pressed Back" else "Failed to press Back"
                recordStep(taskId, 1, "back", msg, if (ok) "OK" else "FAILED", ok)
                finishTask(taskId, if (ok) AgentPhase.COMPLETED else AgentPhase.FAILED, if (ok) "COMPLETED" else "FAILED", msg, 1)
                true
            }
            is LocalCommandRouter.LocalCommand.Scroll -> {
                val service = SkyDroidAccessibilityService.instance ?: return false
                val ok = service.scroll(cmd.direction, null)
                val msg = if (ok) "Scrolled ${cmd.direction}" else "Failed to scroll ${cmd.direction}"
                recordStep(taskId, 1, "scroll", msg, if (ok) "OK" else "FAILED", ok)
                finishTask(taskId, if (ok) AgentPhase.COMPLETED else AgentPhase.FAILED, if (ok) "COMPLETED" else "FAILED", msg, 1)
                true
            }
            is LocalCommandRouter.LocalCommand.Swipe -> {
                val service = SkyDroidAccessibilityService.instance ?: return false
                val ok = service.swipe(cmd.direction)
                val msg = if (ok) "Swiped ${cmd.direction}" else "Failed to swipe ${cmd.direction}"
                recordStep(taskId, 1, "swipe", msg, if (ok) "OK" else "FAILED", ok)
                finishTask(taskId, if (ok) AgentPhase.COMPLETED else AgentPhase.FAILED, if (ok) "COMPLETED" else "FAILED", msg, 1)
                true
            }
        }
    }

    private sealed class ToolStepOutcome {
        data class Continue(val feedback: String) : ToolStepOutcome()
        data class Finish(val phase: AgentPhase, val dbStatus: String, val summary: String) : ToolStepOutcome()
    }

    private suspend fun executeToolCall(
        taskId: Long,
        step: Int,
        service: SkyDroidAccessibilityService,
        before: ScreenSnapshot,
        call: LlmToolCall
    ): ToolStepOutcome {
        val args = parseArgs(call.argumentsJson)
        val targetId = args["id"]?.jsonPrimitive?.intOrNull
        val targetElement = targetId?.let { before.findElement(it) }
        val textToType = args["text"]?.jsonPrimitive?.contentOrNull
        val appNameArg = args["app_name"]?.jsonPrimitive?.contentOrNull

        // Resolve target app package for open_app safety check
        val resolvedApp = if (call.name == "open_app" && !appNameArg.isNullOrBlank()) {
            appLauncher.findApp(appNameArg)
        } else null

        // Handle terminal / interactive tools immediately
        when (call.name) {
            "done" -> {
                val summary = args["summary"]?.jsonPrimitive?.contentOrNull?.ifBlank { "Done!" } ?: "Done!"
                recordStep(taskId, step, "done", summary, "OK", null)
                return ToolStepOutcome.Finish(AgentPhase.COMPLETED, "COMPLETED", summary)
            }
            "ask_user" -> {
                val question = args["question"]?.jsonPrimitive?.contentOrNull
                    ?.ifBlank { "What would you like me to do next?" }
                    ?: "What would you like me to do next?"
                recordStep(taskId, step, "ask_user", "Asked: $question", "OK", null)
                val answer = awaitUserAnswer(question)
                return ToolStepOutcome.Continue("User answered: \"$answer\"")
            }
        }

        // Hard-coded SafetyGuard check before EVERY action
        val decision = SafetyGuard.evaluateAction(
            toolName = call.name,
            targetElement = targetElement,
            textToType = textToType,
            screen = before,
            targetAppPackage = resolvedApp?.packageName
        )

        var confirmed = false
        when (decision) {
            is SafetyGuard.SafetyDecision.Block -> {
                recordStep(taskId, step, call.name, decision.reason, "BLOCKED", false)
                return ToolStepOutcome.Continue("BLOCKED BY SAFETY GUARD: ${decision.reason}")
            }
            is SafetyGuard.SafetyDecision.RequireConfirmation -> {
                val approved = awaitConfirmation(
                    PendingConfirmation(
                        category = decision.category,
                        toolName = call.name,
                        reason = decision.reason,
                        targetLabel = targetElement?.primaryLabel() ?: call.name
                    )
                )
                if (!approved) {
                    val deniedMsg = "User denied confirmation for ${decision.reason}."
                    recordStep(taskId, step, call.name, deniedMsg, "DENIED", false)
                    return ToolStepOutcome.Continue(deniedMsg)
                }
                confirmed = true
            }
            SafetyGuard.SafetyDecision.Allow -> Unit
        }

        // ACT
        val actionLabel = describeAction(call.name, targetElement?.primaryLabel(), appNameArg, args)
        _state.update {
            it.copy(
                phase = AgentPhase.ACTING,
                pendingConfirmation = null,
                statusMessage = "Step $step/$MAX_STEPS: $actionLabel"
            )
        }

        val actionOk: Boolean = when (call.name) {
            "open_app" -> {
                if (resolvedApp != null) {
                    appLauncher.launch(resolvedApp)
                } else {
                    false
                }
            }
            "tap" -> {
                if (targetElement == null) {
                    recordStep(taskId, step, "tap", "Element #$targetId not found", "FAILED", false)
                    return ToolStepOutcome.Continue("FAILED: Element [$targetId] not found on the current screen. Check valid IDs.")
                }
                service.tapElement(targetElement)
            }
            "long_press" -> {
                if (targetElement == null) {
                    recordStep(taskId, step, "long_press", "Element #$targetId not found", "FAILED", false)
                    return ToolStepOutcome.Continue("FAILED: Element [$targetId] not found on the current screen.")
                }
                service.longPressElement(targetElement)
            }
            "type_text" -> {
                if (targetElement == null) {
                    recordStep(taskId, step, "type_text", "Input #$targetId not found", "FAILED", false)
                    return ToolStepOutcome.Continue("FAILED: Editable element [$targetId] not found on the current screen.")
                }
                val pressEnter = args["press_enter"]?.jsonPrimitive?.booleanOrNull ?: false
                service.typeText(targetElement, textToType.orEmpty(), pressEnter)
            }
            "swipe" -> {
                val direction = args["direction"]?.jsonPrimitive?.contentOrNull ?: "up"
                val ratio = args["distance_ratio"]?.jsonPrimitive?.floatOrNull ?: 0.55f
                service.swipe(direction, ratio)
            }
            "scroll" -> {
                val direction = args["direction"]?.jsonPrimitive?.contentOrNull ?: "down"
                service.scroll(direction, targetElement)
            }
            "back" -> service.performBack()
            "home" -> service.performHome()
            "wait" -> {
                val seconds = (args["seconds"]?.jsonPrimitive?.floatOrNull ?: 1.5f).coerceIn(0.5f, 5.0f)
                delay((seconds * 1000).toLong())
                recordStep(taskId, step, "wait", "Waited ${"%.1f".format(seconds)}s", "OK", null)
                return ToolStepOutcome.Continue("Waited ${"%.1f".format(seconds)} seconds.")
            }
            else -> {
                recordStep(taskId, step, call.name, "Unknown tool: ${call.name}", "FAILED", false)
                return ToolStepOutcome.Continue("FAILED: Unknown tool '${call.name}'.")
            }
        }

        // VERIFY screen changed
        _state.update {
            it.copy(phase = AgentPhase.VERIFYING, statusMessage = "Step $step/$MAX_STEPS: Verifying screen change…")
        }
        val settleDelayMs = if (call.name == "open_app") 1_100L else 650L
        delay(settleDelayMs)
        var after = service.captureSnapshot()
        var screenChanged = after.screenHash != before.screenHash || after.packageName != before.packageName

        if (actionOk && !screenChanged) {
            // Brief second poll for slow animations / network transitions
            delay(550L)
            after = service.captureSnapshot()
            screenChanged = after.screenHash != before.screenHash || after.packageName != before.packageName
        }

        val status = when {
            !actionOk -> "FAILED"
            confirmed -> "CONFIRMED"
            !screenChanged && call.name != "type_text" -> "NO_CHANGE"
            else -> "OK"
        }

        val safeDesc = if (call.name == "type_text") {
            "Typed into [${targetId ?: "?"}]"
        } else {
            actionLabel
        }
        recordStep(taskId, step, call.name, safeDesc, status, screenChanged)

        val feedback = when {
            !actionOk && call.name == "open_app" ->
                "FAILED: Could not find or launch app '$appNameArg'. Try an exact app name or check the home screen."
            !actionOk ->
                "FAILED: Tool '${call.name}' could not execute. Observe the screen and try an alternative."
            !screenChanged ->
                "WARNING: Action '${call.name}' ran, but the screen did NOT appear to change. Try scrolling, waiting, or tapping a different element."
            else ->
                "OK: $safeDesc succeeded and screen updated to ${after.appName} (${after.elements.size} elements)."
        }

        return ToolStepOutcome.Continue(feedback)
    }

    private suspend fun awaitConfirmation(pending: PendingConfirmation): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        confirmationDeferred = deferred
        _state.update {
            it.copy(
                phase = AgentPhase.WAITING_CONFIRMATION,
                pendingConfirmation = pending,
                statusMessage = "Confirm: ${pending.reason}"
            )
        }
        return try {
            deferred.await()
        } finally {
            _state.update { it.copy(pendingConfirmation = null) }
        }
    }

    private suspend fun awaitUserAnswer(question: String): String {
        val deferred = CompletableDeferred<String>()
        userAnswerDeferred = deferred
        _state.update {
            it.copy(
                phase = AgentPhase.WAITING_USER_INPUT,
                pendingQuestion = question,
                statusMessage = question
            )
        }
        return try {
            deferred.await()
        } finally {
            _state.update { it.copy(pendingQuestion = null) }
        }
    }

    private suspend fun recordStep(
        taskId: Long,
        stepNumber: Int,
        toolName: String,
        description: String,
        status: String,
        screenChanged: Boolean?
    ) {
        val entry = StepLogEntry(stepNumber, toolName, description, status, screenChanged)
        _state.update { it.copy(recentSteps = (it.recentSteps + entry).takeLast(25)) }
        historyDao.insertStep(
            TaskStepEntity(
                taskId = taskId,
                stepNumber = stepNumber,
                toolName = toolName,
                description = description,
                status = status,
                screenChanged = screenChanged,
                timestampMs = entry.timestampMs
            )
        )
    }

    private suspend fun finishTask(
        taskId: Long,
        phase: AgentPhase,
        dbStatus: String,
        summary: String,
        stepsCount: Int
    ) {
        _state.update {
            it.copy(
                phase = phase,
                statusMessage = summary,
                lastResultSummary = summary,
                pendingConfirmation = null,
                pendingQuestion = null,
                usingVision = false
            )
        }
        historyDao.completeTask(
            taskId = taskId,
            status = dbStatus,
            summary = summary,
            stepsCount = stepsCount
        )
    }

    private fun trimConversationWindow(conversation: MutableList<ChatMessage>) {
        // Keep System message at index 0 + most recent 14 messages (and avoid cutting off right before a ToolResult)
        if (conversation.size <= 16) return
        var dropCount = conversation.size - 15
        while (dropCount < conversation.size - 1 && conversation[1 + dropCount] is ChatMessage.ToolResult) {
            dropCount++
        }
        repeat(dropCount) {
            if (conversation.size > 1) conversation.removeAt(1)
        }
    }

    private fun parseArgs(argsJson: String): JsonObject {
        return try {
            json.parseToJsonElement(argsJson).jsonObject
        } catch (_: Exception) {
            JsonObject(emptyMap())
        }
    }

    private fun describeAction(
        toolName: String,
        elementLabel: String?,
        appName: String?,
        args: JsonObject
    ): String {
        return when (toolName) {
            "open_app" -> "Opening ${appName ?: "app"}"
            "tap" -> "Tapping \"${elementLabel ?: "element"}\""
            "long_press" -> "Long-pressing \"${elementLabel ?: "element"}\""
            "type_text" -> "Typing into \"${elementLabel ?: "input"}\""
            "swipe" -> "Swiping ${args["direction"]?.jsonPrimitive?.contentOrNull ?: "up"}"
            "scroll" -> "Scrolling ${args["direction"]?.jsonPrimitive?.contentOrNull ?: "down"}"
            "back" -> "Pressing Back"
            "home" -> "Going Home"
            "wait" -> "Waiting…"
            else -> toolName
        }
    }

    companion object {
        const val MAX_STEPS = 25
        const val MAX_REPEATS = 3
    }
}
