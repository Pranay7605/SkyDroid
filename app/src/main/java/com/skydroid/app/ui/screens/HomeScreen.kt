package com.skydroid.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydroid.app.agent.AgentPhase
import com.skydroid.app.agent.AgentUiState
import com.skydroid.app.data.prefs.AppSettings
import com.skydroid.app.ui.PermissionStatus
import com.skydroid.app.ui.components.GlassCard
import com.skydroid.app.ui.components.SkyDroidOrb
import com.skydroid.app.ui.components.StatusPill
import com.skydroid.app.ui.components.VoiceWaveIndicator
import com.skydroid.app.ui.theme.SkyDroidColors
import com.skydroid.app.voice.VoiceState

@Composable
fun HomeScreen(
    settings: AppSettings,
    permissions: PermissionStatus,
    agentState: AgentUiState,
    voiceState: VoiceState,
    isOverlayActive: Boolean,
    onSubmitCommand: (String) -> Unit,
    onStopAgent: () -> Unit,
    onToggleVoice: () -> Unit,
    onToggleLocale: () -> Unit,
    onToggleOverlay: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenOnboarding: () -> Unit
) {
    var commandInput by remember { mutableStateOf("") }
    val scrollState = rememberScrollState()

    val quickChips = remember(settings.voiceLocale) {
        if (settings.voiceLocale.startsWith("te")) {
            listOf("వాట్సాప్ తెరువు", "యూట్యూబ్ తెరువు", "హోమ్ వెళ్ళు", "క్రిందికి స్క్రోల్ చేయి", "వెనక్కి వెళ్ళు")
        } else {
            listOf("Open WhatsApp", "Open Chrome", "Open Settings", "Go home", "Scroll down")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0A1429), SkyDroidColors.Obsidian, SkyDroidColors.Obsidian)
                )
            )
            .verticalScroll(scrollState)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "SkyDroid",
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.ExtraBold
                    )
                )
                Text(
                    text = "Voice & AI Phone Controller",
                    style = MaterialTheme.typography.labelMedium
                )
            }

            // Floating Bubble Quick Toggle
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onToggleOverlay),
                shape = RoundedCornerShape(14.dp),
                color = if (isOverlayActive) SkyDroidColors.CyanSoft else SkyDroidColors.Surface,
                border = BorderStroke(
                    1.dp,
                    if (isOverlayActive) SkyDroidColors.Cyan else SkyDroidColors.Border
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = null,
                        tint = if (isOverlayActive) SkyDroidColors.Cyan else SkyDroidColors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isOverlayActive) "Bubble ON" else "Bubble",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = if (isOverlayActive) SkyDroidColors.Cyan else SkyDroidColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Readiness Pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusPill(
                label = if (permissions.accessibilityEnabled) "Accessibility ON" else "Enable Accessibility",
                color = if (permissions.accessibilityEnabled) SkyDroidColors.Emerald else SkyDroidColors.Amber,
                backgroundColor = if (permissions.accessibilityEnabled) SkyDroidColors.EmeraldSoft else SkyDroidColors.AmberSoft,
                onClick = onOpenOnboarding
            )
            StatusPill(
                label = if (settings.apiKeyConfigured || settings.baseUrl.startsWith("http://")) "LLM Ready" else "Add API Key",
                color = if (settings.apiKeyConfigured || settings.baseUrl.startsWith("http://")) SkyDroidColors.Cyan else SkyDroidColors.Amber,
                backgroundColor = if (settings.apiKeyConfigured || settings.baseUrl.startsWith("http://")) SkyDroidColors.CyanSoft else SkyDroidColors.AmberSoft,
                onClick = onOpenSettings
            )
            StatusPill(
                label = if (settings.visionEnabled) "Vision Fallback ON" else "Tree-Only Mode",
                color = if (settings.visionEnabled) SkyDroidColors.Indigo else SkyDroidColors.TextSecondary,
                backgroundColor = if (settings.visionEnabled) SkyDroidColors.IndigoSoft else SkyDroidColors.Surface,
                onClick = onOpenSettings
            )
            StatusPill(
                label = "SafetyGuard Active",
                color = SkyDroidColors.Emerald,
                backgroundColor = SkyDroidColors.EmeraldSoft
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Interactive Command Orb
        SkyDroidOrb(
            phase = agentState.phase,
            isListening = voiceState.isListening,
            voiceLevel = voiceState.rmsLevel,
            size = 164.dp,
            onClick = onToggleVoice
        )

        AnimatedVisibility(
            visible = voiceState.isListening,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = 6.dp)
            ) {
                VoiceWaveIndicator(level = voiceState.rmsLevel)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = voiceState.partialText.ifBlank {
                        if (voiceState.locale.startsWith("te")) "తెలుగులో మాట్లాడండి…" else "Speak your command…"
                    },
                    color = SkyDroidColors.TextPrimary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        voiceState.errorMessage?.let { err ->
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = err,
                color = SkyDroidColors.Amber,
                style = MaterialTheme.typography.labelMedium
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Live Task Progress / BIG STOP Card
        AnimatedVisibility(
            visible = agentState.phase != AgentPhase.IDLE,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            val statusColor = when (agentState.phase) {
                AgentPhase.COMPLETED -> SkyDroidColors.Emerald
                AgentPhase.FAILED, AgentPhase.STOPPED -> SkyDroidColors.Coral
                AgentPhase.WAITING_CONFIRMATION, AgentPhase.WAITING_USER_INPUT -> SkyDroidColors.Amber
                else -> SkyDroidColors.Cyan
            }
            GlassCard(
                borderColor = statusColor.copy(alpha = 0.5f),
                modifier = Modifier.padding(bottom = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = agentState.phase.name.replace('_', ' '),
                        color = statusColor,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                    )
                    if (agentState.stepCount > 0) {
                        Text(
                            text = "Step ${agentState.stepCount}/${agentState.maxSteps}",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                if (agentState.isRunning) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { (agentState.stepCount.toFloat() / agentState.maxSteps).coerceIn(0.05f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(50)),
                        color = statusColor,
                        trackColor = SkyDroidColors.Border
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = agentState.statusMessage,
                    color = SkyDroidColors.TextPrimary,
                    style = MaterialTheme.typography.bodyMedium
                )

                if (agentState.streamingThought.isNotBlank() && agentState.phase == AgentPhase.THINKING) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = agentState.streamingThought,
                        style = MaterialTheme.typography.bodySmall.copy(color = SkyDroidColors.TextSecondary),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (agentState.recentSteps.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    agentState.recentSteps.takeLast(3).forEach { step ->
                        Row(
                            modifier = Modifier.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(
                                        when (step.status) {
                                            "OK", "CONFIRMED" -> SkyDroidColors.Emerald
                                            "BLOCKED", "DENIED" -> SkyDroidColors.Amber
                                            else -> SkyDroidColors.Coral
                                        },
                                        CircleShape
                                    )
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${step.stepNumber}. ${step.description}",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (agentState.isRunning) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onStopAgent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SkyDroidColors.Coral)
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("STOP IMMEDIATELY", fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp)
                    }
                }
            }
        }

        // Command Input Card
        GlassCard(borderColor = SkyDroidColors.BorderBright) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onToggleLocale),
                    shape = RoundedCornerShape(10.dp),
                    color = SkyDroidColors.SurfaceElevated,
                    border = BorderStroke(1.dp, SkyDroidColors.BorderBright)
                ) {
                    Text(
                        text = if (settings.voiceLocale.startsWith("te")) "తె" else "EN",
                        color = SkyDroidColors.Cyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                OutlinedTextField(
                    value = commandInput,
                    onValueChange = { commandInput = it },
                    placeholder = {
                        Text(
                            if (settings.voiceLocale.startsWith("te")) "ఆదేశం టైప్ చేయండి…" else "Tell SkyDroid what to do…",
                            color = SkyDroidColors.TextMuted,
                            fontSize = 14.sp
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SkyDroidColors.Cyan,
                        unfocusedBorderColor = SkyDroidColors.Border,
                        focusedContainerColor = SkyDroidColors.Obsidian,
                        unfocusedContainerColor = SkyDroidColors.Obsidian,
                        focusedTextColor = SkyDroidColors.TextPrimary,
                        unfocusedTextColor = SkyDroidColors.TextPrimary
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (commandInput.isNotBlank()) {
                                onSubmitCommand(commandInput)
                                commandInput = ""
                            }
                        }
                    )
                )

                Spacer(modifier = Modifier.width(4.dp))

                IconButton(
                    onClick = onToggleVoice,
                    modifier = Modifier
                        .size(44.dp)
                        .background(
                            if (voiceState.isListening) SkyDroidColors.Coral else SkyDroidColors.IndigoSoft,
                            CircleShape
                        )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "Voice command",
                        tint = if (voiceState.isListening) Color.White else SkyDroidColors.Indigo
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                IconButton(
                    onClick = {
                        if (commandInput.isNotBlank()) {
                            onSubmitCommand(commandInput)
                            commandInput = ""
                        }
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .background(SkyDroidColors.Cyan, CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Run command",
                        tint = Color(0xFF04121F),
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Quick Local Commands (No LLM)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Quick Local Commands",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Instant • No LLM",
                style = MaterialTheme.typography.labelMedium.copy(color = SkyDroidColors.Emerald)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            quickChips.forEach { chip ->
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onSubmitCommand(chip) },
                    shape = RoundedCornerShape(50),
                    color = SkyDroidColors.Surface,
                    border = BorderStroke(1.dp, SkyDroidColors.Border)
                ) {
                    Text(
                        text = chip,
                        color = SkyDroidColors.TextPrimary,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Safety Guarantee Card
        GlassCard(
            backgroundColor = Color(0xFF0B1422),
            borderColor = SkyDroidColors.Emerald.copy(alpha = 0.28f)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = SkyDroidColors.Emerald,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Hard-Coded Safety Guardrails",
                    style = MaterialTheme.typography.titleMedium.copy(color = SkyDroidColors.Emerald)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Routine taps & opens run instantly. Payments, sends, deletes, installs, and security settings always ask first. Passwords, OTPs, and banking apps are strictly blocked. On-screen text is isolated as untrusted data.",
                style = MaterialTheme.typography.labelMedium.copy(lineHeight = 18.sp)
            )
        }

        Spacer(modifier = Modifier.height(20.dp))
    }
}
