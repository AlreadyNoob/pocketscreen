package com.hiderlab.vd

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View

/**
 * The viewer's stats: the frame rate, a graph of its last 30 readings, and the app's memory and CPU use. It draws itself
 * and every part has a fixed size, so a new reading never moves or lays out anything. Two shapes: a capsule in the dark
 * colours (over the picture in full screen, or with [compact] in the top bar), and [vertical] for the side column.
 */
class StatsPill(context: Context, private val vertical: Boolean = false, compact: Boolean = false) : View(context) {
    private val d = resources.displayMetrics.density
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)
    private fun text(size: Float, color: Int, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(size)
        this.color = color
        if (bold) typeface = Typeface.DEFAULT_BOLD
        if (vertical) textAlign = Paint.Align.CENTER
    }

    // The side column sits on the viewer's own bar colour, so it follows the theme; the capsule is always dark.
    private val accent = if (vertical) Ui.ACCENT else 0xFF5EE6C8.toInt()
    private val muted = if (vertical) Ui.MUTED else 0xFF8E99A6.toInt()
    private val plain = if (vertical) Ui.TEXT else 0xFFEEF2F6.toInt()

    private val big = text(if (vertical) 26f else 20f, accent, true).apply { if (!vertical) textAlign = Paint.Align.RIGHT }
    private val unit = text(10f, muted, true)
    private val label = text(if (vertical) 10f else 9f, muted)
    private val value = text(if (vertical) 12.5f else 11f, plain)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * d
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = accent
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDB0E1116.toInt() }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = d; color = 0xFF29313A.toInt() }
    private val path = Path()

    private val pad = (if (compact) 10f else 14f) * d
    private val gap = (if (compact) 7f else 10f) * d
    private val fpsW = big.measureText("000")
    private val unitW = unit.measureText("FPS")
    private val graphW = (if (compact || vertical) 46f else 62f) * d
    private val labelW = 26f * d
    private val valueW = value.measureText(if (compact) "999 MB" else "0000 MB")

    private var fps: Int? = null
    private var mem = "–"
    private var cpu = "–"
    private val history = ArrayList<Int>()
    private var fpsOn = true
    private var memOn = true

    /** How long the app has been running; only the side column shows it. */
    var time = ""
        set(t) { if (field != t) { field = t; invalidate() } }

    /** Which parts are shown: the frame rate with its graph, and memory with CPU. */
    fun parts(frames: Boolean, memory: Boolean) {
        if (frames == fpsOn && memory == memOn) return
        fpsOn = frames
        memOn = memory
        requestLayout()
        invalidate()
    }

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
        if (vertical) {
            setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
            return
        }
        var width = pad * 2
        if (fpsOn) width += fpsW + 3 * d + unitW + gap + graphW
        if (memOn) width += (if (fpsOn) gap else 0f) + labelW + valueW
        setMeasuredDimension(Math.ceil(width.toDouble()).toInt(), Math.ceil(maxOf(34f * d, sp(30f)).toDouble()).toInt())
    }

    private fun graph(c: Canvas, left: Float, top: Float, h: Float) {
        if (history.size < 2) return
        var most = 30
        for (v in history) if (v > most) most = v
        val step = graphW / (POINTS - 1)
        path.rewind()
        for ((i, v) in history.withIndex()) {
            val x = left + graphW - (history.size - 1 - i) * step
            val y = top + h - h * v / most
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        c.drawPath(path, line)
    }

    override fun onDraw(c: Canvas) {
        if (vertical) drawColumn(c) else drawCapsule(c)
    }

    private fun drawColumn(c: Canvas) {
        val mid = width / 2f
        var y = 6f * d
        if (fpsOn) {
            y += sp(26f)
            c.drawText(fps?.toString() ?: "–", mid, y, big)
            y += sp(13f)
            c.drawText("FPS", mid, y, unit)
            y += 6f * d
            graph(c, mid - graphW / 2f, y, 20f * d)
            y += 20f * d
        }
        // Whatever doesn't fit on a short screen (with the keyboard up) is left out whole.
        fun pair(name: String, text: String) {
            if (y + 8f * d + sp(27f) > height) return
            y += 8f * d + sp(10f)
            c.drawText(name, mid, y, label)
            y += sp(15f)
            c.drawText(text, mid, y, value)
        }
        if (memOn) {
            pair("RAM", mem)
            pair("CPU", cpu)
        }
        if (time.isNotEmpty()) pair("TIME", time)
    }

    private fun drawCapsule(c: Canvas) {
        val h = height.toFloat()
        val inset = d / 2f
        c.drawRoundRect(inset, inset, width - inset, h - inset, h / 2f, h / 2f, fill)
        c.drawRoundRect(inset, inset, width - inset, h - inset, h / 2f, h / 2f, edge)

        var x = pad
        if (fpsOn) {
            x += fpsW
            val base = h / 2f + sp(7f)
            c.drawText(fps?.toString() ?: "–", x, base, big)
            x += 3 * d
            c.drawText("FPS", x, base, unit)
            x += unitW + gap
            graph(c, x, 7f * d, h - 14f * d)
            x += graphW
        }
        if (memOn) {
            if (fpsOn) x += gap
            c.drawText("RAM", x, h / 2f - sp(2f), label)
            c.drawText("CPU", x, h / 2f + sp(11f), label)
            c.drawText(mem, x + labelW, h / 2f - sp(2f), value)
            c.drawText(cpu, x + labelW, h / 2f + sp(11f), value)
        }
    }

    private companion object {
        const val POINTS = 30
    }
}
