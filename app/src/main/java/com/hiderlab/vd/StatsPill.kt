package com.hiderlab.vd

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View

/**
 * The full screen stats counter: a capsule with the frame rate, a graph of its last 30 readings and, if wanted, the app's
 * memory and CPU use. It draws itself and every part has a fixed width, so a new reading never moves or lays out anything.
 * Its colours are always the dark ones: it sits on top of the app's picture.
 */
class StatsPill(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)
    private fun text(size: Float, color: Int, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(size)
        this.color = color
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private val big = text(20f, ACCENT, true).apply { textAlign = Paint.Align.RIGHT }
    private val unit = text(10f, MUTED, true)
    private val label = text(9f, MUTED)
    private val value = text(11f, TEXT)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * d
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = ACCENT
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDB0E1116.toInt() }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = d; color = 0xFF29313A.toInt() }
    private val path = Path()

    private val pad = 14f * d
    private val gap = 10f * d
    private val fpsW = big.measureText("000")
    private val unitW = unit.measureText("FPS")
    private val graphW = 62f * d
    private val labelW = 26f * d
    private val valueW = value.measureText("0000 MB")

    private var fps: Int? = null
    private var mem = "–"
    private var cpu = "–"
    private val history = ArrayList<Int>()

    /** Whether memory and CPU are shown too. */
    var details = false
        set(on) { if (field != on) { field = on; requestLayout(); invalidate() } }

    fun show(s: Vd.Stat?) {
        val f = s?.fps
        val m = s?.memMb?.let { if (it >= 1000) String.format("%.1f GB", it / 1024f) else "$it MB" } ?: "–"
        val c = s?.cpu?.let { if (it < 10) String.format("%.1f%%", it) else "${it.toInt()}%" } ?: "–"
        if (f == fps && m == mem && c == cpu) return
        fps = f
        mem = m
        cpu = c
        invalidate()
    }

    /** One more point for the graph. */
    fun add(reading: Int) {
        history.add(reading)
        if (history.size > POINTS) history.removeAt(0)
        invalidate()
    }

    /** Starts the graph afresh (another app, or the counter was switched off and on). */
    fun forget() {
        history.clear()
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        var width = pad + fpsW + 3 * d + unitW + gap + graphW + pad
        if (details) width += gap + labelW + valueW
        setMeasuredDimension(Math.ceil(width.toDouble()).toInt(), Math.ceil(maxOf(34f * d, sp(30f)).toDouble()).toInt())
    }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        val inset = d / 2f
        c.drawRoundRect(inset, inset, width - inset, h - inset, h / 2f, h / 2f, fill)
        c.drawRoundRect(inset, inset, width - inset, h - inset, h / 2f, h / 2f, edge)

        var x = pad + fpsW
        val base = h / 2f + sp(7f)
        c.drawText(fps?.toString() ?: "–", x, base, big)
        x += 3 * d
        c.drawText("FPS", x, base, unit)
        x += unitW + gap

        if (history.size > 1) {
            var top = 30
            for (v in history) if (v > top) top = v
            val gh = h - 14f * d
            val step = graphW / (POINTS - 1)
            path.rewind()
            for ((i, v) in history.withIndex()) {
                val px = x + graphW - (history.size - 1 - i) * step
                val py = 7f * d + gh - gh * v / top
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            c.drawPath(path, line)
        }
        x += graphW

        if (details) {
            x += gap
            c.drawText("RAM", x, h / 2f - sp(2f), label)
            c.drawText("CPU", x, h / 2f + sp(11f), label)
            c.drawText(mem, x + labelW, h / 2f - sp(2f), value)
            c.drawText(cpu, x + labelW, h / 2f + sp(11f), value)
        }
    }

    private companion object {
        const val POINTS = 30
        const val ACCENT = 0xFF5EE6C8.toInt()
        const val MUTED = 0xFF8E99A6.toInt()
        const val TEXT = 0xFFEEF2F6.toInt()
    }
}
