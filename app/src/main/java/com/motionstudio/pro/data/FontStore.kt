package com.motionstudio.pro.data

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

data class FontItem(val key: String, val label: String, val category: String, val family: String?, val path: String? = null)

object FontStore {
    val system = listOf(
        FontItem("sans", "Sans Regular", "Sans-serif", "sans-serif"),
        FontItem("sans-medium", "Sans Medium", "Sans-serif", "sans-serif-medium"),
        FontItem("sans-light", "Sans Light", "Sans-serif", "sans-serif-light"),
        FontItem("sans-cond", "Sans Condensed", "Sans-serif", "sans-serif-condensed"),
        FontItem("serif", "Serif", "Serif", "serif"),
        FontItem("serif-mono", "Serif Mono", "Serif", "serif-monospace"),
        FontItem("mono", "Monospace", "Monospace", "monospace"),
        FontItem("hand", "Casual", "Handwritten", "casual"),
        FontItem("script", "Cursive", "Script", "cursive"),
        FontItem("display", "Sans Black", "Display", "sans-serif-black"),
        FontItem("thin", "Sans Thin", "Decorative", "sans-serif-thin"),
    )
    private val cache = HashMap<String, Typeface>()

    fun dir(ctx: Context) = File(ctx.filesDir, "fonts").apply { mkdirs() }

    fun imported(ctx: Context): List<FontItem> =
        dir(ctx).listFiles()?.filter { it.extension.lowercase() in listOf("ttf", "otf") }?.sortedBy { it.name }
            ?.map { FontItem("file:${it.name}", it.nameWithoutExtension, "Impor", null, it.absolutePath) } ?: emptyList()

    fun all(ctx: Context) = system + imported(ctx)

    fun import(ctx: Context, uri: Uri): FontItem? = try {
        var name = "font_${System.currentTimeMillis()}.ttf"
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) { val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) name = c.getString(i) ?: name }
        }
        if (name.substringAfterLast('.').lowercase() !in listOf("ttf", "otf")) null
        else {
            val dest = File(dir(ctx), name)
            ctx.contentResolver.openInputStream(uri)?.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
            val tf = Typeface.createFromFile(dest)
            if (tf == null) { dest.delete(); null } else FontItem("file:$name", dest.nameWithoutExtension, "Impor", null, dest.absolutePath)
        }
    } catch (_: Exception) { null }

    @Synchronized
    fun typeface(ctx: Context, key: String, bold: Boolean, italic: Boolean): Typeface = cache.getOrPut("$key|$bold|$italic") {
        val base = if (key.startsWith("file:"))
            runCatching { Typeface.createFromFile(File(dir(ctx), key.removePrefix("file:"))) }.getOrNull() ?: Typeface.DEFAULT
        else Typeface.create(system.firstOrNull { it.key == key }?.family ?: "sans-serif", Typeface.NORMAL)
        val style = when { bold && italic -> Typeface.BOLD_ITALIC; bold -> Typeface.BOLD; italic -> Typeface.ITALIC; else -> Typeface.NORMAL }
        Typeface.create(base, style)
    }

    fun resolver(ctx: Context): (TextClip) -> Typeface = { typeface(ctx, it.font, it.bold, it.italic) }
}
