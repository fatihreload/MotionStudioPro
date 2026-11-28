package com.motionstudio.pro.editor

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.motionstudio.pro.data.AudioClip

fun audioGain(a: AudioClip, relMs: Long): Float {
    var g = a.volume
    if (a.fadeInMs > 0) g *= minOf(1f, relMs / a.fadeInMs.toFloat())
    if (a.fadeOutMs > 0) g *= minOf(1f, (a.durationMs - relMs) / a.fadeOutMs.toFloat())
    return g.coerceIn(0f, 1f)
}

/** Memutar track audio (musik / voice over) bersamaan dengan preview video. */
class AudioPreview(private val ctx: Context) {
    private class Entry(val player: ExoPlayer, var sig: String)
    private val entries = HashMap<String, Entry>()

    fun sync(clips: List<AudioClip>) {
        val ids = clips.map { it.id }.toSet()
        entries.keys.filter { it !in ids }.forEach { entries.remove(it)?.player?.release() }
        for (a in clips) {
            val sig = "${a.uri}|${a.inMs}|${a.outMs}"
            val e = entries[a.id]
            if (e == null || e.sig != sig) {
                e?.player?.release()
                val p = ExoPlayer.Builder(ctx).build()
                p.setMediaItem(MediaItem.Builder().setUri(a.uri.toUri()).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(a.inMs).setEndPositionMs(a.outMs).build()).build())
                p.prepare()
                entries[a.id] = Entry(p, sig)
            }
        }
    }

    fun update(clips: List<AudioClip>, playheadMs: Long, playing: Boolean) {
        for (a in clips) {
            val p = entries[a.id]?.player ?: continue
            val rel = playheadMs - a.startMs
            val inside = rel in 0 until a.durationMs
            if (inside) {
                p.volume = audioGain(a, rel)
                if (playing) {
                    if (!p.isPlaying) { p.seekTo(rel); p.play() }
                    else if (kotlin.math.abs(p.currentPosition - rel) > 300) p.seekTo(rel)
                } else {
                    if (p.isPlaying) p.pause()
                    if (kotlin.math.abs(p.currentPosition - rel) > 50) p.seekTo(rel)
                }
            } else if (p.isPlaying) p.pause()
        }
    }

    fun pauseAll() = entries.values.forEach { it.player.pause() }
    fun release() { entries.values.forEach { it.player.release() }; entries.clear() }
}
