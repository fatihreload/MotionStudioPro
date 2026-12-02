package com.motionstudio.pro.editor

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.motionstudio.pro.data.*
import com.motionstudio.pro.ui.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

@Composable
private fun Need4(text: String) = Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))

/** Bilah progres tugas analisis (tracking, scene detection, stabilisasi, auto reframe). */
@Composable
fun TaskBar(vm: EditorViewModel) {
    val t by vm.task.collectAsStateWithLifecycle()
    val cur = t ?: return
    Row(Modifier.fillMaxWidth().background(SurfHigh).padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${cur.first}…", fontSize = 12.sp, modifier = Modifier.width(110.dp))
        LinearProgressIndicator(progress = { cur.second.coerceIn(0f, 1f) }, Modifier.weight(1f), color = Cyan)
        TextButton({ vm.cancelTask() }) { Text("Batal") }
    }
}

// ------------------------------------------------------------------ CHROMA KEY
@Composable
fun ChromaPanel(vm: EditorViewModel, clip: Clip?, onPick: () -> Unit, onUnavailable: (String) -> Unit) {
    val ctx = LocalContext.current
    if (clip == null) { Need4("Impor dan pilih klip video/foto dulu."); return }
    val ck = clip.fx.chroma
    val up = { f: (ChromaKey) -> ChromaKey -> vm.updateFx(clip.id) { it.copy(chroma = f(it.chroma)) } }
    val ct = { f: (ChromaKey) -> ChromaKey -> vm.commitFx(clip.id) { it.copy(chroma = f(it.chroma)) } }
    val pickImg = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
        if (u != null) {
            try { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            ct { it.copy(bgMode = 2, bgUri = u.toString(), on = true) }
        }
    }
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Chroma key (green / blue screen)", Modifier.weight(1f))
            Switch(ck.on, { on -> ct { it.copy(on = on) } })
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(Color(ck.color)).border(1.dp, Color.Gray, RoundedCornerShape(8.dp)))
            Button(onPick, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Pilih warna (ketuk preview)", fontSize = 12.sp) }
            AssistChip({ ct { it.copy(color = 0xFF00B140.toInt(), on = true) } }, { Text("Green") })
            AssistChip({ ct { it.copy(color = 0xFF0047BB.toInt(), on = true) } }, { Text("Blue") })
        }
        LabeledSlider("Toleransi", ck.tolerance, 0f..1f, "${(ck.tolerance * 100).toInt()}%", { v -> up { it.copy(tolerance = v) } }, vm::commitLive)
        LabeledSlider("Tepi halus", ck.softness, 0f..0.5f, "${(ck.softness * 200).toInt()}%", { v -> up { it.copy(softness = v) } }, vm::commitLive)
        LabeledSlider("Spill", ck.spill, 0f..1f, "${(ck.spill * 100).toInt()}%", { v -> up { it.copy(spill = v) } }, vm::commitLive)
        LabeledSlider("Opacity", ck.strength, 0f..1f, "${(ck.strength * 100).toInt()}%", { v -> up { it.copy(strength = v) } }, vm::commitLive)
        Text("Latar pengganti", fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, top = 4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(ck.bgMode == 0, { ct { it.copy(bgMode = 0) } }, { Text("Hitam") })
            FilterChip(ck.bgMode == 1, { ct { it.copy(bgMode = 1) } }, { Text("Warna") })
            FilterChip(ck.bgMode == 2, { pickImg.launch(arrayOf("image/*")) }, { Text(if (ck.bgUri != null) "Foto (ganti)" else "Foto…") })
        }
        if (ck.bgMode == 1) ColorRow("Warna latar", ck.bgColor) { c -> ct { it.copy(bgColor = c) } }
        UnavailableChips(listOf("Latar video", "Chroma multi-layer"), onUnavailable)
    }
}

// ------------------------------------------------------------------ MASK
private fun regularPoly(n: Int): List<Float> = (0 until n).flatMap { i ->
    val a = (-PI / 2 + 2 * PI * i / n).toFloat()
    listOf(0.5f + 0.25f * cos(a), 0.5f + 0.25f * sin(a))
}

@Composable
fun MaskPanel(vm: EditorViewModel, clip: Clip?, onUnavailable: (String) -> Unit) {
    if (clip == null) { Need4("Impor dan pilih klip video/foto dulu."); return }
    val mk = clip.fx.mask
    val up = { f: (MaskSpec) -> MaskSpec -> vm.updateFx(clip.id) { it.copy(mask = f(it.mask)) } }
    val ct = { f: (MaskSpec) -> MaskSpec -> vm.commitFx(clip.id) { it.copy(mask = f(it.mask)) } }
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Tanpa", "Persegi", "Lingkaran", "Linear", "Custom").forEachIndexed { i, l ->
                FilterChip(mk.type == i, { ct { it.copy(type = i) } }, { Text(l) })
            }
        }
        if (mk.type == 0) Need4("Pilih bentuk mask. Bagian di luar mask menjadi hitam (atau terbalik jika Invert aktif).")
        else {
            if (mk.type == 4) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Segitiga" to 3, "Persegi" to 4, "Pentagon" to 5, "Hexagon" to 6, "Oktagon" to 8).forEach { (l, n) ->
                    AssistChip({ ct { it.copy(poly = regularPoly(n)) } }, { Text(l) })
                }
            }
            if (mk.type != 4) {
                LabeledSlider("Lebar", mk.w, 0.05f..1.5f, "${(mk.w * 100).toInt()}%", { v -> up { it.copy(w = v) } }, vm::commitLive)
                LabeledSlider("Tinggi", mk.h, 0.05f..1.5f, "${(mk.h * 100).toInt()}%", { v -> up { it.copy(h = v) } }, vm::commitLive)
                LabeledSlider("Rotasi", mk.rot, -180f..180f, "${mk.rot.toInt()}°", { v -> up { it.copy(rot = v) } }, vm::commitLive)
            }
            LabeledSlider("Feather", mk.feather, 0f..1f, "${(mk.feather * 100).toInt()}%", { v -> up { it.copy(feather = v) } }, vm::commitLive)
            LabeledSlider("Expansion", mk.expand, -1f..1f, "${(mk.expand * 100).toInt()}", { v -> up { it.copy(expand = v) } }, vm::commitLive)
            LabeledSlider("Opacity", mk.opacity, 0f..1f, "${(mk.opacity * 100).toInt()}%", { v -> up { it.copy(opacity = v) } }, vm::commitLive)
            if (mk.type != 4) {
                LabeledSlider("Posisi X", mk.cx, 0f..1f, "${(mk.cx * 100).toInt()}", { v -> up { it.copy(cx = v) } }, vm::commitLive)
                LabeledSlider("Posisi Y", mk.cy, 0f..1f, "${(mk.cy * 100).toInt()}", { v -> up { it.copy(cy = v) } }, vm::commitLive)
            }
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Invert", Modifier.weight(1f)); Switch(mk.invert, { v -> ct { it.copy(invert = v) } })
            }
            Need4("Seret bentuk/titik di preview. Animasi mask: buka tab Keyframe lalu pilih Mask X / Mask Y / Mask ukuran.")
        }
        UnavailableChips(listOf("Mask pada teks/efek"), onUnavailable)
    }
}

/** Garis bentuk mask di atas preview + seret untuk memindahkan (atau memindahkan titik poligon). */
@Composable
fun MaskOverlay(vm: EditorViewModel, clip: Clip, cv: CanvasSpec) {
    val mk = clip.fx.mask
    val clipS = rememberUpdatedState(clip)
    val cvS = rememberUpdatedState(cv)
    var drag by remember { mutableIntStateOf(-1) }
    fun toPx(fx: Float, fyGl: Float, w: Float, h: Float): Offset {
        val (cx, cy) = Tracking.toCanvas(fx, 1f - fyGl, clip.width, clip.height, cv)
        return Offset(cx * w, cy * h)
    }
    Canvas(Modifier.fillMaxSize().pointerInput(mk.type) {
        detectDragGestures(
            onDragStart = { o ->
                val c = clipS.value; val m = c.fx.mask
                drag = -1
                if (m.type == 4) {
                    var best = 60f
                    for (i in 0 until m.poly.size / 2) {
                        val (cx, cy) = Tracking.toCanvas(m.poly[i * 2], 1f - m.poly[i * 2 + 1], c.width, c.height, cvS.value)
                        val d = (Offset(cx * size.width, cy * size.height) - o).getDistance()
                        if (d < best) { best = d; drag = i }
                    }
                }
            },
            onDragEnd = { vm.commitLive(); drag = -1 }, onDragCancel = { vm.commitLive(); drag = -1 },
        ) { ch, d ->
            ch.consume()
            val c = clipS.value; val m = c.fx.mask
            val w = size.width.toFloat(); val h = size.height.toFloat()
            val (fx, fyUi) = Tracking.toFrame(ch.position.x / w, ch.position.y / h, c.width, c.height, cvS.value)
            if (m.type == 4) {
                if (drag >= 0) vm.updateFx(c.id) { f ->
                    val pl = f.mask.poly.toMutableList()
                    pl[drag * 2] = fx.coerceIn(0f, 1f); pl[drag * 2 + 1] = (1f - fyUi).coerceIn(0f, 1f)
                    f.copy(mask = f.mask.copy(poly = pl))
                }
            } else vm.updateFx(c.id) { f -> f.copy(mask = f.mask.copy(cx = fx.coerceIn(0f, 1f), cy = (1f - fyUi).coerceIn(0f, 1f))) }
        }
    }) {
        val w = size.width; val h = size.height
        val asp = clip.width.toFloat() / clip.height.coerceAtLeast(1)
        val col = Cyan
        fun shapePt(dx: Float, dy: Float): Offset {
            val r = (mk.rot * PI / 180.0).toFloat()
            val px = dx * asp; val py = dy
            val rx = px * cos(r) - py * sin(r); val ry = px * sin(r) + py * cos(r)
            return toPx(mk.cx + rx / asp, mk.cy + ry, w, h)
        }
        when (mk.type) {
            1 -> {
                val hw = mk.w / 2; val hh = mk.h / 2
                val pts = listOf(shapePt(-hw, -hh), shapePt(hw, -hh), shapePt(hw, hh), shapePt(-hw, hh))
                val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                drawPath(path, col, style = Stroke(3f))
            }
            2 -> {
                val path = Path()
                for (i in 0..48) {
                    val a = (2 * PI * i / 48).toFloat()
                    val o = shapePt(cos(a) * mk.w / 2, sin(a) * mk.h / 2)
                    if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                }
                drawPath(path, col, style = Stroke(3f))
            }
            3 -> drawLine(col, shapePt(-0.6f, 0f), shapePt(0.6f, 0f), strokeWidth = 3f)
            4 -> {
                val n = mk.poly.size / 2
                val pts = (0 until n).map { toPx(mk.poly[it * 2], mk.poly[it * 2 + 1], w, h) }
                if (n >= 2) {
                    val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                    drawPath(path, col, style = Stroke(3f))
                }
                pts.forEach { drawCircle(Color.White, 12f, it); drawCircle(col, 9f, it) }
            }
        }
        if (mk.type in 1..3) drawCircle(col, 8f, toPx(mk.cx, mk.cy, w, h))
    }
}

// ------------------------------------------------------------------ TRACKING & STABILISASI
@Composable
fun TrackPanel(vm: EditorViewModel, s: EditorState, clip: Clip?, localMs: Long, onPickPoint: () -> Unit, onUnavailable: (String) -> Unit) {
    val p = s.project ?: return
    if (clip == null || clip.type != ClipType.VIDEO) { Need4("Pilih klip video di timeline dulu."); return }
    val tracks = p.tracks.filter { it.clipId == clip.id }
    val sel = s.sel
    val text = if (sel != null && sel.kind == SelKind.TEXT) p.texts.firstOrNull { it.id == sel.id && !it.isCaption } else null
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            ToolBtn(Icons.Default.GpsFixed, "Lacak titik", true, onPickPoint)
            ToolBtn(Icons.Default.Face, "Lacak wajah", true) { vm.trackFace(clip.id, localMs) }
            ToolBtn(Icons.Default.Delete, "Hapus track", tracks.isNotEmpty()) { vm.deleteTrack(tracks.last().id) }
        }
        Need4("Lacak titik: ketuk objek di preview pada posisi playhead. Meleset? Geser playhead ke titik yang benar lalu lacak ulang — hasil sebelumnya dipertahankan.")
        tracks.forEach { tr ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${tr.name} • ${tr.pts.size} titik", fontSize = 12.sp, modifier = Modifier.weight(1f))
                if (text != null) FilterChip(text.trackId == tr.id, { vm.attachText(text.id, if (text.trackId == tr.id) null else tr.id) }, { Text("Tempel teks", fontSize = 11.sp) })
            }
        }
        if (text != null && text.trackId != null) {
            LabeledSlider("Offset X", text.trackDx, -0.5f..0.5f, "${(text.trackDx * 100).toInt()}", { v -> vm.updateText(text.id) { it.copy(trackDx = v) } }, vm::commitLive)
            LabeledSlider("Offset Y", text.trackDy, -0.5f..0.5f, "${(text.trackDy * 100).toInt()}", { v -> vm.updateText(text.id) { it.copy(trackDy = v) } }, vm::commitLive)
        } else if (tracks.isNotEmpty() && text == null) Need4("Pilih sebuah teks (tab Teks) lalu kembali ke sini untuk menempelkannya ke track.")
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text("Stabilisasi", fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Ringan" to 1, "Sedang" to 2, "Kuat" to 3).forEach { (l, lv) -> AssistChip({ vm.stabilize(clip.id, lv) }, { Text(l) }) }
            AssistChip({ vm.clearStabilize(clip.id) }, { Text("Hapus") })
        }
        Need4("Meredam guncangan (geser x/y) dengan zoom minimal agar tepi tidak terlihat. Rotasi tidak dikoreksi. Hasil berupa keyframe Posisi X/Y di tab Keyframe.")
        UnavailableChips(listOf("Tempel stiker/efek", "Tracking multi-titik"), onUnavailable)
    }
}

// ------------------------------------------------------------------ KECEPATAN
private fun nearestPt(pts: List<SpeedPt>, o: Offset, w: Float, h: Float): Int {
    var best = 40f; var idx = -1
    pts.forEachIndexed { i, p ->
        val y = h * (1f - (log10(p.s.coerceIn(0.1f, 10f)) + 1f) / 2f)
        val d = (Offset(p.t * w, y) - o).getDistance()
        if (d < best) { best = d; idx = i }
    }
    return idx
}

@Composable
private fun RampCurve(pts: List<SpeedPt>, onCommit: (List<SpeedPt>) -> Unit) {
    var cur by remember(pts) { mutableStateOf(pts.sortedBy { it.t }) }
    var drag by remember { mutableIntStateOf(-1) }
    fun sOf(y: Float, h: Float) = 10f.pow(((1f - (y / h).coerceIn(0f, 1f)) * 2f) - 1f)
    Canvas(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(90.dp).background(SurfHigh)
            .pointerInput(pts) {
                detectTapGestures(
                    onLongPress = { o ->
                        val i = nearestPt(cur, o, size.width.toFloat(), size.height.toFloat())
                        if (i > 0 && i < cur.lastIndex) { cur = cur.filterIndexed { k, _ -> k != i }; onCommit(cur) }
                    },
                    onTap = { o ->
                        val w = size.width.toFloat(); val h = size.height.toFloat()
                        if (nearestPt(cur, o, w, h) < 0) { cur = (cur + SpeedPt((o.x / w).coerceIn(0.02f, 0.98f), sOf(o.y, h))).sortedBy { it.t }; onCommit(cur) }
                    },
                )
            }
            .pointerInput(pts) {
                detectDragGestures(
                    onDragStart = { o -> drag = nearestPt(cur, o, size.width.toFloat(), size.height.toFloat()) },
                    onDragEnd = { if (drag >= 0) onCommit(cur); drag = -1 }, onDragCancel = { drag = -1 },
                ) { ch, _ ->
                    if (drag >= 0) {
                        ch.consume()
                        val w = size.width.toFloat(); val h = size.height.toFloat()
                        val lo = if (drag > 0) cur[drag - 1].t + 0.01f else 0f
                        val hi = if (drag < cur.lastIndex) cur[drag + 1].t - 0.01f else 1f
                        val t = when (drag) { 0 -> 0f; cur.lastIndex -> 1f; else -> (ch.position.x / w).coerceIn(lo, hi) }
                        cur = cur.toMutableList().also { it[drag] = SpeedPt(t, sOf(ch.position.y, h)) }
                    }
                }
            },
    ) {
        val y1 = size.height * 0.5f
        drawLine(Color.Gray, Offset(0f, y1), Offset(size.width, y1), strokeWidth = 1f)
        fun pos(p: SpeedPt) = Offset(p.t * size.width, size.height * (1f - (log10(p.s.coerceIn(0.1f, 10f)) + 1f) / 2f))
        for (i in 0 until cur.size - 1) drawLine(Cyan, pos(cur[i]), pos(cur[i + 1]), strokeWidth = 3f)
        cur.forEach { drawCircle(Color.White, 10f, pos(it)); drawCircle(Purple, 7f, pos(it)) }
    }
}

@Composable
fun SpeedPanel(vm: EditorViewModel, clip: Clip?, onUnavailable: (String) -> Unit) {
    if (clip == null || clip.type != ClipType.VIDEO) { Need4("Pilih klip video di timeline dulu."); return }
    var sp by remember(clip.id, clip.speed) { mutableFloatStateOf(clip.speed) }
    val ramp = clip.ramp.size >= 2
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            ToolBtn(Icons.Default.Pause, "Freeze 2 dtk", true) { vm.freezeFrame(2000) }
            ToolBtn(Icons.Default.Pause, "Freeze 4 dtk", true) { vm.freezeFrame(4000) }
        }
        Text("Kecepatan konstan: x%.2f".format(sp) + if (ramp) "  (nonaktif saat ramp)" else "", fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp))
        Slider(log10(sp), { sp = 10f.pow(it) }, Modifier.padding(horizontal = 12.dp), valueRange = -1f..1f, enabled = !ramp,
            onValueChangeFinished = { vm.setSpeed(clip.id, sp) })
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0.1f, 0.25f, 0.5f, 1f, 2f, 4f, 10f).forEach { v -> AssistChip({ vm.setSpeed(clip.id, v) }, { Text("${v}x") }) }
        }
        Text("Speed ramp", fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, top = 6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistChip({ vm.commitClipField(clip.id) { it.copy(ramp = emptyList()) } }, { Text("Tanpa ramp") })
            Spd.presets().forEach { (name, pts) -> AssistChip({ vm.commitClipField(clip.id) { it.copy(ramp = pts, speed = 1f) } }, { Text(name) }) }
        }
        if (ramp) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Transisi kecepatan halus", Modifier.weight(1f), fontSize = 12.sp)
                Switch(clip.rampSmooth, { v -> vm.commitClipField(clip.id) { it.copy(rampSmooth = v) } })
            }
            RampCurve(clip.ramp) { pts -> vm.commitClipField(clip.id) { it.copy(ramp = pts) } }
            Need4("Garis tengah = 1x (atas lebih cepat, bawah lebih lambat). Ketuk kosong = tambah titik, seret = ubah, tekan lama = hapus.")
        }
        Text("Durasi di timeline: ${formatTime(clip.durationMs)}", fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, top = 4.dp))
        UnavailableChips(listOf("Reverse"), onUnavailable)
    }
}

// ------------------------------------------------------------------ AI
@Composable
fun AiPanel(vm: EditorViewModel, clip: Clip?) {
    var th by remember { mutableFloatStateOf(0.3f) }
    Column {
        if (clip == null || clip.type != ClipType.VIDEO) Need4("Pilih klip video di timeline dulu.")
        else {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                ToolBtn(Icons.Default.ContentCut, "Deteksi adegan", true) { vm.detectScenes(clip.id, th) }
                ToolBtn(Icons.Default.Crop, "Auto reframe 9:16", true) { vm.autoReframe(clip.id) }
            }
            LabeledSlider("Ambang adegan", th, 0.1f..0.7f, "%.2f".format(th), { th = it }, {})
            Need4("Deteksi adegan memotong klip di pergantian visual (lebih kecil = lebih sensitif). Auto reframe mengubah canvas ke 9:16 dan mengikuti area gerak/detail utama (bukan pengenalan objek).")
        }
        Text("Butuh model AI (belum ada di aplikasi ini)", fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, top = 4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistChip({ vm.msg("Hapus latar AI belum tersedia (butuh model segmentasi). Alternatif: Chroma Key atau Mask.") }, { Text("Hapus latar AI") })
            AssistChip({ vm.msg("Object removal belum tersedia (butuh model inpainting). Alternatif: Mask + Blur/Pixelate untuk menyamarkan area.") }, { Text("Object removal") })
            AssistChip({ vm.msg("Noise removal audio belum tersedia. Alternatif: turunkan volume/fade pada klip audio.") }, { Text("Noise removal audio") })
        }
    }
}
