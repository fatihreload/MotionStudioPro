package com.motionstudio.pro.data

import kotlinx.serialization.Serializable

/** Chroma key: warna yang dihilangkan + latar pengganti (0 = hitam, 1 = warna, 2 = foto). */
@Serializable
data class ChromaKey(
    val on: Boolean = false, val color: Int = 0xFF00B140.toInt(),
    val tolerance: Float = 0.25f, val softness: Float = 0.12f, val spill: Float = 0.5f, val strength: Float = 1f,
    val bgMode: Int = 0, val bgColor: Int = 0xFF101018.toInt(), val bgUri: String? = null,
)

/** Mask: 0 tanpa, 1 persegi, 2 lingkaran, 3 linear, 4 custom (poligon 4–8 titik, koordinat x,y berurutan). */
@Serializable
data class MaskSpec(
    val type: Int = 0, val cx: Float = 0.5f, val cy: Float = 0.5f, val w: Float = 0.5f, val h: Float = 0.5f,
    val rot: Float = 0f, val feather: Float = 0.1f, val expand: Float = 0f, val opacity: Float = 1f, val invert: Boolean = false,
    val poly: List<Float> = listOf(0.3f, 0.3f, 0.7f, 0.3f, 0.7f, 0.7f, 0.3f, 0.7f),
)

@Serializable data class SpeedPt(val t: Float, val s: Float)

/** Titik hasil tracking: waktu lokal klip (ms, domain output) dan posisi relatif terhadap frame sumber (0..1). */
@Serializable data class TrackPt(val tMs: Long, val x: Float, val y: Float, val manual: Boolean = false)

@Serializable
data class MotionTrack(val id: String, val name: String, val clipId: String, val pts: List<TrackPt> = emptyList())

/** Matematika kecepatan klip: konstan 0.1x–10x atau kurva (ramp) yang didekati 24 segmen konstan. */
object Spd {
    class Seg(val a: Long, val b: Long, val speed: Float) // a,b = offset sumber dari inMs

    fun spanOf(c: Clip) = (c.outMs - c.inMs).coerceAtLeast(1)

    fun segs(c: Clip): List<Seg> {
        val span = spanOf(c)
        if (c.type == ClipType.IMAGE) return listOf(Seg(0, span, 1f))
        if (c.ramp.size < 2) return listOf(Seg(0, span, c.speed.coerceIn(0.1f, 10f)))
        val pts = c.ramp.sortedBy { it.t }
        fun at(t: Float): Float {
            if (t <= pts.first().t) return pts.first().s
            if (t >= pts.last().t) return pts.last().s
            val i = pts.indexOfLast { it.t <= t }
            val a = pts[i]; val b = pts[i + 1]
            val f = ((t - a.t) / (b.t - a.t).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
            return if (c.rampSmooth) a.s + (b.s - a.s) * (f * f * (3 - 2 * f)) else a.s
        }
        val n = 24
        return (0 until n).map { k ->
            val f0 = k / n.toFloat(); val f1 = (k + 1) / n.toFloat()
            Seg((f0 * span).toLong(), (f1 * span).toLong().coerceAtLeast((f0 * span).toLong() + 1), at((f0 + f1) / 2).coerceIn(0.1f, 10f))
        }
    }

    fun isNormal(c: Clip) = c.type == ClipType.IMAGE || (c.ramp.size < 2 && c.speed == 1f)

    fun outDuration(c: Clip): Long {
        if (c.ramp.size < 2) return (spanOf(c) / (if (c.type == ClipType.IMAGE) 1f else c.speed.coerceIn(0.1f, 10f))).toLong().coerceAtLeast(1)
        return segs(c).sumOf { ((it.b - it.a) / it.speed).toDouble() }.toLong().coerceAtLeast(1)
    }

    /** Offset sumber (ms dari inMs) -> offset output (ms dari awal klip). */
    fun srcToOut(c: Clip, src: Long): Long {
        if (isNormal(c)) return src
        var acc = 0.0
        for (s in segs(c)) {
            if (src >= s.b) acc += (s.b - s.a) / s.speed
            else { if (src > s.a) acc += (src - s.a) / s.speed; break }
        }
        return acc.toLong()
    }

    /** Offset output (ms dari awal klip) -> offset sumber (ms dari inMs). */
    fun outToSrc(c: Clip, out: Long): Long {
        if (isNormal(c)) return out
        var rem = out.toDouble()
        for (s in segs(c)) {
            val d = (s.b - s.a) / s.speed
            if (rem <= d) return (s.a + rem * s.speed).toLong()
            rem -= d
        }
        return spanOf(c)
    }

    fun speedAtSrc(c: Clip, src: Long): Float {
        if (c.type == ClipType.IMAGE) return 1f
        if (c.ramp.size < 2) return c.speed.coerceIn(0.1f, 10f)
        return segs(c).firstOrNull { src < it.b }?.speed ?: segs(c).last().speed
    }

    /** Sampel ulang kurva ramp untuk rentang sumber baru [newIn, newOut] (dipakai saat trim/split). */
    fun subRamp(c: Clip, newIn: Long, newOut: Long): List<SpeedPt> {
        if (c.ramp.size < 2) return emptyList()
        val oldSpan = spanOf(c).toFloat(); val newSpan = (newOut - newIn).coerceAtLeast(1).toFloat()
        return (0..8).map { k ->
            val f = k / 8f
            val src = (newIn - c.inMs + f * newSpan).coerceIn(0f, oldSpan)
            SpeedPt(f, speedAtSrc(c, src.toLong()))
        }
    }

    fun presets(): List<Pair<String, List<SpeedPt>>> = listOf(
        "Montage" to listOf(SpeedPt(0f, 1f), SpeedPt(0.25f, 2.5f), SpeedPt(0.5f, 0.5f), SpeedPt(0.75f, 2.5f), SpeedPt(1f, 1f)),
        "Hero" to listOf(SpeedPt(0f, 1f), SpeedPt(0.3f, 1f), SpeedPt(0.45f, 0.2f), SpeedPt(0.6f, 0.2f), SpeedPt(0.75f, 1f), SpeedPt(1f, 1f)),
        "Bullet" to listOf(SpeedPt(0f, 2f), SpeedPt(0.35f, 0.5f), SpeedPt(0.5f, 0.1f), SpeedPt(0.65f, 0.5f), SpeedPt(1f, 2f)),
        "Flash In" to listOf(SpeedPt(0f, 6f), SpeedPt(0.3f, 1f), SpeedPt(1f, 1f)),
        "Flash Out" to listOf(SpeedPt(0f, 1f), SpeedPt(0.7f, 1f), SpeedPt(1f, 6f)),
    )
}

object Tracking {
    /** Posisi track (koordinat frame sumber 0..1) pada waktu lokal klip, diinterpolasi linear. */
    fun at(tr: MotionTrack, localMs: Long): TrackPt? {
        val p = tr.pts
        if (p.isEmpty()) return null
        if (localMs <= p.first().tMs) return p.first()
        if (localMs >= p.last().tMs) return p.last()
        val i = p.indexOfLast { it.tMs <= localMs }
        val a = p[i]; val b = p[i + 1]
        val f = (localMs - a.tMs).toFloat() / (b.tMs - a.tMs).coerceAtLeast(1)
        return TrackPt(localMs, a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
    }

    /** Konversi koordinat frame sumber -> koordinat canvas (0..1) menurut mode fit/fill. */
    fun toCanvas(fx: Float, fy: Float, srcW: Int, srcH: Int, cv: CanvasSpec): Pair<Float, Float> {
        val fa = srcW.toFloat() / srcH.coerceAtLeast(1); val cr = cv.ratio
        var w: Float; var h: Float
        if (cv.fill) { if (fa >= cr) { h = 1f; w = fa / cr } else { w = 1f; h = cr / fa } }
        else { if (fa >= cr) { w = 1f; h = cr / fa } else { h = 1f; w = fa / cr } }
        return (0.5f + (fx - 0.5f) * w) to (0.5f + (fy - 0.5f) * h)
    }

    /** Kebalikan toCanvas. */
    fun toFrame(cx: Float, cy: Float, srcW: Int, srcH: Int, cv: CanvasSpec): Pair<Float, Float> {
        val fa = srcW.toFloat() / srcH.coerceAtLeast(1); val cr = cv.ratio
        var w: Float; var h: Float
        if (cv.fill) { if (fa >= cr) { h = 1f; w = fa / cr } else { w = 1f; h = cr / fa } }
        else { if (fa >= cr) { w = 1f; h = cr / fa } else { h = 1f; w = fa / cr } }
        return (0.5f + (cx - 0.5f) / w) to (0.5f + (cy - 0.5f) / h)
    }

    /** Terapkan posisi track pada teks yang menempel; dipakai preview dan ekspor. */
    fun resolveTexts(p: Project, items: List<TextClip>, t: Long): List<TextClip> {
        if (p.tracks.isEmpty() || items.none { it.trackId != null }) return items
        return items.map { tc ->
            val id = tc.trackId ?: return@map tc
            val tr = p.tracks.firstOrNull { it.id == id } ?: return@map tc
            var start = 0L; var clip: Clip? = null
            for (c in p.clips) { if (c.id == tr.clipId) { clip = c; break }; start += c.durationMs }
            val c = clip ?: return@map tc
            val pt = at(tr, (t - start).coerceIn(0, c.durationMs)) ?: return@map tc
            val (cx, cy) = toCanvas(pt.x, pt.y, c.width, c.height, p.canvas)
            tc.copy(x = (cx + tc.trackDx).coerceIn(-0.2f, 1.2f), y = (cy + tc.trackDy).coerceIn(-0.2f, 1.2f))
        }
    }
}
