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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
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
import com.ultron.ai.core.CoreActivityState
import com.ultron.ai.core.UltronRuntimeState
import com.ultron.ai.core.UpiPaymentRequest
import com.ultron.ai.data.local.QueuedPaymentEntity
import com.ultron.ai.payments.UpiPaymentLauncher
import com.ultron.ai.ui.theme.UltronBlack
import com.ultron.ai.ui.theme.UltronGold
import com.ultron.ai.ui.theme.UltronOrange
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
    private lateinit var orbParams: WindowManager.LayoutParams
    private lateinit var hudParams: WindowManager.LayoutParams

    private var hudVisible by mutableStateOf(false)
    private var liveTranscript by mutableStateOf("")
    private var hudReply by mutableStateOf("")
    private var pendingUpi by mutableStateOf<UpiPaymentRequest?>(null)

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        app = application as UltronApp
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        startForegroundWithChannel(includeMediaProjection = false)
        attachOrbOverlay()
        attachHudOverlay()
        UltronRuntimeState.setOverlayRunning(true)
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
                        onTapOrb = { triggerVoiceSession() },
                        onTapViewScreen = { handleViewScreenTap() },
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
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 72
        }

        hudView = ComposeView(this).apply {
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
                        pendingUpi = pendingUpi,
                        onViewScreen = { handleViewScreenTap() },
                        onLaunchPopUpUpi = { req ->
                            pendingUpi = null
                            UpiPaymentLauncher.launchUpiIntent(
                                context = this@UltronOverlayService,
                                request = req,
                                preferPopUpWindow = true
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
                        onDismiss = {
                            hudVisible = false
                            pendingUpi = null
                            app.speechEngine.cancelListening()
                            app.speechEngine.stopSpeaking()
                        }
                    )
                }
            }
        }

        runCatching { windowManager.addView(hudView, hudParams) }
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
                hudVisible = false
                delay(120)
            }
            UltronRuntimeState.setCoreState(CoreActivityState.THINKING)
            val frameBase64 = ScreenCaptureHelper.captureFrameBase64()
            hudVisible = true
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

    private fun triggerVoiceSession() {
        hudVisible = true
        pendingUpi = null
        liveTranscript = "Listening..."
        hudReply = ""

        app.speechEngine.startListening(
            onPartial = { partial ->
                liveTranscript = partial
            },
            onResult = { transcript ->
                liveTranscript = transcript
                hudReply = "Processing directive..."
                lifecycleScope.launch {
                    val result = app.geminiClient.processUserTurn(transcript)
                    hudReply = result.replyText
                    pendingUpi = result.pendingUpiRequest
                    UltronRuntimeState.setOverlayExchange(transcript, result.replyText)
                    if (result.requestScreenVisionConsent) {
                        ScreenVisionConsentActivity.launch(this@UltronOverlayService, autoAnalyze = true)
                    }
                    if (result.isError) {
                        UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                    } else {
                        app.speechEngine.speak(result.replyText)
                    }
                }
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
        orbView = null
        hudView = null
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
    onTapOrb: () -> Unit,
    onTapViewScreen: () -> Unit,
    onDrag: (Float, Float) -> Unit
) {
    val coreState by UltronRuntimeState.coreState.collectAsState()
    val visionArmed by ScreenCaptureHelper.isArmed.collectAsState()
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
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Visibility,
                    contentDescription = "View Screen",
                    tint = if (visionArmed) UltronGold else UltronOrange,
                    modifier = Modifier.size(12.dp)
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
    }
}

@Composable
private fun TopHudCard(
    visible: Boolean,
    transcript: String,
    reply: String,
    pendingUpi: UpiPaymentRequest?,
    onViewScreen: () -> Unit,
    onLaunchPopUpUpi: (UpiPaymentRequest) -> Unit,
    onQueueUpiReminder: (UpiPaymentRequest) -> Unit,
    onDismiss: () -> Unit
) {
    val coreState by UltronRuntimeState.coreState.collectAsState()

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 14.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xEB070605),
            border = BorderStroke(1.2.dp, UltronOrange.copy(alpha = 0.78f)),
            shadowElevation = 12.dp
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = UltronGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "ULTRON // ${coreState.name}",
                            color = UltronGold,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            letterSpacing = 1.4.sp
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onViewScreen() },
                            color = Color(0xFF1A0F00),
                            border = BorderStroke(1.dp, UltronGold.copy(alpha = 0.6f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Visibility,
                                    contentDescription = "View Screen",
                                    tint = UltronGold,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "View Screen",
                                    color = UltronGold,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close HUD",
                                tint = UltronTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (transcript.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "> $transcript",
                        color = UltronOrange,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                }

                if (reply.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = reply,
                        color = UltronTextPrimary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                }

                if (pendingUpi != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF140D04), RoundedCornerShape(10.dp))
                            .border(1.dp, UltronGold.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    ) {
                        Column {
                            Text(
                                text = "UPI DISPATCH // ₹${String.format(Locale.US, "%.2f", pendingUpi.amountInr)} -> ${pendingUpi.contactName}",
                                color = UltronGold,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Text(
                                text = "${pendingUpi.upiId} • Launch FamPay in pop-up window or queue reminder?",
                                color = UltronTextMuted,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { onLaunchPopUpUpi(pendingUpi) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = UltronOrange,
                                        contentColor = UltronBlack
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = " Pop-up FamPay",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onQueueUpiReminder(pendingUpi) },
                                    border = BorderStroke(1.dp, UltronGold),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = UltronGold),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.NotificationsActive,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = " Queue Reminder",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
