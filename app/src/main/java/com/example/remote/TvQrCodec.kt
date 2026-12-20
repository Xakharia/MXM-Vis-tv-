package com.example.remote

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.net.URLDecoder
import java.net.URLEncoder

data class TvQrPairingPayload(
    val tvId: String,
    val tvName: String,
    val host: String,
    val port: Int,
    val pairingCode: String
)

/**
 * Encodes/decodes compact MXM Vis TV pairing QR URIs and renders crisp high-contrast QR bitmaps.
 * Format: mxmviz://pair?v=1&id=<id>&name=<name>&host=<ip>&port=<port>&code=<6digit>
 */
object TvQrCodec {
    private const val PREFIX = "mxmviz://pair?"
    private const val CHARSET = "UTF-8"

    fun encode(
        tvId: String,
        tvName: String,
        host: String,
        port: Int,
        pairingCode: String
    ): String {
        val safeId = URLEncoder.encode(tvId.ifBlank { "$host:$port" }, CHARSET)
        val safeName = URLEncoder.encode(tvName.ifBlank { "MXM Vis TV" }, CHARSET)
        val safeHost = URLEncoder.encode(host.trim(), CHARSET)
        val safePort = port.coerceIn(1, 65535)
        val safeCode = pairingCode.filter { it.isDigit() }.take(6)
        return "${PREFIX}v=${RemoteConstants.PROTOCOL_VERSION}" +
            "&id=$safeId" +
            "&name=$safeName" +
            "&host=$safeHost" +
            "&port=$safePort" +
            "&code=$safeCode"
    }

    fun decode(raw: String): TvQrPairingPayload? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith(PREFIX, ignoreCase = true)) return null
        val query = trimmed.substring(PREFIX.length)
        if (query.isBlank()) return null

        val params = HashMap<String, String>()
        for (pair in query.split('&')) {
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue
            val key = pair.substring(0, eqIdx).lowercase()
            val rawVal = pair.substring(eqIdx + 1)
            val decoded = runCatching { URLDecoder.decode(rawVal, CHARSET) }.getOrNull() ?: continue
            params[key] = decoded
        }

        val version = params["v"]?.toIntOrNull() ?: return null
        if (version != RemoteConstants.PROTOCOL_VERSION) return null

        val host = params["host"]?.trim().orEmpty()
        if (host.isBlank() || host == "0.0.0.0") return null

        val port = params["port"]?.toIntOrNull() ?: RemoteConstants.DEFAULT_PORT
        if (port !in 1..65535) return null

        val code = params["code"]?.trim().orEmpty()
        if (code.length != 6 || !code.all { it.isDigit() }) return null

        val tvId = params["id"]?.trim().orEmpty().ifBlank { "$host:$port" }
        val tvName = params["name"]?.trim().orEmpty().ifBlank { "MXM Vis TV" }

        return TvQrPairingPayload(
            tvId = tvId,
            tvName = tvName,
            host = host,
            port = port,
            pairingCode = code
        )
    }

    fun generateQrBitmap(payload: String, sizePx: Int = 384): Bitmap? = runCatching {
        val safeSize = sizePx.coerceIn(128, 1024)
        val hints = mapOf(
            EncodeHintType.MARGIN to 2,
            EncodeHintType.CHARACTER_SET to CHARSET
        )
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, safeSize, safeSize, hints)
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                pixels[rowOffset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }.getOrNull()
}
