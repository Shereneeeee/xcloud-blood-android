package com.xcloudsuite.blood

import android.opengl.GLES20
import org.webrtc.GlGenericDrawer
import org.webrtc.GlShader

/**
 * GPU shader drawer untuk WebRTC SurfaceViewRenderer (paritas shader inject.js WebView):
 * - RCAS-inspired 5-tap adaptive sharpening (0..100%)
 * - Edge-aware upscaling modes: "off", "balanced", "crisp", "ultra"
 * Kompatibel dengan OES / RGB / YUV melalui GlGenericDrawer WebRTC.
 */
class StreamEnhanceGlDrawer : GlGenericDrawer(
    FRAGMENT_SHADER,
    EnhanceShaderCallbacks()
) {
    companion object {
        @Volatile
        var sharpnessStrength: Float = 0.40f // 0.0 .. 1.0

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

        private const val FRAGMENT_SHADER = """
            uniform vec2 u_texelStep;
            uniform float u_sharpness;
            uniform int u_upscaleMode;
            void main() {
              vec4 base = sample(tc);
              vec3 c = base.rgb;
              float effSharp = u_sharpness;
              if (u_upscaleMode == 0 && effSharp <= 0.01) {
                gl_FragColor = vec4(c, 1.0);
                return;
              }
              if (u_upscaleMode == 2) {
                effSharp = max(effSharp, 0.45);
              } else if (u_upscaleMode == 3) {
                effSharp = max(effSharp, 0.72);
              }
              vec2 stepUv = u_texelStep;
              vec3 n = sample(clamp(tc + vec2(0.0, -stepUv.y), 0.0, 1.0)).rgb;
              vec3 s = sample(clamp(tc + vec2(0.0,  stepUv.y), 0.0, 1.0)).rgb;
              vec3 e = sample(clamp(tc + vec2( stepUv.x, 0.0), 0.0, 1.0)).rgb;
              vec3 w = sample(clamp(tc + vec2(-stepUv.x, 0.0), 0.0, 1.0)).rgb;
              vec3 minN = min(min(n, s), min(e, w));
              vec3 maxN = max(max(n, s), max(e, w));
              vec3 avgN = (n + s + e + w) * 0.25;
              vec3 detail = c - avgN;
              float gain = effSharp * (u_upscaleMode == 3 ? 1.55 : (u_upscaleMode == 2 ? 1.25 : 1.0));
              vec3 sharpened = clamp(c + detail * gain, minN - 0.04, maxN + 0.04);
              if (u_upscaleMode == 3) {
                sharpened = clamp((sharpened - 0.5) * 1.05 + 0.5, 0.0, 1.0);
              }
              gl_FragColor = vec4(sharpened, 1.0);
            }
        """
    }

    private class EnhanceShaderCallbacks : ShaderCallbacks {
        private var locTexelStep = -1
        private var locSharpness = -1
        private var locUpscaleMode = -1

        override fun onNewShader(shader: GlShader) {
            locTexelStep = shader.getUniformLocation("u_texelStep")
            locSharpness = shader.getUniformLocation("u_sharpness")
            locUpscaleMode = shader.getUniformLocation("u_upscaleMode")
        }

        override fun onPrepareShader(
            shader: GlShader,
            texMatrix: FloatArray,
            frameWidth: Int,
            frameHeight: Int,
            viewportWidth: Int,
            viewportHeight: Int
        ) {
            val invW = 1.0f / frameWidth.coerceAtLeast(1).toFloat()
            val invH = 1.0f / frameHeight.coerceAtLeast(1).toFloat()
            if (locTexelStep >= 0) GLES20.glUniform2f(locTexelStep, invW, invH)
            if (locSharpness >= 0) GLES20.glUniform1f(locSharpness, sharpnessStrength)
            if (locUpscaleMode >= 0) GLES20.glUniform1i(locUpscaleMode, upscaleMode)
        }
    }
}
