package dev.afkscreen

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Process
import android.util.Log
import com.hiderlab.vd.ParkActivity
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AFKScreenApplication : Application(), ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
    private val screenScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF &&
                UnifiedPocketSettings.freezeWhenScreenOff(context)
            ) {
                screenScope.launch {
                    ShizukuBridge.initialize(context)
                    SessionStore.read(context).forEach { session ->
                        val token = ParkActivity.issueLaunchToken(context, session.displayId)
                        ShizukuBridge.startParkingActivity(session.displayId, token)
                            .onFailure {
                                ParkActivity.revokeLaunchToken(context, session.displayId)
                                Log.w("AFKScreen.Freeze", "Could not park display ${session.displayId}", it)
                            }
                    }
                }
            } else if (intent.action == Intent.ACTION_SCREEN_ON) {
                ParkActivity.finishAll()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            },
        )
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                ServiceEventLog.appendCrash(this, thread.name, error)
            } catch (logError: Exception) {
                Log.e("AFKScreen.Crash", "Could not persist uncaught exception details.", logError)
            }
            if (previousHandler != null) {
                previousHandler.uncaughtException(thread, error)
            } else {
                Process.killProcess(Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }

    }

    override fun onTerminate() {
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Throwable) {}
        viewModelStore.clear()
        super.onTerminate()
    }
}
