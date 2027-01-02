package com.example.tv

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.core.content.ContextCompat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.AudioAnalysisFrame
import com.example.model.AudioInputSource
import com.example.model.BUNDLED_VISUALIZER_VIDEOS
import com.example.model.LyricEngineStyle
import com.example.model.PlaybackMetadata
import com.example.model.RenderEngineMode
import com.example.model.TvVideoPlaybackMode
import com.example.model.VisualizerConfig
import com.example.remote.AudioMode
import com.example.remote.TvPerformanceProfile
import com.example.ui.components.UnfocusedDimScrim
import com.example.ui.components.unfocusedMenuBlur
import com.example.ui.lyrics.BigVisualizerLyricsOverlay
import com.example.ui.lyrics.CinemaKineticLyricsOverlay
import com.example.ui.lyrics.ModernKineticLyricsOverlay
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.visualizer.GlobalSmokeCanvasLayer
import com.example.ui.visualizer.GlobalSmokeLayer
import com.example.ui.visualizer.StageFpsMeter
import com.example.ui.visualizer.VideoFitMode
import com.example.ui.visualizer.VisualizerStageHost
import com.example.ui.visualizer.rememberGlobalSmokeController
import com.example.viewmodel.MainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

/**
 * Full-screen landscape Android TV Host experience.
 * Operates completely with D-pad, OK, Back, Menu, media keys, and optional color keys.
 */
@Composable
fun TvHostApp(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val config by viewModel.visualizerConfig.collectAsStateWithLifecycle()
    val playback by viewModel.currentPlayback.collectAsStateWithLifecycle()
    val lyricsState by viewModel.lyricsState.collectAsStateWithLifecycle()
    val albumBitmap by viewModel.albumBitmap.collectAsStateWithLifecycle()
    val albumColors by viewModel.albumAccentColors.collectAsStateWithLifecycle()
    val tvUi by viewModel.tvHostUiState.collectAsStateWithLifecycle()
    val volumePercent by viewModel.mediaVolumePercent.collectAsStateWithLifecycle()
    val isVolumeMuted by viewModel.isMediaVolumeMuted.collectAsStateWithLifecycle()
    val isVolumeFixed by viewModel.isVolumeFixed.collectAsStateWithLifecycle()
    val volumeChangedEvent by viewModel.volumeChangedEvent.collectAsStateWithLifecycle()
    val activeInputSource by viewModel.activeInputSource.collectAsStateWithLifecycle()
    val engineStatus by viewModel.engineStatus.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var settingsOpen by remember { mutableStateOf(false) }
    var bigLyricsForced by remember { mutableStateOf(false) }
    var isIdleFaded by remember { mutableStateOf(false) }
    var showVolumeHud by remember { mutableStateOf(false) }
    var volumeHudText by remember { mutableIntStateOf(volumePercent) }
    var volumeHudMuted by remember { mutableStateOf(isVolumeMuted) }
    var volumeHudTrigger by remember { mutableLongStateOf(0L) }
    var pendingRecordAudioSource by remember { mutableStateOf<AudioInputSource?>(null) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }
    var showExitToast by remember { mutableStateOf(false) }
    var showForgetDialog by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var trackBannerText by remember { mutableStateOf<String?>(null) }
    var lyricStyleBanner by remember { mutableStateOf<String?>(null) }
    var lastCenterTapMs by remember { mutableLongStateOf(0L) }
    var lastKeyInteractMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var lastTrackTitle by remember { mutableStateOf(playback.title) }

    DisposableEffect(tvUi.showFpsOverlay) {
        StageFpsMeter.isEnabled = tvUi.showFpsOverlay
        onDispose {
            StageFpsMeter.isEnabled = false
        }
    }

    val recordAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingRecordAudioSource
        pendingRecordAudioSource = null
        if (granted && pending != null) {
            viewModel.setTvLocalInputSource(pending)
        }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.setTvLocalInputSource(AudioInputSource.PLAYBACK_CAPTURE)
            viewModel.startPlaybackCaptureWithProjection(result.resultCode, data)
        }
    }

    val localAudioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.playLocalAudioUriOnTv(uri)
        }
    }

    val localVideoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importTvLocalVideos(uris)
        }
    }

    // Rotate playlist every 30s when Video Background is active and mode is ROTATE_30S
    LaunchedEffect(
        config.activeStyle,
        tvUi.tvVideoPlaybackMode,
        tvUi.tvVideoPlaylistIds,
        tvUi.tvLocalVideos,
        config.selectedVideoId
    ) {
        if (config.activeStyle.isVideoBackground &&
            tvUi.tvVideoPlaybackMode == TvVideoPlaybackMode.ROTATE_30S
        ) {
            delay(30_000L)
            viewModel.advanceTvVideoPlaylist()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshMediaVolume(notifyIfChanged = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val stageFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val phaseState = remember { mutableFloatStateOf(0f) }
    val peaks = remember { FloatArray(68) }

    // Subtle built-in test signal when idle or remote stream has timed out (>3s)
    var hasAudioEnergy by remember { mutableStateOf(false) }
    val hasLiveInput = tvUi.hasActiveRemoteStream || tvUi.isReceivingPcmStream || hasAudioEnergy
    val useIdleSignal = !tvUi.isPhoneConnected || !hasLiveInput

    val idleSpectrum = remember { FloatArray(64) }
    val idleWaveform = remember { FloatArray(128) }
    var idleFrameSnapshot by remember { mutableStateOf(AudioAnalysisFrame(spectrum = idleSpectrum, waveform = idleWaveform)) }
    LaunchedEffect(config.animationSpeed, config.targetFps, tvUi.tvProfile.maxFps, useIdleSignal, playback.isPlaying) {
        val fps = config.targetFps.coerceIn(24, tvUi.tvProfile.maxFps)
        val minIntervalNs = (1_000_000_000L / fps).coerceAtLeast(8_000_000L)
        var lastNs = 0L
        var lastEnergyCheckNs = 0L
        while (isActive) {
            withFrameNanos { nowNs ->
                if (nowNs - lastEnergyCheckNs >= 250_000_000L) {
                    lastEnergyCheckNs = nowNs
                    val curRms = viewModel.analysisFrame.value.rms
                    val active = (playback.isPlaying && curRms > 0.004f) || curRms > 0.012f
                    if (active != hasAudioEnergy) {
                        hasAudioEnergy = active
                    }
                }
                if (lastNs == 0L || nowNs - lastNs >= minIntervalNs) {
                    val dt = if (lastNs == 0L) 0.016f else ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.35f)
                    lastNs = nowNs
                    phaseState.floatValue += dt * config.animationSpeed
                    if (useIdleSignal) {
                        val p = phaseState.floatValue
                        var bassSum = 0f
                        var midSum = 0f
                        var trebleSum = 0f
                        for (i in 0 until 64) {
                            val v = (0.22f + 0.16f * abs(sin(p * 1.4f + i * 0.22f))).coerceIn(0f, 1f)
                            idleSpectrum[i] = v
                            if (i < 8) bassSum += v
                            else if (i in 12..31) midSum += v
                            else if (i in 40..55) trebleSum += v
                        }
                        for (i in 0 until 128) {
                            idleWaveform[i] = (0.24f * sin(p * 2.4f + i * 0.12f))
                        }
                        idleFrameSnapshot = AudioAnalysisFrame(
                            spectrum = idleSpectrum,
                            waveform = idleWaveform,
                            bass = bassSum / 8f,
                            mid = midSum / 20f,
                            treble = trebleSum / 16f,
                            rms = 0.25f
                        )
                    }
                }
            }
        }
    }

    // Idle fade logic: fade TV controls + bottom progress strip to 70% transparent after inactivity
    LaunchedEffect(tvUi.autoHideSeconds, lastKeyInteractMs, settingsOpen) {
        if (tvUi.autoHideSeconds <= 0 || settingsOpen) {
            isIdleFaded = false
            return@LaunchedEffect
        }
        isIdleFaded = false
        delay(tvUi.autoHideSeconds * 1000L)
        isIdleFaded = true
    }

    // Show track title/artist for 4 seconds on track change when bar is idle-faded
    LaunchedEffect(playback.title, playback.artist) {
        if (playback.title.isNotBlank() && playback.title != "No Track Playing" && playback.title != lastTrackTitle) {
            lastTrackTitle = playback.title
            if (isIdleFaded) {
                trackBannerText = if (playback.artist.isNotBlank()) "${playback.title} — ${playback.artist}" else playback.title
                delay(4_000L)
                trackBannerText = null
            }
        }
    }

    // Sync volume HUD popup whenever actual TV volume changes from any source
    LaunchedEffect(volumeChangedEvent) {
        if (volumeChangedEvent > 0L) {
            volumeHudText = volumePercent
            volumeHudMuted = isVolumeMuted
            volumeHudTrigger = volumeChangedEvent
            showVolumeHud = true
        }
    }

    // Transient HUD timers
    LaunchedEffect(showVolumeHud, volumeHudTrigger, volumeHudText, volumeHudMuted) {
        if (showVolumeHud) {
            delay(1_800L)
            showVolumeHud = false
        }
    }
    LaunchedEffect(showExitToast) {
        if (showExitToast) {
            delay(2_000L)
            showExitToast = false
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshMediaVolume(notifyIfChanged = false)
        runCatching { stageFocus.requestFocus() }
    }

    // Back handling on stage: double-press within 2s exits
    BackHandler(enabled = !settingsOpen) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBackPressMs <= 2_000L) {
            activity?.finish()
        } else {
            lastBackPressMs = now
            showExitToast = true
        }
    }

    fun noteKey() {
        lastKeyInteractMs = SystemClock.elapsedRealtime()
        if (isIdleFaded) isIdleFaded = false
    }

    fun handleGlobalKeys(native: KeyEvent, type: KeyEventType): Boolean {
        if (type != KeyEventType.KeyDown) return false
        noteKey()
        return when (native.keyCode) {
            KeyEvent.KEYCODE_MENU -> {
                settingsOpen = !settingsOpen
                if (!settingsOpen) runCatching { settingsFocus.requestFocus() }
                true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                viewModel.tvTogglePlayPause(); true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (!playback.isPlaying) viewModel.tvTogglePlayPause(); true
            }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (playback.isPlaying) viewModel.tvTogglePlayPause(); true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                viewModel.tvNextTrack(); true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                viewModel.tvPrevTrack(); true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                viewModel.tvSeekTo(playback.positionMs + 10_000L); true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                viewModel.tvSeekTo((playback.positionMs - 10_000L).coerceAtLeast(0L)); true
            }
            // Optional color keys
            KeyEvent.KEYCODE_PROG_RED -> {
                viewModel.cycleColorScheme(); true
            }
            KeyEvent.KEYCODE_PROG_GREEN -> {
                val next = !config.showLyricsOverlay
                viewModel.setTvLyricsUserChoice(next)
                viewModel.updateVisualizerConfig { it.copy(showLyricsOverlay = next) }
                true
            }
            KeyEvent.KEYCODE_PROG_YELLOW -> {
                viewModel.toggleFavoriteStyle(config.styleIndex); true
            }
            KeyEvent.KEYCODE_PROG_BLUE -> {
                viewModel.advanceTvVideoPlaylist()
                true
            }
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE -> {
                // Let Android TV adjust the real hardware/system volume, then sync & show our fading popup box
                scope.launch {
                    delay(60L)
                    viewModel.refreshMediaVolume(notifyIfChanged = false, forceNotify = true)
                }
                false
            }
            else -> false
        }
    }

    val activeFrameProvider: () -> AudioAnalysisFrame = {
        if (useIdleSignal) idleFrameSnapshot else viewModel.analysisFrame.value
    }
    val stageConfig = remember(config, tvUi.tvProfile) {
        tvUi.tvProfile.applyToConfig(config, enableWhenNotSlow = false)
    }

    val tvSmokeController = rememberGlobalSmokeController(
        config = config,
        albumBitmap = albumBitmap,
        paused = false,
        forceDisableSmoke = !tvUi.tvProfile.smokeEnabled
    )

    val anyTvOverlayOpen = settingsOpen ||
        tvUi.pendingApproval != null ||
        showForgetDialog ||
        showClearCacheDialog
    val isSlowTv = tvUi.tvProfile == TvPerformanceProfile.SLOW
    val allowTvHardwareBlur = !isSlowTv
    val baseGlass = com.example.ui.components.LocalGlassStyleConfig.current
    val tvGlassConfig = remember(isSlowTv, baseGlass) {
        if (isSlowTv) {
            com.example.ui.components.GlassStyleConfig(
                enabled = false,
                opacity = 1.0f,
                animationsEnabled = false
            )
        } else {
            baseGlass
        }
    }

    CompositionLocalProvider(
        com.example.ui.components.LocalGlassStyleConfig provides tvGlassConfig,
        com.example.ui.visualizer.LocalAppTiltEnabled provides (stageConfig.tiltEnabled && tvUi.tvProfile.tiltEnabled)
    ) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { ev -> handleGlobalKeys(ev.nativeKeyEvent, ev.type) }
            .testTag("tv_host_root")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isSlowTv) {
                        Modifier
                    } else {
                        Modifier.unfocusedMenuBlur(
                            active = anyTvOverlayOpen,
                            enabled = config.unfocusedMenuBlurEnabled,
                            blurDp = config.unfocusedMenuBlurDp,
                            allowHardwareBlur = allowTvHardwareBlur
                        )
                    }
                )
        ) {
        // 1) Full-bleed unified layered stage: Visualizer + Sands + Lightning/Flash + Smoke + Lyrics in ONE engine
        val unifiedLayeredEngineActive =
            !stageConfig.activeStyle.isDepthFamily &&
                !stageConfig.activeStyle.isVideoBackground &&
                (stageConfig.renderEngineMode.isFilament ||
                    stageConfig.renderEngineMode.isOpenGl ||
                    stageConfig.renderEngineMode == RenderEngineMode.SURFACE_HARDWARE_2D ||
                    stageConfig.renderEngineMode == RenderEngineMode.SURFACE_SOFTWARE_2D ||
                    stageConfig.renderEngineMode == RenderEngineMode.STANDARD)
        val hasLyricsToDraw = tvUi.isPhoneConnected &&
            config.showLyricsOverlay &&
            !bigLyricsForced &&
            !(tvUi.lyricsStatusNoLyrics && lyricsState.lyrics == null)
        val renderLyricsInsideEngine = false
        val cycleTvLyricStyle: () -> Unit = {
            val nextStyle = config.lyricEngineStyle.next()
            viewModel.updateVisualizerConfig { it.copy(lyricEngineStyle = nextStyle) }
            lyricStyleBanner = "Lyric Style: ${nextStyle.label}"
        }

        LaunchedEffect(lyricStyleBanner) {
            if (lyricStyleBanner != null) {
                delay(1800L)
                lyricStyleBanner = null
            }
        }

        VisualizerStageHost(
            frameProvider = activeFrameProvider,
            config = stageConfig,
            phaseProvider = { phaseState.floatValue },
            peaks = peaks,
            albumBitmap = albumBitmap,
            albumColors = albumColors,
            playback = playback,
            lyricsState = lyricsState,
            compactLyrics = false,
            trackVideoMotion = false,
            isFullscreenStage = true,
            isTvHost = true,
            tvProfile = tvUi.tvProfile,
            tvRenderResolution = tvUi.tvRenderResolution,
            renderPlainLyricsInGl = false,
            showUnifiedLyrics = false,
            videoFitMode = VideoFitMode.CENTER_CROP_NO_ROTATE,
            videoLooping = tvUi.tvVideoPlaybackMode != TvVideoPlaybackMode.LOOP_PLAYLIST,
            onVideoEnded = { viewModel.advanceTvVideoPlaylist() },
            onVideoError = { badVideo -> viewModel.handleTvVideoPlaybackError(badVideo) },
            globalSmokeController = tvSmokeController,
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(stageFocus)
                .onPreviewKeyEvent { ev ->
                    if (settingsOpen) return@onPreviewKeyEvent false
                    val native = ev.nativeKeyEvent
                    if (ev.type == KeyEventType.KeyDown) {
                        when (native.keyCode) {
                            KeyEvent.KEYCODE_DPAD_LEFT,
                            KeyEvent.KEYCODE_DPAD_RIGHT,
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                noteKey()
                                runCatching { playPauseFocus.requestFocus() }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_UP -> {
                                noteKey()
                                volumeHudText = viewModel.adjustTvVolume(1)
                                volumeHudMuted = viewModel.isMediaVolumeMuted.value
                                volumeHudTrigger += 1L
                                showVolumeHud = true
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER -> {
                                noteKey()
                                if (native.isLongPress || native.repeatCount == 1) {
                                    bigLyricsForced = !bigLyricsForced
                                } else if (native.repeatCount == 0) {
                                    val nowMs = SystemClock.elapsedRealtime()
                                    if (nowMs - lastCenterTapMs in 80L..420L) {
                                        lastCenterTapMs = 0L
                                        cycleTvLyricStyle()
                                    } else {
                                        lastCenterTapMs = nowMs
                                        runCatching { playPauseFocus.requestFocus() }
                                    }
                                }
                                true
                            }
                            else -> false
                        }
                    } else false
                }
                .focusable()
        )

        // 2) Compose Lyrics Overlay rendered directly above the visualizer stage
        val tvLines = lyricsState.lyrics?.lines.orEmpty()
        val tvCanShowLyrics = (config.showLyricsOverlay || bigLyricsForced) &&
            !renderLyricsInsideEngine &&
            (tvUi.isPhoneConnected || tvLines.isNotEmpty())
        if (tvCanShowLyrics) {
            val resolvedTvLine = if (tvLines.isNotEmpty()) {
                tvLines.getOrNull(lyricsState.activeLineIndex.coerceIn(0, tvLines.lastIndex))
            } else {
                null
            }
            val activeText = resolvedTvLine?.text.orEmpty()
            val layoutDir = if (isRtlLyricText(activeText)) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(5f)
                        .padding(horizontal = 8.dp, vertical = 12.dp)
                ) {
                    if (tvUi.lyricsStatusNoLyrics && tvLines.isEmpty()) {
                        Text(
                            text = stringResource(R.string.tv_no_lyrics),
                            fontSize = 18.sp,
                            color = Color.White.copy(alpha = 0.5f),
                            modifier = Modifier.align(Alignment.Center)
                        )
                    } else if (bigLyricsForced) {
                        BigVisualizerLyricsOverlay(
                            lyricText = activeText,
                            config = config,
                            albumBitmap = albumBitmap,
                            albumPrimary = albumColors.first,
                            albumSecondary = albumColors.second,
                            activeLine = resolvedTvLine,
                            allLines = tvLines,
                            playback = playback,
                            syncOffsetMs = lyricsState.syncOffsetMs,
                            isSyncedLyrics = lyricsState.lyrics?.isSynced ?: true,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        when (config.lyricEngineStyle) {
                            LyricEngineStyle.KINETIC -> CinemaKineticLyricsOverlay(
                                lyricsState = lyricsState,
                                playback = playback,
                                frame = activeFrameProvider(),
                                intensity = config.cinemaIntensity,
                                speed = config.cinemaSpeed,
                                scale = config.cinemaScale,
                                spacing = config.cinemaSpacing,
                                opacity = config.cinemaOpacity,
                                colorMode = config.cinemaColorMode,
                                albumPrimary = albumColors.first,
                                albumSecondary = albumColors.second,
                                albumBitmap = albumBitmap,
                                matchVideoMotion = false,
                                isVideoBackground = config.activeStyle.isVideoBackground,
                                compact = false,
                                fitWithinBounds = true,
                                reportSmokeObstacles = tvUi.tvProfile.smokeEnabled,
                                onDoubleTapLyric = cycleTvLyricStyle,
                                modifier = Modifier.fillMaxSize()
                            )
                            else -> com.example.ui.lyrics.presets.LyricPresetHost(
                                style = config.lyricEngineStyle,
                                lyricsState = lyricsState,
                                playback = playback,
                                frame = activeFrameProvider(),
                                presetConfig = config.lyricPresetConfig,
                                fontFamilyChoice = config.lyricFontFamily,
                                albumPrimary = albumColors.first ?: Color(0xFF00E5FF),
                                albumSecondary = albumColors.second ?: Color(0xFFFF5282),
                                compact = false,
                                showBackground = false,
                                showAdaptiveBadge = false,
                                onDoubleTapLyric = cycleTvLyricStyle,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = lyricStyleBanner != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 28.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.Black.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                        ) {
                            Text(
                                text = lyricStyleBanner.orEmpty(),
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        // Foreground wispy smoke Compose fallback only for Video Background / Depth Stage
        if (!unifiedLayeredEngineActive) {
            GlobalSmokeCanvasLayer(
                controller = tvSmokeController,
                layer = GlobalSmokeLayer.FRONT,
                modifier = Modifier.fillMaxSize()
            )
        }
        }

        if (!isSlowTv) {
            UnfocusedDimScrim(
                active = anyTvOverlayOpen,
                enabled = config.unfocusedMenuBlurEnabled,
                blurDp = config.unfocusedMenuBlurDp,
                hardwareBlurActive = allowTvHardwareBlur && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
            )
        }

        // 3) Waiting & Pairing Overlay (when no phone connected)
        AnimatedVisibility(
            visible = !tvUi.isPhoneConnected && !settingsOpen && !playback.isPlaying,
            enter = if (isSlowTv) EnterTransition.None else fadeIn(),
            exit = if (isSlowTv) ExitTransition.None else fadeOut()
        ) {
            TvWaitingOverlay(
                tvUi = tvUi,
                onSetTvProfile = viewModel::setTvPerformanceProfile,
                onOpenSettings = { settingsOpen = true }
            )
        }

        // 4) Track-change 4-second banner when compact player bar is idle-faded
        AnimatedVisibility(
            visible = trackBannerText != null && isIdleFaded,
            enter = if (isSlowTv) EnterTransition.None else fadeIn(),
            exit = if (isSlowTv) ExitTransition.None else fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 34.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = if (isSlowTv) Color(0xFF090E1A) else Color(0xCC090E1A),
                border = BorderStroke(1.dp, if (isSlowTv) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
            ) {
                Text(
                    text = trackBannerText.orEmpty(),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)
                )
            }
        }

        // 5) Small volume popup box with fade-in and fade-out animation (always fades, including Slow TV)
        AnimatedVisibility(
            visible = showVolumeHud,
            enter = fadeIn(animationSpec = tween(durationMillis = 180)),
            exit = fadeOut(animationSpec = tween(durationMillis = 360)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 48.dp, top = 34.dp)
                .testTag("tv_volume_popup")
        ) {
            val volIcon = when {
                volumeHudMuted || volumeHudText == 0 -> Icons.AutoMirrored.Filled.VolumeOff
                volumeHudText < 50 -> Icons.AutoMirrored.Filled.VolumeDown
                else -> Icons.AutoMirrored.Filled.VolumeUp
            }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (isSlowTv) Color(0xFF090E1A) else Color(0xE0090E1A),
                border = BorderStroke(1.dp, if (isSlowTv) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.50f))
            ) {
                Column(
                    modifier = Modifier
                        .width(72.dp)
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = volIcon,
                        contentDescription = "TV volume",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Box(
                        modifier = Modifier
                            .width(6.dp)
                            .height(104.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        val frac = if (volumeHudMuted) 0f else (volumeHudText / 100f).coerceIn(0f, 1f)
                        if (frac > 0f) {
                            Box(
                                modifier = Modifier
                                    .width(6.dp)
                                    .fillMaxHeight(frac)
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                    Text(
                        text = if (volumeHudMuted || volumeHudText == 0) "Mute" else "$volumeHudText%",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1
                    )
                    if (isVolumeFixed) {
                        Text(
                            text = "Fixed",
                            fontSize = 9.sp,
                            color = Color(0xFFFFB74D),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // 6) Exit double-Back toast
        AnimatedVisibility(
            visible = showExitToast,
            enter = if (isSlowTv) EnterTransition.None else fadeIn(),
            exit = if (isSlowTv) ExitTransition.None else fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 145.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = if (isSlowTv) Color(0xFF111827) else Color(0xE0111827)
            ) {
                Text(
                    text = stringResource(R.string.tv_exit_toast),
                    fontSize = 16.sp,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp)
                )
            }
        }

        // 6b) Optional live rendered FPS indicator at top-left (bare grey text, no box)
        if (tvUi.showFpsOverlay) {
            val measuredFps by StageFpsMeter.currentFps.collectAsStateWithLifecycle()
            Text(
                text = if (measuredFps > 0) "$measuredFps FPS" else "-- FPS",
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 8.sp,
                fontWeight = FontWeight.Normal,
                color = Color(0xFF8E95A0),
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 8.dp)
                    .testTag("tv_fps_overlay")
            )
        }

        // 7) Error banner
        tvUi.errorBanner?.let { errText ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 48.dp, top = if (tvUi.showFpsOverlay) 36.dp else 34.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(errText, color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 15.sp)
                    TextButton(onClick = { viewModel.dismissTvError() }) {
                        Text("OK", color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }

        // 8) Compact bottom player bar inside safe area (fades to 70% transparent when idle)
        TvCompactPlayerBar(
            visible = !settingsOpen,
            isIdleFaded = isIdleFaded,
            playback = playback,
            albumBitmap = albumBitmap,
            volumePercent = volumePercent,
            isVolumeMuted = isVolumeMuted,
            tvUi = tvUi,
            activeStyleTitle = config.activeStyle.title,
            playPauseFocusRequester = playPauseFocus,
            settingsFocusRequester = settingsFocus,
            onPrev = { noteKey(); viewModel.tvPrevTrack() },
            onTogglePlayPause = { noteKey(); viewModel.tvTogglePlayPause() },
            onNext = { noteKey(); viewModel.tvNextTrack() },
            onPrevVisualizer = { noteKey(); viewModel.cycleVisualizer(-1) },
            onNextVisualizer = { noteKey(); viewModel.cycleVisualizer(1) },
            onOpenSettings = { noteKey(); settingsOpen = true },
            onReturnToStage = { noteKey(); runCatching { stageFocus.requestFocus() } },
            onAnyKey = ::noteKey,
            fastFlatMode = isSlowTv,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 48.dp, end = 48.dp, bottom = 36.dp)
        )

        // 8b) Very thin bottom music progress bar with breathing position ball & tiny timestamps
        TvBottomProgressStrip(
            visible = !settingsOpen,
            isIdleFaded = isIdleFaded,
            playback = playback,
            onSeekTo = { noteKey(); viewModel.tvSeekTo(it) },
            onTogglePlayPause = { noteKey(); viewModel.tvTogglePlayPause() },
            onAnyKey = ::noteKey,
            fastFlatMode = isSlowTv,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 4.dp)
        )

        // 9) Slide-in right settings panel (42% width; flat opaque instant panel on Slow TV)
        TvSettingsPanel(
            visible = settingsOpen,
            config = config,
            tvUi = tvUi,
            syncOffsetMs = lyricsState.syncOffsetMs,
            isForceTvMode = viewModel.remoteUiState.collectAsStateWithLifecycle().value.forceTvMode,
            onClose = {
                settingsOpen = false
                runCatching { settingsFocus.requestFocus() }
            },
            onUpdateConfig = viewModel::updateVisualizerConfig,
            onSelectStyle = viewModel::selectVisualizerStyle,
            onToggleFavorite = viewModel::toggleFavoriteStyle,
            onAdjustLyricsOffset = viewModel::adjustLyricsOffset,
            onSelectVideo = viewModel::requestVideoFromPhone,
            onSetAutoHide = viewModel::setTvAutoHideSeconds,
            onSetCacheLimitMb = viewModel::setTvCacheLimitMb,
            onSetLatencyMs = viewModel::setTvLatencyMs,
            onSetTvProfile = viewModel::setTvPerformanceProfile,
            onRunDiagnostics = { viewModel.runTvDiagnostics(applyRecommended = true) },
            onRequestClearCache = { showClearCacheDialog = true },
            onRequestForgetAll = { showForgetDialog = true },
            onExitForceTvMode = {
                viewModel.setForceTvMode(false)
                activity?.recreate()
            },
            onToggleTvLyrics = viewModel::setTvLyricsUserChoice,
            onSetTvRenderEngine = viewModel::setTvRenderEngineUserChoice,
            onSetTvCinemaColor = viewModel::setTvCinemaColorUserChoice,
            onSetTvVideoBrightness = viewModel::setTvVideoBrightnessUserChoice,
            onSetTvRenderResolution = viewModel::setTvRenderResolution,
            onToggleFpsOverlay = viewModel::setTvShowFpsOverlay,
            onApplyRecommendedEngine = { engine ->
                viewModel.setTvRenderEngineUserChoice(engine)
                viewModel.setRenderEngineMode(engine)
            },
            activeInputSource = activeInputSource,
            engineStatus = engineStatus,
            volumePercent = volumePercent,
            isVolumeMuted = isVolumeMuted,
            isVolumeFixed = isVolumeFixed,
            onSetTvAudioMode = { mode ->
                noteKey()
                viewModel.setTvAudioMode(mode)
            },
            onSetTvAnalysisMode = { mode ->
                noteKey()
                viewModel.setTvAnalysisMode(mode)
            },
            onSelectTvInputSource = { source ->
                noteKey()
                when (source) {
                    AudioInputSource.MICROPHONE,
                    AudioInputSource.EXTERNAL_SESSION -> {
                        val hasPerm = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasPerm) {
                            viewModel.setTvLocalInputSource(source)
                        } else {
                            pendingRecordAudioSource = source
                            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                    AudioInputSource.PLAYBACK_CAPTURE -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                            if (mgr != null) {
                                runCatching { mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent()) }
                            }
                        }
                    }
                    else -> viewModel.setTvLocalInputSource(source)
                }
            },
            onPickLocalAudioFileOnTv = {
                noteKey()
                runCatching { localAudioPickerLauncher.launch(arrayOf("audio/*")) }
            },
            onAddLocalVideos = {
                noteKey()
                runCatching { localVideoPickerLauncher.launch(arrayOf("video/*")) }
            },
            onRemoveLocalVideo = { id ->
                noteKey()
                viewModel.removeTvLocalVideo(id)
            },
            onToggleVideoInPlaylist = { id ->
                noteKey()
                viewModel.toggleTvVideoInPlaylist(id)
            },
            onSetVideoPlaybackMode = { mode ->
                noteKey()
                viewModel.setTvVideoPlaybackMode(mode)
            },
            onNextVideo = {
                noteKey()
                viewModel.advanceTvVideoPlaylist()
            },
            fastFlatMode = isSlowTv,
            modifier = Modifier.align(Alignment.CenterEnd)
        )

        // 10) Second-phone approval prompt
        tvUi.pendingApproval?.let { req ->
            AlertDialog(
                onDismissRequest = { viewModel.approveSecondPhone(false) },
                title = { Text(stringResource(R.string.tv_second_phone_title)) },
                text = { Text(stringResource(R.string.tv_second_phone_body, req.deviceName)) },
                confirmButton = {
                    Button(onClick = { viewModel.approveSecondPhone(true) }) {
                        Text(stringResource(R.string.tv_allow))
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { viewModel.approveSecondPhone(false) }) {
                        Text(stringResource(R.string.tv_deny))
                    }
                }
            )
        }

        if (showForgetDialog) {
            AlertDialog(
                onDismissRequest = { showForgetDialog = false },
                title = { Text(stringResource(R.string.tv_forget_all_title)) },
                text = { Text(stringResource(R.string.tv_forget_all_body)) },
                confirmButton = {
                    Button(onClick = {
                        viewModel.forgetAllPhonesOnTv()
                        showForgetDialog = false
                    }) {
                        Text("Forget")
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { showForgetDialog = false }) { Text("Cancel") }
                }
            )
        }

        if (showClearCacheDialog) {
            AlertDialog(
                onDismissRequest = { showClearCacheDialog = false },
                title = { Text(stringResource(R.string.tv_clear_cache_title)) },
                text = { Text(stringResource(R.string.tv_clear_cache_body)) },
                confirmButton = {
                    Button(onClick = {
                        viewModel.clearTvCache()
                        showClearCacheDialog = false
                    }) {
                        Text("Clear")
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { showClearCacheDialog = false }) { Text("Cancel") }
                }
            )
        }
    }
    }
}
