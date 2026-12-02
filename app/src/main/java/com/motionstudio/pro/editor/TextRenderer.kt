package com.motionstudio.pro.editor

import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.motionstudio.pro.data.TextAnim
import com.motionstudio.pro.data.TextClip

/** Satu renderer untuk preview (Compose) dan ekspor (overlay Media3) agar hasilnya identik. */
object TextRenderer {
    const val ANIM_MS = 400L

    fun isActive(c: TextClip, t: Long) = t >= c.startMs && t < c.endMs
    private fun animating(c: TextClip, t: Long) =
        (c.animIn != TextAnim.NONE && t - c.startMs < ANIM_MS) || (c.animOut != TextAnim.NONE && c.endMs - t < ANIM_MS)

    fun key(items: List<TextClip>, t: Long): String =
        items.filter { isActive(it, t) }.joinToString("|") { if (animating(it, t) || it.trackId != null) "${it.id}@${t / 16}" else it.id }

    fun draw(canvas: AndroidCanvas, w: Float, h: Float, items: List<TextClip>, t: Long, tf: (TextClip) -> Typeface) {
        for (c in items) {
            if (!isActive(c, t) || c.text.isBlank()) continue
            val pIn = ((t - c.startMs) / ANIM_MS.toFloat()).coerceIn(0f, 1f)
            val pOut = ((c.endMs - t) / ANIM_MS.toFloat()).coerceIn(0f, 1f)
            var alpha = c.opacity; var scale = 1f; var dy = 0f; var reveal = 1f
            fun apply(a: TextAnim, p: Float) {
                when (a) {
                    TextAnim.FADE -> alpha *= p
                    TextAnim.SLIDE_UP -> { alpha *= p; dy += (1 - p) * 0.06f * h }
                    TextAnim.POP -> { alpha *= p; scale *= 0.6f + 0.4f * p }
                    TextAnim.ZOOM -> { alpha *= p; scale *= 1.4f - 0.4f * p }
                    TextAnim.TYPEWRITER -> reveal = minOf(reveal, p)
                    TextAnim.NONE -> {}
                }
            }
            apply(c.animIn, pIn); apply(c.animOut, pOut)
            val shown = if (reveal < 1f) c.text.take((c.text.length * reveal).toInt()) else c.text
            if (shown.isEmpty() || alpha <= 0.01f) continue

            val px = c.size * h
            val fill = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = tf(c); textSize = px; color = c.color; letterSpacing = c.letterSpacing
                if (c.glow) setShadowLayer(px * 0.35f, 0f, 0f, c.color)
                else if (c.shadow) setShadowLayer(px * 0.08f, px * 0.04f, px * 0.04f, 0xCC000000.toInt())
            }
            val width = (w * 0.9f).toInt().coerceAtLeast(1)
            val al = when (c.align) { 0 -> Layout.Alignment.ALIGN_NORMAL; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_CENTER }
            fun mk(p: TextPaint) = StaticLayout.Builder.obtain(shown, 0, shown.length, p, width)
                .setAlignment(al).setLineSpacing(0f, c.lineHeight).setIncludePad(false).build()
            val layout = mk(fill)

            canvas.save()
            canvas.saveLayerAlpha(0f, 0f, w, h, (alpha.coerceIn(0f, 1f) * 255).toInt())
            canvas.translate(c.x * w - width / 2f, c.y * h + dy - layout.height / 2f)
            canvas.scale(scale, scale, width / 2f, layout.height / 2f)
            if (c.bgColor != 0) {
                var maxW = 0f
                for (i in 0 until layout.lineCount) maxW = maxOf(maxW, layout.getLineWidth(i))
                val left = when (c.align) { 0 -> 0f; 2 -> width - maxW; else -> (width - maxW) / 2f }
                val pad = px * 0.3f
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.bgColor }
                canvas.drawRoundRect(left - pad, -pad / 2, left + maxW + pad, layout.height + pad / 2, pad / 2, pad / 2, bg)
            }
            if (c.outlineWidth > 0f) {
                val stroke = TextPaint(fill).apply {
                    clearShadowLayer(); style = Paint.Style.STROKE; strokeWidth = c.outlineWidth * px
                    strokeJoin = Paint.Join.ROUND; color = c.outlineColor
                }
                mk(stroke).draw(canvas)
            }
            layout.draw(canvas)
            canvas.restore()
            canvas.restore()
        }
    }
}
