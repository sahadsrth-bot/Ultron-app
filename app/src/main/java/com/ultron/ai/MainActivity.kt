package com.ultron.ai

import android.Manifest
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ultron.ai.service.UltronOverlayService
import com.ultron.ai.service.UltronWallpaperService
import com.ultron.ai.ui.UltronViewModel
import com.ultron.ai.ui.screens.AppDrawerSheet
import com.ultron.ai.ui.screens.CoreScreen
import com.ultron.ai.ui.screens.MemoryCoreScreen
import com.ultron.ai.ui.screens.SettingsScreen
import com.ultron.ai.ui.screens.UpiVaultScreen
import com.ultron.ai.ui.theme.UltronBlack
import com.ultron.ai.ui.theme.UltronGold
import com.ultron.ai.ui.theme.UltronOrange
import com.ultron.ai.ui.theme.UltronSurface
import com.ultron.ai.ui.theme.UltronTextMuted
import com.ultron.ai.ui.theme.UltronTextPrimary
import com.ultron.ai.ui.theme.UltronTheme

class MainActivity : ComponentActivity() {

    private val viewModel: UltronViewModel by viewModels()
    private var homePressSignal by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            UltronTheme {
                UltronRootScaffold(
                    viewModel = viewModel,
                    homePressSignal = homePressSignal,
                    hasOverlayPermission = { Settings.canDrawOverlays(this) },
                    isNotificationAccessEnabled = {
                        NotificationManagerCompat.getEnabledListenerPackages(this)
                            .contains(packageName)
                    },
                    onRequestOverlayPermission = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                        startActivity(intent)
                    },
                    onOpenWallpaperPicker = { openLiveWallpaperPicker() },
                    onOpenNotificationAccess = {
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    },
                    isAccessibilityEnabled = {
                        com.ultron.ai.service.UltronAccessibilityService.isEnabled(this)
                    },
                    onOpenAccessibilitySettings = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onOpenDefaultHomeSettings = { openHomeLauncherChooser() },
                    onToggleOverlay = {
                        if (!Settings.canDrawOverlays(this)) {
                            startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        } else if (viewModel.overlayRunning.value) {
                            UltronOverlayService.stop(this)
                        } else {
                            UltronOverlayService.start(this)
                        }
                    },
                    hasAudioPermission = {
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.categories?.contains(Intent.CATEGORY_HOME) == true ||
            intent.action == Intent.ACTION_MAIN
        ) {
            homePressSignal++
            viewModel.refreshBattery()
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshBattery()
    }

    private fun openLiveWallpaperPicker() {
        val directIntent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(this@MainActivity, UltronWallpaperService::class.java)
            )
        }
        val started = runCatching {
            startActivity(directIntent)
            true
        }.getOrDefault(false)

        if (!started) {
            runCatching {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            }
        }
    }

    private fun openHomeLauncherChooser() {
        val homeSettings = Intent(Settings.ACTION_HOME_SETTINGS)
        val opened = runCatching {
            startActivity(homeSettings)
            true
        }.getOrDefault(false)
        if (!opened) {
            val chooser = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            runCatching { startActivity(Intent.createChooser(chooser, "Select Default Home App")) }
        }
    }
}

private data class UltronTab(
    val label: String,
    val icon: ImageVector
)

@Composable
private fun UltronRootScaffold(
    viewModel: UltronViewModel,
    homePressSignal: Int,
    hasOverlayPermission: () -> Boolean,
    isNotificationAccessEnabled: () -> Boolean,
    hasAudioPermission: () -> Boolean,
    onRequestOverlayPermission: () -> Unit,
    onOpenWallpaperPicker: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    isAccessibilityEnabled: () -> Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenDefaultHomeSettings: () -> Unit,
    onToggleOverlay: () -> Unit
) {
    val context = LocalContext.current
    val tabs = remember {
        listOf(
            UltronTab("HOME", Icons.Default.Home),
            UltronTab("MEMORY", Icons.Default.Memory),
            UltronTab("UPI", Icons.Default.AccountBalanceWallet),
            UltronTab("VAULT", Icons.Default.Settings)
        )
    }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var appDrawerOpen by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val coreState by viewModel.coreState.collectAsState()
    val overlayRunning by viewModel.overlayRunning.collectAsState()
    val settings by viewModel.settingsSnapshot.collectAsState()
    val availableVoices by viewModel.availableVoices.collectAsState()
    val messages by viewModel.chatMessages.collectAsState()
    val facts by viewModel.memoryFacts.collectAsState()
    val contacts by viewModel.upiContacts.collectAsState()
    val queuedPayments by viewModel.queuedPayments.collectAsState()
    val partialTranscript by viewModel.partialTranscript.collectAsState()
    val digiGoldQuote by viewModel.digiGoldQuote.collectAsState()
    val digiGoldLoading by viewModel.digiGoldLoading.collectAsState()
    val digiGoldError by viewModel.digiGoldError.collectAsState()
    val weather by viewModel.weatherSnapshot.collectAsState()
    val battery by viewModel.batterySnapshot.collectAsState()
    val dockItems by viewModel.dockItems.collectAsState()
    val installedApps by viewModel.installedApps.collectAsState()
    val statusBanner by viewModel.statusBanner.collectAsState()
    val agentStepStatus by viewModel.agentStepStatus.collectAsState()
    val screenVisionArmed by com.ultron.ai.vision.ScreenCaptureHelper.isArmed.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results[Manifest.permission.RECORD_AUDIO] == true) {
            viewModel.startVoiceInput()
        }
        if (results[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_FINE_LOCATION] == true
        ) {
            viewModel.refreshWeather()
        }
    }

    LaunchedEffect(homePressSignal) {
        if (homePressSignal > 0) {
            appDrawerOpen = false
            selectedTab = 0
        }
    }

    BackHandler(enabled = appDrawerOpen || selectedTab != 0 || viewModel.isDefaultHomeLauncher()) {
        when {
            appDrawerOpen -> appDrawerOpen = false
            selectedTab != 0 -> selectedTab = 0
            // Remain on Ultron Home Screen when acting as default launcher
        }
    }

    DisposableEffect(context) {
        val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                viewModel.refreshBattery()
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        ContextCompat.registerReceiver(
            context,
            batteryReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose {
            runCatching { context.unregisterReceiver(batteryReceiver) }
        }
    }

    LaunchedEffect(Unit) {
        val needed = buildList {
            if (!hasAudioPermission()) add(Manifest.permission.RECORD_AUDIO)
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.READ_CONTACTS)
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.CALL_PHONE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearBanner()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = UltronBlack,
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = UltronSurface,
                        contentColor = UltronTextPrimary,
                        actionColor = UltronGold,
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            },
            bottomBar = {
                NavigationBar(containerColor = UltronSurface) {
                    tabs.forEachIndexed { idx, tab ->
                        NavigationBarItem(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = {
                                Text(
                                    text = tab.label,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = UltronBlack,
                                selectedTextColor = UltronGold,
                                indicatorColor = UltronOrange,
                                unselectedIconColor = UltronTextMuted,
                                unselectedTextColor = UltronTextMuted
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (selectedTab) {
                    0 -> CoreScreen(
                        coreState = coreState,
                        overlayRunning = overlayRunning,
                        settings = settings,
                        digiGoldQuote = digiGoldQuote,
                        weather = weather,
                        battery = battery,
                        dockItems = dockItems,
                        messages = messages,
                        queuedPayments = queuedPayments,
                        partialTranscript = partialTranscript,
                        agentStepStatus = agentStepStatus,
                        onSendCommand = { viewModel.sendCommand(it) },
                        onStartVoice = {
                            if (hasAudioPermission()) {
                                viewModel.startVoiceInput()
                            } else {
                                permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                            }
                        },
                        onStopVoice = { viewModel.stopVoiceInput() },
                        onClearChat = { viewModel.clearChat() },
                        onToggleOverlay = {
                            if (!hasOverlayPermission()) {
                                onRequestOverlayPermission()
                            } else {
                                onToggleOverlay()
                            }
                        },
                        onRefreshDigiGold = { viewModel.refreshDigiGold() },
                        onRefreshWeather = { viewModel.refreshWeather() },
                        onLaunchDockItem = { viewModel.launchDockItem(it) },
                        onOpenAppDrawer = {
                            viewModel.refreshLauncherApps()
                            appDrawerOpen = true
                        },
                        onExecuteQueued = { viewModel.executeQueuedPayment(it) },
                        onDismissQueued = { viewModel.dismissQueuedPayment(it) }
                    )

                    1 -> MemoryCoreScreen(
                        facts = facts,
                        onAddFact = { viewModel.addMemoryFact(it) },
                        onDeleteFact = { viewModel.deleteMemoryFact(it) }
                    )

                    2 -> UpiVaultScreen(
                        contacts = contacts,
                        preferredUpiApp = settings.preferredUpiApp,
                        onSelectPreferredUpiApp = { viewModel.savePreferredUpiApp(it) },
                        onAddContact = { n, u -> viewModel.addUpiContact(n, u) },
                        onDeleteContact = { viewModel.deleteUpiContact(it) },
                        onPayContact = { c, amt, appChoice -> viewModel.launchDirectUpi(c, amt, appChoice) }
                    )

                    3 -> SettingsScreen(
                        settings = settings,
                        availableVoices = availableVoices,
                        digiGoldQuote = digiGoldQuote,
                        digiGoldLoading = digiGoldLoading,
                        digiGoldError = digiGoldError,
                        overlayPermissionGranted = hasOverlayPermission(),
                        notificationListenerEnabled = isNotificationAccessEnabled(),
                        overlayRunning = overlayRunning,
                        screenVisionArmed = screenVisionArmed,
                        accessibilityEnabled = isAccessibilityEnabled(),
                        isDefaultHomeLauncher = viewModel.isDefaultHomeLauncher(),
                        onSaveGeminiKey = { viewModel.saveGeminiKey(it) },
                        onSaveGoldKey = { viewModel.saveGoldKey(it) },
                        onSaveDigiGoldGrams = { viewModel.saveDigiGoldGrams(it) },
                        onRefreshDigiGold = { viewModel.refreshDigiGold() },
                        onToggleVoiceReplies = { viewModel.setVoiceRepliesEnabled(it) },
                        onToggleGeminiTts = { viewModel.setGeminiTtsEnabled(it) },
                        onSelectVoiceLanguageMode = { viewModel.setVoiceLanguageMode(it) },
                        onSelectGeminiVoice = { langCode, voiceName -> viewModel.selectGeminiVoice(langCode, voiceName) },
                        onPreviewLanguageVoice = { viewModel.previewLanguageVoice(it) },
                        onSelectVoice = { viewModel.selectVoice(it) },
                        onVoicePitchChange = { viewModel.setVoicePitch(it) },
                        onVoiceSpeedChange = { viewModel.setVoiceSpeed(it) },
                        onApplyVoicePreset = { pitch, speed -> viewModel.applyVoicePreset(pitch, speed) },
                        onPreviewVoice = { viewModel.previewVoice() },
                        onRefreshVoices = { viewModel.refreshVoices() },
                        onOpenWallpaperPicker = onOpenWallpaperPicker,
                        onToggleOverlayService = onToggleOverlay,
                        onArmScreenVision = {
                            if (!hasOverlayPermission()) {
                                onRequestOverlayPermission()
                            } else {
                                com.ultron.ai.vision.ScreenVisionConsentActivity.launch(context, autoAnalyze = false)
                            }
                        },
                        onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                        onOpenNotificationAccess = onOpenNotificationAccess,
                        onOpenDefaultHomeSettings = onOpenDefaultHomeSettings
                    )
                }
            }
        }

        AppDrawerSheet(
            visible = appDrawerOpen,
            apps = installedApps,
            onLaunchApp = { viewModel.launchInstalledApp(it) },
            onSearchPlayStore = { viewModel.searchPlayStore(it) },
            onRefreshApps = { viewModel.refreshLauncherApps() },
            onDismiss = { appDrawerOpen = false }
        )
    }
}
