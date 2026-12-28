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

    fun step(kickStrength: Float, rawKickCount: Int, dtSec: Float) {
        val dt = dtSec.coerceIn(0.001f, 0.1f)
        val clampedKick = kickStrength.coerceIn(0f, 1f)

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
        } else {
            kickPulse = maxOf(clampedKick * 0.9f, kickPulse * exp(-dt * 4.2f))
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
    }
}

private fun hashFloat(seed: Int): Float {
    var x = seed * 374761393 + 668265263
    x = (x xor (x shr 13)) * 1274126177
    return ((x xor (x shr 16)) and 0x7FFFFFFF).toFloat() / 2147483647f
}

/**
 * Video 1: Blue Shift Gradients / Displacement VIII
 * 76 overlapping translucent frosted-glass capsule pills on pure black.
 * Kicks toggle the entire cluster between magenta-violet and electric cobalt-blue,
 * flare bright specular pill rims, and push vertical displacement outward.
 */
internal fun DrawScope.drawBlueShiftCapsules(
    frame: AudioAnalysisFrame,
    phase: Float,
    intensity: Float,
    reactor: KickReactorState
) {
    val w = size.width
    val h = size.height
    drawRect(color = Color.Black)

    val cx = w * 0.5f
    val cy = h * 0.5f
    val clusterRx = min(w * 0.36f, h * 0.28f)
    val clusterRy = h * 0.42f
    val vocalBlue = ((frame.mid * 0.7f + frame.bass * 0.2f) > 0.55f)
    val blueMix = (reactor.kickShift * 0.85f + if (vocalBlue) 0.25f else 0f).coerceIn(0f, 1f)
    val kickPush = reactor.kickPulse * intensity.coerceIn(0.4f, 1.8f)
    val spec = frame.spectrum

    val violetCore = Color(0xFF8B2CFF)
    val magentaEdge = Color(0xFFFF3DA8)
    val blueCore = Color(0xFF1A6BFF)
    val cyanEdge = Color(0xFF42DCFF)

    val baseCore = lerp(violetCore, blueCore, blueMix)
    val baseEdge = lerp(magentaEdge, cyanEdge, blueMix)

    for (i in 0 until 76) {
        val u = hashFloat(i * 17 + 3) * 2f - 1f
        val v = hashFloat(i * 31 + 11) * 2f - 1f
        // Concentrate smoothly into an oval silhouette
        val ovalScale = 1f / maxOf(1f, sqrt(u * u + v * v))
        val nx = u * (0.45f + 0.55f * hashFloat(i * 43 + 7)) * ovalScale
        val ny = v * (0.45f + 0.55f * hashFloat(i * 59 + 19)) * ovalScale

        val bandIdx = (i * spec.size / 76).coerceIn(0, (spec.size - 1).coerceAtLeast(0))
        val bandEnergy = if (spec.isNotEmpty()) (spec[bandIdx] * intensity).coerceIn(0f, 1.4f) else 0.2f
        val flareHash = sin(phase * (1.2f + hashFloat(i * 13) * 1.6f) + i * 1.7f + reactor.kickStep * 2.1f)
        val isLit = (flareHash > 0.76f) || (i % 7 == (reactor.kickStep % 7) && reactor.kickPulse > 0.25f)

        val pillW = (clusterRx * (0.14f + 0.14f * hashFloat(i * 71 + 5))).coerceAtLeast(10f)
        val pillH = (clusterRy * (0.20f + 0.28f * hashFloat(i * 97 + 13)) * (0.85f + bandEnergy * 0.35f + kickPush * 0.14f)).coerceAtLeast(24f)

        val dispY = sin(phase * 0.9f + i * 0.7f) * h * 0.018f * (1f + kickPush * 1.3f)
        val px = cx + nx * clusterRx * (1f + kickPush * 0.08f) - pillW * 0.5f
        val py = cy + ny * clusterRy * (1f + kickPush * 0.06f) + dispY - pillH * 0.5f

        val tintShift = hashFloat(i * 23 + 29)
        val fillCol = lerp(baseCore, baseEdge, tintShift * 0.7f + (if (isLit) 0.3f else 0f))
        val fillAlpha = (0.10f + bandEnergy * 0.18f + (if (isLit) 0.20f else 0f)).coerceIn(0.06f, 0.58f)

        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    fillCol.copy(alpha = fillAlpha * 1.15f),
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

        val rimColor = if (isLit) lerp(baseEdge, Color.White, 0.55f + reactor.kickPulse * 0.35f) else baseEdge
        val rimAlpha = (0.26f + bandEnergy * 0.35f + (if (isLit) 0.42f else 0f)).coerceIn(0.18f, 0.98f)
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
            style = Stroke(width = if (isLit) 2.2f else 1.2f)
        )
    }
}

/**
 * Video 2: Electric Planet (Space)
 * Curved obsidian planet limb against pure black space with cyan atmospheric rim
 * and jagged electric-blue energy fissures surging outward on every kick.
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

    val kick = reactor.kickPulse * intensity.coerceIn(0.4f, 1.8f)
    val planetRadius = min(w, h) * (0.98f + kick * 0.035f)
    val center = Offset(w * 0.92f, h * 0.50f)

    // Subtle deep-space stars
    for (s in 0 until 45) {
        val sx = hashFloat(s * 37 + 1) * w
        val sy = hashFloat(s * 53 + 7) * h
        val twinkle = 0.25f + 0.55f * (0.5f + 0.5f * sin(phase * 1.4f + s * 2.1f))
        drawCircle(
            color = Color(0xFFB5ECFF).copy(alpha = twinkle * 0.55f),
            radius = 1.0f + hashFloat(s * 11) * 1.3f,
            center = Offset(sx, sy)
        )
    }

    // Blazing cyan-blue atmospheric corona halo
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.Transparent,
                Color(0xFF0A4BFF).copy(alpha = (0.36f + kick * 0.28f).coerceIn(0f, 0.78f)),
                Color(0xFF56DCFF).copy(alpha = (0.68f + kick * 0.28f).coerceIn(0f, 0.98f)),
                Color(0xFF0C5BFF).copy(alpha = 0.16f + kick * 0.12f),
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
                Color(0xFF050B1C),
                Color(0xFF0B245C)
            ),
            center = center,
            radius = planetRadius
        ),
        radius = planetRadius,
        center = center
    )

    // Electric tectonic lightning fissures across the visible curved hemisphere
    val shockRadius = (reactor.warpOffset * 0.45f) % 1f
    for (v in 0 until 9) {
        val baseAngle = PI.toFloat() * (0.62f + v * 0.095f)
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
            color = Color(0xFF1E78FF).copy(alpha = crackEnergy * 0.62f),
            style = Stroke(width = 7f + kick * 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = path,
            color = lerp(Color(0xFF5CE1FF), Color.White, (crackEnergy - 0.35f).coerceIn(0f, 1f)),
            style = Stroke(width = 2.0f + kick * 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }

    // Razor-sharp glowing atmosphere rim arc
    drawCircle(
        color = lerp(Color(0xFF3CCBFF), Color.White, (kick * 0.45f).coerceIn(0f, 0.8f)),
        radius = planetRadius,
        center = center,
        style = Stroke(width = 3.5f + kick * 3.5f)
    )
}

/**
 * Video 3: Glowing Neon Cyberpunk Santa Claus
 * Rotating stylized segmented mecha-Santa bust on pure black with glowing red/orange
 * neon conduit tubes and dramatic kick-alternating strobe lighting presets.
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

    val cx = w * 0.5f
    val cy = h * 0.52f
    val s = min(w, h) * 0.34f * (1f + reactor.kickPulse * 0.055f * intensity.coerceIn(0.4f, 1.6f))
    val yaw = sin(phase * 0.9f + reactor.kickStep * 0.8f) * 0.32f
    val shiftX = yaw * s * 0.42f
    val mode = reactor.lightingMode
    // Alternate between Full Armor, Wireframe Silhouette, Left Rim Strobe, and Visor Flash on every kick
    val armorAlpha = when (mode) {
        0 -> 0.92f
        1 -> 0.14f
        2 -> 0.48f
        else -> 0.62f
    }
    val neonBoost = (0.72f + reactor.kickPulse * 0.55f * intensity.coerceIn(0.5f, 1.6f)).coerceIn(0.5f, 1.4f)
    val neonRed = Color(0xFFFF361C)
    val neonOrange = Color(0xFFFF8C2B)

    // Back glowing crimson ambient aura
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                neonRed.copy(alpha = (0.28f * neonBoost).coerceIn(0f, 0.55f)),
                Color.Transparent
            ),
            center = Offset(cx + shiftX * 0.3f, cy),
            radius = s * 1.65f
        ),
        radius = s * 1.65f,
        center = Offset(cx + shiftX * 0.3f, cy)
    )

    // Segmented metallic chin & lower chassis
    drawRoundRect(
        brush = Brush.horizontalGradient(
            colors = listOf(
                Color(0xFF280606).copy(alpha = armorAlpha),
                Color(0xFF9C1616).copy(alpha = armorAlpha),
                Color(0xFF1D0404).copy(alpha = armorAlpha)
            ),
            startX = cx - s * 0.68f,
            endX = cx + s * 0.68f
        ),
        topLeft = Offset(cx - s * 0.62f + shiftX * 0.4f, cy - s * 0.05f),
        size = Size(s * 1.24f, s * 0.88f),
        cornerRadius = CornerRadius(s * 0.38f, s * 0.38f)
    )

    // Mecha buckle mouthplate
    drawRoundRect(
        color = Color(0xFFDADADA).copy(alpha = armorAlpha * 0.9f),
        topLeft = Offset(cx - s * 0.32f + shiftX * 0.85f, cy + s * 0.16f),
        size = Size(s * 0.64f, s * 0.42f),
        cornerRadius = CornerRadius(s * 0.12f, s * 0.12f),
        style = Stroke(width = s * 0.09f)
    )

    // Segmented metallic Santa hat cone
    val hatPath = Path().apply {
        moveTo(cx - s * 0.72f + shiftX * 0.3f, cy - s * 0.38f)
        quadraticTo(cx - s * 0.12f + shiftX * 0.6f, cy - s * 1.28f, cx + s * 0.56f - shiftX * 0.35f, cy - s * 0.96f)
        quadraticTo(cx + s * 0.72f + shiftX * 0.2f, cy - s * 0.58f, cx + s * 0.72f + shiftX * 0.3f, cy - s * 0.38f)
        close()
    }
    drawPath(
        path = hatPath,
        brush = Brush.linearGradient(
            colors = listOf(
                Color(0xFF420606).copy(alpha = armorAlpha),
                Color(0xFFD41E22).copy(alpha = armorAlpha),
                Color(0xFF280304).copy(alpha = armorAlpha)
            ),
            start = Offset(cx - s * 0.7f, cy - s),
            end = Offset(cx + s * 0.7f, cy - s * 0.35f)
        )
    )
    // Hat white fur rim & pom-pom
    drawRoundRect(
        color = Color(0xFFECEFF4).copy(alpha = armorAlpha),
        topLeft = Offset(cx - s * 0.76f + shiftX * 0.3f, cy - s * 0.48f),
        size = Size(s * 1.52f, s * 0.22f),
        cornerRadius = CornerRadius(s * 0.11f, s * 0.11f)
    )
    drawCircle(
        color = Color(0xFFF5F8FF).copy(alpha = maxOf(armorAlpha, 0.45f)),
        radius = s * 0.17f,
        center = Offset(cx + s * 0.62f - shiftX * 0.4f, cy - s * 0.88f)
    )

    // Sculpted chrome mustache
    val leftStache = Path().apply {
        moveTo(cx + shiftX * 0.95f, cy - s * 0.02f)
        cubicTo(
            cx - s * 0.32f + shiftX * 0.8f, cy - s * 0.14f,
            cx - s * 0.78f + shiftX * 0.6f, cy + s * 0.06f,
            cx - s * 0.88f + shiftX * 0.45f, cy + s * 0.20f
        )
        quadraticTo(
            cx - s * 0.42f + shiftX * 0.7f, cy + s * 0.30f,
            cx + shiftX * 0.95f, cy + s * 0.10f
        )
        close()
    }
    val rightStache = Path().apply {
        moveTo(cx + shiftX * 0.95f, cy - s * 0.02f)
        cubicTo(
            cx + s * 0.32f + shiftX * 0.8f, cy - s * 0.14f,
            cx + s * 0.78f + shiftX * 0.6f, cy + s * 0.06f,
            cx + s * 0.88f + shiftX * 0.45f, cy + s * 0.20f
        )
        quadraticTo(
            cx + s * 0.42f + shiftX * 0.7f, cy + s * 0.30f,
            cx + shiftX * 0.95f, cy + s * 0.10f
        )
        close()
    }
    drawPath(leftStache, color = Color(0xFFE8ECF2).copy(alpha = armorAlpha))
    drawPath(rightStache, color = Color(0xFFE8ECF2).copy(alpha = armorAlpha))

    // Glowing red-orange visor eyes (always bright even in silhouette kick mode!)
    val eyeGlow = (0.75f + reactor.kickPulse * 0.4f).coerceIn(0.6f, 1f)
    val leftEye = Offset(cx - s * 0.28f + shiftX * 0.85f, cy - s * 0.16f)
    val rightEye = Offset(cx + s * 0.28f + shiftX * 0.85f, cy - s * 0.16f)
    for (eye in listOf(leftEye, rightEye)) {
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White, neonRed.copy(alpha = eyeGlow), Color.Transparent),
                center = eye,
                radius = s * 0.22f
            ),
            radius = s * 0.22f,
            center = eye
        )
        drawCircle(color = Color.White, radius = s * 0.055f, center = eye)
    }

    // Orbiting neon red-orange conduit tubes
    for (wIdx in 0 until 5) {
        val tubePhase = phase * (1.2f + wIdx * 0.18f) + reactor.kickStep * 0.9f
        val tubePath = Path().apply {
            val yBase = cy + s * (0.20f + wIdx * 0.13f)
            moveTo(cx - s * 0.68f + shiftX * 0.5f, yBase - s * 0.12f)
            cubicTo(
                cx - s * 0.28f + sin(tubePhase) * s * 0.2f, yBase + s * 0.34f,
                cx + s * 0.28f + cos(tubePhase) * s * 0.2f, yBase + s * 0.26f,
                cx + s * 0.68f + shiftX * 0.5f, yBase - s * 0.10f
            )
        }
        drawPath(
            path = tubePath,
            color = neonRed.copy(alpha = (0.55f * neonBoost).coerceIn(0.25f, 0.95f)),
            style = Stroke(width = 7f + reactor.kickPulse * 4f, cap = StrokeCap.Round)
        )
        drawPath(
            path = tubePath,
            color = lerp(neonOrange, Color.White, (reactor.kickPulse * 0.5f).coerceIn(0f, 0.7f)),
            style = Stroke(width = 2.4f, cap = StrokeCap.Round)
        )
    }

    // Rim strobe flash on modes 2 & 3
    if (mode >= 2 && reactor.kickPulse > 0.18f) {
        val flashSide = if (mode == 2) w * 0.15f else w * 0.85f
        drawRect(
            brush = Brush.horizontalGradient(
                colors = if (mode == 2) {
                    listOf(Color.White.copy(alpha = reactor.kickPulse * 0.20f), Color.Transparent)
                } else {
                    listOf(Color.Transparent, Color.White.copy(alpha = reactor.kickPulse * 0.20f))
                },
                startX = 0f,
                endX = w
            )
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(neonOrange.copy(alpha = reactor.kickPulse * 0.22f), Color.Transparent),
                center = Offset(flashSide, cy - s * 0.3f),
                radius = s * 1.4f
            ),
            radius = s * 1.4f,
            center = Offset(flashSide, cy - s * 0.3f)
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

    // Scrolling concentric 5-pointed star metallic corridor ribs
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

    // Perspective laser rails shooting straight from the star core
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

    // Flying neon curved wire arcs whipping past the camera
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

    // Blazing white-pink star core at the vanishing point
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
 * Billowing crimson/rose-magenta storm clouds illuminated from inside by jagged
 * branching golden-white lightning strikes triggered on every kick.
 */
internal fun DrawScope.drawCrimsonStorm(
    frame: AudioAnalysisFrame,
    phase: Float,
    intensity: Float,
    reactor: KickReactorState
) {
    val w = size.width
    val h = size.height
    val kick = reactor.kickPulse * intensity.coerceIn(0.4f, 1.8f)

    // Deep plum-burgundy storm canyon background
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF280515),
                Color(0xFF541028),
                Color(0xFF1D040E)
            )
        )
    )

    // Internal lightning flash glow behind the cloud canyon
    val boltCenterX = w * (0.38f + 0.28f * hashFloat(reactor.kickStep * 19 + 7))
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFFFF4CC).copy(alpha = (0.38f + kick * 0.58f).coerceIn(0f, 0.98f)),
                Color(0xFFFF7A30).copy(alpha = (0.28f + kick * 0.42f).coerceIn(0f, 0.85f)),
                Color(0xFFC82850).copy(alpha = 0.24f),
                Color.Transparent
            ),
            center = Offset(boltCenterX, h * 0.45f),
            radius = maxOf(w, h) * (0.55f + kick * 0.22f)
        ),
        radius = maxOf(w, h) * 0.77f,
        center = Offset(boltCenterX, h * 0.45f)
    )

    // Billowing crimson-rose volumetric cloud banks along left & right canyon walls
    for (c in 0 until 26) {
        val side = if (c % 2 == 0) -1f else 1f
        val driftY = ((hashFloat(c * 23 + 3) + phase * 0.025f) % 1f) * h * 1.25f - h * 0.12f
        val distFromCanyon = 0.16f + 0.34f * hashFloat(c * 41 + 9)
        val cx = boltCenterX + side * w * distFromCanyon + sin(phase * 0.5f + c) * w * 0.025f
        val r = min(w, h) * (0.14f + 0.16f * hashFloat(c * 67 + 5)) * (1f + kick * 0.06f)
        val lit = (0.25f + kick * 0.65f + frame.bass * 0.20f).coerceIn(0.2f, 1.0f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    lerp(Color(0xFFD65670), Color(0xFFFFC09A), lit * 0.45f).copy(alpha = 0.88f),
                    Color(0xFF7D1B3B).copy(alpha = 0.86f),
                    Color(0xFF280515).copy(alpha = 0.42f),
                    Color.Transparent
                ),
                center = Offset(cx - side * r * 0.22f, driftY),
                radius = r
            ),
            radius = r,
            center = Offset(cx, driftY)
        )
    }

    // Jagged branching golden-white lightning bolt firing on kicks
    val boltAlpha = (0.35f + kick * 0.85f).coerceIn(0.22f, 1f)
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
                color = Color(0xFFFF8C3A).copy(alpha = boltAlpha * 0.65f),
                style = Stroke(width = 5f + kick * 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = branch,
                color = Color(0xFFFFF4D6).copy(alpha = boltAlpha * 0.9f),
                style = Stroke(width = 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
    drawPath(
        path = mainBolt,
        color = Color(0xFFFF7A2F).copy(alpha = boltAlpha * 0.58f),
        style = Stroke(width = 14f + kick * 10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = mainBolt,
        color = Color(0xFFFFF9E0).copy(alpha = boltAlpha),
        style = Stroke(width = 3.2f + kick * 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}
