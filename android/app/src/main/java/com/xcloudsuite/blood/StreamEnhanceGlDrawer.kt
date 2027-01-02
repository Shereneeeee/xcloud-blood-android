package com.xcloudsuite.blood

import android.opengl.GLES11Ext
import android.opengl.GLES20
import org.webrtc.GlShader
import org.webrtc.GlUtil
import org.webrtc.RendererCommon
import java.nio.FloatBuffer

/**
 * Custom public RendererCommon.GlDrawer untuk WebRTC SurfaceViewRenderer:
 * Mendukung 5 engine GPU upscaling (off/cas/rcas/bicubic/anime4k) + smooth RCAS sharpening (0..100%).
 */
class StreamEnhanceGlDrawer : RendererCommon.GlDrawer {
    private var currentShader: GlShader? = null
    private var currentKind: Int = -1
    private var texMatrixLoc: Int = -1
    private var texelStepLoc: Int = -1
    private var sharpLoc: Int = -1
    private var engineLoc: Int = -1

    private val posBuffer: FloatBuffer = GlUtil.createFloatBuffer(
        floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    )
    private val texBuffer: FloatBuffer = GlUtil.createFloatBuffer(
        floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
    )

    companion object {
        @Volatile
        var sharpnessStrength: Float = 0.40f

        @Volatile
        var upscaleEngine: Int = 1 // 0=off, 1=cas, 2=rcas, 3=bicubic, 4=anime4k

        fun normalizeEngine(mode: String): String = when (mode.lowercase()) {
            "off" -> "off"
            "cas", "balanced" -> "cas"
            "rcas", "crisp" -> "rcas"
            "bicubic" -> "bicubic"
            "anime4k", "ultra" -> "anime4k"
            else -> "cas"
        }

        fun applySettings(mode: String, sharpnessPercent: Int) {
            sharpnessStrength = (sharpnessPercent.coerceIn(0, 100) / 100f)
            upscaleEngine = when (normalizeEngine(mode)) {
                "off" -> 0
                "cas" -> 1
                "rcas" -> 2
                "bicubic" -> 3
                "anime4k" -> 4
                else -> 1
            }
        }

        private const val VERTEX_SHADER = """
            varying vec2 tc;
            attribute vec4 in_pos;
            attribute vec4 in_tc;
            uniform mat4 tex_mat;
            void main() {
              gl_Position = in_pos;
              tc = (tex_mat * in_tc).xy;
            }
        """

        private fun buildFragmentShader(kind: Int): String {
            val ext = if (kind == 0) "#extension GL_OES_EGL_image_external : require\n" else ""
            val decl = when (kind) {
                0 -> "uniform samplerExternalOES oes_tex;\nvec4 sampleTex(vec2 uv) { return texture2D(oes_tex, uv); }"
                1 -> "uniform sampler2D rgb_tex;\nvec4 sampleTex(vec2 uv) { return texture2D(rgb_tex, uv); }"
                else -> """
                    uniform sampler2D y_tex;
                    uniform sampler2D u_tex;
                    uniform sampler2D v_tex;
                    vec4 sampleTex(vec2 uv) {
                      float y = texture2D(y_tex, uv).r * 1.16438;
                      float u = texture2D(u_tex, uv).r;
                      float v = texture2D(v_tex, uv).r;
                      return vec4(
                        y + 1.59603 * v - 0.874202,
                        y - 0.391762 * u - 0.812968 * v + 0.531668,
                        y + 2.01723 * u - 1.08563,
                        1.0
                      );
                    }
                """.trimIndent()
            }
            return """
                ${ext}precision mediump float;
                varying vec2 tc;
                uniform vec2 u_texelStep;
                uniform float u_sharpness;
                uniform int u_engine;
                $decl
                void main() {
                  vec3 c = sampleTex(tc).rgb;
                  float s = u_sharpness;
                  if (u_engine == 0 && s <= 0.01) {
                    gl_FragColor = vec4(c, 1.0);
                    return;
                  }
                  vec2 st = u_texelStep;
                  vec3 n = sampleTex(clamp(tc + vec2(0.0, -st.y), 0.0, 1.0)).rgb;
                  vec3 so = sampleTex(clamp(tc + vec2(0.0,  st.y), 0.0, 1.0)).rgb;
                  vec3 e = sampleTex(clamp(tc + vec2( st.x, 0.0), 0.0, 1.0)).rgb;
                  vec3 w = sampleTex(clamp(tc + vec2(-st.x, 0.0), 0.0, 1.0)).rgb;
                  vec3 minN = min(min(n, so), min(e, w));
                  vec3 maxN = max(max(n, so), max(e, w));
                  vec3 avgN = (n + so + e + w) * 0.25;
                  vec3 outC = c;

                  if (u_engine == 1) {
                    // FidelityFX CAS: natural adaptive contrast sharpening
                    float wCas = mix(0.0, -0.18, s);
                    float norm = 1.0 / (1.0 + 4.0 * wCas);
                    outC = clamp((c + (n + so + e + w) * wCas) * norm, minN - 0.02, maxN + 0.02);
                  } else if (u_engine == 2) {
                    // AMD FSR / RCAS: edge-aware lobe sharpening
                    vec3 amp = clamp(min(minN, 1.0 - maxN) / max(maxN, vec3(0.001)), 0.0, 1.0);
                    vec3 peak = sqrt(amp) * mix(0.25, 1.45, max(s, 0.25));
                    outC = clamp(c + (c - avgN) * peak, minN - 0.03, maxN + 0.03);
                  } else if (u_engine == 3) {
                    // Bicubic Smooth: soft high-clarity detail lift
                    vec3 nw = sampleTex(clamp(tc + vec2(-st.x, -st.y), 0.0, 1.0)).rgb;
                    vec3 ne = sampleTex(clamp(tc + vec2( st.x, -st.y), 0.0, 1.0)).rgb;
                    vec3 sw = sampleTex(clamp(tc + vec2(-st.x,  st.y), 0.0, 1.0)).rgb;
                    vec3 se = sampleTex(clamp(tc + vec2( st.x,  st.y), 0.0, 1.0)).rgb;
                    vec3 ring = (n + so + e + w) * 0.16 + (nw + ne + sw + se) * 0.09;
                    outC = clamp(c + (c - ring) * (0.45 + s * 0.95), minN - 0.03, maxN + 0.03);
                  } else if (u_engine == 4) {
                    // Anime4K-Lite: crisp line thinning & vivid micro-contrast
                    vec3 detail = c - avgN;
                    float luma = dot(abs(detail), vec3(0.299, 0.587, 0.114));
                    float boost = mix(0.55, 1.85, max(s, 0.3)) * (1.0 + luma * 1.4);
                    outC = clamp(c + detail * boost, minN - 0.04, maxN + 0.04);
                    outC = clamp((outC - 0.5) * 1.06 + 0.5, 0.0, 1.0);
                  } else {
                    // Off engine + manual sharpening only
                    outC = clamp(c + (c - avgN) * (s * 1.25), minN - 0.03, maxN + 0.03);
                  }

                  gl_FragColor = vec4(outC, 1.0);
                }
            """.trimIndent()
        }
    }

    private fun prepareShader(
        kind: Int,
        texMatrix: FloatArray,
        frameWidth: Int,
        frameHeight: Int,
        viewportX: Int,
        viewportY: Int,
        viewportWidth: Int,
        viewportHeight: Int
    ) {
        if (currentKind != kind || currentShader == null) {
            currentShader?.release()
            val sh = GlShader(VERTEX_SHADER, buildFragmentShader(kind))
            currentShader = sh
            currentKind = kind
            sh.useProgram()
            when (kind) {
                0 -> GLES20.glUniform1i(sh.getUniformLocation("oes_tex"), 0)
                1 -> GLES20.glUniform1i(sh.getUniformLocation("rgb_tex"), 0)
                else -> {
                    GLES20.glUniform1i(sh.getUniformLocation("y_tex"), 0)
                    GLES20.glUniform1i(sh.getUniformLocation("u_tex"), 1)
                    GLES20.glUniform1i(sh.getUniformLocation("v_tex"), 2)
                }
            }
            sh.setVertexAttribArray("in_pos", 2, posBuffer)
            sh.setVertexAttribArray("in_tc", 2, texBuffer)
            texMatrixLoc = sh.getUniformLocation("tex_mat")
            texelStepLoc = sh.getUniformLocation("u_texelStep")
            sharpLoc = sh.getUniformLocation("u_sharpness")
            engineLoc = sh.getUniformLocation("u_engine")
        }
        val sh = currentShader ?: return
        sh.useProgram()
        GLES20.glUniformMatrix4fv(texMatrixLoc, 1, false, texMatrix, 0)
        val invW = 1.0f / frameWidth.coerceAtLeast(1).toFloat()
        val invH = 1.0f / frameHeight.coerceAtLeast(1).toFloat()
        GLES20.glUniform2f(texelStepLoc, invW, invH)
        GLES20.glUniform1f(sharpLoc, sharpnessStrength)
        GLES20.glUniform1i(engineLoc, upscaleEngine)
        GLES20.glViewport(viewportX, viewportY, viewportWidth, viewportHeight)
    }

    override fun drawOes(
        oesTextureId: Int,
        texMatrix: FloatArray,
        frameWidth: Int,
        frameHeight: Int,
        viewportX: Int,
        viewportY: Int,
        viewportWidth: Int,
        viewportHeight: Int
    ) {
        prepareShader(0, texMatrix, frameWidth, frameHeight, viewportX, viewportY, viewportWidth, viewportHeight)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
    }

    override fun drawRgb(
        textureId: Int,
        texMatrix: FloatArray,
        frameWidth: Int,
        frameHeight: Int,
        viewportX: Int,
        viewportY: Int,
        viewportWidth: Int,
        viewportHeight: Int
    ) {
        prepareShader(1, texMatrix, frameWidth, frameHeight, viewportX, viewportY, viewportWidth, viewportHeight)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    override fun drawYuv(
        yuvTextures: IntArray,
        texMatrix: FloatArray,
        frameWidth: Int,
        frameHeight: Int,
        viewportX: Int,
        viewportY: Int,
        viewportWidth: Int,
        viewportHeight: Int
    ) {
        prepareShader(2, texMatrix, frameWidth, frameHeight, viewportX, viewportY, viewportWidth, viewportHeight)
        for (i in 0 until 3) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + i)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, yuvTextures[i])
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        for (i in 0 until 3) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + i)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }
    }

    override fun release() {
        currentShader?.release()
        currentShader = null
        currentKind = -1
    }
}
