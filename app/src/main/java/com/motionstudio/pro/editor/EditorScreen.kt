@file:OptIn(UnstableApi::class)

package com.motionstudio.pro.editor

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.motionstudio.pro.data.*
import com.motionstudio.pro.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun Clip.toMediaItem(): MediaItem = MediaItem.Builder().setUri(uri).apply {
    if (type == ClipType.VIDEO) setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(inMs).setEndPositionMs(outMs).build())
    else setImageDurationMs(durationMs)
}.build()

private fun seekGlobal(player: ExoPlayer, clips: List<Clip>, ms: Long) {
    var start = 0L
    for ((i, c) in clips.withIndex()) {
        if (ms < start + c.durationMs || i == clips.lastIndex) {
            if (i < player.mediaItemCount) player.seekTo(i, (ms - start).coerceIn(0, c.durationMs)); return
        }
        start += c.durationMs
    }
}

private fun globalPos(player: ExoPlayer, clips: List<Clip>): Long {
    val idx = player.currentMediaItemIndex.coerceIn(0, (clips.size - 1).coerceAtLeast(0))
    return clips.take(idx).sumOf { it.durationMs } + player.currentPosition.coerceAtLeast(0)
}

private fun clipAt(clips: List<Clip>, ms: Long): Clip? {
    var start = 0L
    for (c in clips) { if (ms < start + c.durationMs) return c; start += c.durationMs }
    return clips.lastOrNull()
}

private enum class Tab(val label: String) {
    EDIT("Edit"), AUDIO("Audio"), TEXT("Teks"), CAPTION("Caption"), CANVAS("Canvas"),
    FX("Efek"), FILTER("Filter"), ADJUST("Adjust"), TRANSITION("Transisi"), KEYFRAME("Keyframe")
}

private val later = listOf("Chroma Key" to "Tahap 4", "Mask" to "Tahap 4", "Tracking" to "Tahap 4", "AI" to "Tahap 4")

@Composable
fun EditorScreen(id: String, onBack: () -> Unit, onExport: (String) -> Unit, vm: EditorViewModel = viewModel()) {
    val ctx = LocalContext.current
    val s by vm.state.collectAsStateWithLifecycle()
    val p = s.project
    val clips = p?.clips ?: emptyList()
    val audio = p?.audio ?: emptyList()
    val texts = p?.texts ?: emptyList()
    val total = p?.durationMs ?: 0L
    val sel = s.sel
    val selClip = if (sel != null && sel.kind == SelKind.CLIP) clips.firstOrNull { it.id == sel.id } else null
    val selText = if (sel != null && sel.kind == SelKind.TEXT) texts.firstOrNull { it.id == sel.id } else null
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(id) { vm.load(id) }
    LaunchedEffect(s.message) { s.message?.let { snack.showSnackbar(it); vm.consumeMessage() } }

    val fxSrc = remember { PreviewFxSource() }
    var before by remember { mutableStateOf(false) }
    var fxFailed by remember { mutableStateOf(false) }
    val needFx = !fxFailed && clips.indices.any { FxResolver.needsShader(clips, it) }
    val needFxState = rememberUpdatedState(needFx)
    var stopAt by remember { mutableLongStateOf(-1L) }
    SideEffect { fxSrc.clips = clips; fxSrc.timeMs = s.playheadMs; fxSrc.enabled = !before }
    val player = remember { ExoPlayer.Builder(ctx).build() }
    val audioPrev = remember { AudioPreview(ctx) }
    var isPlaying by remember { mutableStateOf(false) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(p: Boolean) { isPlaying = p }
            override fun onPlayerError(error: PlaybackException) {
                if (needFxState.value) {
                    fxFailed = true
                    player.setVideoEffects(emptyList())
                    player.prepare()
                    vm.msg("Efek GPU gagal di preview (${error.errorCodeName}); preview ditampilkan tanpa efek.")
                }
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release(); audioPrev.release() }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) { player.pause(); audioPrev.pauseAll(); vm.flush() } }
        lifecycle.addObserver(o); onDispose { lifecycle.removeObserver(o); vm.flush() }
    }

    val mediaKey = clips.map { Triple(it.id, it.uri, it.inMs to it.outMs) }
    LaunchedEffect(mediaKey) {
        if (clips.isEmpty()) player.clearMediaItems()
        else { player.setMediaItems(clips.map { it.toMediaItem() }); player.prepare(); seekGlobal(player, clips, vm.state.value.playheadMs) }
    }
    LaunchedEffect(audio) { audioPrev.sync(audio) }
    LaunchedEffect(needFx) { player.setVideoEffects(if (needFx) listOf(ClipFxEffect { previewResolver(fxSrc) }) else emptyList()) }
    val fxKey = clips.map { it.fx }
    LaunchedEffect(fxKey, before) {
        if (!isPlaying && clips.isNotEmpty()) { delay(60); seekGlobal(player, clips, vm.state.value.playheadMs) }
    }
    LaunchedEffect(isPlaying, clips) {
        while (isPlaying) {
            val ph = globalPos(player, clips)
            vm.setPlayhead(ph)
            if (stopAt >= 0 && ph >= stopAt) { player.pause(); stopAt = -1L }
            delay(33)
        }
    }
    LaunchedEffect(s.playheadMs, isPlaying, audio, clips) {
        audioPrev.update(audio, s.playheadMs, isPlaying)
        player.volume = clipAt(clips, s.playheadMs)?.volume ?: 1f
    }

    var tab by remember { mutableStateOf(Tab.EDIT) }
    var dpPerSec by remember { mutableFloatStateOf(60f) }
    var showTrim by remember { mutableStateOf(false) }
    var showVoice by remember { mutableStateOf(false) }
    var showSafe by remember { mutableStateOf(false) }
    val soon = { name: String -> scope.launch { snack.showSnackbar("$name belum tersedia") }; Unit }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { vm.importUris(it) }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.addAudio(it) }
    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? -> if (u != null) vm.importFont(u) }
    val pickSubs = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
        if (u != null) {
            val txt = try { ctx.contentResolver.openInputStream(u)?.bufferedReader()?.use { it.readText() } } catch (_: Exception) { null }
            if (txt != null) vm.importSubs(txt) else vm.msg("File tidak bisa dibaca")
        }
    }
    fun write(u: Uri?, text: String) {
        if (u == null) return
        try { ctx.contentResolver.openOutputStream(u)?.use { it.write(text.toByteArray()) }; vm.msg("Subtitle tersimpan") }
        catch (_: Exception) { vm.msg("Gagal menyimpan file") }
    }
    val saveSrt = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { u -> write(u, vm.subsText(false)) }
    val saveVtt = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/vtt")) { u -> write(u, vm.subsText(true)) }

    val importMedia = { pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
    val seek = { ms: Long -> vm.setPlayhead(ms); seekGlobal(player, clips, ms) }
    val resolver = remember(ctx) { FontStore.resolver(ctx) }

    val tClip = selClip ?: FxResolver.locate(clips, s.playheadMs)?.let { clips[it.first] }
    val tStart = if (tClip != null) clips.takeWhile { it.id != tClip.id }.sumOf { it.durationMs } else 0L
    val tLocal = (s.playheadMs - tStart).coerceIn(0, tClip?.durationMs ?: 0L)
    val previewTransition = {
        if (tClip != null) {
            val boundary = tStart + tClip.durationMs
            val half = tClip.fx.transition.durationMs / 2
            seek((boundary - half - 300).coerceAtLeast(0))
            stopAt = (boundary + half + 300).coerceAtMost(total)
            player.play()
        }
        Unit
    }

    Scaffold(containerColor = Bg, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali") }
                Text(p?.name ?: "Memuat…", Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleMedium)
                Button({ vm.flush(); player.pause(); onExport(id) }, enabled = clips.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Purple)) { Text("Ekspor") }
                Spacer(Modifier.width(8.dp))
            }

            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).background(Color.Black), Alignment.Center) {
                val cv = p?.canvas ?: CanvasSpec()
                val frame = if (cv.ratio > maxWidth / maxHeight) Modifier.fillMaxWidth().aspectRatio(cv.ratio)
                else Modifier.fillMaxHeight().aspectRatio(cv.ratio)
                Box(frame.background(Color(0xFF050508))) {
                    AndroidView({ c -> PlayerView(c).apply { useController = false; this.player = player } },
                        Modifier.fillMaxSize(), update = {
                            it.resizeMode = if (cv.fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                        })
                    Canvas(Modifier.fillMaxSize().pointerInput(selText?.id) {
                        val tid = selText?.id ?: return@pointerInput
                        detectDragGestures(onDragEnd = { vm.commitLive() }, onDragCancel = { vm.commitLive() }) { change, drag ->
                            change.consume()
                            val w = size.width.toFloat(); val h = size.height.toFloat()
                            vm.updateText(tid) { it.copy(x = (it.x + drag.x / w).coerceIn(0f, 1f), y = (it.y + drag.y / h).coerceIn(0f, 1f)) }
                        }
                    }) {
                        drawIntoCanvas { c -> TextRenderer.draw(c.nativeCanvas, size.width, size.height, texts, s.playheadMs, resolver) }
                        if (showSafe) {
                            val top = if (cv.ratio < 1f) 0.12f else 0.06f; val bottom = if (cv.ratio < 1f) 0.2f else 0.06f; val side = 0.05f
                            drawRect(Cyan, Offset(size.width * side, size.height * top),
                                Size(size.width * (1 - 2 * side), size.height * (1 - top - bottom)),
                                style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
                        }
                    }
                    if (clips.isEmpty()) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Belum ada media", color = Color.Gray); Spacer(Modifier.height(8.dp))
                        Button(importMedia) { Text("Impor video / foto") }
                    }
                    if (s.busy) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Cyan)
                }
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({
                    if (isPlaying) player.pause() else if (clips.isNotEmpty()) {
                        if (s.playheadMs >= total - 50) seek(0); player.play()
                    }
                }) { Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play/Pause", tint = Cyan) }
                Text("${formatTime(s.playheadMs)} / ${formatTime(total)}", fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                IconButton({ dpPerSec = (dpPerSec / 1.4f).coerceIn(8f, 600f) }) { Icon(Icons.Default.ZoomOut, "Zoom out") }
                IconButton({ dpPerSec = (dpPerSec * 1.4f).coerceIn(8f, 600f) }) { Icon(Icons.Default.ZoomIn, "Zoom in") }
            }

            if (p != null) Timeline(p, sel, s.playheadMs, dpPerSec,
                onZoom = { dpPerSec = (dpPerSec * it).coerceIn(8f, 600f) },
                onSelect = { vm.select(it) }, onSeek = seek, modifier = Modifier.fillMaxWidth().height(150.dp))

            LazyRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(horizontal = 12.dp)) {
                items(Tab.entries.size) { i ->
                    val t = Tab.entries[i]
                    FilterChip(tab == t, { tab = t }, { Text(t.label) })
                }
                items(later.size) { i ->
                    val (name, phase) = later[i]
                    AssistChip({ scope.launch { snack.showSnackbar("$name belum tersedia ($phase)") } }, { Text(name) },
                        colors = AssistChipDefaults.assistChipColors(labelColor = MaterialTheme.colorScheme.onSurfaceVariant))
                }
            }

            Column(Modifier.fillMaxWidth().heightIn(max = 230.dp).background(Surf).verticalScroll(rememberScrollState())) {
                when (tab) {
                    Tab.EDIT -> {
                        EditPanel(vm, s, importMedia) { showTrim = !showTrim }
                        if (showTrim && selClip != null) {
                            var range by remember(selClip.id, selClip.inMs, selClip.outMs) {
                                mutableStateOf(selClip.inMs.toFloat()..selClip.outMs.toFloat())
                            }
                            Column(Modifier.fillMaxWidth().background(SurfHigh).padding(horizontal = 16.dp, vertical = 6.dp)) {
                                Text("Trim: ${formatTime(range.start.toLong())} – ${formatTime(range.endInclusive.toLong())} " +
                                    "(${formatTime((range.endInclusive - range.start).toLong())})", fontSize = 12.sp)
                                RangeSlider(range, { range = it }, valueRange = 0f..selClip.sourceDurationMs.toFloat(),
                                    onValueChangeFinished = { vm.trim(selClip.id, range.start.toLong(), range.endInclusive.toLong()) })
                            }
                        }
                    }
                    Tab.AUDIO -> AudioPanel(vm, s, { pickAudio.launch(arrayOf("audio/*")) }, { showVoice = true }, soon)
                    Tab.TEXT -> TextPanel(vm, s, { pickFont.launch(arrayOf("*/*")) }, soon)
                    Tab.CAPTION -> CaptionPanel(vm, s, { pickSubs.launch(arrayOf("*/*")) },
                        { saveSrt.launch("caption.srt") }, { saveVtt.launch("caption.vtt") }, soon)
                    Tab.CANVAS -> CanvasPanel(vm, s, showSafe, { showSafe = it }, soon)
                    Tab.FX -> EffectsPanel(vm, tClip, tLocal)
                    Tab.FILTER -> FilterPanel(vm, tClip)
                    Tab.ADJUST -> AdjustPanel(vm, tClip, before, { before = it }, soon)
                    Tab.TRANSITION -> TransitionPanel(vm, tClip, tClip != null && tClip.id == clips.lastOrNull()?.id, previewTransition, soon)
                    Tab.KEYFRAME -> KeyframePanel(vm, tClip, s.playheadMs, tStart)
                }
            }
        }
    }

    if (showVoice) VoiceOverDialog(
        initialStartMs = s.playheadMs,
        onPlay = { if (vm.state.value.playheadMs >= total - 50) seek(0); player.play() },
        onPause = { player.pause() }, onSeek = seek,
        onDone = { f, st -> vm.addVoice(f, st); showVoice = false },
        onDismiss = { showVoice = false },
    )
}
