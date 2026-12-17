package com.monolens.nativepro.gpu

import android.opengl.GLES20
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

object MonoShaders {

    const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aTexCoord;

uniform mat4 uCamMatrix;
out vec2 vCamUv;
out vec2 vScreenUv;

void main() {
    gl_Position = vec4(aPosition, 0.0, 1.0);
    vScreenUv = aTexCoord;
    vCamUv = (uCamMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
}
"""

    private const val FRAGMENT_COMMON_BODY = """
uniform sampler2D uLutTex;
uniform vec3 uChannelWeights;
uniform int uFilterMode;
uniform float uGrain;
uniform float uVignette;
uniform float uIrWoodBoost;
uniform float uViewAspect;
uniform float uSeed;
uniform int uPeakingEnabled;
uniform float uPeakThreshold;
uniform vec3 uPeakColor;
uniform float uPeakAlpha;
uniform int uZebrasEnabled;
uniform int uEnhancedJpeg;
uniform int uPassthrough;
uniform vec2 uTexelStep;

float computeMonoLuma(vec3 rgb) {
    if (uFilterMode == 1) {
        // Hoya R72 (720nm IR simulation): deep blue/cyan sky crush + chlorophyll Wood effect
        float base = dot(rgb, vec3(0.42, 0.48, 0.10));
        float blueExcess = max(0.0, rgb.b - max(rgb.r, rgb.g * 0.92));
        float coolExcess = max(0.0, (rgb.b + rgb.g * 0.65) * 0.5 - rgb.r);
        float skyMask = clamp(blueExcess * 2.25 + coolExcess * 0.85, 0.0, 0.93);

        float gOverB = clamp((rgb.g - rgb.b) * 5.0, 0.0, 1.0);
        float gOverR = clamp((rgb.g - rgb.r * 0.82) * 6.0, 0.0, 1.0);
        float woodSignal = clamp((rgb.g - rgb.b) * 2.2 + (rgb.g - rgb.r * 0.82) * 1.4, 0.0, 1.0);
        float woodMask = min(gOverB, gOverR) * woodSignal;

        float redLift = max(0.0, rgb.r - max(rgb.g, rgb.b)) * 0.22;
        float ir = base * (1.0 - skyMask) + redLift;
        float woodLuma = min(1.0, base * (1.0 + uIrWoodBoost * 1.50) + uIrWoodBoost * 0.70);
        return clamp(mix(ir, woodLuma, woodMask), 0.0, 1.0);
    }
    if (uFilterMode == 2) {
        // High-Key B&W: Luminous soft-knee highlight expansion with rich deep black anchors
        float base = dot(rgb, vec3(0.35, 0.52, 0.13));
        float lifted = pow(base, 0.46);
        float softKnee = (lifted < 0.88) ? (lifted * 1.08) : (0.9504 + (lifted - 0.88) * 0.4133);
        float highKeyLuma = mix(base * 0.85, softKnee, smoothstep(0.02, 0.22, base));
        return clamp(highKeyLuma, 0.0, 1.0);
    }
    if (uFilterMode == 3) {
        // Matte Noir (Charcoal Street): Lifted matte blacks, punchy midtone contrast, and subtle highlight halation/glow
        float base = dot(rgb, vec3(0.25, 0.65, 0.10));
        float lifted = 0.07 + base * 0.93;
        float sCurve = lifted * lifted * (3.0 - 2.0 * lifted);
        float softShoulder = (sCurve < 0.82) ? sCurve : (0.82 + (sCurve - 0.82) * 0.45);
        float highlightGlow = max(0.0, base - 0.78) * 0.35;
        return clamp(softShoulder + highlightGlow, 0.0, 1.0);
    }
    return clamp(dot(rgb, uChannelWeights), 0.0, 1.0);
}

float sampleLut16(float x) {
    float clamped = clamp(x, 0.0, 1.0) * 1023.0;
    int lo = int(floor(clamped));
    int hi = min(1023, lo + 1);
    float frac = clamped - float(lo);
    vec4 tLo = texelFetch(uLutTex, ivec2(lo, 0), 0);
    vec4 tHi = texelFetch(uLutTex, ivec2(hi, 0), 0);
    float vLo = tLo.r + (tLo.g / 255.0);
    float vHi = tHi.r + (tHi.g / 255.0);
    return clamp(mix(vLo, vHi, frac), 0.0, 1.0);
}

float applyVignetteAndGrain(float lum, vec2 screenUv, vec2 fragPx) {
    float outLum = lum;
    if (uVignette > 0.005) {
        vec2 d = screenUv - vec2(0.5);
        d.x *= uViewAspect;
        float maxR = length(vec2(0.5 * uViewAspect, 0.5));
        float rNorm = length(d) / max(0.0001, maxR);
        if (rNorm > 0.44) {
            float t = min(1.0, (rNorm - 0.44) / 0.56);
            float smoothFalloff = t * t * (3.0 - 2.0 * t);
            outLum *= 1.0 - uVignette * 0.88 * smoothFalloff;
        }
    }

    uint px = uint(fragPx.x);
    uint py = uint(fragPx.y);
    uint seedU = uint(uSeed);
    uint h = (px * 374761393u + py * 668265263u + seedU * 2246822519u);
    h = (h ^ (h >> 13u)) * 1274126177u;
    h = h ^ (h >> 16u);
    float u1 = float(h & 0xFFu) / 255.0;
    float u2 = float((h >> 8u) & 0xFFu) / 255.0;
    float tri = u1 + u2 - 1.0;
    
    // Dynamically scale stochastic dither based on filter mode (R72 / High-Key / Matte Noir sky crush multiplies quantization steps)
    float ditherAmp = (uFilterMode == 1 || uFilterMode == 2 || uFilterMode == 3) ? (2.35 / 255.0) : (0.90 / 255.0);
    outLum += tri * ditherAmp;

    if (uGrain > 0.005) {
        float midWeight = 0.35 + 0.65 * (4.0 * outLum * (1.0 - outLum));
        outLum += tri * uGrain * (24.0 / 255.0) * midWeight;
    }

    if (uEnhancedJpeg == 1) {
        vec2 dx = vec2(uTexelStep.x, 0.0);
        vec2 dy = vec2(0.0, uTexelStep.y);
        float sum = outLum * 4.0 +
                    (computeMonoLuma(texture(uCamTex, vCamUv - dx).rgb) +
                     computeMonoLuma(texture(uCamTex, vCamUv + dx).rgb) +
                     computeMonoLuma(texture(uCamTex, vCamUv - dy).rgb) +
                     computeMonoLuma(texture(uCamTex, vCamUv + dy).rgb)) * 2.0 +
                    (computeMonoLuma(texture(uCamTex, vCamUv - dx - dy).rgb) +
                     computeMonoLuma(texture(uCamTex, vCamUv + dx - dy).rgb) +
                     computeMonoLuma(texture(uCamTex, vCamUv - dx + dy).rgb) +
                     computeMonoLuma(texture(uCamTex, vCamUv + dx + dy).rgb));
        float blur = sum / 16.0;
        float edge = outLum - blur;
        outLum = clamp(outLum + edge * 1.50, 0.0, 1.0);
    }

    return clamp(outLum, 0.0, 1.0);
}
"""

    const val LIVE_OES_FRAGMENT_SHADER = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
precision highp int;

uniform samplerExternalOES uCamTex;
in vec2 vCamUv;
in vec2 vScreenUv;
out vec4 fragColor;
""" + FRAGMENT_COMMON_BODY + """
float sampleCamLuma(vec2 uv) {
    vec3 rgb = texture(uCamTex, clamp(uv, 0.0, 1.0)).rgb;
    return computeMonoLuma(rgb);
}

void main() {
    vec3 src = texture(uCamTex, clamp(vCamUv, 0.0, 1.0)).rgb;
    if (uPassthrough == 1) {
        fragColor = vec4(src, 1.0);
        return;
    }

    float rawLuma = computeMonoLuma(src);
    float toned = sampleLut16(rawLuma);
    float finalLuma = applyVignetteAndGrain(toned, vScreenUv, gl_FragCoord.xy);
    vec3 outRgb = vec3(finalLuma);

    if (uZebrasEnabled == 1 && toned >= 0.965) {
        int stripe = (int(gl_FragCoord.x) + int(gl_FragCoord.y)) & 15;
        if (stripe < 6) {
            outRgb = mix(outRgb, vec3(0.94, 0.27, 0.27), 0.72);
        }
    }

    if (uPeakingEnabled == 1) {
        vec2 dx = vec2(uTexelStep.x, 0.0);
        vec2 dy = vec2(0.0, uTexelStep.y);
        float tl = sampleCamLuma(vCamUv - dx - dy);
        float tc = sampleCamLuma(vCamUv - dy);
        float tr = sampleCamLuma(vCamUv + dx - dy);
        float ml = sampleCamLuma(vCamUv - dx);
        float mr = sampleCamLuma(vCamUv + dx);
        float bl = sampleCamLuma(vCamUv - dx + dy);
        float bc = sampleCamLuma(vCamUv + dy);
        float br = sampleCamLuma(vCamUv + dx + dy);
        float gx = -tl + tr - 2.0 * ml + 2.0 * mr - bl + br;
        float gy = -tl - 2.0 * tc - tr + bl + 2.0 * bc + br;
        float magSq = gx * gx + gy * gy;
        float edgeStrength = smoothstep(uPeakThreshold, uPeakThreshold * 2.15, magSq);
        if (edgeStrength > 0.005) {
            outRgb = mix(outRgb, uPeakColor, uPeakAlpha * edgeStrength);
        }
    }

    fragColor = vec4(outRgb, 1.0);
}
"""

    const val STILL_2D_FRAGMENT_SHADER = """#version 300 es
precision highp float;
precision highp int;

uniform sampler2D uCamTex;
in vec2 vCamUv;
in vec2 vScreenUv;
out vec4 fragColor;
""" + FRAGMENT_COMMON_BODY + """
void main() {
    vec3 src = texture(uCamTex, clamp(vCamUv, 0.0, 1.0)).rgb;
    if (uPassthrough == 1) {
        fragColor = vec4(src, 1.0);
        return;
    }
    float rawLuma = computeMonoLuma(src);
    float toned = sampleLut16(rawLuma);
    float finalLuma = applyVignetteAndGrain(toned, vScreenUv, gl_FragCoord.xy);
    fragColor = vec4(vec3(finalLuma), 1.0);
}
"""

    val QUAD_VERTICES: FloatBuffer = ByteBuffer.allocateDirect(4 * 2 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(
                floatArrayOf(
                    -1f, -1f,
                    1f, -1f,
                    -1f, 1f,
                    1f, 1f
                )
            )
            position(0)
        }

    val QUAD_TEX_COORDS: FloatBuffer = ByteBuffer.allocateDirect(4 * 2 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(
                floatArrayOf(
                    0f, 0f,
                    1f, 0f,
                    0f, 1f,
                    1f, 1f
                )
            )
            position(0)
        }

    fun compileProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSrc)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, linkStatus, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (linkStatus[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(prog)
            GLES30.glDeleteProgram(prog)
            throw IllegalStateException("GL program link failed: $log")
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw IllegalStateException("GL shader compile failed: $log")
        }
        return shader
    }

    fun createLutTexture(packedRgba8: ByteArray, width: Int): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        val buf = ByteBuffer.allocateDirect(packedRgba8.size).apply {
            put(packedRgba8)
            position(0)
        }
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA8,
            width,
            1,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            buf
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return texId
    }

    fun updateLutTexture(texId: Int, packedRgba8: ByteArray, width: Int) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        val buf = ByteBuffer.allocateDirect(packedRgba8.size).apply {
            put(packedRgba8)
            position(0)
        }
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            0,
            0,
            width,
            1,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            buf
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    fun computePeakThresholdSq(sensitivity: Float): Float {
        val norm = ((sensitivity.coerceIn(10f, 100f)) - 10f) / 90f
        // Maps sensitivity (10% = high-contrast selective .. 100% = low-contrast micro-edges) into GLSL 0..1 gradient^2 scale
        val threshold255Sq = 70000.0 * Math.pow(1.0 - norm * 0.90, 2.2) + 1800.0
        return (threshold255Sq / (255.0 * 255.0)).toFloat()
    }

    fun computePeakAlpha(intensity: Float): Float {
        val norm = ((intensity.coerceIn(10f, 100f)) - 10f) / 90f
        return (72f + norm * 183f) / 255f
    }

    fun bindQuadAttributes() {
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, QUAD_VERTICES)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 0, QUAD_TEX_COORDS)
    }
}
