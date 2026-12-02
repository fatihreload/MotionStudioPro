@file:OptIn(UnstableApi::class)

package com.motionstudio.pro.editor

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.motionstudio.pro.data.Clip
import com.motionstudio.pro.data.FrameUniforms
import com.motionstudio.pro.data.FxResolver

/** Sumber data preview: daftar klip + waktu playhead, dibaca oleh shader pada setiap frame. */
class PreviewFxSource {
    @Volatile var clips: List<Clip> = emptyList()
    @Volatile var timeMs: Long = 0
    @Volatile var enabled: Boolean = true
}

fun previewResolver(src: PreviewFxSource): (Long) -> FrameUniforms = { _ ->
    val loc = FxResolver.locate(src.clips, src.timeMs)
    if (loc == null) FrameUniforms() else FxResolver.resolve(src.clips, loc.first, loc.second, loc.third, src.enabled)
}

/** Ekspor: waktu lokal klip dihitung dari frame pertama (baseline), lalu ditambah offset klip pada timeline. */
fun exportResolver(clips: List<Clip>, index: Int, offsetMs: Long = 0): (Long) -> FrameUniforms {
    var base = -1L
    val start = clips.take(index).sumOf { it.durationMs }
    return { pts ->
        if (base < 0) base = pts
        FxResolver.resolve(clips, index, ((pts - base) / 1000).coerceAtLeast(0) + offsetMs, start, true)
    }
}

class ClipFxEffect(private val factory: () -> ((Long) -> FrameUniforms)) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = FxShaderProgram(factory())
}

class FxShaderProgram(private val resolve: (Long) -> FrameUniforms) : BaseGlShaderProgram(false, 1) {
    private val program: GlProgram = try {
        GlProgram(VERTEX, FRAGMENT).also {
            it.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        }
    } catch (e: GlUtil.GlException) { throw VideoFrameProcessingException(e) }
    private var w = 1
    private var h = 1

    override fun configure(inputWidth: Int, inputHeight: Int): Size { w = inputWidth; h = inputHeight; return Size(inputWidth, inputHeight) }

    private fun f1(name: String, v: Float) { try { program.setFloatUniform(name, v) } catch (_: Exception) {} }
    private fun fn(name: String, v: FloatArray) { for (i in v.indices) f1("${name}_$i", v[i]) }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            val u = resolve(presentationTimeUs)
            val bgId = if (u.bgMode > 1.5) ensureBg(u.bgUri) else 0
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            if (bgId != 0) program.setSamplerTexIdUniform("uBgTex", bgId, 1)
            f1("uKeyOn", u.keyOn); fn("uKey", u.key); fn("uKeyP", u.keyP)
            f1("uBgMode", if (u.bgMode > 1.5 && bgId == 0) 0f else u.bgMode); fn("uBg", u.bg)
            fn("uMk", u.mk); fn("uMkS", u.mkS); fn("uMkO", u.mkO); fn("uPoly", u.poly)
            fn("uRes", floatArrayOf(w.toFloat(), h.toFloat()))
            f1("uTime", u.time); fn("uXf", u.xf); f1("uOpacity", u.opacity)
            fn("uA1", u.a1); fn("uA2", u.a2); fn("uA3", u.a3); fn("uA4", u.a4)
            fn("uShadowTint", u.shadow); fn("uHighTint", u.high); f1("uMono", u.mono)
            fn("uFx0", u.fx[0]); fn("uFx1", u.fx[1]); fn("uFx2", u.fx[2]); fn("uFx3", u.fx[3])
            fn("uFxOp", u.fxOp); fn("uTr", u.tr); f1("uTrAxis", u.trAxis)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) { throw VideoFrameProcessingException(e, presentationTimeUs) }
    }

    private var bgTex = 0
    private var bgKey: String? = null

    /** Membuat tekstur latar foto (cache per URI) di thread GL. */
    private fun ensureBg(uri: String?): Int {
        if (uri == null) return 0
        if (uri == bgKey && bgTex != 0) return bgTex
        val bmp = BgBitmaps.load(uri) ?: return 0
        if (bgTex == 0) { val t = IntArray(1); GLES20.glGenTextures(1, t, 0); bgTex = t[0] }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + 1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bgTex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        bgKey = uri
        return bgTex
    }

    override fun release() {
        super.release()
        if (bgTex != 0) { try { GLES20.glDeleteTextures(1, intArrayOf(bgTex), 0) } catch (_: Exception) {}; bgTex = 0 }
        try { program.delete() } catch (_: Exception) {}
    }

    companion object {
        private const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
  gl_Position = aFramePosition;
  vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
}
"""

        // Satu shader untuk: transformasi klip, adjustment, filter, efek (maks 4 slot) dan transisi.
        private const val FRAGMENT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vTexSamplingCoord;
uniform sampler2D uTexSampler;
uniform float uRes_0;
uniform float uRes_1;
#define uRes vec2(uRes_0,uRes_1)
uniform float uTime;
uniform float uXf_0;
uniform float uXf_1;
uniform float uXf_2;
uniform float uXf_3;
#define uXf vec4(uXf_0,uXf_1,uXf_2,uXf_3)
uniform float uOpacity;
uniform float uA1_0;
uniform float uA1_1;
uniform float uA1_2;
uniform float uA1_3;
#define uA1 vec4(uA1_0,uA1_1,uA1_2,uA1_3)
uniform float uA2_0;
uniform float uA2_1;
uniform float uA2_2;
uniform float uA2_3;
#define uA2 vec4(uA2_0,uA2_1,uA2_2,uA2_3)
uniform float uA3_0;
uniform float uA3_1;
uniform float uA3_2;
uniform float uA3_3;
#define uA3 vec4(uA3_0,uA3_1,uA3_2,uA3_3)
uniform float uA4_0;
uniform float uA4_1;
uniform float uA4_2;
uniform float uA4_3;
#define uA4 vec4(uA4_0,uA4_1,uA4_2,uA4_3)
uniform float uShadowTint_0;
uniform float uShadowTint_1;
uniform float uShadowTint_2;
#define uShadowTint vec3(uShadowTint_0,uShadowTint_1,uShadowTint_2)
uniform float uHighTint_0;
uniform float uHighTint_1;
uniform float uHighTint_2;
#define uHighTint vec3(uHighTint_0,uHighTint_1,uHighTint_2)
uniform float uMono;
uniform float uFx0_0;
uniform float uFx0_1;
uniform float uFx0_2;
uniform float uFx0_3;
#define uFx0 vec4(uFx0_0,uFx0_1,uFx0_2,uFx0_3)
uniform float uFx1_0;
uniform float uFx1_1;
uniform float uFx1_2;
uniform float uFx1_3;
#define uFx1 vec4(uFx1_0,uFx1_1,uFx1_2,uFx1_3)
uniform float uFx2_0;
uniform float uFx2_1;
uniform float uFx2_2;
uniform float uFx2_3;
#define uFx2 vec4(uFx2_0,uFx2_1,uFx2_2,uFx2_3)
uniform float uFx3_0;
uniform float uFx3_1;
uniform float uFx3_2;
uniform float uFx3_3;
#define uFx3 vec4(uFx3_0,uFx3_1,uFx3_2,uFx3_3)
uniform float uFxOp_0;
uniform float uFxOp_1;
uniform float uFxOp_2;
uniform float uFxOp_3;
#define uFxOp vec4(uFxOp_0,uFxOp_1,uFxOp_2,uFxOp_3)
uniform float uTr_0;
uniform float uTr_1;
uniform float uTr_2;
uniform float uTr_3;
#define uTr vec4(uTr_0,uTr_1,uTr_2,uTr_3)
uniform float uTrAxis;
uniform float uKeyOn;
uniform float uKey_0;
uniform float uKey_1;
uniform float uKey_2;
#define uKeyC vec3(uKey_0,uKey_1,uKey_2)
uniform float uKeyP_0;
uniform float uKeyP_1;
uniform float uKeyP_2;
uniform float uKeyP_3;
uniform float uBgMode;
uniform float uBg_0;
uniform float uBg_1;
uniform float uBg_2;
uniform sampler2D uBgTex;
uniform float uMk_0;
uniform float uMk_1;
uniform float uMk_2;
uniform float uMk_3;
uniform float uMkS_0;
uniform float uMkS_1;
uniform float uMkS_2;
uniform float uMkS_3;
uniform float uMkO_0;
uniform float uMkO_1;
uniform float uMkO_2;
uniform float uPoly_0;
uniform float uPoly_1;
uniform float uPoly_2;
uniform float uPoly_3;
uniform float uPoly_4;
uniform float uPoly_5;
uniform float uPoly_6;
uniform float uPoly_7;
uniform float uPoly_8;
uniform float uPoly_9;
uniform float uPoly_10;
uniform float uPoly_11;
uniform float uPoly_12;
uniform float uPoly_13;
uniform float uPoly_14;
uniform float uPoly_15;

const float PI = 3.14159265;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

vec2 gUv;
vec2 gSplit;
vec2 gBlur;
float gZoomB;
float gRadB;
float gChroma;

float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
vec2 rot(vec2 p, float a) { float s = sin(a); float c = cos(a); return vec2(c * p.x - s * p.y, s * p.x + c * p.y); }
bool isT(float t, float id) { return abs(t - id) < 0.5; }
vec3 tex(vec2 u) { return texture2D(uTexSampler, u).rgb; }

float snow(vec2 uv, float T, float sz) {
  float acc = 0.0;
  for (int i = 0; i < 3; i++) {
    float fi = float(i);
    float scale = 14.0 + fi * 10.0 + sz * 10.0;
    vec2 p = uv * vec2(scale * uRes.x / uRes.y, scale);
    p.y += T * (0.6 + fi * 0.4);
    p.x += sin(T * 0.5 + fi) * 0.5;
    vec2 id = floor(p);
    vec2 f = fract(p) - 0.5;
    float r = hash(id + fi * 13.0);
    vec2 off = (vec2(hash(id + 1.7), hash(id + 9.2)) - 0.5) * 0.6;
    float d = length(f - off);
    acc += step(0.6, r) * smoothstep(0.12, 0.02, d);
  }
  return acc;
}

float rain(vec2 uv, float T) {
  float x = uv.x * uRes.x / uRes.y * 60.0 + uv.y * 8.0;
  float id = floor(x);
  float fx = fract(x);
  float r = hash(vec2(id, 4.0));
  float y = fract(uv.y * 1.5 + T * (1.2 + r * 1.5) + r * 7.0);
  float streak = smoothstep(0.0, 0.01, y) * (1.0 - smoothstep(0.02, 0.12, y));
  float w = smoothstep(0.35, 0.5, fx) * (1.0 - smoothstep(0.5, 0.65, fx));
  return step(0.55, r) * streak * w * 0.8;
}

float sparkle(vec2 uv, float T, float sz) {
  vec2 g = uv * vec2(uRes.x / uRes.y, 1.0) * (20.0 + sz * 40.0);
  vec2 id = floor(g);
  vec2 f = fract(g) - 0.5;
  float r = hash(id);
  float tw = 0.5 + 0.5 * sin(T * 3.0 + r * 40.0);
  return step(0.9, r) * tw * smoothstep(0.25, 0.0, length(f));
}

void geo(vec4 f, float op) {
  float t = f.x;
  float s = f.y * op;
  float sp = f.z;
  float sz = f.w;
  if (t < 0.5 || s <= 0.0) return;
  float T = uTime * sp;
  if (isT(t, 1.0)) {
    float stp = floor(T * 10.0);
    float row = floor(gUv.y * (8.0 + sz * 30.0));
    float r = hash(vec2(row, stp));
    float on = step(1.0 - 0.3 * s - 0.05, r);
    gUv.x += (hash(vec2(row, stp + 7.0)) - 0.5) * 0.25 * s * on;
    gSplit += vec2(0.012 * s, 0.0) * step(0.5, hash(vec2(stp, 3.0)));
  } else if (isT(t, 2.0)) {
    float a = T * 0.5 + sz * 6.28318;
    gSplit += vec2(cos(a), sin(a)) * 0.03 * s;
  } else if (isT(t, 3.0)) {
    gChroma += 0.04 * s;
  } else if (isT(t, 4.0)) {
    vec2 b = floor(gUv * vec2(12.0, 20.0));
    float r = hash(b + floor(T * 6.0));
    gUv += (vec2(hash(b + 1.0), hash(b + 2.0)) - 0.5) * 0.08 * s * step(0.7, r);
  } else if (isT(t, 5.0)) {
    float line = floor(gUv.y * uRes.y * 0.5);
    gUv.x += (hash(vec2(line, floor(T * 30.0))) - 0.5) * 0.008 * s;
    gSplit += vec2(0.004 * s, 0.0);
  } else if (isT(t, 9.0)) {
    float a = sz * PI;
    gBlur += vec2(cos(a), sin(a)) * 0.06 * s;
  } else if (isT(t, 10.0)) {
    gZoomB += 0.3 * s;
  } else if (isT(t, 11.0)) {
    gRadB += 0.25 * s;
  } else if (isT(t, 12.0)) {
    float k = floor(T * 20.0);
    vec2 o = vec2(sin(T * 37.0), cos(T * 43.0)) * 0.012 * s + (vec2(hash(vec2(k, 1.0)), hash(vec2(k, 2.0))) - 0.5) * 0.02 * s;
    gUv = (gUv - 0.5) * (1.0 - 0.06 * s) + 0.5 + o;
  } else if (isT(t, 13.0)) {
    gUv += vec2(sin(T * 120.0), cos(T * 131.0)) * 0.004 * s;
  } else if (isT(t, 14.0)) {
    float fr = 6.0 + sz * 40.0;
    gUv.x += sin(gUv.y * fr + T * 4.0) * 0.02 * s;
    gUv.y += cos(gUv.x * fr + T * 4.0) * 0.01 * s;
  } else if (isT(t, 15.0)) {
    vec2 d = gUv - 0.5;
    float r2 = dot(d, d);
    gUv = 0.5 + d * (1.0 - s * 0.6 * (1.0 - r2 * 2.0));
  } else if (isT(t, 16.0) || isT(t, 17.0)) {
    float bs = 2.0 + s * (4.0 + sz * 60.0);
    vec2 cell = vec2(bs) / uRes;
    gUv = (floor(gUv / cell) + 0.5) * cell;
  } else if (isT(t, 23.0)) {
    float z = 1.0 + 0.18 * s * (0.5 + 0.5 * sin(T * 3.0));
    gUv = 0.5 + (gUv - 0.5) / z;
  } else if (isT(t, 24.0)) {
    vec2 d = gUv - 0.5;
    float k = 1.0 + d.y * s * (0.6 + sz);
    gUv = vec2(0.5 + d.x * k, gUv.y);
  } else if (isT(t, 25.0)) {
    gUv.y += (hash(vec2(floor(T * 12.0), 5.0)) - 0.5) * 0.004 * s;
  }
}

vec3 colfx(vec4 f, float op, vec3 c) {
  float t = f.x;
  float s = f.y * op;
  float sp = f.z;
  float sz = f.w;
  if (t < 0.5 || s <= 0.0) return c;
  float T = uTime * sp;
  vec2 su = vTexSamplingCoord;
  if (isT(t, 5.0)) {
    float sl = 0.85 + 0.15 * sin(su.y * uRes.y * 1.5);
    c *= mix(1.0, sl, s);
    c += (hash(su * uRes + floor(T * 30.0)) - 0.5) * 0.12 * s;
    float l = dot(c, LUMA);
    c = mix(c, vec3(l) * vec3(1.05, 1.0, 0.95), 0.15 * s);
  } else if (isT(t, 6.0)) {
    c += (hash(su * uRes + fract(T) * 97.0) - 0.5) * 0.45 * s;
  } else if (isT(t, 7.0)) {
    float rad = 0.005 + sz * 0.03;
    vec3 b = tex(gUv + vec2(rad, 0.0)) + tex(gUv - vec2(rad, 0.0)) + tex(gUv + vec2(0.0, rad)) + tex(gUv - vec2(0.0, rad));
    b += tex(gUv + vec2(rad, rad) * 0.7) + tex(gUv - vec2(rad, rad) * 0.7) + tex(gUv + vec2(rad, -rad) * 0.7) + tex(gUv + vec2(-rad, rad) * 0.7);
    b /= 8.0;
    c += max(b - 0.35, 0.0) * 2.5 * s * 1.5;
  } else if (isT(t, 8.0)) {
    float x = su.x + sin(T * 0.7) * 0.3;
    float leak = smoothstep(0.55, 1.0, x) * (0.6 + 0.4 * sin(T * 1.3 + su.y * 2.0));
    c += vec3(1.0, 0.45, 0.15) * leak * s * 0.9;
  } else if (isT(t, 17.0)) {
    float bs = 2.0 + s * (4.0 + sz * 60.0);
    vec2 g = fract(su * uRes / bs);
    float line = clamp(step(g.x, 0.08) + step(g.y, 0.08), 0.0, 1.0);
    c *= 1.0 - line * 0.35 * s;
  } else if (isT(t, 18.0)) {
    float cs = 6.0 + sz * 24.0;
    vec2 g = fract(su * uRes / cs) - 0.5;
    float d = length(g);
    float l = dot(c, LUMA);
    float r = sqrt(max(l, 0.0)) * 0.7;
    float m = smoothstep(r, r - 0.1, d);
    c = mix(c, c * m, s);
  } else if (isT(t, 19.0)) {
    float lv = mix(32.0, 3.0, s);
    c = floor(c * lv + 0.5) / lv;
  } else if (isT(t, 20.0)) {
    c += vec3(snow(su, T, sz)) * s;
  } else if (isT(t, 21.0)) {
    c += vec3(0.8, 0.85, 1.0) * rain(su, T) * s;
  } else if (isT(t, 22.0)) {
    c += vec3(1.0, 0.95, 0.8) * sparkle(su, T, sz) * s;
  } else if (isT(t, 25.0)) {
    vec3 sep = vec3(dot(c, vec3(0.393, 0.769, 0.189)), dot(c, vec3(0.349, 0.686, 0.168)), dot(c, vec3(0.272, 0.534, 0.131)));
    c = mix(c, sep, 0.7 * s);
    c += (hash(su * uRes + fract(T) * 91.0) - 0.5) * 0.2 * s;
    c *= 1.0 - s * 0.6 * smoothstep(0.35, 0.9, distance(su, vec2(0.5)));
  }
  return c;
}

void geoTrans() {
  float t = uTr.x;
  float p = uTr.y;
  float sd = uTr.z;
  float it = uTr.w;
  if (t < 0.5 || p <= 0.0) return;
  vec2 d = gUv - 0.5;
  float asp = uRes.x / uRes.y;
  if (isT(t, 4.0)) {
    gUv = 0.5 + d / (1.0 + p * it * 1.2);
  } else if (isT(t, 5.0)) {
    gUv = 0.5 + d * (1.0 + p * it * 1.5);
  } else if (isT(t, 6.0)) {
    gZoomB += p * it * 0.5;
  } else if (isT(t, 7.0)) {
    if (uTrAxis < 0.5) { gUv.x += sd * p * it; } else { gUv.y += sd * p * it; }
  } else if (isT(t, 8.0)) {
    vec2 q = d;
    q.x *= asp;
    q = rot(q, sd * p * it * PI);
    q.x /= asp;
    gUv = 0.5 + q / (1.0 + p * it * 0.3);
  } else if (isT(t, 9.0)) {
    gUv.x = 0.5 + d.x / max(1.0 - p * it, 0.03);
  } else if (isT(t, 10.0)) {
    gBlur += vec2(0.05, 0.0) * p * it;
  } else if (isT(t, 11.0)) {
    float stp = floor(uTime * 14.0);
    float row = floor(gUv.y * 14.0);
    float r = hash(vec2(row, stp));
    gUv.x += (r - 0.5) * 0.3 * p * it;
    gSplit += vec2(0.02, 0.0) * p * it;
  } else if (isT(t, 12.0)) {
    gSplit += vec2(0.04, 0.0) * p * it;
  } else if (isT(t, 13.0)) {
    float bs = 2.0 + p * it * 50.0;
    vec2 cell = vec2(bs) / uRes;
    gUv = (floor(gUv / cell) + 0.5) * cell;
  } else if (isT(t, 14.0)) {
    gUv.x += sin(gUv.y * 20.0 + uTime * 8.0) * 0.05 * p * it;
  }
}

vec3 colTrans(vec3 c) {
  float t = uTr.x;
  float p = uTr.y;
  float it = uTr.w;
  if (t < 0.5 || p <= 0.0) return c;
  if (isT(t, 1.0)) {
    c *= 1.0 - p;
  } else if (isT(t, 2.0)) {
    c = mix(c, vec3(1.0), p);
  } else if (isT(t, 3.0)) {
    c += vec3(p * p * 1.2 * it);
  } else if (isT(t, 15.0)) {
    c = c * (1.0 - 0.4 * p) + vec3(1.0, 0.55, 0.2) * p * p * 1.5 * it;
  } else if (isT(t, 16.0)) {
    c = c * (1.0 - 0.3 * p) + vec3(1.0, 0.45, 0.1) * p * 1.8 * it;
  } else {
    c *= 1.0 - 0.45 * p;
  }
  return c;
}

vec3 sampleScene() {
  vec2 c0 = vec2(0.5);
  vec2 sp = gSplit;
  float ch = gChroma;
  bool heavy = (length(gBlur) + abs(gZoomB) + abs(gRadB)) > 0.0005;
  vec3 col;
  if (heavy) {
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 8; i++) {
      float k = float(i) / 7.0 - 0.5;
      vec2 u = gUv + gBlur * k;
      vec2 d = u - c0;
      d *= 1.0 + gZoomB * k;
      d = rot(d, gRadB * k);
      u = c0 + d;
      vec3 s;
      s.r = tex(u + sp + (u - c0) * ch).r;
      s.g = tex(u).g;
      s.b = tex(u - sp - (u - c0) * ch).b;
      acc += s;
    }
    col = acc / 8.0;
  } else if ((length(sp) + abs(ch)) > 0.0001) {
    vec2 d = gUv - c0;
    col = vec3(tex(gUv + sp + d * ch).r, tex(gUv).g, tex(gUv - sp - d * ch).b);
  } else {
    col = tex(gUv);
  }
  return col;
}

vec2 cbcr(vec3 c) {
  return vec2(-0.1687 * c.r - 0.3313 * c.g + 0.5 * c.b, 0.5 * c.r - 0.4187 * c.g - 0.0813 * c.b);
}

float keyAlpha(vec3 c) {
  float d = distance(cbcr(c), cbcr(uKeyC));
  float a = smoothstep(uKeyP_0, uKeyP_0 + max(uKeyP_1, 0.001), d);
  return mix(1.0, a, uKeyP_3);
}

vec3 despill(vec3 c, float a) {
  float amt = uKeyP_2 * (1.0 - smoothstep(0.0, 1.0, a * 0.5 + 0.5 * step(0.999, a)));
  amt = max(amt, uKeyP_2 * 0.35);
  vec3 k = uKeyC;
  if (k.g >= k.r && k.g >= k.b) {
    c.g = mix(c.g, min(c.g, 0.5 * (c.r + c.b)), amt);
  } else if (k.b >= k.r && k.b >= k.g) {
    c.b = mix(c.b, min(c.b, 0.5 * (c.r + c.g)), amt);
  } else {
    c.r = mix(c.r, min(c.r, 0.5 * (c.g + c.b)), amt);
  }
  return c;
}

vec2 polyPt(int i) {
  if (i == 0) return vec2(uPoly_0, uPoly_1);
  if (i == 1) return vec2(uPoly_2, uPoly_3);
  if (i == 2) return vec2(uPoly_4, uPoly_5);
  if (i == 3) return vec2(uPoly_6, uPoly_7);
  if (i == 4) return vec2(uPoly_8, uPoly_9);
  if (i == 5) return vec2(uPoly_10, uPoly_11);
  if (i == 6) return vec2(uPoly_12, uPoly_13);
  return vec2(uPoly_14, uPoly_15);
}

float polyDist(vec2 p) {
  float inside = 0.0;
  float dmin = 10.0;
  int n = int(uMkO_2 + 0.5);
  vec2 prev = polyPt(n - 1);
  for (int i = 0; i < 8; i++) {
    if (i >= n) break;
    vec2 cur = polyPt(i);
    if (((cur.y > p.y) != (prev.y > p.y)) && (p.x < (prev.x - cur.x) * (p.y - cur.y) / (prev.y - cur.y + 0.000001) + cur.x)) {
      inside = 1.0 - inside;
    }
    vec2 e = prev - cur;
    vec2 w = p - cur;
    float t = clamp(dot(w, e) / max(dot(e, e), 0.000001), 0.0, 1.0);
    dmin = min(dmin, length(w - e * t));
    prev = cur;
  }
  if (inside > 0.5) return -dmin;
  return dmin;
}

float maskAlpha(vec2 uv, float aspect) {
  float ty = uMk_0;
  if (ty < 0.5) return 1.0;
  vec2 p = uv - vec2(uMk_1, uMk_2);
  p.x *= aspect;
  float cs = cos(uMk_3);
  float sn = sin(uMk_3);
  p = vec2(cs * p.x + sn * p.y, -sn * p.x + cs * p.y);
  vec2 hs = vec2(max(uMkS_0, 0.001) * 0.5 * aspect, max(uMkS_1, 0.001) * 0.5);
  float d = 0.0;
  if (ty < 1.5) {
    vec2 q = abs(p) - hs;
    d = max(q.x, q.y);
  } else if (ty < 2.5) {
    d = (length(p / hs) - 1.0) * min(hs.x, hs.y);
  } else if (ty < 3.5) {
    d = p.y;
  } else {
    d = polyDist(uv);
  }
  d -= uMkS_3 * 0.3;
  float f = max(uMkS_2 * 0.3, 0.002);
  float a = 1.0 - smoothstep(-f, f, d);
  if (uMkO_1 > 0.5) a = 1.0 - a;
  return mix(1.0, a, uMkO_0);
}

void main() {
  float aspect = uRes.x / uRes.y;
  vec2 p = vTexSamplingCoord - 0.5;
  p.x *= aspect;
  p = rot(p, -uXf.w);
  p /= max(uXf.z, 0.01);
  p -= vec2(uXf.x * aspect, uXf.y);
  p.x /= aspect;
  gUv = p + 0.5;
  gSplit = vec2(0.0);
  gBlur = vec2(0.0);
  gZoomB = 0.0;
  gRadB = 0.0;
  gChroma = 0.0;

  geoTrans();
  vec2 uvT = gUv;
  geo(uFx0, uFxOp.x);
  geo(uFx1, uFxOp.y);
  geo(uFx2, uFxOp.z);
  geo(uFx3, uFxOp.w);
  float inside = step(0.0, uvT.x) * step(uvT.x, 1.0) * step(0.0, uvT.y) * step(uvT.y, 1.0);

  vec3 c = sampleScene();
  float keyA = 1.0;
  if (uKeyOn > 0.5) {
    keyA = keyAlpha(c);
    c = despill(c, keyA);
  }
  float mkA = maskAlpha(uvT, aspect);

  if (abs(uA4.x) > 0.001) {
    vec2 px = 1.0 / uRes;
    vec3 bl = (tex(gUv + vec2(px.x, 0.0)) + tex(gUv - vec2(px.x, 0.0)) + tex(gUv + vec2(0.0, px.y)) + tex(gUv - vec2(0.0, px.y))) * 0.25;
    c += (c - bl) * uA4.x * 2.5;
  }

  c *= exp2(uA1.x * 1.5);
  c += uA1.y * 0.4;
  float l = dot(c, LUMA);
  c += uA2.y * 0.35 * (1.0 - smoothstep(0.0, 0.6, l));
  c += uA2.x * 0.35 * smoothstep(0.4, 1.0, l);
  c *= 1.0 + uA2.z * 0.25;
  c += uA2.w * 0.12 * (1.0 - clamp(c, 0.0, 1.0));
  c.r += uA3.x * 0.12;
  c.b -= uA3.x * 0.12;
  c.g -= uA3.y * 0.08;
  c.r += uA3.y * 0.04;
  c.b += uA3.y * 0.04;
  c = (c - 0.5) * max(1.0 + uA1.z, 0.0) + 0.5;
  float l2 = dot(c, LUMA);
  float mx = max(max(c.r, c.g), c.b);
  float mn = min(min(c.r, c.g), c.b);
  float vib = uA3.z * (1.0 - (mx - mn));
  c = mix(vec3(l2), c, max(1.0 + uA1.w + vib, 0.0));
  if (abs(uA3.w) > 0.001) {
    float a = uA3.w * PI;
    mat3 toYIQ = mat3(0.299, 0.596, 0.211, 0.587, -0.274, -0.523, 0.114, -0.322, 0.312);
    mat3 toRGB = mat3(1.0, 1.0, 1.0, 0.956, -0.272, -1.106, 0.621, -0.647, 1.703);
    vec3 y = toYIQ * c;
    float h = atan(y.z, y.y) + a;
    float chroma = length(y.yz);
    c = toRGB * vec3(y.x, chroma * cos(h), chroma * sin(h));
  }
  float l3 = dot(c, LUMA);
  c += uShadowTint * (1.0 - l3) + uHighTint * l3;
  c = mix(c, vec3(dot(c, LUMA)), uMono);
  c = c * (1.0 - uA4.w * 0.3) + uA4.w * 0.12;

  c = colfx(uFx0, uFxOp.x, c);
  c = colfx(uFx1, uFxOp.y, c);
  c = colfx(uFx2, uFxOp.z, c);
  c = colfx(uFx3, uFxOp.w, c);
  c = colTrans(c);

  c *= 1.0 - uA4.y * smoothstep(0.25, 0.95, distance(vTexSamplingCoord, vec2(0.5))) * 1.1;
  c += (hash(vTexSamplingCoord * uRes + fract(uTime) * 89.0) - 0.5) * uA4.z * 0.35;
  float alphaF = inside * uOpacity * keyA * mkA;
  vec3 bg = vec3(0.0);
  if (uBgMode > 0.5 && uBgMode < 1.5) {
    bg = vec3(uBg_0, uBg_1, uBg_2);
  } else if (uBgMode > 1.5) {
    bg = texture2D(uBgTex, vTexSamplingCoord).rgb;
  }
  c = mix(bg, clamp(c, 0.0, 1.0), alphaF);
  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""
    }
}

/** Cache bitmap latar chroma key (foto), dikecilkan maksimal 1280 px. */
object BgBitmaps {
    private var key: String? = null
    private var bmp: android.graphics.Bitmap? = null

    @Synchronized
    fun load(uri: String): android.graphics.Bitmap? {
        if (uri == key && bmp != null) return bmp
        return try {
            val cr = com.motionstudio.pro.MotionApp.instance.contentResolver
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(android.net.Uri.parse(uri))?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (o.outWidth / sample > 1280) sample *= 2
            val o2 = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            val b = cr.openInputStream(android.net.Uri.parse(uri))?.use { android.graphics.BitmapFactory.decodeStream(it, null, o2) }
            key = uri; bmp = b; b
        } catch (_: Exception) { null }
    }
}
