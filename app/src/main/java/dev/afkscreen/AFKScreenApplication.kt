package dev.afkscreen

import android.app.Application
import android.os.Process
import android.util.Log
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

class AFKScreenApplication : Application(), ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()

    override fun onCreate() {
        super.onCreate()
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
        viewModelStore.clear()
        super.onTerminate()
    }
}
