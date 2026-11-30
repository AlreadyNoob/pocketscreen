package dev.afkscreen

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ServiceEventLog {
    private const val PREFERENCES = "afk_screen_events"
    private const val KEY_EVENTS = "events"
    private const val KEY_CRASH = "crash"
    private const val MAX_EVENTS = 100

    fun append(context: Context, message: String) {
        synchronized(this) {
            val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            val timestamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date())
            val existing = preferences.getString(KEY_EVENTS, "").orEmpty()
            val updated = (existing.lines().filter(String::isNotBlank) + "$timestamp  $message")
                .takeLast(MAX_EVENTS)
                .joinToString("\n")
            preferences.edit().putString(KEY_EVENTS, updated).apply()
        }
    }

    fun read(context: Context): String =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(KEY_EVENTS, "").orEmpty()

    fun appendCrash(context: Context, threadName: String, error: Throwable) {
        synchronized(this) {
            val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            val existing = preferences.getString(KEY_CRASH, "").orEmpty()
            val entry = buildString {
                append(SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date()))
                append("  Uncaught exception on ")
                appendLine(threadName)
                appendLine(error.stackTraceToString())
            }
            preferences.edit().putString(KEY_CRASH, (existing + entry).takeLast(100_000)).apply()
        }
    }

    fun readCrash(context: Context): String =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(KEY_CRASH, "").orEmpty()

    fun clear(context: Context) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .remove(KEY_EVENTS)
            .remove(KEY_CRASH)
            .apply()
    }
}
