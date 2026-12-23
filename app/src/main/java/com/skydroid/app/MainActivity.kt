package com.skydroid.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skydroid.app.data.prefs.AppSettings
import com.skydroid.app.ui.MainViewModel
import com.skydroid.app.ui.components.AskUserDialog
import com.skydroid.app.ui.components.SafetyConfirmationDialog
import com.skydroid.app.ui.screens.HistoryScreen
import com.skydroid.app.ui.screens.HomeScreen
import com.skydroid.app.ui.screens.InspectorScreen
import com.skydroid.app.ui.screens.OnboardingScreen
import com.skydroid.app.ui.screens.SettingsScreen
import com.skydroid.app.ui.theme.SkyDroidColors
import com.skydroid.app.ui.theme.SkyDroidTheme

private enum class MainTab(val label: String, val icon: ImageVector) {
    HOME("Control", Icons.Rounded.Bolt),
    HISTORY("History", Icons.Rounded.History),
    INSPECTOR("Tree", Icons.Rounded.Visibility),
    SETTINGS("Settings", Icons.Rounded.Settings)
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SkyDroidTheme {
                SkyDroidRoot(
                    viewModel = viewModel,
                    onOpenAccessibilitySettings = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onOpenOverlaySettings = {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun SkyDroidRoot(
    viewModel: MainViewModel,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val agentState by viewModel.agentState.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val isOverlayActive by viewModel.isOverlayActive.collectAsStateWithLifecycle()
    val history by viewModel.taskHistory.collectAsStateWithLifecycle()
    val expandedSteps by viewModel.expandedSteps.collectAsStateWithLifecycle()
    val latestSnapshot by viewModel.latestSnapshot.collectAsStateWithLifecycle()
    val isAccessibilityConnected by viewModel.isAccessibilityConnected.collectAsStateWithLifecycle()
    val connectionTest by viewModel.connectionTest.collectAsStateWithLifecycle()
    val isTestingConnection by viewModel.isTestingConnection.collectAsStateWithLifecycle()
    val saveBanner by viewModel.saveBanner.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(MainTab.HOME) }
    var forceOnboarding by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissions()
        if (granted) {
            viewModel.toggleVoice()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    // Active Safety Confirmation & Ask User dialogs
    agentState.pendingConfirmation?.let { pending ->
        SafetyConfirmationDialog(
            pending = pending,
            onApprove = { viewModel.resolveConfirmation(true) },
            onDeny = { viewModel.resolveConfirmation(false) }
        )
    }

    agentState.pendingQuestion?.let { question ->
        AskUserDialog(
            question = question,
            onSubmit = { viewModel.submitUserAnswer(it) },
            onCancel = { viewModel.stopAgent() }
        )
    }

    val showOnboarding = forceOnboarding || !settings.onboardingCompleted

    if (showOnboarding) {
        OnboardingScreen(
            permissions = permissions,
            onOpenAccessibilitySettings = onOpenAccessibilitySettings,
            onOpenOverlaySettings = onOpenOverlaySettings,
            onRequestMicPermission = {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            },
            onRequestNotificationPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
            onFinish = {
                forceOnboarding = false
                viewModel.completeOnboarding()
            },
            onFinishToSettings = {
                forceOnboarding = false
                currentTab = MainTab.SETTINGS
                viewModel.completeOnboarding()
            }
        )
        return
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(SkyDroidColors.Obsidian),
        containerColor = SkyDroidColors.Obsidian,
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xFF0B111E),
                contentColor = SkyDroidColors.TextPrimary
            ) {
                MainTab.entries.forEach { tab ->
                    val selected = tab == currentTab
                    NavigationBarItem(
                        selected = selected,
                        onClick = { currentTab = tab },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = SkyDroidColors.Cyan,
                            selectedTextColor = SkyDroidColors.Cyan,
                            indicatorColor = SkyDroidColors.CyanSoft,
                            unselectedIconColor = SkyDroidColors.TextMuted,
                            unselectedTextColor = SkyDroidColors.TextMuted
                        )
                    )
                }
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            AnimatedContent(
                targetState = currentTab,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "main_tab"
            ) { tab ->
                when (tab) {
                    MainTab.HOME -> HomeScreen(
                        settings = settings,
                        permissions = permissions,
                        agentState = agentState,
                        voiceState = voiceState,
                        isOverlayActive = isOverlayActive,
                        onSubmitCommand = { viewModel.submitCommand(it) },
                        onStopAgent = { viewModel.stopAgent() },
                        onToggleVoice = {
                            if (permissions.micGranted) {
                                viewModel.toggleVoice()
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        onToggleLocale = {
                            val next = if (settings.voiceLocale.startsWith("te")) {
                                AppSettings.LOCALE_ENGLISH_IN
                            } else {
                                AppSettings.LOCALE_TELUGU
                            }
                            viewModel.setVoiceLocale(next)
                        },
                        onToggleOverlay = {
                            if (permissions.overlayGranted) {
                                viewModel.toggleOverlayBubble()
                            } else {
                                onOpenOverlaySettings()
                            }
                        },
                        onOpenSettings = { currentTab = MainTab.SETTINGS },
                        onOpenOnboarding = { forceOnboarding = true }
                    )

                    MainTab.HISTORY -> HistoryScreen(
                        tasks = history,
                        expandedSteps = expandedSteps,
                        onExpandTask = { viewModel.loadStepsForTask(it) },
                        onDeleteTask = { viewModel.deleteTask(it) },
                        onClearAll = { viewModel.clearAllHistory() }
                    )

                    MainTab.INSPECTOR -> InspectorScreen(
                        isConnected = isAccessibilityConnected,
                        snapshot = latestSnapshot,
                        onRefresh = { viewModel.refreshUiTreeSnapshot() },
                        onOpenAccessibilitySettings = onOpenAccessibilitySettings
                    )

                    MainTab.SETTINGS -> SettingsScreen(
                        settings = settings,
                        connectionTest = connectionTest,
                        isTestingConnection = isTestingConnection,
                        saveBanner = saveBanner,
                        onSave = { url, model, vision, key ->
                            viewModel.saveLlmSettings(url, model, vision, key)
                        },
                        onClearKey = { viewModel.clearApiKey() },
                        onTestConnection = { url, model, unsavedKey ->
                            viewModel.testConnection(url, model, unsavedKey)
                        },
                        onSetVoiceLocale = { viewModel.setVoiceLocale(it) },
                        onSetTouchToStop = { viewModel.setTouchToStop(it) },
                        onClearSaveBanner = { viewModel.clearSaveBanner() },
                        onReplayOnboarding = { forceOnboarding = true }
                    )
                }
            }
        }
    }
}
