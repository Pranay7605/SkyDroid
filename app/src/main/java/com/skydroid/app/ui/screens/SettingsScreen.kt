package com.skydroid.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydroid.app.data.prefs.AppSettings
import com.skydroid.app.llm.ConnectionTestResult
import com.skydroid.app.ui.components.GlassCard
import com.skydroid.app.ui.theme.SkyDroidColors

private data class EndpointPreset(val label: String, val baseUrl: String, val model: String, val vision: Boolean)

@Composable
fun SettingsScreen(
    settings: AppSettings,
    connectionTest: ConnectionTestResult?,
    isTestingConnection: Boolean,
    saveBanner: String?,
    onSave: (baseUrl: String, model: String, visionEnabled: Boolean, newApiKey: String) -> Unit,
    onClearKey: () -> Unit,
    onTestConnection: (baseUrl: String, model: String, unsavedApiKey: String) -> Unit,
    onSetVoiceLocale: (String) -> Unit,
    onSetTouchToStop: (Boolean) -> Unit,
    onClearSaveBanner: () -> Unit,
    onReplayOnboarding: () -> Unit
) {
    var baseUrl by remember { mutableStateOf(settings.baseUrl) }
    var modelName by remember { mutableStateOf(settings.modelName) }
    var visionEnabled by remember { mutableStateOf(settings.visionEnabled) }
    var apiKeyInput by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }

    LaunchedEffect(settings.baseUrl, settings.modelName, settings.visionEnabled) {
        if (baseUrl.isBlank()) baseUrl = settings.baseUrl
        if (modelName.isBlank()) modelName = settings.modelName
    }

    val presets = remember {
        listOf(
            EndpointPreset("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini", true),
            EndpointPreset("Ollama LAN", "http://192.168.1.100:11434/v1", "qwen2.5:7b", false),
            EndpointPreset("LM Studio", "http://192.168.1.100:1234/v1", "local-model", false),
            EndpointPreset("OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini", true),
            EndpointPreset("Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", false)
        )
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = SkyDroidColors.Cyan,
        unfocusedBorderColor = SkyDroidColors.Border,
        focusedContainerColor = SkyDroidColors.Obsidian,
        unfocusedContainerColor = SkyDroidColors.Obsidian,
        focusedTextColor = SkyDroidColors.TextPrimary,
        unfocusedTextColor = SkyDroidColors.TextPrimary
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SkyDroidColors.Obsidian)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column {
            Text("Settings", style = MaterialTheme.typography.headlineLarge)
            Text("LLM endpoint, Keystore encryption, voice & safety.", style = MaterialTheme.typography.labelMedium)
        }

        // Quick Presets
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presets.forEach { preset ->
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            baseUrl = preset.baseUrl
                            modelName = preset.model
                            visionEnabled = preset.vision
                            onClearSaveBanner()
                        },
                    shape = RoundedCornerShape(50),
                    color = SkyDroidColors.Surface,
                    border = BorderStroke(1.dp, SkyDroidColors.Border)
                ) {
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.labelMedium.copy(color = SkyDroidColors.Cyan),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // LLM Config Card
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Key, contentDescription = null, tint = SkyDroidColors.Cyan, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("OpenAI-Compatible LLM", style = MaterialTheme.typography.titleMedium)
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text("Base URL", style = MaterialTheme.typography.labelMedium)
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it; onClearSaveBanner() },
                placeholder = { Text("https://api.openai.com/v1") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "HTTPS required for remote hosts. HTTP allowed for local LAN (localhost, 10.x, 172.16-31.x, 192.168.x, *.local).",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp, color = SkyDroidColors.TextMuted)
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("API Key (Android Keystore Encrypted)", style = MaterialTheme.typography.labelMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = SkyDroidColors.Emerald, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = settings.apiKeyMasked,
                        style = MaterialTheme.typography.labelMedium.copy(color = SkyDroidColors.Emerald, fontSize = 11.sp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = { apiKeyInput = it; onClearSaveBanner() },
                placeholder = {
                    Text(
                        if (settings.apiKeyConfigured) "Enter new key to replace…" else "Paste API key (optional for local Ollama)"
                    )
                },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = "Toggle key visibility",
                            tint = SkyDroidColors.TextSecondary
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text("Model Name", style = MaterialTheme.typography.labelMedium)
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedTextField(
                value = modelName,
                onValueChange = { modelName = it; onClearSaveBanner() },
                placeholder = { Text("gpt-4o-mini") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Model supports vision", style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp))
                    Text(
                        "Captures screenshots ONLY when the UI tree is sparse (never in banking apps).",
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp)
                    )
                }
                Switch(
                    checked = visionEnabled,
                    onCheckedChange = { visionEnabled = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = SkyDroidColors.Cyan)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        onSave(baseUrl, modelName, visionEnabled, apiKeyInput)
                        apiKeyInput = ""
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SkyDroidColors.Cyan,
                        contentColor = Color(0xFF04121F)
                    )
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = { onTestConnection(baseUrl, modelName, apiKeyInput) },
                    enabled = !isTestingConnection,
                    modifier = Modifier.weight(1.1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (isTestingConnection) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = SkyDroidColors.Cyan
                        )
                    } else {
                        Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(17.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Test Connection")
                }
            }

            if (settings.apiKeyConfigured) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onClearKey,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Clear Stored API Key", color = SkyDroidColors.Coral)
                }
            }

            saveBanner?.let { msg ->
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = msg,
                    color = if (msg.contains("saved", true) || msg.contains("cleared", true)) {
                        SkyDroidColors.Emerald
                    } else SkyDroidColors.Amber,
                    style = MaterialTheme.typography.labelMedium
                )
            }

            connectionTest?.let { result ->
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (result.success) SkyDroidColors.EmeraldSoft else SkyDroidColors.CoralSoft,
                            RoundedCornerShape(12.dp)
                        )
                        .padding(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = if (result.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = if (result.success) SkyDroidColors.Emerald else SkyDroidColors.Coral,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = result.message,
                            color = SkyDroidColors.TextPrimary,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = result.endpointUsed,
                            color = SkyDroidColors.TextMuted,
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp)
                        )
                    }
                }
            }
        }

        // Voice & Control Preferences
        GlassCard {
            Text("Voice & Controls", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(10.dp))
            Text("Speech Recognition Language", style = MaterialTheme.typography.labelMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    AppSettings.LOCALE_ENGLISH_IN to "English (IN)",
                    AppSettings.LOCALE_ENGLISH_US to "English (US)",
                    AppSettings.LOCALE_TELUGU to "తెలుగు (TE)"
                ).forEach { (code, label) ->
                    val selected = settings.voiceLocale == code
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSetVoiceLocale(code) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) SkyDroidColors.CyanSoft else SkyDroidColors.Obsidian,
                        border = BorderStroke(1.dp, if (selected) SkyDroidColors.Cyan else SkyDroidColors.Border)
                    ) {
                        Text(
                            text = label,
                            color = if (selected) SkyDroidColors.Cyan else SkyDroidColors.TextSecondary,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Stop on screen touch", style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp))
                    Text(
                        "Halts active automation when you tap the screen (where Android permits).",
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp)
                    )
                }
                Switch(
                    checked = settings.touchToStopEnabled,
                    onCheckedChange = onSetTouchToStop,
                    colors = SwitchDefaults.colors(checkedTrackColor = SkyDroidColors.Emerald)
                )
            }
        }

        // Safety & Onboarding Card
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = SkyDroidColors.Emerald, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Safety Policy (Always On)", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "• Max 25 steps per command • Stops after 3 identical repeats\n" +
                    "• Never reads or types passwords, OTPs, or banking apps\n" +
                    "• Always confirms pay, send, delete, install, and security changes\n" +
                    "• API key is encrypted with AES-256-GCM in Android Keystore",
                style = MaterialTheme.typography.labelMedium.copy(lineHeight = 19.sp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onReplayOnboarding,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Open Permission Setup Walkthrough")
            }
        }
    }
}
