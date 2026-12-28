package com.hiderlab.vd

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.MotionEvent
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

object Macro {
    const val STOPPED = 0
    const val PLAYING = 1
    const val PAUSED = 2

    const val TAP = 0
    const val HOLD = 1
    const val LONG = 2
    const val SWIPE = 3

    const val NO_WAIT = -1L
    const val FOREVER = -1L
    const val MAX_MS = 604_800_000L   // 7 days
    private const val TAP_MS = 45L
    private const val MIN_GAP = 20L
    const val SWIPE_MS = 300L
    const val SWING_SPEED = 1000        // pixels per second
    const val SWING_MAX_SPEED = 20_000
    private const val SWIPE_STEP = 10L
    private const val SWIPE_MAX_MS = 60_000L

    class Pt(var fx: Float, var fy: Float, var kind: Int = TAP, var dur: Long = 0L, var wait: Long = NO_WAIT,
             var ex: Float = fx, var ey: Float = fy, var speed: Int = SWING_SPEED) {
        val swing: Boolean get() = kind == SWIPE && dur == FOREVER
        fun letter(): String = when (kind) { HOLD -> "H"; LONG -> "L"; SWIPE -> if (swing) "W" else "S"; else -> "T" }
        fun copy(): Pt = Pt(fx, fy, kind, dur, wait, ex, ey, speed)
    }

    class Cfg {
        var pts: List<Pt> = emptyList()
        var interval = 500L
        var loops = 0          // 0 = forever, 1 = once, N = N times
        var minutes = 0        // 0 = no time limit
        var countdown = 3      // seconds before a fresh start
        fun copy(): Cfg = Cfg().also {
            it.pts = pts.map { p -> p.copy() }
            it.interval = interval
            it.loops = loops
            it.minutes = minutes
            it.countdown = countdown
        }
    }

    class Mac(var name: String, val cfg: Cfg) {
        fun copy(): Mac = Mac(name, cfg.copy())
    }

    class MacSet(val list: MutableList<Mac>, var active: Int)

    @Volatile var onState: (() -> Unit)? = null
    @Volatile var onPress: ((Int, Boolean) -> Unit)? = null

    private val thread = HandlerThread("macro").also {
        it.start()
        try { android.os.Process.setThreadPriority(it.threadId, android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY) } catch (_: Throwable) {}
    }
    private val handler = Handler(thread.looper)
    private val runners = ConcurrentHashMap<Int, Runner>()

    private fun changed() { try { onState?.invoke() } catch (_: Throwable) {} }

    private class Runner(
        val id: Int, val pts: List<Pt>, val interval: Long, val loops: Int, minutes: Int,
        @Volatile var dw: Int, @Volatile var dh: Int, @Volatile var rot: Int,
    ) {
        @Volatile var state = PLAYING
        @Volatile var gen = 0
        private var idx = 0
        private var cycles = 0
        private val active = ArrayList<Int>()
        @Volatile var pressedNow: Set<Int> = emptySet()
        private val pos = HashMap<Int, FloatArray>()
        private val held = HashMap<Int, Long>()
        private var downTime = 0L
        private var next: (() -> Unit)? = null
        private var dueAt = 0L
        private var longIdx = -1
        private var pendingNext: (() -> Unit)? = null
        private var pendingIn = 0L
        private val resumeHolds = ArrayList<Pair<Int, Long>>()
        private var limitLeft = if (minutes > 0) minutes * 60_000L else -1L
        private var limitStart = 0L

        fun later(ms: Long, block: () -> Unit) {
            val g = gen
            handler.postDelayed({ if (gen == g && state == PLAYING) block() }, ms)
        }

        private fun go(ms: Long, a: () -> Unit) {
            next = a
            dueAt = SystemClock.uptimeMillis() + ms
            later(ms) { next = null; a() }
        }

        private fun armLimit() {
            if (limitLeft < 0) return
            limitStart = SystemClock.uptimeMillis()
            later(limitLeft) { end() }
        }

        private fun gapOf(p: Pt): Long = (if (p.wait >= 0) p.wait else interval).coerceAtLeast(MIN_GAP)

        fun begin() {
            armLimit()
            startCycle()
        }

        private fun startCycle() {
            if (Vd.service == null || pts.isEmpty()) { end(); return }
            idx = 0
            step()
        }

        private fun step() {
            if (state != PLAYING) return
            if (idx >= pts.size) { finish(); return }
            val i = idx
            val p = pts[i]
            val pid = i % 30
            val xy = map(dw, dh, rot, p)
            val wasDown = active.contains(pid)
            press(pid, xy[0], xy[1])
            val last = i == pts.size - 1
            val d = p.dur.coerceAtLeast(50L)
            var ends = 0L
            when (p.kind) {
                LONG -> {
                    longIdx = i
                    later(d) { release(pid); if (longIdx == i) longIdx = -1 }
                    ends = d
                }
                HOLD -> {
                    if (p.dur > 0) {
                        held[pid] = SystemClock.uptimeMillis() + d
                        later(d) { release(pid) }
                        if (last) ends = d
                    } else if (p.dur == FOREVER) {
                        held[pid] = FOREVER
                    } else {
                        held[pid] = 0L
                    }
                }
                SWIPE -> if (p.swing) {
                    held[pid] = FOREVER
                    if (!wasDown) swingAlong(pid, p, SystemClock.uptimeMillis(), swingLeg(p))
                } else {
                    val total = d.coerceAtMost(SWIPE_MAX_MS)
                    longIdx = i
                    swipeAlong(pid, p, SystemClock.uptimeMillis(), total)
                    later(total) {
                        if (active.contains(pid)) {
                            pos[pid] = mapXY(dw, dh, rot, p.ex, p.ey)
                            send(MotionEvent.ACTION_MOVE, 0)
                        }
                        release(pid)
                        if (longIdx == i) longIdx = -1
                    }
                    ends = total
                }
                else -> {
                    later(TAP_MS) { release(pid) }
                    ends = TAP_MS
                }
            }
            idx++
            if (last) {
                if ((p.kind == HOLD && p.dur <= 0) || (p.kind == SWIPE && p.swing)) return
                go(ends) { finish() }
            } else {
                go(ends + gapOf(p)) { step() }
            }
        }

        private fun swipeAlong(pid: Int, p: Pt, t0: Long, total: Long) {
            later(SWIPE_STEP) {
                if (!active.contains(pid)) return@later
                val f = ((SystemClock.uptimeMillis() - t0).toFloat() / total).coerceIn(0f, 1f)
                pos[pid] = mapXY(dw, dh, rot, p.fx + (p.ex - p.fx) * f, p.fy + (p.ey - p.fy) * f)
                send(MotionEvent.ACTION_MOVE, 0)
                if (f < 1f) swipeAlong(pid, p, t0, total)
            }
        }

        private fun swingLeg(p: Pt): Long {
            val a = mapXY(dw, dh, rot, p.fx, p.fy)
            val b = mapXY(dw, dh, rot, p.ex, p.ey)
            val dist = Math.hypot((b[0] - a[0]).toDouble(), (b[1] - a[1]).toDouble())
            return (dist / p.speed.coerceAtLeast(1) * 1000.0).toLong().coerceAtLeast(50L)
        }

        private fun swingAlong(pid: Int, p: Pt, t0: Long, oneWay: Long) {
            later(SWIPE_STEP) {
                if (!active.contains(pid)) return@later
                val ph = ((SystemClock.uptimeMillis() - t0) % (2 * oneWay)).toFloat() / oneWay
                val f = if (ph <= 1f) ph else 2f - ph
                pos[pid] = mapXY(dw, dh, rot, p.fx + (p.ex - p.fx) * f, p.fy + (p.ey - p.fy) * f)
                send(MotionEvent.ACTION_MOVE, 0)
                swingAlong(pid, p, t0, oneWay)
            }
        }

        private fun finish() {
            for (pid in ArrayList(active)) if (held[pid] != FOREVER) release(pid)
            cycles++
            if (loops != 0 && cycles >= loops) end() else go(gapOf(pts.last())) { startCycle() }
        }

        private fun end() {
            state = STOPPED
            runners.remove(id, this)
            cancelAndReleaseAll()
            changed()
        }

        fun doPause() {
            val now = SystemClock.uptimeMillis()
            if (limitLeft >= 0) limitLeft = (limitLeft - (now - limitStart)).coerceAtLeast(0L)
            resumeHolds.clear()
            for ((pid, rel) in held) {
                if (rel <= 0L) resumeHolds.add(pid to rel)
                else if (rel - now > 30) resumeHolds.add(pid to (rel - now))
            }
            if (longIdx >= 0) {
                idx = longIdx
                longIdx = -1
                pendingNext = { step() }
                pendingIn = 0L
            } else {
                pendingNext = next
                pendingIn = (dueAt - now).coerceAtLeast(0L)
            }
            next = null
            cancelAndReleaseAll()
        }

        fun doResume() {
            val now = SystemClock.uptimeMillis()
            armLimit()
            for ((pid, rem) in resumeHolds) {
                val p = pts.getOrNull(pid) ?: continue
                val xy = map(dw, dh, rot, p)
                press(pid, xy[0], xy[1])
                if (rem > 0) {
                    held[pid] = now + rem
                    later(rem) { release(pid) }
                } else {
                    held[pid] = rem
                }
                if (p.swing) swingAlong(pid, p, now, swingLeg(p))
            }
            resumeHolds.clear()
            val a = pendingNext
            pendingNext = null
            if (a != null) go(pendingIn, a)
        }

        private var failed = false

        private fun fail(why: String) {
            if (failed) return
            failed = true
            Debug.write("macro: stopped, $why")
            handler.post { if (state != STOPPED) end() }
        }

        private fun send(action: Int, actionIndex: Int) {
            val svc = Vd.service
            if (svc == null) { fail("not connected to the hidden display service"); return }
            val n = active.size
            if (n == 0) return
            val ids = IntArray(n) { active[it] }
            val xs = FloatArray(n) { pos[active[it]]!![0] }
            val ys = FloatArray(n) { pos[active[it]]!![1] }
            try { svc.touchPointersAt(id, action, actionIndex, downTime, SystemClock.uptimeMillis(), ids, xs, ys) }
            catch (t: android.os.RemoteException) { fail("the display service stopped answering: $t") }
            catch (_: Throwable) {}
        }

        private fun press(pid: Int, x: Float, y: Float) {
            if (active.contains(pid)) return
            if (active.isEmpty()) downTime = SystemClock.uptimeMillis()
            active.add(pid)
            pos[pid] = floatArrayOf(x, y)
            pressedNow = HashSet(active)
            if (active.size == 1) send(MotionEvent.ACTION_DOWN, 0) else send(MotionEvent.ACTION_POINTER_DOWN, active.size - 1)
            val cb = onPress
            cb?.invoke(pid, true)
        }

        private fun release(pid: Int) {
            val i = active.indexOf(pid)
            if (i < 0) return
            if (active.size == 1) send(MotionEvent.ACTION_UP, 0) else send(MotionEvent.ACTION_POINTER_UP, i)
            active.removeAt(i)
            pressedNow = HashSet(active)
            pos.remove(pid)
            held.remove(pid)
            val cb = onPress
            cb?.invoke(pid, false)
        }

        /** Гарантированно сбрасывает все зависшие касания через ACTION_CANCEL, чтобы экран YouTube не блокировался. */
        fun cancelAndReleaseAll() {
            if (active.isNotEmpty()) {
                send(MotionEvent.ACTION_CANCEL, 0)
                val toNotify = ArrayList(active)
                active.clear()
                pressedNow = emptySet()
                pos.clear()
                held.clear()
                val cb = onPress
                for (pid in toNotify) cb?.invoke(pid, false)
            }
        }

        fun releaseAll() {
            cancelAndReleaseAll()
        }
    }

    private fun map(dw: Int, dh: Int, rot: Int, p: Pt): FloatArray = mapXY(dw, dh, rot, p.fx, p.fy)

    private fun mapXY(dw: Int, dh: Int, rot: Int, fx: Float, fy: Float): FloatArray {
        val bx = (fx * dw).coerceIn(0f, (dw - 1).toFloat())
        val by = (fy * dh).coerceIn(0f, (dh - 1).toFloat())
        return when (rot) {
            1 -> floatArrayOf(by, (dw - 1).toFloat() - bx)
            3 -> floatArrayOf((dh - 1).toFloat() - by, bx)
            2 -> floatArrayOf((dw - 1).toFloat() - bx, (dh - 1).toFloat() - by)
            else -> floatArrayOf(bx, by)
        }
    }

    // ---- control ----

    fun state(id: Int): Int = runners[id]?.state ?: STOPPED
    fun snapshot(id: Int): List<Pt>? = runners[id]?.pts
    fun pressed(id: Int): Set<Int> = runners[id]?.pressedNow ?: emptySet()

    fun start(id: Int, c: Cfg, dw: Int, dh: Int, rot: Int) {
        stop(id)
        val r = Runner(id, c.pts.map { it.copy() }, c.interval, c.loops, c.minutes, dw, dh, rot)
        runners[id] = r
        handler.post { r.begin() }
        changed()
    }

    fun geometry(id: Int, dw: Int, dh: Int, rot: Int) {
        val r = runners[id] ?: return
        r.dw = dw; r.dh = dh; r.rot = rot
    }

    fun pause(id: Int) {
        val r = runners[id] ?: return
        if (r.state != PLAYING) return
        r.state = PAUSED
        r.gen++
        handler.post { r.doPause() }
        changed()
    }

    fun resume(id: Int) {
        val r = runners[id] ?: return
        if (r.state != PAUSED) return
        r.state = PLAYING
        r.gen++
        handler.post { r.doResume() }
        changed()
    }

    fun stop(id: Int) {
        val r = runners.remove(id) ?: return
        r.state = STOPPED
        r.gen++
        handler.postAtFrontOfQueue { r.cancelAndReleaseAll() }
        changed()
    }

    /** Останавливает все активные макросы (вызывается при сворачивании или аварийно). */
    fun stopAll() {
        val ids = ArrayList(runners.keys)
        for (id in ids) stop(id)
    }

    /** Ставит все играющие макросы на паузу. */
    fun pauseAll() {
        val ids = ArrayList(runners.keys)
        for (id in ids) pause(id)
    }

    fun anyActive(): Boolean = runners.values.any { it.state != STOPPED }
    fun anyPlaying(): Boolean = runners.values.any { it.state == PLAYING }

    // ---- saved per app ----

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("macro", Context.MODE_PRIVATE)

    private fun cfgJson(c: Cfg): JSONObject = JSONObject().apply {
        put("interval", c.interval)
        put("loops", c.loops)
        put("minutes", c.minutes)
        put("countdown", c.countdown)
        put("pts", JSONArray().also { a ->
            for (p in c.pts) a.put(JSONArray().put(p.fx.toDouble()).put(p.fy.toDouble()).put(p.kind).put(p.dur).put(p.wait).put(p.ex.toDouble()).put(p.ey.toDouble()).put(p.speed))
        })
    }

    fun macSig(m: Mac): String = cfgJson(m.cfg).toString()

    private fun parseCfg(o: JSONObject): Cfg {
        val c = Cfg()
        c.interval = o.optLong("interval", 500L)
        c.loops = o.optInt("loops", 0)
        c.minutes = o.optInt("minutes", 0)
        c.countdown = o.optInt("countdown", 3)
        val a = o.optJSONArray("pts") ?: JSONArray()
        c.pts = (0 until a.length()).map { i ->
            val x = a.getJSONArray(i)
            val fx = x.getDouble(0).toFloat()
            val fy = x.getDouble(1).toFloat()
            val hasEnd = x.length() > 6
            Pt(fx, fy, x.getInt(2), x.getLong(3), x.getLong(4), if (hasEnd) x.getDouble(5).toFloat() else fx, if (hasEnd) x.getDouble(6).toFloat() else fy,
               (if (x.length() > 7) x.getInt(7) else SWING_SPEED).let { if (it < 50) SWING_SPEED else it })
        }
        return c
    }

    fun saveSet(ctx: Context, pkg: String, s: MacSet) {
        val o = JSONObject()
        o.put("active", s.active)
        o.put("list", JSONArray().also { a ->
            for (m in s.list) a.put(JSONObject().put("name", m.name).put("cfg", cfgJson(m.cfg)))
        })
        prefs(ctx).edit().putString("set_$pkg", o.toString()).apply()
    }

    fun loadSet(ctx: Context, pkg: String): MacSet {
        val p = prefs(ctx)
        try {
            val raw = p.getString("set_$pkg", null)
            if (raw != null) {
                val o = JSONObject(raw)
                val a = o.getJSONArray("list")
                val list = (0 until a.length()).map { i ->
                    val m = a.getJSONObject(i)
                    Mac(m.optString("name", "Macro ${i + 1}"), parseCfg(m.getJSONObject("cfg")))
                }.toMutableList()
                if (list.isNotEmpty()) {
                    return MacSet(list, o.optInt("active", 0).coerceIn(0, list.size - 1))
                }
            }
        } catch (_: Throwable) {}
        return MacSet(mutableListOf(Mac("Macro 1", Cfg())), 0)
    }
}
