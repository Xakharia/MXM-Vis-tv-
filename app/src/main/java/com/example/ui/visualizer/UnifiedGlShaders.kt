package com.example.ui.visualizer

/**
 * OpenGL ES 3.00 (with ES 1.00 fallback) procedural and 3D stereo shaders for
 * [UnifiedGlVisualizerSurface].
 *
 * Audio texture layout (`uAudioTex`, 64x1 GL_RGBA8, GL_LINEAR):
 *   R = spectrum[i]      (0..1)
 *   G = peaks[i]         (0..1)
 *   B = waveform[i]      (-1..1 mapped to 0..1)
 *   A = waveform[i + 64] (-1..1 mapped to 0..1)
 */
internal object UnifiedGlShaders {

    val UNIFIED_STAGE_FRAGMENT_SHADER_ES3: String = buildUnifiedFragmentShader(isEs3 = true)
    val UNIFIED_STAGE_FRAGMENT_SHADER_ES2: String = buildUnifiedFragmentShader(isEs3 = false)

    private val parsedStageShader: ParsedStageShader by lazy {
        parseStageBranches(buildStageBody())
    }

    val availableStyleShaderIndices: Set<Int>
        get() = parsedStageShader.branches.keys

    /**
     * Builds a lean fragment shader containing only the requested [styleIndex] branch
     * (with zero `uStyleIndex ==` branching), reducing compile time and GPU register pressure.
     * Falls back to the full unified shader if [styleIndex] is not present.
     */
    fun buildStyleFragmentShader(isEs3: Boolean, styleIndex: Int): String {
        val parsed = parsedStageShader
        val branch = parsed.branches[styleIndex] ?: return if (isEs3) {
            UNIFIED_STAGE_FRAGMENT_SHADER_ES3
        } else {
            UNIFIED_STAGE_FRAGMENT_SHADER_ES2
        }
        val header = buildStageHeader(isEs3)
        return header.trimIndent() + "\n" + parsed.prefix + "\n" + branch + "\n" + parsed.suffix
    }

    val STEREO_3D_QUAD_VERTEX_SHADER_ES3 = """#version 300 es
        uniform mat4 uMvp;
        uniform float uZOffset;
        layout(location = 0) in vec2 aPos;
        out vec2 vUv;
        void main() {
            vUv = vec2(aPos.x * 0.5 + 0.5, 0.5 - aPos.y * 0.5);
            gl_Position = uMvp * vec4(aPos.x, aPos.y, uZOffset, 1.0);
        }
    """.trimIndent()

    val STEREO_3D_QUAD_VERTEX_SHADER_ES2 = """
        uniform mat4 uMvp;
        uniform float uZOffset;
        attribute vec2 aPos;
        varying vec2 vUv;
        void main() {
            vUv = vec2(aPos.x * 0.5 + 0.5, 0.5 - aPos.y * 0.5);
            gl_Position = uMvp * vec4(aPos.x, aPos.y, uZOffset, 1.0);
        }
    """.trimIndent()

    val STEREO_DIAL_FRAGMENT_SHADER_ES3 = """#version 300 es
        precision mediump float;
        in vec2 vUv;
        out vec4 fragColor;
        uniform sampler2D uDialTex;
        uniform vec2 uTilt;
        uniform float uStereo3d;
        uniform float uBeat;
        uniform float uIsGold;

        void main() {
            vec4 dial = texture(uDialTex, vUv);
            // Subtle 3D Gaussian bezel specular sheen shifting with phone tilt
            vec2 specCenter = vec2(0.5 - uTilt.x * 0.65, 0.36 + uTilt.y * 0.65);
            float d = length((vUv - specCenter) * vec2(1.0, 1.4));
            float sheen = exp(-d * d * 4.5) * (0.08 + uBeat * 0.08) * uStereo3d;
            vec3 sheenCol = uIsGold > 0.5 ? vec3(1.0, 0.90, 0.55) : vec3(0.42, 0.92, 1.0);
            vec3 col = clamp(dial.rgb + sheenCol * sheen, 0.0, 1.0);
            fragColor = vec4(col, dial.a);
        }
    """.trimIndent()

    val STEREO_DIAL_FRAGMENT_SHADER_ES2 = """
        precision mediump float;
        varying vec2 vUv;
        uniform sampler2D uDialTex;
        uniform vec2 uTilt;
        uniform float uStereo3d;
        uniform float uBeat;
        uniform float uIsGold;

        void main() {
            vec4 dial = texture2D(uDialTex, vUv);
            vec2 specCenter = vec2(0.5 - uTilt.x * 0.65, 0.36 + uTilt.y * 0.65);
            float d = length((vUv - specCenter) * vec2(1.0, 1.4));
            float sheen = exp(-d * d * 4.5) * (0.08 + uBeat * 0.08) * uStereo3d;
            vec3 sheenCol = uIsGold > 0.5 ? vec3(1.0, 0.90, 0.55) : vec3(0.42, 0.92, 1.0);
            vec3 col = clamp(dial.rgb + sheenCol * sheen, 0.0, 1.0);
            gl_FragColor = vec4(col, dial.a);
        }
    """.trimIndent()

    /**
     * Renders both VFD Cyan and Gold Watts analog needles, subtle fast-swing motion trails,
     * dynamic tilting cast shadows beneath the volume hands, and Gaussian backlit needle glow
     * directly in 3D space with a guaranteed minimum pixel thickness so hands never fragment.
     */
    val STEREO_NEEDLE_FRAGMENT_SHADER_ES3 = """#version 300 es
        precision highp float;
        in vec2 vUv;
        out vec4 fragColor;
        uniform float uIsGold;
        uniform float uLeftNeedle;
        uniform float uRightNeedle;
        uniform float uLeftTrailNeedle;
        uniform float uRightTrailNeedle;
        uniform float uLeftMaxLed;
        uniform float uRightMaxLed;
        uniform float uDrawMode;       // 0.0 = all, 1.0 = MAX LED only (dial plane), 2.0 = needle/shadow/trail/cap
        uniform vec2 uShadowOffset;
        uniform float uIsPortrait;
        uniform float uGlow;
        uniform vec2 uResolution;
        uniform vec4 uPrimaryBounds;   // left, top, right, bottom in 0..1 UV
        uniform vec4 uSecondaryBounds; // left, top, right, bottom in 0..1 UV

        float sdSegment(vec2 p, vec2 a, vec2 b) {
            vec2 pa = p - a, ba = b - a;
            float h = clamp(dot(pa, ba) / max(dot(ba, ba), 1e-6), 0.0, 1.0);
            return length(pa - ba * h);
        }

        vec4 evalMeterOverlay(vec2 uv, vec4 bnd, float needleNorm, float trailNorm, float maxLed, float aspect) {
            float boxW = max(0.05, bnd.z - bnd.x);
            float boxH = max(0.05, bnd.w - bnd.y);
            if (uv.x < bnd.x || uv.x > bnd.z || uv.y < bnd.y || uv.y > bnd.w) {
                return vec4(0.0);
            }

            bool drawLed = uDrawMode < 1.5;
            bool drawHand = uDrawMode < 0.5 || uDrawMode > 1.5;
            vec2 p = vec2(uv.x * aspect, uv.y);
            vec4 outCol = vec4(0.0);

            // Red Max-VU indicator jewel on dial plane (locked inside bezel ring)
            if (drawLed && maxLed > 0.04) {
                vec2 ledCenter = vec2((bnd.x + boxW * 0.895) * aspect, bnd.y + boxH * 0.165);
                float ledR = min(boxW * aspect, boxH) * 0.030;
                float dLed = length(p - ledCenter);
                float jewelMask = (1.0 - smoothstep(ledR * 0.88, ledR * 1.06, dLed)) * maxLed;
                float coreMaskLed = exp(-dLed * dLed / max(1e-6, ledR * ledR * 0.40)) * maxLed;
                float ledHalo = exp(-dLed * dLed / max(1e-5, ledR * ledR * 2.8)) * (0.48 + uGlow * 0.36) * maxLed;
                vec3 ledRgb = mix(vec3(1.0, 0.14, 0.10), vec3(1.0, 0.90, 0.88), coreMaskLed * 0.85);
                float ledAlpha = clamp(max(jewelMask, ledHalo), 0.0, 1.0);
                outCol.rgb = mix(outCol.rgb, ledRgb, ledAlpha);
                outCol.a = max(outCol.a, ledAlpha);
            }

            if (!drawHand) {
                return outCol;
            }

            float arcR = min(boxW * aspect * (uIsGold > 0.5 ? 0.46 : 0.44), boxH * (uIsGold > 0.5 ? 0.78 : 0.72));
            vec2 pivotPx = vec2(
                (bnd.x + bnd.z) * 0.5 * aspect,
                bnd.w - boxH * (uIsGold > 0.5 ? 0.04 : 0.16)
            );

            float startDeg = uIsGold > 0.5 ? 223.0 : 224.0;
            float sweepDeg = uIsGold > 0.5 ? 94.0 : 92.0;
            float nNorm = clamp(needleNorm, 0.0, 1.0);
            float tNorm = clamp(trailNorm, 0.0, 1.0);
            float rad = radians(startDeg + nNorm * sweepDeg);
            vec2 dir = vec2(cos(rad), sin(rad));

            vec2 nStart = pivotPx + dir * (arcR * 0.14);
            vec2 nTip = pivotPx + dir * (arcR * 1.07);
            vec2 shOff = vec2(uShadowOffset.x * aspect, -uShadowOffset.y);

            float dShadow = sdSegment(p, nStart + shOff, nTip + shOff);
            float dNeedle = sdSegment(p, nStart, nTip);

            // Guarantee >= ~1.65 px half-width so thin/diagonal needles stay solid on any screen size
            float minPxR = 1.65 / max(120.0, uResolution.y);
            float pxScale = max(minPxR, arcR * 0.025);
            float shAlpha = (1.0 - smoothstep(pxScale * 0.75, pxScale * 2.5, dShadow)) * (uIsGold > 0.5 ? 0.34 : 0.52);

            if (outCol.a < 0.01) {
                outCol = vec4(0.0, 0.0, 0.0, shAlpha);
            } else {
                outCol.a = max(outCol.a, shAlpha);
            }

            // Subtle swept motion trail behind fast-moving volume hands
            float trailSpan = abs(nNorm - tNorm);
            if (trailSpan > 0.004) {
                float trailAcc = 0.0;
                for (int i = 0; i < 4; i++) {
                    float f = (float(i) + 0.5) / 4.0;
                    float trRad = radians(startDeg + mix(tNorm, nNorm, f) * sweepDeg);
                    vec2 trDir = vec2(cos(trRad), sin(trRad));
                    vec2 trA = pivotPx + trDir * (arcR * 0.16);
                    vec2 trB = pivotPx + trDir * (arcR * 1.05);
                    float dTr = sdSegment(p, trA, trB);
                    float mTr = 1.0 - smoothstep(pxScale * 0.55, pxScale * 1.35, dTr);
                    trailAcc = max(trailAcc, mTr * f * f);
                }
                float trailStrength = clamp(trailSpan * 10.0, 0.0, 1.0) * 0.24 * trailAcc;
                vec3 trailCol = uIsGold > 0.5 ? vec3(1.0, 0.36, 0.08) : vec3(0.14, 0.90, 1.0);
                outCol.rgb = mix(outCol.rgb, trailCol, trailStrength);
                outCol.a = max(outCol.a, trailStrength);
            }

            if (uIsGold > 0.5) {
                float needleMask = 1.0 - smoothstep(pxScale * 0.58, pxScale * 1.18, dNeedle);
                float haloMask = exp(-dNeedle * dNeedle / max(1e-5, pxScale * pxScale * 7.5)) * (0.20 + uGlow * 0.28);
                vec3 nCol = vec3(1.0, 0.24, 0.0);
                outCol.rgb = mix(outCol.rgb, nCol, clamp(needleMask + haloMask, 0.0, 1.0));
                outCol.a = max(outCol.a, clamp(needleMask + haloMask * 0.62, 0.0, 1.0));

                // Amber semi-circle pivot cap
                float capR = clamp(arcR * 0.21, 0.015, 0.14);
                float dCap = length(p - pivotPx);
                float capMask = 1.0 - smoothstep(capR * 0.92, capR, dCap);
                float capShade = clamp(1.0 - dCap / max(capR, 0.001), 0.0, 1.0);
                vec3 capCol = mix(vec3(0.26, 0.13, 0.0), vec3(0.77, 0.51, 0.09), capShade);
                outCol.rgb = mix(outCol.rgb, capCol, capMask);
                outCol.a = max(outCol.a, capMask);
            } else {
                float coreMask = 1.0 - smoothstep(pxScale * 0.52, pxScale * 1.08, dNeedle);
                float gaussianGlow = exp(-dNeedle * dNeedle / max(1e-5, pxScale * pxScale * 9.5)) * (0.45 + uGlow * 0.48);
                vec3 cyan = vec3(0.12, 0.89, 1.0);
                vec3 core = vec3(0.68, 0.97, 1.0);
                vec3 needleRgb = mix(cyan, core, coreMask);
                float combined = clamp(coreMask + gaussianGlow * 0.65, 0.0, 1.0);
                outCol.rgb = mix(outCol.rgb, needleRgb, combined);
                outCol.a = max(outCol.a, combined);

                // Stepped teal pivot bezel housing
                float baseW = arcR * 0.84;
                float baseH = arcR * 0.09;
                vec2 rel = p - vec2(pivotPx.x, pivotPx.y + arcR * 0.065);
                if (abs(rel.x) < baseW * 0.5 && abs(rel.y) < baseH * 0.55) {
                    outCol = vec4(0.04, 0.26, 0.32, 1.0);
                }
                vec2 relTop = p - vec2(pivotPx.x, pivotPx.y + arcR * 0.01);
                if (abs(relTop.x) < baseW * 0.24 && abs(relTop.y) < baseH * 0.48) {
                    outCol = vec4(0.055, 0.36, 0.44, 1.0);
                }
            }
            return outCol;
        }

        void main() {
            float aspect = max(0.3, uResolution.x / max(1.0, uResolution.y));
            vec4 c1 = evalMeterOverlay(vUv, uPrimaryBounds, uLeftNeedle, uLeftTrailNeedle, uLeftMaxLed, aspect);
            vec4 c2 = evalMeterOverlay(vUv, uSecondaryBounds, uRightNeedle, uRightTrailNeedle, uRightMaxLed, aspect);
            vec4 res = c1.a >= c2.a ? c1 : c2;
            if (res.a < 0.01) discard;
            fragColor = res;
        }
    """.trimIndent()

    val STEREO_NEEDLE_FRAGMENT_SHADER_ES2 = STEREO_NEEDLE_FRAGMENT_SHADER_ES3
        .replace("#version 300 es\n", "")
        .replace("in vec2 vUv;", "varying vec2 vUv;")
        .replace("out vec4 fragColor;\n", "")
        .replace("fragColor =", "gl_FragColor =")

    val STEREO_READOUT_VERTEX_SHADER_ES3 = """#version 300 es
        uniform mat4 uMvp;
        uniform float uZOffset;
        uniform vec4 uQuadNdc; // leftNdc, bottomNdc, rightNdc, topNdc
        uniform vec4 uUvRect;  // u0, vTop, u1, vBottom
        layout(location = 0) in vec2 aPos;
        out vec2 vUv;
        void main() {
            vec2 unitPos = aPos * 0.5 + 0.5;
            float px = mix(uQuadNdc.x, uQuadNdc.z, unitPos.x);
            float py = mix(uQuadNdc.y, uQuadNdc.w, unitPos.y);
            vUv = vec2(mix(uUvRect.x, uUvRect.z, unitPos.x), mix(uUvRect.w, uUvRect.y, unitPos.y));
            gl_Position = uMvp * vec4(px, py, uZOffset, 1.0);
        }
    """.trimIndent()

    val STEREO_READOUT_VERTEX_SHADER_ES2 = """
        uniform mat4 uMvp;
        uniform float uZOffset;
        uniform vec4 uQuadNdc;
        uniform vec4 uUvRect;
        attribute vec2 aPos;
        varying vec2 vUv;
        void main() {
            vec2 unitPos = aPos * 0.5 + 0.5;
            float px = mix(uQuadNdc.x, uQuadNdc.z, unitPos.x);
            float py = mix(uQuadNdc.y, uQuadNdc.w, unitPos.y);
            vUv = vec2(mix(uUvRect.x, uUvRect.z, unitPos.x), mix(uUvRect.w, uUvRect.y, unitPos.y));
            gl_Position = uMvp * vec4(px, py, uZOffset, 1.0);
        }
    """.trimIndent()

    val STEREO_READOUT_FRAGMENT_SHADER_ES3 = """#version 300 es
        precision mediump float;
        in vec2 vUv;
        out vec4 fragColor;
        uniform sampler2D uTexture;
        void main() {
            vec4 tex = texture(uTexture, vUv);
            if (tex.a < 0.01) discard;
            fragColor = tex;
        }
    """.trimIndent()

    val STEREO_READOUT_FRAGMENT_SHADER_ES2 = """
        precision mediump float;
        varying vec2 vUv;
        uniform sampler2D uTexture;
        void main() {
            vec4 tex = texture2D(uTexture, vUv);
            if (tex.a < 0.01) discard;
            gl_FragColor = tex;
        }
    """.trimIndent()

    private fun buildStageHeader(isEs3: Boolean): String = if (isEs3) {
        """#version 300 es
        precision highp float;
        in vec2 vUv;
        out vec4 fragColor;
        #define SAMPLE_TEX(t, uv) texture(t, uv)
        #define FRAG_OUT fragColor
        """
    } else {
        """
        precision highp float;
        varying vec2 vUv;
        #define SAMPLE_TEX(t, uv) texture2D(t, uv)
        #define FRAG_OUT gl_FragColor
        """
    }

    private fun buildUnifiedFragmentShader(isEs3: Boolean): String {
        return buildStageHeader(isEs3).trimIndent() + "\n" + buildStageBody()
    }

    private fun buildStageBody(): String {
        val body = """
            uniform sampler2D uAudioTex;
            uniform int uStyleIndex;
            uniform float uPhase;
            uniform float uBass;
            uniform float uMid;
            uniform float uTreble;
            uniform float uBeat;
            uniform float uKick;
            uniform float uIntensity;
            uniform float uFreqTilt;
            uniform float uGlow;
            uniform float uStereo3d;
            uniform float uLeftLevel;
            uniform float uRightLevel;
            uniform float uLeftPeak;
            uniform float uRightPeak;
            uniform vec2 uResolution;
            uniform vec2 uStereoTilt;
            uniform vec2 uShadowOffset;
            uniform vec3 uPrimary;
            uniform vec3 uSecondary;
            uniform vec3 uTertiary;
            uniform vec3 uHighlight;
            uniform int uRainbowPrism;
            uniform vec4 uStemLevels; // x = bass, y = snare, z = hiHat, w = vocal
            uniform int uLayerMode;   // 0 = full, 1 = back behind art, 2 = front over art
            uniform vec3 uDrums;      // x = kick, y = snare, z = hat
            uniform vec3 uLeftDrums;  // x = left kick, y = left snare, z = left hat
            uniform vec3 uRightDrums; // x = right kick, y = right snare, z = right hat
            uniform vec3 uKickRingR;  // 3 expanding CRT kick ring radii
            uniform vec3 uKickRingA;  // 3 expanding CRT kick ring alphas
            uniform vec4 uKickReact;  // x = kickPulse, y = kickShift (0..1), z = kickStep, w = warpOffset
            uniform float uWallTimeSec;
            uniform vec4 uArtRect;    // u0, v0 (bottom), u1, v1 (top) in 0..1 UV

            const float PI = 3.14159265;
            const float TAU = 6.28318530;

            float hash21(vec2 p) {
                p = fract(p * vec2(123.34, 456.21));
                p += dot(p, p + 45.32);
                return fract(p.x * p.y);
            }

            float vnoise2(vec2 p) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                vec2 u = f * f * (3.0 - 2.0 * f);
                float a = hash21(i);
                float b = hash21(i + vec2(1.0, 0.0));
                float c = hash21(i + vec2(0.0, 1.0));
                float d = hash21(i + vec2(1.0, 1.0));
                return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
            }

            float fbm3(vec2 p) {
                float v = 0.0;
                float a = 0.5;
                for (int i = 0; i < 3; i++) {
                    v += a * vnoise2(p);
                    p = vec2(p.x * 0.80 - p.y * 0.60, p.x * 0.60 + p.y * 0.80) * 2.05 + vec2(1.7, 9.2);
                    a *= 0.5;
                }
                return v;
            }

            float sdBox(vec2 p, vec2 b, float r) {
                vec2 q = abs(p) - b + vec2(r);
                return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
            }

            float segDist(vec2 p, vec2 a, vec2 b) {
                vec2 pa = p - a;
                vec2 ba = b - a;
                float h = clamp(dot(pa, ba) / max(1e-6, dot(ba, ba)), 0.0, 1.0);
                return length(pa - ba * h);
            }

            float tiltGain(float normX) {
                float centered = normX - 0.5;
                return clamp(1.0 + uFreqTilt * centered * 1.15, 0.25, 2.25);
            }

            float sampleSpec(float x) {
                float u = clamp(x, 0.0, 1.0);
                float raw = SAMPLE_TEX(uAudioTex, vec2(u, 0.5)).r;
                return clamp(raw * uIntensity * tiltGain(u), 0.0, 1.0);
            }

            float samplePeak(float x) {
                float u = clamp(x, 0.0, 1.0);
                float raw = SAMPLE_TEX(uAudioTex, vec2(u, 0.5)).g;
                return clamp(raw * tiltGain(u), 0.0, 1.0);
            }

            float sampleWave128(float x) {
                float u = clamp(x, 0.0, 1.0);
                vec4 tex = SAMPLE_TEX(uAudioTex, vec2(fract(u * 2.0), 0.5));
                float v = (u < 0.5) ? tex.b : tex.a;
                return (v * 2.0 - 1.0) * uIntensity;
            }

            vec3 hsv2rgb(vec3 c) {
                vec4 K = vec4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
                vec3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
                return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
            }

            vec3 paletteColor(float t) {
                float ct = clamp(t, 0.0, 1.0);
                if (uRainbowPrism == 1) {
                    return hsv2rgb(vec3(fract(ct * 0.88), 0.88, 1.0));
                }
                return ct < 0.5
                    ? mix(uPrimary, uSecondary, ct * 2.0)
                    : mix(uSecondary, uTertiary, (ct - 0.5) * 2.0);
            }

            void main() {
                float aspect = max(0.3, uResolution.x / max(1.0, uResolution.y));
                vec2 uv = vUv;
                vec2 centered = (uv - 0.5) * vec2(aspect, 1.0);
                vec3 col = vec3(0.0);
                float alpha = 0.0;

                if (uStyleIndex == 0) {
                    // 0: Classic Segmented Bars flush to bottom of screen with 3D tilt perspective & side bevel
                    vec2 tilt = clamp(uStereoTilt, vec2(-0.34), vec2(0.34));
                    vec2 p0 = uv - vec2(0.5, 0.45);
                    float persp = max(0.62, 1.0 + p0.x * tilt.x * 0.65 + p0.y * tilt.y * 0.55);
                    vec2 wuv = vec2(0.5, 0.45) + p0 / persp + vec2(tilt.x * 0.055, tilt.y * 0.045);

                    float cols = 38.0;
                    float bevelShift = clamp(-tilt.x * 0.55, -0.22, 0.22);
                    if (abs(bevelShift) < 0.045) {
                        bevelShift = (bevelShift >= 0.0) ? 0.045 : -0.045;
                    }
                    float shadowOffX = -tilt.x * 0.04 + 0.012;
                    float shadowOffY = -tilt.y * 0.03 - 0.014;

                    // Soft projected drop shadow behind bars
                    vec2 suv = wuv - vec2(shadowOffX, shadowOffY);
                    if (suv.x >= 0.0 && suv.x <= 1.0 && suv.y >= 0.0) {
                        float sCid = floor(suv.x * cols);
                        float sLx = fract(suv.x * cols) - 0.5;
                        float sMag = max(0.025, sampleSpec((sCid + 0.5) / cols));
                        float sTop = sMag * 0.90;
                        if (suv.y <= sTop && abs(sLx) < 0.38) {
                            float sEdge = (1.0 - smoothstep(0.22, 0.38, abs(sLx))) * 0.30;
                            alpha = max(alpha, sEdge);
                        }
                    }

                    // Extruded 3D side bevel face shifted by phone tilt
                    vec2 buv = wuv + vec2(bevelShift / cols, -tilt.y * 0.012);
                    if (buv.x >= 0.0 && buv.x <= 1.0 && buv.y >= 0.0) {
                        float bCid = floor(buv.x * cols);
                        float bLx = fract(buv.x * cols) - 0.5;
                        float bBinU = (bCid + 0.5) / cols;
                        float bMag = max(0.025, sampleSpec(bBinU));
                        float bTop = bMag * 0.90;
                        if (buv.y <= bTop && abs(bLx) < 0.35) {
                            float gradT = clamp(buv.y / max(0.05, bMag * 0.90), 0.0, 1.0);
                            vec3 sideCol = mix(uSecondary * 0.38, uPrimary * 0.52, gradT) * 0.72;
                            float bEdge = 1.0 - smoothstep(0.27, 0.35, abs(bLx));
                            col = sideCol;
                            alpha = max(alpha, bEdge * 0.88);
                        }
                    }

                    // Crisp front face anchored flush to bottom of screen (wuv.y = 0.0)
                    if (wuv.x >= 0.0 && wuv.x <= 1.0) {
                        float cid = floor(wuv.x * cols);
                        float localX = fract(wuv.x * cols) - 0.5;
                        float binU = (cid + 0.5) / cols;
                        float mag = max(0.025, sampleSpec(binU));
                        float peak = max(0.025, samplePeak(binU));
                        float barTop = mag * 0.90;
                        if (wuv.y >= 0.0 && wuv.y <= barTop && abs(localX) < 0.35) {
                            float gradT = clamp(wuv.y / max(0.05, mag * 0.90), 0.0, 1.0);
                            float sheen = 0.90 + 0.16 * (1.0 - abs(localX) / 0.35);
                            vec3 barCol = mix(uSecondary * 0.80, mix(uPrimary, uHighlight, gradT), gradT) * sheen;
                            if (barTop - wuv.y < 0.018) {
                                barCol = mix(barCol, uHighlight, 0.55);
                            }
                            float edge = 1.0 - smoothstep(0.28, 0.35, abs(localX));
                            col = barCol;
                            alpha = max(alpha, edge * 0.96);
                        }
                        float peakY = peak * 0.90;
                        if (abs(wuv.y - peakY) < 0.008 && abs(localX) < 0.35) {
                            col = uHighlight;
                            alpha = max(alpha, 0.95);
                        }
                    }
                } else if (uStyleIndex == 1) {
                    // 1: Mirror Horizon with 3D perspective tilt, depth bevel & horizon reflection
                    vec2 tilt = clamp(uStereoTilt, vec2(-0.34), vec2(0.34));
                    vec2 p0 = uv - vec2(0.5, 0.5);
                    float persp = max(0.62, 1.0 + p0.x * tilt.x * 0.65 + p0.y * tilt.y * 0.52);
                    vec2 wuv = vec2(0.5, 0.5) + p0 / persp + vec2(tilt.x * 0.055, tilt.y * 0.042);

                    float cols = 44.0;
                    float bevelShift = clamp(-tilt.x * 0.55, -0.22, 0.22);
                    if (abs(bevelShift) < 0.042) {
                        bevelShift = (bevelShift >= 0.0) ? 0.042 : -0.042;
                    }

                    // Extruded 3D rear bevel slice shifted by phone tilt
                    vec2 buv = wuv + vec2(bevelShift / cols, -tilt.y * 0.012);
                    if (buv.x >= 0.0 && buv.x <= 1.0) {
                        float bCid = floor(buv.x * cols);
                        float bLx = fract(buv.x * cols) - 0.5;
                        float bMag = max(0.03, sampleSpec((bCid + 0.5) / cols));
                        float bDy = abs(buv.y - 0.5);
                        float bHalfH = bMag * 0.42;
                        if (bDy <= bHalfH && abs(bLx) < 0.34) {
                            vec3 bc = paletteColor(bCid / cols) * 0.42;
                            float bFade = 1.0 - smoothstep(bHalfH * 0.45, bHalfH, bDy);
                            float bMask = (1.0 - smoothstep(0.26, 0.34, abs(bLx))) * (0.55 + 0.30 * bFade);
                            col = bc;
                            alpha = max(alpha, bMask);
                        }
                    }

                    // Front mirrored spectrum bars
                    if (wuv.x >= 0.0 && wuv.x <= 1.0) {
                        float cid = floor(wuv.x * cols);
                        float localX = fract(wuv.x * cols) - 0.5;
                        float mag = max(0.03, sampleSpec((cid + 0.5) / cols));
                        float dy = abs(wuv.y - 0.5);
                        float halfH = mag * 0.42;
                        if (dy <= halfH && abs(localX) < 0.33) {
                            vec3 c = paletteColor(cid / cols);
                            float fade = 1.0 - smoothstep(halfH * 0.55, halfH, dy);
                            float sheen = 0.88 + 0.20 * (1.0 - abs(localX) / 0.33);
                            col = mix(c, uHighlight, fade * 0.38) * sheen;
                            alpha = max(alpha, (1.0 - smoothstep(0.26, 0.33, abs(localX))) * (0.78 + 0.22 * fade));
                        }
                        float axisLine = exp(-abs(wuv.y - 0.5) * 260.0) * (0.38 + uBeat * 0.62);
                        col += uHighlight * axisLine;
                        alpha = max(alpha, axisLine);
                    }
                } else if (uStyleIndex == 2) {
                    // 2: Liquid Contour
                    float mag = sampleSpec(uv.x);
                    float wave = sin(uPhase * 2.5 + uv.x * 12.0) * 0.015;
                    float curveY = clamp(0.15 + mag * 0.66 + wave, 0.12, 0.92);
                    float dist = abs(uv.y - curveY);
                    float line = 1.0 - smoothstep(0.004, 0.013, dist);
                    float glowLine = exp(-dist * 45.0) * (0.38 + uGlow * 0.45);
                    vec3 c = paletteColor(uv.x);
                    if (uv.y < curveY && uv.y > 0.05) {
                        float fillT = clamp((uv.y - 0.05) / max(0.05, curveY - 0.05), 0.0, 1.0);
                        col = mix(uSecondary * 0.25, c, fillT);
                        alpha = fillT * 0.44;
                    }
                    col = mix(col, mix(c, uHighlight, 0.45), clamp(line + glowLine, 0.0, 1.0));
                    alpha = max(alpha, clamp(line + glowLine * 0.7, 0.0, 1.0));
                } else if (uStyleIndex == 3) {
                    // 3: Neon Oscilloscope
                    float w1 = 0.5 + sampleWave128(uv.x) * 0.35;
                    float w2 = 0.5 + sampleWave128(uv.x) * 0.19;
                    float d1 = abs(uv.y - w1);
                    float d2 = abs(uv.y - w2);
                    float trace1 = exp(-d1 * 185.0);
                    float glow1 = exp(-d1 * 38.0) * (0.35 + uGlow * 0.5);
                    float trace2 = exp(-d2 * 140.0) * 0.55;
                    col = uSecondary * trace2 + mix(uPrimary, uHighlight, trace1) * (trace1 + glow1);
                    alpha = clamp(trace1 + glow1 + trace2, 0.0, 1.0);
                } else if (uStyleIndex == 4) {
                    // 4: Harmonic Ribbons
                    float env = sin(uv.x * PI);
                    float wf = sampleWave128(uv.x) * 0.13;
                    for (int l = 0; l < 4; l++) {
                        float lf = float(l);
                        float energy = sampleSpec(lf * 0.22) * (0.4 + 0.6 * uIntensity);
                        float ry = 0.5 + sin(uv.x * 7.0 + uPhase * (1.5 + lf * 0.4) + lf) * (0.18 * energy) * env + wf;
                        float d = abs(uv.y - ry);
                        float line = exp(-d * (190.0 - lf * 20.0));
                        vec3 rc = l == 0 ? uPrimary : (l == 1 ? uSecondary : (l == 2 ? uTertiary : uHighlight));
                        col += rc * line * (0.85 - lf * 0.14);
                        alpha = max(alpha, line * (0.85 - lf * 0.14));
                    }
                } else if (uStyleIndex == 5) {
                    // 5: Particle Constellation orbiting in 3D behind or in front of centered album art
                    // Pure GLSL ES 2.00-safe computation (no dynamic array indexing or non-constant loop bounds)
                    vec3 acc = vec3(0.0);
                    float maxLinkD = min(aspect, 1.0) * (0.30 + uBeat * 0.08);
                    for (int i = 0; i < 12; i++) {
                        float fi = float(i);
                        float magI = sampleSpec(fract(fi * 0.0833));
                        vec2 nodeI = vec2(
                            0.39 * aspect * cos(uPhase * 0.42 + fi * 1.37),
                            0.37 * sin(uPhase * 0.54 + fi * 2.11 - magI * 0.45)
                        );
                        float nzI = sin(uPhase * 0.48 + fi * 1.73 + 0.35 * cos(fi * 2.3));

                        // Faint depth-sorted connecting lines to subsequent nodes
                        for (int j = 0; j < 12; j++) {
                            if (j <= i) continue;
                            float fj = float(j);
                            float magJ = sampleSpec(fract(fj * 0.0833));
                            vec2 nodeJ = vec2(
                                0.39 * aspect * cos(uPhase * 0.42 + fj * 1.37),
                                0.37 * sin(uPhase * 0.54 + fj * 2.11 - magJ * 0.45)
                            );
                            float nzJ = sin(uPhase * 0.48 + fj * 1.73 + 0.35 * cos(fj * 2.3));
                            float zMid = (nzI + nzJ) * 0.5;
                            bool lineInLayer = (uLayerMode == 0) ||
                                (uLayerMode == 1 && zMid < 0.0) ||
                                (uLayerMode == 2 && zMid >= 0.0);
                            if (!lineInLayer) continue;
                            float pairD = length(nodeI - nodeJ);
                            if (pairD < maxLinkD) {
                                float sd = segDist(centered, nodeI, nodeJ);
                                float lineMask = exp(-sd * 220.0);
                                float depthFade = 0.55 + 0.45 * (zMid * 0.5 + 0.5);
                                float lAlpha = (1.0 - pairD / maxLinkD) * 0.52 * depthFade * lineMask;
                                acc += mix(uPrimary, uSecondary, fi / 12.0) * lAlpha;
                            }
                        }

                        // Depth-sorted constellation node
                        bool inLayer = (uLayerMode == 0) ||
                            (uLayerMode == 1 && nzI < 0.0) ||
                            (uLayerMode == 2 && nzI >= 0.0);
                        if (inLayer) {
                            float depthScale = 0.72 + 0.38 * (nzI * 0.5 + 0.5);
                            float depthBright = 0.68 + 0.38 * (nzI * 0.5 + 0.5);
                            float d = length(centered - nodeI);
                            float rad = (0.015 + magI * 0.023) * depthScale;
                            float nodeGlow = exp(-d * d / max(1e-5, rad * rad * 1.9));
                            float core = exp(-d * d / max(1e-5, rad * rad * 0.36));
                            vec3 nc = mix(uPrimary, uSecondary, fi / 12.0);
                            acc += (nc * nodeGlow * 0.85 + uHighlight * core * 0.90) * depthBright;
                        }
                    }
                    col = acc;
                    alpha = clamp(max(acc.r, max(acc.g, acc.b)) * 1.15, 0.0, 1.0);
                } else if (uStyleIndex == 6) {
                    // 6: Chroma Plasma — larger, softer drum plasmas moving strictly over the artwork image
                    // with a luminous glossy reflection sheen cast across the artwork surface
                    if (uLayerMode == 1) {
                        col = vec3(0.0);
                        alpha = 0.0;
                    } else if (uv.x >= uArtRect.x && uv.x <= uArtRect.z && uv.y >= uArtRect.y && uv.y <= uArtRect.w) {
                        vec2 rectSize = max(vec2(0.01), uArtRect.zw - uArtRect.xy);
                        vec2 artUv = (uv - uArtRect.xy) / rectSize;
                        vec2 localP = artUv - 0.5;
                        vec3 acc = vec3(0.0);
                        vec3 sheenTint = vec3(0.0);
                        for (int i = 0; i < 3; i++) {
                            float fi = float(i);
                            float ang = uPhase * 0.22 + fi * (TAU / 3.0);
                            float drumE = (i == 0) ? uDrums.x : ((i == 1) ? uDrums.y : uDrums.z);
                            drumE = clamp(drumE, 0.0, 1.0);
                            // Keep cloud centers smoothly inside the artwork bounds
                            vec2 bc = vec2(cos(ang) * 0.27, sin(ang * 1.15) * 0.27);
                            float rad = (0.34 + drumE * 0.16) * (0.90 + 0.10 * min(uIntensity, 1.5));
                            float d = length(localP - bc);
                            float softCloud = exp(-d * d / max(1e-5, rad * rad * 0.95));
                            float outerBloom = exp(-d * d / max(1e-5, rad * rad * (1.85 + uGlow * 0.75))) * (0.44 + uGlow * 0.24);
                            vec3 c = (i == 0)
                                ? vec3(1.0, 0.24, 0.16)
                                : ((i == 1) ? vec3(0.08, 0.80, 1.0) : vec3(0.84, 0.22, 1.0));
                            vec3 coreTint = mix(c, vec3(1.0), 0.38);
                            float energyBoost = 0.42 + drumE * 0.62;
                            acc += (c * (softCloud * 0.58 + outerBloom * 0.36) + coreTint * softCloud * softCloud * 0.18) * energyBoost;
                            sheenTint += c * (0.32 + drumE * 0.68);
                        }
                        // Glossy diagonal artwork reflection sheen lit by drifting plasma colors
                        float sheenCoord = (artUv.x * 0.72 + artUv.y * 0.58) - (0.55 + 0.24 * sin(uPhase * 0.32));
                        float reflectionBand = exp(-sheenCoord * sheenCoord * 14.0) * 0.16;
                        float edgeFade = smoothstep(0.0, 0.08, artUv.x) * smoothstep(1.0, 0.92, artUv.x) *
                            smoothstep(0.0, 0.08, artUv.y) * smoothstep(1.0, 0.92, artUv.y);
                        acc += (sheenTint / 3.0) * reflectionBand * edgeFade;
                        col = acc;
                        alpha = clamp(length(acc) * 0.76 * edgeFade, 0.0, 0.74);
                    }
                } else if (uStyleIndex == 7) {
                    // 7: 2000s Peak Meter occupying 2/3 of the screen (non-colliding with 1/3 album art)
                    // Darker LED green, tiny 3D beveled box shape, subtle minimum glow on lit LEDs
                    float minDimPx = min(uResolution.x, uResolution.y);
                    float padPx = minDimPx * 0.03;
                    float gapPx = minDimPx * 0.03;
                    bool isPortrait = uResolution.y > uResolution.x;
                    float mL, mR, mB, mT;
                    if (isPortrait) {
                        float splitY = uResolution.y * 0.50;
                        mL = padPx / max(1.0, uResolution.x);
                        mR = (uResolution.x - padPx) / max(1.0, uResolution.x);
                        mB = padPx / max(1.0, uResolution.y);
                        mT = 1.0 - (splitY + gapPx * 0.5) / max(1.0, uResolution.y);
                    } else {
                        float splitX = uResolution.x / 3.0;
                        mL = (splitX + gapPx * 0.5) / max(1.0, uResolution.x);
                        mR = (uResolution.x - padPx) / max(1.0, uResolution.x);
                        mB = 0.07;
                        mT = 0.93;
                    }
                    float mW = max(0.01, mR - mL);
                    float mH = max(0.01, mT - mB);
                    if (uv.x >= mL && uv.x <= mR && uv.y >= mB && uv.y <= mT) {
                        // Subtle recessed dark rack backing
                        col = vec3(0.018, 0.024, 0.022);
                        alpha = 0.42;

                        float mx = (uv.x - mL) / mW;
                        float my = (uv.y - mB) / mH;
                        float cols = 22.0;
                        float segs = 16.0;
                        float cid = floor(mx * cols);
                        float lx = fract(mx * cols) - 0.5;
                        float sid = floor(my * segs);
                        float ly = fract(my * segs) - 0.5;
                        float mag = sampleSpec((cid + 0.5) / cols);
                        float peak = samplePeak((cid + 0.5) / cols);
                        float litThresh = floor(mag * segs);
                        float peakSeg = floor(peak * (segs - 1.0));
                        bool activeSeg = sid < litThresh || (peak > 0.02 && sid == peakSeg);

                        // Darker LED emerald green, balanced amber & red
                        vec3 sCol = sid >= 13.0
                            ? vec3(0.84, 0.16, 0.02)
                            : (sid >= 9.0 ? vec3(0.76, 0.54, 0.02) : vec3(0.0, 0.36, 0.16));

                        // Tiny 3D beveled LED box inside cell
                        float boxHalfX = 0.39;
                        float boxHalfY = 0.34;
                        vec2 bp = vec2(lx, ly);
                        if (abs(bp.x) <= boxHalfX && abs(bp.y) <= boxHalfY) {
                            vec2 n = bp / vec2(boxHalfX, boxHalfY);
                            float bevelTopLeft = smoothstep(0.55, 1.0, -n.x) * 0.18 + smoothstep(0.50, 1.0, n.y) * 0.24;
                            float bevelBotRight = smoothstep(0.55, 1.0, n.x) * 0.28 + smoothstep(0.50, 1.0, -n.y) * 0.34;
                            float dome = exp(-dot(n, n) * 1.45);
                            if (activeSeg) {
                                vec3 face = mix(sCol * 0.88, sCol * 1.28 + vec3(0.06), dome * 0.55);
                                face += vec3(0.14) * bevelTopLeft;
                                face *= (1.0 - bevelBotRight * 0.65);
                                // Dark crisp 3D rim edge
                                float rim = max(abs(n.x), abs(n.y));
                                if (rim > 0.84) {
                                    face *= mix(1.0, 0.42, (rim - 0.84) / 0.16);
                                }
                                col = face;
                                alpha = 0.97;
                            } else {
                                vec3 offFace = sCol * 0.11 * (0.85 + 0.20 * bevelTopLeft - 0.25 * bevelBotRight);
                                float rim = max(abs(n.x), abs(n.y));
                                if (rim > 0.86) offFace *= 0.50;
                                col = offFace;
                                alpha = 0.52;
                            }
                        } else if (activeSeg) {
                            // Subtle minimum glow right around each turned-on 3D LED box
                            vec2 edgeD = max(abs(bp) - vec2(boxHalfX, boxHalfY), vec2(0.0));
                            float gd = length(edgeD);
                            float miniGlow = exp(-gd * gd * 48.0) * (0.28 + uGlow * 0.18);
                            col = mix(col, sCol, clamp(miniGlow * 1.4, 0.0, 1.0));
                            alpha = max(alpha, clamp(0.42 + miniGlow, 0.0, 0.88));
                        }
                    }
                } else if (uStyleIndex == 8) {
                    // 8: CRT Phosphor XY (Green full signal + Red expanding kick explosion rings)
                    float cs = cos(uPhase * 0.4);
                    float sn = sin(uPhase * 0.4);
                    float bestD = 999.0;
                    for (int i = 0; i < 32; i++) {
                        float u = float(i) / 31.0;
                        vec4 t = SAMPLE_TEX(uAudioTex, vec2(u, 0.5));
                        float sx = (t.b * 2.0 - 1.0);
                        float sy = (t.a * 2.0 - 1.0);
                        vec2 pt = vec2(sx * cs - sy * sn, sx * sn + sy * cs) * 0.42 * uIntensity;
                        bestD = min(bestD, length(centered - pt));
                    }
                    float core = exp(-bestD * 150.0);
                    float halo = exp(-bestD * 34.0) * (0.45 + uGlow * 0.45);
                    float scan = 0.86 + 0.14 * sin(uv.y * uResolution.y * 0.75);
                    vec3 greenCol = (vec3(0.72, 0.96, 0.79) * core + vec3(0.0, 1.0, 0.40) * halo) * scan;

                    // Red kick explosion rings: start small & expand outward on each kick beat
                    float kCore = 0.0;
                    float kHalo = 0.0;
                    float minDim = min(aspect, 1.0);
                    float kRot = -uPhase * 0.55;
                    for (int r = 0; r < 3; r++) {
                        float ringR = (r == 0) ? uKickRingR.x : ((r == 1) ? uKickRingR.y : uKickRingR.z);
                        float ringA = (r == 0) ? uKickRingA.x : ((r == 1) ? uKickRingA.y : uKickRingA.z);
                        if (ringA > 0.005 && ringR > 0.002) {
                            float ang = atan(centered.y, centered.x) - kRot - float(r) * 1.1;
                            float wobble = 1.0 + 0.12 * ringA * sin(ang * 3.0 + uPhase * 2.8);
                            float targetR = ringR * minDim * min(uIntensity, 1.35) * wobble;
                            float ellipD = length(vec2(centered.x, centered.y / 0.92));
                            float rd = abs(ellipD - targetR);
                            kCore += exp(-rd * 145.0) * ringA;
                            kHalo += exp(-rd * 30.0) * (0.42 + uGlow * 0.45) * ringA;
                        }
                    }
                    kCore = clamp(kCore, 0.0, 1.35);
                    kHalo = clamp(kHalo, 0.0, 1.35);
                    vec3 redCol = (vec3(1.0, 0.72, 0.68) * kCore + vec3(1.0, 0.14, 0.08) * kHalo) * scan;
                    col = greenCol + redCol;
                    alpha = clamp(core + halo + kCore + kHalo, 0.0, 1.0);
                } else if (uStyleIndex == 9) {
                    // 9: Dot Matrix VU — bottom half of screen only
                    if (uv.y > 0.5) {
                        col = vec3(0.0);
                        alpha = 0.0;
                    } else {
                        vec2 dUv = vec2(uv.x, uv.y * 2.0);
                        float cols = 16.0;
                        float rows = 12.0;
                        float cid = floor(dUv.x * cols);
                        float rid = floor(dUv.y * rows);
                        vec2 f = fract(dUv * vec2(cols, rows)) - 0.5;
                        float mag = sampleSpec((cid + 0.5) / cols);
                        bool lit = rid < mag * rows;
                        float d = length(f);
                        vec3 c = mix(uPrimary, uSecondary, rid / rows);
                        if (lit) {
                            float dotGlow = exp(-d * d * 12.0);
                            col = mix(c, uHighlight, dotGlow * 0.7);
                            alpha = dotGlow;
                        } else {
                            col = c * 0.12;
                            alpha = (d < 0.32) ? 0.25 : 0.0;
                        }
                    }
                } else if (uStyleIndex == 10) {
                    // 10: Horizon Pulse
                    float env = sin(uv.x * PI);
                    float specY = 0.55 - sampleSpec(uv.x) * 0.25 * env;
                    float d = abs(uv.y - specY);
                    float line = exp(-d * 145.0);
                    float orbD = length(centered - vec2(0.0, -0.05));
                    float orb = exp(-orbD * orbD * 18.0) * (0.28 + uBass * 0.45);
                    col = mix(uPrimary, uSecondary, uv.x) * line + uPrimary * orb;
                    alpha = clamp(line + orb, 0.0, 1.0);
                } else if (uStyleIndex == 11) {
                    // 11: Stereo LED Vertical — symmetrical half-width 3-bar clusters [L, K, S] | art | [S, K, R]
                    vec2 shift = (uv - 0.5) + uStereoTilt * 0.03 * uStereo3d;
                    vec2 p = shift * vec2(aspect, 1.0);
                    float minDimH = min(aspect, 1.0);
                    bool isPortrait = aspect < 1.0;
                    float halfH = isPortrait ? 0.31 : 0.34;
                    float colW = isPortrait ? (aspect * 0.044) : (minDimH * 0.0425);
                    float barGap = colW * 0.28;
                    float clusterW = colW * 3.0 + barGap * 2.0;
                    float bezelPad = colW * 0.36;
                    float clusterHalfW = clusterW * 0.5 + bezelPad;
                    float innerGap = minDimH * 0.028;
                    float labelMargin = isPortrait ? (aspect * 0.068) : (minDimH * 0.055);
                    float clusterCenterOffset = isPortrait
                        ? (aspect * 0.5 - labelMargin - clusterHalfW)
                        : min(min(0.34, aspect * 0.26) + innerGap + clusterHalfW, aspect * 0.5 - labelMargin - clusterHalfW);
                    float bezelHalfW = clusterHalfW;
                    float bezelHalfH = halfH + bezelPad;
                    float segs = 16.0;

                    vec3 blueDeep = vec3(0.025, 0.215, 0.50);
                    vec3 blueBright = vec3(0.08, 0.355, 0.48);
                    vec3 blueOff = vec3(0.025, 0.07, 0.135);
                    vec3 kickDeep = vec3(0.55, 0.23, 0.03);
                    vec3 kickBright = vec3(0.76, 0.35, 0.07);
                    vec3 kickOff = vec3(0.14, 0.06, 0.015);
                    vec3 snareDeep = vec3(0.04, 0.35, 0.29);
                    vec3 snareBright = vec3(0.08, 0.56, 0.45);
                    vec3 snareOff = vec3(0.015, 0.09, 0.075);
                    vec3 redBright = vec3(1.0, 0.16, 0.29);
                    vec3 redOff = vec3(0.28, 0.05, 0.09);

                    for (int ch = 0; ch < 2; ch++) {
                        float cx = (ch == 0 ? -1.0 : 1.0) * clusterCenterOffset;
                        vec2 bp = p - vec2(cx, 0.0);
                        float bezel = sdBox(bp, vec2(bezelHalfW, bezelHalfH), min(0.02, bezelPad * 1.4));
                        float bezelSh = sdBox(bp - uShadowOffset * 1.4, vec2(bezelHalfW, bezelHalfH), min(0.02, bezelPad * 1.4));
                        if (uStereo3d > 0.5 && bezelSh < 0.02 && bezel >= 0.0) {
                            alpha = max(alpha, (1.0 - smoothstep(0.0, 0.02, bezelSh)) * 0.52);
                        }
                        if (bezel < 0.0) {
                            col = vec3(0.043, 0.055, 0.09);
                            alpha = 0.92;
                            if (bezel > -0.004) {
                                col = vec3(0.14, 0.22, 0.36);
                            }
                            if (abs(bp.x) < clusterW * 0.5 && abs(bp.y) < halfH) {
                                float slotStep = colW + barGap;
                                float relX = bp.x + clusterW * 0.5;
                                float slotF = floor(relX / max(0.0001, slotStep));
                                float lx = relX - slotF * slotStep;
                                if (slotF >= 0.0 && slotF < 3.0 && lx >= 0.0 && lx < colW) {
                                    // Map slot -> barType (0 = vocal, 1 = kick, 2 = snare)
                                    int barType = ch == 0 ? int(slotF + 0.5) : (2 - int(slotF + 0.5));
                                    vec3 drums = ch == 0 ? uLeftDrums : uRightDrums;
                                    float lvl = (barType == 0)
                                        ? clamp(uStemLevels.w, 0.0, 1.0)
                                        : (barType == 1 ? drums.x : drums.y);
                                    float pk = 0.0;

                                    float normY = (bp.y + halfH) / (2.0 * halfH);
                                    float sid = floor(normY * segs);
                                    float ly = abs(fract(normY * segs) - 0.5);
                                    if (ly < 0.34) {
                                        float exactLit = clamp(lvl, 0.0, 1.0) * segs;
                                        float fullLit = floor(exactLit);
                                        float leadFrac = smoothstep(0.0, 1.0, clamp(exactLit - fullLit, 0.0, 1.0));
                                        float pkSeg = floor(clamp(pk, 0.0, 1.0) * (segs - 1.0));
                                        bool isPeakHold = pk > 0.02 && sid == pkSeg;
                                        float pkFade = smoothstep(0.02, 0.08, pk);
                                        float litWeight = 0.0;
                                        if (sid < fullLit) {
                                            litWeight = 1.0;
                                        } else if (sid < fullLit + 0.5 && leadFrac > 0.01) {
                                            litWeight = leadFrac;
                                        }
                                        if (isPeakHold) {
                                            litWeight = max(litWeight, pkFade);
                                        }
                                        bool isRed = sid >= 14.0;
                                        vec3 deepCol = barType == 1 ? kickDeep : (barType == 2 ? snareDeep : blueDeep);
                                        vec3 brightCol = barType == 1 ? kickBright : (barType == 2 ? snareBright : blueBright);
                                        vec3 offBase = barType == 1 ? kickOff : (barType == 2 ? snareOff : blueOff);
                                        vec3 ac = isRed ? redBright : mix(deepCol, brightCol, sid / 14.0);
                                        vec3 dimCol = (isRed ? redOff : offBase) * 0.55;
                                        float cellLocalX = (lx - colW * 0.5) / max(0.0005, colW * 0.5);
                                        vec2 cellUv = vec2(cellLocalX, (fract(normY * segs) - 0.5) / 0.34);
                                        float mesh = 0.85 + 0.15 * cos(cellUv.x * PI * 4.0) * cos(cellUv.y * PI * 2.0);
                                        float lensCore = exp(-dot(cellUv, cellUv) * 1.9);
                                        float rimDark = 1.0 - smoothstep(0.74, 1.0, max(abs(cellUv.x), abs(cellUv.y))) * 0.35;
                                        float coreBlend = isRed ? 0.54 : 0.34;
                                        vec3 litRgb = mix(ac, vec3(1.0), lensCore * coreBlend) * mesh * rimDark;
                                        col = mix(dimCol * mesh * rimDark, litRgb, litWeight);
                                        if (litWeight > 0.04) {
                                            col += ac * (0.20 + uGlow * 0.28) * max(uStereo3d, 0.45) * litWeight;
                                        }
                                        alpha = 0.98;
                                    }
                                }
                            }
                        }
                    }
                } else if (uStyleIndex == 12) {
                    // 12: Stereo LED Horizontal placing L bar above and R bar below centered album artwork
                    vec2 shift = (uv - 0.5) + uStereoTilt * 0.03 * uStereo3d;
                    vec2 p = shift * vec2(aspect, 1.0);
                    bool isPortrait = aspect < 1.0;
                    float meterW = isPortrait ? (aspect * 0.82) : min(aspect * 0.72, 1.35);
                    float meterHalfW = meterW * 0.5;
                    float rowH = isPortrait ? (aspect * 0.0525) : 0.037;
                    float bezelPad = rowH * 0.28;
                    float edgeMargin = 0.024;
                    float rowCenterOffset = max(0.18, 0.5 - edgeMargin - bezelPad - rowH * 0.5);
                    float bezelHalfW = meterHalfW + bezelPad;
                    float bezelHalfH = rowH * 0.5 + bezelPad;
                    float segs = 18.0;
                    // Blue LEDs 50% darker
                    vec3 blueDeep = vec3(0.025, 0.215, 0.50);
                    vec3 blueBright = vec3(0.08, 0.355, 0.48);
                    vec3 redBright = vec3(1.0, 0.16, 0.29);

                    for (int ch = 0; ch < 2; ch++) {
                        // ch 0 = Left (top, +y), ch 1 = Right (bottom, -y)
                        float cy = (ch == 0 ? 1.0 : -1.0) * rowCenterOffset;
                        vec2 bp = p - vec2(0.0, cy);
                        float bezel = sdBox(bp, vec2(bezelHalfW, bezelHalfH), min(0.018, bezelPad * 1.4));
                        float bezelSh = sdBox(bp - uShadowOffset * 1.4, vec2(bezelHalfW, bezelHalfH), min(0.018, bezelPad * 1.4));
                        if (uStereo3d > 0.5 && bezelSh < 0.02 && bezel >= 0.0) {
                            alpha = max(alpha, (1.0 - smoothstep(0.0, 0.02, bezelSh)) * 0.52);
                        }
                        if (bezel < 0.0) {
                            col = vec3(0.043, 0.055, 0.09);
                            alpha = 0.92;
                            if (bezel > -0.004) {
                                col = vec3(0.14, 0.22, 0.36);
                            }
                            if (abs(bp.x) < meterHalfW && abs(bp.y) < rowH * 0.5) {
                                float normX = (bp.x + meterHalfW) / max(0.001, meterW);
                                float sid = floor(normX * segs);
                                float lx = abs(fract(normX * segs) - 0.5);
                                if (lx < 0.36) {
                                    float lvl = ch == 0 ? uLeftLevel : uRightLevel;
                                    float pk = ch == 0 ? uLeftPeak : uRightPeak;
                                    float exactLit = clamp(lvl, 0.0, 1.0) * segs;
                                    float fullLit = floor(exactLit);
                                    float leadFrac = smoothstep(0.0, 1.0, clamp(exactLit - fullLit, 0.0, 1.0));
                                    float pkSeg = floor(clamp(pk, 0.0, 1.0) * (segs - 1.0));
                                    bool isPeakHold = pk > 0.02 && sid == pkSeg;
                                    float pkFade = smoothstep(0.02, 0.08, pk);
                                    float litWeight = 0.0;
                                    if (sid < fullLit) {
                                        litWeight = 1.0;
                                    } else if (sid < fullLit + 0.5 && leadFrac > 0.01) {
                                        litWeight = leadFrac;
                                    }
                                    if (isPeakHold) {
                                        litWeight = max(litWeight, pkFade);
                                    }
                                    bool isRed = sid >= 16.0;
                                    vec3 ac = isRed ? redBright : mix(blueDeep, blueBright, sid / 16.0);
                                    vec3 dimCol = (isRed ? vec3(0.28, 0.05, 0.09) : vec3(0.025, 0.07, 0.135)) * 0.55;
                                    vec2 cellUv = vec2((fract(normX * segs) - 0.5) / 0.36, bp.y / max(0.001, rowH * 0.5));
                                    float mesh = 0.85 + 0.15 * cos(cellUv.x * PI * 2.0) * cos(cellUv.y * PI * 3.0);
                                    float lensCore = exp(-dot(cellUv, cellUv) * 1.9);
                                    float rimDark = 1.0 - smoothstep(0.74, 1.0, max(abs(cellUv.x), abs(cellUv.y))) * 0.35;
                                    float coreBlend = isRed ? 0.54 : 0.34;
                                    vec3 litRgb = mix(ac, vec3(1.0), lensCore * coreBlend) * mesh * rimDark;
                                    col = mix(dimCol * mesh * rimDark, litRgb, litWeight);
                                    if (litWeight > 0.04) {
                                        col += ac * (0.20 + uGlow * 0.28) * max(uStereo3d, 0.45) * litWeight;
                                    }
                                    alpha = 0.98;
                                }
                            }
                        }
                    }
                } else if (uStyleIndex == 18) {
                    // 18: Twin Vertical Tapered Neon Dotted Bars flanking centered album artwork
                    vec2 shift = (uv - 0.5) + uStereoTilt * 0.025 * uStereo3d;
                    vec2 p = shift * vec2(aspect, 1.0);
                    float minDim = min(aspect, 1.0);
                    bool isPortrait = aspect < 1.0;
                    float artSlotHalfW = min(0.36, aspect * 0.28);
                    float colOffset = isPortrait
                        ? (aspect * 0.42)
                        : min(artSlotHalfW + clamp(minDim * 0.085, 0.032, 0.10), aspect * 0.44);
                    float maxDotR = isPortrait
                        ? clamp(minDim * 0.021, 0.008, 0.020)
                        : clamp(minDim * 0.024, 0.009, 0.026);
                    float colH = 0.72;
                    float botY = -0.355;

                    for (int ch = 0; ch < 2; ch++) {
                        float cx = (ch == 0 ? -1.0 : 1.0) * colOffset;
                        float lvl = clamp(ch == 0 ? uLeftLevel : uRightLevel, 0.0, 1.0);
                        float pk = clamp(ch == 0 ? uLeftPeak : uRightPeak, 0.0, 1.0);
                        float exactLit = lvl * 20.0;
                        float fullLit = floor(exactLit);
                        float fracLit = smoothstep(0.0, 1.0, clamp(exactLit - fullLit, 0.0, 1.0));
                        float pkIdx = floor(pk * 19.0);
                        // 50% darker physical LED colors
                        vec3 ac = ch == 0 ? vec3(0.055, 0.465, 0.33) : vec3(0.50, 0.34, 0.085);
                        vec3 offC = ch == 0 ? vec3(0.028, 0.145, 0.11) : vec3(0.175, 0.11, 0.025);
                        vec3 rimCol = ch == 0 ? vec3(0.04, 0.11, 0.085) : vec3(0.13, 0.09, 0.035);

                        for (int i = 0; i < 20; i++) {
                            float fi = float(i);
                            float t = fi / 19.0;
                            float cy = botY + t * colH;
                            float dotR = maxDotR * (0.34 + 0.66 * t);
                            float fillB = fi < fullLit ? 1.0 : (abs(fi - fullLit) < 0.2 ? fracLit : 0.0);
                            float pkB = (pk > 0.015 && abs(fi - pkIdx) < 0.2) ? smoothstep(0.015, 0.07, pk) : 0.0;
                            float b = max(fillB, pkB);
                            vec2 dp = p - vec2(cx, cy);
                            float d = length(dp);
                            // 3D socket shadow + bezel rim
                            float bezelMask = 1.0 - smoothstep(dotR * 1.02, dotR * 1.18, d);
                            vec2 shDp = dp - vec2(dotR * 0.08, -dotR * 0.12);
                            float shMask = (1.0 - smoothstep(dotR * 1.05, dotR * 1.24, length(shDp))) * 0.55;
                            // Offset upper-left specular dome for 3D LED bulb shape
                            vec2 specDp = dp - vec2(-dotR * 0.30, dotR * 0.32);
                            float specD = length(specDp) / max(1e-5, dotR);
                            float bodyMask = 1.0 - smoothstep(dotR * 0.86, dotR * 1.02, d);
                            float domeShade = clamp(1.0 - specD * 0.65, 0.32, 1.0);
                            float specDot = exp(-specD * specD * 7.5);
                            if (b > 0.04) {
                                // Tiny tight glow halo immediately around each lit LED
                                float halo = exp(-d * d / max(1e-6, dotR * dotR * (0.68 + uGlow * 0.30))) * (0.36 * b);
                                vec3 bulbCol = mix(offC, ac, b) * domeShade + vec3(0.58) * specDot * b;
                                vec3 px = mix(rimCol, bulbCol, bodyMask);
                                col = mix(col, px, max(bezelMask, bodyMask));
                                col += ac * halo;
                                alpha = max(alpha, clamp(max(shMask, max(bezelMask, bodyMask)) + halo, 0.0, 1.0));
                            } else {
                                vec3 unlitBulb = offC * (0.45 + 0.55 * domeShade) + vec3(0.10) * specDot;
                                vec3 px = mix(rimCol * 0.90, unlitBulb, bodyMask);
                                float offMask = max(shMask, max(bezelMask * 0.85, bodyMask * 0.82));
                                col = mix(col, px, clamp(offMask, 0.0, 1.0));
                                alpha = max(alpha, offMask);
                            }
                        }
                    }
                } else if (uStyleIndex == 19) {
                    // 19: Vintage Tape Deck Fluorescent VFD Twin Horizontal Bar at bottom below artwork (darker natural LEDs)
                    vec2 shift = (uv - 0.5) + uStereoTilt * 0.025 * uStereo3d;
                    vec2 p = shift * vec2(aspect, 1.0);
                    bool isPortrait = aspect < 1.0;
                    float meterW = max(0.28, min(aspect * 0.86, 2.5));
                    float meterHalfW = meterW * 0.5;
                    float cellH = isPortrait ? (aspect * 0.068) : 0.048;
                    float rowGap = cellH * 0.68;
                    float footerBand = cellH * 1.40;
                    float bottomMargin = isPortrait ? 0.055 : 0.045;
                    float bottomBarBottom = 1.0 - bottomMargin - footerBand;
                    float bottomBarTop = bottomBarBottom - cellH;
                    float topBarTop = bottomBarTop - rowGap - cellH;
                    float cyTop = 0.5 - (topBarTop + cellH * 0.5);
                    float cyBot = 0.5 - (bottomBarTop + cellH * 0.5);
                    float segs = 24.0;
                    vec3 cyanLit = vec3(0.16, 0.59, 0.67);
                    vec3 cyanOff = vec3(0.012, 0.047, 0.063);
                    vec3 redLit = vec3(0.71, 0.11, 0.07);
                    vec3 redOff = vec3(0.09, 0.012, 0.012);

                    for (int ch = 0; ch < 2; ch++) {
                        // ch 0 = Left (top row), ch 1 = Right (bottom row)
                        float cy = (ch == 0) ? cyTop : cyBot;
                        vec2 bp = p - vec2(0.0, cy);
                        if (abs(bp.x) < meterHalfW && abs(bp.y) < cellH * 0.5) {
                            float normX = (bp.x + meterHalfW) / meterW;
                            float sid = floor(normX * segs);
                            float lx = abs(fract(normX * segs) - 0.5);
                            if (lx < 0.39) {
                                float lvl = clamp(ch == 0 ? uLeftLevel : uRightLevel, 0.0, 1.0);
                                float pk = clamp(ch == 0 ? uLeftPeak : uRightPeak, 0.0, 1.0);
                                float exactLit = lvl * segs;
                                float fullLit = floor(exactLit);
                                float fracLit = smoothstep(0.0, 1.0, clamp(exactLit - fullLit, 0.0, 1.0));
                                float pkSeg = floor(pk * (segs - 1.0));
                                float fillB = sid < fullLit ? 1.0 : (abs(sid - fullLit) < 0.2 ? fracLit : 0.0);
                                float pkB = (pk > 0.015 && abs(sid - pkSeg) < 0.2) ? smoothstep(0.015, 0.07, pk) : 0.0;
                                float b = max(fillB, pkB);
                                bool isRed = sid >= 19.0;
                                vec3 ac = isRed ? redLit : cyanLit;
                                vec3 offC = isRed ? redOff : cyanOff;

                                vec2 cellUv = vec2((fract(normX * segs) - 0.5) / 0.39, bp.y / max(0.001, cellH * 0.5));
                                float mesh = 0.72 + 0.28 * cos(cellUv.x * PI * 3.0) * cos(cellUv.y * PI * 4.0);
                                float core = exp(-dot(cellUv, cellUv) * 1.65);
                                vec3 litRgb = mix(ac, vec3(0.88, 0.94, 0.96), core * 0.22) * mesh;
                                col = mix(offC * 0.45 * mesh, litRgb, b);
                                if (b > 0.04) {
                                    col += ac * (0.10 + uGlow * 0.18) * b;
                                }
                                alpha = mix(0.78, 0.92, b);
                            }
                        }
                    }
                } else if (uStyleIndex == 22) {
                    // 22: Sapphire Wisp (procedural recreation inspired by video_sapphire_wisp.mp4)
                    // 4-quadrant bilateral symmetry, feathered wing wisps, dark oval void,
                    // almond portal ring, twin S-curl snare arcs (50% darker), hollow diamond
                    // filigree + 4-point nodes, and twin-lobed bass burst core (50% darker).
                    float sBass = clamp(uStemLevels.x, 0.0, 1.5);
                    float sSnare = clamp(uStemLevels.y, 0.0, 1.5);
                    float sHat = clamp(uStemLevels.z, 0.0, 1.5);
                    float sVocal = clamp(uStemLevels.w, 0.0, 1.5);

                    float bassD = sBass * 0.5;
                    float snareD = sSnare * 0.5;
                    float intensityBoost = clamp(uIntensity, 0.35, 1.85);
                    float glowScale = 0.85 + uGlow * 0.45;
                    float t = uPhase * 0.72;

                    // Mirror into upper-right quadrant; normalize so portal fits both phone & TV
                    float normScale = max(0.34, min(aspect * 0.68, 0.58));
                    vec2 p = abs(centered) / normScale;
                    vec2 pWide = vec2(p.x * (0.76 + 0.14 / max(0.5, aspect)), p.y);
                    float r = length(pWide);
                    float theta = atan(p.y, max(0.0001, p.x));

                    // Smooth wave-warped wing smoke ribs fanning diagonally into all 4 corners
                    float swirlAngle = theta + r * (1.25 - 0.18 * sin(t * 0.65)) - t * 0.22;
                    vec2 ribUv = vec2(r * 3.1 - t * 0.36, swirlAngle * 2.25);
                    float rw1 = fbm3(ribUv);
                    float rw2 = fbm3(ribUv * 1.85 + vec2(rw1 * 1.65 - t * 0.14, -rw1 * 1.35 + t * 0.10));
                    float ribRidge = clamp(1.0 - abs(rw2 - 0.5) * 4.2, 0.0, 1.0);
                    float silkRibs = ribRidge * ribRidge * (0.65 + 0.35 * rw1);

                    // Secondary finer feathery wisp strands for delicate icy dust/silk texture
                    float fineNoise = vnoise2(p * vec2(12.5, 14.0) + vec2(-t * 0.85, t * 0.52 + rw1 * 2.4));
                    float fineMist = smoothstep(0.34, 0.94, fineNoise);
                    float diagBias = smoothstep(0.06, 0.88, sin(theta * 2.0)) * 0.65 + 0.35;

                    // Calm negative-space vertical oval void inside the center (carves filaments cleanly)
                    float voidOvalDist = length(vec2(p.x * 2.25, p.y * 1.38));
                    float voidRadius = 0.28 + 0.05 * sin(t * 0.55) + sVocal * 0.04;
                    float voidCalm = clamp(1.0 - (bassD + snareD) * 0.65, 0.28, 1.0);
                    float voidCarve = mix(1.0, smoothstep(voidRadius * 0.68, voidRadius * 1.32, voidOvalDist), voidCalm);

                    // Outer feathery wing envelope + deep-black perimeter vignette
                    float wingMask = smoothstep(0.18, 0.54, r) * (1.0 - smoothstep(0.68, 1.24, r));
                    float vignette = 1.0 - smoothstep(0.84, 1.36, length(pWide * vec2(0.82, 0.96)));
                    float wingWisps = wingMask * (silkRibs * 0.92 + rw1 * 0.26 * fineMist) * diagBias *
                        (0.48 + sHat * 0.95 * intensityBoost + sVocal * 0.22 + snareD * 0.35) * voidCarve;

                    // Horizontal almond / eye portal ring + crisp concentric filigree halo
                    float almondBase = p.y * (1.62 + 0.14 * sVocal) + p.x * p.x * 1.48;
                    float almondR = 0.42 + sVocal * 0.045 + snareD * 0.055;
                    float almondEdge = abs(almondBase - almondR);
                    float almondRing = exp(-almondEdge * almondEdge * 360.0) * smoothstep(0.58, 0.18, p.x) *
                        (0.46 + sVocal * 0.52 + sHat * 0.32);

                    float outerEllipse = length(vec2(p.x * 1.04, p.y * 1.28));
                    float outerFiligree = exp(-((outerEllipse - (0.48 + sVocal * 0.04)) * 22.0) * ((outerEllipse - (0.48 + sVocal * 0.04)) * 22.0)) *
                        (0.24 + sHat * 0.58 + silkRibs * 0.28);

                    // Iconic twin electric )( / S-curl snare arcs flanking left & right (Snare 50% darker)
                    float arcSpanY = 0.36 + sVocal * 0.08 + snareD * 0.06;
                    float yNorm = clamp(p.y / max(0.18, arcSpanY), 0.0, 1.35);
                    float arcBaseX = 0.19 + snareD * 0.09 * intensityBoost;
                    // Curves smoothly outward around equator then hooks inward into curled tips at top/bottom
                    float arcX = arcBaseX +
                        0.095 * cos(yNorm * 1.95) -
                        0.048 * exp(-((yNorm - 0.98) * 5.2) * ((yNorm - 0.98) * 5.2));
                    float arcDist = abs(p.x - arcX);
                    float arcWindow = smoothstep(1.22, 0.72, yNorm);
                    float snareArcCore = exp(-arcDist * arcDist * 980.0) * arcWindow;
                    float snareArcAura = exp(-arcDist * arcDist * 135.0) * arcWindow * (0.45 + 0.55 * fineMist);
                    // Bright curled ice-blue tips locked precisely to top & bottom curl points
                    float tipX = arcBaseX + 0.095 * cos(0.92 * 1.95) - 0.044;
                    float tipDist = length(vec2(p.x - tipX, p.y - (arcSpanY * 0.92)));
                    float snareTips = exp(-tipDist * tipDist * 150.0) * (0.35 + snareD * 1.15);
                    float snareEnergy = (0.36 + snareD * 1.35 * intensityBoost);
                    // Keep total snare contribution 50% darker
                    float snareLayer = (snareArcCore * 0.72 + snareArcAura * 0.52 + snareTips * 0.88) * snareEnergy * 0.5;

                    // Hollow faceted diamond filigree shells + 4-point symmetric energy nodes
                    float diamondMetric = p.x * 1.14 + p.y * 1.42;
                    float innerDiaR = 0.21 + sVocal * 0.045 + bassD * 0.06;
                    float outerDiaR = 0.34 + sVocal * 0.06 + sHat * 0.035;
                    float dInnerDiff = (diamondMetric - innerDiaR) * 26.0;
                    float dOuterDiff = (diamondMetric - outerDiaR) * 24.0;
                    float hollowDiamond = exp(-dInnerDiff * dInnerDiff) * (0.42 + sVocal * 0.62 + sHat * 0.28);
                    float nestedDiamond = exp(-dOuterDiff * dOuterDiff) * (0.20 + sHat * 0.45 + sVocal * 0.30);

                    // 4-point axis filigree diamond nodes (left/right & top/bottom in mirrored quadrant)
                    float nodeXDist = length(vec2(p.x - (outerDiaR * 0.88), p.y));
                    float nodeYDist = length(vec2(p.x, p.y - (outerDiaR * 0.70)));
                    float axisNodes = (exp(-nodeXDist * nodeXDist * 320.0) + exp(-nodeYDist * nodeYDist * 320.0)) *
                        (0.26 + sHat * 0.68 + sVocal * 0.40);
                    float axisFilament = (exp(-p.y * p.y * 780.0) * smoothstep(outerDiaR * 1.05, 0.06, p.x) +
                        exp(-p.x * p.x * 780.0) * smoothstep(outerDiaR * 0.86, 0.06, p.y)) *
                        (0.16 + sHat * 0.42 + sVocal * 0.22);

                    // Central pointed horizontal lens spark + twin-lobed bass burst (Bass 50% darker)
                    float lensShape = p.x * 0.72 + p.y * (2.65 - bassD * 0.75);
                    float lensSpike = exp(-lensShape * lensShape * 240.0) * smoothstep(0.36 + bassD * 0.16, 0.0, p.x);
                    float twinOffset = 0.048 + bassD * 0.075 * intensityBoost;
                    float twinLobeDist = length(vec2(p.x - twinOffset, p.y * 1.28));
                    float twinLobeSize = 0.075 + bassD * 0.135 * intensityBoost;
                    float twinBurst = exp(-(twinLobeDist * twinLobeDist) / max(0.0025, twinLobeSize * twinLobeSize * 2.1));
                    float shockDiff = (diamondMetric - (0.28 + bassD * 0.24 * intensityBoost)) * 18.0;
                    float diamondShock = exp(-shockDiff * shockDiff) * bassD * 0.95;

                    // Keep bass contribution 50% darker while preserving crisp vocal/spark glow
                    float bassCoreDarkened = (twinBurst * (0.40 + bassD * 1.15) + diamondShock) * 0.5;
                    float centerSpark = (lensSpike * (0.38 + sVocal * 0.48 + bassD * 0.26) +
                        exp(-length(p * vec2(1.4, 1.9)) * length(p * vec2(1.4, 1.9)) * 95.0) * (0.28 + sVocal * 0.40));

                    // Layer-accurate sapphire color mapping (respects Video Original / Album Art / Manual)
                    float coronaGlow = wingWisps * 0.95 + outerFiligree * 0.65 + almondRing * 0.58;
                    float brightFilaments = hollowDiamond * 0.78 + nestedDiamond * 0.48 + axisNodes * 0.72 +
                        axisFilament * 0.45 + snareLayer * 0.92 + centerSpark * 0.65;
                    float icyHighlights = clamp(
                        centerSpark * 0.72 +
                        bassCoreDarkened * 0.78 +
                        snareTips * (0.32 + snareD * 0.42) * 0.5 +
                        snareArcCore * (0.28 + snareD * 0.45) * 0.5 +
                        hollowDiamond * (0.24 + sVocal * 0.35) +
                        axisNodes * (0.32 + sHat * 0.38),
                        0.0,
                        1.45
                    );

                    vec3 wingColor = mix(uSecondary, uPrimary, smoothstep(0.08, 0.75, silkRibs));
                    vec3 sparkColor = mix(uTertiary, uHighlight, clamp(0.35 + icyHighlights * 0.48, 0.0, 1.0));

                    col = (
                        wingColor * (wingWisps * 1.05 + outerFiligree * 0.52) +
                        uPrimary * (almondRing * 0.95 + hollowDiamond * 0.85 + nestedDiamond * 0.55 + snareLayer * 0.95 + bassCoreDarkened * 0.72) +
                        uTertiary * (axisNodes * 0.68 + axisFilament * 0.45 + snareLayer * 0.62 + bassCoreDarkened * 0.58 + wingWisps * fineMist * 0.28) +
                        sparkColor * (icyHighlights * 0.82)
                    ) * glowScale * vignette;

                    float totalAlpha = (coronaGlow + brightFilaments + bassCoreDarkened * 0.95) * vignette * glowScale;
                    alpha = clamp(totalAlpha, 0.0, 1.0);
                } else if (uStyleIndex == 23) {
                    // 23: Blue Shift Gradients / Displacement VIII — static pills, color/light reactivity only,
                    // 50% darker, split left & right around album art in landscape without covering art
                    float kickP = clamp(uKickReact.x, 0.0, 1.5);
                    float kickShift = clamp(uKickReact.y, 0.0, 1.0);
                    float vocalBlue = smoothstep(0.36, 0.76, uStemLevels.w * 0.75 + uMid * 0.45);
                    float blueMix = clamp(kickShift * 0.85 + vocalBlue * 0.35, 0.0, 1.0);
                    float inten = clamp(uIntensity, 0.4, 1.9);

                    bool isLandscape = aspect > 1.02;
                    bool insideArt = isLandscape && uv.x >= uArtRect.x && uv.x <= uArtRect.z;
                    if (insideArt) {
                        col = vec3(0.0);
                        alpha = 0.0;
                    } else {
                        vec2 p;
                        float sideFade = 1.0;
                        if (isLandscape) {
                            bool isLeft = uv.x < uArtRect.x;
                            float zoneW = isLeft ? max(0.02, uArtRect.x) : max(0.02, 1.0 - uArtRect.z);
                            float localU = isLeft ? (uv.x / zoneW) : ((uv.x - uArtRect.z) / zoneW);
                            p = vec2((localU - 0.5) * 2.1, (uv.y - 0.5) / 0.44);
                            sideFade = smoothstep(0.0, 0.08, localU) * smoothstep(1.0, 0.92, localU);
                        } else {
                            vec2 scaleP = vec2(max(0.35, min(aspect * 0.85, 0.56)), 0.84);
                            p = centered / scaleP;
                        }
                        float env = smoothstep(1.38, 0.15, length(p * vec2(1.02, 0.95))) * sideFade;

                        vec3 vioCore = vec3(0.42, 0.14, 0.98);
                        vec3 magRim = vec3(1.0, 0.28, 0.72);
                        vec3 bluCore = vec3(0.08, 0.38, 1.0);
                        vec3 cynRim = vec3(0.28, 0.88, 1.0);
                        vec3 coreCol = mix(vioCore, bluCore, blueMix);
                        vec3 rimCol = mix(magRim, cynRim, blueMix);

                        // Static vertical overlapping glass pills (zero drift/displacement/scaling)
                        vec3 acc = vec3(0.0);
                        float layerMask = 0.0;
                        for (int L = 0; L < 3; L++) {
                            float fl = float(L);
                            vec2 lp = p * vec2(3.8 + fl * 1.15, 1.75 + fl * 0.55);
                            vec2 cell = floor(lp);
                            vec2 local = fract(lp) - 0.5;
                            float h = hash21(cell + vec2(fl * 19.3, 7.1));
                            float h2 = hash21(cell * 1.37 + vec2(3.9, fl * 11.7));

                            float cellDist = length(vec2((cell.x + 0.5) / (3.8 + fl * 1.15), (cell.y + 0.5) / (1.75 + fl * 0.55)));
                            float inOval = smoothstep(1.18, 0.42, cellDist + (h - 0.5) * 0.22);

                            float band = sampleSpec(clamp(h, 0.02, 0.98));
                            float capsuleW = 0.34 + 0.16 * h2;
                            float capsuleH = 0.48 + 0.36 * h;
                            float sd = sdBox(local - vec2(0.0, (h2 - 0.5) * 0.28), vec2(capsuleW, capsuleH), capsuleW * 0.92);

                            float inside = smoothstep(0.04, -0.04, sd) * inOval;
                            float rim = exp(-abs(sd) * (46.0 - uGlow * 14.0)) * inOval;
                            float vertGrad = smoothstep(-capsuleH, capsuleH, local.y);
                            float flare = clamp(band * 1.15 * inten + kickP * smoothstep(0.68, 0.98, h) * 0.95 + uBeat * 0.25, 0.0, 1.3);

                            vec3 pillFill = mix(coreCol, rimCol, h * 0.65 + vertGrad * 0.35) * (0.12 + band * 0.36 * inten + flare * 0.34);
                            vec3 pillRim = mix(rimCol, vec3(0.95, 0.97, 1.0), clamp(flare * 0.60 + kickP * 0.35, 0.0, 1.0));
                            float rimStrength = (0.34 + band * 0.58 * inten + flare * 0.85) * (0.68 + fl * 0.16);

                            acc += pillFill * inside * (0.35 + vertGrad * 0.65) + pillRim * rim * rimStrength;
                            layerMask = max(layerMask, inside * 0.45 + rim * 0.9);
                        }

                        float coreAura = exp(-dot(p * vec2(1.4, 0.9), p * vec2(1.4, 0.9)) * 2.6) * (0.14 + kickP * 0.22);
                        // 50% darker output
                        col = (acc + mix(coreCol, rimCol, 0.5) * coreAura) * env * (0.88 + uGlow * 0.36) * 0.5;
                        alpha = clamp((layerMask + coreAura) * env * 0.95, 0.0, 1.0);
                    }
                } else if (uStyleIndex == 24) {
                    // 24: Electric Planet — portrait uses bottom 50% only (top 50% reserved for album art);
                    // loops palette every 10 seconds: original blue -> orange -> red -> green -> original
                    bool isPortrait = aspect < 1.0;
                    if (isPortrait && uv.y > 0.5) {
                        col = vec3(0.0);
                        alpha = 0.0;
                    } else {
                        float kickP = clamp(uKickReact.x, 0.0, 1.5);
                        float kickStep = uKickReact.z;
                        float warp = uKickReact.w;
                        float inten = clamp(uIntensity, 0.4, 1.9);

                        // 10s per color stop (40s full cycle)
                        float cyc = mod(uWallTimeSec, 40.0) / 10.0;
                        float cIdx = floor(cyc);
                        float cBlend = smoothstep(0.65, 1.0, fract(cyc));
                        vec3 cBlue = vec3(0.10, 0.48, 1.0);
                        vec3 cOrange = vec3(1.0, 0.48, 0.08);
                        vec3 cRed = vec3(1.0, 0.12, 0.18);
                        vec3 cGreen = vec3(0.10, 0.90, 0.42);
                        vec3 baseCol;
                        if (cIdx < 0.5) baseCol = mix(cBlue, cOrange, cBlend);
                        else if (cIdx < 1.5) baseCol = mix(cOrange, cRed, cBlend);
                        else if (cIdx < 2.5) baseCol = mix(cRed, cGreen, cBlend);
                        else baseCol = mix(cGreen, cBlue, cBlend);
                        vec3 hiCol = mix(baseCol, vec3(1.0), 0.50);
                        vec3 deepCol = baseCol * 0.24;

                        // Subtle twinkling starfield inside active region
                        vec2 starCell = floor(uv * vec2(62.0 * aspect, 62.0));
                        float starH = hash21(starCell);
                        vec2 starLocal = fract(uv * vec2(62.0 * aspect, 62.0)) - 0.5;
                        float star = smoothstep(0.08, 0.01, length(starLocal)) * smoothstep(0.96, 1.0, starH) *
                            (0.45 + 0.55 * sin(uPhase * 2.1 + starH * 40.0));
                        col = hiCol * star * 0.72;

                        vec2 localCentered;
                        vec2 pCenter;
                        float pRad;
                        if (isPortrait) {
                            vec2 pUv = vec2(uv.x, uv.y * 2.0);
                            localCentered = vec2((pUv.x - 0.5) * aspect, pUv.y - 0.5);
                            pCenter = vec2(0.0, -0.78);
                            pRad = max(0.72, aspect * 0.95) + kickP * 0.03 * inten;
                        } else {
                            localCentered = centered;
                            pCenter = vec2(aspect * 0.66, 0.0);
                            pRad = 0.94 + kickP * 0.032 * inten;
                        }

                        vec2 dp = localCentered - pCenter;
                        float dist = length(dp);
                        float normR = dist / pRad;

                        float rimDist = normR - 1.0;
                        float outerAtmo = exp(-max(0.0, rimDist) * (11.5 - kickP * 3.0)) * smoothstep(0.32, 0.0, rimDist);
                        float horizonLine = exp(-abs(rimDist) * 85.0);
                        vec3 atmoCol = baseCol * outerAtmo * (0.72 + kickP * 0.55) +
                            hiCol * horizonLine * (0.95 + kickP * 0.65);

                        if (normR < 1.0) {
                            float z = sqrt(max(0.0, 1.0 - normR * normR));
                            vec3 n = vec3(dp / pRad, z);
                            float rot = uPhase * 0.085 + kickStep * 0.025;
                            vec2 sphUv = vec2(atan(n.x, n.z) + rot, asin(clamp(n.y, -1.0, 1.0)));

                            float terrain = fbm3(sphUv * 5.2 + vec2(0.4, -0.2));
                            float crack1 = abs(fbm3(sphUv * 7.8 + vec2(terrain * 1.4, uPhase * 0.06)) - 0.5);
                            float crack2 = abs(fbm3(sphUv * 15.5 + vec2(-terrain * 1.6, kickStep * 0.7)) - 0.5);
                            float vein = smoothstep(0.062, 0.008, crack1) + 0.55 * smoothstep(0.048, 0.006, crack2);

                            float waveR = fract(warp * 0.28);
                            float waveBand = exp(-((normR - waveR) * 14.0) * ((normR - waveR) * 14.0)) * (0.35 + kickP * 1.25);

                            float energy = vein * (0.55 + uBass * 0.75 * inten + kickP * 1.15 + waveBand * 1.1);
                            float rimShade = pow(clamp(1.0 - z, 0.0, 1.0), 2.8);
                            vec3 obsidian = vec3(0.015, 0.02, 0.04) + deepCol * terrain * (0.5 + rimShade * 0.9);
                            vec3 lightning = baseCol * energy * 0.95 +
                                hiCol * smoothstep(0.55, 1.65, energy) * (0.75 + kickP * 0.45);
                            vec3 innerRim = hiCol * pow(rimShade, 1.6) * (0.68 + kickP * 0.45);
                            col = obsidian + lightning + innerRim + mix(hiCol, vec3(1.0), 0.6) * horizonLine * 0.85;
                        } else {
                            col += atmoCol;
                        }
                        if (isPortrait) {
                            float topFade = smoothstep(0.5, 0.44, uv.y);
                            col *= topFade;
                        }
                        alpha = 1.0;
                    }
                } else if (uStyleIndex == 25) {
                    // 25: 4 Neon Frequency Lines (formerly Cyber Santa) — ONLY 4 lines reacting independently to:
                    // line 0 = Kick, line 1 = Snare, line 2 = Hi-Hat, line 3 = Vocal
                    float inten = clamp(uIntensity, 0.4, 1.9);
                    float env = sin(uv.x * PI);
                    vec3 acc = vec3(0.0);
                    float maxA = 0.0;
                    for (int i = 0; i < 4; i++) {
                        float fi = float(i);
                        float lvl = (i == 0) ? max(uDrums.x, uKickReact.x * 0.7)
                            : ((i == 1) ? uDrums.y : ((i == 2) ? uDrums.z : uStemLevels.w));
                        lvl = clamp(lvl * inten, 0.0, 1.35);
                        float yBase = 0.20 + fi * 0.20;
                        float freq = (i == 0) ? 2.4 : ((i == 1) ? 4.8 : ((i == 2) ? 9.5 : 3.6));
                        float spd = (i == 0) ? 1.6 : ((i == 1) ? 2.5 : ((i == 2) ? 4.4 : 2.1));
                        float wv = sin(uv.x * freq * PI + uPhase * spd + fi * 1.3) *
                            (0.35 + 0.65 * sin(uv.x * freq * 0.5 * PI - uPhase * 1.2));
                        float lineY = yBase + wv * 0.085 * lvl * env;
                        float d = abs(uv.y - lineY);
                        float core = exp(-d * (220.0 - lvl * 55.0));
                        float halo = exp(-d * (38.0 - lvl * 10.0)) * (0.30 + lvl * 0.55 + uGlow * 0.25);
                        vec3 lc = (i == 0) ? vec3(1.0, 0.14, 0.14)
                            : ((i == 1) ? vec3(1.0, 0.58, 0.14)
                            : ((i == 2) ? vec3(0.16, 0.90, 1.0) : vec3(1.0, 0.28, 0.78)));
                        vec3 coreCol = mix(lc, vec3(1.0), clamp(0.45 + lvl * 0.4, 0.4, 0.92));
                        acc += lc * halo + coreCol * core * (0.72 + lvl * 0.55);
                        maxA = max(maxA, clamp(core + halo * 0.85, 0.0, 1.0));
                    }
                    col = acc;
                    alpha = clamp(maxA, 0.0, 1.0);
                } else if (uStyleIndex == 26) {
                    // 26: Dark Red Neon Cyberpunk Star Tunnel — endless 5-point metallic corridor + laser core
                    float kickP = clamp(uKickReact.x, 0.0, 1.5);
                    float twistDir = (mod(floor(uKickReact.z + 0.5), 2.0) < 0.5) ? 1.0 : -1.0;
                    float warp = uKickReact.w;
                    float inten = clamp(uIntensity, 0.4, 1.9);

                    float r = max(0.015, length(centered));
                    float ang = atan(centered.y, centered.x);
                    float twist = uPhase * 0.18 + twistDir * kickP * 0.14 + r * 0.18;
                    // 5-pointed star radial profile
                    float starMod = 1.0 + 0.34 * cos((ang + twist) * 5.0);
                    float z = (0.58 * starMod) / r;
                    float scrollZ = z + warp * 2.25;

                    // Metallic crimson paneled corridor walls
                    float panelZ = smoothstep(0.04, 0.18, abs(fract(scrollZ * 0.55) - 0.5));
                    float panelA = smoothstep(0.03, 0.14, abs(fract((ang + twist) * 5.0 / TAU) - 0.5));
                    float metalNoise = vnoise2(vec2((ang + twist) * 6.0, scrollZ * 1.6));
                    float depthShade = clamp(1.0 - exp(-r * 2.6), 0.0, 1.0);

                    vec3 wallCol = vec3(0.24, 0.015, 0.035) * (0.45 + 0.55 * metalNoise) * panelZ * panelA * depthShade;

                    // Scrolling red neon rectangular wall light strips
                    float stripCellZ = fract(scrollZ * 0.36);
                    float stripCellA = fract((ang + twist) * 5.0 / TAU);
                    float stripId = hash21(vec2(floor(scrollZ * 0.36), floor((ang + twist) * 5.0 / TAU)));
                    float isStrip = step(0.62, stripId) *
                        smoothstep(0.14, 0.08, abs(stripCellZ - 0.5)) *
                        smoothstep(0.08, 0.02, abs(stripCellA - 0.5));

                    // Whipping curved neon laser cable arcs
                    float arcWave = abs(fract((ang + twist) * 2.5 / TAU + scrollZ * 0.14) - 0.5);
                    float neonArc = exp(-arcWave * arcWave * (900.0 - kickP * 320.0)) * smoothstep(0.08, 0.45, r);

                    // Blazing white-pink star vanishing core
                    float starCoreR = r / (0.10 + 0.035 * cos((ang + twist) * 5.0) + kickP * 0.055 * inten);
                    float coreGlow = exp(-starCoreR * starCoreR * 1.85);
                    float coreHot = exp(-starCoreR * starCoreR * 11.0);

                    vec3 neonRed = vec3(1.0, 0.09, 0.24);
                    vec3 hotPink = vec3(1.0, 0.78, 0.88);
                    col = wallCol +
                        neonRed * (isStrip * (1.2 + kickP * 0.9) + neonArc * (0.72 + kickP * 0.85)) +
                        neonRed * coreGlow * (0.95 + kickP * 0.45) +
                        hotPink * coreHot * 1.1 +
                        vec3(1.0) * pow(coreHot, 1.8);
                    alpha = 1.0;
                } else if (uStyleIndex == 27) {
                    // 27: Feel the Thunderstorm (Crimson Storm) — minimum default brightness
                    // with 5-color loop: original crimson/rose -> blue -> red -> gold -> orange -> original
                    float kickP = clamp(uKickReact.x, 0.0, 1.4);
                    float kickStep = uKickReact.z;
                    float inten = clamp(uIntensity, 0.35, 1.5);

                    float cyc = mod(uWallTimeSec, 40.0) / 8.0;
                    float idx = floor(cyc);
                    float blend = smoothstep(0.45, 1.0, fract(cyc));

                    vec3 d0 = vec3(0.10, 0.016, 0.055);
                    vec3 m0 = vec3(0.36, 0.065, 0.16);
                    vec3 r0 = vec3(0.66, 0.21, 0.30);
                    vec3 d1 = vec3(0.016, 0.04, 0.12);
                    vec3 m1 = vec3(0.05, 0.18, 0.48);
                    vec3 r1 = vec3(0.18, 0.54, 1.0);
                    vec3 d2 = vec3(0.11, 0.008, 0.008);
                    vec3 m2 = vec3(0.44, 0.03, 0.03);
                    vec3 r2 = vec3(1.0, 0.14, 0.14);
                    vec3 d3 = vec3(0.11, 0.08, 0.016);
                    vec3 m3 = vec3(0.43, 0.31, 0.04);
                    vec3 r3 = vec3(1.0, 0.79, 0.21);
                    vec3 d4 = vec3(0.11, 0.04, 0.008);
                    vec3 m4 = vec3(0.47, 0.19, 0.03);
                    vec3 r4 = vec3(1.0, 0.48, 0.12);

                    vec3 deepPlum, crimsonMid, roseRim;
                    if (idx < 0.5) {
                        deepPlum = mix(d0, d1, blend);
                        crimsonMid = mix(m0, m1, blend);
                        roseRim = mix(r0, r1, blend);
                    } else if (idx < 1.5) {
                        deepPlum = mix(d1, d2, blend);
                        crimsonMid = mix(m1, m2, blend);
                        roseRim = mix(r1, r2, blend);
                    } else if (idx < 2.5) {
                        deepPlum = mix(d2, d3, blend);
                        crimsonMid = mix(m2, m3, blend);
                        roseRim = mix(r2, r3, blend);
                    } else if (idx < 3.5) {
                        deepPlum = mix(d3, d4, blend);
                        crimsonMid = mix(m3, m4, blend);
                        roseRim = mix(r3, r4, blend);
                    } else {
                        deepPlum = mix(d4, d0, blend);
                        crimsonMid = mix(m4, m0, blend);
                        roseRim = mix(r4, r0, blend);
                    }

                    float drift = uPhase * 0.08;
                    float boltX = (hash21(vec2(kickStep, 17.3)) - 0.5) * aspect * 0.55;

                    vec2 q = vec2(centered.x * 2.35, centered.y * 2.35 - drift * 0.6);
                    float n1 = fbm3(q);
                    float n2 = fbm3(q * 2.1 + vec2(n1 * 1.7 + drift * 0.4, -n1 * 1.2));
                    float cloudDensity = clamp(n2 * 1.25 - 0.15, 0.0, 1.0);

                    float jitter = (fbm3(vec2(centered.y * 9.5 + kickStep * 3.1, kickStep * 1.7)) - 0.5) * 0.34;
                    float dBolt = abs(centered.x - boltX - jitter);
                    float branchJitter = (fbm3(vec2(centered.y * 14.0 - kickStep * 2.3, kickStep * 5.9)) - 0.5) * 0.58;
                    float dBranch = abs(centered.x - boltX - branchJitter * smoothstep(-0.1, 0.5, abs(centered.y)));

                    float boltFlash = (0.12 + kickP * 0.42 * inten);
                    float boltCore = (exp(-dBolt * dBolt * 2200.0) + 0.55 * exp(-dBranch * dBranch * 1500.0)) * boltFlash;
                    float boltAura = (exp(-dBolt * dBolt * 24.0) + 0.45 * exp(-dBranch * dBranch * 16.0)) * boltFlash;

                    vec3 cloudCol = mix(deepPlum, crimsonMid, smoothstep(0.18, 0.68, cloudDensity));
                    cloudCol = mix(cloudCol, roseRim, smoothstep(0.55, 0.96, cloudDensity));

                    // Minimum default brightness with restrained kick flash
                    float canyonLight = exp(-dBolt * dBolt * 4.5) * (0.14 + kickP * 0.38);
                    vec3 litCloud = cloudCol * (0.24 + canyonLight * 0.55) +
                        roseRim * boltAura * (0.26 + (1.0 - cloudDensity) * 0.35) +
                        mix(roseRim, vec3(1.0), 0.72) * boltCore * 0.78;

                    col = litCloud;
                    alpha = 1.0;
                }

                FRAG_OUT = vec4(clamp(col, 0.0, 1.0), clamp(alpha, 0.0, 1.0));
            }
        """.trimIndent()

        return body
    }

    private data class ParsedStageShader(
        val prefix: String,
        val branches: Map<Int, String>,
        val suffix: String
    )

    private fun parseStageBranches(body: String): ParsedStageShader {
        val startRegex = Regex("""(?m)^\s*if\s*\(\s*uStyleIndex\s*==\s*(\d+)\s*\)\s*\{""")
        val firstMatch = startRegex.find(body)
            ?: return ParsedStageShader(prefix = body, branches = emptyMap(), suffix = "")

        val prefix = body.substring(0, firstMatch.range.first)
        val branches = LinkedHashMap<Int, String>()
        val elseIfRegex = Regex("""\G\s*else\s+if\s*\(\s*uStyleIndex\s*==\s*(\d+)\s*\)\s*\{""")

        var styleIdx = firstMatch.groupValues[1].toInt()
        var openBracePos = firstMatch.range.last
        var pos = 0

        while (true) {
            val closeBracePos = findMatchingBrace(body, openBracePos)
            if (closeBracePos < 0) {
                return ParsedStageShader(prefix = body, branches = emptyMap(), suffix = "")
            }
            branches[styleIdx] = body.substring(openBracePos + 1, closeBracePos)
            pos = closeBracePos + 1

            val nextMatch = elseIfRegex.find(body, pos) ?: break
            styleIdx = nextMatch.groupValues[1].toInt()
            openBracePos = nextMatch.range.last
        }

        val suffix = body.substring(pos)
        return ParsedStageShader(prefix = prefix, branches = branches, suffix = suffix)
    }

    private fun findMatchingBrace(source: String, openBraceIndex: Int): Int {
        var depth = 0
        var i = openBraceIndex
        val len = source.length
        while (i < len) {
            val c = source[i]
            if (c == '/' && i + 1 < len && source[i + 1] == '/') {
                // Skip single-line GLSL comment
                i += 2
                while (i < len && source[i] != '\n') i++
                continue
            }
            if (c == '{') {
                depth++
            } else if (c == '}') {
                depth--
                if (depth == 0) return i
            }
            i++
        }
        return -1
    }
}
