package com.example.ui.touch

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.model.TouchEffectType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val SparkAuraBlue = Color(0xFF289EFF)
private val SparkIceBlue = Color(0xFFA2ECFF)
private val SparkWhiteCore = Color(0xFFFFFFFF)

private val FireDeepOrange = Color(0xFFFF4518)
private val FireAmber = Color(0xFFFF9826)
private val FireGoldCore = Color(0xFFFFEAB0)

private val IceDeepCyan = Color(0xFF5DAEFF)
private val IceGlacialBlue = Color(0xFF96ECFF)
private val IceFrostWhite = Color(0xFFF3FDFF)

private val CrackShadow = Color(0xFF0A1420)
private val CrackRefraction = Color(0xFFCDE9FF)
private val CrackHighlight = Color(0xFFFFFFFF)

/**
 * Draws a single procedural touch impact onto a Compose [DrawScope] at its exact touch origin.
 * Shared across the global overlay and the Settings live preview stage / mini effect badges.
 */
fun DrawScope.drawTouchImpact(impact: TouchImpactInstance, progress: Float) {
    if (progress !in 0f..1f) return
    val radiusPx = impact.radiusDp.dp.toPx()
    if (radiusPx <= 1f) return

    val center = Offset(impact.xPx, impact.yPx)
    val baseAlpha = (TouchImpactEngine.envelopeAlpha(progress, impact.type, impact.seed) *
        impact.intensity.alphaScale).coerceIn(0f, 1f)
    if (baseAlpha <= 0.004f) return

    when (impact.type) {
        TouchEffectType.ELECTRIC_SPARK -> drawElectricSpark(impact, center, radiusPx, progress, baseAlpha)
        TouchEffectType.FIRE -> drawFireBurst(impact, center, radiusPx, progress, baseAlpha)
        TouchEffectType.ICE -> drawIceFrost(impact, center, radiusPx, progress, baseAlpha)
        TouchEffectType.CRACK -> drawGlassCrack(impact, center, radiusPx, progress, baseAlpha)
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
    // Smooth outward reach easing (snappy strike, delicate settle)
    val reach = easeOutCubic((progress / 0.24f).coerceIn(0f, 1f)) * (0.86f + 0.14f * progress)
    val glowStrokeScale = radiusPx * 0.14f

    // Subtle localized electric halo — intentionally restrained, never a flash
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                SparkIceBlue.copy(alpha = alpha * 0.26f),
                SparkAuraBlue.copy(alpha = alpha * 0.10f),
                Color.Transparent
            ),
            center = center,
            radius = radiusPx * 0.62f
        ),
        radius = radiusPx * 0.62f,
        center = center
    )

    // Layer 1: soft electric-blue glow filament
    for (seg in impact.segments) {
        if (seg.order > reach + 0.15f) continue
        val p0 = Offset(center.x + seg.x0 * radiusPx * reach, center.y + seg.y0 * radiusPx * reach)
        val p1 = Offset(center.x + seg.x1 * radiusPx * reach, center.y + seg.y1 * radiusPx * reach)
        val w = (glowStrokeScale * seg.widthRatio).coerceAtLeast(1.4f)
        drawLine(
            color = SparkAuraBlue.copy(alpha = alpha * (if (seg.depth == 0) 0.42f else 0.28f)),
            start = p0,
            end = p1,
            strokeWidth = w,
            cap = StrokeCap.Round
        )
    }

    // Layer 2: icy-blue plasma edge
    val midStroke = (1.6f * density / 2.5f).coerceIn(1.0f, 2.8f)
    for (seg in impact.segments) {
        if (seg.order > reach + 0.15f) continue
        val p0 = Offset(center.x + seg.x0 * radiusPx * reach, center.y + seg.y0 * radiusPx * reach)
        val p1 = Offset(center.x + seg.x1 * radiusPx * reach, center.y + seg.y1 * radiusPx * reach)
        drawLine(
            color = SparkIceBlue.copy(alpha = alpha * (if (seg.depth == 0) 0.80f else 0.58f)),
            start = p0,
            end = p1,
            strokeWidth = (midStroke * seg.widthRatio).coerceAtLeast(0.75f),
            cap = StrokeCap.Round
        )
    }

    // Layer 3: razor-thin pure white hot core
    val coreStroke = (0.85f * density / 2.5f).coerceIn(0.6f, 1.5f)
    for (seg in impact.segments) {
        if (seg.order > reach + 0.15f) continue
        val p0 = Offset(center.x + seg.x0 * radiusPx * reach, center.y + seg.y0 * radiusPx * reach)
        val p1 = Offset(center.x + seg.x1 * radiusPx * reach, center.y + seg.y1 * radiusPx * reach)
        drawLine(
            color = SparkWhiteCore.copy(alpha = alpha * (if (seg.depth == 0) 0.96f else 0.72f)),
            start = p0,
            end = p1,
            strokeWidth = (coreStroke * seg.widthRatio).coerceAtLeast(0.5f),
            cap = StrokeCap.Round
        )
    }

    // Microscopic pinpoint discharge core right at the finger tip
    drawCircle(
        color = SparkWhiteCore.copy(alpha = alpha * 0.92f),
        radius = (2.0f.dp.toPx() * (1f - progress * 0.65f)).coerceAtLeast(0.5f),
        center = center
    )

    // Tiny escaping electric micro-sparks
    for (pt in impact.particles) {
        val localP = ((progress - pt.delay) / (1f - pt.delay).coerceAtLeast(0.1f)).coerceIn(0f, 1f)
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
            radius = (pt.sizeDp.dp.toPx() * (1f - localP * 0.45f)).coerceAtLeast(0.6f),
            center = pos
        )
    }
}

private fun DrawScope.drawFireBurst(
    impact: TouchImpactInstance,
    center: Offset,
    radiusPx: Float,
    progress: Float,
    alpha: Float
) {
    val rise = easeOutCubic(progress)

    // Soft ember warmth at exact touch origin
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                FireGoldCore.copy(alpha = alpha * 0.34f),
                FireAmber.copy(alpha = alpha * 0.18f),
                FireDeepOrange.copy(alpha = alpha * 0.06f),
                Color.Transparent
            ),
            center = Offset(center.x, center.y - radiusPx * 0.08f * rise),
            radius = radiusPx * 0.72f
        ),
        radius = radiusPx * 0.72f,
        center = Offset(center.x, center.y - radiusPx * 0.08f * rise)
    )

    // Teardrop curling flame tongues rising upward
    val path = Path()
    for (flame in impact.flames) {
        val grow = easeOutCubic((progress / 0.28f).coerceIn(0f, 1f))
        val shrink = (1f - progress * 0.35f).coerceAtLeast(0.2f)
        val length = radiusPx * flame.lengthNorm * grow * (0.85f + 0.30f * rise)
        val width = radiusPx * flame.widthNorm * shrink
        val curl = sin(progress * 9f + flame.phase) * radiusPx * flame.curlNorm

        val dirX = cos(flame.angleRad)
        val dirY = sin(flame.angleRad) - 0.32f * rise
        val tipX = center.x + dirX * length + curl
        val tipY = center.y + dirY * length
        val perpX = -dirY
        val perpY = dirX

        val baseOffsetX = center.x + dirX * radiusPx * 0.08f
        val baseOffsetY = center.y + dirY * radiusPx * 0.08f

        path.reset()
        path.moveTo(baseOffsetX - perpX * width * 0.42f, baseOffsetY - perpY * width * 0.42f)
        path.quadraticTo(
            center.x + dirX * length * 0.48f - perpX * width * 0.72f + curl * 0.3f,
            center.y + dirY * length * 0.48f - perpY * width * 0.72f,
            tipX,
            tipY
        )
        path.quadraticTo(
            center.x + dirX * length * 0.48f + perpX * width * 0.72f + curl * 0.3f,
            center.y + dirY * length * 0.48f + perpY * width * 0.72f,
            baseOffsetX + perpX * width * 0.42f,
            baseOffsetY + perpY * width * 0.42f
        )
        path.close()

        drawPath(
            path = path,
            brush = Brush.linearGradient(
                colors = listOf(
                    FireGoldCore.copy(alpha = alpha * 0.72f),
                    FireAmber.copy(alpha = alpha * 0.62f),
                    FireDeepOrange.copy(alpha = alpha * 0.32f)
                ),
                start = Offset(baseOffsetX, baseOffsetY),
                end = Offset(tipX, tipY)
            )
        )
    }

    // Glowing drifting embers
    for (pt in impact.particles) {
        val localP = ((progress - pt.delay) / (1f - pt.delay).coerceAtLeast(0.1f)).coerceIn(0f, 1f)
        if (localP <= 0f || localP >= 1f) continue
        val dist = radiusPx * pt.speedNorm * easeOutCubic(localP)
        val driftY = -radiusPx * 0.48f * localP * localP
        val pos = Offset(
            center.x + cos(pt.angleRad) * dist + sin(localP * 10f + pt.spinRad) * 2.dp.toPx(),
            center.y + sin(pt.angleRad) * dist + driftY
        )
        val pAlpha = alpha * (1f - localP) * 0.95f
        val pColor = if (pt.colorMix > 0.55f) FireGoldCore else FireAmber
        drawCircle(
            color = pColor.copy(alpha = pAlpha),
            radius = (pt.sizeDp.dp.toPx() * (1f - localP * 0.5f)).coerceAtLeast(0.55f),
            center = pos
        )
    }
}

private fun DrawScope.drawIceFrost(
    impact: TouchImpactInstance,
    center: Offset,
    radiusPx: Float,
    progress: Float,
    alpha: Float
) {
    val grow = easeOutCubic((progress / 0.25f).coerceIn(0f, 1f))
    val shimmerRadius = radiusPx * 0.56f * grow

    // Subtle frosted radial veil
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                IceFrostWhite.copy(alpha = alpha * 0.28f),
                IceGlacialBlue.copy(alpha = alpha * 0.14f),
                Color.Transparent
            ),
            center = center,
            radius = shimmerRadius.coerceAtLeast(1f)
        ),
        radius = shimmerRadius.coerceAtLeast(1f),
        center = center
    )

    // Hexagonal frost inner ring
    val hexPath = Path()
    val hexR = radiusPx * 0.34f * grow
    for (i in 0 until 6) {
        val a = impact.rotationOffsetRad + i * (PI.toFloat() / 3f)
        val px = center.x + cos(a) * hexR
        val py = center.y + sin(a) * hexR
        if (i == 0) hexPath.moveTo(px, py) else hexPath.lineTo(px, py)
    }
    hexPath.close()
    drawPath(
        path = hexPath,
        color = IceGlacialBlue.copy(alpha = alpha * 0.52f),
        style = Stroke(width = 0.9.dp.toPx())
    )

    // Six-fold dendritic frost star arms & side needles
    for (seg in impact.segments) {
        val localGrow = ((grow - seg.order * 0.3f) / 0.7f).coerceIn(0f, 1f)
        if (localGrow <= 0f) continue
        val p0 = Offset(center.x + seg.x0 * radiusPx * grow, center.y + seg.y0 * radiusPx * grow)
        val p1 = Offset(
            p0.x + (seg.x1 - seg.x0) * radiusPx * grow * localGrow,
            p0.y + (seg.y1 - seg.y0) * radiusPx * grow * localGrow
        )
        drawLine(
            color = IceDeepCyan.copy(alpha = alpha * 0.38f),
            start = p0,
            end = p1,
            strokeWidth = (2.1.dp.toPx() * seg.widthRatio),
            cap = StrokeCap.Round
        )
        drawLine(
            color = IceFrostWhite.copy(alpha = alpha * (if (seg.depth == 0) 0.92f else 0.75f)),
            start = p0,
            end = p1,
            strokeWidth = (0.9.dp.toPx() * seg.widthRatio),
            cap = StrokeCap.Round
        )
    }

    // Faceted diamond ice shards drifting outward
    val shardPath = Path()
    for (pt in impact.particles) {
        val localP = ((progress - pt.delay) / (1f - pt.delay).coerceAtLeast(0.1f)).coerceIn(0f, 1f)
        if (localP <= 0f || localP >= 1f) continue
        val dist = radiusPx * (0.28f + pt.speedNorm * easeOutCubic(localP) * 0.78f)
        val cx = center.x + cos(pt.angleRad) * dist
        val cy = center.y + sin(pt.angleRad) * dist
        val s = pt.sizeDp.dp.toPx() * (1f - localP * 0.45f)
        val rot = pt.angleRad + pt.spinRad * localP
        val dx = cos(rot) * s
        val dy = sin(rot) * s
        val px = -sin(rot) * s * 0.55f
        val py = cos(rot) * s * 0.55f

        shardPath.reset()
        shardPath.moveTo(cx + dx, cy + dy)
        shardPath.lineTo(cx + px, cy + py)
        shardPath.lineTo(cx - dx, cy - dy)
        shardPath.lineTo(cx - px, cy - py)
        shardPath.close()

        val color = if (pt.colorMix > 0.45f) IceFrostWhite else IceGlacialBlue
        drawPath(
            path = shardPath,
            color = color.copy(alpha = alpha * (1f - localP) * 0.88f)
        )
    }
}

private fun DrawScope.drawGlassCrack(
    impact: TouchImpactInstance,
    center: Offset,
    radiusPx: Float,
    progress: Float,
    alpha: Float
) {
    val spread = easeOutCubic((progress / 0.16f).coerceIn(0f, 1f))
    val offsetPx = 0.75.dp.toPx()

    // Subtle dark micro-depth underneath the refractive crack line so it reads on bright buttons too
    for (seg in impact.segments) {
        if (seg.order > spread + 0.05f) continue
        val segT = ((spread - seg.order) / 0.28f).coerceIn(0f, 1f)
        val p0 = Offset(center.x + seg.x0 * radiusPx, center.y + seg.y0 * radiusPx)
        val p1 = Offset(
            p0.x + (seg.x1 - seg.x0) * radiusPx * segT,
            p0.y + (seg.y1 - seg.y0) * radiusPx * segT
        )
        drawLine(
            color = CrackShadow.copy(alpha = alpha * 0.42f),
            start = Offset(p0.x + offsetPx, p0.y + offsetPx),
            end = Offset(p1.x + offsetPx, p1.y + offsetPx),
            strokeWidth = (1.35.dp.toPx() * seg.widthRatio).coerceAtLeast(0.55f),
            cap = StrokeCap.Round
        )
    }

    // Concentric web links
    for (link in impact.webLinks) {
        if (spread < link.order) continue
        val linkAlpha = ((spread - link.order) / 0.25f).coerceIn(0f, 1f) * alpha * 0.65f
        val p0 = Offset(center.x + link.x0 * radiusPx, center.y + link.y0 * radiusPx)
        val p1 = Offset(center.x + link.x1 * radiusPx, center.y + link.y1 * radiusPx)
        drawLine(
            color = CrackRefraction.copy(alpha = linkAlpha),
            start = p0,
            end = p1,
            strokeWidth = 0.7.dp.toPx(),
            cap = StrokeCap.Round
        )
    }

    // Primary razor-sharp refractive crack & white specular highlight
    for (seg in impact.segments) {
        if (seg.order > spread + 0.05f) continue
        val segT = ((spread - seg.order) / 0.28f).coerceIn(0f, 1f)
        val p0 = Offset(center.x + seg.x0 * radiusPx, center.y + seg.y0 * radiusPx)
        val p1 = Offset(
            p0.x + (seg.x1 - seg.x0) * radiusPx * segT,
            p0.y + (seg.y1 - seg.y0) * radiusPx * segT
        )
        drawLine(
            color = CrackRefraction.copy(alpha = alpha * 0.78f),
            start = p0,
            end = p1,
            strokeWidth = (1.1.dp.toPx() * seg.widthRatio).coerceAtLeast(0.5f),
            cap = StrokeCap.Round
        )
        drawLine(
            color = CrackHighlight.copy(alpha = alpha * 0.90f),
            start = p0,
            end = p1,
            strokeWidth = (0.55.dp.toPx() * seg.widthRatio).coerceAtLeast(0.35f),
            cap = StrokeCap.Round
        )
    }

    // Tiny impact chip ring right at exact finger contact point
    drawCircle(
        color = CrackHighlight.copy(alpha = alpha * 0.85f),
        radius = (2.6.dp.toPx() * (0.7f + 0.3f * spread)),
        center = center,
        style = Stroke(width = 0.8.dp.toPx())
    )
}

private fun easeOutCubic(t: Float): Float {
    val inv = 1f - t.coerceIn(0f, 1f)
    return 1f - inv * inv * inv
}
