package com.skydroid.app

import android.app.Application
import com.skydroid.app.accessibility.AppLauncher
import com.skydroid.app.agent.AgentController
import com.skydroid.app.data.db.SkyDroidDatabase
import com.skydroid.app.data.prefs.SettingsRepository
import com.skydroid.app.llm.OpenAiCompatibleClient
import com.skydroid.app.security.SecureKeyStore

/** Application-wide dependency container for SkyDroid. */
class SkyDroidApplication : Application() {

    lateinit var secureKeyStore: SecureKeyStore
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var database: SkyDroidDatabase
        private set
    lateinit var appLauncher: AppLauncher
        private set
    lateinit var llmClient: OpenAiCompatibleClient
        private set
    lateinit var agentController: AgentController
        private set

    override fun onCreate() {
        super.onCreate()
        secureKeyStore = SecureKeyStore(this)
        settingsRepository = SettingsRepository(this, secureKeyStore)
        database = SkyDroidDatabase.getInstance(this)
        appLauncher = AppLauncher(this)
        llmClient = OpenAiCompatibleClient()
        agentController = AgentController(
            appLauncher = appLauncher,
            settingsRepository = settingsRepository,
            llmClient = llmClient,
            historyDao = database.taskHistoryDao()
        )
    }
}
