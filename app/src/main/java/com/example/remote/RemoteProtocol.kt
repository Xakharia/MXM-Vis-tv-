package com.example.remote

import com.example.model.LyricLine
import com.example.model.LyricWord
import com.example.model.SyncedLyrics
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types

/**
 * Pure Kotlin wire protocol encoder/decoder using Moshi.
 * Every WebSocket text frame is a JSON object: `{ "v": 1, "type": "...", ... }`.
 */
sealed interface RemoteMessage {
    val v: Int get() = RemoteConstants.PROTOCOL_VERSION

    data class Hello(
        val deviceName: String,
        val appVersion: String,
        val code: String? = null,
        val token: String? = null,
        val deviceId: String = ""
    ) : RemoteMessage

    data class HelloAck(
        val tvName: String,
        val token: String? = null,
        val maxFps: Int = 60,
        val freeStorageMb: Long = 1024L,
        val cachedMediaHashes: List<String> = emptyList(),
        val tvProfile: String = TvPerformanceProfile.NORMAL.name,
        val tvDiagnosticsSummary: String = "",
        val pcmStreamPort: Int = 0,
        val tvId: String = ""
    ) : RemoteMessage

    data class StateSnapshot(
        val rev: Long,
        val origin: String,
        val config: SyncedConfig,
        val audioMode: AudioMode = AudioMode.TV_PLAYS,
        val isPlaying: Boolean = false,
        val positionMs: Long = 0L
    ) : RemoteMessage

    data class ConfigPatch(
        val rev: Long,
        val origin: String,
        val fields: Map<String, Any?>,
        val originIsPhone: Boolean = true
    ) : RemoteMessage

    data class Track(
        val trackId: String,
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val hasArt: Boolean
    ) : RemoteMessage

    data class Lyrics(
        val trackId: String,
        val lyrics: SyncedLyrics?
    ) : RemoteMessage

    data class Position(
        val trackId: String,
        val positionMs: Long,
        val isPlaying: Boolean,
        val sentAt: Long
    ) : RemoteMessage

    data class Command(
        val action: RemoteCommandAction,
        val value: String? = null
    ) : RemoteMessage

    data class Queue(
        val items: List<RemoteQueueItem>
    ) : RemoteMessage

    data class MediaStatus(
        val sha256: String,
        val state: MediaCacheState,
        val bytes: Long
    ) : RemoteMessage

    data class VideoLibrary(
        val items: List<RemoteVideoItem>
    ) : RemoteMessage

    data class VideoRequest(
        val id: String
    ) : RemoteMessage

    data class TransferProgress(
        val sha256: String,
        val bytes: Long,
        val total: Long
    ) : RemoteMessage

    data class Ping(val t: Long) : RemoteMessage

    data class Pong(val t: Long, val serverTime: Long = 0L) : RemoteMessage

    data class ErrorMsg(
        val code: String,
        val message: String
    ) : RemoteMessage

    data class Unknown(val rawType: String) : RemoteMessage
}

sealed interface DecodeResult {
    data class Ok(val message: RemoteMessage) : DecodeResult
    data class VersionMismatch(val receivedVersion: Int) : DecodeResult
    data class Invalid(val reason: String) : DecodeResult
}

object RemoteProtocol {
    private val moshi: Moshi = Moshi.Builder().build()

    private val mapType = Types.newParameterizedType(
        Map::class.java,
        String::class.java,
        Any::class.java
    )
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

    fun encode(msg: RemoteMessage): String {
        val obj = linkedMapOf<String, Any?>("v" to RemoteConstants.PROTOCOL_VERSION)
        when (msg) {
            is RemoteMessage.Hello -> {
                obj["type"] = "hello"
                obj["deviceName"] = msg.deviceName
                obj["appVersion"] = msg.appVersion
                obj["deviceId"] = msg.deviceId
                if (msg.code != null) obj["code"] = msg.code
                if (msg.token != null) obj["token"] = msg.token
            }
            is RemoteMessage.HelloAck -> {
                obj["type"] = "hello_ack"
                obj["tvName"] = msg.tvName
                if (msg.token != null) obj["token"] = msg.token
                obj["maxFps"] = msg.maxFps
                obj["freeStorageMb"] = msg.freeStorageMb
                obj["cachedMediaHashes"] = msg.cachedMediaHashes
                obj["tvProfile"] = msg.tvProfile
                obj["tvDiagnosticsSummary"] = msg.tvDiagnosticsSummary
                obj["pcmStreamPort"] = msg.pcmStreamPort
                if (msg.tvId.isNotBlank()) obj["tvId"] = msg.tvId
            }
            is RemoteMessage.StateSnapshot -> {
                obj["type"] = "state_snapshot"
                obj["rev"] = msg.rev
                obj["origin"] = msg.origin
                obj["audioMode"] = msg.audioMode.name
                obj["isPlaying"] = msg.isPlaying
                obj["positionMs"] = msg.positionMs
                obj["config"] = SyncedConfigCodec.toMap(msg.config)
            }
            is RemoteMessage.ConfigPatch -> {
                obj["type"] = "config_patch"
                obj["rev"] = msg.rev
                obj["origin"] = msg.origin
                obj["originIsPhone"] = msg.originIsPhone
                obj["fields"] = msg.fields
            }
            is RemoteMessage.Track -> {
                obj["type"] = "track"
                obj["trackId"] = msg.trackId
                obj["title"] = msg.title
                obj["artist"] = msg.artist
                obj["album"] = msg.album
                obj["durationMs"] = msg.durationMs
                obj["hasArt"] = msg.hasArt
            }
            is RemoteMessage.Lyrics -> {
                obj["type"] = "lyrics"
                obj["trackId"] = msg.trackId
                obj["lyrics"] = msg.lyrics?.let(::lyricsToMap)
            }
            is RemoteMessage.Position -> {
                obj["type"] = "position"
                obj["trackId"] = msg.trackId
                obj["positionMs"] = msg.positionMs
                obj["isPlaying"] = msg.isPlaying
                obj["sentAt"] = msg.sentAt
            }
            is RemoteMessage.Command -> {
                obj["type"] = "command"
                obj["action"] = msg.action.name.lowercase()
                if (msg.value != null) obj["value"] = msg.value
            }
            is RemoteMessage.Queue -> {
                obj["type"] = "queue"
                obj["items"] = msg.items.map { item ->
                    linkedMapOf(
                        "trackId" to item.trackId,
                        "sha256" to item.sha256,
                        "size" to item.size,
                        "title" to item.title,
                        "artist" to item.artist,
                        "album" to item.album,
                        "durationMs" to item.durationMs
                    )
                }
            }
            is RemoteMessage.MediaStatus -> {
                obj["type"] = "media_status"
                obj["sha256"] = msg.sha256
                obj["state"] = msg.state.wireName
                obj["bytes"] = msg.bytes
            }
            is RemoteMessage.VideoLibrary -> {
                obj["type"] = "video_library"
                obj["items"] = msg.items.map { item ->
                    linkedMapOf(
                        "id" to item.id,
                        "title" to item.title,
                        "durationMs" to item.durationMs,
                        "sha256" to item.sha256,
                        "size" to item.size
                    )
                }
            }
            is RemoteMessage.VideoRequest -> {
                obj["type"] = "video_request"
                obj["id"] = msg.id
            }
            is RemoteMessage.TransferProgress -> {
                obj["type"] = "transfer_progress"
                obj["sha256"] = msg.sha256
                obj["bytes"] = msg.bytes
                obj["total"] = msg.total
            }
            is RemoteMessage.Ping -> {
                obj["type"] = "ping"
                obj["t"] = msg.t
            }
            is RemoteMessage.Pong -> {
                obj["type"] = "pong"
                obj["t"] = msg.t
                obj["serverTime"] = msg.serverTime
            }
            is RemoteMessage.ErrorMsg -> {
                obj["type"] = "error"
                obj["code"] = msg.code
                obj["message"] = msg.message
            }
            is RemoteMessage.Unknown -> {
                obj["type"] = msg.rawType
            }
        }
        return mapAdapter.toJson(obj)
    }

    @Suppress("UNCHECKED_CAST")
    fun decode(json: String): DecodeResult {
        val root = runCatching { mapAdapter.fromJson(json) }.getOrNull()
            ?: return DecodeResult.Invalid("Malformed JSON")
        val version = (root["v"] as? Number)?.toInt()
            ?: return DecodeResult.Invalid("Missing protocol version")
        if (version != RemoteConstants.PROTOCOL_VERSION) {
            return DecodeResult.VersionMismatch(version)
        }
        val type = root["type"] as? String
            ?: return DecodeResult.Invalid("Missing message type")

        val msg: RemoteMessage = when (type) {
            "hello" -> RemoteMessage.Hello(
                deviceName = root["deviceName"] as? String ?: "Phone",
                appVersion = root["appVersion"] as? String ?: "1.0",
                code = root["code"] as? String,
                token = root["token"] as? String,
                deviceId = root["deviceId"] as? String ?: ""
            )
            "hello_ack" -> RemoteMessage.HelloAck(
                tvName = root["tvName"] as? String ?: "MXM Vis TV",
                token = root["token"] as? String,
                maxFps = (root["maxFps"] as? Number)?.toInt() ?: 60,
                freeStorageMb = (root["freeStorageMb"] as? Number)?.toLong() ?: 1024L,
                cachedMediaHashes = (root["cachedMediaHashes"] as? List<*>)
                    ?.mapNotNull { it as? String }
                    .orEmpty(),
                tvProfile = root["tvProfile"] as? String ?: TvPerformanceProfile.NORMAL.name,
                tvDiagnosticsSummary = root["tvDiagnosticsSummary"] as? String ?: "",
                pcmStreamPort = (root["pcmStreamPort"] as? Number)?.toInt() ?: 0,
                tvId = root["tvId"] as? String ?: ""
            )
            "state_snapshot" -> {
                val cfgMap = root["config"] as? Map<String, Any?> ?: emptyMap()
                val audioModeStr = root["audioMode"] as? String
                val mode = AudioMode.entries.firstOrNull { it.name == audioModeStr } ?: AudioMode.TV_PLAYS
                RemoteMessage.StateSnapshot(
                    rev = (root["rev"] as? Number)?.toLong() ?: 0L,
                    origin = root["origin"] as? String ?: "",
                    config = SyncedConfigCodec.fromMap(cfgMap),
                    audioMode = mode,
                    isPlaying = root["isPlaying"] as? Boolean ?: false,
                    positionMs = (root["positionMs"] as? Number)?.toLong() ?: 0L
                )
            }
            "config_patch" -> {
                val fields = root["fields"] as? Map<String, Any?> ?: emptyMap()
                RemoteMessage.ConfigPatch(
                    rev = (root["rev"] as? Number)?.toLong() ?: 0L,
                    origin = root["origin"] as? String ?: "",
                    fields = fields,
                    originIsPhone = root["originIsPhone"] as? Boolean ?: true
                )
            }
            "track" -> RemoteMessage.Track(
                trackId = root["trackId"] as? String ?: "",
                title = root["title"] as? String ?: "",
                artist = root["artist"] as? String ?: "",
                album = root["album"] as? String ?: "",
                durationMs = (root["durationMs"] as? Number)?.toLong() ?: 0L,
                hasArt = root["hasArt"] as? Boolean ?: false
            )
            "lyrics" -> {
                val lyricsMap = root["lyrics"] as? Map<String, Any?>
                RemoteMessage.Lyrics(
                    trackId = root["trackId"] as? String ?: "",
                    lyrics = lyricsMap?.let(::mapToLyrics)
                )
            }
            "position" -> RemoteMessage.Position(
                trackId = root["trackId"] as? String ?: "",
                positionMs = (root["positionMs"] as? Number)?.toLong() ?: 0L,
                isPlaying = root["isPlaying"] as? Boolean ?: false,
                sentAt = (root["sentAt"] as? Number)?.toLong() ?: 0L
            )
            "command" -> {
                val action = RemoteCommandAction.fromWire(root["action"] as? String)
                    ?: return DecodeResult.Ok(RemoteMessage.Unknown("command"))
                RemoteMessage.Command(
                    action = action,
                    value = root["value"]?.toString()
                )
            }
            "queue" -> {
                val rawItems = (root["items"] as? List<*>).orEmpty()
                val items = rawItems.mapNotNull { entry ->
                    val m = entry as? Map<String, Any?> ?: return@mapNotNull null
                    RemoteQueueItem(
                        trackId = m["trackId"] as? String ?: return@mapNotNull null,
                        sha256 = m["sha256"] as? String ?: return@mapNotNull null,
                        size = (m["size"] as? Number)?.toLong() ?: 0L,
                        title = m["title"] as? String ?: "Track",
                        artist = m["artist"] as? String ?: "",
                        album = m["album"] as? String ?: "",
                        durationMs = (m["durationMs"] as? Number)?.toLong() ?: 0L
                    )
                }
                RemoteMessage.Queue(items)
            }
            "media_status" -> RemoteMessage.MediaStatus(
                sha256 = root["sha256"] as? String ?: "",
                state = MediaCacheState.fromWire(root["state"] as? String),
                bytes = (root["bytes"] as? Number)?.toLong() ?: 0L
            )
            "video_library" -> {
                val rawItems = (root["items"] as? List<*>).orEmpty()
                val items = rawItems.mapNotNull { entry ->
                    val m = entry as? Map<String, Any?> ?: return@mapNotNull null
                    RemoteVideoItem(
                        id = m["id"] as? String ?: return@mapNotNull null,
                        title = m["title"] as? String ?: "Video",
                        durationMs = (m["durationMs"] as? Number)?.toLong() ?: 0L,
                        sha256 = m["sha256"] as? String ?: return@mapNotNull null,
                        size = (m["size"] as? Number)?.toLong() ?: 0L
                    )
                }
                RemoteMessage.VideoLibrary(items)
            }
            "video_request" -> RemoteMessage.VideoRequest(
                id = root["id"] as? String ?: ""
            )
            "transfer_progress" -> RemoteMessage.TransferProgress(
                sha256 = root["sha256"] as? String ?: "",
                bytes = (root["bytes"] as? Number)?.toLong() ?: 0L,
                total = (root["total"] as? Number)?.toLong() ?: 0L
            )
            "ping" -> RemoteMessage.Ping(t = (root["t"] as? Number)?.toLong() ?: 0L)
            "pong" -> RemoteMessage.Pong(
                t = (root["t"] as? Number)?.toLong() ?: 0L,
                serverTime = (root["serverTime"] as? Number)?.toLong() ?: 0L
            )
            "error" -> RemoteMessage.ErrorMsg(
                code = root["code"] as? String ?: RemoteErrorCode.UNKNOWN.name,
                message = root["message"] as? String ?: "Unknown error"
            )
            else -> RemoteMessage.Unknown(type)
        }
        return DecodeResult.Ok(msg)
    }

    private fun lyricsToMap(lyrics: SyncedLyrics): Map<String, Any?> = linkedMapOf(
        "trackTitle" to lyrics.trackTitle,
        "artistName" to lyrics.artistName,
        "durationSec" to lyrics.durationSec,
        "isSynced" to lyrics.isSynced,
        "source" to lyrics.source,
        "lines" to lyrics.lines.map { line ->
            linkedMapOf(
                "timeMs" to line.timeMs,
                "endTimeMs" to line.endTimeMs,
                "text" to line.text,
                "words" to line.words.map { word ->
                    linkedMapOf(
                        "timeMs" to word.timeMs,
                        "endTimeMs" to word.endTimeMs,
                        "text" to word.text,
                        "isEmphasized" to word.isEmphasized
                    )
                }
            )
        }
    )

    @Suppress("UNCHECKED_CAST")
    private fun mapToLyrics(map: Map<String, Any?>): SyncedLyrics {
        val rawLines = (map["lines"] as? List<*>).orEmpty()
        val lines = rawLines.mapNotNull { entry ->
            val lm = entry as? Map<String, Any?> ?: return@mapNotNull null
            val rawWords = (lm["words"] as? List<*>).orEmpty()
            val words = rawWords.mapNotNull { w ->
                val wm = w as? Map<String, Any?> ?: return@mapNotNull null
                LyricWord(
                    timeMs = (wm["timeMs"] as? Number)?.toLong() ?: 0L,
                    endTimeMs = (wm["endTimeMs"] as? Number)?.toLong() ?: 0L,
                    text = wm["text"] as? String ?: "",
                    isEmphasized = wm["isEmphasized"] as? Boolean ?: false
                )
            }
            LyricLine(
                timeMs = (lm["timeMs"] as? Number)?.toLong() ?: 0L,
                text = lm["text"] as? String ?: "",
                endTimeMs = (lm["endTimeMs"] as? Number)?.toLong(),
                words = words
            )
        }
        return SyncedLyrics(
            trackTitle = map["trackTitle"] as? String ?: "",
            artistName = map["artistName"] as? String ?: "",
            durationSec = (map["durationSec"] as? Number)?.toInt() ?: 0,
            lines = lines,
            isSynced = map["isSynced"] as? Boolean ?: true,
            source = map["source"] as? String ?: "Phone (LRCLIB)"
        )
    }

    fun encodeLyricsOnly(lyrics: SyncedLyrics): String = mapAdapter.toJson(lyricsToMap(lyrics))
}
