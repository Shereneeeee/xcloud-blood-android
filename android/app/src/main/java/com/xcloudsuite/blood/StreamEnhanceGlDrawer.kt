package com.xcloudsuite.blood

import android.opengl.GLES11Ext
import android.opengl.GLES20
import org.webrtc.GlShader
import org.webrtc.GlUtil
import org.webrtc.RendererCommon
import java.nio.FloatBuffer

/**
 * Custom public RendererCommon.GlDrawer untuk WebRTC SurfaceViewRenderer:
 * - RCAS-inspired 5-tap adaptive sharpening (0..100%)
 * - Edge-aware upscaling modes: "off", "balanced", "crisp", "ultra"
 * Menggunakan API publik org.webrtc (GlShader, GlUtil, RendererCommon.GlDrawer) — bebas akses package-private.
 */
class StreamEnhanceGlDrawer : RendererCommon.GlDrawer {
    private var currentShader: GlShader? = null
    private var currentKind: Int = -1 // 0=OES, 1=RGB, 2=YUV
    private var texMatrixLoc: Int = -1
    private var texelStepLoc: Int = -1
    private var sharpLoc: Int = -1
    private var modeLoc: Int = -1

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
        var upscaleMode: Int = 1 // 0=off, 1=balanced, 2=crisp, 3=ultra

        fun applySettings(mode: String, sharpnessPercent: Int) {
            sharpnessStrength = (sharpnessPercent.coerceIn(0, 100) / 100f)
            upscaleMode = when (mode.lowercase()) {
                "off" -> 0
                "crisp" -> 2
                "ultra" -> 3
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
                uniform int u_upscaleMode;
                $decl
                void main() {
                  vec3 c = sampleTex(tc).rgb;
                  float effSharp = u_sharpness;
                  if (u_upscaleMode == 0 && effSharp <= 0.01) {
                    gl_FragColor = vec4(c, 1.0);
                    return;
                  }
                  if (u_upscaleMode == 2) effSharp = max(effSharp, 0.45);
                  else if (u_upscaleMode == 3) effSharp = max(effSharp, 0.72);
                  vec2 st = u_texelStep;
                  vec3 n = sampleTex(clamp(tc + vec2(0.0, -st.y), 0.0, 1.0)).rgb;
                  vec3 s = sampleTex(clamp(tc + vec2(0.0,  st.y), 0.0, 1.0)).rgb;
                  vec3 e = sampleTex(clamp(tc + vec2( st.x, 0.0), 0.0, 1.0)).rgb;
                  vec3 w = sampleTex(clamp(tc + vec2(-st.x, 0.0), 0.0, 1.0)).rgb;
                  vec3 minN = min(min(n, s), min(e, w));
                  vec3 maxN = max(max(n, s), max(e, w));
                  vec3 avgN = (n + s + e + w) * 0.25;
                  float gain = effSharp * (u_upscaleMode == 3 ? 1.55 : (u_upscaleMode == 2 ? 1.25 : 1.0));
                  vec3 outC = clamp(c + (c - avgN) * gain, minN - 0.04, maxN + 0.04);
                  if (u_upscaleMode == 3) {
                    outC = clamp((outC - 0.5) * 1.05 + 0.5, 0.0, 1.0);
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
            modeLoc = sh.getUniformLocation("u_upscaleMode")
        }
        val sh = currentShader ?: return
        sh.useProgram()
        GLES20.glUniformMatrix4fv(texMatrixLoc, 1, false, texMatrix, 0)
        val invW = 1.0f / frameWidth.coerceAtLeast(1).toFloat()
        val invH = 1.0f / frameHeight.coerceAtLeast(1).toFloat()
        GLES20.glUniform2f(texelStepLoc, invW, invH)
        GLES20.glUniform1f(sharpLoc, sharpnessStrength)
        GLES20.glUniform1i(modeLoc, upscaleMode)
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
