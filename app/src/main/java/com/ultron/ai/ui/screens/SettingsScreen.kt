package com.ultron.ai.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ultron.ai.data.prefs.SecureSettingsSnapshot
import com.ultron.ai.data.remote.DigiGoldQuote
import com.ultron.ai.ui.theme.UltronBlack
import com.ultron.ai.ui.theme.UltronCrimson
import com.ultron.ai.ui.theme.UltronGold
import com.ultron.ai.ui.theme.UltronOrange
import com.ultron.ai.ui.theme.UltronOutline
import com.ultron.ai.ui.theme.UltronSurface
import com.ultron.ai.ui.theme.UltronTextMuted
import com.ultron.ai.ui.theme.UltronTextPrimary
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: SecureSettingsSnapshot,
    digiGoldQuote: DigiGoldQuote?,
    digiGoldLoading: Boolean,
    digiGoldError: String?,
    overlayPermissionGranted: Boolean,
    notificationListenerEnabled: Boolean,
    overlayRunning: Boolean,
    screenVisionArmed: Boolean,
    isDefaultHomeLauncher: Boolean,
    onSaveGeminiKey: (String) -> Unit,
    onSaveGoldKey: (String) -> Unit,
    onSaveDigiGoldGrams: (String) -> Unit,
    onRefreshDigiGold: () -> Unit,
    onToggleVoiceReplies: (Boolean) -> Unit,
    onOpenWallpaperPicker: () -> Unit,
    onToggleOverlayService: () -> Unit,
    onArmScreenVision: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onOpenDefaultHomeSettings: () -> Unit
) {
    var geminiKeyInput by remember { mutableStateOf("") }
    var showGeminiKey by remember { mutableStateOf(false) }
    var goldKeyInput by remember { mutableStateOf("") }
    var gramsInput by remember(settings.digiGoldGrams) {
        mutableStateOf(
            if (settings.digiGoldGrams > 0.0) String.format(Locale.US, "%.4f", settings.digiGoldGrams)
            else ""
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(UltronBlack)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Settings, contentDescription = null, tint = UltronGold)
            Text(
                text = "SYSTEM VAULT & HUD CONFIG",
                color = UltronGold,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                letterSpacing = 1.5.sp
            )
        }

        // Section 1: Encrypted Gemini Key
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = UltronSurface,
            border = BorderStroke(1.dp, UltronOutline)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = UltronOrange)
                    Text(
                        text = "GEMINI 3.5 FLASH LITE API KEY",
                        color = UltronGold,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
                Text(
                    text = if (settings.hasGeminiKey) "Status: Key encrypted & stored in Android Keystore."
                    else "Status: Not configured. Paste your Gemini API key below.",
                    color = if (settings.hasGeminiKey) UltronGold else UltronCrimson,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = geminiKeyInput,
                    onValueChange = { geminiKeyInput = it },
                    placeholder = { Text("Paste Gemini API key (AIza...)", color = UltronTextMuted, fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = if (showGeminiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showGeminiKey = !showGeminiKey }) {
                            Icon(
                                imageVector = if (showGeminiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle key visibility",
                                tint = UltronTextMuted
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = UltronOrange,
                        unfocusedBorderColor = UltronOutline,
                        focusedTextColor = UltronTextPrimary,
                        unfocusedTextColor = UltronTextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (geminiKeyInput.isNotBlank()) {
                            onSaveGeminiKey(geminiKeyInput)
                            geminiKeyInput = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = UltronOrange, contentColor = UltronBlack),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("ENCRYPT & SAVE KEY", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Section 2: DigiGold Live Tracker
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = UltronSurface,
            border = BorderStroke(1.dp, UltronOutline)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "DIGIGOLD 24K PORTFOLIO",
                        color = UltronGold,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    IconButton(onClick = onRefreshDigiGold) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh Gold Rate", tint = UltronOrange)
                    }
                }

                if (digiGoldLoading) {
                    Text("Fetching live 24K INR/g rate...", color = UltronTextMuted, fontSize = 12.sp)
                } else if (digiGoldQuote != null) {
                    Text(
                        text = "Live 24K Rate: ₹${String.format(Locale.US, "%,.2f", digiGoldQuote.ratePerGramInr)} / gram\n" +
                            "Portfolio Value (${String.format(Locale.US, "%.4f", digiGoldQuote.userGrams)} g): ₹${String.format(Locale.US, "%,.2f", digiGoldQuote.totalValueInr)}\n" +
                            "Source: ${digiGoldQuote.source}",
                        color = UltronTextPrimary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                } else if (digiGoldError != null) {
                    Text("Rate error: $digiGoldError", color = UltronCrimson, fontSize = 12.sp)
                }

                OutlinedTextField(
                    value = gramsInput,
                    onValueChange = { gramsInput = it },
                    label = { Text("Your 24K DigiGold Holdings (grams)", color = UltronTextMuted, fontSize = 12.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = UltronOrange,
                        unfocusedBorderColor = UltronOutline,
                        focusedTextColor = UltronTextPrimary,
                        unfocusedTextColor = UltronTextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = goldKeyInput,
                    onValueChange = { goldKeyInput = it },
                    label = { Text("Optional GoldAPI.io Key (leave blank for free keyless)", color = UltronTextMuted, fontSize = 11.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = UltronOrange,
                        unfocusedBorderColor = UltronOutline,
                        focusedTextColor = UltronTextPrimary,
                        unfocusedTextColor = UltronTextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onSaveDigiGoldGrams(gramsInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = UltronOrange, contentColor = UltronBlack),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("SAVE GRAMS", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { onSaveGoldKey(goldKeyInput) },
                        border = BorderStroke(1.dp, UltronGold),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("SAVE GOLD KEY", color = UltronGold, fontSize = 12.sp)
                    }
                }
            }
        }

        // Section 3: Holographic Wallpaper, Overlay, Notification Listener & TTS
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = UltronSurface,
            border = BorderStroke(1.dp, UltronOutline)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "ANDROID SYSTEM MODULES",
                    color = UltronGold,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Deep Authoritative Voice (TTS)", color = UltronTextPrimary, fontSize = 14.sp)
                        Text("Speak Ultron replies aloud", color = UltronTextMuted, fontSize = 11.sp)
                    }
                    Switch(
                        checked = settings.voiceRepliesEnabled,
                        onCheckedChange = onToggleVoiceReplies,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = UltronBlack,
                            checkedTrackColor = UltronOrange
                        )
                    )
                }

                Button(
                    onClick = onOpenWallpaperPicker,
                    colors = ButtonDefaults.buttonColors(containerColor = UltronOrange, contentColor = UltronBlack),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Wallpaper, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("ACTIVATE HOLOGRAPHIC WALLPAPER", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onToggleOverlayService,
                    border = BorderStroke(1.dp, if (overlayPermissionGranted) UltronGold else UltronOrange),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Layers, contentDescription = null, tint = UltronGold)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when {
                            !overlayPermissionGranted -> "GRANT FLOATING OVERLAY PERMISSION"
                            overlayRunning -> "STOP FLOATING ORB SERVICE"
                            else -> "START FLOATING ORB OVER GAMES & APPS"
                        },
                        color = UltronGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                OutlinedButton(
                    onClick = onOpenNotificationAccess,
                    border = BorderStroke(1.dp, if (notificationListenerEnabled) UltronGold else UltronOutline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = UltronOrange)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (notificationListenerEnabled) "FAMPAY TELEMETRY ACTIVE (CONFIGURE)"
                        else "ENABLE FAMPAY & BANK NOTIFICATION ACCESS",
                        color = UltronTextPrimary,
                        fontSize = 12.sp
                    )
                }

                OutlinedButton(
                    onClick = onArmScreenVision,
                    border = BorderStroke(1.dp, if (screenVisionArmed) UltronGold else UltronOutline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Visibility, contentDescription = null, tint = UltronGold)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (screenVisionArmed) "SCREEN VISION ARMED (TAP VIEW ON ORB)"
                        else "ARM SCREEN VISION (MEDIA PROJECTION)",
                        color = UltronGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                OutlinedButton(
                    onClick = onOpenDefaultHomeSettings,
                    border = BorderStroke(1.dp, if (isDefaultHomeLauncher) UltronGold else UltronOrange),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Home, contentDescription = null, tint = UltronGold)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isDefaultHomeLauncher) "DEFAULT HOME LAUNCHER ACTIVE"
                        else "SET ULTRON AS DEFAULT HOME LAUNCHER",
                        color = UltronGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
