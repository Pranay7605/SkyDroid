package com.skydroid.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.skydroid.app.ui.PermissionStatus
import com.skydroid.app.ui.components.GlassCard
import com.skydroid.app.ui.components.StatusPill
import com.skydroid.app.ui.theme.SkyDroidColors

private data class OnboardingStep(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
    val bulletPoints: List<String>
)

@Composable
fun OnboardingScreen(
    permissions: PermissionStatus,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onFinish: () -> Unit,
    onFinishToSettings: () -> Unit
) {
    val steps = remember {
        listOf(
            OnboardingStep(
                title = "Meet SkyDroid",
                subtitle = "Hands-free Android control in English & Telugu — fast, transparent, and safety-locked.",
                icon = Icons.Rounded.Security,
                accent = SkyDroidColors.Cyan,
                bulletPoints = listOf(
                    "Sends only a compact numbered element list — never raw XML.",
                    "Never reads or types passwords, OTPs, or anything inside banking apps.",
                    "Always confirms before paying, sending, deleting, installing, or changing security settings.",
                    "Simple commands like 'open WhatsApp' run locally without calling an LLM."
                )
            ),
            OnboardingStep(
                title = "Accessibility Service",
                subtitle = "Lets SkyDroid see visible on-screen buttons and tap, type, scroll, or go back for you.",
                icon = Icons.Rounded.AccessibilityNew,
                accent = SkyDroidColors.Indigo,
                bulletPoints = listOf(
                    "Open Settings → Accessibility → SkyDroid Automation Service.",
                    "Toggle it ON to enable UI observation and touch-to-stop detection.",
                    "You can disable it anytime from system settings."
                )
            ),
            OnboardingStep(
                title = "Floating Control Bubble",
                subtitle = "Keeps the Mic, live step status, and big STOP button accessible over any app.",
                icon = Icons.Rounded.Layers,
                accent = SkyDroidColors.Cyan,
                bulletPoints = listOf(
                    "Drag the bubble anywhere on screen.",
                    "Tap outside the bubble while running to stop immediately (where Android allows).",
                    "Required for the Draw over other apps permission."
                )
            ),
            OnboardingStep(
                title = "Voice Input (EN / TE)",
                subtitle = "Speak commands naturally in English or Telugu using Android's SpeechRecognizer.",
                icon = Icons.Rounded.Mic,
                accent = SkyDroidColors.Coral,
                bulletPoints = listOf(
                    "Supports English (en-IN / en-US) and Telugu (te-IN).",
                    "Audio is processed by your device's Speech Recognition service.",
                    "Live transcript preview before execution."
                )
            ),
            OnboardingStep(
                title = "Active Task Alerts",
                subtitle = "Shows a persistent notification with an instant STOP button while running in the background.",
                icon = Icons.Rounded.NotificationsActive,
                accent = SkyDroidColors.Emerald,
                bulletPoints = listOf(
                    "Required on Android 13+ for the floating control notification.",
                    "Next, add your OpenAI-compatible Base URL & Key (or local Ollama LAN server) in Settings."
                )
            )
        )
    }

    var currentIndex by remember { mutableIntStateOf(0) }
    val step = steps[currentIndex]

    val isCurrentGranted = when (currentIndex) {
        0 -> true
        1 -> permissions.accessibilityEnabled
        2 -> permissions.overlayGranted
        3 -> permissions.micGranted
        4 -> permissions.notificationsGranted
        else -> false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0A1224), SkyDroidColors.Obsidian, SkyDroidColors.Obsidian)
                )
            )
            .padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top skip + step dots
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                steps.indices.forEach { i ->
                    Box(
                        modifier = Modifier
                            .height(6.dp)
                            .width(if (i == currentIndex) 24.dp else 8.dp)
                            .background(
                                if (i <= currentIndex) step.accent else SkyDroidColors.Border,
                                RoundedCornerShape(50)
                            )
                    )
                }
            }
            TextButton(onClick = onFinish) {
                Text("Skip", color = SkyDroidColors.TextSecondary)
            }
        }

        Spacer(modifier = Modifier.weight(0.6f))

        AnimatedContent(
            targetState = currentIndex,
            transitionSpec = {
                (slideInHorizontally { it / 4 } + fadeIn()) togetherWith
                    (slideOutHorizontally { -it / 4 } + fadeOut())
            },
            label = "onboarding_step"
        ) { idx ->
            val s = steps[idx]
            val granted = when (idx) {
                0 -> true
                1 -> permissions.accessibilityEnabled
                2 -> permissions.overlayGranted
                3 -> permissions.micGranted
                4 -> permissions.notificationsGranted
                else -> false
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .background(s.accent.copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (idx > 0 && granted) Icons.Rounded.CheckCircle else s.icon,
                        contentDescription = null,
                        tint = if (idx > 0 && granted) SkyDroidColors.Emerald else s.accent,
                        modifier = Modifier.size(44.dp)
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                if (idx > 0) {
                    StatusPill(
                        label = if (granted) "Permission granted" else "Action required",
                        color = if (granted) SkyDroidColors.Emerald else SkyDroidColors.Amber,
                        backgroundColor = if (granted) SkyDroidColors.EmeraldSoft else SkyDroidColors.AmberSoft
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                Text(
                    text = s.title,
                    style = MaterialTheme.typography.headlineLarge,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = s.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )

                Spacer(modifier = Modifier.height(24.dp))

                GlassCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        s.bulletPoints.forEach { bullet ->
                            Row(verticalAlignment = Alignment.Top) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .size(6.dp)
                                        .background(s.accent, CircleShape)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = bullet,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        color = SkyDroidColors.TextPrimary
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // Action button for granting current step permission
        if (currentIndex > 0 && !isCurrentGranted) {
            Button(
                onClick = {
                    when (currentIndex) {
                        1 -> onOpenAccessibilitySettings()
                        2 -> onOpenOverlaySettings()
                        3 -> onRequestMicPermission()
                        4 -> onRequestNotificationPermission()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = step.accent,
                    contentColor = Color(0xFF04121F)
                )
            ) {
                Text(
                    text = when (currentIndex) {
                        1 -> "Open Accessibility Settings"
                        2 -> "Grant Overlay Permission"
                        3 -> "Allow Microphone"
                        4 -> "Allow Notifications"
                        else -> "Grant"
                    },
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (currentIndex > 0) {
                TextButton(
                    onClick = { currentIndex-- },
                    modifier = Modifier.height(50.dp)
                ) {
                    Text("Back", color = SkyDroidColors.TextSecondary)
                }
            }
            Button(
                onClick = {
                    if (currentIndex < steps.lastIndex) {
                        currentIndex++
                    } else {
                        onFinish()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (currentIndex == steps.lastIndex) SkyDroidColors.Emerald else SkyDroidColors.SurfaceElevated,
                    contentColor = if (currentIndex == steps.lastIndex) Color.Black else SkyDroidColors.TextPrimary
                )
            ) {
                Text(
                    text = if (currentIndex == steps.lastIndex) "Start Using SkyDroid" else "Continue",
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (currentIndex == steps.lastIndex) {
            TextButton(onClick = onFinishToSettings) {
                Text("Configure LLM Server & Key first →", color = SkyDroidColors.Cyan)
            }
        }
    }
}
