package com.motionstudio.pro.editor

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import com.motionstudio.pro.data.TextItem
import java.io.File

data class FontOption(val key: String, val label: String, val path: String?, val typeface: Typeface)

private val cache = HashMap<String, Typeface>()

fun typefaceFor(font: String, path: String?, bold: Boolean = false): Typeface = cache.getOrPut("$font|$path|$bold") {
    val base = if (path != null) (try { Typeface.createFromFile(path) } catch (_: Exception) { Typeface.DEFAULT })
    else Typeface.create(font, Typeface.NORMAL)
    if (bold) Typeface.create(base, Typeface.BOLD) else base
}

fun typefaceOf(t: TextItem): Typeface = typefaceFor(t.font, t.fontPath, t.bold)

private val builtin = listOf(
    "sans-serif" to "Sans", "sans-serif-light" to "Sans Light", "sans-serif-medium" to "Sans Medium",
    "sans-serif-condensed" to "Condensed", "serif" to "Serif", "monospace" to "Mono", "serif-monospace" to "Serif Mono",
    "cursive" to "Handwritten", "casual" to "Casual", "sans-serif-black" to "Display Black", "sans-serif-smallcaps" to "Small Caps",
)

fun fontsDir(ctx: Context) = File(ctx.filesDir, "fonts").apply { mkdirs() }

fun fontOptions(ctx: Context): List<FontOption> =
    builtin.map { (k, l) -> FontOption(k, l, null, typefaceFor(k, null)) } +
        (fontsDir(ctx).listFiles()?.sortedBy { it.name }?.map { FontOption(it.name, it.nameWithoutExtension, it.absolutePath, typefaceFor("", it.absolutePath)) } ?: emptyList())

/** Menyalin font TTF/OTF pilihan pengguna ke penyimpanan app. Mengembalikan true bila font valid. */
fun importFont(ctx: Context, uri: Uri): Boolean {
    try {
        var name = "font_${System.currentTimeMillis()}.ttf"
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) { val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) c.getString(i)?.let { name = it } }
        }
        if (!name.lowercase().let { it.endsWith(".ttf") || it.endsWith(".otf") }) return false
        val out = File(fontsDir(ctx), name)
        ctx.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { i.copyTo(it) } } ?: return false
        val ok = try { Typeface.createFromFile(out) != null } catch (_: Exception) { false }
        if (!ok) out.delete()
        return ok
    } catch (_: Exception) { return false }
}
