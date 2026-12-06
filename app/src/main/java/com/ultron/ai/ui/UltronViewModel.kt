package com.ultron.ai.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.ai.UltronApp
import com.ultron.ai.core.CoreActivityState
import com.ultron.ai.core.UltronRuntimeState
import com.ultron.ai.core.UpiPaymentRequest
import com.ultron.ai.data.local.ChatMessageEntity
import com.ultron.ai.data.local.MemoryFactEntity
import com.ultron.ai.data.local.QueuedPaymentEntity
import com.ultron.ai.data.local.UpiContactEntity
import com.ultron.ai.data.prefs.SecureSettingsSnapshot
import com.ultron.ai.data.remote.BatterySnapshot
import com.ultron.ai.data.remote.DigiGoldQuote
import com.ultron.ai.data.remote.WeatherSnapshot
import com.ultron.ai.launcher.DockAppItem
import com.ultron.ai.launcher.InstalledAppInfo
import com.ultron.ai.payments.UpiPaymentLauncher
import com.ultron.ai.voice.UltronVoiceLanguage
import com.ultron.ai.voice.UltronVoiceOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class UltronViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as UltronApp
    private val db = app.database
    private val prefs = app.securePrefs

    val coreState: StateFlow<CoreActivityState> = UltronRuntimeState.coreState
    val overlayRunning: StateFlow<Boolean> = UltronRuntimeState.overlayRunning
    val agentStepStatus: StateFlow<String?> = UltronRuntimeState.agentStepStatus
    val settingsSnapshot: StateFlow<SecureSettingsSnapshot> = prefs.snapshot
    val availableVoices: StateFlow<List<UltronVoiceOption>> = app.speechEngine.availableVoices

    val chatMessages: StateFlow<List<ChatMessageEntity>> = db.chatMessageDao()
        .observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memoryFacts: StateFlow<List<MemoryFactEntity>> = db.memoryFactDao()
        .observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val upiContacts: StateFlow<List<UpiContactEntity>> = db.upiContactDao()
        .observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val queuedPayments: StateFlow<List<QueuedPaymentEntity>> = db.queuedPaymentDao()
        .observePending()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _digiGoldQuote = MutableStateFlow<DigiGoldQuote?>(null)
    val digiGoldQuote: StateFlow<DigiGoldQuote?> = _digiGoldQuote.asStateFlow()

    private val _digiGoldLoading = MutableStateFlow(false)
    val digiGoldLoading: StateFlow<Boolean> = _digiGoldLoading.asStateFlow()

    private val _digiGoldError = MutableStateFlow<String?>(null)
    val digiGoldError: StateFlow<String?> = _digiGoldError.asStateFlow()

    private val _weatherSnapshot = MutableStateFlow<WeatherSnapshot?>(null)
    val weatherSnapshot: StateFlow<WeatherSnapshot?> = _weatherSnapshot.asStateFlow()

    private val _batterySnapshot = MutableStateFlow(app.telemetryRepository.readBatterySnapshot())
    val batterySnapshot: StateFlow<BatterySnapshot> = _batterySnapshot.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _dockItems = MutableStateFlow<List<DockAppItem>>(emptyList())
    val dockItems: StateFlow<List<DockAppItem>> = _dockItems.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    init {
        refreshDigiGold()
        refreshWeather()
        refreshLauncherApps()
        viewModelScope.launch {
            app.speechEngine.lastVoiceError.collect { err ->
                if (!err.isNullOrBlank()) {
                    _statusBanner.value = err
                    app.speechEngine.clearVoiceError()
                }
            }
        }
    }

    fun sendCommand(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        UltronRuntimeState.setCoreState(CoreActivityState.THINKING)
        viewModelScope.launch {
            val result = app.geminiClient.processUserTurn(trimmed)
            if (result.isError) {
                UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                _statusBanner.value = result.replyText
            } else {
                app.speechEngine.speak(result.replyText)
                if (!prefs.isVoiceRepliesEnabled()) {
                    UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                }
            }
            result.pendingUpiRequest?.let { upiReq ->
                val launched = UpiPaymentLauncher.launchUpiIntent(
                    context = app,
                    request = upiReq,
                    preferPopUpWindow = true,
                    preferredApp = prefs.getPreferredUpiApp()
                )
                if (!launched) {
                    _statusBanner.value = "No UPI app resolved to handle payment to ${upiReq.contactName}."
                }
            }
            if (result.requestScreenVisionConsent) {
                com.ultron.ai.vision.ScreenVisionConsentActivity.launch(app, autoAnalyze = true)
            }
            if (result.requestAccessibilitySetup) {
                _statusBanner.value = "Enable 'Ultron Touch Control' in Vault > Accessibility to allow screen touches."
            }
        }
    }

    fun startVoiceInput() {
        _partialTranscript.value = "Listening..."
        app.speechEngine.startListening(
            onPartial = { partial ->
                _partialTranscript.value = partial
            },
            onResult = { transcript ->
                _partialTranscript.value = ""
                sendCommand(transcript)
            },
            onError = { err ->
                _partialTranscript.value = ""
                _statusBanner.value = err
            }
        )
    }

    fun stopVoiceInput() {
        _partialTranscript.value = ""
        app.speechEngine.cancelListening()
        app.speechEngine.stopSpeaking()
    }

    fun clearChat() {
        viewModelScope.launch(Dispatchers.IO) {
            db.chatMessageDao().clearAll()
        }
    }

    fun addMemoryFact(fact: String) {
        val clean = fact.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            db.memoryFactDao().insert(MemoryFactEntity(fact = clean))
        }
    }

    fun deleteMemoryFact(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            db.memoryFactDao().deleteById(id)
        }
    }

    fun addUpiContact(name: String, upiId: String): Boolean {
        val cleanName = name.trim()
        val cleanUpi = upiId.trim()
        if (cleanName.isEmpty() || !cleanUpi.contains("@")) {
            _statusBanner.value = "Enter a valid contact name and UPI ID (e.g. rahul@fam)."
            return false
        }
        viewModelScope.launch(Dispatchers.IO) {
            db.upiContactDao().insert(UpiContactEntity(name = cleanName, upiId = cleanUpi))
        }
        return true
    }

    fun deleteUpiContact(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            db.upiContactDao().deleteById(id)
        }
    }

    fun launchDirectUpi(contact: UpiContactEntity, amountInr: Double, targetApp: String = "") {
        if (amountInr <= 0.0) return
        UpiPaymentLauncher.launchUpiIntent(
            context = app,
            request = UpiPaymentRequest(
                contactName = contact.name,
                upiId = contact.upiId,
                amountInr = amountInr,
                targetApp = targetApp
            ),
            preferPopUpWindow = true,
            preferredApp = prefs.getPreferredUpiApp()
        )
    }

    fun savePreferredUpiApp(appPackageOrId: String) {
        prefs.savePreferredUpiApp(appPackageOrId)
        val label = UpiPaymentLauncher.resolveDisplayLabel(app, appPackageOrId)
        _statusBanner.value = "Default UPI handler set to $label."
    }

    fun executeQueuedPayment(item: QueuedPaymentEntity) {
        val launched = UpiPaymentLauncher.launchUpiIntent(
            context = app,
            request = UpiPaymentRequest(
                contactName = item.contactName,
                upiId = item.upiId,
                amountInr = item.amountInr
            ),
            preferPopUpWindow = true,
            preferredApp = prefs.getPreferredUpiApp()
        )
        if (launched) {
            viewModelScope.launch(Dispatchers.IO) {
                db.queuedPaymentDao().updateStatus(item.id, "COMPLETED")
            }
        }
    }

    fun dismissQueuedPayment(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            db.queuedPaymentDao().updateStatus(id, "DISMISSED")
        }
    }

    fun saveGeminiKey(key: String) {
        prefs.saveGeminiApiKey(key)
        _statusBanner.value = "Gemini API key encrypted and saved."
    }

    fun saveGoldKey(key: String) {
        prefs.saveGoldApiKey(key)
        refreshDigiGold()
    }

    fun saveDigiGoldGrams(gramsText: String) {
        val grams = gramsText.toDoubleOrNull() ?: 0.0
        prefs.saveDigiGoldGrams(grams)
        refreshDigiGold()
    }

    fun setVoiceRepliesEnabled(enabled: Boolean) {
        prefs.setVoiceRepliesEnabled(enabled)
        if (!enabled) {
            app.speechEngine.stopSpeaking()
        }
    }

    fun selectVoice(voiceName: String) {
        prefs.saveSelectedVoiceName(voiceName)
        app.speechEngine.applyVoiceConfig()
    }

    fun setVoicePitch(pitch: Float) {
        prefs.saveVoicePitch(pitch)
        app.speechEngine.applyVoiceConfig()
    }

    fun setVoiceSpeed(speed: Float) {
        prefs.saveVoiceSpeed(speed)
        app.speechEngine.applyVoiceConfig()
    }

    fun applyVoicePreset(pitch: Float, speed: Float) {
        prefs.saveVoicePitch(pitch)
        prefs.saveVoiceSpeed(speed)
        app.speechEngine.previewVoice()
    }

    fun previewVoice() {
        app.speechEngine.previewVoice()
    }

    fun refreshVoices() {
        app.speechEngine.refreshAvailableVoices()
    }

    fun setGeminiTtsEnabled(enabled: Boolean) {
        prefs.setGeminiTtsEnabled(enabled)
    }

    fun setVoiceLanguageMode(mode: String) {
        prefs.saveVoiceLanguageMode(mode)
    }

    fun selectGeminiVoice(langCode: String, voiceName: String) {
        prefs.saveGeminiVoiceForLanguage(langCode, voiceName)
        if (prefs.isGeminiTtsEnabled() && prefs.getGeminiApiKey().isNotBlank()) {
            val lang = when (langCode) {
                com.ultron.ai.data.prefs.SecurePrefsManager.LANG_HI -> UltronVoiceLanguage.HINDI
                com.ultron.ai.data.prefs.SecurePrefsManager.LANG_GU -> UltronVoiceLanguage.GUJARATI
                else -> UltronVoiceLanguage.ENGLISH
            }
            val sample = when (lang) {
                UltronVoiceLanguage.ENGLISH -> "Ultron neural voice $voiceName active. All systems ready."
                UltronVoiceLanguage.HINDI -> "अल्ट्रॉन जेमिनी वॉइस $voiceName सक्रिय है। सभी सिस्टम तैयार हैं।"
                UltronVoiceLanguage.GUJARATI -> "અલ્ટ્રોન જેમિની વોઇસ $voiceName સક્રિય છે. બધા સિસ્ટમ તૈયાર છે."
            }
            app.speechEngine.previewVoice(
                sampleText = sample,
                forceLanguage = lang,
                overrideVoiceName = voiceName
            )
        }
    }

    fun previewLanguageVoice(language: UltronVoiceLanguage) {
        val sample = when (language) {
            UltronVoiceLanguage.ENGLISH -> "Ultron neural voice online. All tactical systems ready."
            UltronVoiceLanguage.HINDI -> "अल्ट्रॉन वॉइस सिस्टम सक्रिय है। सभी मुख्य मॉड्यूल तैयार हैं।"
            UltronVoiceLanguage.GUJARATI -> "અલ્ટ્રોન વોઇસ સિસ્ટમ સક્રિય છે. બધા મુખ્ય મોડ્યુલ તૈયાર છે."
        }
        app.speechEngine.previewVoice(sampleText = sample, forceLanguage = language)
    }

    fun refreshDigiGold() {
        viewModelScope.launch {
            _digiGoldLoading.value = true
            _digiGoldError.value = null
            val res = app.digiGoldRepository.fetchLiveQuote()
            _digiGoldLoading.value = false
            res.onSuccess { _digiGoldQuote.value = it }
            res.onFailure { _digiGoldError.value = it.message }
        }
    }

    fun refreshWeather() {
        viewModelScope.launch {
            app.telemetryRepository.fetchCurrentWeather()
                .onSuccess { _weatherSnapshot.value = it }
        }
    }

    fun refreshBattery() {
        _batterySnapshot.value = app.telemetryRepository.readBatterySnapshot()
    }

    fun refreshLauncherApps() {
        viewModelScope.launch {
            val apps = app.launcherRepository.loadInstalledApps()
            _installedApps.value = apps
            _dockItems.value = app.launcherRepository.buildDockItems(apps)
        }
    }

    fun launchInstalledApp(appInfo: InstalledAppInfo) {
        if (!app.launcherRepository.launchApp(appInfo)) {
            _statusBanner.value = "Unable to launch ${appInfo.label}."
        }
    }

    fun launchDockItem(item: DockAppItem) {
        if (!app.launcherRepository.launchDockItem(item)) {
            _statusBanner.value = "${item.title} is not installed on this device."
        }
    }

    fun searchPlayStore(appName: String) {
        val (ok, msg) = app.launcherRepository.searchPlayStore(appName)
        if (!ok) {
            _statusBanner.value = msg
        }
    }

    fun isDefaultHomeLauncher(): Boolean = app.launcherRepository.isDefaultHomeLauncher()

    fun clearBanner() {
        _statusBanner.value = null
    }
}
