package com.example.remote

import androidx.compose.runtime.Immutable

object RemoteConstants {
    const val PROTOCOL_VERSION = 1
    const val DEFAULT_PORT = 8765
    const val LAN_BEACON_PORT = 8766
    const val NSD_SERVICE_TYPE = "_mxmviz._tcp."
    const val NSD_SERVICE_PREFIX = "MXM Vis TV"
    const val PING_INTERVAL_MS = 5_000L
    const val LINK_TIMEOUT_MS = 15_000L
    const val CLOCK_SYNC_INTERVAL_MS = 30_000L
    const val CONFIG_PATCH_COALESCE_MS = 50L
    const val REMOTE_IDLE_TIMEOUT_MS = 3_000L
    const val MAX_LYRICS_BYTES = 256 * 1024
    const val MAX_ARTWORK_BYTES = 500 * 1024
    const val TARGET_ARTWORK_BYTES = 150 * 1024
    const val MAX_ARTWORK_DIM_PX = 1024
    const val LARGE_VIDEO_WARNING_BYTES = 300L * 1024L * 1024L
    const val MAX_CACHED_TRACK_META = 20
    const val DEFAULT_CACHE_LIMIT_BYTES = 1024L * 1024L * 1024L
    val CACHE_LIMIT_OPTIONS_MB = listOf(256, 512, 1024, 2048)
    val AUTO_HIDE_OPTIONS_SEC = listOf(0, 3, 5, 10)
    val RECONNECT_BACKOFF_MS = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L)
}

enum class AudioMode(val label: String) {
    TV_PLAYS("TV plays music"),
    PHONE_PLAYS("Phone plays music (TV visuals)"),
    STREAM_PCM("Phone plays music (heard on TV)")
}

enum class TvAnalysisMode(val label: String, val subtitle: String) {
    PHONE_FFT(
        label = "Visualizer Data from Phone",
        subtitle = "Phone analyzes music & sends FFT packets over Wi-Fi"
    ),
    TV_PCM(
        label = "Analyze Audio on TV",
        subtitle = "Phone sends raw audio over Wi-Fi; TV runs local stereo FFT"
    );

    companion object {
        fun fromStoredName(raw: String?): TvAnalysisMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PHONE_FFT
    }
}

enum class ConnectionPhase {
    DISCONNECTED,
    CONNECTING,
    PAIRING_REQUIRED,
    AWAITING_APPROVAL,
    CONNECTED,
    RECONNECTING,
    OFFLINE
}

enum class RemoteErrorCode {
    WRONG_CODE,
    UNAUTHORIZED,
    VERSION_MISMATCH,
    UNSUPPORTED_CODEC,
    STORAGE_FULL,
    OVERSIZED_PAYLOAD,
    APPROVAL_DENIED,
    TV_UNREACHABLE,
    NETWORK_CHANGED,
    UNKNOWN
}

enum class RemoteCommandAction {
    PLAY,
    PAUSE,
    TOGGLE,
    NEXT,
    PREV,
    SEEK,
    VOLUME_SET,
    VOLUME_DELTA,
    AUDIO_MODE,
    PLAY_QUEUE_INDEX,
    SET_TV_PROFILE,
    RUN_DIAGNOSTICS,
    SET_TV_ANALYSIS_MODE;

    companion object {
        fun fromWire(value: String?): RemoteCommandAction? =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
    }
}

enum class MediaCacheState(val wireName: String) {
    MISSING("missing"),
    PARTIAL("partial"),
    READY("ready");

    companion object {
        fun fromWire(value: String?): MediaCacheState =
            entries.firstOrNull { it.wireName.equals(value, ignoreCase = true) } ?: MISSING
    }
}

@Immutable
data class DiscoveredTv(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val source: String = "Wi-Fi",
    val lastSeenMs: Long = 0L
) {
    val endpointKey: String get() = "$host:$port"
}

@Immutable
data class RememberedTv(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val token: String,
    val autoConnect: Boolean = true,
    val wifiFingerprint: String? = null
)

@Immutable
data class RemoteQueueItem(
    val trackId: String,
    val sha256: String,
    val size: Long,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L
)

@Immutable
data class RemoteVideoItem(
    val id: String,
    val title: String,
    val durationMs: Long,
    val sha256: String,
    val size: Long
)

@Immutable
data class TransferProgressState(
    val sha256: String,
    val label: String = "Transferring media",
    val bytes: Long,
    val total: Long,
    val isVideo: Boolean = false
) {
    val fraction: Float
        get() = if (total > 0L) (bytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
}

@Immutable
data class PendingApprovalRequest(
    val requestId: String,
    val deviceName: String
)

@Immutable
data class RemoteTrackPayload(
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val hasArt: Boolean
)

@Immutable
data class RemotePositionPayload(
    val trackId: String,
    val positionMs: Long,
    val isPlaying: Boolean,
    val sentAt: Long
)

@Immutable
data class RemoteHelloAckPayload(
    val tvName: String,
    val token: String? = null,
    val maxFps: Int = 60,
    val freeStorageMb: Long = 1024L,
    val cachedMediaHashes: List<String> = emptyList(),
    val tvProfile: TvPerformanceProfile = TvPerformanceProfile.NORMAL,
    val tvDiagnosticsSummary: String = "",
    val pcmStreamPort: Int = 0
)

@Immutable
data class RemoteUiState(
    val phase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
    val connectedTvName: String? = null,
    val connectedHost: String? = null,
    val connectedPort: Int = RemoteConstants.DEFAULT_PORT,
    val discoveredTvs: List<DiscoveredTv> = emptyList(),
    val isScanning: Boolean = false,
    val rememberedTv: RememberedTv? = null,
    val pendingTvPrompt: DiscoveredTv? = null,
    val audioMode: AudioMode = AudioMode.TV_PLAYS,
    val latencyMs: Int = 0,
    val roundTripMs: Long = 0L,
    val clockOffsetMs: Long = 0L,
    val transferProgress: TransferProgressState? = null,
    val queue: List<RemoteQueueItem> = emptyList(),
    val queueCachedHashes: Set<String> = emptySet(),
    val tvMaxFps: Int = 60,
    val tvFreeStorageMb: Long = 0L,
    val remoteTrack: RemoteTrackPayload? = null,
    val remotePositionMs: Long = 0L,
    val remoteIsPlaying: Boolean = false,
    val remoteVolumePercent: Int = 50,
    val lastError: String? = null,
    val lastErrorCode: RemoteErrorCode? = null,
    val openPairingSheet: Boolean = false,
    val openRemoteScreen: Boolean = false,
    val forceTvMode: Boolean = false,
    val tvProfile: TvPerformanceProfile = TvPerformanceProfile.NORMAL,
    val tvDiagnosticsSummary: String = "",
    val pcmStreamPort: Int = 0,
    val isPcmStreaming: Boolean = false,
    val pcmStreamError: String? = null,
    val needsPlaybackCaptureConsent: Boolean = false,
    val pcmSourceLabel: String = "",
    val mutePhoneWhenTunnelingLocal: Boolean = true,
    val tvAnalysisMode: TvAnalysisMode = TvAnalysisMode.PHONE_FFT
)

@Immutable
data class TvHostUiState(
    val tvId: String = "",
    val tvName: String = "MXM Vis TV",
    val ipAddress: String = "0.0.0.0",
    val port: Int = RemoteConstants.DEFAULT_PORT,
    val pairingCode: String = "000000",
    val isServerRunning: Boolean = false,
    val connectedPhoneName: String? = null,
    val isPhoneConnected: Boolean = false,
    val audioMode: AudioMode = AudioMode.TV_PLAYS,
    val transferProgress: TransferProgressState? = null,
    val phoneVideoLibrary: List<RemoteVideoItem> = emptyList(),
    val cachedMediaHashes: Set<String> = emptySet(),
    val cacheLimitMb: Int = 1024,
    val cacheUsedMb: Long = 0L,
    val autoHideSeconds: Int = 3,
    val remoteLatencyMs: Int = 0,
    val queue: List<RemoteQueueItem> = emptyList(),
    val currentQueueIndex: Int = -1,
    val pendingApproval: PendingApprovalRequest? = null,
    val hasActiveRemoteStream: Boolean = false,
    val errorBanner: String? = null,
    val lyricsStatusNoLyrics: Boolean = false,
    val tvProfile: TvPerformanceProfile = TvPerformanceProfile.NORMAL,
    val tvRenderResolution: TvRenderResolution = TvRenderResolution.P540,
    val tvRecommendedEngine: com.example.model.RenderEngineMode? = null,
    val tvDiagnosticsSummary: String = "Running hardware check…",
    val isRunningDiagnostics: Boolean = false,
    val pcmStreamPort: Int = 0,
    val isReceivingPcmStream: Boolean = false,
    val showFpsOverlay: Boolean = false,
    val tvAnalysisMode: TvAnalysisMode = TvAnalysisMode.PHONE_FFT,
    val tvLocalVideos: List<com.example.model.VisualizerVideoItem> = emptyList(),
    val tvVideoPlaylistIds: List<String> = emptyList(),
    val tvVideoPlaybackMode: com.example.model.TvVideoPlaybackMode = com.example.model.TvVideoPlaybackMode.LOOP_SINGLE
)
