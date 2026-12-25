package com.example.remote

import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.example.model.SyncedLyrics
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest

/**
 * Shared LRU cache on the TV host (`cacheDir/remote_media`) for audio and video files,
 * plus an in-memory LRU cache for lyrics and artwork of the last 20 tracks.
 */
class RemoteMediaCache(
    private val context: Context,
    private val pairingStore: PairingStore
) {
    private val cacheDir: File = File(context.cacheDir, "remote_media").apply { mkdirs() }
    private val trackLyricsCache = LinkedHashMap<String, SyncedLyrics?>(24, 0.75f, true)
    private val trackArtworkCache = LinkedHashMap<String, File>(24, 0.75f, true)
    private val artDir: File = File(cacheDir, "artwork").apply { mkdirs() }

    @Volatile var protectedAudioSha: String? = null
    @Volatile var protectedVideoSha: String? = null

    fun mediaFile(sha256: String, ext: String = "bin"): File {
        val safeSha = sha256.filter { it.isLetterOrDigit() }.lowercase()
        val existing = findExistingFile(safeSha)
        return existing ?: File(cacheDir, "$safeSha.$ext")
    }

    fun partialFile(sha256: String): File {
        val safeSha = sha256.filter { it.isLetterOrDigit() }.lowercase()
        return File(cacheDir, "$safeSha.part")
    }

    fun findExistingFile(sha256: String): File? {
        val safeSha = sha256.filter { it.isLetterOrDigit() }.lowercase()
        if (safeSha.isEmpty()) return null
        return cacheDir.listFiles()?.firstOrNull { f ->
            f.isFile && !f.name.endsWith(".part") && f.nameWithoutExtension == safeSha
        }
    }

    fun statusOf(sha256: String): Pair<MediaCacheState, Long> {
        val ready = findExistingFile(sha256)
        if (ready != null && ready.length() > 0L) {
            ready.setLastModified(System.currentTimeMillis())
            return MediaCacheState.READY to ready.length()
        }
        val part = partialFile(sha256)
        if (part.exists() && part.length() > 0L) {
            return MediaCacheState.PARTIAL to part.length()
        }
        return MediaCacheState.MISSING to 0L
    }

    fun listReadyHashes(): List<String> =
        cacheDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") && it.length() > 0L }
            ?.map { it.nameWithoutExtension }
            .orEmpty()

    fun usedBytes(): Long =
        cacheDir.listFiles()
            ?.filter { it.isFile }
            ?.sumOf { it.length() }
            ?: 0L

    fun usedMb(): Long = usedBytes() / (1024L * 1024L)

    fun freeStorageMb(): Long = runCatching {
        val stat = StatFs(cacheDir.absolutePath)
        (stat.availableBytes / (1024L * 1024L)).coerceAtLeast(0L)
    }.getOrDefault(512L)

    fun limitBytes(): Long = pairingStore.getCacheLimitMb().toLong() * 1024L * 1024L

    /**
     * Evicts least-recently-used non-protected files until [neededBytes] fits within
     * [limitBytes] and actual filesystem free space. Returns false if still full.
     */
    @Synchronized
    fun ensureSpace(neededBytes: Long): Boolean {
        val maxBytes = limitBytes()
        val protected = setOfNotNull(
            protectedAudioSha?.lowercase(),
            protectedVideoSha?.lowercase()
        )
        val candidates = cacheDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") && it.nameWithoutExtension.lowercase() !in protected }
            ?.sortedBy { it.lastModified() }
            .orEmpty()

        var current = usedBytes()
        for (file in candidates) {
            if (current + neededBytes <= maxBytes && freeStorageMb() * 1024L * 1024L > neededBytes + 16L * 1024L * 1024L) {
                break
            }
            val sz = file.length()
            if (runCatching { file.delete() }.getOrDefault(false)) {
                current = (current - sz).coerceAtLeast(0L)
            }
        }
        val fitsLimit = current + neededBytes <= maxBytes || candidates.isEmpty() && neededBytes <= maxBytes
        val fitsDisk = freeStorageMb() * 1024L * 1024L > neededBytes + 8L * 1024L * 1024L
        return fitsLimit && fitsDisk
    }

    @Synchronized
    fun finalizeUpload(sha256: String, isVideo: Boolean): File? {
        val safeSha = sha256.filter { it.isLetterOrDigit() }.lowercase()
        val part = partialFile(safeSha)
        if (!part.exists()) return null
        val ext = if (isVideo) "mp4" else "audio"
        val dest = File(cacheDir, "$safeSha.$ext")
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) {
            runCatching {
                part.copyTo(dest, overwrite = true)
                part.delete()
            }.onFailure { return null }
        }
        dest.setLastModified(System.currentTimeMillis())
        return dest
    }

    @Synchronized
    fun clearUnused(): Long {
        val protected = setOfNotNull(
            protectedAudioSha?.lowercase(),
            protectedVideoSha?.lowercase()
        )
        var freed = 0L
        cacheDir.listFiles()?.forEach { f ->
            if (f.isFile && f.nameWithoutExtension.lowercase() !in protected) {
                val len = f.length()
                if (runCatching { f.delete() }.getOrDefault(false)) {
                    freed += len
                }
            }
        }
        artDir.listFiles()?.forEach { f -> runCatching { f.delete() } }
        trackArtworkCache.clear()
        return freed
    }

    // ---- Last-20 Track Lyrics & Artwork Cache ----
    @Synchronized
    fun putLyrics(trackId: String, lyrics: SyncedLyrics?) {
        trackLyricsCache[trackId] = lyrics
        while (trackLyricsCache.size > RemoteConstants.MAX_CACHED_TRACK_META) {
            val eldest = trackLyricsCache.entries.iterator().next().key
            trackLyricsCache.remove(eldest)
        }
    }

    @Synchronized
    fun getLyrics(trackId: String): Pair<Boolean, SyncedLyrics?> {
        return if (trackLyricsCache.containsKey(trackId)) {
            true to trackLyricsCache[trackId]
        } else {
            false to null
        }
    }

    @Synchronized
    fun putArtwork(trackId: String, jpegBytes: ByteArray): File? {
        if (jpegBytes.isEmpty() || jpegBytes.size > RemoteConstants.MAX_ARTWORK_BYTES) return null
        val safeKey = trackId.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(64).ifBlank { "art" }
        val file = File(artDir, "$safeKey.jpg")
        val tmpFile = File(artDir, "$safeKey.jpg.tmp")
        return runCatching {
            tmpFile.writeBytes(jpegBytes)
            if (file.exists()) file.delete()
            if (!tmpFile.renameTo(file)) {
                tmpFile.copyTo(file, overwrite = true)
                tmpFile.delete()
            }
            trackArtworkCache[trackId] = file
            while (trackArtworkCache.size > RemoteConstants.MAX_CACHED_TRACK_META) {
                val eldest = trackArtworkCache.entries.iterator().next()
                runCatching { eldest.value.delete() }
                trackArtworkCache.remove(eldest.key)
            }
            file
        }.onFailure {
            runCatching { tmpFile.delete() }
        }.getOrNull()
    }

    @Synchronized
    fun getArtworkFile(trackId: String): File? = trackArtworkCache[trackId]?.takeIf { it.exists() }

    companion object {
        fun sha256OfStream(stream: InputStream): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(16 * 1024)
            while (true) {
                val r = stream.read(buf)
                if (r <= 0) break
                digest.update(buf, 0, r)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun sha256OfFile(file: File): String = FileInputStream(file).use(::sha256OfStream)

        fun sha256OfString(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            return digest.digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }

        fun computeUriSha256(
            context: Context,
            uri: Uri,
            sizeHint: Long,
            lastModHint: Long,
            pairingStore: PairingStore
        ): Pair<String, Long>? {
            val sig = sha256OfString("${uri}|$sizeHint|$lastModHint").take(24)
            val cached = pairingStore.getCachedFileHash(sig)
            if (!cached.isNullOrBlank() && sizeHint > 0L) {
                return cached to sizeHint
            }
            return runCatching {
                var total = 0L
                val digest = MessageDigest.getInstance("SHA-256")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        total += r
                        digest.update(buf, 0, r)
                    }
                } ?: return@runCatching null
                val sha = digest.digest().joinToString("") { "%02x".format(it) }
                pairingStore.saveCachedFileHash(sig, sha)
                sha to total
            }.getOrNull()
        }

        fun trackIdForMetadata(title: String, artist: String, durationMs: Long): String =
            sha256OfString("${title.trim().lowercase()}|${artist.trim().lowercase()}|$durationMs").take(32)
    }
}
