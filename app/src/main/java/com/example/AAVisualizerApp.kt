package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import com.example.audio.AudioAnalysisEngine
import com.example.audio.AudioOutputMonitor
import com.example.audio.BuiltinAudioPlayer
import com.example.data.local.AppDatabase
import com.example.data.local.UserPreferencesRepository
import com.example.data.repository.AudioRepository
import com.example.model.AudioInputSource
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.PlaybackStatus
import com.example.model.PowerSavingConfig
import com.example.model.PowerSavingRuntimeState
import com.example.model.PowerSavingThermalEvaluator
import com.example.model.VisualizerConfig
import com.example.power.DeviceThermalMonitor
import com.example.remote.DeviceRole
import com.example.remote.RemoteControlCoordinator
import com.example.service.MediaSessionBridge
import com.example.ui.visualizer.extractAlbumArtPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AppContainer(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database = AppDatabase.getInstance(context)
    val prefs = UserPreferencesRepository(context)
    val repository = AudioRepository(database, prefs)

    val analysisEngine = AudioAnalysisEngine(context)
    val builtinPlayer = BuiltinAudioPlayer(context) { pcm, len, channels ->
        analysisEngine.submitInternalPcm(pcm, len, channels)
    }
    val outputMonitor = AudioOutputMonitor(context)

    private val _activeDeviceRole = MutableStateFlow(DeviceRole.PHONE)
    val activeDeviceRole: StateFlow<DeviceRole> = _activeDeviceRole.asStateFlow()

    private val _remoteTrackOverride = MutableStateFlow<PlaybackMetadata?>(null)
    private val _remoteArtworkOverride = MutableStateFlow<Bitmap?>(null)

    @Volatile
    var targetFps: Int = 60
        private set

    val visualizerConfig: StateFlow<VisualizerConfig> = repository.visualizerConfig
        .stateIn(scope, SharingStarted.Eagerly, VisualizerConfig())

    val powerSavingConfig: StateFlow<PowerSavingConfig> = prefs.powerSavingConfig
        .stateIn(scope, SharingStarted.Eagerly, PowerSavingConfig())

    val thermalMonitor = DeviceThermalMonitor(context)

    private val _powerSavingRuntimeState = MutableStateFlow(PowerSavingRuntimeState())
    val powerSavingRuntimeState: StateFlow<PowerSavingRuntimeState> = _powerSavingRuntimeState.asStateFlow()

    @Volatile
    private var manualDisableGraceUntilMs: Long = 0L

    @Volatile
    private var autoTriggerInFlight: Boolean = false

    val currentPlayback: StateFlow<PlaybackMetadata> = combine(
        builtinPlayer.playbackState,
        MediaSessionBridge.externalPlayback,
        analysisEngine.activeSource,
        _remoteTrackOverride,
        _activeDeviceRole
    ) { internal, external, src, remoteOverride, role ->
        when {
            role == DeviceRole.TV_HOST && internal.isPlaying -> internal
            role == DeviceRole.TV_HOST && remoteOverride != null -> remoteOverride
            role == DeviceRole.TV_HOST && internal.status != PlaybackStatus.IDLE -> internal
            role == DeviceRole.TV_HOST -> PlaybackMetadata()
            src == AudioInputSource.LOCAL_FILE && internal.status != PlaybackStatus.IDLE -> internal
            external != null -> external
            internal.status != PlaybackStatus.IDLE -> internal
            else -> PlaybackMetadata()
        }
    }.stateIn(scope, SharingStarted.Eagerly, PlaybackMetadata())

    private val _lyricsState = MutableStateFlow(LyricsUiState())
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState

    private val _defaultArtwork = MutableStateFlow<Bitmap?>(null)
    private var cachedArtBytes: ByteArray? = null
    private var cachedArtHash: Int = 0
    private var cachedArtSize: Int = -1
    private var cachedArtBitmap: Bitmap? = null

    val albumBitmap: StateFlow<Bitmap?> = combine(
        currentPlayback,
        _remoteArtworkOverride,
        _activeDeviceRole,
        _defaultArtwork
    ) { meta, remoteBmp, role, defaultBmp ->
        if (role == DeviceRole.TV_HOST && remoteBmp != null) {
            remoteBmp
        } else {
            val bytes = meta.artworkBytes
            val decoded = if (bytes != null && bytes.isNotEmpty()) {
                val sameRef = cachedArtBytes === bytes
                val size = bytes.size
                val sig = if (sameRef) cachedArtHash else computeArtSignature(bytes)
                if (cachedArtBitmap != null && !cachedArtBitmap!!.isRecycled &&
                    (sameRef || (size == cachedArtSize && sig == cachedArtHash))
                ) {
                    cachedArtBitmap
                } else {
                    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()?.also { bmp ->
                        cachedArtBytes = bytes
                        cachedArtSize = size
                        cachedArtHash = sig
                        cachedArtBitmap = bmp
                    }
                }
            } else {
                null
            }
            decoded ?: defaultBmp
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private fun computeArtSignature(bytes: ByteArray): Int {
        var h = bytes.size
        val step = (bytes.size / 64).coerceAtLeast(1)
        var i = 0
        while (i < bytes.size) {
            h = h * 31 + bytes[i]
            i += step
        }
        return h
    }

    val albumAccentColors: StateFlow<Pair<Color?, Color?>> = albumBitmap.map { bmp ->
        extractAlbumArtPalette(bmp)
    }.stateIn(scope, SharingStarted.Eagerly, null to null)

    val remoteCoordinator: RemoteControlCoordinator = RemoteControlCoordinator(
        context = context,
        repository = repository,
        analysisEngine = analysisEngine,
        builtinPlayer = builtinPlayer,
        currentConfig = visualizerConfig,
        currentPlayback = currentPlayback,
        lyricsState = lyricsState,
        albumBitmap = albumBitmap,
        onRemoteLyricsApplied = { incoming -> _lyricsState.value = incoming },
        onRemoteTrackApplied = { incoming -> _remoteTrackOverride.value = incoming },
        onRemoteArtworkApplied = { incoming -> _remoteArtworkOverride.value = incoming },
        onRemoteSyncOffsetApplied = { offsetMs ->
            _lyricsState.value = _lyricsState.value.copy(syncOffsetMs = offsetMs.coerceIn(-15_000L, 15_000L))
            updateActiveLyricLine(currentPlayback.value.positionMs)
        }
    )

    private var lastFetchedTrackKey: String? = null

    init {
        outputMonitor.start()
        MediaSessionBridge.refreshAccessStatus(context)

        scope.launch(Dispatchers.IO) {
            _defaultArtwork.value = decodeDefaultArtwork()
        }

        scope.launch {
            val savedSrc = repository.audioInputSource.first()
            if (_activeDeviceRole.value == DeviceRole.PHONE) {
                val extId = MediaSessionBridge.externalSessionId.value
                analysisEngine.switchSource(savedSrc, externalSessionId = extId)
            }
        }

        // Keep live playback position ticking for external MediaControllers while playing
        scope.launch {
            while (isActive) {
                val psCfg = powerSavingConfig.value
                val pollMs = if (_activeDeviceRole.value == DeviceRole.PHONE) {
                    psCfg.effectiveBackgroundPollIntervalMs
                } else 250L
                delay(pollMs)
                if (_activeDeviceRole.value == DeviceRole.PHONE &&
                    MediaSessionBridge.externalPlayback.value?.isPlaying == true
                ) {
                    MediaSessionBridge.refreshLivePosition()
                }
            }
        }

        // Phone-only thermal & battery monitor -> auto-enable Power Saving Mode + notify on heat,
        // and prompt user with a popup (never auto-disable) once cooled down.
        scope.launch {
            combine(
                thermalMonitor.snapshot,
                powerSavingConfig,
                _activeDeviceRole
            ) { thermal, psCfg, role ->
                Triple(thermal, psCfg, role)
            }.collect { (thermal, psCfg, role) ->
                _powerSavingRuntimeState.value = _powerSavingRuntimeState.value.copy(thermal = thermal)
                if (role != DeviceRole.PHONE) return@collect

                val nowMs = System.currentTimeMillis()
                val runtime = _powerSavingRuntimeState.value
                val heatReason = PowerSavingThermalEvaluator.heatTriggerReason(psCfg, thermal)
                val batteryReason = PowerSavingThermalEvaluator.lowBatteryTriggerReason(psCfg, thermal)

                if (!psCfg.enabled) {
                    if (runtime.autoActivatedByHeat || runtime.coolDownPromptVisible) {
                        _powerSavingRuntimeState.value = runtime.copy(
                            autoActivatedByHeat = false,
                            autoActivatedReason = null,
                            coolDownPromptVisible = false
                        )
                    }
                    val triggerReason = heatReason ?: batteryReason
                    if (triggerReason != null && nowMs >= manualDisableGraceUntilMs && !autoTriggerInFlight) {
                        autoTriggerInFlight = true
                        val triggeredByHeat = heatReason != null
                        _powerSavingRuntimeState.value = _powerSavingRuntimeState.value.copy(
                            autoActivatedByHeat = triggeredByHeat,
                            autoActivatedReason = triggerReason,
                            coolDownPromptVisible = false
                        )
                        scope.launch {
                            try {
                                prefs.updatePowerSavingConfig { it.copy(enabled = true) }
                                if (psCfg.notifyOnOverheat) {
                                    val title = if (triggeredByHeat) {
                                        "Power Saving Enabled (Heat Alert)"
                                    } else {
                                        "Power Saving Enabled (Low Battery)"
                                    }
                                    val body = "$triggerReason. Power Saving Mode was turned on automatically. Tap to adjust options."
                                    thermalMonitor.postPowerSavingNotification(title, body)
                                }
                            } finally {
                                autoTriggerInFlight = false
                            }
                        }
                    }
                } else if (runtime.autoActivatedByHeat &&
                    !runtime.coolDownPromptVisible &&
                    PowerSavingThermalEvaluator.isCooledDown(psCfg, thermal)
                ) {
                    _powerSavingRuntimeState.value = runtime.copy(coolDownPromptVisible = true)
                }
            }
        }

        scope.launch {
            visualizerConfig.collect { cfg ->
                analysisEngine.sensitivity = cfg.sensitivity
                analysisEngine.drumSensitivity = cfg.drumSensitivity
                analysisEngine.autoSensitivityEnabled = cfg.autoSensitivityEnabled
                analysisEngine.frequencyTilt = cfg.frequencyTilt
                targetFps = cfg.targetFps
            }
        }

        // Push updated user video library to connected TV whenever videos are added/deleted on phone
        scope.launch {
            visualizerConfig
                .map { it.userVideos }
                .distinctUntilChanged()
                .collect {
                    if (_activeDeviceRole.value == DeviceRole.PHONE) {
                        remoteCoordinator.refreshPhoneVideoLibraryToTv()
                    }
                }
        }

        // Auto-fetch lyrics when track changes & update active line index smoothly (phone only)
        scope.launch {
            currentPlayback.collect { meta ->
                val hasRealTrack = meta.status != PlaybackStatus.IDLE &&
                    meta.title.isNotBlank() &&
                    meta.title != "No Track Playing" &&
                    meta.title != "No Track Metadata"
                if (hasRealTrack) {
                    if (_activeDeviceRole.value == DeviceRole.PHONE) {
                        val key = "${meta.artist}|${meta.title}"
                        val autoLyrics = repository.autoLyricsEnabled.first()
                        if (autoLyrics && key != lastFetchedTrackKey) {
                            lastFetchedTrackKey = key
                            loadLyricsFor(meta.title, meta.artist, (meta.durationMs / 1000L).toInt())
                        }
                    }
                    updateActiveLyricLine(meta.positionMs)
                }
            }
        }
    }

    private fun decodeDefaultArtwork(): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, R.drawable.ic_mxm_logo, bounds)
        var sampleSize = 1
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxDim / sampleSize > 1024) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeResource(context.resources, R.drawable.ic_mxm_logo, opts)
    }.getOrNull()

    fun activateRole(role: DeviceRole) {
        _activeDeviceRole.value = role
        if (role == DeviceRole.PHONE) {
            thermalMonitor.start()
        } else {
            thermalMonitor.stop()
        }
        remoteCoordinator.resolveAndStartRole(role)
    }

    fun updatePowerSavingConfig(transform: (PowerSavingConfig) -> PowerSavingConfig) {
        scope.launch {
            var before = false
            var after = false
            prefs.updatePowerSavingConfig { current ->
                before = current.enabled
                val next = transform(current)
                after = next.enabled
                next
            }
            if (before && !after) {
                // User manually turned off Power Saving Mode — give 90s grace window if still hot
                manualDisableGraceUntilMs = System.currentTimeMillis() + 90_000L
                _powerSavingRuntimeState.value = _powerSavingRuntimeState.value.copy(
                    autoActivatedByHeat = false,
                    autoActivatedReason = null,
                    coolDownPromptVisible = false
                )
            }
        }
    }

    fun acceptCoolDownTurnOffPowerSaving() {
        _powerSavingRuntimeState.value = _powerSavingRuntimeState.value.copy(
            autoActivatedByHeat = false,
            autoActivatedReason = null,
            coolDownPromptVisible = false
        )
        scope.launch {
            prefs.updatePowerSavingConfig { it.copy(enabled = false) }
        }
    }

    fun keepPowerSavingOnAfterCoolDown() {
        _powerSavingRuntimeState.value = _powerSavingRuntimeState.value.copy(
            autoActivatedByHeat = false,
            autoActivatedReason = null,
            coolDownPromptVisible = false
        )
    }

    fun onExternalAudioSessionOpened(sessionId: Int, @Suppress("UNUSED_PARAMETER") pkg: String?) {
        if (_activeDeviceRole.value == DeviceRole.PHONE &&
            analysisEngine.activeSource.value == AudioInputSource.EXTERNAL_SESSION
        ) {
            analysisEngine.switchSource(AudioInputSource.EXTERNAL_SESSION, externalSessionId = sessionId)
        }
    }

    fun loadLyricsFor(title: String, artist: String, durationSec: Int) {
        if (_activeDeviceRole.value == DeviceRole.TV_HOST) return
        scope.launch {
            _lyricsState.value = _lyricsState.value.copy(isLoading = true, errorMessage = null)
            val result = repository.fetchLyrics(title, artist, durationSec)
            result.onSuccess { synced ->
                _lyricsState.value = _lyricsState.value.copy(
                    isLoading = false,
                    lyrics = synced,
                    errorMessage = null
                )
                updateActiveLyricLine(currentPlayback.value.positionMs)
            }.onFailure { err ->
                _lyricsState.value = _lyricsState.value.copy(
                    isLoading = false,
                    lyrics = null,
                    activeLineIndex = -1,
                    errorMessage = err.message ?: "Lyrics unavailable"
                )
            }
        }
    }

    fun adjustLyricsOffset(deltaMs: Long) {
        val nextOffset = (_lyricsState.value.syncOffsetMs + deltaMs).coerceIn(-15_000L, 15_000L)
        _lyricsState.value = _lyricsState.value.copy(syncOffsetMs = nextOffset)
        if (remoteCoordinator.isTvHostActive) {
            remoteCoordinator.saveTvLyricsOffset(nextOffset)
        }
        updateActiveLyricLine(currentPlayback.value.positionMs)
    }

    private fun updateActiveLyricLine(positionMs: Long) {
        val state = _lyricsState.value
        val lines = state.lyrics?.lines ?: return
        if (lines.isEmpty()) return
        val adjusted = positionMs + state.syncOffsetMs
        var activeIdx = -1
        for (i in lines.indices) {
            if (lines[i].timeMs <= adjusted) activeIdx = i else break
        }
        if (activeIdx >= 0) {
            val endMs = lines[activeIdx].endTimeMs
            if (endMs != null && adjusted >= endMs) {
                activeIdx = -1
            }
        }
        if (activeIdx != state.activeLineIndex) {
            _lyricsState.value = state.copy(activeLineIndex = activeIdx)
        }
    }
}

class AAVisualizerApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
