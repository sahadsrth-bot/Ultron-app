package com.ultron.ai.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import com.ultron.ai.R
import com.ultron.ai.core.CoreActivityState
import com.ultron.ai.data.local.ChatMessageEntity
import com.ultron.ai.data.local.QueuedPaymentEntity
import com.ultron.ai.data.prefs.SecureSettingsSnapshot
import com.ultron.ai.data.remote.BatterySnapshot
import com.ultron.ai.data.remote.DigiGoldQuote
import com.ultron.ai.data.remote.WeatherSnapshot
import com.ultron.ai.launcher.DockAppItem
import com.ultron.ai.launcher.DockSlotType
import com.ultron.ai.ui.theme.UltronBlack
import com.ultron.ai.ui.theme.UltronCrimson
import com.ultron.ai.ui.theme.UltronGold
import com.ultron.ai.ui.theme.UltronOrange
import com.ultron.ai.ui.theme.UltronOutline
import com.ultron.ai.ui.theme.UltronSurface
import com.ultron.ai.ui.theme.UltronSurfaceElevated
import com.ultron.ai.ui.theme.UltronTextMuted
import com.ultron.ai.ui.theme.UltronTextPrimary
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class CoreTouchRipple(
    val x: Float,
    val y: Float,
    val createdAtMs: Long
)

@Composable
fun CoreScreen(
    coreState: CoreActivityState,
    overlayRunning: Boolean,
    settings: SecureSettingsSnapshot,
    digiGoldQuote: DigiGoldQuote?,
    weather: WeatherSnapshot?,
    battery: BatterySnapshot,
    dockItems: List<DockAppItem>,
    messages: List<ChatMessageEntity>,
    queuedPayments: List<QueuedPaymentEntity>,
    partialTranscript: String,
    agentStepStatus: String?,
    onSendCommand: (String) -> Unit,
    onStartVoice: () -> Unit,
    onStopVoice: () -> Unit,
    onClearChat: () -> Unit,
    onToggleOverlay: () -> Unit,
    onRefreshDigiGold: () -> Unit,
    onRefreshWeather: () -> Unit,
    onLaunchDockItem: (DockAppItem) -> Unit,
    onOpenAppDrawer: () -> Unit,
    onExecuteQueued: (QueuedPaymentEntity) -> Unit,
    onDismissQueued: (Long) -> Unit
) {
    var inputText by remember { mutableStateOf("") }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var frameClockMs by remember { mutableLongStateOf(0L) }
    val ripples = remember { mutableStateListOf<CoreTouchRipple>() }
    var dockDragAccum by remember { mutableFloatStateOf(0f) }

    val listState = rememberLazyListState()
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.ai_core))
    val lottieSpeed = when (coreState) {
        CoreActivityState.LISTENING,
        CoreActivityState.THINKING,
        CoreActivityState.SPEAKING -> 2.2f
        CoreActivityState.IDLE -> 1.0f
    }

    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(15000L)
        }
    }

    LaunchedEffect(ripples.size) {
        while (ripples.isNotEmpty()) {
            withFrameMillis { ms ->
                frameClockMs = ms
                ripples.removeAll { ms - it.createdAtMs > 750L }
            }
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    val timeStr = remember(nowMillis) {
        SimpleDateFormat("HH:mm", Locale.US).format(Date(nowMillis))
    }
    val dateStr = remember(nowMillis) {
        SimpleDateFormat("EEE, dd MMM", Locale.US).format(Date(nowMillis)).uppercase(Locale.US)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(UltronBlack)
            .padding(horizontal = 14.dp)
    ) {
        // 1. Launcher Header: Time, Core State, Overlay Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = timeStr,
                        color = UltronGold,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp
                    )
                    Text(
                        text = dateStr,
                        color = UltronTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
                Text(
                    text = "ULTRON OS // ${if (settings.hasGeminiKey) "ONLINE" else "SET API KEY"}",
                    color = if (settings.hasGeminiKey) UltronOrange else UltronCrimson,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 1.2.sp
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = onToggleOverlay,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    border = BorderStroke(1.dp, if (overlayRunning) UltronGold else UltronOutline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (overlayRunning) Color(0xFF221300) else Color.Transparent,
                        contentColor = if (overlayRunning) UltronGold else UltronTextMuted
                    )
                ) {
                    Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (overlayRunning) "ORB ON" else "ORB OFF",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }
                if (messages.isNotEmpty()) {
                    IconButton(onClick = onClearChat, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = "Clear Chat",
                            tint = UltronTextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // 2. Quick HUD Status Strip (FamPay, DigiGold, Weather, Battery)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HudStatusPill(
                label = "UPI BAL",
                value = settings.famPayBalanceInr?.let {
                    "₹${String.format(Locale.US, "%,.0f", it)}"
                } ?: "NO ALERT",
                accent = UltronGold
            )
            HudStatusPill(
                label = "24K GOLD",
                value = digiGoldQuote?.let {
                    "₹${String.format(Locale.US, "%,.0f", it.ratePerGramInr)}/g"
                } ?: "SYNC",
                accent = UltronOrange,
                onClick = onRefreshDigiGold
            )
            HudStatusPill(
                label = "WEATHER",
                value = weather?.let {
                    "${it.tempCelsius.toInt()}°C ${it.conditionLabel}"
                } ?: "SYNC",
                accent = UltronGold,
                leadingIcon = Icons.Default.Cloud,
                onClick = onRefreshWeather
            )
            HudStatusPill(
                label = "POWER",
                value = "${battery.percent}%",
                accent = if (battery.percent <= 20) UltronCrimson else UltronOrange,
                leadingIcon = if (battery.isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd
            )
        }

        // 3. Central Glowing Holographic Core (Tap to activate Voice + 2.2x Speed + Golden Touch Ripples)
        val isActiveVoice = coreState == CoreActivityState.LISTENING ||
            coreState == CoreActivityState.THINKING ||
            coreState == CoreActivityState.SPEAKING

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(196.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    if (isActiveVoice) Color(0x55FFB300) else Color(0x33FF6D00),
                                    Color.Transparent
                                )
                            )
                        )
                        .pointerInput(isActiveVoice) {
                            detectTapGestures { offset ->
                                ripples.add(
                                    CoreTouchRipple(
                                        x = offset.x,
                                        y = offset.y,
                                        createdAtMs = if (frameClockMs > 0L) frameClockMs else android.os.SystemClock.uptimeMillis()
                                    )
                                )
                                if (isActiveVoice) onStopVoice() else onStartVoice()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    LottieAnimation(
                        composition = composition,
                        iterations = LottieConstants.IterateForever,
                        speed = lottieSpeed,
                        modifier = Modifier.fillMaxSize(0.94f)
                    )

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val now = frameClockMs
                        ripples.forEach { ripple ->
                            val age = (now - ripple.createdAtMs).coerceAtLeast(0L)
                            val frac = (age / 750f).coerceIn(0f, 1f)
                            val radius = 16f + (size.minDimension * 0.48f * frac)
                            val alpha = (1f - frac) * 0.9f
                            drawCircle(
                                color = UltronGold.copy(alpha = alpha),
                                radius = radius,
                                center = Offset(ripple.x, ripple.y),
                                style = Stroke(width = 5f * (1f - frac * 0.6f))
                            )
                            if (frac > 0.14f) {
                                val innerFrac = ((frac - 0.14f) / 0.86f).coerceIn(0f, 1f)
                                drawCircle(
                                    color = UltronOrange.copy(alpha = (1f - innerFrac) * 0.7f),
                                    radius = radius * 0.66f,
                                    center = Offset(ripple.x, ripple.y),
                                    style = Stroke(width = 3f)
                                )
                            }
                        }
                    }
                }

                Text(
                    text = when {
                        !agentStepStatus.isNullOrBlank() -> agentStepStatus
                        partialTranscript.isNotBlank() -> "VOICE // $partialTranscript"
                        coreState == CoreActivityState.LISTENING -> "LISTENING // 2.2x CORE"
                        coreState == CoreActivityState.THINKING -> "PROCESSING // 2.2x CORE"
                        coreState == CoreActivityState.SPEAKING -> "SPEAKING // 2.2x CORE"
                        else -> "TAP CORE TO SPEAK • 1.0x IDLE"
                    },
                    color = if (isActiveVoice) UltronGold else UltronTextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Queued UPI Payments from Overlay
        if (queuedPayments.isNotEmpty()) {
            queuedPayments.forEach { item ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF1A0E00),
                    border = BorderStroke(1.dp, UltronGold.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "QUEUED: ₹${String.format(Locale.US, "%.0f", item.amountInr)} -> ${item.contactName}",
                            color = UltronGold,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { onExecuteQueued(item) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = UltronOrange, contentColor = UltronBlack)
                            ) {
                                Text("PAY", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { onDismissQueued(item.id) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                border = BorderStroke(1.dp, UltronOutline)
                            ) {
                                Text("DROP", fontSize = 10.sp, color = UltronTextMuted)
                            }
                        }
                    }
                }
            }
        }

        // 4. Compact AI Conversation Feed
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = UltronSurface,
                        border = BorderStroke(1.dp, UltronOutline)
                    ) {
                        Text(
                            text = "Tap the core or type below: \"Check my UPI balance\", \"What's my DigiGold worth?\", or \"Pay 100 to Rahul via PhonePe\".",
                            color = UltronTextMuted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            } else {
                items(messages, key = { it.id }) { msg ->
                    val isUser = msg.role == "user"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(0.88f),
                            shape = RoundedCornerShape(10.dp),
                            color = if (isUser) Color(0xFF1F1000) else UltronSurfaceElevated,
                            border = BorderStroke(
                                1.dp,
                                if (isUser) UltronOrange.copy(alpha = 0.6f) else UltronGold.copy(alpha = 0.35f)
                            )
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                Text(
                                    text = if (isUser) "YOU" else "ULTRON",
                                    color = if (isUser) UltronOrange else UltronGold,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp
                                )
                                Text(
                                    text = msg.text,
                                    color = UltronTextPrimary,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Command Input Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("Command Ultron...", color = UltronTextMuted, fontSize = 12.sp) },
                singleLine = true,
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
                onClick = {
                    if (inputText.isNotBlank()) {
                        onSendCommand(inputText)
                        inputText = ""
                    }
                },
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(UltronSurfaceElevated)
                    .border(1.dp, UltronOutline, RoundedCornerShape(10.dp))
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = UltronGold, modifier = Modifier.size(18.dp))
            }
            IconButton(
                onClick = { if (isActiveVoice) onStopVoice() else onStartVoice() },
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            if (isActiveVoice) listOf(UltronCrimson, UltronOrange)
                            else listOf(UltronOrange, UltronGold)
                        )
                    )
            ) {
                Icon(
                    imageVector = if (isActiveVoice) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = "Voice",
                    tint = UltronBlack,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // 5. Swipe-Up Handle + Favorites Dock (Phone, Messages, FamPay, CODM, Camera)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 6.dp)
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (dockDragAccum < -45f) onOpenAppDrawer()
                            dockDragAccum = 0f
                        },
                        onDragCancel = { dockDragAccum = 0f },
                        onVerticalDrag = { _, dragAmount ->
                            dockDragAccum += dragAmount
                        }
                    )
                },
            shape = RoundedCornerShape(16.dp),
            color = UltronSurface,
            border = BorderStroke(1.dp, UltronOutline)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenAppDrawer() }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = "Open App Drawer",
                        tint = UltronGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "SWIPE UP FOR APPS",
                        color = UltronTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.4.sp
                    )
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    dockItems.forEach { item ->
                        DockSlotButton(
                            item = item,
                            onClick = { onLaunchDockItem(item) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HudStatusPill(
    label: String,
    value: String,
    accent: Color,
    leadingIcon: ImageVector? = null,
    onClick: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = UltronSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        modifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = label,
                color = UltronTextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp
            )
            Text(
                text = value,
                color = accent,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun DockSlotButton(
    item: DockAppItem,
    onClick: () -> Unit
) {
    val fallbackIcon = when (item.slot) {
        DockSlotType.PHONE -> Icons.Default.Call
        DockSlotType.MESSAGES -> Icons.Default.Sms
        DockSlotType.UPI -> Icons.Default.AccountBalanceWallet
        DockSlotType.CODM -> Icons.Default.SportsEsports
        DockSlotType.CAMERA -> Icons.Default.CameraAlt
    }

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.size(42.dp),
            shape = RoundedCornerShape(12.dp),
            color = UltronSurfaceElevated,
            border = BorderStroke(1.dp, UltronOrange.copy(alpha = 0.65f))
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(6.dp)) {
                if (item.icon != null) {
                    Image(
                        bitmap = item.icon,
                        contentDescription = item.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = fallbackIcon,
                        contentDescription = item.title,
                        tint = UltronGold,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = item.title,
            color = UltronTextMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            maxLines = 1
        )
    }
}
