package com.example.ui.visualizer

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.model.AudioAnalysisFrame
import com.example.model.VisualizerStyle
import kotlin.math.min

internal data class StereoTiltState(
    val yawRad: Float = 0f,
    val pitchRad: Float = 0f,
    val shadowOffsetNormX: Float = 0.018f,
    val shadowOffsetNormY: Float = -0.022f
)

/**
 * Computes physical phone-tilt-reactive cast shadow offset and subtle 3D parallax angles
 * for stereo VU meters and volume hands (needles) floating above the dial plate.
 *
 * When holding the phone level, key light sits at upper-right so the needle shadow falls
 * slightly down-left (+x base, +y base in screen coords). Tilting the phone shifts gravity/light
 * angle so the needle shadow visibly slides underneath the volume hand.
 */
internal object StereoTiltMath {

    fun computeNeedleShadowOffsetPx(
        gravityX: Float,
        gravityY: Float,
        arcRadiusPx: Float,
        stereo3dEnabled: Boolean
    ): Offset {
        val baseX = (arcRadiusPx * 0.024f).coerceIn(2.5f, 9f)
        val baseY = (arcRadiusPx * 0.020f).coerceIn(2.0f, 8f)
        if (!stereo3dEnabled) {
            return Offset(baseX, baseY)
        }
        val tiltReach = (arcRadiusPx * 0.085f).coerceIn(6f, 26f)
        val dx = baseX + gravityX.coerceIn(-1f, 1f) * tiltReach
        val dy = baseY - gravityY.coerceIn(-1f, 1f) * tiltReach
        return Offset(dx, dy)
    }

    fun computeNormalizedShadowOffset(
        gravityX: Float,
        gravityY: Float,
        stereo3dEnabled: Boolean
    ): Pair<Float, Float> {
        if (!stereo3dEnabled) return 0.012f to -0.014f
        val sx = (0.010f + gravityX.coerceIn(-1f, 1f) * 0.036f)
        val sy = (-0.012f + gravityY.coerceIn(-1f, 1f) * 0.036f)
        return sx to sy
    }

    internal const val VU_CARD_ASPECT = 1.18f
    internal const val PORTRAIT_VU_CARD_ASPECT = 1.50f

    fun computeSlotBoundsList(
        width: Float,
        height: Float,
        centerAlbumSpace: Boolean = false
    ): List<Pair<Rect, String>> {
        val isPortrait = height > width
        val minDim = min(width, height)
        val padX = width * when {
            isPortrait && centerAlbumSpace -> 0.025f
            !isPortrait && centerAlbumSpace -> 0.035f
            else -> 0.04f
        }
        val padY = height * if (isPortrait && centerAlbumSpace) 0.025f else 0.04f
        val headerSpace = minDim * 0.042f
        val gap = minDim * 0.034f

        return if (isPortrait && centerAlbumSpace) {
            val maxStackW = (width - padX * 2f).coerceAtLeast(100f)
            val availH = (height - headerSpace - padY).coerceAtLeast(180f)
            val innerGap = minDim * 0.026f
            val centerReserveH = min(maxStackW * 0.72f, availH * 0.34f).coerceAtLeast(64f)
            val perSlotH = ((availH - centerReserveH - innerGap * 2f) * 0.5f).coerceAtLeast(48f)
            val cardW = min(maxStackW, perSlotH * PORTRAIT_VU_CARD_ASPECT)
            val cardH = cardW / PORTRAIT_VU_CARD_ASPECT
            val left = (width - cardW) * 0.5f
            val actualCenterH = (availH - cardH * 2f - innerGap * 2f).coerceAtLeast(centerReserveH)
            val topOffset = headerSpace + ((availH - (cardH * 2f + actualCenterH + innerGap * 2f)) * 0.5f).coerceAtLeast(0f)
            val bottomTop = topOffset + cardH + innerGap + actualCenterH + innerGap
            listOf(
                Rect(left, topOffset, left + cardW, topOffset + cardH) to "L",
                Rect(left, bottomTop, left + cardW, bottomTop + cardH) to "R"
            )
        } else if (isPortrait) {
            val maxStackW = (width - padX * 2f).coerceAtLeast(100f)
            val availH = (height - headerSpace - padY - gap).coerceAtLeast(100f)
            val perSlotH = availH / 2f
            val cardW = min(maxStackW, perSlotH * VU_CARD_ASPECT)
            val cardH = cardW / VU_CARD_ASPECT
            val left = (width - cardW) * 0.5f
            val totalStackH = cardH * 2f + gap
            val topOffset = headerSpace + ((availH + gap - totalStackH) * 0.5f).coerceAtLeast(0f)
            listOf(
                Rect(left, topOffset, left + cardW, topOffset + cardH) to "L",
                Rect(left, topOffset + cardH + gap, left + cardW, topOffset + totalStackH) to "R"
            )
        } else if (centerAlbumSpace) {
            val availH = (height - headerSpace - padY).coerceAtLeast(90f)
            val innerGap = minDim * 0.025f
            val centerReserveW = width * 0.34f
            val perSlotW = ((width - padX * 2f - centerReserveW - innerGap * 2f) * 0.5f).coerceAtLeast(48f)
            val cardW = min(perSlotW, availH * VU_CARD_ASPECT)
            val cardH = cardW / VU_CARD_ASPECT
            val topOffset = headerSpace + ((availH - cardH) * 0.5f).coerceAtLeast(0f)
            listOf(
                Rect(padX, topOffset, padX + cardW, topOffset + cardH) to "L",
                Rect(width - padX - cardW, topOffset, width - padX, topOffset + cardH) to "R"
            )
        } else {
            val availW = (width - padX * 2f - gap).coerceAtLeast(120f)
            val perSlotW = availW / 2f
            val availH = (height - headerSpace - padY).coerceAtLeast(90f)
            val cardW = min(perSlotW, availH * VU_CARD_ASPECT)
            val cardH = cardW / VU_CARD_ASPECT
            val totalRowW = cardW * 2f + gap
            val startLeft = (width - totalRowW) * 0.5f
            val topOffset = headerSpace + ((availH - cardH) * 0.5f).coerceAtLeast(0f)
            listOf(
                Rect(startLeft, topOffset, startLeft + cardW, topOffset + cardH) to "L",
                Rect(startLeft + cardW + gap, topOffset, startLeft + totalRowW, topOffset + cardH) to "R"
            )
        }
    }

    /**
     * Computes the uncropped album artwork rectangle centered between the left and right
     * analog VU meters in both landscape (L | Art | R) and portrait (L / Art / R) modes.
     */
    fun computeTvCenterAlbumRect(
        width: Float,
        height: Float,
        artworkAspect: Float = 1.0f
    ): Rect {
        val isPortrait = height > width
        val minDim = min(width, height)
        val slots = computeSlotBoundsList(width, height, centerAlbumSpace = true)
        val firstSlot = slots.getOrNull(0)?.first ?: return Rect(0f, 0f, width, height)
        val secondSlot = slots.getOrNull(1)?.first ?: return Rect(0f, 0f, width, height)
        val safeAsp = artworkAspect.coerceIn(0.35f, 3.0f)

        val maxW: Float
        val maxH: Float
        val cx = width * 0.5f
        val cy: Float

        if (isPortrait) {
            val padX = width * 0.025f
            val innerGap = minDim * 0.026f
            maxW = (width - padX * 2f).coerceAtLeast(64f)
            maxH = (secondSlot.top - firstSlot.bottom - innerGap * 2f).coerceAtLeast(64f)
            cy = (firstSlot.bottom + secondSlot.top) * 0.5f
        } else {
            val headerSpace = minDim * 0.042f
            val padY = height * 0.04f
            val availH = (height - headerSpace - padY).coerceAtLeast(90f)
            val innerGap = minDim * 0.025f
            maxW = (secondSlot.left - firstSlot.right - innerGap * 2f).coerceAtLeast(64f)
            maxH = kotlin.math.max(firstSlot.height, availH * 0.62f).coerceAtMost(availH * 0.78f)
            cy = (firstSlot.top + firstSlot.bottom) * 0.5f
        }

        val artW: Float
        val artH: Float
        if (maxW / maxH > safeAsp) {
            artH = maxH
            artW = maxH * safeAsp
        } else {
            artW = maxW
            artH = maxW / safeAsp
        }
        return Rect(cx - artW * 0.5f, cy - artH * 0.5f, cx + artW * 0.5f, cy + artH * 0.5f)
    }

    /**
     * Scales (widthPx, heightPx) uniformly so the longest side never exceeds [maxDim]
     * while preserving the exact viewport aspect ratio.
     */
    internal fun computeAspectPreservingBitmapSize(
        widthPx: Int,
        heightPx: Int,
        maxDim: Int = 1600
    ): Pair<Int, Int> {
        val safeW = widthPx.coerceAtLeast(128)
        val safeH = heightPx.coerceAtLeast(128)
        val longest = kotlin.math.max(safeW, safeH)
        if (longest <= maxDim) return safeW to safeH
        val scale = maxDim.toFloat() / longest.toFloat()
        val w = kotlin.math.round(safeW * scale).toInt().coerceIn(128, maxDim)
        val h = kotlin.math.round(safeH * scale).toInt().coerceIn(128, maxDim)
        return w to h
    }

    /**
     * Renders the crisp static dial plate (without animated needle/dB value) into a Bitmap
     * so OpenGL ES 3.0 can tilt it in 3D perspective with live GPU shadows and Gaussian bloom.
     */
    fun rasterizeAnalogDialPlateBitmap(
        style: VisualizerStyle,
        widthPx: Int,
        heightPx: Int,
        isTrueStereo: Boolean,
        densityScale: Float,
        artVisibility: Float = 0.40f,
        centerAlbumSpace: Boolean = false
    ): Bitmap {
        val (w, h) = computeAspectPreservingBitmapSize(widthPx, heightPx, maxDim = 1600)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val composeCanvas = ComposeCanvas(bmp.asImageBitmap())
        val drawScope = CanvasDrawScope()

        drawScope.draw(
            density = Density(densityScale.coerceIn(1f, 4f)),
            layoutDirection = LayoutDirection.Ltr,
            canvas = composeCanvas,
            size = Size(w.toFloat(), h.toFloat())
        ) {
            val dummyFrame = AudioAnalysisFrame(isTrueStereo = isTrueStereo)
            val slots = computeSlotBoundsList(size.width, size.height, centerAlbumSpace = centerAlbumSpace)
            when (style) {
                VisualizerStyle.VFD_STEREO_VU -> {
                    drawVfdBackgroundAndHeader(
                        dummyFrame.isTrueStereo,
                        isGlowPass = false,
                        firstSlotBounds = slots.firstOrNull()?.first,
                        artVisibility = artVisibility
                    )
                    slots.forEach { (bounds, _) ->
                        drawVfdDialFaceOnly(bounds)
                    }
                }
                VisualizerStyle.GOLD_WATTS_VU -> {
                    drawGoldWattsBackgroundAndHeader(
                        dummyFrame.isTrueStereo,
                        isGlowPass = false,
                        firstSlotBounds = slots.firstOrNull()?.first,
                        artVisibility = artVisibility
                    )
                    slots.forEach { (bounds, _) ->
                        drawGoldWattsDialFaceOnly(bounds)
                    }
                }
                else -> Unit
            }
        }
        return bmp
    }
}
