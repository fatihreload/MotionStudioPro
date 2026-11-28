package com.motionstudio.pro.data

object Srt {
    private fun ts(ms: Long): String {
        val t = ms.coerceAtLeast(0)
        return "%02d:%02d:%02d,%03d".format(t / 3600000, (t / 60000) % 60, (t / 1000) % 60, t % 1000)
    }

    fun format(items: List<TextItem>): String = items.sortedBy { it.startMs }.withIndex().joinToString("\n") { (i, t) ->
        "${i + 1}\n${ts(t.startMs)} --> ${ts(t.endMs)}\n${t.text}\n"
    }

    private val time = Regex("""(\d+):(\d+):(\d+)[,.](\d+)""")
    private fun parseTs(s: String): Long? = time.find(s)?.destructured?.let { (h, m, sec, ms) ->
        h.toLong() * 3600000 + m.toLong() * 60000 + sec.toLong() * 1000 + ms.padEnd(3, '0').take(3).toLong()
    }

    /** Mengembalikan daftar (mulai, selesai, teks). Blok yang rusak dilewati. */
    fun parse(text: String): List<Triple<Long, Long, String>> =
        text.replace("\r", "").trim().split(Regex("\n\\s*\n")).mapNotNull { block ->
            val lines = block.lines()
            val i = lines.indexOfFirst { "-->" in it }
            if (i < 0) return@mapNotNull null
            val (a, b) = lines[i].split("-->").map { it.trim() }.let { it[0] to it.getOrElse(1) { "" } }
            val s = parseTs(a) ?: return@mapNotNull null
            val e = parseTs(b) ?: return@mapNotNull null
            val body = lines.drop(i + 1).joinToString("\n").trim()
            if (body.isEmpty() || e <= s) null else Triple(s, e, body)
        }
}
