package com.hiderlab.vd

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Lays its children out left to right and starts a new line when the next one doesn't fit, centering every line.
 * A child wider than the row is narrowed to it (a single-line text then gets cut with "…").
 */
class WrapRow(ctx: Context, private val hGap: Int, private val vGap: Int, private val centered: Boolean = true) : ViewGroup(ctx) {
    private var xs = IntArray(0)
    private var ys = IntArray(0)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val maxW = (MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
        val n = childCount
        if (xs.size < n) { xs = IntArray(n); ys = IntArray(n) }
        var x = 0          // where the next child starts on this line (after the gap)
        var y = 0
        var lineH = 0
        var lineStart = 0
        fun center(from: Int, to: Int) {
            if (!centered) return
            val shift = (maxW - (x - hGap).coerceAtLeast(0)) / 2
            for (k in from until to) xs[k] += shift
        }
        for (i in 0 until n) {
            val c = getChildAt(i)
            if (c.visibility == GONE) { xs[i] = 0; ys[i] = 0; continue }
            c.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val cw = c.measuredWidth
            if (x > 0 && x + cw > maxW) {
                center(lineStart, i)
                y += lineH + vGap
                x = 0
                lineH = 0
                lineStart = i
            }
            xs[i] = x
            ys[i] = y
            x += cw + hGap
            lineH = maxOf(lineH, c.measuredHeight)
        }
        center(lineStart, n)
        setMeasuredDimension(maxW + paddingLeft + paddingRight, y + lineH + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            val x = paddingLeft + xs[i]
            val y = paddingTop + ys[i]
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
        }
    }

    override fun generateDefaultLayoutParams(): LayoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    override fun generateLayoutParams(attrs: android.util.AttributeSet?): LayoutParams = LayoutParams(context, attrs)
    override fun generateLayoutParams(p: LayoutParams?): LayoutParams = LayoutParams(p)
    override fun checkLayoutParams(p: LayoutParams?): Boolean = p != null
}

/** Sizes for the app cards. */
class TileStyle(private val ctx: Context) {
    private fun dp(v: Int) = Ui.dp(ctx, v)
    val icon = dp(48)
    /** The side strip on a Running now card. */
    val rail = dp(76)
    /** The landscape/portrait badge next to an app icon. */
    val badge = dp(24)
    val nameSp = 15f
    val pkgSp = 11f
    val pillSp = 10.5f
    val pillH = dp(8)
    val pillV = dp(3)
    val pad = dp(12)
    /** The ⋮ and mute buttons: the standard 48 dp touch size. */
    val btnDp = 48
    val btn = dp(btnDp)
}

/**
 * A single line of pills. If they don't fit at [maxSp] the text of all of them gets smaller (down to [minSp]) until they
 * do; if they still don't fit, they are narrowed in proportion. With [fill] the pills grow to use the whole line.
 */
class OneLineRow(ctx: Context, private val gap: Int, private val maxSp: Float, private val minSp: Float, private val fill: Boolean) : ViewGroup(ctx) {
    private var xs = IntArray(0)
    private var ws = IntArray(0)
    private val scratch = Paint()

    private fun natural(c: View, sp: Float): Int {
        if (c !is TextView) {
            c.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            return c.measuredWidth
        }
        scratch.set(c.paint)
        scratch.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)
        val slack = (2 * resources.displayMetrics.density).toInt()
        return Math.ceil(scratch.measureText(c.text.toString()).toDouble()).toInt() + c.paddingLeft + c.paddingRight + slack
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val mode = MeasureSpec.getMode(widthSpec)
        val avail = (MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
        val n = childCount
        if (xs.size < n) { xs = IntArray(n); ws = IntArray(n) }
        var shown = 0
        for (i in 0 until n) if (getChildAt(i).visibility != GONE) shown++
        val gaps = gap * (shown - 1).coerceAtLeast(0)

        // The biggest text size at which everything fits.
        var sp = maxSp
        while (mode != MeasureSpec.UNSPECIFIED && sp > minSp) {
            var total = gaps
            for (i in 0 until n) { val c = getChildAt(i); if (c.visibility != GONE) total += natural(c, sp) }
            if (total <= avail) break
            sp = (sp - 0.5f).coerceAtLeast(minSp)
        }
        for (i in 0 until n) { val c = getChildAt(i); if (c is TextView) c.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp) }

        var total = 0
        for (i in 0 until n) {
            val c = getChildAt(i)
            if (c.visibility == GONE) { ws[i] = 0; continue }
            c.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            ws[i] = c.measuredWidth
            total += ws[i]
        }
        if (mode != MeasureSpec.UNSPECIFIED && total > 0 && (total + gaps > avail || fill)) {
            val room = (avail - gaps).coerceAtLeast(0)
            for (i in 0 until n) if (getChildAt(i).visibility != GONE) ws[i] = (ws[i].toLong() * room / total).toInt()
        }

        var x = 0
        var h = 0
        for (i in 0 until n) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            c.measure(MeasureSpec.makeMeasureSpec(ws[i], MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            xs[i] = x
            x += ws[i] + gap
            h = maxOf(h, c.measuredHeight)
        }
        val w = if (mode == MeasureSpec.UNSPECIFIED) (x - gap).coerceAtLeast(0) else avail
        setMeasuredDimension(w + paddingLeft + paddingRight, h + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            val x = paddingLeft + xs[i]
            c.layout(x, paddingTop, x + c.measuredWidth, paddingTop + c.measuredHeight)
        }
    }

    override fun generateDefaultLayoutParams(): LayoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    override fun generateLayoutParams(attrs: android.util.AttributeSet?): LayoutParams = LayoutParams(context, attrs)
    override fun generateLayoutParams(p: LayoutParams?): LayoutParams = LayoutParams(p)
    override fun checkLayoutParams(p: LayoutParams?): Boolean = p != null
}

/** Lays its children out in [cols] equal columns, row after row. Every card in a row is as tall as the tallest one. */
class CardGrid(ctx: Context, private val cols: Int, private val gap: Int) : ViewGroup(ctx) {
    private var xs = IntArray(0)
    private var ys = IntArray(0)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val inner = (w - paddingLeft - paddingRight).coerceAtLeast(0)
        val cell = ((inner - gap * (cols - 1)) / cols).coerceAtLeast(0)
        val n = childCount
        if (xs.size < n) { xs = IntArray(n); ys = IntArray(n) }
        var y = 0
        var i = 0
        while (i < n) {
            val end = minOf(i + cols, n)
            var rowH = 0
            for (k in i until end) {
                val c = getChildAt(k)
                c.measure(MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                rowH = maxOf(rowH, c.measuredHeight)
            }
            for (k in i until end) {
                val c = getChildAt(k)
                c.measure(MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rowH, MeasureSpec.EXACTLY))
                xs[k] = (k - i) * (cell + gap)
                ys[k] = y
            }
            y += rowH + gap
            i = end
        }
        setMeasuredDimension(w, (y - gap).coerceAtLeast(0) + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val x = paddingLeft + xs[i]
            val y = paddingTop + ys[i]
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
        }
    }

    override fun generateDefaultLayoutParams(): LayoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    override fun generateLayoutParams(attrs: android.util.AttributeSet?): LayoutParams = LayoutParams(context, attrs)
    override fun generateLayoutParams(p: LayoutParams?): LayoutParams = LayoutParams(p)
    override fun checkLayoutParams(p: LayoutParams?): Boolean = p != null
}

/** The little round badge on an app icon's corner: a wide frame for landscape, a tall one for portrait. */
class OrientBadge(ctx: Context, private val landscape: Boolean, ringColor: Int = Ui.SURFACE) : View(ctx) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ringColor }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.ACCENT_CONT }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.ACCENT
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(ctx, 1) * 1.5f
    }
    private val rect = RectF()

    init { contentDescription = if (landscape) "Landscape" else "Portrait" }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f
        val inner = r - Ui.dp(context, 2)
        canvas.drawCircle(cx, cy, r, ring)
        canvas.drawCircle(cx, cy, inner, fill)
        val hw = if (landscape) inner * 0.56f else inner * 0.36f
        val hh = if (landscape) inner * 0.36f else inner * 0.56f
        rect.set(cx - hw, cy - hh, cx + hw, cy + hh)
        val rad = Ui.dp(context, 2).toFloat()
        canvas.drawRoundRect(rect, rad, rad, line)
    }
}

/**
 * A card you can press and hold anywhere to pick it up. Once it is lifted, [reorder] moves it with the finger and the
 * touch is no longer a tap.
 */
class DragCard(ctx: Context) : LinearLayout(ctx) {
    var reorder: GridReorder? = null
    private var lifted = false
    private var rawX = 0f
    private var rawY = 0f

    init {
        setOnLongClickListener {
            val r = reorder
            if (r != null && r.begin(this, rawX, rawY)) {
                lifted = true
                isPressed = false
                true
            } else false
        }
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        rawX = ev.rawX
        rawY = ev.rawY
        if (!lifted) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> reorder?.move(ev.rawX, ev.rawY)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                lifted = false
                reorder?.drop()
                val c = MotionEvent.obtain(ev)
                c.action = MotionEvent.ACTION_CANCEL
                super.onTouchEvent(c) // lets the card forget the press
                c.recycle()
            }
        }
        return true
    }
}
