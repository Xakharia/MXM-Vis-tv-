package com.example

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeviceThermostat
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.remote.AudioMode
import com.example.remote.ConnectionPhase
import com.example.remote.DeviceRole
import com.example.remote.DeviceRoleResolver
import com.example.remote.RemoteForegroundService
import com.example.remote.ui.TvConnectionSheet
import com.example.remote.ui.TvDetectedPromptBanner
import com.example.remote.ui.TvModeARemoteScreen
import com.example.remote.ui.TvStatusChip
import com.example.service.AudioMonitorService
import com.example.tv.TvHostApp
import com.example.ui.dashboard.CarDashboardScreen
import com.example.ui.lyrics.LyricsScreen
import com.example.ui.settings.SettingsAndToolsScreen
import com.example.ui.theme.AAVisualizerTheme
import com.example.ui.components.UnfocusedDimScrim
import com.example.ui.components.bouncyPopOnEnter
import com.example.ui.components.glassContainerColor
import com.example.ui.components.glassPanel
import com.example.ui.components.tabFadeEnterTransition
import com.example.ui.components.tabFadeExitTransition
import com.example.ui.components.unfocusedMenuBlur
import com.example.model.LocalPowerSavingRuntime
import com.example.model.PowerSavingRenderParams
import com.example.ui.power.PowerSavingScreen
import com.example.ui.visualizer.VisualizerScreen
import com.example.viewmodel.MainViewModel

const val ROUTE_VISUALIZER = "visualizer"
const val ROUTE_LYRICS = "lyrics"
const val ROUTE_CAR_DASHBOARD = "car_dashboard"
const val ROUTE_SETTINGS = "settings"
const val ROUTE_POWER = "power"

private data class NavTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val APP_TABS = listOf(
    NavTab(ROUTE_CAR_DASHBOARD, "Viz", Icons.Default.Equalizer),
    NavTab(ROUTE_VISUALIZER, "Styles", Icons.Default.GraphicEq),
    NavTab(ROUTE_LYRICS, "Lyrics", Icons.Default.Lyrics),
    NavTab(ROUTE_SETTINGS, "Engine", Icons.Default.Tune),
    NavTab(ROUTE_POWER, "Power", Icons.Default.BatterySaver)
)

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private var resumeTick by mutableIntStateOf(0)
    private var pendingNavigateRoute by mutableStateOf<String?>(null)
    private var resolvedRole: DeviceRole = DeviceRole.PHONE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as AAVisualizerApp
        val forceTv = app.container.remoteCoordinator.pairingStore.isForceTvMode()
        resolvedRole = DeviceRoleResolver.resolve(this, forceTv)
        app.container.activateRole(resolvedRole)

        if (resolvedRole == DeviceRole.TV_HOST) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
            setContent {
                val config by viewModel.visualizerConfig.collectAsStateWithLifecycle()
                val tvUi by viewModel.tvHostUiState.collectAsStateWithLifecycle()
                val isSlowTv = tvUi.tvProfile == com.example.remote.TvPerformanceProfile.SLOW
                AAVisualizerTheme(
                    themeStyle = com.example.model.AppThemeStyle.PURE_OLED,
                    accentHex = config.customAccentHex,
                    glassEnabled = if (isSlowTv) false else config.glassEffectEnabled,
                    glassOpacity = config.glassOpacity,
                    menuAnimationsEnabled = if (isSlowTv) false else config.menuAnimationsEnabled
                ) {
                    TvHostApp(viewModel = viewModel)
                }
            }
            return
        }

        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                startMonitorService()
            }
        }
        if (intent?.getBooleanExtra(RemoteForegroundService.EXTRA_OPEN_REMOTE, false) == true) {
            viewModel.setRemoteScreenOpen(true)
        }

        val initialTab = intent?.getStringExtra(EXTRA_START_TAB) ?: ROUTE_CAR_DASHBOARD

        setContent {
            val rawConfig by viewModel.visualizerConfig.collectAsStateWithLifecycle()
            val powerSavingConfig by viewModel.powerSavingConfig.collectAsStateWithLifecycle()
            val effectiveConfig = remember(rawConfig, powerSavingConfig) {
                powerSavingConfig.applyToVisualizerConfig(rawConfig)
            }
            val renderParams = remember(powerSavingConfig) {
                PowerSavingRenderParams(
                    active = powerSavingConfig.enabled,
                    resolutionScale = powerSavingConfig.effectiveResolutionScale,
                    maxFpsOverride = powerSavingConfig.effectiveMaxFps,
                    disableBloom = powerSavingConfig.effectiveDisableBloom
                )
            }
            // Phone-only window brightness override (restores system default when turned off)
            val overrideBrightness = powerSavingConfig.effectiveScreenBrightness
            DisposableEffect(overrideBrightness) {
                val attrs = window.attributes
                attrs.screenBrightness = overrideBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = attrs
                onDispose {
                    val reset = window.attributes
                    reset.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    window.attributes = reset
                }
            }
            CompositionLocalProvider(
                LocalPowerSavingRuntime provides renderParams,
                com.example.ui.visualizer.LocalAppTiltEnabled provides effectiveConfig.tiltEnabled
            ) {
                AAVisualizerTheme(
                    themeStyle = effectiveConfig.themeStyle,
                    accentHex = effectiveConfig.customAccentHex,
                    glassEnabled = effectiveConfig.glassEffectEnabled,
                    glassOpacity = effectiveConfig.glassOpacity,
                    menuAnimationsEnabled = effectiveConfig.menuAnimationsEnabled
                ) {
                    AAVisualizerRoot(
                        viewModel = viewModel,
                        startRoute = initialTab,
                        resumeTick = resumeTick,
                        pendingNavigateRoute = pendingNavigateRoute,
                        onPendingNavigateConsumed = { pendingNavigateRoute = null },
                        onRecreateForRoleChange = { recreate() }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (resolvedRole == DeviceRole.PHONE) {
            if (intent.getBooleanExtra(RemoteForegroundService.EXTRA_OPEN_REMOTE, false)) {
                viewModel.setRemoteScreenOpen(true)
            }
            intent.getStringExtra(EXTRA_START_TAB)?.let { tab ->
                pendingNavigateRoute = tab
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as AAVisualizerApp
        if (resolvedRole == DeviceRole.TV_HOST) {
            app.container.remoteCoordinator.onTvResume()
        } else {
            viewModel.refreshSystemStatus()
            viewModel.reattachActiveAudioSource()
        }
        resumeTick++
    }

    override fun onStart() {
        super.onStart()
        if (resolvedRole == DeviceRole.PHONE) {
            viewModel.onPhoneForegroundChanged(true)
        }
    }

    override fun onStop() {
        super.onStop()
        if (resolvedRole == DeviceRole.PHONE) {
            viewModel.onPhoneForegroundChanged(false)
        }
    }

    override fun onPause() {
        super.onPause()
        if (resolvedRole == DeviceRole.TV_HOST) {
            (application as AAVisualizerApp).container.remoteCoordinator.onTvPause()
        }
    }

    private fun startMonitorService() {
        val intent = Intent(this, AudioMonitorService::class.java).apply {
            action = AudioMonitorService.ACTION_START
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        }
    }

    companion object {
        const val EXTRA_START_TAB = "start_tab"
        const val ROUTE_POWER_EXTRA = ROUTE_POWER
    }
}

@Composable
fun AAVisualizerRoot(
    viewModel: MainViewModel,
    startRoute: String = ROUTE_CAR_DASHBOARD,
    resumeTick: Int = 0,
    pendingNavigateRoute: String? = null,
    onPendingNavigateConsumed: () -> Unit = {},
    onRecreateForRoleChange: () -> Unit = {}
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: startRoute

    val rawConfig by viewModel.visualizerConfig.collectAsStateWithLifecycle()
    val powerSavingConfig by viewModel.powerSavingConfig.collectAsStateWithLifecycle()
    val powerSavingRuntime by viewModel.powerSavingRuntimeState.collectAsStateWithLifecycle()
    val config = remember(rawConfig, powerSavingConfig) {
        powerSavingConfig.applyToVisualizerConfig(rawConfig)
    }
    val playback by viewModel.currentPlayback.collectAsStateWithLifecycle()
    val lyricsState by viewModel.lyricsState.collectAsStateWithLifecycle()
    val albumBitmap by viewModel.albumBitmap.collectAsStateWithLifecycle()
    val albumColors by viewModel.albumAccentColors.collectAsStateWithLifecycle()
    val activeSource by viewModel.activeInputSource.collectAsStateWithLifecycle()
    val engineStatus by viewModel.engineStatus.collectAsStateWithLifecycle()
    val currentDevice by viewModel.currentDevice.collectAsStateWithLifecycle()
    val autoLyricsEnabled by viewModel.autoLyricsEnabled.collectAsStateWithLifecycle()
    val notificationAccessGranted by viewModel.notificationAccessGranted.collectAsStateWithLifecycle()
    val firstRunPermissionsPrompted by viewModel.firstRunPermissionsPrompted.collectAsStateWithLifecycle()
    val mediaVolumePercent by viewModel.mediaVolumePercent.collectAsStateWithLifecycle()
    val isFullscreen by viewModel.isFullscreen.collectAsStateWithLifecycle()
    val isVizFullscreen by viewModel.isVizFullscreen.collectAsStateWithLifecycle()
    val isLyricsFullscreen by viewModel.isLyricsFullscreen.collectAsStateWithLifecycle()
    val remoteUiState by viewModel.remoteUiState.collectAsStateWithLifecycle()

    var permCheckNonce by androidx.compose.runtime.remember { mutableIntStateOf(0) }
    val checkTrigger = resumeTick + permCheckNonce
    val recordAudioGranted = androidx.compose.runtime.remember(checkTrigger) {
        hasPermission(context, Manifest.permission.RECORD_AUDIO)
    }
    val postNotificationsGranted = androidx.compose.runtime.remember(checkTrigger) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
    }
    val bluetoothConnectGranted = androidx.compose.runtime.remember(checkTrigger) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
    }

    val openNotificationListenerSettings = {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        Unit
    }

    val runtimePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = {
            permCheckNonce++
            viewModel.refreshSystemStatus()
            viewModel.reattachActiveAudioSource()
            if (!notificationAccessGranted) {
                openNotificationListenerSettings()
            } else {
                viewModel.markFirstRunPermissionsPrompted()
            }
        }
    )

    val missingRuntimePermissions = buildList {
        if (!recordAudioGranted) add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !postNotificationsGranted) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !bluetoothConnectGranted) {
            add(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }

    val allPermissionsGranted = recordAudioGranted &&
        postNotificationsGranted &&
        bluetoothConnectGranted &&
        notificationAccessGranted

    LaunchedEffect(firstRunPermissionsPrompted, allPermissionsGranted) {
        if (firstRunPermissionsPrompted == false && allPermissionsGranted) {
            viewModel.markFirstRunPermissionsPrompted()
        }
    }

    if (firstRunPermissionsPrompted == false && !allPermissionsGranted) {
        FirstRunPermissionsDialog(
            recordAudioGranted = recordAudioGranted,
            postNotificationsGranted = postNotificationsGranted,
            bluetoothConnectGranted = bluetoothConnectGranted,
            notificationAccessGranted = notificationAccessGranted,
            onAllowAll = {
                if (missingRuntimePermissions.isNotEmpty()) {
                    runtimePermissionsLauncher.launch(missingRuntimePermissions.toTypedArray())
                } else if (!notificationAccessGranted) {
                    openNotificationListenerSettings()
                } else {
                    viewModel.markFirstRunPermissionsPrompted()
                }
            },
            onOpenMediaAccess = openNotificationListenerSettings,
            onDismiss = { viewModel.markFirstRunPermissionsPrompted() }
        )
    }

    val frame by viewModel.analysisFrame.collectAsStateWithLifecycle()

    val hideChrome = (isFullscreen && currentRoute == ROUTE_VISUALIZER) ||
        (isVizFullscreen && currentRoute == ROUTE_CAR_DASHBOARD) ||
        (isLyricsFullscreen && currentRoute == ROUTE_LYRICS)

    fun navigateTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(pendingNavigateRoute) {
        if (pendingNavigateRoute != null) {
            navigateTab(pendingNavigateRoute)
            onPendingNavigateConsumed()
        }
    }

    // Small popup dialog asking user whether to turn off Power Saving Mode after phone cools down
    if (powerSavingRuntime.coolDownPromptVisible) {
        AlertDialog(
            onDismissRequest = { viewModel.keepPowerSavingOnAfterCoolDown() },
            containerColor = glassContainerColor(alphaBoost = 0.16f),
            icon = {
                Icon(
                    imageVector = Icons.Default.DeviceThermostat,
                    contentDescription = "Phone cooled down",
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = "Phone Cooled Down",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Your phone temperature is back to normal. Do you want to turn off Power Saving Mode or keep it on?",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = viewModel::acceptCoolDownTurnOffPowerSaving,
                    modifier = Modifier.testTag("power_cooldown_turn_off_button")
                ) {
                    Text("Turn Off")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = viewModel::keepPowerSavingOnAfterCoolDown,
                    modifier = Modifier.testTag("power_cooldown_keep_on_button")
                ) {
                    Text("Keep On")
                }
            },
            modifier = Modifier
                .bouncyPopOnEnter()
                .testTag("power_cooldown_dialog")
        )
    }

    // Advanced TV remote screen renders NO visualizer or audio analysis UI on the phone
    if (remoteUiState.openRemoteScreen &&
        remoteUiState.phase == ConnectionPhase.CONNECTED
    ) {
        TvModeARemoteScreen(
            state = remoteUiState,
            config = config,
            lyricsOffsetMs = lyricsState.syncOffsetMs,
            onBack = { viewModel.setRemoteScreenOpen(false) },
            onDisconnect = viewModel::disconnectFromTv,
            onSwitchToPhonePlays = {
                viewModel.setAudioMode(AudioMode.PHONE_PLAYS)
                viewModel.setRemoteScreenOpen(false)
            },
            onSendCommand = viewModel::sendRemoteCommand,
            onEnqueueLocalSong = viewModel::enqueueLocalTrackForTv,
            onPlayQueueItem = viewModel::playTvQueueItem,
            onCancelTransfer = viewModel::cancelActiveTransfers,
            onUpdateConfig = viewModel::updateVisualizerConfig,
            onAdjustLyricsOffset = viewModel::adjustLyricsOffset,
            onSelectVideo = viewModel::selectVisualizerVideo,
            onSetAudioMode = viewModel::setAudioMode,
            onSetTvProfile = viewModel::setTvPerformanceProfile,
            onRunDiagnostics = { viewModel.runTvDiagnostics(applyRecommended = true) },
            onSetLatencyMs = viewModel::setPhoneLatencyMs,
            onMediaProjectionResult = viewModel::startPlaybackCaptureWithProjection,
            onUseMicFallback = viewModel::useMicFallbackForTvTunnel,
            onSetMutePhoneLocal = viewModel::setMutePhoneWhenTunnelingLocal,
            onSetTvAnalysisMode = viewModel::setTvAnalysisMode
        )
        return
    }

    if (remoteUiState.openPairingSheet) {
        TvConnectionSheet(
            state = remoteUiState,
            onDismiss = { viewModel.setPairingSheetOpen(false) },
            onRescan = viewModel::startDiscoveryScan,
            onConnectTv = viewModel::connectToTv,
            onDisconnect = viewModel::disconnectFromTv,
            onForgetTv = viewModel::forgetRememberedTv,
            onSetAutoConnect = viewModel::setAutoConnect,
            onSetAudioMode = viewModel::setAudioMode,
            onSetLatencyMs = viewModel::setPhoneLatencyMs,
            onOpenRemote = { viewModel.setRemoteScreenOpen(true) },
            onClearError = viewModel::clearPhoneRemoteError,
            onMediaProjectionResult = viewModel::startPlaybackCaptureWithProjection,
            onUseMicFallback = viewModel::useMicFallbackForTvTunnel,
            onSetMutePhoneLocal = viewModel::setMutePhoneWhenTunnelingLocal,
            onSetTvAnalysisMode = viewModel::setTvAnalysisMode
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp
        val anyRootOverlayOpen = remoteUiState.openPairingSheet ||
            powerSavingRuntime.coolDownPromptVisible ||
            (firstRunPermissionsPrompted == false && !allPermissionsGranted)

        Scaffold(
            modifier = Modifier.unfocusedMenuBlur(
                active = anyRootOverlayOpen,
                enabled = config.unfocusedMenuBlurEnabled,
                blurDp = config.unfocusedMenuBlurDp
            ),
            contentWindowInsets = if (hideChrome) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail && !hideChrome) {
                    NavigationBar(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent,
                        windowInsets = WindowInsets.navigationBars,
                        modifier = Modifier.glassPanel(
                            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                            alphaBoost = 0.06f
                        )
                    ) {
                        APP_TABS.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = { navigateTab(tab.route) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_${tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && !hideChrome) {
                    NavigationRail(
                        containerColor = androidx.compose.ui.graphics.Color.Transparent,
                        modifier = Modifier.glassPanel(
                            shape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp),
                            alphaBoost = 0.06f
                        )
                    ) {
                        APP_TABS.forEach { tab ->
                            NavigationRailItem(
                                selected = currentRoute == tab.route,
                                onClick = { navigateTab(tab.route) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.route}")
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = startRoute,
                    enterTransition = { tabFadeEnterTransition(config.menuAnimationsEnabled) },
                    exitTransition = { tabFadeExitTransition(config.menuAnimationsEnabled) },
                    popEnterTransition = { tabFadeEnterTransition(config.menuAnimationsEnabled) },
                    popExitTransition = { tabFadeExitTransition(config.menuAnimationsEnabled) },
                    modifier = Modifier.weight(1f).fillMaxSize()
                ) {
                    composable(ROUTE_CAR_DASHBOARD) {
                        CarDashboardScreen(
                            frame = frame,
                            config = config,
                            playback = playback,
                            currentDevice = currentDevice,
                            activeSource = activeSource,
                            mediaVolumePercent = mediaVolumePercent,
                            lyricsState = lyricsState,
                            albumBitmap = albumBitmap,
                            albumColors = albumColors,
                            isFullscreen = isVizFullscreen,
                            onSetFullscreen = viewModel::setVizFullscreen,
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onNextTrack = viewModel::nextTrack,
                            onPrevTrack = viewModel::prevTrack,
                            onSeekTo = viewModel::seekTo,
                            onCycleVisualizer = viewModel::cycleVisualizer,
                            onCycleColorScheme = viewModel::cycleColorScheme,
                            onToggleFavorite = viewModel::toggleFavoriteStyle,
                            onSetFavoritesOnly = viewModel::setFavoritesOnlyMode,
                            onAdjustVolume = viewModel::adjustMediaVolume,
                            onMediaProjectionResult = viewModel::startPlaybackCaptureWithProjection,
                            onUpdateConfig = viewModel::updateVisualizerConfig,
                            onNavigateVisualizerStyles = { navigateTab(ROUTE_VISUALIZER) },
                            onNavigateLyrics = { navigateTab(ROUTE_LYRICS) },
                            onNavigateSettings = { navigateTab(ROUTE_SETTINGS) },
                            onSetBigLyricPosition = viewModel::setBigLyricPosition,
                            onSetModernLyricPosition = viewModel::setModernLyricPosition,
                            onCycleLyricOnDoubleTap = viewModel::cycleLyricModeOrStyleOnDoubleTap
                        )
                    }
                    composable(ROUTE_VISUALIZER) {
                        VisualizerScreen(
                            frame = frame,
                            config = config,
                            playback = playback,
                            lyricsState = lyricsState,
                            albumBitmap = albumBitmap,
                            albumColors = albumColors,
                            activeSource = activeSource,
                            engineStatus = engineStatus,
                            isFullscreen = isFullscreen,
                            onToggleFullscreen = { viewModel.setFullscreen(!isFullscreen) },
                            onEnterFullscreen = { viewModel.setFullscreen(true) },
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onMediaProjectionResult = viewModel::startPlaybackCaptureWithProjection,
                            onSelectStyle = viewModel::selectVisualizerStyle,
                            onToggleFavorite = viewModel::toggleFavoriteStyle,
                            onSetFavoritesOnly = viewModel::setFavoritesOnlyMode,
                            onCycleVisualizer = viewModel::cycleVisualizer,
                            onCycleColorScheme = viewModel::cycleColorScheme,
                            onUpdateConfig = viewModel::updateVisualizerConfig,
                            onSetBigLyricPosition = viewModel::setBigLyricPosition,
                            onSetModernLyricPosition = viewModel::setModernLyricPosition,
                            onCycleLyricOnDoubleTap = viewModel::cycleLyricModeOrStyleOnDoubleTap,
                            onSelectVideo = viewModel::selectVisualizerVideo,
                            onImportVideo = viewModel::importUserVisualizerVideo,
                            onDeleteVideo = viewModel::deleteUserVisualizerVideo
                        )
                    }
                    composable(ROUTE_LYRICS) {
                        LyricsScreen(
                            playback = playback,
                            lyricsState = lyricsState,
                            autoLyricsEnabled = autoLyricsEnabled,
                            lyricFontSize = config.lyricFontSize,
                            lyricFontFamily = config.lyricFontFamily,
                            lyricTransitionEffect = config.lyricTransitionEffect,
                            bigLyricAnimation = config.bigLyricAnimation,
                            bigLyricColor = config.bigLyricColor,
                            bigLyricTransparencyPercent = config.bigLyricTransparencyPercent,
                            lyricVisualEffect = config.lyricVisualEffect,
                            classicWordMode = config.classicWordMode,
                            onSelectClassicWordMode = viewModel::setClassicLyricWordMode,
                            hasCustomBigLyricPosition = config.bigLyricOffsetX != 0f || config.bigLyricOffsetY != 0f,
                            onSetAutoLyrics = viewModel::setAutoLyrics,
                            onRefreshLyrics = viewModel::fetchLyrics,
                            onAdjustOffset = viewModel::adjustLyricsOffset,
                            onCycleFontSize = { viewModel.cycleLyricFontSize() },
                            onCycleTransitionEffect = { viewModel.cycleLyricTransitionEffect() },
                            onSelectFontSize = { size ->
                                viewModel.updateVisualizerConfig { it.copy(lyricFontSize = size) }
                            },
                            onSelectFontFamily = viewModel::setLyricFontFamily,
                            onSelectTransitionEffect = { eff ->
                                viewModel.updateVisualizerConfig { it.copy(lyricTransitionEffect = eff) }
                            },
                            onCycleBigLyricAnimation = { viewModel.cycleBigLyricAnimation() },
                            onSelectBigLyricAnimation = viewModel::setBigLyricAnimation,
                            onSelectBigLyricColor = viewModel::setBigLyricColor,
                            onSetBigLyricTransparencyPercent = viewModel::setBigLyricTransparencyPercent,
                            onSelectVisualEffect = viewModel::setLyricVisualEffect,
                            onCycleVisualEffect = { viewModel.cycleLyricVisualEffect() },
                            onResetBigLyricPosition = viewModel::resetBigLyricPosition,
                            lyricEngineStyle = config.lyricEngineStyle,
                            modernAnimationStyle = config.modernLyricAnimationStyle,
                            modernWordMode = config.modernLyricWordMode,
                            modernWordZoomEnabled = config.modernLyricWordZoomEnabled,
                            modernNeonStyle = config.modernLyricNeonStyle,
                            modernIntensity = config.modernLyricIntensity,
                            modernSpeed = config.modernLyricSpeed,
                            modernAnimationsEnabled = config.modernLyricAnimationsEnabled,
                            modernOffsetX = config.modernLyricOffsetX,
                            modernOffsetY = config.modernLyricOffsetY,
                            modernDragEnabled = config.modernLyricDragEnabled,
                            modernDoubleTapStyleEnabled = config.modernLyricDoubleTapStyleEnabled,
                            isFullscreen = isLyricsFullscreen,
                            onSetFullscreen = viewModel::setLyricsFullscreen,
                            frame = frame,
                            albumColors = albumColors,
                            onSelectEngineStyle = viewModel::setLyricEngineStyle,
                            onSelectModernAnimationStyle = viewModel::setModernLyricAnimationStyle,
                            onCycleModernAnimationStyle = { viewModel.cycleModernLyricAnimationStyle() },
                            onSelectModernWordMode = viewModel::setModernLyricWordMode,
                            onSetModernWordZoomEnabled = viewModel::setModernLyricWordZoomEnabled,
                            onSelectModernNeonStyle = viewModel::setModernLyricNeonStyle,
                            onSetModernIntensity = viewModel::setModernLyricIntensity,
                            onSetModernSpeed = viewModel::setModernLyricSpeed,
                            onSetModernAnimationsEnabled = viewModel::setModernLyricAnimationsEnabled,
                            onSetModernPosition = viewModel::setModernLyricPosition,
                            onResetModernPosition = viewModel::resetModernLyricPosition,
                            onSetModernDragEnabled = viewModel::setModernLyricDragEnabled,
                            onSetModernDoubleTapStyleEnabled = viewModel::setModernLyricDoubleTapStyleEnabled,
                            cinemaIntensity = config.cinemaIntensity,
                            cinemaSpeed = config.cinemaSpeed,
                            cinemaScale = config.cinemaScale,
                            cinemaSpacing = config.cinemaSpacing,
                            cinemaOpacity = config.cinemaOpacity,
                            cinemaMatchVideoMotion = config.cinemaMatchVideoMotion,
                            cinemaColorMode = config.cinemaColorMode,
                            onSetCinemaIntensity = viewModel::setCinemaIntensity,
                            onSetCinemaSpeed = viewModel::setCinemaSpeed,
                            onSetCinemaScale = viewModel::setCinemaScale,
                            onSetCinemaSpacing = viewModel::setCinemaSpacing,
                            onSetCinemaOpacity = viewModel::setCinemaOpacity,
                            onSetCinemaMatchVideoMotion = viewModel::setCinemaMatchVideoMotion,
                            onSetCinemaColorMode = viewModel::setCinemaColorMode,
                            wordZoomLevel = config.wordZoomLevel,
                            wordGapScale = config.wordGapScale,
                            onSelectWordZoomLevel = viewModel::setWordZoomLevel,
                            onSetWordGapScale = viewModel::setWordGapScale,
                            charPreZoomEnabled = config.lyricCharPreZoomEnabled,
                            onSetCharPreZoomEnabled = viewModel::setLyricCharPreZoomEnabled,
                            onSeekTo = viewModel::seekTo,
                            config = config,
                            albumBitmap = albumBitmap,
                            presetConfig = config.lyricPresetConfig,
                            savedLyricConfigs = config.savedLyricConfigs,
                            onUpdatePresetConfig = viewModel::updateLyricPresetConfig,
                            onSaveLyricConfig = viewModel::saveCurrentLyricConfiguration,
                            onApplySavedLyricConfig = viewModel::applySavedLyricConfiguration,
                            onDeleteSavedLyricConfig = viewModel::deleteSavedLyricConfiguration,
                            onCycleLyricOnDoubleTap = viewModel::cycleLyricModeOrStyleOnDoubleTap
                        )
                    }
                    composable(ROUTE_SETTINGS) {
                        SettingsAndToolsScreen(
                            activeSource = activeSource,
                            engineStatus = engineStatus,
                            config = rawConfig,
                            frame = frame,
                            playback = playback,
                            lyricsState = lyricsState,
                            albumBitmap = albumBitmap,
                            albumColors = albumColors,
                            remoteUiState = remoteUiState,
                            onOpenTvPairing = { viewModel.setPairingSheetOpen(true) },
                            onOpenTvRemote = { viewModel.setRemoteScreenOpen(true) },
                            onDisconnectTv = viewModel::disconnectFromTv,
                            onForgetTv = viewModel::forgetRememberedTv,
                            onSetAudioMode = viewModel::setAudioMode,
                            onSetPhoneLatencyMs = viewModel::setPhoneLatencyMs,
                            onToggleForceTvMode = { enabled ->
                                viewModel.setForceTvMode(enabled)
                                onRecreateForRoleChange()
                            },
                            onSelectInputSource = viewModel::switchInputSource,
                            onPickLocalFile = viewModel::playLocalAudioUri,
                            onMediaProjectionResult = viewModel::startPlaybackCaptureWithProjection,
                            onSetTargetFps = viewModel::setTargetFps,
                            onUpdateConfig = viewModel::updateVisualizerConfig
                        )
                    }
                    composable(ROUTE_POWER) {
                        PowerSavingScreen(
                            config = powerSavingConfig,
                            runtimeState = powerSavingRuntime,
                            onUpdateConfig = viewModel::updatePowerSavingConfig,
                            onApplyPreset = viewModel::applyPowerSavingPreset,
                            onResetDefaults = viewModel::resetPowerSavingDefaults,
                            onRefreshThermal = viewModel::refreshThermalStatus
                        )
                    }
                }
            }
        }

        UnfocusedDimScrim(
            active = anyRootOverlayOpen,
            enabled = config.unfocusedMenuBlurEnabled,
            blurDp = config.unfocusedMenuBlurDp
        )

        if (remoteUiState.phase != ConnectionPhase.DISCONNECTED && !hideChrome) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
            ) {
                TvStatusChip(
                    state = remoteUiState,
                    onClick = {
                        if (remoteUiState.phase == ConnectionPhase.CONNECTED) {
                            viewModel.setRemoteScreenOpen(true)
                        } else {
                            viewModel.setPairingSheetOpen(true)
                        }
                    },
                    onCancelTransfer = viewModel::cancelActiveTransfers
                )
            }
        }

        TvDetectedPromptBanner(
            detectedTv = if (!remoteUiState.openPairingSheet &&
                remoteUiState.phase == ConnectionPhase.DISCONNECTED
            ) {
                remoteUiState.pendingTvPrompt
            } else {
                null
            },
            onConnect = viewModel::confirmPendingTvPrompt,
            onDismiss = viewModel::dismissPendingTvPrompt,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (hideChrome) 24.dp else 92.dp)
        )
    }
}

@Composable
private fun FirstRunPermissionsDialog(
    recordAudioGranted: Boolean,
    postNotificationsGranted: Boolean,
    bluetoothConnectGranted: Boolean,
    notificationAccessGranted: Boolean,
    onAllowAll: () -> Unit,
    onOpenMediaAccess: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = glassContainerColor(alphaBoost = 0.14f),
        modifier = Modifier
            .bouncyPopOnEnter(triggerKey = "first_run_permissions")
            .testTag("first_run_permissions_dialog"),
        icon = {
            Icon(
                imageVector = Icons.Default.NotificationsActive,
                contentDescription = "Permissions setup",
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Enable Notification & Media Access")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Allow Notification and Media Access so MXM Vis can read External Player Sessions and display track metadata & synced lyrics.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PermissionStatusRow(
                    title = "Audio & Visualizer Session",
                    granted = recordAudioGranted
                )
                PermissionStatusRow(
                    title = "Notifications",
                    granted = postNotificationsGranted
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PermissionStatusRow(
                        title = "Bluetooth Audio Devices",
                        granted = bluetoothConnectGranted
                    )
                }
                PermissionStatusRow(
                    title = "Notification & Media Access",
                    granted = notificationAccessGranted
                )
                if (!notificationAccessGranted) {
                    OutlinedButton(
                        onClick = onOpenMediaAccess,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_notification_access_button")
                    ) {
                        Text("Open Media & Notification Access")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onAllowAll,
                modifier = Modifier.testTag("grant_first_run_permissions_button")
            ) {
                Text("Grant All")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("dismiss_first_run_permissions_button")
            ) {
                Text("Later")
            }
        }
    )
}

@Composable
private fun PermissionStatusRow(
    title: String,
    granted: Boolean
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (granted) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            if (granted) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Granted",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Granted",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Text(
                    text = "Required",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

private fun hasPermission(context: Context, permission: String): Boolean {
    return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
