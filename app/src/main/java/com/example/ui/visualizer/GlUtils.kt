package com.example.ui.visualizer

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Reusable OpenGL ES 3.0+ primitives (with ES 2.0 fallback), VAO helpers,
 * FBO ping-pong downsampled bloom pass, and zero-allocation buffer helpers.
 */
internal object GlUtils {

    val FULLSCREEN_QUAD = floatArrayOf(
        -1f, -1f,
         1f, -1f,
        -1f,  1f,
         1f,  1f
    )

    const val PASSTHROUGH_VERTEX_SHADER_ES3 = """#version 300 es
        layout(location = 0) in vec2 aPos;
        out vec2 vUv;
        void main() {
            vUv = aPos * 0.5 + 0.5;
            gl_Position = vec4(aPos, 0.0, 1.0);
        }
    """

    const val COMPOSITE_BLOOM_FRAGMENT_SHADER_ES3 = """#version 300 es
        precision mediump float;
        in vec2 vUv;
        out vec4 fragColor;
        uniform sampler2D uSceneTex;
        uniform sampler2D uBloomTex;
        uniform float uGlowStrength;
        uniform float uBrightness;
        void main() {
            vec4 scene = texture(uSceneTex, vUv);
            vec3 color = scene.rgb;
            if (uGlowStrength > 0.001) {
                vec4 bloom = texture(uBloomTex, vUv);
                color += bloom.rgb * uGlowStrength;
            }
            color *= uBrightness;
            fragColor = vec4(clamp(color, 0.0, 1.0), scene.a);
        }
    """

    const val MORPH_BLOOM_FRAGMENT_SHADER_ES3 = """#version 300 es
        precision mediump float;
        in vec2 vUv;
        out vec4 fragColor;
        uniform sampler2D uSceneTex;
        uniform sampler2D uBloomTex;
        uniform sampler2D uPrevTex;
        uniform float uGlowStrength;
        uniform float uBrightness;
        uniform float uMorphProgress;
        uniform int uMorphMode;

        vec3 sampleCurr(vec2 uv) {
            vec2 cUv = clamp(uv, 0.0, 1.0);
            vec3 rgb = texture(uSceneTex, cUv).rgb;
            if (uGlowStrength > 0.001) {
                rgb += texture(uBloomTex, cUv).rgb * uGlowStrength;
            }
            return rgb;
        }

        void main() {
            float t = clamp(uMorphProgress, 0.0, 1.0);
            float e = t * t * (3.0 - 2.0 * t);
            float bell = sin(t * 3.14159265);
            vec2 p = vUv - vec2(0.5);
            float r = length(p);
            vec2 dir = p / max(r, 0.0001);
            vec3 prevRgb;
            vec3 currRgb;
            float blendMask;
            float frontier = 0.0;
            vec3 frontierTint = vec3(0.08, 0.10, 0.14);

            if (uMorphMode == 1) {
                // 1: Radial Zoom Dissolve
                vec2 uvPrev = vec2(0.5) + p * max(0.28, 1.0 - 0.52 * e);
                vec2 uvCurr = vec2(0.5) + p * (1.0 + 0.50 * (1.0 - e));
                float ca = bell * 0.012;
                prevRgb = vec3(
                    texture(uPrevTex, clamp(uvPrev + dir * ca, 0.0, 1.0)).r,
                    texture(uPrevTex, clamp(uvPrev, 0.0, 1.0)).g,
                    texture(uPrevTex, clamp(uvPrev - dir * ca, 0.0, 1.0)).b
                );
                currRgb = vec3(
                    sampleCurr(uvCurr + dir * ca * 0.7).r,
                    sampleCurr(uvCurr).g,
                    sampleCurr(uvCurr - dir * ca * 0.7).b
                );
                float mask = smoothstep(e * 1.4 - 0.2, e * 1.4 - 0.55, r);
                blendMask = clamp(mix(e, mask, 0.55), 0.0, 1.0);
                frontier = exp(-pow((r - e * 0.75) / 0.16, 2.0)) * bell * 0.18;
            } else if (uMorphMode == 2) {
                // 2: Horizontal Glitch Slice
                float band = floor(vUv.y * 18.0);
                float h = fract(sin(band * 127.1 + 31.7) * 43758.5453);
                float shiftDir = h > 0.5 ? 1.0 : -1.0;
                float sliceOff = shiftDir * bell * (0.04 + h * 0.12);
                vec2 uvPrev = vec2(vUv.x + sliceOff * e, vUv.y);
                vec2 uvCurr = vec2(vUv.x - sliceOff * (1.0 - e), vUv.y);
                float split = bell * 0.008 * shiftDir;
                prevRgb = vec3(
                    texture(uPrevTex, clamp(uvPrev + vec2(split, 0.0), 0.0, 1.0)).r,
                    texture(uPrevTex, clamp(uvPrev, 0.0, 1.0)).g,
                    texture(uPrevTex, clamp(uvPrev - vec2(split, 0.0), 0.0, 1.0)).b
                );
                currRgb = vec3(
                    sampleCurr(uvCurr + vec2(split, 0.0)).r,
                    sampleCurr(uvCurr).g,
                    sampleCurr(uvCurr - vec2(split, 0.0)).b
                );
                float thresh = h * 0.68;
                blendMask = smoothstep(thresh, thresh + 0.34, e * 1.02);
                frontier = (1.0 - abs(blendMask * 2.0 - 1.0)) * bell * 0.18;
                frontierTint = vec3(0.06, 0.16, 0.22);
            } else if (uMorphMode == 3) {
                // 3: Concentric Water Ripple
                float ring = e * 0.92;
                float wave = sin((r - ring) * 34.0) * exp(-pow((r - ring) / 0.22, 2.0)) * bell;
                vec2 uvPrev = clamp(vUv + dir * wave * 0.055, 0.0, 1.0);
                vec2 uvCurr = clamp(vUv - dir * wave * 0.042, 0.0, 1.0);
                prevRgb = texture(uPrevTex, uvPrev).rgb;
                currRgb = sampleCurr(uvCurr);
                blendMask = smoothstep(ring + 0.14, ring - 0.14, r);
                frontier = exp(-pow((r - ring) / 0.08, 2.0)) * bell * 0.24;
                frontierTint = vec3(0.10, 0.14, 0.20);
            } else if (uMorphMode == 4) {
                // 4: Diagonal Curtain Wipe
                float diag = (vUv.x * 0.65 + vUv.y * 0.35);
                float edge = e * 1.38 - 0.19;
                vec2 uvPrev = clamp(vUv + vec2(0.035, -0.020) * e, 0.0, 1.0);
                vec2 uvCurr = clamp(vUv - vec2(0.035, -0.020) * (1.0 - e), 0.0, 1.0);
                prevRgb = texture(uPrevTex, uvPrev).rgb;
                currRgb = sampleCurr(uvCurr);
                blendMask = smoothstep(edge + 0.16, edge - 0.16, diag);
                frontier = exp(-pow((diag - edge) / 0.075, 2.0)) * bell * 0.24;
                frontierTint = vec3(0.14, 0.12, 0.20);
            } else if (uMorphMode == 5) {
                // 5: Spiral Twist Crossfade
                float anglePrev = e * 2.4 * (1.0 - clamp(r * 1.15, 0.0, 1.0));
                float angleCurr = -(1.0 - e) * 2.4 * (1.0 - clamp(r * 1.15, 0.0, 1.0));
                float cp = cos(anglePrev), sp = sin(anglePrev);
                float cc = cos(angleCurr), sc = sin(angleCurr);
                vec2 uvPrev = clamp(vec2(0.5) + vec2(p.x * cp - p.y * sp, p.x * sp + p.y * cp) * (1.0 - 0.12 * e), 0.0, 1.0);
                vec2 uvCurr = clamp(vec2(0.5) + vec2(p.x * cc - p.y * sc, p.x * sc + p.y * cc) * (1.0 + 0.12 * (1.0 - e)), 0.0, 1.0);
                prevRgb = texture(uPrevTex, uvPrev).rgb;
                currRgb = sampleCurr(uvCurr);
                blendMask = smoothstep(0.0, 1.0, e);
                frontier = exp(-pow((r - 0.28) / 0.32, 2.0)) * bell * 0.14;
            } else {
                // 0: Liquid Swirl (default)
                float wave = sin(r * 18.0 - t * 9.0) * bell;
                float swirl = (sin(p.x * 6.5 + t * 5.0) + cos(p.y * 6.5 - t * 4.5)) * 0.5;
                vec2 tang = vec2(-p.y, p.x);
                vec2 uvPrev = clamp(vec2(0.5) + p * (1.0 - 0.14 * e) + dir * (0.042 * wave * e) + tang * (0.13 * e * swirl), 0.0, 1.0);
                vec2 uvCurr = clamp(vec2(0.5) + p * (1.0 + 0.13 * (1.0 - e)) - dir * (0.038 * wave * (1.0 - e)) - tang * (0.10 * (1.0 - e) * swirl), 0.0, 1.0);
                prevRgb = texture(uPrevTex, uvPrev).rgb;
                currRgb = sampleCurr(uvCurr);
                float edge = e * 1.48 - 0.24;
                float mask = smoothstep(edge + 0.22, edge - 0.22, r + swirl * 0.09);
                blendMask = clamp(mix(mask, e, 0.30), 0.0, 1.0);
                float dEdge = (r + swirl * 0.06 - edge) / 0.13;
                frontier = exp(-dEdge * dEdge) * bell * 0.20;
            }

            vec3 waveTint = mix(prevRgb, currRgb, 0.5) * 1.2 + frontierTint;
            vec3 outRgb = mix(prevRgb, currRgb, blendMask) + waveTint * frontier;
            outRgb *= uBrightness;
            fragColor = vec4(clamp(outRgb, 0.0, 1.0), 1.0);
        }
    """

    const val BLUR_FRAGMENT_SHADER_ES3 = """#version 300 es
        precision mediump float;
        in vec2 vUv;
        out vec4 fragColor;
        uniform sampler2D uTexture;
        uniform vec2 uTexelOffset;
        uniform float uThreshold;
        void main() {
            vec4 c0 = texture(uTexture, vUv);
            vec4 c1 = texture(uTexture, vUv + uTexelOffset * 1.3846);
            vec4 c2 = texture(uTexture, vUv - uTexelOffset * 1.3846);
            vec4 c3 = texture(uTexture, vUv + uTexelOffset * 3.2307);
            vec4 c4 = texture(uTexture, vUv - uTexelOffset * 3.2307);
            vec4 sum = c0 * 0.2270 + (c1 + c2) * 0.3162 + (c3 + c4) * 0.0702;
            if (uThreshold > 0.0) {
                float lum = dot(sum.rgb, vec3(0.299, 0.587, 0.114));
                float boost = smoothstep(uThreshold, min(uThreshold + 0.35, 1.0), lum);
                sum.rgb *= boost;
            }
            fragColor = sum;
        }
    """

    const val TEXTURE_BLIT_FRAGMENT_SHADER_ES3 = """#version 300 es
        precision mediump float;
        in vec2 vUv;
        out vec4 fragColor;
        uniform sampler2D uTexture;
        uniform float uAlpha;
        uniform vec2 uScale;
        uniform vec2 uOffset;
        void main() {
            vec2 uv = (vUv - 0.5) / max(uScale, vec2(0.001)) + 0.5 - uOffset;
            if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
                fragColor = vec4(0.0);
                return;
            }
            vec4 tex = texture(uTexture, vec2(uv.x, 1.0 - uv.y));
            fragColor = vec4(tex.rgb, tex.a * uAlpha);
        }
    """

    const val PASSTHROUGH_VERTEX_SHADER = """
        attribute vec2 aPos;
        varying vec2 vUv;
        void main() {
            vUv = aPos * 0.5 + 0.5;
            gl_Position = vec4(aPos, 0.0, 1.0);
        }
    """

    const val COMPOSITE_BLOOM_FRAGMENT_SHADER = """
        precision mediump float;
        varying vec2 vUv;
        uniform sampler2D uSceneTex;
        uniform sampler2D uBloomTex;
        uniform float uGlowStrength;
        uniform float uBrightness;
        void main() {
            vec4 scene = texture2D(uSceneTex, vUv);
            vec3 color = scene.rgb;
            if (uGlowStrength > 0.001) {
                vec4 bloom = texture2D(uBloomTex, vUv);
                color += bloom.rgb * uGlowStrength;
            }
            color *= uBrightness;
            gl_FragColor = vec4(clamp(color, 0.0, 1.0), scene.a);
        }
    """

    const val MORPH_BLOOM_FRAGMENT_SHADER = """
        precision mediump float;
        varying vec2 vUv;
        uniform sampler2D uSceneTex;
        uniform sampler2D uBloomTex;
        uniform sampler2D uPrevTex;
        uniform float uGlowStrength;
        uniform float uBrightness;
        uniform float uMorphProgress;
        uniform int uMorphMode;

        vec3 sampleCurr(vec2 uv) {
            vec2 cUv = clamp(uv, 0.0, 1.0);
            vec3 rgb = texture2D(uSceneTex, cUv).rgb;
            if (uGlowStrength > 0.001) {
                rgb += texture2D(uBloomTex, cUv).rgb * uGlowStrength;
            }
            return rgb;
        }

        void main() {
            float t = clamp(uMorphProgress, 0.0, 1.0);
            float e = t * t * (3.0 - 2.0 * t);
            float bell = sin(t * 3.14159265);
            vec2 p = vUv - vec2(0.5);
            float r = length(p);
            vec2 dir = p / max(r, 0.0001);
            vec3 prevRgb;
            vec3 currRgb;
            float blendMask;
            float frontier = 0.0;
            vec3 frontierTint = vec3(0.08, 0.10, 0.14);

            if (uMorphMode == 1) {
                vec2 uvPrev = vec2(0.5) + p * max(0.28, 1.0 - 0.52 * e);
                vec2 uvCurr = vec2(0.5) + p * (1.0 + 0.50 * (1.0 - e));
                float ca = bell * 0.012;
                prevRgb = vec3(
                    texture2D(uPrevTex, clamp(uvPrev + dir * ca, 0.0, 1.0)).r,
                    texture2D(uPrevTex, clamp(uvPrev, 0.0, 1.0)).g,
                    texture2D(uPrevTex, clamp(uvPrev - dir * ca, 0.0, 1.0)).b
                );
                currRgb = vec3(
                    sampleCurr(uvCurr + dir * ca * 0.7).r,
                    sampleCurr(uvCurr).g,
                    sampleCurr(uvCurr - dir * ca * 0.7).b
                );
                float mask = smoothstep(e * 1.4 - 0.2, e * 1.4 - 0.55, r);
                blendMask = clamp(mix(e, mask, 0.55), 0.0, 1.0);
                frontier = exp(-pow((r - e * 0.75) / 0.16, 2.0)) * bell * 0.18;
            } else if (uMorphMode == 2) {
                float band = floor(vUv.y * 18.0);
                float h = fract(sin(band * 127.1 + 31.7) * 43758.5453);
                float shiftDir = h > 0.5 ? 1.0 : -1.0;
                float sliceOff = shiftDir * bell * (0.04 + h * 0.12);
                vec2 uvPrev = vec2(vUv.x + sliceOff * e, vUv.y);
                vec2 uvCurr = vec2(vUv.x - sliceOff * (1.0 - e), vUv.y);
                float split = bell * 0.008 * shiftDir;
                prevRgb = vec3(
                    texture2D(uPrevTex, clamp(uvPrev + vec2(split, 0.0), 0.0, 1.0)).r,
                    texture2D(uPrevTex, clamp(uvPrev, 0.0, 1.0)).g,
                    texture2D(uPrevTex, clamp(uvPrev - vec2(split, 0.0), 0.0, 1.0)).b
                );
                currRgb = vec3(
                    sampleCurr(uvCurr + vec2(split, 0.0)).r,
                    sampleCurr(uvCurr).g,
                    sampleCurr(uvCurr - vec2(split, 0.0)).b
                );
                float thresh = h * 0.68;
                blendMask = smoothstep(thresh, thresh + 0.34, e * 1.02);
                frontier = (1.0 - abs(blendMask * 2.0 - 1.0)) * bell * 0.18;
                frontierTint = vec3(0.06, 0.16, 0.22);
            } else if (uMorphMode == 3) {
                float ring = e * 0.92;
                float wave = sin((r - ring) * 34.0) * exp(-pow((r - ring) / 0.22, 2.0)) * bell;
                vec2 uvPrev = clamp(vUv + dir * wave * 0.055, 0.0, 1.0);
                vec2 uvCurr = clamp(vUv - dir * wave * 0.042, 0.0, 1.0);
                prevRgb = texture2D(uPrevTex, uvPrev).rgb;
                currRgb = sampleCurr(uvCurr);
                blendMask = smoothstep(ring + 0.14, ring - 0.14, r);
                frontier = exp(-pow((r - ring) / 0.08, 2.0)) * bell * 0.24;
                frontierTint = vec3(0.10, 0.14, 0.20);
            } else if (uMorphMode == 4) {
                float diag = (vUv.x * 0.65 + vUv.y * 0.35);
                float edge = e * 1.38 - 0.19;
                vec2 uvPrev = clamp(vUv + vec2(0.035, -0.020) * e, 0.0, 1.0);
                vec2 uvCurr = clamp(vUv - vec2(0.035, -0.020) * (1.0 - e), 0.0, 1.0);
                prevRgb = texture2D(uPrevTex, uvPrev).rgb;
                currRgb = sampleCurr(uvCurr);
                blendMask = smoothstep(edge + 0.16, edge - 0.16, diag);
                frontier = exp(-pow((diag - edge) / 0.075, 2.0)) * bell * 0.24;
                frontierTint = vec3(0.14, 0.12, 0.20);
            } else if (uMorphMode == 5) {
                float anglePrev = e * 2.4 * (1.0 - clamp(r * 1.15, 0.0, 1.0));
                float angleCurr = -(1.0 - e) * 2.4 * (1.0 - clamp(r * 1.15, 0.0, 1.0));
                float cp = cos(anglePrev), sp = sin(anglePrev);
                float cc = cos(angleCurr), sc = sin(angleCurr);
                vec2 uvPrev = clamp(vec2(0.5) + vec2(p.x * cp - p.y * sp, p.x * sp + p.y * cp) * (1.0 - 0.12 * e), 0.0, 1.0);
                vec2 uvCurr = clamp(vec2(0.5) + vec2(p.x * cc - p.y * sc, p.x * sc + p.y * cc) * (1.0 + 0.12 * (1.0 - e)), 0.0, 1.0);
                prevRgb = texture2D(uPrevTex, uvPrev).rgb;
                currRgb = sampleCurr(uvCurr);
                blendMask = smoothstep(0.0, 1.0, e);
                frontier = exp(-pow((r - 0.28) / 0.32, 2.0)) * bell * 0.14;
            } else {
                float wave = sin(r * 18.0 - t * 9.0) * bell;
                float swirl = (sin(p.x * 6.5 + t * 5.0) + cos(p.y * 6.5 - t * 4.5)) * 0.5;
                vec2 tang = vec2(-p.y, p.x);
                vec2 uvPrev = clamp(vec2(0.5) + p * (1.0 - 0.14 * e) + dir * (0.042 * wave * e) + tang * (0.13 * e * swirl), 0.0, 1.0);
                vec2 uvCurr = clamp(vec2(0.5) + p * (1.0 + 0.13 * (1.0 - e)) - dir * (0.038 * wave * (1.0 - e)) - tang * (0.10 * (1.0 - e) * swirl), 0.0, 1.0);
                prevRgb = texture2D(uPrevTex, uvPrev).rgb;
                currRgb = sampleCurr(uvCurr);
                float edge = e * 1.48 - 0.24;
                float mask = smoothstep(edge + 0.22, edge - 0.22, r + swirl * 0.09);
                blendMask = clamp(mix(mask, e, 0.30), 0.0, 1.0);
                float dEdge = (r + swirl * 0.06 - edge) / 0.13;
                frontier = exp(-dEdge * dEdge) * bell * 0.20;
            }

            vec3 waveTint = mix(prevRgb, currRgb, 0.5) * 1.2 + frontierTint;
            vec3 outRgb = mix(prevRgb, currRgb, blendMask) + waveTint * frontier;
            outRgb *= uBrightness;
            gl_FragColor = vec4(clamp(outRgb, 0.0, 1.0), 1.0);
        }
    """

    const val BLUR_FRAGMENT_SHADER = """
        precision mediump float;
        varying vec2 vUv;
        uniform sampler2D uTexture;
        uniform vec2 uTexelOffset;
        uniform float uThreshold;
        void main() {
            vec4 c0 = texture2D(uTexture, vUv);
            vec4 c1 = texture2D(uTexture, vUv + uTexelOffset * 1.3846);
            vec4 c2 = texture2D(uTexture, vUv - uTexelOffset * 1.3846);
            vec4 c3 = texture2D(uTexture, vUv + uTexelOffset * 3.2307);
            vec4 c4 = texture2D(uTexture, vUv - uTexelOffset * 3.2307);
            vec4 sum = c0 * 0.2270 + (c1 + c2) * 0.3162 + (c3 + c4) * 0.0702;
            if (uThreshold > 0.0) {
                float lum = dot(sum.rgb, vec3(0.299, 0.587, 0.114));
                float boost = smoothstep(uThreshold, min(uThreshold + 0.35, 1.0), lum);
                sum.rgb *= boost;
            }
            gl_FragColor = sum;
        }
    """

    const val TEXTURE_BLIT_FRAGMENT_SHADER = """
        precision mediump float;
        varying vec2 vUv;
        uniform sampler2D uTexture;
        uniform float uAlpha;
        uniform vec2 uScale;
        uniform vec2 uOffset;
        void main() {
            vec2 uv = (vUv - 0.5) / max(uScale, vec2(0.001)) + 0.5 - uOffset;
            if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
                gl_FragColor = vec4(0.0);
                return;
            }
            vec4 tex = texture2D(uTexture, vec2(uv.x, 1.0 - uv.y));
            gl_FragColor = vec4(tex.rgb, tex.a * uAlpha);
        }
    """

    fun allocateFloatBuffer(capacityFloats: Int): FloatBuffer =
        ByteBuffer.allocateDirect(capacityFloats * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

    fun createQuadVbo(): Int {
        val bufs = IntArray(1)
        GLES20.glGenBuffers(1, bufs, 0)
        val buf = allocateFloatBuffer(FULLSCREEN_QUAD.size).apply {
            put(FULLSCREEN_QUAD)
            position(0)
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, bufs[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, FULLSCREEN_QUAD.size * 4, buf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        return bufs[0]
    }

    fun createQuadVao(quadVboId: Int, attrLocation: Int = 0): Int {
        if (quadVboId == 0) return 0
        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        val vao = vaos[0]
        if (vao == 0) return 0
        GLES30.glBindVertexArray(vao)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVboId)
        GLES20.glEnableVertexAttribArray(attrLocation)
        GLES20.glVertexAttribPointer(attrLocation, 2, GLES20.GL_FLOAT, false, 0, 0)
        GLES30.glBindVertexArray(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        return vao
    }

    fun deleteVao(vaoId: Int) {
        if (vaoId != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
        }
    }

    fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) return 0
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        if (vs == 0) return 0
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        if (fs == 0) {
            GLES20.glDeleteShader(vs)
            return 0
        }
        val prog = GLES20.glCreateProgram()
        if (prog == 0) {
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            return 0
        }
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (linked[0] == 0) {
            GLES20.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    fun createTexture2D(filter: Int = GLES20.GL_LINEAR): Int {
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return tex[0]
    }

    fun createExternalOesTexture(): Int {
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex[0])
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
        return tex[0]
    }

    fun uploadBitmapToTexture(textureId: Int, bitmap: Bitmap) {
        if (textureId == 0 || bitmap.isRecycled) return
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    fun createPlaceholderBitmap(width: Int = 8, height: Int = 8, color: Int = android.graphics.Color.TRANSPARENT): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        return bmp
    }

    fun drawTexturedQuad(
        quadVboId: Int,
        attrPos: Int,
        quadVaoId: Int = 0
    ) {
        if (quadVaoId != 0) {
            GLES30.glBindVertexArray(quadVaoId)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glBindVertexArray(0)
            return
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVboId)
        GLES20.glEnableVertexAttribArray(attrPos)
        GLES20.glVertexAttribPointer(attrPos, 2, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(attrPos)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }
}

internal class GlEglWindowSession {
    var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private set
    var context: EGLContext = EGL14.EGL_NO_CONTEXT
        private set
    var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        private set
    var esMajor: Int = 2
        private set
    var esMinor: Int = 0
        private set
    val isEs3: Boolean
        get() = esMajor >= 3

    fun init(surfaceTexture: SurfaceTexture): Boolean = initWindow(surfaceTexture)

    fun init(nativeSurface: android.view.Surface): Boolean = initWindow(nativeSurface)

    private fun initWindow(nativeWindow: Any): Boolean {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return false

        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return false

        val configAttribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 16,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) ||
            numConfigs[0] <= 0 || configs[0] == null
        ) {
            return false
        }
        val eglConfig = configs[0]!!

        // Upgrade engine to OpenGL ES 3.0+ first; fall back cleanly to ES 2.0 on older GPUs
        var requestedEs3 = true
        context = EGL14.eglCreateContext(
            display,
            eglConfig,
            EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE),
            0
        )
        if (context == EGL14.EGL_NO_CONTEXT) {
            requestedEs3 = false
            context = EGL14.eglCreateContext(
                display,
                eglConfig,
                EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
                0
            )
        }
        if (context == EGL14.EGL_NO_CONTEXT) return false

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        surface = EGL14.eglCreateWindowSurface(display, eglConfig, nativeWindow, surfaceAttribs, 0)
        if (surface == EGL14.EGL_NO_SURFACE) return false

        if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return false

        esMajor = if (requestedEs3) 3 else 2
        esMinor = 0
        if (requestedEs3) {
            val maj = IntArray(1)
            val min = IntArray(1)
            GLES30.glGetIntegerv(GLES30.GL_MAJOR_VERSION, maj, 0)
            GLES30.glGetIntegerv(GLES30.GL_MINOR_VERSION, min, 0)
            if (GLES20.glGetError() == GLES20.GL_NO_ERROR && maj[0] >= 2) {
                esMajor = maj[0]
                esMinor = min[0]
            }
        }
        return true
    }

    fun swapBuffers() {
        if (display != EGL14.EGL_NO_DISPLAY && surface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglSwapBuffers(display, surface)
        }
    }

    fun release() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(display, surface)
                surface = EGL14.EGL_NO_SURFACE
            }
            if (context != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(display, context)
                context = EGL14.EGL_NO_CONTEXT
            }
            EGL14.eglTerminate(display)
            display = EGL14.EGL_NO_DISPLAY
        }
        esMajor = 2
        esMinor = 0
    }
}

/**
 * Downsampled dual-pass bloom FBO pipeline sized purely from viewport metrics.
 * Avoids per-frame allocations cleanly.
 */
internal class GlBloomPipeline {
    private var sceneFbo = 0
    private var sceneTex = 0
    private var morphPrevTex = 0
    private var sceneDepthRbo = 0
    private var pingFbo = 0
    private var pingTex = 0
    private var pongFbo = 0
    private var pongTex = 0

    var width = 0
        private set
    var height = 0
        private set
    var bloomWidth = 0
        private set
    var bloomHeight = 0
        private set

    private var blurProgram = 0
    private var blurPosLoc = -1
    private var blurTexLoc = -1
    private var blurOffsetLoc = -1
    private var blurThreshLoc = -1

    private var compositeProgram = 0
    private var compPosLoc = -1
    private var compSceneLoc = -1
    private var compBloomLoc = -1
    private var compGlowLoc = -1
    private var compBrightLoc = -1

    private var morphProgram = 0
    private var morphPosLoc = -1
    private var morphSceneLoc = -1
    private var morphBloomLoc = -1
    private var morphPrevLoc = -1
    private var morphGlowLoc = -1
    private var morphBrightLoc = -1
    private var morphProgressLoc = -1
    private var morphModeLoc = -1

    fun ensurePrograms(isEs3: Boolean = true) {
        if (blurProgram == 0) {
            blurProgram = if (isEs3) {
                GlUtils.createProgram(GlUtils.PASSTHROUGH_VERTEX_SHADER_ES3, GlUtils.BLUR_FRAGMENT_SHADER_ES3)
            } else 0
            if (blurProgram == 0) {
                blurProgram = GlUtils.createProgram(GlUtils.PASSTHROUGH_VERTEX_SHADER, GlUtils.BLUR_FRAGMENT_SHADER)
            }
            if (blurProgram != 0) {
                blurPosLoc = GLES20.glGetAttribLocation(blurProgram, "aPos")
                blurTexLoc = GLES20.glGetUniformLocation(blurProgram, "uTexture")
                blurOffsetLoc = GLES20.glGetUniformLocation(blurProgram, "uTexelOffset")
                blurThreshLoc = GLES20.glGetUniformLocation(blurProgram, "uThreshold")
            }
        }
        if (compositeProgram == 0) {
            compositeProgram = if (isEs3) {
                GlUtils.createProgram(
                    GlUtils.PASSTHROUGH_VERTEX_SHADER_ES3,
                    GlUtils.COMPOSITE_BLOOM_FRAGMENT_SHADER_ES3
                )
            } else 0
            if (compositeProgram == 0) {
                compositeProgram = GlUtils.createProgram(
                    GlUtils.PASSTHROUGH_VERTEX_SHADER,
                    GlUtils.COMPOSITE_BLOOM_FRAGMENT_SHADER
                )
            }
            if (compositeProgram != 0) {
                compPosLoc = GLES20.glGetAttribLocation(compositeProgram, "aPos")
                compSceneLoc = GLES20.glGetUniformLocation(compositeProgram, "uSceneTex")
                compBloomLoc = GLES20.glGetUniformLocation(compositeProgram, "uBloomTex")
                compGlowLoc = GLES20.glGetUniformLocation(compositeProgram, "uGlowStrength")
                compBrightLoc = GLES20.glGetUniformLocation(compositeProgram, "uBrightness")
            }
        }
        if (morphProgram == 0) {
            morphProgram = if (isEs3) {
                GlUtils.createProgram(
                    GlUtils.PASSTHROUGH_VERTEX_SHADER_ES3,
                    GlUtils.MORPH_BLOOM_FRAGMENT_SHADER_ES3
                )
            } else 0
            if (morphProgram == 0) {
                morphProgram = GlUtils.createProgram(
                    GlUtils.PASSTHROUGH_VERTEX_SHADER,
                    GlUtils.MORPH_BLOOM_FRAGMENT_SHADER
                )
            }
            if (morphProgram != 0) {
                morphPosLoc = GLES20.glGetAttribLocation(morphProgram, "aPos")
                morphSceneLoc = GLES20.glGetUniformLocation(morphProgram, "uSceneTex")
                morphBloomLoc = GLES20.glGetUniformLocation(morphProgram, "uBloomTex")
                morphPrevLoc = GLES20.glGetUniformLocation(morphProgram, "uPrevTex")
                morphGlowLoc = GLES20.glGetUniformLocation(morphProgram, "uGlowStrength")
                morphBrightLoc = GLES20.glGetUniformLocation(morphProgram, "uBrightness")
                morphProgressLoc = GLES20.glGetUniformLocation(morphProgram, "uMorphProgress")
                morphModeLoc = GLES20.glGetUniformLocation(morphProgram, "uMorphMode")
            }
        }
    }

    fun ensureSize(viewW: Int, viewH: Int) {
        val targetW = viewW.coerceAtLeast(16)
        val targetH = viewH.coerceAtLeast(16)
        if (width == targetW && height == targetH && sceneFbo != 0) return

        releaseTargets()
        width = targetW
        height = targetH
        val (bw, bh) = computeBloomDimensions(targetW, targetH)
        bloomWidth = bw
        bloomHeight = bh

        val fbos = IntArray(3)
        val texs = IntArray(4)
        val rbos = IntArray(1)
        GLES20.glGenFramebuffers(3, fbos, 0)
        GLES20.glGenTextures(4, texs, 0)
        GLES20.glGenRenderbuffers(1, rbos, 0)

        sceneFbo = fbos[0]
        pingFbo = fbos[1]
        pongFbo = fbos[2]
        sceneTex = texs[0]
        pingTex = texs[1]
        pongTex = texs[2]
        morphPrevTex = texs[3]
        sceneDepthRbo = rbos[0]

        allocateColorTarget(sceneFbo, sceneTex, width, height, sceneDepthRbo)
        allocateColorTarget(pingFbo, pingTex, bloomWidth, bloomHeight, 0)
        allocateColorTarget(pongFbo, pongTex, bloomWidth, bloomHeight, 0)

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, morphPrevTex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    /**
     * Zero-copy snapshot: swaps [sceneTex] (holding the finished outgoing visualizer frame)
     * with [morphPrevTex] and re-attaches the new [sceneTex] to [sceneFbo].
     */
    fun captureSceneForMorph(): Boolean {
        if (sceneFbo == 0 || sceneTex == 0 || morphPrevTex == 0) return false
        val oldScene = sceneTex
        sceneTex = morphPrevTex
        morphPrevTex = oldScene
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, sceneFbo)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER,
            GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D,
            sceneTex,
            0
        )
        return true
    }

    private fun allocateColorTarget(fbo: Int, tex: Int, w: Int, h: Int, depthRbo: Int) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex, 0)
        if (depthRbo != 0) {
            GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, depthRbo)
            GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES20.GL_DEPTH_COMPONENT16, w, h)
            GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT, GLES20.GL_RENDERBUFFER, depthRbo)
            GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, 0)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    fun bindSceneTarget() {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, sceneFbo)
        GLES20.glViewport(0, 0, width, height)
    }

    fun composeBloomToScreen(
        quadVboId: Int,
        glowStrength: Float,
        brightness: Float,
        passes: Int = 2,
        quadVaoId: Int = 0,
        screenWidth: Int = width,
        screenHeight: Int = height,
        morphProgress: Float = 1f,
        morphMode: Int = 0
    ) {
        if (blurProgram == 0 || compositeProgram == 0 || sceneTex == 0) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            return
        }

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)

        val activeGlow = if (glowStrength > 0.02f && passes > 0) glowStrength else 0f
        if (activeGlow > 0f) {
            GLES20.glUseProgram(blurProgram)
            GLES20.glViewport(0, 0, bloomWidth, bloomHeight)
            val texelX = (1.35f / bloomWidth.toFloat())
            val texelY = (1.35f / bloomHeight.toFloat())

            // Pass 1: thresholded horizontal downsample from sceneTex -> pingFbo
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, pingFbo)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sceneTex)
            GLES20.glUniform1i(blurTexLoc, 0)
            GLES20.glUniform2f(blurOffsetLoc, texelX, 0f)
            GLES20.glUniform1f(blurThreshLoc, 0.24f)
            GlUtils.drawTexturedQuad(quadVboId, blurPosLoc, quadVaoId)

            // Pass 2: vertical blur pingTex -> pongFbo
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, pongFbo)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, pingTex)
            GLES20.glUniform2f(blurOffsetLoc, 0f, texelY)
            GLES20.glUniform1f(blurThreshLoc, 0f)
            GlUtils.drawTexturedQuad(quadVboId, blurPosLoc, quadVaoId)

            if (passes >= 2) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, pingFbo)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, pongTex)
                GLES20.glUniform2f(blurOffsetLoc, texelX * 1.6f, 0f)
                GlUtils.drawTexturedQuad(quadVboId, blurPosLoc, quadVaoId)

                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, pongFbo)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, pingTex)
                GLES20.glUniform2f(blurOffsetLoc, 0f, texelY * 1.6f)
                GlUtils.drawTexturedQuad(quadVboId, blurPosLoc, quadVaoId)
            }
        }

        // Final composite to default screen framebuffer
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, screenWidth.coerceAtLeast(16), screenHeight.coerceAtLeast(16))
        val useMorph = morphProgress < 0.999f && morphProgram != 0 && morphPrevTex != 0
        if (useMorph) {
            GLES20.glUseProgram(morphProgram)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sceneTex)
            GLES20.glUniform1i(morphSceneLoc, 0)
            if (activeGlow > 0f) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, pongTex)
                GLES20.glUniform1i(morphBloomLoc, 1)
            }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, morphPrevTex)
            GLES20.glUniform1i(morphPrevLoc, 2)
            GLES20.glUniform1f(morphGlowLoc, activeGlow)
            GLES20.glUniform1f(morphBrightLoc, brightness)
            GLES20.glUniform1f(morphProgressLoc, morphProgress.coerceIn(0f, 1f))
            if (morphModeLoc >= 0) {
                GLES20.glUniform1i(morphModeLoc, morphMode.coerceIn(0, MORPH_MODE_COUNT - 1))
            }
            GlUtils.drawTexturedQuad(quadVboId, morphPosLoc, quadVaoId)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        } else {
            GLES20.glUseProgram(compositeProgram)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sceneTex)
            GLES20.glUniform1i(compSceneLoc, 0)
            if (activeGlow > 0f) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, pongTex)
                GLES20.glUniform1i(compBloomLoc, 1)
            }
            GLES20.glUniform1f(compGlowLoc, activeGlow)
            GLES20.glUniform1f(compBrightLoc, brightness)
            GlUtils.drawTexturedQuad(quadVboId, compPosLoc, quadVaoId)
        }

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }

    fun releaseTargets() {
        val fbos = intArrayOf(sceneFbo, pingFbo, pongFbo)
        GLES20.glDeleteFramebuffers(3, fbos, 0)
        val texs = intArrayOf(sceneTex, pingTex, pongTex, morphPrevTex)
        GLES20.glDeleteTextures(4, texs, 0)
        if (sceneDepthRbo != 0) {
            val rbos = intArrayOf(sceneDepthRbo)
            GLES20.glDeleteRenderbuffers(1, rbos, 0)
        }
        sceneFbo = 0
        pingFbo = 0
        pongFbo = 0
        sceneTex = 0
        pingTex = 0
        pongTex = 0
        morphPrevTex = 0
        sceneDepthRbo = 0
        width = 0
        height = 0
    }

    fun releaseAll() {
        releaseTargets()
        if (blurProgram != 0) {
            GLES20.glDeleteProgram(blurProgram)
            blurProgram = 0
        }
        if (compositeProgram != 0) {
            GLES20.glDeleteProgram(compositeProgram)
            compositeProgram = 0
        }
        if (morphProgram != 0) {
            GLES20.glDeleteProgram(morphProgram)
            morphProgram = 0
        }
    }

    companion object {
        const val MORPH_MODE_COUNT = 6

        fun computeBloomDimensions(viewW: Int, viewH: Int): Pair<Int, Int> {
            val bw = (viewW / 4).coerceIn(32, 480)
            val bh = (viewH / 4).coerceIn(32, 480)
            return bw to bh
        }
    }
}
