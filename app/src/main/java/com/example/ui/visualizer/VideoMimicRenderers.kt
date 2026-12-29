package com.example.ui.visualizer

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import com.example.model.AudioAnalysisFrame
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Shared frame-rate-independent kick reaction tracker used by both OpenGL ES shaders
 * and Compose Canvas fallback renderers for the 5 video-inspired visualizers.
 *
 * Every detected kick advances [kickStep], flips [kickShiftTarget] between 0 and 1,
 * spikes [kickPulse] to 1.0, and adds forward [warpOffset] momentum so visual changes
 * feel punchy, varied, and unmistakably locked to drum hits.
 */
class KickReactorState {
    private var lastRawKickCount: Int = -1
    private var kickStepInternal: Int = 0
    private var shiftTarget: Float = 0f

    var kickPulse: Float = 0f
        private set

    var kickShift: Float = 0f
        private set

    var warpOffset: Float = 0f
        private set

    val kickStep: Int
        get() = kickStepInternal

    val lightingMode: Int
        get() = Math.floorMod(kickStepInternal, 4)

    private var prevBpmPulse: Float = 0f

    fun step(
        kickStrength: Float,
        rawKickCount: Int,
        dtSec: Float,
        bpmPulse: Float = 0f,
        estimatedBpm: Float = 0f
    ) {
        val dt = dtSec.coerceIn(0.001f, 0.1f)
        val clampedKick = kickStrength.coerceIn(0f, 1f)
        val bpmDrive = if (estimatedBpm >= 60f) bpmPulse.coerceIn(0f, 1f) else 0f
        val bpmBeatCross = bpmDrive > 0.85f && prevBpmPulse <= 0.85f
        prevBpmPulse = bpmDrive

        val newCountKick = lastRawKickCount >= 0 && rawKickCount > lastRawKickCount
        if (lastRawKickCount < 0) {
            lastRawKickCount = rawKickCount
        } else if (newCountKick) {
            kickStepInternal = (kickStepInternal + 1) % 1024
            shiftTarget = if ((kickStepInternal and 1) == 1) 1f else 0f
            kickPulse = maxOf(kickPulse, maxOf(0.88f, clampedKick))
            warpOffset = (warpOffset + 0.42f) % 1000f
            lastRawKickCount = rawKickCount
        } else if (rawKickCount < lastRawKickCount) {
            lastRawKickCount = rawKickCount
        }

        if (clampedKick > 0.72f && kickPulse < 0.45f) {
            kickStepInternal = (kickStepInternal + 1) % 1024
            shiftTarget = if ((kickStepInternal and 1) == 1) 1f else 0f
            kickPulse = maxOf(kickPulse, clampedKick)
            warpOffset = (warpOffset + 0.25f) % 1000f
        } else if (bpmBeatCross && kickPulse < 0.45f) {
            // Keep reactions steady and rhythmic via estimated BPM when transient hits are soft
            kickPulse = maxOf(kickPulse, bpmDrive * 0.76f)
            warpOffset = (warpOffset + 0.18f) % 1000f
        } else {
            val blendedFloor = maxOf(clampedKick * 0.9f, bpmDrive * 0.52f)
            kickPulse = maxOf(blendedFloor, kickPulse * exp(-dt * 4.2f))
        }

        val shiftFollow = 1f - exp(-dt * 5.8f)
        kickShift += (shiftTarget - kickShift) * shiftFollow
        warpOffset = (warpOffset + dt * (0.65f + kickPulse * 2.1f)) % 1000f
    }

    fun reset() {
        lastRawKickCount = -1
        kickStepInternal = 0
        shiftTarget = 0f
        kickPulse = 0f
        kickShift = 0f
        warpOffset = 0f
        prevBpmPulse = 0f
    }
}

private fun hashFloat(seed: Int): Float {
    var x = seed * 374761393 + 668265263
    x = (x xor (x shr 13)) * 1274126177
    return ((x xor (x shr 16)) and 0x7FFFFFFF).toFloat() / 2147483647f
}

private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun currentWallTimeSec(): Float {
    return ((System.nanoTime() / 1_000_000_000.0) % 3600.0).toFloat()
}

private fun scaleBrightness(c: Color, factor: Float): Color {
    return Color(
        red = (c.red * factor).coerceIn(0f, 1f),
        green = (c.green * factor).coerceIn(0f, 1f),
        blue = (c.blue * factor).coerceIn(0f, 1f),
        alpha = c.alpha
    )
}

/**
 * 10-second-per-stop color loop for Volt Planet:
 * original electric blue -> orange -> red -> green -> back to original.
 */
private fun voltPlanetLoopColor(wallTimeSec: Float): Color {
    val origBlue = Color(0xFF1A7AFF)
    val orange = Color(0xFFFF7A14)
    val red = Color(0xFFFF1E2D)
    val green = Color(0xFF18E66B)
    val cyc = (wallTimeSec % 40f) / 10f
    val idx = floor(cyc).toInt().coerceIn(0, 3)
    val blend = smoothStep(0.65f, 1.0f, cyc - idx)
    return when (idx) {
        0 -> lerp(origBlue, orange, blend)
        1 -> lerp(orange, red, blend)
        2 -> lerp(red, green, blend)
        else -> lerp(green, origBlue, blend)
    }
}

/**
 * Smooth 5-color loop for Crimson Storm:
 * original crimson/rose -> blue -> red -> gold -> orange -> back to original.
 */
private fun crimsonStormLoopColor(wallTimeSec: Float): Triple<Color, Color, Color> {
    val origDeep = Color(0xFF18040B)
    val origMid = Color(0xFF561028)
    val origRim = Color(0xFFA8364C)
    val stops = arrayOf(
        Triple(origDeep, origMid, origRim),
        Triple(Color(0xFF040B1F), Color(0xFF0C2E78), Color(0xFF2E88FF)), // blue
        Triple(Color(0xFF1D0202), Color(0xFF700808), Color(0xFFFF2424)), // red
        Triple(Color(0xFF1C1404), Color(0xFF6E500A), Color(0xFFFFC936)), // gold
        Triple(Color(0xFF1D0A02), Color(0xFF783008), Color(0xFFFF7A1E))  // orange
    )
    val cyc = (wallTimeSec % 40f) / 8f
    val idx = floor(cyc).toInt().coerceIn(0, 4)
    val nextIdx = (idx + 1) % 5
    val blend = smoothStep(0.45f, 1.0f, cyc - idx)
    val a = stops[idx]
    val b = stops[nextIdx]
    return Triple(
        lerp(a.first, b.first, blend),
        lerp(a.second, b.second, blend),
        lerp(a.third, b.third, blend)
    )
}

/**
 * Video 1: Blue Shift Gradients / Displacement VIII
 * Static translucent frosted-glass capsule pills on pure black.
 * Reacts strictly via color shift and light/rim flares (no motion/drift), rendered 50% darker,
 * and split onto the left & right sides of the album art in landscape mode without overlapping.
 */
internal fun DrawScope.drawBlueShiftCapsules(
    frame: AudioAnalysisFrame,
    phase: Float,
    intensity: Float,
    reactor: KickReactorState,
    artAspect: Float = 1f
) {
    val w = size.width
    val h = size.height
    drawRect(color = Color.Black)

    val isLandscape = w > h * 1.02f
    val artRect = if (isLandscape) computeBlueShiftArtRect(w, h, artAspect) else Rect(0f, 0f, w, h)
    val vocalBlue = ((frame.mid * 0.7f + frame.vocal * 0.5f + frame.bass * 0.2f) > 0.52f)
    val blueMix = (reactor.kickShift * 0.85f + if (vocalBlue) 0.25f else 0f).coerceIn(0f, 1f)
    val spec = frame.spectrum
    val inten = intensity.coerceIn(0.4f, 1.8f)

    // 50% darker base palette
    val violetCore = scaleBrightness(Color(0xFF8B2CFF), 0.5f)
    val magentaEdge = scaleBrightness(Color(0xFFFF3DA8), 0.5f)
    val blueCore = scaleBrightness(Color(0xFF1A6BFF), 0.5f)
    val cyanEdge = scaleBrightness(Color(0xFF42DCFF), 0.5f)

    val baseCore = lerp(violetCore, blueCore, blueMix)
    val baseEdge = lerp(magentaEdge, cyanEdge, blueMix)
    val litWhite = scaleBrightness(Color.White, 0.5f)

    fun drawPillCluster(zoneLeft: Float, zoneRight: Float, startIdx: Int, endIdx: Int) {
        val zoneW = (zoneRight - zoneLeft).coerceAtLeast(8f)
        val cx = (zoneLeft + zoneRight) * 0.5f
        val cy = h * 0.5f
        val clusterRx = if (isLandscape) zoneW * 0.44f else min(w * 0.36f, h * 0.28f)
        val clusterRy = h * 0.42f

        val clipSave = drawContext.canvas
        clipSave.save()
        clipSave.clipRect(zoneLeft, 0f, zoneRight, h)

        for (i in startIdx until endIdx) {
            val u = hashFloat(i * 17 + 3) * 2f - 1f
            val v = hashFloat(i * 31 + 11) * 2f - 1f
            val ovalScale = 1f / maxOf(1f, sqrt(u * u + v * v))
            val nx = u * (0.45f + 0.55f * hashFloat(i * 43 + 7)) * ovalScale
            val ny = v * (0.45f + 0.55f * hashFloat(i * 59 + 19)) * ovalScale

            val bandIdx = (i * spec.size / 76).coerceIn(0, (spec.size - 1).coerceAtLeast(0))
            val bandEnergy = if (spec.isNotEmpty()) (spec[bandIdx] * inten).coerceIn(0f, 1.4f) else 0.15f
            val kickHit = reactor.kickPulse.coerceIn(0f, 1.2f)
            val flareBoost = (bandEnergy * 0.72f + kickHit * if (i % 6 == (reactor.kickStep % 6)) 0.9f else 0.25f)
            val isLit = flareBoost > 0.62f || frame.beatIntensity > 0.65f && (i % 5 == 0)

            // Fixed geometry: zero drift, zero scaling/position movement
            val pillW = (clusterRx * (0.20f + 0.18f * hashFloat(i * 71 + 5))).coerceAtLeast(8f)
            val pillH = (clusterRy * (0.20f + 0.26f * hashFloat(i * 97 + 13))).coerceAtLeast(22f)
            val px = cx + nx * clusterRx - pillW * 0.5f
            val py = cy + ny * clusterRy - pillH * 0.5f

            val tintShift = hashFloat(i * 23 + 29)
            val fillCol = lerp(baseCore, baseEdge, (tintShift * 0.7f + if (isLit) 0.3f else 0f).coerceIn(0f, 1f))
            val fillAlpha = ((0.10f + bandEnergy * 0.20f + if (isLit) 0.18f else 0f) * 0.5f).coerceIn(0.03f, 0.34f)

            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        fillCol.copy(alpha = (fillAlpha * 1.15f).coerceIn(0f, 1f)),
                        fillCol.copy(alpha = fillAlpha * 0.25f),
                        fillCol.copy(alpha = fillAlpha * 0.85f)
                    ),
                    startY = py,
                    endY = py + pillH
                ),
                topLeft = Offset(px, py),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(pillW * 0.5f, pillW * 0.5f)
            )

            val rimColor = if (isLit) lerp(baseEdge, litWhite, (0.45f + kickHit * 0.4f).coerceIn(0f, 1f)) else baseEdge
            val rimAlpha = ((0.28f + bandEnergy * 0.42f + if (isLit) 0.45f else 0f) * 0.5f).coerceIn(0.10f, 0.56f)
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        rimColor.copy(alpha = rimAlpha),
                        baseCore.copy(alpha = rimAlpha * 0.25f),
                        rimColor.copy(alpha = rimAlpha * 0.8f)
                    ),
                    startY = py,
                    endY = py + pillH
                ),
                topLeft = Offset(px, py),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(pillW * 0.5f, pillW * 0.5f),
                style = Stroke(width = if (isLit) 2.0f else 1.2f)
            )
        }
        clipSave.restore()
    }

    if (isLandscape) {
        drawPillCluster(0f, artRect.left, 0, 38)
        drawPillCluster(artRect.right, w, 38, 76)
    } else {
        drawPillCluster(0f, w, 0, 76)
    }
}

/**
 * Video 2: Electric Planet (Space)
 * Curved obsidian planet limb against pure black space with atmospheric rim
 * and jagged energy fissures surging on kicks. In portrait mode, renders strictly
 * inside the bottom 50% of the screen (leaving top 50% for album art) and cycles
 * palette every 10 seconds: original blue -> orange -> red -> green -> original.
 */
internal fun DrawScope.drawElectricPlanet(
    frame: AudioAnalysisFrame,
    phase: Float,
    intensity: Float,
    reactor: KickReactorState
) {
    val w = size.width
    val h = size.height
    drawRect(color = Color.Black)

    val isPortrait = h > w
    val topBound = if (isPortrait) h * 0.5f else 0f
    val zoneH = h - topBound
    val canvas = drawContext.canvas
    canvas.save()
    canvas.clipRect(0f, topBound, w, h)

    val baseCol = voltPlanetLoopColor(currentWallTimeSec())
    val highlightCol = lerp(baseCol, Color.White, 0.45f)
    val deepCol = scaleBrightness(baseCol, 0.35f)
    val bodyTint = lerp(Color(0xFF03050A), deepCol, 0.35f)

    val kick = reactor.kickPulse * intensity.coerceIn(0.4f, 1.8f)
    val planetRadius = if (isPortrait) {
        min(w * 0.86f, zoneH * 1.18f) * (1f + kick * 0.03f)
    } else {
        min(w, h) * (0.98f + kick * 0.035f)
    }
    val center = if (isPortrait) {
        Offset(w * 0.5f, h + planetRadius * 0.24f)
    } else {
        Offset(w * 0.92f, h * 0.50f)
    }

    // Subtle deep-space stars inside the planet half
    for (s in 0 until 45) {
        val sx = hashFloat(s * 37 + 1) * w
        val sy = topBound + hashFloat(s * 53 + 7) * zoneH
        val twinkle = 0.25f + 0.55f * (0.5f + 0.5f * sin(phase * 1.4f + s * 2.1f))
        drawCircle(
            color = highlightCol.copy(alpha = twinkle * 0.50f),
            radius = 1.0f + hashFloat(s * 11) * 1.3f,
            center = Offset(sx, sy)
        )
    }

    // Blazing atmospheric corona halo
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.Transparent,
                baseCol.copy(alpha = (0.36f + kick * 0.28f).coerceIn(0f, 0.78f)),
                highlightCol.copy(alpha = (0.64f + kick * 0.28f).coerceIn(0f, 0.95f)),
                baseCol.copy(alpha = 0.16f + kick * 0.12f),
                Color.Transparent
            ),
            center = center,
            radius = planetRadius * 1.16f
        ),
        radius = planetRadius * 1.16f,
        center = center
    )

    // Obsidian rocky planet body
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF03050A),
                Color(0xFF05080F),
                bodyTint
            ),
            center = center,
            radius = planetRadius
        ),
        radius = planetRadius,
        center = center
    )

    // Electric tectonic lightning fissures across the visible curved hemisphere
    val shockRadius = (reactor.warpOffset * 0.45f) % 1f
    val arcStart = if (isPortrait) PI.toFloat() * 1.12f else PI.toFloat() * 0.62f
    for (v in 0 until 9) {
        val baseAngle = arcStart + v * 0.095f * PI.toFloat()
        val path = Path()
        val steps = 16
        var started = false
        for (st in 0..steps) {
            val t = st.toFloat() / steps.toFloat()
            val rad = planetRadius * (0.98f - t * 0.62f)
            val jitter = sin(t * 14f + v * 2.3f + phase * 1.6f + reactor.kickStep * 1.7f) * 0.045f +
                sin(t * 29f - v * 1.1f + reactor.kickStep * 3.1f) * 0.02f
            val ang = baseAngle + jitter + (t * 0.28f * if (v % 2 == 0) 1f else -1f)
            val px = center.x + cos(ang) * rad
            val py = center.y + sin(ang) * rad
            if (!started) {
                path.moveTo(px, py)
                started = true
            } else {
                path.lineTo(px, py)
            }
        }
        val waveHit = exp(-((shockRadius - (v / 9f)) * 5.2f) * ((shockRadius - (v / 9f)) * 5.2f))
        val crackEnergy = (0.38f + frame.bass * 0.45f + kick * 0.65f + waveHit * 0.45f).coerceIn(0.25f, 1.0f)
        drawPath(
            path = path,
            color = baseCol.copy(alpha = crackEnergy * 0.62f),
            style = Stroke(width = 7f + kick * 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = path,
            color = lerp(highlightCol, Color.White, (crackEnergy - 0.35f).coerceIn(0f, 1f)),
            style = Stroke(width = 2.0f + kick * 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }

    // Razor-sharp glowing atmosphere rim arc
    drawCircle(
        color = lerp(highlightCol, Color.White, (kick * 0.45f).coerceIn(0f, 0.8f)),
        radius = planetRadius,
        center = center,
        style = Stroke(width = 3.5f + kick * 3.5f)
    )
    canvas.restore()
}

/**
 * Video 3: Neon Frequency Lines (formerly Cyber Santa)
 * Stripped down strictly to 4 glowing horizontal neon lines, each reacting
 * independently to a dedicated frequency: Kick, Snare, Hi-Hat, and Vocal.
 */
internal fun DrawScope.drawCyberSanta(
    frame: AudioAnalysisFrame,
    phase: Float,
    intensity: Float,
    reactor: KickReactorState
) {
    val w = size.width
    val h = size.height
    drawRect(color = Color.Black)

    val inten = intensity.coerceIn(0.4f, 1.8f)
    val levels = floatArrayOf(
        maxOf(frame.kick, reactor.kickPulse * 0.7f).coerceIn(0f, 1f),
        frame.snare.coerceIn(0f, 1f),
        frame.hat.coerceIn(0f, 1f),
        frame.vocal.coerceIn(0f, 1f)
    )
    val lineColors = arrayOf(
        Color(0xFFFF2424), // Kick: vivid crimson-red
        Color(0xFFFF9624), // Snare: electric amber-orange
        Color(0xFF28E6FF), // Hi-Hat: bright cyan
        Color(0xFFFF46C8)  // Vocal: hot magenta-pink
    )
    val freqs = floatArrayOf(2.4f, 4.8f, 9.5f, 3.6f)
    val speeds = floatArrayOf(1.6f, 2.5f, 4.4f, 2.1f)
    val steps = 56
    val maxAmp = h * 0.085f

    for (i in 0 until 4) {
        val level = (levels[i] * inten).coerceIn(0f, 1.4f)
        val yBase = h * (0.20f + i * 0.20f)
        val path = Path()
        for (s in 0..steps) {
            val u = s.toFloat() / steps.toFloat()
            val x = u * w
            val env = sin(u * PI.toFloat())
            val wave = sin(u * freqs[i] * PI.toFloat() + phase * speeds[i] + i * 1.3f) *
                (0.35f + 0.65f * sin(u * freqs[i] * 0.5f * PI.toFloat() - phase * 1.2f))
            val y = yBase + wave * maxAmp * level * env
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val c = lineColors[i]
        val glowAlpha = (0.18f + level * 0.55f).coerceIn(0.14f, 0.90f)
        drawPath(
            path = path,
            color = c.copy(alpha = glowAlpha * 0.55f),
            style = Stroke(width = 14f + level * 14f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = path,
            color = c.copy(alpha = (0.45f + level * 0.55f).coerceIn(0.35f, 1f)),
            style = Stroke(width = 5f + level * 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = path,
            color = lerp(c, Color.White, (0.45f + level * 0.4f).coerceIn(0.4f, 0.92f)),
            style = Stroke(width = 1.8f + level * 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

/**
 * Video 4: Dark Red Neon Cyberpunk Star Tunnel
 * Endless 5-pointed star metallic corridor rushing into a blazing rose-white core.
 * Kicks surge warp speed forward, twist the star tunnel, and ignite bright neon arcs.
 */
internal fun DrawScope.drawStarTunnel(
    frame: AudioAnalysisFrame,
    phase: Float,
    intensity: Float,
    reactor: KickReactorState
) {
    val w = size.width
    val h = size.height
    drawRect(color = Color(0xFF0A0103))

    val cx = w * 0.5f
    val cy = h * 0.5f
    val maxR = sqrt(w * w + h * h) * 0.58f
    val kick = reactor.kickPulse * intensity.coerceIn(0.4f, 1.8f)
    val twistDir = if ((reactor.kickStep and 1) == 0) 1f else -1f
    val baseRot = phase * 0.16f + twistDir * reactor.kickPulse * 0.14f

    val ringCount = 12
    for (i in 0 until ringCount) {
        val rawZ = ((i.toFloat() / ringCount.toFloat()) - (reactor.warpOffset * 0.55f) % 1f + 1f) % 1f
        val z = rawZ.coerceIn(0.02f, 1f)
        val rOuter = maxR / (z * 3.8f + 0.32f)
        val rInner = rOuter * 0.50f
        val path = Path()
        val rot = baseRot - z * 0.35f
        for (p in 0 until 10) {
            val ang = rot + (p * PI.toFloat() / 5f) - PI.toFloat() * 0.5f
            val r = if (p % 2 == 0) rOuter else rInner
            val px = cx + cos(ang) * r
            val py = cy + sin(ang) * r
            if (p == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        val depthFade = (1f - z).coerceIn(0.08f, 1f)
        val ribGlow = depthFade * (0.42f + kick * 0.55f + frame.treble * 0.25f)
        drawPath(
            path = path,
            color = Color(0xFF700816).copy(alpha = (ribGlow * 0.72f).coerceIn(0.08f, 0.9f)),
            style = Stroke(width = 2.0f + depthFade * 10f)
        )
        drawPath(
            path = path,
            color = lerp(Color(0xFFFF1A40), Color(0xFFFFB8CC), (depthFade * 0.6f + kick * 0.3f).coerceIn(0f, 1f)),
            style = Stroke(width = 1.0f + depthFade * 2.5f)
        )
    }

    for (p in 0 until 10) {
        val ang = baseRot + (p * PI.toFloat() / 5f) - PI.toFloat() * 0.5f
        val ex = cx + cos(ang) * maxR * 1.25f
        val ey = cy + sin(ang) * maxR * 1.25f
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFFFDCE8), Color(0xFFFF173C), Color(0xFF3A030B)),
                start = Offset(cx, cy),
                end = Offset(ex, ey)
            ),
            start = Offset(cx, cy),
            end = Offset(ex, ey),
            strokeWidth = if (p % 2 == 0) 2.5f + kick * 2f else 1.2f
        )
    }

    for (a in 0 until 4) {
        val arcZ = ((a * 0.25f) + reactor.warpOffset * 0.9f) % 1f
        val arcR = min(w, h) * (0.08f + arcZ * arcZ * 0.85f)
        rotate(degrees = (a * 90f + phase * 42f + reactor.kickStep * 25f), pivot = Offset(cx, cy)) {
            drawArc(
                color = lerp(Color(0xFFFF1740), Color.White, arcZ * 0.45f),
                startAngle = -35f,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = Offset(cx - arcR, cy - arcR),
                size = Size(arcR * 2f, arcR * 2f),
                style = Stroke(width = 2.0f + arcZ * 5.0f + kick * 3f, cap = StrokeCap.Round)
            )
        }
    }

    val coreRadius = min(w, h) * (0.14f + kick * 0.09f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White,
                Color(0xFFFFCBE0).copy(alpha = 0.92f),
                Color(0xFFFF143B).copy(alpha = 0.58f),
                Color.Transparent
            ),
            center = Offset(cx, cy),
            radius = coreRadius * 2.1f
        ),
        radius = coreRadius * 2.1f,
        center = Offset(cx, cy)
    )
}

/**
 * Video 5: Feel the Thunderstorm (Crimson Storm)
 * Minimum default brightness atmospheric storm clouds with branching lightning
 * looping smoothly: original crimson/rose -> blue -> red -> gold -> orange -> original.
 */
internal fun DrawScope.drawCrimsonStorm(
    frame: AudioAnalysisFrame,
    phase: Float,
    intensity: Float,
    reactor: KickReactorState
) {
    val w = size.width
    val h = size.height
    val kick = reactor.kickPulse * intensity.coerceIn(0.35f, 1.5f)
    val (deepCol, midCol, rimCol) = crimsonStormLoopColor(currentWallTimeSec())
    val minBright = 0.24f

    // Very dark moody storm canyon background (minimum brightness by default)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                scaleBrightness(deepCol, 0.55f),
                scaleBrightness(midCol, minBright),
                scaleBrightness(deepCol, 0.45f)
            )
        )
    )

    // Restrained internal lightning glow behind cloud canyon
    val boltCenterX = w * (0.38f + 0.28f * hashFloat(reactor.kickStep * 19 + 7))
    val glowHighlight = lerp(rimCol, Color.White, 0.35f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                glowHighlight.copy(alpha = (0.08f + kick * 0.22f).coerceIn(0f, 0.36f)),
                rimCol.copy(alpha = (0.06f + kick * 0.16f).coerceIn(0f, 0.28f)),
                midCol.copy(alpha = 0.08f),
                Color.Transparent
            ),
            center = Offset(boltCenterX, h * 0.45f),
            radius = maxOf(w, h) * (0.52f + kick * 0.18f)
        ),
        radius = maxOf(w, h) * 0.72f,
        center = Offset(boltCenterX, h * 0.45f)
    )

    // Billowing volumetric cloud banks tinted by active loop palette
    for (c in 0 until 26) {
        val side = if (c % 2 == 0) -1f else 1f
        val driftY = ((hashFloat(c * 23 + 3) + phase * 0.025f) % 1f) * h * 1.25f - h * 0.12f
        val distFromCanyon = 0.16f + 0.34f * hashFloat(c * 41 + 9)
        val cx = boltCenterX + side * w * distFromCanyon + sin(phase * 0.5f + c) * w * 0.025f
        val r = min(w, h) * (0.14f + 0.16f * hashFloat(c * 67 + 5)) * (1f + kick * 0.06f)
        val lit = (0.12f + kick * 0.35f + frame.bass * 0.10f).coerceIn(0.08f, 0.52f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    scaleBrightness(lerp(rimCol, Color.White, lit * 0.28f), minBright + lit * 0.42f).copy(alpha = 0.85f),
                    scaleBrightness(midCol, minBright + 0.08f).copy(alpha = 0.82f),
                    scaleBrightness(deepCol, 0.65f).copy(alpha = 0.45f),
                    Color.Transparent
                ),
                center = Offset(cx - side * r * 0.22f, driftY),
                radius = r
            ),
            radius = r,
            center = Offset(cx, driftY)
        )
    }

    // Restrained branching lightning bolt firing on kicks
    val boltAlpha = (0.12f + kick * 0.36f).coerceIn(0.08f, 0.52f)
    val mainBolt = Path()
    var bx = boltCenterX
    var by = 0f
    mainBolt.moveTo(bx, by)
    val segments = 14
    val seedBase = reactor.kickStep * 97
    for (s in 1..segments) {
        bx += (hashFloat(seedBase + s * 13) - 0.5f) * w * 0.16f
        by = (s.toFloat() / segments.toFloat()) * h
        mainBolt.lineTo(bx, by)
        if (s in 3..10 && (s % 2 == 0)) {
            val branch = Path()
            var brX = bx
            var brY = by
            branch.moveTo(brX, brY)
            val dir = if (hashFloat(seedBase + s * 29) > 0.5f) 1f else -1f
            for (b in 1..4) {
                brX += dir * (0.04f + hashFloat(seedBase + s * 7 + b) * 0.06f) * w
                brY += h * 0.055f
                branch.lineTo(brX, brY)
            }
            drawPath(
                path = branch,
                color = rimCol.copy(alpha = boltAlpha * 0.55f),
                style = Stroke(width = 4.5f + kick * 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = branch,
                color = lerp(rimCol, Color.White, 0.65f).copy(alpha = boltAlpha * 0.85f),
                style = Stroke(width = 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
    drawPath(
        path = mainBolt,
        color = rimCol.copy(alpha = boltAlpha * 0.50f),
        style = Stroke(width = 12f + kick * 8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = mainBolt,
        color = lerp(rimCol, Color.White, 0.72f).copy(alpha = boltAlpha),
        style = Stroke(width = 2.6f + kick * 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}
