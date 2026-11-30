package dev.afkscreen

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object SessionAutoStopScheduler {
    private const val TAG = "AFKScreen.Schedule"
    private const val REQUEST_BASE = 40_000

    fun schedule(context: Context, displayId: Int, triggerAtMs: Long) {
        require(displayId >= 0)
        val alarmManager = context.getSystemService(AlarmManager::class.java)
            ?: throw IllegalStateException("AlarmManager is unavailable.")
        val pendingIntent = pendingIntent(context, displayId)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarmManager.canScheduleExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
        }
    }

    fun cancel(context: Context, displayId: Int) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.cancel(pendingIntent(context, displayId))
    }

    fun scheduleProfile(context: Context, profile: GameProfile): ScheduledTrigger? {
        val trigger = ScheduleDomain().nextTriggerEvent(
            profile.schedule.copy(autoStopAfterHours = 0),
        ) ?: return null
        val alarmManager = context.getSystemService(AlarmManager::class.java)
            ?: throw IllegalStateException("AlarmManager is unavailable.")
        val pendingIntent = profilePendingIntent(context, profile.id, trigger.action)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarmManager.canScheduleExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                trigger.instantMs,
                pendingIntent,
            )
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger.instantMs, pendingIntent)
        }
        return trigger
    }

    suspend fun scheduleSavedProfiles(context: Context) {
        SessionStore.readProfiles(context).forEach { profile ->
            runCatching { scheduleProfile(context, profile) }
                .onFailure {
                    Log.e(TAG, "Could not register schedule for profile ${profile.id}", it)
                    ServiceEventLog.append(context, "Could not register schedule for ${profile.name}: ${it.message}")
                }
        }
    }

    fun cancelProfile(context: Context, profileId: String) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.cancel(profilePendingIntent(context, profileId, null))
    }

    private fun profilePendingIntent(
        context: Context,
        profileId: String,
        action: ScheduleAction?,
    ): PendingIntent {
        val intent = Intent(context, SessionAutoStopReceiver::class.java)
            .setAction(ACTION_PROFILE_TRIGGER)
            .setData(Uri.parse("afkscreen://profile-schedule/${Uri.encode(profileId)}"))
            .putExtra(EXTRA_PROFILE_ID, profileId)
            .putExtra(DisplayKeepAliveService.EXTRA_DISPLAY_ID, -1)
        if (action != null) intent.putExtra(EXTRA_SCHEDULE_ACTION, action.name)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_PROFILE_BASE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun pendingIntent(context: Context, displayId: Int): PendingIntent {
        val intent = Intent(context, SessionAutoStopReceiver::class.java)
            .setAction(ACTION_AUTO_STOP)
            .putExtra(DisplayKeepAliveService.EXTRA_DISPLAY_ID, displayId)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_BASE + displayId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    const val ACTION_AUTO_STOP = "dev.afkscreen.action.AUTO_STOP_SESSION"
    const val ACTION_PROFILE_TRIGGER = "dev.afkscreen.action.PROFILE_SCHEDULE_TRIGGER"
    const val EXTRA_PROFILE_ID = "profile_id"
    const val EXTRA_SCHEDULE_ACTION = "schedule_action"
    private const val REQUEST_PROFILE_BASE = 60_000

    class SessionAutoStopReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_AUTO_STOP -> {
                    val displayId = intent.getIntExtra(DisplayKeepAliveService.EXTRA_DISPLAY_ID, -1)
                    if (displayId >= 0) sendServiceAction(
                        context,
                        Intent(context, DisplayKeepAliveService::class.java)
                            .setAction(DisplayKeepAliveService.ACTION_STOP_SESSION)
                            .putExtra(DisplayKeepAliveService.EXTRA_DISPLAY_ID, displayId),
                        "Scheduled auto-stop triggered for display $displayId.",
                    )
                }
                ACTION_PROFILE_TRIGGER -> {
                    val pending = goAsync()
                    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                        try {
                            val profileId = intent.getStringExtra(EXTRA_PROFILE_ID) ?: return@launch
                            val profile = SessionStore.readProfiles(context).firstOrNull { it.id == profileId }
                                ?: throw IllegalStateException("Scheduled profile $profileId no longer exists.")
                            val displayId = intent.getIntExtra(DisplayKeepAliveService.EXTRA_DISPLAY_ID, -1)
                            val action = intent.getStringExtra(EXTRA_SCHEDULE_ACTION)
                                ?.let { runCatching { ScheduleAction.valueOf(it) }.getOrNull() }
                                ?: throw IllegalArgumentException("Scheduled action is invalid.")
                            SessionAutoStopScheduler.scheduleProfile(context, profile)
                            sendServiceAction(
                                context,
                                Intent(context, DisplayKeepAliveService::class.java)
                                    .setAction(DisplayKeepAliveService.ACTION_SCHEDULED_TRIGGER)
                                    .putExtra(EXTRA_PROFILE_ID, profile.id)
                                    .putExtra(DisplayKeepAliveService.EXTRA_DISPLAY_ID, displayId)
                                    .putExtra(EXTRA_SCHEDULE_ACTION, action.name),
                                "Scheduled ${action.name.lowercase()} trigger for profile ${profile.name}.",
                            )
                        } catch (error: Exception) {
                            Log.e(TAG, "Profile schedule trigger failed", error)
                            ServiceEventLog.append(context, "Profile schedule failed: ${error.message}")
                        } finally {
                            pending.finish()
                        }
                    }
                }
            }
        }

        private fun sendServiceAction(context: Context, intent: Intent, message: String) {
            try {
                context.startForegroundService(intent)
                ServiceEventLog.append(context, message)
            } catch (error: Exception) {
                Log.e(TAG, message, error)
                ServiceEventLog.append(context, "$message Service action failed: ${error.message}")
            }
        }
    }
}
