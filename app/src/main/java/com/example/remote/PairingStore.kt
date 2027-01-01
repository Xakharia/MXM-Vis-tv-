package com.example.remote

import android.content.Context
import android.os.Build
import java.security.SecureRandom
import java.util.UUID

/**
 * Local SharedPreferences store for TV pairing tokens, remembered TV endpoint,
 * cache size limit, auto-hide player bar, latency offset, and debug Force TV mode.
 */
class PairingStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val random = SecureRandom()

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, created).apply()
        return created
    }

    fun getTvDisplayName(): String {
        val saved = prefs.getString(KEY_TV_NAME, null)
        if (!saved.isNullOrBlank()) return saved
        val model = Build.MODEL.orEmpty().trim().ifBlank { "Android TV" }
        return if (model.length > 24) model.take(24) else model
    }

    fun getPhoneDisplayName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim().ifBlank { "Phone" }
        return if (manufacturer.isNotBlank() && !model.startsWith(manufacturer, ignoreCase = true)) {
            "$manufacturer $model".take(28)
        } else {
            model.take(28)
        }
    }

    // ---- Debug Force TV mode ----
    fun isForceTvMode(): Boolean = prefs.getBoolean(KEY_FORCE_TV_MODE, false)

    fun setForceTvMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FORCE_TV_MODE, enabled).apply()
    }

    // ---- TV Host state ----
    fun getOrGeneratePairingCode(): String {
        val saved = prefs.getString(KEY_PAIRING_CODE, null)
        if (saved != null && saved.length == 6 && saved.all { it.isDigit() }) return saved
        return regeneratePairingCode()
    }

    fun regeneratePairingCode(): String {
        val code = "%06d".format(random.nextInt(1_000_000))
        prefs.edit().putString(KEY_PAIRING_CODE, code).apply()
        return code
    }

    fun getPairedTokens(): Set<String> =
        prefs.getStringSet(KEY_PAIRED_TOKENS, emptySet()).orEmpty().toSet()

    fun issueNewToken(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        val token = bytes.joinToString("") { "%02x".format(it) }
        val updated = getPairedTokens().toMutableSet().apply { add(token) }
        prefs.edit().putStringSet(KEY_PAIRED_TOKENS, updated).apply()
        return token
    }

    fun isValidToken(token: String?): Boolean =
        !token.isNullOrBlank() && getPairedTokens().contains(token)

    fun forgetAllPhones(): String {
        prefs.edit().remove(KEY_PAIRED_TOKENS).apply()
        return regeneratePairingCode()
    }

    fun getCacheLimitMb(): Int {
        val v = prefs.getInt(KEY_CACHE_LIMIT_MB, 1024)
        return if (v in RemoteConstants.CACHE_LIMIT_OPTIONS_MB) v else 1024
    }

    fun setCacheLimitMb(mb: Int) {
        val valid = if (mb in RemoteConstants.CACHE_LIMIT_OPTIONS_MB) mb else 1024
        prefs.edit().putInt(KEY_CACHE_LIMIT_MB, valid).apply()
    }

    fun getAutoHideSeconds(): Int {
        val v = prefs.getInt(KEY_AUTO_HIDE_SEC, 3)
        return if (v in RemoteConstants.AUTO_HIDE_OPTIONS_SEC) v else 3
    }

    fun setAutoHideSeconds(seconds: Int) {
        val valid = if (seconds in RemoteConstants.AUTO_HIDE_OPTIONS_SEC) seconds else 3
        prefs.edit().putInt(KEY_AUTO_HIDE_SEC, valid).apply()
    }

    fun getRemoteLatencyMs(): Int = prefs.getInt(KEY_REMOTE_LATENCY_MS, 0).coerceIn(-500, 500)

    fun setRemoteLatencyMs(ms: Int) {
        prefs.edit().putInt(KEY_REMOTE_LATENCY_MS, ms.coerceIn(-500, 500)).apply()
    }

    fun getTvPerformanceProfile(): TvPerformanceProfile =
        TvPerformanceProfile.fromStoredName(prefs.getString(KEY_TV_PROFILE, null))

    fun setTvPerformanceProfile(profile: TvPerformanceProfile) {
        prefs.edit().putString(KEY_TV_PROFILE, profile.name).apply()
    }

    fun hasRunTvDiagnostics(): Boolean = prefs.getBoolean(KEY_TV_DIAG_DONE, false)

    fun getTvDiagnosticsSummary(): String =
        prefs.getString(KEY_TV_DIAG_SUMMARY, "").orEmpty()

    fun saveTvDiagnostics(summary: String, recommended: TvPerformanceProfile, applyAsActive: Boolean) {
        prefs.edit().apply {
            putBoolean(KEY_TV_DIAG_DONE, true)
            putString(KEY_TV_DIAG_SUMMARY, summary)
            if (applyAsActive) putString(KEY_TV_PROFILE, recommended.name)
        }.apply()
    }

    fun hasUserSetTvLyrics(): Boolean = prefs.getBoolean(KEY_TV_LYRICS_USER_SET, false)

    fun getTvLyricsEnabled(): Boolean = prefs.getBoolean(KEY_TV_LYRICS_ENABLED, false)

    fun setTvLyricsEnabled(enabled: Boolean) {
        prefs.edit()
            .putBoolean(KEY_TV_LYRICS_USER_SET, true)
            .putBoolean(KEY_TV_LYRICS_ENABLED, enabled)
            .apply()
    }

    fun hasUserSetTvRenderEngine(): Boolean = prefs.getBoolean(KEY_TV_RENDER_ENGINE_USER_SET, false)

    fun getTvRenderEngineMode(): com.example.model.RenderEngineMode {
        val raw = prefs.getString(KEY_TV_RENDER_ENGINE_MODE, null)
        return when (val parsed = com.example.model.RenderEngineMode.entries.firstOrNull { it.name == raw }) {
            com.example.model.RenderEngineMode.SURFACE_OPENGL -> com.example.model.RenderEngineMode.OPENGL
            com.example.model.RenderEngineMode.SURFACE_SOFTWARE_2D -> com.example.model.RenderEngineMode.STANDARD
            com.example.model.RenderEngineMode.OPENGL,
            com.example.model.RenderEngineMode.FILAMENT,
            com.example.model.RenderEngineMode.SURFACE_HARDWARE_2D,
            com.example.model.RenderEngineMode.STANDARD -> parsed
            else -> com.example.model.RenderEngineMode.OPENGL
        }
    }

    fun setTvRenderEngineMode(mode: com.example.model.RenderEngineMode) {
        val normalized = when (mode) {
            com.example.model.RenderEngineMode.SURFACE_OPENGL -> com.example.model.RenderEngineMode.OPENGL
            com.example.model.RenderEngineMode.SURFACE_SOFTWARE_2D -> com.example.model.RenderEngineMode.STANDARD
            else -> mode
        }
        prefs.edit()
            .putBoolean(KEY_TV_RENDER_ENGINE_USER_SET, true)
            .putString(KEY_TV_RENDER_ENGINE_MODE, normalized.name)
            .apply()
    }

    fun getTvLyricsSyncOffsetMs(): Long =
        prefs.getLong(KEY_TV_LYRICS_OFFSET_MS, DEFAULT_TV_LYRICS_OFFSET_MS).coerceIn(-15_000L, 15_000L)

    fun setTvLyricsSyncOffsetMs(offsetMs: Long) {
        prefs.edit().putLong(KEY_TV_LYRICS_OFFSET_MS, offsetMs.coerceIn(-15_000L, 15_000L)).apply()
    }

    fun hasUserSetTvCinemaColor(): Boolean = prefs.getBoolean(KEY_TV_CINEMA_COLOR_USER_SET, false)

    fun getTvCinemaColorMode(): com.example.model.KineticLyricColorMode {
        val raw = prefs.getString(KEY_TV_CINEMA_COLOR_MODE, null)
        return com.example.model.KineticLyricColorMode.entries.firstOrNull { it.name == raw }
            ?: com.example.model.KineticLyricColorMode.ARTWORK_NEON
    }

    fun setTvCinemaColorMode(mode: com.example.model.KineticLyricColorMode) {
        prefs.edit()
            .putBoolean(KEY_TV_CINEMA_COLOR_USER_SET, true)
            .putString(KEY_TV_CINEMA_COLOR_MODE, mode.name)
            .apply()
    }

    fun hasUserSetTvVideoBrightness(): Boolean = prefs.getBoolean(KEY_TV_VIDEO_BRIGHTNESS_USER_SET, false)

    fun getTvVideoBrightness(): Float =
        prefs.getFloat(KEY_TV_VIDEO_BRIGHTNESS, DEFAULT_TV_VIDEO_BRIGHTNESS).coerceIn(0.2f, 1.0f)

    fun setTvVideoBrightness(brightness: Float) {
        prefs.edit()
            .putBoolean(KEY_TV_VIDEO_BRIGHTNESS_USER_SET, true)
            .putFloat(KEY_TV_VIDEO_BRIGHTNESS, brightness.coerceIn(0.2f, 1.0f))
            .apply()
    }

    fun getTvVideoPlaybackMode(): com.example.model.TvVideoPlaybackMode =
        com.example.model.TvVideoPlaybackMode.fromStoredName(prefs.getString(KEY_TV_VIDEO_PLAYBACK_MODE, null))

    fun setTvVideoPlaybackMode(mode: com.example.model.TvVideoPlaybackMode) {
        prefs.edit().putString(KEY_TV_VIDEO_PLAYBACK_MODE, mode.name).apply()
    }

    fun getTvLocalVideos(): List<com.example.model.VisualizerVideoItem> {
        val raw = prefs.getString(KEY_TV_LOCAL_VIDEOS, null) ?: return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val path = obj.optString("filePath").takeIf { it.isNotBlank() } ?: continue
                    val title = obj.optString("title").ifBlank { "Local Video" }
                    val dur = obj.optLong("durationMs", 0L)
                    add(
                        com.example.model.VisualizerVideoItem(
                            id = id,
                            title = title,
                            isBundled = false,
                            filePath = path,
                            durationMs = dur
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun setTvLocalVideos(items: List<com.example.model.VisualizerVideoItem>) {
        val arr = org.json.JSONArray()
        for (item in items) {
            if (item.isBundled || item.filePath.isNullOrBlank()) continue
            arr.put(
                org.json.JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("filePath", item.filePath)
                    put("durationMs", item.durationMs)
                }
            )
        }
        prefs.edit().putString(KEY_TV_LOCAL_VIDEOS, arr.toString()).apply()
    }

    fun getTvVideoPlaylistIds(): List<String> {
        val raw = prefs.getString(KEY_TV_VIDEO_PLAYLIST_IDS, null) ?: return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val id = arr.optString(i)
                    if (id.isNotBlank()) add(id)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun setTvVideoPlaylistIds(ids: List<String>) {
        val arr = org.json.JSONArray()
        ids.distinct().forEach { arr.put(it) }
        prefs.edit().putString(KEY_TV_VIDEO_PLAYLIST_IDS, arr.toString()).apply()
    }

    fun getTvRenderResolution(): TvRenderResolution =
        TvRenderResolution.fromStoredName(prefs.getString(KEY_TV_RENDER_RESOLUTION, null))

    fun setTvRenderResolution(resolution: TvRenderResolution) {
        prefs.edit().putString(KEY_TV_RENDER_RESOLUTION, resolution.name).apply()
    }

    fun getTvRecommendedEngine(): com.example.model.RenderEngineMode? {
        val raw = prefs.getString(KEY_TV_REC_ENGINE, null) ?: return null
        return com.example.model.RenderEngineMode.entries.firstOrNull { it.name == raw }
    }

    fun saveTvRecommendedEngine(mode: com.example.model.RenderEngineMode) {
        prefs.edit().putString(KEY_TV_REC_ENGINE, mode.name).apply()
    }

    fun getTvShowFpsOverlay(): Boolean = prefs.getBoolean(KEY_TV_SHOW_FPS, false)

    fun setTvShowFpsOverlay(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_TV_SHOW_FPS, enabled).apply()
    }

    fun getTvAnalysisMode(): TvAnalysisMode =
        TvAnalysisMode.fromStoredName(prefs.getString(KEY_TV_ANALYSIS_MODE, null))

    fun setTvAnalysisMode(mode: TvAnalysisMode) {
        prefs.edit().putString(KEY_TV_ANALYSIS_MODE, mode.name).apply()
    }

    // ---- Phone Controller state ----
    fun getRememberedTv(): RememberedTv? {
        val token = prefs.getString(KEY_REM_TOKEN, null) ?: return null
        val host = prefs.getString(KEY_REM_HOST, null) ?: return null
        val id = prefs.getString(KEY_REM_ID, null) ?: host
        val name = prefs.getString(KEY_REM_NAME, null) ?: "MXM Vis TV"
        val port = prefs.getInt(KEY_REM_PORT, RemoteConstants.DEFAULT_PORT)
        val autoConnect = prefs.getBoolean(KEY_REM_AUTO_CONNECT, true)
        val wifiFp = prefs.getString(KEY_REM_WIFI_FP, null)?.takeIf { it.isNotBlank() }
        return RememberedTv(
            id = id,
            name = name,
            host = host,
            port = port,
            token = token,
            autoConnect = autoConnect,
            wifiFingerprint = wifiFp
        )
    }

    fun saveRememberedTv(tv: RememberedTv) {
        prefs.edit()
            .putString(KEY_REM_ID, tv.id)
            .putString(KEY_REM_NAME, tv.name)
            .putString(KEY_REM_HOST, tv.host)
            .putInt(KEY_REM_PORT, tv.port)
            .putString(KEY_REM_TOKEN, tv.token)
            .putBoolean(KEY_REM_AUTO_CONNECT, tv.autoConnect)
            .apply {
                if (!tv.wifiFingerprint.isNullOrBlank()) {
                    putString(KEY_REM_WIFI_FP, tv.wifiFingerprint)
                }
            }
            .apply()
    }

    fun updateRememberedWifiFingerprint(fingerprint: String) {
        if (fingerprint.isBlank()) return
        prefs.edit().putString(KEY_REM_WIFI_FP, fingerprint).apply()
    }

    fun setRememberedAutoConnect(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REM_AUTO_CONNECT, enabled).apply()
    }

    fun forgetRememberedTv() {
        prefs.edit()
            .remove(KEY_REM_ID)
            .remove(KEY_REM_NAME)
            .remove(KEY_REM_HOST)
            .remove(KEY_REM_PORT)
            .remove(KEY_REM_TOKEN)
            .remove(KEY_REM_WIFI_FP)
            .apply()
    }

    fun getAudioMode(): AudioMode {
        val name = prefs.getString(KEY_AUDIO_MODE, AudioMode.TV_PLAYS.name)
        return AudioMode.entries.firstOrNull { it.name == name } ?: AudioMode.TV_PLAYS
    }

    fun setAudioMode(mode: AudioMode) {
        prefs.edit().putString(KEY_AUDIO_MODE, mode.name).apply()
    }

    fun getCachedFileHash(signature: String): String? =
        prefs.getString("hash_$signature", null)

    fun saveCachedFileHash(signature: String, sha256: String) {
        prefs.edit().putString("hash_$signature", sha256).apply()
    }

    companion object {
        private const val PREFS_NAME = "mxm_vis_remote_pairing"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_TV_NAME = "tv_name"
        private const val KEY_FORCE_TV_MODE = "force_tv_mode"
        private const val KEY_PAIRING_CODE = "pairing_code"
        private const val KEY_PAIRED_TOKENS = "paired_tokens"
        private const val KEY_CACHE_LIMIT_MB = "cache_limit_mb"
        private const val KEY_AUTO_HIDE_SEC = "auto_hide_sec"
        private const val KEY_REMOTE_LATENCY_MS = "remote_latency_ms"
        private const val KEY_REM_ID = "rem_id"
        private const val KEY_REM_NAME = "rem_name"
        private const val KEY_REM_HOST = "rem_host"
        private const val KEY_REM_PORT = "rem_port"
        private const val KEY_REM_TOKEN = "rem_token"
        private const val KEY_REM_AUTO_CONNECT = "rem_auto_connect"
        private const val KEY_REM_WIFI_FP = "rem_wifi_fp"
        private const val KEY_AUDIO_MODE = "audio_mode"
        private const val KEY_TV_PROFILE = "tv_performance_profile"
        private const val KEY_TV_DIAG_DONE = "tv_diag_done"
        private const val KEY_TV_DIAG_SUMMARY = "tv_diag_summary"
        private const val KEY_TV_LYRICS_USER_SET = "tv_lyrics_user_set"
        private const val KEY_TV_LYRICS_ENABLED = "tv_lyrics_enabled"
        private const val KEY_TV_RENDER_ENGINE_USER_SET = "tv_render_engine_user_set"
        private const val KEY_TV_RENDER_ENGINE_MODE = "tv_render_engine_mode"
        private const val KEY_TV_RENDER_RESOLUTION = "tv_render_resolution"
        private const val KEY_TV_REC_ENGINE = "tv_recommended_engine"
        private const val KEY_TV_SHOW_FPS = "tv_show_fps_overlay"
        private const val KEY_TV_ANALYSIS_MODE = "tv_analysis_mode"
        private const val KEY_TV_LYRICS_OFFSET_MS = "tv_lyrics_offset_ms"
        private const val KEY_TV_CINEMA_COLOR_USER_SET = "tv_cinema_color_user_set"
        private const val KEY_TV_CINEMA_COLOR_MODE = "tv_cinema_color_mode"
        private const val KEY_TV_VIDEO_BRIGHTNESS_USER_SET = "tv_video_brightness_user_set"
        private const val KEY_TV_VIDEO_BRIGHTNESS = "tv_video_brightness"
        private const val KEY_TV_VIDEO_PLAYBACK_MODE = "tv_video_playback_mode"
        private const val KEY_TV_LOCAL_VIDEOS = "tv_local_videos_json"
        private const val KEY_TV_VIDEO_PLAYLIST_IDS = "tv_video_playlist_ids_json"
        const val DEFAULT_TV_LYRICS_OFFSET_MS = -1500L
        const val DEFAULT_TV_VIDEO_BRIGHTNESS = 0.50f
    }
}
