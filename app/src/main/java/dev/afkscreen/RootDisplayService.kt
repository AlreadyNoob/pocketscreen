package dev.afkscreen

import android.content.Intent
import android.os.IBinder
import com.topjohnwu.superuser.ipc.RootService

class RootDisplayService : RootService() {
    private var displayService: DisplayUserService? = null

    override fun onBind(intent: Intent): IBinder =
        synchronized(this) {
            displayService ?: DisplayUserService(this).also { displayService = it }
        }

    override fun onDestroy() {
        synchronized(this) {
            displayService?.exit()
            displayService = null
        }
    }
}
