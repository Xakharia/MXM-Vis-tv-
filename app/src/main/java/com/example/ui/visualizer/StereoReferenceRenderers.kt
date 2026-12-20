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
    val activeColors = arrayOf(Color(0xFF1CEEA8), Color(0xFFFFAE2B))
    val offColors = arrayOf(Color(0xFF0E4A39), Color(0xFF5A390C))
    val colX = floatArrayOf(layout.leftCx, layout.rightCx)

    val parallaxX = if (stereo3dEnabled) gravityX.coerceIn(-1f, 1f) * minDim * 0.012f else 0f
    val parallaxY = if (stereo3dEnabled) -gravityY.coerceIn(-1f, 1f) * minDim * 0.012f else 0f

    for (ch in 0..1) {
        val cx = colX[ch] + parallaxX
        val activeCol = activeColors[ch]
        val offCol = offColors[ch]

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

            if (isGlowPass) {
                if (bright <= 0.04f) continue
                val haloR = radius * (2.6f + glow * 0.8f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            activeCol.copy(alpha = (0.78f * bright).coerceIn(0f, 1f)),
                            activeCol.copy(alpha = (0.28f * bright).coerceIn(0f, 0.7f)),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = haloR
                    ),
                    radius = haloR,
                    center = Offset(cx, cy)
                )
            } else {
                if (bright > 0.04f) {
                    val outerHaloR = radius * 2.15f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                activeCol.copy(alpha = (0.48f * bright).coerceIn(0f, 0.85f)),
                                activeCol.copy(alpha = (0.14f * bright).coerceIn(0f, 0.4f)),
                                Color.Transparent
                            ),
                            center = Offset(cx, cy),
                            radius = outerHaloR
                        ),
                        radius = outerHaloR,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.96f * bright + 0.04f),
                                lerp(offCol, activeCol, bright),
                                activeCol.copy(alpha = 0.85f * bright)
                            ),
                            center = Offset(cx, cy),
                            radius = radius
                        ),
                        radius = radius,
                        center = Offset(cx, cy)
                    )
                } else {
                    drawCircle(
                        color = offCol.copy(alpha = 0.56f),
                        radius = radius,
                        center = Offset(cx, cy)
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

    val minDim = min(size.width, size.height)
    val segCount = 24
    val redStartIdx = 19 // Cells 19..23 correspond to 0, +1, +3, +5, +10 dB

    val meterW = (size.width * 0.86f).coerceIn(140f, size.height * 2.5f)
    val meterLeft = (size.width - meterW) * 0.5f
    val cellGap = (meterW * 0.0085f).coerceIn(2f, 6f)
    val cellW = (meterW - cellGap * (segCount - 1)) / segCount
    val cellH = (minDim * 0.068f).coerceIn(10f, 34f)
    val rowGap = (cellH * 0.92f).coerceIn(8f, 30f)
    val topBarY = size.height * 0.5f - rowGap * 0.5f - cellH
    val bottomBarY = size.height * 0.5f + rowGap * 0.5f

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
    val minDim = min(width, height)
    val segCount = 24
    val meterW = (width * 0.86f).coerceIn(140f, height * 2.5f)
    val meterLeft = (width - meterW) * 0.5f
    val cellGap = (meterW * 0.0085f).coerceIn(2f, 6f)
    val cellW = (meterW - cellGap * (segCount - 1)) / segCount
    val cellH = (minDim * 0.068f).coerceIn(10f, 34f)
    val rowGap = (cellH * 0.92f).coerceIn(8f, 30f)
    val topBarY = height * 0.5f - rowGap * 0.5f - cellH
    val bottomBarY = height * 0.5f + rowGap * 0.5f

    val scalePaint = StereoRefPaints.vfdScale
    scalePaint.textSize = (cellH * 0.62f).coerceIn(8f, 20f)
    val scaleY = topBarY - (cellH * 0.36f).coerceIn(5f, 14f)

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
    val footerY = bottomBarY + cellH + (cellH * 1.45f).coerceIn(14f, 44f)
    val triR = (cellH * 0.50f).coerceIn(5.5f, 17f)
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
