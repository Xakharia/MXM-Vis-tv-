package com.example.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import com.example.BuildConfig
import com.example.audio.AudioAnalysisEngine
import com.example.audio.BuiltinAudioPlayer
import com.example.data.repository.AudioRepository
import com.example.model.AudioAnalysisFrame
import com.example.model.AudioInputSource
import com.example.model.BUNDLED_VISUALIZER_VIDEOS
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.PlaybackStatus
import com.example.model.SyncedLyrics
import com.example.model.VisualizerConfig
import com.example.model.VisualizerVideoItem
import com.example.service.MediaSessionBridge
import com.example.tv.TvDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/**
 * Coordinates both roles (Phone Controller and Android TV Host) without altering
 * existing phone behavior when disconnected.
 */
class RemoteControlCoordinator(
    private val context: Context,
    private val repository: AudioRepository,
    private val analysisEngine: AudioAnalysisEngine,
    private val builtinPlayer: BuiltinAudioPlayer,
    private val currentConfig: StateFlow<VisualizerConfig>,
    private val currentPlayback: StateFlow<PlaybackMetadata>,
    private val lyricsState: StateFlow<LyricsUiState>,
    private val albumBitmap: StateFlow<Bitmap?>,
    private val onRemoteLyricsApplied: (LyricsUiState) -> Unit,
    private val onRemoteTrackApplied: (PlaybackMetadata?) -> Unit,
    private val onRemoteArtworkApplied: (Bitmap?) -> Unit,
    private val onRemoteSyncOffsetApplied: (Long) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val pairingStore = PairingStore(context)
    val mediaCache = RemoteMediaCache(context, pairingStore)
    val discovery = RemoteDiscovery(context)

    private val localOriginId = pairingStore.getOrCreateDeviceId()
    @Volatile private var activeRole: DeviceRole = DeviceRole.PHONE
    private var syncState = LamportSyncState(localOriginId, isLocalPhone = true)

    private data class PcmChunk(
        val samples: ShortArray,
        val count: Int,
        val channels: Int,
        val sampleRate: Int
    )

    private var tvServer: TvHostServer? = null
    private var tvAudioStreamServer: TvAudioStreamServer? = null
    private var phoneClient: PhoneRemoteClient? = null
    private val phoneAudioStreamSender = PhoneAudioStreamSender()
    @Volatile private var pcmOutChannel: Channel<PcmChunk>? = null
    private var pcmSendJob: Job? = null
    private val spectrumBuffer = RemoteSpectrumBuffer()

    // Cached local video hashes & audio URIs on phone side
    private val phoneVideoMap = LinkedHashMap<String, Pair<VisualizerVideoItem, RemoteVideoItem>>()
    private val phoneQueueUris = LinkedHashMap<String, Uri>()
    private val phoneQueueItems = mutableListOf<RemoteQueueItem>()

    // Last synced snapshot for diffing & coalescing
    private var lastSyncedConfig: SyncedConfig = currentConfig.value.toSyncedConfig()
    private val suppressOutgoingPatchCount = AtomicInteger(0)
    private var patchCoalesceJob: Job? = null
    private var pendingOutgoingPatch = LinkedHashMap<String, Any?>()

    // Background loops
    private var positionBroadcastJob: Job? = null
    private var remotePositionTickJob: Job? = null
    private var spectrumStreamJob: Job? = null
    private var spectrumDrainJob: Job? = null
    @Volatile private var tvManualLocalInputActive: Boolean = false
    @Volatile private var lastRemoteTrackMeta: PlaybackMetadata? = null
    @Volatile private var activeRemoteTrackId: String? = null
    private var lastSentTrackId: String? = null
    private var lastSentArtHash: Int = 0
    private var lastSentLyricsKey: String? = null
    private var previousValidVideoId: String = BUNDLED_VISUALIZER_VIDEOS.first().id
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var isPhoneForeground: Boolean = false
    @Volatile private var pairingSheetOpen: Boolean = false
    @Volatile private var dismissedPromptTvKey: String? = null
    @Volatile private var userDisconnectedInSession: Boolean = false
    @Volatile private var lastAutoConnectAttemptMs: Long = 0L
    @Volatile private var lastObservedWifiFp: String? = null
    @Volatile private var phoneSessionInitialized: Boolean = false
    @Volatile private var lastPcmReceivedElapsedMs: Long = 0L
    private var lastSentPosElapsedMs: Long = 0L
    private var lastSentPosMs: Long = -1L
    private var lastSentPosPlaying: Boolean = false
    private var lastSentPosTrackId: String = ""

    private val _phoneUi = MutableStateFlow(
        RemoteUiState(
            rememberedTv = pairingStore.getRememberedTv(),
            audioMode = pairingStore.getAudioMode(),
            latencyMs = pairingStore.getRemoteLatencyMs(),
            forceTvMode = pairingStore.isForceTvMode(),
            tvAnalysisMode = pairingStore.getTvAnalysisMode()
        )
    )
    val phoneUi: StateFlow<RemoteUiState> = _phoneUi.asStateFlow()

    private val _tvUi = MutableStateFlow(
        TvHostUiState(
            tvId = localOriginId,
            tvName = pairingStore.getTvDisplayName(),
            ipAddress = RemoteDiscovery.getLocalIpv4Address(),
            port = RemoteConstants.DEFAULT_PORT,
            pairingCode = pairingStore.getOrGeneratePairingCode(),
            cacheLimitMb = pairingStore.getCacheLimitMb(),
            cacheUsedMb = mediaCache.usedMb(),
            autoHideSeconds = pairingStore.getAutoHideSeconds(),
            remoteLatencyMs = pairingStore.getRemoteLatencyMs(),
            tvProfile = pairingStore.getTvPerformanceProfile(),
            tvRenderResolution = pairingStore.getTvRenderResolution(),
            tvRecommendedEngine = pairingStore.getTvRecommendedEngine(),
            tvDiagnosticsSummary = pairingStore.getTvDiagnosticsSummary().ifBlank { "Pending hardware check…" },
            showFpsOverlay = pairingStore.getTvShowFpsOverlay(),
            tvAnalysisMode = pairingStore.getTvAnalysisMode()
        )
    )
    val tvUi: StateFlow<TvHostUiState> = _tvUi.asStateFlow()

    // Remote position extrapolation for Mode A phone UI & TV Mode B lyrics
    private var remotePosBaseMs: Long = 0L
    private var remotePosAnchorElapsedMs: Long = 0L
    private var remotePosIsPlaying: Boolean = false
    private var remotePosTrackId: String = ""

    init {
        scope.launch {
            discovery.discoveredTvs.collect { list ->
                _phoneUi.value = _phoneUi.value.copy(discoveredTvs = list)
                evaluateAutoDetectPrompt(list)
            }
        }
        scope.launch {
            discovery.isScanning.collect { scanning ->
                _phoneUi.value = _phoneUi.value.copy(isScanning = scanning)
            }
        }
        scope.launch {
            currentConfig.collect { cfg ->
                if (activeRole == DeviceRole.TV_HOST) {
                    analysisEngine.stereoDrumsEnabled =
                        cfg.styleIndex == com.example.model.VisualizerStyle.STEREO_LED_VERTICAL.index
                }
                if (suppressOutgoingPatchCount.get() == 0) {
                    scheduleConfigDiff(
                        cfg.toSyncedConfig(
                            lyricSyncOffsetMs = if (activeRole == DeviceRole.TV_HOST) {
                                lastSyncedConfig.lyricSyncOffsetMs
                            } else {
                                lyricsState.value.syncOffsetMs
                            },
                            remoteLatencyMs = if (activeRole == DeviceRole.TV_HOST) {
                                _tvUi.value.remoteLatencyMs
                            } else {
                                _phoneUi.value.latencyMs
                            },
                            tvPerformanceProfile = if (activeRole == DeviceRole.TV_HOST) {
                                _tvUi.value.tvProfile.name
                            } else {
                                _phoneUi.value.tvProfile.name
                            }
                        ).let { synced ->
                            if (activeRole == DeviceRole.TV_HOST) {
                                synced.copy(renderEngineMode = lastSyncedConfig.renderEngineMode)
                            } else {
                                synced
                            }
                        }
                    )
                }
            }
        }
        scope.launch {
            lyricsState.collect { ls ->
                if (activeRole == DeviceRole.PHONE && _phoneUi.value.phase == ConnectionPhase.CONNECTED) {
                    val trackId = currentPhoneTrackId()
                    if (trackId.isNotBlank()) {
                        val key = "$trackId|${ls.lyrics?.lines?.size ?: -1}|${ls.isLoading}"
                        if (!ls.isLoading && key != lastSentLyricsKey) {
                            lastSentLyricsKey = key
                            sendLyricsToTv(trackId, ls.lyrics)
                        }
                    }
                    // Also sync lyric offset changes
                    if (suppressOutgoingPatchCount.get() == 0 && ls.syncOffsetMs != lastSyncedConfig.lyricSyncOffsetMs) {
                        scheduleConfigDiff(lastSyncedConfig.copy(lyricSyncOffsetMs = ls.syncOffsetMs))
                    }
                }
            }
        }
        scope.launch {
            currentPlayback.collect { meta ->
                if (activeRole == DeviceRole.PHONE && _phoneUi.value.phase == ConnectionPhase.CONNECTED) {
                    val shouldForward = _phoneUi.value.audioMode != AudioMode.TV_PLAYS ||
                        (meta.isPlaying && !_phoneUi.value.remoteIsPlaying)
                    if (shouldForward) {
                        maybeSendPhoneTrackAndArt(meta)
                        val trackId = currentPhoneTrackId()
                        val nowMs = SystemClock.elapsedRealtime()
                        val jumped = lastSentPosMs < 0L || kotlin.math.abs(meta.positionMs - lastSentPosMs) > 1_500L
                        val stateChanged = meta.isPlaying != lastSentPosPlaying || trackId != lastSentPosTrackId
                        if (stateChanged || jumped || nowMs - lastSentPosElapsedMs >= 250L) {
                            lastSentPosElapsedMs = nowMs
                            lastSentPosMs = meta.positionMs
                            lastSentPosPlaying = meta.isPlaying
                            lastSentPosTrackId = trackId
                            sendPositionToTv(
                                trackId = trackId,
                                positionMs = meta.positionMs,
                                isPlaying = meta.isPlaying
                            )
                        }
                    }
                }
            }
        }
        scope.launch {
            analysisEngine.hasActiveProjection.collect { active ->
                if (active && activeRole == DeviceRole.PHONE &&
                    _phoneUi.value.phase == ConnectionPhase.CONNECTED &&
                    _phoneUi.value.audioMode == AudioMode.STREAM_PCM &&
                    !_phoneUi.value.isPcmStreaming
                ) {
                    onCaptureSourceActivated()
                }
            }
        }
        scope.launch {
            albumBitmap.collect { bmp ->
                if (activeRole == DeviceRole.PHONE && _phoneUi.value.phase == ConnectionPhase.CONNECTED && bmp != null && !bmp.isRecycled) {
                    val hash = computeArtworkHash(bmp)
                    val meta = currentPlayback.value
                    val shouldForward = _phoneUi.value.audioMode != AudioMode.TV_PLAYS ||
                        (meta.isPlaying && !_phoneUi.value.remoteIsPlaying)
                    if (shouldForward && hash != lastSentArtHash) {
                        maybeSendPhoneTrackAndArt(meta, forceResend = true)
                    }
                }
            }
        }
        registerNetworkChangeListener()
    }

    fun resolveAndStartRole(role: DeviceRole) {
        activeRole = role
        syncState = LamportSyncState(localOriginId, isLocalPhone = (role == DeviceRole.PHONE))
        lastSyncedConfig = currentConfig.value.toSyncedConfig(
            lyricSyncOffsetMs = lyricsState.value.syncOffsetMs,
            remoteLatencyMs = pairingStore.getRemoteLatencyMs(),
            tvPerformanceProfile = if (role == DeviceRole.TV_HOST) {
                pairingStore.getTvPerformanceProfile().name
            } else {
                _phoneUi.value.tvProfile.name
            }
        )
        if (role == DeviceRole.TV_HOST) {
            startTvHost()
        } else {
            stopTvHost()
            initPhoneClientIfNeeded()
            // Passively listen in foreground and auto-connect if the remembered TV appears
            syncDiscoveryScanning()
            evaluateAutoDetectPrompt(discovery.discoveredTvs.value)
        }
    }

    fun setForceTvMode(enabled: Boolean) {
        pairingStore.setForceTvMode(enabled)
        _phoneUi.value = _phoneUi.value.copy(forceTvMode = enabled)
    }

    // =========================================================================
    // TV HOST LIFECYCLE & HANDLERS
    // =========================================================================
    fun startTvHost() {
        if (tvServer?.isRunning == true) return
        builtinPlayer.onTrackCompleted = {
            scope.launch { advanceTvQueue(1) }
        }
        val server = TvHostServer(
            pairingStore = pairingStore,
            mediaCache = mediaCache,
            listener = tvServerListener,
            maxFpsProvider = { pairingStore.getTvPerformanceProfile().maxFps },
            tvProfileProvider = { _tvUi.value.tvProfile },
            tvDiagnosticsProvider = { _tvUi.value.tvDiagnosticsSummary },
            pcmStreamPortProvider = { _tvUi.value.pcmStreamPort },
            tvIdProvider = { localOriginId }
        )
        val port = server.start(RemoteConstants.DEFAULT_PORT)
        tvServer = server

        val tvDefaultLyrics = pairingStore.getTvLyricsEnabled()
        if (currentConfig.value.showLyricsOverlay != tvDefaultLyrics) {
            scope.launch {
                suppressOutgoingPatchCount.incrementAndGet()
                try {
                    repository.updateVisualizerConfig { it.copy(showLyricsOverlay = tvDefaultLyrics) }
                } finally {
                    suppressOutgoingPatchCount.decrementAndGet()
                }
            }
        }

        val audioServer = TvAudioStreamServer(
            isValidToken = { token -> pairingStore.isValidToken(token) },
            onPcmReceived = { pcm, count, channels ->
                lastPcmReceivedElapsedMs = SystemClock.elapsedRealtime()
                if (!tvManualLocalInputActive && _tvUi.value.tvAnalysisMode == TvAnalysisMode.TV_PCM) {
                    if (analysisEngine.activeSource.value != AudioInputSource.REMOTE_STREAM) {
                        analysisEngine.switchSource(AudioInputSource.REMOTE_STREAM)
                    }
                    // TV analyzes received raw PCM music itself with its own local stereo FFT
                    analysisEngine.submitInternalPcm(pcm, count, channels)
                }
            },
            onActiveChanged = { active ->
                if (active) {
                    lastPcmReceivedElapsedMs = SystemClock.elapsedRealtime()
                    if (!tvManualLocalInputActive) {
                        builtinPlayer.pause()
                        spectrumBuffer.clear()
                        if (analysisEngine.activeSource.value != AudioInputSource.REMOTE_STREAM) {
                            analysisEngine.switchSource(AudioInputSource.REMOTE_STREAM)
                        }
                    }
                }
                val stillRemote = if (active) true else !spectrumBuffer.isIdle(SystemClock.elapsedRealtime())
                _tvUi.value = _tvUi.value.copy(
                    isReceivingPcmStream = active,
                    hasActiveRemoteStream = stillRemote
                )
            }
        )
        val pcmPort = audioServer.start(port + LanAudioStreamConstants.PORT_OFFSET)
        tvAudioStreamServer = audioServer

        val ip = RemoteDiscovery.getLocalIpv4Address()
        val tvName = pairingStore.getTvDisplayName()
        discovery.startAdvertising(localOriginId, tvName, port)
        val tvLyricsOffsetMs = pairingStore.getTvLyricsSyncOffsetMs()
        onRemoteSyncOffsetApplied(tvLyricsOffsetMs)
        val tvCinemaColor = pairingStore.getTvCinemaColorMode()
        val tvVideoBrightness = pairingStore.getTvVideoBrightness()
        val activeProfile = pairingStore.getTvPerformanceProfile()
        val resolvedEngine = if (pairingStore.hasUserSetTvRenderEngine()) {
            pairingStore.getTvRenderEngineMode()
        } else {
            com.example.model.RenderEngineMode.OPENGL
        }
        scope.launch {
            suppressOutgoingPatchCount.incrementAndGet()
            try {
                repository.updateVisualizerConfig { cfg ->
                    val withTvDefaults = cfg.copy(
                        renderEngineMode = if (!pairingStore.hasUserSetTvRenderEngine()) resolvedEngine else cfg.renderEngineMode,
                        cinemaColorMode = if (!pairingStore.hasUserSetTvCinemaColor()) com.example.model.KineticLyricColorMode.ARTWORK_NEON else tvCinemaColor,
                        videoBrightness = if (!pairingStore.hasUserSetTvVideoBrightness()) PairingStore.DEFAULT_TV_VIDEO_BRIGHTNESS else tvVideoBrightness
                    )
                    activeProfile.applyToConfig(withTvDefaults, enableWhenNotSlow = false)
                }
            } finally {
                suppressOutgoingPatchCount.decrementAndGet()
            }
        }
        val storedLocalVideos = pairingStore.getTvLocalVideos().filter {
            !it.filePath.isNullOrBlank() && java.io.File(it.filePath).exists()
        }
        val storedPlaylistIds = pairingStore.getTvVideoPlaylistIds()
        val storedPlaybackMode = pairingStore.getTvVideoPlaybackMode()
        if (storedLocalVideos.isNotEmpty()) {
            scope.launch {
                suppressOutgoingPatchCount.incrementAndGet()
                try {
                    repository.updateVisualizerConfig { cfg ->
                        val merged = (cfg.userVideos + storedLocalVideos).distinctBy { it.id }
                        cfg.copy(userVideos = merged)
                    }
                } finally {
                    suppressOutgoingPatchCount.decrementAndGet()
                }
            }
        }
        _tvUi.value = _tvUi.value.copy(
            tvId = localOriginId,
            tvName = tvName,
            ipAddress = ip,
            port = port,
            pcmStreamPort = pcmPort,
            pairingCode = pairingStore.getOrGeneratePairingCode(),
            isServerRunning = true,
            cacheUsedMb = mediaCache.usedMb(),
            cacheLimitMb = pairingStore.getCacheLimitMb(),
            autoHideSeconds = pairingStore.getAutoHideSeconds(),
            tvProfile = activeProfile,
            tvRenderResolution = pairingStore.getTvRenderResolution(),
            tvRecommendedEngine = pairingStore.getTvRecommendedEngine(),
            tvDiagnosticsSummary = pairingStore.getTvDiagnosticsSummary().ifBlank { "Running hardware check…" },
            showFpsOverlay = pairingStore.getTvShowFpsOverlay(),
            tvAnalysisMode = pairingStore.getTvAnalysisMode(),
            tvLocalVideos = storedLocalVideos,
            tvVideoPlaylistIds = storedPlaylistIds,
            tvVideoPlaybackMode = storedPlaybackMode
        )
        startTvLoops()
        if (!pairingStore.hasRunTvDiagnostics()) {
            runTvDiagnostics(applyRecommended = true)
        }
    }

    fun setTvPerformanceProfile(profile: TvPerformanceProfile) {
        if (activeRole == DeviceRole.PHONE) {
            _phoneUi.value = _phoneUi.value.copy(
                tvProfile = profile,
                tvMaxFps = profile.maxFps
            )
            phoneClient?.sendMessage(RemoteMessage.Command(RemoteCommandAction.SET_TV_PROFILE, profile.name))
            scheduleConfigDiff(lastSyncedConfig.copy(tvPerformanceProfile = profile.name))
            return
        }
        pairingStore.setTvPerformanceProfile(profile)
        _tvUi.value = _tvUi.value.copy(tvProfile = profile)
        val updatedCfg = profile.applyToConfig(currentConfig.value, enableWhenNotSlow = true)
        scope.launch {
            suppressOutgoingPatchCount.incrementAndGet()
            try {
                repository.updateVisualizerConfig { cfg ->
                    profile.applyToConfig(cfg, enableWhenNotSlow = true)
                }
            } finally {
                suppressOutgoingPatchCount.decrementAndGet()
            }
        }
        scheduleConfigDiff(
            updatedCfg.toSyncedConfig(
                lyricSyncOffsetMs = lastSyncedConfig.lyricSyncOffsetMs,
                remoteLatencyMs = _tvUi.value.remoteLatencyMs,
                tvPerformanceProfile = profile.name
            ).copy(renderEngineMode = lastSyncedConfig.renderEngineMode)
        )
        sendTvCapabilitiesUpdate()
    }

    fun runTvDiagnostics(applyRecommended: Boolean = true) {
        if (activeRole == DeviceRole.PHONE) {
            phoneClient?.sendMessage(RemoteMessage.Command(RemoteCommandAction.RUN_DIAGNOSTICS))
            return
        }
        if (_tvUi.value.isRunningDiagnostics) return
        _tvUi.value = _tvUi.value.copy(
            isRunningDiagnostics = true,
            tvDiagnosticsSummary = "Running hardware check…"
        )
        scope.launch {
            val result = TvDiagnostics.run(context)
            val summary = result.toCompactSummary()
            pairingStore.saveTvDiagnostics(summary, result.recommendedProfile, applyAsActive = applyRecommended)
            pairingStore.saveTvRecommendedEngine(result.recommendedEngine)
            val newProfile = if (applyRecommended) result.recommendedProfile else pairingStore.getTvPerformanceProfile()
            _tvUi.value = _tvUi.value.copy(
                isRunningDiagnostics = false,
                tvDiagnosticsSummary = summary,
                tvProfile = newProfile,
                tvRecommendedEngine = result.recommendedEngine
            )
            if (applyRecommended) {
                val updatedCfg = newProfile.applyToConfig(currentConfig.value, enableWhenNotSlow = true)
                suppressOutgoingPatchCount.incrementAndGet()
                try {
                    repository.updateVisualizerConfig { cfg ->
                        newProfile.applyToConfig(cfg, enableWhenNotSlow = true)
                    }
                } finally {
                    suppressOutgoingPatchCount.decrementAndGet()
                }
                scheduleConfigDiff(
                    updatedCfg.toSyncedConfig(
                        lyricSyncOffsetMs = lyricsState.value.syncOffsetMs,
                        remoteLatencyMs = _tvUi.value.remoteLatencyMs,
                        tvPerformanceProfile = newProfile.name
                    )
                )
            }
            sendTvCapabilitiesUpdate()
        }
    }

    private fun sendTvCapabilitiesUpdate() {
        val ack = RemoteMessage.HelloAck(
            tvName = pairingStore.getTvDisplayName(),
            token = null,
            maxFps = _tvUi.value.tvProfile.maxFps,
            freeStorageMb = mediaCache.freeStorageMb(),
            cachedMediaHashes = mediaCache.listReadyHashes(),
            tvProfile = _tvUi.value.tvProfile.name,
            tvDiagnosticsSummary = _tvUi.value.tvDiagnosticsSummary,
            pcmStreamPort = _tvUi.value.pcmStreamPort
        )
        tvServer?.sendMessage(ack)
    }

    fun stopTvHost() {
        positionBroadcastJob?.cancel()
        remotePositionTickJob?.cancel()
        spectrumDrainJob?.cancel()
        discovery.stopAdvertising()
        tvAudioStreamServer?.stop()
        tvAudioStreamServer = null
        tvServer?.stop()
        tvServer = null
        spectrumBuffer.clear()
        _tvUi.value = _tvUi.value.copy(
            isServerRunning = false,
            isPhoneConnected = false,
            connectedPhoneName = null,
            isReceivingPcmStream = false,
            pcmStreamPort = 0
        )
    }

    fun onTvResume() {
        if (activeRole == DeviceRole.TV_HOST) {
            val server = tvServer
            if (server?.isRunning != true) {
                startTvHost()
            } else {
                val ip = RemoteDiscovery.getLocalIpv4Address()
                val tvName = pairingStore.getTvDisplayName()
                val port = server.boundPort
                _tvUi.value = _tvUi.value.copy(
                    ipAddress = ip,
                    tvName = tvName,
                    port = port,
                    cacheUsedMb = mediaCache.usedMb()
                )
                // Always restore discovery advertising after pause/resume
                discovery.startAdvertising(localOriginId, tvName, port)
            }
        }
    }

    fun onTvPause() {
        // Keep server running while phone is connected; otherwise pause cleanly
        if (activeRole == DeviceRole.TV_HOST && !_tvUi.value.isPhoneConnected) {
            discovery.stopAdvertising()
        }
    }

    fun approveSecondPhone(allow: Boolean) {
        val req = _tvUi.value.pendingApproval ?: return
        tvServer?.resolveApproval(req.requestId, allow)
    }

    fun forgetAllPhonesOnTv() {
        val newCode = pairingStore.forgetAllPhones()
        tvServer?.disconnectActivePhone()
        _tvUi.value = _tvUi.value.copy(
            pairingCode = newCode,
            connectedPhoneName = null,
            isPhoneConnected = false
        )
    }

    fun setTvCacheLimitMb(mb: Int) {
        pairingStore.setCacheLimitMb(mb)
        mediaCache.ensureSpace(0L)
        _tvUi.value = _tvUi.value.copy(
            cacheLimitMb = pairingStore.getCacheLimitMb(),
            cacheUsedMb = mediaCache.usedMb()
        )
    }

    fun clearTvCache() {
        mediaCache.clearUnused()
        _tvUi.value = _tvUi.value.copy(
            cacheUsedMb = mediaCache.usedMb(),
            cachedMediaHashes = mediaCache.listReadyHashes().toSet()
        )
    }

    fun setTvAutoHideSeconds(seconds: Int) {
        pairingStore.setAutoHideSeconds(seconds)
        _tvUi.value = _tvUi.value.copy(autoHideSeconds = pairingStore.getAutoHideSeconds())
    }

    fun setTvShowFpsOverlay(enabled: Boolean) {
        pairingStore.setTvShowFpsOverlay(enabled)
        _tvUi.value = _tvUi.value.copy(showFpsOverlay = enabled)
    }

    fun setTvLatencyMs(ms: Int) {
        val clamped = ms.coerceIn(-500, 500)
        pairingStore.setRemoteLatencyMs(clamped)
        _tvUi.value = _tvUi.value.copy(remoteLatencyMs = clamped)
        scheduleConfigDiff(lastSyncedConfig.copy(remoteLatencyMs = clamped))
    }

    fun dismissTvError() {
        _tvUi.value = _tvUi.value.copy(errorBanner = null)
    }

    fun requestVideoFromPhone(videoId: String) {
        val libItem = _tvUi.value.phoneVideoLibrary.firstOrNull { it.id == videoId }
        val isBundled = BUNDLED_VISUALIZER_VIDEOS.any { it.id == videoId }
        if (isBundled || libItem == null) {
            scope.launch {
                repository.updateVisualizerConfig { it.copy(selectedVideoId = videoId) }
            }
            return
        }
        val (state, _) = mediaCache.statusOf(libItem.sha256)
        if (state == MediaCacheState.READY) {
            applyTvCachedVideo(libItem)
        } else {
            tvServer?.sendMessage(RemoteMessage.VideoRequest(videoId))
            _tvUi.value = _tvUi.value.copy(
                transferProgress = TransferProgressState(libItem.sha256, libItem.title, 0L, libItem.size, isVideo = true)
            )
        }
    }

    fun handleTvVideoPlaybackError(video: VisualizerVideoItem) {
        if (video.isBundled) return
        tvServer?.sendMessage(
            RemoteMessage.ErrorMsg(
                RemoteErrorCode.UNSUPPORTED_CODEC.name,
                "Unsupported video format on TV: ${video.title}"
            )
        )
        _tvUi.value = _tvUi.value.copy(errorBanner = "Unsupported video format on TV")
        scope.launch {
            repository.updateVisualizerConfig { it.copy(selectedVideoId = previousValidVideoId) }
        }
    }

    fun adjustTvVolume(deltaSteps: Int): Int {
        val mgr = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 50
        val dir = if (deltaSteps > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        runCatching { mgr.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0) }
        return readVolumePercent()
    }

    fun setTvVolumePercent(percent: Int) {
        val mgr = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val max = mgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = ((percent.coerceIn(0, 100) / 100f) * max).roundToInt().coerceIn(0, max)
        runCatching { mgr.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
    }

    fun tvTogglePlayPause() {
        if (_tvUi.value.audioMode == AudioMode.TV_PLAYS) {
            builtinPlayer.togglePlayPause()
            broadcastTvPositionNow()
        } else {
            tvServer?.sendMessage(RemoteMessage.Command(RemoteCommandAction.TOGGLE))
        }
    }

    fun tvSeekTo(positionMs: Long) {
        if (_tvUi.value.audioMode == AudioMode.TV_PLAYS) {
            builtinPlayer.seekTo(positionMs)
            broadcastTvPositionNow()
        } else {
            tvServer?.sendMessage(RemoteMessage.Command(RemoteCommandAction.SEEK, positionMs.toString()))
        }
    }

    fun tvNextTrack() {
        if (_tvUi.value.audioMode == AudioMode.TV_PLAYS) {
            scope.launch { advanceTvQueue(1) }
        } else {
            tvServer?.sendMessage(RemoteMessage.Command(RemoteCommandAction.NEXT))
        }
    }

    fun tvPrevTrack() {
        if (_tvUi.value.audioMode == AudioMode.TV_PLAYS) {
            scope.launch { advanceTvQueue(-1) }
        } else {
            tvServer?.sendMessage(RemoteMessage.Command(RemoteCommandAction.PREV))
        }
    }

    private fun pushRemotePositionToTvUi(positionMs: Long, isPlaying: Boolean) {
        val base = lastRemoteTrackMeta ?: return
        val clamped = if (base.durationMs > 0L) positionMs.coerceIn(0L, base.durationMs) else positionMs.coerceAtLeast(0L)
        val updated = base.copy(
            positionMs = clamped,
            isPlaying = isPlaying,
            status = if (isPlaying) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED,
            updatedAtMs = System.currentTimeMillis()
        )
        lastRemoteTrackMeta = updated
        onRemoteTrackApplied(updated)
    }

    private fun startTvLoops() {
        positionBroadcastJob?.cancel()
        positionBroadcastJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                if (_tvUi.value.isPhoneConnected && _tvUi.value.audioMode == AudioMode.TV_PLAYS) {
                    broadcastTvPositionNow()
                }
            }
        }
        remotePositionTickJob?.cancel()
        remotePositionTickJob = scope.launch {
            while (isActive) {
                delay(250L)
                val useRemotePos = _tvUi.value.audioMode != AudioMode.TV_PLAYS ||
                    !builtinPlayer.playbackState.value.isPlaying
                if (useRemotePos && remotePosIsPlaying) {
                    val est = currentExtrapolatedRemotePositionMs()
                    val base = lastRemoteTrackMeta
                    if (base != null) {
                        val clamped = if (base.durationMs > 0L) est.coerceIn(0L, base.durationMs) else est.coerceAtLeast(0L)
                        if (kotlin.math.abs(clamped - base.positionMs) >= 120L || !base.isPlaying) {
                            pushRemotePositionToTvUi(clamped, isPlaying = true)
                        }
                    }
                    val ls = lyricsState.value
                    val idx = findActiveLyricLine(ls.lyrics, est + ls.syncOffsetMs)
                    if (idx != ls.activeLineIndex) {
                        onRemoteLyricsApplied(ls.copy(activeLineIndex = idx))
                    }
                }
            }
        }
        spectrumDrainJob?.cancel()
        spectrumDrainJob = scope.launch {
            while (isActive) {
                delay(16L)
                val now = SystemClock.elapsedRealtime()
                val tvUsesLocalPcmFft = _tvUi.value.tvAnalysisMode == TvAnalysisMode.TV_PCM
                val pcmActive = _tvUi.value.isReceivingPcmStream ||
                    (lastPcmReceivedElapsedMs > 0L && now - lastPcmReceivedElapsedMs <= RemoteConstants.REMOTE_IDLE_TIMEOUT_MS)
                val shouldDrainSpectrum = (!tvUsesLocalPcmFft || !pcmActive) && (
                    _tvUi.value.audioMode == AudioMode.PHONE_PLAYS ||
                        _tvUi.value.audioMode == AudioMode.STREAM_PCM ||
                        (_tvUi.value.audioMode == AudioMode.TV_PLAYS && !builtinPlayer.playbackState.value.isPlaying)
                    )
                if (shouldDrainSpectrum && !tvManualLocalInputActive) {
                    val due = spectrumBuffer.pollDue(
                        nowLocalMs = now,
                        clockOffsetMs = 0L,
                        latencyMs = _tvUi.value.remoteLatencyMs
                    )
                    if (due != null) {
                        if (analysisEngine.activeSource.value != AudioInputSource.REMOTE_STREAM) {
                            analysisEngine.switchSource(AudioInputSource.REMOTE_STREAM)
                        }
                        analysisEngine.submitRemoteFrame(due)
                        if (!_tvUi.value.hasActiveRemoteStream) {
                            _tvUi.value = _tvUi.value.copy(hasActiveRemoteStream = true)
                        }
                    } else if (spectrumBuffer.isIdle(now) && _tvUi.value.hasActiveRemoteStream && !pcmActive) {
                        _tvUi.value = _tvUi.value.copy(hasActiveRemoteStream = false)
                    }
                } else if (pcmActive && !_tvUi.value.hasActiveRemoteStream) {
                    _tvUi.value = _tvUi.value.copy(hasActiveRemoteStream = true)
                } else if (!pcmActive && _tvUi.value.audioMode == AudioMode.STREAM_PCM && _tvUi.value.hasActiveRemoteStream) {
                    _tvUi.value = _tvUi.value.copy(hasActiveRemoteStream = false)
                }
            }
        }
    }

    private fun broadcastTvPositionNow() {
        val pb = builtinPlayer.playbackState.value
        val curIdx = _tvUi.value.currentQueueIndex
        val trackId = _tvUi.value.queue.getOrNull(curIdx)?.trackId.orEmpty()
        tvServer?.sendMessage(
            RemoteMessage.Position(
                trackId = trackId,
                positionMs = pb.positionMs,
                isPlaying = pb.isPlaying,
                sentAt = SystemClock.elapsedRealtime()
            )
        )
    }

    private fun playTvQueueIndex(index: Int) {
        val queue = _tvUi.value.queue
        if (queue.isEmpty()) return
        val safeIdx = index.coerceIn(0, queue.lastIndex)
        val item = queue[safeIdx]
        val file = mediaCache.findExistingFile(item.sha256) ?: return
        mediaCache.protectedAudioSha = item.sha256
        _tvUi.value = _tvUi.value.copy(currentQueueIndex = safeIdx)
        tvManualLocalInputActive = false
        onRemoteTrackApplied(null)
        analysisEngine.switchSource(AudioInputSource.LOCAL_FILE)
        builtinPlayer.playLocalFile(Uri.fromFile(file))

        // Restore cached lyrics/art if present
        val (hasLyrics, cachedLyrics) = mediaCache.getLyrics(item.trackId)
        if (hasLyrics) {
            onRemoteLyricsApplied(
                lyricsState.value.copy(
                    isLoading = false,
                    lyrics = cachedLyrics,
                    activeLineIndex = -1,
                    errorMessage = if (cachedLyrics == null) "No lyrics" else null
                )
            )
            _tvUi.value = _tvUi.value.copy(lyricsStatusNoLyrics = cachedLyrics == null)
        }
        activeRemoteTrackId = item.trackId
        val queueArtFile = mediaCache.getArtworkFile(item.trackId)
        val queueArtBmp = queueArtFile?.let { artFile ->
            runCatching { BitmapFactory.decodeFile(artFile.absolutePath) }.getOrNull()
        }
        onRemoteArtworkApplied(queueArtBmp)

        tvServer?.sendMessage(
            RemoteMessage.Track(
                trackId = item.trackId,
                title = item.title,
                artist = item.artist,
                album = item.album,
                durationMs = item.durationMs,
                hasArt = mediaCache.getArtworkFile(item.trackId) != null
            )
        )
        broadcastTvPositionNow()
    }

    private fun advanceTvQueue(delta: Int) {
        val queue = _tvUi.value.queue
        if (queue.isEmpty()) return
        val cur = _tvUi.value.currentQueueIndex.coerceAtLeast(0)
        val next = ((cur + delta) % queue.size + queue.size) % queue.size
        playTvQueueIndex(next)
    }

    private fun applyTvCachedVideo(videoItem: RemoteVideoItem) {
        val file = mediaCache.findExistingFile(videoItem.sha256) ?: return
        mediaCache.protectedVideoSha = videoItem.sha256
        val prevSelected = currentConfig.value.selectedVideoId
        if (prevSelected != videoItem.id) {
            previousValidVideoId = prevSelected
        }
        val localItem = VisualizerVideoItem(
            id = videoItem.id,
            title = videoItem.title,
            isBundled = false,
            filePath = file.absolutePath,
            durationMs = videoItem.durationMs
        )
        scope.launch {
            suppressOutgoingPatchCount.incrementAndGet()
            try {
                repository.updateVisualizerConfig { cfg ->
                    val others = cfg.userVideos.filterNot { it.id == videoItem.id }
                    cfg.copy(
                        userVideos = others + localItem,
                        selectedVideoId = videoItem.id
                    )
                }
            } finally {
                suppressOutgoingPatchCount.decrementAndGet()
            }
        }
        _tvUi.value = _tvUi.value.copy(transferProgress = null)
    }

    private val tvServerListener = object : TvHostServerListener {
        override fun onPhoneConnected(deviceName: String, deviceId: String) {
            _tvUi.value = _tvUi.value.copy(
                isPhoneConnected = true,
                connectedPhoneName = deviceName,
                errorBanner = null
            )
        }

        override fun onPhoneDisconnected() {
            spectrumBuffer.clear()
            _tvUi.value = _tvUi.value.copy(
                isPhoneConnected = false,
                connectedPhoneName = null,
                hasActiveRemoteStream = false
            )
            // Mode A continues playing the queue even if the phone leaves Wi-Fi!
        }

        override fun onStateSnapshot(msg: RemoteMessage.StateSnapshot) {
            syncState.resetForSnapshot(
                snapshotRev = msg.rev,
                keys = SyncedConfigCodec.toMap(msg.config).keys,
                fromPhone = true
            )
            val activeProfile = _tvUi.value.tvProfile
            val maxFps = activeProfile.maxFps
            val clampedFps = msg.config.targetFps.coerceAtMost(maxFps)
            // Default lyrics ON on TV unless the user explicitly toggled them off on TV or remote
            val resolvedTvLyrics = if (pairingStore.hasUserSetTvLyrics()) {
                pairingStore.getTvLyricsEnabled()
            } else {
                true
            }
            // Keep OpenGL ES hardware as default on TV until explicitly changed on TV
            val resolvedEngine = if (pairingStore.hasUserSetTvRenderEngine()) {
                pairingStore.getTvRenderEngineMode().name
            } else {
                com.example.model.RenderEngineMode.OPENGL.name
            }
            val isSlowProfile = activeProfile == TvPerformanceProfile.SLOW
            val safeStyleIndex = if (isSlowProfile && msg.config.styleIndex == com.example.model.VisualizerStyle.DEPTH_STAGE.index) {
                com.example.model.VisualizerStyle.CLASSIC_BARS.index
            } else {
                msg.config.styleIndex
            }
            val safeEngine = if (isSlowProfile) {
                val parsed = com.example.model.RenderEngineMode.entries.firstOrNull { it.name == resolvedEngine }
                    ?: com.example.model.RenderEngineMode.OPENGL
                if (parsed.isOpenGl) com.example.model.RenderEngineMode.OPENGL.name else com.example.model.RenderEngineMode.STANDARD.name
            } else {
                when (resolvedEngine) {
                    com.example.model.RenderEngineMode.SURFACE_OPENGL.name -> com.example.model.RenderEngineMode.OPENGL.name
                    com.example.model.RenderEngineMode.SURFACE_SOFTWARE_2D.name -> com.example.model.RenderEngineMode.STANDARD.name
                    com.example.model.RenderEngineMode.OPENGL.name,
                    com.example.model.RenderEngineMode.FILAMENT.name,
                    com.example.model.RenderEngineMode.SURFACE_HARDWARE_2D.name,
                    com.example.model.RenderEngineMode.STANDARD.name -> resolvedEngine
                    else -> com.example.model.RenderEngineMode.OPENGL.name
                }
            }
            val resolvedCinemaColor = if (pairingStore.hasUserSetTvCinemaColor()) {
                pairingStore.getTvCinemaColorMode().name
            } else {
                com.example.model.KineticLyricColorMode.ARTWORK_NEON.name
            }
            val resolvedVideoBrightness = if (pairingStore.hasUserSetTvVideoBrightness()) {
                pairingStore.getTvVideoBrightness()
            } else {
                PairingStore.DEFAULT_TV_VIDEO_BRIGHTNESS
            }
            val adjusted = msg.config.copy(
                styleIndex = safeStyleIndex,
                targetFps = clampedFps,
                showLyricsOverlay = resolvedTvLyrics,
                renderEngineMode = safeEngine,
                cinemaColorMode = resolvedCinemaColor,
                videoBrightness = resolvedVideoBrightness,
                transparency = if (isSlowProfile) 1.0f else msg.config.transparency,
                glassOpacity = if (isSlowProfile) 1.0f else msg.config.glassOpacity,
                glowBlur = if (isSlowProfile) 0f else msg.config.glowBlur,
                globalSmokeEnabled = if (isSlowProfile) false else msg.config.globalSmokeEnabled,
                globalAtmosphereMode = if (isSlowProfile && msg.config.globalAtmosphereMode == com.example.model.StageAtmosphereMode.SMOKE.name) {
                    com.example.model.StageAtmosphereMode.OFF.name
                } else {
                    msg.config.globalAtmosphereMode
                },
                tiltEnabled = if (isSlowProfile) false else msg.config.tiltEnabled,
                stereo3dDepthEnabled = if (isSlowProfile) false else msg.config.stereo3dDepthEnabled,
                lyricVisualEffect = if (isSlowProfile) com.example.model.LyricVisualEffect.NONE.name else msg.config.lyricVisualEffect,
                unfocusedMenuBlurEnabled = if (isSlowProfile) false else msg.config.unfocusedMenuBlurEnabled,
                glassEffectEnabled = if (isSlowProfile) false else msg.config.glassEffectEnabled,
                playerMenuGlassEnabled = if (isSlowProfile) false else msg.config.playerMenuGlassEnabled,
                menuAnimationsEnabled = if (isSlowProfile) false else msg.config.menuAnimationsEnabled
            )

            lastSyncedConfig = adjusted
            _tvUi.value = _tvUi.value.copy(
                audioMode = msg.audioMode,
                remoteLatencyMs = adjusted.remoteLatencyMs
            )
            pairingStore.setRemoteLatencyMs(adjusted.remoteLatencyMs)
            // Keep TV's own -1500ms default / user-saved lyrics offset instead of overwriting from phone
            onRemoteSyncOffsetApplied(pairingStore.getTvLyricsSyncOffsetMs())
            scope.launch {
                suppressOutgoingPatchCount.incrementAndGet()
                try {
                    repository.updateVisualizerConfig { cfg ->
                        cfg.applySyncedConfig(adjusted)
                    }
                } finally {
                    suppressOutgoingPatchCount.decrementAndGet()
                }
            }
            val diffBack = SyncedConfigCodec.diff(msg.config, adjusted)
                .filterKeys { it != "renderEngineMode" }
            if (diffBack.isNotEmpty()) {
                val rev = syncState.nextLocalRev(diffBack.keys)
                tvServer?.sendMessage(
                    RemoteMessage.ConfigPatch(
                        rev = rev,
                        origin = localOriginId,
                        fields = diffBack,
                        originIsPhone = false
                    )
                )
            }
            if (msg.audioMode == AudioMode.PHONE_PLAYS || msg.audioMode == AudioMode.STREAM_PCM) {
                builtinPlayer.pause()
                if (msg.audioMode == AudioMode.STREAM_PCM) spectrumBuffer.clear()
                if (!tvManualLocalInputActive) {
                    analysisEngine.switchSource(AudioInputSource.REMOTE_STREAM)
                }
            }
        }

        override fun onConfigPatch(msg: RemoteMessage.ConfigPatch) {
            val accepted = syncState.acceptRemotePatch(
                origin = msg.origin,
                remoteRev = msg.rev,
                patch = msg.fields,
                originIsPhone = msg.originIsPhone
            )
            if (accepted.isEmpty()) return
            var updated = SyncedConfigCodec.applyPatch(lastSyncedConfig, accepted)
            val beforeClamps = updated
            if (accepted.containsKey("tvPerformanceProfile")) {
                val prof = TvPerformanceProfile.fromStoredName(updated.tvPerformanceProfile)
                pairingStore.setTvPerformanceProfile(prof)
                _tvUi.value = _tvUi.value.copy(tvProfile = prof)
            }
            val activeProf = _tvUi.value.tvProfile
            if (activeProf == TvPerformanceProfile.SLOW) {
                val safeStyleIndex = if (updated.styleIndex == com.example.model.VisualizerStyle.DEPTH_STAGE.index) {
                    com.example.model.VisualizerStyle.CLASSIC_BARS.index
                } else {
                    updated.styleIndex
                }
                val parsedEngine = com.example.model.RenderEngineMode.entries.firstOrNull { it.name == updated.renderEngineMode }
                    ?: com.example.model.RenderEngineMode.OPENGL
                val safeEngine = if (parsedEngine.isOpenGl) {
                    com.example.model.RenderEngineMode.OPENGL.name
                } else {
                    com.example.model.RenderEngineMode.STANDARD.name
                }
                updated = updated.copy(
                    styleIndex = safeStyleIndex,
                    renderEngineMode = safeEngine,
                    transparency = 1.0f,
                    glassOpacity = 1.0f,
                    glowBlur = 0f,
                    globalSmokeEnabled = false,
                    globalAtmosphereMode = if (updated.globalAtmosphereMode == com.example.model.StageAtmosphereMode.SMOKE.name) {
                        com.example.model.StageAtmosphereMode.OFF.name
                    } else {
                        updated.globalAtmosphereMode
                    },
                    tiltEnabled = false,
                    stereo3dDepthEnabled = false,
                    lyricVisualEffect = com.example.model.LyricVisualEffect.NONE.name,
                    unfocusedMenuBlurEnabled = false,
                    glassEffectEnabled = false,
                    playerMenuGlassEnabled = false,
                    menuAnimationsEnabled = false
                )
            }
            val maxFps = activeProf.maxFps
            val clampedFps = updated.targetFps.coerceAtMost(maxFps)
            if (clampedFps != updated.targetFps) {
                updated = updated.copy(targetFps = clampedFps)
            }
            lastSyncedConfig = updated

            // If a non-bundled video is selected, ensure it's cached or request it
            if (accepted.containsKey("selectedVideoId")) {
                val vidId = updated.selectedVideoId
                val isBundled = BUNDLED_VISUALIZER_VIDEOS.any { it.id == vidId }
                if (!isBundled) {
                    val libItem = _tvUi.value.phoneVideoLibrary.firstOrNull { it.id == vidId }
                    if (libItem != null) {
                        val (st, _) = mediaCache.statusOf(libItem.sha256)
                        if (st == MediaCacheState.READY) {
                            applyTvCachedVideo(libItem)
                        } else {
                            tvServer?.sendMessage(RemoteMessage.MediaStatus(libItem.sha256, st, mediaCache.statusOf(libItem.sha256).second))
                            tvServer?.sendMessage(RemoteMessage.VideoRequest(vidId))
                        }
                    }
                } else {
                    previousValidVideoId = vidId
                }
            }

            if (accepted.containsKey("lyricSyncOffsetMs")) {
                // Keep TV's own lyrics sync offset independent from the phone's offset
                onRemoteSyncOffsetApplied(pairingStore.getTvLyricsSyncOffsetMs())
            }
            if (accepted.containsKey("remoteLatencyMs")) {
                pairingStore.setRemoteLatencyMs(updated.remoteLatencyMs)
                _tvUi.value = _tvUi.value.copy(remoteLatencyMs = updated.remoteLatencyMs)
            }
            if (accepted.containsKey("showLyricsOverlay")) {
                pairingStore.setTvLyricsEnabled(updated.showLyricsOverlay)
            }
            if (accepted.containsKey("cinemaColorMode")) {
                com.example.model.KineticLyricColorMode.entries.firstOrNull { it.name == updated.cinemaColorMode }
                    ?.let { pairingStore.setTvCinemaColorMode(it) }
            }
            if (accepted.containsKey("videoBrightness")) {
                pairingStore.setTvVideoBrightness(updated.videoBrightness)
            }

            scope.launch {
                suppressOutgoingPatchCount.incrementAndGet()
                try {
                    repository.updateVisualizerConfig { it.applySyncedConfig(updated) }
                } finally {
                    suppressOutgoingPatchCount.decrementAndGet()
                }
            }
            val clampDiff = SyncedConfigCodec.diff(beforeClamps, updated)
                .filterKeys { it != "renderEngineMode" }
            if (clampDiff.isNotEmpty()) {
                val rev = syncState.nextLocalRev(clampDiff.keys)
                tvServer?.sendMessage(
                    RemoteMessage.ConfigPatch(
                        rev = rev,
                        origin = localOriginId,
                        fields = clampDiff,
                        originIsPhone = false
                    )
                )
            }
        }

        override fun onTrackReceived(msg: RemoteMessage.Track) {
            val preservedPos = if (msg.trackId == remotePosTrackId) {
                val est = currentExtrapolatedRemotePositionMs().coerceAtLeast(0L)
                if (msg.durationMs > 0L) est.coerceAtMost(msg.durationMs) else est
            } else {
                0L
            }
            val meta = PlaybackMetadata(
                packageName = "com.example.remote",
                appLabel = _tvUi.value.connectedPhoneName ?: "Phone",
                title = msg.title.ifBlank { "No Track Playing" },
                artist = msg.artist,
                album = msg.album,
                durationMs = msg.durationMs,
                positionMs = preservedPos,
                isPlaying = remotePosIsPlaying,
                status = if (remotePosIsPlaying) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED
            )
            activeRemoteTrackId = msg.trackId
            lastRemoteTrackMeta = meta
            onRemoteTrackApplied(meta)
            // Restore cached lyrics/artwork immediately if already stored on TV
            val (hasLyrics, cachedLyrics) = mediaCache.getLyrics(msg.trackId)
            if (hasLyrics) {
                val estPos = currentExtrapolatedRemotePositionMs().coerceAtLeast(0L)
                val initialIdx = findActiveLyricLine(cachedLyrics, estPos + lyricsState.value.syncOffsetMs)
                onRemoteLyricsApplied(
                    lyricsState.value.copy(
                        isLoading = false,
                        lyrics = cachedLyrics,
                        activeLineIndex = initialIdx,
                        errorMessage = if (cachedLyrics == null) "No lyrics" else null
                    )
                )
                _tvUi.value = _tvUi.value.copy(lyricsStatusNoLyrics = cachedLyrics == null)
            }
            val cachedArtFile = mediaCache.getArtworkFile(msg.trackId)
            if (cachedArtFile != null) {
                val bmp = runCatching { BitmapFactory.decodeFile(cachedArtFile.absolutePath) }.getOrNull()
                onRemoteArtworkApplied(bmp)
            } else {
                // Clear previous track's artwork immediately until the new upload arrives (if any)
                onRemoteArtworkApplied(null)
            }
        }

        override fun onLyricsReceived(msg: RemoteMessage.Lyrics) {
            mediaCache.putLyrics(msg.trackId, msg.lyrics)
            val estPos = currentExtrapolatedRemotePositionMs().coerceAtLeast(0L)
            val initialIdx = findActiveLyricLine(msg.lyrics, estPos + lyricsState.value.syncOffsetMs)
            onRemoteLyricsApplied(
                lyricsState.value.copy(
                    isLoading = false,
                    lyrics = msg.lyrics,
                    activeLineIndex = initialIdx,
                    errorMessage = if (msg.lyrics == null) "No lyrics" else null
                )
            )
            _tvUi.value = _tvUi.value.copy(lyricsStatusNoLyrics = msg.lyrics == null)
        }

        override fun onPositionReceived(msg: RemoteMessage.Position) {
            remotePosTrackId = msg.trackId
            remotePosBaseMs = msg.positionMs
            remotePosAnchorElapsedMs = SystemClock.elapsedRealtime()
            remotePosIsPlaying = msg.isPlaying
            val useRemotePos = _tvUi.value.audioMode != AudioMode.TV_PLAYS ||
                !builtinPlayer.playbackState.value.isPlaying
            if (useRemotePos) {
                pushRemotePositionToTvUi(msg.positionMs, msg.isPlaying)
            }
            val ls = lyricsState.value
            val idx = findActiveLyricLine(ls.lyrics, msg.positionMs + ls.syncOffsetMs)
            if (idx != ls.activeLineIndex) {
                onRemoteLyricsApplied(ls.copy(activeLineIndex = idx))
            }
        }

        override fun onCommandReceived(msg: RemoteMessage.Command) {
            when (msg.action) {
                RemoteCommandAction.PLAY -> {
                    if (_tvUi.value.audioMode == AudioMode.TV_PLAYS && !builtinPlayer.playbackState.value.isPlaying) {
                        builtinPlayer.togglePlayPause()
                        broadcastTvPositionNow()
                    }
                }
                RemoteCommandAction.PAUSE -> {
                    if (_tvUi.value.audioMode == AudioMode.TV_PLAYS) {
                        builtinPlayer.pause()
                        broadcastTvPositionNow()
                    }
                }
                RemoteCommandAction.TOGGLE -> tvTogglePlayPause()
                RemoteCommandAction.NEXT -> tvNextTrack()
                RemoteCommandAction.PREV -> tvPrevTrack()
                RemoteCommandAction.SEEK -> msg.value?.toLongOrNull()?.let(::tvSeekTo)
                RemoteCommandAction.VOLUME_SET -> msg.value?.toIntOrNull()?.let(::setTvVolumePercent)
                RemoteCommandAction.VOLUME_DELTA -> msg.value?.toIntOrNull()?.let(::adjustTvVolume)
                RemoteCommandAction.AUDIO_MODE -> {
                    val mode = AudioMode.entries.firstOrNull { it.name == msg.value } ?: AudioMode.TV_PLAYS
                    applyTvAudioModeInternal(mode, sendToPhone = false)
                }
                RemoteCommandAction.PLAY_QUEUE_INDEX -> {
                    msg.value?.toIntOrNull()?.let { idx ->
                        scope.launch { playTvQueueIndex(idx) }
                    }
                }
                RemoteCommandAction.SET_TV_PROFILE -> {
                    val prof = TvPerformanceProfile.fromStoredName(msg.value)
                    setTvPerformanceProfile(prof)
                }
                RemoteCommandAction.RUN_DIAGNOSTICS -> {
                    runTvDiagnostics(applyRecommended = true)
                }
                RemoteCommandAction.SET_TV_ANALYSIS_MODE -> {
                    val mode = TvAnalysisMode.fromStoredName(msg.value)
                    applyTvAnalysisModeInternal(mode, sendToPhone = false)
                }
            }
        }

        override fun onQueueReceived(msg: RemoteMessage.Queue) {
            _tvUi.value = _tvUi.value.copy(
                queue = msg.items,
                cachedMediaHashes = mediaCache.listReadyHashes().toSet()
            )
            // Auto-start first ready item if nothing is playing in Mode A
            if (_tvUi.value.audioMode == AudioMode.TV_PLAYS && !builtinPlayer.playbackState.value.isPlaying) {
                val firstReadyIdx = msg.items.indexOfFirst { mediaCache.findExistingFile(it.sha256) != null }
                if (firstReadyIdx >= 0) {
                    scope.launch { playTvQueueIndex(firstReadyIdx) }
                }
            }
        }

        override fun onVideoLibraryReceived(msg: RemoteMessage.VideoLibrary) {
            _tvUi.value = _tvUi.value.copy(
                phoneVideoLibrary = msg.items,
                cachedMediaHashes = mediaCache.listReadyHashes().toSet()
            )
        }

        override fun onSpectrumFrame(frame: AudioAnalysisFrame) {
            val now = SystemClock.elapsedRealtime()
            val pcmActive = _tvUi.value.isReceivingPcmStream ||
                (lastPcmReceivedElapsedMs > 0L && now - lastPcmReceivedElapsedMs <= RemoteConstants.REMOTE_IDLE_TIMEOUT_MS)
            // Only ignore phone FFT frames when TV is actively running local FFT on incoming raw PCM
            if (_tvUi.value.tvAnalysisMode == TvAnalysisMode.TV_PCM && pcmActive) {
                return
            }
            spectrumBuffer.push(frame, now)
        }

        override fun onMediaReady(sha256: String, isVideo: Boolean) {
            _tvUi.value = _tvUi.value.copy(
                cachedMediaHashes = mediaCache.listReadyHashes().toSet(),
                cacheUsedMb = mediaCache.usedMb(),
                transferProgress = null
            )
            if (isVideo) {
                val vidItem = _tvUi.value.phoneVideoLibrary.firstOrNull { it.sha256.equals(sha256, ignoreCase = true) }
                if (vidItem != null && (vidItem.id == currentConfig.value.selectedVideoId || vidItem.id == lastSyncedConfig.selectedVideoId)) {
                    applyTvCachedVideo(vidItem)
                }
            } else {
                // Start playing in Mode A once the first track in the queue finishes uploading
                val queue = _tvUi.value.queue
                if (_tvUi.value.audioMode == AudioMode.TV_PLAYS && !builtinPlayer.playbackState.value.isPlaying) {
                    val idx = queue.indexOfFirst { it.sha256.equals(sha256, ignoreCase = true) }
                    if (idx == 0 || (_tvUi.value.currentQueueIndex == -1 && idx >= 0)) {
                        scope.launch { playTvQueueIndex(idx) }
                    }
                }
            }
        }

        override fun onArtworkReady(trackId: String, filePath: String) {
            val active = activeRemoteTrackId
            if (active != null && trackId != active) return
            runCatching { BitmapFactory.decodeFile(filePath) }.getOrNull()?.let { bmp ->
                onRemoteArtworkApplied(bmp)
            }
        }

        override fun onTransferProgress(sha256: String, bytes: Long, total: Long) {
            _tvUi.value = _tvUi.value.copy(
                transferProgress = if (bytes >= total && total > 0L) null
                else TransferProgressState(sha256, "Receiving media", bytes, total)
            )
        }

        override fun onApprovalRequested(request: PendingApprovalRequest) {
            _tvUi.value = _tvUi.value.copy(pendingApproval = request)
        }

        override fun onApprovalResolved() {
            _tvUi.value = _tvUi.value.copy(pendingApproval = null)
        }

        override fun onError(code: RemoteErrorCode, message: String) {
            _tvUi.value = _tvUi.value.copy(errorBanner = message)
        }
    }

    // =========================================================================
    // PHONE CONTROLLER ACTIONS
    // =========================================================================
    private fun initPhoneClientIfNeeded() {
        if (phoneClient != null) return
        phoneClient = PhoneRemoteClient(
            context = context,
            pairingStore = pairingStore,
            appVersion = BuildConfig.VERSION_NAME,
            listener = phoneClientListener
        )
    }

    fun onPhoneForegroundChanged(inForeground: Boolean) {
        if (activeRole != DeviceRole.PHONE) return
        isPhoneForeground = inForeground
        if (!inForeground) {
            discovery.stopScanning()
        } else {
            dismissedPromptTvKey = null
            userDisconnectedInSession = false
            lastAutoConnectAttemptMs = 0L
            syncDiscoveryScanning()
            evaluateAutoDetectPrompt(discovery.discoveredTvs.value)
        }
    }

    fun confirmPendingTvPrompt() {
        val detected = _phoneUi.value.pendingTvPrompt ?: return
        val rem = pairingStore.getRememberedTv()
        val matchedRem = rem?.takeIf {
            TvWifiFingerprint.matchesDiscoveredTvForAutoConnect(it, detected, TvWifiFingerprint.current(context))
        }
        _phoneUi.value = _phoneUi.value.copy(pendingTvPrompt = null)
        connectToTv(
            host = detected.host,
            port = detected.port,
            tvId = detected.id,
            tvName = detected.name,
            pairingCode = null,
            token = matchedRem?.token
        )
    }

    fun dismissPendingTvPrompt() {
        val detected = _phoneUi.value.pendingTvPrompt
        if (detected != null) {
            dismissedPromptTvKey = detected.id
        }
        _phoneUi.value = _phoneUi.value.copy(pendingTvPrompt = null)
    }

    private fun shouldPassiveScanForRememberedTv(): Boolean {
        if (userDisconnectedInSession) return false
        return _phoneUi.value.phase == ConnectionPhase.DISCONNECTED
    }

    private fun syncDiscoveryScanning() {
        if (activeRole != DeviceRole.PHONE || !isPhoneForeground) {
            discovery.stopScanning()
            return
        }
        val shouldScan = pairingSheetOpen || shouldPassiveScanForRememberedTv()
        if (shouldScan) {
            discovery.startScanning()
        } else {
            discovery.stopScanning()
        }
    }

    private fun evaluateAutoDetectPrompt(discoveredList: List<DiscoveredTv>) {
        if (activeRole != DeviceRole.PHONE || !isPhoneForeground) {
            if (_phoneUi.value.pendingTvPrompt != null) {
                _phoneUi.value = _phoneUi.value.copy(pendingTvPrompt = null)
            }
            return
        }
        if (_phoneUi.value.phase != ConnectionPhase.DISCONNECTED) {
            if (_phoneUi.value.pendingTvPrompt != null) {
                _phoneUi.value = _phoneUi.value.copy(pendingTvPrompt = null)
            }
            return
        }
        if (discoveredList.isEmpty()) {
            // Reset dismissal when TVs go offline so re-appearing triggers auto-connect
            dismissedPromptTvKey = null
            if (_phoneUi.value.pendingTvPrompt != null) {
                _phoneUi.value = _phoneUi.value.copy(pendingTvPrompt = null)
            }
            return
        }

        val rem = pairingStore.getRememberedTv()
        val currentFp = TvWifiFingerprint.current(context)
        val matchedRemTv = if (rem != null) {
            discoveredList.firstOrNull {
                TvWifiFingerprint.matchesDiscoveredTvForAutoConnect(rem, it, currentFp)
            }
        } else {
            null
        }
        val targetTv = when {
            rem != null && matchedRemTv != null && rem.autoConnect -> matchedRemTv
            rem != null && matchedRemTv != null && !rem.autoConnect -> {
                discoveredList.firstOrNull { it.id != matchedRemTv.id }
            }
            else -> discoveredList.firstOrNull()
        }
        if (targetTv == null) {
            if (_phoneUi.value.pendingTvPrompt != null) {
                _phoneUi.value = _phoneUi.value.copy(pendingTvPrompt = null)
            }
            return
        }
        if (userDisconnectedInSession || dismissedPromptTvKey == targetTv.id) return

        val reuseToken = if (matchedRemTv != null && targetTv.id == matchedRemTv.id) rem?.token else null

        // Automatically connect to the TV discovered on the same Wi-Fi (with cooldown against thrashing)
        val now = SystemClock.elapsedRealtime()
        if (lastAutoConnectAttemptMs == 0L || now - lastAutoConnectAttemptMs >= 10_000L) {
            lastAutoConnectAttemptMs = now
            Log.i("RemoteCoordinator", "Auto-connecting discovered TV: ${targetTv.name} (${targetTv.host}:${targetTv.port})")
            connectToTv(
                host = targetTv.host,
                port = targetTv.port,
                tvId = targetTv.id,
                tvName = targetTv.name,
                pairingCode = null,
                token = reuseToken
            )
            return
        }

        if (!pairingSheetOpen &&
            (_phoneUi.value.pendingTvPrompt?.endpointKey != targetTv.endpointKey ||
                _phoneUi.value.pendingTvPrompt?.name != targetTv.name)
        ) {
            _phoneUi.value = _phoneUi.value.copy(pendingTvPrompt = targetTv)
        }
    }

    fun startDiscoveryScan() {
        discovery.startScanning()
    }

    fun stopDiscoveryScan() {
        discovery.stopScanning()
    }

    fun setPairingSheetOpen(open: Boolean) {
        pairingSheetOpen = open
        _phoneUi.value = _phoneUi.value.copy(
            openPairingSheet = open,
            pendingTvPrompt = if (open) null else _phoneUi.value.pendingTvPrompt
        )
        syncDiscoveryScanning()
        if (!open) {
            evaluateAutoDetectPrompt(discovery.discoveredTvs.value)
        }
    }

    fun setRemoteScreenOpen(open: Boolean) {
        _phoneUi.value = _phoneUi.value.copy(openRemoteScreen = open)
    }

    fun connectToTv(
        host: String,
        port: Int = RemoteConstants.DEFAULT_PORT,
        tvId: String = "$host:$port",
        tvName: String = "MXM Vis TV",
        pairingCode: String? = null,
        token: String? = null
    ) {
        val cleanHost = host.trim()
        if (cleanHost.isBlank() || cleanHost == "0.0.0.0") {
            _phoneUi.value = _phoneUi.value.copy(
                lastError = "Invalid TV IP address. Check that the TV is connected to Wi-Fi.",
                lastErrorCode = RemoteErrorCode.TV_UNREACHABLE
            )
            return
        }
        userDisconnectedInSession = false
        initPhoneClientIfNeeded()
        _phoneUi.value = _phoneUi.value.copy(
            lastError = null,
            lastErrorCode = null,
            connectedHost = cleanHost,
            connectedPort = port,
            connectedTvName = tvName,
            pendingTvPrompt = null
        )
        phoneClient?.connect(
            host = cleanHost,
            port = port,
            tvId = tvId,
            tvName = tvName,
            pairingCode = pairingCode,
            token = token
        )
    }

    fun disconnectFromTv() {
        spectrumStreamJob?.cancel()
        stopPhonePcmStreaming()
        phoneSessionInitialized = false
        userDisconnectedInSession = true
        phoneClient?.disconnect(clearReconnect = true)
        RemoteForegroundService.stop(context)
        dismissedPromptTvKey = pairingStore.getRememberedTv()?.id
        _phoneUi.value = _phoneUi.value.copy(
            phase = ConnectionPhase.DISCONNECTED,
            openRemoteScreen = false,
            transferProgress = null,
            pendingTvPrompt = null,
            isPcmStreaming = false,
            pcmStreamError = null
        )
        syncDiscoveryScanning()
    }

    fun forgetRememberedTv() {
        disconnectFromTv()
        pairingStore.forgetRememberedTv()
        userDisconnectedInSession = false
        lastAutoConnectAttemptMs = 0L
        dismissedPromptTvKey = null
        _phoneUi.value = _phoneUi.value.copy(rememberedTv = null, pendingTvPrompt = null)
        syncDiscoveryScanning()
    }

    fun setAutoConnect(enabled: Boolean) {
        pairingStore.setRememberedAutoConnect(enabled)
        dismissedPromptTvKey = null
        if (enabled) {
            userDisconnectedInSession = false
            lastAutoConnectAttemptMs = 0L
        }
        _phoneUi.value = _phoneUi.value.copy(
            rememberedTv = pairingStore.getRememberedTv(),
            pendingTvPrompt = if (!enabled) null else _phoneUi.value.pendingTvPrompt
        )
        syncDiscoveryScanning()
        if (enabled) evaluateAutoDetectPrompt(discovery.discoveredTvs.value)
    }

    fun cancelActiveTransfers() {
        phoneClient?.cancelActiveTransfers()
        _phoneUi.value = _phoneUi.value.copy(transferProgress = null)
    }

    fun clearPhoneRemoteError() {
        _phoneUi.value = _phoneUi.value.copy(lastError = null, lastErrorCode = null)
    }

    fun setTvAudioMode(mode: AudioMode) {
        applyTvAudioModeInternal(mode, sendToPhone = true)
    }

    private fun applyTvAudioModeInternal(mode: AudioMode, sendToPhone: Boolean) {
        pairingStore.setAudioMode(mode)
        _tvUi.value = _tvUi.value.copy(audioMode = mode)
        tvManualLocalInputActive = false
        when (mode) {
            AudioMode.PHONE_PLAYS -> {
                builtinPlayer.pause()
                analysisEngine.switchSource(AudioInputSource.REMOTE_STREAM)
                lastRemoteTrackMeta?.let { onRemoteTrackApplied(it) }
            }
            AudioMode.STREAM_PCM -> {
                builtinPlayer.pause()
                spectrumBuffer.clear()
                analysisEngine.switchSource(AudioInputSource.REMOTE_STREAM)
                lastRemoteTrackMeta?.let { onRemoteTrackApplied(it) }
            }
            AudioMode.TV_PLAYS -> {
                spectrumBuffer.clear()
                analysisEngine.switchSource(AudioInputSource.LOCAL_FILE)
                if (builtinPlayer.playbackState.value.status != PlaybackStatus.IDLE) {
                    onRemoteTrackApplied(null)
                }
            }
        }
        if (sendToPhone) {
            tvServer?.sendMessage(RemoteMessage.Command(RemoteCommandAction.AUDIO_MODE, mode.name))
        }
    }

    fun setTvLocalInputSource(source: AudioInputSource) {
        when (source) {
            AudioInputSource.REMOTE_STREAM -> {
                tvManualLocalInputActive = false
                builtinPlayer.pause()
                analysisEngine.switchSource(AudioInputSource.REMOTE_STREAM)
            }
            AudioInputSource.LOCAL_FILE -> {
                tvManualLocalInputActive = true
                spectrumBuffer.clear()
                analysisEngine.switchSource(AudioInputSource.LOCAL_FILE)
            }
            AudioInputSource.MICROPHONE,
            AudioInputSource.EXTERNAL_SESSION,
            AudioInputSource.PLAYBACK_CAPTURE -> {
                tvManualLocalInputActive = true
                builtinPlayer.pause()
                spectrumBuffer.clear()
                val extSession = MediaSessionBridge.externalSessionId.value
                analysisEngine.switchSource(source, externalSessionId = extSession)
            }
        }
    }

    fun setAudioMode(mode: AudioMode) {
        applyPhoneAudioModeInternal(mode, sendToTv = true)
    }

    fun setTvAnalysisMode(mode: TvAnalysisMode) {
        if (activeRole == DeviceRole.PHONE) {
            applyPhoneAnalysisModeInternal(mode, sendToTv = true)
        } else {
            applyTvAnalysisModeInternal(mode, sendToPhone = true)
        }
    }

    private fun applyTvAnalysisModeInternal(mode: TvAnalysisMode, sendToPhone: Boolean) {
        pairingStore.setTvAnalysisMode(mode)
        tvManualLocalInputActive = false
        if (mode == TvAnalysisMode.TV_PCM) {
            spectrumBuffer.clear()
        } else if (_tvUi.value.audioMode != AudioMode.TV_PLAYS) {
            analysisEngine.switchSource(AudioInputSource.REMOTE_STREAM)
        }
        _tvUi.value = _tvUi.value.copy(tvAnalysisMode = mode)
        if (sendToPhone) {
            tvServer?.sendMessage(RemoteMessage.Command(RemoteCommandAction.SET_TV_ANALYSIS_MODE, mode.name))
        }
    }

    private fun applyPhoneAnalysisModeInternal(mode: TvAnalysisMode, sendToTv: Boolean) {
        pairingStore.setTvAnalysisMode(mode)
        _phoneUi.value = _phoneUi.value.copy(
            tvAnalysisMode = mode,
            pcmStreamError = null,
            needsPlaybackCaptureConsent = false
        )
        if (sendToTv) {
            phoneClient?.sendMessage(RemoteMessage.Command(RemoteCommandAction.SET_TV_ANALYSIS_MODE, mode.name))
        }
        if (activeRole == DeviceRole.PHONE && _phoneUi.value.phase == ConnectionPhase.CONNECTED) {
            syncPhoneStreamingForCurrentModes()
        }
    }

    private fun syncPhoneStreamingForCurrentModes() {
        val audioMode = _phoneUi.value.audioMode
        val analysisMode = _phoneUi.value.tvAnalysisMode
        when (audioMode) {
            AudioMode.PHONE_PLAYS -> {
                if (analysisMode == TvAnalysisMode.TV_PCM) {
                    // Keep sound on phone; stream silent raw PCM for TV local FFT (with FFT fallback if capture unavailable)
                    startPhonePcmStreaming(playAudioOnTv = false)
                } else {
                    stopPhonePcmStreaming()
                    startPhoneSpectrumStreaming()
                }
            }
            AudioMode.STREAM_PCM -> {
                if (analysisMode == TvAnalysisMode.PHONE_FFT) {
                    startPhoneSpectrumStreaming()
                } else {
                    spectrumStreamJob?.cancel()
                }
                startPhonePcmStreaming(playAudioOnTv = true)
            }
            AudioMode.TV_PLAYS -> {
                stopPhonePcmStreaming()
                startPhoneSpectrumStreaming()
            }
        }
    }

    private fun applyPhoneAudioModeInternal(mode: AudioMode, sendToTv: Boolean) {
        pairingStore.setAudioMode(mode)
        _phoneUi.value = _phoneUi.value.copy(
            audioMode = mode,
            pcmStreamError = null,
            needsPlaybackCaptureConsent = false
        )
        if (sendToTv) {
            phoneClient?.sendMessage(RemoteMessage.Command(RemoteCommandAction.AUDIO_MODE, mode.name))
        }
        syncPhoneStreamingForCurrentModes()
        when (mode) {
            AudioMode.PHONE_PLAYS, AudioMode.STREAM_PCM -> {
                maybeSendPhoneTrackAndArt(currentPlayback.value, forceResend = true)
            }
            AudioMode.TV_PLAYS -> {
                if (sendToTv && _phoneUi.value.phase == ConnectionPhase.CONNECTED) {
                    _phoneUi.value = _phoneUi.value.copy(openRemoteScreen = true)
                }
            }
        }
    }

    fun setMutePhoneWhenTunnelingLocal(mute: Boolean) {
        _phoneUi.value = _phoneUi.value.copy(mutePhoneWhenTunnelingLocal = mute)
        if (_phoneUi.value.audioMode == AudioMode.STREAM_PCM && activeRole == DeviceRole.PHONE) {
            builtinPlayer.muteLocalOutput = mute
        }
    }

    /** Called after the user grants MediaProjection consent or enables Microphone fallback. */
    fun onCaptureSourceActivated() {
        if (activeRole == DeviceRole.PHONE && _phoneUi.value.phase == ConnectionPhase.CONNECTED) {
            val needsPcm = _phoneUi.value.audioMode == AudioMode.STREAM_PCM ||
                (_phoneUi.value.audioMode == AudioMode.PHONE_PLAYS && _phoneUi.value.tvAnalysisMode == TvAnalysisMode.TV_PCM)
            if (needsPcm) {
                startPhonePcmStreaming(playAudioOnTv = _phoneUi.value.audioMode == AudioMode.STREAM_PCM)
            }
        }
    }

    private fun startPhonePcmStreaming(playAudioOnTv: Boolean = true) {
        stopPhonePcmStreaming()
        val host = _phoneUi.value.connectedHost ?: run {
            _phoneUi.value = _phoneUi.value.copy(
                isPcmStreaming = false,
                pcmStreamError = "Not connected to TV yet."
            )
            return
        }
        val port = _phoneUi.value.pcmStreamPort
        val token = pairingStore.getRememberedTv()?.token
        if (port <= 0 || token.isNullOrBlank()) {
            _phoneUi.value = _phoneUi.value.copy(
                isPcmStreaming = false,
                pcmStreamError = "TV audio stream port unavailable — update TV app or reconnect."
            )
            return
        }

        val activeSrc = analysisEngine.activeSource.value
        val localPlaying = builtinPlayer.playbackState.value.isPlaying || activeSrc == AudioInputSource.LOCAL_FILE
        val hasCaptureReady = localPlaying ||
            (activeSrc == AudioInputSource.PLAYBACK_CAPTURE && analysisEngine.hasPlaybackCapturePermission()) ||
            activeSrc == AudioInputSource.MICROPHONE

        // If user previously granted MediaProjection, switch to PLAYBACK_CAPTURE automatically
        if (!hasCaptureReady && analysisEngine.hasPlaybackCapturePermission()) {
            analysisEngine.switchSource(AudioInputSource.PLAYBACK_CAPTURE)
        }

        val resolvedSrc = analysisEngine.activeSource.value
        val captureActiveNow = localPlaying ||
            (resolvedSrc == AudioInputSource.PLAYBACK_CAPTURE && analysisEngine.hasPlaybackCapturePermission()) ||
            resolvedSrc == AudioInputSource.MICROPHONE

        val sourceLabel = when {
            localPlaying -> "Built-in Player"
            resolvedSrc == AudioInputSource.PLAYBACK_CAPTURE && analysisEngine.hasPlaybackCapturePermission() -> "Phone System Audio"
            resolvedSrc == AudioInputSource.MICROPHONE -> "Microphone Fallback"
            else -> ""
        }

        if (!captureActiveNow) {
            // Still stream live spectrum so TV stays reactive until user grants capture consent
            startPhoneSpectrumStreaming()
            _phoneUi.value = _phoneUi.value.copy(
                isPcmStreaming = false,
                needsPlaybackCaptureConsent = true,
                pcmSourceLabel = "",
                pcmStreamError = if (playAudioOnTv) {
                    "Tap \"Enable Capture\" to stream non-DRM phone audio to TV, or use Mic Fallback for DRM apps."
                } else {
                    "Tap \"Enable Capture\" to send raw audio for TV analysis (sending phone FFT as fallback)."
                }
            )
            return
        }

        // Only mute local phone speaker when TV is actually playing the audio
        builtinPlayer.muteLocalOutput = playAudioOnTv && localPlaying && _phoneUi.value.mutePhoneWhenTunnelingLocal
        val initialRate = if (localPlaying) builtinPlayer.currentSampleRate else analysisEngine.activeCaptureSampleRate
        val initialCh = if (localPlaying) builtinPlayer.currentChannels else analysisEngine.activeCaptureChannels
        val channel = Channel<PcmChunk>(capacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        pcmOutChannel = channel

        _phoneUi.value = _phoneUi.value.copy(
            needsPlaybackCaptureConsent = false,
            pcmSourceLabel = sourceLabel,
            pcmStreamError = null
        )

        pcmSendJob = scope.launch {
            var connected = false
            var attempt = 0
            while (isActive && attempt < 3 && !connected) {
                connected = phoneAudioStreamSender.connect(
                    host = host,
                    port = port,
                    token = token,
                    sampleRate = initialRate,
                    channels = initialCh,
                    playAudio = playAudioOnTv
                )
                if (!connected) {
                    attempt++
                    delay(400L * attempt)
                }
            }
            if (!connected) {
                channel.close()
                if (pcmOutChannel === channel) pcmOutChannel = null
                builtinPlayer.muteLocalOutput = false
                // Fallback cleanly to phone FFT if tunnel cannot connect
                startPhoneSpectrumStreaming()
                _phoneUi.value = _phoneUi.value.copy(
                    isPcmStreaming = false,
                    pcmStreamError = "Could not connect audio tunnel to TV on port $port."
                )
                return@launch
            }

            if (_phoneUi.value.tvAnalysisMode == TvAnalysisMode.TV_PCM) {
                spectrumStreamJob?.cancel()
            }
            _phoneUi.value = _phoneUi.value.copy(isPcmStreaming = true, pcmStreamError = null)

            val enqueueChunk: (ShortArray, Int, Int, Int) -> Unit = { pcm, count, ch, rate ->
                if (count > 0) {
                    val copy = pcm.copyOf(count)
                    channel.trySend(PcmChunk(copy, count, ch.coerceIn(1, 2), rate.coerceIn(8_000, 96_000)))
                }
            }
            analysisEngine.onPcmCapturedWithFormat = { pcm, count, ch, rate ->
                if (!builtinPlayer.playbackState.value.isPlaying) {
                    enqueueChunk(pcm, count, ch, rate)
                }
            }
            builtinPlayer.onPcmCapturedWithFormat = { pcm, count, ch, rate ->
                enqueueChunk(pcm, count, ch, rate)
            }

            try {
                var consecutiveFailures = 0
                for (chunk in channel) {
                    if (!isActive) break
                    val needsReconnect = !phoneAudioStreamSender.isConnected ||
                        phoneAudioStreamSender.connectedSampleRate != chunk.sampleRate ||
                        phoneAudioStreamSender.connectedChannels != chunk.channels ||
                        phoneAudioStreamSender.connectedPlayAudio != playAudioOnTv
                    if (needsReconnect) {
                        var reconnected = false
                        var retry = 0
                        while (isActive && retry < 3 && !reconnected) {
                            reconnected = phoneAudioStreamSender.connect(
                                host = host,
                                port = port,
                                token = token,
                                sampleRate = chunk.sampleRate,
                                channels = chunk.channels,
                                playAudio = playAudioOnTv
                            )
                            if (!reconnected) {
                                retry++
                                delay(250L * retry)
                            }
                        }
                        if (!reconnected) {
                            _phoneUi.value = _phoneUi.value.copy(
                                isPcmStreaming = false,
                                pcmStreamError = "Audio tunnel disconnected — tap \"Phone → TV\" to retry."
                            )
                            break
                        }
                    }
                    if (!phoneAudioStreamSender.sendPcm(chunk.samples, chunk.count, chunk.channels)) {
                        consecutiveFailures++
                        if (consecutiveFailures >= 3) {
                            _phoneUi.value = _phoneUi.value.copy(
                                isPcmStreaming = false,
                                pcmStreamError = "Audio tunnel interrupted — tap \"Phone → TV\" to retry."
                            )
                            break
                        }
                        delay(180L)
                        val reconnected = phoneAudioStreamSender.connect(
                            host = host,
                            port = port,
                            token = token,
                            sampleRate = chunk.sampleRate,
                            channels = chunk.channels,
                            playAudio = playAudioOnTv
                        )
                        if (reconnected) {
                            phoneAudioStreamSender.sendPcm(chunk.samples, chunk.count, chunk.channels)
                        }
                    } else {
                        consecutiveFailures = 0
                    }
                }
            } finally {
                analysisEngine.onPcmCapturedWithFormat = null
                builtinPlayer.onPcmCapturedWithFormat = null
                builtinPlayer.muteLocalOutput = false
                channel.close()
                if (pcmOutChannel === channel) pcmOutChannel = null
                phoneAudioStreamSender.disconnect()
                _phoneUi.value = _phoneUi.value.copy(isPcmStreaming = false)
            }
        }
    }

    private fun stopPhonePcmStreaming() {
        analysisEngine.onPcmCapturedWithFormat = null
        analysisEngine.onPcmCaptured = null
        builtinPlayer.onPcmCapturedWithFormat = null
        builtinPlayer.muteLocalOutput = false
        pcmOutChannel?.close()
        pcmOutChannel = null
        pcmSendJob?.cancel()
        pcmSendJob = null
        phoneAudioStreamSender.disconnect()
        if (_phoneUi.value.isPcmStreaming || _phoneUi.value.needsPlaybackCaptureConsent) {
            _phoneUi.value = _phoneUi.value.copy(
                isPcmStreaming = false,
                needsPlaybackCaptureConsent = false,
                pcmSourceLabel = ""
            )
        }
    }

    fun setPhoneLatencyMs(ms: Int) {
        val clamped = ms.coerceIn(-500, 500)
        pairingStore.setRemoteLatencyMs(clamped)
        _phoneUi.value = _phoneUi.value.copy(latencyMs = clamped)
        scheduleConfigDiff(lastSyncedConfig.copy(remoteLatencyMs = clamped))
    }

    fun sendRemoteCommand(action: RemoteCommandAction, value: String? = null) {
        phoneClient?.sendMessage(RemoteMessage.Command(action, value))
    }

    fun enqueueLocalTrackForTv(uri: Uri) {
        scope.launch {
            val (title, artist, durationMs, sizeHint) = readUriMeta(uri)
            val hashResult = RemoteMediaCache.computeUriSha256(context, uri, sizeHint, 0L, pairingStore) ?: return@launch
            val (sha, totalSize) = hashResult
            val trackId = sha.take(32)
            val item = RemoteQueueItem(
                trackId = trackId,
                sha256 = sha,
                size = totalSize,
                title = title,
                artist = artist,
                durationMs = durationMs
            )
            synchronized(phoneQueueItems) {
                phoneQueueItems.removeAll { it.sha256 == sha }
                phoneQueueItems.add(item)
                phoneQueueUris[sha] = uri
                _phoneUi.value = _phoneUi.value.copy(queue = phoneQueueItems.toList())
            }
            if (_phoneUi.value.phase == ConnectionPhase.CONNECTED) {
                phoneClient?.sendMessage(RemoteMessage.Queue(phoneQueueItems.toList()))
                // Fetch lyrics proactively on phone and send to TV
                val lyricsRes = repository.fetchLyrics(title, artist, (durationMs / 1000L).toInt())
                sendLyricsToTv(trackId, lyricsRes.getOrNull())
            }
        }
    }

    fun playTvQueueItem(index: Int) {
        val item = _phoneUi.value.queue.getOrNull(index) ?: return
        sendRemoteCommand(RemoteCommandAction.PLAY_QUEUE_INDEX, index.toString())
        scope.launch {
            val lyricsRes = repository.fetchLyrics(item.title, item.artist, (item.durationMs / 1000L).toInt())
            sendLyricsToTv(item.trackId, lyricsRes.getOrNull())
        }
    }

    fun refreshPhoneVideoLibraryToTv() {
        if (_phoneUi.value.phase != ConnectionPhase.CONNECTED) return
        scope.launch {
            val items = mutableListOf<RemoteVideoItem>()
            phoneVideoMap.clear()
            for (video in currentConfig.value.userVideos) {
                val path = video.filePath ?: continue
                val file = File(path)
                if (!file.exists()) continue
                val sig = RemoteMediaCache.sha256OfString("${file.absolutePath}|${file.length()}|${file.lastModified()}").take(24)
                val sha = pairingStore.getCachedFileHash(sig) ?: RemoteMediaCache.sha256OfFile(file).also {
                    pairingStore.saveCachedFileHash(sig, it)
                }
                val remoteItem = RemoteVideoItem(
                    id = video.id,
                    title = video.title,
                    durationMs = video.durationMs,
                    sha256 = sha,
                    size = file.length()
                )
                phoneVideoMap[video.id] = video to remoteItem
                items.add(remoteItem)
            }
            phoneClient?.sendMessage(RemoteMessage.VideoLibrary(items))
        }
    }

    private fun startPhoneSpectrumStreaming() {
        spectrumStreamJob?.cancel()
        spectrumStreamJob = scope.launch {
            while (isActive && _phoneUi.value.phase == ConnectionPhase.CONNECTED) {
                val mode = _phoneUi.value.audioMode
                val analysisMode = _phoneUi.value.tvAnalysisMode
                val shouldStream = (mode == AudioMode.PHONE_PLAYS && (analysisMode == TvAnalysisMode.PHONE_FFT || !_phoneUi.value.isPcmStreaming)) ||
                    (mode == AudioMode.STREAM_PCM && analysisMode == TvAnalysisMode.PHONE_FFT) ||
                    (mode == AudioMode.TV_PLAYS &&
                        !_phoneUi.value.remoteIsPlaying &&
                        (currentPlayback.value.isPlaying || analysisEngine.analysisFrame.value.rms > 0.015f))
                if (shouldStream) {
                    val fps = currentConfig.value.targetFps.coerceIn(15, 45).coerceAtMost(_phoneUi.value.tvMaxFps)
                    val intervalMs = (1000L / fps).coerceAtLeast(22L)
                    val frame = analysisEngine.analysisFrame.value
                    val serverTs = SystemClock.elapsedRealtime() + _phoneUi.value.clockOffsetMs
                    phoneClient?.sendSpectrumFrame(frame, serverTs)
                    delay(intervalMs)
                } else {
                    delay(120L)
                }
            }
        }
    }

    /** Records an explicit TV-side lyrics visibility choice so future phone snapshots respect it. */
    fun setTvLyricsUserChoice(enabled: Boolean) {
        pairingStore.setTvLyricsEnabled(enabled)
    }

    /** Records an explicit TV-side render engine choice so future phone snapshots respect it. */
    fun setTvRenderEngineUserChoice(mode: com.example.model.RenderEngineMode) {
        pairingStore.setTvRenderEngineMode(mode)
    }

    val isTvHostActive: Boolean
        get() = activeRole == DeviceRole.TV_HOST

    /** Persists TV-only lyrics sync offset (defaults to -1500ms on TV). */
    fun saveTvLyricsOffset(offsetMs: Long) {
        pairingStore.setTvLyricsSyncOffsetMs(offsetMs)
    }

    /** Records an explicit TV-side cinema color choice so future phone snapshots respect it. */
    fun setTvCinemaColorUserChoice(mode: com.example.model.KineticLyricColorMode) {
        pairingStore.setTvCinemaColorMode(mode)
    }

    /** Records an explicit TV-side video brightness choice so future phone snapshots respect it. */
    fun setTvVideoBrightnessUserChoice(brightness: Float) {
        pairingStore.setTvVideoBrightness(brightness)
    }

    /** Imports local videos on TV into internal storage and appends them to the TV video playlist. */
    fun importTvLocalVideos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            val imported = uris.mapNotNull { uri ->
                com.example.ui.visualizer.VideoLibraryManager.importUserVideo(context, uri)
            }
            if (imported.isEmpty()) return@launch
            val updatedLocal = (_tvUi.value.tvLocalVideos + imported).distinctBy { it.id }
            val updatedPlaylist = (_tvUi.value.tvVideoPlaylistIds + imported.map { it.id }).distinct()
            pairingStore.setTvLocalVideos(updatedLocal)
            pairingStore.setTvVideoPlaylistIds(updatedPlaylist)
            _tvUi.value = _tvUi.value.copy(
                tvLocalVideos = updatedLocal,
                tvVideoPlaylistIds = updatedPlaylist
            )
            val firstImportedId = imported.first().id
            suppressOutgoingPatchCount.incrementAndGet()
            try {
                repository.updateVisualizerConfig { cfg ->
                    cfg.copy(
                        userVideos = (cfg.userVideos + imported).distinctBy { it.id },
                        selectedVideoId = firstImportedId,
                        styleIndex = com.example.model.VisualizerStyle.VIDEO_BACKGROUND.index
                    )
                }
            } finally {
                suppressOutgoingPatchCount.decrementAndGet()
            }
        }
    }

    /** Deletes an imported TV local video and removes it from the playlist. */
    fun removeTvLocalVideo(videoId: String) {
        scope.launch(Dispatchers.IO) {
            val target = _tvUi.value.tvLocalVideos.firstOrNull { it.id == videoId }
            if (target != null) {
                com.example.ui.visualizer.VideoLibraryManager.deleteUserVideo(target)
            }
            val remainingLocal = _tvUi.value.tvLocalVideos.filterNot { it.id == videoId }
            val remainingPlaylist = _tvUi.value.tvVideoPlaylistIds.filterNot { it == videoId }
            pairingStore.setTvLocalVideos(remainingLocal)
            pairingStore.setTvVideoPlaylistIds(remainingPlaylist)
            _tvUi.value = _tvUi.value.copy(
                tvLocalVideos = remainingLocal,
                tvVideoPlaylistIds = remainingPlaylist
            )
            val fallbackId = remainingPlaylist.firstOrNull()
                ?: remainingLocal.firstOrNull()?.id
                ?: BUNDLED_VISUALIZER_VIDEOS.first().id
            suppressOutgoingPatchCount.incrementAndGet()
            try {
                repository.updateVisualizerConfig { cfg ->
                    cfg.copy(
                        userVideos = cfg.userVideos.filterNot { it.id == videoId },
                        selectedVideoId = if (cfg.selectedVideoId == videoId) fallbackId else cfg.selectedVideoId
                    )
                }
            } finally {
                suppressOutgoingPatchCount.decrementAndGet()
            }
        }
    }

    /** Adds or removes any bundled/local video from the TV video playlist. */
    fun toggleTvVideoInPlaylist(videoId: String) {
        val current = _tvUi.value.tvVideoPlaylistIds
        val updated = if (videoId in current) {
            current.filterNot { it == videoId }
        } else {
            (current + videoId).distinct()
        }
        pairingStore.setTvVideoPlaylistIds(updated)
        _tvUi.value = _tvUi.value.copy(tvVideoPlaylistIds = updated)
    }

    /** Updates TV video playback mode (Loop One / Loop Playlist / Change Every 30s). */
    fun setTvVideoPlaybackMode(mode: com.example.model.TvVideoPlaybackMode) {
        pairingStore.setTvVideoPlaybackMode(mode)
        _tvUi.value = _tvUi.value.copy(tvVideoPlaybackMode = mode)
    }

    /** Advances to the next video in the TV playlist (falls back to all available local/bundled videos). */
    fun advanceTvVideoPlaylist() {
        val playlist = _tvUi.value.tvVideoPlaylistIds
        val candidates = if (playlist.isNotEmpty()) {
            playlist
        } else {
            BUNDLED_VISUALIZER_VIDEOS.map { it.id } + _tvUi.value.tvLocalVideos.map { it.id }
        }
        if (candidates.isEmpty()) return
        val curId = currentConfig.value.selectedVideoId
        val idx = candidates.indexOf(curId)
        val nextId = candidates[(idx + 1) % candidates.size]
        if (nextId == curId && candidates.size > 1) return
        scope.launch {
            suppressOutgoingPatchCount.incrementAndGet()
            try {
                repository.updateVisualizerConfig { cfg ->
                    cfg.copy(
                        selectedVideoId = nextId,
                        styleIndex = com.example.model.VisualizerStyle.VIDEO_BACKGROUND.index
                    )
                }
            } finally {
                suppressOutgoingPatchCount.decrementAndGet()
            }
        }
    }

    /** Records an explicit TV-side internal render resolution cap. */
    fun setTvRenderResolution(resolution: TvRenderResolution) {
        pairingStore.setTvRenderResolution(resolution)
        _tvUi.value = _tvUi.value.copy(tvRenderResolution = resolution)
    }

    private fun maybeSendPhoneTrackAndArt(meta: PlaybackMetadata, forceResend: Boolean = false) {
        val hasReal = meta.status != PlaybackStatus.IDLE &&
            meta.title.isNotBlank() &&
            meta.title != "No Track Playing"
        if (!hasReal) return
        val trackId = RemoteMediaCache.trackIdForMetadata(meta.title, meta.artist, meta.durationMs)
        val bmp = albumBitmap.value?.takeUnless { it.isRecycled }
        val artHash = if (bmp != null) computeArtworkHash(bmp) else 0
        if (!forceResend && trackId == lastSentTrackId && artHash == lastSentArtHash) return
        lastSentTrackId = trackId
        lastSentArtHash = artHash
        phoneClient?.sendMessage(
            RemoteMessage.Track(
                trackId = trackId,
                title = meta.title,
                artist = meta.artist,
                album = meta.album,
                durationMs = meta.durationMs,
                hasArt = bmp != null
            )
        )
        if (bmp != null) {
            phoneClient?.uploadArtwork(trackId, bmp) { uploaded ->
                if (!uploaded && lastSentTrackId == trackId && lastSentArtHash == artHash) {
                    lastSentArtHash = 0
                }
            }
        }
        lyricsState.value.lyrics?.let { sendLyricsToTv(trackId, it) }
    }

    private fun computeArtworkHash(bmp: Bitmap): Int {
        var h = 17
        h = 31 * h + bmp.width
        h = 31 * h + bmp.height
        h = 31 * h + bmp.generationId
        return h
    }

    private fun sendLyricsToTv(trackId: String, lyrics: SyncedLyrics?) {
        if (lyrics != null) {
            val encodedSize = RemoteProtocol.encodeLyricsOnly(lyrics).toByteArray(Charsets.UTF_8).size
            if (encodedSize > RemoteConstants.MAX_LYRICS_BYTES) {
                phoneClient?.sendMessage(RemoteMessage.Lyrics(trackId, null))
                return
            }
        }
        phoneClient?.sendMessage(RemoteMessage.Lyrics(trackId, lyrics))
    }

    private fun sendPositionToTv(trackId: String, positionMs: Long, isPlaying: Boolean) {
        phoneClient?.sendMessage(
            RemoteMessage.Position(
                trackId = trackId,
                positionMs = positionMs,
                isPlaying = isPlaying,
                sentAt = SystemClock.elapsedRealtime() + _phoneUi.value.clockOffsetMs
            )
        )
    }

    private fun currentPhoneTrackId(): String {
        val meta = currentPlayback.value
        return RemoteMediaCache.trackIdForMetadata(meta.title, meta.artist, meta.durationMs)
    }

    private val phoneClientListener = object : PhoneRemoteClientListener {
        override fun onPhaseChanged(phase: ConnectionPhase, tvName: String?) {
            _phoneUi.value = _phoneUi.value.copy(
                phase = phase,
                connectedTvName = tvName ?: _phoneUi.value.connectedTvName,
                rememberedTv = pairingStore.getRememberedTv()
            )
            when (phase) {
                ConnectionPhase.CONNECTED -> {
                    _phoneUi.value = _phoneUi.value.copy(pendingTvPrompt = null)
                    RemoteForegroundService.start(context, tvName ?: "TV")
                    syncDiscoveryScanning()
                }
                ConnectionPhase.DISCONNECTED, ConnectionPhase.PAIRING_REQUIRED -> {
                    spectrumStreamJob?.cancel()
                    stopPhonePcmStreaming()
                    phoneSessionInitialized = false
                    RemoteForegroundService.stop(context)
                    syncDiscoveryScanning()
                }
                else -> Unit
            }
        }

        override fun onHelloAck(ack: RemoteMessage.HelloAck, host: String, port: Int) {
            val currentFp = TvWifiFingerprint.current(context)
            if (!currentFp.isNullOrBlank()) {
                pairingStore.updateRememberedWifiFingerprint(currentFp)
            }
            val profile = TvPerformanceProfile.fromStoredName(ack.tvProfile)
            _phoneUi.value = _phoneUi.value.copy(
                rememberedTv = pairingStore.getRememberedTv(),
                pendingTvPrompt = null,
                tvMaxFps = ack.maxFps,
                tvFreeStorageMb = ack.freeStorageMb,
                queueCachedHashes = ack.cachedMediaHashes.toSet(),
                tvProfile = profile,
                tvDiagnosticsSummary = ack.tvDiagnosticsSummary,
                pcmStreamPort = ack.pcmStreamPort,
                lastError = null,
                lastErrorCode = null
            )
            // Subsequent HelloAck frames from TV announce updated diagnostics/profile without wiping state,
            // but ALWAYS ensure active spectrum/PCM streaming loops are running after any reconnect.
            if (phoneSessionInitialized && ack.token == null) {
                val needPcm = _phoneUi.value.audioMode == AudioMode.STREAM_PCM ||
                    (_phoneUi.value.audioMode == AudioMode.PHONE_PLAYS && _phoneUi.value.tvAnalysisMode == TvAnalysisMode.TV_PCM)
                if (needPcm && pcmSendJob?.isActive != true) {
                    phoneClient?.sendMessage(RemoteMessage.Command(RemoteCommandAction.AUDIO_MODE, _phoneUi.value.audioMode.name))
                    phoneClient?.sendMessage(RemoteMessage.Command(RemoteCommandAction.SET_TV_ANALYSIS_MODE, _phoneUi.value.tvAnalysisMode.name))
                    startPhonePcmStreaming(playAudioOnTv = _phoneUi.value.audioMode == AudioMode.STREAM_PCM)
                } else if (!needPcm && spectrumStreamJob?.isActive != true) {
                    phoneClient?.sendMessage(RemoteMessage.Command(RemoteCommandAction.AUDIO_MODE, _phoneUi.value.audioMode.name))
                    startPhoneSpectrumStreaming()
                }
                return
            }
            phoneSessionInitialized = true
            lastSentTrackId = null
            lastSentArtHash = 0
            lastSentLyricsKey = null
            val snapshotCfg = currentConfig.value.toSyncedConfig(
                lyricSyncOffsetMs = lyricsState.value.syncOffsetMs,
                remoteLatencyMs = _phoneUi.value.latencyMs,
                tvPerformanceProfile = profile.name
            )
            lastSyncedConfig = snapshotCfg
            val rev = syncState.nextLocalRev(SyncedConfigCodec.toMap(snapshotCfg).keys)
            phoneClient?.sendMessage(
                RemoteMessage.StateSnapshot(
                    rev = rev,
                    origin = localOriginId,
                    config = snapshotCfg,
                    audioMode = _phoneUi.value.audioMode,
                    isPlaying = currentPlayback.value.isPlaying,
                    positionMs = currentPlayback.value.positionMs
                )
            )
            refreshPhoneVideoLibraryToTv()
            if (phoneQueueItems.isNotEmpty()) {
                phoneClient?.sendMessage(RemoteMessage.Queue(phoneQueueItems.toList()))
            }
            phoneClient?.sendMessage(RemoteMessage.Command(RemoteCommandAction.SET_TV_ANALYSIS_MODE, _phoneUi.value.tvAnalysisMode.name))
            syncPhoneStreamingForCurrentModes()
            if (_phoneUi.value.audioMode == AudioMode.STREAM_PCM ||
                _phoneUi.value.audioMode == AudioMode.PHONE_PLAYS ||
                currentPlayback.value.isPlaying
            ) {
                maybeSendPhoneTrackAndArt(currentPlayback.value)
            }
        }

        override fun onConfigPatchReceived(msg: RemoteMessage.ConfigPatch) {
            val accepted = syncState.acceptRemotePatch(
                origin = msg.origin,
                remoteRev = msg.rev,
                patch = msg.fields,
                originIsPhone = msg.originIsPhone
            )
            if (accepted.isEmpty()) return
            // Never let TV render engine changes overwrite the phone's own render engine
            val phoneAccepted = accepted.filterKeys { it != "renderEngineMode" }
            if (phoneAccepted.isEmpty()) return
            val updated = SyncedConfigCodec.applyPatch(lastSyncedConfig, phoneAccepted)
                .copy(renderEngineMode = currentConfig.value.renderEngineMode.name)
            lastSyncedConfig = updated
            if (accepted.containsKey("tvPerformanceProfile")) {
                val prof = TvPerformanceProfile.fromStoredName(updated.tvPerformanceProfile)
                _phoneUi.value = _phoneUi.value.copy(tvProfile = prof, tvMaxFps = prof.maxFps)
            }
            if (accepted.containsKey("lyricSyncOffsetMs")) {
                onRemoteSyncOffsetApplied(updated.lyricSyncOffsetMs)
            }
            if (accepted.containsKey("remoteLatencyMs")) {
                pairingStore.setRemoteLatencyMs(updated.remoteLatencyMs)
                _phoneUi.value = _phoneUi.value.copy(latencyMs = updated.remoteLatencyMs)
            }
            scope.launch {
                suppressOutgoingPatchCount.incrementAndGet()
                try {
                    repository.updateVisualizerConfig { it.applySyncedConfig(updated).copy(renderEngineMode = it.renderEngineMode) }
                } finally {
                    suppressOutgoingPatchCount.decrementAndGet()
                }
            }
        }

        override fun onTrackReceived(msg: RemoteMessage.Track) {
            _phoneUi.value = _phoneUi.value.copy(
                remoteTrack = RemoteTrackPayload(
                    trackId = msg.trackId,
                    title = msg.title,
                    artist = msg.artist,
                    album = msg.album,
                    durationMs = msg.durationMs,
                    hasArt = msg.hasArt
                )
            )
        }

        override fun onPositionReceived(msg: RemoteMessage.Position) {
            _phoneUi.value = _phoneUi.value.copy(
                remotePositionMs = msg.positionMs,
                remoteIsPlaying = msg.isPlaying
            )
        }

        override fun onCommandReceived(msg: RemoteMessage.Command) {
            when (msg.action) {
                RemoteCommandAction.TOGGLE -> {
                    if (currentPlayback.value.packageName == context.packageName) {
                        builtinPlayer.togglePlayPause()
                    } else {
                        MediaSessionBridge.togglePlayPause()
                    }
                }
                RemoteCommandAction.NEXT -> MediaSessionBridge.skipNext()
                RemoteCommandAction.PREV -> MediaSessionBridge.skipPrev()
                RemoteCommandAction.SEEK -> msg.value?.toLongOrNull()?.let(MediaSessionBridge::seekTo)
                RemoteCommandAction.AUDIO_MODE -> {
                    val mode = AudioMode.entries.firstOrNull { it.name == msg.value } ?: AudioMode.TV_PLAYS
                    applyPhoneAudioModeInternal(mode, sendToTv = false)
                }
                RemoteCommandAction.SET_TV_ANALYSIS_MODE -> {
                    val mode = TvAnalysisMode.fromStoredName(msg.value)
                    applyPhoneAnalysisModeInternal(mode, sendToTv = false)
                }
                else -> Unit
            }
        }

        override fun onMediaStatusReceived(msg: RemoteMessage.MediaStatus) {
            when (msg.state) {
                MediaCacheState.READY -> {
                    _phoneUi.value = _phoneUi.value.copy(
                        queueCachedHashes = _phoneUi.value.queueCachedHashes + msg.sha256
                    )
                }
                MediaCacheState.MISSING, MediaCacheState.PARTIAL -> {
                    // Check if it's a queued audio file
                    val uri = phoneQueueUris[msg.sha256]
                    val qItem = phoneQueueItems.firstOrNull { it.sha256 == msg.sha256 }
                    if (uri != null && qItem != null) {
                        phoneClient?.uploadAudioUri(msg.sha256, uri, qItem.size, qItem.title)
                        return
                    }
                    // Otherwise check video library
                    val videoEntry = phoneVideoMap.values.firstOrNull { it.second.sha256.equals(msg.sha256, ignoreCase = true) }
                    if (videoEntry != null) {
                        val path = videoEntry.first.filePath ?: return
                        phoneClient?.uploadVideoFile(msg.sha256, File(path))
                    }
                }
            }
        }

        override fun onVideoRequestReceived(msg: RemoteMessage.VideoRequest) {
            val entry = phoneVideoMap[msg.id] ?: return
            val path = entry.first.filePath ?: return
            val file = File(path)
            if (file.exists()) {
                phoneClient?.uploadVideoFile(entry.second.sha256, file)
            }
        }

        override fun onTransferProgress(sha256: String, bytes: Long, total: Long) {
            val label = phoneQueueItems.firstOrNull { it.sha256 == sha256 }?.title
                ?: phoneVideoMap.values.firstOrNull { it.second.sha256 == sha256 }?.first?.title
                ?: "Media"
            _phoneUi.value = _phoneUi.value.copy(
                transferProgress = if (bytes >= total && total > 0L) null
                else TransferProgressState(sha256, label, bytes, total)
            )
        }

        override fun onClockSynced(rttMs: Long, offsetMs: Long) {
            _phoneUi.value = _phoneUi.value.copy(roundTripMs = rttMs, clockOffsetMs = offsetMs)
        }

        override fun onError(code: RemoteErrorCode, message: String) {
            _phoneUi.value = _phoneUi.value.copy(lastError = message, lastErrorCode = code)
        }
    }

    // =========================================================================
    // COALESCED CONFIG SYNC (AT MOST 1 PATCH EVERY 50 MS, LAST VALUE WINS)
    // =========================================================================
    private fun scheduleConfigDiff(next: SyncedConfig) {
        val diff = if (activeRole == DeviceRole.TV_HOST) {
            SyncedConfigCodec.diff(lastSyncedConfig, next).filterKeys { it != "renderEngineMode" }
        } else {
            SyncedConfigCodec.diff(lastSyncedConfig, next)
        }
        if (diff.isEmpty()) return
        lastSyncedConfig = if (activeRole == DeviceRole.TV_HOST) {
            next.copy(renderEngineMode = lastSyncedConfig.renderEngineMode)
        } else {
            next
        }

        val connected = if (activeRole == DeviceRole.TV_HOST) {
            _tvUi.value.isPhoneConnected
        } else {
            _phoneUi.value.phase == ConnectionPhase.CONNECTED
        }
        if (!connected) return

        synchronized(pendingOutgoingPatch) {
            pendingOutgoingPatch.putAll(diff)
        }
        if (patchCoalesceJob?.isActive == true) return
        patchCoalesceJob = scope.launch {
            delay(RemoteConstants.CONFIG_PATCH_COALESCE_MS)
            val toSend = synchronized(pendingOutgoingPatch) {
                if (pendingOutgoingPatch.isEmpty()) return@synchronized emptyMap<String, Any?>()
                val copy = LinkedHashMap(pendingOutgoingPatch)
                pendingOutgoingPatch.clear()
                copy
            }
            if (toSend.isEmpty()) return@launch
            val rev = syncState.nextLocalRev(toSend.keys)
            val patchMsg = RemoteMessage.ConfigPatch(
                rev = rev,
                origin = localOriginId,
                fields = toSend,
                originIsPhone = (activeRole == DeviceRole.PHONE)
            )
            if (activeRole == DeviceRole.TV_HOST) {
                tvServer?.sendMessage(patchMsg)
            } else {
                phoneClient?.sendMessage(patchMsg)
            }
        }
    }

    private fun currentExtrapolatedRemotePositionMs(): Long {
        if (!remotePosIsPlaying) return remotePosBaseMs
        val delta = (SystemClock.elapsedRealtime() - remotePosAnchorElapsedMs).coerceAtLeast(0L)
        return remotePosBaseMs + delta
    }

    private fun findActiveLyricLine(lyrics: SyncedLyrics?, adjustedPosMs: Long): Int {
        val lines = lyrics?.lines ?: return -1
        var activeIdx = -1
        for (i in lines.indices) {
            if (lines[i].timeMs <= adjustedPosMs) activeIdx = i else break
        }
        if (activeIdx >= 0) {
            val endMs = lines[activeIdx].endTimeMs
            if (endMs != null && adjustedPosMs >= endMs) activeIdx = -1
        }
        return activeIdx
    }

    private fun readVolumePercent(): Int {
        val mgr = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 50
        if (runCatching { mgr.isStreamMute(AudioManager.STREAM_MUSIC) }.getOrDefault(false)) return 0
        val max = mgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = mgr.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        return ((cur.toFloat() / max.toFloat()) * 100f).roundToInt()
    }

    private data class UriMeta(val title: String, val artist: String, val durationMs: Long, val size: Long)

    private fun readUriMeta(uri: Uri): UriMeta {
        var title = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Local Song"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) c.getString(nameIdx)?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }?.let { title = it }
                    if (sizeIdx >= 0) size = c.getLong(sizeIdx).coerceAtLeast(0L)
                }
            }
        }
        val mmr = android.media.MediaMetadataRetriever()
        var artist = "Unknown Artist"
        var dur = 0L
        runCatching {
            mmr.setDataSource(context, uri)
            mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
            mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
            dur = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        }
        runCatching { mmr.release() }
        return UriMeta(title, artist, dur, size)
    }

    private fun registerNetworkChangeListener() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (activeRole == DeviceRole.TV_HOST) {
                    val ip = RemoteDiscovery.getLocalIpv4Address()
                    val prevIp = _tvUi.value.ipAddress
                    _tvUi.value = _tvUi.value.copy(ipAddress = ip)
                    if (ip != prevIp && tvServer?.isRunning == true) {
                        discovery.startAdvertising(localOriginId, pairingStore.getTvDisplayName(), tvServer?.boundPort ?: _tvUi.value.port)
                    }
                } else {
                    val newFp = TvWifiFingerprint.current(context)
                    if (newFp != lastObservedWifiFp) {
                        lastObservedWifiFp = newFp
                        dismissedPromptTvKey = null
                        userDisconnectedInSession = false
                        lastAutoConnectAttemptMs = 0L
                    }
                    syncDiscoveryScanning()
                    evaluateAutoDetectPrompt(discovery.discoveredTvs.value)
                }
            }
            override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) {
                if (activeRole == DeviceRole.TV_HOST) {
                    val ip = RemoteDiscovery.getLocalIpv4Address()
                    if (ip != _tvUi.value.ipAddress && tvServer?.isRunning == true) {
                        _tvUi.value = _tvUi.value.copy(ipAddress = ip)
                        discovery.startAdvertising(localOriginId, pairingStore.getTvDisplayName(), tvServer?.boundPort ?: _tvUi.value.port)
                    }
                } else {
                    val newFp = TvWifiFingerprint.current(context)
                    if (newFp != lastObservedWifiFp) {
                        lastObservedWifiFp = newFp
                        dismissedPromptTvKey = null
                        userDisconnectedInSession = false
                        lastAutoConnectAttemptMs = 0L
                    }
                    syncDiscoveryScanning()
                    evaluateAutoDetectPrompt(discovery.discoveredTvs.value)
                }
            }
            override fun onLost(network: Network) {
                if (activeRole == DeviceRole.PHONE) {
                    lastObservedWifiFp = null
                    dismissedPromptTvKey = null
                    lastAutoConnectAttemptMs = 0L
                    syncDiscoveryScanning()
                    _phoneUi.value = _phoneUi.value.copy(pendingTvPrompt = null)
                    if (_phoneUi.value.phase == ConnectionPhase.CONNECTED) {
                        _phoneUi.value = _phoneUi.value.copy(
                            lastError = "Wi-Fi network changed — reconnecting",
                            lastErrorCode = RemoteErrorCode.NETWORK_CHANGED
                        )
                    }
                }
            }
        }
        networkCallback = cb
        runCatching { cm.registerDefaultNetworkCallback(cb) }
    }
}
