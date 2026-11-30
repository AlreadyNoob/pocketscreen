package dev.afkscreen

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.os.Process

class BackendIdentityContext(
    base: Context,
    val backendUid: Int = Process.myUid(),
) : ContextWrapper(base) {
    val backendPackageName: String = when (backendUid) {
        Process.SHELL_UID -> "com.android.shell"
        Process.ROOT_UID -> "root"
        Process.myUid() -> base.packageName
        else -> base.packageManager.getPackagesForUid(backendUid)?.firstOrNull()
            ?: error("No installed package belongs to backend uid $backendUid.")
    }

    override fun getPackageName(): String = backendPackageName

    override fun getOpPackageName(): String = backendPackageName

    override fun getAttributionSource(): AttributionSource =
        AttributionSource.Builder(backendUid)
            .setPackageName(backendPackageName)
            .build()

    override fun getApplicationContext(): Context = this
}
