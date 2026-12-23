package com.skydroid.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.skydroid.app.accessibility.ScreenSnapshot
import com.skydroid.app.ui.components.GlassCard
import com.skydroid.app.ui.components.StatusPill
import com.skydroid.app.ui.theme.SkyDroidColors

/**
 * Milestone 1 diagnostic screen showing the exact compact, numbered, safety-redacted
 * UI tree snapshot SkyDroid sends to the LLM (never raw XML).
 */
@Composable
fun InspectorScreen(
    isConnected: Boolean,
    snapshot: ScreenSnapshot?,
    onRefresh: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SkyDroidColors.Obsidian)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column {
            Text("UI Tree Inspector", style = MaterialTheme.typography.headlineLarge)
            Text(
                "Exact compact element list SkyDroid sends to the LLM.",
                style = MaterialTheme.typography.labelMedium
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusPill(
                label = if (isConnected) "Service Connected" else "Service Disconnected",
                color = if (isConnected) SkyDroidColors.Emerald else SkyDroidColors.Coral,
                backgroundColor = if (isConnected) SkyDroidColors.EmeraldSoft else SkyDroidColors.CoralSoft,
                onClick = if (!isConnected) onOpenAccessibilitySettings else null
            )
            snapshot?.let {
                if (it.isBlockedApp) {
                    StatusPill("Banking Shield Active", SkyDroidColors.Amber, SkyDroidColors.AmberSoft)
                } else if (it.isSparseForVision) {
                    StatusPill("Sparse → Vision Eligible", SkyDroidColors.Indigo, SkyDroidColors.IndigoSoft)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onRefresh,
                enabled = isConnected,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SkyDroidColors.Cyan,
                    contentColor = Color(0xFF04121F)
                )
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Capture Screen", fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = {
                    val text = snapshot?.compactText ?: return@OutlinedButton
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm.setPrimaryClip(ClipData.newPlainText("SkyDroid UI Snapshot", text))
                    Toast.makeText(context, "Copied compact UI tree", Toast.LENGTH_SHORT).show()
                },
                enabled = snapshot != null,
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Copy")
            }
        }

        if (snapshot != null) {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(snapshot.appName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${snapshot.elements.size} elements • #${snapshot.screenHash.take(6)}",
                        style = MaterialTheme.typography.labelMedium.copy(color = SkyDroidColors.Cyan)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Package: ${snapshot.packageName} • Redacted fields: ${snapshot.redactedCount}",
                    style = MaterialTheme.typography.labelMedium
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = snapshot.compactText,
                    style = MaterialTheme.typography.bodySmall.copy(color = SkyDroidColors.TextPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SkyDroidColors.Obsidian, RoundedCornerShape(12.dp))
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp)
                )
            }
        } else {
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Visibility,
                        contentDescription = null,
                        tint = SkyDroidColors.Cyan
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (isConnected) {
                            "Tap 'Capture Screen' to inspect the active window."
                        } else {
                            "Enable SkyDroid Accessibility Service first to inspect live UI trees."
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}
