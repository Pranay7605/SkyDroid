package com.skydroid.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydroid.app.agent.AgentPhase
import com.skydroid.app.agent.PendingConfirmation
import com.skydroid.app.ui.theme.SkyDroidColors
import kotlin.math.sin

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color = SkyDroidColors.Border,
    backgroundColor: Color = SkyDroidColors.Surface,
    cornerRadius: Dp = 20.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clip(RoundedCornerShape(cornerRadius)).clickable(onClick = onClick)
                else Modifier
            ),
        shape = RoundedCornerShape(cornerRadius),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
fun StatusPill(
    label: String,
    color: Color,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Surface(
        modifier = modifier.then(
            if (onClick != null) Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick) else Modifier
        ),
        shape = RoundedCornerShape(50),
        color = backgroundColor,
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(color, CircleShape)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = color,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp
                )
            )
        }
    }
}

@Composable
fun SkyDroidOrb(
    phase: AgentPhase,
    isListening: Boolean,
    voiceLevel: Float,
    modifier: Modifier = Modifier,
    size: Dp = 152.dp,
    onClick: () -> Unit = {}
) {
    val infinite = rememberInfiniteTransition(label = "orb")
    val pulse by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isListening) 650 else 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (phase == AgentPhase.THINKING || phase == AgentPhase.ACTING) 2600 else 11000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spin"
    )

    val (primaryColor, secondaryColor) = when {
        isListening -> SkyDroidColors.Coral to SkyDroidColors.Indigo
        phase == AgentPhase.WAITING_CONFIRMATION || phase == AgentPhase.WAITING_USER_INPUT ->
            SkyDroidColors.Amber to SkyDroidColors.Coral
        phase == AgentPhase.FAILED || phase == AgentPhase.STOPPED ->
            SkyDroidColors.Coral to Color(0xFFFB7185)
        phase == AgentPhase.COMPLETED -> SkyDroidColors.Emerald to SkyDroidColors.Cyan
        phase == AgentPhase.IDLE -> SkyDroidColors.Cyan to SkyDroidColors.Indigo
        else -> SkyDroidColors.Cyan to SkyDroidColors.Emerald
    }

    val dynamicScale = if (isListening) pulse + voiceLevel * 0.14f else pulse

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val baseRadius = this.size.minDimension * 0.34f

            // Ambient radial glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.32f),
                        secondaryColor.copy(alpha = 0.12f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = baseRadius * 1.48f * dynamicScale
                ),
                center = center,
                radius = baseRadius * 1.48f * dynamicScale
            )

            // Rotating orbital arc
            rotate(degrees = spin, pivot = center) {
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(Color.Transparent, primaryColor, secondaryColor, Color.Transparent)
                    ),
                    startAngle = 0f,
                    sweepAngle = 210f,
                    useCenter = false,
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                    topLeft = Offset(center.x - baseRadius * 1.12f, center.y - baseRadius * 1.12f),
                    size = androidx.compose.ui.geometry.Size(baseRadius * 2.24f, baseRadius * 2.24f)
                )
            }

            // Inner glass core
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.55f),
                        SkyDroidColors.SurfaceElevated,
                        SkyDroidColors.Obsidian
                    ),
                    center = Offset(center.x - baseRadius * 0.25f, center.y - baseRadius * 0.25f),
                    radius = baseRadius * 1.25f
                ),
                radius = baseRadius * 0.88f,
                center = center
            )

            drawCircle(
                color = primaryColor.copy(alpha = 0.65f),
                radius = baseRadius * 0.88f,
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = when {
                    isListening -> "MIC"
                    phase == AgentPhase.THINKING -> "AI"
                    phase == AgentPhase.ACTING -> "ACT"
                    phase == AgentPhase.WAITING_CONFIRMATION -> "!"
                    else -> "SD"
                },
                style = MaterialTheme.typography.headlineSmall.copy(
                    color = SkyDroidColors.TextPrimary,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.5.sp
                )
            )
            Text(
                text = when {
                    isListening -> "Listening"
                    phase == AgentPhase.IDLE -> "Tap to speak"
                    else -> phase.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
                },
                style = MaterialTheme.typography.labelMedium.copy(
                    color = primaryColor,
                    fontSize = 10.sp
                )
            )
        }
    }
}

@Composable
fun VoiceWaveIndicator(
    level: Float,
    color: Color = SkyDroidColors.Coral,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "wave")
    val t by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 6.283f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "phase"
    )
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(7) { idx ->
            val wave = ((sin(t + idx * 0.8f) + 1f) / 2f)
            val barH = (6f + (wave * 18f * (0.4f + level))).dp
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(barH)
                    .background(color, RoundedCornerShape(50))
            )
        }
    }
}

@Composable
fun SafetyConfirmationDialog(
    pending: PendingConfirmation,
    onApprove: () -> Unit,
    onDeny: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDeny,
        containerColor = SkyDroidColors.SurfaceElevated,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = null,
                tint = SkyDroidColors.Amber,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = pending.category.label,
                color = SkyDroidColors.TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = pending.reason,
                    color = SkyDroidColors.TextPrimary,
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "SkyDroid always pauses before paying, sending, deleting, installing, or changing security settings.",
                    color = SkyDroidColors.TextSecondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onApprove,
                colors = ButtonDefaults.buttonColors(containerColor = SkyDroidColors.Emerald, contentColor = Color.Black)
            ) {
                Text("Allow once", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDeny) {
                Text("Deny", color = SkyDroidColors.Coral, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
fun AskUserDialog(
    question: String,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit
) {
    var answer by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = SkyDroidColors.SurfaceElevated,
        title = {
            Text(
                text = "SkyDroid asks",
                color = SkyDroidColors.Cyan,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text = question, color = SkyDroidColors.TextPrimary)
                OutlinedTextField(
                    value = answer,
                    onValueChange = { answer = it },
                    placeholder = { Text("Type your answer…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(answer) },
                enabled = answer.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = SkyDroidColors.Cyan, contentColor = Color.Black)
            ) {
                Text("Send", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onCancel) {
                Text("Stop", color = SkyDroidColors.Coral)
            }
        }
    )
}
