package com.motionstudio.pro.editor

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import com.motionstudio.pro.data.AudioDecoder
import com.motionstudio.pro.data.wavHeader
import java.io.File
import java.io.RandomAccessFile

class VoiceRecorder(private val ctx: Context, private val onLevel: (Int) -> Unit) {
    @Volatile var gain = 1f
    @Volatile var paused = false
    var keep = false
    @Volatile private var running = false
    private var rec: AudioRecord? = null
    private var thread: Thread? = null
    private var raf: RandomAccessFile? = null
    var file: File? = null; private set
    private var bytes = 0L
    private val main = Handler(Looper.getMainLooper())

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        val sr = AudioDecoder.SR
        val min = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        val r = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, sr))
        } catch (_: Exception) { return false }
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return false }
        val dir = File(ctx.filesDir, "audio").apply { mkdirs() }
        val f = File(dir, "vo_${System.currentTimeMillis()}.wav")
        raf = RandomAccessFile(f, "rw").also { it.write(wavHeader(0, sr, 1)) }
        file = f; bytes = 0; rec = r; running = true; paused = false
        r.startRecording()
        thread = Thread {
            val buf = ShortArray(2048); val bb = ByteArray(buf.size * 2)
            while (running) {
                val n = r.read(buf, 0, buf.size)
                if (n <= 0 || paused) continue
                var peak = 0
                for (i in 0 until n) {
                    val v = (buf[i] * gain).toInt().coerceIn(-32768, 32767)
                    bb[i * 2] = (v and 0xFF).toByte(); bb[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
                    if (kotlin.math.abs(v) > peak) peak = kotlin.math.abs(v)
                }
                try { raf?.write(bb, 0, n * 2); bytes += n * 2 } catch (_: Exception) {}
                main.post { onLevel(peak * 100 / 32768) }
            }
        }.also { it.start() }
        return true
    }

    /** Hentikan dan finalisasi file WAV. */
    fun stop(): File? {
        running = false
        try { thread?.join(500) } catch (_: Exception) {}
        try { rec?.stop() } catch (_: Exception) {}
        rec?.release(); rec = null
        try { raf?.seek(0); raf?.write(wavHeader(bytes, AudioDecoder.SR, 1)); raf?.close() } catch (_: Exception) {}
        raf = null
        return file
    }

    fun cancel() { stop(); if (!keep) file?.delete(); file = null }
}
