package com.motionstudio.pro.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PointF
import android.media.FaceDetector
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.motionstudio.pro.data.Clip
import com.motionstudio.pro.data.ClipType
import kotlin.math.abs

/** Analisis video di CPU: sampling frame kecil lalu block matching. Dipanggil dari thread IO. */
object Analyzer {
    class Frames(val w: Int, val h: Int, val srcMs: LongArray, val gray: List<ByteArray>)

    private fun toGray(b: Bitmap): ByteArray {
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return ByteArray(px.size) { i -> val c = px[i]; ((((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8).toByte() }
    }

    /** Ambil frame berskala kecil tiap [stepMs] (waktu sumber) dari klip video. */
    fun sample(ctx: Context, c: Clip, stepMs: Long, onProgress: (Float) -> Unit, cancelled: () -> Boolean, targetW: Int = 160): Frames? {
        if (c.type != ClipType.VIDEO) return null
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, Uri.parse(c.uri))
            val w = targetW
            val h = ((w * c.height.toFloat() / c.width.coerceAtLeast(1)).toInt() / 2 * 2).coerceAtLeast(16)
            val span = c.outMs - c.inMs
            val n = (span / stepMs).toInt().coerceIn(2, 1500)
            val times = LongArray(n) { it * span / (n - 1) }
            val gray = ArrayList<ByteArray>(n)
            for (i in 0 until n) {
                if (cancelled()) return null
                val bmp = r.getScaledFrameAtTime((c.inMs + times[i]) * 1000, MediaMetadataRetriever.OPTION_CLOSEST, w, h)
                    ?: if (gray.isNotEmpty()) null else return null
                gray += if (bmp != null) { val g = toGray(Bitmap.createScaledBitmap(bmp, w, h, true)); g } else gray.last()
                onProgress((i + 1f) / n)
            }
            return Frames(w, h, times, gray)
        } catch (_: Exception) { return null } finally { try { r.release() } catch (_: Exception) {} }
    }

    /** Lacak satu titik (koordinat 0..1) dari frame [from] ke akhir. Hasil: posisi per indeks frame. */
    fun track(f: Frames, seedX: Float, seedY: Float, from: Int): Array<FloatArray> {
        val out = Array(f.gray.size) { floatArrayOf(seedX, seedY) }
        val half = 7; val search = 10
        var cx = seedX * f.w; var cy = seedY * f.h
        for (k in from + 1 until f.gray.size) {
            val prev = f.gray[k - 1]; val cur = f.gray[k]
            val px = cx.toInt().coerceIn(half + search, f.w - half - search - 1)
            val py = cy.toInt().coerceIn(half + search, f.h - half - search - 1)
            var best = Long.MAX_VALUE; var bdx = 0; var bdy = 0
            for (dy in -search..search) for (dx in -search..search) {
                var sad = 0L
                for (y in -half..half) {
                    val a = (py + y) * f.w + px; val b = (py + y + dy) * f.w + px + dx
                    for (x in -half..half) sad += abs((prev[a + x].toInt() and 0xFF) - (cur[b + x].toInt() and 0xFF))
                }
                if (sad < best) { best = sad; bdx = dx; bdy = dy }
            }
            cx = (cx + bdx).coerceIn(0f, f.w - 1f); cy = (cy + bdy).coerceIn(0f, f.h - 1f)
            out[k] = floatArrayOf(cx / f.w, cy / f.h)
        }
        for (k in 0 until from) out[k] = out[from]
        return out
    }

    /** Deteksi wajah pertama (FaceDetector bawaan Android). Koordinat 0..1 atau null. */
    fun detectFace(ctx: Context, c: Clip, srcOffMs: Long): Pair<Float, Float>? {
        if (c.type != ClipType.VIDEO) return null
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, Uri.parse(c.uri))
            val w = 320; val h = ((w * c.height.toFloat() / c.width.coerceAtLeast(1)).toInt() / 2 * 2).coerceAtLeast(16)
            val b = r.getScaledFrameAtTime((c.inMs + srcOffMs) * 1000, MediaMetadataRetriever.OPTION_CLOSEST, w, h) ?: return null
            val b565 = Bitmap.createScaledBitmap(b, w, h, true).copy(Bitmap.Config.RGB_565, false) ?: return null
            val faces = arrayOfNulls<FaceDetector.Face>(1)
            val n = FaceDetector(w, h, 1).findFaces(b565, faces)
            if (n <= 0 || faces[0] == null) return null
            val p = PointF(); faces[0]!!.getMidPoint(p)
            return (p.x / w) to (p.y / h)
        } catch (_: Exception) { return null } finally { try { r.release() } catch (_: Exception) {} }
    }

    /** Titik potong adegan (offset sumber ms) berdasarkan beda histogram luma antar-frame. */
    fun scenes(f: Frames, threshold: Float): List<Long> {
        fun hist(g: ByteArray): FloatArray { val h = FloatArray(32); for (v in g) h[(v.toInt() and 0xFF) shr 3]++; for (i in h.indices) h[i] /= g.size; return h }
        val hs = f.gray.map { hist(it) }
        val cuts = ArrayList<Long>()
        for (i in 1 until hs.size) {
            var d = 0f; for (j in 0 until 32) d += abs(hs[i][j] - hs[i - 1][j])
            if (d * 0.5f > threshold && (cuts.isEmpty() || f.srcMs[i] - cuts.last() > 600)) cuts += f.srcMs[i]
        }
        return cuts
    }

    /** Perkiraan translasi (px) tiap pasangan frame berurutan; indeks 0 = (0,0). */
    fun motion(f: Frames): Array<FloatArray> {
        val out = Array(f.gray.size) { floatArrayOf(0f, 0f) }
        val m = 6; val mx = f.w / 8; val my = f.h / 8
        for (k in 1 until f.gray.size) {
            val prev = f.gray[k - 1]; val cur = f.gray[k]
            var best = Long.MAX_VALUE; var bdx = 0; var bdy = 0
            for (dy in -m..m) for (dx in -m..m) {
                var sad = 0L
                var y = my
                while (y < f.h - my) {
                    var x = mx
                    while (x < f.w - mx) {
                        sad += abs((prev[y * f.w + x].toInt() and 0xFF) - (cur[(y + dy) * f.w + x + dx].toInt() and 0xFF)); x += 2
                    }
                    y += 2
                }
                if (sad < best) { best = sad; bdx = dx; bdy = dy }
            }
            // cur(x+d) ~ prev(x) => isi frame bergeser sebesar +d
            out[k] = floatArrayOf(bdx.toFloat(), bdy.toFloat())
        }
        return out
    }

    /** Titik minat horizontal (0..1) per frame: pusat massa gerak, atau detail (gradien) bila nyaris diam. */
    fun interestX(f: Frames): FloatArray {
        val xs = FloatArray(f.gray.size) { 0.5f }
        for (k in 1 until f.gray.size) {
            val prev = f.gray[k - 1]; val cur = f.gray[k]
            val col = FloatArray(f.w); val colG = FloatArray(f.w - 1)
            for (y in 0 until f.h) for (x in 0 until f.w - 1) {
                val i = y * f.w + x
                col[x] += abs((cur[i].toInt() and 0xFF) - (prev[i].toInt() and 0xFF)).toFloat()
                colG[x] += abs((cur[i + 1].toInt() and 0xFF) - (cur[i].toInt() and 0xFF)).toFloat()
            }
            val tm = col.sum(); val src = if (tm > f.w * f.h * 1.5f) col else colG
            val tot = src.sum()
            if (tot > 1f) { var s = 0.0; for (x in src.indices) s += x * src[x].toDouble(); xs[k] = (s / tot / f.w).toFloat() }
            else xs[k] = xs[k - 1]
        }
        xs[0] = xs.getOrElse(1) { 0.5f }
        return xs
    }

    fun smooth(v: FloatArray, win: Int): FloatArray {
        val out = FloatArray(v.size)
        for (i in v.indices) {
            var s = 0f; var n = 0
            for (j in (i - win / 2)..(i + win / 2)) if (j in v.indices) { s += v[j]; n++ }
            out[i] = s / n
        }
        return out
    }

    /** Frame resolusi penuh di waktu sumber tertentu (untuk freeze frame). */
    fun fullFrame(ctx: Context, c: Clip, srcOffMs: Long): Bitmap? {
        val r = MediaMetadataRetriever()
        try { r.setDataSource(ctx, Uri.parse(c.uri)); return r.getFrameAtTime((c.inMs + srcOffMs) * 1000, MediaMetadataRetriever.OPTION_CLOSEST) }
        catch (_: Exception) { return null } finally { try { r.release() } catch (_: Exception) {} }
    }

    /** Warna rata-rata area 5x5 di titik (0..1) pada frame sumber; untuk color picker chroma key. */
    fun colorAt(ctx: Context, c: Clip, srcOffMs: Long, fx: Float, fy: Float): Int? {
        val bmp: Bitmap? = if (c.type == ClipType.IMAGE) {
            try { ctx.contentResolver.openInputStream(Uri.parse(c.uri))?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 }) } } catch (_: Exception) { null }
        } else {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, Uri.parse(c.uri))
                val w = 320; val h = ((w * c.height.toFloat() / c.width.coerceAtLeast(1)).toInt()).coerceAtLeast(16)
                r.getScaledFrameAtTime((c.inMs + srcOffMs) * 1000, MediaMetadataRetriever.OPTION_CLOSEST, w, h)
            } catch (_: Exception) { null } finally { try { r.release() } catch (_: Exception) {} }
        }
        bmp ?: return null
        val cx = (fx * bmp.width).toInt().coerceIn(2, bmp.width - 3); val cy = (fy * bmp.height).toInt().coerceIn(2, bmp.height - 3)
        var r = 0; var g = 0; var b = 0
        for (y in -2..2) for (x in -2..2) { val p = bmp.getPixel(cx + x, cy + y); r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF }
        return (0xFF shl 24) or ((r / 25) shl 16) or ((g / 25) shl 8) or (b / 25)
    }
}
