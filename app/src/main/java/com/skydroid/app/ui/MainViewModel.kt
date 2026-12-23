package com.skydroid.app.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.skydroid.app.SkyDroidApplication
import com.skydroid.app.accessibility.ScreenSnapshot
import com.skydroid.app.accessibility.SkyDroidAccessibilityService
import com.skydroid.app.agent.AgentUiState
import com.skydroid.app.data.db.TaskEntity
import com.skydroid.app.data.db.TaskStepEntity
import com.skydroid.app.data.prefs.AppSettings
import com.skydroid.app.llm.ConnectionTestResult
import com.skydroid.app.overlay.OverlayService
import com.skydroid.app.security.EndpointPolicy
import com.skydroid.app.voice.VoiceCommandEngine
import com.skydroid.app.voice.VoiceState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PermissionStatus(
    val accessibilityEnabled: Boolean = false,
    val overlayGranted: Boolean = false,
    val micGranted: Boolean = false,
    val notificationsGranted: Boolean = true
) {
    val coreReady: Boolean get() = accessibilityEnabled && overlayGranted && micGranted
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SkyDroidApplication
    private val voiceEngine = VoiceCommandEngine(application)

    val settings: StateFlow<AppSettings> = app.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val agentState: StateFlow<AgentUiState> = app.agentController.state
    val voiceState: StateFlow<VoiceState> = voiceEngine.state
    val isOverlayActive: StateFlow<Boolean> = OverlayService.isOverlayActive
    val latestSnapshot: StateFlow<ScreenSnapshot?> = SkyDroidAccessibilityService.latestSnapshot
    val isAccessibilityConnected: StateFlow<Boolean> = SkyDroidAccessibilityService.isConnected

    val taskHistory: StateFlow<List<TaskEntity>> = app.database.taskHistoryDao()
        .observeAllTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _permissions = MutableStateFlow(readPermissions())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _connectionTest = MutableStateFlow<ConnectionTestResult?>(null)
    val connectionTest: StateFlow<ConnectionTestResult?> = _connectionTest.asStateFlow()

    private val _isTestingConnection = MutableStateFlow(false)
    val isTestingConnection: StateFlow<Boolean> = _isTestingConnection.asStateFlow()

    private val _expandedSteps = MutableStateFlow<Map<Long, List<TaskStepEntity>>>(emptyMap())
    val expandedSteps: StateFlow<Map<Long, List<TaskStepEntity>>> = _expandedSteps.asStateFlow()

    private val _saveBanner = MutableStateFlow<String?>(null)
    val saveBanner: StateFlow<String?> = _saveBanner.asStateFlow()

    fun refreshPermissions() {
        _permissions.value = readPermissions()
    }

    fun submitCommand(text: String, source: String = "TEXT", locale: String = settings.value.voiceLocale) {
        if (text.isBlank()) return
        app.agentController.startCommand(text, source = source, language = locale)
    }

    fun stopAgent() {
        voiceEngine.stopListening()
        app.agentController.stop("Stopped by user")
    }

    fun resolveConfirmation(approved: Boolean) {
        app.agentController.resolveConfirmation(approved)
    }

    fun submitUserAnswer(answer: String) {
        app.agentController.submitUserAnswer(answer)
    }

    fun toggleVoice(onTranscript: (String) -> Unit = {}) {
        if (voiceState.value.isListening) {
            voiceEngine.stopListening()
        } else {
            val locale = settings.value.voiceLocale
            voiceEngine.startListening(locale) { transcript, lang ->
                onTranscript(transcript)
                app.agentController.startCommand(transcript, source = "VOICE", language = lang)
            }
        }
    }

    fun clearVoiceError() = voiceEngine.clearError()

    fun setVoiceLocale(locale: String) {
        viewModelScope.launch { app.settingsRepository.setVoiceLocale(locale) }
    }

    fun setTouchToStop(enabled: Boolean) {
        viewModelScope.launch { app.settingsRepository.setTouchToStopEnabled(enabled) }
    }

    fun completeOnboarding() {
        viewModelScope.launch { app.settingsRepository.setOnboardingCompleted(true) }
    }

    fun toggleOverlayBubble() {
        val ctx = getApplication<Application>()
        if (OverlayService.isOverlayActive.value) {
            OverlayService.stop(ctx)
        } else if (Settings.canDrawOverlays(ctx)) {
            OverlayService.start(ctx, expand = true)
        }
    }

    fun refreshUiTreeSnapshot() {
        SkyDroidAccessibilityService.instance?.refreshSnapshot()
    }

    fun saveLlmSettings(baseUrl: String, model: String, visionEnabled: Boolean, newApiKey: String) {
        val check = EndpointPolicy.validateAndNormalizeBaseUrl(baseUrl)
        if (check is EndpointPolicy.ValidationResult.Invalid) {
            _saveBanner.value = check.reason
            return
        }
        viewModelScope.launch {
            app.settingsRepository.updateLlmConfig(
                baseUrl = baseUrl,
                modelName = model,
                visionEnabled = visionEnabled,
                newApiKey = newApiKey.takeIf { it.isNotBlank() }
            )
            _saveBanner.value = if (newApiKey.isNotBlank()) {
                "Settings saved & API key encrypted with Android Keystore."
            } else {
                "Settings saved."
            }
        }
    }

    fun clearApiKey() {
        viewModelScope.launch {
            app.settingsRepository.clearApiKey()
            _saveBanner.value = "API key cleared from Android Keystore."
        }
    }

    fun clearSaveBanner() {
        _saveBanner.value = null
    }

    fun testConnection(baseUrl: String, model: String, unsavedApiKey: String) {
        viewModelScope.launch {
            _isTestingConnection.value = true
            _connectionTest.value = null
            val keyToUse = unsavedApiKey.trim().ifBlank { app.settingsRepository.readDecryptedApiKey() }
            val result = app.llmClient.testConnection(baseUrl, keyToUse, model)
            _connectionTest.value = result
            _isTestingConnection.value = false
        }
    }

    fun loadStepsForTask(taskId: Long) {
        viewModelScope.launch {
            val steps = app.database.taskHistoryDao().getStepsForTask(taskId)
            _expandedSteps.value = _expandedSteps.value + (taskId to steps)
        }
    }

    fun deleteTask(taskId: Long) {
        viewModelScope.launch {
            app.database.taskHistoryDao().deleteTask(taskId)
            _expandedSteps.value = _expandedSteps.value - taskId
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            app.database.taskHistoryDao().clearAllTasks()
            _expandedSteps.value = emptyMap()
        }
    }

    private fun readPermissions(): PermissionStatus {
        val ctx = getApplication<Application>()
        val mic = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true
        return PermissionStatus(
            accessibilityEnabled = SkyDroidAccessibilityService.isConnected.value,
            overlayGranted = Settings.canDrawOverlays(ctx),
            micGranted = mic,
            notificationsGranted = notif
        )
    }

    override fun onCleared() {
        voiceEngine.release()
        super.onCleared()
    }
}
