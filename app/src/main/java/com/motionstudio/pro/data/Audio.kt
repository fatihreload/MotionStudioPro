package com.motionstudio.pro.data

import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.util.UUID

fun wavHeader(dataBytes: Long, sampleRate: Int, channels: Int): ByteArray {
    val bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    bb.put("RIFF".toByteArray()); bb.putInt((36 + dataBytes).toInt()); bb.put("WAVE".toByteArray())
    bb.put("fmt ".toByteArray()); bb.putInt(16); bb.putShort(1); bb.putShort(channels.toShort())
    bb.putInt(sampleRate); bb.putInt(sampleRate * channels * 2); bb.putShort((channels * 2).toShort()); bb.putShort(16)
    bb.put("data".toByteArray()); bb.putInt(dataBytes.toInt())
    return bb.array()
}

object AudioDecoder {
    const val SR = 44100

    /**
     * Decode audio [startMs, endMs) menjadi PCM 16-bit stereo 44.1kHz mentah di [out] (boleh null = hanya hitung).
     * Return jumlah frame; -1 bila tidak ada audio / tidak didukung; -2 bila dibatalkan.
     */
    fun decodeToPcm(
        ctx: Context, uri: Uri, startMs: Long, endMs: Long, out: File?,
        peaks: MutableList<Int>? = null, cancelled: () -> Boolean = { false },
        speedAt: ((Long) -> Float)? = null,
    ): Long {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        var os: BufferedOutputStream? = null
        try {
            ex.setDataSource(ctx, uri, null)
            var track = -1; var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; fmt = f; break }
            }
            if (track < 0 || fmt == null) return -1
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            ex.selectTrack(track)
            ex.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val raw = mime == "audio/raw"
            if (!raw) { codec = MediaCodec.createDecoderByType(mime); codec.configure(fmt, null, null, 0); codec.start() }
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            os = out?.let { BufferedOutputStream(FileOutputStream(it), 1 shl 16) }
            val startUs = startMs * 1000; val endUs = endMs * 1000

            var carryL = 0f; var carryR = 0f; var first = true; var srcPos = 0.0
            var framesOut = 0L; var peakMax = 0; var peakCnt = 0; val peakWin = SR / 20
            val ob = ByteArray(1 shl 16); var op = 0
            var done = false

            fun put(v: Int) {
                ob[op++] = (v and 0xFF).toByte(); ob[op++] = ((v shr 8) and 0xFF).toByte()
                if (op >= ob.size - 4) { os?.write(ob, 0, op); op = 0 }
            }
            fun emit(a: Float, b: Float) {
                val sa = (a * 32767f).toInt().coerceIn(-32768, 32767)
                val sb = (b * 32767f).toInt().coerceIn(-32768, 32767)
                if (os != null) { put(sa); put(sb) }
                framesOut++
                if (peaks != null) {
                    val m = maxOf(kotlin.math.abs(sa), kotlin.math.abs(sb)); if (m > peakMax) peakMax = m
                    if (++peakCnt >= peakWin) { peaks.add(peakMax * 100 / 32768); peakMax = 0; peakCnt = 0 }
                }
            }
            fun process(sh: ShortBuffer, bufStartUs: Long) {
                val total = sh.remaining(); val frames = total / ch
                if (frames <= 0) return
                var f0 = 0
                if (bufStartUs < startUs) f0 = (((startUs - bufStartUs) * rate) / 1_000_000L).toInt()
                var f1 = frames
                val bufEndUs = bufStartUs + frames * 1_000_000L / rate
                if (bufEndUs > endUs) { f1 = (((endUs - bufStartUs) * rate) / 1_000_000L).toInt().coerceIn(0, frames); done = true }
                if (f0 >= f1) return
                val n = f1 - f0
                val arr = ShortArray(total); sh.get(arr)
                val l = FloatArray(n + 1); val r = FloatArray(n + 1)
                for (i in 0 until n) {
                    val b = (f0 + i) * ch
                    l[i + 1] = arr[b] / 32768f; r[i + 1] = if (ch > 1) arr[b + 1] / 32768f else l[i + 1]
                }
                if (first) { carryL = l[1]; carryR = r[1]; first = false }
                l[0] = carryL; r[0] = carryR
                val step = rate.toDouble() / SR * (speedAt?.invoke(bufStartUs / 1000 - startMs) ?: 1f)
                while (srcPos < n) {
                    val i0 = srcPos.toInt(); val fr = (srcPos - i0).toFloat()
                    emit(l[i0] + (l[i0 + 1] - l[i0]) * fr, r[i0] + (r[i0 + 1] - r[i0]) * fr)
                    srcPos += step
                }
                srcPos -= n; carryL = l[n]; carryR = r[n]
            }

            if (raw) {
                val buf = ByteBuffer.allocateDirect(1 shl 16)
                while (!done) {
                    if (cancelled()) return -2
                    buf.clear(); val n = ex.readSampleData(buf, 0); if (n < 0) break
                    val pts = ex.sampleTime; buf.limit(n); buf.position(0)
                    process(buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(), pts)
                    ex.advance(); if (pts > endUs) break
                }
            } else {
                val c = codec!!
                val info = MediaCodec.BufferInfo()
                var inDone = false; var outDone = false
                while (!outDone && !done) {
                    if (cancelled()) return -2
                    if (!inDone) {
                        val ii = c.dequeueInputBuffer(10_000)
                        if (ii >= 0) {
                            val ib = c.getInputBuffer(ii)!!
                            val n = ex.readSampleData(ib, 0)
                            if (n < 0 || ex.sampleTime > endUs + 200_000) {
                                c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true
                            } else { c.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val oi = c.dequeueOutputBuffer(info, 10_000)
                    if (oi >= 0) {
                        val obuf = c.getOutputBuffer(oi)
                        if (obuf != null && info.size > 0) {
                            obuf.position(info.offset); obuf.limit(info.offset + info.size)
                            process(obuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(), info.presentationTimeUs)
                        }
                        c.releaseOutputBuffer(oi, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                    } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val nf = c.outputFormat
                        rate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                }
            }
            if (op > 0) os?.write(ob, 0, op)
            if (peaks != null && peakCnt > 0) peaks.add(peakMax * 100 / 32768)
            return framesOut
        } catch (e: Exception) {
            return -1
        } finally {
            try { os?.close() } catch (_: Exception) {}
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            ex.release()
        }
    }
}

object AudioImporter {
    fun fromUri(ctx: Context, uri: Uri, kind: AudioKind, startMs: Long): AudioClip? = try {
        try { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        var name = "audio"
        if (uri.scheme == "content") ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) { val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) name = c.getString(i) ?: name }
        } else name = uri.lastPathSegment ?: name
        val r = MediaMetadataRetriever()
        val dur = try { r.setDataSource(ctx, uri); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L }
        finally { r.release() }
        if (dur <= 0) null
        else {
            val peaks = mutableListOf<Int>()
            val n = AudioDecoder.decodeToPcm(ctx, uri, 0, dur, null, peaks)
            if (n <= 0) null
            else AudioClip(UUID.randomUUID().toString(), uri.toString(), name, kind, startMs, dur, 0, dur, peaks = peaks)
        }
    } catch (_: Exception) { null }
}

/** Mencampur audio klip video + musik + voice over menjadi satu file WAV (volume & fade diterapkan). */
object AudioMixer {
    private class Src(val startFrame: Long, val file: File, val frames: Long, val volume: Float, val fadeIn: Long, val fadeOut: Long)

    fun mix(ctx: Context, p: Project, out: File, onProgress: (Float) -> Unit, cancelled: () -> Boolean): Boolean {
        val sr = AudioDecoder.SR
        val totalFrames = p.durationMs * sr / 1000
        if (totalFrames <= 0) return false
        val srcs = mutableListOf<Src>()
        val temps = mutableListOf<File>()
        val jobs = p.clips.count { it.type == ClipType.VIDEO } + p.audio.size
        var jobDone = 0
        try {
            var start = 0L
            for ((i, c) in p.clips.withIndex()) {
                if (c.type == ClipType.VIDEO) {
                    val f = File(out.parentFile, "export_pcm_v$i.pcm"); temps += f
                    val n = AudioDecoder.decodeToPcm(ctx, Uri.parse(c.uri), c.inMs, c.outMs, f, null, cancelled) { off -> Spd.speedAtSrc(c, off) }
                    if (n == -2L) return false
                    if (n > 0) srcs += Src(start * sr / 1000, f, n, c.volume, 0, 0)
                    onProgress(++jobDone * 0.5f / jobs.coerceAtLeast(1))
                }
                start += c.durationMs
            }
            for ((i, a) in p.audio.withIndex()) {
                val f = File(out.parentFile, "export_pcm_a$i.pcm"); temps += f
                val n = AudioDecoder.decodeToPcm(ctx, Uri.parse(a.uri), a.inMs, a.outMs, f, null, cancelled)
                if (n == -2L) return false
                if (n > 0) srcs += Src(a.startMs * sr / 1000, f, n, a.volume, a.fadeInMs * sr / 1000, a.fadeOutMs * sr / 1000)
                onProgress(++jobDone * 0.5f / jobs.coerceAtLeast(1))
            }
            val rafs = srcs.map { RandomAccessFile(it.file, "r") }
            FileOutputStream(out).use { fos ->
                fos.write(wavHeader(0, sr, 2))
                val chunk = sr
                val acc = FloatArray(chunk * 2)
                val rb = ByteArray(chunk * 4)
                val wb = ByteArray(chunk * 4)
                var cs = 0L
                while (cs < totalFrames) {
                    if (cancelled()) return false
                    val n = minOf(chunk.toLong(), totalFrames - cs).toInt()
                    java.util.Arrays.fill(acc, 0f)
                    for ((si, s) in srcs.withIndex()) {
                        val o0 = maxOf(s.startFrame, cs); val o1 = minOf(s.startFrame + s.frames, cs + n)
                        if (o1 <= o0) continue
                        val cnt = (o1 - o0).toInt()
                        rafs[si].seek((o0 - s.startFrame) * 4); rafs[si].readFully(rb, 0, cnt * 4)
                        val sb = ByteBuffer.wrap(rb, 0, cnt * 4).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        for (j in 0 until cnt) {
                            val local = o0 - s.startFrame + j
                            var g = s.volume
                            if (s.fadeIn > 0) g *= minOf(1f, local / s.fadeIn.toFloat())
                            if (s.fadeOut > 0) g *= minOf(1f, (s.frames - local) / s.fadeOut.toFloat())
                            val idx = ((o0 - cs).toInt() + j) * 2
                            acc[idx] += sb.get(j * 2) / 32768f * g
                            acc[idx + 1] += sb.get(j * 2 + 1) / 32768f * g
                        }
                    }
                    for (j in 0 until n * 2) {
                        val v = (acc[j] * 32767f).toInt().coerceIn(-32768, 32767)
                        wb[j * 2] = (v and 0xFF).toByte(); wb[j * 2 + 1] = ((v shr 8) and 0xFF).toByte()
                    }
                    fos.write(wb, 0, n * 4)
                    cs += n
                    onProgress(0.5f + 0.5f * cs / totalFrames)
                }
            }
            rafs.forEach { try { it.close() } catch (_: Exception) {} }
            RandomAccessFile(out, "rw").use { it.seek(0); it.write(wavHeader(totalFrames * 4, sr, 2)) }
            return true
        } catch (e: Exception) {
            return false
        } finally { temps.forEach { it.delete() } }
    }
}
