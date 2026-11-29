package com.motionstudio.pro.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.motionstudio.pro.data.*
import com.motionstudio.pro.ui.*

@Composable
fun ToolBtn(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = if (enabled) MaterialTheme.colorScheme.onSurface else Color(0xFF555566)
    Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = if (enabled) Cyan else c); Text(label, fontSize = 11.sp, color = c, maxLines = 1)
    }
}

@Composable
fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String,
                  onChange: (Float) -> Unit, onDone: () -> Unit, onReset: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, modifier = Modifier.width(78.dp))
        Slider(value.coerceIn(range), onChange, Modifier.weight(1f).height(32.dp), valueRange = range, onValueChangeFinished = onDone)
        Text(text, fontSize = 11.sp, modifier = Modifier.width(46.dp))
        if (onReset != null) IconButton(onReset, Modifier.size(28.dp)) { Icon(Icons.Default.Refresh, "Reset", Modifier.size(16.dp)) }
    }
}

val palette = listOf(0xFFFFFFFF, 0xFF000000, 0xFFFFE600, 0xFFFF3B30, 0xFFFF9500, 0xFF34C759, 0xFF22D3EE, 0xFF3B82F6, 0xFF8B5CF6, 0xFFFF2D92)
    .map { it.toInt() }

@Composable
fun ColorRow(label: String, selected: Int, allowNone: Boolean = false, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, modifier = Modifier.width(78.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val opts = if (allowNone) listOf(0) + palette else palette
            opts.forEach { col ->
                val on = (selected == col) || (col != 0 && selected != 0 && (selected and 0xFFFFFF) == (col and 0xFFFFFF) && !allowNone)
                Box(Modifier.size(26.dp).clip(CircleShape).background(if (col == 0) Color.Transparent else Color(col))
                    .border(if (on) 2.dp else 1.dp, if (on) Cyan else Color.Gray, CircleShape).clickable { onPick(col) },
                    contentAlignment = Alignment.Center) { if (col == 0) Text("∅", fontSize = 12.sp) }
            }
        }
    }
}

@Composable
fun UnavailableChips(names: List<String>, onClick: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
        items(names.size) { i ->
            AssistChip({ onClick(names[i]) }, { Text(names[i], fontSize = 11.sp) },
                colors = AssistChipDefaults.assistChipColors(labelColor = MaterialTheme.colorScheme.onSurfaceVariant))
        }
    }
}

// ------------------------------------------------------------------ EDIT
@Composable
fun EditPanel(vm: EditorViewModel, s: EditorState, onImport: () -> Unit, onTrim: () -> Unit) {
    val p = s.project ?: return
    val sel = s.sel
    val clip = if (sel != null && sel.kind == SelKind.CLIP) p.clips.firstOrNull { it.id == sel.id } else null
    val canSplit = p.clips.isNotEmpty()
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            ToolBtn(Icons.Default.AddPhotoAlternate, "Impor", true, onImport)
            ToolBtn(Icons.Default.ContentCut, "Split", canSplit, vm::split)
            ToolBtn(Icons.Default.Crop, "Trim", clip != null, onTrim)
            ToolBtn(Icons.Default.ContentCopy, "Duplikat", sel != null, vm::duplicate)
            ToolBtn(Icons.Default.Delete, "Hapus", sel != null, vm::delete)
            ToolBtn(Icons.Default.ChevronLeft, "Geser ←", clip != null) { vm.move(-1) }
            ToolBtn(Icons.Default.ChevronRight, "Geser →", clip != null) { vm.move(1) }
            ToolBtn(Icons.AutoMirrored.Filled.Undo, "Undo", s.canUndo, vm::undo)
            ToolBtn(Icons.AutoMirrored.Filled.Redo, "Redo", s.canRedo, vm::redo)
        }
        if (clip != null && clip.type == ClipType.VIDEO) {
            LabeledSlider("Vol. video", clip.volume, 0f..1f, "${(clip.volume * 100).toInt()}%",
                { vm.setClipVolume(clip.id, it) }, vm::commitLive)
        }
    }
}

// ------------------------------------------------------------------ AUDIO
@Composable
fun AudioPanel(vm: EditorViewModel, s: EditorState, onImport: () -> Unit, onVoice: () -> Unit, onUnavailable: (String) -> Unit) {
    val p = s.project ?: return
    val sel = s.sel
    val a = if (sel != null && sel.kind == SelKind.AUDIO) p.audio.firstOrNull { it.id == sel.id } else null
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            ToolBtn(Icons.Default.LibraryMusic, "Musik", true, onImport)
            ToolBtn(Icons.Default.Mic, "Voice Over", true, onVoice)
            ToolBtn(Icons.Default.ContentCut, "Split", a != null, vm::split)
            ToolBtn(Icons.Default.ContentCopy, "Duplikat", a != null, vm::duplicate)
            ToolBtn(Icons.Default.Delete, "Hapus", a != null, vm::delete)
            ToolBtn(Icons.Default.MyLocation, "Mulai=Playhead", a != null, vm::startAtPlayhead)
        }
        if (a != null) {
            LabeledSlider("Volume", a.volume, 0f..1f, "${(a.volume * 100).toInt()}%", { v -> vm.updateAudio(a.id) { it.copy(volume = v) } }, vm::commitLive)
            LabeledSlider("Fade in", a.fadeInMs / 1000f, 0f..5f, "%.1fs".format(a.fadeInMs / 1000f),
                { v -> vm.updateAudio(a.id) { it.copy(fadeInMs = (v * 1000).toLong()) } }, vm::commitLive)
            LabeledSlider("Fade out", a.fadeOutMs / 1000f, 0f..5f, "%.1fs".format(a.fadeOutMs / 1000f),
                { v -> vm.updateAudio(a.id) { it.copy(fadeOutMs = (v * 1000).toLong()) } }, vm::commitLive)
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Trim", fontSize = 12.sp, modifier = Modifier.width(78.dp))
                RangeSlider(a.inMs.toFloat()..a.outMs.toFloat(),
                    { r -> if (r.endInclusive - r.start >= 200) vm.updateAudio(a.id) { it.copy(inMs = r.start.toLong(), outMs = r.endInclusive.toLong()) } },
                    Modifier.weight(1f).height(32.dp), valueRange = 0f..a.sourceDurationMs.toFloat(), onValueChangeFinished = vm::commitLive)
            }
        } else Text("Pilih klip audio di timeline untuk mengatur volume, fade, dan trim.", fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        UnavailableChips(listOf("Musik bawaan", "Ducking", "Pitch & speed", "Stereo/Mono", "Noise removal"), onUnavailable)
    }
}

// ------------------------------------------------------------------ TEKS
private val animLabels = mapOf(TextAnim.NONE to "Tanpa", TextAnim.FADE to "Fade", TextAnim.SLIDE_UP to "Geser",
    TextAnim.POP to "Pop", TextAnim.ZOOM to "Zoom", TextAnim.TYPEWRITER to "Ketik")

@Composable
fun TextPanel(vm: EditorViewModel, s: EditorState, onImportFont: () -> Unit, onUnavailable: (String) -> Unit) {
    val p = s.project ?: return
    val sel = s.sel
    val t = if (sel != null && sel.kind == SelKind.TEXT) p.texts.firstOrNull { it.id == sel.id && !it.isCaption } else null
    var editing by remember { mutableStateOf(false) }
    var fontPick by remember { mutableStateOf(false) }
    var presets by remember { mutableStateOf(false) }
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            ToolBtn(Icons.Default.TextFields, "Tambah") { vm.addText(false) }
            ToolBtn(Icons.Default.Edit, "Edit teks", t != null) { editing = true }
            ToolBtn(Icons.Default.FontDownload, "Font", t != null) { fontPick = true }
            ToolBtn(Icons.Default.FileUpload, "Impor font", true, onImportFont)
            ToolBtn(Icons.Default.ContentCut, "Split", t != null, vm::split)
            ToolBtn(Icons.Default.ContentCopy, "Duplikat", t != null, vm::duplicate)
            ToolBtn(Icons.Default.Delete, "Hapus", t != null, vm::delete)
            ToolBtn(Icons.Default.MyLocation, "Mulai=Playhead", t != null, vm::startAtPlayhead)
            ToolBtn(Icons.Default.Save, "Simpan template", t != null) { vm.savePreset(t!!) }
            ToolBtn(Icons.Default.Style, "Template", true) { presets = true }
        }
        if (t != null) TextStyleControls(vm, t)
        else Text("Ketuk \"Tambah\", atau pilih teks di timeline. Seret teks di preview untuk memindahkannya.", fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        UnavailableChips(listOf("Gradient teks"), onUnavailable)
    }
    if (editing && t != null) TextEditDialog(t.text, { editing = false }) { txt -> vm.commitText(t.id) { it.copy(text = txt) }; editing = false }
    if (fontPick && t != null) FontPickerDialog(t.font, { fontPick = false }) { key -> vm.commitText(t.id) { it.copy(font = key) }; fontPick = false }
    if (presets) {
        val list = remember(presets) { vm.presets() }
        AlertDialog(onDismissRequest = { presets = false }, title = { Text("Template teks") },
            text = {
                if (list.isEmpty()) Text("Belum ada template. Pilih teks lalu ketuk \"Simpan template\".")
                else Column(Modifier.verticalScrollCompat()) {
                    list.forEachIndexed { i, pr ->
                        TextButton({ vm.applyPreset(pr); presets = false }) { Text("Template ${i + 1} • ${pr.text.take(14)} • ${(pr.size * 100).toInt()}%") }
                    }
                }
            }, confirmButton = { TextButton({ presets = false }) { Text("Tutup") } })
    }
}

@Composable private fun Modifier.verticalScrollCompat(): Modifier = this.then(Modifier.heightIn(max = 300.dp)).then(
    Modifier.verticalScroll(rememberScrollState()))

@Composable
private fun TextStyleControls(vm: EditorViewModel, t: TextClip) {
    val up = { f: (TextClip) -> TextClip -> vm.updateText(t.id, f) }
    LabeledSlider("Ukuran", t.size, 0.02f..0.2f, "${(t.size * 100).toInt()}", { v -> up { it.copy(size = v) } }, vm::commitLive)
    ColorRow("Warna", t.color) { c -> vm.commitText(t.id) { it.copy(color = c) } }
    LabeledSlider("Opacity", t.opacity, 0f..1f, "${(t.opacity * 100).toInt()}%", { v -> up { it.copy(opacity = v) } }, vm::commitLive)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(t.bold, { vm.commitText(t.id) { it.copy(bold = !it.bold) } }, { Text("Bold") })
        FilterChip(t.italic, { vm.commitText(t.id) { it.copy(italic = !it.italic) } }, { Text("Italic") })
        FilterChip(t.shadow, { vm.commitText(t.id) { it.copy(shadow = !it.shadow) } }, { Text("Shadow") })
        FilterChip(t.glow, { vm.commitText(t.id) { it.copy(glow = !it.glow) } }, { Text("Glow") })
        listOf("Kiri", "Tengah", "Kanan").forEachIndexed { i, l ->
            FilterChip(t.align == i, { vm.commitText(t.id) { it.copy(align = i) } }, { Text(l) })
        }
    }
    LabeledSlider("Outline", t.outlineWidth, 0f..0.3f, "${(t.outlineWidth * 100).toInt()}", { v -> up { it.copy(outlineWidth = v) } }, vm::commitLive)
    if (t.outlineWidth > 0f) ColorRow("Wrn outline", t.outlineColor) { c -> vm.commitText(t.id) { it.copy(outlineColor = c) } }
    ColorRow("Latar", t.bgColor, allowNone = true) { c -> vm.commitText(t.id) { it.copy(bgColor = if (c == 0) 0 else (c and 0xFFFFFF) or 0xB3000000.toInt()) } }
    LabeledSlider("Tinggi baris", t.lineHeight, 0.8f..2f, "%.1f".format(t.lineHeight), { v -> up { it.copy(lineHeight = v) } }, vm::commitLive)
    LabeledSlider("Spasi huruf", t.letterSpacing, 0f..0.3f, "%.2f".format(t.letterSpacing), { v -> up { it.copy(letterSpacing = v) } }, vm::commitLive)
    LabeledSlider("Posisi X", t.x, 0f..1f, "${(t.x * 100).toInt()}", { v -> up { it.copy(x = v) } }, vm::commitLive)
    LabeledSlider("Posisi Y", t.y, 0f..1f, "${(t.y * 100).toInt()}", { v -> up { it.copy(y = v) } }, vm::commitLive)
    LabeledSlider("Durasi", t.durationMs / 1000f, 0.5f..15f, "%.1fs".format(t.durationMs / 1000f),
        { v -> up { it.copy(durationMs = (v * 1000).toLong()) } }, vm::commitLive)
    Text("Animasi masuk", fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, top = 4.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextAnim.entries.forEach { a -> FilterChip(t.animIn == a, { vm.commitText(t.id) { it.copy(animIn = a) } }, { Text(animLabels[a] ?: "") }) }
    }
    Text("Animasi keluar", fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, top = 4.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextAnim.entries.forEach { a -> FilterChip(t.animOut == a, { vm.commitText(t.id) { it.copy(animOut = a) } }, { Text(animLabels[a] ?: "") }) }
    }
}

@Composable
fun TextEditDialog(initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Isi teks") },
        text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 6) },
        confirmButton = { TextButton({ onOk(text) }) { Text("Simpan") } },
        dismissButton = { TextButton(onDismiss) { Text("Batal") } })
}

@Composable
fun FontPickerDialog(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val fonts = remember { FontStore.all(ctx) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Pilih font") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                var lastCat = ""
                fonts.forEach { f ->
                    if (f.category != lastCat) { Text(f.category, color = Cyan, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)); lastCat = f.category }
                    val ff = FontFamily(FontStore.typeface(ctx, f.key, false, false))
                    Row(Modifier.fillMaxWidth().clickable { onPick(f.key) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Halo Dunia 123 Aa", fontFamily = ff, fontSize = 20.sp)
                            Text(f.label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (f.key == current) Icon(Icons.Default.Check, null, tint = Cyan)
                    }
                }
            }
        }, confirmButton = { TextButton(onDismiss) { Text("Tutup") } })
}

// ------------------------------------------------------------------ CAPTION
@Composable
fun CaptionPanel(vm: EditorViewModel, s: EditorState, onImportSubs: () -> Unit, onExportSrt: () -> Unit,
                 onExportVtt: () -> Unit, onUnavailable: (String) -> Unit) {
    val p = s.project ?: return
    val caps = p.texts.filter { it.isCaption }.sortedBy { it.startMs }
    var editId by remember { mutableStateOf<String?>(null) }
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            ToolBtn(Icons.Default.Add, "Tambah") { vm.addText(true) }
            ToolBtn(Icons.Default.UploadFile, "Impor SRT/VTT", true, onImportSubs)
            ToolBtn(Icons.Default.Download, "Ekspor SRT", caps.isNotEmpty(), onExportSrt)
            ToolBtn(Icons.Default.Download, "Ekspor VTT", caps.isNotEmpty(), onExportVtt)
            ToolBtn(Icons.Default.Delete, "Hapus", s.sel?.kind == SelKind.TEXT, vm::delete)
        }
        Text("Gaya caption", fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CapStyle.entries.forEach { st -> AssistChip({ if (caps.isEmpty()) vm.msg("Tambah caption dulu") else vm.applyCapStyleAll(st) }, { Text(st.label) }) }
        }
        UnavailableChips(listOf("Auto caption (STT)", "Karaoke", "Highlight kata"), onUnavailable)
        if (caps.isEmpty()) Text("Belum ada caption. Tambah manual atau impor file SRT/VTT.", fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp))
        caps.forEach { c ->
            val on = s.sel?.id == c.id
            Row(Modifier.fillMaxWidth().background(if (on) SurfHigh else Color.Transparent)
                .clickable { vm.select(Sel(SelKind.TEXT, c.id)); vm.setPlayhead(c.startMs); editId = c.id }
                .padding(horizontal = 12.dp, vertical = 6.dp)) {
                Text("${formatTime(c.startMs)}–${formatTime(c.endMs)}", fontSize = 11.sp, color = Cyan, modifier = Modifier.width(110.dp))
                Text(c.text.replace('\n', ' '), fontSize = 12.sp, maxLines = 1)
            }
        }
    }
    val ec = caps.firstOrNull { it.id == editId }
    if (ec != null) CaptionEditDialog(ec, { editId = null }) { text, st, en ->
        vm.commitText(ec.id) { it.copy(text = text, startMs = st, durationMs = (en - st).coerceAtLeast(200)) }; editId = null
    }
}

@Composable
fun CaptionEditDialog(c: TextClip, onDismiss: () -> Unit, onOk: (String, Long, Long) -> Unit) {
    var text by remember(c.id) { mutableStateOf(c.text) }
    var st by remember(c.id) { mutableStateOf("%.2f".format(c.startMs / 1000.0)) }
    var en by remember(c.id) { mutableStateOf("%.2f".format(c.endMs / 1000.0)) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Edit caption") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 5)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(st, { st = it }, Modifier.weight(1f), label = { Text("Mulai (detik)") }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(en, { en = it }, Modifier.weight(1f), label = { Text("Selesai (detik)") }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            }
        },
        confirmButton = {
            TextButton({
                val a = ((st.replace(',', '.').toDoubleOrNull() ?: c.startMs / 1000.0) * 1000).toLong()
                val b = ((en.replace(',', '.').toDoubleOrNull() ?: c.endMs / 1000.0) * 1000).toLong()
                onOk(text, a, b)
            }) { Text("Simpan") }
        }, dismissButton = { TextButton(onDismiss) { Text("Batal") } })
}

// ------------------------------------------------------------------ CANVAS
@Composable
fun CanvasPanel(vm: EditorViewModel, s: EditorState, showSafe: Boolean, onSafe: (Boolean) -> Unit, onUnavailable: (String) -> Unit) {
    val p = s.project ?: return
    val cv = p.canvas
    var custom by remember { mutableStateOf(false) }
    val presets = listOf(16 to 9, 9 to 16, 1 to 1, 4 to 5, 3 to 4)
    Column {
        Text("Rasio", fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, top = 4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.forEach { (w, h) -> FilterChip(cv.ratioW == w && cv.ratioH == h, { vm.setCanvas(cv.copy(ratioW = w, ratioH = h)) }, { Text("$w:$h") }) }
            FilterChip(presets.none { it.first == cv.ratioW && it.second == cv.ratioH }, { custom = true }, { Text("Custom") })
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(!cv.fill, { vm.setCanvas(cv.copy(fill = false)) }, { Text("Fit (utuh)") })
            FilterChip(cv.fill, { vm.setCanvas(cv.copy(fill = true)) }, { Text("Fill (potong)") })
        }
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Safe area guide", Modifier.weight(1f)); Switch(showSafe, onSafe)
        }
        Text("Area kosong saat Fit berwarna hitam.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp))
        UnavailableChips(listOf("Background warna/blur/gambar", "Reposition/rotate"), onUnavailable)
    }
    if (custom) {
        var w by remember { mutableStateOf(cv.ratioW.toString()) }
        var h by remember { mutableStateOf(cv.ratioH.toString()) }
        AlertDialog(onDismissRequest = { custom = false }, title = { Text("Rasio custom") },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(w, { w = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("Lebar") }, singleLine = true)
                    OutlinedTextField(h, { h = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("Tinggi") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton({
                    val a = w.toIntOrNull() ?: 0; val b = h.toIntOrNull() ?: 0
                    if (a in 1..64 && b in 1..64) { vm.setCanvas(cv.copy(ratioW = a, ratioH = b)); custom = false } else vm.msg("Masukkan angka 1–64")
                }) { Text("Terapkan") }
            }, dismissButton = { TextButton({ custom = false }) { Text("Batal") } })
    }
}
