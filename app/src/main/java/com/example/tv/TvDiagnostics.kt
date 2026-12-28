package com.example.tv

import android.app.ActivityManager
import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Build
import android.view.Display
import android.view.WindowManager
import com.example.remote.TvDiagnosticsResult
import com.example.remote.TvPerformanceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Lightweight one-shot TV hardware capability diagnostic.
 * Runs off the main thread on first TV launch (and can be re-run from TV Settings or Phone Remote)
 * to measure GPU renderer, GLES version, RAM, CPU cores, display refresh rate, and shader frame time.
 */
object TvDiagnostics {

    suspend fun run(context: Context): TvDiagnosticsResult = withContext(Dispatchers.Default) {
        val ramMb = readTotalRamMb(context)
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val refreshHz = readDisplayRefreshHz(context)
        val vulkanLevel = readVulkanHardwareLevel(context)
        val glProbe = runCatching { probeEglAndBenchmark() }.getOrElse { GlProbeResult() }
        val canvasFrameMs = runCatching { runQuickCanvasBenchmark() }.getOrDefault(0f)
        val recommended = TvPerformanceProfile.recommendFromMetrics(
            totalRamMb = ramMb,
            cpuCores = cores,
            glesMajor = glProbe.glesMajor,
            avgFrameMs = glProbe.avgFrameMs,
            gpuRenderer = glProbe.renderer
        )
        val recommendedEngine = TvPerformanceProfile.recommendEngineFromMetrics(
            glesMajor = glProbe.glesMajor,
            glFrameMs = glProbe.avgFrameMs,
            canvasFrameMs = canvasFrameMs,
            isSoftwareGpu = glProbe.isSoftwareGpu,
            profile = recommended
        )
        TvDiagnosticsResult(
            gpuRenderer = glProbe.renderer,
            gpuVendor = glProbe.vendor,
            glVersion = glProbe.glVersion,
            glesMajor = glProbe.glesMajor,
            glesMinor = glProbe.glesMinor,
            isSoftwareGpu = glProbe.isSoftwareGpu,
            vulkanLevel = vulkanLevel,
            totalRamMb = ramMb,
            cpuCores = cores,
            maxTextureSize = glProbe.maxTextureSize,
            displayRefreshHz = refreshHz,
            avgFrameMs = glProbe.avgFrameMs,
            canvasFrameMs = canvasFrameMs,
            recommendedProfile = recommended,
            recommendedEngine = recommendedEngine,
            timestampMs = System.currentTimeMillis()
        )
    }

    private fun readVulkanHardwareLevel(context: Context): Int {
        return runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return -1
            val pm = context.packageManager
            val hasVulkan = pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)
            if (!hasVulkan) return -1
            when {
                pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL, 1) -> 1
                pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL, 0) -> 0
                else -> -1
            }
        }.getOrDefault(-1)
    }

    private fun readTotalRamMb(context: Context): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0L
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return (info.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
    }

    @Suppress("DEPRECATION")
    private fun readDisplayRefreshHz(context: Context): Int {
        return runCatching {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            val display: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { context.display }.getOrNull() ?: wm?.defaultDisplay
            } else {
                wm?.defaultDisplay
            }
            val maxHz = display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: display?.refreshRate ?: 60f
            maxHz.toInt().coerceIn(30, 144)
        }.getOrDefault(60)
    }

    private fun runQuickCanvasBenchmark(): Float {
        val bmp = android.graphics.Bitmap.createBitmap(320, 180, android.graphics.Bitmap.Config.ARGB_8888)
        return try {
            val canvas = android.graphics.Canvas(bmp)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.CYAN
            }
            // Warmup pass
            canvas.drawColor(android.graphics.Color.BLACK)
            for (i in 0 until 48) {
                val x = i * 6.5f
                canvas.drawRect(x, 120f, x + 4.5f, 180f, paint)
            }
            val iterations = 8
            val startNs = System.nanoTime()
            for (iter in 0 until iterations) {
                canvas.drawColor(android.graphics.Color.BLACK)
                for (i in 0 until 48) {
                    val x = i * 6.5f
                    val h = 20f + ((i * 17 + iter * 13) % 140)
                    paint.color = if (i % 2 == 0) android.graphics.Color.CYAN else android.graphics.Color.MAGENTA
                    canvas.drawRoundRect(x, 180f - h, x + 4.5f, 180f, 2f, 2f, paint)
                }
            }
            val totalMs = (System.nanoTime() - startNs) / 1_000_000f
            (totalMs / iterations).coerceAtLeast(0.01f)
        } finally {
            bmp.recycle()
        }
    }

    private data class GlProbeResult(
        val renderer: String = "Unknown GPU",
        val vendor: String = "",
        val glVersion: String = "",
        val glesMajor: Int = 2,
        val glesMinor: Int = 0,
        val isSoftwareGpu: Boolean = false,
        val maxTextureSize: Int = 2048,
        val avgFrameMs: Float = 0f
    )

    private fun probeEglAndBenchmark(): GlProbeResult {
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) return GlProbeResult()
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) return GlProbeResult()

            var glesMajor = 3
            var cfg = chooseConfig(display, 3)
            if (cfg == null) {
                glesMajor = 2
                cfg = chooseConfig(display, 2) ?: return GlProbeResult()
            }

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, glesMajor, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(display, cfg, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT && glesMajor == 3) {
                glesMajor = 2
                val fallbackAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
                eglContext = EGL14.eglCreateContext(display, cfg, EGL14.EGL_NO_CONTEXT, fallbackAttribs, 0)
            }
            if (eglContext == EGL14.EGL_NO_CONTEXT) return GlProbeResult()

            val surfAttribs = intArrayOf(
                EGL14.EGL_WIDTH, 320,
                EGL14.EGL_HEIGHT, 180,
                EGL14.EGL_NONE
            )
            surface = EGL14.eglCreatePbufferSurface(display, cfg, surfAttribs, 0)
            if (surface == EGL14.EGL_NO_SURFACE) return GlProbeResult()
            if (!EGL14.eglMakeCurrent(display, surface, surface, eglContext)) return GlProbeResult()

            val renderer = GLES20.glGetString(GLES20.GL_RENDERER)?.trim().orEmpty().ifBlank { "Unknown GPU" }
            val vendor = GLES20.glGetString(GLES20.GL_VENDOR)?.trim().orEmpty()
            val glVersion = GLES20.glGetString(GLES20.GL_VERSION)?.trim().orEmpty()
            var glesMinor = 0
            if (glesMajor >= 3) {
                val majArr = IntArray(1)
                val minArr = IntArray(1)
                android.opengl.GLES30.glGetIntegerv(android.opengl.GLES30.GL_MAJOR_VERSION, majArr, 0)
                android.opengl.GLES30.glGetIntegerv(android.opengl.GLES30.GL_MINOR_VERSION, minArr, 0)
                if (GLES20.glGetError() == GLES20.GL_NO_ERROR && majArr[0] >= 2) {
                    glesMajor = majArr[0]
                    glesMinor = minArr[0]
                }
            }
            val lower = renderer.lowercase()
            val isSoftwareGpu = lower.contains("swiftshader") ||
                lower.contains("llvmpipe") ||
                lower.contains("software") ||
                lower.contains("angle") && lower.contains("swiftshader")

            val maxTexArr = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTexArr, 0)
            val maxTex = maxTexArr[0].coerceAtLeast(1024)

            val avgMs = runQuickShaderBenchmark()
            return GlProbeResult(
                renderer = renderer,
                vendor = vendor,
                glVersion = glVersion,
                glesMajor = glesMajor,
                glesMinor = glesMinor,
                isSoftwareGpu = isSoftwareGpu,
                maxTextureSize = maxTex,
                avgFrameMs = avgMs
            )
        } finally {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, eglContext)
                EGL14.eglTerminate(display)
            }
        }
    }

    private fun chooseConfig(display: EGLDisplay, glesMajor: Int): EGLConfig? {
        val renderableBit = if (glesMajor >= 3) 0x0040 else EGL14.EGL_OPENGL_ES2_BIT
        val attribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, renderableBit,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        return if (EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, num, 0) && num[0] > 0) {
            configs[0]
        } else null
    }

    private fun runQuickShaderBenchmark(): Float {
        val vSrc = """
            attribute vec2 aPos;
            varying vec2 vUv;
            void main() { vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }
        """.trimIndent()
        val fSrc = """
            precision mediump float;
            varying vec2 vUv;
            uniform float uTime;
            void main() {
                float acc = 0.0;
                for (int i = 0; i < 16; i++) {
                    float fi = float(i) * 0.37;
                    acc += sin(vUv.x * 18.0 + fi + uTime) * cos(vUv.y * 12.0 - fi);
                }
                gl_FragColor = vec4(0.5 + 0.05 * acc, vUv.x, vUv.y, 1.0);
            }
        """.trimIndent()
        val vs = compile(GLES20.GL_VERTEX_SHADER, vSrc)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fSrc)
        if (vs == 0 || fs == 0) return 0f
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        val link = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, link, 0)
        if (link[0] == 0) {
            GLES20.glDeleteProgram(prog)
            return 0f
        }

        val verts = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val fb = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(verts); position(0)
        }
        val posLoc = GLES20.glGetAttribLocation(prog, "aPos")
        val timeLoc = GLES20.glGetUniformLocation(prog, "uTime")
        GLES20.glUseProgram(prog)
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, fb)

        // Warmup draw
        GLES20.glUniform1f(timeLoc, 0f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glFinish()

        val iterations = 8
        val startNs = System.nanoTime()
        for (i in 0 until iterations) {
            GLES20.glUniform1f(timeLoc, i * 0.25f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
        GLES20.glFinish()
        val totalMs = (System.nanoTime() - startNs) / 1_000_000f
        GLES20.glDisableVertexAttribArray(posLoc)
        GLES20.glDeleteProgram(prog)
        return (totalMs / iterations).coerceAtLeast(0.01f)
    }

    private fun compile(type: Int, src: String): Int {
        val sh = GLES20.glCreateShader(type)
        GLES20.glShaderSource(sh, src)
        GLES20.glCompileShader(sh)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            GLES20.glDeleteShader(sh)
            return 0
        }
        return sh
    }
}
