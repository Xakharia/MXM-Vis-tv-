package com.example.ui.visualizer

import com.example.model.AudioAnalysisFrame
import com.example.model.VisualizerConfig
import com.example.model.VisualizerStyle
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Zero-allocation 3D quad geometry builder shared by Google Filament rendering.
 * Generates style-accurate 3D scenes (bars, ribbons, stereo towers, analog VU arcs,
 * dot matrix LEDs, 4-line Cyber Santa, static Blue Shift pills, star tunnel, lightning, etc.)
 * for every [VisualizerStyle] using preallocated direct buffers.
 */
class FilamentGeometryBuilder(
    val maxQuads: Int = DEFAULT_MAX_QUADS
) {
    private var quadCount = 0
    private var lastQuadCount = 0
    private var posBuf: FloatBuffer? = null
    private var colBuf: ByteBuffer? = null

    fun bindBuffers(positions: FloatBuffer, colors: ByteBuffer) {
        posBuf = positions
        colBuf = colors
    }

    fun buildFrame(
        style: VisualizerStyle,
        config: VisualizerConfig,
        frame: AudioAnalysisFrame,
        peaks: FloatArray,
        phase: Float,
        aspect: Float,
        pR: Float, pG: Float, pB: Float,
        sR: Float, sG: Float, sB: Float,
        tR: Float, tG: Float, tB: Float,
        hR: Float, hG: Float, hB: Float
    ): Int {
        val pb = posBuf ?: return 0
        val cb = colBuf ?: return 0
        pb.clear()
        cb.clear()
        quadCount = 0

        val spec = frame.spectrum
        val wave = frame.waveform
        val intensity = config.intensity.coerceIn(0.3f, 2.2f)
        val bright = config.brightness.coerceIn(0.25f, 1.0f)
        val halfW = (1.65f * aspect.coerceIn(0.55f, 2.4f))
        val halfH = 1.55f

        when (style) {
            VisualizerStyle.CLASSIC_BARS -> {
                val count = 48
                val step = (halfW * 2f * 0.92f) / count
                val barW = step * 0.68f
                val baseY = -halfH * 0.86f
                for (i in 0 until count) {
                    val sIdx = ((i * spec.size) / count).coerceIn(0, (spec.size - 1).coerceAtLeast(0))
                    val v = (if (spec.isNotEmpty()) spec[sIdx] else 0.1f) * intensity
                    val h = (v * halfH * 1.45f).coerceIn(0.05f, halfH * 1.62f)
                    val x = -halfW * 0.92f + (i + 0.5f) * step
                    val t = i / (count - 1f)
                    val cr = lerp(pR, sR, t) * bright
                    val cg = lerp(pG, sG, t) * bright
                    val cbv = lerp(pB, sB, t) * bright
                    val z = -0.25f - 0.18f * abs(t - 0.5f)
                    emitBar3D(x, baseY, z, barW, h, 0.12f, cr, cg, cbv)
                    val pk = peaks.getOrNull(sIdx) ?: v
                    val pkY = baseY + (pk * intensity * halfH * 1.45f).coerceIn(0.08f, halfH * 1.68f)
                    emitQuad(x - barW * 0.52f, pkY, z + 0.06f, x + barW * 0.52f, pkY + 0.045f, z + 0.06f, hR * bright, hG * bright, hB * bright)
                }
            }

            VisualizerStyle.MIRROR_SPECTRUM -> {
                val count = 48
                val step = (halfW * 2f * 0.92f) / count
                val barW = step * 0.66f
                for (i in 0 until count) {
                    val sIdx = ((i * spec.size) / count).coerceIn(0, (spec.size - 1).coerceAtLeast(0))
                    val v = (if (spec.isNotEmpty()) spec[sIdx] else 0.1f) * intensity
                    val h = (v * halfH * 0.85f).coerceIn(0.03f, halfH * 0.92f)
                    val x = -halfW * 0.92f + (i + 0.5f) * step
                    val t = i / (count - 1f)
                    emitQuad(x - barW * 0.5f, 0f, 0f, x + barW * 0.5f, h, 0f, lerp(pR, sR, t) * bright, lerp(pG, sG, t) * bright, lerp(pB, sB, t) * bright)
                    emitQuad(x - barW * 0.5f, -h, 0f, x + barW * 0.5f, 0f, 0f, lerp(sR, tR, t) * bright * 0.82f, lerp(sG, tG, t) * bright * 0.82f, lerp(sB, tB, t) * bright * 0.82f)
                }
                emitQuad(-halfW, -0.015f, 0.05f, halfW, 0.015f, 0.05f, hR * bright * 0.7f, hG * bright * 0.7f, hB * bright * 0.7f)
            }

            VisualizerStyle.LIQUID_CONTOUR,
            VisualizerStyle.RIBBON_FLOW -> {
                val layers = if (style == VisualizerStyle.RIBBON_FLOW) 3 else 2
                val segs = 48
                val wSpan = halfW * 1.92f
                for (layer in 0 until layers) {
                    val lf = layer / layers.toFloat()
                    val z = -0.25f - layer * 0.42f
                    val yOff = (layer - (layers - 1) * 0.5f) * 0.38f
                    val r = lerp(pR, sR, lf) * bright
                    val g = lerp(pG, sG, lf) * bright
                    val b = lerp(pB, sB, lf) * bright
                    for (i in 0 until segs) {
                        val t0 = i / segs.toFloat()
                        val t1 = (i + 1) / segs.toFloat()
                        val x0 = -wSpan * 0.5f + t0 * wSpan
                        val x1 = -wSpan * 0.5f + t1 * wSpan
                        val s0 = sampleSpectrum(spec, t0) * intensity
                        val s1 = sampleSpectrum(spec, t1) * intensity
                        val y0 = yOff + sin(t0 * 6.28f + phase * (1.2f + layer * 0.4f)) * (0.28f + s0 * 0.65f)
                        val y1 = yOff + sin(t1 * 6.28f + phase * (1.2f + layer * 0.4f)) * (0.28f + s1 * 0.65f)
                        emitRibbonSegment(x0, y0, x1, y1, z, 0.075f + s0 * 0.08f, r, g, b)
                    }
                }
            }

            VisualizerStyle.OSCILLOSCOPE,
            VisualizerStyle.CRT_PHOSPHOR -> {
                val segs = 64
                val wSpan = halfW * 1.88f
                val isCrt = style == VisualizerStyle.CRT_PHOSPHOR
                val r = if (isCrt) 0.16f * bright else pR * bright
                val g = if (isCrt) 1.0f * bright else pG * bright
                val b = if (isCrt) 0.48f * bright else pB * bright
                for (i in 0 until segs) {
                    val t0 = i / segs.toFloat()
                    val t1 = (i + 1) / segs.toFloat()
                    val w0 = sampleWave(wave, t0) * intensity
                    val w1 = sampleWave(wave, t1) * intensity
                    if (isCrt) {
                        val a0 = t0 * 6.283f + phase * 0.6f
                        val a1 = t1 * 6.283f + phase * 0.6f
                        val rad = 0.72f + frame.bass * 0.42f * intensity
                        val x0 = cos(a0 * 2f) * rad + w0 * 0.35f
                        val y0 = sin(a0 * 3f) * rad * 0.85f
                        val x1 = cos(a1 * 2f) * rad + w1 * 0.35f
                        val y1 = sin(a1 * 3f) * rad * 0.85f
                        emitRibbonSegment(x0, y0, x1, y1, 0f, 0.036f, r, g, b)
                    } else {
                        val x0 = -wSpan * 0.5f + t0 * wSpan
                        val x1 = -wSpan * 0.5f + t1 * wSpan
                        emitRibbonSegment(x0, w0 * 0.9f, x1, w1 * 0.9f, 0.1f, 0.042f, r, g, b)
                        emitRibbonSegment(x0, -w0 * 0.55f, x1, -w1 * 0.55f, -0.35f, 0.028f, sR * bright * 0.7f, sG * bright * 0.7f, sB * bright * 0.7f)
                    }
                }
            }

            VisualizerStyle.PARTICLE_CONSTELLATION -> {
                val nodes = 44
                val expand = 1f + frame.kick * 0.38f * intensity
                for (i in 0 until nodes) {
                    val a = i * 2.39996f + phase * (0.28f + (i % 4) * 0.06f)
                    val ring = (0.35f + (i % 7) * 0.18f) * expand
                    val x = cos(a) * ring * aspect.coerceAtMost(1.8f)
                    val y = sin(a) * ring
                    val z = sin(a * 0.7f + phase * 0.4f) * 0.9f - 0.5f
                    val sz = 0.045f + sampleSpectrum(spec, i / nodes.toFloat()) * 0.08f * intensity
                    val useSec = i % 2 == 0
                    emitQuad(
                        x - sz, y - sz, z, x + sz, y + sz, z,
                        (if (useSec) sR else pR) * bright,
                        (if (useSec) sG else pG) * bright,
                        (if (useSec) sB else pB) * bright
                    )
                }
            }

            VisualizerStyle.PSYCHEDELIC_PLASMA -> {
                val blobs = 18
                for (i in 0 until blobs) {
                    val a = phase * (0.38f + (i % 5) * 0.11f) + i * 0.65f
                    val rDist = 0.35f + 0.55f * abs(sin(a * 0.7f))
                    val x = cos(a) * rDist * 1.15f
                    val y = sin(a * 1.2f) * rDist * 0.85f
                    val z = -0.2f - (i % 4) * 0.25f
                    val sz = (0.22f + frame.bass * 0.24f * intensity) * (0.7f + (i % 3) * 0.22f)
                    val mix = (sin(phase * 0.5f + i) * 0.5f + 0.5f)
                    emitQuad(
                        x - sz, y - sz, z, x + sz, y + sz, z,
                        lerp(pR, sR, mix) * bright * 0.55f,
                        lerp(pG, sG, mix) * bright * 0.55f,
                        lerp(pB, sB, mix) * bright * 0.55f
                    )
                }
            }

            VisualizerStyle.WINAMP_PEAK -> {
                val cols = 20
                val maxRows = 10
                val wSpan = halfW * 1.76f
                val stepX = wSpan / cols
                val cellW = stepX * 0.74f
                val cellH = 0.12f
                val gapY = 0.032f
                val baseY = -halfH * 0.84f
                for (c in 0 until cols) {
                    val v = (sampleSpectrum(spec, c / (cols - 1f)) * intensity).coerceIn(0f, 1f)
                    val lit = (v * maxRows).toInt().coerceIn(1, maxRows)
                    val x = -wSpan * 0.5f + (c + 0.5f) * stepX
                    for (rIdx in 0 until lit) {
                        val y = baseY + rIdx * (cellH + gapY)
                        val (cr, cg, cbv) = when {
                            rIdx >= maxRows - 2 -> Triple(1.0f, 0.22f, 0.18f)
                            rIdx >= maxRows - 4 -> Triple(1.0f, 0.72f, 0.08f)
                            else -> Triple(0.14f, 0.94f, 0.36f)
                        }
                        emitQuad(x - cellW * 0.5f, y, 0f, x + cellW * 0.5f, y + cellH, 0f, cr * bright, cg * bright, cbv * bright)
                    }
                }
            }

            VisualizerStyle.PIXEL_MATRIX -> {
                val cols = 16
                val rows = 12
                val wSpan = halfW * 1.76f
                val stepX = wSpan / cols
                val cellW = stepX * 0.72f
                val cellH = 0.082f
                val gapY = 0.025f
                val baseY = -halfH * 0.88f
                for (c in 0 until cols) {
                    val v = (sampleSpectrum(spec, c / (cols - 1f)) * intensity).coerceIn(0f, 1f)
                    val lit = (v * rows).toInt().coerceIn(0, rows)
                    val x = -wSpan * 0.5f + (c + 0.5f) * stepX
                    for (rIdx in 0 until rows) {
                        val y = baseY + rIdx * (cellH + gapY)
                        val on = rIdx < lit
                        val t = rIdx / (rows - 1f)
                        val alpha = if (on) bright else 0.12f * bright
                        val cr = lerp(pR, hR, t) * alpha
                        val cg = lerp(pG, hG, t) * alpha
                        val cbv = lerp(pB, hB, t) * alpha
                        emitQuad(x - cellW * 0.5f, y, 0f, x + cellW * 0.5f, y + cellH, 0f, cr, cg, cbv)
                    }
                }
            }

            VisualizerStyle.AUTO_MINIMAL -> {
                val segs = 36
                val rad = 0.58f + frame.bass * 0.38f * intensity
                for (i in 0 until segs) {
                    val a0 = (i / segs.toFloat()) * 6.283f
                    val a1 = ((i + 1) / segs.toFloat()) * 6.283f
                    emitRibbonSegment(cos(a0) * rad, sin(a0) * rad, cos(a1) * rad, sin(a1) * rad, 0f, 0.032f, pR * bright, pG * bright, pB * bright)
                }
                val horW = halfW * (0.45f + frame.rms * 0.55f * intensity).coerceAtMost(1f)
                emitQuad(-horW, -0.022f, 0.05f, horW, 0.022f, 0.05f, hR * bright, hG * bright, hB * bright)
            }

            VisualizerStyle.STEREO_LED_VERTICAL,
            VisualizerStyle.STEREO_NEON_DOTS -> {
                val rows = 14
                val isDots = style == VisualizerStyle.STEREO_NEON_DOTS
                val cellH = if (isDots) 0.085f else 0.115f
                val gap = 0.042f
                val baseY = -((rows * (cellH + gap)) * 0.5f)
                val leftLit = ((frame.leftLevel * intensity).coerceIn(0f, 1f) * rows).toInt().coerceIn(1, rows)
                val rightLit = ((frame.rightLevel * intensity).coerceIn(0f, 1f) * rows).toInt().coerceIn(1, rows)
                val lx = -halfW * 0.72f
                val rx = halfW * 0.72f
                for (i in 0 until rows) {
                    val y = baseY + i * (cellH + gap)
                    val lOn = i < leftLit
                    val rOn = i < rightLit
                    val isPeak = i >= rows - 2
                    val lw = if (isDots) 0.24f + (i / rows.toFloat()) * 0.26f else 0.34f
                    val lCol = if (isPeak) Triple(1f, 0.18f, 0.18f) else Triple(0.08f, 0.78f, 1f)
                    val rCol = if (isPeak) Triple(1f, 0.18f, 0.18f) else if (isDots) Triple(1f, 0.72f, 0.15f) else Triple(0.08f, 0.78f, 1f)
                    val lMul = if (lOn) bright else 0.12f * bright
                    val rMul = if (rOn) bright else 0.12f * bright
                    emitQuad(lx - lw, y, 0f, lx + lw, y + cellH, 0f, lCol.first * lMul, lCol.second * lMul, lCol.third * lMul)
                    emitQuad(rx - lw, y, 0f, rx + lw, y + cellH, 0f, rCol.first * rMul, rCol.second * rMul, rCol.third * rMul)
                }
            }

            VisualizerStyle.STEREO_LED_HORIZONTAL,
            VisualizerStyle.STEREO_VFD_TAPE -> {
                val segs = 22
                val wSpan = halfW * 1.72f
                val step = wSpan / segs
                val segW = step * 0.76f
                val topY = halfH * 0.78f
                val botY = -halfH * 0.84f
                val h = 0.085f
                val lLit = ((frame.leftLevel * intensity).coerceIn(0f, 1f) * segs).toInt().coerceIn(1, segs)
                val rLit = ((frame.rightLevel * intensity).coerceIn(0f, 1f) * segs).toInt().coerceIn(1, segs)
                for (i in 0 until segs) {
                    val x = -wSpan * 0.5f + i * step
                    val isPeak = i >= segs - 4
                    val (r, g, b) = if (isPeak) Triple(1f, 0.22f, 0.22f) else if (style == VisualizerStyle.STEREO_VFD_TAPE) Triple(0.15f, 0.96f, 0.90f) else Triple(0.12f, 0.65f, 1f)
                    val lMul = if (i < lLit) bright else 0.12f * bright
                    val rMul = if (i < rLit) bright else 0.12f * bright
                    emitQuad(x, topY, 0f, x + segW, topY + h, 0f, r * lMul, g * lMul, b * lMul)
                    emitQuad(x, botY, 0f, x + segW, botY + h, 0f, r * rMul, g * rMul, b * rMul)
                }
            }

            VisualizerStyle.VFD_STEREO_VU,
            VisualizerStyle.GOLD_WATTS_VU -> {
                val isGold = style == VisualizerStyle.GOLD_WATTS_VU
                val baseCol = if (isGold) Triple(1f, 0.72f, 0.24f) else Triple(0.10f, 0.95f, 0.90f)
                val lLevel = (frame.leftLevel * intensity).coerceIn(0f, 1f)
                val rLevel = (frame.rightLevel * intensity).coerceIn(0f, 1f)
                val centers = arrayOf(-halfW * 0.48f to lLevel, halfW * 0.48f to rLevel)
                for ((cx, lvl) in centers) {
                    // Meter scale arc
                    val arcSegs = 18
                    val rad = 0.62f
                    for (s in 0 until arcSegs) {
                        val a0 = 0.42f + (s / arcSegs.toFloat()) * 2.3f
                        val a1 = 0.42f + ((s + 1) / arcSegs.toFloat()) * 2.3f
                        val redZone = s < 5
                        val cr = if (redZone) 1f else baseCol.first
                        val cg = if (redZone) 0.22f else baseCol.second
                        val cbv = if (redZone) 0.18f else baseCol.third
                        emitRibbonSegment(cx + cos(a0) * rad, -0.35f + sin(a0) * rad, cx + cos(a1) * rad, -0.35f + sin(a1) * rad, 0f, 0.025f, cr * bright, cg * bright, cbv * bright)
                    }
                    // Swinging 3D needle
                    val needleAngle = (2.55f - lvl * 1.98f)
                    emitRibbonSegment(cx, -0.46f, cx + cos(needleAngle) * 0.72f, -0.35f + sin(needleAngle) * 0.72f, 0.08f, 0.022f, 1f * bright, 0.35f * bright, 0.22f * bright)
                }
            }

            VisualizerStyle.SAPPHIRE_WISP -> {
                val wings = 20
                for (i in 0 until wings) {
                    val t = i / (wings - 1f)
                    val s = sampleSpectrum(spec, t) * intensity
                    val y = -0.8f + t * 1.6f
                    val len = (0.18f + s * 1.35f).coerceAtMost(halfW * 0.9f)
                    val cr = lerp(0.10f, 0.45f, t) * bright
                    val cg = lerp(0.55f, 0.92f, t) * bright
                    val cbv = 1.0f * bright
                    emitQuad(-len, y - 0.022f, 0f, -0.10f, y + 0.022f, 0f, cr, cg, cbv)
                    emitQuad(0.10f, y - 0.022f, 0f, len, y + 0.022f, 0f, cr, cg, cbv)
                }
            }

            VisualizerStyle.BLUE_SHIFT_CAPSULES -> {
                // Static 76 frosted capsules reacting ONLY by color & brightness (no motion)
                val cols = 19
                val rows = 4
                val wSpan = halfW * 1.88f
                val stepX = wSpan / cols
                val stepY = 0.56f
                val cw = stepX * 0.62f
                val ch = 0.38f
                val startY = -((rows - 1) * stepY) * 0.5f - ch * 0.5f
                for (rIdx in 0 until rows) {
                    for (c in 0 until cols) {
                        val s = sampleSpectrum(spec, (rIdx * cols + c) / 76f) * intensity
                        val lum = (0.12f + s * 0.45f).coerceAtMost(0.55f) * bright
                        val x = -wSpan * 0.5f + (c + 0.5f) * stepX
                        val y = startY + rIdx * stepY
                        val mix = (s * 1.2f).coerceIn(0f, 1f)
                        emitQuad(x - cw * 0.5f, y, 0f, x + cw * 0.5f, y + ch, 0f, lerp(0.08f, pR, mix) * lum, lerp(0.28f, sG, mix) * lum, lerp(0.68f, sB, mix) * lum)
                    }
                }
            }

            VisualizerStyle.ELECTRIC_PLANET -> {
                // Cycling color every 10s: original -> orange -> red -> green
                val cycle = ((phase * 0.1f) % 4f + 4f) % 4f
                val (cr, cg, cbv) = when {
                    cycle < 1f -> Triple(pR, pG, pB)
                    cycle < 2f -> Triple(1.0f, 0.55f, 0.10f)
                    cycle < 3f -> Triple(1.0f, 0.18f, 0.18f)
                    else -> Triple(0.18f, 0.95f, 0.42f)
                }
                val segs = 32
                val rad = 0.92f + frame.bass * 0.14f * intensity
                val cy = -halfH * 0.88f
                for (i in 0 until segs) {
                    val a0 = 0.15f + (i / segs.toFloat()) * (PI.toFloat() - 0.30f)
                    val a1 = 0.15f + ((i + 1) / segs.toFloat()) * (PI.toFloat() - 0.30f)
                    val jit = sampleSpectrum(spec, i / segs.toFloat()) * 0.16f * intensity
                    emitRibbonSegment(cos(a0) * (rad + jit), cy + sin(a0) * (rad + jit), cos(a1) * (rad + jit), cy + sin(a1) * (rad + jit), 0f, 0.045f, cr * bright, cg * bright, cbv * bright)
                }
            }

            VisualizerStyle.CYBER_SANTA -> {
                // Strictly 4 neon lines reacting independently to kick, snare, hi-hat, and vocal
                val levels = floatArrayOf(
                    (frame.kick * intensity).coerceIn(0f, 1f),
                    (frame.snare * intensity).coerceIn(0f, 1f),
                    (frame.hat * intensity).coerceIn(0f, 1f),
                    (frame.vocal * intensity).coerceIn(0f, 1f)
                )
                val colors = arrayOf(
                    Triple(1.0f, 0.18f, 0.38f),
                    Triple(1.0f, 0.72f, 0.12f),
                    Triple(0.10f, 0.95f, 1.0f),
                    Triple(0.58f, 0.35f, 1.0f)
                )
                for (i in 0 until 4) {
                    val y = 0.78f - i * 0.52f
                    val halfLen = halfW * (0.18f + levels[i] * 0.74f)
                    val th = 0.025f + levels[i] * 0.055f
                    val (r, g, b) = colors[i]
                    emitQuad(-halfLen, y - th, 0f, halfLen, y + th, 0f, r * bright, g * bright, b * bright)
                }
            }

            VisualizerStyle.STAR_TUNNEL -> {
                val rings = 8
                val pts = 10
                val surge = (phase * 0.9f + frame.kick * 0.35f) % 1f
                for (rIdx in 0 until rings) {
                    val depth = ((rIdx + surge) / rings.toFloat())
                    val z = -depth * 5.2f
                    val scale = 0.25f + (1f - depth) * 2.15f
                    val fade = (1f - depth * 0.78f) * bright
                    for (p in 0 until pts) {
                        val a0 = (p / pts.toFloat()) * 6.283f - PI.toFloat() * 0.5f
                        val a1 = ((p + 1) / pts.toFloat()) * 6.283f - PI.toFloat() * 0.5f
                        val rad0 = if (p % 2 == 0) scale else scale * 0.48f
                        val rad1 = if ((p + 1) % 2 == 0) scale else scale * 0.48f
                        emitRibbonSegment(cos(a0) * rad0, sin(a0) * rad0, cos(a1) * rad1, sin(a1) * rad1, z, 0.032f, 1.0f * fade, 0.14f * fade, 0.22f * fade)
                    }
                }
            }

            VisualizerStyle.CRIMSON_STORM -> {
                val cycle = ((phase * 0.12f) % 5f + 5f) % 5f
                val (cr, cg, cbv) = when {
                    cycle < 1f -> Triple(0.85f, 0.10f, 0.22f)
                    cycle < 2f -> Triple(0.16f, 0.45f, 1.0f)
                    cycle < 3f -> Triple(0.95f, 0.16f, 0.16f)
                    cycle < 4f -> Triple(1.0f, 0.80f, 0.18f)
                    else -> Triple(1.0f, 0.45f, 0.08f)
                }
                val flash = (0.18f + frame.kick * 0.75f) * bright
                for (i in 0 until 6) {
                    val y = 0.55f + (i % 3) * 0.28f
                    val x = -halfW * 0.8f + i * (halfW * 0.32f)
                    emitQuad(x - 0.55f, y - 0.18f, -0.5f, x + 0.55f, y + 0.18f, -0.5f, cr * flash * 0.45f, cg * flash * 0.45f, cbv * flash * 0.45f)
                }
                if (frame.kick > 0.25f) {
                    var lx = sin(phase * 11f) * 0.6f
                    var ly = halfH * 0.9f
                    for (s in 0 until 7) {
                        val nx = lx + sin(phase * 27f + s * 2.1f) * 0.28f
                        val ny = ly - 0.38f
                        emitRibbonSegment(lx, ly, nx, ny, 0.1f, 0.036f, hR * flash, hG * flash, hB * flash)
                        lx = nx
                        ly = ny
                    }
                }
            }

            VisualizerStyle.DEPTH_STAGE,
            VisualizerStyle.VIDEO_BACKGROUND -> {
                val cols = 32
                val step = (halfW * 2f * 0.9f) / cols
                val baseY = -halfH * 0.78f
                for (i in 0 until cols) {
                    val t = i / (cols - 1f)
                    val s = sampleSpectrum(spec, t) * intensity
                    val h = (s * halfH * 1.1f).coerceIn(0.04f, halfH * 1.3f)
                    val x = -halfW * 0.9f + (i + 0.5f) * step
                    val z = -0.35f - sin(t * PI.toFloat()) * 0.85f
                    emitBar3D(x, baseY, z, step * 0.62f, h, 0.18f, lerp(pR, sR, t) * bright, lerp(pG, sG, t) * bright, lerp(pB, sB, t) * bright)
                }
            }
        }

        val active = quadCount
        // Collapse previously used extra quads to degenerate zero-area triangles so GPU skips them cheaply
        while (quadCount < lastQuadCount && quadCount < maxQuads) {
            emitDegenerateQuad()
        }
        lastQuadCount = active
        pb.position(0)
        cb.position(0)
        return active
    }

    private fun emitBar3D(x: Float, baseY: Float, z: Float, w: Float, h: Float, d: Float, r: Float, g: Float, b: Float) {
        val hw = w * 0.5f
        val hd = d * 0.5f
        // Front face
        emitQuad(x - hw, baseY, z + hd, x + hw, baseY + h, z + hd, r, g, b)
        // Top highlight cap
        emitQuad(x - hw, baseY + h, z + hd, x + hw, baseY + h + 0.03f, z - hd, min(1f, r * 1.25f), min(1f, g * 1.25f), min(1f, b * 1.25f))
    }

    private fun emitQuad(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, r: Float, g: Float, b: Float) {
        if (quadCount >= maxQuads) return
        val pb = posBuf ?: return
        val cb = colBuf ?: return
        val cr = (r.coerceIn(0f, 1f) * 255f).toInt().toByte()
        val cg = (g.coerceIn(0f, 1f) * 255f).toInt().toByte()
        val cbv = (b.coerceIn(0f, 1f) * 255f).toInt().toByte()
        val ca = 255.toByte()
        pb.put(x0).put(y0).put(z0)
        pb.put(x1).put(y0).put(z0)
        pb.put(x1).put(y1).put(z1)
        pb.put(x0).put(y1).put(z1)
        repeat(4) { cb.put(cr).put(cg).put(cbv).put(ca) }
        quadCount++
    }

    private fun emitRibbonSegment(x0: Float, y0: Float, x1: Float, y1: Float, z: Float, halfThick: Float, r: Float, g: Float, b: Float) {
        if (quadCount >= maxQuads) return
        val pb = posBuf ?: return
        val cb = colBuf ?: return
        val dx = x1 - x0
        val dy = y1 - y0
        val len = max(0.0001f, kotlin.math.sqrt(dx * dx + dy * dy))
        val nx = (-dy / len) * halfThick
        val ny = (dx / len) * halfThick
        val cr = (r.coerceIn(0f, 1f) * 255f).toInt().toByte()
        val cg = (g.coerceIn(0f, 1f) * 255f).toInt().toByte()
        val cbv = (b.coerceIn(0f, 1f) * 255f).toInt().toByte()
        val ca = 255.toByte()
        pb.put(x0 - nx).put(y0 - ny).put(z)
        pb.put(x1 - nx).put(y1 - ny).put(z)
        pb.put(x1 + nx).put(y1 + ny).put(z)
        pb.put(x0 + nx).put(y0 + ny).put(z)
        repeat(4) { cb.put(cr).put(cg).put(cbv).put(ca) }
        quadCount++
    }

    private fun emitDegenerateQuad() {
        val pb = posBuf ?: return
        val cb = colBuf ?: return
        repeat(12) { pb.put(0f) }
        repeat(16) { cb.put(0.toByte()) }
        quadCount++
    }

    private fun sampleSpectrum(spec: FloatArray, t: Float): Float {
        if (spec.isEmpty()) return 0.1f
        val idx = (t.coerceIn(0f, 1f) * (spec.size - 1)).toInt().coerceIn(0, spec.lastIndex)
        return spec[idx].coerceIn(0f, 1f)
    }

    private fun sampleWave(wave: FloatArray, t: Float): Float {
        if (wave.isEmpty()) return 0f
        val idx = (t.coerceIn(0f, 1f) * (wave.size - 1)).toInt().coerceIn(0, wave.lastIndex)
        return wave[idx].coerceIn(-1f, 1f)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    companion object {
        const val DEFAULT_MAX_QUADS = 384
    }
}
