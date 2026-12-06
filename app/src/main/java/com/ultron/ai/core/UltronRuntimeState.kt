package com.ultron.ai.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CoreActivityState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

data class UpiPaymentRequest(
    val contactName: String,
    val upiId: String,
    val amountInr: Double,
    val note: String = "Ultron Voice Transfer",
    val targetApp: String = ""
)

data class MiniChatWindowRequest(
    val appName: String = "",
    val contactName: String = "",
    val messageText: String = "",
    val nonce: Long = System.currentTimeMillis()
)

object UltronRuntimeState {
    private val _coreState = MutableStateFlow(CoreActivityState.IDLE)
    val coreState: StateFlow<CoreActivityState> = _coreState.asStateFlow()

    private val _overlayRunning = MutableStateFlow(false)
    val overlayRunning: StateFlow<Boolean> = _overlayRunning.asStateFlow()

    private val _lastOverlayTranscript = MutableStateFlow("")
    val lastOverlayTranscript: StateFlow<String> = _lastOverlayTranscript.asStateFlow()

    private val _lastOverlayReply = MutableStateFlow("")
    val lastOverlayReply: StateFlow<String> = _lastOverlayReply.asStateFlow()

    private val _agentStepStatus = MutableStateFlow<String?>(null)
    val agentStepStatus: StateFlow<String?> = _agentStepStatus.asStateFlow()

    private val _miniChatTrigger = MutableStateFlow<MiniChatWindowRequest?>(null)
    val miniChatTrigger: StateFlow<MiniChatWindowRequest?> = _miniChatTrigger.asStateFlow()

    fun setCoreState(state: CoreActivityState) {
        _coreState.value = state
    }

    fun setOverlayRunning(running: Boolean) {
        _overlayRunning.value = running
    }

    fun setOverlayExchange(transcript: String, reply: String) {
        _lastOverlayTranscript.value = transcript
        _lastOverlayReply.value = reply
    }

    fun setAgentStepStatus(status: String?) {
        _agentStepStatus.value = status
    }

    fun triggerMiniChatWindow(
        appName: String = "",
        contactName: String = "",
        messageText: String = ""
    ) {
        _miniChatTrigger.value = MiniChatWindowRequest(
            appName = appName.trim(),
            contactName = contactName.trim(),
            messageText = messageText.trim(),
            nonce = System.currentTimeMillis()
        )
    }

    fun consumeMiniChatTrigger() {
        _miniChatTrigger.value = null
    }
}
