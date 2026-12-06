package com.ultron.ai

import android.app.Application
import com.ultron.ai.ai.GeminiClient
import com.ultron.ai.data.local.UltronDatabase
import com.ultron.ai.data.prefs.SecurePrefsManager
import com.ultron.ai.data.remote.DigiGoldRepository
import com.ultron.ai.data.remote.SystemTelemetryRepository
import com.ultron.ai.launcher.LauncherRepository
import com.ultron.ai.voice.UltronSpeechEngine

class UltronApp : Application() {

    lateinit var database: UltronDatabase
        private set

    lateinit var securePrefs: SecurePrefsManager
        private set

    lateinit var digiGoldRepository: DigiGoldRepository
        private set

    lateinit var telemetryRepository: SystemTelemetryRepository
        private set

    lateinit var launcherRepository: LauncherRepository
        private set

    lateinit var geminiClient: GeminiClient
        private set

    lateinit var speechEngine: UltronSpeechEngine
        private set

    override fun onCreate() {
        super.onCreate()
        database = UltronDatabase.getInstance(this)
        securePrefs = SecurePrefsManager(this)
        digiGoldRepository = DigiGoldRepository(securePrefs)
        telemetryRepository = SystemTelemetryRepository(this)
        launcherRepository = LauncherRepository(this)
        geminiClient = GeminiClient(
            appContext = this,
            prefs = securePrefs,
            chatDao = database.chatMessageDao(),
            memoryDao = database.memoryFactDao(),
            contactDao = database.upiContactDao(),
            digiGoldRepo = digiGoldRepository,
            telemetryRepo = telemetryRepository,
            launcherRepo = launcherRepository
        )
        speechEngine = UltronSpeechEngine(this, securePrefs)
    }
}
