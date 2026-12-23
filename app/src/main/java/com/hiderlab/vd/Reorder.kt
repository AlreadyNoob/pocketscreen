package com.hiderlab.vd

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView

/**
 * Drag-to-reorder for cards laid out in a grid (the children of [grid], in order). [begin] lifts a card with an outline;
 * [move] makes it follow the finger while the others slide out of the way; [drop] puts it down, then [onDrop] gets the
 * index the card came from and the index it goes to. Holding the finger near the top or bottom of the screen scrolls the page.
 */
class GridReorder(private val grid: ViewGroup, private val onDrop: (from: Int, to: Int) -> Unit) {
    private var cards: List<View> = emptyList()
    private var lefts = IntArray(0)
    private var tops = IntArray(0)
    private var ws = IntArray(0)
    private var hs = IntArray(0)
    private var drag = -1
    private var target = 0
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var startScroll = 0
    private var scroller: ScrollView? = null
    private var savedBg: Drawable? = null

    /** Scrolls the page while the finger is near its top or bottom edge. */
    private val tick = object : Runnable {
        override fun run() {
            val sv = scroller
            if (drag < 0 || sv == null) return
            val loc = IntArray(2)
            sv.getLocationOnScreen(loc)
            val edge = Ui.dp(grid.context, 90)
            val top = loc[1] + edge
            val bottom = loc[1] + sv.height - edge
            val speed = Ui.dp(grid.context, 12)
            val step = when {
                lastY < top -> -(speed * ((top - lastY) / edge).coerceIn(0f, 1f)).toInt()
                lastY > bottom -> (speed * ((lastY - bottom) / edge).coerceIn(0f, 1f)).toInt()
                else -> 0
            }
            if (step != 0) {
                sv.scrollBy(0, step)
                update()
            }
            grid.postDelayed(this, 16)
        }
    }

    private fun findScroll(): ScrollView? {
        var p = grid.parent
        while (p != null && p !is ScrollView) p = p.parent
        return p as? ScrollView
    }

    /** Lifts [card]. Returns false if there is nothing to reorder. */
    fun begin(card: View, rawX: Float, rawY: Float): Boolean {
        if (drag >= 0) return false
        val n = grid.childCount
        if (n < 2) return false
        val list = List(n) { grid.getChildAt(it) }
        val i = list.indexOf(card)
        if (i < 0) return false
        cards = list
        lefts = IntArray(n) { list[it].left }
        tops = IntArray(n) { list[it].top }
        ws = IntArray(n) { list[it].width }
        hs = IntArray(n) { list[it].height }
        drag = i
        target = i
        startX = rawX
        startY = rawY
        lastX = rawX
        lastY = rawY
        scroller = findScroll()
        startScroll = scroller?.scrollY ?: 0
        grid.requestDisallowInterceptTouchEvent(true)
        savedBg = card.background
        val outline = GradientDrawable()
        outline.setColor(Ui.SURFACE)
        outline.cornerRadius = Ui.dp(grid.context, 20).toFloat()
        outline.setStroke(Ui.dp(grid.context, 2), Ui.ACCENT)
        card.background = outline
        card.translationZ = Ui.dp(grid.context, 10).toFloat()
        card.animate().scaleX(1.04f).scaleY(1.04f).setDuration(120).start()
        grid.post(tick)
        return true
    }

    fun move(rawX: Float, rawY: Float) {
        if (drag < 0) return
        lastX = rawX
        lastY = rawY
        update()
    }

    /** The order of the cards if the dragged one were dropped where it is now. */
    private fun order(): List<Int> = cards.indices.filter { it != drag }.toMutableList().also { it.add(target, drag) }

    private fun update() {
        val i = drag
        if (i < 0) return
        val scrolled = (scroller?.scrollY ?: 0) - startScroll
        val dx = (lastX - startX).coerceIn(-lefts[i].toFloat(), (grid.width - ws[i] - lefts[i]).toFloat().coerceAtLeast(-lefts[i].toFloat()))
        val dy = (lastY - startY + scrolled).coerceIn(-tops[i].toFloat(), (grid.height - hs[i] - tops[i]).toFloat().coerceAtLeast(-tops[i].toFloat()))
        cards[i].translationX = dx
        cards[i].translationY = dy
        val cx = lefts[i] + dx + ws[i] / 2f
        val cy = tops[i] + dy + hs[i] / 2f
        var best = target
        var bestD = Float.MAX_VALUE
        for (k in cards.indices) {
            val sx = lefts[k] + ws[k] / 2f
            val sy = tops[k] + hs[k] / 2f
            val d = (cx - sx) * (cx - sx) + (cy - sy) * (cy - sy)
            if (d < bestD) { bestD = d; best = k }
        }
        if (best != target) {
            target = best
            slide()
        }
    }

    /** Slides the other cards to where they go for the current [target]. Place k of the new order is where card k is now. */
    private fun slide() {
        for ((k, j) in order().withIndex()) {
            if (j == drag) continue
            cards[j].animate().translationX((lefts[k] - lefts[j]).toFloat()).translationY((tops[k] - tops[j]).toFloat()).setDuration(150).start()
        }
    }

    fun drop() {
        val i = drag
        if (i < 0) return
        grid.removeCallbacks(tick)
        val k = target
        val card = cards[i]
        val bg = savedBg
        drag = -1
        card.animate()
            .translationX((lefts[k] - lefts[i]).toFloat()).translationY((tops[k] - tops[i]).toFloat())
            .scaleX(1f).scaleY(1f).setDuration(120)
            .withEndAction {
                card.translationZ = 0f
                card.background = bg
                if (k != i) onDrop(i, k)
            }.start()
    }
}
