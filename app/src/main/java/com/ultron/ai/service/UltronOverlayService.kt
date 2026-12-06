package com.ultron.ai.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import com.ultron.ai.MainActivity
import com.ultron.ai.R
import com.ultron.ai.UltronApp
import com.ultron.ai.comms.CommunicationsHelper
import com.ultron.ai.core.CoreActivityState
import com.ultron.ai.core.UltronRuntimeState
import com.ultron.ai.core.UpiPaymentRequest
import com.ultron.ai.data.local.QueuedPaymentEntity
import com.ultron.ai.payments.UpiPaymentLauncher
import com.ultron.ai.ui.theme.UltronBlack
import com.ultron.ai.ui.theme.UltronGold
import com.ultron.ai.ui.theme.UltronOrange
import com.ultron.ai.ui.theme.UltronOutline
import com.ultron.ai.ui.theme.UltronSurface
import com.ultron.ai.ui.theme.UltronTextMuted
import com.ultron.ai.ui.theme.UltronTextPrimary
import com.ultron.ai.ui.theme.UltronTheme
import com.ultron.ai.vision.ScreenCaptureHelper
import com.ultron.ai.vision.ScreenVisionConsentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

class UltronOverlayService : LifecycleService(), SavedStateRegistryOwner, ViewModelStoreOwner {

    private val savedStateController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore = ViewModelStore()

    private lateinit var windowManager: WindowManager
    private lateinit var app: UltronApp

    private var orbView: ComposeView? = null
    private var hudView: ComposeView? = null
    private var miniChatView: ComposeView? = null
    private lateinit var orbParams: WindowManager.LayoutParams
    private lateinit var hudParams: WindowManager.LayoutParams
    private lateinit var miniChatParams: WindowManager.LayoutParams

    private var hudVisible by mutableStateOf(false)
    private var liveTranscript by mutableStateOf("")
    private var hudReply by mutableStateOf("")
    private var hudCommandText by mutableStateOf("")
    private var hudBusy by mutableStateOf(false)
    private var pendingUpi by mutableStateOf<UpiPaymentRequest?>(null)
    private var needsAccessibility by mutableStateOf(false)

    private var miniChatVisible by mutableStateOf(false)
    private var miniChatApp by mutableStateOf("Auto")
    private var miniChatContact by mutableStateOf("")
    private var miniChatMessage by mutableStateOf("")
    private var miniChatStatus by mutableStateOf("")
    private var miniChatSending by mutableStateOf(false)

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        app = application as UltronApp
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        startForegroundWithChannel(includeMediaProjection = false)
        attachOrbOverlay()
        attachHudOverlay()
        attachMiniChatOverlay()
        UltronRuntimeState.setOverlayRunning(true)

        lifecycleScope.launch {
            UltronRuntimeState.agentStepStatus.collect {
                syncHudWindowVisibilityAndFlags()
            }
        }

        lifecycleScope.launch {
            UltronRuntimeState.miniChatTrigger.collect { req ->
                if (req != null) {
                    openMiniChat(req.appName, req.contactName, req.messageText)
                    UltronRuntimeState.consumeMiniChatTrigger()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            ACTION_GRANTED_PROJECTION -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
                }
                val autoAnalyze = intent.getBooleanExtra(EXTRA_AUTO_ANALYZE, false)
                if (resultCode == Activity.RESULT_OK && data != null) {
                    startForegroundWithChannel(includeMediaProjection = true)
                    val armed = ScreenCaptureHelper.startProjection(this, resultCode, data)
                    if (armed && autoAnalyze) {
                        triggerScreenVisionAnalysis()
                    }
                }
            }
        }
        return START_STICKY
    }

    private fun startForegroundWithChannel(includeMediaProjection: Boolean) {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Ultron Floating Core",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent floating Ultron AI orb overlay"
        }
        manager.createNotificationChannel(channel)

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, UltronOverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Ultron Core Online")
            .setContentText(
                if (includeMediaProjection) "Orb + Screen Vision active over apps & games."
                else "Tap floating orb over any app or game to speak."
            )
            .setContentIntent(openIntent)
            .addAction(0, "Shutdown", stopIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val baseTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            val fgsTypes = if (includeMediaProjection) {
                baseTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                baseTypes
            }
            startForeground(NOTIFICATION_ID, notification, fgsTypes)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun attachOrbOverlay() {
        orbParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 280
        }

        orbView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(this@UltronOverlayService)
            setViewTreeViewModelStoreOwner(this@UltronOverlayService)
            setViewTreeSavedStateRegistryOwner(this@UltronOverlayService)
            setContent {
                UltronTheme {
                    FloatingOrbBadge(
                        hudOpen = hudVisible,
                        onTapOrb = { triggerVoiceSession() },
                        onTapCmd = {
                            if (hudVisible) hideHudWindow() else showHudWindow()
                        },
                        onTapViewScreen = { handleViewScreenTap() },
                        onTapMiniChat = {
                            if (miniChatVisible) closeMiniChat() else openMiniChat()
                        },
                        onDrag = { dx, dy ->
                            orbParams.x += dx.roundToInt()
                            orbParams.y += dy.roundToInt()
                            runCatching { windowManager.updateViewLayout(this, orbParams) }
                        }
                    )
                }
            }
        }

        runCatching { windowManager.addView(orbView, orbParams) }
    }

    private fun attachHudOverlay() {
        hudParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 76
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        hudView = ComposeView(this).apply {
            visibility = android.view.View.GONE
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(this@UltronOverlayService)
            setViewTreeViewModelStoreOwner(this@UltronOverlayService)
            setViewTreeSavedStateRegistryOwner(this@UltronOverlayService)
            setContent {
                UltronTheme {
                    TopHudCard(
                        visible = hudVisible,
                        transcript = liveTranscript,
                        reply = hudReply,
                        commandInput = hudCommandText,
                        busy = hudBusy,
                        pendingUpi = pendingUpi,
                        needsAccessibility = needsAccessibility,
                        onCommandInputChange = { hudCommandText = it },
                        onSubmitCommand = { executeOverlayCommand(hudCommandText) },
                        onMicCommand = { triggerVoiceSession() },
                        onViewScreen = { handleViewScreenTap() },
                        onOpenMiniChat = { openMiniChat() },
                        onOpenAccessibility = {
                            needsAccessibility = false
                            val accIntent = Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            CommunicationsHelper.launchIntentInSmallWindow(this@UltronOverlayService, accIntent)
                        },
                        onLaunchPopUpUpi = { req ->
                            pendingUpi = null
                            UpiPaymentLauncher.launchUpiIntent(
                                context = this@UltronOverlayService,
                                request = req,
                                preferPopUpWindow = true,
                                preferredApp = app.securePrefs.getPreferredUpiApp()
                            )
                        },
                        onQueueUpiReminder = { req ->
                            pendingUpi = null
                            lifecycleScope.launch(Dispatchers.IO) {
                                app.database.queuedPaymentDao().insert(
                                    QueuedPaymentEntity(
                                        contactName = req.contactName,
                                        upiId = req.upiId,
                                        amountInr = req.amountInr
                                    )
                                )
                            }
                            val msg = "Queued ₹${String.format(Locale.US, "%.0f", req.amountInr)} transfer to ${req.contactName}. Execute it from Ultron anytime."
                            hudReply = msg
                            app.speechEngine.speak(msg)
                        },
                        onDrag = { dx, dy ->
                            hudParams.x += dx.roundToInt()
                            hudParams.y += dy.roundToInt()
                            runCatching { windowManager.updateViewLayout(this, hudParams) }
                        },
                        onDismiss = {
                            hideHudWindow()
                            pendingUpi = null
                            needsAccessibility = false
                            app.speechEngine.cancelListening()
                            app.speechEngine.stopSpeaking()
                        }
                    )
                }
            }
        }

        runCatching { windowManager.addView(hudView, hudParams) }
    }

    private fun showHudWindow() {
        if (miniChatVisible) closeMiniChat()
        hudVisible = true
        syncHudWindowVisibilityAndFlags()
    }

    private fun hideHudWindow() {
        hudVisible = false
        syncHudWindowVisibilityAndFlags()
    }

    private fun syncHudWindowVisibilityAndFlags() {
        val stepRunning = !UltronRuntimeState.agentStepStatus.value.isNullOrBlank()
        val shouldShow = hudVisible && !stepRunning
        hudParams.flags = if (shouldShow) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        hudView?.let { view ->
            view.visibility = if (shouldShow) android.view.View.VISIBLE else android.view.View.GONE
            runCatching { windowManager.updateViewLayout(view, hudParams) }
        }
    }

    private fun attachMiniChatOverlay() {
        miniChatParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 32
            y = 104
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        miniChatView = ComposeView(this).apply {
            visibility = android.view.View.GONE
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(this@UltronOverlayService)
            setViewTreeViewModelStoreOwner(this@UltronOverlayService)
            setViewTreeSavedStateRegistryOwner(this@UltronOverlayService)
            setContent {
                UltronTheme {
                    MiniChatWindow(
                        visible = miniChatVisible,
                        selectedApp = miniChatApp,
                        contactName = miniChatContact,
                        messageText = miniChatMessage,
                        statusText = miniChatStatus,
                        sending = miniChatSending,
                        onSelectApp = { miniChatApp = it },
                        onContactChange = { miniChatContact = it },
                        onMessageChange = { miniChatMessage = it },
                        onSelectRecentChat = { entry ->
                            miniChatApp = entry.appLabel
                            miniChatContact = entry.conversationTitle.ifBlank { entry.senderTitle }
                            miniChatStatus = "[${entry.appTag}] ${entry.messagePreview.take(64)}"
                        },
                        onDictateMessage = {
                            miniChatStatus = "Listening for message..."
                            app.speechEngine.startListening(
                                onPartial = { partial -> miniChatMessage = partial },
                                onResult = { final ->
                                    miniChatMessage = final
                                    miniChatStatus = "Voice message ready."
                                },
                                onError = { err -> miniChatStatus = err }
                            )
                        },
                        onSend = {
                            val target = miniChatContact.trim()
                            val body = miniChatMessage.trim()
                            val appFilter = if (miniChatApp.equals("Auto", ignoreCase = true)) "" else miniChatApp
                            if (target.isEmpty() || body.isEmpty()) {
                                miniChatStatus = "Enter contact and message."
                            } else if (!miniChatSending) {
                                miniChatSending = true
                                miniChatStatus = "Sending..."
                                lifecycleScope.launch(Dispatchers.IO) {
                                    val outcome = CommunicationsHelper.sendMessageAlways(
                                        context = this@UltronOverlayService,
                                        contactName = target,
                                        messageText = body,
                                        appName = appFilter
                                    )
                                    launch(Dispatchers.Main) {
                                        miniChatSending = false
                                        miniChatStatus = outcome.summary
                                        if (outcome.success) {
                                            miniChatMessage = ""
                                        }
                                    }
                                }
                            }
                        },
                        onLaunchAppPopup = {
                            val appFilter = if (miniChatApp.equals("Auto", ignoreCase = true)) "" else miniChatApp
                            val outcome = CommunicationsHelper.openMessagingSmallWindow(
                                context = this@UltronOverlayService,
                                appName = appFilter,
                                contactName = miniChatContact,
                                messageText = miniChatMessage
                            )
                            miniChatStatus = outcome.summary
                            if (outcome.success) {
                                closeMiniChat()
                            }
                        },
                        onDrag = { dx, dy ->
                            miniChatParams.x += dx.roundToInt()
                            miniChatParams.y += dy.roundToInt()
                            runCatching { windowManager.updateViewLayout(this, miniChatParams) }
                        },
                        onClose = { closeMiniChat() }
                    )
                }
            }
        }

        runCatching { windowManager.addView(miniChatView, miniChatParams) }
    }

    private fun openMiniChat(appName: String = "", contact: String = "", message: String = "") {
        hideHudWindow()
        if (appName.isNotBlank()) miniChatApp = appName
        if (contact.isNotBlank()) miniChatContact = contact
        if (message.isNotBlank()) miniChatMessage = message
        miniChatStatus = ""
        miniChatVisible = true
        miniChatParams.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        miniChatView?.let { view ->
            view.visibility = android.view.View.VISIBLE
            runCatching { windowManager.updateViewLayout(view, miniChatParams) }
        }
    }

    private fun closeMiniChat() {
        miniChatVisible = false
        miniChatParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        miniChatView?.let { view ->
            view.visibility = android.view.View.GONE
            runCatching { windowManager.updateViewLayout(view, miniChatParams) }
        }
    }

    private fun handleViewScreenTap() {
        if (!ScreenCaptureHelper.isArmed.value) {
            ScreenVisionConsentActivity.launch(this, autoAnalyze = true)
            return
        }
        triggerScreenVisionAnalysis()
    }

    private fun triggerScreenVisionAnalysis(
        prompt: String = "Analyze what is currently on my screen and explain or give concise tactical advice."
    ) {
        lifecycleScope.launch {
            val wasHudVisible = hudVisible
            if (wasHudVisible) {
                hideHudWindow()
                delay(120)
            }
            UltronRuntimeState.setCoreState(CoreActivityState.THINKING)
            val frameBase64 = ScreenCaptureHelper.captureFrameBase64()
            showHudWindow()
            pendingUpi = null
            liveTranscript = "SCREEN VISION // FRAME CAPTURED"

            if (frameBase64.isNullOrBlank()) {
                hudReply = "Screen frame unavailable. Re-arming Screen Vision..."
                UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                ScreenVisionConsentActivity.launch(this@UltronOverlayService, autoAnalyze = true)
                return@launch
            }

            hudReply = "Analyzing visual feed..."
            val result = app.geminiClient.processUserTurn(
                userInput = prompt,
                screenImageBase64 = frameBase64
            )
            hudReply = result.replyText
            pendingUpi = result.pendingUpiRequest
            UltronRuntimeState.setOverlayExchange(liveTranscript, result.replyText)
            if (result.isError) {
                UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
            } else {
                app.speechEngine.speak(result.replyText)
            }
        }
    }

    private fun executeOverlayCommand(rawCommand: String) {
        val command = rawCommand.trim()
        if (command.isEmpty() || hudBusy) return
        showHudWindow()
        pendingUpi = null
        needsAccessibility = false
        hudCommandText = ""
        liveTranscript = command
        hudReply = "Executing command in small window..."
        hudBusy = true
        UltronRuntimeState.setCoreState(CoreActivityState.THINKING)

        lifecycleScope.launch {
            try {
                val result = app.geminiClient.processUserTurn(command)
                hudReply = result.replyText
                pendingUpi = result.pendingUpiRequest
                needsAccessibility = result.requestAccessibilitySetup
                UltronRuntimeState.setOverlayExchange(command, result.replyText)
                if (result.requestScreenVisionConsent) {
                    ScreenVisionConsentActivity.launch(this@UltronOverlayService, autoAnalyze = true)
                }
                if (result.isError) {
                    UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                } else {
                    app.speechEngine.speak(result.replyText)
                    if (!app.securePrefs.isVoiceRepliesEnabled()) {
                        UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                    }
                }
            } finally {
                hudBusy = false
            }
        }
    }

    private fun triggerVoiceSession() {
        showHudWindow()
        pendingUpi = null
        needsAccessibility = false
        liveTranscript = "Listening..."
        hudReply = ""

        app.speechEngine.startListening(
            onPartial = { partial ->
                liveTranscript = partial
            },
            onResult = { transcript ->
                executeOverlayCommand(transcript)
            },
            onError = { err ->
                hudReply = err
            }
        )
    }

    override fun onDestroy() {
        UltronRuntimeState.setOverlayRunning(false)
        ScreenCaptureHelper.stopProjection()
        orbView?.let { runCatching { windowManager.removeView(it) } }
        hudView?.let { runCatching { windowManager.removeView(it) } }
        miniChatView?.let { runCatching { windowManager.removeView(it) } }
        orbView = null
        hudView = null
        miniChatView = null
        viewModelStore.clear()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "ultron_overlay_channel"
        private const val NOTIFICATION_ID = 4201
        const val ACTION_STOP = "com.ultron.ai.ACTION_STOP_OVERLAY"
        const val ACTION_GRANTED_PROJECTION = "com.ultron.ai.ACTION_GRANTED_PROJECTION"
        private const val EXTRA_RESULT_CODE = "extra_result_code"
        private const val EXTRA_PROJECTION_DATA = "extra_projection_data"
        private const val EXTRA_AUTO_ANALYZE = "extra_auto_analyze"

        fun start(context: Context) {
            val intent = Intent(context, UltronOverlayService::class.java)
            context.startForegroundService(intent)
        }

        fun startWithProjection(
            context: Context,
            resultCode: Int,
            projectionData: Intent,
            autoAnalyze: Boolean
        ) {
            val intent = Intent(context, UltronOverlayService::class.java).apply {
                action = ACTION_GRANTED_PROJECTION
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_PROJECTION_DATA, projectionData)
                putExtra(EXTRA_AUTO_ANALYZE, autoAnalyze)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, UltronOverlayService::class.java))
        }
    }
}

@Composable
private fun FloatingOrbBadge(
    hudOpen: Boolean,
    onTapOrb: () -> Unit,
    onTapCmd: () -> Unit,
    onTapViewScreen: () -> Unit,
    onTapMiniChat: () -> Unit,
    onDrag: (Float, Float) -> Unit
) {
    val coreState by UltronRuntimeState.coreState.collectAsState()
    val visionArmed by ScreenCaptureHelper.isArmed.collectAsState()
    val recentChats by MessagingReplyCache.recentEntries.collectAsState()
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.ai_core))
    val speed = when (coreState) {
        CoreActivityState.LISTENING,
        CoreActivityState.THINKING,
        CoreActivityState.SPEAKING -> 2.2f
        CoreActivityState.IDLE -> 1.0f
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(66.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xEE180B00), Color(0xE6000000))
                    )
                )
                .border(
                    width = if (coreState == CoreActivityState.IDLE) 1.5.dp else 2.2.dp,
                    brush = Brush.sweepGradient(listOf(UltronOrange, UltronGold, UltronOrange)),
                    shape = CircleShape
                )
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.x, dragAmount.y)
                    }
                }
                .clickable { onTapOrb() },
            contentAlignment = Alignment.Center
        ) {
            LottieAnimation(
                composition = composition,
                iterations = LottieConstants.IterateForever,
                speed = speed,
                modifier = Modifier.fillMaxSize(0.88f)
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onTapCmd() },
                shape = RoundedCornerShape(50),
                color = Color(0xE6080604),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (hudOpen) UltronGold else UltronOrange.copy(alpha = 0.75f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Terminal,
                        contentDescription = "Small Command Window",
                        tint = if (hudOpen) UltronGold else UltronOrange,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = "CMD",
                        color = if (hudOpen) UltronGold else UltronTextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onTapViewScreen() },
                shape = RoundedCornerShape(50),
                color = Color(0xE6080604),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (visionArmed) UltronGold else UltronOrange.copy(alpha = 0.75f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = "View Screen",
                        tint = if (visionArmed) UltronGold else UltronOrange,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = "VIEW",
                        color = if (visionArmed) UltronGold else UltronTextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onTapMiniChat() },
                shape = RoundedCornerShape(50),
                color = Color(0xE6080604),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (recentChats.isNotEmpty()) UltronGold else UltronOrange.copy(alpha = 0.75f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Chat,
                        contentDescription = "Mini Messenger Small Window",
                        tint = if (recentChats.isNotEmpty()) UltronGold else UltronOrange,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = if (recentChats.isNotEmpty()) "CHAT(${recentChats.size})" else "CHAT",
                        color = if (recentChats.isNotEmpty()) UltronGold else UltronTextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun TopHudCard(
    visible: Boolean,
    transcript: String,
    reply: String,
    commandInput: String,
    busy: Boolean,
    pendingUpi: UpiPaymentRequest?,
    needsAccessibility: Boolean,
    onCommandInputChange: (String) -> Unit,
    onSubmitCommand: () -> Unit,
    onMicCommand: () -> Unit,
    onViewScreen: () -> Unit,
    onOpenMiniChat: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onLaunchPopUpUpi: (UpiPaymentRequest) -> Unit,
    onQueueUpiReminder: (UpiPaymentRequest) -> Unit,
    onDrag: (Float, Float) -> Unit,
    onDismiss: () -> Unit
) {
    val coreState by UltronRuntimeState.coreState.collectAsState()
    val agentStepStatus by UltronRuntimeState.agentStepStatus.collectAsState()

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        Surface(
            modifier = Modifier.width(326.dp),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xF0070605),
            border = BorderStroke(1.3.dp, UltronOrange.copy(alpha = 0.85f)),
            shadowElevation = 14.dp
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                onDrag(dragAmount.x, dragAmount.y)
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DragIndicator,
                            contentDescription = "Drag",
                            tint = UltronTextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = UltronGold,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "SMALL CMD // ${coreState.name}",
                            color = UltronGold,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            letterSpacing = 1.sp
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onOpenMiniChat, modifier = Modifier.size(26.dp)) {
                            Icon(
                                imageVector = Icons.Default.Chat,
                                contentDescription = "Mini Messenger",
                                tint = UltronOrange,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        IconButton(onClick = onViewScreen, modifier = Modifier.size(26.dp)) {
                            Icon(
                                imageVector = Icons.Default.Visibility,
                                contentDescription = "View Screen",
                                tint = UltronGold,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(26.dp)) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close HUD",
                                tint = UltronTextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                if (transcript.isNotBlank()) {
                    Text(
                        text = "> $transcript",
                        color = UltronOrange,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val displayReply = agentStepStatus?.takeIf { it.isNotBlank() } ?: reply
                if (displayReply.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 140.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = displayReply,
                            color = if (!agentStepStatus.isNullOrBlank()) UltronGold else UltronTextPrimary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    }
                }

                if (needsAccessibility) {
                    Button(
                        onClick = onOpenAccessibility,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = UltronOrange,
                            contentColor = UltronBlack
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "ENABLE ULTRON TOUCH CONTROL",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (pendingUpi != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF140D04), RoundedCornerShape(10.dp))
                            .border(1.dp, UltronGold.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                            .padding(9.dp)
                    ) {
                        Column {
                            Text(
                                text = "UPI // ₹${String.format(Locale.US, "%.2f", pendingUpi.amountInr)} -> ${pendingUpi.contactName}",
                                color = UltronGold,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                            Text(
                                text = pendingUpi.upiId,
                                color = UltronTextMuted,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Button(
                                    onClick = { onLaunchPopUpUpi(pendingUpi) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = UltronOrange,
                                        contentColor = UltronBlack
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = " Pop-up Pay",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onQueueUpiReminder(pendingUpi) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    border = BorderStroke(1.dp, UltronGold),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = UltronGold),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.NotificationsActive,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = " Queue",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                // Compact Command Input Row (type OR voice anytime in small window)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = commandInput,
                        onValueChange = onCommandInputChange,
                        placeholder = {
                            Text(
                                text = "Any command (small window)...",
                                color = UltronTextMuted,
                                fontSize = 11.sp
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSubmitCommand() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = UltronGold,
                            unfocusedBorderColor = UltronOutline,
                            focusedTextColor = UltronTextPrimary,
                            unfocusedTextColor = UltronTextPrimary,
                            cursorColor = UltronGold,
                            focusedContainerColor = UltronSurface,
                            unfocusedContainerColor = UltronSurface
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onMicCommand,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(UltronSurface)
                            .border(1.dp, UltronGold, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Voice Command",
                            tint = UltronGold,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = onSubmitCommand,
                        enabled = commandInput.isNotBlank() && !busy,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (commandInput.isNotBlank() && !busy) UltronOrange else UltronSurface)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Run Command",
                            tint = if (commandInput.isNotBlank() && !busy) UltronBlack else UltronTextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniChatWindow(
    visible: Boolean,
    selectedApp: String,
    contactName: String,
    messageText: String,
    statusText: String,
    sending: Boolean,
    onSelectApp: (String) -> Unit,
    onContactChange: (String) -> Unit,
    onMessageChange: (String) -> Unit,
    onSelectRecentChat: (MessagingReplyEntry) -> Unit,
    onDictateMessage: () -> Unit,
    onSend: () -> Unit,
    onLaunchAppPopup: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onClose: () -> Unit
) {
    if (!visible) return
    val recentChats by MessagingReplyCache.recentEntries.collectAsState()
    val appChoices = listOf("Auto", "WhatsApp", "Instagram", "Telegram", "Messages", "Snapchat", "Messenger", "Discord")

    Surface(
        modifier = Modifier.width(312.dp),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xF0070605),
        border = BorderStroke(1.3.dp, UltronGold.copy(alpha = 0.85f)),
        shadowElevation = 14.dp
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Draggable Title Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onDrag(dragAmount.x, dragAmount.y)
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DragIndicator,
                        contentDescription = "Drag",
                        tint = UltronTextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Icon(
                        imageVector = Icons.Default.Chat,
                        contentDescription = null,
                        tint = UltronGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "MINI MESSENGER",
                        color = UltronGold,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 1.1.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onLaunchAppPopup, modifier = Modifier.size(26.dp)) {
                        Icon(
                            imageVector = Icons.Default.OpenInNew,
                            contentDescription = "Pop-up Messaging App",
                            tint = UltronOrange,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(26.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Mini Messenger",
                            tint = UltronTextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Target app selector chips (All Messaging Apps)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                items(appChoices, key = { it }) { appItem ->
                    val isSel = selectedApp.equals(appItem, ignoreCase = true)
                    FilterChip(
                        selected = isSel,
                        onClick = { onSelectApp(appItem) },
                        label = {
                            Text(
                                text = appItem,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = UltronOrange,
                            selectedLabelColor = UltronBlack,
                            containerColor = UltronSurface,
                            labelColor = UltronTextMuted
                        )
                    )
                }
            }

            if (recentChats.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(recentChats, key = { it.key }) { chat ->
                        val label = chat.conversationTitle.ifBlank { chat.senderTitle }
                        val selected = contactName.equals(label, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectRecentChat(chat) },
                            label = {
                                Text(
                                    text = "[${chat.appTag}] ${label.take(16)}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = UltronGold,
                                selectedLabelColor = UltronBlack,
                                containerColor = UltronSurface,
                                labelColor = UltronTextPrimary
                            )
                        )
                    }
                }
            }

            OutlinedTextField(
                value = contactName,
                onValueChange = onContactChange,
                placeholder = { Text("Friend / username...", color = UltronTextMuted, fontSize = 12.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = UltronGold,
                    unfocusedBorderColor = UltronOutline,
                    focusedTextColor = UltronTextPrimary,
                    unfocusedTextColor = UltronTextPrimary,
                    cursorColor = UltronGold,
                    focusedContainerColor = UltronSurface,
                    unfocusedContainerColor = UltronSurface
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = messageText,
                    onValueChange = onMessageChange,
                    placeholder = { Text("Message...", color = UltronTextMuted, fontSize = 12.sp) },
                    maxLines = 2,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = UltronOrange,
                        unfocusedBorderColor = UltronOutline,
                        focusedTextColor = UltronTextPrimary,
                        unfocusedTextColor = UltronTextPrimary,
                        cursorColor = UltronGold,
                        focusedContainerColor = UltronSurface,
                        unfocusedContainerColor = UltronSurface
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = onDictateMessage,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(UltronSurface)
                        .border(1.dp, UltronOrange, CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = "Dictate Message",
                        tint = UltronGold,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (statusText.isNotBlank()) {
                Text(
                    text = statusText,
                    color = UltronGold,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onSend,
                    enabled = !sending,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = UltronOrange,
                        contentColor = UltronBlack
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (sending) "SENDING" else "SEND",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedButton(
                    onClick = onLaunchAppPopup,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, UltronGold),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = UltronGold),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "POP-UP APP",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
