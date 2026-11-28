package com.motionstudio.pro.data

import android.content.Context
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Sound effect bawaan yang dibuat lewat kode (sintesis) sehingga bebas masalah lisensi. */
object SoundLibrary {
    private const val RATE = 44100
    val names = listOf("Bip", "Ding", "Pop", "Whoosh", "Kick", "Riser")

    fun file(ctx: Context, name: String): File {
        val f = File(File(ctx.filesDir, "sfx").apply { mkdirs() }, "$name.wav")
        if (!f.exists() || f.length() < 100) writeWav(f, generate(name), RATE)
        return f
    }

    fun durationMs(f: File): Long = ((f.length() - 44) / 2) * 1000L / RATE

    fun writeSilence(f: File, ms: Long) = writeWav(f, ShortArray((ms * 8).toInt().coerceAtLeast(8)), 8000)

    private fun generate(name: String): ShortArray {
        val rnd = Random(7)
        fun buf(sec: Double) = DoubleArray((sec * RATE).toInt())
        val d: DoubleArray = when (name) {
            "Bip" -> buf(0.2).also { for (i in it.indices) { val t = i / RATE.toDouble(); it[i] = sin(2 * PI * 1000 * t) * minOf(1.0, (0.2 - t) * 30, t * 200) } }
            "Ding" -> buf(1.0).also { for (i in it.indices) { val t = i / RATE.toDouble(); it[i] = (sin(2 * PI * 880 * t) + 0.5 * sin(2 * PI * 1760 * t)) * exp(-4 * t) * 0.6 } }
            "Pop" -> buf(0.15).also { var ph = 0.0; for (i in it.indices) { val t = i / RATE.toDouble(); ph += 2 * PI * (150 + 450 * exp(-30 * t)) / RATE; it[i] = sin(ph) * exp(-25 * t) } }
            "Kick" -> buf(0.4).also { var ph = 0.0; for (i in it.indices) { val t = i / RATE.toDouble(); ph += 2 * PI * (45 + 105 * exp(-18 * t)) / RATE; it[i] = sin(ph) * exp(-9 * t) } }
            "Whoosh" -> buf(0.9).also { var lp = 0.0; for (i in it.indices) { val t = i / 0.9 / RATE; val a = 0.05 + 0.5 * sin(PI * t); lp += a * (rnd.nextDouble(-1.0, 1.0) - lp); it[i] = lp * sin(PI * t) * 1.6 } }
            else -> buf(2.0).also { var ph = 0.0; var lp = 0.0; for (i in it.indices) { val t = i / 2.0 / RATE; ph += 2 * PI * (200 + 1800 * t * t) / RATE; lp += 0.3 * (rnd.nextDouble(-1.0, 1.0) - lp); it[i] = (0.5 * sin(ph) + 0.5 * lp) * t } }
        }
        return ShortArray(d.size) { (d[it].coerceIn(-1.0, 1.0) * 0.8 * Short.MAX_VALUE).toInt().toShort() }
    }

    private fun writeWav(f: File, s: ShortArray, rate: Int) {
        val bb = ByteBuffer.allocate(44 + s.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()).putInt(36 + s.size * 2).put("WAVE".toByteArray()).put("fmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(s.size * 2)
        s.forEach { bb.putShort(it) }
        f.writeBytes(bb.array())
    }
}
