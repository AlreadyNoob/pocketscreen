package com.hiderlab.vd

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView

/** A Material-style icon from a vector drawable, tinted at draw time, so it is always sharp. */
class GlyphView(ctx: Context, glyph: Int) : ImageView(ctx) {
    companion object {
        const val PLAY = 0
        const val PAUSE = 1
        const val STOP = 2
        const val CLOSE = 3
        const val ADD = 4
        const val EDIT = 5
        const val TRASH = 6
        const val COPY = 7
        const val GEAR = 8
        const val CHECK = 9
        const val UNDO = 10
        const val TARGET = 11
        const val LIST = 12
        const val LEFT = 13
        const val RIGHT = 14
        const val EYE = 15
        const val EYE_OFF = 16
        private val RES = intArrayOf(
            R.drawable.ic_g_play, R.drawable.ic_g_pause, R.drawable.ic_g_stop, R.drawable.ic_g_close,
            R.drawable.ic_g_add, R.drawable.ic_g_edit, R.drawable.ic_g_trash, R.drawable.ic_g_copy,
            R.drawable.ic_g_gear, R.drawable.ic_g_check, R.drawable.ic_g_undo, R.drawable.ic_g_target,
            R.drawable.ic_g_list, R.drawable.ic_g_left, R.drawable.ic_g_right, R.drawable.ic_g_eye,
            R.drawable.ic_g_eye_off
        )
    }

    var glyph: Int = glyph
        set(v) { field = v; setImageResource(RES[v]) }
    var tint: Int = Color.WHITE
        set(v) { field = v; setColorFilter(v) }

    init {
        scaleType = ScaleType.FIT_CENTER
        setImageResource(RES[glyph])
        setColorFilter(Color.WHITE)
    }
}

/** A square button holding one [GlyphView]. Press and hold shows what it does. */
class IconButton(ctx: Context, glyph: Int, private val sizeDp: Int = 44, iconDp: Int = 22, private val desc: String = "") : FrameLayout(ctx) {
    val gv = GlyphView(ctx, glyph)

    init {
        val d = ctx.resources.displayMetrics.density
        addView(gv, LayoutParams((iconDp * d).toInt(), (iconDp * d).toInt(), Gravity.CENTER))
        contentDescription = desc
        fill(Color.argb(60, 255, 255, 255))
        setOnLongClickListener {
            if (desc.isNotEmpty()) Ui.toast(ctx, desc)
            true
        }
    }

    fun fill(color: Int) {
        background = Ui.shape(color, Ui.dpf(context, sizeDp * 0.32f))
    }
}
