package dev.afkscreen

import android.content.Context

object UnifiedPocketSettings {
    private const val SETTINGS_FILE = "afkscreen_settings"

    private fun settings(context: Context) =
        context.applicationContext.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)

    fun hideFromRecents(context: Context): Boolean =
        settings(context).getBoolean("pocket_hide_from_recents", true)

    fun backGestureSentToApp(context: Context): Boolean =
        settings(context).getBoolean("pocket_back_gesture", true)

    fun suppressKeyboard(context: Context): Boolean =
        settings(context).getBoolean("pocket_suppress_keyboard", false)

    fun showMemoryAndCpu(context: Context): Boolean =
        settings(context).getBoolean("pocket_show_stats", true)

    fun freezeWhenScreenOff(context: Context): Boolean =
        settings(context).getBoolean("pocket_freeze_when_off", false)

    fun refreshRate(context: Context): Int =
        settings(context).getInt("pocket_refresh_hz", 0).coerceIn(0, 144)
}
