package com.hiderlab.vd

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * An empty black screen that is started on a hidden display while the phone's screen is off. Being
 * opaque and on top, it makes Android stop the app underneath (onPause/onStop), the same as when you
 * switch to another app. Finishing it brings the app straight back. It lives in this app's process,
 * so if VScreen itself dies the park goes with it and the app comes back.
 */
class ParkActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val requestedDisplayId = intent.getIntExtra(EXTRA_DISPLAY_ID, -1)
        val token = intent.getStringExtra(EXTRA_TOKEN)
        val actualDisplayId = currentDisplayId()
        if (!consumeLaunchToken(this, requestedDisplayId, actualDisplayId, token)) {
            finish()
            return
        }
        val v = View(this)
        v.setBackgroundColor(Color.BLACK)
        setContentView(v)
        instances.add(this)
        registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON))
    }

    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { finish() }
    }

    @Suppress("DEPRECATION")
    private fun currentDisplayId(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.displayId ?: -1
        } else {
            windowManager.defaultDisplay?.displayId ?: -1
        }

    override fun onDestroy() {
        instances.remove(this)
        try { unregisterReceiver(screenOn) } catch (_: Throwable) {}
        super.onDestroy()
    }

    companion object {
        private const val AUTH_PREFS = "park_activity_auth"
        private const val TOKEN_MAX_AGE_MS = 60_000L
        internal const val EXTRA_DISPLAY_ID = "dev.afkscreen.extra.PARK_DISPLAY_ID"
        internal const val EXTRA_TOKEN = "dev.afkscreen.extra.PARK_TOKEN"
        private val secureRandom = SecureRandom()
        private val instances = java.util.concurrent.CopyOnWriteArrayList<ParkActivity>()

        fun issueLaunchToken(
            context: Context,
            displayId: Int,
            nowMillis: Long = System.currentTimeMillis(),
        ): String {
            require(displayId >= 0)
            val bytes = ByteArray(24).also(secureRandom::nextBytes)
            val token = bytes.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
            val preferences = context.getSharedPreferences(AUTH_PREFS, Context.MODE_PRIVATE)
            synchronized(preferences) {
                check(preferences.edit().putString(tokenKey(displayId), "$nowMillis:$token").commit()) {
                    "Could not save parking activity authorization."
                }
            }
            return token
        }

        fun revokeLaunchToken(context: Context, displayId: Int) {
            context.getSharedPreferences(AUTH_PREFS, Context.MODE_PRIVATE)
                .edit().remove(tokenKey(displayId)).apply()
        }

        internal fun consumeLaunchToken(
            context: Context,
            requestedDisplayId: Int,
            actualDisplayId: Int,
            token: String?,
            nowMillis: Long = System.currentTimeMillis(),
        ): Boolean {
            if (requestedDisplayId < 0 || actualDisplayId != requestedDisplayId || token == null) return false
            val preferences = context.getSharedPreferences(AUTH_PREFS, Context.MODE_PRIVATE)
            val key = tokenKey(requestedDisplayId)
            return synchronized(preferences) {
                val stored = preferences.getString(key, null)
                val issuedAt = stored?.substringBefore(':')?.toLongOrNull()
                val expectedToken = stored?.substringAfter(':')?.takeIf { issuedAt != null }
                val age = issuedAt?.let { nowMillis - it }
                if (expectedToken == null || age == null || age !in 0..TOKEN_MAX_AGE_MS ||
                    !MessageDigest.isEqual(
                        expectedToken.toByteArray(Charsets.UTF_8),
                        token.toByteArray(Charsets.UTF_8),
                    )
                ) {
                    false
                } else {
                    preferences.edit().remove(key).commit()
                }
            }
        }

        private fun tokenKey(displayId: Int) = "display_$displayId"

        fun finishAll() { instances.forEach { try { it.finish() } catch (_: Throwable) {} } }
        fun isParked(): Boolean = instances.isNotEmpty()
    }
}
