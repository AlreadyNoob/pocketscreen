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

    fun reduceResolutionInSaver(context: Context): Boolean =
        settings(context).getBoolean("reduce_resolution_in_saver", true)

    fun saverResolutionScale(context: Context): Int =
        settings(context).getInt("saver_resolution_scale_percent", 0).coerceIn(0, 75)

    fun saverResizeIncompatiblePackages(context: Context): Set<String> =
        settings(context).getStringSet("saver_resize_incompatible_packages", emptySet()).orEmpty()

    fun enableSaverDoze(context: Context): Boolean =
        settings(context).getBoolean("enable_saver_doze", false)

    fun forceStopAppsInSaver(context: Context): Boolean =
        settings(context).getBoolean("force_stop_apps_in_saver", false)

    fun forceStopBackgroundAppsInSaver(context: Context): Boolean =
        settings(context).getBoolean("force_stop_background_apps_in_saver", false)

    fun saverForceStopPackages(context: Context): Set<String> =
        settings(context).getStringSet("saver_force_stop_packages", emptySet()).orEmpty()

    fun saverForceStopMode(context: Context): SaverAppSelectionMode =
        if (settings(context).getString("saver_force_stop_mode", "blacklist") == "whitelist") {
            SaverAppSelectionMode.WHITELIST
        } else {
            SaverAppSelectionMode.BLACKLIST
        }
}
