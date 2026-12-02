package com.motionstudio.pro.data

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs

@Serializable
data class Adjust(
    val exposure: Float = 0f, val brightness: Float = 0f, val contrast: Float = 0f, val saturation: Float = 0f,
    val highlights: Float = 0f, val shadows: Float = 0f, val whites: Float = 0f, val blacks: Float = 0f,
    val temperature: Float = 0f, val tint: Float = 0f, val vibrance: Float = 0f, val hue: Float = 0f,
    val sharpness: Float = 0f, val vignette: Float = 0f, val grain: Float = 0f, val fade: Float = 0f,
)

@Serializable data class FilterRef(val id: String = "none", val intensity: Float = 1f)

@Serializable
data class FxSlot(
    val id: String, val type: String, val intensity: Float = 0.6f, val speed: Float = 1f, val size: Float = 0.5f,
    val opacity: Float = 1f, val startMs: Long = 0, val durationMs: Long = 0, // durasi 0 = seluruh klip
)

@Serializable
data class Transition(val type: String = "NONE", val durationMs: Long = 600, val intensity: Float = 1f, val dir: Int = 0)

@Serializable
data class Keyframe(
    val tMs: Long, val v: Float, val ease: String = "LINEAR",
    val bx1: Float = 0.25f, val by1: Float = 0.1f, val bx2: Float = 0.25f, val by2: Float = 1f,
)

@Serializable
data class ClipFx(
    val adjust: Adjust = Adjust(), val filter: FilterRef = FilterRef(),
    val effects: List<FxSlot> = emptyList(), val transition: Transition = Transition(),
    val posX: Float = 0f, val posY: Float = 0f, val scale: Float = 1f, val rotation: Float = 0f, val opacity: Float = 1f,
    val keys: Map<String, List<Keyframe>> = emptyMap(),
    val chroma: ChromaKey = ChromaKey(), val mask: MaskSpec = MaskSpec(),
)

data class EffectDef(val type: String, val label: String, val cat: String, val glId: Int)
data class FilterDef(
    val id: String, val name: String, val cat: String,
    val sat: Float = 0f, val con: Float = 0f, val fade: Float = 0f, val temp: Float = 0f, val tint: Float = 0f,
    val vib: Float = 0f, val sharp: Float = 0f, val vig: Float = 0f, val grain: Float = 0f, val mono: Float = 0f,
    val shadow: FloatArray = floatArrayOf(0f, 0f, 0f), val high: FloatArray = floatArrayOf(0f, 0f, 0f), val exp: Float = 0f,
)
data class TransitionDef(val type: String, val label: String, val glId: Int)
data class ParamDef(val key: String, val label: String, val min: Float, val max: Float, val def: Float)

object Fx {
    val effects = listOf(
        EffectDef("GLITCH", "Glitch", "Glitch", 1), EffectDef("RGB_SPLIT", "RGB Split", "Glitch", 2),
        EffectDef("CHROMATIC", "Chromatic", "Glitch", 3), EffectDef("DIGITAL", "Digital Distortion", "Glitch", 4),
        EffectDef("VHS", "VHS", "Retro", 5), EffectDef("GRAIN", "Film Grain", "Retro", 6), EffectDef("VINTAGE", "Vintage Camera", "Retro", 25),
        EffectDef("NEON", "Neon Glow", "Cahaya", 7), EffectDef("LEAK", "Light Leak", "Cahaya", 8),
        EffectDef("DIR_BLUR", "Motion Blur", "Blur", 9), EffectDef("ZOOM_BLUR", "Zoom Blur", "Blur", 10), EffectDef("RADIAL_BLUR", "Radial Blur", "Blur", 11),
        EffectDef("SHAKE", "Shake", "Gerak", 12), EffectDef("VIBRATE", "Camera Vibration", "Gerak", 13),
        EffectDef("WAVE", "Wave", "Gerak", 14), EffectDef("BULGE", "Distortion", "Gerak", 15),
        EffectDef("PIXELATE", "Pixelate", "Pixel", 16), EffectDef("MOSAIC", "Mosaic", "Pixel", 17),
        EffectDef("HALFTONE", "Halftone", "Pixel", 18), EffectDef("POSTERIZE", "Posterize", "Pixel", 19),
        EffectDef("SNOW", "Salju", "Partikel", 20), EffectDef("RAIN", "Hujan", "Partikel", 21), EffectDef("SPARKLE", "Sparkle", "Partikel", 22),
        EffectDef("PULSE", "3D Zoom", "3D", 23), EffectDef("PERSP", "Perspektif", "3D", 24),
    )
    val effectCats = effects.map { it.cat }.distinct()
    fun effectDef(type: String) = effects.firstOrNull { it.type == type }

    private fun sh(r: Float, g: Float, b: Float) = floatArrayOf(r, g, b)
    val filters = listOf(
        FilterDef("tealorange", "Teal & Orange", "Cinematic", sat = 0.12f, con = 0.15f, shadow = sh(-0.05f, 0.03f, 0.07f), high = sh(0.08f, 0.03f, -0.06f)),
        FilterDef("blockbuster", "Blockbuster", "Cinematic", sat = -0.05f, con = 0.28f, vig = 0.2f, shadow = sh(-0.04f, 0.02f, 0.06f), high = sh(0.06f, 0.02f, -0.04f)),
        FilterDef("filmlook", "Film Look", "Cinematic", sat = -0.1f, con = 0.1f, fade = 0.15f, grain = 0.2f, vig = 0.15f),
        FilterDef("moody", "Moody", "Cinematic", exp = -0.2f, sat = -0.2f, con = 0.2f, vig = 0.3f, shadow = sh(-0.02f, 0.01f, 0.06f)),
        FilterDef("retro", "Retro", "Vintage", temp = 0.2f, fade = 0.3f, sat = -0.15f, vig = 0.3f),
        FilterDef("analog70", "Analog 70s", "Vintage", temp = 0.3f, tint = 0.1f, fade = 0.25f, grain = 0.3f, con = -0.1f),
        FilterDef("vhslook", "VHS Look", "Vintage", sat = 0.1f, fade = 0.2f, grain = 0.25f, con = -0.05f, tint = -0.1f),
        FilterDef("sepia", "Sepia", "Vintage", mono = 1f, fade = 0.1f, shadow = sh(0.04f, 0.02f, -0.02f), high = sh(0.1f, 0.05f, -0.05f)),
        FilterDef("bw", "Black & White", "B&W", mono = 1f),
        FilterDef("bwhigh", "High Contrast B&W", "B&W", mono = 1f, con = 0.4f),
        FilterDef("noir", "Noir", "B&W", mono = 1f, con = 0.5f, exp = -0.15f, vig = 0.5f),
        FilterDef("monocool", "Monochrome Cool", "B&W", mono = 1f, con = 0.1f, shadow = sh(-0.02f, 0f, 0.05f), high = sh(-0.02f, 0.01f, 0.06f)),
        FilterDef("warm", "Warm", "Warm/Cool", temp = 0.35f),
        FilterDef("cool", "Cool", "Warm/Cool", temp = -0.35f),
        FilterDef("golden", "Golden Hour", "Warm/Cool", temp = 0.4f, sat = 0.15f, con = 0.05f, high = sh(0.08f, 0.04f, -0.04f)),
        FilterDef("sunset", "Sunset", "Warm/Cool", temp = 0.3f, tint = 0.15f, sat = 0.1f, shadow = sh(0.04f, -0.01f, 0.05f)),
        FilterDef("softskin", "Soft Skin", "Portrait", con = -0.1f, sat = -0.05f, exp = 0.1f, fade = 0.08f),
        FilterDef("natural", "Natural", "Portrait", sat = 0.05f, con = 0.05f, vib = 0.2f),
        FilterDef("glow", "Beauty Glow", "Portrait", exp = 0.12f, fade = 0.1f, temp = 0.1f, con = -0.05f),
        FilterDef("portraitpop", "Portrait Pop", "Portrait", con = 0.15f, vib = 0.25f),
        FilterDef("landscape", "Landscape", "Alam & Sosmed", vib = 0.4f, con = 0.15f, sat = 0.15f, sharp = 0.3f),
        FilterDef("travel", "Travel", "Alam & Sosmed", sat = 0.2f, temp = 0.1f, con = 0.1f),
        FilterDef("food", "Food", "Alam & Sosmed", temp = 0.15f, sat = 0.25f, con = 0.1f, exp = 0.05f),
        FilterDef("socialpop", "Social Pop", "Alam & Sosmed", sat = 0.35f, con = 0.2f, sharp = 0.2f),
        FilterDef("clean", "Clean Bright", "Alam & Sosmed", exp = 0.15f, sat = 0.1f, con = 0.05f),
        FilterDef("kodakgold", "Kodak Gold", "Film Stock", temp = 0.25f, fade = 0.1f, grain = 0.25f, sat = 0.1f, high = sh(0.07f, 0.03f, -0.04f)),
        FilterDef("portra", "Portra", "Film Stock", con = -0.05f, sat = -0.05f, fade = 0.12f, temp = 0.1f, grain = 0.15f),
        FilterDef("velvia", "Fuji Velvia", "Film Stock", sat = 0.45f, con = 0.25f, grain = 0.1f),
        FilterDef("pro400h", "Fuji Pro 400H", "Film Stock", temp = -0.1f, tint = -0.1f, fade = 0.15f, grain = 0.15f, sat = -0.05f),
        FilterDef("ilford", "Ilford B&W", "Film Stock", mono = 1f, grain = 0.35f, con = 0.2f),
        FilterDef("cinestill", "CineStill 800T", "Film Stock", temp = -0.15f, grain = 0.2f, shadow = sh(-0.04f, 0.02f, 0.06f), high = sh(0.07f, 0.0f, -0.03f)),
    )
    val filterCats = filters.map { it.cat }.distinct()
    fun filterDef(id: String) = filters.firstOrNull { it.id == id }

    val transitions = listOf(
        TransitionDef("FADE_BLACK", "Dip to Black", 1), TransitionDef("FADE_WHITE", "Dip to White", 2), TransitionDef("FLASH", "Flash", 3),
        TransitionDef("ZOOM_IN", "Zoom In", 4), TransitionDef("ZOOM_OUT", "Zoom Out", 5), TransitionDef("ZOOM_BLUR", "Zoom Blur", 6),
        TransitionDef("SLIDE", "Slide / Push", 7), TransitionDef("SPIN", "Spin", 8), TransitionDef("FLIP", "Flip", 9),
        TransitionDef("BLUR", "Blur", 10), TransitionDef("GLITCH", "Glitch", 11), TransitionDef("RGB_SPLIT", "RGB Split", 12),
        TransitionDef("PIXELATE", "Pixelate", 13), TransitionDef("DISTORT", "Distortion", 14),
        TransitionDef("LEAK", "Light Leak", 15), TransitionDef("BURN", "Film Burn", 16),
    )
    fun transitionDef(type: String) = transitions.firstOrNull { it.type == type }

    val baseParams = listOf(
        ParamDef("posX", "Posisi X", -1f, 1f, 0f), ParamDef("posY", "Posisi Y", -1f, 1f, 0f),
        ParamDef("scale", "Skala", 0.1f, 4f, 1f), ParamDef("rotation", "Rotasi", -180f, 180f, 0f),
        ParamDef("opacity", "Opacity", 0f, 1f, 1f), ParamDef("brightness", "Brightness", -1f, 1f, 0f),
        ParamDef("contrast", "Contrast", -1f, 1f, 0f), ParamDef("saturation", "Saturation", -1f, 1f, 0f),
        ParamDef("filter", "Intensitas filter", 0f, 1f, 1f),
        ParamDef("maskX", "Mask X", 0f, 1f, 0.5f), ParamDef("maskY", "Mask Y", 0f, 1f, 0.5f), ParamDef("maskScale", "Mask ukuran", 0.1f, 3f, 1f),
    )
}

fun ClipFx.staticValue(key: String): Float = when (key) {
    "posX" -> posX; "posY" -> posY; "scale" -> scale; "rotation" -> rotation; "opacity" -> opacity
    "brightness" -> adjust.brightness; "contrast" -> adjust.contrast; "saturation" -> adjust.saturation
    "filter" -> filter.intensity
    "maskX" -> mask.cx; "maskY" -> mask.cy; "maskScale" -> 1f
    else -> effects.firstOrNull { "fx:${it.id}" == key }?.intensity ?: 0f
}

fun ClipFx.withStatic(key: String, v: Float): ClipFx = when (key) {
    "posX" -> copy(posX = v); "posY" -> copy(posY = v); "scale" -> copy(scale = v); "rotation" -> copy(rotation = v)
    "opacity" -> copy(opacity = v); "brightness" -> copy(adjust = adjust.copy(brightness = v))
    "contrast" -> copy(adjust = adjust.copy(contrast = v)); "saturation" -> copy(adjust = adjust.copy(saturation = v))
    "filter" -> copy(filter = filter.copy(intensity = v))
    "maskX" -> copy(mask = mask.copy(cx = v)); "maskY" -> copy(mask = mask.copy(cy = v)); "maskScale" -> this
    else -> copy(effects = effects.map { if ("fx:${it.id}" == key) it.copy(intensity = v) else it })
}

fun bezierEase(x: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
    var lo = 0f; var hi = 1f
    repeat(20) {
        val t = (lo + hi) / 2
        val bx = 3 * (1 - t) * (1 - t) * t * x1 + 3 * (1 - t) * t * t * x2 + t * t * t
        if (bx < x) lo = t else hi = t
    }
    val t = (lo + hi) / 2
    return 3 * (1 - t) * (1 - t) * t * y1 + 3 * (1 - t) * t * t * y2 + t * t * t
}

fun easeValue(k: Keyframe, f: Float): Float = when (k.ease) {
    "IN" -> f * f
    "OUT" -> 1 - (1 - f) * (1 - f)
    "INOUT" -> if (f < 0.5f) 2 * f * f else 1 - 2 * (1 - f) * (1 - f)
    "BEZIER" -> bezierEase(f, k.bx1, k.by1, k.bx2, k.by2)
    else -> f
}

fun evalKeys(keys: List<Keyframe>?, tMs: Long, def: Float): Float {
    if (keys.isNullOrEmpty()) return def
    if (tMs <= keys.first().tMs) return keys.first().v
    if (tMs >= keys.last().tMs) return keys.last().v
    for (i in 0 until keys.size - 1) {
        val a = keys[i]; val b = keys[i + 1]
        if (tMs >= a.tMs && tMs < b.tMs) {
            val f = (tMs - a.tMs).toFloat() / (b.tMs - a.tMs).coerceAtLeast(1)
            return a.v + (b.v - a.v) * easeValue(a, f)
        }
    }
    return keys.last().v
}

class FrameUniforms {
    var time = 0f
    val xf = floatArrayOf(0f, 0f, 1f, 0f)
    var opacity = 1f
    val a1 = FloatArray(4); val a2 = FloatArray(4); val a3 = FloatArray(4); val a4 = FloatArray(4)
    val shadow = FloatArray(3); val high = FloatArray(3)
    var mono = 0f
    val fx = Array(4) { FloatArray(4) }
    val fxOp = floatArrayOf(1f, 1f, 1f, 1f)
    val tr = FloatArray(4)
    var trAxis = 0f
    var keyOn = 0f
    val key = FloatArray(3); val keyP = FloatArray(4)
    var bgMode = 0f; val bg = FloatArray(3); var bgUri: String? = null
    val mk = FloatArray(4); val mkS = FloatArray(4); val mkO = FloatArray(3)
    val poly = FloatArray(16)
}

object FxResolver {
    fun needsShader(clips: List<Clip>, i: Int): Boolean {
        val f = clips[i].fx
        if (f.copy(transition = Transition()) != ClipFx()) return true
        if (i < clips.lastIndex && f.transition.type != "NONE") return true
        if (i > 0 && clips[i - 1].fx.transition.type != "NONE") return true
        return false
    }

    /** Index klip, waktu lokal, dan waktu mulai klip untuk waktu proyek tertentu. */
    fun locate(clips: List<Clip>, ms: Long): Triple<Int, Long, Long>? {
        if (clips.isEmpty()) return null
        var start = 0L
        for ((i, c) in clips.withIndex()) {
            if (ms < start + c.durationMs || i == clips.lastIndex) return Triple(i, (ms - start).coerceIn(0, c.durationMs), start)
            start += c.durationMs
        }
        return null
    }

    fun resolve(clips: List<Clip>, idx: Int, localMs: Long, startMs: Long, enabled: Boolean = true): FrameUniforms {
        val u = FrameUniforms()
        u.time = (startMs + localMs) / 1000f
        if (!enabled) return u
        val c = clips[idx]; val fx = c.fx
        fun p(key: String, def: Float) = evalKeys(fx.keys[key], localMs, def)

        u.xf[0] = p("posX", fx.posX); u.xf[1] = p("posY", fx.posY)
        u.xf[2] = p("scale", fx.scale); u.xf[3] = (p("rotation", fx.rotation) * PI / 180.0).toFloat()
        u.opacity = p("opacity", fx.opacity)

        val a = fx.adjust
        val fd = Fx.filterDef(fx.filter.id)
        val k = if (fd != null) p("filter", fx.filter.intensity) else 0f
        u.a1[0] = a.exposure + (fd?.exp ?: 0f) * k
        u.a1[1] = p("brightness", a.brightness)
        u.a1[2] = p("contrast", a.contrast) + (fd?.con ?: 0f) * k
        u.a1[3] = p("saturation", a.saturation) + (fd?.sat ?: 0f) * k
        u.a2[0] = a.highlights; u.a2[1] = a.shadows; u.a2[2] = a.whites; u.a2[3] = a.blacks
        u.a3[0] = a.temperature + (fd?.temp ?: 0f) * k; u.a3[1] = a.tint + (fd?.tint ?: 0f) * k
        u.a3[2] = a.vibrance + (fd?.vib ?: 0f) * k; u.a3[3] = a.hue
        u.a4[0] = a.sharpness + (fd?.sharp ?: 0f) * k; u.a4[1] = a.vignette + (fd?.vig ?: 0f) * k
        u.a4[2] = a.grain + (fd?.grain ?: 0f) * k; u.a4[3] = a.fade + (fd?.fade ?: 0f) * k
        if (fd != null) for (j in 0..2) { u.shadow[j] = fd.shadow[j] * k; u.high[j] = fd.high[j] * k }
        u.mono = (fd?.mono ?: 0f) * k

        val ck = fx.chroma
        if (ck.on) {
            u.keyOn = 1f
            u.key[0] = ((ck.color shr 16) and 0xFF) / 255f; u.key[1] = ((ck.color shr 8) and 0xFF) / 255f; u.key[2] = (ck.color and 0xFF) / 255f
            u.keyP[0] = ck.tolerance; u.keyP[1] = ck.softness; u.keyP[2] = ck.spill; u.keyP[3] = ck.strength
            u.bgMode = ck.bgMode.toFloat()
            u.bg[0] = ((ck.bgColor shr 16) and 0xFF) / 255f; u.bg[1] = ((ck.bgColor shr 8) and 0xFF) / 255f; u.bg[2] = (ck.bgColor and 0xFF) / 255f
            u.bgUri = if (ck.bgMode == 2) ck.bgUri else null
        }
        val mk = fx.mask
        if (mk.type > 0) {
            val ms = p("maskScale", 1f)
            u.mk[0] = mk.type.toFloat(); u.mk[1] = p("maskX", mk.cx); u.mk[2] = p("maskY", mk.cy); u.mk[3] = (mk.rot * PI / 180.0).toFloat()
            u.mkS[0] = mk.w * ms; u.mkS[1] = mk.h * ms; u.mkS[2] = mk.feather; u.mkS[3] = mk.expand
            u.mkO[0] = mk.opacity; u.mkO[1] = if (mk.invert) 1f else 0f
            val n = (mk.poly.size / 2).coerceIn(0, 8); u.mkO[2] = n.toFloat()
            for (j in 0 until n * 2) u.poly[j] = mk.poly[j]
        }

        for ((i, s) in fx.effects.take(4).withIndex()) {
            val def = Fx.effectDef(s.type) ?: continue
            val active = s.durationMs <= 0 || (localMs >= s.startMs && localMs < s.startMs + s.durationMs)
            u.fx[i][0] = def.glId.toFloat()
            u.fx[i][1] = if (active) p("fx:${s.id}", s.intensity) else 0f
            u.fx[i][2] = s.speed; u.fx[i][3] = s.size
            u.fxOp[i] = s.opacity
        }

        // transisi: keluar (akhir klip ini) dan masuk (awal klip ini dari transisi klip sebelumnya)
        var best = 0f
        fun setTr(t: Transition, progress: Float, side: Float) {
            val def = Fx.transitionDef(t.type) ?: return
            if (progress <= best) return
            best = progress
            val dirSign = if (t.dir == 1 || t.dir == 3) -1f else 1f
            u.tr[0] = def.glId.toFloat(); u.tr[1] = progress * progress * (3 - 2 * progress)
            u.tr[2] = side * dirSign; u.tr[3] = t.intensity
            u.trAxis = if (t.dir >= 2) 1f else 0f
        }
        if (idx < clips.lastIndex && fx.transition.type != "NONE") {
            val half = (fx.transition.durationMs / 2).coerceAtMost(c.durationMs).coerceAtLeast(1)
            val tail = c.durationMs - half
            if (localMs > tail) setTr(fx.transition, ((localMs - tail).toFloat() / half).coerceIn(0f, 1f), 1f)
        }
        if (idx > 0 && clips[idx - 1].fx.transition.type != "NONE") {
            val t = clips[idx - 1].fx.transition
            val half = (t.durationMs / 2).coerceAtMost(c.durationMs).coerceAtLeast(1)
            if (localMs < half) setTr(t, (1f - localMs.toFloat() / half).coerceIn(0f, 1f), -1f)
        }
        return u
    }
}
