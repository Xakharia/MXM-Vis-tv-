package com.example.ui.visualizer

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.opengl.GLES20
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.Color
import com.example.model.AudioAnalysisFrame
import com.example.model.KineticLyricColorMode
import com.example.model.LyricEngineStyle
import com.example.model.LyricsUiState
import com.example.model.PlaybackMetadata
import com.example.model.VisualizerConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Shared ordered-layer scene engines that run INSIDE the active renderer (OpenGL ES, Filament 3D,
 * Direct 2D SurfaceView, or Standard Canvas):
 *
 *   Layer 0: Visualizer scene (handled by active engine)
 *   Layer 1: Depth-layered glitter particles ([StageLayerGlitterEngine]) — mutually exclusive with smoke
 *   Layer 2: Lightning bolts + radial flashlight ([StageLayerLightningEngine])
 *   Layer 3: Back volumetric smoke (from [GlobalSmokeController]) — mutually exclusive with glitter
 *   Layer 4: Lyrics engine (Kinetic word-highlight & standard/preset lines via [StageLayerLyricsRenderer])
 *   Layer 5: Front foreground smoke wisps (from [GlobalSmokeController]) — mutually exclusive with glitter
 */

internal class StageLayerLightningEngine {
    companion object {
        const val MAX_SEGMENTS = 20
    }

    val segX0 = FloatArray(MAX_SEGMENTS)
    val segY0 = FloatArray(MAX_SEGMENTS)
    val segX1 = FloatArray(MAX_SEGMENTS)
    val segY1 = FloatArray(MAX_SEGMENTS)
    val segWidth = FloatArray(MAX_SEGMENTS)
    val segAlpha = FloatArray(MAX_SEGMENTS)
    var segmentCount: Int = 0
        private set

    var flashEnv: Float = 0f
        private set
    var flashCenterX: Float = 0f
        private set
    var flashCenterY: Float = 0.25f
        private set
    var boltEnv: Float = 0f
        private set

    private var cooldownSec: Float = 0f
    private var seedCounter: Int = 19

    fun step(
        dtSec: Float,
        frame: AudioAnalysisFrame,
        intensity: Float,
        isSlowMode: Boolean,
        lightningEnabled: Boolean = true,
        strobeEnabled: Boolean = true,
        lightningIntensity: Float = 1.0f,
        strobeIntensity: Float = 1.0f
    ) {
        val dt = dtSec.coerceIn(0.001f, 0.05f)
        cooldownSec = (cooldownSec - dt).coerceAtLeast(0f)

        val kick = (frame.kick * intensity).coerceIn(0f, 1.4f)
        val snare = (frame.snare * intensity).coerceIn(0f, 1.4f)
        val hit = (frame.isBeat && (kick > 0.32f || frame.beatIntensity > 0.48f)) ||
            kick > 0.56f ||
            snare > 0.68f

        val minCooldown = if (isSlowMode) 0.72f else 0.36f
        if ((lightningEnabled || strobeEnabled) && hit && cooldownSec <= 0f) {
            cooldownSec = minCooldown
            val strength = maxOf(kick, snare * 0.85f, frame.beatIntensity).coerceIn(0.35f, 1.0f)
            if (strobeEnabled) {
                flashEnv = maxOf(flashEnv, (strength * 0.56f * strobeIntensity).coerceIn(0f, 1.35f))
            }
            if (lightningEnabled) {
                boltEnv = (strength * lightningIntensity).coerceIn(0f, 1.6f)
                buildBolt()
            } else {
                boltEnv = 0f
                segmentCount = 0
            }
        } else {
            // Soft strobe decay + snappy lightning bolt decay
            if (!strobeEnabled) {
                flashEnv = 0f
            } else {
                flashEnv *= exp((-dt * 5.2f).toDouble()).toFloat()
                if (flashEnv < 0.008f) flashEnv = 0f
            }
            if (!lightningEnabled) {
                boltEnv = 0f
                segmentCount = 0
            } else {
                boltEnv *= exp((-dt * 8.2f).toDouble()).toFloat()
                if (boltEnv < 0.02f) {
                    boltEnv = 0f
                    segmentCount = 0
                }
            }
        }
    }

    private fun buildBolt() {
        seedCounter = seedCounter * 1103515245 + 12345
        val rng = Random(seedCounter)
        val startX = (rng.nextFloat() * 1.4f - 0.7f)
        val endX = (startX + (rng.nextFloat() - 0.5f) * 0.65f).coerceIn(-0.92f, 0.92f)
        flashCenterX = startX * 0.7f
        flashCenterY = 0.35f + rng.nextFloat() * 0.35f

        var outIdx = 0
        val mainSteps = 10
        var prevX = startX
        var prevY = 1.02f
        var branchStartX = startX
        var branchStartY = 0.4f
        val branchAt = 3 + rng.nextInt(3)

        for (i in 1..mainSteps) {
            if (outIdx >= MAX_SEGMENTS) break
            val t = i / mainSteps.toFloat()
            val targetX = startX + (endX - startX) * t
            val jitter = if (i < mainSteps) (rng.nextFloat() - 0.5f) * 0.24f else 0f
            val nx = (targetX + jitter).coerceIn(-0.96f, 0.96f)
            val ny = 1.02f - t * 1.85f
            segX0[outIdx] = prevX
            segY0[outIdx] = prevY
            segX1[outIdx] = nx
            segY1[outIdx] = ny
            segWidth[outIdx] = (0.020f * (1f - t * 0.45f)).coerceAtLeast(0.008f)
            segAlpha[outIdx] = 1.0f - t * 0.18f
            outIdx++
            if (i == branchAt) {
                branchStartX = nx
                branchStartY = ny
            }
            prevX = nx
            prevY = ny
        }

        // Secondary fork branch
        var bx = branchStartX
        var by = branchStartY
        val dir = if (branchStartX > 0f) -1f else 1f
        val branchSteps = 5
        for (i in 1..branchSteps) {
            if (outIdx >= MAX_SEGMENTS) break
            val nx = (bx + dir * (0.08f + rng.nextFloat() * 0.12f)).coerceIn(-0.98f, 0.98f)
            val ny = by - (0.14f + rng.nextFloat() * 0.16f)
            segX0[outIdx] = bx
            segY0[outIdx] = by
            segX1[outIdx] = nx
            segY1[outIdx] = ny
            segWidth[outIdx] = 0.011f * (1f - i * 0.12f)
            segAlpha[outIdx] = 0.72f * (1f - i * 0.14f)
            outIdx++
            bx = nx
            by = ny
        }
        segmentCount = outIdx
    }
}

/**
 * Renders both Kinetic-style animated lyrics (with word-by-word highlight & cinema colors)
 * and standard/preset lyrics straight into a reusable ARGB_8888 Bitmap for GPU texture blit
 * (OpenGL ES & Filament 3D) or direct Canvas draw inside the same rendering engine.
 */
internal class StageLayerLyricsRenderer {
    private var cachedBitmap: Bitmap? = null
    private var cachedCanvas: AndroidCanvas? = null

    private var cachedKey: String = ""
    private var cachedW: Int = 0
    private var cachedH: Int = 0
    var contentVersion: Long = 0L
        private set

    private val activePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.LEFT
    }
    private val nextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.argb(175, 224, 232, 245)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textAlign = Paint.Align.LEFT
    }
    private val wordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val bgPillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /**
     * Updates the cached bitmap if lyrics, active word, animation bucket, color, or dimensions changed.
     * Returns null when there are no lyrics to render.
     */
    fun getOrRenderBitmap(
        screenW: Int,
        screenH: Int,
        lyricsState: LyricsUiState,
        playback: PlaybackMetadata,
        frame: AudioAnalysisFrame,
        config: VisualizerConfig,
        primaryColor: Color,
        secondaryColor: Color,
        isTvHost: Boolean
    ): Bitmap? {
        val lines = lyricsState.lyrics?.lines.orEmpty()
        val activeLine = lines.getOrNull(lyricsState.activeLineIndex)
        val activeText = activeLine?.text.orEmpty().trim()
        val nextText = lines.getOrNull(lyricsState.activeLineIndex + 1)?.text.orEmpty().trim()
        if (activeText.isEmpty() && nextText.isEmpty()) return null

        val texW = screenW.coerceIn(320, if (isTvHost) 1280 else 1024)
        val texH = (texW * (screenH.toFloat() / screenW.coerceAtLeast(1).toFloat()))
            .roundToInt()
            .coerceIn(180, if (isTvHost) 720 else 640)

        val isKinetic = config.lyricEngineStyle == LyricEngineStyle.KINETIC
        val words = if (isKinetic && activeText.isNotEmpty()) {
            activeText.split(Regex("\\s+")).filter { it.isNotBlank() }
        } else emptyList()

        // Word-level timing inside active line
        val activeWordIdx = if (words.isNotEmpty() && activeLine != null) {
            val nextStart = lines.getOrNull(lyricsState.activeLineIndex + 1)?.timeMs
                ?: (activeLine.timeMs + 4000L)
            val lineDur = (nextStart - activeLine.timeMs).coerceIn(600L, 12000L)
            val elapsed = (playback.positionMs - lyricsState.syncOffsetMs - activeLine.timeMs).coerceAtLeast(0L)
            ((elapsed.toFloat() / lineDur.toFloat()) * words.size).toInt().coerceIn(0, words.lastIndex)
        } else -1

        // Quantize bass pulse to 6 buckets to stay super fast on low-end TVs while staying fluid
        val pulseBucket = if (isKinetic) (frame.bass * 5f).roundToInt().coerceIn(0, 5) else 0
        val colorKey = when {
            !isKinetic -> "plain"
            config.cinemaColorMode == KineticLyricColorMode.ARTWORK_NEON -> "art_${primaryColor.toArgbFast()}"
            else -> config.cinemaColorMode.name
        }
        val key = "${config.lyricEngineStyle.name}|$activeText|$nextText|$activeWordIdx|$pulseBucket|$colorKey|${config.cinemaOpacity.roundToInt()}"

        if (cachedBitmap != null && !cachedBitmap!!.isRecycled &&
            key == cachedKey && texW == cachedW && texH == cachedH
        ) {
            return cachedBitmap
        }

        val bmp = cachedBitmap?.takeIf { !it.isRecycled && it.width == texW && it.height == texH }
            ?: run {
                cachedBitmap?.recycle()
                Bitmap.createBitmap(texW, texH, Bitmap.Config.ARGB_8888).also {
                    cachedBitmap = it
                    cachedCanvas = AndroidCanvas(it)
                }
            }
        val canvas = cachedCanvas ?: return null
        canvas.drawColor(AndroidColor.TRANSPARENT, PorterDuff.Mode.CLEAR)

        val padX = (texW * 0.06f).roundToInt()
        val maxTextW = (texW - padX * 2).coerceAtLeast(80)
        val opacityMul = if (isKinetic) config.cinemaOpacity.coerceIn(0.35f, 1.0f) else 1.0f

        if (isKinetic && words.isNotEmpty()) {
            val accentArgb = resolveAccentColor(config, primaryColor, secondaryColor)
            val pulseScale = 1f + (pulseBucket / 5f) * 0.09f
            val baseWordSize = (texH * 0.088f * config.cinemaScale.coerceIn(0.75f, 1.35f)).coerceIn(24f, 68f)

            // Arrange words cleanly in 1..3 balanced rows so NOTHING crops on left/right!
            val rows = mutableListOf<MutableList<Int>>()
            var curRow = mutableListOf<Int>()
            var curWidth = 0f
            wordPaint.textSize = baseWordSize
            val spaceW = baseWordSize * 0.34f
            for (i in words.indices) {
                val wMeasure = wordPaint.measureText(words[i]) * 1.15f
                if (curRow.isNotEmpty() && curWidth + spaceW + wMeasure > maxTextW) {
                    rows.add(curRow)
                    curRow = mutableListOf(i)
                    curWidth = wMeasure
                } else {
                    curRow.add(i)
                    curWidth += (if (curRow.size > 1) spaceW else 0f) + wMeasure
                }
            }
            if (curRow.isNotEmpty()) rows.add(curRow)

            val rowH = baseWordSize * 1.28f
            val totalH = rows.size * rowH
            var y = ((texH - totalH) * 0.50f).coerceAtLeast(texH * 0.12f) + baseWordSize * 0.85f

            for (row in rows) {
                var rowTotalW = 0f
                val measures = FloatArray(row.size)
                for (j in row.indices) {
                    val idx = row[j]
                    val isActive = idx == activeWordIdx
                    val sc = if (isActive) 1.12f * pulseScale else 0.94f
                    wordPaint.textSize = baseWordSize * sc
                    val mw = wordPaint.measureText(words[idx])
                    measures[j] = mw
                    rowTotalW += mw + (if (j > 0) spaceW else 0f)
                }
                val fitScale = if (rowTotalW > maxTextW) (maxTextW / rowTotalW).coerceIn(0.55f, 1f) else 1f
                var cursorX = (texW - rowTotalW * fitScale) * 0.5f

                for (j in row.indices) {
                    val idx = row[j]
                    val word = words[idx]
                    val isActive = idx == activeWordIdx
                    val isPast = idx < activeWordIdx
                    val sc = (if (isActive) 1.12f * pulseScale else 0.94f) * fitScale
                    val drawW = measures[j] * fitScale
                    val cx = cursorX + drawW * 0.5f
                    wordPaint.textSize = baseWordSize * sc

                    if (isActive) {
                        val glowColor = AndroidColor.argb(
                            (185 * opacityMul).roundToInt(),
                            AndroidColor.red(accentArgb),
                            AndroidColor.green(accentArgb),
                            AndroidColor.blue(accentArgb)
                        )
                        wordPaint.color = AndroidColor.argb(
                            (255 * opacityMul).roundToInt(),
                            255, 255, 255
                        )
                        wordPaint.setShadowLayer(16f * fitScale, 0f, 0f, glowColor)
                    } else if (isPast) {
                        wordPaint.color = AndroidColor.argb(
                            (215 * opacityMul).roundToInt(),
                            AndroidColor.red(accentArgb),
                            AndroidColor.green(accentArgb),
                            AndroidColor.blue(accentArgb)
                        )
                        wordPaint.setShadowLayer(8f, 0f, 2f, AndroidColor.argb(145, 0, 0, 0))
                    } else {
                        wordPaint.color = AndroidColor.argb(
                            (165 * opacityMul).roundToInt(),
                            228, 236, 248
                        )
                        wordPaint.setShadowLayer(6f, 0f, 2f, AndroidColor.argb(130, 0, 0, 0))
                    }
                    canvas.drawText(word, cx, y, wordPaint)
                    cursorX += drawW + spaceW * fitScale
                }
                y += rowH
            }

            // Subtle next-line preview below Kinetic line
            if (nextText.isNotEmpty()) {
                nextPaint.textSize = (texH * 0.040f).coerceIn(13f, 28f)
                nextPaint.color = AndroidColor.argb((135 * opacityMul).roundToInt(), 210, 222, 240)
                nextPaint.setShadowLayer(6f, 0f, 2f, AndroidColor.argb(150, 0, 0, 0))
                val nextLayout = StaticLayout.Builder.obtain(nextText, 0, nextText.length, nextPaint, maxTextW)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setMaxLines(1)
                    .setIncludePad(false)
                    .build()
                val ny = (y + texH * 0.01f).coerceAtMost(texH - texH * 0.12f)
                canvas.save()
                canvas.translate(padX.toFloat(), ny)
                nextLayout.draw(canvas)
                canvas.restore()
            }
        } else {
            // Plain / preset multi-line lyric style (RTL-aware, zero clipping, no heavy boxes)
            activePaint.textSize = (texH * 0.084f).coerceIn(22f, 62f)
            activePaint.setShadowLayer(12f, 0f, 3f, AndroidColor.argb(200, 0, 0, 0))
            nextPaint.textSize = (texH * 0.044f).coerceIn(14f, 32f)
            nextPaint.color = AndroidColor.argb(175, 224, 232, 245)
            nextPaint.setShadowLayer(8f, 0f, 2f, AndroidColor.argb(170, 0, 0, 0))

            val activeLayout = if (activeText.isNotEmpty()) {
                StaticLayout.Builder.obtain(activeText, 0, activeText.length, activePaint, maxTextW)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setLineSpacing(0f, 1.12f)
                    .setMaxLines(3)
                    .setIncludePad(false)
                    .build()
            } else null
            val nextLayout = if (nextText.isNotEmpty()) {
                StaticLayout.Builder.obtain(nextText, 0, nextText.length, nextPaint, maxTextW)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setLineSpacing(0f, 1.08f)
                    .setMaxLines(2)
                    .setIncludePad(false)
                    .build()
            } else null

            val gap = texH * 0.030f
            val totalH = (activeLayout?.height ?: 0) +
                (if (activeLayout != null && nextLayout != null) gap.roundToInt() else 0) +
                (nextLayout?.height ?: 0)
            var y = ((texH - totalH) * 0.48f).coerceAtLeast(texH * 0.08f)
            if (activeLayout != null) {
                canvas.save()
                canvas.translate(padX.toFloat(), y)
                activeLayout.draw(canvas)
                canvas.restore()
                y += activeLayout.height + gap
            }
            if (nextLayout != null) {
                canvas.save()
                canvas.translate(padX.toFloat(), y)
                nextLayout.draw(canvas)
                canvas.restore()
            }
        }

        cachedKey = key
        cachedW = texW
        cachedH = texH
        contentVersion++
        return bmp
    }

    private fun resolveAccentColor(config: VisualizerConfig, primary: Color, secondary: Color): Int {
        return when (config.cinemaColorMode) {
            KineticLyricColorMode.ARTWORK_NEON -> {
                val r = (primary.red * 255f).roundToInt().coerceIn(80, 255)
                val g = (primary.green * 255f).roundToInt().coerceIn(80, 255)
                val b = (primary.blue * 255f).roundToInt().coerceIn(80, 255)
                AndroidColor.rgb(r, g, b)
            }
            KineticLyricColorMode.WHITE -> AndroidColor.rgb(245, 248, 255)
            KineticLyricColorMode.SLOW_RGB -> {
                val r = (secondary.red * 255f).roundToInt().coerceIn(90, 255)
                val g = (secondary.green * 255f).roundToInt().coerceIn(90, 255)
                val b = (secondary.blue * 255f).roundToInt().coerceIn(90, 255)
                AndroidColor.rgb(r, g, b)
            }
        }
    }

    private fun Color.toArgbFast(): Int =
        ((alpha * 255f).roundToInt() shl 24) or
            ((red * 255f).roundToInt() shl 16) or
            ((green * 255f).roundToInt() shl 8) or
            (blue * 255f).roundToInt()

    fun release() {
        cachedBitmap?.recycle()
        cachedBitmap = null
        cachedCanvas = null
        cachedKey = ""
        cachedW = 0
        cachedH = 0
    }
}

/**
 * Zero-allocation OpenGL ES 2.0/3.0 compositor drawing Layers 1–5 in strict Z-order
 * inside the SAME GLES render pass as the visualizer:
 *   Layer 1: Depth-layered Glitter (tiny shining star-glints far + blurred bokeh near)
 *   Layer 2: Lightning & Flashlight
 *   Layer 3: Back Smoke (mutually exclusive with Glitter)
 *   Layer 4: Lyrics (Kinetic or Plain/Preset)
 *   Layer 5: Front Smoke (mutually exclusive with Glitter)
 */
internal class UnifiedGlLayerOverlayRenderer {
    private val maxQuads = 220
    private val floatsPerVert = 6 // x, y, r, g, b, a
    private val vertsPerQuad = 6  // 2 triangles (non-indexed for GLES2 simplicity & speed)
    private val vertexData = FloatArray(maxQuads * vertsPerQuad * floatsPerVert)
    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(vertexData.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    // Dedicated glitter vertex buffer: x, y, u, v, r, g, b, a, shine, blur (10 floats/vert)
    private val maxGlitterQuads = 160
    private val gFloatsPerVert = 10
    private val glitterData = FloatArray(maxGlitterQuads * vertsPerQuad * gFloatsPerVert)
    private val glitterBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(glitterData.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private var colorProgramId = 0
    private var aPosLoc = -1
    private var aColLoc = -1

    private var glitterProgramId = 0
    private var gPosLoc = -1
    private var gUvLoc = -1
    private var gColLoc = -1
    private var gPropsLoc = -1

    private var smokeBackTexId = 0
    private var smokeFrontTexId = 0
    private var lastSmokeVersion = -1L

    val glitterEngine = StageLayerGlitterEngine(maxParticles = 160)
    val lightningEngine = StageLayerLightningEngine()
    val lyricsRenderer = StageLayerLyricsRenderer()
    private var lastUploadedLyricVersion = -1L

    private companion object {
        const val VERT_SHADER = """
            attribute vec2 aPos;
            attribute vec4 aCol;
            varying vec4 vCol;
            void main() {
                vCol = aCol;
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """
        const val FRAG_SHADER = """
            precision mediump float;
            varying vec4 vCol;
            void main() {
                gl_FragColor = vCol;
            }
        """

        const val GLITTER_VERT_SHADER = """
            attribute vec2 aPos;
            attribute vec2 aUv;
            attribute vec4 aCol;
            attribute vec2 aProps;
            varying vec2 vUv;
            varying vec4 vCol;
            varying vec2 vProps;
            void main() {
                vUv = aUv;
                vCol = aCol;
                vProps = aProps;
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """
        const val GLITTER_FRAG_SHADER = """
            precision mediump float;
            varying vec2 vUv;
            varying vec4 vCol;
            varying vec2 vProps;
            void main() {
                vec2 p = vUv * 2.0 - 1.0;
                float r2 = dot(p, p);
                if (r2 > 1.0) discard;
                float r = sqrt(r2);
                float shine = vProps.x;
                float blur = vProps.y;

                // Near bokeh particles: velvety Gaussian blur falloff with soft luminous rim
                float bokeh = exp(-r2 * mix(4.6, 2.35, blur)) * smoothstep(1.0, 0.55, r);
                float bokehGlow = bokeh * (0.72 + 0.18 * (1.0 - blur));

                // Far specks: pinpoint bright specular core + 4-point star glint cross rays
                float core = exp(-r2 * 18.0);
                float rayX = exp(-abs(p.y) * 18.0) * exp(-abs(p.x) * 2.8);
                float rayY = exp(-abs(p.x) * 18.0) * exp(-abs(p.y) * 2.8);
                float star = (rayX + rayY) * shine * 0.95;
                float farGlow = (core * (0.78 + 0.95 * shine) + star) * smoothstep(1.0, 0.25, r);

                float mask = mix(farGlow, bokehGlow, step(0.15, blur));
                vec3 col = vCol.rgb * mask * vCol.a;
                // Add crisp white specular sparkle tip on far shining specks
                if (blur < 0.15 && shine > 0.18) {
                    col += vec3(1.0) * (core * 0.55 + star * 0.65) * shine * vCol.a;
                }
                gl_FragColor = vec4(col, mask * vCol.a);
            }
        """
    }

    fun initGl() {
        if (colorProgramId == 0) {
            colorProgramId = GlUtils.createProgram(VERT_SHADER, FRAG_SHADER)
            if (colorProgramId != 0) {
                aPosLoc = GLES20.glGetAttribLocation(colorProgramId, "aPos")
                aColLoc = GLES20.glGetAttribLocation(colorProgramId, "aCol")
            }
        }
        if (glitterProgramId == 0) {
            glitterProgramId = GlUtils.createProgram(GLITTER_VERT_SHADER, GLITTER_FRAG_SHADER)
            if (glitterProgramId != 0) {
                gPosLoc = GLES20.glGetAttribLocation(glitterProgramId, "aPos")
                gUvLoc = GLES20.glGetAttribLocation(glitterProgramId, "aUv")
                gColLoc = GLES20.glGetAttribLocation(glitterProgramId, "aCol")
                gPropsLoc = GLES20.glGetAttribLocation(glitterProgramId, "aProps")
            }
        }
        if (smokeBackTexId == 0) smokeBackTexId = GlUtils.createTexture2D(GLES20.GL_LINEAR)
        if (smokeFrontTexId == 0) smokeFrontTexId = GlUtils.createTexture2D(GLES20.GL_LINEAR)
        lastSmokeVersion = -1L
        lastUploadedLyricVersion = -1L
    }

    fun renderAllLayers(
        screenW: Int,
        screenH: Int,
        dtSec: Float,
        phase: Float,
        frame: AudioAnalysisFrame,
        config: VisualizerConfig,
        gravityX: Float,
        gravityY: Float,
        primaryColor: Color,
        secondaryColor: Color,
        isTvHost: Boolean,
        isSlowTv: Boolean,
        smokeController: GlobalSmokeController?,
        lyricsState: LyricsUiState,
        playback: PlaybackMetadata,
        showLyricsLayer: Boolean,
        blitProgramId: Int,
        blitPosLoc: Int,
        blitTexLoc: Int,
        blitAlphaLoc: Int,
        blitScaleLoc: Int,
        blitOffsetLoc: Int,
        quadVboId: Int,
        quadVaoId: Int,
        lyricTexId: Int
    ) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, screenW, screenH)

        // Step physics & lightning/strobe once per frame respecting mutual exclusivity (Smoke vs Glitter)
        val glitterEnabled = config.isGlitterActive
        val lightningEnabled = config.globalLightningEnabled
        val lightningIntensity = config.globalLightningIntensity.coerceIn(0.1f, 2.0f)
        val strobeEnabled = config.globalStrobeEnabled
        val strobeIntensity = config.globalStrobeIntensity.coerceIn(0.1f, 2.0f)
        val lightningColor = config.globalLightningColorMode.resolveColor(primaryColor)
        val strobeColor = config.globalStrobeColorMode.resolveColor(primaryColor)
        val glitterCount = when {
            isSlowTv -> 44
            isTvHost -> 96
            else -> 156
        }
        if (glitterEnabled) {
            glitterEngine.step(
                dtSec = dtSec,
                frame = frame,
                phase = phase,
                colorMode = config.glitterColorMode,
                intensity = config.glitterIntensity,
                sizeScale = config.glitterSize,
                speedScale = config.glitterSpeed,
                direction = config.glitterDirection,
                primaryColor = primaryColor,
                secondaryColor = secondaryColor,
                activeCount = glitterCount
            )
        }
        if (lightningEnabled || strobeEnabled) {
            lightningEngine.step(
                dtSec = dtSec,
                frame = frame,
                intensity = config.intensity,
                isSlowMode = isSlowTv,
                lightningEnabled = lightningEnabled,
                strobeEnabled = strobeEnabled,
                lightningIntensity = lightningIntensity,
                strobeIntensity = strobeIntensity
            )
        }

        val aspect = screenW.toFloat() / screenH.coerceAtLeast(1).toFloat()

        // Layer 1: Depth-layered Glitter (additive custom GLSL shader: bokeh near + star glint far)
        if (glitterEnabled && glitterProgramId != 0 && gPosLoc >= 0 && gUvLoc >= 0 && gColLoc >= 0 && gPropsLoc >= 0) {
            var gq = 0
            val safeAspect = aspect.coerceAtLeast(0.5f)
            for (i in 0 until glitterCount) {
                if (gq >= maxGlitterQuads) break
                val a = glitterEngine.renderAlpha[i]
                if (a < 0.02f) continue
                val blurVal = glitterEngine.blur[i]
                val shineVal = glitterEngine.shine[i]
                val radMult = if (blurVal > 0.15f) 1.55f + blurVal * 0.75f else 2.2f + shineVal * 2.4f
                val r = glitterEngine.renderSize[i] * radMult
                val rx = r / safeAspect
                val cx = glitterEngine.posX[i]
                val cy = glitterEngine.posY[i]
                writeGlitterQuad(
                    gq++, cx - rx, cy - r, cx + rx, cy + r,
                    glitterEngine.colR[i], glitterEngine.colG[i], glitterEngine.colB[i], a,
                    shineVal, blurVal
                )
            }
            if (gq > 0) {
                glitterBuffer.clear()
                glitterBuffer.put(glitterData, 0, gq * vertsPerQuad * gFloatsPerVert)
                glitterBuffer.position(0)
                val stride = gFloatsPerVert * 4

                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
                GLES20.glUseProgram(glitterProgramId)
                GLES20.glEnableVertexAttribArray(gPosLoc)
                GLES20.glEnableVertexAttribArray(gUvLoc)
                GLES20.glEnableVertexAttribArray(gColLoc)
                GLES20.glEnableVertexAttribArray(gPropsLoc)
                glitterBuffer.position(0)
                GLES20.glVertexAttribPointer(gPosLoc, 2, GLES20.GL_FLOAT, false, stride, glitterBuffer)
                glitterBuffer.position(2)
                GLES20.glVertexAttribPointer(gUvLoc, 2, GLES20.GL_FLOAT, false, stride, glitterBuffer)
                glitterBuffer.position(4)
                GLES20.glVertexAttribPointer(gColLoc, 4, GLES20.GL_FLOAT, false, stride, glitterBuffer)
                glitterBuffer.position(8)
                GLES20.glVertexAttribPointer(gPropsLoc, 2, GLES20.GL_FLOAT, false, stride, glitterBuffer)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, gq * vertsPerQuad)
                GLES20.glDisableVertexAttribArray(gPosLoc)
                GLES20.glDisableVertexAttribArray(gUvLoc)
                GLES20.glDisableVertexAttribArray(gColLoc)
                GLES20.glDisableVertexAttribArray(gPropsLoc)
                GLES20.glDisable(GLES20.GL_BLEND)
            }
        }

        // Layer 2: Strobe Flash & Branching Lightning Bolts (additive pass)
        if ((lightningEnabled || strobeEnabled) && colorProgramId != 0 && aPosLoc >= 0 && aColLoc >= 0) {
            var q = 0

            // Layer 2a: Strobe / Flash screen wash
            if (strobeEnabled && lightningEngine.flashEnv > 0.008f && q < maxQuads) {
                val f = lightningEngine.flashEnv.coerceIn(0f, 1.2f)
                val wash = (f * 0.42f).coerceIn(0f, 0.72f)
                writeQuad(
                    q++, -1f, -1f, 1f, 1f,
                    strobeColor.red * wash,
                    strobeColor.green * wash,
                    strobeColor.blue * wash,
                    wash
                )
            }
            // Layer 2b: Branching Lightning bolts
            if (lightningEnabled && lightningEngine.boltEnv > 0.02f) {
                val bEnv = lightningEngine.boltEnv
                for (i in 0 until lightningEngine.segmentCount) {
                    if (q >= maxQuads - 1) break
                    val x0 = lightningEngine.segX0[i]
                    val y0 = lightningEngine.segY0[i]
                    val x1 = lightningEngine.segX1[i]
                    val y1 = lightningEngine.segY1[i]
                    val w = lightningEngine.segWidth[i] * (0.82f + 0.28f * lightningIntensity)
                    val a = (lightningEngine.segAlpha[i] * bEnv).coerceIn(0f, 1f)
                    // Outer electric aura in chosen color
                    writeSegment(
                        q++, x0, y0, x1, y1, w * 2.8f,
                        lightningColor.red * a * 0.65f,
                        lightningColor.green * a * 0.65f,
                        lightningColor.blue * a * 0.65f,
                        a * 0.55f
                    )
                    // Hot tinted core
                    writeSegment(
                        q++, x0, y0, x1, y1, w * 0.85f,
                        (0.65f + 0.35f * lightningColor.red) * a,
                        (0.65f + 0.35f * lightningColor.green) * a,
                        (0.65f + 0.35f * lightningColor.blue) * a,
                        a
                    )
                }
            }

            if (q > 0) {
                vertexBuffer.clear()
                vertexBuffer.put(vertexData, 0, q * vertsPerQuad * floatsPerVert)
                vertexBuffer.position(0)

                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
                GLES20.glUseProgram(colorProgramId)
                GLES20.glEnableVertexAttribArray(aPosLoc)
                GLES20.glEnableVertexAttribArray(aColLoc)
                vertexBuffer.position(0)
                GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, floatsPerVert * 4, vertexBuffer)
                vertexBuffer.position(2)
                GLES20.glVertexAttribPointer(aColLoc, 4, GLES20.GL_FLOAT, false, floatsPerVert * 4, vertexBuffer)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, q * vertsPerQuad)
                GLES20.glDisableVertexAttribArray(aPosLoc)
                GLES20.glDisableVertexAttribArray(aColLoc)
                GLES20.glDisable(GLES20.GL_BLEND)
            }
        }

        // Upload latest smoke bitmaps from GlobalSmokeController only when Smoke (not Glitter) is selected
        val smokeActive = smokeController != null && smokeController.enabled && config.isSmokeActive && !isSlowTv
        if (smokeActive && smokeController != null && smokeBackTexId != 0 && smokeFrontTexId != 0) {
            val ver = smokeController.frameVersion
            if (ver > 0L && ver != lastSmokeVersion) {
                val bb = smokeController.getBackBitmap()
                val fb = smokeController.getFrontBitmap()
                if (bb != null && !bb.isRecycled) GlUtils.uploadBitmapToTexture(smokeBackTexId, bb)
                if (fb != null && !fb.isRecycled) GlUtils.uploadBitmapToTexture(smokeFrontTexId, fb)
                lastSmokeVersion = ver
            }
        }

        // Layer 3: Back Smoke (behind lyrics)
        if (smokeActive && smokeController != null && !smokeController.suppressBackLayer && lastSmokeVersion > 0L && blitProgramId != 0) {
            blitTexture(smokeBackTexId, 1.0f, blitProgramId, blitPosLoc, blitTexLoc, blitAlphaLoc, blitScaleLoc, blitOffsetLoc, quadVboId, quadVaoId)
        }

        // Layer 4: Lyrics Engine (Kinetic word-highlight & plain/preset styles in SAME GLES frame!)
        if (showLyricsLayer && lyricTexId != 0 && blitProgramId != 0) {
            val bmp = lyricsRenderer.getOrRenderBitmap(
                screenW = screenW,
                screenH = screenH,
                lyricsState = lyricsState,
                playback = playback,
                frame = frame,
                config = config,
                primaryColor = primaryColor,
                secondaryColor = secondaryColor,
                isTvHost = isTvHost
            )
            if (bmp != null && !bmp.isRecycled) {
                if (lyricsRenderer.contentVersion != lastUploadedLyricVersion) {
                    GlUtils.uploadBitmapToTexture(lyricTexId, bmp)
                    lastUploadedLyricVersion = lyricsRenderer.contentVersion
                }
                blitTexture(lyricTexId, 1.0f, blitProgramId, blitPosLoc, blitTexLoc, blitAlphaLoc, blitScaleLoc, blitOffsetLoc, quadVboId, quadVaoId)
            }
        }

        // Layer 5: Front Smoke (soft foreground wisps across lyrics)
        if (smokeActive && lastSmokeVersion > 0L && blitProgramId != 0) {
            blitTexture(smokeFrontTexId, 1.0f, blitProgramId, blitPosLoc, blitTexLoc, blitAlphaLoc, blitScaleLoc, blitOffsetLoc, quadVboId, quadVaoId)
        }
    }

    private fun blitTexture(
        texId: Int,
        alpha: Float,
        blitProgramId: Int,
        blitPosLoc: Int,
        blitTexLoc: Int,
        blitAlphaLoc: Int,
        blitScaleLoc: Int,
        blitOffsetLoc: Int,
        quadVboId: Int,
        quadVaoId: Int
    ) {
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(blitProgramId)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glUniform1i(blitTexLoc, 0)
        GLES20.glUniform1f(blitAlphaLoc, alpha)
        GLES20.glUniform2f(blitScaleLoc, 1.0f, 1.0f)
        GLES20.glUniform2f(blitOffsetLoc, 0f, 0f)
        GlUtils.drawTexturedQuad(quadVboId, blitPosLoc, quadVaoId)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun writeQuad(q: Int, x0: Float, y0: Float, x1: Float, y1: Float, r: Float, g: Float, b: Float, a: Float) {
        var idx = q * vertsPerQuad * floatsPerVert
        idx = putV(idx, x0, y0, r, g, b, a)
        idx = putV(idx, x1, y0, r, g, b, a)
        idx = putV(idx, x1, y1, r, g, b, a)
        idx = putV(idx, x0, y0, r, g, b, a)
        idx = putV(idx, x1, y1, r, g, b, a)
        putV(idx, x0, y1, r, g, b, a)
    }

    private fun writeSegment(q: Int, x0: Float, y0: Float, x1: Float, y1: Float, width: Float, r: Float, g: Float, b: Float, a: Float) {
        val dx = x1 - x0
        val dy = y1 - y0
        val len = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1e-4f)
        val nx = (-dy / len) * width * 0.5f
        val ny = (dx / len) * width * 0.5f
        var idx = q * vertsPerQuad * floatsPerVert
        idx = putV(idx, x0 + nx, y0 + ny, r, g, b, a)
        idx = putV(idx, x0 - nx, y0 - ny, r, g, b, a)
        idx = putV(idx, x1 - nx, y1 - ny, r, g, b, a)
        idx = putV(idx, x0 + nx, y0 + ny, r, g, b, a)
        idx = putV(idx, x1 - nx, y1 - ny, r, g, b, a)
        putV(idx, x1 + nx, y1 + ny, r, g, b, a)
    }

    private fun putV(idx: Int, x: Float, y: Float, r: Float, g: Float, b: Float, a: Float): Int {
        vertexData[idx] = x
        vertexData[idx + 1] = y
        vertexData[idx + 2] = r
        vertexData[idx + 3] = g
        vertexData[idx + 4] = b
        vertexData[idx + 5] = a
        return idx + 6
    }

    private fun writeGlitterQuad(
        q: Int, x0: Float, y0: Float, x1: Float, y1: Float,
        r: Float, g: Float, b: Float, a: Float, shine: Float, blur: Float
    ) {
        var idx = q * vertsPerQuad * gFloatsPerVert
        idx = putGV(idx, x0, y0, 0f, 0f, r, g, b, a, shine, blur)
        idx = putGV(idx, x1, y0, 1f, 0f, r, g, b, a, shine, blur)
        idx = putGV(idx, x1, y1, 1f, 1f, r, g, b, a, shine, blur)
        idx = putGV(idx, x0, y0, 0f, 0f, r, g, b, a, shine, blur)
        idx = putGV(idx, x1, y1, 1f, 1f, r, g, b, a, shine, blur)
        putGV(idx, x0, y1, 0f, 1f, r, g, b, a, shine, blur)
    }

    private fun putGV(
        idx: Int, x: Float, y: Float, u: Float, v: Float,
        r: Float, g: Float, b: Float, a: Float, shine: Float, blur: Float
    ): Int {
        glitterData[idx] = x
        glitterData[idx + 1] = y
        glitterData[idx + 2] = u
        glitterData[idx + 3] = v
        glitterData[idx + 4] = r
        glitterData[idx + 5] = g
        glitterData[idx + 6] = b
        glitterData[idx + 7] = a
        glitterData[idx + 8] = shine
        glitterData[idx + 9] = blur
        return idx + 10
    }

    fun releaseGl() {
        if (colorProgramId != 0) {
            GLES20.glDeleteProgram(colorProgramId)
            colorProgramId = 0
        }
        if (glitterProgramId != 0) {
            GLES20.glDeleteProgram(glitterProgramId)
            glitterProgramId = 0
        }
        val texs = intArrayOf(smokeBackTexId, smokeFrontTexId)
        for (id in texs) {
            if (id != 0) GLES20.glDeleteTextures(1, intArrayOf(id), 0)
        }
        smokeBackTexId = 0
        smokeFrontTexId = 0
        lastSmokeVersion = -1L
        lastUploadedLyricVersion = -1L
    }

    fun releaseAll() {
        releaseGl()
        lyricsRenderer.release()
    }
}

/**
 * Helper for Direct 2D SurfaceView & Standard Canvas engines to draw Layers 1–5
 * inside the EXACT same Canvas frame right after Layer 0 (visualizer).
 */
internal class UnifiedCanvasLayerRenderer {
    val glitterEngine = StageLayerGlitterEngine(maxParticles = 140)
    private val glitterDrawer = GlitterCanvasDrawer()
    val lightningEngine = StageLayerLightningEngine()
    val lyricsRenderer = StageLayerLyricsRenderer()

    private val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }
    private val flashPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dstRect = android.graphics.Rect()

    fun drawLayers(
        canvas: AndroidCanvas,
        w: Int,
        h: Int,
        dtSec: Float,
        phase: Float,
        frame: AudioAnalysisFrame,
        config: VisualizerConfig,
        @Suppress("UNUSED_PARAMETER") gravityX: Float,
        @Suppress("UNUSED_PARAMETER") gravityY: Float,
        primaryColor: Color,
        secondaryColor: Color,
        isTvHost: Boolean,
        isSlowTv: Boolean,
        smokeController: GlobalSmokeController?,
        lyricsState: LyricsUiState,
        playback: PlaybackMetadata,
        showLyricsLayer: Boolean
    ) {
        val wf = w.toFloat()
        val hf = h.toFloat()
        dstRect.set(0, 0, w, h)

        val glitterEnabled = config.isGlitterActive
        val lightningEnabled = config.globalLightningEnabled
        val lightningIntensity = config.globalLightningIntensity.coerceIn(0.1f, 2.0f)
        val strobeEnabled = config.globalStrobeEnabled
        val strobeIntensity = config.globalStrobeIntensity.coerceIn(0.1f, 2.0f)
        val lightningColor = config.globalLightningColorMode.resolveColor(primaryColor)
        val strobeColor = config.globalStrobeColorMode.resolveColor(primaryColor)

        if (glitterEnabled) {
            val n = when {
                isSlowTv -> 42
                isTvHost -> 88
                else -> 132
            }
            glitterEngine.step(
                dtSec = dtSec,
                frame = frame,
                phase = phase,
                colorMode = config.glitterColorMode,
                intensity = config.glitterIntensity,
                sizeScale = config.glitterSize,
                speedScale = config.glitterSpeed,
                direction = config.glitterDirection,
                primaryColor = primaryColor,
                secondaryColor = secondaryColor,
                activeCount = n
            )
            glitterDrawer.draw(canvas, wf, hf, glitterEngine, n)
        }

        if (lightningEnabled || strobeEnabled) {
            lightningEngine.step(
                dtSec = dtSec,
                frame = frame,
                intensity = config.intensity,
                isSlowMode = isSlowTv,
                lightningEnabled = lightningEnabled,
                strobeEnabled = strobeEnabled,
                lightningIntensity = lightningIntensity,
                strobeIntensity = strobeIntensity
            )
            if (strobeEnabled && lightningEngine.flashEnv > 0.008f) {
                val f = lightningEngine.flashEnv.coerceIn(0f, 1.2f)
                val fx = (lightningEngine.flashCenterX * 0.5f + 0.5f) * wf
                val fy = (0.5f - lightningEngine.flashCenterY * 0.5f) * hf
                val sr = (strobeColor.red * 255f).roundToInt().coerceIn(0, 255)
                val sg = (strobeColor.green * 255f).roundToInt().coerceIn(0, 255)
                val sb = (strobeColor.blue * 255f).roundToInt().coerceIn(0, 255)
                val grad = RadialGradient(
                    fx, fy, maxOf(wf, hf) * 0.95f,
                    AndroidColor.argb((f * 115f).roundToInt().coerceIn(0, 175), sr, sg, sb),
                    AndroidColor.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                flashPaint.shader = grad
                canvas.drawRect(0f, 0f, wf, hf, flashPaint)
                flashPaint.shader = null
            }
            if (lightningEnabled && lightningEngine.boltEnv > 0.02f) {
                val bEnv = lightningEngine.boltEnv
                val lr = (lightningColor.red * 255f).roundToInt().coerceIn(0, 255)
                val lg = (lightningColor.green * 255f).roundToInt().coerceIn(0, 255)
                val lb = (lightningColor.blue * 255f).roundToInt().coerceIn(0, 255)
                for (i in 0 until lightningEngine.segmentCount) {
                    val x0 = (lightningEngine.segX0[i] * 0.5f + 0.5f) * wf
                    val y0 = (0.5f - lightningEngine.segY0[i] * 0.5f) * hf
                    val x1 = (lightningEngine.segX1[i] * 0.5f + 0.5f) * wf
                    val y1 = (0.5f - lightningEngine.segY1[i] * 0.5f) * hf
                    val lw = (lightningEngine.segWidth[i] * hf * 0.48f * (0.82f + 0.28f * lightningIntensity)).coerceAtLeast(1.5f)
                    val a = (lightningEngine.segAlpha[i] * bEnv * 255f).roundToInt().coerceIn(0, 255)
                    boltPaint.strokeWidth = lw * 2.6f
                    boltPaint.color = AndroidColor.argb((a * 0.55f).roundToInt(), lr, lg, lb)
                    canvas.drawLine(x0, y0, x1, y1, boltPaint)
                    boltPaint.strokeWidth = lw * 0.9f
                    boltPaint.color = AndroidColor.argb(a, 255, 255, 255)
                    canvas.drawLine(x0, y0, x1, y1, boltPaint)
                }
            }
        }

        val smokeActive = smokeController != null && smokeController.enabled && config.isSmokeActive && !isSlowTv
        if (smokeActive && smokeController != null && !smokeController.suppressBackLayer) {
            smokeController.getBackBitmap()?.takeUnless { it.isRecycled }?.let { bb ->
                canvas.drawBitmap(bb, null, dstRect, bitmapPaint)
            }
        }

        if (showLyricsLayer) {
            lyricsRenderer.getOrRenderBitmap(
                screenW = w,
                screenH = h,
                lyricsState = lyricsState,
                playback = playback,
                frame = frame,
                config = config,
                primaryColor = primaryColor,
                secondaryColor = secondaryColor,
                isTvHost = isTvHost
            )?.takeUnless { it.isRecycled }?.let { bmp ->
                canvas.drawBitmap(bmp, null, dstRect, bitmapPaint)
            }
        }

        if (smokeActive && smokeController != null) {
            smokeController.getFrontBitmap()?.takeUnless { it.isRecycled }?.let { fb ->
                canvas.drawBitmap(fb, null, dstRect, bitmapPaint)
            }
        }
    }

    fun release() {
        glitterDrawer.release()
        lyricsRenderer.release()
    }
}
