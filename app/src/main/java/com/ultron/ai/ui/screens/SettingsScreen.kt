package com.ultron.ai.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import com.ultron.ai.data.prefs.SecurePrefsManager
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
import com.ultron.ai.voice.GeminiTtsClient
import com.ultron.ai.voice.UltronVoiceLanguage
import com.ultron.ai.voice.UltronVoiceOption
import java.util.Locale
import kotlin.math.abs

@Composable
fun SettingsScreen(
    settings: SecureSettingsSnapshot,
    availableVoices: List<UltronVoiceOption>,
    digiGoldQuote: DigiGoldQuote?,
    digiGoldLoading: Boolean,
    digiGoldError: String?,
    overlayPermissionGranted: Boolean,
    notificationListenerEnabled: Boolean,
    overlayRunning: Boolean,
    screenVisionArmed: Boolean,
    accessibilityEnabled: Boolean,
    isDefaultHomeLauncher: Boolean,
    onSaveGeminiKey: (String) -> Unit,
    onSaveGoldKey: (String) -> Unit,
    onSaveDigiGoldGrams: (String) -> Unit,
    onRefreshDigiGold: () -> Unit,
    onToggleVoiceReplies: (Boolean) -> Unit,
    onToggleGeminiTts: (Boolean) -> Unit,
    onSelectVoiceLanguageMode: (String) -> Unit,
    onSelectGeminiVoice: (String, String) -> Unit,
    onPreviewLanguageVoice: (UltronVoiceLanguage) -> Unit,
    onSelectVoice: (String) -> Unit,
    onVoicePitchChange: (Float) -> Unit,
    onVoiceSpeedChange: (Float) -> Unit,
    onApplyVoicePreset: (Float, Float) -> Unit,
    onPreviewVoice: () -> Unit,
    onRefreshVoices: () -> Unit,
    onOpenWallpaperPicker: () -> Unit,
    onToggleOverlayService: () -> Unit,
    onArmScreenVision: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onOpenDefaultHomeSettings: () -> Unit
) {
    var geminiKeyInput by remember { mutableStateOf("") }
    var showGeminiKey by remember { mutableStateOf(false) }
    var activeVoiceSlot by remember { mutableStateOf(SecurePrefsManager.LANG_EN) }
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

        // Section 3: Ultron Voice Synthesis & Calibration
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = UltronSurface,
            border = BorderStroke(1.dp, UltronOutline)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = UltronOrange)
                        Text(
                            text = "ULTRON VOICE SYNTHESIS",
                            color = UltronGold,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                    IconButton(onClick = onRefreshVoices) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh TTS Voices", tint = UltronOrange)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Voice Replies (TTS)", color = UltronTextPrimary, fontSize = 14.sp)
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

                // Gemini Multilingual Neural Voices (All 30 Prebuilt Voices)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = UltronBlack,
                    border = BorderStroke(1.dp, if (settings.hasGeminiKey) UltronGold else UltronOutline)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "GEMINI NEURAL VOICES (${GeminiTtsClient.ALL_GEMINI_VOICES.size} VOICES)",
                                    color = UltronGold,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = if (settings.hasGeminiKey) {
                                        "Status: Active via encrypted Gemini key (EN / HI / GU)"
                                    } else {
                                        "Status: Save Gemini API key above to enable neural voices"
                                    },
                                    color = if (settings.hasGeminiKey) UltronGold else UltronTextMuted,
                                    fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = settings.geminiTtsEnabled,
                                onCheckedChange = onToggleGeminiTts,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = UltronBlack,
                                    checkedTrackColor = UltronOrange
                                )
                            )
                        }

                        Text(
                            text = "LANGUAGE ROUTING MODE",
                            color = UltronTextMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val modes = listOf(
                                SecurePrefsManager.LANG_AUTO to "Auto Detect",
                                SecurePrefsManager.LANG_EN to "English",
                                SecurePrefsManager.LANG_HI to "Hindi",
                                SecurePrefsManager.LANG_GU to "Gujarati"
                            )
                            items(modes, key = { it.first }) { (modeKey, modeLabel) ->
                                FilterChip(
                                    selected = settings.voiceLanguageMode == modeKey,
                                    onClick = { onSelectVoiceLanguageMode(modeKey) },
                                    label = {
                                        Text(
                                            text = modeLabel,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = UltronOrange,
                                        selectedLabelColor = UltronBlack,
                                        containerColor = UltronSurface,
                                        labelColor = UltronTextPrimary
                                    )
                                )
                            }
                        }

                        Text(
                            text = "ASSIGN VOICE FOR LANGUAGE SLOT",
                            color = UltronTextMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val slots = listOf(
                                SecurePrefsManager.LANG_EN to "EN: ${settings.geminiVoiceEn}",
                                SecurePrefsManager.LANG_HI to "HI: ${settings.geminiVoiceHi}",
                                SecurePrefsManager.LANG_GU to "GU: ${settings.geminiVoiceGu}",
                                "all" to "Apply All"
                            )
                            items(slots, key = { it.first }) { (slotKey, slotLabel) ->
                                FilterChip(
                                    selected = activeVoiceSlot == slotKey,
                                    onClick = { activeVoiceSlot = slotKey },
                                    label = {
                                        Text(
                                            text = slotLabel,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp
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

                        val currentSlotVoice = when (activeVoiceSlot) {
                            SecurePrefsManager.LANG_HI -> settings.geminiVoiceHi
                            SecurePrefsManager.LANG_GU -> settings.geminiVoiceGu
                            SecurePrefsManager.LANG_EN -> settings.geminiVoiceEn
                            else -> if (
                                settings.geminiVoiceEn == settings.geminiVoiceHi &&
                                settings.geminiVoiceEn == settings.geminiVoiceGu
                            ) settings.geminiVoiceEn else ""
                        }

                        val recLangKey = when (activeVoiceSlot) {
                            SecurePrefsManager.LANG_HI -> SecurePrefsManager.LANG_HI
                            SecurePrefsManager.LANG_GU -> SecurePrefsManager.LANG_GU
                            else -> SecurePrefsManager.LANG_EN
                        }
                        val recommendedList = GeminiTtsClient.RECOMMENDED_VOICES_BY_LANG[recLangKey].orEmpty()
                        val recommendedLabel = when (recLangKey) {
                            SecurePrefsManager.LANG_HI -> "RECOMMENDED FOR HINDI"
                            SecurePrefsManager.LANG_GU -> "RECOMMENDED FOR GUJARATI"
                            else -> "RECOMMENDED FOR ENGLISH"
                        }

                        Text(
                            text = recommendedLabel,
                            color = UltronGold,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(recommendedList, key = { it.voiceName }) { rec ->
                                val isSelected = currentSlotVoice == rec.voiceName
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { onSelectGeminiVoice(activeVoiceSlot, rec.voiceName) },
                                    label = {
                                        Text(
                                            text = "★ ${rec.voiceName} (${rec.badge})",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = UltronGold,
                                        selectedLabelColor = UltronBlack,
                                        containerColor = UltronSurface,
                                        labelColor = UltronGold
                                    )
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                onSelectGeminiVoice(SecurePrefsManager.LANG_EN, SecurePrefsManager.DEFAULT_GEMINI_VOICE_EN)
                                onSelectGeminiVoice(SecurePrefsManager.LANG_HI, SecurePrefsManager.DEFAULT_GEMINI_VOICE_HI)
                                onSelectGeminiVoice(SecurePrefsManager.LANG_GU, SecurePrefsManager.DEFAULT_GEMINI_VOICE_GU)
                            },
                            border = BorderStroke(1.dp, UltronGold.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "APPLY BEST: EN Charon • HI Orus • GU Sadaltager",
                                color = UltronGold,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Text(
                            text = "ALL 30 GEMINI VOICES (TAP TO SELECT & PREVIEW)",
                            color = UltronTextMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(GeminiTtsClient.ALL_GEMINI_VOICES, key = { it.name }) { voice ->
                                val isSelected = currentSlotVoice == voice.name
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { onSelectGeminiVoice(activeVoiceSlot, voice.name) },
                                    label = {
                                        Text(
                                            text = "${voice.name} • ${voice.tone}",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = UltronOrange,
                                        selectedLabelColor = UltronBlack,
                                        containerColor = UltronSurface,
                                        labelColor = UltronTextPrimary
                                    )
                                )
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { onPreviewLanguageVoice(UltronVoiceLanguage.ENGLISH) },
                                border = BorderStroke(1.dp, UltronOrange),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("TEST EN", color = UltronGold, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                            }
                            OutlinedButton(
                                onClick = { onPreviewLanguageVoice(UltronVoiceLanguage.HINDI) },
                                border = BorderStroke(1.dp, UltronOrange),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("TEST HI", color = UltronGold, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                            }
                            OutlinedButton(
                                onClick = { onPreviewLanguageVoice(UltronVoiceLanguage.GUJARATI) },
                                border = BorderStroke(1.dp, UltronOrange),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("TEST GU", color = UltronGold, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                            }
                        }
                    }
                }

                Text(
                    text = "VOICE TONE PRESETS",
                    color = UltronTextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VoicePresetButton(
                        title = "ULTRON TITAN",
                        selected = abs(settings.voicePitch - 0.72f) < 0.03f && abs(settings.voiceSpeed - 0.92f) < 0.03f,
                        onClick = { onApplyVoicePreset(0.72f, 0.92f) },
                        modifier = Modifier.weight(1f)
                    )
                    VoicePresetButton(
                        title = "TACTICAL AI",
                        selected = abs(settings.voicePitch - 0.95f) < 0.03f && abs(settings.voiceSpeed - 1.02f) < 0.03f,
                        onClick = { onApplyVoicePreset(0.95f, 1.02f) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VoicePresetButton(
                        title = "NEURAL BASS",
                        selected = abs(settings.voicePitch - 0.62f) < 0.03f && abs(settings.voiceSpeed - 0.88f) < 0.03f,
                        onClick = { onApplyVoicePreset(0.62f, 0.88f) },
                        modifier = Modifier.weight(1f)
                    )
                    VoicePresetButton(
                        title = "CYBER FAST",
                        selected = abs(settings.voicePitch - 1.00f) < 0.03f && abs(settings.voiceSpeed - 1.18f) < 0.03f,
                        onClick = { onApplyVoicePreset(1.00f, 1.18f) },
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = "VOICE ENGINE (${availableVoices.size} INSTALLED)",
                    color = UltronTextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        val isAuto = settings.selectedVoiceName.isBlank()
                        FilterChip(
                            selected = isAuto,
                            onClick = { onSelectVoice("") },
                            label = {
                                Text(
                                    text = "Auto (Ultron)",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = UltronOrange,
                                selectedLabelColor = UltronBlack,
                                containerColor = UltronBlack,
                                labelColor = UltronTextPrimary
                            )
                        )
                    }
                    items(availableVoices, key = { it.name }) { voice ->
                        val isSelected = settings.selectedVoiceName == voice.name
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectVoice(voice.name) },
                            label = {
                                Text(
                                    text = voice.label,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = UltronOrange,
                                selectedLabelColor = UltronBlack,
                                containerColor = UltronBlack,
                                labelColor = UltronTextPrimary
                            )
                        )
                    }
                }

                Column {
                    Text(
                        text = "Voice Pitch: ${String.format(Locale.US, "%.2fx", settings.voicePitch)}",
                        color = UltronTextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                    Slider(
                        value = settings.voicePitch,
                        onValueChange = onVoicePitchChange,
                        valueRange = 0.55f..1.40f,
                        colors = SliderDefaults.colors(
                            thumbColor = UltronGold,
                            activeTrackColor = UltronOrange,
                            inactiveTrackColor = UltronOutline
                        )
                    )
                }

                Column {
                    Text(
                        text = "Speech Speed: ${String.format(Locale.US, "%.2fx", settings.voiceSpeed)}",
                        color = UltronTextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                    Slider(
                        value = settings.voiceSpeed,
                        onValueChange = onVoiceSpeedChange,
                        valueRange = 0.65f..1.40f,
                        colors = SliderDefaults.colors(
                            thumbColor = UltronGold,
                            activeTrackColor = UltronOrange,
                            inactiveTrackColor = UltronOutline
                        )
                    )
                }

                Button(
                    onClick = onPreviewVoice,
                    colors = ButtonDefaults.buttonColors(containerColor = UltronGold, contentColor = UltronBlack),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.VolumeUp, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("TEST ULTRON VOICE", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Section 4: Holographic Wallpaper, Overlay, Notification Listener & Launcher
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
                        text = if (notificationListenerEnabled) "UPI & BANK TELEMETRY ACTIVE (CONFIGURE)"
                        else "ENABLE UPI & BANK NOTIFICATION ACCESS",
                        color = UltronTextPrimary,
                        fontSize = 12.sp
                    )
                }

                OutlinedButton(
                    onClick = onOpenAccessibilitySettings,
                    border = BorderStroke(1.dp, if (accessibilityEnabled) UltronGold else UltronOrange),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.TouchApp, contentDescription = null, tint = UltronGold)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (accessibilityEnabled) "SCREEN TOUCH CONTROL ACTIVE (ACCESSIBILITY)"
                        else "ENABLE SCREEN TOUCH CONTROL (ACCESSIBILITY)",
                        color = UltronGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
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

@Composable
private fun VoicePresetButton(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, if (selected) UltronOrange else UltronOutline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) UltronOrange.copy(alpha = 0.16f) else UltronBlack,
            contentColor = if (selected) UltronGold else UltronTextPrimary
        ),
        modifier = modifier
    ) {
        Text(
            text = title,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp
        )
    }
}
