package com.motionstudio.pro.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.motionstudio.pro.data.Project
import com.motionstudio.pro.ui.*

/**
 * Timeline multi-lane: video/foto (utama), teks & caption, audio. Geser untuk scrub (playhead tetap di tengah),
 * cubit 2 jari untuk zoom. Klip dipilih dengan mengetuk.
 */
@Composable
fun Timeline(
    p: Project, sel: Sel?, playheadMs: Long, dpPerSec: Float,
    onZoom: (Float) -> Unit, onSelect: (Sel) -> Unit, onSeek: (Long) -> Unit, modifier: Modifier = Modifier,
) {
    val total = p.durationMs
    val zoomState = rememberUpdatedState(onZoom)
    BoxWithConstraints(
        modifier.background(Surf).pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.changes.size > 1) {
                        val z = e.calculateZoom()
                        if (z != 1f) { zoomState.value(z); e.changes.forEach { it.consume() } }
                    }
                } while (e.changes.any { it.pressed })
            }
        },
    ) {
        val density = LocalDensity.current
        val pxPerMs = with(density) { dpPerSec.dp.toPx() } / 1000f
        val half = maxWidth / 2
        val scroll = rememberScrollState()
        fun dpOf(ms: Long) = with(density) { (ms * pxPerMs).toDp() }

        LaunchedEffect(scroll.value) {
            if (scroll.isScrollInProgress) onSeek((scroll.value / pxPerMs).toLong().coerceIn(0, total))
        }
        LaunchedEffect(playheadMs, pxPerMs, total) {
            if (!scroll.isScrollInProgress) scroll.scrollTo((playheadMs * pxPerMs).toInt())
        }

        val contentW = half * 2 + dpOf(total)
        Column(Modifier.horizontalScroll(scroll).fillMaxHeight().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // lane video
            Row(Modifier.height(64.dp)) {
                Spacer(Modifier.width(half))
                p.clips.forEach { c ->
                    val selected = sel?.kind == SelKind.CLIP && sel.id == c.id
                    Box(
                        Modifier.width(dpOf(c.durationMs)).fillMaxHeight().clip(RoundedCornerShape(6.dp))
                            .border(if (selected) 2.dp else 1.dp, if (selected) Cyan else Bg, RoundedCornerShape(6.dp))
                            .clickable { onSelect(Sel(SelKind.CLIP, c.id)) },
                    ) {
                        ClipThumb(c, Modifier.fillMaxSize(), frameMs = c.inMs)
                        val keyTimes = c.fx.keys.values.flatten().map { it.tMs }.distinct()
                        if (keyTimes.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
                            keyTimes.forEach { kt ->
                                val x = kt.toFloat() / c.durationMs.coerceAtLeast(1) * size.width
                                val y = size.height - 9f
                                val d = Path().apply { moveTo(x, y - 6f); lineTo(x + 6f, y); lineTo(x, y + 6f); lineTo(x - 6f, y); close() }
                                drawPath(d, Cyan)
                            }
                        }
                        val badge = buildString {
                            if (c.fx.filter.id != "none") append("✦")
                            if (c.fx.effects.isNotEmpty()) append("fx")
                            if (c.fx.transition.type != "NONE") append("⇄")
                        }
                        if (badge.isNotEmpty()) Text(badge, fontSize = 10.sp, color = Color.White,
                            modifier = Modifier.align(Alignment.TopEnd).background(Purple.copy(alpha = 0.8f)).padding(horizontal = 3.dp))
                        Text(formatTime(c.durationMs), fontSize = 10.sp, color = Color.White,
                            modifier = Modifier.align(Alignment.BottomStart).background(Color(0x99000000)).padding(horizontal = 4.dp))
                    }
                }
                Spacer(Modifier.width(half))
            }
            // lane teks / caption
            Box(Modifier.width(contentW).height(26.dp)) {
                p.texts.forEach { t ->
                    val selected = sel?.kind == SelKind.TEXT && sel.id == t.id
                    val color = if (t.isCaption) Cyan.copy(alpha = 0.55f) else Purple.copy(alpha = 0.75f)
                    Box(
                        Modifier.offset(x = half + dpOf(t.startMs)).width(dpOf(t.durationMs).coerceAtLeast(8.dp)).fillMaxHeight()
                            .clip(RoundedCornerShape(5.dp)).background(color)
                            .border(if (selected) 2.dp else 0.dp, if (selected) Color.White else Color.Transparent, RoundedCornerShape(5.dp))
                            .clickable { onSelect(Sel(SelKind.TEXT, t.id)) },
                        contentAlignment = Alignment.CenterStart,
                    ) { Text(t.text.replace('\n', ' '), fontSize = 10.sp, maxLines = 1, color = Color.White, modifier = Modifier.padding(horizontal = 4.dp)) }
                }
            }
            // lane audio
            Box(Modifier.width(contentW).height(40.dp)) {
                p.audio.forEach { a ->
                    val selected = sel?.kind == SelKind.AUDIO && sel.id == a.id
                    Box(
                        Modifier.offset(x = half + dpOf(a.startMs)).width(dpOf(a.durationMs).coerceAtLeast(8.dp)).fillMaxHeight()
                            .clip(RoundedCornerShape(5.dp)).background(Color(0xFF0E3B43))
                            .border(if (selected) 2.dp else 0.dp, if (selected) Cyan else Color.Transparent, RoundedCornerShape(5.dp))
                            .clickable { onSelect(Sel(SelKind.AUDIO, a.id)) },
                    ) {
                        Canvas(Modifier.fillMaxSize()) {
                            val pk = a.peaks
                            if (pk.isNotEmpty()) {
                                var x = 0f
                                while (x < size.width) {
                                    val ms = a.inMs + (x / size.width * a.durationMs).toLong()
                                    val idx = (ms / 1000f * 20).toInt().coerceIn(0, pk.size - 1)
                                    val hh = (pk[idx] / 100f * size.height).coerceAtLeast(2f)
                                    drawLine(Cyan.copy(alpha = 0.8f), Offset(x, size.height / 2 - hh / 2), Offset(x, size.height / 2 + hh / 2), strokeWidth = 2f)
                                    x += 3f
                                }
                            }
                        }
                        Text(a.name, fontSize = 9.sp, maxLines = 1, color = Color.White, modifier = Modifier.padding(start = 3.dp))
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.Center).width(2.dp).fillMaxHeight().background(Color.White))
    }
}
