package com.motionstudio.pro.editor

import android.app.Application
import android.graphics.Bitmap
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import com.motionstudio.pro.data.*
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun nid() = UUID.randomUUID().toString()
private fun EditorViewModel.proj(): Project? = state.value.project
private fun EditorViewModel.clipById(id: String): Clip? = proj()?.clips?.firstOrNull { it.id == id }
private fun EditorViewModel.app(): Application = getApplication()

fun EditorViewModel.commitClipField(id: String, f: (Clip) -> Clip) =
    mutate { p -> p.copy(clips = p.clips.map { if (it.id == id) f(it) else it }) }

/** Kecepatan konstan 0.1x–10x; menghapus kurva ramp. */
fun EditorViewModel.setSpeed(id: String, speed: Float) =
    commitClipField(id) { it.copy(speed = speed.coerceIn(0.1f, 10f), ramp = emptyList()) }

private fun EditorViewModel.runTask(name: String, block: suspend CoroutineScope.() -> Unit) {
    taskJob?.cancel()
    taskJob = viewModelScope.launch {
        task.value = name to 0f
        try { block() } finally { task.value = null }
    }
}

private suspend fun EditorViewModel.sampleFrames(c: Clip, stepMs: Long, label: String): Analyzer.Frames? =
    withContext(Dispatchers.IO) { Analyzer.sample(app(), c, stepMs, { task.value = label to it * 0.85f }, { !isActive }) }

// ------------------------------------------------------------------ Freeze frame
fun EditorViewModel.freezeFrame(durationMs: Long = 2000) {
    val st = state.value; val p = st.project ?: return
    var start = 0L; var idx = -1
    for ((i, c) in p.clips.withIndex()) { if (st.playheadMs >= start && st.playheadMs < start + c.durationMs) { idx = i; break }; start += c.durationMs }
    if (idx < 0) { msg("Geser playhead ke dalam klip video"); return }
    val c = p.clips[idx]
    if (c.type != ClipType.VIDEO) { msg("Freeze frame hanya untuk klip video"); return }
    val srcOff = Spd.outToSrc(c, st.playheadMs - start)
    viewModelScope.launch {
        task.value = "Freeze frame" to 0.3f
        val res = withContext(Dispatchers.IO) {
            val bmp = Analyzer.fullFrame(app(), c, srcOff) ?: return@withContext null
            val dir = File(app().filesDir, "freeze").apply { mkdirs() }
            val f = File(dir, "freeze_${System.currentTimeMillis()}.png")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Triple(f, bmp.width, bmp.height)
        }
        task.value = null
        if (res == null) { msg("Gagal mengambil frame"); return@launch }
        val cur = proj() ?: return@launch
        val i = cur.clips.indexOfFirst { it.id == c.id }
        if (i < 0) return@launch
        val cc = cur.clips[i]; val cut = cc.inMs + srcOff
        val freeze = Clip(nid(), res.first.toUri().toString(), ClipType.IMAGE, "Freeze frame", MediaImporter.IMAGE_MAX_MS,
            0, durationMs.coerceAtMost(MediaImporter.IMAGE_MAX_MS), res.second, res.third, res.first.length())
        val list: List<Clip> = when {
            cut - cc.inMs < 100 -> cur.clips.take(i) + freeze + cur.clips.drop(i)
            cc.outMs - cut < 100 -> cur.clips.take(i + 1) + freeze + cur.clips.drop(i + 1)
            else -> {
                val a = cc.copy(outMs = cut, ramp = Spd.subRamp(cc, cc.inMs, cut), fx = cc.fx.copy(transition = Transition()))
                val shift = a.durationMs
                val b = cc.copy(id = nid(), inMs = cut, ramp = Spd.subRamp(cc, cut, cc.outMs),
                    fx = cc.fx.copy(keys = cc.fx.keys.mapValues { (_, l) -> l.map { k -> k.copy(tMs = k.tMs - shift) } }))
                cur.clips.take(i) + a + freeze + b + cur.clips.drop(i + 1)
            }
        }
        mutate { it.copy(clips = list) }
        select(Sel(SelKind.CLIP, freeze.id))
        msg("Freeze frame ${durationMs / 1000f} dtk ditambahkan")
    }
}

// ------------------------------------------------------------------ Tracking
fun EditorViewModel.startTrack(clipId: String, seedX: Float, seedY: Float, localMs: Long) {
    val c = clipById(clipId) ?: return
    if (c.type != ClipType.VIDEO) { msg("Tracking hanya untuk klip video"); return }
    runTask("Tracking") {
        val frames = sampleFrames(c, 100, "Tracking")
        if (frames == null) { msg("Gagal membaca video"); return@runTask }
        val srcOff = Spd.outToSrc(c, localMs)
        var from = 0
        for (i in frames.srcMs.indices) if (frames.srcMs[i] <= srcOff) from = i
        val res = withContext(Dispatchers.Default) { Analyzer.track(frames, seedX, seedY, from) }
        val newPts = (from until frames.gray.size).map { k ->
            TrackPt(Spd.srcToOut(c, frames.srcMs[k]), res[k][0], res[k][1], manual = k == from)
        }
        mutate { p ->
            val ex = p.tracks.firstOrNull { it.clipId == clipId }
            val t0 = newPts.first().tMs
            val merged = (ex?.pts?.filter { it.tMs < t0 } ?: emptyList()) + newPts
            val tr = (ex ?: MotionTrack(nid(), "Track ${p.tracks.size + 1}", clipId)).copy(pts = merged)
            p.copy(tracks = p.tracks.filter { it.id != tr.id } + tr)
        }
        msg("Tracking selesai (${newPts.size} titik)")
    }
}

fun EditorViewModel.trackFace(clipId: String, localMs: Long) {
    val c = clipById(clipId) ?: return
    viewModelScope.launch {
        task.value = "Deteksi wajah" to 0.5f
        val pt = withContext(Dispatchers.IO) { Analyzer.detectFace(app(), c, Spd.outToSrc(c, localMs)) }
        task.value = null
        if (pt == null) msg("Wajah tidak terdeteksi di frame ini. Ketuk objek di preview untuk melacak manual.")
        else startTrack(clipId, pt.first, pt.second, localMs)
    }
}

fun EditorViewModel.attachText(textId: String, trackId: String?) = mutate { p ->
    p.copy(texts = p.texts.map { if (it.id == textId) it.copy(trackId = trackId, trackDx = 0f, trackDy = 0f) else it })
}

fun EditorViewModel.deleteTrack(trackId: String) = mutate { p ->
    p.copy(tracks = p.tracks.filter { it.id != trackId },
        texts = p.texts.map { if (it.trackId == trackId) it.copy(trackId = null) else it })
}

// ------------------------------------------------------------------ Deteksi adegan
fun EditorViewModel.detectScenes(clipId: String, threshold: Float) {
    val c = clipById(clipId) ?: return
    if (c.type != ClipType.VIDEO) { msg("Deteksi adegan hanya untuk klip video"); return }
    runTask("Deteksi adegan") {
        val frames = sampleFrames(c, 400, "Deteksi adegan")
        if (frames == null) { msg("Gagal membaca video"); return@runTask }
        val cuts = Analyzer.scenes(frames, threshold).filter { it > 150 && Spd.spanOf(c) - it > 150 }
        if (cuts.isEmpty()) { msg("Tidak ada pergantian adegan terdeteksi. Turunkan ambang untuk lebih sensitif."); return@runTask }
        val bounds = listOf(0L) + cuts + Spd.spanOf(c)
        mutate { p ->
            val i = p.clips.indexOfFirst { it.id == clipId }
            if (i < 0) p else {
                val pieces = (0 until bounds.size - 1).map { k ->
                    val a = bounds[k]; val b = bounds[k + 1]
                    val shift = Spd.srcToOut(c, a)
                    c.copy(
                        id = if (k == 0) c.id else nid(), inMs = c.inMs + a, outMs = c.inMs + b,
                        ramp = Spd.subRamp(c, c.inMs + a, c.inMs + b),
                        fx = c.fx.copy(
                            transition = if (k == bounds.size - 2) c.fx.transition else Transition(),
                            keys = if (k == 0) c.fx.keys else c.fx.keys.mapValues { (_, l) -> l.map { kf -> kf.copy(tMs = kf.tMs - shift) } },
                        ),
                    )
                }
                p.copy(clips = p.clips.take(i) + pieces + p.clips.drop(i + 1))
            }
        }
        msg("${cuts.size + 1} adegan terdeteksi dan dipotong")
    }
}

// ------------------------------------------------------------------ Stabilisasi
/** level 1 = ringan, 2 = sedang, 3 = kuat. Hasilnya keyframe posisi + zoom minimal agar tepi tidak terlihat. */
fun EditorViewModel.stabilize(clipId: String, level: Int) {
    val c = clipById(clipId) ?: return
    if (c.type != ClipType.VIDEO) { msg("Stabilisasi hanya untuk klip video"); return }
    runTask("Stabilisasi") {
        val frames = sampleFrames(c, 100, "Stabilisasi")
        if (frames == null) { msg("Gagal membaca video"); return@runTask }
        val n = frames.gray.size
        val mot = withContext(Dispatchers.Default) { Analyzer.motion(frames) }
        val px = FloatArray(n); val py = FloatArray(n)
        for (k in 1 until n) { px[k] = px[k - 1] + mot[k][0]; py[k] = py[k - 1] + mot[k][1] }
        val win = when (level) { 1 -> 5; 2 -> 11; else -> 21 }
        val sx = Analyzer.smooth(px, win); val sy = Analyzer.smooth(py, win)
        val cap = when (level) { 1 -> 1.06f; 2 -> 1.12f; else -> 1.2f }
        val cx = FloatArray(n) { (sx[it] - px[it]) / frames.w }
        val cy = FloatArray(n) { -(sy[it] - py[it]) / frames.h }
        var maxA = 0f
        for (k in 0 until n) maxA = max(maxA, max(abs(cx[k]), abs(cy[k])))
        val allowed = (cap - 1f) / 2f
        val f = if (maxA > allowed && maxA > 0f) allowed / maxA else 1f
        val kx = (0 until n).map { Keyframe(Spd.srcToOut(c, frames.srcMs[it]), cx[it] * f) }
        val ky = (0 until n).map { Keyframe(Spd.srcToOut(c, frames.srcMs[it]), cy[it] * f) }
        val zoom = (1f + 2f * maxA * f).coerceAtLeast(1.02f)
        commitFx(clipId) { fx -> fx.copy(scale = zoom, keys = fx.keys + ("posX" to kx) + ("posY" to ky)) }
        msg("Stabilisasi diterapkan (zoom %.0f%%)".format((zoom - 1f) * 100))
    }
}

fun EditorViewModel.clearStabilize(clipId: String) =
    commitFx(clipId) { fx -> fx.copy(scale = 1f, keys = fx.keys - "posX" - "posY") }

// ------------------------------------------------------------------ Auto reframe
fun EditorViewModel.autoReframe(clipId: String) {
    val c = clipById(clipId) ?: return
    if (c.type != ClipType.VIDEO) { msg("Auto reframe hanya untuk klip video"); return }
    val cv = CanvasSpec(9, 16, true)
    val fa = c.width.toFloat() / c.height.coerceAtLeast(1); val cr = cv.ratio
    if (fa <= cr + 0.01f) { mutate { it.copy(canvas = cv) }; msg("Video sudah vertikal; canvas diubah ke 9:16"); return }
    runTask("Auto reframe") {
        val frames = sampleFrames(c, 250, "Auto reframe")
        if (frames == null) { msg("Gagal membaca video"); return@runTask }
        val xs = Analyzer.smooth(Analyzer.interestX(frames), 5)
        val half = (cr / fa) / 2f
        val lim = (0.5f - half).coerceAtLeast(0f)
        val kx = xs.indices.map { Keyframe(Spd.srcToOut(c, frames.srcMs[it]), (0.5f - xs[it]).coerceIn(-lim, lim)) }
        mutate { p ->
            p.copy(canvas = cv, clips = p.clips.map { cl ->
                if (cl.id == clipId) cl.copy(fx = cl.fx.copy(keys = cl.fx.keys + ("posX" to kx))) else cl
            })
        }
        msg("Canvas 9:16 dengan bingkai mengikuti gerakan/detail utama")
    }
}
