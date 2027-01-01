package com.example.viewmodel

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AAVisualizerApp
import com.example.audio.LocalAudioLibrary
import com.example.model.ALLOWED_FPS_OPTIONS
import com.example.model.AudioAnalysisFrame
import com.example.model.AudioInputSource
import com.example.model.BUNDLED_VISUALIZER_VIDEOS
import com.example.model.BigLyricAnimation
import com.example.model.BigLyricColorOption
import com.example.model.KineticLyricColorMode
import com.example.model.LyricDoubleTapAdvance
import com.example.model.LyricEngineStyle
import com.example.model.LyricFontFamily
import com.example.model.LyricFontSize
import com.example.model.LyricTransitionEffect
import com.example.model.LyricVisualEffect
import com.example.model.LyricsUiState
import com.example.model.ModernLyricAnimationStyle
import com.example.model.ModernLyricNeonStyle
import com.example.model.ModernLyricWordMode
import com.example.model.OutputDeviceType
import com.example.model.PlaybackMetadata
import com.example.model.PowerSavingConfig
import com.example.model.PowerSavingPreset
import com.example.model.PowerSavingRuntimeState
import com.example.model.RenderEngineMode
import com.example.model.VisualizerColorScheme
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import com.example.model.VisualizerVideoItem
import com.example.model.WordZoomLevel
import com.example.remote.AudioMode
import com.example.remote.RemoteCommandAction
import com.example.remote.RemoteUiState
import com.example.remote.TvHostUiState
import com.example.remote.TvPerformanceProfile
import com.example.service.AudioMonitorService
import com.example.service.MediaSessionBridge
import com.example.ui.visualizer.VideoLibraryManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AAVisualizerApp
    private val container = app.container
    private val repo = container.repository

    val analysisFrame: StateFlow<AudioAnalysisFrame> = container.analysisEngine.analysisFrame
    val activeInputSource: StateFlow<AudioInputSource> = container.analysisEngine.activeSource
    val engineStatus: StateFlow<String> = container.analysisEngine.statusText
    val hasActiveProjection: StateFlow<Boolean> = container.analysisEngine.hasActiveProjection
    val currentDevice: StateFlow<OutputDeviceType> = container.outputMonitor.currentDevice
    val currentPlayback: StateFlow<PlaybackMetadata> = container.currentPlayback
    val lyricsState: StateFlow<LyricsUiState> = container.lyricsState
    val notificationAccessGranted: StateFlow<Boolean> = MediaSessionBridge.notificationAccessGranted

    val visualizerConfig: StateFlow<VisualizerConfig> = container.visualizerConfig
    val powerSavingConfig: StateFlow<PowerSavingConfig> = container.powerSavingConfig
    val powerSavingRuntimeState: StateFlow<PowerSavingRuntimeState> = container.powerSavingRuntimeState
    val autoLyricsEnabled: StateFlow<Boolean> = repo.autoLyricsEnabled.stateIn(
        viewModelScope, SharingStarted.Eagerly, true
    )
    val firstRunPermissionsPrompted: StateFlow<Boolean?> = repo.firstRunPermissionsPrompted
        .map<Boolean, Boolean?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val albumBitmap: StateFlow<Bitmap?> = container.albumBitmap
    val albumAccentColors: StateFlow<Pair<Color?, Color?>> = container.albumAccentColors

    private val _isFullscreen = MutableStateFlow(false)
    val isFullscreen: StateFlow<Boolean> = _isFullscreen.asStateFlow()

    private val _isVizFullscreen = MutableStateFlow(true)
    val isVizFullscreen: StateFlow<Boolean> = _isVizFullscreen.asStateFlow()

    private val _isLyricsFullscreen = MutableStateFlow(false)
    val isLyricsFullscreen: StateFlow<Boolean> = _isLyricsFullscreen.asStateFlow()

    private val _mediaVolumePercent = MutableStateFlow(readMediaVolumePercent())
    val mediaVolumePercent: StateFlow<Int> = _mediaVolumePercent.asStateFlow()

    private val _isMediaVolumeMuted = MutableStateFlow(readIsMediaVolumeMuted())
    val isMediaVolumeMuted: StateFlow<Boolean> = _isMediaVolumeMuted.asStateFlow()

    private val _isVolumeFixed = MutableStateFlow(readIsVolumeFixed())
    val isVolumeFixed: StateFlow<Boolean> = _isVolumeFixed.asStateFlow()

    private val _volumeChangedEvent = MutableStateFlow(0L)
    val volumeChangedEvent: StateFlow<Long> = _volumeChangedEvent.asStateFlow()

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == VOLUME_CHANGED_ACTION) {
                val streamType = intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1)
                if (streamType == AudioManager.STREAM_MUSIC || streamType == -1) {
                    refreshMediaVolume(notifyIfChanged = true)
                }
            } else if (action == STREAM_MUTE_CHANGED_ACTION) {
                val streamType = intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1)
                if (streamType == AudioManager.STREAM_MUSIC || streamType == -1) {
                    refreshMediaVolume(notifyIfChanged = true)
                }
            }
        }
    }

    private val volumeContentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            refreshMediaVolume(notifyIfChanged = true)
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(VOLUME_CHANGED_ACTION)
            addAction(STREAM_MUTE_CHANGED_ACTION)
        }
        runCatching {
            ContextCompat.registerReceiver(app, volumeReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        }
        runCatching {
            app.contentResolver.registerContentObserver(
                Settings.System.CONTENT_URI,
                true,
                volumeContentObserver
            )
        }
    }

    private val _glFallbackNotice = MutableStateFlow<String?>(null)
    val glFallbackNotice: StateFlow<String?> = _glFallbackNotice.asStateFlow()

    val remoteUiState: StateFlow<RemoteUiState> = container.remoteCoordinator.phoneUi
    val tvHostUiState: StateFlow<TvHostUiState> = container.remoteCoordinator.tvUi

    fun setForceTvMode(enabled: Boolean) = container.remoteCoordinator.setForceTvMode(enabled)
    fun setPairingSheetOpen(open: Boolean) = container.remoteCoordinator.setPairingSheetOpen(open)
    fun setRemoteScreenOpen(open: Boolean) = container.remoteCoordinator.setRemoteScreenOpen(open)
    fun startDiscoveryScan() = container.remoteCoordinator.startDiscoveryScan()
    fun connectToTv(
        host: String,
        port: Int,
        tvId: String,
        tvName: String,
        pairingCode: String? = null,
        token: String? = null
    ) = container.remoteCoordinator.connectToTv(host, port, tvId, tvName, pairingCode, token)
    fun disconnectFromTv() = container.remoteCoordinator.disconnectFromTv()
    fun forgetRememberedTv() = container.remoteCoordinator.forgetRememberedTv()
    fun setAutoConnect(enabled: Boolean) = container.remoteCoordinator.setAutoConnect(enabled)
    fun setAudioMode(mode: AudioMode) = container.remoteCoordinator.setAudioMode(mode)
    fun setMutePhoneWhenTunnelingLocal(mute: Boolean) =
        container.remoteCoordinator.setMutePhoneWhenTunnelingLocal(mute)
    fun useMicFallbackForTvTunnel() {
        switchInputSource(AudioInputSource.MICROPHONE)
        container.remoteCoordinator.onCaptureSourceActivated()
    }
    fun setPhoneLatencyMs(ms: Int) = container.remoteCoordinator.setPhoneLatencyMs(ms)
    fun sendRemoteCommand(action: RemoteCommandAction, value: String? = null) =
        container.remoteCoordinator.sendRemoteCommand(action, value)
    fun enqueueLocalTrackForTv(uri: Uri) = container.remoteCoordinator.enqueueLocalTrackForTv(uri)
    fun playTvQueueItem(index: Int) = container.remoteCoordinator.playTvQueueItem(index)
    fun cancelActiveTransfers() = container.remoteCoordinator.cancelActiveTransfers()
    fun clearPhoneRemoteError() = container.remoteCoordinator.clearPhoneRemoteError()
    fun refreshPhoneVideoLibraryToTv() = container.remoteCoordinator.refreshPhoneVideoLibraryToTv()
    fun onPhoneForegroundChanged(inForeground: Boolean) =
        container.remoteCoordinator.onPhoneForegroundChanged(inForeground)
    fun confirmPendingTvPrompt() = container.remoteCoordinator.confirmPendingTvPrompt()
    fun dismissPendingTvPrompt() = container.remoteCoordinator.dismissPendingTvPrompt()

    // TV Host actions
    fun tvTogglePlayPause() = container.remoteCoordinator.tvTogglePlayPause()
    fun tvSeekTo(positionMs: Long) = container.remoteCoordinator.tvSeekTo(positionMs)
    fun tvNextTrack() = container.remoteCoordinator.tvNextTrack()
    fun tvPrevTrack() = container.remoteCoordinator.tvPrevTrack()
    fun adjustTvVolume(deltaSteps: Int): Int {
        val updated = container.remoteCoordinator.adjustTvVolume(deltaSteps)
        _mediaVolumePercent.value = updated
        _isMediaVolumeMuted.value = readIsMediaVolumeMuted()
        _isVolumeFixed.value = readIsVolumeFixed()
        _volumeChangedEvent.value = _volumeChangedEvent.value + 1L
        return updated
    }
    fun setTvAudioMode(mode: AudioMode) = container.remoteCoordinator.setTvAudioMode(mode)
    fun setTvLocalInputSource(source: AudioInputSource) =
        container.remoteCoordinator.setTvLocalInputSource(source)
    fun playLocalAudioUriOnTv(uri: Uri) {
        viewModelScope.launch {
            repo.setAudioInputSource(AudioInputSource.LOCAL_FILE)
            container.remoteCoordinator.setTvLocalInputSource(AudioInputSource.LOCAL_FILE)
            container.builtinPlayer.playLocalFile(uri)
        }
    }
    fun requestVideoFromPhone(videoId: String) = container.remoteCoordinator.requestVideoFromPhone(videoId)
    fun handleTvVideoPlaybackError(video: VisualizerVideoItem) = container.remoteCoordinator.handleTvVideoPlaybackError(video)
    fun dismissTvError() = container.remoteCoordinator.dismissTvError()
    fun setTvAutoHideSeconds(seconds: Int) = container.remoteCoordinator.setTvAutoHideSeconds(seconds)
    fun setTvCacheLimitMb(mb: Int) = container.remoteCoordinator.setTvCacheLimitMb(mb)
    fun setTvLatencyMs(ms: Int) = container.remoteCoordinator.setTvLatencyMs(ms)
    fun clearTvCache() = container.remoteCoordinator.clearTvCache()
    fun forgetAllPhonesOnTv() = container.remoteCoordinator.forgetAllPhonesOnTv()
    fun approveSecondPhone(allow: Boolean) = container.remoteCoordinator.approveSecondPhone(allow)
    fun setTvPerformanceProfile(profile: TvPerformanceProfile) =
        container.remoteCoordinator.setTvPerformanceProfile(profile)
    fun runTvDiagnostics(applyRecommended: Boolean = true) =
        container.remoteCoordinator.runTvDiagnostics(applyRecommended)
    fun setTvLyricsUserChoice(enabled: Boolean) =
        container.remoteCoordinator.setTvLyricsUserChoice(enabled)
    fun setTvRenderEngineUserChoice(mode: RenderEngineMode) =
        container.remoteCoordinator.setTvRenderEngineUserChoice(mode)
    fun setTvCinemaColorUserChoice(mode: com.example.model.KineticLyricColorMode) =
        container.remoteCoordinator.setTvCinemaColorUserChoice(mode)
    fun setTvVideoBrightnessUserChoice(brightness: Float) =
        container.remoteCoordinator.setTvVideoBrightnessUserChoice(brightness)
    fun setTvRenderResolution(resolution: com.example.remote.TvRenderResolution) =
        container.remoteCoordinator.setTvRenderResolution(resolution)
    fun setTvShowFpsOverlay(enabled: Boolean) =
        container.remoteCoordinator.setTvShowFpsOverlay(enabled)
    fun setTvAnalysisMode(mode: com.example.remote.TvAnalysisMode) =
        container.remoteCoordinator.setTvAnalysisMode(mode)
    fun importTvLocalVideos(uris: List<Uri>) =
        container.remoteCoordinator.importTvLocalVideos(uris)
    fun removeTvLocalVideo(videoId: String) =
        container.remoteCoordinator.removeTvLocalVideo(videoId)
    fun toggleTvVideoInPlaylist(videoId: String) =
        container.remoteCoordinator.toggleTvVideoInPlaylist(videoId)
    fun setTvVideoPlaybackMode(mode: com.example.model.TvVideoPlaybackMode) =
        container.remoteCoordinator.setTvVideoPlaybackMode(mode)
    fun advanceTvVideoPlaylist() =
        container.remoteCoordinator.advanceTvVideoPlaylist()

    fun setRenderEngineMode(mode: RenderEngineMode) {
        if (mode.isOpenGl) {
            _glFallbackNotice.value = null
        }
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(renderEngineMode = mode) }
        }
    }

    fun reportGlStartupFailure(reason: String) {
        _glFallbackNotice.value = reason.ifBlank {
            "OpenGL ES could not initialize on this device. Switched to Standard Canvas."
        }
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(renderEngineMode = RenderEngineMode.STANDARD) }
        }
    }

    fun dismissGlFallbackNotice() {
        _glFallbackNotice.value = null
    }

    fun setFullscreen(fullscreen: Boolean) {
        _isFullscreen.value = fullscreen
    }

    fun setVizFullscreen(fullscreen: Boolean) {
        _isVizFullscreen.value = fullscreen
    }

    fun setLyricsFullscreen(fullscreen: Boolean) {
        _isLyricsFullscreen.value = fullscreen
    }

    fun refreshSystemStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            MediaSessionBridge.pollActiveSessions(app)
            container.outputMonitor.refresh()
            refreshMediaVolume(notifyIfChanged = false)
        }
    }

    fun refreshMediaVolume(notifyIfChanged: Boolean = false, forceNotify: Boolean = false) {
        val nextPercent = readMediaVolumePercent()
        val nextMuted = readIsMediaVolumeMuted()
        val nextFixed = readIsVolumeFixed()
        val changed = nextPercent != _mediaVolumePercent.value || nextMuted != _isMediaVolumeMuted.value
        _mediaVolumePercent.value = nextPercent
        _isMediaVolumeMuted.value = nextMuted
        _isVolumeFixed.value = nextFixed
        if (forceNotify || (notifyIfChanged && changed)) {
            _volumeChangedEvent.value = _volumeChangedEvent.value + 1L
        }
    }

    // Playback Controls
    fun togglePlayPause() {
        if (activeInputSource.value == AudioInputSource.LOCAL_FILE &&
            currentPlayback.value.packageName == app.packageName
        ) {
            container.builtinPlayer.togglePlayPause()
        } else {
            MediaSessionBridge.togglePlayPause()
        }
    }

    fun nextTrack() {
        if (activeInputSource.value == AudioInputSource.LOCAL_FILE) {
            val next = LocalAudioLibrary.nextTrack(app, container.builtinPlayer.currentUri)
            if (next != null) {
                playLocalAudioUri(Uri.parse(next.uriString))
            }
        } else {
            MediaSessionBridge.skipNext()
        }
    }

    fun prevTrack() {
        if (activeInputSource.value == AudioInputSource.LOCAL_FILE) {
            val prev = LocalAudioLibrary.previousTrack(app, container.builtinPlayer.currentUri)
            if (prev != null) {
                playLocalAudioUri(Uri.parse(prev.uriString))
            }
        } else {
            MediaSessionBridge.skipPrev()
        }
    }

    fun seekTo(positionMs: Long) {
        val dur = currentPlayback.value.durationMs
        val clamped = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        if (activeInputSource.value == AudioInputSource.LOCAL_FILE &&
            currentPlayback.value.packageName == app.packageName
        ) {
            container.builtinPlayer.seekTo(clamped)
        } else {
            MediaSessionBridge.seekTo(clamped)
        }
    }

    fun playLocalAudioUri(uri: Uri) {
        viewModelScope.launch {
            repo.setAudioInputSource(AudioInputSource.LOCAL_FILE)
            container.analysisEngine.switchSource(AudioInputSource.LOCAL_FILE)
            container.builtinPlayer.playLocalFile(uri)
        }
    }

    fun markFirstRunPermissionsPrompted() {
        viewModelScope.launch {
            repo.markFirstRunPermissionsPrompted()
        }
    }

    fun reattachActiveAudioSource() {
        val src = activeInputSource.value
        if (src != AudioInputSource.LOCAL_FILE) {
            val extSession = MediaSessionBridge.externalSessionId.value
            if (container.analysisEngine.isSourceActivelyCapturing(src, extSession)) {
                return
            }
            viewModelScope.launch(Dispatchers.IO) {
                container.analysisEngine.switchSource(src, externalSessionId = extSession)
            }
        }
    }

    fun switchInputSource(source: AudioInputSource) {
        viewModelScope.launch {
            repo.setAudioInputSource(source)
            if (source != AudioInputSource.LOCAL_FILE) {
                container.builtinPlayer.pause()
            }
            val extSession = MediaSessionBridge.externalSessionId.value
            container.analysisEngine.switchSource(source, externalSessionId = extSession)
            if (source == AudioInputSource.MICROPHONE || source == AudioInputSource.LOCAL_FILE || source == AudioInputSource.PLAYBACK_CAPTURE) {
                container.remoteCoordinator.onCaptureSourceActivated()
            }
        }
    }

    fun startPlaybackCaptureWithProjection(resultCode: Int, data: Intent) {
        viewModelScope.launch {
            repo.setAudioInputSource(AudioInputSource.PLAYBACK_CAPTURE)
            container.builtinPlayer.pause()
            val intent = Intent(app, AudioMonitorService::class.java).apply {
                action = AudioMonitorService.ACTION_START_PROJECTION
                putExtra(AudioMonitorService.EXTRA_RESULT_CODE, resultCode)
                putExtra(AudioMonitorService.EXTRA_DATA_INTENT, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                app.startForegroundService(intent)
            } else {
                app.startService(intent)
            }
            // Give the foreground service a moment to attach MediaProjection before resuming PCM tunnel
            kotlinx.coroutines.delay(450L)
            container.remoteCoordinator.onCaptureSourceActivated()
        }
    }

    fun adjustMediaVolume(deltaSteps: Int): Int {
        if (deltaSteps == 0) return _mediaVolumePercent.value
        val audioMgr = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioMgr != null) {
            val direction = if (deltaSteps > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
            runCatching {
                audioMgr.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
            }
        }
        val updated = readMediaVolumePercent()
        _mediaVolumePercent.value = updated
        _isMediaVolumeMuted.value = readIsMediaVolumeMuted()
        _isVolumeFixed.value = readIsVolumeFixed()
        return updated
    }

    private fun readMediaVolumePercent(): Int {
        val audioMgr = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 50
        if (audioMgr.isStreamMute(AudioManager.STREAM_MUSIC)) return 0
        val max = audioMgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioMgr.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        return ((cur.toFloat() / max.toFloat()) * 100f).roundToInt()
    }

    private fun readIsMediaVolumeMuted(): Boolean {
        val audioMgr = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return runCatching { audioMgr.isStreamMute(AudioManager.STREAM_MUSIC) }.getOrDefault(false) ||
            audioMgr.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
    }

    private fun readIsVolumeFixed(): Boolean {
        val audioMgr = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return runCatching { audioMgr.isVolumeFixed }.getOrDefault(false)
    }

    // Visualizer config & Favorites
    fun selectVisualizerStyle(index: Int) {
        viewModelScope.launch {
            val safeIndex = if (VisualizerStyle.entries.any { it.index == index }) {
                index
            } else {
                VisualizerStyle.CLASSIC_BARS.index
            }
            repo.updateVisualizerConfig { it.copy(styleIndex = safeIndex) }
        }
    }

    fun toggleFavoriteStyle(index: Int) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                val updatedFavs = cfg.favoriteStyleIndices.toMutableSet().apply {
                    if (contains(index)) remove(index) else add(index)
                }
                val nextOnly = if (updatedFavs.isEmpty()) false else cfg.favoritesOnlyMode
                val nextStyle = if (nextOnly && cfg.styleIndex !in updatedFavs) {
                    updatedFavs.first()
                } else {
                    cfg.styleIndex
                }
                cfg.copy(
                    favoriteStyleIndices = updatedFavs,
                    favoritesOnlyMode = nextOnly,
                    styleIndex = nextStyle
                )
            }
        }
    }

    fun setFavoritesOnlyMode(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                if (enabled && cfg.favoriteStyleIndices.isEmpty()) {
                    cfg.copy(
                        favoriteStyleIndices = setOf(cfg.styleIndex),
                        favoritesOnlyMode = true
                    )
                } else {
                    val nextStyle = if (enabled && cfg.styleIndex !in cfg.favoriteStyleIndices) {
                        cfg.favoriteStyleIndices.first()
                    } else {
                        cfg.styleIndex
                    }
                    cfg.copy(
                        favoritesOnlyMode = enabled,
                        styleIndex = nextStyle
                    )
                }
            }
        }
    }

    fun cycleVisualizer(delta: Int) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                val available = cfg.displayableStyles()
                if (available.isEmpty()) return@updateVisualizerConfig cfg
                val curIdx = available.indexOfFirst { it.index == cfg.styleIndex }
                val baseIdx = if (curIdx >= 0) curIdx else 0
                val targetIdx = ((baseIdx + delta) % available.size + available.size) % available.size
                cfg.copy(styleIndex = available[targetIdx].index)
            }
        }
    }

    fun cycleColorScheme(): VisualizerColorScheme {
        val schemes = VisualizerColorScheme.entries
        val current = visualizerConfig.value.colorScheme
        val next = schemes[(schemes.indexOf(current) + 1) % schemes.size]
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                val cur = cfg.colorScheme
                val updated = schemes[(schemes.indexOf(cur) + 1) % schemes.size]
                cfg.copy(colorScheme = updated)
            }
        }
        return next
    }

    fun setTargetFps(fps: Int) {
        val valid = if (fps in ALLOWED_FPS_OPTIONS) fps else 60
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(targetFps = valid) }
        }
    }

    fun setVisualizerIntensity(intensity: Float) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(intensity = intensity.coerceIn(0.3f, 2.0f)) }
        }
    }

    fun setAlbumArtVisibility(visibility: Float) {
        val clamped = visibility.coerceIn(0f, 1f)
        viewModelScope.launch {
            repo.updateVisualizerConfig {
                it.copy(
                    albumArtVisibility = clamped,
                    showAlbumArtBg = clamped > 0.005f
                )
            }
        }
    }

    fun setLyricCharPreZoomEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(lyricCharPreZoomEnabled = enabled) }
        }
    }

    fun updateVisualizerConfig(transform: (VisualizerConfig) -> VisualizerConfig) {
        viewModelScope.launch { repo.updateVisualizerConfig(transform) }
    }

    // Lyrics
    fun fetchLyrics(title: String, artist: String, durationSec: Int = 0) {
        container.loadLyricsFor(title, artist, durationSec)
    }

    fun adjustLyricsOffset(deltaMs: Long) {
        container.adjustLyricsOffset(deltaMs)
    }

    fun setAutoLyrics(enabled: Boolean) {
        viewModelScope.launch { repo.setAutoLyrics(enabled) }
    }

    fun cycleLyricFontSize(): LyricFontSize {
        val next = visualizerConfig.value.lyricFontSize.next()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(lyricFontSize = cfg.lyricFontSize.next())
            }
        }
        return next
    }

    fun setLyricFontFamily(fontFamily: LyricFontFamily) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(lyricFontFamily = fontFamily) }
        }
    }

    fun cycleLyricTransitionEffect(): LyricTransitionEffect {
        val next = visualizerConfig.value.lyricTransitionEffect.next()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(lyricTransitionEffect = cfg.lyricTransitionEffect.next())
            }
        }
        return next
    }

    fun cycleLyricModeOrStyleOnDoubleTap(): LyricDoubleTapAdvance {
        val current = visualizerConfig.value
        val adv = current.advanceLyricModeOrStyleOnDoubleTap()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                val next = cfg.advanceLyricModeOrStyleOnDoubleTap()
                cfg.copy(
                    lyricEngineStyle = next.engineStyle,
                    bigLyricAnimation = next.bigLyricAnimation,
                    modernLyricAnimationStyle = next.modernLyricAnimationStyle
                )
            }
        }
        return adv
    }

    fun cycleBigLyricAnimation(): BigLyricAnimation {
        val next = visualizerConfig.value.bigLyricAnimation.next()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(bigLyricAnimation = cfg.bigLyricAnimation.next())
            }
        }
        return next
    }

    fun setBigLyricAnimation(animation: BigLyricAnimation) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(bigLyricAnimation = animation) }
        }
    }

    fun setBigLyricColor(color: BigLyricColorOption) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(bigLyricColor = color) }
        }
    }

    fun setBigLyricTransparencyPercent(percent: Int) {
        val clamped = percent.coerceIn(0, 85)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(bigLyricTransparencyPercent = clamped) }
        }
    }

    fun setLyricVisualEffect(effect: LyricVisualEffect) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(lyricVisualEffect = effect) }
        }
    }

    fun cycleLyricVisualEffect(): LyricVisualEffect {
        val next = visualizerConfig.value.lyricVisualEffect.next()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(lyricVisualEffect = cfg.lyricVisualEffect.next())
            }
        }
        return next
    }

    fun setBigLyricPosition(offsetX: Float, offsetY: Float) {
        val clampedX = offsetX.coerceIn(-0.42f, 0.42f)
        val clampedY = offsetY.coerceIn(-0.42f, 0.42f)
        viewModelScope.launch {
            repo.updateVisualizerConfig {
                it.copy(bigLyricOffsetX = clampedX, bigLyricOffsetY = clampedY)
            }
        }
    }

    fun resetBigLyricPosition() {
        viewModelScope.launch {
            repo.updateVisualizerConfig {
                it.copy(bigLyricOffsetX = 0f, bigLyricOffsetY = 0f)
            }
        }
    }

    // Modern Kinetic Lyrics Engine
    fun setLyricEngineStyle(style: LyricEngineStyle) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                val updatedPreset = if (style.isExtendedPreset && !cfg.lyricEngineStyle.isExtendedPreset) {
                    cfg.lyricPresetConfig
                } else {
                    cfg.lyricPresetConfig
                }
                cfg.copy(
                    lyricEngineStyle = style,
                    lyricPresetConfig = updatedPreset
                )
            }
        }
    }

    fun updateLyricPresetConfig(transform: (com.example.model.LyricPresetConfig) -> com.example.model.LyricPresetConfig) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(lyricPresetConfig = transform(cfg.lyricPresetConfig).clamped())
            }
        }
    }

    fun saveCurrentLyricConfiguration(name: String) {
        val cleanName = name.trim().ifBlank { "Custom Preset" }.take(32)
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                val item = com.example.model.SavedLyricConfiguration(
                    id = "lp_${System.currentTimeMillis()}_${(100..999).random()}",
                    name = cleanName,
                    presetStyleName = cfg.lyricEngineStyle.name,
                    fontFamilyName = cfg.lyricFontFamily.name,
                    config = cfg.lyricPresetConfig.clamped(),
                    createdAtMs = System.currentTimeMillis()
                )
                cfg.copy(savedLyricConfigs = (listOf(item) + cfg.savedLyricConfigs).take(20))
            }
        }
    }

    fun applySavedLyricConfiguration(saved: com.example.model.SavedLyricConfiguration) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(
                    lyricEngineStyle = saved.presetStyle,
                    lyricFontFamily = saved.fontFamily,
                    lyricPresetConfig = saved.config.clamped()
                )
            }
        }
    }

    fun deleteSavedLyricConfiguration(id: String) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(savedLyricConfigs = cfg.savedLyricConfigs.filterNot { it.id == id })
            }
        }
    }

    fun setModernLyricAnimationStyle(style: ModernLyricAnimationStyle) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricAnimationStyle = style) }
        }
    }

    fun cycleModernLyricAnimationStyle(): ModernLyricAnimationStyle {
        val next = visualizerConfig.value.modernLyricAnimationStyle.next()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(modernLyricAnimationStyle = cfg.modernLyricAnimationStyle.next())
            }
        }
        return next
    }

    fun setModernLyricWordMode(mode: ModernLyricWordMode) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricWordMode = mode) }
        }
    }

    fun setClassicLyricWordMode(mode: ModernLyricWordMode) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(classicWordMode = mode) }
        }
    }

    fun setModernLyricIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0.2f, 1.5f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricIntensity = clamped) }
        }
    }

    fun setModernLyricSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 1.8f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricSpeed = clamped) }
        }
    }

    fun setModernLyricAnimationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricAnimationsEnabled = enabled) }
        }
    }

    fun setModernLyricWordZoomEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricWordZoomEnabled = enabled) }
        }
    }

    fun setModernLyricNeonStyle(style: ModernLyricNeonStyle) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricNeonStyle = style) }
        }
    }

    fun setModernLyricPosition(offsetX: Float, offsetY: Float) {
        val clampedX = offsetX.coerceIn(-0.42f, 0.42f)
        val clampedY = offsetY.coerceIn(-0.42f, 0.42f)
        viewModelScope.launch {
            repo.updateVisualizerConfig {
                it.copy(modernLyricOffsetX = clampedX, modernLyricOffsetY = clampedY)
            }
        }
    }

    fun resetModernLyricPosition() {
        viewModelScope.launch {
            repo.updateVisualizerConfig {
                it.copy(modernLyricOffsetX = 0f, modernLyricOffsetY = 0f)
            }
        }
    }

    fun setModernLyricDragEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricDragEnabled = enabled) }
        }
    }

    fun setModernLyricDoubleTapStyleEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(modernLyricDoubleTapStyleEnabled = enabled) }
        }
    }

    fun setWordZoomLevel(level: WordZoomLevel) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(wordZoomLevel = level) }
        }
    }

    fun cycleWordZoomLevel(): WordZoomLevel {
        val next = visualizerConfig.value.wordZoomLevel.next()
        viewModelScope.launch {
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(wordZoomLevel = cfg.wordZoomLevel.next())
            }
        }
        return next
    }

    fun setWordGapScale(scale: Float) {
        val clamped = scale.coerceIn(0.5f, 2.5f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(wordGapScale = clamped) }
        }
    }

    // MXM Cinema Kinetic Typography Engine
    fun setCinemaIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0.2f, 1.5f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaIntensity = clamped) }
        }
    }

    fun setCinemaSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 1.8f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaSpeed = clamped) }
        }
    }

    fun setCinemaScale(scale: Float) {
        val clamped = scale.coerceIn(0.6f, 1.6f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaScale = clamped) }
        }
    }

    fun setCinemaSpacing(spacing: Float) {
        val clamped = spacing.coerceIn(0.6f, 1.6f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaSpacing = clamped) }
        }
    }

    fun setCinemaOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0.35f, 1.0f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaOpacity = clamped) }
        }
    }

    fun setCinemaMatchVideoMotion(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaMatchVideoMotion = enabled) }
        }
    }

    fun setCinemaColorMode(mode: KineticLyricColorMode) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(cinemaColorMode = mode) }
        }
    }

    fun selectVisualizerVideo(videoId: String) {
        viewModelScope.launch {
            repo.updateVisualizerConfig {
                it.copy(
                    selectedVideoId = videoId,
                    styleIndex = VisualizerStyle.VIDEO_BACKGROUND.index
                )
            }
        }
    }

    fun importUserVisualizerVideo(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val imported = VideoLibraryManager.importUserVideo(app, uri) ?: return@launch
            repo.updateVisualizerConfig { cfg ->
                cfg.copy(
                    userVideos = cfg.userVideos + imported,
                    selectedVideoId = imported.id,
                    styleIndex = VisualizerStyle.VIDEO_BACKGROUND.index
                )
            }
        }
    }

    fun deleteUserVisualizerVideo(videoId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val target = visualizerConfig.value.userVideos.firstOrNull { it.id == videoId }
            if (target != null) {
                VideoLibraryManager.deleteUserVideo(target)
            }
            repo.updateVisualizerConfig { cfg ->
                val remaining = cfg.userVideos.filterNot { it.id == videoId }
                val fallbackId = if (cfg.selectedVideoId == videoId) {
                    remaining.firstOrNull()?.id ?: BUNDLED_VISUALIZER_VIDEOS.first().id
                } else {
                    cfg.selectedVideoId
                }
                cfg.copy(
                    userVideos = remaining,
                    selectedVideoId = fallbackId
                )
            }
        }
    }

    fun setVideoBrightness(brightness: Float) {
        val clamped = brightness.coerceIn(0.20f, 1.00f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(videoBrightness = clamped) }
        }
    }

    fun setVideoBassBoostEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(videoBassBoostEnabled = enabled) }
        }
    }

    fun setVideoBassBoostIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1f)
        viewModelScope.launch {
            repo.updateVisualizerConfig { it.copy(videoBassBoostIntensity = clamped) }
        }
    }

    // Phone-only Power Saving Mode actions
    fun updatePowerSavingConfig(transform: (PowerSavingConfig) -> PowerSavingConfig) {
        container.updatePowerSavingConfig(transform)
    }

    fun applyPowerSavingPreset(preset: PowerSavingPreset) {
        container.updatePowerSavingConfig { it.withPreset(preset) }
    }

    fun resetPowerSavingDefaults() {
        container.updatePowerSavingConfig { current ->
            PowerSavingConfig(enabled = current.enabled)
        }
    }

    fun refreshThermalStatus() {
        container.thermalMonitor.refreshNow()
    }

    fun acceptCoolDownTurnOffPowerSaving() {
        container.acceptCoolDownTurnOffPowerSaving()
    }

    fun keepPowerSavingOnAfterCoolDown() {
        container.keepPowerSavingOnAfterCoolDown()
    }

    override fun onCleared() {
        runCatching { app.unregisterReceiver(volumeReceiver) }
        runCatching { app.contentResolver.unregisterContentObserver(volumeContentObserver) }
        super.onCleared()
    }

    companion object {
        private const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
        private const val STREAM_MUTE_CHANGED_ACTION = "android.media.STREAM_MUTE_CHANGED_ACTION"
        private const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
    }
}
