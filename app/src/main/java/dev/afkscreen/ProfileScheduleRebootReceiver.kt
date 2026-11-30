package dev.afkscreen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ProfileScheduleRebootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                SessionAutoStopScheduler.scheduleSavedProfiles(context)
            } catch (error: Exception) {
                Log.e(TAG, "Could not restore profile schedules after system event.", error)
                ServiceEventLog.append(context, "Could not restore profile schedules: ${error.message}")
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "AFKScreen.ScheduleBoot"
    }
}
