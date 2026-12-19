package com.japanlecture

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.TextPaint
import android.view.View

/** Une traduction à afficher au-dessus du texte situé dans [target] (coordonnées écran). */
data class Label(val target: Rect, val segments: List<Segment>)

/** Vue transparente plein écran qui dessine les bulles de traduction avec furigana. */
class OverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val basePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2B1B24")
        textSize = dp(13f)
    }
    private val rubyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C2185B")
        textSize = dp(7.5f)
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(238, 255, 250, 252)
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF7AA2")
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }

    private val pad = dp(4f)
    private val rubyH = dp(8.5f)
    private val baseH = dp(15f)
    private val lineH = rubyH + baseH

    private var labels: List<Label> = emptyList()
    private val loc = IntArray(2)

    /** Petit badge en bas de l'écran qui dit ce que fait l'app. */
    var status: String? = null
        set(value) { field = value; invalidate() }

    private val statusPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = dp(10f)
    }
    private val statusBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 194, 24, 91)
    }

    private fun drawStatus(canvas: Canvas) {
        val s = status ?: return
        val w = statusPaint.measureText(s) + dp(12f)
        val h = dp(18f)
        val r = RectF(dp(8f), height - h - dp(56f), dp(8f) + w, height - dp(56f))
        canvas.drawRoundRect(r, h / 2, h / 2, statusBg)
        canvas.drawText(s, r.left + dp(6f), r.bottom - dp(5f), statusPaint)
    }

    fun setLabels(newLabels: List<Label>) {
        labels = newLabels
        invalidate()
    }

    fun clear() {
        if (labels.isNotEmpty()) setLabels(emptyList())
    }

    /** Pièces insécables : un kanji avec ses furigana, ou un seul caractère. */
    private class Piece(val base: String, val ruby: String?, val width: Float)

    private fun pieces(segments: List<Segment>): List<Piece> {
        val out = ArrayList<Piece>()
        for (s in segments) {
            if (s.ruby != null) {
                val w = maxOf(basePaint.measureText(s.base), rubyPaint.measureText(s.ruby))
                out.add(Piece(s.base, s.ruby, w))
            } else {
                var i = 0
                while (i < s.base.length) {
                    val n = Character.charCount(s.base.codePointAt(i))
                    val ch = s.base.substring(i, i + n)
                    if (ch != "\n") out.add(Piece(ch, null, basePaint.measureText(ch)))
                    i += n
                }
            }
        }
        return out
    }

    private fun layoutLines(ps: List<Piece>, maxW: Float): List<List<Piece>> {
        val lines = ArrayList<List<Piece>>()
        var cur = ArrayList<Piece>()
        var w = 0f
        for (p in ps) {
            if (cur.isNotEmpty() && w + p.width > maxW) {
                lines.add(cur); cur = ArrayList(); w = 0f
            }
            cur.add(p); w += p.width
        }
        if (cur.isNotEmpty()) lines.add(cur)
        return lines.take(4)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawStatus(canvas)
        if (labels.isEmpty()) return
        getLocationOnScreen(loc)
        val screenW = width.toFloat()
        val placed = ArrayList<RectF>()

        for (label in labels) {
            val t = Rect(label.target).apply { offset(-loc[0], -loc[1]) }
            val maxW = (maxOf(t.width().toFloat(), screenW * 0.55f))
                .coerceAtMost(screenW - dp(8f)) - 2 * pad
            val lines = layoutLines(pieces(label.segments), maxW)
            if (lines.isEmpty()) continue
            val contentW = lines.maxOf { line -> line.sumOf { it.width.toDouble() }.toFloat() }
            val boxW = contentW + 2 * pad
            val boxH = lines.size * lineH + 2 * pad

            var left = t.left.toFloat().coerceIn(dp(4f), maxOf(dp(4f), screenW - boxW - dp(4f)))
            // Au-dessus du texte d'origine, sinon en dessous, sinon par-dessus.
            val above = RectF(left, t.top - boxH - dp(1f), left + boxW, t.top - dp(1f))
            val below = RectF(left, t.bottom + dp(1f), left + boxW, t.bottom + dp(1f) + boxH)
            val box = when {
                above.top >= 0 && placed.none { RectF.intersects(it, above) } -> above
                below.bottom <= height && placed.none { RectF.intersects(it, below) } -> below
                above.top >= 0 -> above
                else -> RectF(left, t.top.toFloat(), left + boxW, t.top + boxH)
            }
            placed.add(box)

            canvas.drawRoundRect(box, dp(6f), dp(6f), bgPaint)
            canvas.drawRoundRect(box, dp(6f), dp(6f), borderPaint)

            var y = box.top + pad
            for (line in lines) {
                var x = box.left + pad
                for (p in line) {
                    val bw = basePaint.measureText(p.base)
                    canvas.drawText(p.base, x + (p.width - bw) / 2, y + rubyH + baseH - dp(3.5f), basePaint)
                    if (p.ruby != null) {
                        val rw = rubyPaint.measureText(p.ruby)
                        canvas.drawText(p.ruby, x + (p.width - rw) / 2, y + rubyH - dp(1.5f), rubyPaint)
                    }
                    x += p.width
                }
                y += lineH
            }
        }
    }
}
