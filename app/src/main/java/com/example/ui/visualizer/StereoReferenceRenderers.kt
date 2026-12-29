package com.example.ui.visualizer

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.model.AudioAnalysisFrame
import com.example.model.VisualizerStyle
import kotlin.math.floor
import kotlin.math.min

private object StereoRefPaints {
    val neonChannelVert = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        letterSpacing = 0.42f
    }
    val dbSmall = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    val vfdScale = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val vfdFooter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.08f
    }
}

internal data class NeonDotsLayout(
    val leftCx: Float,
    val rightCx: Float,
    val colOffset: Float,
    val topY: Float,
    val bottomY: Float,
    val colHeight: Float,
    val maxDotR: Float,
    val artMaxW: Float,
    val artMaxH: Float,
    val isPortrait: Boolean
)

/**
 * Shared layout math for Neon Dots Stereo (style 18) so Canvas dots, labels, centered album
 * artwork (GL & Canvas), and smoke obstacles align cleanly without overlapping.
 */
internal fun computeNeonDotsLayout(width: Float, height: Float): NeonDotsLayout {
    val safeW = width.coerceAtLeast(1f)
    val safeH = height.coerceAtLeast(1f)
    val minDim = min(safeW, safeH)
    val isPortrait = safeH > safeW
    val colHeight = safeH * 0.72f
    val topY = safeH * 0.135f
    val bottomY = topY + colHeight
    val colOffset: Float
    val maxDotR: Float
    val artMaxW: Float
    val artMaxH: Float
    if (isPortrait) {
        colOffset = safeW * 0.42f
        maxDotR = (minDim * 0.021f).coerceIn(4.0f, 13.0f)
        val dotClearance = maxOf(maxDotR * 1.9f, minDim * 0.044f)
        artMaxW = (colOffset - dotClearance).coerceAtLeast(safeW * 0.24f) * 2f
        artMaxH = safeH * 0.66f
    } else {
        val artSlotHalfW = min(safeH * 0.36f, safeW * 0.28f)
        maxDotR = (minDim * 0.024f).coerceIn(4.5f, 13.5f)
        colOffset = (artSlotHalfW + (minDim * 0.085f).coerceIn(26f, 80f)).coerceAtMost(safeW * 0.44f)
        artMaxW = artSlotHalfW * 2f
        artMaxH = safeH * 0.72f
    }
    return NeonDotsLayout(
        leftCx = safeW * 0.5f - colOffset,
        rightCx = safeW * 0.5f + colOffset,
        colOffset = colOffset,
        topY = topY,
        bottomY = bottomY,
        colHeight = colHeight,
        maxDotR = maxDotR,
        artMaxW = artMaxW,
        artMaxH = artMaxH,
        isPortrait = isPortrait
    )
}

internal fun computeNeonDotsArtRect(
    width: Float,
    height: Float,
    artworkAspect: Float
): androidx.compose.ui.geometry.Rect {
    val layout = computeNeonDotsLayout(width, height)
    val safeAspect = artworkAspect.coerceIn(0.4f, 2.5f)
    val boxAspect = layout.artMaxW / layout.artMaxH.coerceAtLeast(1f)
    val drawW: Float
    val drawH: Float
    if (safeAspect >= boxAspect) {
        drawW = layout.artMaxW
        drawH = drawW / safeAspect
    } else {
        drawH = layout.artMaxH
        drawW = drawH * safeAspect
    }
    val left = (width - drawW) * 0.5f
    val top = (height - drawH) * 0.5f
    return androidx.compose.ui.geometry.Rect(left, top, left + drawW, top + drawH)
}

internal fun fitRectCenteredInBox(
    boxLeft: Float,
    boxTop: Float,
    boxRight: Float,
    boxBottom: Float,
    artworkAspect: Float
): androidx.compose.ui.geometry.Rect {
    val boxW = (boxRight - boxLeft).coerceAtLeast(1f)
    val boxH = (boxBottom - boxTop).coerceAtLeast(1f)
    val safeAspect = artworkAspect.coerceIn(0.4f, 2.5f)
    val boxAspect = boxW / boxH
    val drawW: Float
    val drawH: Float
    if (safeAspect >= boxAspect) {
        drawW = boxW
        drawH = drawW / safeAspect
    } else {
        drawH = boxH
        drawW = drawH * safeAspect
    }
    val left = boxLeft + (boxW - drawW) * 0.5f
    val top = boxTop + (boxH - drawH) * 0.5f
    return androidx.compose.ui.geometry.Rect(left, top, left + drawW, top + drawH)
}

internal data class WinampPeakLayout(
    val artLeft: Float,
    val artTop: Float,
    val artRight: Float,
    val artBottom: Float,
    val meterLeft: Float,
    val meterTop: Float,
    val meterRight: Float,
    val meterBottom: Float,
    val isPortrait: Boolean
)

/**
 * Splits the stage cleanly so album artwork occupies 1/3 and the 2000s Peak Meter occupies
 * the remaining 2/3 with an explicit gap so the two never collide.
 */
internal fun computeWinampPeakLayout(width: Float, height: Float): WinampPeakLayout {
    val safeW = width.coerceAtLeast(1f)
    val safeH = height.coerceAtLeast(1f)
    val minDim = min(safeW, safeH)
    val isPortrait = safeH > safeW
    val pad = minDim * 0.03f
    val gap = minDim * 0.03f
    return if (isPortrait) {
        val splitY = safeH * 0.50f
        WinampPeakLayout(
            artLeft = pad,
            artTop = pad,
            artRight = (safeW - pad).coerceAtLeast(pad + 1f),
            artBottom = (splitY - gap * 0.5f).coerceAtLeast(pad + 1f),
            meterLeft = pad,
            meterTop = (splitY + gap * 0.5f).coerceAtMost(safeH - 2f),
            meterRight = (safeW - pad).coerceAtLeast(pad + 1f),
            meterBottom = (safeH - pad).coerceAtLeast(splitY + gap * 0.5f + 1f),
            isPortrait = true
        )
    } else {
        val splitX = safeW / 3f
        WinampPeakLayout(
            artLeft = pad,
            artTop = pad,
            artRight = (splitX - gap * 0.5f).coerceAtLeast(pad + 1f),
            artBottom = (safeH - pad).coerceAtLeast(pad + 1f),
            meterLeft = (splitX + gap * 0.5f).coerceAtMost(safeW - 2f),
            meterTop = safeH * 0.07f,
            meterRight = (safeW - pad).coerceAtLeast(splitX + gap * 0.5f + 1f),
            meterBottom = safeH * 0.93f,
            isPortrait = false
        )
    }
}

internal fun computeWinampPeakArtRect(
    width: Float,
    height: Float,
    artworkAspect: Float
): androidx.compose.ui.geometry.Rect {
    val layout = computeWinampPeakLayout(width, height)
    return fitRectCenteredInBox(
        boxLeft = layout.artLeft,
        boxTop = layout.artTop,
        boxRight = layout.artRight,
        boxBottom = layout.artBottom,
        artworkAspect = artworkAspect
    )
}

/**
 * Centered artwork slot for 3D orbiting visualizers (Constellation & Chroma Plasma) where
 * objects sweep both behind and in front of the album cover.
 */
internal fun computeOrbitCenterArtRect(
    width: Float,
    height: Float,
    artworkAspect: Float
): androidx.compose.ui.geometry.Rect {
    val safeW = width.coerceAtLeast(1f)
    val safeH = height.coerceAtLeast(1f)
    val isPortrait = safeH > safeW
    val boxW = if (isPortrait) safeW * 0.56f else min(safeH * 0.52f, safeW * 0.34f)
    val boxH = if (isPortrait) min(safeW * 0.56f, safeH * 0.42f) else safeH * 0.52f
    val left = (safeW - boxW) * 0.5f
    val top = (safeH - boxH) * 0.5f
    return fitRectCenteredInBox(left, top, left + boxW, top + boxH, artworkAspect)
}

/**
 * Tracks up to 3 overlapping expanding CRT kick explosion rings so each detected beat
 * starts as a small ring and expands/explodes outward while fading out.
 */
internal class CrtKickRingState {
    private val progress = FloatArray(3) { 1f }
    private val strength = FloatArray(3) { 0f }
    val radii = FloatArray(3) { 0f }
    val alphas = FloatArray(3) { 0f }
    private var nextSlot = 0
    private var lastKickCount = -1
    private var prevKick = 0f
    private var sinceLastTriggerSec = 10f
    private var lastStepNs = 0L

    fun reset() {
        for (i in 0..2) {
            progress[i] = 1f
            strength[i] = 0f
            radii[i] = 0f
            alphas[i] = 0f
        }
        nextSlot = 0
        lastKickCount = -1
        prevKick = 0f
        sinceLastTriggerSec = 10f
        lastStepNs = 0L
    }

    fun resolveCanvasDtSec(nowNs: Long): Float? {
        if (lastStepNs == 0L) {
            lastStepNs = nowNs
            return 1f / 60f
        }
        val deltaNs = nowNs - lastStepNs
        if (deltaNs in 0L until 2_000_000L) return null
        lastStepNs = nowNs
        return (deltaNs / 1_000_000_000f).coerceIn(0.002f, 0.35f)
    }

    fun step(kick: Float, kickCount: Int, dtSec: Float) {
        val dt = dtSec.coerceIn(0.001f, 0.35f)
        val clampedKick = kick.coerceIn(0f, 1f)
        sinceLastTriggerSec += dt

        val countTriggered = lastKickCount != -1 && kickCount != lastKickCount
        val edgeTriggered = clampedKick >= 0.28f && prevKick < 0.28f && sinceLastTriggerSec >= 0.14f
        if (countTriggered || edgeTriggered) {
            progress[nextSlot] = 0f
            strength[nextSlot] = clampedKick.coerceIn(0.65f, 1f)
            nextSlot = (nextSlot + 1) % 3
            sinceLastTriggerSec = 0f
        }
        lastKickCount = kickCount
        prevKick = clampedKick

        val durationSec = 0.44f
        for (i in 0..2) {
            val p = progress[i]
            if (p < 1f) {
                val np = (p + dt / durationSec).coerceIn(0f, 1f)
                progress[i] = np
                if (np >= 1f) {
                    radii[i] = 0f
                    alphas[i] = 0f
                } else {
                    val inv = 1f - np
                    val eased = 1f - inv * inv
                    // Start small (0.03) and expand/explode outward (0.57)
                    radii[i] = 0.03f + eased * 0.54f
                    alphas[i] = strength[i] * inv * (0.45f + 0.55f * inv)
                }
            } else {
                radii[i] = 0f
                alphas[i] = 0f
            }
        }
    }
}

internal data class StereoVertLayout(
    val leftX: Float,
    val rightX: Float,
    val leftBarXs: FloatArray,
    val rightBarXs: FloatArray,
    val barGap: Float,
    val clusterLeftEdge: Float,
    val clusterRightEdge: Float,
    val clusterWidth: Float,
    val leftLabelX: Float,
    val rightLabelX: Float,
    val colWidth: Float,
    val meterTop: Float,
    val meterHeight: Float,
    val bezelPad: Float,
    val artLeft: Float,
    val artTop: Float,
    val artRight: Float,
    val artBottom: Float,
    val isPortrait: Boolean
)

/**
 * Shared height-relative layout for Stereo LED Vertical (style 11) so GL, Canvas, centered
 * artwork, and smoke obstacles match identically with symmetrical 3-bar clusters
 * ([L, K, S] | Album Art | [S, K, R]) flanking the album image at half column width.
 */
internal fun computeStereoVertLayout(width: Float, height: Float): StereoVertLayout {
    val safeW = width.coerceAtLeast(1f)
    val safeH = height.coerceAtLeast(1f)
    val aspect = safeW / safeH
    val minDimH = min(aspect, 1.0f)
    val isPortrait = aspect < 1.0f

    val halfH = if (isPortrait) 0.31f else 0.34f
    val colW = if (isPortrait) aspect * 0.044f else minDimH * 0.0425f
    val barGap = colW * 0.28f
    val clusterW = colW * 3f + barGap * 2f
    val bezelPad = colW * 0.36f
    val clusterHalfW = clusterW * 0.5f + bezelPad
    val innerGap = minDimH * 0.028f
    val labelMargin = if (isPortrait) aspect * 0.068f else minDimH * 0.055f

    val clusterCenterOffset = if (isPortrait) {
        aspect * 0.5f - labelMargin - clusterHalfW
    } else {
        val artSlotHalfW = min(0.34f, aspect * 0.26f)
        min(
            artSlotHalfW + innerGap + clusterHalfW,
            aspect * 0.5f - labelMargin - clusterHalfW
        )
    }
    val artHalfW = if (isPortrait) {
        (clusterCenterOffset - clusterHalfW - innerGap).coerceAtLeast(aspect * 0.08f)
    } else {
        min(
            min(0.34f, aspect * 0.26f),
            (clusterCenterOffset - clusterHalfW - innerGap).coerceAtLeast(aspect * 0.08f)
        )
    }

    val colWidthPx = colW * safeH
    val barGapPx = barGap * safeH
    val clusterWidthPx = clusterW * safeH
    val bezelPadPx = bezelPad * safeH
    val meterHeightPx = halfH * 2f * safeH
    val meterTopPx = (safeH - meterHeightPx) * 0.5f
    val leftClusterCenterX = safeW * 0.5f - clusterCenterOffset * safeH
    val rightClusterCenterX = safeW * 0.5f + clusterCenterOffset * safeH
    val leftClusterStart = leftClusterCenterX - clusterWidthPx * 0.5f
    val rightClusterStart = rightClusterCenterX - clusterWidthPx * 0.5f
    val step = colWidthPx + barGapPx
    val leftBarXs = FloatArray(3) { i -> leftClusterStart + i * step }
    val rightBarXs = FloatArray(3) { i -> rightClusterStart + i * step }
    val artHalfWPx = artHalfW * safeH
    val leftOuterBezelX = leftClusterStart - bezelPadPx
    val rightOuterBezelX = rightClusterStart + clusterWidthPx + bezelPadPx
    val leftLabelX = (leftOuterBezelX * 0.5f).coerceAtLeast(safeW * 0.025f)
    val rightLabelX = ((rightOuterBezelX + safeW) * 0.5f).coerceAtMost(safeW * 0.975f)
    return StereoVertLayout(
        leftX = leftBarXs[0],
        rightX = rightBarXs[2],
        leftBarXs = leftBarXs,
        rightBarXs = rightBarXs,
        barGap = barGapPx,
        clusterLeftEdge = leftClusterStart,
        clusterRightEdge = rightClusterStart,
        clusterWidth = clusterWidthPx,
        leftLabelX = leftLabelX,
        rightLabelX = rightLabelX,
        colWidth = colWidthPx,
        meterTop = meterTopPx,
        meterHeight = meterHeightPx,
        bezelPad = bezelPadPx,
        artLeft = safeW * 0.5f - artHalfWPx,
        artTop = meterTopPx,
        artRight = safeW * 0.5f + artHalfWPx,
        artBottom = meterTopPx + meterHeightPx,
        isPortrait = isPortrait
    )
}

internal fun computeStereoVertArtRect(
    width: Float,
    height: Float,
    artworkAspect: Float
): androidx.compose.ui.geometry.Rect {
    val l = computeStereoVertLayout(width, height)
    return fitRectCenteredInBox(l.artLeft, l.artTop, l.artRight, l.artBottom, artworkAspect)
}

internal data class StereoHorizLayout(
    val meterLeft: Float,
    val meterWidth: Float,
    val topRowY: Float,
    val bottomRowY: Float,
    val rowHeight: Float,
    val bezelPad: Float,
    val artLeft: Float,
    val artTop: Float,
    val artRight: Float,
    val artBottom: Float,
    val isPortrait: Boolean
)

/**
 * Shared height-relative layout for Stereo LED Horizontal (style 12) placing the L bar above
 * and the R bar below the centered album artwork.
 */
internal fun computeStereoHorizLayout(width: Float, height: Float): StereoHorizLayout {
    val safeW = width.coerceAtLeast(1f)
    val safeH = height.coerceAtLeast(1f)
    val aspect = safeW / safeH
    val isPortrait = aspect < 1.0f

    val meterW = if (isPortrait) aspect * 0.82f else min(aspect * 0.72f, 1.35f)
    val rowH = if (isPortrait) aspect * 0.0525f else 0.037f
    val bezelPad = rowH * 0.28f
    val innerGap = if (isPortrait) aspect * 0.032f else 0.026f
    val edgeMargin = 0.024f
    val rowCenterOffset = (0.5f - edgeMargin - bezelPad - rowH * 0.5f).coerceAtLeast(0.18f)
    val artHalfH = (rowCenterOffset - rowH * 0.5f - bezelPad - innerGap).coerceAtLeast(0.12f)
    val artHalfW = if (isPortrait) aspect * 0.47f else min(aspect * 0.46f, artHalfH * 1.45f)

    val meterWidthPx = meterW * safeH
    val rowHeightPx = rowH * safeH
    val bezelPadPx = bezelPad * safeH
    val topCenterY = safeH * (0.5f - rowCenterOffset)
    val bottomCenterY = safeH * (0.5f + rowCenterOffset)
    val artHalfWPx = artHalfW * safeH
    val artHalfHPx = artHalfH * safeH
    return StereoHorizLayout(
        meterLeft = (safeW - meterWidthPx) * 0.5f,
        meterWidth = meterWidthPx,
        topRowY = topCenterY - rowHeightPx * 0.5f,
        bottomRowY = bottomCenterY - rowHeightPx * 0.5f,
        rowHeight = rowHeightPx,
        bezelPad = bezelPadPx,
        artLeft = safeW * 0.5f - artHalfWPx,
        artTop = safeH * 0.5f - artHalfHPx,
        artRight = safeW * 0.5f + artHalfWPx,
        artBottom = safeH * 0.5f + artHalfHPx,
        isPortrait = isPortrait
    )
}

internal fun computeStereoHorizArtRect(
    width: Float,
    height: Float,
    artworkAspect: Float
): androidx.compose.ui.geometry.Rect {
    val l = computeStereoHorizLayout(width, height)
    return fitRectCenteredInBox(l.artLeft, l.artTop, l.artRight, l.artBottom, artworkAspect)
}

/**
 * Portrait split rect for Volt Planet (style 24): album artwork fills the top 50%,
 * planet renders strictly in the bottom 50%. In landscape, artwork fits centered full-screen.
 */
internal fun computeElectricPlanetArtRect(
    width: Float,
    height: Float,
    artworkAspect: Float
): androidx.compose.ui.geometry.Rect {
    val safeW = width.coerceAtLeast(1f)
    val safeH = height.coerceAtLeast(1f)
    val isPortrait = safeH > safeW
    return if (isPortrait) {
        val pad = min(safeW, safeH) * 0.03f
        fitRectCenteredInBox(
            boxLeft = pad,
            boxTop = pad,
            boxRight = (safeW - pad).coerceAtLeast(pad + 1f),
            boxBottom = (safeH * 0.50f - pad * 0.5f).coerceAtLeast(pad + 1f),
            artworkAspect = artworkAspect
        )
    } else {
        fitRectCenteredInBox(0f, 0f, safeW, safeH, artworkAspect)
    }
}

/**
 * Landscape split rect for Blue Shift Pills (style 23): keeps centered album artwork clear
 * while splitting the pills cleanly onto the left and right sides.
 */
internal fun computeBlueShiftArtRect(
    width: Float,
    height: Float,
    artworkAspect: Float
): androidx.compose.ui.geometry.Rect {
    val safeW = width.coerceAtLeast(1f)
    val safeH = height.coerceAtLeast(1f)
    val isLandscape = safeW > safeH * 1.02f
    return if (isLandscape) {
        val boxW = min(safeW * 0.42f, safeH * 0.88f)
        val boxH = safeH * 0.88f
        fitRectCenteredInBox(
            boxLeft = (safeW - boxW) * 0.5f,
            boxTop = (safeH - boxH) * 0.5f,
            boxRight = (safeW + boxW) * 0.5f,
            boxBottom = (safeH + boxH) * 0.5f,
            artworkAspect = artworkAspect
        )
    } else {
        fitRectCenteredInBox(0f, 0f, safeW, safeH, artworkAspect)
    }
}

internal data class TapeDeckLayout(
    val meterLeft: Float,
    val meterWidth: Float,
    val topBarY: Float,
    val bottomBarY: Float,
    val cellHeight: Float,
    val rowGap: Float,
    val scaleBaselineY: Float,
    val footerBaselineY: Float,
    val artLeft: Float,
    val artTop: Float,
    val artRight: Float,
    val artBottom: Float,
    val isPortrait: Boolean
)

/**
 * Shared height-relative layout for Tape Deck VFD (style 19) positioning the twin fluorescent
 * rows, -40..+10 dB scale, and footer cleanly at the bottom below the centered album artwork.
 */
internal fun computeTapeDeckLayout(width: Float, height: Float): TapeDeckLayout {
    val safeW = width.coerceAtLeast(1f)
    val safeH = height.coerceAtLeast(1f)
    val aspect = safeW / safeH
    val isPortrait = aspect < 1.0f

    val meterW = min(aspect * 0.86f, 2.5f).coerceAtLeast(0.28f)
    val cellH = if (isPortrait) aspect * 0.068f else 0.048f
    val rowGap = cellH * 0.68f
    val scaleBand = cellH * 1.15f
    val footerBand = cellH * 1.40f
    val bottomMargin = if (isPortrait) 0.055f else 0.045f

    val bottomBarBottom = 1.0f - bottomMargin - footerBand
    val bottomBarTop = bottomBarBottom - cellH
    val topBarBottom = bottomBarTop - rowGap
    val topBarTop = topBarBottom - cellH
    val clusterTop = topBarTop - scaleBand

    val topMargin = if (isPortrait) 0.065f else 0.050f
    val artGap = if (isPortrait) 0.025f else 0.028f
    val artBottomFrac = (clusterTop - artGap).coerceAtLeast(topMargin + 0.16f)

    val meterWidthPx = meterW * safeH
    val cellHPx = cellH * safeH
    val rowGapPx = rowGap * safeH
    val topBarYPx = topBarTop * safeH
    val bottomBarYPx = bottomBarTop * safeH
    return TapeDeckLayout(
        meterLeft = (safeW - meterWidthPx) * 0.5f,
        meterWidth = meterWidthPx,
        topBarY = topBarYPx,
        bottomBarY = bottomBarYPx,
        cellHeight = cellHPx,
        rowGap = rowGapPx,
        scaleBaselineY = topBarYPx - cellHPx * 0.36f,
        footerBaselineY = bottomBarYPx + cellHPx + cellHPx * 1.15f,
        artLeft = safeW * 0.08f,
        artTop = topMargin * safeH,
        artRight = safeW * 0.92f,
        artBottom = artBottomFrac * safeH,
        isPortrait = isPortrait
    )
}

internal fun computeTapeDeckArtRect(
    width: Float,
    height: Float,
    artworkAspect: Float
): androidx.compose.ui.geometry.Rect {
    val l = computeTapeDeckLayout(width, height)
    return fitRectCenteredInBox(l.artLeft, l.artTop, l.artRight, l.artBottom, artworkAspect)
}

/**
 * Style 18: Twin vertical tapered Neon Dotted Bars (Teal/Cyan L, Amber/Gold R)
 * matching reference image 1 on pure black background.
 */
internal fun DrawScope.drawStereoNeonDots(
    frame: AudioAnalysisFrame,
    peaks: FloatArray,
    intensity: Float,
    isGlowPass: Boolean,
    glow: Float,
    gravityX: Float = 0f,
    gravityY: Float = 0f,
    stereo3dEnabled: Boolean = true,
    dtSec: Float = 1f / 60f,
    ballistics: StereoMeterBallistics? = null,
    artVisibility: Float = 0.40f
) {
    val stereo = updateStereoPeakState(frame, peaks, intensity, isGlowPass, dtSec, ballistics)
    if (!isGlowPass) {
        val bgAlpha = if (artVisibility <= 0.005f) 1f else ((1f - artVisibility.coerceIn(0f, 1f)) * 0.28f)
        if (bgAlpha > 0.005f) {
            drawRect(color = Color.Black.copy(alpha = bgAlpha))
        }
    }

    val minDim = min(size.width, size.height)
    val dotCount = 20
    val layout = computeNeonDotsLayout(size.width, size.height)
    val colHeight = layout.colHeight
    val bottomY = layout.bottomY
    val maxDotR = layout.maxDotR

    val levels = floatArrayOf(stereo.left, stereo.right)
    val peakVals = floatArrayOf(stereo.leftPeak, stereo.rightPeak)
    // 50% darker physical LED colors
    val activeColors = arrayOf(Color(0xFF0E7754), Color(0xFF805716))
    val offColors = arrayOf(Color(0xFF07251C), Color(0xFF2D1D06))
    val bezelRimColors = arrayOf(Color(0xFF0B1C16), Color(0xFF211709))
    val colX = floatArrayOf(layout.leftCx, layout.rightCx)

    val parallaxX = if (stereo3dEnabled) gravityX.coerceIn(-1f, 1f) * minDim * 0.012f else 0f
    val parallaxY = if (stereo3dEnabled) -gravityY.coerceIn(-1f, 1f) * minDim * 0.012f else 0f

    for (ch in 0..1) {
        val cx = colX[ch] + parallaxX
        val activeCol = activeColors[ch]
        val offCol = offColors[ch]
        val rimCol = bezelRimColors[ch]

        val litExact = levels[ch].coerceIn(0f, 1f) * dotCount
        val fullLit = floor(litExact).toInt().coerceIn(0, dotCount)
        val frac = (litExact - fullLit).coerceIn(0f, 1f)
        val smoothFrac = frac * frac * (3f - 2f * frac)
        val pk = peakVals[ch].coerceIn(0f, 1f)
        val pkIdx = (pk * (dotCount - 1)).toInt().coerceIn(0, dotCount - 1)
        val hasPk = pk > 0.015f

        for (i in 0 until dotCount) {
            val t = i / (dotCount - 1f)
            val cy = bottomY - t * colHeight + parallaxY
            val radius = maxDotR * (0.34f + 0.66f * t)
            val fillBright = when {
                i < fullLit -> 1f
                i == fullLit -> smoothFrac
                else -> 0f
            }
            val pkBright = if (hasPk && i == pkIdx) ((pk - 0.015f) / 0.06f).coerceIn(0f, 1f) else 0f
            val bright = maxOf(fillBright, pkBright)
            val center = Offset(cx, cy)

            if (isGlowPass) {
                if (bright <= 0.04f) continue
                // Tiny tight glow around each lit LED
                val haloR = radius * (1.55f + glow * 0.35f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            activeCol.copy(alpha = (0.42f * bright).coerceIn(0f, 0.55f)),
                            activeCol.copy(alpha = (0.14f * bright).coerceIn(0f, 0.28f)),
                            Color.Transparent
                        ),
                        center = center,
                        radius = haloR
                    ),
                    radius = haloR,
                    center = center
                )
            } else {
                // Dark outer recessed socket bezel giving each LED a physical 3D housing
                drawCircle(
                    color = Color.Black.copy(alpha = 0.65f),
                    radius = radius * 1.18f,
                    center = Offset(cx + radius * 0.08f, cy + radius * 0.12f)
                )
                drawCircle(
                    color = rimCol.copy(alpha = 0.92f),
                    radius = radius * 1.10f,
                    center = center
                )

                val highlightCenter = Offset(cx - radius * 0.30f, cy - radius * 0.32f)
                if (bright > 0.04f) {
                    // Subtle tight glow halo immediately around each lit LED bulb
                    val outerHaloR = radius * (1.42f + glow * 0.25f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                activeCol.copy(alpha = (0.36f * bright).coerceIn(0f, 0.50f)),
                                activeCol.copy(alpha = (0.09f * bright).coerceIn(0f, 0.20f)),
                                Color.Transparent
                            ),
                            center = center,
                            radius = outerHaloR
                        ),
                        radius = outerHaloR,
                        center = center
                    )
                    // 3D domed LED bulb body with offset upper-left specular highlight
                    val bulbBase = lerp(offCol, activeCol, bright)
                    val bulbShadow = bulbBase.copy(
                        red = bulbBase.red * 0.36f,
                        green = bulbBase.green * 0.36f,
                        blue = bulbBase.blue * 0.36f,
                        alpha = 1f
                    )
                    val bulbSpec = lerp(activeCol, Color.White, 0.68f * bright)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(bulbSpec, bulbBase, bulbShadow),
                            center = highlightCenter,
                            radius = radius * 1.25f
                        ),
                        radius = radius,
                        center = center
                    )
                    // Crisp tiny glossy dome highlight dot
                    drawCircle(
                        color = Color.White.copy(alpha = 0.55f * bright),
                        radius = radius * 0.26f,
                        center = highlightCenter
                    )
                } else {
                    // Unlit 3D concave/domed LED lens
                    val offShadow = offCol.copy(
                        red = offCol.red * 0.40f,
                        green = offCol.green * 0.40f,
                        blue = offCol.blue * 0.40f,
                        alpha = 0.85f
                    )
                    val offSpec = lerp(offCol, Color.White, 0.16f).copy(alpha = 0.72f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(offSpec, offCol.copy(alpha = 0.78f), offShadow),
                            center = highlightCenter,
                            radius = radius * 1.25f
                        ),
                        radius = radius,
                        center = center
                    )
                }
            }
        }
    }

    if (!isGlowPass) {
        drawNeonDotsStaticLabels(
            width = size.width,
            height = size.height,
            leftDb = stereo.leftDb,
            rightDb = stereo.rightDb,
            drawDbReadout = true
        )
    }
}

internal fun DrawScope.drawNeonDotsStaticLabels(
    width: Float,
    height: Float,
    leftDb: Float = -60f,
    rightDb: Float = -60f,
    drawDbReadout: Boolean = false
) {
    val minDim = min(width, height)
    val layout = computeNeonDotsLayout(width, height)
    val colHeight = layout.colHeight
    val topY = layout.topY
    val bottomY = layout.bottomY
    val maxDotR = layout.maxDotR

    val labelOffset = (maxDotR * 2.55f).coerceIn(14f, 34f)
    val midY = topY + colHeight * 0.5f
    val vertPaint = StereoRefPaints.neonChannelVert
    vertPaint.textSize = (minDim * 0.025f).coerceIn(10f, 18f)

    val colX = floatArrayOf(layout.leftCx, layout.rightCx)
    val channelWords = arrayOf("LEFT", "RIGHT")
    val labelColors = intArrayOf(
        android.graphics.Color.argb(215, 42, 224, 168),
        android.graphics.Color.argb(215, 240, 174, 62)
    )
    val dbs = floatArrayOf(leftDb, rightDb)

    for (ch in 0..1) {
        vertPaint.color = labelColors[ch]
        if (layout.isPortrait) {
            // In portrait, place short horizontal L/R labels cleanly above each flanking column
            val shortLabel = if (ch == 0) "L" else "R"
            drawContext.canvas.nativeCanvas.drawText(
                shortLabel,
                colX[ch],
                (topY - maxDotR * 1.45f).coerceAtLeast(vertPaint.textSize + 4f),
                vertPaint
            )
        } else {
            // In landscape, place vertical labels along the outer side of each column away from artwork
            val textX = if (ch == 0) colX[ch] - labelOffset else colX[ch] + labelOffset
            val deg = if (ch == 0) -90f else 90f
            rotate(degrees = deg, pivot = Offset(textX, midY)) {
                drawContext.canvas.nativeCanvas.drawText(
                    channelWords[ch],
                    textX,
                    midY + vertPaint.textSize * 0.35f,
                    vertPaint
                )
            }
        }
        if (drawDbReadout) {
            val dbPaint = StereoRefPaints.dbSmall
            dbPaint.color = labelColors[ch]
            dbPaint.textSize = (minDim * 0.026f).coerceIn(11f, 18f)
            drawContext.canvas.nativeCanvas.drawText(
                formatDbReadout(dbs[ch]),
                colX[ch],
                bottomY + dbPaint.textSize * 1.6f,
                dbPaint
            )
        }
    }
}

/**
 * Style 19: Vintage Cassette Tape Deck Fluorescent VFD Twin Peak Meter (-40 .. +10 dB)
 * matching reference image 2 on pure black background.
 */
internal fun DrawScope.drawStereoVfdTapeDeck(
    frame: AudioAnalysisFrame,
    peaks: FloatArray,
    intensity: Float,
    isGlowPass: Boolean,
    glow: Float,
    gravityX: Float = 0f,
    gravityY: Float = 0f,
    stereo3dEnabled: Boolean = true,
    dtSec: Float = 1f / 60f,
    ballistics: StereoMeterBallistics? = null,
    artVisibility: Float = 0.40f
) {
    val stereo = updateStereoPeakState(frame, peaks, intensity, isGlowPass, dtSec, ballistics)
    if (!isGlowPass) {
        val bgAlpha = if (artVisibility <= 0.005f) 1f else ((1f - artVisibility.coerceIn(0f, 1f)) * 0.28f)
        if (bgAlpha > 0.005f) {
            drawRect(color = Color.Black.copy(alpha = bgAlpha))
        }
    }

    val layout = computeTapeDeckLayout(size.width, size.height)
    val segCount = 24
    val redStartIdx = 19 // Cells 19..23 correspond to 0, +1, +3, +5, +10 dB

    val meterW = layout.meterWidth
    val meterLeft = layout.meterLeft
    val cellGap = (meterW * 0.0085f).coerceIn(1.5f, 6f)
    val cellW = (meterW - cellGap * (segCount - 1)) / segCount
    val cellH = layout.cellHeight
    val topBarY = layout.topBarY
    val bottomBarY = layout.bottomBarY

    // Darker, natural vintage fluorescent VFD palette
    val cyanLit = Color(0xFF2896AA)
    val cyanOff = Color(0xFF030C10).copy(alpha = 0.58f)
    val redLit = Color(0xFFB51B12)
    val redOff = Color(0xFF170303).copy(alpha = 0.58f)
    val corner = CornerRadius((cellW * 0.14f).coerceIn(1.5f, 4f))

    val levels = floatArrayOf(stereo.left, stereo.right)
    val peakVals = floatArrayOf(stereo.leftPeak, stereo.rightPeak)
    val rowYs = floatArrayOf(topBarY, bottomBarY)

    for (ch in 0..1) {
        val y = rowYs[ch]
        val lvl = levels[ch].coerceIn(0f, 1f)
        val pk = peakVals[ch].coerceIn(0f, 1f)
        val litExact = lvl * segCount
        val fullLit = floor(litExact).toInt().coerceIn(0, segCount)
        val rawFrac = (litExact - fullLit).coerceIn(0f, 1f)
        val smoothFrac = rawFrac * rawFrac * (3f - 2f * rawFrac)
        val pkSeg = (pk * (segCount - 1)).toInt().coerceIn(0, segCount - 1)
        val hasPk = pk > 0.015f

        for (s in 0 until segCount) {
            val x = meterLeft + s * (cellW + cellGap)
            val isRed = s >= redStartIdx
            val fillBright = when {
                s < fullLit -> 1f
                s == fullLit -> smoothFrac
                else -> 0f
            }
            val pkBright = if (hasPk && s == pkSeg) ((pk - 0.015f) / 0.05f).coerceIn(0f, 1f) else 0f
            val ledBright = maxOf(fillBright, pkBright)
            drawTexturedHardwareLedSegment(
                topLeft = Offset(x, y),
                segSize = Size(cellW, cellH),
                corner = corner,
                activeColor = if (isRed) redLit else cyanLit,
                offColor = if (isRed) redOff else cyanOff,
                ledBright = ledBright,
                glow = glow,
                isGlowPass = isGlowPass,
                horizontalMesh = true,
                coreWhiteBlend = 0.22f,
                glowScale = 0.42f,
                gridAlphaBoost = 0.10f
            )
        }
    }

    if (!isGlowPass) {
        drawVfdTapeStaticLabels(
            width = size.width,
            height = size.height,
            leftDb = stereo.leftDb,
            rightDb = stereo.rightDb,
            drawLiveDb = true
        )
    }
}

internal fun DrawScope.drawVfdTapeStaticLabels(
    width: Float,
    height: Float,
    leftDb: Float = -60f,
    rightDb: Float = -60f,
    drawLiveDb: Boolean = false
) {
    val layout = computeTapeDeckLayout(width, height)
    val segCount = 24
    val meterW = layout.meterWidth
    val meterLeft = layout.meterLeft
    val cellGap = (meterW * 0.0085f).coerceIn(1.5f, 6f)
    val cellW = (meterW - cellGap * (segCount - 1)) / segCount
    val cellH = layout.cellHeight

    val scalePaint = StereoRefPaints.vfdScale
    scalePaint.textSize = (cellH * 0.56f).coerceIn(8f, 20f)
    val scaleY = layout.scaleBaselineY

    val scaleTicks = listOf(
        1 to "-40",
        4 to "-30",
        7 to "-20",
        10 to "-10",
        13 to "-5",
        15 to "-3",
        17 to "-1",
        19 to "0",
        20 to "+1",
        21 to "+3",
        22 to "+5",
        23 to "+10"
    )
    for ((idx, label) in scaleTicks) {
        val cx = meterLeft + idx * (cellW + cellGap) + cellW * 0.5f
        scalePaint.color = if (idx >= 19) {
            android.graphics.Color.rgb(185, 46, 34)
        } else {
            android.graphics.Color.rgb(78, 174, 196)
        }
        drawContext.canvas.nativeCanvas.drawText(label, cx, scaleY, scalePaint)
    }

    // Footer transport triangle + STEREO PEAK LEVEL
    val footerY = layout.footerBaselineY
    val triR = (cellH * 0.46f).coerceIn(5f, 16f)
    val triLeft = if (drawLiveDb) meterLeft + meterW * 0.04f else meterLeft + meterW * 0.22f
    val triCenterY = footerY - triR * 0.42f
    val triPath = Path().apply {
        moveTo(triLeft, triCenterY - triR * 0.68f)
        lineTo(triLeft + triR * 1.25f, triCenterY)
        lineTo(triLeft, triCenterY + triR * 0.68f)
        close()
    }
    drawPath(
        path = triPath,
        color = Color(0xFF56B8CC),
        style = Stroke(width = (triR * 0.22f).coerceIn(1.4f, 3.2f), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )

    val footerPaint = StereoRefPaints.vfdFooter
    footerPaint.color = android.graphics.Color.rgb(86, 184, 204)
    footerPaint.textSize = (cellH * (if (drawLiveDb) 0.54f else 0.62f)).coerceIn(8f, 19f)
    drawContext.canvas.nativeCanvas.drawText(
        if (drawLiveDb) "STEREO PEAK" else "STEREO   PEAK LEVEL",
        triLeft + triR * 1.75f,
        footerY,
        footerPaint
    )

    if (drawLiveDb) {
        val dbPaint = StereoRefPaints.dbSmall
        val prevAlign = dbPaint.textAlign
        dbPaint.textAlign = Paint.Align.RIGHT
        dbPaint.color = android.graphics.Color.argb(210, 82, 178, 198)
        dbPaint.textSize = (cellH * 0.52f).coerceIn(8f, 16f)
        drawContext.canvas.nativeCanvas.drawText(
            "L ${formatDbReadout(leftDb)}  R ${formatDbReadout(rightDb)}",
            meterLeft + meterW * 0.97f,
            footerY,
            dbPaint
        )
        dbPaint.textAlign = prevAlign
    }
}

/**
 * Generates a cached crisp static label/tick overlay bitmap for OpenGL rendering of styles 18..19,
 * allocated only on style/size change for 90 FPS performance.
 */
internal object StereoReferenceOverlayRasterizer {
    fun rasterizeOverlayBitmap(
        style: VisualizerStyle,
        widthPx: Int,
        heightPx: Int,
        densityScale: Float
    ): Bitmap {
        val w = widthPx.coerceIn(128, 1600)
        val h = heightPx.coerceIn(128, 1600)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val composeCanvas = ComposeCanvas(bmp.asImageBitmap())
        val drawScope = CanvasDrawScope()

        drawScope.draw(
            density = Density(densityScale.coerceIn(1f, 4f)),
            layoutDirection = LayoutDirection.Ltr,
            canvas = composeCanvas,
            size = Size(w.toFloat(), h.toFloat())
        ) {
            when (style) {
                VisualizerStyle.STEREO_NEON_DOTS -> {
                    drawNeonDotsStaticLabels(size.width, size.height, drawDbReadout = false)
                }
                VisualizerStyle.STEREO_VFD_TAPE -> {
                    drawVfdTapeStaticLabels(size.width, size.height, drawLiveDb = false)
                }
                else -> Unit
            }
        }
        return bmp
    }
}
