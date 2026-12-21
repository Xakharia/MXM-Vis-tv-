package com.example.ui.touch

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.example.model.TouchEffectType
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

private val SparkAuraBlue = Color(0xFF289EFF)
private val SparkIceBlue = Color(0xFFA2ECFF)
private val SparkWhiteCore = Color(0xFFFFFFFF)

/**
 * Draws a single procedural Electric Spark onto a Compose [DrawScope] at its exact touch origin.
 * Stroke widths and halo scale cleanly with [TouchImpactInstance.holdScale] up to 3x size.
 */
fun DrawScope.drawTouchImpact(impact: TouchImpactInstance, progress: Float) {
    if (progress !in 0f..1f) return
    val radiusPx = impact.radiusDp.dp.toPx()
    if (radiusPx <= 1f) return

    val center = Offset(impact.xPx, impact.yPx)
    val baseAlpha = (TouchImpactEngine.envelopeAlpha(progress, impact.type, impact.seed) *
        impact.intensity.alphaScale * if (impact.isHeld) 1.15f else 1.0f).coerceIn(0f, 1f)
    if (baseAlpha <= 0.004f) return

    when (impact.type) {
        TouchEffectType.ELECTRIC_SPARK -> drawElectricSpark(impact, center, radiusPx, progress, baseAlpha)
        TouchEffectType.NONE -> Unit
    }
}

private fun DrawScope.drawElectricSpark(
    impact: TouchImpactInstance,
    center: Offset,
    radiusPx: Float,
    progress: Float,
    alpha: Float
) {
    val reach = if (impact.isHeld) {
        1.0f
    } else {
        easeOutCubic((progress / 0.24f).coerceIn(0f, 1f)) * (0.86f + 0.14f * progress)
    }
    val thicknessBoost = (1f + (impact.holdScale - 1f) * 0.35f).coerceIn(1f, 1.7f)
    val glowStrokeScale = radiusPx * 0.12f

    // Localized electric halo scaling smoothly up to 3x radius
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                SparkIceBlue.copy(alpha = alpha * 0.28f),
                SparkAuraBlue.copy(alpha = alpha * 0.12f),
                Color.Transparent
            ),
            center = center,
            radius = radiusPx * 0.68f
        ),
        radius = radiusPx * 0.68f,
        center = center
    )

    // Layer 1: soft electric-blue glow filament
    for (seg in impact.segments) {
        if (!impact.isHeld && seg.order > reach + 0.15f) continue
        val p0 = Offset(center.x + seg.x0 * radiusPx * reach, center.y + seg.y0 * radiusPx * reach)
        val p1 = Offset(center.x + seg.x1 * radiusPx * reach, center.y + seg.y1 * radiusPx * reach)
        val w = (glowStrokeScale * seg.widthRatio).coerceAtLeast(1.4f)
        drawLine(
            color = SparkAuraBlue.copy(alpha = alpha * (if (seg.depth == 0) 0.44f else 0.30f)),
            start = p0,
            end = p1,
            strokeWidth = w,
            cap = StrokeCap.Round
        )
    }

    // Layer 2: icy-blue plasma edge
    val midStroke = ((1.6f * density / 2.5f) * thicknessBoost).coerceIn(1.0f, 4.2f)
    for (seg in impact.segments) {
        if (!impact.isHeld && seg.order > reach + 0.15f) continue
        val p0 = Offset(center.x + seg.x0 * radiusPx * reach, center.y + seg.y0 * radiusPx * reach)
        val p1 = Offset(center.x + seg.x1 * radiusPx * reach, center.y + seg.y1 * radiusPx * reach)
        drawLine(
            color = SparkIceBlue.copy(alpha = alpha * (if (seg.depth == 0) 0.84f else 0.60f)),
            start = p0,
            end = p1,
            strokeWidth = (midStroke * seg.widthRatio).coerceAtLeast(0.75f),
            cap = StrokeCap.Round
        )
    }

    // Layer 3: razor-thin pure white hot core
    val coreStroke = ((0.85f * density / 2.5f) * thicknessBoost).coerceIn(0.6f, 2.3f)
    for (seg in impact.segments) {
        if (!impact.isHeld && seg.order > reach + 0.15f) continue
        val p0 = Offset(center.x + seg.x0 * radiusPx * reach, center.y + seg.y0 * radiusPx * reach)
        val p1 = Offset(center.x + seg.x1 * radiusPx * reach, center.y + seg.y1 * radiusPx * reach)
        drawLine(
            color = SparkWhiteCore.copy(alpha = alpha * (if (seg.depth == 0) 0.96f else 0.74f)),
            start = p0,
            end = p1,
            strokeWidth = (coreStroke * seg.widthRatio).coerceAtLeast(0.5f),
            cap = StrokeCap.Round
        )
    }

    // Glowing discharge core right at the fingertip
    drawCircle(
        color = SparkWhiteCore.copy(alpha = alpha * 0.94f),
        radius = (2.0f.dp.toPx() * thicknessBoost * (if (impact.isHeld) 1.0f else (1f - progress * 0.65f))).coerceAtLeast(0.5f),
        center = center
    )

    // Escaping electric micro-sparks
    for (pt in impact.particles) {
        val localP = if (impact.isHeld) {
            ((progress * 2.1f + pt.delay * 3f) % 1f)
        } else {
            ((progress - pt.delay) / (1f - pt.delay).coerceAtLeast(0.1f)).coerceIn(0f, 1f)
        }
        if (localP <= 0f || localP >= 1f) continue
        val dist = radiusPx * pt.speedNorm * easeOutCubic(localP)
        val pos = Offset(
            center.x + cos(pt.angleRad) * dist,
            center.y + sin(pt.angleRad) * dist
        )
        val pAlpha = alpha * (1f - localP) * 0.9f
        val pColor = if (pt.colorMix > 0.45f) SparkWhiteCore else SparkIceBlue
        drawCircle(
            color = pColor.copy(alpha = pAlpha),
            radius = (pt.sizeDp.dp.toPx() * thicknessBoost * (1f - localP * 0.45f)).coerceAtLeast(0.6f),
            center = pos
        )
    }
}

private fun easeOutCubic(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return 1f - (1f - c).pow(3)
}
