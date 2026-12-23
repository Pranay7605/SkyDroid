# SkyDroid

**SkyDroid** is a native Android app (Kotlin + Jetpack Compose + MVVM + Coroutines, min SDK 30) that controls your phone from **English or Telugu voice and text commands**.

> **Note:** No physical Android device or emulator system image was attached to the build machine, so all milestones were verified via Gradle compilation (`assembleDebug`) and JVM unit tests (`testDebugUnitTest`). Use the ADB install instructions below to deploy directly to your phone.

---

## Architecture

```text
app/src/main/java/com/skydroid/app/
├── SkyDroidApplication.kt          # App dependency graph
├── MainActivity.kt                 # Edge-to-edge dark UI, onboarding gate, bottom nav, modals
├── accessibility/
│   ├── UiTreeModels.kt             # Platform-agnostic UI tree & action models
│   ├── UiTreeFormatter.kt          # Compact numbered element list, redaction, hash, vision flag
│   ├── AppLauncher.kt              # Fuzzy app discovery (EN + Telugu aliases)
│   └── SkyDroidAccessibilityService.kt # Tree capture, gestures, API 30+ screenshot fallback, touch-stop
├── agent/
│   ├── LocalCommandRouter.kt       # Zero-LLM fast-path (EN & Telugu)
│   ├── AgentModels.kt              # AgentPhase, PendingConfirmation, AgentUiState
│   └── AgentController.kt          # Observe -> Think -> Safety -> Act -> Verify loop (25 steps / 3 repeats)
├── llm/
│   ├── LlmModels.kt                # OpenAI-compatible message & tool call models
│   ├── ToolRegistry.kt             # 11 tool schemas + anti-prompt-injection system prompt
│   └── OpenAiCompatibleClient.kt   # SSE streaming, retry/backoff (429/5xx/timeouts), key scrubbing
├── safety/
│   ├── BankingAppDetector.kt       # Hard block for banking, UPI, wallets, password managers
│   └── SafetyGuard.kt              # Confirm pay/send/delete/install/security; block passwords/OTPs
├── security/
│   ├── SecureKeyStore.kt           # Android Keystore AES-256-GCM encryption for API key
│   └── EndpointPolicy.kt           # HTTPS remote / HTTP local LAN enforcement + OkHttp Interceptor
├── data/
│   ├── db/TaskHistoryEntities.kt   # Room DB: tasks + step-by-step replay logs
│   └── prefs/AppSettings.kt        # DataStore preferences paired with SecureKeyStore
├── overlay/
│   └── OverlayService.kt           # Foreground floating bubble, EN/TE mic, live status, big STOP, outside-touch stop
├── voice/
│   └── VoiceCommandEngine.kt       # SpeechRecognizer wrapper (en-IN, en-US, te-IN)
└── ui/
    ├── theme/Theme.kt              # Premium dark theme palette & typography
    ├── components/SkyDroidComponents.kt # Animated orb, waveform, cards, safety dialogs
    ├── MainViewModel.kt            # MVVM state & actions
    └── screens/
        ├── OnboardingScreen.kt     # Guided walkthrough for Accessibility, Overlay, Mic, Notifications
        ├── HomeScreen.kt           # Command orb, EN/TE input, local quick chips, live step card
        ├── HistoryScreen.kt        # Filterable history with expandable step logs
        ├── InspectorScreen.kt      # Live compact UI tree viewer & copy tool
        └── SettingsScreen.kt       # Base URL, encrypted key, model, vision toggle, Test Connection
```

---

## Key Features & Guarantees

### LLM & Security
- OpenAI-compatible `/chat/completions` with **SSE streaming** and **function/tool calling**.
- **Settings screen** with Base URL, presets (OpenAI, Ollama LAN, LM Studio, OpenRouter, Groq), model name, **Model supports vision** toggle, and **Test Connection** (latency + status).
- **Android Keystore (AES-256-GCM)** encrypts the API key at rest. Never hardcoded, never logged, scrubbed from error messages.
- **HTTP allowed only for local/LAN addresses** (`localhost`, `127.0.0.1`, `10.x`, `172.16-31.x`, `192.168.x`, `169.254.x`, `100.64-127.x`, `*.local`). Remote hosts strictly require HTTPS via `EndpointPolicy.LocalHttpOnlyInterceptor`.
  *(Note: Android's `network_security_config.xml` cannot express IP CIDR wildcards, so cleartext is permitted at the XML layer while `EndpointPolicy` enforces the local-only restriction at runtime on every OkHttp request and in Settings validation.)*

### Agent Core
- Reads the active UI tree into a **compact, numbered element list** (never raw XML).
- **11 Tools:** `open_app`, `tap(id)`, `long_press(id)`, `type_text(id, text, press_enter)`, `swipe`, `scroll`, `back`, `home`, `wait`, `ask_user`, `done`.
- **Loop:** Observe → Think → SafetyGuard → Act → Verify screen change via structural hash. Re-plans on failure/no-change.
- **Guardrails:** Stops after **25 steps** or **3 repeated** identical action+screen signatures.
- **Vision fallback:** Calls `AccessibilityService.takeScreenshot` (API 30+) **only** when vision is enabled **and** the UI tree is sparse (never inside banking/blocked apps).
- **Local fast-path:** Executes simple commands (`open WhatsApp`, `go home`, `go back`, `scroll down`, `వాట్సాప్ తెరువు`, `హోమ్ వెళ్ళు`, `వెనక్కి వెళ్ళు`, `క్రిందికి స్క్రోల్ చేయి`) instantly without calling the LLM.
- **Retries:** Exponential backoff with jitter on HTTP 429 (respects `Retry-After`), 408, 5xx, and timeouts.

### Controls & Voice
- **Floating bubble** (`OverlayService`) with draggable orb, `EN`/`TE` toggle, Mic button, text input, live step status, streaming thought snippet, safety confirmation banner, and a **big red STOP button**.
- **Touch-to-stop:** Stops immediately when you touch outside the overlay (`FLAG_WATCH_OUTSIDE_TOUCH`) or when `AccessibilityService` reports `TYPE_TOUCH_INTERACTION_START` outside the self-action grace window.
  *(Android 12+ untrusted-touch restrictions and `FLAG_SECURE` apps may limit outside-touch events on some OEM ROMs; the overlay STOP button and notification STOP action always work.)*
- **Voice input** via `SpeechRecognizer` in **English (`en-IN` / `en-US`)** and **Telugu (`te-IN`)** with live partial transcripts and audio level indicator.

### Safety Policy (Hard-Coded)
- **No confirmation** for routine actions (`open_app`, neutral taps, scroll, swipe, back, home, wait).
- **Always confirms** before paying/UPI/checkout, sending/posting, deleting/uninstalling, installing apps, or changing security settings.
- **Hard-blocked:** Never reads, screenshots, or types passwords, OTPs, PINs, CVVs, card numbers, or anything inside banking/UPI/wallet/password-manager apps (PhonePe, Google Pay, Paytm, BHIM, YONO SBI, HDFC, ICICI, Axis, Kotak, CRED, Bitwarden, 1Password, Authenticators, etc.).
- **Prompt-injection defense:** On-screen text is wrapped inside `<screen_state_data>...</screen_state_data>` with delimiter tags and fake role prefixes stripped.

---

## Build & Install

### Prerequisites
- JDK 17+
- Android SDK (`compileSdk 35`, `minSdk 30`)

### Build Debug APK
```bash
./gradlew assembleDebug
```
Output APK:
```text
app/build/outputs/apk/debug/app-debug.apk
```

### Run Unit Tests
```bash
./gradlew testDebugUnitTest
```

### Install & Launch on Your Device (via ADB)
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.skydroid.app/.MainActivity
```

### First-Run Setup on Your Phone
1. Complete the **Onboarding** walkthrough to grant:
   - **Accessibility Service** (`Settings → Accessibility → SkyDroid Automation Service`)
   - **Display over other apps**
   - **Microphone**
   - **Notifications** (Android 13+)
2. Open **Tree** tab and tap **Capture Screen** to verify compact numbered element extraction.
3. Open **Settings**:
   - Choose a preset (e.g., OpenAI or Ollama LAN) or enter your Base URL, API key, and model name.
   - Toggle **Model supports vision** if using a vision-capable model.
   - Tap **Save** (API key is encrypted in Android Keystore) and **Test Connection**.
4. Tap **Bubble** on the **Control** tab to launch the floating overlay over any app.
5. Note for Telugu voice: ensure **Telugu (India)** is enabled in Google Speech Services on your phone.
