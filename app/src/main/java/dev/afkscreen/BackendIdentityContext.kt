package dev.afkscreen

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Process
import androidx.annotation.RequiresApi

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

    @RequiresApi(Build.VERSION_CODES.S)
    override fun getAttributionSource(): AttributionSource =
        AttributionSource.Builder(backendUid)
            .setPackageName(backendPackageName)
            .build()

    fun attributionSummary(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val source = attributionSource
            "${source.uid}/${source.packageName}"
        } else {
            "unavailable on API ${Build.VERSION.SDK_INT}"
        }

    override fun getApplicationContext(): Context = this
}
