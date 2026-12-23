package com.skydroid.app.agent

import com.skydroid.app.safety.SafetyGuard

enum class AgentPhase {
    IDLE,
    OBSERVING,
    THINKING,
    ACTING,
    VERIFYING,
    WAITING_CONFIRMATION,
    WAITING_USER_INPUT,
    COMPLETED,
    STOPPED,
    FAILED
}

data class PendingConfirmation(
    val category: SafetyGuard.RiskCategory,
    val toolName: String,
    val reason: String,
    val targetLabel: String
)

data class StepLogEntry(
    val stepNumber: Int,
    val toolName: String,
    val description: String,
    val status: String,
    val screenChanged: Boolean?,
    val timestampMs: Long = System.currentTimeMillis()
)

data class AgentUiState(
    val phase: AgentPhase = AgentPhase.IDLE,
    val activeCommand: String = "",
    val stepCount: Int = 0,
    val maxSteps: Int = AgentController.MAX_STEPS,
    val statusMessage: String = "Ready for voice or text command",
    val streamingThought: String = "",
    val activeAppName: String = "",
    val usingVision: Boolean = false,
    val pendingConfirmation: PendingConfirmation? = null,
    val pendingQuestion: String? = null,
    val recentSteps: List<StepLogEntry> = emptyList(),
    val lastResultSummary: String = ""
) {
    val isRunning: Boolean
        get() = phase in setOf(
            AgentPhase.OBSERVING,
            AgentPhase.THINKING,
            AgentPhase.ACTING,
            AgentPhase.VERIFYING,
            AgentPhase.WAITING_CONFIRMATION,
            AgentPhase.WAITING_USER_INPUT
        )
}
