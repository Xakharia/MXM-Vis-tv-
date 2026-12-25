package com.example.tv

import android.app.Activity
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.AudioAnalysisFrame
import com.example.model.BUNDLED_VISUALIZER_VIDEOS
import com.example.model.LyricEngineStyle
import com.example.model.PlaybackMetadata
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
import com.example.ui.visualizer.VideoFitMode
import com.example.ui.visualizer.VisualizerStageHost
import com.example.ui.visualizer.rememberGlobalSmokeController
import com.example.viewmodel.MainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
    val frame by viewModel.analysisFrame.collectAsStateWithLifecycle()
    val albumBitmap by viewModel.albumBitmap.collectAsStateWithLifecycle()
    val albumColors by viewModel.albumAccentColors.collectAsStateWithLifecycle()
    val tvUi by viewModel.tvHostUiState.collectAsStateWithLifecycle()
    val volumePercent by viewModel.mediaVolumePercent.collectAsStateWithLifecycle()

    var settingsOpen by remember { mutableStateOf(false) }
    var bigLyricsForced by remember { mutableStateOf(false) }
    var isIdleFaded by remember { mutableStateOf(false) }
    var showVolumeHud by remember { mutableStateOf(false) }
    var volumeHudText by remember { mutableIntStateOf(volumePercent) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }
    var showExitToast by remember { mutableStateOf(false) }
    var showForgetDialog by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var trackBannerText by remember { mutableStateOf<String?>(null) }
    var lastKeyInteractMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var lastTrackTitle by remember { mutableStateOf(playback.title) }

    val stageFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val phaseState = remember { mutableFloatStateOf(0f) }
    val peaks = remember { FloatArray(68) }

    // Subtle built-in test signal when idle or remote stream has timed out (>3s)
    val hasLiveInput = tvUi.hasActiveRemoteStream || tvUi.isReceivingPcmStream || (playback.isPlaying && frame.rms > 0.005f) || frame.rms > 0.015f
    val useIdleSignal = !tvUi.isPhoneConnected || !hasLiveInput

    val idleSpectrum = remember { FloatArray(64) }
    val idleWaveform = remember { FloatArray(128) }
    var idleFrameSnapshot by remember { mutableStateOf(AudioAnalysisFrame(spectrum = idleSpectrum, waveform = idleWaveform)) }
    LaunchedEffect(config.animationSpeed, config.targetFps, tvUi.tvProfile.maxFps, useIdleSignal) {
        val fps = config.targetFps.coerceIn(24, tvUi.tvProfile.maxFps)
        val minIntervalNs = (1_000_000_000L / fps).coerceAtLeast(8_000_000L)
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L || nowNs - lastNs >= minIntervalNs) {
                    val dt = if (lastNs == 0L) 0.016f else ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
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

    // Transient HUD timers
    LaunchedEffect(showVolumeHud, volumeHudText) {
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
                val allIds = BUNDLED_VISUALIZER_VIDEOS.map { it.id } + tvUi.phoneVideoLibrary.map { it.id }
                if (allIds.isNotEmpty()) {
                    val idx = allIds.indexOf(config.selectedVideoId)
                    val nextId = allIds[(idx + 1) % allIds.size]
                    viewModel.requestVideoFromPhone(nextId)
                }
                true
            }
            else -> false
        }
    }

    val activeFrameProvider: () -> AudioAnalysisFrame = {
        if (useIdleSignal) idleFrameSnapshot else frame
    }
    val stageConfig = remember(config, tvUi.tvProfile.maxFps) {
        val maxFps = tvUi.tvProfile.maxFps
        if (config.targetFps > maxFps) config.copy(targetFps = maxFps) else config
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

    CompositionLocalProvider(com.example.ui.components.LocalGlassStyleConfig provides tvGlassConfig) {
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
        // 1) Full-bleed visualizer or video stage (center-crop, NO 90° rotation on TV)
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
            trackVideoMotion = config.cinemaMatchVideoMotion,
            isFullscreenStage = true,
            isTvHost = true,
            tvProfile = tvUi.tvProfile,
            videoFitMode = VideoFitMode.CENTER_CROP_NO_ROTATE,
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
                                showVolumeHud = true
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER -> {
                                noteKey()
                                if (native.isLongPress || native.repeatCount == 1) {
                                    bigLyricsForced = !bigLyricsForced
                                } else if (native.repeatCount == 0) {
                                    runCatching { playPauseFocus.requestFocus() }
                                }
                                true
                            }
                            else -> false
                        }
                    } else false
                }
                .focusable()
        )

        // 2) Lyrics Overlay (RTL-aware for Farsi/Arabic!)
        if ((config.showLyricsOverlay || bigLyricsForced) && tvUi.isPhoneConnected) {
            val activeText = lyricsState.lyrics?.lines?.getOrNull(lyricsState.activeLineIndex)?.text.orEmpty()
            val layoutDir = if (isRtlLyricText(activeText)) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 48.dp, end = 48.dp, top = 27.dp, bottom = 148.dp)
                ) {
                    if (tvUi.lyricsStatusNoLyrics && lyricsState.lyrics == null) {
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
                            activeLine = lyricsState.lyrics?.lines?.getOrNull(lyricsState.activeLineIndex),
                            allLines = lyricsState.lyrics?.lines.orEmpty(),
                            playback = playback,
                            syncOffsetMs = lyricsState.syncOffsetMs,
                            isSyncedLyrics = lyricsState.lyrics?.isSynced ?: true,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        com.example.ui.components.FadeBlurAnimatedContent(
                            targetState = config.lyricEngineStyle,
                            allowHardwareBlur = allowTvHardwareBlur,
                            durationMs = 280,
                            maxBlurDp = 12f,
                            label = "tv_lyric_engine"
                        ) { engineStyle ->
                            when (engineStyle) {
                                LyricEngineStyle.MODERN -> ModernKineticLyricsOverlay(
                                    lyricsState = lyricsState,
                                    playback = playback,
                                    frame = activeFrameProvider(),
                                    animationStyle = config.modernLyricAnimationStyle,
                                    wordMode = config.modernLyricWordMode,
                                    wordZoomEnabled = config.modernLyricWordZoomEnabled,
                                    wordZoomLevel = config.wordZoomLevel,
                                    wordGapScale = config.wordGapScale,
                                    charPreZoomEnabled = config.lyricCharPreZoomEnabled,
                                    neonStyle = config.modernLyricNeonStyle,
                                    intensity = config.modernLyricIntensity,
                                    speed = config.modernLyricSpeed,
                                    animationsEnabled = config.modernLyricAnimationsEnabled,
                                    albumPrimary = albumColors.first,
                                    albumSecondary = albumColors.second,
                                    compact = false,
                                    offsetXFrac = config.modernLyricOffsetX,
                                    offsetYFrac = config.modernLyricOffsetY,
                                    dragEnabled = false,
                                    modifier = Modifier.fillMaxSize()
                                )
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
                                    matchVideoMotion = config.cinemaMatchVideoMotion,
                                    isVideoBackground = config.activeStyle.isVideoBackground,
                                    compact = false,
                                    modifier = Modifier.fillMaxSize()
                                )
                                LyricEngineStyle.CLASSIC -> BigVisualizerLyricsOverlay(
                                    lyricText = activeText,
                                    config = config,
                                    albumBitmap = albumBitmap,
                                    albumPrimary = albumColors.first,
                                    albumSecondary = albumColors.second,
                                    activeLine = lyricsState.lyrics?.lines?.getOrNull(lyricsState.activeLineIndex),
                                    allLines = lyricsState.lyrics?.lines.orEmpty(),
                                    playback = playback,
                                    syncOffsetMs = lyricsState.syncOffsetMs,
                                    isSyncedLyrics = lyricsState.lyrics?.isSynced ?: true,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
        }

        // Foreground wispy smoke curls drifting across the lyrics while keeping text legible
        GlobalSmokeCanvasLayer(
            controller = tvSmokeController,
            layer = GlobalSmokeLayer.FRONT,
            modifier = Modifier.fillMaxSize()
        )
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
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            TvWaitingOverlay(
                tvUi = tvUi,
                onOpenSettings = { settingsOpen = true }
            )
        }

        // 4) Track-change 4-second banner when compact player bar is idle-faded
        AnimatedVisibility(
            visible = trackBannerText != null && isIdleFaded,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 34.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xCC090E1A),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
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

        // 5) Volume HUD indicator on Up/Down keys
        AnimatedVisibility(
            visible = showVolumeHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 48.dp, top = 34.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xD9090E1A),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    Text(
                        text = "$volumeHudText%",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }

        // 6) Exit double-Back toast
        AnimatedVisibility(
            visible = showExitToast,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 145.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xE0111827)
            ) {
                Text(
                    text = stringResource(R.string.tv_exit_toast),
                    fontSize = 16.sp,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp)
                )
            }
        }

        // 7) Error banner
        tvUi.errorBanner?.let { errText ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 48.dp, top = 34.dp)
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
