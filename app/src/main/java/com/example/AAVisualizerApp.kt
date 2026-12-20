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
import com.example.model.VisualizerConfig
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

    val currentPlayback: StateFlow<PlaybackMetadata> = combine(
        builtinPlayer.playbackState,
        MediaSessionBridge.externalPlayback,
        analysisEngine.activeSource,
        _remoteTrackOverride,
        _activeDeviceRole
    ) { internal, external, src, remoteOverride, role ->
        when {
            role == DeviceRole.TV_HOST && internal.status != PlaybackStatus.IDLE -> internal
            role == DeviceRole.TV_HOST && remoteOverride != null -> remoteOverride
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

    val albumBitmap: StateFlow<Bitmap?> = combine(
        currentPlayback,
        _remoteArtworkOverride,
        _activeDeviceRole,
        _defaultArtwork
    ) { meta, remoteBmp, role, defaultBmp ->
        if (role == DeviceRole.TV_HOST && remoteBmp != null) {
            remoteBmp
        } else {
            val decoded = meta.artworkBytes?.let { bytes ->
                runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
            }
            decoded ?: defaultBmp
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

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
                delay(250)
                if (_activeDeviceRole.value == DeviceRole.PHONE &&
                    MediaSessionBridge.externalPlayback.value?.isPlaying == true
                ) {
                    MediaSessionBridge.refreshLivePosition()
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
        BitmapFactory.decodeResource(context.resources, R.drawable.ic_launcher_art, bounds)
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
        BitmapFactory.decodeResource(context.resources, R.drawable.ic_launcher_art, opts)
    }.getOrNull()

    fun activateRole(role: DeviceRole) {
        _activeDeviceRole.value = role
        remoteCoordinator.resolveAndStartRole(role)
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
        _lyricsState.value = _lyricsState.value.copy(
            syncOffsetMs = (_lyricsState.value.syncOffsetMs + deltaMs).coerceIn(-15_000L, 15_000L)
        )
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
