package com.motionstudio.pro.editor

import android.app.Application
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.motionstudio.pro.MotionApp
import com.motionstudio.pro.data.*
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class SelKind { CLIP, AUDIO, TEXT }
data class Sel(val kind: SelKind, val id: String)

data class EditorState(
    val project: Project? = null,
    val sel: Sel? = null,
    val playheadMs: Long = 0,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
)

enum class CapStyle(val label: String) { CLASSIC("Klasik"), BOX("Kotak"), YELLOW("Kuning"), NEON("Neon"), CINEMA("Sinema") }

fun applyCapStyle(c: TextClip, s: CapStyle): TextClip = when (s) {
    CapStyle.CLASSIC -> c.copy(font = "sans-medium", color = 0xFFFFFFFF.toInt(), outlineColor = 0xFF000000.toInt(), outlineWidth = 0.14f,
        bgColor = 0, shadow = false, glow = false, bold = true, italic = false, animIn = TextAnim.NONE, size = 0.05f)
    CapStyle.BOX -> c.copy(font = "sans-medium", color = 0xFFFFFFFF.toInt(), outlineWidth = 0f, bgColor = 0xB3000000.toInt(),
        shadow = false, glow = false, bold = true, italic = false, animIn = TextAnim.NONE, size = 0.045f)
    CapStyle.YELLOW -> c.copy(font = "display", color = 0xFFFFE600.toInt(), outlineColor = 0xFF000000.toInt(), outlineWidth = 0.16f,
        bgColor = 0, shadow = false, glow = false, bold = false, italic = false, animIn = TextAnim.NONE, size = 0.055f)
    CapStyle.NEON -> c.copy(font = "sans-medium", color = 0xFF22D3EE.toInt(), outlineWidth = 0f, bgColor = 0,
        shadow = false, glow = true, bold = true, italic = false, animIn = TextAnim.POP, size = 0.05f)
    CapStyle.CINEMA -> c.copy(font = "serif", color = 0xFFFFFFFF.toInt(), outlineWidth = 0f, bgColor = 0,
        shadow = true, glow = false, bold = false, italic = true, animIn = TextAnim.FADE, animOut = TextAnim.FADE, size = 0.045f, y = 0.9f)
}

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as MotionApp).repo
    private val _state = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = _state.asStateFlow()
    /** Tugas analisis berjalan (nama, progres 0..1) — tracking, scene detection, stabilisasi, reframe. */
    val task = MutableStateFlow<Pair<String, Float>?>(null)
    var taskJob: Job? = null
    fun cancelTask() { taskJob?.cancel(); task.value = null }

    private val undo = ArrayDeque<Project>()
    private val redo = ArrayDeque<Project>()
    private var liveBase: Project? = null
    private var saveJob: Job? = null
    private var loadedId: String? = null
    private val MIN = 100L
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val project get() = _state.value.project
    private fun newId() = UUID.randomUUID().toString()

    fun load(id: String) {
        if (loadedId == id) return
        loadedId = id
        viewModelScope.launch {
            val p = repo.get(id)
            if (p == null) _state.update { it.copy(message = "Proyek tidak ditemukan atau rusak") }
            else _state.update { EditorState(project = p) }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }
    fun msg(m: String) = _state.update { it.copy(message = m) }

    private fun validSel(p: Project, s: Sel?): Sel? {
        if (s == null) return null
        val ok = when (s.kind) {
            SelKind.CLIP -> p.clips.any { it.id == s.id }
            SelKind.AUDIO -> p.audio.any { it.id == s.id }
            SelKind.TEXT -> p.texts.any { it.id == s.id }
        }
        return if (ok) s else null
    }

    private fun setProject(np: Project, sel: Sel? = _state.value.sel) {
        _state.update {
            it.copy(project = np, sel = validSel(np, sel), playheadMs = it.playheadMs.coerceIn(0, np.durationMs),
                canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty())
        }
        scheduleSave()
    }

    private fun commit(np: Project, sel: Sel? = _state.value.sel) {
        val cur = project ?: return
        val base = liveBase ?: cur
        liveBase = null
        undo.addLast(base); if (undo.size > 100) undo.removeFirst()
        redo.clear()
        setProject(np, sel)
    }

    fun mutate(f: (Project) -> Project) { val p = project ?: return; commit(f(p)) }

    /** Edit sementara (slider/drag) tanpa mengisi undo; panggil commitLive() saat selesai. */
    fun live(f: (Project) -> Project) {
        val p = project ?: return
        if (liveBase == null) liveBase = p
        setProject(f(p))
    }

    fun commitLive() {
        val b = liveBase ?: return
        liveBase = null
        if (b != project) { undo.addLast(b); if (undo.size > 100) undo.removeFirst(); redo.clear() }
        _state.update { it.copy(canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty()) }
        scheduleSave()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch { delay(500); project?.let { repo.save(it) } }
    }

    fun flush() { saveJob?.cancel(); project?.let(repo::saveAsync) }

    fun undo() { val prev = undo.removeLastOrNull() ?: return; liveBase = null; project?.let { redo.addLast(it) }; setProject(prev) }
    fun redo() { val next = redo.removeLastOrNull() ?: return; liveBase = null; project?.let { undo.addLast(it) }; setProject(next) }

    fun select(s: Sel?) = _state.update { it.copy(sel = s) }
    fun setPlayhead(ms: Long) = _state.update { it.copy(playheadMs = ms.coerceIn(0, it.project?.durationMs ?: 0)) }

    // ---------- media utama ----------
    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val ok = withContext(Dispatchers.IO) { uris.mapNotNull { MediaImporter.import(getApplication(), it) } }
            project?.let { p ->
                if (ok.isNotEmpty()) {
                    var canvas = p.canvas
                    if (p.clips.isEmpty() && canvas == CanvasSpec() && ok.first().height > ok.first().width) canvas = CanvasSpec(9, 16)
                    commit(p.copy(clips = p.clips + ok, canvas = canvas), Sel(SelKind.CLIP, ok.last().id))
                }
            }
            val failed = uris.size - ok.size
            _state.update { it.copy(busy = false, message = if (failed > 0) "$failed file tidak didukung atau gagal dibaca" else null) }
        }
    }

    fun trim(id: String, inMs: Long, outMs: Long) {
        val p = project ?: return
        val c = p.clips.firstOrNull { it.id == id } ?: return
        val i = inMs.coerceIn(0, c.sourceDurationMs); val o = outMs.coerceIn(0, c.sourceDurationMs)
        if (o - i < MIN || (i == c.inMs && o == c.outMs)) return
        commit(p.copy(clips = p.clips.map { if (it.id == id) it.copy(inMs = i, outMs = o, ramp = Spd.subRamp(it, i, o)) else it }))
    }

    fun setClipVolume(id: String, v: Float) = live { p -> p.copy(clips = p.clips.map { if (it.id == id) it.copy(volume = v) else it }) }

    fun move(dir: Int) {
        val p = project ?: return; val s = _state.value.sel ?: return
        if (s.kind != SelKind.CLIP) return
        val i = p.clips.indexOfFirst { it.id == s.id }; val j = i + dir
        if (i < 0 || j !in p.clips.indices) return
        val m = p.clips.toMutableList(); m[i] = p.clips[j]; m[j] = p.clips[i]; commit(p.copy(clips = m))
    }

    // ---------- operasi umum berdasarkan seleksi ----------
    fun split() {
        val p = project ?: return; val ph = _state.value.playheadMs
        val sel = _state.value.sel
        val sid = sel?.id ?: ""
        when (sel?.kind) {
            SelKind.AUDIO -> {
                val a = p.audio.firstOrNull { it.id == sid } ?: return
                if (ph <= a.startMs + MIN || ph >= a.endMs - MIN) { msg("Geser playhead ke dalam klip audio"); return }
                val cut = a.inMs + (ph - a.startMs)
                val a1 = a.copy(outMs = cut, fadeOutMs = 0); val a2 = a.copy(id = newId(), startMs = ph, inMs = cut, fadeInMs = 0)
                commit(p.copy(audio = p.audio.flatMap { if (it.id == a.id) listOf(a1, a2) else listOf(it) }), Sel(SelKind.AUDIO, a1.id))
            }
            SelKind.TEXT -> {
                val t = p.texts.firstOrNull { it.id == sid } ?: return
                if (ph <= t.startMs + MIN || ph >= t.endMs - MIN) { msg("Geser playhead ke dalam klip teks"); return }
                val t1 = t.copy(durationMs = ph - t.startMs); val t2 = t.copy(id = newId(), startMs = ph, durationMs = t.endMs - ph)
                commit(p.copy(texts = p.texts.flatMap { if (it.id == t.id) listOf(t1, t2) else listOf(it) }), Sel(SelKind.TEXT, t1.id))
            }
            else -> {
                var start = 0L
                for ((i, c) in p.clips.withIndex()) {
                    val end = start + c.durationMs
                    if (ph > start && ph < end) {
                        val cut = c.inMs + Spd.outToSrc(c, ph - start)
                        if (cut - c.inMs < MIN || c.outMs - cut < MIN) { msg("Potongan terlalu pendek"); return }
                        val a = c.copy(outMs = cut, ramp = Spd.subRamp(c, c.inMs, cut), fx = c.fx.copy(transition = Transition()))
                        val shift = a.durationMs
                        val b = c.copy(id = newId(), inMs = cut, ramp = Spd.subRamp(c, cut, c.outMs),
                            fx = c.fx.copy(keys = c.fx.keys.mapValues { (_, l) -> l.map { k -> k.copy(tMs = k.tMs - shift) } }))
                        commit(p.copy(clips = p.clips.take(i) + a + b + p.clips.drop(i + 1)), Sel(SelKind.CLIP, a.id)); return
                    }
                    start = end
                }
                msg("Geser playhead ke dalam klip untuk memotong")
            }
        }
    }

    fun duplicate() {
        val p = project ?: return; val s = _state.value.sel ?: return
        when (s.kind) {
            SelKind.CLIP -> {
                val i = p.clips.indexOfFirst { it.id == s.id }; if (i < 0) return
                val c = p.clips[i].copy(id = newId())
                commit(p.copy(clips = p.clips.take(i + 1) + c + p.clips.drop(i + 1)), Sel(SelKind.CLIP, c.id))
            }
            SelKind.AUDIO -> p.audio.firstOrNull { it.id == s.id }?.let { a ->
                val c = a.copy(id = newId(), startMs = a.endMs); commit(p.copy(audio = p.audio + c), Sel(SelKind.AUDIO, c.id))
            }
            SelKind.TEXT -> p.texts.firstOrNull { it.id == s.id }?.let { t ->
                val c = t.copy(id = newId(), startMs = t.endMs); commit(p.copy(texts = p.texts + c), Sel(SelKind.TEXT, c.id))
            }
        }
    }

    fun delete() {
        val p = project ?: return; val s = _state.value.sel ?: return
        commit(when (s.kind) {
            SelKind.CLIP -> p.copy(clips = p.clips.filter { it.id != s.id })
            SelKind.AUDIO -> p.copy(audio = p.audio.filter { it.id != s.id })
            SelKind.TEXT -> p.copy(texts = p.texts.filter { it.id != s.id })
        }, null)
    }

    fun startAtPlayhead() {
        val ph = _state.value.playheadMs; val s = _state.value.sel ?: return
        when (s.kind) {
            SelKind.AUDIO -> mutate { p -> p.copy(audio = p.audio.map { if (it.id == s.id) it.copy(startMs = ph) else it }) }
            SelKind.TEXT -> mutate { p -> p.copy(texts = p.texts.map { if (it.id == s.id) it.copy(startMs = ph) else it }) }
            else -> msg("Pilih klip audio atau teks")
        }
    }

    // ---------- audio ----------
    fun addAudio(uris: List<Uri>) {
        val start = _state.value.playheadMs
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val ok = withContext(Dispatchers.IO) { uris.mapNotNull { AudioImporter.fromUri(getApplication(), it, AudioKind.MUSIC, start) } }
            project?.let { p -> if (ok.isNotEmpty()) commit(p.copy(audio = p.audio + ok), Sel(SelKind.AUDIO, ok.last().id)) }
            val failed = uris.size - ok.size
            _state.update { it.copy(busy = false, message = if (failed > 0) "$failed file audio tidak didukung atau tidak punya suara" else null) }
        }
    }

    fun addVoice(file: File, startMs: Long) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val a = withContext(Dispatchers.IO) { AudioImporter.fromUri(getApplication(), file.toUri(), AudioKind.VOICE, startMs) }
            project?.let { p -> if (a != null) commit(p.copy(audio = p.audio + a), Sel(SelKind.AUDIO, a.id)) else msg("Rekaman gagal disimpan") }
            _state.update { it.copy(busy = false) }
        }
    }

    fun updateAudio(id: String, f: (AudioClip) -> AudioClip) = live { p -> p.copy(audio = p.audio.map { if (it.id == id) f(it) else it }) }

    // ---------- teks & caption ----------
    fun addText(caption: Boolean = false) {
        val p = project ?: return
        val ph = _state.value.playheadMs
        val dur = if (caption) 2000L else 3000L
        val t = TextClip(newId(), if (caption) "Caption baru" else "Teks baru", ph, dur,
            size = if (caption) 0.05f else 0.08f, y = if (caption) 0.85f else 0.5f,
            outlineWidth = if (caption) 0.14f else 0f, bold = caption, isCaption = caption)
        commit(p.copy(texts = p.texts + t), Sel(SelKind.TEXT, t.id))
    }

    fun updateText(id: String, f: (TextClip) -> TextClip) = live { p -> p.copy(texts = p.texts.map { if (it.id == id) f(it) else it }) }
    fun commitText(id: String, f: (TextClip) -> TextClip) = mutate { p -> p.copy(texts = p.texts.map { if (it.id == id) f(it) else it }) }

    fun applyCapStyleAll(s: CapStyle) = mutate { p -> p.copy(texts = p.texts.map { if (it.isCaption) applyCapStyle(it, s) else it }) }

    fun importSubs(text: String) {
        val p = project ?: return
        val items = parseSubs(text)
        if (items.isEmpty()) { msg("Tidak ada subtitle yang terbaca"); return }
        val base = TextClip("", "", 0, 0, size = 0.05f, y = 0.85f, outlineWidth = 0.14f, bold = true, isCaption = true)
        val caps = items.map { (s, e, t) -> base.copy(id = newId(), text = t, startMs = s, durationMs = (e - s).coerceAtLeast(300)) }
        commit(p.copy(texts = p.texts + caps))
        msg("${caps.size} caption diimpor")
    }

    fun subsText(vtt: Boolean): String {
        val caps = project?.texts?.filter { it.isCaption }?.sortedBy { it.startMs } ?: emptyList()
        val sb = StringBuilder(if (vtt) "WEBVTT\n\n" else "")
        caps.forEachIndexed { i, c ->
            if (!vtt) sb.append(i + 1).append('\n')
            sb.append(ts(c.startMs, vtt)).append(" --> ").append(ts(c.endMs, vtt)).append('\n').append(c.text).append("\n\n")
        }
        return sb.toString()
    }

    private fun ts(ms: Long, vtt: Boolean): String {
        val h = ms / 3600000; val m = (ms / 60000) % 60; val s = (ms / 1000) % 60; val r = ms % 1000
        return "%02d:%02d:%02d%s%03d".format(h, m, s, if (vtt) "." else ",", r)
    }

    private fun parseTs(s: String): Long {
        val parts = s.trim().replace(',', '.').split(':')
        val sec = parts.last().toDoubleOrNull() ?: return 0
        val m = parts.getOrNull(parts.size - 2)?.toLongOrNull() ?: 0
        val h = parts.getOrNull(parts.size - 3)?.toLongOrNull() ?: 0
        return h * 3600000 + m * 60000 + (sec * 1000).toLong()
    }

    private fun parseSubs(text: String): List<Triple<Long, Long, String>> {
        val out = mutableListOf<Triple<Long, Long, String>>()
        for (block in text.replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n\\s*\n"))) {
            val lines = block.trim().split('\n')
            val ti = lines.indexOfFirst { "-->" in it }
            if (ti < 0) continue
            val times = lines[ti].split("-->")
            if (times.size < 2) continue
            val s = parseTs(times[0]); val e = parseTs(times[1].trim().split(' ')[0])
            val t = lines.drop(ti + 1).joinToString("\n").trim()
            if (t.isNotEmpty() && e > s) out += Triple(s, e, t)
        }
        return out
    }

    // template teks
    private fun presetFile() = File(getApplication<Application>().filesDir, "text_presets.json")
    fun presets(): List<TextClip> = try { json.decodeFromString<List<TextClip>>(presetFile().readText()) } catch (_: Exception) { emptyList() }
    fun savePreset(t: TextClip) {
        presetFile().writeText(json.encodeToString(presets() + t.copy(id = newId())))
        msg("Template tersimpan")
    }
    fun applyPreset(pr: TextClip) {
        val s = _state.value.sel ?: return
        if (s.kind == SelKind.TEXT) commitText(s.id) { it.withStyleOf(pr) } else msg("Pilih teks dulu")
    }

    fun importFont(uri: Uri) {
        viewModelScope.launch {
            val f = withContext(Dispatchers.IO) { FontStore.import(getApplication(), uri) }
            msg(if (f != null) "Font \"${f.label}\" ditambahkan" else "Font tidak valid (harus .ttf / .otf)")
        }
    }

    // ---------- efek / filter / adjust / transisi / keyframe ----------
    fun updateFx(id: String, f: (ClipFx) -> ClipFx) =
        live { p -> p.copy(clips = p.clips.map { if (it.id == id) it.copy(fx = f(it.fx)) else it }) }
    fun commitFx(id: String, f: (ClipFx) -> ClipFx) =
        mutate { p -> p.copy(clips = p.clips.map { if (it.id == id) it.copy(fx = f(it.fx)) else it }) }

    fun addEffect(clipId: String, type: String) {
        val c = project?.clips?.firstOrNull { it.id == clipId } ?: return
        if (c.fx.effects.size >= 4) { msg("Maksimal 4 efek per klip"); return }
        commitFx(clipId) { it.copy(effects = it.effects + FxSlot(newId(), type)) }
    }
    fun updateSlot(clipId: String, slotId: String, f: (FxSlot) -> FxSlot) =
        updateFx(clipId) { fx -> fx.copy(effects = fx.effects.map { if (it.id == slotId) f(it) else it }) }
    fun removeSlot(clipId: String, slotId: String) =
        commitFx(clipId) { fx -> fx.copy(effects = fx.effects.filter { it.id != slotId }, keys = fx.keys - "fx:$slotId") }

    /** Salin satu bagian pengaturan (adjust/filter/effects/transition) dari klip sumber ke semua klip. */
    fun applyAll(srcId: String, part: String) = mutate { p ->
        val src = p.clips.firstOrNull { it.id == srcId } ?: return@mutate p
        p.copy(clips = p.clips.map { c ->
            c.copy(fx = when (part) {
                "adjust" -> c.fx.copy(adjust = src.fx.adjust)
                "filter" -> c.fx.copy(filter = src.fx.filter)
                "effects" -> c.fx.copy(effects = src.fx.effects.map { it.copy(id = newId()) })
                "transition" -> c.fx.copy(transition = src.fx.transition)
                else -> c.fx
            })
        })
    }

    private fun favFile() = File(getApplication<Application>().filesDir, "filter_favs.txt")
    fun favorites(): Set<String> = try { favFile().readLines().filter { it.isNotBlank() }.toSet() } catch (_: Exception) { emptySet() }
    fun toggleFav(id: String): Set<String> {
        val s = favorites().toMutableSet()
        if (!s.add(id)) s.remove(id)
        try { favFile().writeText(s.joinToString("\n")) } catch (_: Exception) {}
        return s
    }

    private fun mapKeys(clipId: String, key: String, f: (List<Keyframe>) -> List<Keyframe>): (Project) -> Project = { p ->
        p.copy(clips = p.clips.map { c ->
            if (c.id != clipId) c else {
                val nl = f(c.fx.keys[key] ?: emptyList()).sortedBy { it.tMs }
                c.copy(fx = c.fx.copy(keys = if (nl.isEmpty()) c.fx.keys - key else c.fx.keys + (key to nl)))
            }
        })
    }
    fun toggleKey(clipId: String, key: String, t: Long, v: Float) = mutate(mapKeys(clipId, key) { l ->
        val i = l.indexOfFirst { abs(it.tMs - t) <= 60 }
        if (i >= 0) l.filterIndexed { j, _ -> j != i } else l + Keyframe(t, v)
    })
    fun setKey(clipId: String, key: String, t: Long, v: Float) = live(mapKeys(clipId, key) { l ->
        val i = l.indexOfFirst { abs(it.tMs - t) <= 60 }
        if (i >= 0) l.mapIndexed { j, k -> if (j == i) k.copy(v = v) else k } else l + Keyframe(t, v)
    })
    fun editKey(clipId: String, key: String, t: Long, isLive: Boolean, f: (Keyframe) -> Keyframe) {
        val tr = mapKeys(clipId, key) { l ->
            val i = l.indexOfFirst { abs(it.tMs - t) <= 60 }
            l.mapIndexed { j, k -> if (j == i) f(k) else k }
        }
        if (isLive) live(tr) else mutate(tr)
    }

    // ---------- canvas ----------
    fun setCanvas(c: CanvasSpec) = mutate { it.copy(canvas = c) }
}
