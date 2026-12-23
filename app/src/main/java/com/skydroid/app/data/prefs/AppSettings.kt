package com.skydroid.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.skydroid.app.security.SecureKeyStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "skydroid_settings")

data class AppSettings(
    val baseUrl: String = DEFAULT_BASE_URL,
    val modelName: String = DEFAULT_MODEL,
    val visionEnabled: Boolean = false,
    val voiceLocale: String = DEFAULT_VOICE_LOCALE,
    val onboardingCompleted: Boolean = false,
    val touchToStopEnabled: Boolean = true,
    val apiKeyConfigured: Boolean = false,
    val apiKeyMasked: String = "Not set"
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://api.openai.com/v1"
        const val DEFAULT_MODEL = "gpt-4o-mini"
        const val DEFAULT_VOICE_LOCALE = "en-IN"
        const val LOCALE_TELUGU = "te-IN"
        const val LOCALE_ENGLISH_IN = "en-IN"
        const val LOCALE_ENGLISH_US = "en-US"
    }
}

class SettingsRepository(
    private val context: Context,
    private val secureKeyStore: SecureKeyStore
) {
    private object Keys {
        val BASE_URL = stringPreferencesKey("base_url")
        val MODEL_NAME = stringPreferencesKey("model_name")
        val VISION_ENABLED = booleanPreferencesKey("vision_enabled")
        val VOICE_LOCALE = stringPreferencesKey("voice_locale")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val TOUCH_TO_STOP_ENABLED = booleanPreferencesKey("touch_to_stop_enabled")
        val KEY_UPDATED_AT = stringPreferencesKey("key_updated_at")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val storedKey = secureKeyStore.getApiKey()
        AppSettings(
            baseUrl = prefs[Keys.BASE_URL] ?: AppSettings.DEFAULT_BASE_URL,
            modelName = prefs[Keys.MODEL_NAME] ?: AppSettings.DEFAULT_MODEL,
            visionEnabled = prefs[Keys.VISION_ENABLED] ?: false,
            voiceLocale = prefs[Keys.VOICE_LOCALE] ?: AppSettings.DEFAULT_VOICE_LOCALE,
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            touchToStopEnabled = prefs[Keys.TOUCH_TO_STOP_ENABLED] ?: true,
            apiKeyConfigured = storedKey.isNotBlank(),
            apiKeyMasked = SecureKeyStore.maskForDisplay(storedKey)
        )
    }

    suspend fun getCurrentSettings(): AppSettings = settingsFlow.first()

    /** Reads the decrypted API key straight from Android Keystore. Never log the return value. */
    fun readDecryptedApiKey(): String = secureKeyStore.getApiKey()

    suspend fun updateLlmConfig(
        baseUrl: String,
        modelName: String,
        visionEnabled: Boolean,
        newApiKey: String? = null
    ) {
        if (newApiKey != null && newApiKey.isNotBlank()) {
            secureKeyStore.saveApiKey(newApiKey.trim())
        }
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.BASE_URL] = baseUrl.trim()
            prefs[Keys.MODEL_NAME] = modelName.trim()
            prefs[Keys.VISION_ENABLED] = visionEnabled
            prefs[Keys.KEY_UPDATED_AT] = System.currentTimeMillis().toString()
        }
    }

    suspend fun clearApiKey() {
        secureKeyStore.clearApiKey()
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.KEY_UPDATED_AT] = System.currentTimeMillis().toString()
        }
    }

    suspend fun setVoiceLocale(locale: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.VOICE_LOCALE] = locale
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETED] = completed
        }
    }

    suspend fun setTouchToStopEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.TOUCH_TO_STOP_ENABLED] = enabled
        }
    }
}
