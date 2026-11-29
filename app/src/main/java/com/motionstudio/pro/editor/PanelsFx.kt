package com.motionstudio.pro.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.motionstudio.pro.data.*
import com.motionstudio.pro.ui.*

@Composable
private fun NeedClip() = Text("Impor dan pilih klip video/foto di timeline dulu.", fontSize = 12.sp,
    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp))

@Composable
private fun ResetSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String, def: Float,
                        onChange: (Float) -> Unit, onDone: () -> Unit, onReset: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, modifier = Modifier.width(78.dp))
        Slider(value.coerceIn(range), onChange, Modifier.weight(1f).height(32.dp), valueRange = range, onValueChangeFinished = onDone)
        Text(text, fontSize = 11.sp, modifier = Modifier.width(40.dp))
        IconButton(onReset, Modifier.size(32.dp), enabled = value != def) { Icon(Icons.Default.Refresh, "Reset", Modifier.size(16.dp)) }
    }
}

// ------------------------------------------------------------------ EFEK
@Composable
fun EffectsPanel(vm: EditorViewModel, clip: Clip?, localMs: Long) {
    if (clip == null) { NeedClip(); return }
    var cat by remember { mutableStateOf(Fx.effectCats.first()) }
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Fx.effectCats.forEach { c -> FilterChip(cat == c, { cat = c }, { Text(c) }) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Fx.effects.filter { it.cat == cat }.forEach { d -> AssistChip({ vm.addEffect(clip.id, d.type) }, { Text("+ ${d.label}") }) }
        }
        if (clip.fx.effects.isEmpty()) Text("Ketuk efek untuk menambahkannya ke klip terpilih (maks 4 efek per klip).", fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        clip.fx.effects.forEach { s ->
            val label = Fx.effectDef(s.type)?.label ?: s.type
            val whole = s.durationMs <= 0
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), color = Cyan, fontSize = 13.sp)
                Text("Seluruh klip", fontSize = 11.sp); Spacer(Modifier.width(4.dp))
                Switch(whole, { w ->
                    vm.commitFx(clip.id) { fx -> fx.copy(effects = fx.effects.map {
                        if (it.id != s.id) it else if (w) it.copy(startMs = 0, durationMs = 0)
                        else it.copy(startMs = localMs.coerceAtMost(clip.durationMs - 300), durationMs = minOf(2000L, (clip.durationMs - localMs).coerceAtLeast(300)))
                    }) }
                }, Modifier.height(24.dp))
                IconButton({ vm.removeSlot(clip.id, s.id) }) { Icon(Icons.Default.Delete, "Hapus efek") }
            }
            ResetSlider("Intensitas", s.intensity, 0f..1f, "${(s.intensity * 100).toInt()}%", 0.6f,
                { v -> vm.updateSlot(clip.id, s.id) { it.copy(intensity = v) } }, vm::commitLive) { vm.commitFx(clip.id) { fx -> fx.copy(effects = fx.effects.map { if (it.id == s.id) it.copy(intensity = 0.6f) else it }) } }
            ResetSlider("Kecepatan", s.speed, 0.2f..4f, "%.1fx".format(s.speed), 1f,
                { v -> vm.updateSlot(clip.id, s.id) { it.copy(speed = v) } }, vm::commitLive) { vm.commitFx(clip.id) { fx -> fx.copy(effects = fx.effects.map { if (it.id == s.id) it.copy(speed = 1f) else it }) } }
            ResetSlider("Ukuran", s.size, 0f..1f, "${(s.size * 100).toInt()}", 0.5f,
                { v -> vm.updateSlot(clip.id, s.id) { it.copy(size = v) } }, vm::commitLive) { vm.commitFx(clip.id) { fx -> fx.copy(effects = fx.effects.map { if (it.id == s.id) it.copy(size = 0.5f) else it }) } }
            ResetSlider("Opacity", s.opacity, 0f..1f, "${(s.opacity * 100).toInt()}%", 1f,
                { v -> vm.updateSlot(clip.id, s.id) { it.copy(opacity = v) } }, vm::commitLive) { vm.commitFx(clip.id) { fx -> fx.copy(effects = fx.effects.map { if (it.id == s.id) it.copy(opacity = 1f) else it }) } }
            if (!whole) {
                val dur = clip.durationMs.toFloat()
                LabeledSlider("Mulai", s.startMs.toFloat(), 0f..dur, formatTime(s.startMs),
                    { v -> vm.updateSlot(clip.id, s.id) { it.copy(startMs = v.toLong()) } }, vm::commitLive)
                LabeledSlider("Durasi", s.durationMs.toFloat(), 200f..dur, formatTime(s.durationMs),
                    { v -> vm.updateSlot(clip.id, s.id) { it.copy(durationMs = v.toLong()) } }, vm::commitLive)
            }
        }
        if (clip.fx.effects.isNotEmpty()) TextButton({ vm.applyAll(clip.id, "effects") }, Modifier.padding(start = 6.dp)) { Text("Terapkan efek ke semua klip") }
    }
}

// ------------------------------------------------------------------ FILTER
@Composable
fun FilterPanel(vm: EditorViewModel, clip: Clip?) {
    if (clip == null) { NeedClip(); return }
    var favs by remember { mutableStateOf(vm.favorites()) }
    var cat by remember { mutableStateOf(Fx.filterCats.first()) }
    val cats = listOf("★ Favorit") + Fx.filterCats
    val cur = clip.fx.filter
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            cats.forEach { c -> FilterChip(cat == c, { cat = c }, { Text(c) }) }
        }
        val list = if (cat == cats.first()) Fx.filters.filter { it.id in favs } else Fx.filters.filter { it.cat == cat }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(cur.id == "none", { vm.commitFx(clip.id) { it.copy(filter = FilterRef()) } }, { Text("Tanpa") })
            list.forEach { f ->
                FilterChip(cur.id == f.id, { vm.commitFx(clip.id) { it.copy(filter = FilterRef(f.id, if (it.filter.id == f.id) it.filter.intensity else 1f)) } },
                    { Text((if (f.id in favs) "★ " else "") + f.name) })
            }
        }
        if (list.isEmpty()) Text("Belum ada favorit. Pilih filter lalu ketuk ★.", fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp))
        if (cur.id != "none") {
            ResetSlider("Intensitas", cur.intensity, 0f..1f, "${(cur.intensity * 100).toInt()}%", 1f,
                { v -> vm.updateFx(clip.id) { it.copy(filter = it.filter.copy(intensity = v)) } }, vm::commitLive) {
                vm.commitFx(clip.id) { it.copy(filter = it.filter.copy(intensity = 1f)) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                ToolBtn(Icons.Default.Star, if (cur.id in favs) "Hapus favorit" else "Favorit") { favs = vm.toggleFav(cur.id) }
                ToolBtn(Icons.Default.Refresh, "Reset") { vm.commitFx(clip.id) { it.copy(filter = FilterRef()) } }
                ToolBtn(Icons.Default.CopyAll, "Ke semua klip") { vm.applyAll(clip.id, "filter") }
            }
        }
    }
}

// ------------------------------------------------------------------ ADJUST
private class AdjDef(val label: String, val min: Float, val max: Float, val get: (Adjust) -> Float, val set: (Adjust, Float) -> Adjust)

private val adjDefs = listOf(
    AdjDef("Exposure", -1f, 1f, { it.exposure }, { a, v -> a.copy(exposure = v) }),
    AdjDef("Brightness", -1f, 1f, { it.brightness }, { a, v -> a.copy(brightness = v) }),
    AdjDef("Contrast", -1f, 1f, { it.contrast }, { a, v -> a.copy(contrast = v) }),
    AdjDef("Saturation", -1f, 1f, { it.saturation }, { a, v -> a.copy(saturation = v) }),
    AdjDef("Highlights", -1f, 1f, { it.highlights }, { a, v -> a.copy(highlights = v) }),
    AdjDef("Shadows", -1f, 1f, { it.shadows }, { a, v -> a.copy(shadows = v) }),
    AdjDef("Whites", -1f, 1f, { it.whites }, { a, v -> a.copy(whites = v) }),
    AdjDef("Blacks", -1f, 1f, { it.blacks }, { a, v -> a.copy(blacks = v) }),
    AdjDef("Temperature", -1f, 1f, { it.temperature }, { a, v -> a.copy(temperature = v) }),
    AdjDef("Tint", -1f, 1f, { it.tint }, { a, v -> a.copy(tint = v) }),
    AdjDef("Vibrance", -1f, 1f, { it.vibrance }, { a, v -> a.copy(vibrance = v) }),
    AdjDef("Hue", -1f, 1f, { it.hue }, { a, v -> a.copy(hue = v) }),
    AdjDef("Sharpness", 0f, 1f, { it.sharpness }, { a, v -> a.copy(sharpness = v) }),
    AdjDef("Vignette", 0f, 1f, { it.vignette }, { a, v -> a.copy(vignette = v) }),
    AdjDef("Grain", 0f, 1f, { it.grain }, { a, v -> a.copy(grain = v) }),
    AdjDef("Fade", 0f, 1f, { it.fade }, { a, v -> a.copy(fade = v) }),
)

@Composable
fun AdjustPanel(vm: EditorViewModel, clip: Clip?, before: Boolean, onBefore: (Boolean) -> Unit, onUnavailable: (String) -> Unit) {
    if (clip == null) { NeedClip(); return }
    val a = clip.fx.adjust
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Bandingkan (tampilkan asli)", fontSize = 12.sp, modifier = Modifier.weight(1f))
            Switch(before, onBefore, Modifier.height(24.dp))
            TextButton({ vm.commitFx(clip.id) { it.copy(adjust = Adjust()) } }, enabled = a != Adjust()) { Text("Reset semua") }
        }
        adjDefs.forEach { d ->
            val v = d.get(a)
            ResetSlider(d.label, v, d.min..d.max, "%.2f".format(v), 0f,
                { nv -> vm.updateFx(clip.id) { it.copy(adjust = d.set(it.adjust, nv)) } }, vm::commitLive) {
                vm.commitFx(clip.id) { it.copy(adjust = d.set(it.adjust, 0f)) }
            }
        }
        TextButton({ vm.applyAll(clip.id, "adjust") }, Modifier.padding(start = 6.dp)) { Text("Terapkan ke semua klip") }
        UnavailableChips(listOf("Histogram", "RGB curves", "Color wheels", "HSL", "Clarity", "Dehaze", "Color balance"), onUnavailable)
    }
}

// ------------------------------------------------------------------ TRANSISI
@Composable
fun TransitionPanel(vm: EditorViewModel, clip: Clip?, isLast: Boolean, onPreview: () -> Unit, onUnavailable: (String) -> Unit) {
    if (clip == null) { NeedClip(); return }
    val t = clip.fx.transition
    Column {
        Text("Transisi terjadi di akhir klip ini menuju klip berikutnya (efek per-klip, tanpa tumpang tindih).", fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
        if (isLast) { Text("Ini klip terakhir, belum ada klip berikutnya.", fontSize = 12.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 12.dp)); return }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(t.type == "NONE", { vm.commitFx(clip.id) { it.copy(transition = Transition()) } }, { Text("Tanpa") })
            Fx.transitions.forEach { d -> FilterChip(t.type == d.type, { vm.commitFx(clip.id) { it.copy(transition = it.transition.copy(type = d.type)) } }, { Text(d.label) }) }
        }
        if (t.type != "NONE") {
            LabeledSlider("Durasi", t.durationMs.toFloat(), 200f..2000f, "%.1fs".format(t.durationMs / 1000f),
                { v -> vm.updateFx(clip.id) { it.copy(transition = it.transition.copy(durationMs = v.toLong())) } }, vm::commitLive)
            LabeledSlider("Intensitas", t.intensity, 0.2f..2f, "%.1f".format(t.intensity),
                { v -> vm.updateFx(clip.id) { it.copy(transition = it.transition.copy(intensity = v)) } }, vm::commitLive)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Arah", fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterVertically))
                listOf("→" to 0, "←" to 1, "↓" to 2, "↑" to 3).forEach { (l, d) ->
                    FilterChip(t.dir == d, { vm.commitFx(clip.id) { it.copy(transition = it.transition.copy(dir = d)) } }, { Text(l) })
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                ToolBtn(Icons.Default.PlayArrow, "Pratinjau", true, onPreview)
                ToolBtn(Icons.Default.CopyAll, "Ke semua klip") { vm.applyAll(clip.id, "transition") }
            }
        }
        UnavailableChips(listOf("Crossfade/dissolve (overlap)", "3D cube", "Mask custom"), onUnavailable)
    }
}

// ------------------------------------------------------------------ KEYFRAME
@Composable
fun KeyframePanel(vm: EditorViewModel, clip: Clip?, playheadMs: Long, clipStartMs: Long) {
    if (clip == null) { NeedClip(); return }
    val local = (playheadMs - clipStartMs).coerceIn(0, clip.durationMs)
    val params = remember(clip.fx.effects) {
        Fx.baseParams + clip.fx.effects.map { ParamDef("fx:${it.id}", "Efek: ${Fx.effectDef(it.type)?.label ?: it.type}", 0f, 1f, 0.6f) }
    }
    var kp by remember { mutableStateOf("posX") }
    val def = params.firstOrNull { it.key == kp } ?: params.first().also { kp = it.key }
    val keys = clip.fx.keys[kp] ?: emptyList()
    val cur = evalKeys(keys, local, clip.fx.staticValue(kp))
    val near = keys.firstOrNull { kotlin.math.abs(it.tMs - local) <= 60 }
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            params.forEach { d ->
                FilterChip(kp == d.key, { kp = d.key }, { Text((if (clip.fx.keys[d.key]?.isNotEmpty() == true) "◆ " else "") + d.label) })
            }
        }
        // kurva animasi + marker keyframe (diamond)
        Canvas(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp, vertical = 4.dp)) {
            val w = size.width; val h = size.height; val dur = clip.durationMs.coerceAtLeast(1).toFloat()
            fun y(v: Float) = h - ((v - def.min) / (def.max - def.min).coerceAtLeast(0.0001f)).coerceIn(0f, 1f) * h
            drawLine(Color(0xFF333344), Offset(0f, y(def.def)), Offset(w, y(def.def)), 1f)
            val path = Path()
            val n = 80
            for (i in 0..n) {
                val tm = (dur * i / n).toLong()
                val v = evalKeys(keys, tm, clip.fx.staticValue(kp))
                val px = w * i / n
                if (i == 0) path.moveTo(px, y(v)) else path.lineTo(px, y(v))
            }
            drawPath(path, Cyan, style = Stroke(3f))
            keys.forEach { k ->
                val cx = w * k.tMs / dur; val cy = y(k.v); val r = 8f
                val d = Path().apply { moveTo(cx, cy - r); lineTo(cx + r, cy); lineTo(cx, cy + r); lineTo(cx - r, cy); close() }
                drawPath(d, if (k === near) Color.White else Purple)
            }
            drawLine(Color.White, Offset(w * local / dur, 0f), Offset(w * local / dur, h), 2f)
        }
        ResetSlider(def.label, cur, def.min..def.max, "%.2f".format(cur), def.def,
            { v -> if (keys.isNotEmpty()) vm.setKey(clip.id, kp, local, v) else vm.updateFx(clip.id) { it.withStatic(kp, v) } },
            vm::commitLive) {
            if (keys.isNotEmpty()) vm.setKey(clip.id, kp, local, def.def) else vm.commitFx(clip.id) { it.withStatic(kp, def.def) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            ToolBtn(Icons.Default.Diamond, if (near != null) "Hapus keyframe" else "Tambah keyframe") { vm.toggleKey(clip.id, kp, local, cur) }
            ToolBtn(Icons.Default.Delete, "Hapus semua", keys.isNotEmpty()) { vm.commitFx(clip.id) { it.copy(keys = it.keys - kp) } }
        }
        if (near != null) {
            Text("Easing keyframe ini → keyframe berikutnya", fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("LINEAR" to "Linear", "IN" to "Ease in", "OUT" to "Ease out", "INOUT" to "Ease in-out", "BEZIER" to "Bezier/custom").forEach { (e, l) ->
                    FilterChip(near.ease == e, { vm.editKey(clip.id, kp, near.tMs, false) { it.copy(ease = e) } }, { Text(l) })
                }
            }
            if (near.ease == "BEZIER") {
                LabeledSlider("Kontrol 1 X", near.bx1, 0f..1f, "%.2f".format(near.bx1), { v -> vm.editKey(clip.id, kp, near.tMs, true) { it.copy(bx1 = v) } }, vm::commitLive)
                LabeledSlider("Kontrol 1 Y", near.by1, -0.5f..1.5f, "%.2f".format(near.by1), { v -> vm.editKey(clip.id, kp, near.tMs, true) { it.copy(by1 = v) } }, vm::commitLive)
                LabeledSlider("Kontrol 2 X", near.bx2, 0f..1f, "%.2f".format(near.bx2), { v -> vm.editKey(clip.id, kp, near.tMs, true) { it.copy(bx2 = v) } }, vm::commitLive)
                LabeledSlider("Kontrol 2 Y", near.by2, -0.5f..1.5f, "%.2f".format(near.by2), { v -> vm.editKey(clip.id, kp, near.tMs, true) { it.copy(by2 = v) } }, vm::commitLive)
            }
        } else Text("Geser playhead ke klip lalu ketuk ◆ untuk menambah keyframe. Setelah ada keyframe, menggeser slider otomatis mengisi nilai di posisi playhead.",
            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp))
    }
}
