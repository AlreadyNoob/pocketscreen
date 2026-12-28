package com.hiderlab.vd

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.view.ViewGroup
import android.graphics.Canvas
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/**
 * Live view of one hidden display (pass its id as the "display" extra). Touches go to the
 * display, the phone's keyboard (or a physical one) types straight into the focused app.
 * Back (an edge swipe recognised here, or the back key) goes to the app or is ignored, per Settings;
 * the arrow in the top bar is the way out.
 */
class ViewerActivity : Activity(), SurfaceHolder.Callback, InputSink {

    private lateinit var sv: InputSurfaceView
    private var suppressKb = false
    private var backControls = true
    private var lastBack = 0L
    private var barsShown = false
    // Edge swipe -> Back, done here because the system's own back swipe is excluded (see updateGestureExclusion).
    private var edgeTracking = false
    private var edgeFired = false
    private var edgeStartX = 0f
    private var edgeStartY = 0f
    private var edgeFromLeft = false
    private var pkgOnDisplay: String? = null
    private var muted = false
    private var uiLocked = false
    private var lastSub = ""
    private var subStatus = ""
    private var subDetail = ""
    private var subErr = false
    private var subStat = false
    private var subReady = false
    private var showTaps = false
    private var taps: TapDots? = null
    // The "Sound muted" and "Touch input off" pills: a soft amber that follows the theme, so they differ from the green and grey ones without glaring.
    private val warnBg get() = if (Ui.DARK) 0xFF5C3B00.toInt() else 0xFFFFE0B2.toInt()
    private val warnFg get() = if (Ui.DARK) 0xFFFFD9A0.toInt() else 0xFF6D3F00.toInt()
    private lateinit var box: FrameLayout
    private var insL = 0 // space at the left and right the picture keeps clear of (camera cutout, system bars)
    private var insR = 0
    private lateinit var titleView: TextView
    private lateinit var timeView: TextView
    private lateinit var kbIcon: IconView
    private lateinit var moreIcon: IconView
    private var touchEnabled = true
    private lateinit var rootView: View
    private lateinit var bubble: BubbleView
    private var macroUi: MacroUi? = null
    private var fullscreen = false
    private var fsDecided = false
    private var bubbleRight = true
    private var bubbleFy = 0.25f
    private var bubbleDragging = false
    private var bubbleLand: Boolean? = null
    private var bubbleFx = -1f // how far across the screen the bubble rests when it isn't snapped to an edge; -1 = not placed freely yet
    private var menuOpen = false
    private val menuItems = ArrayList<BubbleView>()
    private lateinit var mFps: BubbleView
    private lateinit var mMute: BubbleView
    private lateinit var mTouch: BubbleView
    private lateinit var mMacro: BubbleView
    private lateinit var mKb: BubbleView
    private lateinit var mTaps: BubbleView
    private lateinit var mLock: BubbleView
    /** Closes the opened bubbles once they have been left alone for the time set in Settings. */
    private val collapseRun = Runnable { setMenu(false) }

    /** Fades the exit bubble once it has been left alone for the time set in Settings. */
    private val fadeRun = Runnable {
        if (!fullscreen || menuOpen || !::bubble.isInitialized) return@Runnable
        val faded = minOf(AppSettings.exitFadedOpacity(this), AppSettings.exitOpacity(this))
        bubble.animate().alpha(faded / 100f).setDuration(400).start()
    }
    private var displayId = -1
    private var dw = 720
    private var dh = 1280
    private var landscape = false
    private var rot = 0
    private var displayLandscape = false
    private var turnWorks = true
    private var upright = false
    private var pw = 720 // the picture as it is shown: the display's size, or swapped when it is turned upright
    private var ph = 1280
    private var picSc: SurfaceControl? = null
    private var picSurface: Surface? = null
    private var touches = 0
    private var kbVisible = false
    private var startedHidden = false
    private var kbToggledByUser = false
    private val ui = Handler(Looper.getMainLooper())

    @Volatile private var pollBusy = false

    private val poll = object : Runnable {
        override fun run() {
            // A slow answer from the helper must not leave one more thread waiting behind it every second.
            if (!pollBusy) { pollBusy = true; Thread { try {
                Vd.refreshInfo()
                val gone = Vd.display(displayId) == null
                val r = try { Vd.service?.rotation(displayId) ?: 0 } catch (_: Throwable) { 0 }
                ui.post {
                    if (gone) { leave(); return@post }
                    if (r != rot) turn(r)
                    val pk = pkgOnDisplay
                    if (pk != null) { val m = Vd.isMuted(this@ViewerActivity, pk); if (m != muted) showMuted(m) }
                    val t0 = if (pk != null) Vd.sessionStart(this@ViewerActivity, pk) else null
                    val status = if (t0 != null) {
                        val m = ((System.currentTimeMillis() - t0) / 60000L).coerceAtLeast(0)
                        "Running " + (if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m")
                    } else ""
                    val detail = (if (landscape) "Landscape" else "Portrait") + " ${dw}×${dh}" +
                        (if (rot != 0) " (rotated ${rot * 90}°)" else "")
                    // Only touch the view when something changed: re-setting the same text still
                    // triggers a layout pass, which shows up as a hitch once a second.
                    subStatus = status
                    subDetail = detail
                    subErr = Vd.inputError.isNotEmpty()
                    subStat = pk != null && (AppSettings.showStats(this@ViewerActivity) || pk.let { AppSettings.showFps(this@ViewerActivity, it) })
                    subReady = true
                    redrawSub()
                }
            } finally { pollBusy = false } }.start() }
            ui.postDelayed(this, 1000)
        }
    }

    private var statLast: Vd.Stat? = null
    @Volatile private var statBusy = false

    // Memory and CPU of the app on this display, read once a second and written into the pills in place.
    private val statLoop = object : Runnable {
        override fun run() {
            val pk = pkgOnDisplay
            val fps = pk != null && AppSettings.showFps(this@ViewerActivity, pk)
            // In full screen only the floating counter shows numbers, and only with "Show FPS" on: otherwise read nothing.
            // Memory and CPU: for the counter in full screen, for the pills outside it.
            val mem = pk != null && (fps || (!fullscreen && AppSettings.showStats(this@ViewerActivity)))
            if (pk != null && !statBusy && mem) {
                statBusy = true
                Thread {
                    try {
                        val s = Vd.appStats(if (mem) listOf(pk) else emptyList(), if (fps) listOf(pk) else emptyList())[pk]
                        ui.post {
                            statLast = s
                            if (fps && ::fpsView.isInitialized && ::sideStats.isInitialized) {
                                if (pk != graphPkg) { graphPkg = pk; forgetGraphs() }
                                s?.fps?.let { fpsView.add(it); barStats.add(it); sideStats.add(it) }
                            }
                            applyStat()
                        }
                    } catch (_: Throwable) {
                    } finally { statBusy = false }
                }.start()
            }
            ui.postDelayed(this, 1000)
        }
    }

    private fun applyStat() {
        if (::sideStats.isInitialized) {
            barStats.show(statLast)
            sideStats.show(statLast)
        }
        updateFpsCounter()
    }

    private fun forgetGraphs() {
        if (::fpsView.isInitialized) fpsView.forget()
        if (::sideStats.isInitialized) { barStats.forget(); sideStats.forget() }
    }

    /** Brings the bars up to date: running time, stats, and which buttons are lit because something is off or running. */
    private fun showSub(status: String, err: Boolean, stats: Boolean = false) {
        if (!::sideStats.isInitialized) return
        errView.visibility = if (err && !fullscreen) View.VISIBLE else View.GONE
        if (err) errView.text = "Input error: ${Vd.inputError}"
        timeView.text = status
        sideStats.time = status.removePrefix("Running ")
        val frames = stats && fpsOn()
        barStats.parts(frames, stats)
        sideStats.parts(frames, stats)
        barStats.visibility = if (stats) View.VISIBLE else View.GONE
        barStats.show(statLast)
        sideStats.show(statLast)
        soundTool.icon.setKind(if (muted) IconView.MUTED else IconView.VOLUME)
        soundTool.view.contentDescription = if (muted) "Unmute audio" else "Mute audio"
        light(soundTool, muted)
        touchTool.view.contentDescription = if (touchEnabled) "Turn off touch input" else "Turn on touch input"
        light(touchTool, !touchEnabled)
        light(macroTool, Macro.state(displayId) != Macro.STOPPED)
    }

    // ---- the controls around the picture when not in full screen: a column on each side with the phone on its side, a top and a bottom bar when it is upright ----

    private class Tool(val view: LinearLayout, val icon: IconView, val label: TextView)

    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var leftRail: LinearLayout
    private lateinit var rightRail: LinearLayout
    private lateinit var barStats: StatsPill
    private lateinit var sideStats: StatsPill
    private lateinit var errView: TextView
    private lateinit var backTool: Tool
    private lateinit var soundTool: Tool
    private lateinit var touchTool: Tool
    private lateinit var macroTool: Tool
    private var tools: List<Tool> = emptyList() // everything but Back, in order
    private var barsSide: Boolean? = null

    private fun tool(kind: Int, name: String, desc: String, onClick: () -> Unit): Tool {
        val icon = IconView(this, kind, 44, interactive = false) // the size of the old bar buttons
        val label = Ui.text(this, name, 10f, Ui.MUTED)
        label.isSingleLine = true
        val v = LinearLayout(this)
        v.orientation = LinearLayout.VERTICAL
        v.gravity = Gravity.CENTER
        v.addView(icon, LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)))
        v.addView(label, LinearLayout.LayoutParams(-2, -2).apply { topMargin = -Ui.dp(this@ViewerActivity, 8) })
        v.isClickable = true
        v.isFocusable = true
        v.contentDescription = desc
        v.background = Ui.withRipple(null, Ui.dpf(this, 12f))
        v.setOnClickListener { onClick() }
        return Tool(v, icon, label)
    }

    private fun light(t: Tool, on: Boolean) {
        t.icon.tint = if (on) warnFg else Ui.TEXT
        t.label.setTextColor(if (on) warnFg else Ui.MUTED)
        t.view.background = Ui.withRipple(if (on) Ui.shape(warnBg, Ui.dpf(this, 12f)) else null, Ui.dpf(this, 12f))
    }

    private fun bar(vertical: Boolean): LinearLayout = LinearLayout(this).also {
        it.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        it.gravity = Gravity.CENTER
        it.setBackgroundColor(Ui.BG)
        it.visibility = View.GONE
    }

    private fun buildBars() {
        backTool = tool(IconView.BACK, "Back", "Back to main menu") { leave() }
        soundTool = tool(IconView.VOLUME, "Sound", "Mute audio") { toggleMute() }
        touchTool = tool(IconView.TOUCH, "Touch", "Turn off touch input") { toggleTouch() }
        val kb = tool(IconView.KEYBOARD, "Keyboard", "Toggle keyboard") { toggleKeyboard() }
        macroTool = tool(IconView.MACRO, "Macro", "Macro") { openMacro() }
        val full = tool(IconView.FULLSCREEN, "Full", "Full screen") { fsDecided = true; setFullscreen(true) }
        val more = tool(IconView.MORE, "More", "More") { showBarMenu() }
        kbIcon = kb.icon
        moreIcon = more.icon
        tools = listOf(soundTool, touchTool, kb, macroTool, full, more)

        topBar = bar(false)
        bottomBar = bar(false)
        leftRail = bar(true)
        rightRail = bar(true)

        val titles = LinearLayout(this)
        titles.orientation = LinearLayout.VERTICAL
        titles.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0)
        titleView = Ui.text(this, "Display #$displayId", 16f, Ui.TEXT, bold = true)
        titleView.isSingleLine = true
        titleView.ellipsize = TextUtils.TruncateAt.END
        timeView = Ui.text(this, "", 11f, Ui.MUTED)
        timeView.isSingleLine = true
        titles.addView(titleView)
        titles.addView(timeView)
        barStats = StatsPill(this, compact = true)
        barStats.visibility = View.GONE
        topBar.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        topBar.addView(barStats, LinearLayout.LayoutParams(-2, -2))
        sideStats = StatsPill(this, vertical = true)
        leftRail.addView(sideStats, LinearLayout.LayoutParams(-1, 0, 1f))

        // With the keyboard up the side columns are short: the buttons keep their icons and drop their names.
        rightRail.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val names = if (v.height >= Ui.dp(this, 320)) View.VISIBLE else View.GONE
            if (barsSide == true) ui.post { for (t in tools) if (t.label.visibility != names) t.label.visibility = names }
        }
    }

    /** Puts the buttons where the way the phone is held wants them, and hides everything in full screen. */
    private fun placeBars() {
        if (!::sideStats.isInitialized) return
        val side = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (barsSide != side) {
            barsSide = side
            (backTool.view.parent as? ViewGroup)?.removeView(backTool.view)
            if (side) leftRail.addView(backTool.view, 0, LinearLayout.LayoutParams(-1, Ui.dp(this, 52)))
            else topBar.addView(backTool.view, 0, LinearLayout.LayoutParams(Ui.dp(this, 48), -1))
            for (t in tools) {
                (t.view.parent as? ViewGroup)?.removeView(t.view)
                if (side) rightRail.addView(t.view, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(Ui.dp(this@ViewerActivity, 4), Ui.dp(this@ViewerActivity, 2), Ui.dp(this@ViewerActivity, 4), Ui.dp(this@ViewerActivity, 2)) })
                else { t.label.visibility = View.VISIBLE; bottomBar.addView(t.view, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(Ui.dp(this@ViewerActivity, 2), Ui.dp(this@ViewerActivity, 3), Ui.dp(this@ViewerActivity, 2), Ui.dp(this@ViewerActivity, 3)) }) }
            }
        }
        val upAndDown = if (!fullscreen && !side) View.VISIBLE else View.GONE
        val sides = if (!fullscreen && side) View.VISIBLE else View.GONE
        topBar.visibility = upAndDown
        bottomBar.visibility = upAndDown
        leftRail.visibility = sides
        rightRail.visibility = sides
        if (::errView.isInitialized) errView.visibility = if (!fullscreen && subErr) View.VISIBLE else View.GONE
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        ui.post { placeBars(); window.decorView.requestApplyInsets() } // the phone may have been turned
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)
        displayId = intent.getIntExtra("display", -1)
        fullscreen = savedInstanceState?.getBoolean("fs") ?: false
        fsDecided = savedInstanceState != null
        val d = Vd.display(displayId)
        if (Vd.service == null || d == null) {
            Ui.toast(this, "That hidden display is gone.", long = true)
            finish()
            return
        }
        dw = d.w
        dh = d.h
        displayLandscape = d.landscape
        rot = try { Vd.service?.rotation(displayId) ?: 0 } catch (_: Throwable) { 0 }
        shape() // also matches the phone's orientation to what the display shows, so it fills the screen
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        // A translucent window lets the display view punch its own hole in the same frame it draws, so the
        // overlays (macro panel, pointers, bubble) move with no stale dark rectangles behind them.
        window.setFormat(PixelFormat.TRANSLUCENT)

        backControls = AppSettings.backGesture(this)
        // Back gestures go to the app on the display (or are swallowed if turned off in Settings).
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                OnBackInvokedCallback { sendBack() }
            )
        }

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.BLACK)
        // The keyboard takes its space off the bottom of the viewer, and the whole display is scaled
        // down to fit in what is left above it (see fit()).
        Ui.applyInsets(root, ime = true, onIme = { visible, _ ->
            val wasVisible = kbVisible
            kbVisible = visible
            // Only on the shown -> hidden change, so a keyboard that is still opening isn't cancelled.
            if (wasVisible && !visible && ::sv.isInitialized && suppressKb) setEditor(false)
            if (::kbIcon.isInitialized) kbIcon.tint = if (visible) Ui.ACCENT else Ui.TEXT
            refreshMenu()
        }, edgeToEdge = { fullscreen }, sides = false, onInsets = { ins ->
            sidesFor(ins)
            // For the debug log only: when do the system bars show up?
            if (Build.VERSION.SDK_INT >= 30) {
                val shown = ins.isVisible(WindowInsets.Type.statusBars()) || ins.isVisible(WindowInsets.Type.navigationBars())
                if (shown != barsShown) { barsShown = shown; Debug.write("viewer: system bars ${if (shown) "shown" else "hidden"}") }
            }
        })

        // ---- the controls around the picture ----
        uiLocked = AppSettings.uiLocked(this)
        buildBars()

        // ---- the display itself ----
        box = FrameLayout(this)
        sv = InputSurfaceView(this)
        sv.setWillNotDraw(false)
        sv.sink = this
        suppressKb = AppSettings.suppressKeyboard(this)
       dio"
        light(soundTool, muted)
        touchTool.view.contentDescription = if (touchEnabled) "Turn off touch input" else "Turn on touch input"
        light(touchTool, !touchEnabled)
        light(macroTool, Macro.state(displayId) != Macro.STOPPED)
    }

    // ---- the controls around the picture when not in full screen: a column on each side with the phone on its side, a top and a bottom bar when it is upright ----

    private class Tool(val view: LinearLayout, val icon: IconView, val label: TextView)

    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var leftRail: LinearLayout
    private lateinit var rightRail: LinearLayout
    private lateinit var barStats: StatsPill
    private lateinit var sideStats: StatsPill
    private lateinit var errView: TextView
    private lateinit var backTool: Tool
    private lateinit var soundTool: Tool
    private lateinit var touchTool: Tool
    private lateinit var macroTool: Tool
    private var tools: List<Tool> = emptyList() // everything but Back, in order
    private var barsSide: Boolean? = null

    private fun tool(kind: Int, name: String, desc: String, onClick: () -> Unit): Tool {
        val icon = IconView(this, kind, 44, interactive = false) // the size of the old bar buttons
        val label = Ui.text(this, name, 10f, Ui.MUTED)
        label.isSingleLine = true
        val v = LinearLayout(this)
        v.orientation = LinearLayout.VERTICAL
        v.gravity = Gravity.CENTER
        v.addView(icon, LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)))
        v.addView(label, LinearLayout.LayoutParams(-2, -2).apply { topMargin = -Ui.dp(this@ViewerActivity, 8) })
        v.isClickable = true
        v.isFocusable = true
        v.contentDescription = desc
        v.background = Ui.withRipple(null, Ui.dpf(this, 12f))
        v.setOnClickListener { onClick() }
        return Tool(v, icon, label)
    }

    private fun light(t: Tool, on: Boolean) {
        t.icon.tint = if (on) warnFg else Ui.TEXT
        t.label.setTextColor(if (on) warnFg else Ui.MUTED)
        t.view.background = Ui.withRipple(if (on) Ui.shape(warnBg, Ui.dpf(this, 12f)) else null, Ui.dpf(this, 12f))
    }

    private fun bar(vertical: Boolean): LinearLayout = LinearLayout(this).also {
        it.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        it.gravity = Gravity.CENTER
        it.setBackgroundColor(Ui.BG)
        it.visibility = View.GONE
    }

    private fun buildBars() {
        backTool = tool(IconView.BACK, "Back", "Back to main menu") { leave() }
        soundTool = tool(IconView.VOLUME, "Sound", "Mute audio") { toggleMute() }
        touchTool = tool(IconView.TOUCH, "Touch", "Turn off touch input") { toggleTouch() }
        val kb = tool(IconView.KEYBOARD, "Keyboard", "Toggle keyboard") { toggleKeyboard() }
        macroTool = tool(IconView.MACRO, "Macro", "Macro") { openMacro() }
        val full = tool(IconView.FULLSCREEN, "Full", "Full screen") { fsDecided = true; setFullscreen(true) }
        val more = tool(IconView.MORE, "More", "More") { showBarMenu() }
        kbIcon = kb.icon
        moreIcon = more.icon
        tools = listOf(soundTool, touchTool, kb, macroTool, full, more)

        topBar = bar(false)
        bottomBar = bar(false)
        leftRail = bar(true)
        rightRail = bar(true)

        val titles = LinearLayout(this)
        titles.orientation = LinearLayout.VERTICAL
        titles.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0)
        titleView = Ui.text(this, "Display #$displayId", 16f, Ui.TEXT, bold = true)
        titleView.isSingleLine = true
        titleView.ellipsize = TextUtils.TruncateAt.END
        timeView = Ui.text(this, "", 11f, Ui.MUTED)
        timeView.isSingleLine = true
        titles.addView(titleView)
        titles.addView(timeView)
        barStats = StatsPill(this, compact = true)
        barStats.visibility = View.GONE
        topBar.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        topBar.addView(barStats, LinearLayout.LayoutParams(-2, -2))
        sideStats = StatsPill(this, vertical = true)
        leftRail.addView(sideStats, LinearLayout.LayoutParams(-1, 0, 1f))

        // With the keyboard up the side columns are short: the buttons keep their icons and drop their names.
        rightRail.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val names = if (v.height >= Ui.dp(this, 320)) View.VISIBLE else View.GONE
            if (barsSide == true) ui.post { for (t in tools) if (t.label.visibility != names) t.label.visibility = names }
        }
    }

    /** Puts the buttons where the way the phone is held wants them, and hides everything in full screen. */
    private fun placeBars() {
        if (!::sideStats.isInitialized) return
        val side = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (barsSide != side) {
            barsSide = side
            (backTool.view.parent as? ViewGroup)?.removeView(backTool.view)
            if (side) leftRail.addView(backTool.view, 0, LinearLayout.LayoutParams(-1, Ui.dp(this, 52)))
            else topBar.addView(backTool.view, 0, LinearLayout.LayoutParams(Ui.dp(this, 48), -1))
            for (t in tools) {
                (t.view.parent as? ViewGroup)?.removeView(t.view)
                if (side) rightRail.addView(t.view, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(Ui.dp(this@ViewerActivity, 4), Ui.dp(this@ViewerActivity, 2), Ui.dp(this@ViewerActivity, 4), Ui.dp(this@ViewerActivity, 2)) })
                else { t.label.visibility = View.VISIBLE; bottomBar.addView(t.view, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(Ui.dp(this@ViewerActivity, 2), Ui.dp(this@ViewerActivity, 3), Ui.dp(this@ViewerActivity, 2), Ui.dp(this@ViewerActivity, 3)) }) }
            }
        }
        val upAndDown = if (!fullscreen && !side) View.VISIBLE else View.GONE
        val sides = if (!fullscreen && side) View.VISIBLE else View.GONE
        topBar.visibility = upAndDown
        bottomBar.visibility = upAndDown
        leftRail.visibility = sides
        rightRail.visibility = sides
        if (::errView.isInitialized) errView.visibility = if (!fullscreen && subErr) View.VISIBLE else View.GONE
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        ui.post { placeBars(); window.decorView.requestApplyInsets() } // the phone may have been turned
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)
        displayId = intent.getIntExtra("display", -1)
        fullscreen = savedInstanceState?.getBoolean("fs") ?: false
        fsDecided = savedInstanceState != null
        val d = Vd.display(displayId)
        if (Vd.service == null || d == null) {
            Ui.toast(this, "That hidden display is gone.", long = true)
            finish()
            return
        }
        dw = d.w
        dh = d.h
        displayLandscape = d.landscape
        rot = try { Vd.service?.rotation(displayId) ?: 0 } catch (_: Throwable) { 0 }
        shape() // also matches the phone's orientation to what the display shows, so it fills the screen
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        // A translucent window lets the display view punch its own hole in the same frame it draws, so the
        // overlays (macro panel, pointers, bubble) move with no stale dark rectangles behind them.
        window.setFormat(PixelFormat.TRANSLUCENT)

        backControls = AppSettings.backGesture(this)
        // Back gestures go to the app on the display (or are swallowed if turned off in Settings).
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                OnBackInvokedCallback { sendBack() }
            )
        }

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.BLACK)
        // The keyboard takes its space off the bottom of the viewer, and the whole display is scaled
        // down to fit in what is left above it (see fit()).
        Ui.applyInsets(root, ime = true, onIme = { visible, _ ->
            val wasVisible = kbVisible
            kbVisible = visible
            // Only on the shown -> hidden change, so a keyboard that is still opening isn't cancelled.
            if (wasVisible && !visible && ::sv.isInitialized && suppressKb) setEditor(false)
            if (::kbIcon.isInitialized) kbIcon.tint = if (visible) Ui.ACCENT else Ui.TEXT
            refreshMenu()
        }, edgeToEdge = { fullscreen }, sides = false, onInsets = { ins ->
            sidesFor(ins)
            // For the debug log only: when do the system bars show up?
            if (Build.VERSION.SDK_INT >= 30) {
                val shown = ins.isVisible(WindowInsets.Type.statusBars()) || ins.isVisible(WindowInsets.Type.navigationBars())
                if (shown != barsShown) { barsShown = shown; Debug.write("viewer: system bars ${if (shown) "shown" else "hidden"}") }
            }
        })

        // ---- the controls around the picture ----
        uiLocked = AppSettings.uiLocked(this)
        buildBars()

        // ---- the display itself ----
        box = FrameLayout(this)
        sv = InputSurfaceView(this)
        sv.setWillNotDraw(false)
        sv.sink = this
        suppressKb = AppSettings.suppressKeyboard(this)
        if (suppressKb) sv.editorAllowed = false
        box.addView(sv, FrameLayout.LayoutParams(1, 1, Gravity.LEFT or Gravity.CENTER_VERTICAL)) // placed by fit()
        showTaps = AppSettings.showTaps(this)
        taps = TapDots().also { box.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        buildOverlay()
        errView = Ui.text(this, "", 12f, Ui.BAD)
        errView.setBackgroundColor(Ui.SURFACE2)
        errView.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4))
        errView.visibility = View.GONE
        box.addView(errView, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        val middle = LinearLayout(this)
        middle.orientation = LinearLayout.HORIZONTAL
        middle.addView(leftRail, LinearLayout.LayoutParams(Ui.dp(this, 64), -1))
        middle.addView(box, LinearLayout.LayoutParams(0, -1, 1f))
        middle.addView(rightRail, LinearLayout.LayoutParams(Ui.dp(this, 64), -1))
        root.addView(topBar, LinearLayout.LayoutParams(-1, Ui.dp(this, 56)))
        root.addView(middle, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(bottomBar, LinearLayout.LayoutParams(-1, Ui.dp(this, 60)))
        rootView = root
        placeBars()
        // The exclusion goes on the full-width box, so it covers the real screen edges even when the
        // display is letterboxed inside it.
        box.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }
        window.decorView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateGestureExclusion() }

        sv.holder.setFixedSize(pw, ph)
        sv.holder.addCallback(this)
        sv.setOnTouchListener { v, e -> onDisplayTouch(v, e) }

        setContentView(root)
        setFullscreen(fullscreen)
        immersive()
        sv.requestFocus()
        loadAppName()
    }

    /**
     * "Show taps": a small circle under each finger on the display, and a ring that fades where it lifted. Never takes a touch
     * itself. On Android 13 and up all of them are drawn into one half-size layer on top of the picture, at most once per screen
     * refresh: a layer per circle made the phone combine about twenty layers with ten fingers down. Older Android moves views.
     */
    private inner class TapDots : FrameLayout(this@ViewerActivity) {
        private val radius = Ui.dpf(this@ViewerActivity, 16f)
        private val stroke = Ui.dpf(this@ViewerActivity, 2f)

        // ---- as one layer ----

        private inner class Ring(val x: Float, val y: Float, val lifted: Long)

        private var parentLayer: SurfaceControl? = null
        private var layer: SurfaceControl? = null
        private var paper: Surface? = null
        private var tx: SurfaceControl.Transaction? = null
        private var bw = 0 // the layer's own size: half the picture's size on screen, stretched back over the picture
        private var bh = 0
        private var sx = 1f
        private var sy = 1f
        private var shown = false
        private var queued = false
        private val downL = HashMap<Int, android.graphics.PointF>()
        private val fading = ArrayList<Ring>()
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val frame = android.view.Choreographer.FrameCallback { draw() }

        /** Makes the layer if it isn't there, or the picture it sits on has changed. False if that can't be done. */
        private fun ready(v: View): Boolean {
            val parent = sv.surfaceControl ?: return false
            if (!parent.isValid || v.width <= 0 || v.height <= 0) return false
            val w = (v.width / 2).coerceAtLeast(1)
            val h = (v.height / 2).coerceAtLeast(1)
            val kx = pw.toFloat() / w
            val ky = ph.toFloat() / h
            if (parent === parentLayer && w == bw && h == bh && kx == sx && ky == sy) return true
            drop()
            return try {
                val sc = SurfaceControl.Builder().setName("PocketScreen taps").setParent(parent).setBufferSize(w, h)
                    .setFormat(android.graphics.PixelFormat.TRANSLUCENT).build()
                layer = sc
                paper = Surface(sc)
                parentLayer = parent
                bw = w
                bh = h
                sx = kx
                sy = ky
                val t = tx ?: SurfaceControl.Transaction().also { tx = it }
                t.setLayer(sc, 10).setScale(sc, kx, ky).setVisibility(sc, false).apply()
                true
            } catch (err: Throwable) {
                Debug.write("viewer: tap circles can't be a layer: $err")
                drop()
                false
            }
        }

        /** Asks for one redraw at the next screen refresh, however many touch events arrive before it. */
        private fun redraw() {
            if (queued) return
            queued = true
            android.view.Choreographer.getInstance().postFrameCallback(frame)
        }

        private fun draw() {
            queued = false
            val sc = layer ?: return
            val surface = paper ?: return
            val t = tx ?: return
            val now = android.os.SystemClock.uptimeMillis()
            fading.removeAll { now - it.lifted >= 250 }
            try {
                val c = surface.lockCanvas(null)
                try {
                    c.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
                    val r = radius / 2f // the layer is half the screen's size
                    paint.style = android.graphics.Paint.Style.FILL
                    paint.color = android.graphics.Color.argb(80, 255, 255, 255)
                    for (p in downL.values) c.drawCircle(p.x, p.y, r, paint)
                    paint.style = android.graphics.Paint.Style.STROKE
                    for (ring in fading) {
                        val k = (now - ring.lifted) / 250f
                        val grow = 1f + 0.75f * k
                        paint.strokeWidth = stroke / 2f * grow
                        paint.color = android.graphics.Color.argb((204 * (1f - k)).toInt().coerceIn(0, 255), 255, 255, 255)
                        c.drawCircle(ring.x, ring.y, (r - stroke / 4f) * grow, paint)
                    }
                } finally {
                    surface.unlockCanvasAndPost(c)
                }
                // Hidden while there is nothing on it, so it costs nothing then.
                val show = downL.isNotEmpty() || fading.isNotEmpty()
                if (show != shown) {
                    shown = show
                    t.setVisibility(sc, show).apply()
                }
            } catch (err: Throwable) {
                Debug.write("viewer: tap circles can't be drawn: $err")
                drop()
                return
            }
            if (fading.isNotEmpty()) redraw()
        }

        private fun ringAt(p: android.graphics.PointF) {
            if (fading.size >= 10) fading.removeAt(0)
            fading.add(Ring(p.x, p.y, android.os.SystemClock.uptimeMillis()))
        }

        private fun trackLayers(e: MotionEvent, v: View) {
            val kx = bw.toFloat() / v.width
            val ky = bh.toFloat() / v.height
            val i = e.actionIndex
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
                    downL[e.getPointerId(i)] = android.graphics.PointF(e.getX(i) * kx, e.getY(i) * ky)
                MotionEvent.ACTION_MOVE -> for (k in 0 until e.pointerCount) downL[e.getPointerId(k)]?.set(e.getX(k) * kx, e.getY(k) * ky)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> downL.remove(e.getPointerId(i))?.let { ringAt(it) }
                MotionEvent.ACTION_CANCEL -> lift()
                else -> return
            }
            redraw()
        }

        /** Takes the layer away (the picture it sits on is going, or "Show taps" was turned off). */
        fun drop() {
            android.view.Choreographer.getInstance().removeFrameCallback(frame)
            queued = false
            shown = false
            downL.clear()
            fading.clear()
            parentLayer = null
            val sc = layer ?: return
            layer = null
            try { tx?.reparent(sc, null)?.apply() } catch (_: Throwable) {}
            try { paper?.release() } catch (_: Throwable) {}
            paper = null
            try { sc.release() } catch (_: Throwable) {}
        }

        // ---- as views (older Android) ----

        private val size = (radius * 2).toInt()
        private val spare = ArrayList<View>()
        private val fingers = HashMap<Int, View>()
        private val rings = ArrayList<View>()
        private var nextRing = 0

        private fun circle(fill: Int, line: Int): View = View(this@ViewerActivity).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(fill)
                if (line > 0) setStroke(line, android.graphics.Color.WHITE)
            }
            visibility = View.INVISIBLE
        }

        init {
            if (Build.VERSION.SDK_INT < 33) for (i in 0 until 10) {
                spare.add(circle(android.graphics.Color.argb(80, 255, 255, 255), 0).also { addView(it, FrameLayout.LayoutParams(size, size)) })
                rings.add(circle(android.graphics.Color.TRANSPARENT, stroke.toInt().coerceAtLeast(1)).also { addView(it, FrameLayout.LayoutParams(size, size)) })
            }
        }

        private fun move(d: View, x: Float, y: Float) {
            d.translationX = x - size / 2f
            d.translationY = y - size / 2f
        }

        private fun letGo(d: View) {
            d.visibility = View.INVISIBLE
            spare.add(d)
            val r = rings[nextRing]
            nextRing = (nextRing + 1) % rings.size
            r.animate().cancel()
            r.translationX = d.translationX
            r.translationY = d.translationY
            r.scaleX = 1f
            r.scaleY = 1f
            r.alpha = 0.8f
            r.visibility = View.VISIBLE
            r.animate().scaleX(1.75f).scaleY(1.75f).alpha(0f).setDuration(250).withEndAction { r.visibility = View.INVISIBLE }
        }

        private fun trackViews(e: MotionEvent, v: View) {
            val ox = v.left.toFloat()
            val oy = v.top.toFloat()
            val i = e.actionIndex
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    val id = e.getPointerId(i)
                    val d = fingers[id] ?: (if (spare.isEmpty()) return else spare.removeAt(spare.size - 1))
                    fingers[id] = d
                    move(d, e.getX(i) + ox, e.getY(i) + oy)
                    d.visibility = View.VISIBLE
                }
                MotionEvent.ACTION_MOVE -> for (k in 0 until e.pointerCount) fingers[e.getPointerId(k)]?.let { move(it, e.getX(k) + ox, e.getY(k) + oy) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> fingers.remove(e.getPointerId(i))?.let { letGo(it) }
                MotionEvent.ACTION_CANCEL -> lift()
            }
        }

        // ---- either way ----

        fun track(e: MotionEvent, v: View) {
            if (Build.VERSION.SDK_INT >= 33) { if (ready(v)) trackLayers(e, v) } else trackViews(e, v)
        }

        /** Every finger lets go at once: each circle turns into the fading ring. */
        fun lift() {
            for (d in fingers.values) letGo(d)
            fingers.clear()
            if (downL.isNotEmpty()) {
                for (p in downL.values) ringAt(p)
                downL.clear()
                redraw()
            }
        }

        fun clear() {
            for (d in fingers.values) { d.visibility = View.INVISIBLE; spare.add(d) }
            fingers.clear()
            for (r in rings) { r.animate().cancel(); r.visibility = View.INVISIBLE }
            drop()
        }
    }

    // ---- touch ----

    private fun onDisplayTouch(v: View, e: MotionEvent): Boolean {
        // While a macro is playing, your own touches on the display are ignored so they cannot clash with its taps.
        // View-only: touches are swallowed. The "Touch input off" pill at the top says so.
        // Either way, a touch we already started on the display must not be left hanging.
        if (Macro.state(displayId) == Macro.PLAYING || !touchEnabled) { cancelHeldTouch(); return true }
        val masked = e.actionMasked
        val action = when (masked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL,
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> masked
            else -> return true
        }
        if (showTaps) taps?.track(e, v)
        // Every finger goes to the display, so multi-touch works.
        val n = e.pointerCount
        val ids = IntArray(n)
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        for (i in 0 until n) {
            ids[i] = e.getPointerId(i)
            val bx = (e.getX(i) * pw / v.width).coerceIn(0f, (pw - 1).toFloat())
            val by = (e.getY(i) * ph / v.height).coerceIn(0f, (ph - 1).toFloat())
            // A turned picture is already upright, so the view maps straight onto the display's logical size.
            // Otherwise: buffer coordinates -> the display's rotated (logical) coordinates.
            if (upright) { xs[i] = bx; ys[i] = by } else when (rot) {
                1 -> { xs[i] = by; ys[i] = dw - 1 - bx }
                3 -> { xs[i] = dh - 1 - by; ys[i] = bx }
                2 -> { xs[i] = dw - 1 - bx; ys[i] = dh - 1 - by }
                else -> { xs[i] = bx; ys[i] = by }
            }
        }
        touches++
        // Android normally hands a view its touches once per frame, a frame late and smoothed. Ask for them
        // as they happen: that is what makes a drag follow the finger closely.
        if (masked == MotionEvent.ACTION_DOWN) v.requestUnbufferedDispatch(e)
        try {
            Vd.service?.touchPointersAt(displayId, action, e.actionIndex, e.downTime, e.eventTime, ids, xs, ys)
        } catch (_: Throwable) {}
        trackHeldTouch(e, masked, ids, xs, ys)
        return true
    }

    // The touch we have started on the display and not ended yet: the display keeps holding a finger until it is
    // told the finger went up, so if we stop forwarding mid-touch (touch input turned off, a macro starting) we
    // have to end it ourselves.
    private var heldTouch = false
    private var heldDownTime = 0L
    private var heldIds = IntArray(0)
    private var heldXs = FloatArray(0)
    private var heldYs = FloatArray(0)

    private fun trackHeldTouch(e: MotionEvent, masked: Int, ids: IntArray, xs: FloatArray, ys: FloatArray) {
        when (masked) {
            MotionEvent.ACTION_DOWN -> { heldTouch = true; heldDownTime = e.downTime }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> heldTouch = false
        }
        if (!heldTouch) return
        if (masked == MotionEvent.ACTION_POINTER_UP) {
            // The finger that is lifting is no longer down.
            val skip = e.actionIndex
            val m = ids.size - 1
            heldIds = IntArray(m)
            heldXs = FloatArray(m)
            heldYs = FloatArray(m)
            var k = 0
            for (i in ids.indices) {
                if (i == skip) continue
                heldIds[k] = ids[i]; heldXs[k] = xs[i]; heldYs[k] = ys[i]
                k++
            }
            if (m == 0) heldTouch = false
        } else {
            heldIds = ids; heldXs = xs; heldYs = ys
        }
    }

    /** Cancels the touch we left open on the display, if any: nothing in the app gets tapped. */
    private fun cancelHeldTouch() {
        if (!heldTouch) return
        heldTouch = false
        taps?.lift() // the "Show taps" circles let go too
        try {
            Vd.service?.touchPointersAt(displayId, MotionEvent.ACTION_CANCEL, 0, heldDownTime,
                android.os.SystemClock.uptimeMillis(), heldIds, heldXs, heldYs)
        } catch (_: Throwable) {}
    }

    // ---- keyboard ----

    override fun text(s: String) {
        try { Vd.service?.typeText(displayId, s) } catch (_: Throwable) {}
    }

    override fun key(action: Int, code: Int, meta: Int) {
        try { Vd.service?.keyEvent(displayId, action, code, meta) } catch (_: Throwable) {}
    }

    /** With "suppress keyboard" on, the surface only counts as a text field while the user has the keyboard open. */
    private fun setEditor(on: Boolean) {
        if (!suppressKb || sv.editorAllowed == on) return
        sv.editorAllowed = on
        getSystemService(InputMethodManager::class.java).restartInput(sv)
    }

    /** Whether the keyboard is on screen right now, asked of the window itself: the remembered value can be stale. */
    private fun keyboardShowing(): Boolean {
        if (Build.VERSION.SDK_INT >= 30) {
            val ins = rootView.rootWindowInsets
            if (ins != null) return ins.isVisible(WindowInsets.Type.ime())
        }
        return kbVisible
    }

    private fun toggleKeyboard() {
        kbToggledByUser = true
        val imm = getSystemService(InputMethodManager::class.java)
        val showing = keyboardShowing()
        Debug.write("viewer: keyboard button, keyboard ${if (showing) "shown" else "hidden"} (remembered: $kbVisible), focus=${sv.hasFocus()}, editor=${sv.editorAllowed}")
        if (showing) {
            imm.hideSoftInputFromWindow(sv.windowToken, 0)
            setEditor(false)
            if (Build.VERSION.SDK_INT < 30) setKb(false)
        } else {
            // Ask what the app's text field wants from the keyboard first (off the main thread), then open it like that.
            Thread {
                val f = readField()
                ui.post {
                    if (isDestroyed) return@post
                    sv.field = f
                    Debug.write("viewer: app text field -> " + (f?.let { "inputType=0x${Integer.toHexString(it.inputType)} imeOptions=0x${Integer.toHexString(it.imeOptions)} newline=${it.enterIsNewline}" } ?: "not found, plain keys without suggestions"))
                    showKeyboard(imm, 0)
                }
            }.start()
            if (Build.VERSION.SDK_INT < 30) setKb(true)
        }
    }

    /** What the app on this display asked of the keyboard for its text field, read from the system. Null when not found. */
    private fun readField(): FieldInfo? {
        val pk = pkgOnDisplay ?: return null
        return try {
            val out = Vd.exec("dumpsys input_method | grep -E 'inputType=0x|packageName='")
            if (out.startsWith("ERR")) return null
            val typeRe = Regex("inputType=0x([0-9a-fA-F]+)")
            val optRe = Regex("imeOptions=0x([0-9a-fA-F]+)")
            val pkgRe = Regex("packageName=(\\S+)")
            var found: FieldInfo? = null
            var type = -1
            var opt = 0
            for (line in out.lineSequence()) {
                val t = typeRe.find(line)
                if (t != null) {
                    type = t.groupValues[1].toLong(16).toInt()
                    opt = optRe.find(line)?.groupValues?.get(1)?.toLong(16)?.toInt() ?: 0
                    continue
                }
                val n = pkgRe.find(line)?.groupValues?.get(1)
                if (n != null && type != -1 && n == pk) found = FieldInfo(type, opt)
                type = -1
            }
            if (found == null) Debug.write("viewer: no text field of $pk in the system's report: ${out.take(400).replace('\n', '|')}")
            found
        } catch (_: Throwable) { null }
    }

    /**
     * The keyboard only attaches to a view that was already a text editor when it took focus. The display is
     * usually focused before the button is tapped (any touch on it focuses it), so the focus is given up and
     * taken back first, and Android gets a moment to register that before the keyboard is asked for. If it
     * still refuses, it is asked again a moment later.
     */
    private fun showKeyboard(imm: InputMethodManager, attempt: Int) {
        if (attempt == 0) {
            setEditor(true)
            if (sv.hasFocus()) sv.clearFocus()
        }
        sv.requestFocus()
        imm.restartInput(sv)
        ui.post {
            val ok = imm.showSoftInput(sv, 0)
            if (Build.VERSION.SDK_INT >= 30) window.insetsController?.show(WindowInsets.Type.ime())
            Debug.write("viewer: showSoftInput -> $ok (try ${attempt + 1})")
            if (!ok && attempt < 2) ui.postDelayed({ if (!keyboardShowing()) showKeyboard(imm, attempt + 1) }, 150)
        }
    }

    private fun setKb(on: Boolean) {
        kbVisible = on
        kbIcon.tint = if (on) Ui.ACCENT else Ui.TEXT
        refreshMenu()
    }

    // ---- leaving: only via the arrow ----

    private fun leave() {
        // Unsaved macro changes: ask first (Save / Discard / Keep editing), then come back here.
        if (macroUi?.confirmLeave { leave() } == true) return
        macroUi?.dismissAll()
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        sendBack()
    }

    /** Back never closes the viewer; it is sent to the app on the display, or ignored if turned off. */
    private fun sendBack() {
        if (!backControls || !touchEnabled) return // with touch input off the app gets no Back either
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastBack < 200) return // the same gesture can arrive through two paths
        lastBack = now
        try {
            Vd.service?.key(displayId, KeyEvent.KEYCODE_BACK, 0)
        } catch (_: Throwable) {}
    }

    /**
     * Back from a swipe that starts at the left or right screen edge. The edges are excluded from
     * the system gestures, so Android never sees this swipe and has no reason to reveal the bars;
     * the app gets the touches and recognises the swipe itself. Nothing is swallowed up front: the
     * touches still reach the display until the swipe turns out to be a back swipe, at which point
     * the display's touch is cancelled and Back is sent.
     */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (!backControls || !touchEnabled) return super.dispatchTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val w = resources.displayMetrics.widthPixels
                val zone = Ui.dp(this, 32)
                edgeFired = false
                edgeTracking = (e.rawX <= zone || e.rawX >= w - zone) && !onBubbleOrPanel(e.rawX, e.rawY)
                edgeFromLeft = e.rawX <= zone
                edgeStartX = e.rawX
                edgeStartY = e.rawY
            }
            MotionEvent.ACTION_MOVE -> if (edgeTracking && !edgeFired && e.pointerCount == 1) {
                val dx = if (edgeFromLeft) e.rawX - edgeStartX else edgeStartX - e.rawX
                val dy = Math.abs(e.rawY - edgeStartY)
                if (dx > Ui.dp(this, 40) && dx > dy) {
                    edgeFired = true
                    val cancel = MotionEvent.obtain(e)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    sendBack()
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> edgeTracking = false
        }
        val swallow = edgeFired
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            edgeTracking = false
            edgeFired = false
        }
        return if (swallow) true else super.dispatchTouchEvent(e)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) sendBack()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    // ---- full screen + edge gestures ----

    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            val c = window.insetsController
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars())
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            // Touches sent to the display move focus away and back on almost every tap, so only redo full
            // screen when the system bars really are showing.
            val bars = Build.VERSION.SDK_INT < 30 ||
                window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.systemBars()) != false
            if (bars) immersive()
            if (!startedHidden) {
                // The display is a text editor so typing works, which makes Android want to pop the
                // keyboard up when the viewer opens. Keep it closed until the keyboard icon is tapped.
                startedHidden = true
                hideKeyboard()
                ui.postDelayed({ if (!kbToggledByUser) hideKeyboard() }, 250)
            }
        }
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(sv.windowToken, 0)
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.hide(WindowInsets.Type.ime())
    }

    /**
     * Excludes the full height of both side edges of the window from the system gestures. While the
     * system bars are hidden (sticky immersive) Android lifts its usual 200dp-per-edge cap, so the
     * system back swipe never starts here and has nothing to reveal the bars with. The bottom home
     * zone cannot be excluded; swiping up from it is the one way to bring the bars back.
     */
    private fun updateGestureExclusion() {
        if (Build.VERSION.SDK_INT < 29) return
        val v = window.decorView
        val w = v.width
        val h = v.height
        if (w <= 0 || h <= 0) return
        val edge = Ui.dp(this, 48)
        v.systemGestureExclusionRects = listOf(
            Rect(0, 0, edge, h),
            Rect(w - edge, 0, w, h)
        )
    }

    // ---- lifecycle ----

    override fun onResume() {
        super.onResume()
        if (::sideStats.isInitialized) {
            ui.post(poll)
            ui.removeCallbacks(statLoop)
            ui.post(statLoop)
        }
        // Coming back after a long time away: attach the surface again if it is already valid (the
        // SurfaceView may not be recreated), and reconnect the service if the system dropped it.
        if (::sv.isInitialized) {
            if (Vd.service == null) Vd.connect(this)
            val h = sv.holder
            if (h.surface?.isValid == true) surfaceCreated(h)
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("fs", fullscreen)
    }

    override fun onPause() {
        ui.removeCallbacks(poll)
        ui.removeCallbacks(statLoop)
        super.onPause()
    }

    private fun loadAppName() {
        val id = displayId
        Thread {
            val names = Vd.tasks(id).map { p ->
                try {
                    packageManager.getApplicationLabel(packageManager.getApplicationInfo(p.second, 0)).toString()
                } catch (_: Throwable) { p.second }
            }.distinct()
            val pkg = Vd.tasks(id).firstOrNull()?.second
            if (names.isNotEmpty()) ui.post { titleView.text = names.joinToString(", ") }
            // Keyboard and back-gesture choices can be set per app.
            if (pkg != null) ui.post { applyPerApp(pkg) }
            if (pkg != null && Debug.enabled(this)) {
                // top-app = all cores, foreground = fewer; useful when the app stutters
                Debug.write("viewer: $pkg scheduling:\n" + Vd.exec(
                    "for p in \$(pidof $pkg); do echo pid=\$p cpuset=\$(cat /proc/\$p/cpuset) oom_adj=\$(cat /proc/\$p/oom_score_adj); done"))
            }
        }.start()
    }

    private fun showMuted(m: Boolean) {
        muted = m
        redrawSub()
    }

    private fun subKey() = if (subErr) "e:" + Vd.inputError else "$subStatus\n$subDetail\n$subStat\n$muted\n$touchEnabled\n${fpsOn()}\n${Macro.state(displayId)}"

    /** Rebuilds the pills under the title, only when something they show has changed. */
    private fun redrawSub() {
        if (!subReady) return
        val key = subKey()
        if (key == lastSub) return
        lastSub = key
        showSub(subStatus, subErr, subStat)
    }

    /** Locks or unlocks the floating buttons (macro and exit full screen) so they can't be dragged by accident. */
    private fun toggleLock() {
        uiLocked = !uiLocked
        AppSettings.setUiLocked(this, uiLocked)
        Ui.toast(this, if (uiLocked) "Bubble and stats locked" else "Bubble and stats unlocked")
    }

    private fun showTouch(on: Boolean) {
        touchEnabled = on
        if (!on) cancelHeldTouch() // a finger still held on the screen is let go of right now
        redrawSub()
    }

    /** Turns touch input on or off for this app. It is the same switch as App Settings > Touch input. */
    private fun toggleTouch() {
        val pk = pkgOnDisplay
        if (pk == null) {
            Ui.toast(this, "App not detected on this display yet")
            return
        }
        val want = !touchEnabled
        AppSettings.setTouchInput(this, pk, want)
        showTouch(want)
    }

    /** The "more" menu: mute, touch input and lock as plain text rows whose wording follows the current state. */
    private fun showBarMenu() {
        val items = ArrayList<Ui.MenuItem>()
        items.add(Ui.MenuItem(if (uiLocked) "Unlock bubble and stats" else "Lock bubble and stats") { toggleLock() })
        items.add(Ui.MenuItem(if (showTaps) "Hide taps" else "Show taps") { toggleTaps() })
        items.add(Ui.MenuItem(if (fpsOn()) "Hide FPS" else "Show FPS") { toggleFps() })
        items.add(Ui.MenuItem((if (landscape) "Landscape" else "Portrait") + " ${dw}×${dh}" + (if (rot != 0) ", rotated ${rot * 90}°" else ""), action = null))
        Ui.menu(this, moreIcon, items)
    }

    // ---- the FPS counter in full screen (there is no top bar then): it sticks to the top or bottom edge and slides along it ----

    private lateinit var fpsView: StatsPill
    private var graphPkg: String? = null
    private var fpsDragging = false
    private var fpsLand: Boolean? = null
    private var fpsFx = 0.03f
    private var fpsFy = 0f

    private fun buildFpsCounter() {
        val t = StatsPill(this)
        t.visibility = View.GONE
        var dx = 0f; var dy = 0f
        t.setOnTouchListener { v, e ->
            // Locked: it takes no touch at all, so a tap on it reaches the app underneath.
            if (e.actionMasked == MotionEvent.ACTION_DOWN && uiLocked) return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dx = v.x - e.rawX; dy = v.y - e.rawY; fpsDragging = true }
                MotionEvent.ACTION_MOVE -> if (fpsDragging) {
                    v.x = (e.rawX + dx).coerceIn(0f, (box.width - v.width).coerceAtLeast(0).toFloat())
                    v.y = (e.rawY + dy).coerceIn(0f, (box.height - v.height).coerceAtLeast(0).toFloat())
                }
                MotionEvent.ACTION_UP -> if (fpsDragging) {
                    fpsDragging = false
                    val m = Ui.dp(this, 8)
                    fpsFx = ((v.x - m) / (box.width - v.width - 2 * m).coerceAtLeast(1)).coerceIn(0f, 1f)
                    fpsFy = if (v.y + v.height / 2f < box.height / 2f) 0f else 1f // let go: to the nearer edge
                    AppSettings.setFpsPos(this, fpsFx, fpsFy, box.width > box.height)
                    placeFps()
                }
                MotionEvent.ACTION_CANCEL -> { fpsDragging = false; placeFps() }
            }
            true
        }
        fpsView = t
        box.addView(t, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
        t.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeFps() }
        box.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeFps() }
    }

    /** Shows the counter while this app has "Show FPS" on, with the latest reading. */
    private fun updateFpsCounter() {
        if (!::fpsView.isInitialized) return
        val pk = pkgOnDisplay
        val show = pk != null && fpsOn() && fullscreen // at the top of the viewer when not in full screen
        fpsView.visibility = if (show) View.VISIBLE else View.GONE
        if (!show || pk == null) return
        fpsView.show(statLast)
        placeFps()
    }

    private fun placeFps() {
        if (!::fpsView.isInitialized || box.width <= 0 || fpsDragging || fpsView.width <= 0) return
        val land = box.width > box.height
        if (fpsLand != land) {
            fpsLand = land
            fpsFx = AppSettings.fpsX(this, land)
            fpsFy = AppSettings.fpsY(this, land)
        }
        val m = Ui.dp(this, 8)
        val w = fpsView.width
        val h = fpsView.height
        val top = fpsFy < 0.5f // a spot saved by an older version goes to the nearer edge
        var x = m + fpsFx.coerceIn(0f, 1f) * (box.width - w - 2 * m).coerceAtLeast(0)
        var y = (if (top) m else box.height - h - m).toFloat()
        if (Build.VERSION.SDK_INT >= 28) {
            // Clear of the camera: beside it when it is on the left or right edge, below or above it otherwise.
            for (rc in window.decorView.rootWindowInsets?.displayCutout?.boundingRects.orEmpty()) {
                if (rc.right <= x || rc.left >= x + w || rc.bottom <= y || rc.top >= y + h) continue
                if (rc.left <= 0) x = (rc.right + m).toFloat()
                else if (rc.right >= box.width) x = (rc.left - w - m).toFloat()
                else y = (if (top) rc.bottom + m else rc.top - h - m).toFloat()
            }
        }
        fpsView.x = x
        fpsView.y = y
    }

    private fun fpsOn(): Boolean { val pk = pkgOnDisplay; return pk != null && AppSettings.showFps(this, pk) }

    /** Shows or hides the FPS pill right away. It is the same switch as App Settings > Show FPS, so it stays after the viewer closes. */
    private fun toggleFps() {
        val pk = pkgOnDisplay
        if (pk == null) {
            Ui.toast(this, "App not detected on this display yet")
            return
        }
        val want = !AppSettings.showFps(this, pk)
        AppSettings.setShowFps(this, pk, want)
        subStat = AppSettings.showStats(this) || want
        statLast = statLast?.copy(fps = null)
        forgetGraphs()
        redrawSub()
        updateFpsCounter()
        ui.removeCallbacks(statLoop)
        ui.post(statLoop)
    }

    /** Turns "Show taps" on or off right away. It is the same switch as in Settings. */
    private fun toggleTaps() {
        showTaps = !showTaps
        AppSettings.setShowTaps(this, showTaps)
        if (!showTaps) taps?.clear()
    }

    private fun makeMacroUi() {
        macroUi = MacroUi(this, box, sv, { pkgOnDisplay }, { displayId }, { if (upright) Triple(pw, ph, 0) else Triple(dw, dh, rot) }).also { it.onOpenChanged = { refreshMenu() } }
    }

    /** Opens or closes the macro panel (the macro button in the top bar and in the bubbles). */
    private fun openMacro() {
        val mu = macroUi
        if (mu == null) { Ui.toast(this, "App not detected on this display yet"); return }
        mu.toggle()
    }

    private fun toggleMute() {
        val pk = pkgOnDisplay
        if (pk == null) {
            Ui.toast(this, "App not detected on this display yet")
            return
        }
        val want = !muted
        showMuted(want)
        val app = applicationContext
        Thread { Vd.setMuted(app, pk, want) }.start()
    }

    private fun applyPerApp(pkg: String) {
        pkgOnDisplay = pkg
        updateFpsCounter()
        showMuted(Vd.isMuted(this, pkg))
        showTouch(AppSettings.touchInput(this, pkg))
        if (macroUi == null) makeMacroUi()
        if (!fsDecided) {
            fsDecided = true
            if (AppSettings.fullscreen(this, pkg)) setFullscreen(true)
        }
        backControls = AppSettings.effectiveBackGesture(this, pkg)
        suppressKb = AppSettings.effectiveSuppressKeyboard(this, pkg)
        if (::sv.isInitialized) {
            sv.editorAllowed = !suppressKb || kbVisible
        }
    }

    // ---- full screen: the display fills the window; a floating bubble opens the controls ----

    private fun setFullscreen(on: Boolean) {
        fullscreen = on
        placeBars()
        bubble.visibility = if (on) View.VISIBLE else View.GONE
        updateFpsCounter()
        rootView.requestApplyInsets()
        if (!on) { ui.removeCallbacks(fadeRun); bubble.animate().cancel(); closeMenuNow() }
        if (on) {
            ui.post { placeBubble() }
            wakeBubble()
            val c = getSharedPreferences("hints", MODE_PRIVATE)
            if (!c.getBoolean("fs_hint", false)) {
                c.edit().putBoolean("fs_hint", true).apply()
                Ui.toast(this, "Tap the bubble for the controls.", long = true)
            }
        }
    }

    private fun onBubbleOrPanel(x: Float, y: Float): Boolean {
        if (!fullscreen) return false
        val r = Rect()
        val pad = Ui.dp(this, 12)
        val views: List<View> = if (menuOpen) listOf<View>(bubble) + menuItems else listOf<View>(bubble)
        for (v in views) {
            if (!v.getGlobalVisibleRect(r)) continue
            r.inset(-pad, -pad)
            if (r.contains(x.toInt(), y.toInt())) return true
        }
        return false
    }

    /**
     * The furthest left and right a bubble whose top is at [y] can go. It stays clear of the camera cutout, but only of
     * the cutout itself: a camera on the left edge no longer keeps the bubble out of the whole strip beside it, only
     * out of the height it really covers. A cutout that doesn't touch the left or right edge (the usual one at the
     * top middle) doesn't limit it at all.
     */
    private fun bubbleXRange(y: Float, size: Int): Pair<Float, Float> {
        val m = Ui.dp(this, 12)
        var l = 0
        var r = 0
        if (Build.VERSION.SDK_INT >= 28) {
            val w = box.width
            for (rc in window.decorView.rootWindowInsets?.displayCutout?.boundingRects.orEmpty()) {
                if (rc.bottom <= y - m || rc.top >= y + size + m) continue
                if (rc.left <= 0) l = maxOf(l, rc.right) else if (rc.right >= w) r = maxOf(r, w - rc.left)
            }
        }
        val minX = (m + l).toFloat()
        return minX to maxOf(minX, (box.width - size - m - r).toFloat())
    }

    /**
     * Brings the bubble back to its normal opacity and, unless a finger is on it, starts the countdown: to fade it when
     * the bubbles are closed, to close them when they are open (an opened bubble never fades).
     */
    private fun wakeBubble(held: Boolean = false) {
        if (!::bubble.isInitialized) return
        ui.removeCallbacks(fadeRun)
        ui.removeCallbacks(collapseRun)
        bubble.animate().cancel()
        bubble.alpha = AppSettings.exitOpacity(this) / 100f
        if (!fullscreen || held) return
        if (menuOpen) {
            val cs = AppSettings.bubbleCollapseSecs(this)
            if (cs > 0) ui.postDelayed(collapseRun, cs * 1000L)
        } else {
            val secs = AppSettings.exitFadeSecs(this)
            if (secs > 0) ui.postDelayed(fadeRun, secs * 1000L)
        }
    }

    /** Opens or closes the bubbles around the main one. The main bubble turns into an X while they are open. */
    private fun setMenu(open: Boolean) {
        if (open == menuOpen || !::bubble.isInitialized || menuItems.isEmpty()) return
        if (open && !fullscreen) return
        menuOpen = open
        bubble.setKind(if (open) IconView.CLOSE else IconView.BUBBLE)
        bubble.contentDescription = if (open) "Close the bubbles" else "Full screen controls"
        val a = AppSettings.exitOpacity(this) / 100f
        if (open) {
            refreshMenu()
            layoutMenu()
            for (v in menuItems) {
                v.animate().cancel()
                v.visibility = View.VISIBLE
                v.alpha = 0f; v.scaleX = 0.5f; v.scaleY = 0.5f
                v.animate().alpha(a).scaleX(1f).scaleY(1f).setDuration(150).start()
            }
        } else {
            for (v in menuItems) {
                v.animate().cancel()
                v.animate().alpha(0f).scaleX(0.5f).scaleY(0.5f).setDuration(120).withEndAction { if (!menuOpen) v.visibility = View.GONE }.start()
            }
        }
        wakeBubble()
    }

    /** Closes the opened bubbles at once, without the animation (when leaving full screen). */
    private fun closeMenuNow() {
        menuOpen = false
        ui.removeCallbacks(collapseRun)
        if (::bubble.isInitialized) { bubble.setKind(IconView.BUBBLE); bubble.contentDescription = "Full screen controls" }
        for (v in menuItems) { v.animate().cancel(); v.visibility = View.GONE }
    }

    /** Makes each opened bubble show the current state: slashed when off, the closed padlock when locked, and so on. */
    private fun refreshMenu() {
        if (menuItems.size < 8) return // not all built yet
        // On: the app's green, as in the green pills (the bubble itself and the icon). Off: white on the dark bubble.
        val size = bubble.layoutParams.width
        fun style(v: BubbleView, active: Boolean) {
            v.tint = if (active) Ui.ON_ACCENT_CONT else Color.WHITE
            v.background = BubbleView.look(this, size, active)
        }
        val fps = fpsOn()
        style(mFps, fps)
        mFps.contentDescription = if (fps) "Hide stats" else "Show stats"
        mMute.setKind(if (muted) IconView.MUTED else IconView.VOLUME)
        style(mMute, !muted) // sound on is the active state
        mMute.contentDescription = if (muted) "Unmute audio" else "Mute audio"
        style(mTouch, touchEnabled)
        mTouch.contentDescription = if (touchEnabled) "Turn off touch input" else "Turn on touch input"
        style(mKb, kbVisible)
        mKb.contentDescription = if (kbVisible) "Hide keyboard" else "Show keyboard"
        style(mTaps, showTaps)
        mTaps.contentDescription = if (showTaps) "Hide taps" else "Show taps"
        mLock.setKind(if (uiLocked) IconView.LOCK else IconView.UNLOCK)
        style(mLock, uiLocked)
        mLock.contentDescription = if (uiLocked) "Unlock bubble and stats" else "Lock bubble and stats"
        val macroOpen = macroUi?.isOpen() == true
        style(mMacro, macroOpen)
        mMacro.contentDescription = if (macroOpen) "Close the macro panel" else "Macro"
    }

    /**
     * Puts the opened bubbles in a row that runs sideways from the main bubble towards the middle of the screen. When
     * the row is too long for the screen, it wraps into more rows towards the middle of the screen, each with the same
     * number of bubbles (give or take one), so the rows stay lined up with the main bubble's column.
     */
    private fun layoutMenu() {
        if (!::bubble.isInitialized || box.width <= 0 || menuItems.isEmpty()) return
        val size = bubble.layoutParams.width
        val m = Ui.dp(this, 12)
        val (minX, maxX) = bubbleXRange(bubble.y, size)
        val dirX = if (bubble.x + size / 2f > box.width / 2f) -1 else 1
        val roomX = if (dirX < 0) bubble.x - minX else maxX - bubble.x
        val down = bubble.y + size / 2f < box.height / 2f
        val cells = menuItems.size + 1 // the main bubble counts as one
        // One row if it fits, squeezing the gaps down to 4 dp if needed; otherwise equal rows.
        var gap = Ui.dp(this, 8)
        while (gap > Ui.dp(this, 4) && (cells - 1) * (size + gap) > roomX) gap--
        val step = size + gap
        val cap = (roomX / step).toInt() + 1
        val rows = (cells + cap - 1) / cap
        val base = cells / rows
        val extra = cells % rows
        var next = 0
        for (r in 0 until rows) {
            val count = base + if (r < extra) 1 else 0
            for (j in (if (r == 0) 1 else 0) until count) {
                if (next >= menuItems.size) break
                val v = menuItems[next++]
                v.x = (bubble.x + j * step * dirX).coerceIn(minX, maxX)
                v.y = (bubble.y + r * step * (if (down) 1 else -1)).coerceIn(m.toFloat(), maxOf(m, box.height - size - m).toFloat())
            }
        }
    }

    private fun placeBubble() {
        if (!::bubble.isInitialized || box.width <= 0 || bubbleDragging) return
        // Portrait and landscape each remember their own spot.
        val land = box.width > box.height
        if (bubbleLand != land) {
            bubbleLand = land
            bubbleRight = AppSettings.bubbleRight(this, land)
            bubbleFy = AppSettings.bubbleY(this, land)
            bubbleFx = AppSettings.bubbleX(this, land)
        }
        val size = bubble.layoutParams.width
        val m = Ui.dp(this, 12)
        val y = m + bubbleFy.coerceIn(0f, 1f) * (box.height - size - 2 * m).coerceAtLeast(0)
        val (minX, maxX) = bubbleXRange(y, size)
        bubble.x = if (!AppSettings.bubbleSnap(this) && bubbleFx >= 0f) minX + bubbleFx.coerceIn(0f, 1f) * (maxX - minX)
            else if (bubbleRight) maxX else minX
        bubble.y = y
        if (menuOpen) layoutMenu()
    }

    private fun buildOverlay() {
        buildFpsCounter()
        val sizeDp = AppSettings.floatDp(this)
        val size = Ui.dp(this, sizeDp)
        fun look() = BubbleView.look(this, size, false)
        bubble = BubbleView(this, IconView.BUBBLE, sizeDp)
        bubble.tint = Color.WHITE
        bubble.alpha = AppSettings.exitOpacity(this) / 100f
        bubble.background = look()
        bubble.contentDescription = "Full screen controls"
        bubble.visibility = View.GONE
        var dx = 0f; var dy = 0f; var sx = 0f; var sy = 0f; var moved = false
        val slop = Ui.dp(this, 8)
        bubble.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dx = v.x - e.rawX; dy = v.y - e.rawY; sx = e.rawX; sy = e.rawY; moved = false; wakeBubble(held = true) }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && Math.abs(e.rawX - sx) + Math.abs(e.rawY - sy) > slop) {
                        moved = true
                        if (!uiLocked) { bubbleDragging = true; if (menuOpen) setMenu(false) }
                    }
                    if (moved && !uiLocked) {
                        val m = Ui.dp(this, 12)
                        val ny = (e.rawY + dy).coerceIn(m.toFloat(), maxOf(m, box.height - v.height - m).toFloat())
                        val (minX, maxX) = bubbleXRange(ny, v.height)
                        v.x = (e.rawX + dx).coerceIn(minX, maxX)
                        v.y = ny
                    }
                }
                MotionEvent.ACTION_CANCEL -> { bubbleDragging = false; placeBubble(); wakeBubble() }
                MotionEvent.ACTION_UP -> {
                    bubbleDragging = false
                    if (!moved) setMenu(!menuOpen) else {
                        if (!uiLocked) {
                            val m = Ui.dp(this, 12)
                            val land = box.width > box.height
                            bubbleFy = ((v.y - m) / (box.height - v.height - 2 * m).coerceAtLeast(1)).coerceIn(0f, 1f)
                            if (AppSettings.bubbleSnap(this)) {
                                bubbleRight = v.x + v.width / 2f > box.width / 2f
                                bubbleFx = -1f
                                AppSettings.setBubble(this, bubbleRight, bubbleFy, land)
                            } else {
                                val (minX, maxX) = bubbleXRange(v.y, v.height)
                                val availX = maxOf(1f, maxX - minX)
                                bubbleFx = ((v.x - minX) / availX).coerceIn(0f, 1f)
                                bubbleRight = bubbleFx > 0.5f
                                AppSettings.setBubbleFree(this, bubbleFx, bubbleFy, land)
                            }
                            placeBubble()
                        }
                        wakeBubble()
                    }
                }
            }
            true
        }
        box.addView(bubble, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.START))

        // The bubbles it opens, nearest first.
        fun item(kind: Int, desc: String, onClick: () -> Unit): BubbleView {
            val v = BubbleView(this, kind, sizeDp)
            v.tint = Color.WHITE
            v.background = look()
            v.contentDescription = desc
            v.visibility = View.GONE
            v.setOnClickListener { wakeBubble(); onClick(); refreshMenu() }
            box.addView(v, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.START))
            menuItems.add(v)
            return v
        }
        item(IconView.EXIT_FULLSCREEN, "Exit full screen") { setFullscreen(false) }
        mFps = item(IconView.FPS, "Show stats") { val was = fpsOn(); toggleFps(); if (fpsOn() != was) Ui.toast(this, if (fpsOn()) "Stats shown" else "Stats hidden") }
        mMute = item(IconView.VOLUME, "Mute audio") { val was = muted; toggleMute(); if (muted != was) Ui.toast(this, if (muted) "Audio muted" else "Audio unmuted") }
        mTouch = item(IconView.TOUCH, "Touch input") { val was = touchEnabled; toggleTouch(); if (touchEnabled != was) Ui.toast(this, if (touchEnabled) "Touch input on" else "Touch input off") }
        mKb = item(IconView.KEYBOARD, "Show keyboard") { toggleKeyboard() }
        mMacro = item(IconView.MACRO, "Macro") { val was = macroUi?.isOpen() == true; openMacro(); val now = macroUi?.isOpen() == true; if (now != was) Ui.toast(this, if (now) "Macro shown" else "Macro hidden") }
        mTaps = item(IconView.TAPS, "Show taps") { toggleTaps(); Ui.toast(this, if (showTaps) "Taps shown" else "Taps hidden") }
        mLock = item(IconView.LOCK, "Lock bubble and stats") { toggleLock() }
        box.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (fullscreen) placeBubble() }
    }

    /**
     * What the app on the display shows decides the phone's orientation and the picture's shape. A rotated display
     * (an app that insists on landscape on a portrait or square display, say) draws its content turned inside the
     * display's buffer, so landscape and portrait swap. A square display has no shape of its own: Android treats it
     * as portrait, so a rotated one is landscape.
     */
    private fun shape() {
        val odd = rot % 2 == 1
        landscape = when {
            dw != dh -> (dw > dh) != odd
            odd -> true
            else -> displayLandscape
        }
        val lockRot = AppSettings.lockRotation(this)
        val want = if (landscape) (if (lockRot) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        else (if (lockRot) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT)
        if (want != requestedOrientation) requestedOrientation = want
        upright = rot != 0 && turnWorks && Build.VERSION.SDK_INT >= 33
        pw = if (upright && odd) dh else dw
        ph = if (upright && odd) dw else dh
    }

    /** The display's rotation changed. */
    private fun turn(newRot: Int) {
        rot = newRot
        shape()
        if (!::sv.isInitialized) return
        sv.holder.setFixedSize(pw, ph)
        fit()
        val h = sv.holder
        if (h.surface?.isValid == true) attach(h)
    }

    /** Gives the display a surface to draw on: the view's own, or one turned upright while the display is rotated. */
    private fun attach(holder: SurfaceHolder) {
        var target: Surface = holder.surface
        if (upright) {
            try { target = turnedSurface() } catch (t: Throwable) {
                Vd.log("turning the picture failed, showing it as it is: $t")
                turnWorks = false
                shape()
                sv.holder.setFixedSize(pw, ph)
                fit()
            }
        } else releasePicture()
        try {
            val r = Vd.service?.setSurface(displayId, target)
            if (r != null && r != "OK") {
                Vd.log("setSurface: $r")
                Ui.toast(this, "Viewer failed, see log on main screen", long = true)
            }
        } catch (t: Throwable) { Vd.log("setSurface: $t") }
    }

    /**
     * A layer of our own under the view, turned by the display's rotation so the content stands upright and fills
     * the view. The turn is done by the compositor, so nothing is copied.
     */
    @android.annotation.TargetApi(33)
    private fun turnedSurface(): Surface {
        releasePicture()
        val parent = sv.surfaceControl
        if (!parent.isValid) throw IllegalStateException("the view's surface isn't ready")
        val sc = SurfaceControl.Builder().setName("PocketScreen picture").setParent(parent).setBufferSize(dw, dh).build()
        val t = SurfaceControl.Transaction()
        t.setLayer(sc, 1)
        t.setVisibility(sc, true)
        t.apply()
        t.close()
        // The turn itself is done by the background service (a buffer transform set here would be reset with every
        // new frame, and the matrix call isn't open to apps): a quarter turn counter-clockwise for rotation 1,
        // clockwise for 3, half a turn for 2, moved back into the view's area.
        val r = try { Vd.service?.turnLayer(sc, dw, dh, rot) } catch (e: Throwable) { "ERR: $e" }
        if (r != "OK") { sc.release(); throw IllegalStateException(r ?: "no service") }
        picSc = sc
        return Surface(sc).also { picSurface = it }
    }

    @android.annotation.TargetApi(33)
    private fun releasePicture() {
        picSurface?.release()
        picSurface = null
        val sc = picSc ?: return
        picSc = null
        try {
            val t = SurfaceControl.Transaction()
            t.reparent(sc, null)
            t.apply()
            t.close()
        } catch (_: Throwable) {}
        sc.release()
    }

    private fun fit() {
        val cw = box.width - insL - insR
        val ch = box.height
        if (cw <= 0 || ch <= 0) return
        val sc = minOf(cw.toFloat() / pw, ch.toFloat() / ph)
        val nw = (pw * sc).toInt()
        val nh = (ph * sc).toInt()
        // Centered on the screen, unless that would put it under the camera cutout: then it moves just clear of it.
        val x = ((box.width - nw) / 2).coerceIn(insL, maxOf(insL, box.width - insR - nw))
        val lp = sv.layoutParams as FrameLayout.LayoutParams
        if (lp.width != nw || lp.height != nh || lp.leftMargin != x) {
            lp.width = nw
            lp.height = nh
            lp.leftMargin = x
            sv.layoutParams = lp
        }
    }

    /**
     * The left and right edges. The whole window is no longer padded by the camera cutout (a cutout on one side used to
     * push the bar and the picture away from that edge). The picture keeps clear of it and is centered on the screen
     * when there is room. The bar only keeps clear where the cutout really is in the way: a camera in the middle of the
     * left edge, in landscape, doesn't touch a bar along the top.
     */
    private fun sidesFor(ins: WindowInsets) {
        if (fullscreen) { applySides(0, 0); return }
        val l: Int
        val r: Int
        if (Build.VERSION.SDK_INT >= 30) {
            val all = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            l = all.left; r = all.right
        } else {
            l = ins.systemWindowInsetLeft; r = ins.systemWindowInsetRight
        }
        applySides(l, r)
    }

    /** With side columns they take the camera cutout's space themselves; otherwise the bars and the picture keep clear of it. */
    private fun applySides(l: Int, r: Int) {
        placeBars() // the phone may have been turned
        val side = barsSide == true
        insL = if (side) 0 else l
        insR = if (side) 0 else r
        if (::sideStats.isInitialized) {
            fun width(v: View, w: Int) { val lp = v.layoutParams ?: return; if (lp.width != w) { lp.width = w; v.layoutParams = lp } }
            if (side) {
                width(leftRail, Ui.dp(this, 64) + l)
                width(rightRail, Ui.dp(this, 64) + r)
                leftRail.setPadding(l, 0, 0, 0)
                rightRail.setPadding(0, 0, r, 0)
            }
            topBar.setPadding(Ui.dp(this, 8) + l, 0, Ui.dp(this, 8) + r, 0)
            bottomBar.setPadding(l, 0, r, 0)
        }
        if (::box.isInitialized && ::sv.isInitialized) fit()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        // Without this the phone's screen can drop to a lower rate while it shows the viewer, which
        // would hide the display's higher refresh rate.
        requestPanelRate(holder)
        attach(holder)
    }

    /**
     * The hidden display is paced by the phone's own screen, and the screen is also what samples your touches
     * and shows each frame. While the viewer is open, ask for the screen's fastest mode: touches are sampled
     * more often and a new frame reaches the glass sooner, which is what makes the viewer feel responsive.
     * The display itself keeps its own rate (a fixed rate from Settings, or the screen's rate on Auto); a faster
     * screen just shows each of its frames sooner. This is also done on Auto, where the screen otherwise picks
     * its own rate and often settles on a slow one for a surface that doesn't change often.
     */
    private fun requestPanelRate(holder: SurfaceHolder) {
        val hz = Vd.display(displayId)?.fps ?: 0 // 0 = Auto
        var fastest = 0f
        var evenFound = false
        try {
            @Suppress("DEPRECATION")
            val disp = if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay
            if (disp != null) {
                val cur = disp.mode
                val same = disp.supportedModes.filter {
                    it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight
                }
                // A fixed display rate gets the fastest screen mode that is a whole multiple of it (120 Hz on a
                // 120 Hz screen, 60 Hz on a 120 Hz screen). Asking for a mode the display rate doesn't divide
                // (144 Hz for a 120 Hz display) makes the screen and the display drift against each other.
                // On Auto: the screen's fastest.
                val even = if (hz > 0) same.filter {
                    val q = it.refreshRate / hz
                    q >= 0.98f && Math.abs(q - Math.round(q)) < 0.02f
                }.maxByOrNull { it.refreshRate } else null
                evenFound = even != null
                val best = even ?: same.maxByOrNull { it.refreshRate }
                if (best != null) {
                    fastest = best.refreshRate
                    val lp = window.attributes
                    lp.preferredDisplayModeId = best.modeId
                    lp.preferredRefreshRate = best.refreshRate
                    window.attributes = lp
                    Debug.write("viewer: display runs at ${if (hz > 0) "$hz" else "auto"} Hz, asked the screen for ${best.refreshRate} Hz (mode ${best.modeId}); modes: " +
                        same.joinToString { "${it.refreshRate}" })
                }
                for (ms in longArrayOf(1500, 10000, 30000))
                    ui.postDelayed({ Debug.write("viewer: screen runs at ${disp.refreshRate} Hz (${ms / 1000} s after asking)") }, ms)
            }
        } catch (t: Throwable) { Debug.write("viewer: screen mode request failed: $t") }
        // A frame-rate vote on the viewer's surface agrees with it: the display's rate, or the screen's fastest on Auto.
        val vote = if (hz > 0 && !evenFound) hz.toFloat() else fastest
        if (vote <= 0f) return
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                holder.surface.setFrameRate(vote, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                    android.view.Surface.CHANGE_FRAME_RATE_ALWAYS)
            } else if (Build.VERSION.SDK_INT >= 30) {
                holder.surface.setFrameRate(vote, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
            }
        } catch (t: Throwable) { Debug.write("viewer: setFrameRate failed: $t") }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        taps?.drop()
        try { Vd.service?.clearSurface(displayId) } catch (_: Throwable) {}
        releasePicture()
    }
}

